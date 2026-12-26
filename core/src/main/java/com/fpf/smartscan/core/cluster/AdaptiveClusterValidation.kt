package com.fpf.smartscan.core.cluster

import android.util.Log
import com.fpf.smartscansdk.core.embeddings.Embedding
import com.fpf.smartscansdk.core.embeddings.dot
import com.fpf.smartscansdk.core.embeddings.generatePrototypeEmbedding
import kotlin.random.Random

data class AdaptiveClusterValidationResult<ItemId>(
    val threshold: Float,
    val candidateMean: Float,
    val candidateStd: Float,
    val roleModelMean: Float,
    val roleModelStd: Float,
    val accepted: Map<ItemId, Float>,
    val rejected: Map<ItemId, Float>,
    val negativeAccepted: Map<ItemId, Float>,
    val negativeRejected: Map<ItemId, Float>,
) {
    companion object {
        const val TAG = "AdaptiveClusterValidationResult"
    }
    val validationSize get() = accepted.size + rejected.size
    val negativeSize get() = negativeAccepted.size + negativeRejected.size

    val acceptedRate get() = accepted.size.toFloat() / validationSize
    val falseAcceptanceRate get() = negativeAccepted.size.toFloat() / negativeSize
    val negativeRejectionRate get() = negativeRejected.size.toFloat() / negativeSize
}

fun <ItemId> adaptiveClusterValidation(
    roleModelEmbeddings: List<Embedding>,
    candidateEmbeddings: Map<ItemId, Embedding>,
    negativeEmbeddings: Map<ItemId, Embedding>,
    candidateSplit: Float = 0.5f,
    k: Float = 2f,
    relaxation: Float = 0.5f,
    seed: Int = 72
): AdaptiveClusterValidationResult<ItemId> {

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

    val shuffledCandidates = candidateEmbeddings.entries.shuffled(Random(seed))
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

    val splitAPrototypeEmbedding = generatePrototypeEmbedding(
        firstSplit.map { it.value }
    )
    val splitBPrototypeEmbedding = generatePrototypeEmbedding(
        secondSplit.map { it.value }
    )

    val splitAScores = firstSplit.map {
        it.value dot splitAPrototypeEmbedding
    }

    val splitBScores = secondSplit.map {
        it.value dot splitBPrototypeEmbedding
    }

    val combinedScores = splitAScores + splitBScores
    val [candidateMean, candidateStd] = distribution(combinedScores)

    val splitAThreshold = threshold(splitAScores, roleModelStd)
    val splitBThreshold = threshold(splitBScores, roleModelStd)

    val validationResults = secondSplit.map { (item, embedding) ->
        item to (embedding dot splitAPrototypeEmbedding)
    }

    val trainingResults = firstSplit.map { (item, embedding) ->
        item to (embedding dot splitBPrototypeEmbedding)
    }

    val results = validationResults.map {
        it to splitAThreshold
    } + trainingResults.map {
        it to splitBThreshold
    }

    val accepted = results
        .filter { [result, limit] -> result.second >= limit }
        .associate { it.first }

    val rejected = results
        .filter { [result, limit] -> result.second < limit }
        .associate { it.first }

    val negativeScores = negativeEmbeddings.map { [item, embedding] ->
        val scoreA = embedding dot splitAPrototypeEmbedding
        val scoreB = embedding dot splitBPrototypeEmbedding
        Triple(item, scoreA, scoreB)
    }

    val negativeAccepted = negativeScores
        .filter { [_, scoreA, scoreB] ->
            scoreA >= splitAThreshold || scoreB >= splitBThreshold
        }.associate { [item, scoreA, scoreB] ->
            item to maxOf(scoreA, scoreB)
        }

    val negativeRejected = negativeScores
        .filter { [_, scoreA, scoreB] ->
            scoreA < splitAThreshold && scoreB < splitBThreshold
        }.associate { [item, scoreA, scoreB] ->
            item to maxOf(scoreA, scoreB)
        }

    return AdaptiveClusterValidationResult(
        threshold = (splitAThreshold + splitBThreshold) / 2f,
        candidateMean = candidateMean,
        candidateStd = candidateStd,
        roleModelMean = roleModelMean,
        roleModelStd = roleModelStd,
        accepted = accepted,
        rejected = rejected,
        negativeAccepted = negativeAccepted,
        negativeRejected = negativeRejected
    )
}



fun <ItemId> AdaptiveClusterValidationResult<ItemId>.log() {
    Log.d(AdaptiveClusterValidationResult.TAG, "ROLE MODEL")
    Log.d(AdaptiveClusterValidationResult.TAG, "Mean: ${this.roleModelMean}")
    Log.d(AdaptiveClusterValidationResult.TAG, "Std: ${this.roleModelStd}")

    Log.d(AdaptiveClusterValidationResult.TAG, "SPLIT A")
    Log.d(AdaptiveClusterValidationResult.TAG, "Mean: ${this.candidateMean}")
    Log.d(AdaptiveClusterValidationResult.TAG, "Std: ${this.candidateStd}")

    Log.d(AdaptiveClusterValidationResult.TAG, "SPLIT B")
    Log.d(AdaptiveClusterValidationResult.TAG, "Accepted: ${this.accepted.size}/${this.validationSize}")
    Log.d(AdaptiveClusterValidationResult.TAG, "Acceptance rate: ${this.acceptedRate}")
    Log.d(AdaptiveClusterValidationResult.TAG, "Rejected IDs: ${this.rejected.map { it.key }}")

    Log.d(AdaptiveClusterValidationResult.TAG, "THRESHOLD")
    Log.d(AdaptiveClusterValidationResult.TAG, "Value: ${this.threshold}")

    Log.d(AdaptiveClusterValidationResult.TAG, "NEGATIVE")
    Log.d(AdaptiveClusterValidationResult.TAG, "Items: ${this.negativeSize}")
    Log.d(AdaptiveClusterValidationResult.TAG, "False acceptances: ${this.negativeAccepted.size}")
    Log.d(AdaptiveClusterValidationResult.TAG, "False acceptance rate: ${this.falseAcceptanceRate}")
    Log.d(AdaptiveClusterValidationResult.TAG, "Negative rejection rate: ${this.negativeRejectionRate}")
    Log.d(AdaptiveClusterValidationResult.TAG, "False accepted IDs: ${this.negativeAccepted.map { it.key }}")
}