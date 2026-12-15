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

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.akanework.gramophone.logic.gramophoneApplication
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Exports and imports the listening recap as a JSON file.
 *
 * A backup is a leaderboard, not a copy of every play: the totals and the 20 best songs,
 * artists, music directors and genres. That keeps the file tiny, and importing it brings the
 * recap back. As listening continues, an entry that was 20th can climb, because the ranking
 * is based on the play counts and not on a fixed position.
 *
 * Files written by older versions (format 1) contain every session; those are still accepted
 * and merged into the history.
 */
object RecapBackup {

    const val FORMAT_VERSION = 2
    const val FILE_EXTENSION = "json"
    const val MIME_TYPE = "application/json"

    /**
     * The number of entries of every category that a backup keeps.
     */
    const val TOP_COUNT = 20

    /**
     * The name of the directory in the cache that holds the backup files.
     */
    const val DIRECTORY_NAME = "RecapBackup"

    private const val KEY_VERSION = "version"
    private const val KEY_EXPORTED_AT = "exportedAt"
    private const val KEY_TOTALS = "totals"
    private const val KEY_TOTAL_PLAYS = "plays"
    private const val KEY_TOTAL_MS = "msPlayed"
    private const val KEY_SESSIONS = "sessions"
    private const val KEY_SONGS = "songs"
    private const val KEY_ARTISTS = "artists"
    private const val KEY_COMPOSERS = "composers"
    private const val KEY_GENRES = "genres"

    private const val NAME = "name"
    private const val TITLE = "title"
    private const val ARTIST = "artist"
    private const val ALBUM = "album"
    private const val PLAYS = "plays"
    private const val MS_PLAYED = "msPlayed"

    private const val SESSION_UUID = "uuid"
    private const val SESSION_MEDIA_ID = "mediaId"
    private const val SESSION_PATH = "path"
    private const val SESSION_TITLE = "title"
    private const val SESSION_ARTIST = "artist"
    private const val SESSION_ALBUM = "album"
    private const val SESSION_GENRE = "genre"
    private const val SESSION_COMPOSER = "composer"
    private const val SESSION_STARTED_AT = "startedAt"
    private const val SESSION_ENDED_AT = "endedAt"
    private const val SESSION_MS_PLAYED = "msPlayed"
    private const val SESSION_DURATION_MS = "durationMs"
    private const val SESSION_COMPLETED = "completed"

    /**
     * Writes the leaderboard as JSON into [target].
     *
     * @return the number of plays the backup describes.
     */
    suspend fun export(context: Context, target: Uri): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val summary = buildSummary(context)
            val json = toJson(summary)
            context.contentResolver.openOutputStream(target, "wt")?.use { output ->
                output.write(json.toByteArray(Charsets.UTF_8))
            } ?: throw IllegalStateException("Could not open the file for writing")
            summary.totalPlays
        }
    }

    /**
     * Writes the leaderboard as JSON into a file in the cache directory, so that it can be
     * sent to another app with the system share sheet.
     *
     * @return the file that was written.
     */
    suspend fun exportToCache(context: Context): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val summary = buildSummary(context)
            val json = toJson(summary)
            val directory = File(context.cacheDir, DIRECTORY_NAME).apply {
                if (!exists() && !mkdirs()) {
                    throw IllegalStateException("Could not create the cache directory")
                }
            }
            val file = File(directory, "gramophone-recap-${System.currentTimeMillis()}.$FILE_EXTENSION")
            file.writeText(json, Charsets.UTF_8)
            file
        }
    }

    /**
     * The URI that can be used to share the backup file with other apps.
     */
    fun shareUri(context: Context, file: File): Uri {
        return FileProvider.getUriForFile(
            context,
            context.packageName + ".fileProvider",
            file
        )
    }

    /**
     * Reads a backup file. A format 2 file replaces the imported leaderboard; a format 1 file
     * is merged into the stored history.
     *
     * @return the number of plays the backup describes.
     */
    suspend fun import(context: Context, source: Uri): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val text = context.contentResolver.openInputStream(source)?.use { input ->
                input.readBytes().toString(Charsets.UTF_8)
            } ?: throw IllegalStateException("Could not open the file for reading")
            val root = JSONObject(text)
            if (root.optInt(KEY_VERSION, 1) >= 2) {
                val imported = summaryFromJson(root)
                require(imported.totalPlays > 0 || imported.totalMs > 0) {
                    "The file contains no listening data"
                }
                RecapRepository(context).use { it.replaceImportedSummary(imported) }
                imported.totalPlays
            } else {
                val sessions = sessionsFromJson(root)
                if (sessions.isEmpty()) throw IllegalArgumentException("The file contains no sessions")
                RecapRepository(context).use { it.saveSessions(sessions) }
                sessions.count { it.countsAsPlay() }
            }
        }
    }

    private suspend fun buildSummary(context: Context): RecapSummary {
        val reader = context.gramophoneApplication.reader
        val idMap = runCatching { reader.idMapFlow.first() }.getOrDefault(emptyMap())
        val pathMap = runCatching { reader.pathMapFlow.first() }.getOrDefault(emptyMap())
        val resolver = RecapRepository.libraryResolver(idMap, pathMap)
        return RecapRepository(context).use { repository ->
            RecapRepository.aggregate(
                repository.getAllSessions(),
                resolver = resolver,
                limit = TOP_COUNT,
            )
        }
    }

    /**
     * The JSON representation of a summary.
     */
    fun toJson(summary: RecapSummary): String {
        return JSONObject().apply {
            put(KEY_VERSION, FORMAT_VERSION)
            put(KEY_EXPORTED_AT, System.currentTimeMillis())
            put(KEY_TOTALS, JSONObject().apply {
                put(KEY_TOTAL_PLAYS, summary.totalPlays)
                put(KEY_TOTAL_MS, summary.totalMs)
            })
            put(KEY_SONGS, JSONArray().apply {
                for (song in summary.topSongs.take(TOP_COUNT)) {
                    put(JSONObject().apply {
                        put(TITLE, song.title)
                        put(ARTIST, song.artist)
                        put(ALBUM, song.album)
                        put(PLAYS, song.plays)
                        put(MS_PLAYED, song.msPlayed)
                    })
                }
            })
            put(KEY_ARTISTS, toJson(summary.topArtists))
            put(KEY_COMPOSERS, toJson(summary.topComposers))
            put(KEY_GENRES, toJson(summary.topGenres.map {
                RecapArtistStat(it.name, it.plays, it.msPlayed)
            }))
        }.toString(2)
    }

    private fun toJson(stats: List<RecapArtistStat>): JSONArray {
        return JSONArray().apply {
            for (stat in stats.take(TOP_COUNT)) {
                put(JSONObject().apply {
                    put(NAME, stat.name)
                    put(PLAYS, stat.plays)
                    put(MS_PLAYED, stat.msPlayed)
                })
            }
        }
    }

    private fun summaryFromJson(root: JSONObject): RecapImported {
        val totals = root.optJSONObject(KEY_TOTALS)
        val songs = ArrayList<RecapSongStat>()
        val songArray = root.optJSONArray(KEY_SONGS) ?: JSONArray()
        for (i in 0 until songArray.length()) {
            val item = songArray.optJSONObject(i) ?: continue
            val title = item.optString(TITLE)
            if (title.isBlank()) continue
            songs.add(
                RecapSongStat(
                    key = "imported:$i",
                    title = title,
                    artist = item.optString(ARTIST),
                    album = item.optString(ALBUM),
                    artworkUri = null,
                    plays = item.optInt(PLAYS),
                    msPlayed = item.optLong(MS_PLAYED),
                )
            )
        }
        return RecapImported(
            totalMs = totals?.optLong(KEY_TOTAL_MS) ?: 0L,
            totalPlays = totals?.optInt(KEY_TOTAL_PLAYS) ?: 0,
            songs = songs,
            artists = statsFromJson(root.optJSONArray(KEY_ARTISTS)),
            composers = statsFromJson(root.optJSONArray(KEY_COMPOSERS)),
            genres = statsFromJson(root.optJSONArray(KEY_GENRES)).map {
                RecapGenreStat(it.name, it.plays, it.msPlayed, null)
            },
        )
    }

    private fun statsFromJson(array: JSONArray?): List<RecapArtistStat> {
        if (array == null) return emptyList()
        val result = ArrayList<RecapArtistStat>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val name = item.optString(NAME)
            if (name.isBlank()) continue
            result.add(
                RecapArtistStat(
                    name = name,
                    plays = item.optInt(PLAYS),
                    msPlayed = item.optLong(MS_PLAYED),
                )
            )
        }
        return result
    }

    /**
     * Parses a format 1 backup. Unknown or broken entries are skipped instead of failing the
     * whole import.
     */
    private fun sessionsFromJson(root: JSONObject): List<RecapSession> {
        val array = root.optJSONArray(KEY_SESSIONS) ?: JSONArray()
        val result = ArrayList<RecapSession>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val uuid = item.optString(SESSION_UUID).takeIf { it.isNotBlank() } ?: continue
            result.add(
                RecapSession(
                    uuid = uuid,
                    mediaId = item.optStringOrNull(SESSION_MEDIA_ID),
                    path = item.optStringOrNull(SESSION_PATH),
                    title = item.optString(SESSION_TITLE),
                    artist = item.optString(SESSION_ARTIST),
                    album = item.optString(SESSION_ALBUM),
                    genre = item.optString(SESSION_GENRE),
                    composer = item.optString(SESSION_COMPOSER),
                    startedAt = item.optLong(SESSION_STARTED_AT),
                    endedAt = item.optLong(SESSION_ENDED_AT),
                    msPlayed = item.optLong(SESSION_MS_PLAYED),
                    durationMs = if (item.isNull(SESSION_DURATION_MS)) null
                    else item.optLong(SESSION_DURATION_MS),
                    completed = item.optBoolean(SESSION_COMPLETED),
                )
            )
        }
        return result
    }

    private fun JSONObject.optStringOrNull(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val value = optString(key)
        return value.takeIf { it.isNotEmpty() }
    }
}
