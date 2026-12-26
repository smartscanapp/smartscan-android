package com.fpf.smartscan.core.cluster

import android.content.Context
import android.util.Log
import com.fpf.smartscan.core.collections.CollectionManager
import com.fpf.smartscan.core.collections.MediaCollection
import com.fpf.smartscan.core.data.clusters.ClusterCrossRefRepository
import com.fpf.smartscan.core.data.clusters.ClusterMetadataRepository
import com.fpf.smartscan.core.data.mappers.toIncrementalClusterMetadata
import com.fpf.smartscan.core.embeds.EmbeddingStoresFilesQuant
import com.fpf.smartscan.core.media.MediaItem
import com.fpf.smartscan.core.media.MediaType
import com.fpf.smartscan.core.search.toSimsMap
import com.fpf.smartscan.core.utils.reservoirSample
import com.fpf.smartscansdk.core.cluster.Cluster
import com.fpf.smartscansdk.core.cluster.IncrementalClusterer
import com.fpf.smartscansdk.core.embeddings.Embedding
import com.fpf.smartscansdk.core.embeddings.FileEmbeddingStore
import com.fpf.smartscansdk.core.embeddings.StoredEmbedding
import com.fpf.smartscansdk.core.embeddings.dot
import com.fpf.smartscansdk.core.embeddings.generatePrototypeEmbedding
import com.fpf.smartscansdk.core.embeddings.toQInt8Embed
import kotlinx.coroutines.flow.first
import java.io.File
import kotlin.collections.map
import kotlin.collections.mapNotNull
import kotlin.math.sqrt
import kotlin.random.Random

class ClusterManager(
    private val clusterEmbedStore: FileEmbeddingStore,
    private val imageEmbedStore: FileEmbeddingStore,
    private val videoEmbedStore: FileEmbeddingStore,
    private val clusterCrossRefRepository: ClusterCrossRefRepository,
    private val clusterMetadataRepository: ClusterMetadataRepository,
): CollectionManager<MediaItem, MediaCollection> {
    companion object {
        private const val LARGE_DATASET_SIZE: Int = 10000
        private const val MIN_SAMPLE_SIZE: Int = 500
        private const val MAX_SAMPLE_SIZE: Int = 5000
        private const val SEED: Int = 72

        private val CLUSTER_STATS_TOP_K: Int? = null

        const val TAG = "ClusterManager"
    }

    private var idCount: Long = 0L

    val allCollectionsFlow = clusterMetadataRepository.getCollections()

    override suspend fun merge(primaryCollectionId: Long, secondaryCollectionIds: List<Long>){
        val otherClustersCrossRefs = clusterCrossRefRepository.getByClusterIds(secondaryCollectionIds)
        val updatedClusterCrossRefs = otherClustersCrossRefs.map { it.copy(clusterId = primaryCollectionId) }
        clusterCrossRefRepository.upsertClusterCrossRefs(updatedClusterCrossRefs)

        // Delete clusters which are being merged (cascades all related crossrefs)
        clusterMetadataRepository.deleteMetadata(secondaryCollectionIds)
        clusterEmbedStore.remove(secondaryCollectionIds)
        sync(primaryCollectionId)
    }

    override suspend fun move(items: Set<MediaItem>, newCollectionId: Long, currentCollectionId: Long){
        val crossRefs = items.map { ClusterCrossRef(clusterId = newCollectionId, mediaId = it.id, mediaType = it.type) }
        clusterCrossRefRepository.upsertClusterCrossRefs(crossRefs)
        listOf(currentCollectionId, newCollectionId).forEach { sync(it) }
    }

    suspend fun assign(items: Set<MediaItem>, clusterId: Long){
        val crossRefs = items.map { ClusterCrossRef(clusterId = clusterId, mediaId = it.id, mediaType = it.type) }
        clusterCrossRefRepository.upsertClusterCrossRefs(crossRefs)
    }

    override suspend fun rename(collectionId: Long, name: String){
        val metadata = clusterMetadataRepository.getMetadata(collectionId)?: return
        val updatedMeta = metadata.copy(label = name)
        clusterMetadataRepository.updateMetadata(updatedMeta)
    }

    override suspend fun getCollections(): List<MediaCollection> = allCollectionsFlow.first()


    suspend fun cluster(unclusterItems: Map<Long, MediaType>, seeds: List<Cluster> = emptyList()) {
        val [images, videos] = unclusterItems.keys.partition {
            unclusterItems[it] == MediaType.IMAGE
        }

        val embeds = buildMap{
            imageEmbedStore.get(images).forEach { put(it.id to MediaType.IMAGE, it) }
            videoEmbedStore.get(videos).forEach { put(it.id to MediaType.VIDEO, it) }
        }

        if (embeds.isEmpty()) return

        val existingClusters = getAllClusters()
        val defaultThreshold = if (existingClusters.isEmpty()) {
            getDefaultThresholdFromSample(
                embeds.values.toList(),
                (embeds.size * 0.01).toInt().coerceIn(MIN_SAMPLE_SIZE, MAX_SAMPLE_SIZE)
            )
        } else getDefaultThreshold(existingClusters)

        val sorted = embeds.entries.sortedBy { it.key.first }

        val clusterer = IncrementalClusterer(
            clusterStatsTopK = CLUSTER_STATS_TOP_K,
            existingClusters = (existingClusters.values + seeds).associateBy { it.clusterId },
            defaultThreshold = defaultThreshold,
            similarityAlpha = 0.975f,
            temporalWeight = 0.05f,
            itemTimestamps = sorted.associate { it.key to it.value.date }
        )

        var result = clusterer.cluster(sorted.associate { it.key to it.value.embedding })
        var consecutiveLowAcceptance = 0

        while (result.clusters.values.any { it.metadata.prototypeSize == 1 } && consecutiveLowAcceptance < 2) {
            val fit = recoverSingletons(result) ?: break
            fit.log()

            val accepted = fit.accepted.keys.associateWith { it.second }

            consecutiveLowAcceptance = if (accepted.size <= 1) consecutiveLowAcceptance + 1 else 0

            if (accepted.isNotEmpty()) {
                val cluster = seedCluster(accepted.keys.associate { it.first to it.second }, null)

                result = result.copy(
                    clusters = result.clusters + (cluster.clusterId to cluster),
                    assignments = (result.assignments + accepted.keys.associateWith { cluster.clusterId }).toMutableMap()
                )
            }
        }
        updateClustersAndAssign(result, existingClusters.keys)
    }


    suspend fun sync(clusterId: Long){
        val clusterCrossRefs = clusterCrossRefRepository.getByClusterIds(listOf(clusterId))

        // Delete cluster from embed store if there is no items in cluster
        if(clusterCrossRefs.isEmpty()) {
            clusterEmbedStore.remove(listOf(clusterId))
            return
        }

        val [imageCrossRefs, videoCrossRefs] = clusterCrossRefs.partition{it.mediaType == MediaType.IMAGE}
        val embeddings = mutableListOf<Embedding>()
        embeddings.addAll(imageEmbedStore.get(imageCrossRefs.map{it.mediaId}).map {it.embedding})
        embeddings.addAll(videoEmbedStore.get(videoCrossRefs.map{it.mediaId}).map{it.embedding})

        val [prototypeEmbedding, meanSim, stdSim] = computeClusterMetrics(embeddings)
        val oldStoredEmbed = clusterEmbedStore.get(clusterId)?: error("Cluster embedding not found")
        val updatedStoredEmbed = oldStoredEmbed.copy(embedding = prototypeEmbedding)
        val clusterMetadata = clusterMetadataRepository.getMetadata(clusterId)?: return
        val updatedMetadata = clusterMetadata.copy(meanSimilarity = meanSim, stdSimilarity = stdSim, prototypeSize = embeddings.size)
        clusterEmbedStore.update(updatedStoredEmbed)
        clusterMetadataRepository.updateMetadata(updatedMetadata)
    }

    suspend fun seedCluster(items: Set<MediaItem>, name: String?): Cluster {
        return  seedCluster(items.associate { it.id to it.type }, name)
    }

    suspend fun seedCluster(items: Map<Long, MediaType>, name: String?): Cluster {
        val [meta, embed] = createCluster(items, name)
        return Cluster(
            clusterId = meta.clusterId,
            embedding = embed.embedding,
            metadata = meta.toIncrementalClusterMetadata()
        )
    }

    suspend fun syncEmbedsWithRoom(){
        val clusterIdsFromRoom = clusterMetadataRepository.getClusterIds().toSet()
        val clusterIdsFromEmbedStore = clusterEmbedStore.get().map{it.id}
        val clustersIdsToPurge = clusterIdsFromEmbedStore.filterNot { it in clusterIdsFromRoom}
        if(clustersIdsToPurge.isNotEmpty()) {
            val removed = clusterEmbedStore.remove(clustersIdsToPurge)
            Log.d(TAG, "Purged $removed clusters")
        }
    }

    suspend fun createNewClusterAndMoveItems(items: Set<MediaItem>, newClusterLabel: String, oldClusterId: Long){
        val [metadata, embed] = createCluster(items, newClusterLabel)
        insertCluster(embed, metadata)
        assign(items, metadata.clusterId)
        sync(oldClusterId)
    }


    suspend fun getClustersMatchingMedia(mediaId: Long, mediaType: MediaType): List<StoredClusterMetadata>{
        return clusterMetadataRepository.getClustersForMedia(mediaId, mediaType)
    }

    suspend fun getClustersMatchingMedia(mediaIds: List<Long>, mediaType: MediaType): List<StoredClusterMetadata>{
        return clusterMetadataRepository.getClustersForMedia(mediaIds, mediaType)
    }
    suspend fun deleteAllClusters(context: Context){
        File(context.filesDir, EmbeddingStoresFilesQuant.CLUSTER).delete()
        clusterMetadataRepository.clear() // cascades crossrefs
    }

    private suspend fun getAllClusters(): Map<Long, Cluster> {
        return if (clusterEmbedStore.exists) {
            val metadataMap = clusterMetadataRepository.getAllMetadataAsMap()

            clusterEmbedStore.get().mapNotNull { cluster ->
                metadataMap[cluster.id]?.let { meta ->
                    cluster.id to Cluster(cluster.id, cluster.embedding, meta.toIncrementalClusterMetadata())
                }
            }.toMap()
        } else emptyMap()
    }

    private suspend fun updateClustersAndAssign(clusterResult: MediaClusterResult, existingClusterIds: Set<Long>) {
        val [existingClusters, newClusters] = clusterResult.clusters.values.partition { it.clusterId in existingClusterIds }

        val existingMetadata = existingClusters.map {
            StoredClusterMetadata(
                clusterId = it.clusterId,
                prototypeSize = it.metadata.prototypeSize,
                meanSimilarity = it.metadata.meanSimilarity,
                stdSimilarity = it.metadata.stdSimilarity,
                label = it.metadata.label
            )
        }

        val newMetadata = newClusters.map {
            StoredClusterMetadata(
                clusterId = it.clusterId,
                prototypeSize = it.metadata.prototypeSize,
                meanSimilarity = it.metadata.meanSimilarity,
                stdSimilarity = it.metadata.stdSimilarity,
                label = it.metadata.label
            )
        }

        clusterMetadataRepository.updateMetadata(existingMetadata)
        clusterMetadataRepository.insertMetadata(newMetadata)

        val existingEmbeds = existingClusters.map {
            StoredEmbedding(
                id = it.clusterId,
                embedding = it.embedding.toQInt8Embed(),
                date = System.currentTimeMillis()
            )
        }

        val newEmbeds = newClusters.map {
            StoredEmbedding(
                id = it.clusterId,
                embedding = it.embedding.toQInt8Embed(),
                date = System.currentTimeMillis()
            )
        }

        clusterEmbedStore.add(newEmbeds)
        clusterEmbedStore.update(existingEmbeds)

        val crossRefs = clusterResult.assignments.mapNotNull {
            val mediaType = it.key.second
            ClusterCrossRef(clusterId = it.value, mediaId = it.key.first, mediaType = mediaType)
        }
        clusterCrossRefRepository.upsertClusterCrossRefs(crossRefs)

        clusterResult.merges?.let { merges ->
            for ([primaryCluster, secondaryClusters] in merges.entries){
                merge(primaryCluster, secondaryClusters)
            }
        }
    }

    private suspend fun insertCluster(embed: StoredEmbedding, metadata: StoredClusterMetadata){
        clusterEmbedStore.add(embed)
        clusterMetadataRepository.insertMetadata(metadata)
    }

    private suspend fun createCluster(items: Map<Long, MediaType>, clusterLabel: String?): Pair<StoredClusterMetadata, StoredEmbedding>{
        val itemEmbeds = buildList {
            addAll(imageEmbedStore.get(items.keys.toList()))
            addAll(videoEmbedStore.get(items.keys.toList()))
        }

        val clusterId = generateId()
        val [metadata, prototype] = if(itemEmbeds.size == 1) {
            val defaultThreshold = getDefaultThreshold(getAllClusters())
            val meta = StoredClusterMetadata(
                clusterId = clusterId,
                prototypeSize = itemEmbeds.size,
                meanSimilarity = defaultThreshold,
                stdSimilarity = 0f,
                label = clusterLabel,
            )
            val prototypeEmbedding = itemEmbeds.first().embedding
            Pair(meta, prototypeEmbedding)
        }else{
            val [prototypeEmbedding, meanSim, stdSim] = computeClusterMetrics(itemEmbeds.map { it.embedding })

            val meta = StoredClusterMetadata(
                clusterId = clusterId,
                prototypeSize = itemEmbeds.size,
                meanSimilarity = meanSim,
                stdSimilarity = stdSim,
                label = clusterLabel,
            )

            Pair(meta, prototypeEmbedding)
        }
        return Pair(metadata, StoredEmbedding(
            id = clusterId,
            embedding = prototype.toQInt8Embed(),
            date = System.currentTimeMillis()
        ))
    }
    private suspend fun createCluster(items: Set<MediaItem>, clusterLabel: String?): Pair<StoredClusterMetadata, StoredEmbedding>{
        return createCluster(items.associate { it.id to it.type }, clusterLabel)
    }

    private fun getDefaultThresholdFromSample(items: List<StoredEmbedding>, n: Int): Float{
        val sample = getSample(items, n)
        val sortedItems = sample.sortedBy { it.id }
        val clusterer = IncrementalClusterer(
            clusterStatsTopK = CLUSTER_STATS_TOP_K,
            defaultThreshold = 0.6f,
            itemTimestamps = sortedItems.associate { it.id to it.date}
        )
        val result = clusterer.cluster(sortedItems.associate { it.id to it.embedding})
        return getDefaultThreshold(result.clusters)
    }

    private fun getDefaultThreshold(clusters: Map<Long, Cluster>): Float = clusters.values.map{it.metadata.meanSimilarity - it.metadata.stdSimilarity}.average().toFloat()

    private fun getSample(items: List<StoredEmbedding>, n: Int): List<StoredEmbedding>{
        return if(items.size > LARGE_DATASET_SIZE ) {
            reservoirSample(items, n, seed = SEED)
        } else {
            items.shuffled(Random(SEED)).take(n)
        }
    }

    fun computeClusterMetrics(embeddings: List<Embedding> ): Triple<Embedding, Float, Float>{
        val prototypeEmbedding = generatePrototypeEmbedding(embeddings)
        val sims = embeddings dot prototypeEmbedding
        val meanSim = sims.average().toFloat()
        val stdSim = sqrt(sims.map { (it - meanSim) * (it - meanSim) }.average()).toFloat()
        return Triple(prototypeEmbedding, meanSim, stdSim)
    }

    private fun generateId(): Long {
        val id = System.currentTimeMillis() + idCount
        ++idCount
        return id
    }


    suspend fun recoverSingletons(
        result: MediaClusterResult,
        k: Float = 2f,
        relaxation: Float = 0.5f,
        split: Float = 0.5f,
    ): AdaptiveClusterValidationResult<TypedMediaId>? {


        val roleModel = result.clusters.values
            .filter { it.metadata.prototypeSize >= 5 }
            .maxByOrNull { it.metadata.meanSimilarity }

        val roleModelItems = result.assignments
            .filterValues { it == roleModel?.clusterId }
            .keys

        val roleModelImages = roleModelItems
            .filter { it.second == MediaType.IMAGE }
            .map { it.first }

        val roleModelVideos = roleModelItems
            .filter { it.second == MediaType.VIDEO }
            .map { it.first }

        val roleModelEmbeddings = buildList {
            addAll(imageEmbedStore.get(roleModelImages).map { it.embedding })
            addAll(videoEmbedStore.get(roleModelVideos).map { it.embedding })
        }

        val candidates = mutableMapOf<Long, Cluster>()
        val others = mutableMapOf<Long, Cluster>()

        result.clusters.forEach { (key, value) ->
            if (value.metadata.prototypeSize == 1) {
                candidates[key] = value
            } else {
                others[key] = value
            }
        }
        val candidateItems = result.assignments
            .filterValues { it in candidates.keys }
            .keys

        val otherItems = result.assignments
            .filterValues { it in others.keys }
            .keys

        val candidateImages = candidateItems
            .filter { it.second == MediaType.IMAGE }
            .map { it.first }

        val candidateVideos = candidateItems
            .filter { it.second == MediaType.VIDEO }
            .map { it.first }

        val candidateEmbeddings = buildMap {
            imageEmbedStore.get(candidateImages).forEach {
                put(TypedMediaId(it.id, MediaType.IMAGE), it.embedding)
            }
            videoEmbedStore.get(candidateVideos).forEach {
                put(TypedMediaId(it.id, MediaType.VIDEO), it.embedding)
            }
        }

        val candidatePrototype = generatePrototypeEmbedding(
            candidates.map { it.value.embedding }
        )

        val [hasImages, hasVideos] = result.assignments.keys.fold(false to false) { [images, videos], [_, type] ->
            (images || type == MediaType.IMAGE) to (videos || type == MediaType.VIDEO)
        }

        suspend fun queryUnrelated(store: FileEmbeddingStore): Map<Long, Float> {
            return store.query(
                candidatePrototype.toQInt8Embed(),
                topK = Int.MAX_VALUE,
                threshold = Float.NEGATIVE_INFINITY,
                ids = otherItems.map { it.first }.toSet(),
                includeSims = true
            ).toSimsMap()
        }

        val unrelatedScores = buildList {
            if (hasImages) {
                addAll(queryUnrelated(imageEmbedStore).map { [id, sim] ->
                    Triple(id, MediaType.IMAGE, sim)
                })
            }
            if (hasVideos) {
                addAll(queryUnrelated(videoEmbedStore).map { [id, sim] ->
                    Triple(id, MediaType.VIDEO, sim)
                })
            }
        }.sortedByDescending { it.third }.takeLast(candidates.size)

        val unrelatedEmbeddings = buildMap {
            unrelatedScores.forEach { [id, type, _] ->
                val store = if (type == MediaType.IMAGE) imageEmbedStore else videoEmbedStore
                val embedding = store.get(listOf(id)).first()
                put(TypedMediaId(id, type), embedding.embedding)
            }
        }

        if (candidateEmbeddings.size < 2 || roleModelEmbeddings.isEmpty() || unrelatedEmbeddings.isEmpty()) {
            Log.w(TAG, "Insufficient embeddings: candidates=${candidateEmbeddings.size}, roleModels=${roleModelEmbeddings.size}, unrelated=${unrelatedEmbeddings.size}")
            return null
        }

        return adaptiveClusterValidation(
            roleModelEmbeddings = roleModelEmbeddings,
            candidateEmbeddings = candidateEmbeddings,
            negativeEmbeddings = unrelatedEmbeddings,
            candidateSplit = split,
            k = k,
            relaxation = relaxation,
        )
    }

}