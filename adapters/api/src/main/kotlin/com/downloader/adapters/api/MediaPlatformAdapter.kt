package com.downloader.adapters.api

import com.downloader.core.model.MediaMetadata
import com.downloader.core.model.ResolvedStream

/**
 * Contract for each compliant media source adapter.
 * Every supported platform or protocol implements this interface independently.
 */
interface MediaPlatformAdapter {
    val platformId: String
    val displayName: String
    val priority: Int get() = 100

    /** Fast URL pattern check without network calls. */
    fun canHandle(url: String): Boolean

    /** Extracts metadata and available downloadable formats. */
    suspend fun extractMetadata(url: String): Result<MediaMetadata>

    /** Resolves a fresh stream URL (and headers) for a chosen format. */
    suspend fun resolveStream(
        sourceUrl: String,
        formatId: String,
    ): Result<ResolvedStream>
}
