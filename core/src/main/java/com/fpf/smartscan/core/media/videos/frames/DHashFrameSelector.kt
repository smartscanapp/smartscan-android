package com.fpf.smartscan.core.media.videos.frames

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import java.lang.Long.bitCount

class DHashFrameSelector(
    private val oversampleFactor: Int = 3,
    private val maxHammingDistance: Int = 4,
) : VideoFrameSelector {

    init {
        require(oversampleFactor > 0)
        require(maxHammingDistance in 0..64)
    }

    private data class Candidate(
        val timestampUs: Long,
        val bitmap: Bitmap,
        val hash: Long,
        val sharpness: Double,
    )

    override suspend fun selectFrames(
        context: Context,
        uri: Uri,
        frameCount: Int,
        outputWidth: Int,
        outputHeight: Int,
    ): List<SelectedVideoFrame> {
        require(frameCount > 0)

        val candidateCount = frameCount * oversampleFactor

        val candidates = UniformFrameSelector.selectFrames(
            context = context,
            uri = uri,
            outputWidth = outputWidth,
            outputHeight = outputHeight,
            frameCount = candidateCount,
        )

        val uniqueFrames = mutableListOf<Candidate>()

        candidates.forEach { selectedVideo ->
            val bitmap = selectedVideo.bitmap
            val hash = VideoFrameUtils.differenceHash(bitmap)
            val sharpness = VideoFrameUtils.calculateSharpness(bitmap)

            val duplicate = uniqueFrames.firstOrNull {
                bitCount(it.hash xor hash) <= maxHammingDistance
            }

            if (duplicate == null) {
                uniqueFrames.add(
                    Candidate(
                        timestampUs = selectedVideo.timestampUs,
                        bitmap = bitmap,
                        hash = hash,
                        sharpness = sharpness,
                    )
                )
            } else if (sharpness > duplicate.sharpness) {
                duplicate.bitmap.recycle()

                uniqueFrames[uniqueFrames.indexOf(duplicate)] = Candidate(
                    timestampUs = selectedVideo.timestampUs,
                    bitmap = bitmap,
                    hash = hash,
                    sharpness = sharpness,
                )
            } else {
                bitmap.recycle()
            }
        }

        val selectedIndices = if (uniqueFrames.size <= frameCount) {
            uniqueFrames.indices.toList()
        } else {
            List(frameCount) { index ->
                if (frameCount == 1) {
                    0
                } else {
                    index * (uniqueFrames.size - 1) / (frameCount - 1)
                }
            }
        }

        val selectedSet = selectedIndices.toSet()

        uniqueFrames.forEachIndexed { index, candidate ->
            if (index !in selectedSet) {
                candidate.bitmap.recycle()
            }
        }

        return selectedIndices.map { index ->
            val candidate = uniqueFrames[index]
            SelectedVideoFrame(
                timestampUs = candidate.timestampUs,
                bitmap = candidate.bitmap,
            )
        }
    }
}