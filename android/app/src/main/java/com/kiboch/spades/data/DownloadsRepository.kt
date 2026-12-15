package com.kiboch.spades.data

import android.content.Context
import android.net.Uri
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class DownloadsRepository(private val context: Context) {
    private val dao = SpadesDatabase.get(context).downloads()
    val items: Flow<List<DownloadEntity>> = dao.observeAll()
    private val work = WorkManager.getInstance(context)

    suspend fun enqueue(url: String, preview: MediaPreview, choice: MediaChoice, hyper: Boolean = false, saveTreeUri: String? = null) {
        val id = UUID.randomUUID().toString()
        val downloadUrl = if (choice.kind == "image") preview.thumbnail ?: url else url
        dao.upsert(DownloadEntity(id, downloadUrl, preview.title, preview.thumbnail, choice.sourceFormat ?: choice.id, choice.label,
            when (choice.kind) {
                "audio" -> audioMime(choice.extension)
                "image" -> imageMime(choice.extension)
                else -> "video/${choice.extension}"
            },
            needsMux = choice.video && !choice.audio, hyper = hyper))
        val input = Data.Builder()
            .putString(NativeDownloadWorker.KEY_ID, id)
            .putString(NativeDownloadWorker.KEY_URL, downloadUrl)
            .putString(NativeDownloadWorker.KEY_FORMAT, choice.sourceFormat ?: choice.id)
            .putString(NativeDownloadWorker.KEY_TITLE, preview.title)
            .putString(NativeDownloadWorker.KEY_KIND, choice.kind)
            .putBoolean(NativeDownloadWorker.KEY_MUX, choice.video && !choice.audio)
            .putString(NativeDownloadWorker.KEY_EXT, choice.extension)
            .putInt(NativeDownloadWorker.KEY_AUDIO_BITRATE, choice.bitrateKbps)
            .putString(NativeDownloadWorker.KEY_TREE_URI, saveTreeUri)
            .putBoolean(NativeDownloadWorker.KEY_HYPER, hyper)
            .build()
        schedule(id, input)
    }

    suspend fun remove(id: String) {
        work.cancelAllWorkByTag(id)
        val item = dao.findById(id)
        item?.savedUri?.let { uri -> context.contentResolver.delete(Uri.parse(uri), null, null) }
        dao.delete(id)
    }

    suspend fun retry(item: DownloadEntity) {
        dao.updateState(item.id, "queued", 0, error = null)
        val kind = when {
            item.mimeType.startsWith("audio/") -> "audio"
            item.mimeType.startsWith("image/") -> "image"
            else -> "video"
        }
        val extension = if (kind == "video") "mp4" else extensionFor(item.mimeType)
        if (kind == "video") dao.updateMimeType(item.id, "video/mp4")
        val input = Data.Builder()
            .putString(NativeDownloadWorker.KEY_ID, item.id)
            .putString(NativeDownloadWorker.KEY_URL, item.sourceUrl)
            .putString(NativeDownloadWorker.KEY_FORMAT, item.selectedFormatId)
            .putString(NativeDownloadWorker.KEY_TITLE, item.title)
            .putString(NativeDownloadWorker.KEY_KIND, kind)
            .putBoolean(NativeDownloadWorker.KEY_MUX, item.needsMux)
            .putString(NativeDownloadWorker.KEY_EXT, extension)
            .putInt(NativeDownloadWorker.KEY_AUDIO_BITRATE, Regex("(\\d+) kbps", RegexOption.IGNORE_CASE).find(item.quality)?.groupValues?.get(1)?.toIntOrNull() ?: 192)
            .putString(NativeDownloadWorker.KEY_TREE_URI, context.getSharedPreferences("spades_appearance", Context.MODE_PRIVATE).getString("saveTreeUri", null))
            .putBoolean(NativeDownloadWorker.KEY_HYPER, item.hyper)
            .build()
        schedule(item.id, input)
    }

    suspend fun cancel(id: String) {
        work.cancelAllWorkByTag(id)
        dao.updateState(id, "cancelled", 0)
    }

    /** Remove SPADES download records and files, cancelling its work first. */
    suspend fun clearAllData(): Int = withContext(Dispatchers.IO) {
        work.cancelAllWorkByTag("spades-download").result.get()
        val deadline = android.os.SystemClock.elapsedRealtime() + 20_000L
        while (true) {
            val active = work.getWorkInfosByTag("spades-download").get().any { !it.state.isFinished }
            if (!active) break
            check(android.os.SystemClock.elapsedRealtime() < deadline) { "Timed out waiting for downloads to stop" }
            delay(200)
        }
        val rows = dao.all()
        rows.forEach { item ->
            item.savedUri?.let { saved -> context.contentResolver.delete(Uri.parse(saved), null, null) }
        }
        dao.deleteAll()
        context.cacheDir.listFiles().orEmpty().forEach { entry ->
            check(entry.deleteRecursively() || !entry.exists()) { "Could not remove cached app data" }
        }
        context.externalCacheDir?.listFiles().orEmpty().forEach { entry ->
            check(entry.deleteRecursively() || !entry.exists()) { "Could not remove external cached app data" }
        }
        rows.size
    }

    /** Clear SPADES app cache, retaining temp files owned by queued/running workers. */
    suspend fun clearTemporaryCache(): Long = withContext(Dispatchers.IO) {
        val activeIds = runCatching {
            work.getWorkInfosByTag("spades-download").get()
                .filter { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED }
                .flatMap { info -> info.tags.filter { it != "spades-download" } }
                .toSet()
        }.getOrNull()
        var bytesRemoved = 0L
        fun size(file: File): Long = if (file.isFile) file.length() else file.listFiles()?.sumOf(::size) ?: 0L
        fun delete(file: File) {
            val size = size(file)
            if (runCatching { file.deleteRecursively() }.getOrDefault(false)) bytesRemoved += size
        }

        val cache = context.cacheDir
        cache.listFiles().orEmpty().forEach { entry ->
            if (entry.name != "spades-downloads") delete(entry)
        }
        val downloadCache = File(cache, "spades-downloads")
        if (activeIds != null) {
            downloadCache.listFiles().orEmpty().forEach { file ->
                if (activeIds.none { id -> file.name.startsWith(id) }) delete(file)
            }
        }
        context.externalCacheDir?.let { external ->
            external.listFiles().orEmpty().forEach(::delete)
        }
        bytesRemoved
    }

    private fun schedule(id: String, input: Data) {
        val request = OneTimeWorkRequestBuilder<NativeDownloadWorker>()
            .setInputData(input)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .addTag("spades-download")
            .addTag(id)
            .build()
        work.enqueue(request)
    }

    private fun audioMime(extension: String) = when (extension.lowercase()) {
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "webm" -> "audio/webm"
        "ogg", "opus" -> "audio/ogg"
        "wav" -> "audio/wav"
        "flac" -> "audio/flac"
        else -> "audio/$extension"
    }

    private fun imageMime(extension: String) = when (extension.lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "bmp" -> "image/bmp"
        "avif" -> "image/avif"
        else -> "image/$extension"
    }

    private fun extensionFor(mime: String) = when (mime.lowercase()) {
        "audio/mpeg" -> "mp3"
        "audio/mp4" -> "m4a"
        "audio/ogg" -> "ogg"
        "video/quicktime" -> "mov"
        "image/jpeg" -> "jpg"
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        "image/bmp" -> "bmp"
        "image/avif" -> "avif"
        else -> mime.substringAfter('/')
    }
}
