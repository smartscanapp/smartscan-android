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
import com.fpf.smartscansdk.core.embeddings.getSimilarities
import com.fpf.smartscansdk.core.embeddings.normalizeL2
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

    // Lower than the usual CLIP similarity threshold because null-prompt subtraction shifts the cosine similarity distribution.
    private val vlmTextSimThreshold: Float = -0.02f,

    private val vlmImageSimThreshold: Float = 0.5f,
    private val conceptSimThreshold: Float = ConceptManager.DEFAULT_SIMILARITY_THRESHOLD,
    ) {

    companion object {
        private const val TAG = "SearchEngine"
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

    fun parseTextQuery(query: String): Pair<String?, String>{
        val regex = Regex("""^#([a-zA-Z0-9_]+)""")
        val match = regex.find(query)
        val tag = match?.groupValues?.get(1)
        val actualQueryStart = if(!tag.isNullOrBlank()) tag.length + 1 else 0
        val actualQuery = query.substring(actualQueryStart).trim()
        return Pair(tag, actualQuery)
    }

    private suspend fun textSearch(searchQuery: SearchQuery.TextQuery): List<Long> {
        val query = searchQuery.text
        if (query.isBlank()) {
            return emptyList()
        }
        require(searchQuery.filter.mediaType != null){"Media type is require"} // TODO: null searches both?
        if(!dualEngineVlmTextEmbedder.isInitialized())dualEngineVlmTextEmbedder.initialize()
        if(!miniLmTextEmbedder.isInitialized())miniLmTextEmbedder.initialize()

        // Remove the CLIP embedding's baseline (empty-prompt) component to suppress
        // background embedding bias and emphasize the query-specific semantic signal.
        val nullEmbed = dualEngineVlmTextEmbedder.embed("")
        val rawQuery = dualEngineVlmTextEmbedder.embed(query)
        val correctedQuery = normalizeL2(FloatArray(rawQuery.size){ i ->
            rawQuery[i] - nullEmbed[i]
        })
        val queryEmbed = correctedQuery.toQInt8Embed()

        val (queryClusterSims, interClusterSims) = getNearestClusters(queryEmbed, vlmTextSimThreshold, vlmImageSimThreshold)
        val clusterToItemsMap = getItemToClusterSimMap(searchQuery.filter.mediaType)

        val filterIds= buildSet {
            interClusterSims.forEach { (clusterId, _) -> clusterToItemsMap[clusterId]?.let{addAll(it)} }
            addAll(searchQuery.filter.ids)
        }

        val store = getStore(searchQuery.filter.mediaType)
        val queryResult = store.query(queryEmbed, Int.MAX_VALUE, vlmTextSimThreshold, filterIds,  startDate = searchQuery.filter.startDate, endDate = searchQuery.filter.endDate, includeSims = true)
        val vlmSims = queryResult.toSimsMap()
        val vlmItemClusterSims = mapItemsToClusterScores(vlmSims, queryClusterSims, clusterToItemsMap)
        val alpha = calculateVlmFusionWeight(vlmSims, vlmItemClusterSims)
        val combinedVlmSims = vlmSims.entries.associate { (key, value) ->
            val itemClusterSim = vlmItemClusterSims[key]
            key to (if (itemClusterSim != null) alpha * value + (1-alpha) * itemClusterSim else value)
        }.entries.sortedByDescending { it.value }.associate { it.key to it.value }

//        Log.d(TAG, "vlmSims: alpha=$alpha, mean=${vlmSims.values.average()}, min=${vlmSims.values.minOrNull()}, max=${vlmSims.values.maxOrNull()}")

        val miniLmQueryEmbed = miniLmTextEmbedder.embed(query).toQInt8Embed()
        val conceptStore = getConceptStore(searchQuery.filter.mediaType)
        val conceptQueryResult = conceptStore.query(miniLmQueryEmbed, Int.MAX_VALUE, conceptSimThreshold, searchQuery.filter.ids.toSet(),  startDate = searchQuery.filter.startDate, endDate = searchQuery.filter.endDate, includeSims = true)
        val miniLmSims = conceptQueryResult.toSimsMap()

        val topVlmEmbeds = store.get(combinedVlmSims.keys.take(10)).map { it.embedding }
        val vlmCohesion =  computeTopKCohesion(topVlmEmbeds)

        val topConceptEmbeds = conceptStore.get(miniLmSims.keys.take(10)).map { it.embedding }
        val stCohesion =  if(topConceptEmbeds.isNotEmpty()) computeTopKCohesion(topConceptEmbeds) else 0f

        val type = routeQuery(
            vlmScores = combinedVlmSims,
            stScores = miniLmSims,
            vlmCohesion = vlmCohesion,
            stCohesion=stCohesion
        )
        val scores = when (type) {
            SignalType.VLM -> combinedVlmSims
            SignalType.SENTENCE_TRANSFORMER -> miniLmSims
        }
        val cutOffScore = calculateRelevanceCutoff(scores.values.map{it.toDouble()})
        return scores.filter{it.value >= cutOffScore}.keys.toList()
    }

    private suspend fun imageSearch(context: Context, searchQuery: SearchQuery.ImageQuery): List<Long> {
        if(!dualEngineVlmImageEmbedder.isInitialized()) dualEngineVlmImageEmbedder.initialize()
        require(searchQuery.filter.mediaType != null){"Media type is require"} // TODO: null searches both?

        val bitmap = getBitmapFromUri(context, searchQuery.uri, ClipImageEmbedder.IMAGE_SIZE_X)
        val embedding = dualEngineVlmImageEmbedder.embed(bitmap)
        val queryEmbed= embedding.toQInt8Embed()
        val store = getStore(searchQuery.filter.mediaType)
        val (queryClusterSims, interClusterSims) = getNearestClusters(queryEmbed, vlmImageSimThreshold, 0.7f)
        val clusterToItemsMap = getItemToClusterSimMap(searchQuery.filter.mediaType)

        val filterIds= buildSet {
            interClusterSims.forEach { (clusterId, _) -> clusterToItemsMap[clusterId]?.let{addAll(it)} }
            addAll(searchQuery.filter.ids)
        }

        val queryResult = store.query(queryEmbed, Int.MAX_VALUE, vlmImageSimThreshold, ids= filterIds, startDate = searchQuery.filter.startDate, endDate = searchQuery.filter.endDate, includeSims = true)
        val vlmSims = queryResult.toSimsMap()
        val vlmItemClusterSims = mapItemsToClusterScores(vlmSims, queryClusterSims, clusterToItemsMap)
        val alpha = calculateVlmFusionWeight(vlmSims, vlmItemClusterSims)
        val combinedVlmSims = vlmSims.entries.associate { (key, value) ->
            val itemClusterSim = vlmItemClusterSims[key]
            key to (if (itemClusterSim != null) alpha * value + (1-alpha) * itemClusterSim else value)
        }.entries.sortedByDescending { it.value }.associate { it.key to it.value }
        val cutOffScore = calculateRelevanceCutoff(combinedVlmSims.values.map{it.toDouble()})
        return combinedVlmSims.filter{it.value >= cutOffScore}.keys.toList()
    }

    private suspend fun getNearestClusters(queryEmbed: Embedding, queryThreshold: Float, interClusterThreshold: Float): Pair< Map<Long, Float>,  Map<Long, Float>>{
        val result = clusterEmbedStore.query(queryEmbed, Int.MAX_VALUE, queryThreshold, includeSims = true)
        val sims = result.toSimsMap()

        val bestClusterId = sims.maxByOrNull { it.value }?.key
        val nearestClustersResult = bestClusterId?.let{
            clusterEmbedStore.get(it)
        }?.let { embed ->
            clusterEmbedStore.query(embed.embedding, Int.MAX_VALUE, interClusterThreshold, includeSims = true, ids = result.ids.toSet())
        }
        return Pair(sims, nearestClustersResult?.toSimsMap()?: mapOf())
    }

    private fun routeQuery(vlmScores: Map<Long, Float>, stScores: Map<Long, Float>, vlmCohesion: Float, stCohesion: Float, cohesionThreshold: Float = 1.5f): SignalType {
        val vlmStrength = calculateSignalStrength(vlmScores)
        val stStrength = calculateSignalStrength(stScores)
        val cohesionRatio = when{
            vlmCohesion == 0f && stCohesion == 0f -> 1f
            else -> stCohesion / vlmCohesion
        }

        val type =  when{
            (cohesionRatio >= cohesionThreshold) ||  (stStrength > vlmStrength) -> SignalType.SENTENCE_TRANSFORMER
            else -> SignalType.VLM
        }
//        Log.d(TAG, "type=$type, vlmStrength=$vlmStrength, stStrength=$stStrength, cohesionRatio=$cohesionRatio")
        return type
    }

    private fun calculateVlmFusionWeight(vlmQuerySims: Map<Long, Float>, vlmItemClusterSims: Map<Long, Float>, alpha: Float = 0.7f): Float{
        val vlmClusterSignalStrength = calculateSignalStrength(vlmItemClusterSims)
        val vlmItemSignalStrength = calculateSignalStrength(vlmQuerySims)
        return  when {
            vlmClusterSignalStrength <= 0.0 -> 1.0f
            vlmItemSignalStrength > vlmClusterSignalStrength -> alpha
            else -> 1 - alpha
        }
    }

    private fun calculateSignalStrength(signalScores: Map<Long, Float>, topK: Int = 10): Double {
        if (signalScores.isEmpty()) return 0.0

        val values = signalScores.values.map { it.toDouble() }
        val topMean = values.sortedDescending().take(minOf(topK, (values.size + 1) / 2)).average()
        val mean = values.average()
        val variance = values.sumOf { (it - mean) * (it - mean) } / values.size
        val std = sqrt(variance)

        if (std < 1e-9) return 0.0

        return (topMean - mean) / std
    }

    private fun computeTopKCohesion(embeddings: List<Embedding>): Float {
        val size = embeddings.size
        if (size < 2) return 0f

        val sims = getSimilarities(embeddings[0], embeddings.drop(1))
        if (sims.isEmpty()) return 0f

        val meanSim = sims.average().toFloat()
        val stdSim = sqrt(sims.map { (it - meanSim) * (it - meanSim) }.average()).toFloat()
        val maxSim = sims.maxOrNull() ?: return 0f
        val cohesion = (meanSim - stdSim) / maxSim

        // Logarithmic size weighting: rewards larger result sets with diminishing returns.
        val sizeWeight = ln(embeddings.size.toFloat() + 1f) / ln((size + 1).toFloat())

//        Log.d(TAG, "top k sims=$sims, size=${embeddings.size}, weight=$sizeWeight")
        return cohesion * sizeWeight
    }

    private fun getStore(mediaType: MediaType) = if(mediaType == MediaType.VIDEO) videoEmbedStore else imageEmbedStore
    private fun getConceptStore(mediaType: MediaType) = if(mediaType == MediaType.VIDEO) videoConceptEmbedStore else imageConceptEmbedStore
    private suspend fun getItemToClusterSimMap(mediaType: MediaType) = clusterCrossRefRepository.getClusterToMediaIdsMap().filterKeys{it.second == mediaType}.map{it.key.first to it.value}.associate { it.first to it.second }
}

private fun mapItemsToClusterScores(itemSimMap: Map<Long, Float>, clusterSims: Map<Long, Float>, clusterToMediaMap:  Map<Long, MutableSet<Long>>): Map<Long, Float>{
    val itemToCluster = buildMap {
        clusterToMediaMap.forEach { (clusterId, items) ->
            items.forEach { itemId -> put(itemId, clusterId) }
        }
    }
    return itemSimMap.keys.mapNotNull { itemId -> itemToCluster[itemId]?.let { clusterSims[it]?.let { sim -> itemId to sim } } }.toMap()
}

fun QueryResult.toSimsMap(): Map<Long, Float> = this.sims?.let(this.ids::zip)?.toMap() ?: emptyMap()

enum class SignalType {
    VLM,
    SENTENCE_TRANSFORMER
}