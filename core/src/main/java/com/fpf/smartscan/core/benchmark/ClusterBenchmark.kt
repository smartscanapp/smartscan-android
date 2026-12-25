
package com.fpf.smartscan.core.benchmark

import com.fpf.smartscan.core.data.clusters.ClusterVote
import com.fpf.smartscan.core.data.media.MediaMetadataRepository
import com.fpf.smartscan.core.media.MediaType

data class ClusterLabelMetric(
    val labelId: Long,
    val clusterId: Long?,
    val truePositives: Int,
    val falsePositives: Int,
    val falseNegatives: Int,
    val precision: Float,
    val recall: Float,
)

data class ClusterBenchmarkResult(
    val labelMetrics: List<ClusterLabelMetric>,
    val macroPrecision: Float,
    val macroRecall: Float,
)

data class LabelBenchmarkData(
    val labelId: Long,
    val mediaIds: Set<Long>,
    val clusterVotes: List<ClusterVote>,
)

class ClusterBenchmark(
    private val mediaRepository: MediaMetadataRepository,
    private val labelIds: List<Long>,
    private val mediaType: MediaType,
) : Benchmark<List<LabelBenchmarkData>, ClusterBenchmarkResult> {


    suspend fun getLabelBenchmarkData(
        labelIds: List<Long>,
        mediaType: MediaType,
    ): List<LabelBenchmarkData> =
        labelIds.distinct().map { labelId ->

            val mediaIds = mediaRepository.getIdsByTag(
                tagId = labelId,
                mediaType = mediaType,
                isDuplicate = false,
            ).toSet()

            val clusterVotes = mediaRepository.getClusterVotesByTag(
                tagId = labelId,
                mediaType = mediaType,
            )

            LabelBenchmarkData(
                labelId = labelId,
                mediaIds = mediaIds,
                clusterVotes = clusterVotes,
            )
        }

    override suspend fun getData(): List<LabelBenchmarkData> {
        return getLabelBenchmarkData(labelIds, mediaType)
    }

    override suspend fun run(data: List<LabelBenchmarkData>): ClusterBenchmarkResult {
        val clusterCache = mutableMapOf<Long, Set<Long>>()

        val metrics = data.map { data ->

            val bestClusterId = data.clusterVotes.firstOrNull()?.clusterId

            val clusterMediaIds = bestClusterId?.let { clusterId ->
                clusterCache.getOrPut(clusterId) {
                    mediaRepository.getByCluster(
                        clusterId = clusterId,
                        mediaType = mediaType,
                        isDuplicate = false,
                    ).mapTo(mutableSetOf()) { it.id }
                }
            } ?: emptySet()

            val truePositives = data.mediaIds.count {
                it in clusterMediaIds
            }

            val falsePositives = clusterMediaIds.size - truePositives
            val falseNegatives = data.mediaIds.size - truePositives

            ClusterLabelMetric(
                labelId = data.labelId,
                clusterId = bestClusterId,
                truePositives = truePositives,
                falsePositives = falsePositives,
                falseNegatives = falseNegatives,
                precision = if (clusterMediaIds.isNotEmpty()) {
                    truePositives.toFloat() / clusterMediaIds.size
                } else {
                    0f
                },
                recall = if (data.mediaIds.isNotEmpty()) {
                    truePositives.toFloat() / data.mediaIds.size
                } else {
                    0f
                },
            )
        }

        val validMetrics = metrics.filter {
            it.truePositives + it.falseNegatives > 0
        }

        return ClusterBenchmarkResult(
            labelMetrics = metrics,
            macroPrecision = validMetrics.map { it.precision }
                .average().toFloatOrZero(),
            macroRecall = validMetrics.map { it.recall }
                .average().toFloatOrZero(),
        )
    }

    private fun Double.toFloatOrZero(): Float =
        if (isNaN()) 0f else toFloat()
}
