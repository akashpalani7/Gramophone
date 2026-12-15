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
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Storage of the listening history used by the recap.
 *
 * The data never leaves the device unless the user explicitly exports it.
 */
class RecapDatabase(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DATABASE_NAME, null, DATABASE_VERSION) {

    companion object {
        const val DATABASE_NAME = "gramophone_recap.db"
        const val DATABASE_VERSION = 4

        const val TABLE_SESSIONS = "sessions"
        const val COLUMN_UUID = "uuid"
        const val COLUMN_MEDIA_ID = "media_id"
        const val COLUMN_PATH = "path"
        const val COLUMN_TITLE = "title"
        const val COLUMN_ARTIST = "artist"
        const val COLUMN_ALBUM = "album"
        const val COLUMN_COMPOSER = "composer"
        const val COLUMN_STARTED_AT = "started_at"
        const val COLUMN_ENDED_AT = "ended_at"
        const val COLUMN_MS_PLAYED = "ms_played"
        const val COLUMN_DURATION_MS = "duration_ms"
        const val COLUMN_COMPLETED = "completed"

        const val TABLE_IMPORTED_STATS = "imported_stats"
        const val COLUMN_IMPORTED_KIND = "kind"
        const val COLUMN_IMPORTED_KEY = "name_key"
        const val COLUMN_IMPORTED_LABEL = "label"
        const val COLUMN_IMPORTED_ARTIST = "artist"
        const val COLUMN_IMPORTED_ALBUM = "album"
        const val COLUMN_IMPORTED_PLAYS = "plays"
        const val COLUMN_IMPORTED_MS_PLAYED = "ms_played"
        const val TABLE_IMPORTED_META = "imported_meta"
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_SESSIONS (
                $COLUMN_UUID TEXT PRIMARY KEY NOT NULL,
                $COLUMN_MEDIA_ID TEXT,
                $COLUMN_PATH TEXT,
                $COLUMN_TITLE TEXT NOT NULL DEFAULT '',
                $COLUMN_ARTIST TEXT NOT NULL DEFAULT '',
                $COLUMN_ALBUM TEXT NOT NULL DEFAULT '',
                $COLUMN_COMPOSER TEXT NOT NULL DEFAULT '',
                $COLUMN_STARTED_AT INTEGER NOT NULL,
                $COLUMN_ENDED_AT INTEGER NOT NULL,
                $COLUMN_MS_PLAYED INTEGER NOT NULL DEFAULT 0,
                $COLUMN_DURATION_MS INTEGER,
                $COLUMN_COMPLETED INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX idx_sessions_started_at ON $TABLE_SESSIONS ($COLUMN_STARTED_AT)"
        )
        db.execSQL(
            "CREATE INDEX idx_sessions_media_id ON $TABLE_SESSIONS ($COLUMN_MEDIA_ID)"
        )
        db.execSQL(
            "CREATE INDEX idx_sessions_path ON $TABLE_SESSIONS ($COLUMN_PATH)"
        )
        createImportedTables(db)
    }

    /**
     * The imported backup is a small leaderboard (the top plays of every category) instead of
     * every session, so that a backup file stays tiny and can still bring the recap back.
     */
    private fun createImportedTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_IMPORTED_STATS (
                $COLUMN_IMPORTED_KIND TEXT NOT NULL,
                $COLUMN_IMPORTED_KEY TEXT NOT NULL,
                $COLUMN_IMPORTED_LABEL TEXT NOT NULL DEFAULT '',
                $COLUMN_IMPORTED_ARTIST TEXT NOT NULL DEFAULT '',
                $COLUMN_IMPORTED_ALBUM TEXT NOT NULL DEFAULT '',
                $COLUMN_IMPORTED_PLAYS INTEGER NOT NULL DEFAULT 0,
                $COLUMN_IMPORTED_MS_PLAYED INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY ($COLUMN_IMPORTED_KIND, $COLUMN_IMPORTED_KEY)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_IMPORTED_META (
                id INTEGER PRIMARY KEY CHECK (id = 1),
                total_plays INTEGER NOT NULL DEFAULT 0,
                total_ms INTEGER NOT NULL DEFAULT 0,
                exported_at INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            // Keep the existing history and add the music director column.
            db.execSQL(
                "ALTER TABLE $TABLE_SESSIONS ADD COLUMN $COLUMN_COMPOSER TEXT NOT NULL DEFAULT ''"
            )
        }
        if (oldVersion < 3) {
            createImportedTables(db)
        }
        if (oldVersion < 4) {
            // The genre is no longer part of the recap; rebuild the table without it so the
            // saved history stays intact but stops carrying the field.
            db.execSQL("DROP TABLE IF EXISTS ${TABLE_SESSIONS}_new")
            db.execSQL(
                """
                CREATE TABLE ${TABLE_SESSIONS}_new (
                    $COLUMN_UUID TEXT PRIMARY KEY NOT NULL,
                    $COLUMN_MEDIA_ID TEXT,
                    $COLUMN_PATH TEXT,
                    $COLUMN_TITLE TEXT NOT NULL DEFAULT '',
                    $COLUMN_ARTIST TEXT NOT NULL DEFAULT '',
                    $COLUMN_ALBUM TEXT NOT NULL DEFAULT '',
                    $COLUMN_COMPOSER TEXT NOT NULL DEFAULT '',
                    $COLUMN_STARTED_AT INTEGER NOT NULL,
                    $COLUMN_ENDED_AT INTEGER NOT NULL,
                    $COLUMN_MS_PLAYED INTEGER NOT NULL DEFAULT 0,
                    $COLUMN_DURATION_MS INTEGER,
                    $COLUMN_COMPLETED INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                INSERT INTO ${TABLE_SESSIONS}_new (
                    $COLUMN_UUID, $COLUMN_MEDIA_ID, $COLUMN_PATH, $COLUMN_TITLE, $COLUMN_ARTIST,
                    $COLUMN_ALBUM, $COLUMN_COMPOSER, $COLUMN_STARTED_AT, $COLUMN_ENDED_AT,
                    $COLUMN_MS_PLAYED, $COLUMN_DURATION_MS, $COLUMN_COMPLETED
                )
                SELECT
                    $COLUMN_UUID, $COLUMN_MEDIA_ID, $COLUMN_PATH, $COLUMN_TITLE, $COLUMN_ARTIST,
                    $COLUMN_ALBUM, $COLUMN_COMPOSER, $COLUMN_STARTED_AT, $COLUMN_ENDED_AT,
                    $COLUMN_MS_PLAYED, $COLUMN_DURATION_MS, $COLUMN_COMPLETED
                FROM $TABLE_SESSIONS
                """.trimIndent()
            )
            db.execSQL("DROP TABLE $TABLE_SESSIONS")
            db.execSQL("ALTER TABLE ${TABLE_SESSIONS}_new RENAME TO $TABLE_SESSIONS")
            db.execSQL(
                "CREATE INDEX idx_sessions_started_at ON $TABLE_SESSIONS ($COLUMN_STARTED_AT)"
            )
            db.execSQL(
                "CREATE INDEX idx_sessions_media_id ON $TABLE_SESSIONS ($COLUMN_MEDIA_ID)"
            )
            db.execSQL(
                "CREATE INDEX idx_sessions_path ON $TABLE_SESSIONS ($COLUMN_PATH)"
            )
            db.execSQL("DELETE FROM $TABLE_IMPORTED_STATS WHERE $COLUMN_IMPORTED_KIND = 'genre'")
        }
    }

    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Keep whatever the newer version knew; the extra tables are simply ignored.
    }
}
