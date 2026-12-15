/*
 *     Copyright (C) 2026 Akane Foundation
 *
 *     Gramophone is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     Gramophone is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package org.akanework.gramophone.logic.recap

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.media3.common.MediaItem
import org.akanework.gramophone.R
import org.akanework.gramophone.logic.GramophoneAlbumArtProvider
import org.akanework.gramophone.logic.toMediaStoreId
import java.io.Closeable
import java.io.File

/**
 * The metadata that should be shown for a song in the recap.
 */
data class ResolvedSong(
    val title: String,
    val artist: String,
    val albumArtist: String,
    val album: String,
    val genre: String,
    val composer: String,
    val artworkUri: Uri?,
)

data class RecapSongStat(
    val key: String,
    val title: String,
    val artist: String,
    val album: String,
    val artworkUri: Uri?,
    val plays: Int,
    val msPlayed: Long,
)

data class RecapArtistStat(
    val name: String,
    val plays: Int,
    val msPlayed: Long,
)

data class RecapGenreStat(
    val name: String,
    val plays: Int,
    val msPlayed: Long,
    val topSong: RecapSongStat?,
)

data class RecapDayStat(
    val dayStart: Long,
    val msPlayed: Long,
    val plays: Int,
)

data class RecapSummary(
    val totalMs: Long = 0,
    val totalPlays: Int = 0,
    val topSongs: List<RecapSongStat> = emptyList(),
    val topArtists: List<RecapArtistStat> = emptyList(),
    val topGenres: List<RecapGenreStat> = emptyList(),
    val topComposers: List<RecapArtistStat> = emptyList(),
    val daily: List<RecapDayStat> = emptyList(),
) {
    val totalHours: Double
        get() = totalMs / 3_600_000.0

    companion object {
        const val TOP_COUNT = 5
    }
}

/**
 * The leaderboard of an imported summary backup: the totals and the best entries of every
 * category. It has no dates, so it is only merged into the all time recap.
 */
data class RecapImported(
    val totalMs: Long,
    val totalPlays: Int,
    val songs: List<RecapSongStat>,
    val artists: List<RecapArtistStat>,
    val composers: List<RecapArtistStat>,
    val genres: List<RecapGenreStat>,
)

/**
 * Formats a number of hours as hours and minutes, e.g. "3 h 07 min". The unit names come from
 * the resources so that they can be translated.
 */
fun formatHours(context: Context, hours: Double): String {
    val totalMinutes = (hours * 60).toInt()
    val h = totalMinutes / 60
    val m = totalMinutes % 60
    return if (h > 0) context.getString(R.string.recap_duration_hours, h, m)
    else context.getString(R.string.recap_duration_minutes, m)
}

/**
 * Reads and writes the listening history and turns it into the numbers shown in the recap.
 */
class RecapRepository(context: Context) : Closeable {

    private val appContext = context.applicationContext
    private val database = RecapDatabase(appContext)

    /**
     * Inserts or updates a session. The UUID identifies the session, so writing the same
     * session twice does not create duplicates.
     */
    fun saveSession(session: RecapSession) {
        val db = database.writableDatabase
        val values = ContentValues().apply {
            put(RecapDatabase.COLUMN_UUID, session.uuid)
            put(RecapDatabase.COLUMN_MEDIA_ID, session.mediaId)
            put(RecapDatabase.COLUMN_PATH, session.path)
            put(RecapDatabase.COLUMN_TITLE, session.title)
            put(RecapDatabase.COLUMN_ARTIST, session.artist)
            put(RecapDatabase.COLUMN_ALBUM, session.album)
            put(RecapDatabase.COLUMN_GENRE, session.genre)
            put(RecapDatabase.COLUMN_COMPOSER, session.composer)
            put(RecapDatabase.COLUMN_STARTED_AT, session.startedAt)
            put(RecapDatabase.COLUMN_ENDED_AT, session.endedAt)
            put(RecapDatabase.COLUMN_MS_PLAYED, session.msPlayed)
            put(RecapDatabase.COLUMN_DURATION_MS, session.durationMs)
            put(RecapDatabase.COLUMN_COMPLETED, if (session.completed) 1 else 0)
        }
        db.insertWithOnConflict(
            RecapDatabase.TABLE_SESSIONS,
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    fun saveSessions(sessions: List<RecapSession>) {
        val db = database.writableDatabase
        db.beginTransaction()
        try {
            sessions.forEach { saveSession(it) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getSessions(bounds: LongRange?): List<RecapSession> {
        val db = database.readableDatabase
        val result = ArrayList<RecapSession>()
        val selection: String?
        val selectionArgs: Array<String>?
        if (bounds == null) {
            selection = null
            selectionArgs = null
        } else {
            selection = "${RecapDatabase.COLUMN_STARTED_AT} >= ? AND " +
                "${RecapDatabase.COLUMN_STARTED_AT} <= ?"
            selectionArgs = arrayOf(bounds.first.toString(), bounds.last.toString())
        }
        db.query(
            RecapDatabase.TABLE_SESSIONS,
            null,
            selection,
            selectionArgs,
            null,
            null,
            "${RecapDatabase.COLUMN_STARTED_AT} ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(cursor.toSession())
            }
        }
        return result
    }

    fun getAllSessions(): List<RecapSession> = getSessions(null)

    /**
     * Replaces the imported leaderboard. It is kept separately from the sessions, because a
     * summary backup has no dates and no per-play rows.
     */
    fun replaceImportedSummary(imported: RecapImported) {
        val db = database.writableDatabase
        db.beginTransaction()
        try {
            db.delete(RecapDatabase.TABLE_IMPORTED_STATS, null, null)
            db.delete(RecapDatabase.TABLE_IMPORTED_META, null, null)
            fun put(
                kind: String,
                key: String,
                label: String,
                artist: String,
                album: String,
                plays: Int,
                msPlayed: Long,
            ) {
                db.insertWithOnConflict(
                    RecapDatabase.TABLE_IMPORTED_STATS,
                    null,
                    ContentValues().apply {
                        put(RecapDatabase.COLUMN_IMPORTED_KIND, kind)
                        put(RecapDatabase.COLUMN_IMPORTED_KEY, key)
                        put(RecapDatabase.COLUMN_IMPORTED_LABEL, label)
                        put(RecapDatabase.COLUMN_IMPORTED_ARTIST, artist)
                        put(RecapDatabase.COLUMN_IMPORTED_ALBUM, album)
                        put(RecapDatabase.COLUMN_IMPORTED_PLAYS, plays)
                        put(RecapDatabase.COLUMN_IMPORTED_MS_PLAYED, msPlayed)
                    },
                    SQLiteDatabase.CONFLICT_REPLACE
                )
            }
            for (song in imported.songs) {
                put(
                    KIND_SONG, artistKey(song.title) + "|" + artistKey(song.artist),
                    song.title, song.artist, song.album, song.plays, song.msPlayed
                )
            }
            for (artist in imported.artists) {
                put(KIND_ARTIST, artistKey(artist.name), artist.name, "", "",
                    artist.plays, artist.msPlayed)
            }
            for (composer in imported.composers) {
                put(KIND_COMPOSER, artistKey(composer.name), composer.name, "", "",
                    composer.plays, composer.msPlayed)
            }
            for (genre in imported.genres) {
                put(KIND_GENRE, genre.name.trim().lowercase(), genre.name, "", "",
                    genre.plays, genre.msPlayed)
            }
            db.insertWithOnConflict(
                RecapDatabase.TABLE_IMPORTED_META, null,
                ContentValues().apply {
                    put("id", 1)
                    put("total_plays", imported.totalPlays)
                    put("total_ms", imported.totalMs)
                    put("exported_at", System.currentTimeMillis())
                },
                SQLiteDatabase.CONFLICT_REPLACE
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * The leaderboard of the last imported summary, or null when nothing was imported.
     */
    fun importedSummary(): RecapImported? {
        val db = database.readableDatabase
        var totalPlays = 0
        var totalMs = 0L
        db.query(RecapDatabase.TABLE_IMPORTED_META, null, null, null, null, null, null)
            .use { cursor ->
                if (!cursor.moveToFirst()) return null
                totalPlays = cursor.getInt(cursor.getColumnIndexOrThrow("total_plays"))
                totalMs = cursor.getLong(cursor.getColumnIndexOrThrow("total_ms"))
            }
        if (totalPlays <= 0 && totalMs <= 0L) return null

        val songs = ArrayList<RecapSongStat>()
        val artists = ArrayList<RecapArtistStat>()
        val composers = ArrayList<RecapArtistStat>()
        val genres = ArrayList<RecapGenreStat>()
        db.query(
            RecapDatabase.TABLE_IMPORTED_STATS, null, null, null, null, null,
            "${RecapDatabase.COLUMN_IMPORTED_PLAYS} DESC"
        ).use { cursor ->
            val kindIndex = cursor.getColumnIndexOrThrow(RecapDatabase.COLUMN_IMPORTED_KIND)
            val keyIndex = cursor.getColumnIndexOrThrow(RecapDatabase.COLUMN_IMPORTED_KEY)
            val labelIndex = cursor.getColumnIndexOrThrow(RecapDatabase.COLUMN_IMPORTED_LABEL)
            val artistIndex = cursor.getColumnIndexOrThrow(RecapDatabase.COLUMN_IMPORTED_ARTIST)
            val albumIndex = cursor.getColumnIndexOrThrow(RecapDatabase.COLUMN_IMPORTED_ALBUM)
            val playsIndex = cursor.getColumnIndexOrThrow(RecapDatabase.COLUMN_IMPORTED_PLAYS)
            val msIndex = cursor.getColumnIndexOrThrow(RecapDatabase.COLUMN_IMPORTED_MS_PLAYED)
            while (cursor.moveToNext()) {
                val kind = cursor.getString(kindIndex)
                val key = cursor.getString(keyIndex)
                val label = cursor.getString(labelIndex)
                val plays = cursor.getInt(playsIndex)
                val msPlayed = cursor.getLong(msIndex)
                when (kind) {
                    KIND_SONG -> songs.add(
                        RecapSongStat(
                            key = key,
                            title = label,
                            artist = cursor.getString(artistIndex),
                            album = cursor.getString(albumIndex),
                            artworkUri = null,
                            plays = plays,
                            msPlayed = msPlayed,
                        )
                    )

                    KIND_ARTIST -> artists.add(RecapArtistStat(label, plays, msPlayed))
                    KIND_COMPOSER -> composers.add(RecapArtistStat(label, plays, msPlayed))
                    KIND_GENRE -> genres.add(RecapGenreStat(label, plays, msPlayed, null))
                }
            }
        }
        return RecapImported(
            totalMs = totalMs,
            totalPlays = totalPlays,
            songs = songs,
            artists = artists,
            composers = composers,
            genres = genres,
        )
    }

    fun countSessions(): Int {
        val db = database.readableDatabase
        db.rawQuery("SELECT COUNT(*) FROM ${RecapDatabase.TABLE_SESSIONS}", null).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    fun deleteAll() {
        database.writableDatabase.delete(RecapDatabase.TABLE_SESSIONS, null, null)
    }

    /**
     * Rewrites the stored metadata snapshots from the current library.
     *
     * The recap screen already resolves the live library, but the stored sessions (and therefore
     * the JSON backup) keep the text from the moment the song was played. After a batch metadata
     * fix this refreshes them, so the corrected names are kept even when a song is removed later.
     */
    fun refreshMetadata(resolver: (mediaId: String?) -> ResolvedSong?) {
        for (session in getAllSessions()) {
            val resolved = resolver(session.mediaId) ?: continue
            if (resolved.title == session.title &&
                resolved.artist == session.artist &&
                resolved.album == session.album &&
                resolved.genre == session.genre
            ) {
                continue
            }
            saveSession(
                session.copy(
                    title = resolved.title.ifBlank { session.title },
                    artist = resolved.artist.ifBlank { session.artist },
                    album = resolved.album.ifBlank { session.album },
                    genre = resolved.genre.ifBlank { session.genre },
                )
            )
        }
    }

    override fun close() {
        database.close()
    }

    private fun Cursor.toSession() = RecapSession(
        uuid = getString(getColumnIndexOrThrow(RecapDatabase.COLUMN_UUID)),
        mediaId = getStringOrNull(RecapDatabase.COLUMN_MEDIA_ID),
        path = getStringOrNull(RecapDatabase.COLUMN_PATH),
        title = getStringOrNull(RecapDatabase.COLUMN_TITLE).orEmpty(),
        artist = getStringOrNull(RecapDatabase.COLUMN_ARTIST).orEmpty(),
        album = getStringOrNull(RecapDatabase.COLUMN_ALBUM).orEmpty(),
        genre = getStringOrNull(RecapDatabase.COLUMN_GENRE).orEmpty(),
        composer = getStringOrNull(RecapDatabase.COLUMN_COMPOSER).orEmpty(),
        startedAt = getLong(getColumnIndexOrThrow(RecapDatabase.COLUMN_STARTED_AT)),
        endedAt = getLong(getColumnIndexOrThrow(RecapDatabase.COLUMN_ENDED_AT)),
        msPlayed = getLong(getColumnIndexOrThrow(RecapDatabase.COLUMN_MS_PLAYED)),
        durationMs = getLongOrNull(RecapDatabase.COLUMN_DURATION_MS),
        completed = getInt(getColumnIndexOrThrow(RecapDatabase.COLUMN_COMPLETED)) != 0,
    )

    private fun Cursor.getStringOrNull(column: String): String? {
        val index = getColumnIndex(column)
        if (index < 0 || isNull(index)) return null
        return getString(index)
    }

    private fun Cursor.getLongOrNull(column: String): Long? {
        val index = getColumnIndex(column)
        if (index < 0 || isNull(index)) return null
        return getLong(index)
    }

    companion object {
        /**
         * Aggregates the sessions into the numbers shown in the recap.
         *
         * [resolver] is used to look up the current metadata of a song, so that tag edits are
         * reflected in the recap. When it returns null, the snapshot stored with the session
         * is used.
         */
        fun aggregate(
            sessions: List<RecapSession>,
            resolver: ((RecapSession) -> ResolvedSong?)? = null,
            imported: RecapImported? = null,
            limit: Int = RecapSummary.TOP_COUNT,
        ): RecapSummary {
            var totalMs = 0L
            var totalPlays = 0
            val songs = LinkedHashMap<String, RecapSongStat>()
            val artists = LinkedHashMap<String, RecapArtistStat>()
            val genres = LinkedHashMap<String, RecapGenreStat>()
            val composers = LinkedHashMap<String, RecapArtistStat>()
            val days = LinkedHashMap<Long, RecapDayStat>()
            for (session in sessions) {
                val resolved = resolver?.invoke(session)
                // Unknown values are kept empty here; the UI fills in a translated label.
                val title = resolved?.title?.takeIf { it.isNotBlank() }
                    ?: session.title.takeIf { it.isNotBlank() } ?: ""
                val artist = resolved?.artist?.takeIf { it.isNotBlank() }
                    ?: session.artist.takeIf { it.isNotBlank() }
                    ?: resolved?.albumArtist?.takeIf { it.isNotBlank() } ?: ""
                val album = resolved?.album?.takeIf { it.isNotBlank() } ?: session.album
                val genre = resolved?.genre?.takeIf { it.isNotBlank() }
                    ?: session.genre.takeIf { it.isNotBlank() } ?: ""
                val composer = resolved?.composer?.takeIf { it.isNotBlank() }
                    ?: session.composer.takeIf { it.isNotBlank() } ?: ""
                val artworkUri = resolved?.artworkUri ?: run {
                    // The library may not be loaded yet (for example right after a fresh
                    // install); the stored session already knows the file, so its art can
                    // still be resolved without the library.
                    val mediaId = session.mediaId?.toMediaStoreId()
                    val path = session.path
                    if (mediaId != null && !path.isNullOrBlank()) {
                        runCatching {
                            GramophoneAlbumArtProvider.buildSongUri(mediaId, File(path))
                        }.getOrNull()
                    } else {
                        null
                    }
                }
                val key = session.mediaId ?: session.path ?: "$artist/$album/$title"
                val isPlay = session.countsAsPlay()
                totalMs += session.msPlayed
                if (isPlay) totalPlays++
                if (isPlay) {
                    val existingSong = songs[key]
                    songs[key] = if (existingSong == null) RecapSongStat(
                        key = key,
                        title = title,
                        artist = artist,
                        album = album,
                        artworkUri = artworkUri,
                        plays = 1,
                        msPlayed = session.msPlayed,
                    ) else existingSong.copy(
                        title = title,
                        artist = artist,
                        album = album,
                        artworkUri = artworkUri ?: existingSong.artworkUri,
                        plays = existingSong.plays + 1,
                        msPlayed = existingSong.msPlayed + session.msPlayed,
                    )
                    // A song may have several artists separated by commas ("A, B") or marked
                    // with "feat."/"ft." ("A feat. B"). Every one of them gets the play, so a
                    // feature counts for both artists.
                    for (rawName in splitArtistNames(artist)) {
                        val key = artistKey(rawName)
                        val existingArtist = artists[key]
                        artists[key] = if (existingArtist == null) RecapArtistStat(
                            name = cleanArtistName(rawName),
                            plays = 1,
                            msPlayed = session.msPlayed,
                        ) else existingArtist.copy(
                            plays = existingArtist.plays + 1,
                            msPlayed = existingArtist.msPlayed + session.msPlayed,
                            // Prefer the best looking spelling of the name we have seen.
                            name = if (displayScore(rawName) > displayScore(existingArtist.name)) {
                                cleanArtistName(rawName)
                            } else {
                                existingArtist.name
                            },
                        )
                    }
                    for (rawName in splitArtistNames(cleanComposerName(composer))) {
                        val key = artistKey(rawName)
                        val existingComposer = composers[key]
                        composers[key] = if (existingComposer == null) RecapArtistStat(
                            name = cleanArtistName(rawName),
                            plays = 1,
                            msPlayed = session.msPlayed,
                        ) else existingComposer.copy(
                            plays = existingComposer.plays + 1,
                            msPlayed = existingComposer.msPlayed + session.msPlayed,
                            name = if (displayScore(rawName) > displayScore(existingComposer.name)) {
                                cleanArtistName(rawName)
                            } else {
                                existingComposer.name
                            },
                        )
                    }
                    val existingGenre = genres[genre]
                    val genreTopSong = existingGenre?.topSong
                    val betterTopSong = when {
                        genreTopSong == null -> songs[key]
                        songs[key]!!.plays > genreTopSong.plays -> songs[key]
                        else -> genreTopSong
                    }
                    genres[genre] = if (existingGenre == null) RecapGenreStat(
                        name = genre,
                        plays = 1,
                        msPlayed = session.msPlayed,
                        topSong = betterTopSong,
                    ) else existingGenre.copy(
                        plays = existingGenre.plays + 1,
                        msPlayed = existingGenre.msPlayed + session.msPlayed,
                        topSong = betterTopSong,
                    )
                }
                val dayStart = startOfDay(session.startedAt)
                val existingDay = days[dayStart]
                days[dayStart] = if (existingDay == null) RecapDayStat(
                    dayStart = dayStart,
                    msPlayed = session.msPlayed,
                    plays = if (isPlay) 1 else 0,
                ) else existingDay.copy(
                    msPlayed = existingDay.msPlayed + session.msPlayed,
                    plays = existingDay.plays + if (isPlay) 1 else 0,
                )
            }
            var songStats = songs.values.toList()
            var artistStats = artists.values.toList()
            var composerStats = composers.values.toList()
            var genreStats = genres.values.toList()
            if (imported != null) {
                // A summary backup has no dates; when the same entry exists locally, keep
                // whichever count is higher so that repeated imports do not add up.
                totalMs = maxOf(totalMs, imported.totalMs)
                totalPlays = maxOf(totalPlays, imported.totalPlays)
                songStats = mergeSongs(songStats, imported.songs)
                artistStats = mergeArtists(artistStats, imported.artists)
                composerStats = mergeArtists(composerStats, imported.composers)
                genreStats = mergeGenres(genreStats, imported.genres)
            }
            return RecapSummary(
                totalMs = totalMs,
                totalPlays = totalPlays,
                topSongs = songStats.sortedWith(
                    compareByDescending<RecapSongStat> { it.plays }
                        .thenByDescending { it.msPlayed }
                        .thenBy { it.title.lowercase() }
                ).take(limit),
                topArtists = artistStats.sortedWith(
                    compareByDescending<RecapArtistStat> { it.plays }
                        .thenByDescending { it.msPlayed }
                        .thenBy { it.name.lowercase() }
                ).take(limit),
                topGenres = genreStats.sortedWith(
                    compareByDescending<RecapGenreStat> { it.plays }
                        .thenByDescending { it.msPlayed }
                        .thenBy { it.name.lowercase() }
                ).take(limit),
                topComposers = composerStats.sortedWith(
                    compareByDescending<RecapArtistStat> { it.plays }
                        .thenByDescending { it.msPlayed }
                        .thenBy { it.name.lowercase() }
                ).take(limit),
                daily = days.values.sortedBy { it.dayStart },
            )
        }

        private fun mergeArtists(
            local: List<RecapArtistStat>,
            imported: List<RecapArtistStat>,
        ): List<RecapArtistStat> {
            val merged = LinkedHashMap<String, RecapArtistStat>()
            for (item in local) merged[artistKey(item.name)] = item
            for (item in imported) {
                val key = artistKey(item.name)
                if (key.isEmpty()) continue
                val existing = merged[key]
                if (existing == null || better(item.plays, item.msPlayed,
                        existing.plays, existing.msPlayed)
                ) {
                    merged[key] = item
                }
            }
            return merged.values.toList()
        }

        private fun mergeSongs(
            local: List<RecapSongStat>,
            imported: List<RecapSongStat>,
        ): List<RecapSongStat> {
            val merged = LinkedHashMap<String, RecapSongStat>()
            fun songKey(song: RecapSongStat) =
                artistKey(song.title) + "|" + artistKey(song.artist)

            for (item in local) merged[songKey(item)] = item
            for (item in imported) {
                val key = songKey(item)
                val existing = merged[key]
                merged[key] = if (existing == null || better(
                        item.plays, item.msPlayed, existing.plays, existing.msPlayed
                    )
                ) {
                    item
                } else {
                    existing
                }
            }
            return merged.values.toList()
        }

        private fun mergeGenres(
            local: List<RecapGenreStat>,
            imported: List<RecapGenreStat>,
        ): List<RecapGenreStat> {
            val merged = LinkedHashMap<String, RecapGenreStat>()
            for (item in local) merged[item.name.trim().lowercase()] = item
            for (item in imported) {
                val key = item.name.trim().lowercase()
                val existing = merged[key]
                if (existing == null || better(item.plays, item.msPlayed,
                        existing.plays, existing.msPlayed)
                ) {
                    merged[key] = item
                }
            }
            return merged.values.toList()
        }

        private fun better(
            plays: Int,
            msPlayed: Long,
            otherPlays: Int,
            otherMsPlayed: Long,
        ): Boolean = plays > otherPlays || (plays == otherPlays && msPlayed > otherMsPlayed)

        /**
         * Kinds of rows in the imported leaderboard table.
         */
        const val KIND_SONG = "song"
        const val KIND_ARTIST = "artist"
        const val KIND_COMPOSER = "composer"
        const val KIND_GENRE = "genre"

        private val MASS_TAMILAN_SUFFIX =
            Regex("\\s*-\\s*MassTamilan(\\.\\S*)?\\s*$", RegexOption.IGNORE_CASE)

        /**
         * Removes the scene release suffix that some files carry in their tags, so that
         * "A.R. Rahman - MassTamilan" is counted as A. R. Rahman.
         */
        private fun cleanComposerName(raw: String): String =
            MASS_TAMILAN_SUFFIX.replace(raw, "").trim()

        private fun startOfDay(timestamp: Long): Long {            val calendar = java.util.Calendar.getInstance().apply {
                timeInMillis = timestamp
                set(java.util.Calendar.HOUR_OF_DAY, 0)
                set(java.util.Calendar.MINUTE, 0)
                set(java.util.Calendar.SECOND, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }
            return calendar.timeInMillis
        }

        /**
         * Matches the markers that put a featured artist into an artist tag, for example
         * "A feat. B", "A ft. B" or "A featuring B".
         */
        private val FEAT_REGEX =
            Regex("\\s+(?:feat\\.?|ft\\.?|featuring)\\s+", RegexOption.IGNORE_CASE)

        /**
         * Splits an artist tag into the individual artists.
         *
         * Tags can contain several artists separated by commas ("A, B") and collaborations
         * marked with "feat.", "ft." or "featuring" ("A feat. B"). Every artist is returned
         * separately, so that a play is counted for all of them.
         */
        private fun splitArtistNames(raw: String): List<String> {
            if (raw.isBlank()) return emptyList()
            val result = ArrayList<String>(2)
            for (commaPart in raw.split(',')) {
                for (featPart in FEAT_REGEX.split(commaPart)) {
                    val name = cleanArtistName(featPart)
                    if (name.isNotEmpty()) result.add(name)
                }
            }
            return result
        }

        private fun cleanArtistName(raw: String): String = raw.trim()
            .trim('(', '[', '{', '"', '\'', ' ')
            .trimEnd(')', ']', '}', '"', '\'', '.', ';', ' ', '-', '–', '—')

        /**
         * A key that treats different spellings of the same artist as equal.
         *
         * Case, spaces, dots and every other punctuation are ignored, so "GV Prakash Kumar",
         * "G.V. Prakash Kumar", "gv prakash kumar" and "G. V. Prakash Kumar" all produce the
         * same key and are counted as one artist.
         */
        private fun artistKey(name: String): String {
            val normalized = java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD)
                .replace(Regex("\\p{M}+"), "")
                .lowercase()
                .replace(Regex("[^\\p{L}\\p{N}]"), "")
            return normalized.ifEmpty { name.trim().lowercase() }
        }

        /**
         * Ranks the spellings of an artist name, so that the recap shows the nicest one that
         * was seen instead of whichever happened to come first.
         */
        private fun displayScore(name: String): Int {
            val cleaned = cleanArtistName(name)
            var score = cleaned.length
            if (cleaned.any { it.isUpperCase() }) score += 1000
            if (cleaned.contains(' ')) score += 100
            score -= cleaned.count { !it.isLetterOrDigit() && it != ' ' } * 10
            return score
        }

        /**
         * Builds a resolver that looks the song up in the current library, so that metadata
         * edits are shown in the recap.
         */
        fun libraryResolver(
            idMap: Map<Long, MediaItem>,
            pathMap: Map<String, MediaItem>,
        ): (RecapSession) -> ResolvedSong? = { session ->
            val mediaItem = session.mediaId?.toMediaStoreId()?.let { idMap[it] }
                ?: session.path?.let { pathMap[it] }
            if (mediaItem == null) {
                null
            } else {
                val metadata = mediaItem.mediaMetadata
                ResolvedSong(
                    title = metadata.title?.toString().orEmpty(),
                    artist = metadata.artist?.toString().orEmpty(),
                    albumArtist = metadata.albumArtist?.toString().orEmpty(),
                    album = metadata.albumTitle?.toString().orEmpty(),
                    genre = metadata.genre?.toString().orEmpty(),
                    composer = metadata.composer?.toString().orEmpty(),
                    artworkUri = metadata.artworkUri,
                )
            }
        }

        /**
         * The artwork URI of a song that is not in the library anymore.
         */
        fun fallbackArtworkUri(mediaId: String?): Uri? {
            val id = mediaId?.toMediaStoreId() ?: return null
            return ContentUris.withAppendedId(
                android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id
            )
        }
    }
}
