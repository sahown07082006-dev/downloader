package com.downloader.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.downloader.core.model.DownloadStatus
import com.downloader.core.model.DownloadTask

@Entity(
    tableName = "download_tasks",
    indices = [
        Index(value = ["status", "createdAt"]),
    ],
)
data class DownloadTaskEntity(
    @PrimaryKey val id: String,
    val sourceUrl: String,
    val platformId: String,
    val title: String,
    val thumbnailUrl: String?,
    val selectedFormatId: String,
    val resolvedUrl: String,
    val mimeType: String,
    val fileName: String,
    val eTag: String?,
    val tempFilePath: String,
    val outputUri: String?,
    val totalBytes: Long,
    val downloadedBytes: Long,
    val speedBytesPerSec: Long,
    val status: String,
    val errorMessage: String?,
    val retryCount: Int,
    val requireUnmetered: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
) {
    fun toDomain(): DownloadTask = DownloadTask(
        id = id,
        sourceUrl = sourceUrl,
        platformId = platformId,
        title = title,
        thumbnailUrl = thumbnailUrl,
        selectedFormatId = selectedFormatId,
        resolvedUrl = resolvedUrl,
        mimeType = mimeType,
        fileName = fileName,
        eTag = eTag,
        tempFilePath = tempFilePath,
        outputUri = outputUri,
        totalBytes = totalBytes,
        downloadedBytes = downloadedBytes,
        speedBytesPerSec = speedBytesPerSec,
        status = runCatching { DownloadStatus.valueOf(status) }.getOrDefault(DownloadStatus.FAILED),
        errorMessage = errorMessage,
        retryCount = retryCount,
        requireUnmetered = requireUnmetered,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    companion object {
        fun fromDomain(task: DownloadTask): DownloadTaskEntity = DownloadTaskEntity(
            id = task.id,
            sourceUrl = task.sourceUrl,
            platformId = task.platformId,
            title = task.title,
            thumbnailUrl = task.thumbnailUrl,
            selectedFormatId = task.selectedFormatId,
            resolvedUrl = task.resolvedUrl,
            mimeType = task.mimeType,
            fileName = task.fileName,
            eTag = task.eTag,
            tempFilePath = task.tempFilePath,
            outputUri = task.outputUri,
            totalBytes = task.totalBytes,
            downloadedBytes = task.downloadedBytes,
            speedBytesPerSec = task.speedBytesPerSec,
            status = task.status.name,
            errorMessage = task.errorMessage,
            retryCount = task.retryCount,
            requireUnmetered = task.requireUnmetered,
            createdAt = task.createdAt,
            updatedAt = task.updatedAt,
        )
    }
}
