package com.fpf.smartscan.core.data.concepts

import com.fpf.smartscan.core.concepts.Concept
import com.fpf.smartscan.core.concepts.ConceptCrossRef
import com.fpf.smartscan.core.concepts.NewConcept
import com.fpf.smartscan.core.data.mappers.toDomain
import com.fpf.smartscan.core.data.mappers.toEntity
import com.fpf.smartscan.core.media.MediaType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ConceptRepository(
    private val dao: ConceptDao,
    private val crossrefDao: ConceptCrossRefDao
) {
    fun getConceptsFlow(): Flow<List<Concept>> = dao.getFlow().map{ conceptWithCount -> conceptWithCount.map{it.toDomain()}}
    suspend fun getLinkedConceptIds(mediaId: Long, mediaType: MediaType) = dao.getLinkedIds(mediaId,mediaType)
    suspend fun getUnlinkedConceptIds(mediaId: Long, mediaType: MediaType) = dao.getUnlinkedIds(mediaId,mediaType)
    suspend fun insertConcept(concept: NewConcept): Long = dao.insert(concept.toEntity())
    suspend fun updateConcepts(concepts: List<Concept>) = dao.update(concepts.map{it.toEntity()})
    suspend fun updateConcept(concept: Concept) = dao.update(listOf(concept.toEntity()))
    suspend fun upsertConcept(concept: Concept) = dao.upsert(listOf(concept.toEntity()))
    suspend fun deleteConcepts(concepts: List<Concept>) = dao.delete(concepts.map { it.toEntity() })

    suspend fun setCrossRefHidden(mediaId: Long, mediaType: MediaType, conceptId: Long, isHidden: Boolean) = crossrefDao.setCrossRefHidden(mediaId, mediaType, conceptId, isHidden)
    suspend fun insertConceptCrossRefs(crossRefs: List<ConceptCrossRef>) = crossrefDao.insert(crossRefs.map { it.toEntity() })
    suspend fun deleteCrossrefs(crossrefs: List<ConceptCrossRef>) = crossrefDao.delete(crossrefs.map{it.toEntity()})
    suspend fun deleteCrossrefs(mediaId: Long, type: MediaType) = crossrefDao.delete(mediaId, type)
}