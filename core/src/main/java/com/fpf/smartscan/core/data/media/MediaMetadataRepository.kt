package com.fpf.smartscan.core.data.media

import com.fpf.smartscan.core.data.mappers.toDomain
import com.fpf.smartscan.core.data.mappers.toEntity
import com.fpf.smartscan.core.media.MediaItem
import com.fpf.smartscan.core.media.MediaType
import com.fpf.smartscansdk.core.embeddings.FileEmbeddingStore
import kotlin.collections.forEach

class MediaMetadataRepository(
    private val dao: MediaMetadataDao
) {

    suspend fun insert(items: List<MediaItem>) = dao.insert(items.map{it.toEntity()})
    suspend fun insert(item: MediaItem) = dao.insert(listOf(item.toEntity()))

    suspend fun update(items: List<MediaItem>) = dao.update(items.map{it.toEntity()})
    suspend fun update(item: MediaItem) = dao.update(listOf(item.toEntity()))
    suspend fun getUnclusteredItemIds(): Map<Long, MediaType> = dao.getUnclusteredItemIds().associate { it.id to it.type }
    suspend fun getByIds(
        mediaIds: List<Long>,
        type: MediaType?,
        isTrashed: Boolean = false,
        isDuplicate: Boolean? = null,
        startDate: Long? = null,
        endDate: Long? = null
    ): List<MediaItem> = dao.getByIds(
        mediaIds,
        mediaType=type,
        isTrashed=isTrashed,
        isDuplicate=isDuplicate,
        startDate=startDate,
        endDate=endDate
    ).map{it.toDomain()}

    suspend fun get(
        mediaType: MediaType? = null,
        isTrashed: Boolean = false,
        isDuplicate: Boolean? = null,
        startDate: Long? = null,
        endDate: Long? = null,
    ): List<MediaItem> = dao.get(
        mediaType,
        isTrashed=isTrashed,
        isDuplicate=isDuplicate,
        startDate=startDate,
        endDate=endDate
    ).map{it.toDomain()
    }

    suspend fun get(
        limit: Int,
        offset: Int,
        mediaType: MediaType? = null,
        isTrashed: Boolean = false,
        isDuplicate: Boolean? = null,
        startDate: Long? = null,
        endDate: Long? = null,
    ): List<MediaItem> = dao.get(
        limit=limit,
        offset=offset,
        mediaType=mediaType,
        isTrashed=isTrashed,
        isDuplicate=isDuplicate,
        startDate=startDate,
        endDate=endDate
    ).map{it.toDomain()
    }

    suspend fun getIds(
        type: MediaType? = null,
        isTrashed: Boolean? = false,
        isDuplicate: Boolean? = null,
        mediaIds: List<Long>? = null,
    ): List<Long> = if (mediaIds != null) {
        dao.getIds(mediaIds, type, isTrashed = isTrashed, isDuplicate = isDuplicate)
    } else {
        dao.getIds(type, isTrashed = isTrashed, isDuplicate = isDuplicate)
    }
    
    // TAGS
    suspend fun getByTag(
        tagId: Long,
        limit: Int,
        offset: Int,
        mediaType: MediaType? = null,
        startDate: Long? = null,
        endDate: Long? = null,
        ascending: Boolean = false,
        isDuplicate: Boolean? = null,
    ): List<MediaItem> = if (ascending) {
        dao.getByTagAsc(
            tagId,
            mediaType = mediaType,
            limit = limit,
            offset = offset,
            startDate = startDate,
            endDate = endDate,
            isDuplicate = isDuplicate
        ).map { it.toDomain() }
    }else{
        dao.getByTagDesc(
            tagId,
            mediaType = mediaType,
            limit = limit,
            offset = offset,
            startDate = startDate,
            endDate = endDate,
            isDuplicate = isDuplicate
        ).map { it.toDomain() }
    }

    suspend fun getByTag(
        tagId: Long,
        mediaIds: List<Long>? = null,
        mediaType: MediaType? = null,
        startDate: Long? = null,
        endDate: Long? = null,
        isDuplicate: Boolean? = null,
    ): List<MediaItem> = if(mediaIds != null){
        dao.getByTag(
            tagId=tagId,
            mediaIds=mediaIds,
            mediaType=mediaType,
            startDate = startDate,
            endDate = endDate,
            isDuplicate = isDuplicate
        ).map { it.toDomain() }
    }else{
       dao.getByTag(
            tagId=tagId,
            mediaType=mediaType,
            startDate = startDate,
            endDate = endDate,
            isDuplicate = isDuplicate
        ).map { it.toDomain() }
    }

    suspend fun getIdsByTag(
        tagId: Long,
        mediaType: MediaType? = null,
        startDate: Long? = null,
        endDate: Long? = null,
        isDuplicate: Boolean? = null,
    ): List<Long> = dao.getIdsByTag(
        tagId,
        mediaType,
        startDate = startDate,
        endDate = endDate,
        isDuplicate = isDuplicate
    )

    suspend fun getByTagsWithoutDescription(
        tagIds: List<Long>,
        mediaType: MediaType,
    ): List<MediaItem> =
        dao.getByTagsWithoutDescription(tagIds, mediaType).map { it.toDomain() }
    // CLUSTER
    suspend fun getByCluster(
        clusterId: Long,
        mediaType: MediaType? = null,
        isDuplicate: Boolean? = null,
    ): List<MediaItem> =
        dao.getByCluster(clusterId, mediaType, isDuplicate).map { it.toDomain() }
    suspend fun getByCluster(
        clusterId: Long,
        type: MediaType? = null,
        limit: Int,
        offset: Int,
        ascending: Boolean = false,
        isDuplicate: Boolean? = null,
    ): List<MediaItem> = if (ascending) {
        dao.getByClusterAsc(
            clusterId,
            mediaType = type,
            limit = limit,
            offset = offset,
            isDuplicate = isDuplicate
        ).map { it.toDomain() }
    } else {
        dao.getByClusterDesc(
            clusterId,
            mediaType = type,
            limit = limit,
            offset = offset,
            isDuplicate = isDuplicate
        ).map { it.toDomain() }
    }
    suspend fun getByClustersWithoutDescription(
        clusterIds: List<Long>,
        mediaType: MediaType? = null,
    ): List<MediaItem> =
        dao.getByClustersWithoutDescription(clusterIds, mediaType).map { it.toDomain() }


    suspend fun getClusterVotesByTag(tagId: Long, mediaType: MediaType) = dao.getClusterVotesByTag(tagId, mediaType)

    // CONCEPTS
    suspend fun getByConcept(conceptId: Long, minSimilarity: Float?= null, mediaType: MediaType? = null, showHidden: Boolean? = null): List<MediaItem> = dao.getByConcept(conceptId, minSimilarity=minSimilarity, mediaType =mediaType, showHidden=showHidden).map{it.toDomain()}
    suspend fun getByConceptSortedByDate(
        conceptId: Long,
        limit: Int,
        offset: Int,
        minSimilarity: Float? = null,
        mediaType: MediaType? = null,
        ascending: Boolean = false,
        showHidden: Boolean? = null,
    ): List<MediaItem> = if (ascending) {
        dao.getByConceptSortedByDateAsc(
            conceptId,
            minSimilarity = minSimilarity,
            mediaType = mediaType,
            limit = limit,
            offset = offset,
            showHidden = showHidden
        ).map { it.toDomain() }
    } else {
        dao.getByConceptSortedByDateDesc(
            conceptId,
            minSimilarity = minSimilarity,
            mediaType = mediaType,
            limit = limit,
            offset = offset,
            showHidden = showHidden
        ).map { it.toDomain() }
    }
    suspend fun getByConceptSortedBySimilarity(
        conceptId: Long,
        limit: Int,
        offset: Int,
        minSimilarity: Float? = null,
        mediaType: MediaType? = null,
        ascending: Boolean = false,
        showHidden: Boolean? = null,
    ): List<MediaItem> = if (ascending) {
        dao.getByConceptSortedBySimilarityAsc(
            conceptId,
            minSimilarity = minSimilarity,
            mediaType = mediaType,
            limit = limit,
            offset = offset,
            showHidden = showHidden
        ).map { it.toDomain() }
    } else {
        dao.getByConceptSortedBySimilarityDesc(
            conceptId,
            minSimilarity = minSimilarity,
            mediaType = mediaType,
            limit = limit,
            offset = offset,
            showHidden = showHidden
        ).map { it.toDomain() }
    }

    suspend fun count(
        mediaIds: List<Long>? = null,
        mediaType: MediaType? = null,
        isTrashed: Boolean = false,
        isDuplicate: Boolean? = null,
        startDate: Long? = null,
        endDate: Long?= null
    ): Int = if(mediaIds != null){
        dao.count(
            mediaIds=mediaIds,
            mediaType=mediaType,
            isTrashed=isTrashed,
            isDuplicate=isDuplicate,
            startDate=startDate,
            endDate=endDate
        )
    }else{
        dao.count(
            mediaType=mediaType,
            isTrashed=isTrashed,
            isDuplicate=isDuplicate,
            startDate=startDate,
            endDate=endDate
        )
    }

    suspend fun countByTag(
        tagId: Long,
        mediaIds: List<Long>? = null,
        mediaType: MediaType? = null,
        isTrashed: Boolean = false,
        isDuplicate: Boolean? = null,
        startDate: Long? = null,
        endDate: Long?= null
    ): Int = if(mediaIds != null){
        dao.countByTag(
            tagId=tagId,
            mediaIds=mediaIds,
            mediaType=mediaType,
            isTrashed=isTrashed,
            isDuplicate=isDuplicate,
            startDate=startDate,
            endDate=endDate
        )
    }else{
        dao.countByTag(
            tagId=tagId,
            mediaType=mediaType,
            isTrashed=isTrashed,
            isDuplicate=isDuplicate,
            startDate=startDate,
            endDate=endDate
        )
    }

    suspend fun markDuplicates(ids: List<Long>, mediaType: MediaType) = dao.markDuplicates(ids, mediaType)

    suspend fun clear() = dao.clear()

    suspend fun deleteByMediaIds(ids: List<Long>, type: MediaType, embedStores: List<FileEmbeddingStore>){
        dao.deleteByIds(ids, type)
        embedStores.forEach { it.remove(ids) }
    }


}