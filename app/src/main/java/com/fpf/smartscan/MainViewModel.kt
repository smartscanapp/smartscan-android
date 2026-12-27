package com.fpf.smartscan

import android.app.Application
import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.application
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.fpf.smartscan.cloud.index.CloudImageIndexListener
import com.fpf.smartscan.constants.PrefsKeys
import com.fpf.smartscan.core.benchmark.ClusterBenchmark
import com.fpf.smartscan.core.benchmark.ClusterBenchmarkResult
import com.fpf.smartscan.core.cluster.ClusterManager
import com.fpf.smartscan.core.data.DataSyncHelper
import com.fpf.smartscan.core.models.ModelRepository
import com.fpf.smartscan.core.data.media.MediaMetadataRepository
import com.fpf.smartscan.core.index.ImageIndexListener
import com.fpf.smartscan.core.index.IndexJobType
import com.fpf.smartscan.core.index.VideoIndexListener
import com.fpf.smartscan.core.media.MediaItem
import com.fpf.smartscan.core.media.MediaType
import com.fpf.smartscan.core.tag.TagManager
import com.fpf.smartscan.settings.loadSettings
import com.fpf.smartscan.ui.permissions.StorageAccess
import com.fpf.smartscan.ui.permissions.getStorageAccess
import com.fpf.smartscan.workers.ConceptsReminderWorker
import com.fpf.smartscan.workers.DedupeWorker
import com.fpf.smartscan.workers.IndexWorker
import com.fpf.smartscan.workers.cancelWorker
import com.fpf.smartscan.workers.isWorkScheduled
import com.fpf.smartscansdk.core.cluster.Cluster
import com.fpf.smartscansdk.core.embeddings.FileEmbeddingStore
import com.fpf.smartscansdk.ml.models.ModelName
import com.fpf.smartscansdk.ml.models.ModelRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import kotlin.random.Random

class MainViewModel(
    application: Application,
    private val mediaMetadataRepository: MediaMetadataRepository,
    private val imageEmbedStore: FileEmbeddingStore,
    private val videoEmbedStore: FileEmbeddingStore,
    private val imageConceptEmbedStore: FileEmbeddingStore,
    private val videoConceptEmbedStore: FileEmbeddingStore,
    private val clusterManager: ClusterManager,
    private val tagManager: TagManager,
    private val modelRepository: ModelRepository,
    private val sharedPrefs: SharedPreferences
) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "MainViewModel"
    }

    // Global indexing state
    val imageIndexProgress = ImageIndexListener.progress
    val imageIndexStatus = ImageIndexListener.indexingStatus
    val videoIndexProgress = VideoIndexListener.progress
    val videoIndexStatus = VideoIndexListener.indexingStatus

    val modelDownloadProgress = modelRepository.modelDownloadProgress
    val modelDownloadStatus = modelRepository.modelDownloadStatus
    val installedModels = modelRepository.installedModels

    val cloudImageIndexProgress = CloudImageIndexListener.progress
    val cloudImageIndexStatus = CloudImageIndexListener.indexingStatus

    private val _hasIndexedImages = MutableStateFlow<Boolean?>(null)
    private val _hasIndexedVideos = MutableStateFlow<Boolean?>(null)
    val hasIndexedImages: StateFlow<Boolean?> = _hasIndexedImages
    val hasIndexedVideos: StateFlow<Boolean?> = _hasIndexedVideos

    private val workManager = WorkManager.getInstance(application)

    val isIndexing: Flow<Boolean> = workManager
        .getWorkInfosForUniqueWorkFlow(IndexWorker.ONE_TIME_WORKER_NAME)
        .map { workInfos ->
            workInfos.any { it.state == WorkInfo.State.RUNNING }
        }

    val versionName: String? = try {
        val packageInfo = application.packageManager.getPackageInfo(application.packageName, 0)
        packageInfo.versionName
    } catch (_: Exception) {
        null
    }

    val storedVersion: String?
        get() = sharedPrefs.getString(PrefsKeys.UPDATES, null)

    val hasCompletedInitialDedupe: Boolean
        get() = sharedPrefs.getBoolean(PrefsKeys.HAS_COMPLETED_INITIAL_DEDUPE_V2, false)

    private val _isUpdatePopUpVisible = MutableStateFlow(storedVersion != versionName && storedVersion != null)
    val  isUpdatePopUpVisible: StateFlow<Boolean> = _isUpdatePopUpVisible

    private val _benchmarkResult = MutableSharedFlow<Map<MediaType, ClusterBenchmarkResult>>()
    val  benchmarkResult = _benchmarkResult.asSharedFlow()

    fun closeUpdatePopUp(){
        _isUpdatePopUpVisible.value = false
        sharedPrefs.edit { putString(PrefsKeys.UPDATES, versionName.toString()) }
    }

    fun setVersion() = sharedPrefs.edit { putString(PrefsKeys.UPDATES, versionName.toString()) }

    fun getUpdates(): List<String> {
        return listOf(
            application.getString(R.string.update_add_search_description_operator),
            application.getString(R.string.update_improve_search),
            application.getString(R.string.update_minor_improvements)
        )
    }

    fun prepareApp(onAppReady: () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val appSettings = loadSettings(sharedPrefs)

            // Always run on app start to handle media that may have been deleted from the device
            DataSyncHelper.sync(
                application,
                imageEmbedStores = listOf(imageEmbedStore, imageConceptEmbedStore),
                videoEmbedStores = listOf(videoEmbedStore, videoConceptEmbedStore),
                allowedImageDirs = appSettings.searchableImageDirectories.map{it.toUri()},
                allowedVideoDirs = appSettings.searchableVideoDirectories.map{it.toUri()},
                mediaMetadataRepository = mediaMetadataRepository,
                clusterManager = clusterManager,
            )

            // One time sync if required to remove stale clusters embeds which could exist
            // because the current mechanism which syncs clusters after media purging was not in place in older versions
            val hasSyncedClustersWithRoom: Boolean = sharedPrefs.getBoolean(PrefsKeys.HAS_SYNCED_CLUSTERS, false)
            if(!hasSyncedClustersWithRoom){
                clusterManager.syncEmbedsWithRoom()
                sharedPrefs.edit { putBoolean(PrefsKeys.HAS_SYNCED_CLUSTERS, true) }
            }

            if(!isWorkScheduled(application,  IndexWorker.PERIODIC_WORKER_NAME)) {
                scheduleIndexWorker()
            }
            //TODO: test more before release
//            if(!isWorkScheduled(context = application, workName = ConceptsReminderWorker.TAG)) scheduleConceptsReminderWorker()

            _hasIndexedImages.update { imageEmbedStore.exists }
            _hasIndexedVideos.update { videoEmbedStore.exists }

            if(storedVersion == null) setVersion()

            // Backfill
            if(!hasCompletedInitialDedupe && imageEmbedStore.exists){
                runInitialDedupeWorker()
            }
            onAppReady()
        }
    }

    fun index(mediaTypes: List<MediaType>){
        val storageAccess = getStorageAccess(getApplication())
        if (storageAccess != StorageAccess.Denied) {
            IndexWorker.index(getApplication(), mediaTypes, IndexJobType.LOCAL)
        }
    }

    fun indexRebuild(mediaTypes: List<MediaType>){
        val storageAccess = getStorageAccess(getApplication())
        if (storageAccess != StorageAccess.Denied) {
            val mediaTypeToEmbedStore = mediaTypes.map{
                when(it) {
                    MediaType.IMAGE -> it to imageEmbedStore
                    MediaType.VIDEO -> it to videoEmbedStore
                }
            }
            viewModelScope.launch {
                IndexWorker.rebuildIndex(getApplication(), mediaTypeToEmbedStore, clusterManager)
            }
        }
    }

    fun startConceptIndexing(mediaTypes: List<MediaType>){
        val storageAccess = getStorageAccess(getApplication())
        if (storageAccess != StorageAccess.Denied) {
            IndexWorker.index(getApplication(), mediaTypes, IndexJobType.CLOUD)
        }
    }

    fun resetModelProgress() = modelRepository.reset()

    fun downloadModel() = modelRepository.downloadModel(ModelRegistry[ModelName.ALL_MINILM_L6_V2]!!)

    fun onIndexingFinished(mediaType: MediaType) {
        when(mediaType){
            MediaType.IMAGE -> _hasIndexedImages.value = imageEmbedStore.exists
            MediaType.VIDEO -> _hasIndexedVideos.value = videoEmbedStore.exists
        }
        resetIndexingState(mediaType)
    }

    fun onCloudIndexingFinished(mediaType: MediaType) {
        resetCloudIndexingState(mediaType)
    }
    fun cancelIndexing(){
        cancelWorker(application, IndexWorker.ONE_TIME_WORKER_NAME, null)
    }

    fun runClusterBenchmark(
        verbose: Boolean = false,
        seedClusters: Boolean = false,
        seedPct: Float = 0.20f,
        randomSeed: Int = 72,
        maxSamples: Int = 5
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val tags = tagManager.getCollections()
            if(verbose){
                Log.d(TAG, "Tags:\n${tags.joinToString("\n") { "id=${it.id}, name=${it.name}" }}")
            }
            val tagIds = tags.map { it.id }
            val seeds: MutableList<Cluster> = mutableListOf()
            if(seedClusters){
                val tagToItemsMap = mutableMapOf<Long, Set<MediaItem>>()
                for(tag in tagIds){
                    val media = mediaMetadataRepository.getByTag(tag)
                    val sampleSize = maxOf(seedPct * media.size.toFloat(), 1f).roundToInt().coerceAtMost(maxSamples)
                    tagToItemsMap[tag] = media.shuffled(Random(randomSeed)).take(sampleSize).toSet()
                }
                tagToItemsMap.entries.forEach { [_, items] ->
                    seeds.add(
                        clusterManager.createCluster(items, null)
                    )
                }
                Log.d(TAG, "Seeds used=${seeds.size}")
            }


            val results = listOf(MediaType.VIDEO, MediaType.IMAGE).associateWith { mediaType ->
                val bm = ClusterBenchmark(mediaMetadataRepository, labelIds = tagIds, mediaType = mediaType)
                clusterManager.deleteAllClusters(application)
                clusterManager.cluster(mediaMetadataRepository.getUnclusteredItemIds(), seeds)
                val data = bm.getData()
                bm.run(data)
            }
            _benchmarkResult.emit(results)
        }
    }

    private fun resetIndexingState(mediaType: MediaType){
        when(mediaType){
            MediaType.IMAGE -> ImageIndexListener.reset()
            MediaType.VIDEO -> VideoIndexListener.reset()
        }
    }

    private fun resetCloudIndexingState(mediaType: MediaType){
        when(mediaType){
            MediaType.IMAGE -> CloudImageIndexListener.reset()
            MediaType.VIDEO -> {}
        }
    }

    private fun runInitialDedupeWorker(){
        DedupeWorker.run(application, null)
        sharedPrefs.edit { putBoolean(PrefsKeys.HAS_COMPLETED_INITIAL_DEDUPE_V2, true) }
    }
    private fun scheduleIndexWorker(){
        if (!imageEmbedStore.exists && !videoEmbedStore.exists) return
        IndexWorker.schedule(getApplication(), Pair(1L, TimeUnit.DAYS), Pair(1L, TimeUnit.DAYS))
    }
    private fun scheduleConceptsReminderWorker(){
        ConceptsReminderWorker.scheduleWorker(getApplication(), Pair(7L, TimeUnit.DAYS))
    }
}