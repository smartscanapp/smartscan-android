package com.fpf.smartscan.workers

import com.fpf.smartscan.R
import android.content.Context
import android.content.pm.ServiceInfo
import android.util.Log
import androidx.work.*
import com.fpf.smartscan.core.data.media.MediaMetadataRepository
import com.fpf.smartscan.di.IMAGE_EMBED_STORE
import com.fpf.smartscansdk.core.embeddings.FileEmbeddingStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.fpf.smartscan.core.media.MediaType
import com.fpf.smartscan.notifications.NotificationChannels
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import kotlin.getValue
import androidx.core.app.NotificationCompat
import com.fpf.smartscansdk.core.embeddings.dedupe

class DedupeWorker(context: Context, workerParams: WorkerParameters) :
    CoroutineWorker(context, workerParams), KoinComponent {

    companion object {
        const val TAG = "DedupeWorker"
        private const val CACHED_IDS_FILE_PATH_KEY = "CACHED_IDS_FILE_PATH_KEY"
        private const val TEMP_FILE_PREFIX = "dedupe_"
        private const val TEMP_FILE_SUFFIX = ".bin"
        private const val DEDUPE_THRESHOLD = 0.985f
        private const val MAX_RETIRES = 3
        private const val SERVICE_NOTIFICATION_ID = 0

        private const val SERVICE_THRESHOLD_SIZE = 30_000


        fun run(context: Context, ids: List<Long>?) {
            val cacheIdsFilePath = ids?.let {
                val file = File.createTempFile(TEMP_FILE_PREFIX, TEMP_FILE_SUFFIX, context.cacheDir)
                cacheIds(file.absolutePath, it)
                file.absolutePath
            }
            val workRequest = OneTimeWorkRequestBuilder<DedupeWorker>()
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .setInputData(
                    workDataOf(CACHED_IDS_FILE_PATH_KEY to cacheIdsFilePath)
                )
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                TAG,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                workRequest
            )
        }

        private fun cacheIds( path: String, ids: List<Long>) {
            val file = File(path)
            file.parentFile?.mkdirs()

            DataOutputStream(
                BufferedOutputStream(FileOutputStream(file))
            ).use { output ->
                ids.forEach(output::writeLong)
            }
        }
    }

    private val mediaMetadataRepository: MediaMetadataRepository by inject()
    private val imageEmbedStore: FileEmbeddingStore by inject(IMAGE_EMBED_STORE)

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val cacheIdsFilePath = inputData.getString(CACHED_IDS_FILE_PATH_KEY)
            val cacheFile = cacheIdsFilePath?.let{ File(it) }
            val newIds = cacheFile?.let { readCachedIds(it) }?:emptySet()
            val currentDuplicates = mediaMetadataRepository.getIds(MediaType.IMAGE, isDuplicate = true).toSet()
            val storedEmbeds = imageEmbedStore.get().filterNot{ it.id in currentDuplicates }
            val (candidates, nonDuplicates) = if (newIds.isEmpty()) {
                Pair(storedEmbeds, emptyList())
            }  else {
                storedEmbeds.partition { it.id in newIds }
            }

            if(candidates.size > SERVICE_THRESHOLD_SIZE){
                setForeground(createForegroundInfo())
            }

//            val start = System.currentTimeMillis()

            val duplicateIds = withContext(Dispatchers.Default) {
                dedupe(candidates, DEDUPE_THRESHOLD, nonDuplicates)
            }
//            val time = System.currentTimeMillis() - start
//            Log.i(TAG, "Dedupe results | time=$time ms, duplicateIds=${duplicateIds.size}, candidates=${candidates.size}, nonDuplicates=${nonDuplicates.size}")

            if(duplicateIds.isNotEmpty()){
                mediaMetadataRepository.markDuplicates(duplicateIds, MediaType.IMAGE)
            }
            cacheFile?.delete()
            return@withContext Result.success()
        } catch (e: Exception) {
            Log.e(TAG, "Error deduping images", e)
            return@withContext if(runAttemptCount >= MAX_RETIRES ) Result.failure() else Result.retry()
        }
    }

    private fun createForegroundInfo(): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, NotificationChannels.DEDUPE_SERVICE)
            .setContentTitle(applicationContext.getString(R.string.notif_title_dedupe_service))
            .setSmallIcon(R.drawable.smartscan_logo)
            .build()

        return ForegroundInfo(
            SERVICE_NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
    }

    private fun readCachedIds(file: File): Set<Long>{
        val ids = mutableSetOf<Long>()

        if (file.exists()) {
            DataInputStream(
                BufferedInputStream(FileInputStream(file))
            ).use { input ->
                while (input.available() >= Long.SIZE_BYTES) {
                    ids += input.readLong()
                }
            }
        }
        return ids
    }
}
