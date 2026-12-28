package com.fpf.smartscan.core.data.clusters

import com.fpf.smartscan.core.cluster.ClusterCrossRef
import com.fpf.smartscan.core.cluster.StoredClusterMetadata
import com.fpf.smartscan.core.data.mappers.toDomain
import com.fpf.smartscan.core.data.mappers.toEntity
import com.fpf.smartscan.core.collections.MediaCollection
import com.fpf.smartscan.core.media.MediaType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlin.collections.associate

class ClusterMetadataRepository(
    private val dao: ClusterMetadataDao,
    private val crossRefDao: ClusterCrossRefDao
) {
    private var clusterToMediaIdsMap: MutableMap<Pair<Long, MediaType>, MutableSet<Long>> = mutableMapOf()
    private var refreshCache: Boolean = false

    suspend fun getAllMetadataAsMap(): Map<Long, StoredClusterMetadata> = dao.get().associate {
            it.clusterId to it.toDomain()
        }

    fun getCollections(): Flow<List<MediaCollection>> = dao.getCollections().map{collections -> collections.map{it.toDomain()}}

    suspend fun getClusterIds(): List<Long> = dao.getIds()
    suspend fun getClustersForMedia(mediaId: Long, mediaType: MediaType): List<StoredClusterMetadata> = dao.getClustersForMedia(mediaId, mediaType).map{it.toDomain()}
    suspend fun getClustersForMedia(mediaIds: List<Long>, mediaType: MediaType): List<StoredClusterMetadata> = dao.getClustersForMedia(mediaIds, mediaType).map{it.toDomain()}
    suspend fun getCollections(clusterIds: List<Long>): List<MediaCollection> = dao.getCollections(clusterIds).map{ it.toDomain()}
    suspend fun getMetadata(ids: List<Long>): List<StoredClusterMetadata> = dao.get(ids).map{it.toDomain()}
    suspend fun getMetadata(id: Long): StoredClusterMetadata? = dao.get(listOf(id)).firstOrNull()?.toDomain()

    suspend fun count(minSize: Int = 1): Int = dao.count(minSize)
    suspend fun insertMetadata(metadataBatch: List<StoredClusterMetadata>) = dao.insert(metadataBatch.map{it.toEntity()})
    suspend fun insertMetadata(metadata: StoredClusterMetadata) = dao.insert(listOf(metadata.toEntity()))

    suspend fun updateMetadata(metadataBatch: List<StoredClusterMetadata>) = dao.update(metadataBatch.map{it.toEntity()})
    suspend fun updateMetadata(metadata: StoredClusterMetadata) = dao.update(listOf(metadata.toEntity()))

    suspend fun deleteMetadata(ids: List<Long>) = dao.delete(ids)
    suspend fun deleteMetadata(id: Long) = dao.delete(listOf(id))

    suspend fun clear() = dao.clear()

    suspend fun getAllCrossRefs(): List<ClusterCrossRef> = crossRefDao.getAll().map{it.toDomain()}
    suspend fun getCrossrefsByType(mediaType: MediaType): List<ClusterCrossRef> = crossRefDao.getByType(mediaType).map{it.toDomain()}
    suspend fun getByClusterIds(ids: List<Long>):  List<ClusterCrossRef> = crossRefDao.getByClusterIds(ids).map { it.toDomain() }
    suspend fun upsertClusterCrossRefs(crossRefs: List<ClusterCrossRef>) {
        crossRefDao.upsert(crossRefs.map { it.toEntity() })
        refreshCache = true
    }

    suspend fun clearCrossrefs() {
        refreshCache = false
        clusterToMediaIdsMap.clear()
        crossRefDao.clear()
    }
    suspend fun countCrossrefs() = crossRefDao.count()
    suspend fun countCrossrefs(clusterId: Long) = crossRefDao.countByClusterId(clusterId)

    suspend fun getClusterToMediaIdsMap(): Map<Pair<Long, MediaType>, MutableSet<Long>> {
        if(refreshCache){
            clusterToMediaIdsMap.clear()
            refreshCache = false
        }
        if (clusterToMediaIdsMap.isNotEmpty()) return clusterToMediaIdsMap

        for(ref in getAllCrossRefs()){
            clusterToMediaIdsMap.computeIfAbsent(Pair(ref.clusterId, ref.mediaType)) { HashSet() }.add(ref.mediaId)
        }
        return clusterToMediaIdsMap
    }

}