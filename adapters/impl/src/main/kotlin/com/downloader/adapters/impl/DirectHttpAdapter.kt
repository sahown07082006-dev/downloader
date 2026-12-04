package com.downloader.adapters.impl

import com.downloader.adapters.api.MediaPlatformAdapter
import com.downloader.core.model.MediaFormat
import com.downloader.core.model.MediaMetadata
import com.downloader.core.model.ResolvedStream
import com.downloader.core.network.FileNameSanitizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.UUID
import javax.inject.Inject

/**
 * Adapter for direct HTTP/HTTPS progressive media URLs (.mp4, .mkv, .mp3, .m4a, etc.).
 * Lowest priority fallback (200) so specialized adapters match first.
 */
class DirectHttpAdapter @Inject constructor(
    private val okHttpClient: OkHttpClient,
) : MediaPlatformAdapter {

    override val platformId: String = "direct_http"
    override val displayName: String = "Direct Media Link"
    override val priority: Int = 200

    override fun canHandle(url: String): Boolean {
        val scheme = runCatching { URI(url).scheme?.lowercase() }.getOrNull()
        return scheme == "http" || scheme == "https"
    }

    override suspend fun extractMetadata(url: String): Result<MediaMetadata> = withContext(Dispatchers.IO) {
        runCatching {
            val headReq = Request.Builder().url(url).head().build()
            okHttpClient.newCall(headReq).execute().use { resp ->
                require(resp.isSuccessful) { "HTTP ${resp.code}: ${resp.message}" }
                val contentType = resp.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase()
                    ?: guessMimeFromUrl(url)
                require(contentType.startsWith("video/") || contentType.startsWith("audio/") || contentType == "application/octet-stream") {
                    "URL does not point to a direct audio/video file (Content-Type: $contentType)"
                }

                val contentLength = resp.header("Content-Length")?.toLongOrNull()
                val dispositionName = FileNameSanitizer.extractFromContentDisposition(resp.header("Content-Disposition"))
                val urlName = FileNameSanitizer.sanitize(URI(url).path.substringAfterLast('/'))
                val fileName = dispositionName ?: urlName
                val extension = fileName.substringAfterLast('.', missingDelimiterValue = mimeToExtension(contentType))
                val isAudio = contentType.startsWith("audio/")

                MediaMetadata(
                    mediaId = UUID.nameUUIDFromBytes(url.toByteArray()).toString(),
                    sourceUrl = url,
                    platformId = platformId,
                    platformDisplayName = displayName,
                    title = fileName,
                    formats = listOf(
                        MediaFormat(
                            formatId = "direct_original",
                            label = "${extension.uppercase()} · Original",
                            mimeType = contentType,
                            extension = extension,
                            fileSizeBytes = contentLength,
                            isAudioOnly = isAudio,
                            directUrl = url,
                        )
                    ),
                )
            }
        }
    }

    override suspend fun resolveStream(sourceUrl: String, formatId: String): Result<ResolvedStream> =
        withContext(Dispatchers.IO) {
            runCatching {
                val headReq = Request.Builder().url(sourceUrl).head().build()
                okHttpClient.newCall(headReq).execute().use { resp ->
                    require(resp.isSuccessful) { "HTTP ${resp.code}: ${resp.message}" }
                    val contentType = resp.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase()
                        ?: guessMimeFromUrl(sourceUrl)
                    val contentLength = resp.header("Content-Length")?.toLongOrNull()
                    val supportsRange = resp.header("Accept-Ranges")?.equals("bytes", ignoreCase = true) == true
                    val eTag = resp.header("ETag")
                    val dispositionName = FileNameSanitizer.extractFromContentDisposition(resp.header("Content-Disposition"))
                    val fileName = dispositionName ?: FileNameSanitizer.sanitize(URI(sourceUrl).path.substringAfterLast('/'))

                    ResolvedStream(
                        url = sourceUrl,
                        mimeType = contentType,
                        fileName = fileName,
                        contentLengthBytes = contentLength,
                        supportsRange = supportsRange,
                        eTag = eTag,
                    )
                }
            }
        }

    private fun guessMimeFromUrl(url: String): String {
        val ext = url.substringBefore('?').substringAfterLast('.', "").lowercase()
        return when (ext) {
            "mp4", "m4v" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "aac" -> "audio/aac"
            "ogg", "opus" -> "audio/ogg"
            "flac" -> "audio/flac"
            "wav" -> "audio/wav"
            else -> "application/octet-stream"
        }
    }

    private fun mimeToExtension(mime: String): String = when (mime) {
        "video/mp4" -> "mp4"
        "video/webm" -> "webm"
        "video/x-matroska" -> "mkv"
        "audio/mpeg" -> "mp3"
        "audio/mp4" -> "m4a"
        "audio/ogg" -> "ogg"
        "audio/flac" -> "flac"
        else -> "bin"
    }
}
