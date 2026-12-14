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

package org.akanework.gramophone.ui.fragments

import android.app.Activity
import android.content.ContentUris
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.google.android.material.appbar.MaterialToolbar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.akanework.gramophone.BuildConfig
import org.akanework.gramophone.R
import org.akanework.gramophone.logic.gramophoneApplication
import org.akanework.gramophone.logic.metadata.TagManager
import org.akanework.gramophone.logic.recap.RecapRepository
import org.akanework.gramophone.logic.recap.ResolvedSong
import org.akanework.gramophone.logic.toMediaStoreId
import org.akanework.gramophone.logic.ui.BaseActivity
import org.json.JSONArray
import org.json.JSONObject
import org.nift4.mediastorecompat.MediaStoreCompat
import java.io.File

/**
 * Debug-only batch metadata fix.
 *
 * Reads `fix.json` from the app's private files directory, applies every entry with the same
 * [TagManager] code path the editor uses, and never deletes anything. Only the fields present in
 * the file are changed; genre, track number, disc number, comment and artwork stay as they are.
 */
class BatchTagFixActivity : BaseActivity() {

    private lateinit var summary: TextView
    private lateinit var apply: Button
    private lateinit var progress: ProgressBar
    private lateinit var log: TextView
    private var entries: List<BatchFixEntry> = emptyList()
    private var busy = false

    private val writeRequest: ActivityResultLauncher<IntentSenderRequest> =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                performApply()
            } else {
                busy = false
                setBusy(false)
                appendLog(getString(R.string.batch_tag_fix_denied))
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!BuildConfig.DEBUG) {
            finish()
            return
        }
        setContentView(R.layout.activity_batch_tag_fix)
        findViewById<MaterialToolbar>(R.id.topAppBar).setNavigationOnClickListener { finish() }
        summary = findViewById(R.id.summary)
        apply = findViewById(R.id.apply)
        progress = findViewById(R.id.progress)
        log = findViewById(R.id.log)

        entries = loadEntries()
        apply.setOnClickListener { onApplyClicked() }
        if (entries.isEmpty()) {
            summary.text = getString(R.string.batch_tag_fix_no_file)
            apply.isEnabled = false
        } else {
            summary.text = getString(R.string.batch_tag_fix_count, entries.size)
            for (entry in entries.take(10)) {
                appendLog("${entry.id}  ${entry.title.orEmpty()} — ${entry.artist.orEmpty()}")
            }
            if (entries.size > 10) {
                appendLog(getString(R.string.batch_tag_fix_more, entries.size - 10))
            }
        }
    }

    private fun loadEntries(): List<BatchFixEntry> {
        val file = File(filesDir, "fix.json")
        if (!file.exists()) return emptyList()
        return try {
            val array = JSONArray(file.readText())
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val id = item.optLong("id", -1L)
                if (id <= 0L) return@mapNotNull null
                BatchFixEntry(
                    id = id,
                    title = item.optStringOrNull("title"),
                    artist = item.optStringOrNull("artist"),
                    album = item.optStringOrNull("album"),
                    composer = item.optStringOrNull("composer"),
                    year = item.optStringOrNull("year"),
                )
            }
        } catch (e: Exception) {
            appendLog("fix.json: ${e.message}")
            emptyList()
        }
    }

    private fun onApplyClicked() {
        if (busy || entries.isEmpty()) return
        busy = true
        setBusy(true)
        lifecycleScope.launch {
            val tokens = withContext(Dispatchers.IO) {
                entries.mapNotNull { entry ->
                    runCatching {
                        MediaStoreCompat.needRequestBytesWrite(this@BatchTagFixActivity, uriOf(entry.id))
                    }.getOrNull()
                }
            }
            if (tokens.isEmpty()) {
                performApply()
                return@launch
            }
            try {
                val pendingIntent = MediaStoreCompat.createWriteRequest(
                    this@BatchTagFixActivity, tokens
                )
                writeRequest.launch(
                    IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                )
            } catch (e: Exception) {
                busy = false
                setBusy(false)
                appendLog(getString(R.string.batch_tag_fix_failed, e.message.orEmpty()))
            }
        }
    }

    private fun performApply() {
        lifecycleScope.launch {
            appendLog(getString(R.string.batch_tag_fix_started, entries.size))
            var updated = 0
            var failed = 0
            entries.forEachIndexed { index, entry ->
                val patch = TagManager.SongMetadataPatch(
                    title = entry.title,
                    artist = entry.artist,
                    album = entry.album,
                    composer = entry.composer,
                    year = entry.year,
                )
                val result = TagManager.writePartial(
                    this@BatchTagFixActivity, uriOf(entry.id), null, patch
                )
                if (result.isSuccess) {
                    updated++
                } else {
                    failed++
                    appendLog("${entry.id}: ${result.exceptionOrNull()?.message.orEmpty()}")
                }
                if (index % 10 == 0 || index == entries.lastIndex) {
                    progress.progress = index + 1
                    appendLog(getString(R.string.batch_tag_fix_progress, index + 1, entries.size))
                }
            }
            appendLog(getString(R.string.batch_tag_fix_done, updated, failed))
            appendLog(getString(R.string.batch_tag_fix_refreshing))
            refreshLibraryAndRecap()
            busy = false
            setBusy(false)
        }
    }

    /**
     * Reloads the library and rewrites the stored recap snapshots, so the history (and the
     * exported backup) use the corrected names too.
     */
    private suspend fun refreshLibraryAndRecap() {
        withContext(Dispatchers.IO) {
            runCatching { gramophoneApplication.reader.refresh() }
            val idMap = runCatching {
                gramophoneApplication.reader.idMapFlow.first()
            }.getOrDefault(emptyMap())
            if (idMap.isEmpty()) return@withContext
            runCatching {
                RecapRepository(this@BatchTagFixActivity).use { repository ->
                    repository.refreshMetadata { mediaId ->
                        val id = mediaId?.toMediaStoreId() ?: return@refreshMetadata null
                        val item = idMap[id] ?: return@refreshMetadata null
                        val metadata = item.mediaMetadata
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
            }
        }
    }

    private fun uriOf(id: Long): Uri =
        ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)

    private fun setBusy(value: Boolean) {
        apply.isEnabled = !value
        progress.visibility = if (value) View.VISIBLE else View.GONE
        if (value) progress.max = entries.size
    }

    private fun appendLog(text: String) {
        log.append(text)
        log.append("\n")
    }

    data class BatchFixEntry(
        val id: Long,
        val title: String?,
        val artist: String?,
        val album: String?,
        val composer: String?,
        val year: String?,
    )
}

private fun JSONObject.optStringOrNull(key: String): String? {
    if (!has(key) || isNull(key)) return null
    return optString(key).takeIf { it.isNotBlank() }
}
