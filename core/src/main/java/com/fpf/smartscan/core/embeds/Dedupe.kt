package com.fpf.smartscan.core.embeds

import com.fpf.smartscansdk.core.embeddings.Embedding
import com.fpf.smartscansdk.core.embeddings.StoredEmbedding
import com.fpf.smartscansdk.core.embeddings.dot
import com.fpf.smartscansdk.core.embeddings.toF32
import com.fpf.smartscansdk.core.embeddings.toQInt8

fun dedupe(candidateEmbeds: List<StoredEmbedding>, threshold: Float, initialNonDuplicateEmbeds: List<Embedding> = emptyList()): List<Long>{
    val nonDuplicateEmbeds = initialNonDuplicateEmbeds.toMutableList()
    val duplicateIds = mutableListOf<Long>()

    // processes oldest first ensuring older entries are retained during deduplication
    for ((id, _, embedding) in candidateEmbeds.sortedBy { it.date }) {
        var isDuplicate = false
        for (emb in nonDuplicateEmbeds) {
            val sim = when (emb) {
                is Embedding.F32 -> embedding.toF32() dot emb.vector
                is Embedding.QInt8 -> embedding.toQInt8() dot emb.vector
            }
            if (sim >= threshold) {
                isDuplicate = true
                break
            }
        }
        if (isDuplicate) {
            duplicateIds.add(id)
        } else {
            nonDuplicateEmbeds.add(embedding)
        }
    }

    return duplicateIds
}
