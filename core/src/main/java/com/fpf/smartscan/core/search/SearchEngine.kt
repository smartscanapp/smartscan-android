package com.fpf.smartscan.core.search

import android.content.Context
import android.util.Log
import com.fpf.smartscan.core.errors.AppException
import com.fpf.smartscan.core.media.MediaType
import com.fpf.smartscan.core.models.ModelRepository
import com.fpf.smartscansdk.core.embeddings.FileEmbeddingStore
import com.fpf.smartscansdk.core.embeddings.ImageEmbeddingProvider
import com.fpf.smartscansdk.core.embeddings.QueryResult
import com.fpf.smartscansdk.core.embeddings.TextEmbeddingProvider
import com.fpf.smartscansdk.core.embeddings.generatePrototypeEmbedding
import com.fpf.smartscansdk.core.embeddings.toQInt8Embed
import com.fpf.smartscansdk.core.media.getBitmapFromUri
import com.fpf.smartscansdk.ml.embeddings.clip.ClipImageEmbedder


class SearchEngine(
    private val dualEncoderVlm: Pair<TextEmbeddingProvider, ImageEmbeddingProvider>,
    private val modelRepository: ModelRepository,
    private val imageEmbedStore: FileEmbeddingStore,
    private val videoEmbedStore: FileEmbeddingStore,
    private val imageConceptEmbedStore: FileEmbeddingStore,
    private val videoConceptEmbedStore: FileEmbeddingStore,
    private val vlmTextSimThreshold: Float = 0.22f,
    private val vlmImageSimThreshold: Float = 0.5f,
    private val stSimThreshold: Float = 0.25f,
    ) {

    companion object {
        private const val TAG = "SearchEngine"
        private const val PROTOTYPE_TOP_K = 5
        private const val QUERY_SCORE_WEIGHT = 0.85f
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

        val scores = if(searchQuery.isDescriptionSearch){
            if(!miniLmTextEmbedder.isInitialized()) miniLmTextEmbedder.initialize()
            val stQueryEmbed = miniLmTextEmbedder.embed(query).toQInt8Embed()
            val stStore = getStStore(searchQuery.filter.mediaType)
            val stQueryResult = stStore.query(
                stQueryEmbed,
                topK = Int.MAX_VALUE,
                threshold = stSimThreshold,
                ids=searchQuery.filter.ids.toSet(),
                startDate = searchQuery.filter.startDate,
                endDate = searchQuery.filter.endDate,
                includeSims = true
            )
            stQueryResult.toSimsMap()
        }else {
            if(!dualEngineVlmTextEmbedder.isInitialized()) dualEngineVlmTextEmbedder.initialize()
            val queryEmbed = dualEngineVlmTextEmbedder.embed(query).toQInt8Embed()
            val vlmStore = getStore(searchQuery.filter.mediaType)

            val queryResult = vlmStore.query(
                queryEmbed,
                topK=Int.MAX_VALUE,
                threshold = vlmTextSimThreshold,
                ids=searchQuery.filter.ids.toSet(),
                startDate = searchQuery.filter.startDate,
                endDate = searchQuery.filter.endDate,
                includeSims = true
            )

            val vlmSims = queryResult.toSimsMap().toMutableMap()

            val topMatches = vlmStore.get(vlmSims.keys.take(PROTOTYPE_TOP_K))
            val usePrototypeReranking =  vlmSims.size >= PROTOTYPE_TOP_K * 2
            val prototype = if(usePrototypeReranking) generatePrototypeEmbedding(topMatches.map{it.embedding}) else null

            val reranked = prototype?.let { top ->
                val topMatchResult = vlmStore.query(
                    top,
                    topK = vlmSims.keys.size,
                    threshold = 0f,
                    ids=vlmSims.keys,
                    startDate = searchQuery.filter.startDate,
                    endDate = searchQuery.filter.endDate,
                    includeSims = true
                )

                val topMatchSims = topMatchResult.toSimsMap()

                vlmSims.keys.toList().forEach { id ->
                    val originalScore = vlmSims.getValue(id)
                    val secondaryScore = topMatchSims[id] ?: 0f
                    vlmSims[id] = QUERY_SCORE_WEIGHT * originalScore + (1f - QUERY_SCORE_WEIGHT) * secondaryScore
                }
                vlmSims.entries.sortedByDescending { it.value }.associate { it.toPair() }
            }
            reranked?: vlmSims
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

    private fun getStore(mediaType: MediaType) = if(mediaType == MediaType.VIDEO) videoEmbedStore else imageEmbedStore
    private fun getStStore(mediaType: MediaType) = if(mediaType == MediaType.VIDEO) videoConceptEmbedStore else imageConceptEmbedStore
}


fun QueryResult.toSimsMap(): Map<Long, Float> = this.sims?.let(this.ids::zip)?.toMap() ?: emptyMap()
