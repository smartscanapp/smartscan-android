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
        assign(items, newCollectionId)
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

        val result = clusterer.cluster(sorted.associate { it.key to it.value.embedding })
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
        val [metadata, embed] = createClusterData(items, newClusterLabel)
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

    private suspend fun createClusterData(items: Map<Long, MediaType>, clusterLabel: String?): Pair<StoredClusterMetadata, StoredEmbedding>{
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

    suspend fun createCluster(items: Set<MediaItem>, name: String?): Cluster {
        val [meta, embed] = createClusterData(items, name)
        return Cluster(
            clusterId = meta.clusterId,
            embedding = embed.embedding,
            metadata = meta.toIncrementalClusterMetadata()
        )
    }
    suspend fun createCluster(items: Map<Long, MediaType>, name: String?): Cluster {
        val [meta, embed] = createClusterData(items, name)
        return Cluster(
            clusterId = meta.clusterId,
            embedding = embed.embedding,
            metadata = meta.toIncrementalClusterMetadata()
        )
    }

    private suspend fun createClusterData(items: Set<MediaItem>, clusterLabel: String?): Pair<StoredClusterMetadata, StoredEmbedding>{
        return createClusterData(items.associate { it.id to it.type }, clusterLabel)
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

    private fun computeClusterMetrics(embeddings: List<Embedding> ): Triple<Embedding, Float, Float>{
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

}