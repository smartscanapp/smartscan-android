
package com.fpf.smartscan.core.benchmark

import android.util.Log
import com.fpf.smartscan.core.cluster.AdaptiveClusterFittingResult
import com.fpf.smartscan.core.cluster.adaptiveClusterFitting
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

class SingletonRecoveryBenchmark(
    private val mediaRepository: MediaMetadataRepository,
    private val imageEmbedStore: FileEmbeddingStore,
    private val roleModelLabelId: Long,
    private val candidateLabelId: Long,
    private val negativeLabelId: Long,
    private val mediaType: MediaType,
    private val k: Float = 2f,
    private val relaxation: Float = 0.5f,
    private val trainingSplit: Float = 0.5f
) : Benchmark<SingletonRecoveryBenchmarkData, AdaptiveClusterFittingResult> {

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


    override suspend fun run(data: SingletonRecoveryBenchmarkData): AdaptiveClusterFittingResult {

        require(data.roleModelEmbeddings.isNotEmpty()) {
            "Role model has no embeddings"
        }
        require(data.candidateEmbeddings.size >= 2) {
            "Not enough candidate samples"
        }
        require(data.negativeEmbeddings.isNotEmpty()) {
            "Negative set has no embeddings"
        }

        return adaptiveClusterFitting(
            roleModelEmbeddings = data.roleModelEmbeddings.map { it.second },
            candidateEmbeddings = data.candidateEmbeddings,
            negativeEmbeddings = data.negativeEmbeddings,
            candidateSplit = trainingSplit,
            k = k,
            relaxation = relaxation,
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

    fun logResult(result: AdaptiveClusterFittingResult) {
        Log.d(TAG, "ROLE MODEL")
        Log.d(TAG, "Mean: ${result.roleModelMean}")
        Log.d(TAG, "Std: ${result.roleModelStd}")

        Log.d(TAG, "TRAINING")
        Log.d(TAG, "Mean: ${result.candidateMean}")
        Log.d(TAG, "Std: ${result.candidateStd}")

        Log.d(TAG, "VALIDATION")
        Log.d(TAG, "Accepted: ${result.accepted.size}/${result.validationSize}")
        Log.d(TAG, "Acceptance rate: ${result.acceptedRate}")
        Log.d(TAG, "Rejected IDs: ${result.rejected.map { it.first }}")

        Log.d(TAG, "THRESHOLD")
        Log.d(TAG, "K: $k")
        Log.d(TAG, "Relaxation: $relaxation")
        Log.d(TAG, "Training split: $trainingSplit")
        Log.d(TAG, "Value: ${result.threshold}")

        Log.d(TAG, "NEGATIVE")
        Log.d(TAG, "Items: ${result.negativeSize}")
        Log.d(TAG, "False acceptances: ${result.negativeAccepted.size}")
        Log.d(TAG, "False acceptance rate: ${result.falseAcceptanceRate}")
        Log.d(TAG, "Negative rejection rate: ${result.negativeRejectionRate}")
        Log.d(TAG, "False accepted IDs: ${result.negativeAccepted.map { it.first }}")
    }
}