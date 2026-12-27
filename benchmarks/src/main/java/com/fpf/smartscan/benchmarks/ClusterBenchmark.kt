
package com.fpf.smartscan.benchmarks

import android.content.Context
import android.util.Log
import com.fpf.smartscan.core.cluster.ClusterManager
import com.fpf.smartscan.core.data.clusters.ClusterVote
import com.fpf.smartscan.core.data.media.MediaMetadataRepository
import com.fpf.smartscan.core.media.MediaItem
import com.fpf.smartscan.core.media.MediaType
import com.fpf.smartscan.core.tag.TagManager
import com.fpf.smartscansdk.core.cluster.Cluster
import kotlin.math.roundToInt
import kotlin.random.Random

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


// TODO: replace TagManager with direct use of tag repository?
class ClusterBenchmark(
    private val mediaMetadataRepository: MediaMetadataRepository,
    private val labelIds: List<Long>,
    private val clusterManager: ClusterManager,
    private val tagManager: TagManager,
){

    companion object {
        private const val TAG = "ClusterBenchmark"
    }

    suspend fun run(
        context: Context,
        verbose: Boolean = false,
        seedClusters: Boolean = false,
        seedPct: Float = 0.20f,
        randomSeed: Int = 72,
        maxSamples: Int = 5,
        mediaTypes: List<MediaType> = listOf(MediaType.VIDEO, MediaType.IMAGE),

        ): Map<MediaType, ClusterBenchmarkResult> {
            val tags = tagManager.getCollections()
            if(verbose){
                Log.d(TAG, "Tags:\n${tags.joinToString("\n") { "id=${it.id}, name=${it.name}" }}")
            }
            val tagIds = tags.map { it.id }
            val seeds: MutableList<Cluster> = mutableListOf()
            if(seedClusters){
                val tagToItemsMap = mutableMapOf<Long, Set<MediaItem>>()
                for(tag in tagIds){
                    val media = mediaMetadataRepository.getByTag(tag)
                    val sampleSize = maxOf(seedPct * media.size.toFloat(), 1f).roundToInt().coerceAtMost(maxSamples)
                    tagToItemsMap[tag] = media.shuffled(Random(randomSeed)).take(sampleSize).toSet()
                }
                tagToItemsMap.entries.forEach { [_, items] ->
                    seeds.add(
                        clusterManager.createCluster(items, null)
                    )
                }
                Log.d(TAG, "Seeds used=${seeds.size}")
            }

            // NOTE: INTENTIONALLY CLEAR ALL CLUSTERS
            val results = mediaTypes.associateWith { mediaType ->
                clusterManager.deleteAllClusters(context)
                clusterManager.cluster(mediaMetadataRepository.getUnclusteredItemIds(), seeds)
                val data = getData(mediaType)
                runInternal(data, mediaType)
            }
        return results
        }

    private suspend fun runInternal(data: List<LabelBenchmarkData>, mediaType: MediaType): ClusterBenchmarkResult {
        val clusterCache = mutableMapOf<Long, Set<Long>>()

        val metrics = data.map { data ->

            val bestClusterId = data.clusterVotes.firstOrNull()?.clusterId

            val clusterMediaIds = bestClusterId?.let { clusterId ->
                clusterCache.getOrPut(clusterId) {
                    mediaMetadataRepository.getByCluster(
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


    suspend fun getData(mediaType: MediaType): List<LabelBenchmarkData> = labelIds.distinct().map { labelId ->
            val mediaIds = mediaMetadataRepository.getIdsByTag(
                tagId = labelId,
                mediaType = mediaType,
                isDuplicate = false,
            ).toSet()

            val clusterVotes = mediaMetadataRepository.getClusterVotesByTag(
                tagId = labelId,
                mediaType = mediaType,
            )

            LabelBenchmarkData(
                labelId = labelId,
                mediaIds = mediaIds,
                clusterVotes = clusterVotes,
            )
        }


    private fun Double.toFloatOrZero(): Float = if (isNaN()) 0f else toFloat()
}
