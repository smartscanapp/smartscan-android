package com.fpf.smartscan.core.index

import android.util.Log
import com.fpf.smartscan.core.media.MediaMetadata
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import com.fpf.smartscansdk.core.processors.ProcessorListener
import com.fpf.smartscansdk.core.processors.ProcessorResult

abstract class BaseIndexListener(protected val tag: String) : ProcessorListener<MediaMetadata> {
    private val _progress = MutableStateFlow(0f)
    val progress: StateFlow<Float> = _progress

    private val _indexingStatus = MutableStateFlow(IndexingStatus.IDLE)
    val indexingStatus: StateFlow<IndexingStatus> = _indexingStatus

    private val _result = MutableStateFlow<ProcessorResult?>(null)
    val result: StateFlow<ProcessorResult?> = _result

    abstract val itemName: String

    override suspend fun onProgress(progress: Float) {
        _progress.value = progress
    }

    override suspend fun onActive() {
        _indexingStatus.value = IndexingStatus.ACTIVE
    }

    override suspend fun onComplete( result: ProcessorResult.Success) {
        _result.value = result
        _indexingStatus.value = IndexingStatus.COMPLETE
        _progress.value = 0f
    }

    override suspend fun onFail(result: ProcessorResult.Failure) {
        _result.value = result
        _indexingStatus.value = IndexingStatus.FAILED
        _progress.value = 0f
    }

    override suspend fun onError(error: Exception, item: MediaMetadata) {
        Log.e(tag, "Error during processing", error)
    }

    override suspend fun onCancel() {
        Log.w(tag, "Cloud indexing job cancelled")
        _indexingStatus.value = IndexingStatus.CANCELLED
        _progress.value = 0f
    }

    fun reset(){
        _indexingStatus.value = IndexingStatus.IDLE
        _progress.value = 0f
        _result.value = null
    }
}

object ImageIndexListener : BaseIndexListener(
    tag = "ImageIndexListener"
) {
    override val itemName: String = "Image"
}

object VideoIndexListener : BaseIndexListener(
    tag = "VideoIndexListener"

) {
    override val itemName: String = "Video"
}