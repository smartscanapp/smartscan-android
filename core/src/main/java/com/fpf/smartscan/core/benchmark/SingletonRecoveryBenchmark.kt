
package com.fpf.smartscan.core.benchmark

import android.util.Log
import com.fpf.smartscan.core.cluster.singletonRecovery
import com.fpf.smartscan.core.data.media.MediaMetadataRepository
import com.fpf.smartscan.core.media.MediaType
import com.fpf.smartscansdk.core.embeddings.Embedding
import com.fpf.smartscansdk.core.embeddings.FileEmbeddingStore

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
    val trainingMean: Float,
    val trainingStd: Float,
    val roleModelMean: Float,
    val roleModelStd: Float,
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

        require(data.roleModelEmbeddings.isNotEmpty()) {
            "Role model has no embeddings"
        }
        require(data.candidateEmbeddings.size >= 2) {
            "Not enough candidate samples"
        }
        require(data.negativeEmbeddings.isNotEmpty()) {
            "Negative set has no embeddings"
        }

        val recovery = singletonRecovery(
            roleModelEmbeddings = data.roleModelEmbeddings.map { it.second },
            candidateEmbeddings = data.candidateEmbeddings,
            negativeEmbeddings = data.negativeEmbeddings,
            candidateSplit = 0.5f,
            k = k,
            relaxation = relaxation,
        )

        val recovered = recovery.validationScores.filter {
            it.second >= recovery.threshold
        }

        val rejected = recovery.validationScores.filter {
            it.second < recovery.threshold
        }

        val negativeAccepted = recovery.negativeScores.filter {
            it.second >= recovery.threshold
        }

        val negativeRejected = recovery.negativeScores.filter {
            it.second < recovery.threshold
        }

        return SingletonRecoveryBenchmarkResult(
            trainingSize = (data.candidateEmbeddings.size * 0.5f).toInt(),
            validationSize = recovery.validationScores.size,
            negativeSize = recovery.negativeScores.size,
            threshold = recovery.threshold,
            recovered = recovered.size,
            rejected = rejected.size,
            falseAcceptances = negativeAccepted.size,
            correctRejections = negativeRejected.size,
            recoveryRate = recovered.size.toFloat() / recovery.validationScores.size,
            falseAcceptanceRate = negativeAccepted.size.toFloat() / recovery.negativeScores.size,
            negativeRejectionRate = negativeRejected.size.toFloat() / recovery.negativeScores.size,
            trainingMean = recovery.trainingMean,
            trainingStd = recovery.trainingStd,
            roleModelMean = recovery.roleModelMean,
            roleModelStd = recovery.roleModelStd,
            validationScores = recovery.validationScores.sortedBy { it.second },
            negativeScores = recovery.negativeScores.sortedBy { it.second },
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
        Log.d(TAG, "ROLE MODEL")
        Log.d(TAG, "Mean: ${result.roleModelMean}")
        Log.d(TAG, "Std: ${result.roleModelStd}")

        Log.d(TAG, "TRAINING")
        Log.d(TAG, "Items: ${result.trainingSize}")
        Log.d(TAG, "Mean: ${result.trainingMean}")
        Log.d(TAG, "Std: ${result.trainingStd}")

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
