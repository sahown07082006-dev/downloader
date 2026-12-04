package com.downloader.adapters.impl

import com.downloader.adapters.api.MediaPlatformAdapter
import com.downloader.core.model.MediaFormat
import com.downloader.core.model.MediaMetadata
import com.downloader.core.model.ResolvedStream
import com.downloader.core.network.FileNameSanitizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.UUID
import javax.inject.Inject

/**
 * Official MediaWiki API adapter for open-licensed Wikimedia Commons files.
 */
class WikimediaCommonsAdapter @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val directHttpAdapter: DirectHttpAdapter,
) : MediaPlatformAdapter {

    override val platformId: String = "wikimedia_commons"
    override val displayName: String = "Wikimedia Commons"
    override val priority: Int = 20

    private val json = Json { ignoreUnknownKeys = true }

    override fun canHandle(url: String): Boolean {
        val host = runCatching { URI(url).host?.lowercase() }.getOrNull() ?: return false
        return host == "commons.wikimedia.org" && url.contains("/wiki/File:")
    }

    override suspend fun extractMetadata(url: String): Result<MediaMetadata> = withContext(Dispatchers.IO) {
        runCatching {
            val fileTitle = "File:" + url.substringAfter("/wiki/File:").substringBefore('#').substringBefore('?')
            val apiUrl = "https://commons.wikimedia.org/w/api.php".toHttpUrl().newBuilder()
                .addQueryParameter("action", "query")
                .addQueryParameter("titles", fileTitle)
                .addQueryParameter("prop", "imageinfo")
                .addQueryParameter("iiprop", "url|size|mime")
                .addQueryParameter("format", "json")
                .build()

            val req = Request.Builder()
                .url(apiUrl)
                .header("User-Agent", "OpenMediaDownloader/1.0 (Android; compliant open-media client)")
                .build()

            val body = okHttpClient.newCall(req).execute().use { resp ->
                require(resp.isSuccessful) { "HTTP ${resp.code}: ${resp.message}" }
                resp.body?.string() ?: error("Empty Wikimedia API response")
            }

            val root = json.parseToJsonElement(body).jsonObject
            val pages = root["query"]?.jsonObject?.get("pages")?.jsonObject ?: error("Invalid API response")
            val firstPage = pages.values.firstOrNull()?.jsonObject ?: error("File not found")
            val info = firstPage["imageinfo"]?.jsonArray?.firstOrNull()?.jsonObject
                ?: error("No media info available for this file")

            val directUrl = info["url"]?.jsonPrimitive?.content ?: error("No file URL returned")
            val mime = info["mime"]?.jsonPrimitive?.content ?: "application/octet-stream"
            val size = info["size"]?.jsonPrimitive?.longOrNull
            val cleanTitle = FileNameSanitizer.sanitize(fileTitle.removePrefix("File:"))
            val ext = cleanTitle.substringAfterLast('.', mime.substringAfter('/', "bin"))

            MediaMetadata(
                mediaId = UUID.nameUUIDFromBytes(url.toByteArray()).toString(),
                sourceUrl = url,
                platformId = platformId,
                platformDisplayName = displayName,
                title = cleanTitle,
                formats = listOf(
                    MediaFormat(
                        formatId = directUrl,
                        label = "${ext.uppercase()} · Open License",
                        mimeType = mime,
                        extension = ext,
                        fileSizeBytes = size,
                        isAudioOnly = mime.startsWith("audio/"),
                        directUrl = directUrl,
                    )
                ),
            )
        }
    }

    override suspend fun resolveStream(sourceUrl: String, formatId: String): Result<ResolvedStream> {
        return directHttpAdapter.resolveStream(sourceUrl = formatId, formatId = formatId)
    }
}
