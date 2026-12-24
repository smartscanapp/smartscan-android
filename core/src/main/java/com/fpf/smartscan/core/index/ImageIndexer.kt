package com.fpf.smartscan.core.index

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import com.fpf.smartscan.core.data.media.MediaMetadataRepository
import com.fpf.smartscan.core.media.MediaItem
import com.fpf.smartscansdk.core.embeddings.Embedding
import com.fpf.smartscansdk.core.embeddings.StoredEmbedding
import com.fpf.smartscansdk.core.embeddings.EmbeddingStore
import com.fpf.smartscansdk.core.embeddings.ImageEmbeddingProvider
import com.fpf.smartscansdk.core.embeddings.toQInt8
import com.fpf.smartscansdk.core.media.getBitmapFromUri
import com.fpf.smartscansdk.core.processors.BatchProcessor
import com.fpf.smartscansdk.core.processors.Concurrency
import com.fpf.smartscansdk.core.processors.ProcessorListener
import com.fpf.smartscansdk.core.processors.ProcessorResult
import com.fpf.smartscansdk.ml.embeddings.clip.ClipImageEmbedder
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

class ImageIndexer(
    private val embedder: ImageEmbeddingProvider,
    private val store: EmbeddingStore,
    private val maxImageSize: Int = ClipImageEmbedder.IMAGE_SIZE_X,
    private val quantize: Boolean = false,
    private val mediaMetadataRepository: MediaMetadataRepository,
    private val context: Context,
    concurrency: Concurrency,
    listener: ProcessorListener<MediaItem>? = null,
    batchSize: Int = 10,
): BatchProcessor<MediaItem, Pair<MediaItem, Embedding>>( listener, concurrency, batchSize){

    override suspend fun onBatchComplete(batch: List<Pair<MediaItem, Embedding>>) {
        val embedsToStore = batch.map{
            StoredEmbedding(it.first.id, it.first.dateAdded, it.second)
        }
        // NonCancellable required to avoid file corruption if coroutine cancelled
        withContext(NonCancellable){
            store.add(embedsToStore)
        }
    }

    override suspend fun onProcess(item: MediaItem): Pair<MediaItem, Embedding> {
        val contentUri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, item.id)
        val bitmap = getBitmapFromUri(context.applicationContext, contentUri, maxImageSize)
        val output = embedder.embed(bitmap)
        val embedding = if(quantize) Embedding.QInt8(output.toQInt8()) else Embedding.F32(output)
        return Pair(item, embedding)
    }

    suspend fun index(items: List<MediaItem>): ProcessorResult{
        mediaMetadataRepository.insert(items)
        return run(items)
    }
}