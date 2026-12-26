package com.fpf.smartscan.core.cluster

import com.fpf.smartscansdk.core.embeddings.Embedding
import com.fpf.smartscansdk.core.embeddings.dot
import com.fpf.smartscansdk.core.embeddings.generatePrototypeEmbedding
import kotlin.random.Random

data class AdaptiveClusterFittingResult(
    val threshold: Float,
    val trainingMean: Float,
    val trainingStd: Float,
    val roleModelMean: Float,
    val roleModelStd: Float,
    val accepted: List<Pair<Long, Float>>,
    val rejected: List<Pair<Long, Float>>,
    val negativeAccepted: List<Pair<Long, Float>>,
    val negativeRejected: List<Pair<Long, Float>>,
){
    val validationSize get() = accepted.size + rejected.size
    val negativeSize get() = negativeAccepted.size + negativeRejected.size

    val acceptedRate
        get() = accepted.size.toFloat() / validationSize

    val falseAcceptanceRate
        get() = negativeAccepted.size.toFloat() / negativeSize

    val negativeRejectionRate
        get() = negativeRejected.size.toFloat() / negativeSize
}

fun adaptiveClusterFitting(
    roleModelEmbeddings: List<Embedding>,
    candidateEmbeddings: List<Pair<Long, Embedding>>,
    negativeEmbeddings: List<Pair<Long, Embedding>>,
    candidateSplit: Float = 0.5f,
    k: Float = 2f,
    relaxation: Float = 0.5f,
    seed: Int = 72
): AdaptiveClusterFittingResult {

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

    val shuffledCandidates = candidateEmbeddings.shuffled(Random(seed))
    val splitIndex = (shuffledCandidates.size * candidateSplit).toInt()

    val training = shuffledCandidates.take(splitIndex)
    val validation = shuffledCandidates.drop(splitIndex)

    val rolePrototypeEmbedding = generatePrototypeEmbedding(roleModelEmbeddings)

    val [roleModelMean, roleModelStd] = distribution(
        roleModelEmbeddings dot rolePrototypeEmbedding
    )

    val trainingPrototypeEmbedding = generatePrototypeEmbedding(training.map { it.second })

    val trainingScores = training.map { [_, embedding] ->
        embedding dot trainingPrototypeEmbedding
    }

    val [trainingMean, trainingStd] = distribution(trainingScores)

    val threshold = trainingMean - k * (trainingStd + relaxation * roleModelStd)

    val validationScores = validation.map { [id, embedding] ->
        id to (embedding dot trainingPrototypeEmbedding)
    }

    val negativeScores = negativeEmbeddings.map { [id, embedding] ->
        id to (embedding dot trainingPrototypeEmbedding)
    }

    val accepted = validationScores.filter {
        it.second >= threshold
    }

    val rejected = validationScores.filter {
        it.second < threshold
    }

    val negativeAccepted = negativeScores.filter {
        it.second >= threshold
    }

    val negativeRejected = negativeScores.filter {
        it.second < threshold
    }

    return AdaptiveClusterFittingResult(
        threshold = threshold,
        trainingMean = trainingMean,
        trainingStd = trainingStd,
        roleModelMean = roleModelMean,
        roleModelStd = roleModelStd,
        accepted = accepted,
        rejected = rejected,
        negativeAccepted = negativeAccepted,
        negativeRejected = negativeRejected,
    )
}