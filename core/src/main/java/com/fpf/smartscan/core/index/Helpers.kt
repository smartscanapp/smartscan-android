package com.fpf.smartscan.core.index

import android.content.Context
import android.net.Uri
import com.fpf.smartscan.core.data.media.MediaMetadataRepository
import com.fpf.smartscan.core.media.MediaMetadata
import com.fpf.smartscan.core.media.MediaStoreHelper
import com.fpf.smartscan.core.media.MediaType
import com.fpf.smartscansdk.core.embeddings.EmbeddingStore
import kotlin.collections.map

suspend fun getUnindexedMedia(context: Context, embedStore: EmbeddingStore, mediaMetadataRepository: MediaMetadataRepository, mediaType: MediaType, allowedDirs: List<Uri>): List<MediaMetadata>{
    val existingMediaIdsInEmbedStore = embedStore.get().map{it.id}.toSet()
    val existingMediaIdsFromRoom = mediaMetadataRepository.getIds(mediaType).toSet()
    val mediaStoreIdToDateMap = MediaStoreHelper.queryMediaIdDateMap(context.applicationContext, mediaType, allowedDirs)
    val newMediaIds = mediaStoreIdToDateMap.keys.filterNot { existingMediaIdsFromRoom.contains(it) && existingMediaIdsInEmbedStore.contains(it) }
    val newMedia = newMediaIds.mapNotNull{
        val date = mediaStoreIdToDateMap[it]?: return@mapNotNull null
        MediaMetadata(it, mediaType, date)
    }
    return newMedia
}

suspend fun getMediaWithoutDescriptions(mediaType: MediaType, mediaMetadataRepository: MediaMetadataRepository, allowedTags: List<Long>, allowedClusters: List<Long>): List<MediaMetadata>{
    val items = mutableSetOf<MediaMetadata>()

    if(allowedTags.isNotEmpty()) {
        val existingMediaMatchingTags = mediaMetadataRepository.getByTagsWithoutDescription(allowedTags, mediaType)
        items.addAll(existingMediaMatchingTags)
    }
    if(allowedClusters.isNotEmpty()) {
        val existingMediaMatchingClusters = mediaMetadataRepository.getByClustersWithoutDescription(allowedClusters, mediaType)
        items.addAll(existingMediaMatchingClusters)
    }
    return items.toList()
}