package com.fpf.smartscan.core.data

import android.content.Context
import android.net.Uri
import android.util.Log
import com.fpf.smartscan.core.embeds.EmbeddingStoresFilesQuant
import com.fpf.smartscan.core.errors.AppException
import com.fpf.smartscan.core.utils.copyFromUri
import com.fpf.smartscan.core.utils.copyToUri
import com.fpf.smartscan.core.utils.hashFile
import com.fpf.smartscan.core.utils.unzipFiles
import com.fpf.smartscan.core.utils.zipFiles
import com.fpf.smartscansdk.core.embeddings.FileEmbeddingStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import java.io.File

class BackupManager(
    private val context: Context,
    private val dbName: String,
) {

    companion object {
        const val BACKUP_FILENAME = "smartscan_backup.zip"
        private const val HASH_FILENAME = "hash.txt"
        private const val TAG = "BackupManager"
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _backupEvent = MutableSharedFlow<BackupEvent>()
    val backupEvent = _backupEvent.asSharedFlow()

    private val _isBackupLoading = MutableStateFlow(false)
    val isBackupLoading: StateFlow<Boolean> = _isBackupLoading

    private val _isRestoreLoading = MutableStateFlow(false)
    val isRestoreLoading: StateFlow<Boolean> = _isRestoreLoading


    fun backup( uri: Uri){
        scope.launch {
            _isBackupLoading.value = true
            try {
                backupInternal(context.applicationContext, uri, dbName)
                _backupEvent.emit(BackupEvent(BackupEventType.BACKUP, success = true, "Backup successful"))
            } catch (e: AppException.BackupException) {
                _backupEvent.emit(BackupEvent(BackupEventType.BACKUP, success = false, e.message))
            } finally {
                _isBackupLoading.emit(false)
            }
        }
    }


    fun restore( uri: Uri) {
        scope.launch {
            _isRestoreLoading.value = true
            try {
                restoreInternal(context.applicationContext, uri)
                _backupEvent.emit(BackupEvent(BackupEventType.RESTORE, success = true, "Restore successful"))
            } catch (e: AppException.RestoreException) {
                _backupEvent.emit(BackupEvent(BackupEventType.RESTORE, success = false, e.message))
            } finally {
                _isRestoreLoading.emit(false)
            }
        }
    }
    fun checkCachedDb(context: Context): File?{
        val cachedDB = File(context.filesDir, MediaDatabase.DB_NAME)
        return if(cachedDB.exists()) cachedDB else null
    }

    fun restoreDbFromCache(context: Context, cachedDbFile: File){
        if(!cachedDbFile.exists()) return
        val dbPath = context.getDatabasePath(MediaDatabase.DB_NAME)
        Log.d(TAG, "Database cache found, restoring...")
        cachedDbFile.copyTo(dbPath, overwrite = true)
        cachedDbFile.delete()
    }

    private suspend fun isValidBackupFile(extractedFiles: List<File>): Boolean{
        val hashFile = extractedFiles.find { it.name == HASH_FILENAME }?: return false
        val hashesFromFile: List<String> = hashFile.readLines()
        if(hashesFromFile.isEmpty()) return false

        val otherFiles = extractedFiles.filterNot{it.name == HASH_FILENAME}
        val computedHashes = otherFiles.map{hashFile(it)}
        return hashesFromFile.toSet() == computedHashes.toSet()
    }

    private suspend fun backupInternal(context: Context, outputUri: Uri, dbName: String){
        val indexZipFile = File(context.cacheDir, BACKUP_FILENAME)
        val hashFile = File(context.cacheDir, HASH_FILENAME)
        val dbPath = context.getDatabasePath(dbName)

        val embedStoreFiles = getEmbedStoreFiles(context)
        val embedTombstoneFiles = getTombstoneFiles(embedStoreFiles)
        val filesToZip = listOf( hashFile, dbPath) + embedStoreFiles + embedTombstoneFiles

        try {
            if(embedStoreFiles.none{it.exists()}) throw AppException.BackupException("Missing index file(s)")
            val hashes: List<String> = filesToZip.filter { it.exists() && it != hashFile }.map{hashFile(it)}
            hashFile.writeText(hashes.joinToString("\n") )
            zipFiles(indexZipFile, filesToZip)
            copyToUri(context, outputUri, indexZipFile)
        }catch (e: Exception){
            Log.e(TAG, "Unknow backup error", e)
            throw AppException.BackupException(cause = e)
        }
        finally {
            indexZipFile.delete()
            hashFile.delete()
        }
    }

    private suspend fun restoreInternal(context: Context, uri: Uri){
        val indexZipFile = File(context.cacheDir, BACKUP_FILENAME)
        MediaDatabase.close()
        try {
            copyFromUri(context, uri, indexZipFile)
            val extractedFiles = unzipFiles(indexZipFile, context.filesDir)

            if(!isValidBackupFile(extractedFiles)){
                extractedFiles.forEach { it.delete() }
                throw AppException.RestoreException("Invalid backup file")
            }
        }
        catch (e: Exception){
            Log.e(TAG, "Unknow restore error", e)
            throw AppException.RestoreException(cause = e)
        }
        finally {
            indexZipFile.delete()
        }
    }

    private fun getEmbedStoreFiles(context: Context): List<File>{
        val imageEmbeddingStoreFile = File(context.filesDir, EmbeddingStoresFilesQuant.IMAGE)
        val videoEmbeddingStoreFile = File(context.filesDir,  EmbeddingStoresFilesQuant.VIDEO)
        val clusterEmbeddingStoreFile = File(context.filesDir, EmbeddingStoresFilesQuant.CLUSTER)
        val imageConceptEmbeddingStoreFile = File(context.filesDir, EmbeddingStoresFilesQuant.IMAGE_CONCEPT)
        val videoConceptEmbeddingStoreFile = File(context.filesDir,  EmbeddingStoresFilesQuant.VIDEO_CONCEPT)
        val conceptEmbedStoreFile = File(context.filesDir, EmbeddingStoresFilesQuant.CONCEPT)
        return listOf(
            imageEmbeddingStoreFile,
            videoEmbeddingStoreFile,
            clusterEmbeddingStoreFile,
            imageConceptEmbeddingStoreFile,
            videoConceptEmbeddingStoreFile,
            conceptEmbedStoreFile
        )
    }

    private fun getTombstoneFiles(embedStoreFiles: List<File>): List<File> = embedStoreFiles.map{ FileEmbeddingStore.getTombstoneFile(it) }
}


enum class BackupEventType {
    RESTORE,
    BACKUP,
}
data class BackupEvent (
    val type: BackupEventType,
    val success: Boolean,
    val message: String? = null
)