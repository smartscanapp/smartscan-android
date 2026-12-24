package com.fpf.smartscan.core.media.videos.frames

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.fpf.smartscansdk.core.SmartScanException

object UniformFrameSelector : VideoFrameSelector {
    override suspend fun selectFrames(
        context: Context,
        uri: Uri,
        frameCount: Int,
        outputWidth: Int,
        outputHeight: Int,
    ): List<SelectedVideoFrame> {
        val retriever = MediaMetadataRetriever()
        val extractor = MediaExtractor()

        return try {
            retriever.setDataSource(context, uri)
            extractor.setDataSource(context, uri, null)

            val frameList = mutableListOf<SelectedVideoFrame>()
            val durationUs= VideoFrameUtils.getDurationUs(context, uri)

            val mime = (0 until extractor.trackCount)
                .map { extractor.getTrackFormat(it) }
                .firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
                ?.getString(MediaFormat.KEY_MIME)

            for (i in 0 until frameCount) {
                val frameTimeUs = (i * durationUs) / frameCount
                val bitmap = retriever.getScaledFrameAtTime(
                    frameTimeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    outputWidth,
                    outputHeight
                )
                    ?: throw SmartScanException.UnsupportedVideoCodec("Video codec or profile not supported: $mime")
                frameList.add(
                    SelectedVideoFrame(timestampUs = frameTimeUs, bitmap = bitmap)
                )
            }
            frameList
        } finally {
            retriever.release()
            extractor.release()
        }
    }
}