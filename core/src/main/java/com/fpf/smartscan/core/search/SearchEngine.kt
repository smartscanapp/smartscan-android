package com.fpf.smartscan.core.search

import android.content.Context
import android.util.Log
import com.fpf.smartscan.core.concepts.ConceptManager
import com.fpf.smartscan.core.data.clusters.ClusterCrossRefRepository
import com.fpf.smartscan.core.errors.AppException
import com.fpf.smartscan.core.media.MediaType
import com.fpf.smartscan.core.models.ModelRepository
import com.fpf.smartscansdk.core.embeddings.Embedding
import com.fpf.smartscansdk.core.embeddings.FileEmbeddingStore
import com.fpf.smartscansdk.core.embeddings.ImageEmbeddingProvider
import com.fpf.smartscansdk.core.embeddings.QueryResult
import com.fpf.smartscansdk.core.embeddings.TextEmbeddingProvider
import com.fpf.smartscansdk.core.embeddings.dot
import com.fpf.smartscansdk.core.embeddings.toQInt8Embed
import com.fpf.smartscansdk.core.media.getBitmapFromUri
import com.fpf.smartscansdk.ml.embeddings.clip.ClipImageEmbedder
import kotlin.math.ln
import kotlin.math.sqrt

class SearchEngine(
    private val dualEncoderVlm: Pair<TextEmbeddingProvider, ImageEmbeddingProvider>,
    private val modelRepository: ModelRepository,
    private val imageEmbedStore: FileEmbeddingStore,
    private val videoEmbedStore: FileEmbeddingStore,
    private val imageConceptEmbedStore: FileEmbeddingStore,
    private val videoConceptEmbedStore: FileEmbeddingStore,
    private val clusterEmbedStore: FileEmbeddingStore,
    private val clusterCrossRefRepository: ClusterCrossRefRepository,
    private val vlmTextSimThreshold: Float = 0.2f,
    private val vlmImageSimThreshold: Float = 0.5f,
    private val conceptSimThreshold: Float = ConceptManager.DEFAULT_SIMILARITY_THRESHOLD,
    ) {

    companion object {
        private const val TAG = "SearchEngine"
        private const val COHESION_TOP_K = 10
    }

     private val dualEngineVlmTextEmbedder: TextEmbeddingProvider
         get() = dualEncoderVlm.first

    private val dualEngineVlmImageEmbedder: ImageEmbeddingProvider
        get() = dualEncoderVlm.second

    private val miniLmTextEmbedder by lazy {modelRepository.getMiniLmTextEmbedder()}

    suspend fun search(context: Context, searchQuery: SearchQuery): List<Long>{
        try {
            require(searchQuery.filter.mediaType != null){"Media type is require"} // TODO: null searches both?
            val store = getStore(searchQuery.filter.mediaType!!)
            if(!store.exists) return emptyList()

            return when(searchQuery) {
                is SearchQuery.ImageQuery -> imageSearch(context, searchQuery)
                is SearchQuery.TextQuery -> textSearch(searchQuery)
            }
        }catch (e: Exception) {
            Log.e(TAG, "Search engine error", e)
            throw AppException.SearchException(cause = e)
        }
    }

    private suspend fun textSearch(searchQuery: SearchQuery.TextQuery): List<Long> {
        val query = searchQuery.text
        if (query.isBlank()) {
            return emptyList()
        }
        require(searchQuery.filter.mediaType != null){"Media type is require"} // TODO: null searches both?
        if(!dualEngineVlmTextEmbedder.isInitialized())dualEngineVlmTextEmbedder.initialize()
        if(!miniLmTextEmbedder.isInitialized())miniLmTextEmbedder.initialize()

        val scores = if(searchQuery.isDescriptionSearch){
            val stQueryEmbed = miniLmTextEmbedder.embed(query).toQInt8Embed()
            val stStore = getStStore(searchQuery.filter.mediaType)
            val stQueryResult = stStore.query(stQueryEmbed, Int.MAX_VALUE, conceptSimThreshold, searchQuery.filter.ids.toSet(),  startDate = searchQuery.filter.startDate, endDate = searchQuery.filter.endDate, includeSims = true)
            stQueryResult.toSimsMap()
        }else{
            val queryEmbed = dualEngineVlmTextEmbedder.embed(query).toQInt8Embed()
            val vlmStore = getStore(searchQuery.filter.mediaType)
            val queryResult = vlmStore.query(queryEmbed, Int.MAX_VALUE, vlmTextSimThreshold, searchQuery.filter.ids.toSet(),  startDate = searchQuery.filter.startDate, endDate = searchQuery.filter.endDate, includeSims = true)
            queryResult.toSimsMap()
        }

        val cutOffScore = calculateRelevanceCutoff(scores.values.map{it.toDouble()})
        return scores.filter{it.value >= cutOffScore}.keys.toList()
    }

    private suspend fun imageSearch(context: Context, searchQuery: SearchQuery.ImageQuery): List<Long> {
        if(!dualEngineVlmImageEmbedder.isInitialized()) dualEngineVlmImageEmbedder.initialize()
        require(searchQuery.filter.mediaType != null){"Media type is require"} // TODO: null searches both?

        val bitmap = getBitmapFromUri(context, searchQuery.uri, ClipImageEmbedder.IMAGE_SIZE_X)
        val queryEmbed= dualEngineVlmImageEmbedder.embed(bitmap).toQInt8Embed()

        val store = getStore(searchQuery.filter.mediaType)
        val queryResult = store.query(queryEmbed, Int.MAX_VALUE, vlmImageSimThreshold, ids= searchQuery.filter.ids.toSet(), startDate = searchQuery.filter.startDate, endDate = searchQuery.filter.endDate, includeSims = true)
        val vlmSims = queryResult.toSimsMap()
        val cutOffScore = calculateRelevanceCutoff(vlmSims.values.map{it.toDouble()})
        return vlmSims.filter{it.value >= cutOffScore}.keys.toList()
    }

    private fun computeTopKCohesion(embeddings: List<Embedding>): Float {
        val size = embeddings.size
        if (size < 2) return 0f

        val sims = embeddings.drop(1) dot embeddings[0]
        if (sims.isEmpty()) return 0f

        val meanSim = sims.average().toFloat()
        val stdSim = sqrt(sims.map { (it - meanSim) * (it - meanSim) }.average()).toFloat()
        val maxSim = sims.maxOrNull() ?: return 0f
        val cohesion = (meanSim - stdSim) / maxSim

        // Logarithmic size weighting: rewards larger result sets with diminishing returns.
        val sizeWeight = ln(size.toFloat() + 1f) / ln((size + 1).toFloat())

//        Log.d(TAG, "top k sims=$sims, size=${embeddings.size}, weight=$sizeWeight")
        return cohesion * sizeWeight
    }

    private fun getStore(mediaType: MediaType) = if(mediaType == MediaType.VIDEO) videoEmbedStore else imageEmbedStore
    private fun getStStore(mediaType: MediaType) = if(mediaType == MediaType.VIDEO) videoConceptEmbedStore else imageConceptEmbedStore
}


fun QueryResult.toSimsMap(): Map<Long, Float> = this.sims?.let(this.ids::zip)?.toMap() ?: emptyMap()
