package com.fpf.smartscan.workers

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.*
import com.fpf.smartscan.R
import com.fpf.smartscan.core.data.media.MediaMetadataRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.fpf.smartscan.core.cluster.ClusterManager
import com.fpf.smartscan.notifications.NotificationChannels
import com.fpf.smartscan.notifications.showNotification
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import kotlin.getValue

class ClusterWorker(context: Context, workerParams: WorkerParameters) :
    CoroutineWorker(context, workerParams), KoinComponent {

    companion object {
        const val TAG = "ClusterWorker"
        private const val NOTIFICATION_ID = 0
        private const val SERVICE_THRESHOLD = 10000

        fun cluster(context: Context) {
            val workRequest = OneTimeWorkRequestBuilder<ClusterWorker>()
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                TAG,
                ExistingWorkPolicy.KEEP,
                workRequest
            )
        }
    }
    private val mediaMetadataRepository: MediaMetadataRepository by inject()
    private val clusterManager: ClusterManager by inject()

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val unclusteredItemIdsMap = mediaMetadataRepository.getUnclusteredItemIds()
            val mediaCount = unclusteredItemIdsMap.size

            if(executeAsService(mediaCount)){
                setForeground(createForegroundInfo())
            }

            clusterManager.cluster(unclusteredItemIdsMap)
            return@withContext Result.success()
        } catch (e: Exception) {
            handleError(e)
            return@withContext Result.failure()
        }
    }

    private fun createForegroundInfo(): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, NotificationChannels.CLUSTER_SERVICE)
            .setContentTitle(applicationContext.getString(R.string.notif_title_cluster_service))
            .setSmallIcon(R.drawable.smartscan_logo)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            )
        } else {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
            )
        }
    }

    private fun handleError(e: Exception){
        Log.e(TAG, "Clustering error", e)
        val title = applicationContext.getString(R.string.notif_title_cluster_error_service)
        val content = applicationContext.getString(R.string.notif_content_cluster_error_service)
        showNotification(applicationContext, title, text = content, channelId = NotificationChannels.INDEX, id=NOTIFICATION_ID)
    }

    private fun executeAsService(mediaCount: Int): Boolean {
        return mediaCount >= SERVICE_THRESHOLD
    }

}
