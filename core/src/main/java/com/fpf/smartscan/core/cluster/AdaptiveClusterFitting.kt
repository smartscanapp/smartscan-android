package com.fpf.smartscan.core.cluster

import android.util.Log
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
    companion object {
        const val TAG = "AdaptiveClusterFittingResult"
    }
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

    fun threshold(scores: List<Float>, roleModelStd: Float): Float {
        val [mean, std] = distribution(scores)
        return mean - k * (std + relaxation * roleModelStd)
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

    require(splitIndex in 1 until shuffledCandidates.size) {
        "Both candidate splits must contain samples"
    }

    val firstSplit = shuffledCandidates.take(splitIndex)
    val secondSplit = shuffledCandidates.drop(splitIndex)

    val rolePrototypeEmbedding = generatePrototypeEmbedding(roleModelEmbeddings)

    val [roleModelMean, roleModelStd] = distribution(
        roleModelEmbeddings dot rolePrototypeEmbedding
    )

    val splitAPrototypeEmbedding = generatePrototypeEmbedding(firstSplit.map { it.second })
    val splitBPrototypeEmbedding = generatePrototypeEmbedding(secondSplit.map { it.second })

    val splitAScores = firstSplit.map {
        it.second dot splitAPrototypeEmbedding
    }

    val splitBScores = secondSplit.map {
        it.second dot splitBPrototypeEmbedding
    }

    val [splitAMean, splitAStd] = distribution(splitAScores)
    val combinedScores = splitAScores + splitBScores
    val [candidateMean, candidateStd] = distribution(combinedScores)

    val splitAThreshold = threshold(splitAScores, roleModelStd)
    val splitBThreshold = threshold(splitBScores, roleModelStd)

    val validationResults = secondSplit.map { [id, embedding] ->
        id to (embedding dot splitAPrototypeEmbedding)
    }

    val trainingResults = firstSplit.map { [id, embedding] ->
        id to (embedding dot splitBPrototypeEmbedding)
    }

    val results = validationResults.map {
        it to splitAThreshold
    } + trainingResults.map {
        it to splitBThreshold
    }

    val accepted = results
        .filter { [result, limit] -> result.second >= limit }
        .map { it.first }

    val rejected = results
        .filter { [result, limit] -> result.second < limit }
        .map { it.first }

    val negativeScores = negativeEmbeddings.map { [id, embedding] ->
        val scoreA = embedding dot splitAPrototypeEmbedding
        val scoreB = embedding dot splitBPrototypeEmbedding

        Triple(
            id,
            scoreA,
            scoreB
        )
    }

    val negativeAccepted = negativeScores
        .filter { [_, scoreA, scoreB] ->
            scoreA >= splitAThreshold || scoreB >= splitBThreshold
        }
        .map { [id, scoreA, scoreB] ->
            id to maxOf(scoreA, scoreB)
        }

    val negativeRejected = negativeScores
        .filter { [_, scoreA, scoreB] ->
            scoreA < splitAThreshold && scoreB < splitBThreshold
        }
        .map { [id, scoreA, scoreB] ->
            id to maxOf(scoreA, scoreB)
        }

    return AdaptiveClusterFittingResult(
        threshold = (splitAThreshold + splitBThreshold) / 2f,
        trainingMean = splitAMean,
        trainingStd = splitAStd,
        roleModelMean = roleModelMean,
        roleModelStd = roleModelStd,
        accepted = accepted,
        rejected = rejected,
        negativeAccepted = negativeAccepted,
        negativeRejected = negativeRejected
    )
}


fun AdaptiveClusterFittingResult.log() {
    Log.d(AdaptiveClusterFittingResult.TAG, "ROLE MODEL")
    Log.d(AdaptiveClusterFittingResult.TAG, "Mean: ${this.roleModelMean}")
    Log.d(AdaptiveClusterFittingResult.TAG, "Std: ${this.roleModelStd}")

    Log.d(AdaptiveClusterFittingResult.TAG, "SPLIT A")
    Log.d(AdaptiveClusterFittingResult.TAG, "Mean: ${this.trainingMean}")
    Log.d(AdaptiveClusterFittingResult.TAG, "Std: ${this.trainingStd}")

    Log.d(AdaptiveClusterFittingResult.TAG, "SPLIT B")
    Log.d(AdaptiveClusterFittingResult.TAG, "Accepted: ${this.accepted.size}/${this.validationSize}")
    Log.d(AdaptiveClusterFittingResult.TAG, "Acceptance rate: ${this.acceptedRate}")
    Log.d(AdaptiveClusterFittingResult.TAG, "Rejected IDs: ${this.rejected.map { it.first }}")

    Log.d(AdaptiveClusterFittingResult.TAG, "THRESHOLD")
    Log.d(AdaptiveClusterFittingResult.TAG, "Value: ${this.threshold}")

    Log.d(AdaptiveClusterFittingResult.TAG, "NEGATIVE")
    Log.d(AdaptiveClusterFittingResult.TAG, "Items: ${this.negativeSize}")
    Log.d(AdaptiveClusterFittingResult.TAG, "False acceptances: ${this.negativeAccepted.size}")
    Log.d(AdaptiveClusterFittingResult.TAG, "False acceptance rate: ${this.falseAcceptanceRate}")
    Log.d(AdaptiveClusterFittingResult.TAG, "Negative rejection rate: ${this.negativeRejectionRate}")
    Log.d(AdaptiveClusterFittingResult.TAG, "False accepted IDs: ${this.negativeAccepted.map { it.first }}")
}