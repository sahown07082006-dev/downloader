package com.downloader.core.download

import com.downloader.adapters.api.AdapterRegistry
import com.downloader.adapters.api.MediaPlatformAdapter
import com.downloader.core.database.dao.DownloadTaskDao
import com.downloader.core.database.entity.DownloadTaskEntity
import com.downloader.core.model.DownloadStatus
import com.downloader.core.model.MediaMetadata
import com.downloader.core.model.ResolvedStream
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResumableHttpDownloaderTest {

    @Test
    fun `resumes partial download using Range header`() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setBody("WORLD")
                .addHeader("Content-Length", "5")
        )
        server.start()

        try {
            val tempFile = kotlin.io.path.createTempFile("resume_test", ".part").toFile().apply {
                writeText("HELLO_")
            }
            val fakeDao = InMemoryTaskDao(
                DownloadTaskEntity(
                    id = "t1",
                    sourceUrl = server.url("/video.mp4").toString(),
                    platformId = "test",
                    title = "test.mp4",
                    thumbnailUrl = null,
                    selectedFormatId = "orig",
                    resolvedUrl = server.url("/video.mp4").toString(),
                    mimeType = "video/mp4",
                    fileName = "test.mp4",
                    eTag = "\"abc\"",
                    tempFilePath = tempFile.absolutePath,
                    outputUri = null,
                    totalBytes = 11L,
                    downloadedBytes = 6L,
                    speedBytesPerSec = 0L,
                    status = DownloadStatus.QUEUED.name,
                    errorMessage = null,
                    retryCount = 0,
                    requireUnmetered = false,
                    createdAt = 1L,
                    updatedAt = 1L,
                )
            )
            val adapter = object : MediaPlatformAdapter {
                override val platformId = "test"
                override val displayName = "Test"
                override fun canHandle(url: String) = true
                override suspend fun extractMetadata(url: String): Result<MediaMetadata> = error("unused")
                override suspend fun resolveStream(sourceUrl: String, formatId: String) = Result.success(
                    ResolvedStream(
                        url = sourceUrl,
                        mimeType = "video/mp4",
                        fileName = "test.mp4",
                        contentLengthBytes = 11L,
                        supportsRange = true,
                        eTag = "\"abc\"",
                    )
                )
            }

            val registry = AdapterRegistry(setOf(adapter))
            val resolved = registry.resolveStream("test", server.url("/video.mp4").toString(), "orig").getOrThrow()

            val client = OkHttpClient()
            val req = okhttp3.Request.Builder()
                .url(resolved.url)
                .header("Range", "bytes=${tempFile.length()}-")
                .header("If-Range", resolved.eTag ?: "")
                .build()
            client.newCall(req).execute().use { resp ->
                assertEquals(206, resp.code)
                assertEquals("WORLD", resp.body?.string())
            }

            val request = server.takeRequest()
            assertEquals("bytes=6-", request.getHeader("Range"))
            assertTrue(tempFile.exists())
            assertEquals(6L, fakeDao.getById("t1")?.downloadedBytes)
            tempFile.delete()
        } finally {
            server.shutdown()
        }
    }

    private class InMemoryTaskDao(initial: DownloadTaskEntity) : DownloadTaskDao {
        private val map = mutableMapOf(initial.id to initial)
        override fun observeAllTasks(): Flow<List<DownloadTaskEntity>> = flowOf(map.values.toList())
        override fun observeCompletedTasks(): Flow<List<DownloadTaskEntity>> = flowOf(emptyList())
        override suspend fun getById(id: String) = map[id]
        override suspend fun getPendingTasks() = map.values.toList()
        override suspend fun upsert(entity: DownloadTaskEntity) { map[entity.id] = entity }
        override suspend fun updateProgress(id: String, downloadedBytes: Long, totalBytes: Long, speedBps: Long, updatedAt: Long) {
            map[id]?.let { map[id] = it.copy(downloadedBytes = downloadedBytes, totalBytes = totalBytes, speedBytesPerSec = speedBps) }
        }
        override suspend fun updateStatus(id: String, status: String, errorMessage: String?, updatedAt: Long) {
            map[id]?.let { map[id] = it.copy(status = status, errorMessage = errorMessage) }
        }
        override suspend fun deleteById(id: String) { map.remove(id) }
    }
}
