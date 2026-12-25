
package com.fpf.smartscan.core.benchmark

import android.util.Log
import com.fpf.smartscan.core.data.media.MediaMetadataRepository
import com.fpf.smartscan.core.media.MediaType
import com.fpf.smartscansdk.core.embeddings.Embedding
import com.fpf.smartscansdk.core.embeddings.FileEmbeddingStore
import com.fpf.smartscansdk.core.embeddings.dot
import com.fpf.smartscansdk.core.embeddings.generatePrototypeEmbedding

data class SingletonRecoveryBenchmarkData(
    val roleModelLabelId: Long,
    val candidateLabelId: Long,
    val negativeLabelId: Long,
    val roleModelEmbeddings: List<Pair<Long, Embedding>>,
    val candidateEmbeddings: List<Pair<Long, Embedding>>,
    val negativeEmbeddings: List<Pair<Long, Embedding>>,
)

data class SimilarityDistribution(
    val mean: Float,
    val std: Float,
)

data class SingletonRecoveryBenchmarkResult(
    val trainingSize: Int,
    val validationSize: Int,
    val negativeSize: Int,
    val threshold: Float,
    val recovered: Int,
    val rejected: Int,
    val falseAcceptances: Int,
    val correctRejections: Int,
    val recoveryRate: Float,
    val falseAcceptanceRate: Float,
    val negativeRejectionRate: Float,
    val trainingDistribution: SimilarityDistribution,
    val roleModelDistribution: SimilarityDistribution,
    val validationScores: List<Pair<Long, Float>>,
    val negativeScores: List<Pair<Long, Float>>,
)

class SingletonRecoveryBenchmark(
    private val mediaRepository: MediaMetadataRepository,
    private val imageEmbedStore: FileEmbeddingStore,
    private val roleModelLabelId: Long,
    private val candidateLabelId: Long,
    private val negativeLabelId: Long,
    private val mediaType: MediaType,
    private val k: Float = 2f,
    private val relaxation: Float = 0.5f
) : Benchmark<SingletonRecoveryBenchmarkData, SingletonRecoveryBenchmarkResult> {

    companion object {
        private const val TAG = "SingletonRecoveryBenchmark"
    }


    override suspend fun getData(): SingletonRecoveryBenchmarkData {
        return getBenchmarkData(
            roleModelLabelId,
            candidateLabelId,
            negativeLabelId,
            mediaType,
        )
    }


    override suspend fun run(data: SingletonRecoveryBenchmarkData): SingletonRecoveryBenchmarkResult {
        fun distribution(scores: List<Float>): SimilarityDistribution {
            val mean = scores.average().toFloat()

            val std = kotlin.math.sqrt(
                scores.sumOf {
                    val d = (it - mean).toDouble()
                    d * d
                } / scores.size
            ).toFloat()

            return SimilarityDistribution(mean, std)
        }

        require(data.roleModelEmbeddings.isNotEmpty()) {
            "Role model has no embeddings"
        }

        require(data.candidateEmbeddings.size >= 2) {
            "Not enough candidate samples for a 50/50 split"
        }

        require(data.negativeEmbeddings.isNotEmpty()) {
            "Negative set has no embeddings"
        }

        val shuffledCandidates = data.candidateEmbeddings.shuffled()
        val splitIndex = data.candidateEmbeddings.size / 2

        val training = shuffledCandidates.take(splitIndex)
        val validation = shuffledCandidates.drop(splitIndex)

        val roleValues = data.roleModelEmbeddings.map { it.second }
        val trainingValues = training.map { it.second }

        val rolePrototypeEmbedding = generatePrototypeEmbedding(roleValues)

        val rolePrototype = distribution(
            roleValues dot rolePrototypeEmbedding
        )

        val trainingPrototypeEmbedding =
            generatePrototypeEmbedding(trainingValues)

        val trainingScores = training.map { (id, embedding) ->
            id to (embedding dot trainingPrototypeEmbedding)
        }

        val trainingPrototype = distribution(
            trainingScores.map { it.second }
        )
        val prototypeThreshold = trainingPrototype.mean - k * (trainingPrototype.std + relaxation * rolePrototype.std)

        val validationScores = validation.map { (id, embedding) ->
            id to (embedding dot trainingPrototypeEmbedding)
        }

        val recovered = validationScores.filter {
            it.second >= prototypeThreshold
        }

        val rejected = validationScores.filter {
            it.second < prototypeThreshold
        }

        val negativeScores = data.negativeEmbeddings.map { (id, embedding) ->
            id to (embedding dot trainingPrototypeEmbedding)
        }

        val negativeAccepted = negativeScores.filter {
            it.second >= prototypeThreshold
        }

        val negativeRejected = negativeScores.filter {
            it.second < prototypeThreshold
        }

        return SingletonRecoveryBenchmarkResult(
            trainingSize = training.size,
            validationSize = validation.size,
            negativeSize = data.negativeEmbeddings.size,
            threshold = prototypeThreshold,
            recovered = recovered.size,
            rejected = rejected.size,
            falseAcceptances = negativeAccepted.size,
            correctRejections = negativeRejected.size,
            recoveryRate = recovered.size.toFloat() / validation.size,
            falseAcceptanceRate = negativeAccepted.size.toFloat() / data.negativeEmbeddings.size,
            negativeRejectionRate = negativeRejected.size.toFloat() / data.negativeEmbeddings.size,
            trainingDistribution = trainingPrototype,
            roleModelDistribution = rolePrototype,
            validationScores = validationScores.sortedBy { it.second },
            negativeScores = negativeScores.sortedBy { it.second },
        )
    }

    private suspend fun getBenchmarkData(
        roleModelLabelId: Long,
        candidateLabelId: Long,
        negativeLabelId: Long,
        mediaType: MediaType,
    ): SingletonRecoveryBenchmarkData {

        suspend fun load(labelId: Long): List<Pair<Long, Embedding>> {
            val ids = mediaRepository.getIdsByTag(
                tagId = labelId,
                mediaType = mediaType,
                isDuplicate = false,
            )

            return imageEmbedStore.get(ids).map {
                it.id to it.embedding
            }
        }

        return SingletonRecoveryBenchmarkData(
            roleModelLabelId = roleModelLabelId,
            candidateLabelId = candidateLabelId,
            negativeLabelId = negativeLabelId,
            roleModelEmbeddings = load(roleModelLabelId),
            candidateEmbeddings = load(candidateLabelId),
            negativeEmbeddings = load(negativeLabelId),
        )
    }

    fun logResult(result: SingletonRecoveryBenchmarkResult) {
        Log.d(TAG, "ROLE MODEL: ${result.roleModelDistribution}")

        Log.d(TAG, "TRAINING")
        Log.d(TAG, "Items: ${result.trainingSize}")
        Log.d(TAG, "Distribution: ${result.trainingDistribution}")

        Log.d(TAG, "VALIDATION")
        Log.d(TAG, "Recovered: ${result.recovered}/${result.validationSize}")
        Log.d(TAG, "Recovery rate: ${result.recoveryRate}")
        Log.d(TAG, "Rejected IDs: ${
            result.validationScores
                .filter { it.second < result.threshold }
                .map { it.first }
        }")

        Log.d(TAG, "THRESHOLD")
        Log.d(TAG, "K: $k")
        Log.d(TAG, "Relaxation: $relaxation")
        Log.d(TAG, "Value: ${result.threshold}")

        Log.d(TAG, "NEGATIVE")
        Log.d(TAG, "Items: ${result.negativeSize}")
        Log.d(TAG, "False acceptances: ${result.falseAcceptances}")
        Log.d(TAG, "False acceptance rate: ${result.falseAcceptanceRate}")
        Log.d(TAG, "Negative rejection rate: ${result.negativeRejectionRate}")
        Log.d(TAG, "False accepted IDs: ${
            result.negativeScores
                .filter { it.second >= result.threshold }
                .map { it.first }
        }")
    }
}
