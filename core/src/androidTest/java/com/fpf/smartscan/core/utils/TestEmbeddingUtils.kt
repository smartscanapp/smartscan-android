package com.fpf.smartscan.core.utils

import com.fpf.smartscansdk.core.embeddings.Embedding
import com.fpf.smartscansdk.core.embeddings.StoredEmbedding
import com.fpf.smartscansdk.core.embeddings.normalizeL2
import com.fpf.smartscansdk.core.embeddings.toQInt8
import java.util.Random

fun randomEmbedding(quantize: Boolean, dim: Int, seed: Long = 30): Embedding {
    val random = Random(seed)
    val floatArray = normalizeL2( FloatArray(dim) { random.nextGaussian().toFloat() })
    return if (quantize) Embedding.QInt8(floatArray.toQInt8()) else Embedding.F32(floatArray)
}
fun genEmbeds(n: Int, quantize: Boolean, dim: Int): List<StoredEmbedding> = List(n) { i ->
    StoredEmbedding((i + 1).toLong(), ((i + 1) * 100).toLong(), randomEmbedding(quantize, dim, i.toLong()))
}
