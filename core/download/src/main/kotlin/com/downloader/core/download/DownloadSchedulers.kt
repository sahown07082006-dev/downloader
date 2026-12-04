package com.downloader.core.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PersistableBundle
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

object DownloadNotifications {
    const val CHANNEL_ID = "open_media_downloads"

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Media Downloads",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Shows progress for active media downloads"
                }
            )
        }
    }

    fun buildProgressNotification(context: Context, title: String): Notification {
        ensureChannel(context)
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText("Downloading media...")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }
}

/**
 * Android 14+ (API 34+) User-Initiated Data Transfer (UIDT) JobService with API 26-33 fallback.
 * Avoids Android 15's 6-hour dataSync foreground service timeout for user-initiated transfers.
 */
class UidtDownloadJobService : JobService() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Injector {
        fun downloader(): ResumableHttpDownloader
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = mutableMapOf<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        val taskId = params.extras.getString(KEY_TASK_ID) ?: return false
        val title = params.extras.getString(KEY_TITLE) ?: "Media Download"
        val notificationId = taskId.hashCode()
        val notification = DownloadNotifications.buildProgressNotification(this, title)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            setNotification(
                params,
                notificationId,
                notification,
                JOB_END_NOTIFICATION_POLICY_DETACH,
            )
        } else {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            try {
                manager.notify(notificationId, notification)
            } catch (_: SecurityException) {
                // Notification permission may not be granted on API 33.
            }
        }

        val entryPoint = EntryPointAccessors.fromApplication(applicationContext, Injector::class.java)
        val job = scope.launch {
            try {
                entryPoint.downloader().execute(taskId)
                jobFinished(params, false)
            } catch (_: Throwable) {
                jobFinished(params, true)
            } finally {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    manager.cancel(notificationId)
                }
            }
        }
        activeJobs[params.jobId] = job
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        activeJobs.remove(params.jobId)?.cancel()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            params.extras.getString(KEY_TASK_ID)?.let { taskId ->
                val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                manager.cancel(taskId.hashCode())
            }
        }
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val KEY_TASK_ID = "task_id"
        const val KEY_TITLE = "title"

        fun schedule(context: Context, taskId: String, title: String, requireUnmetered: Boolean) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                DownloadWorker.enqueue(context, taskId, title, requireUnmetered)
                return
            }
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
            val networkType = if (requireUnmetered) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY
            val extras = PersistableBundle().apply {
                putString(KEY_TASK_ID, taskId)
                putString(KEY_TITLE, title)
            }
            val jobInfo = JobInfo.Builder(
                taskId.hashCode(),
                ComponentName(context, UidtDownloadJobService::class.java),
            )
                .setUserInitiated(true)
                .setRequiredNetworkType(networkType)
                .setExtras(extras)
                .build()
            scheduler.schedule(jobInfo)
        }
    }
}

/**
 * WorkManager fallback for API 26-33.
 */
@HiltWorker
class DownloadWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val downloader: ResumableHttpDownloader,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val taskId = inputData.getString(KEY_TASK_ID) ?: return Result.failure()
        val title = inputData.getString(KEY_TITLE) ?: "Media Download"
        setForeground(createForegroundInfo(taskId.hashCode(), title))
        return downloader.execute(taskId).fold(
            onSuccess = { Result.success() },
            onFailure = { if (runAttemptCount < 3) Result.retry() else Result.failure() },
        )
    }

    private fun createForegroundInfo(notificationId: Int, title: String): ForegroundInfo {
        val notification = DownloadNotifications.buildProgressNotification(applicationContext, title)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    companion object {
        const val KEY_TASK_ID = "task_id"
        const val KEY_TITLE = "title"

        fun enqueue(context: Context, taskId: String, title: String, requireUnmetered: Boolean) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(if (requireUnmetered) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .setConstraints(constraints)
                .setInputData(workDataOf(KEY_TASK_ID to taskId, KEY_TITLE to title))
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork("download_$taskId", ExistingWorkPolicy.REPLACE, request)
        }
    }
}
