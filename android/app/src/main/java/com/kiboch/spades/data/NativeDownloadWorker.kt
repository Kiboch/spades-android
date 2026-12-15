package com.kiboch.spades.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.DocumentsContract
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.TimeUnit
import java.util.UUID

class NativeDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val dao = SpadesDatabase.get(context).downloads()

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val id = inputData.getString(KEY_ID) ?: return@withContext Result.failure()
        val url = inputData.getString(KEY_URL) ?: return@withContext Result.failure()
        val format = inputData.getString(KEY_FORMAT) ?: return@withContext Result.failure()
        val title = inputData.getString(KEY_TITLE) ?: "Video"
        val kind = inputData.getString(KEY_KIND) ?: "video"
        val needsMux = inputData.getBoolean(KEY_MUX, false)
        val hyper = inputData.getBoolean(KEY_HYPER, false)
        val extension = if (kind == "video") "mp4" else inputData.getString(KEY_EXT) ?: "mp4"
        setForeground(notification("Preparing your download", title))
        dao.updateState(id, "downloading", 0)
        val dir = File(applicationContext.cacheDir, "spades-downloads").apply { mkdirs() }
        val videoStem = File(dir, "$id-video")
        val audioStem = File(dir, "$id-audio")
        val output = File(dir, "$id.$extension")
        var pendingUri: Uri? = null
        try {
            val extractor = Extractor(applicationContext)
            val progressFile = File(dir, "$id-progress.txt")
            val source = if (kind == "image") downloadImage(id, url, output) else {
                val firstPath = downloadPartWithProgress(
                    id, extractor, url, format,
                    when (kind) {
                        "video" -> videoStem.absolutePath
                        "audio" -> audioStem.absolutePath
                        else -> File(dir, id).absolutePath
                    },
                    progressFile, 0, if (needsMux) 60 else 94, hyper,
                )
                when (kind) {
                    "audio" -> convertAudio(File(firstPath), output, extension, inputData.getInt(KEY_AUDIO_BITRATE, 192))
                    else -> {
                        val audioFile = if (needsMux) {
                            val audioPath = downloadPartWithProgress(
                                id, extractor, url, "bestaudio/best", audioStem.absolutePath,
                                progressFile, 60, 28, hyper,
                            )
                            dao.updateState(id, "downloading", 90)
                            setProgress(androidx.work.Data.Builder().putInt("progress", 90).build())
                            File(audioPath)
                        } else null
                        makeMp4(File(firstPath), audioFile, output)
                    }
                }
            }

            dao.updateState(id, "downloading", 96)
            setProgress(androidx.work.Data.Builder().putInt("progress", 96).build())
            setForeground(notification("Saving file", title))
            pendingUri = saveToMediaStore(source, title, extension, mimeType(kind, extension), inputData.getString(KEY_TREE_URI))
            dao.updateState(id, "completed", 100, uri = pendingUri.toString())
            notifyDownloadComplete(id, title)
            source.delete(); output.delete(); clearWorkerFiles(dir, id)
            Result.success()
        } catch (e: CancellationException) {
            pendingUri?.let { runCatching { applicationContext.contentResolver.delete(it, null, null) } }
            clearWorkerFiles(dir, id)
            throw e
        } catch (e: Exception) {
            pendingUri?.let { runCatching { applicationContext.contentResolver.delete(it, null, null) } }
            clearWorkerFiles(dir, id)
            val message = (e.message ?: "Download failed").take(180)
            dao.updateState(id, "failed", 0, error = message)
            Result.failure(androidx.work.Data.Builder().putString("error", message).build())
        }
    }

    private suspend fun downloadImage(id: String, url: String, destination: File): File {
        val client = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
        val request = Request.Builder().url(url).header("Accept", "image/*").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("Image download failed with HTTP ${response.code}.")
            val contentType = response.header("Content-Type").orEmpty().substringBefore(';').trim().lowercase()
            if (!contentType.startsWith("image/") || contentType == "image/svg+xml") error("The link did not return a supported image.")
            val body = response.body
            val total = body.contentLength()
            var lastNotificationAt = 0L
            body.byteStream().buffered().use { input -> destination.outputStream().buffered().use { output ->
                val buffer = ByteArray(128 * 1024)
                var copied = 0L
                var lastUpdate = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    copied += count
                    val now = System.currentTimeMillis()
                    if (total > 0 && now - lastUpdate >= 250) {
                        val percent = (copied * 94 / total).toInt().coerceIn(0, 94)
                        dao.updateState(id, "downloading", percent)
                        setProgress(androidx.work.Data.Builder().putInt("progress", percent).build())
                        if (now - lastNotificationAt >= 900) {
                            setForeground(notification("Downloading image", titleFromInput(), percent))
                            lastNotificationAt = now
                        }
                        lastUpdate = now
                    }
                }
            } }
        }
        if (destination.length() == 0L) error("The image file was empty.")
        return destination
    }

    private fun titleFromInput() = inputData.getString(KEY_TITLE) ?: "Media"

    private fun convertAudio(source: File, destination: File, format: String, targetBitrateKbps: Int): File {
        val wav = format.equals("wav", ignoreCase = true)
        require(wav || format.equals("mp3", ignoreCase = true)) { "Choose MP3 or WAV for audio." }
        if (!source.exists() || source.length() == 0L) error("The downloaded audio source is empty.")
        destination.delete()
        val codec = if (wav) "pcm_s16le" else "libmp3lame"
        val bitrate = if (wav) "" else "-b:a ${targetBitrateKbps.coerceIn(64, 320)}k"
        val muxer = if (wav) "wav" else "mp3"
        val inputPath = source.absolutePath.replace("'", "'\\''")
        val outputPath = destination.absolutePath.replace("'", "'\\''")
        val command = "-hide_banner -nostdin -y -i '$inputPath' -map 0:a:0 -vn -sn -dn -c:a $codec $bitrate -f $muxer '$outputPath'"
        val session = FFmpegKit.execute(command)
        if (!ReturnCode.isSuccess(session.returnCode) || !destination.exists() || destination.length() == 0L) {
            val details = session.allLogsAsString.orEmpty().lineSequence().filter(String::isNotBlank).toList().takeLast(3).joinToString(" ").take(150)
            android.util.Log.e("SpadesAudio", "FFmpeg audio conversion failed (${session.returnCode}): $details")
            error("Could not convert audio to ${format.uppercase()} (${session.returnCode}). $details")
        }
        if (!wav && destination.length() > source.length() * 3L) {
            android.util.Log.w("SpadesAudio", "MP3 output is substantially larger than its source audio; requested bitrate=$targetBitrateKbps kbps")
        }
        source.delete()
        return destination
    }

    private fun makeMp4(video: File, separateAudio: File?, destination: File): File {
        val videoInput = video.absolutePath.replace("'", "'\\''")
        val outputPath = destination.absolutePath.replace("'", "'\\''")
        val command = buildString {
            append("-y -i '").append(videoInput).append("' ")
            if (separateAudio != null) {
                val audioInput = separateAudio.absolutePath.replace("'", "'\\''")
                append("-i '").append(audioInput).append("' ")
                append("-map 0:v:0 -map 1:a:0 ")
            } else {
                append("-map 0:v:0 -map 0:a? ")
            }
            append("-c copy -movflags +faststart -f mp4 '").append(outputPath).append("'")
        }
        var session = FFmpegKit.execute(command)
        if (!ReturnCode.isSuccess(session.returnCode) || destination.length() == 0L) {
            destination.delete()
            val aacFallback = command.replace("-c copy", "-c:v copy -c:a aac -b:a 192k")
            session = FFmpegKit.execute(aacFallback)
        }
        if (!ReturnCode.isSuccess(session.returnCode) || !destination.exists() || destination.length() == 0L) {
            destination.delete()
            error("Could not save this source as MP4. Try another available video quality.")
        }
        video.delete()
        separateAudio?.delete()
        return destination
    }

    private fun mimeType(kind: String, extension: String): String = when (kind to extension.lowercase()) {
        "audio" to "mp3" -> "audio/mpeg"
        "audio" to "m4a" -> "audio/mp4"
        "audio" to "webm" -> "audio/webm"
        "audio" to "ogg", "audio" to "opus" -> "audio/ogg"
        "audio" to "wav" -> "audio/wav"
        "audio" to "flac" -> "audio/flac"
        "image" to "jpg", "image" to "jpeg" -> "image/jpeg"
        "image" to "png" -> "image/png"
        "image" to "webp" -> "image/webp"
        "image" to "gif" -> "image/gif"
        "image" to "bmp" -> "image/bmp"
        "image" to "avif" -> "image/avif"
        else -> if (kind == "audio") "audio/$extension" else "video/$extension"
    }

    private fun notifyDownloadComplete(id: String, title: String) {
        runCatching {
            val manager = applicationContext.getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(COMPLETE_CHANNEL) == null) {
                val sound = Uri.parse("android.resource://${applicationContext.packageName}/${com.kiboch.spades.R.raw.spades_download_complete}")
                val audio = android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                manager.createNotificationChannel(NotificationChannel(COMPLETE_CHANNEL, "Download complete", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "A short tone and vibration when a SPADES download finishes"
                    setSound(sound, audio)
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0, 160, 90, 220)
                })
            }
            runCatching {
                val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    applicationContext.getSystemService(android.os.VibratorManager::class.java)?.defaultVibrator
                } else applicationContext.getSystemService(android.os.Vibrator::class.java)
                if (vibrator?.hasVibrator() == true) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        vibrator.vibrate(android.os.VibrationEffect.createWaveform(longArrayOf(0, 160, 90, 220), -1))
                    } else @Suppress("DEPRECATION") vibrator.vibrate(longArrayOf(0, 160, 90, 220), -1)
                }
            }.onFailure { android.util.Log.w("SpadesDownload", "Could not trigger completion vibration", it) }
            val notification = NotificationCompat.Builder(applicationContext, COMPLETE_CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("Download complete")
                .setContentText(title.take(80))
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .build()
            manager.notify(id.hashCode() xor 0x4D2, notification)
        }.onFailure { android.util.Log.e("SpadesDownload", "Could not post the completed-download notification", it) }
    }
    private suspend fun downloadPartWithProgress(
        id: String,
        extractor: Extractor,
        url: String,
        format: String,
        outputStem: String,
        progressFile: File,
        rangeStart: Int,
        rangeSize: Int,
        hyper: Boolean,
    ): String = coroutineScope {
        progressFile.delete()
        val task = async(Dispatchers.IO) {
            extractor.downloadPart(url, format, outputStem, progressFile.absolutePath, hyper)
        }
        var lastProgress = -1
        var lastNotificationAt = 0L
        try {
            while (task.isActive) {
                val partProgress = runCatching { progressFile.readText().trim().toIntOrNull() }.getOrNull()
                if (partProgress != null) {
                    val overall = rangeStart + rangeSize * partProgress.coerceIn(0, 100) / 100
                    if (overall > lastProgress) {
                        dao.updateState(id, "downloading", overall)
                        setProgress(androidx.work.Data.Builder().putInt("progress", overall).build())
                        val now = System.currentTimeMillis()
                        if (now - lastNotificationAt >= 900) {
                            setForeground(notification(if (hyper) "Hyper download" else "Downloading", inputData.getString(KEY_TITLE) ?: "Media", overall))
                            lastNotificationAt = now
                        }
                        lastProgress = overall
                    }
                }
                delay(350)
            }
            val result = task.await()
            val endProgress = rangeStart + rangeSize
            dao.updateState(id, "downloading", endProgress)
            setProgress(androidx.work.Data.Builder().putInt("progress", endProgress).build())
            result
        } finally {
            progressFile.delete()
            File(progressFile.absolutePath + ".tmp").delete()
        }
    }
    private suspend fun saveToMediaStore(source: File, title: String, ext: String, mime: String, treeUriValue: String?): Uri = withContext(Dispatchers.IO) {
        val displayName = "${safeName(title)}.$ext"
        val treeUri = treeUriValue?.let(Uri::parse)
        if (treeUri != null) {
            val parent = DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
            val uri = DocumentsContract.createDocument(applicationContext.contentResolver, parent, mime, displayName)
                ?: error("Android couldn't create the file in the selected folder.")
            try {
                applicationContext.contentResolver.openOutputStream(uri, "w")!!.use { out -> FileInputStream(source).use { it.copyTo(out, 256 * 1024) } }
                return@withContext uri
            } catch (e: Exception) {
                applicationContext.contentResolver.delete(uri, null, null)
                throw e
            }
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/SPADES")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        val collection = if (Build.VERSION.SDK_INT >= 29) MediaStore.Downloads.EXTERNAL_CONTENT_URI else MediaStore.Files.getContentUri("external")
        val uri = applicationContext.contentResolver.insert(collection, values) ?: error("Android couldn't create the download file.")
        try {
            applicationContext.contentResolver.openOutputStream(uri, "w")!!.use { out -> FileInputStream(source).use { it.copyTo(out, 256 * 1024) } }
            if (Build.VERSION.SDK_INT >= 29) {
                val ready = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                applicationContext.contentResolver.update(uri, ready, null, null)
            }
            uri
        } catch (e: Exception) {
            applicationContext.contentResolver.delete(uri, null, null)
            throw e
        }
    }

    private fun safeName(value: String) = value.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().take(100).ifBlank { "SPADES video" }

    private fun clearWorkerFiles(directory: File, id: String) {
        directory.listFiles()?.filter { it.name.startsWith(id) }?.forEach { it.delete() }
    }

    private fun notification(line: String, title: String, progress: Int? = null): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "SPADES downloads", NotificationManager.IMPORTANCE_LOW))
        val content = "$line - ${title.take(60)}"
        val notification: Notification = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("SPADES")
            .setContentText(content)
            .setProgress(100, progress?.coerceIn(0, 100) ?: 0, progress == null)
            .setOngoing(true).setOnlyAlertOnce(true).build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(id.hashCode(), notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(id.hashCode(), notification)
    }

    companion object {
        const val KEY_ID = "id"; const val KEY_URL = "url"; const val KEY_FORMAT = "format"
        const val KEY_TITLE = "title"; const val KEY_KIND = "kind"; const val KEY_MUX = "mux"; const val KEY_EXT = "ext"; const val KEY_HYPER = "hyper"; const val KEY_AUDIO_BITRATE = "audio_bitrate"; const val KEY_TREE_URI = "tree_uri"
        private const val CHANNEL = "spades_downloads"
        // Notification channel sound settings are immutable after the first creation.
        // The v2 id ensures existing installs receive the configured completion tone.
        private const val COMPLETE_CHANNEL = "spades_download_complete_v4"
    }
}
