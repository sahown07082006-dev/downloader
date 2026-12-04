package com.downloader.core.model

import kotlinx.serialization.Serializable

/**
 * Represents a single downloadable stream/format option for a media item.
 */
@Serializable
data class MediaFormat(
    val formatId: String,
    val label: String,
    val mimeType: String,
    val extension: String,
    val resolution: String? = null,
    val bitrateKbps: Int? = null,
    val fileSizeBytes: Long? = null,
    val isAudioOnly: Boolean = false,
    val directUrl: String,
)

/**
 * Extracted metadata returned by a [MediaPlatformAdapter].
 */
@Serializable
data class MediaMetadata(
    val mediaId: String,
    val sourceUrl: String,
    val platformId: String,
    val platformDisplayName: String,
    val title: String,
    val author: String? = null,
    val thumbnailUrl: String? = null,
    val durationMs: Long? = null,
    val formats: List<MediaFormat>,
)

/**
 * Freshly resolved stream URL and HTTP headers for downloading.
 */
data class ResolvedStream(
    val url: String,
    val mimeType: String,
    val fileName: String,
    val contentLengthBytes: Long? = null,
    val supportsRange: Boolean = false,
    val eTag: String? = null,
    val headers: Map<String, String> = emptyMap(),
)

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELLED,
}

data class DownloadTask(
    val id: String,
    val sourceUrl: String,
    val platformId: String,
    val title: String,
    val thumbnailUrl: String? = null,
    val selectedFormatId: String,
    val resolvedUrl: String,
    val mimeType: String,
    val fileName: String,
    val eTag: String? = null,
    val tempFilePath: String,
    val outputUri: String? = null,
    val totalBytes: Long = -1L,
    val downloadedBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val errorMessage: String? = null,
    val retryCount: Int = 0,
    val requireUnmetered: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val progressFraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
}
