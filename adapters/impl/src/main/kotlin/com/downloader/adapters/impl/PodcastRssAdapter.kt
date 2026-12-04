package com.downloader.adapters.impl

import android.util.Xml
import com.downloader.adapters.api.MediaPlatformAdapter
import com.downloader.core.model.MediaFormat
import com.downloader.core.model.MediaMetadata
import com.downloader.core.model.ResolvedStream
import com.downloader.core.network.FileNameSanitizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.util.UUID
import javax.inject.Inject

/**
 * Parses standard RSS 2.0 Podcast feeds and exposes episode <enclosure> media URLs.
 */
class PodcastRssAdapter @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val directHttpAdapter: DirectHttpAdapter,
) : MediaPlatformAdapter {

    override val platformId: String = "podcast_rss"
    override val displayName: String = "Podcast RSS"
    override val priority: Int = 50

    override fun canHandle(url: String): Boolean {
        val lower = url.lowercase()
        return lower.endsWith(".rss") || lower.endsWith(".xml") || lower.contains("/feed") || lower.contains("rss")
    }

    override suspend fun extractMetadata(url: String): Result<MediaMetadata> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url(url).get().build()
            val xmlBody = okHttpClient.newCall(req).execute().use { resp ->
                require(resp.isSuccessful) { "HTTP ${resp.code}: ${resp.message}" }
                resp.body?.string() ?: error("Empty RSS feed response")
            }

            val parsed = parseRss(xmlBody)
            require(parsed.formats.isNotEmpty()) { "No downloadable <enclosure> episodes found in RSS feed" }

            MediaMetadata(
                mediaId = UUID.nameUUIDFromBytes(url.toByteArray()).toString(),
                sourceUrl = url,
                platformId = platformId,
                platformDisplayName = displayName,
                title = parsed.channelTitle.ifBlank { "Podcast Feed" },
                formats = parsed.formats,
            )
        }
    }

    override suspend fun resolveStream(sourceUrl: String, formatId: String): Result<ResolvedStream> {
        // formatId stores the enclosure URL directly for RSS episodes
        return directHttpAdapter.resolveStream(sourceUrl = formatId, formatId = formatId)
    }

    private data class ParsedFeed(val channelTitle: String, val formats: List<MediaFormat>)

    private fun parseRss(xml: String): ParsedFeed {
        val parser = Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            setInput(StringReader(xml))
        }
        var channelTitle = ""
        var currentItemTitle = ""
        var inItem = false
        val formats = mutableListOf<MediaFormat>()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT && formats.size < 25) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name.lowercase()) {
                    "item" -> {
                        inItem = true
                        currentItemTitle = ""
                    }
                    "title" -> {
                        val text = runCatching { parser.nextText().trim() }.getOrDefault("")
                        if (inItem) currentItemTitle = text else if (channelTitle.isBlank()) channelTitle = text
                    }
                    "enclosure" -> if (inItem) {
                        val enclosureUrl = parser.getAttributeValue(null, "url").orEmpty()
                        val mime = parser.getAttributeValue(null, "type") ?: "audio/mpeg"
                        val length = parser.getAttributeValue(null, "length")?.toLongOrNull()
                        if (enclosureUrl.isNotBlank()) {
                            val ext = mime.substringAfter('/', "mp3").substringBefore(';')
                            val safeLabel = FileNameSanitizer.sanitize(currentItemTitle.ifBlank { "Episode ${formats.size + 1}" })
                            formats += MediaFormat(
                                formatId = enclosureUrl,
                                label = safeLabel,
                                mimeType = mime,
                                extension = ext,
                                fileSizeBytes = length,
                                isAudioOnly = mime.startsWith("audio/"),
                                directUrl = enclosureUrl,
                            )
                        }
                    }
                }
                XmlPullParser.END_TAG -> if (parser.name.equals("item", ignoreCase = true)) {
                    inItem = false
                }
            }
            event = parser.next()
        }
        return ParsedFeed(channelTitle = channelTitle, formats = formats)
    }
}
