
package com.fpf.smartscan.core.benchmark

import com.fpf.smartscan.core.data.clusters.ClusterVote
import com.fpf.smartscan.core.data.media.MediaMetadataRepository
import com.fpf.smartscan.core.media.MediaType

data class ClusterTagMetric(
    val tagId: Long,
    val clusterId: Long?,
    val truePositives: Int,
    val falsePositives: Int,
    val falseNegatives: Int,
    val precision: Float,
    val recall: Float,
)

data class ClusterTagMetricsBenchmarkResult(
    val tagMetrics: List<ClusterTagMetric>,
    val macroPrecision: Float,
    val macroRecall: Float,
)

data class TagBenchmarkData(
    val tagId: Long,
    val mediaIds: Set<Long>,
    val clusterVotes: List<ClusterVote>,
)

class ClusterTagMetricsBenchmark(
    private val mediaRepository: MediaMetadataRepository,
) {

    suspend fun getBenchmarkData(tagIds: List<Long>, mediaType: MediaType): List<TagBenchmarkData> =
        tagIds.distinct().map { tagId ->

            val mediaIds = mediaRepository.getIdsByTag(
                tagId = tagId,
                mediaType = mediaType,
                isDuplicate = false,
            ).toSet()

            val clusterVotes = mediaRepository.getClusterVotesByTag(
                tagId = tagId,
                mediaType = mediaType,
            )

            TagBenchmarkData(
                tagId = tagId,
                mediaIds = mediaIds,
                clusterVotes = clusterVotes,
            )
        }

    suspend fun run(tagIds: List<Long>, mediaType: MediaType, ): ClusterTagMetricsBenchmarkResult {
        val benchmarkData = getBenchmarkData(tagIds, mediaType)
        val clusterCache = mutableMapOf<Long, Set<Long>>()

        val metrics = benchmarkData.map { data ->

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

            ClusterTagMetric(
                tagId = data.tagId,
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

        return ClusterTagMetricsBenchmarkResult(
            tagMetrics = metrics,
            macroPrecision = validMetrics.map { it.precision }
                .average().toFloatOrZero(),
            macroRecall = validMetrics.map { it.recall }
                .average().toFloatOrZero(),
        )
    }

    private fun Double.toFloatOrZero(): Float =
        if (isNaN()) 0f else toFloat()
}
