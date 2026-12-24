package com.fpf.smartscan.core.index

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import android.util.Log
import com.fpf.smartscan.core.media.videos.frames.TemporalDHashFramerSelector
import com.fpf.smartscan.core.media.videos.frames.VideoFrameSelector
import com.fpf.smartscan.core.data.media.MediaMetadataRepository
import com.fpf.smartscan.core.media.MediaMetadata
import com.fpf.smartscansdk.core.embeddings.Embedding
import com.fpf.smartscansdk.core.embeddings.StoredEmbedding
import com.fpf.smartscansdk.core.embeddings.EmbeddingStore
import com.fpf.smartscansdk.core.embeddings.ImageEmbeddingProvider
import com.fpf.smartscansdk.core.embeddings.embedBatch
import com.fpf.smartscansdk.core.embeddings.generatePrototypeEmbedding
import com.fpf.smartscansdk.core.embeddings.toF32
import com.fpf.smartscansdk.core.embeddings.toF32Embed
import com.fpf.smartscansdk.core.embeddings.toQInt8
import com.fpf.smartscansdk.core.processors.BatchProcessor
import com.fpf.smartscansdk.core.processors.Concurrency
import com.fpf.smartscansdk.core.processors.ProcessorListener
import com.fpf.smartscansdk.core.processors.ProcessorResult
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

class VideoIndexer(
    private val embedder: ImageEmbeddingProvider,
    private val frameCount: Int = 10,
    private val width: Int,
    private val height: Int,
    private val store: EmbeddingStore,
    private val mediaMetadataRepository: MediaMetadataRepository,
    private val quantize: Boolean = false,
    private val frameSelector: VideoFrameSelector = TemporalDHashFramerSelector(),
    private val context: Context,
    concurrency: Concurrency,
    listener: ProcessorListener<MediaMetadata>? = null,
    batchSize: Int = 10,
): BatchProcessor<MediaMetadata, Pair<MediaMetadata, Embedding>>( listener, concurrency, batchSize){

    override suspend fun onBatchComplete( batch: List<Pair<MediaMetadata, Embedding>>) {
        val embedsToStore = batch.map{
            StoredEmbedding(it.first.id, it.first.dateAdded, it.second)
        }
        // NonCancellable required to avoid file corruption if coroutine cancelled
        withContext(NonCancellable){
            store.add(embedsToStore)
        }
    }

    override suspend fun onProcess(item: MediaMetadata): Pair<MediaMetadata, Embedding> {
        val contentUri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, item.id)

        val selectedFrames = frameSelector.selectFrames(
            context = context.applicationContext,
            uri = contentUri,
            frameCount = frameCount,
            outputWidth = width,
            outputHeight = height,
        )

        val rawEmbeddings = embedBatch(embedder, selectedFrames.map { it.bitmap }, batchSize = batchSize, concurrency = concurrency)

        val frameEmbeds = rawEmbeddings
            .mapIndexed { index, floats ->
                StoredEmbedding(
                    index.toLong(),
                    System.currentTimeMillis(),
                    floats.toF32Embed()
                )
            }
            .associateBy { it.id }

//        Log.d("VideoIndexer", "frameCount=$frameCount, selectedFrames=${selectedFrames.size}, ")

        val filteredFrames = frameEmbeds.map { it.value.embedding.toF32() }
        val output = generatePrototypeEmbedding(filteredFrames)

        val embedding = if (quantize) {
            Embedding.QInt8(output.toQInt8())
        } else {
            Embedding.F32(output)
        }
        return Pair(item, embedding)
    }

    suspend fun index(items: List<MediaMetadata>): ProcessorResult{
        mediaMetadataRepository.insert(items)
        return run(items)
    }
}