package com.fpf.smartscan.core.media.videos.frames

import android.graphics.Bitmap

internal data class SelectedFrameCandidate(
    val timestampUs: Long,
    val bitmap: Bitmap,
    val hash: Long,
    val sharpness: Double,
)