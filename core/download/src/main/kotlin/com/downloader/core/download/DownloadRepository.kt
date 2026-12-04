package com.downloader.core.download

import android.app.job.JobScheduler
import android.content.Context
import android.os.Build
import androidx.work.WorkManager
import com.downloader.core.database.dao.DownloadTaskDao
import com.downloader.core.database.entity.DownloadTaskEntity
import com.downloader.core.model.DownloadStatus
import com.downloader.core.model.DownloadTask
import com.downloader.core.model.MediaFormat
import com.downloader.core.model.MediaMetadata
import com.downloader.core.network.FileNameSanitizer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DownloadRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val taskDao: DownloadTaskDao,
) {
    fun observeAllTasks(): Flow<List<DownloadTask>> =
        taskDao.observeAllTasks().map { list -> list.map { it.toDomain() } }

    fun observeCompletedTasks(): Flow<List<DownloadTask>> =
        taskDao.observeCompletedTasks().map { list -> list.map { it.toDomain() } }

    suspend fun enqueue(
        metadata: MediaMetadata,
        format: MediaFormat,
        requireUnmetered: Boolean,
    ): String {
        val taskId = UUID.randomUUID().toString()
        val safeBase = FileNameSanitizer.sanitize(metadata.title)
        val fileName = if (safeBase.endsWith(".${format.extension}", ignoreCase = true)) {
            safeBase
        } else {
            "$safeBase.${format.extension}"
        }
        val stagingFile = File(File(context.filesDir, "staging"), "$taskId.part")

        val task = DownloadTask(
            id = taskId,
            sourceUrl = metadata.sourceUrl,
            platformId = metadata.platformId,
            title = metadata.title,
            thumbnailUrl = metadata.thumbnailUrl,
            selectedFormatId = format.formatId,
            resolvedUrl = format.directUrl,
            mimeType = format.mimeType,
            fileName = fileName,
            tempFilePath = stagingFile.absolutePath,
            totalBytes = format.fileSizeBytes ?: -1L,
            status = DownloadStatus.QUEUED,
            requireUnmetered = requireUnmetered,
        )
        taskDao.upsert(DownloadTaskEntity.fromDomain(task))
        scheduleExecution(task)
        return taskId
    }

    suspend fun pause(taskId: String) {
        taskDao.updateStatus(taskId, DownloadStatus.PAUSED.name)
        cancelScheduledWork(taskId)
    }

    suspend fun resume(taskId: String) {
        val entity = taskDao.getById(taskId) ?: return
        taskDao.updateStatus(taskId, DownloadStatus.QUEUED.name, null)
        scheduleExecution(entity.toDomain())
    }

    suspend fun cancel(taskId: String) {
        val entity = taskDao.getById(taskId)
        taskDao.updateStatus(taskId, DownloadStatus.CANCELLED.name)
        cancelScheduledWork(taskId)
        entity?.tempFilePath?.let { File(it).delete() }
    }

    suspend fun delete(taskId: String) {
        cancel(taskId)
        taskDao.deleteById(taskId)
    }

    private fun scheduleExecution(task: DownloadTask) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            UidtDownloadJobService.schedule(context, task.id, task.title, task.requireUnmetered)
        } else {
            DownloadWorker.enqueue(context, task.id, task.title, task.requireUnmetered)
        }
    }

    private fun cancelScheduledWork(taskId: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
            scheduler.cancel(taskId.hashCode())
        } else {
            WorkManager.getInstance(context).cancelUniqueWork("download_$taskId")
        }
    }
}
