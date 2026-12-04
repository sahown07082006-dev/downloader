package com.downloader.adapters.api

import com.downloader.core.model.MediaMetadata
import com.downloader.core.model.ResolvedStream
import com.downloader.core.model.UnsupportedPlatformException

/**
 * Routes URLs to the highest-priority matching [MediaPlatformAdapter],
 * while surfacing clear policy-compliant notices for restricted platforms.
 */
class AdapterRegistry(
    adapters: Set<MediaPlatformAdapter>,
) {
    private val orderedAdapters = adapters.sortedBy { it.priority }

    fun findAdapter(url: String): MediaPlatformAdapter? =
        orderedAdapters.firstOrNull { it.canHandle(url) }

    suspend fun extractMetadata(url: String): Result<MediaMetadata> {
        RestrictedPlatformPolicy.check(url)?.let { notice ->
            return Result.failure(notice)
        }
        val adapter = findAdapter(url)
            ?: return Result.failure(
                UnsupportedPlatformException(
                    platformName = "Unknown Source",
                    reason = "No compatible adapter found for this URL. Supported: direct media links, Podcast RSS feeds, and Wikimedia Commons.",
                )
            )
        return adapter.extractMetadata(url)
    }

    suspend fun resolveStream(platformId: String, sourceUrl: String, formatId: String): Result<ResolvedStream> {
        val adapter = orderedAdapters.firstOrNull { it.platformId == platformId }
            ?: findAdapter(sourceUrl)
            ?: return Result.failure(IllegalStateException("Adapter '$platformId' not registered"))
        return adapter.resolveStream(sourceUrl, formatId)
    }
}
