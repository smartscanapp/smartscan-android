package com.fpf.smartscan.core.data.tags

import com.fpf.smartscan.core.data.mappers.toDomain
import com.fpf.smartscan.core.data.mappers.toEntity
import com.fpf.smartscan.core.collections.MediaCollection
import com.fpf.smartscan.core.media.MediaType
import com.fpf.smartscan.core.tag.NewTag
import com.fpf.smartscan.core.tag.Tag
import com.fpf.smartscan.core.tag.TagCrossRef
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlin.collections.map

class TagRepository(
     private val dao: TagDao,
     private val crossrefDao: TagCrossRefDao) {
     val allTags: Flow<List<Tag>> = dao.getAllFlow().map{tags -> tags.map{it.toDomain()}}

     fun getCollections(): Flow<List<MediaCollection>> = dao.getCollections().map{ collections -> collections.map{it.toDomain()}}

     suspend fun getTagsForMedia(mediaId: Long, mediaType: MediaType): List<Tag> = dao.getTagsForMedia(mediaId, mediaType).map{it.toDomain()}
     suspend fun getCollections(tagIds: List<Long>): List<MediaCollection> = dao.getCollections(tagIds).map{ it.toDomain()}

     suspend fun getAllTags(): List<Tag> = dao.getAll().map{it.toDomain()}
     suspend fun get(mediaType: MediaType): List<Tag> = dao.getTagsByMediaType(mediaType).map{it.toDomain()}

     suspend fun getTagsByName(names: List<String>): List<Tag> = dao.getByNames(names).map{it.toDomain()}

     suspend fun getTagsById(ids: List<Long>): List<Tag> = dao.getByIds(ids).map{it.toDomain()}

     suspend fun insertTags(mediaTags: List<NewTag>): List<Long> = dao.insert(mediaTags.map{it.toEntity()})

     suspend fun updateTags(mediaTags: List<Tag>) = dao.update(mediaTags.map{it.toEntity()})

     suspend fun deleteTags(mediaTags: List<Tag>) = dao.delete(mediaTags.map{it.toEntity()})

     suspend fun deleteTagsByName(names: List<String>) = dao.deleteByNames(names)

     suspend fun deleteTagsById(ids: List<Long>) = dao.deleteByIds(ids)

     suspend fun clear() = dao.clear()

     suspend fun getAllCrossRefs(): List<TagCrossRef> = crossrefDao.getAllCrossRefs().map{it.toDomain()}
     suspend fun moveTagCrossRefs(primaryTagId: Long, tagIds: List<Long>) = crossrefDao.moveCrossRefs(primaryTagId, tagIds)
     suspend fun insertTagCrossRefs(crossRefs: List<TagCrossRef>) = crossrefDao.insert(crossRefs.map{it.toEntity()})
     suspend fun deleteMediaMatchTag(ids: List<Long>, tagId: Long, mediaType: MediaType) = crossrefDao.deleteMediaMatchingTag(ids, mediaType, tagId)
     suspend fun clearCrossRefs() = crossrefDao.clear()
}