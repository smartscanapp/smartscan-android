package com.fpf.smartscan.core.media.videos.frames

import android.graphics.Bitmap

data class SelectedVideoFrame(
    val timestampUs: Long,
    val bitmap: Bitmap,
)