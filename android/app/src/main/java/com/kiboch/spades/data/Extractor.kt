package com.kiboch.spades.data

import android.content.Context
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class MediaChoice(
    val id: String,
    val label: String,
    val extension: String,
    val kind: String,
    val video: Boolean,
    val audio: Boolean,
    val size: Long,
    val sourceFormat: String? = null,
    val bitrateKbps: Int = 0,
)

data class MediaPreview(
    val title: String,
    val thumbnail: String?,
    val duration: Long?,
    val choices: List<MediaChoice>,
)

class Extractor(private val context: Context) {
    suspend fun resolve(url: String): MediaPreview = withContext(Dispatchers.IO) {
        val uri = android.net.Uri.parse(url)
        val extension = uri.lastPathSegment?.substringAfterLast('.', "")?.lowercase().orEmpty()
        val imageMime = when (extension) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "bmp" -> "image/bmp"
            "avif" -> "image/avif"
            else -> null
        }
        if (imageMime != null && uri.scheme == "https") {
            val name = uri.lastPathSegment?.substringBeforeLast('.')?.replace('_', ' ')?.take(120).orEmpty().ifBlank { "Image" }
            return@withContext MediaPreview(name, url, null, listOf(MediaChoice(
                id = "direct-image", label = "${extension.uppercase()} image", extension = extension,
                kind = "image", video = false, audio = false, size = 0,
            )))
        }
        val raw = pythonModule().callAttr("extract", url).toString()
        val obj = JSONObject(raw)
        val thumbnail = obj.optString("thumbnail").ifBlank { null }
        val rows = obj.optJSONArray("formats")
        if (rows == null || rows.length() == 0) {
            val imageUrl = thumbnail ?: error("This link has no downloadable formats.")
            val ext = android.net.Uri.parse(imageUrl).lastPathSegment?.substringAfterLast('.', "")?.lowercase()
                ?.takeIf { it in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "avif") } ?: "jpg"
            return@withContext MediaPreview(obj.optString("title", "Image"), imageUrl, null, listOf(MediaChoice(
                id = "thumbnail-image", label = "Thumbnail image", extension = ext, kind = "image",
                video = false, audio = false, size = 0,
            )))
        }
        val choices = buildList {
            for (i in 0 until rows.length()) {
                val f = rows.getJSONObject(i)
                val sourceId = f.getString("id")
                val kind = f.optString("kind", "video")
                val sourceAudioFormat = f.optString("sourceFormat").takeIf { it.isNotBlank() }
                if (kind == "audio" && sourceAudioFormat != null) {
                    val targetKbps = f.optInt("targetBitrate")
                    val extension = f.optString("ext", "mp3")
                    add(MediaChoice(
                        id = "$sourceId-output-$extension-$targetKbps",
                        label = f.optString("label", if (extension == "wav") "WAV · lossless" else "MP3 · $targetKbps kbps"),
                        extension = extension, kind = "audio", video = false, audio = true,
                        size = f.optLong("size"), sourceFormat = sourceAudioFormat, bitrateKbps = targetKbps,
                    ))
                } else add(MediaChoice(
                    id = sourceId,
                    label = f.optString("label", "Original"),
                    extension = if (kind == "video") "mp4" else f.optString("ext", "mp4"),
                    kind = kind,
                    video = f.optBoolean("video"),
                    audio = f.optBoolean("audio"),
                    size = f.optLong("size"),
                    sourceFormat = sourceAudioFormat,
                    bitrateKbps = if (kind == "video") f.optInt("bitrate").coerceAtLeast(0) else 0,
                ))
            }
        }.toMutableList()
        if (!thumbnail.isNullOrBlank()) {
            val ext = android.net.Uri.parse(thumbnail).lastPathSegment?.substringAfterLast('.', "")?.lowercase()
                ?.takeIf { it in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "avif") } ?: "jpg"
            choices.add(MediaChoice(id = "thumbnail-image", label = "Thumbnail image", extension = ext,
                kind = "image", video = false, audio = false, size = 0))
        }
        MediaPreview(obj.optString("title", "Video"), thumbnail,
            obj.optLong("duration").takeIf { it > 0 }, choices)
    }

    fun warmUp() { pythonModule() }

    fun downloadPart(url: String, format: String, outputStem: String, progressFile: String, hyper: Boolean): String =
        pythonModule().callAttr("download_part", url, format, outputStem, progressFile, hyper).toString()

    private fun pythonModule() = synchronized(PYTHON_LOCK) {
        if (!Python.isStarted()) Python.start(AndroidPlatform(context.applicationContext))
        Python.getInstance().getModule("spades_extractor")
    }

    private companion object { val PYTHON_LOCK = Any() }
}
