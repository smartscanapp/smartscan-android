package com.fpf.smartscan.core.media.videos.frames

import android.content.Context
import android.net.Uri
import java.lang.Long.bitCount

class TemporalDHashFramerSelector(
    private val oversampleFactor: Int = 3,
    private val maxHammingDistance: Int = 4,
) : VideoFrameSelector {

    init {
        require(oversampleFactor > 0)
        require(maxHammingDistance in 0..64)
    }

    override suspend fun selectFrames(
        context: Context,
        uri: Uri,
        frameCount: Int,
        outputWidth: Int,
        outputHeight: Int,
    ): List<SelectedVideoFrame> {
        require(frameCount > 0)

        val candidateCount = frameCount * oversampleFactor

        val selectedVideos = UniformFrameSelector.selectFrames(
            context = context,
            uri = uri,
            outputWidth = outputWidth,
            outputHeight = outputHeight,
            frameCount = candidateCount,
        )

        val candidates = selectedVideos.map { selectedVideo ->
            SelectedFrameCandidate(
                timestampUs = selectedVideo.timestampUs,
                bitmap = selectedVideo.bitmap,
                hash = VideoFrameUtils.differenceHash(selectedVideo.bitmap),
                sharpness = VideoFrameUtils.calculateSharpness(selectedVideo.bitmap),
            )
        }

        val selectedFrames = mutableListOf<SelectedFrameCandidate>()

        candidates.chunked(oversampleFactor).forEach { segment ->
            val groups = mutableListOf<MutableList<SelectedFrameCandidate>>()

            segment.forEach { candidate ->
                val matchingGroup = groups.firstOrNull { group ->
                    group.any {
                        bitCount(it.hash xor candidate.hash) <= maxHammingDistance
                    }
                }

                if (matchingGroup == null) {
                    groups.add(mutableListOf(candidate))
                } else {
                    matchingGroup.add(candidate)
                }
            }

            val representativeGroup = groups.maxWithOrNull(
                compareBy<MutableList<SelectedFrameCandidate>> { it.size }
                    .thenBy { group -> group.maxOf { it.sharpness } }
            ) ?: return@forEach

            val representative = representativeGroup.maxBy {
                it.sharpness
            }

            selectedFrames.add(representative)

            segment.forEach { candidate ->
                if (candidate !== representative) {
                    candidate.bitmap.recycle()
                }
            }
        }

        return selectedFrames.map { candidate ->
            SelectedVideoFrame(
                timestampUs = candidate.timestampUs,
                bitmap = candidate.bitmap,
            )
        }
    }
}