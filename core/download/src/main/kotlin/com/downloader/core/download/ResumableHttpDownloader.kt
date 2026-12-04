package com.downloader.core.download

import com.downloader.adapters.api.AdapterRegistry
import com.downloader.core.database.dao.DownloadTaskDao
import com.downloader.core.database.entity.DownloadTaskEntity
import com.downloader.core.model.DownloadStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Executes a single resumable HTTP download using fixed 64 KB buffers (low-RAM safe),
 * HTTP Range / If-Range headers, and periodic Room progress persistence.
 */
@Singleton
class ResumableHttpDownloader @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val taskDao: DownloadTaskDao,
    private val adapterRegistry: AdapterRegistry,
    private val mediaStorePublisher: MediaStorePublisher,
) {
    suspend fun execute(taskId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val entity = taskDao.getById(taskId) ?: return@withContext Result.success(Unit)
        if (entity.status == DownloadStatus.CANCELLED.name || entity.status == DownloadStatus.PAUSED.name) {
            return@withContext Result.success(Unit)
        }

        taskDao.updateStatus(taskId, DownloadStatus.DOWNLOADING.name, null)

        try {
            val resolved = adapterRegistry.resolveStream(
                platformId = entity.platformId,
                sourceUrl = entity.sourceUrl,
                formatId = entity.selectedFormatId,
            ).getOrThrow()

            val stagingFile = File(entity.tempFilePath).apply { parentFile?.mkdirs() }
            var existingBytes = if (stagingFile.exists()) stagingFile.length() else 0L

            val requestBuilder = Request.Builder().url(resolved.url)
            resolved.headers.forEach { (k, v) -> requestBuilder.addHeader(k, v) }
            if (existingBytes > 0L && resolved.supportsRange) {
                requestBuilder.addHeader("Range", "bytes=$existingBytes-")
                resolved.eTag?.let { requestBuilder.addHeader("If-Range", it) }
            } else {
                existingBytes = 0L
            }

            okHttpClient.newCall(requestBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 206) {
                    error("HTTP ${resp.code}: ${resp.message}")
                }
                val isPartial = resp.code == 206
                if (!isPartial) existingBytes = 0L

                val body = resp.body ?: error("Empty response body")
                val contentLength = body.contentLength()
                val totalBytes = if (contentLength > 0L) existingBytes + contentLength else entity.totalBytes

                val buffer = ByteArray(64 * 1024)
                var downloaded = existingBytes
                var windowBytes = 0L
                var windowStartMs = System.currentTimeMillis()
                var lastPersistMs = windowStartMs

                body.byteStream().use { input ->
                    FileOutputStream(stagingFile, isPartial).use { output ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val currentStatus = taskDao.getById(taskId)?.status
                            if (currentStatus == DownloadStatus.PAUSED.name || currentStatus == DownloadStatus.CANCELLED.name) {
                                return@withContext Result.success(Unit)
                            }

                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            windowBytes += read

                            val now = System.currentTimeMillis()
                            if (now - lastPersistMs >= 500L) {
                                val elapsedMs = (now - windowStartMs).coerceAtLeast(1L)
                                val speedBps = (windowBytes * 1000L) / elapsedMs
                                taskDao.updateProgress(
                                    id = taskId,
                                    downloadedBytes = downloaded,
                                    totalBytes = totalBytes,
                                    speedBps = speedBps,
                                    updatedAt = now,
                                )
                                lastPersistMs = now
                                if (now - windowStartMs >= 2000L) {
                                    windowBytes = 0L
                                    windowStartMs = now
                                }
                            }
                        }
                    }
                }

                val publishedUri = mediaStorePublisher.publishToDownloads(
                    stagingFile = stagingFile,
                    displayName = resolved.fileName,
                    mimeType = resolved.mimeType,
                )

                val updated = (taskDao.getById(taskId) ?: entity).copy(
                    downloadedBytes = downloaded,
                    totalBytes = if (totalBytes > 0L) totalBytes else downloaded,
                    speedBytesPerSec = 0L,
                    outputUri = publishedUri.toString(),
                    status = DownloadStatus.COMPLETED.name,
                    errorMessage = null,
                    updatedAt = System.currentTimeMillis(),
                )
                taskDao.upsert(updated)
            }
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val latest = taskDao.getById(taskId)
            if (latest?.status != DownloadStatus.PAUSED.name && latest?.status != DownloadStatus.CANCELLED.name) {
                taskDao.updateStatus(
                    id = taskId,
                    status = DownloadStatus.FAILED.name,
                    errorMessage = t.message ?: "Download failed",
                )
            }
            Result.failure(t)
        }
    }
}
