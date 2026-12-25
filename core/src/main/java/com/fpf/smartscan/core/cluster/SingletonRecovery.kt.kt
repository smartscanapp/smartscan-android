package com.fpf.smartscan.core.cluster

import com.fpf.smartscansdk.core.embeddings.Embedding
import com.fpf.smartscansdk.core.embeddings.dot
import com.fpf.smartscansdk.core.embeddings.generatePrototypeEmbedding
import kotlin.math.sqrt

data class SingletonRecoveryResult(
    val threshold: Float,
    val trainingMean: Float,
    val trainingStd: Float,
    val roleModelMean: Float,
    val roleModelStd: Float,
    val validationScores: List<Pair<Long, Float>>,
    val negativeScores: List<Pair<Long, Float>>,
)

fun singletonRecovery(
    roleModelEmbeddings: List<Embedding>,
    candidateEmbeddings: List<Pair<Long, Embedding>>,
    negativeEmbeddings: List<Pair<Long, Embedding>>,
    candidateSplit: Float = 0.5f,
    k: Float = 2f,
    relaxation: Float = 0.5f,
): SingletonRecoveryResult {

    fun distribution(scores: List<Float>): Pair<Float, Float> {
        val mean = scores.average().toFloat()

        val std = kotlin.math.sqrt(
            scores.sumOf {
                val d = (it - mean).toDouble()
                d * d
            } / scores.size
        ).toFloat()

        return mean to std
    }

    require(roleModelEmbeddings.isNotEmpty()) {
        "Role model has no embeddings"
    }
    require(candidateEmbeddings.size >= 2) {
        "Not enough candidate samples"
    }
    require(negativeEmbeddings.isNotEmpty()) {
        "Negative set has no embeddings"
    }
    require(candidateSplit > 0f && candidateSplit < 1f) {
        "Candidate split must be between 0 and 1"
    }

    val shuffledCandidates = candidateEmbeddings.shuffled()
    val splitIndex = (shuffledCandidates.size * candidateSplit).toInt()

    val training = shuffledCandidates.take(splitIndex)
    val validation = shuffledCandidates.drop(splitIndex)

    val rolePrototypeEmbedding = generatePrototypeEmbedding(roleModelEmbeddings)

    val (roleModelMean, roleModelStd) = distribution(
        roleModelEmbeddings dot rolePrototypeEmbedding
    )

    val trainingPrototypeEmbedding = generatePrototypeEmbedding(
        training.map { it.second }
    )

    val trainingScores = training.map { (_, embedding) ->
        embedding dot trainingPrototypeEmbedding
    }

    val (trainingMean, trainingStd) = distribution(trainingScores)

    val threshold = trainingMean -
            k * (trainingStd + relaxation * roleModelStd)

    val validationScores = validation.map { (id, embedding) ->
        id to (embedding dot trainingPrototypeEmbedding)
    }

    val negativeScores = negativeEmbeddings.map { (id, embedding) ->
        id to (embedding dot trainingPrototypeEmbedding)
    }

    return SingletonRecoveryResult(
        threshold = threshold,
        trainingMean = trainingMean,
        trainingStd = trainingStd,
        roleModelMean = roleModelMean,
        roleModelStd = roleModelStd,
        validationScores = validationScores,
        negativeScores = negativeScores,
    )
}