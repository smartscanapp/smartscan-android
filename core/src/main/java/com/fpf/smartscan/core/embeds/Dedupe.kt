package com.fpf.smartscan.core.embeds

import com.fpf.smartscansdk.core.embeddings.HnswIndex
import com.fpf.smartscansdk.core.embeddings.StoredEmbedding
import com.fpf.smartscansdk.core.embeddings.dot
import com.fpf.smartscansdk.core.embeddings.toF32

fun dedupe(candidateEmbeds: List<StoredEmbedding>, threshold: Float, nonDuplicateEmbeds: List<StoredEmbedding>, topK: Int = 5): List<Long>{
    if(candidateEmbeds.isEmpty()) return emptyList()

    val duplicateIds = mutableListOf<Long>()
    val hnswIdToEmbedsMap = mutableMapOf<Int, StoredEmbedding>()
    val hnswIndex = HnswIndex(dim = candidateEmbeds[0].embedding.size)
    hnswIndex.init()

    var nextIdx = 0

    nonDuplicateEmbeds.forEach { embedding ->
        hnswIdToEmbedsMap[nextIdx] = embedding
        hnswIndex.add(nextIdx, embedding.embedding.toF32())
        ++nextIdx
    }

    // processes oldest first ensuring older entries are retained during deduplication
    for (candidateEmbed in candidateEmbeds.sortedBy { it.date }) {
        var isDuplicate = false
        val candidateEmbedF32 = candidateEmbed.embedding.toF32()
        val nns = hnswIndex.query(candidateEmbedF32, topK).mapNotNull{ hnswIdToEmbedsMap[it] }
        for (nnEmbed in nns) {
            val sim = candidateEmbedF32 dot nnEmbed.embedding.toF32()
            if (sim >= threshold) {
                isDuplicate = true
                break
            }
        }
        if (isDuplicate) {
            duplicateIds.add(candidateEmbed.id)
        } else {
            hnswIdToEmbedsMap[nextIdx] = candidateEmbed
            hnswIndex.add(nextIdx, candidateEmbedF32)
            ++nextIdx
        }
    }

    return duplicateIds
}
