package com.fpf.smartscan.workers

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import androidx.work.*
import com.fpf.smartscan.R
import com.fpf.smartscan.core.data.media.MediaMetadataRepository
import com.fpf.smartscan.di.IMAGE_EMBED_STORE
import com.fpf.smartscan.di.VIDEO_EMBED_STORE
import com.fpf.smartscansdk.core.embeddings.FileEmbeddingStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit
import com.fpf.smartscan.di.CONCEPT_IMAGE_EMBED_STORE
import com.fpf.smartscan.cloud.index.CloudIndexJobManager
import com.fpf.smartscan.constants.EncryptedStorageKeys
import com.fpf.smartscan.constants.PrefsKeys
import com.fpf.smartscan.core.cluster.ClusterManager
import com.fpf.smartscan.core.concepts.getAllowedClusters
import com.fpf.smartscan.core.concepts.getAllowedTags
import com.fpf.smartscan.core.embeds.EmbeddingStoresFilesQuant
import com.fpf.smartscan.core.errors.AppException
import com.fpf.smartscan.core.index.IndexJobType
import com.fpf.smartscan.core.index.LocalIndexJobManager
import com.fpf.smartscan.core.index.getMediaWithoutDescriptions
import com.fpf.smartscan.core.index.getUnindexedMedia
import com.fpf.smartscan.core.media.MediaJobManager
import com.fpf.smartscan.core.media.MediaType
import com.fpf.smartscan.core.models.ModelRepository
import com.fpf.smartscan.core.data.EncryptedSharedPrefs
import com.fpf.smartscan.notifications.NotificationChannels
import com.fpf.smartscan.notifications.showNotification
import com.fpf.smartscan.settings.loadSettings
import com.fpf.smartscansdk.core.processors.ProcessorResult
import com.fpf.smartscansdk.ml.models.ModelAssetSource
import com.fpf.smartscansdk.ml.embeddings.clip.ClipImageEmbedder
import kotlinx.coroutines.CancellationException
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.io.File
import kotlin.getValue

class IndexWorker(context: Context, workerParams: WorkerParameters) :
    CoroutineWorker(context, workerParams), KoinComponent {

    companion object {
        const val TAG = "IndexWorker"
        const val ONE_TIME_WORKER_NAME = "ONE_TIME_INDEX_WORKER"
        const val PERIODIC_WORKER_NAME = TAG // For backward compatibility
        private const val MEDIA_TYPES_KEY = "MEDIA_TYPES_KEY"
        private const val INDEX_JOB_TYPE_KEY = "INDEX_JOB_TYPE_KEY"
        private const val NOTIFICATION_ID = 0
        private const val IMAGE_NOTIFICATION_ID = 100
        private const val VIDEO_NOTIFICATION_ID = 300

        private const val IMAGE_SERVICE_THRESHOLD = 1000
        private const val VIDEO_SERVICE_THRESHOLD = 150
        private const val CLOUD_IMAGE_SERVICE_THRESHOLD = 150


        fun schedule(context: Context, frequency: Pair<Long, TimeUnit>, delay: Pair<Long, TimeUnit>? = null) {
            val constraints = Constraints.Builder()
                .setRequiresBatteryNotLow(true)
                .build()

            val workRequestBuilder = PeriodicWorkRequestBuilder<IndexWorker>(frequency.first, frequency.second)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .setConstraints(constraints)

            if (delay != null) {
                workRequestBuilder.setInitialDelay(delay.first, delay.second)
            }

            val workRequest = workRequestBuilder.build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORKER_NAME,
                ExistingPeriodicWorkPolicy.REPLACE,
                workRequest
            )
        }

        fun index(context: Context, mediaTypes: List<MediaType>, indexJobType: IndexJobType) {
            val workRequest = OneTimeWorkRequestBuilder<IndexWorker>()
                .setInputData(
                    workDataOf(
                        MEDIA_TYPES_KEY to mediaTypes.map{it.code}.toTypedArray(),
                        INDEX_JOB_TYPE_KEY to indexJobType.name
                        )
                    )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                ONE_TIME_WORKER_NAME,
                ExistingWorkPolicy.KEEP,
                workRequest
            )
        }

        suspend fun rebuildIndex(context: Context, mediaEmbeddingStores: List<Pair<MediaType, FileEmbeddingStore>>, clusterManager: ClusterManager) {
            mediaEmbeddingStores.forEach { typeToStore ->
                when(typeToStore.first){
                    MediaType.IMAGE -> {
                        typeToStore.second.clear()
                        File(context.filesDir, EmbeddingStoresFilesQuant.IMAGE).delete()
                    }
                    MediaType.VIDEO -> {
                        typeToStore.second.clear()
                        File(context.filesDir, EmbeddingStoresFilesQuant.VIDEO).delete()
                    }
                }
            }
            clusterManager.deleteAllClusters(context)
            index(context.applicationContext, mediaEmbeddingStores.map{it.first}, IndexJobType.LOCAL)
        }
    }

    private val modelRepository: ModelRepository by inject()
    private val imageEmbedder by lazy { ClipImageEmbedder(ModelAssetSource.Resource(applicationContext.resources, R.raw.clip_image_encoder_quant))}
    private val textEmbedder by lazy { modelRepository.getMiniLmTextEmbedder() }
    private val mediaMetadataRepository: MediaMetadataRepository by inject()
    private val clusterManager: ClusterManager by inject()
    private val imageEmbedStore: FileEmbeddingStore by inject(IMAGE_EMBED_STORE)
    private val videoEmbedStore: FileEmbeddingStore by inject(VIDEO_EMBED_STORE)
    private val imageConceptsEmbedStore: FileEmbeddingStore by inject(CONCEPT_IMAGE_EMBED_STORE)
    private val mediaJobManager: MediaJobManager by inject()
    private val sharedPrefs: SharedPreferences by inject()
    private val encryptedStorage: EncryptedSharedPrefs by inject()
    private val mediaTypes = inputData.getIntArray(MEDIA_TYPES_KEY)?.toList()?.mapNotNull{ MediaType.fromCode(it) }?: emptyList()
    private val indexJob = inputData.getString(INDEX_JOB_TYPE_KEY)?.let {IndexJobType.valueOf(it)}
    private val isBackgroundScan = mediaTypes.isEmpty() && indexJob == null

    private var isRunningAsService: Boolean = false

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val isManualScanRunning = isWorkRunning(applicationContext, ONE_TIME_WORKER_NAME)
            if(isBackgroundScan && isManualScanRunning) {
                // Prevents manual scan and background scan running at same time
                return@withContext Result.success()
            }

            val openaiApiKey = encryptedStorage.getString(EncryptedStorageKeys.OPENAI_API_KEY)

            val cloudIndexJobManager = CloudIndexJobManager(
                application = applicationContext as Application,
                openaiApiKey = openaiApiKey,
                textEmbedder = textEmbedder,
                imageConceptsEmbedStore = imageConceptsEmbedStore,
                mediaMetadataRepository = mediaMetadataRepository,
                mediaJobManager=mediaJobManager,
                useListener = !isBackgroundScan
            )
            val localIndexJobManager= LocalIndexJobManager(
                application = applicationContext as Application,
                imageEmbedder = imageEmbedder,
                imageEmbedStore = imageEmbedStore,
                videoEmbedStore = videoEmbedStore,
                mediaMetadataRepository = mediaMetadataRepository,
                clusterManager=clusterManager,
                useListener = !isBackgroundScan
            )

            if(isBackgroundScan){
                indexMediaBackground(localIndexJobManager, cloudIndexJobManager)
            }else if (indexJob != null){
                indexMedia( localIndexJobManager, cloudIndexJobManager)
            }

            return@withContext Result.success()
        } catch (e: Exception) {
            handleError(e)
            return@withContext Result.failure()
        }
    }

    private suspend fun indexMedia( localIndexJobManager: LocalIndexJobManager, cloudIndexJobManager: CloudIndexJobManager){
        when(indexJob){
            IndexJobType.CLOUD -> runCloudIndexer(cloudIndexJobManager)
            IndexJobType.LOCAL -> runLocalIndexer(localIndexJobManager, processImages = MediaType.IMAGE in mediaTypes, processVideos = MediaType.VIDEO in mediaTypes)
            else -> {}
        }
    }

    private suspend fun indexMediaBackground(localIndexJobManager: LocalIndexJobManager, cloudIndexJobManager: CloudIndexJobManager){
        runLocalIndexer(localIndexJobManager, processImages = imageEmbedStore.exists, processVideos = videoEmbedStore.exists)

        if(imageConceptsEmbedStore.exists){
            runCloudIndexer(cloudIndexJobManager)
        }
    }

    private fun createForegroundInfo(): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, NotificationChannels.INDEX_SERVICE)
            .setContentTitle(applicationContext.getString(R.string.notif_title_media_index_service))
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

    private suspend fun runCloudIndexer(cloudIndexJobManager: CloudIndexJobManager){
        val allowedTags= getAllowedTags(sharedPrefs, PrefsKeys.ALLOWED_TAG_COLLECTIONS).toList()
        val allowedClusters = getAllowedClusters(sharedPrefs, PrefsKeys.ALLOWED_AUTO_COLLECTIONS).toList()
        val images = getMediaWithoutDescriptions(MediaType.IMAGE, mediaMetadataRepository, allowedTags=allowedTags, allowedClusters=allowedClusters)

        if(executeAsServiceCloud(images=images.size) && !isRunningAsService){
            setForeground(createForegroundInfo())
            isRunningAsService = true
        }

        cloudIndexJobManager.run(images){ processorResult, mediaType ->
            handleCloudIndexResult(processorResult, mediaType)
        }
    }

    private suspend fun runLocalIndexer(localIndexJobManager: LocalIndexJobManager, processImages: Boolean, processVideos: Boolean){
        val appSettings = loadSettings(sharedPrefs)
        val images = if(processImages){
            val allowedImageDirs = appSettings.searchableImageDirectories.map{it.toUri()}
            getUnindexedMedia(
                applicationContext,
                imageEmbedStore,
                mediaMetadataRepository,
                MediaType.IMAGE,
                allowedImageDirs
            )
        } else emptyList()

        val videos= if(processVideos){
            val allowedVideoDirs = appSettings.searchableVideoDirectories.map{it.toUri()}
            getUnindexedMedia(
                applicationContext,
                videoEmbedStore,
                mediaMetadataRepository,
                MediaType.VIDEO,
                allowedVideoDirs
            )
        }else emptyList()

        if(executeAsService(images=images.size, videos=videos.size) && !isRunningAsService){
            setForeground(createForegroundInfo())
            isRunningAsService = true
        }

        localIndexJobManager.run(images=images, videos = videos){ processorResult, mediaType ->
            handleLocalIndexResult(processorResult, mediaType, processedImageIds = images.map{ it.id} )
        }
    }

    private fun handleLocalIndexResult(processorResult: ProcessorResult, mediaType: MediaType, processedImageIds: List<Long>){
        val notificationId = when(mediaType){
            MediaType.VIDEO -> VIDEO_NOTIFICATION_ID
            MediaType.IMAGE -> IMAGE_NOTIFICATION_ID
        }
        when(processorResult){
            is ProcessorResult.Success -> {
                val (minutes, seconds) = getTimeInMinutesAndSeconds(processorResult.timeElapsed)
                val indexCompleteTitle = applicationContext.getString(R.string.notif_title_index_complete)
                val notificationText = "Total ${mediaType.name.lowercase()}s indexed: ${processorResult.totalProcessed}, Time: ${minutes}m ${seconds}s"

                if(!isBackgroundScan && mediaType in mediaTypes || processorResult.totalProcessed > 0 ) {
                    showNotification(applicationContext, indexCompleteTitle, text = notificationText, channelId = NotificationChannels.INDEX, id=notificationId)
                }
                if(processorResult.totalProcessed > 0 && mediaType == MediaType.IMAGE) {
                    DedupeWorker.run(applicationContext,  processedImageIds)
                }
            }
            is ProcessorResult.Failure -> {
                val title = applicationContext.getString(R.string.notif_title_index_error_service, mediaType.name.lowercase().replaceFirstChar { it.uppercase() })
                val content = applicationContext.getString(R.string.notif_content_index_error_service)
                showNotification(applicationContext, title, text=content, channelId = NotificationChannels.INDEX, id=notificationId)
            }
        }
    }

    private fun handleCloudIndexResult(processorResult: ProcessorResult, mediaType: MediaType){
        val notificationId = when(mediaType){
            MediaType.VIDEO -> VIDEO_NOTIFICATION_ID
            MediaType.IMAGE -> IMAGE_NOTIFICATION_ID
        }
        when(processorResult){
            is ProcessorResult.Success -> {
                val (minutes, seconds) = getTimeInMinutesAndSeconds(processorResult.timeElapsed)
                val indexCompleteTitle = applicationContext.getString(R.string.notif_title_index_complete)
                val notificationText = "Total ${mediaType.name.lowercase()}s indexed: ${processorResult.totalProcessed}, Time: ${minutes}m ${seconds}s"
                if(!isBackgroundScan && mediaType in mediaTypes || processorResult.totalProcessed > 0 ){
                    showNotification(applicationContext, indexCompleteTitle, text=notificationText, channelId = NotificationChannels.INDEX, id=notificationId)
                }
            }
            is ProcessorResult.Failure -> {
                val title = applicationContext.getString(R.string.notif_title_index_error_service, mediaType.name.lowercase().replaceFirstChar { it.uppercase() })
                val content = when (processorResult.error) {
                    is AppException.InvalidApiKey -> applicationContext.getString(R.string.notif_content_index_error_invalid_api_key)
                    is AppException.RateLimit -> applicationContext.getString(R.string.notif_content_index_error_rate_limit)
                    else -> applicationContext.getString(R.string.notif_content_index_error_service)
                }
                showNotification(applicationContext, title, text=content, channelId = NotificationChannels.INDEX, id=notificationId)
            }
        }
    }

    private fun handleError(e: Exception){
        when(e) {
            is AppException. ClusterException ->  {
                Log.e(TAG, "Indexing error", e)
                val title = applicationContext.getString(R.string.notif_title_index_error_service, "Media")
                val content = applicationContext.getString(R.string.notif_content_cluster_error_service)
                showNotification(applicationContext, title, text = content, channelId = NotificationChannels.INDEX, id=NOTIFICATION_ID)
            }
            is CancellationException -> {
                val cancelledTitle = applicationContext.getString(R.string.notif_content_index_scan_cancelled_title)
                showNotification(applicationContext, title=cancelledTitle, channelId = NotificationChannels.INDEX, id =NOTIFICATION_ID)
            }

            is AppException.MissingApiKey -> {
                Log.e(TAG, "Indexing error", e)
                val title = applicationContext.getString(R.string.notif_title_index_error_service, "Media")
                val content = applicationContext.getString(R.string.notif_content_missing_api_key_error_service)
                showNotification(applicationContext, title, text = content, channelId = NotificationChannels.INDEX, id=NOTIFICATION_ID)
            }
            else -> {
                Log.e(TAG, "Indexing error", e)
                val title = applicationContext.getString(R.string.notif_title_index_error_service, "Media")
                val content = applicationContext.getString(R.string.notif_content_index_error_service)
                showNotification(applicationContext, title, text=content, channelId = NotificationChannels.INDEX, id=NOTIFICATION_ID)
            }
        }
    }

    private fun executeAsService(images: Int, videos: Int): Boolean {
        return images >= IMAGE_SERVICE_THRESHOLD ||
                videos >= VIDEO_SERVICE_THRESHOLD ||
                (images >= IMAGE_SERVICE_THRESHOLD / 2 && videos >= VIDEO_SERVICE_THRESHOLD /2) ||
                !isBackgroundScan
    }
    private fun executeAsServiceCloud(images: Int): Boolean {
        return images >= CLOUD_IMAGE_SERVICE_THRESHOLD || !isBackgroundScan
    }

    private fun getTimeInMinutesAndSeconds(milliseconds: Long): Pair<Long, Long> {
        val seconds = milliseconds / 1000
        val minutes = seconds / 60
        return Pair(minutes, seconds % 60)
    }
}
