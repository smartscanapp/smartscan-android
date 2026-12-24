package com.fpf.smartscan.core.media.videos.frames

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.core.graphics.get

internal object VideoFrameUtils {

    fun getDurationUs(context: Context, uri: Uri): Long {
        return MediaMetadataRetriever().let { retriever ->
            try {
                retriever.setDataSource(context, uri)
                retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_DURATION
                )!!.toLong() * 1000
            } finally {
                retriever.release()
            }
        }
    }

    fun differenceHash(bitmap: Bitmap): Long {
        val width = bitmap.width
        val height = bitmap.height

        var hash = 0L

        for (y in 0 until 8) {
            for (x in 0 until 8) {
                hash = hash shl 1

                if (luminance(bitmap, x + 1, y, width, height) <
                    luminance(bitmap, x, y, width, height)
                ) {
                    hash = hash or 1L
                }
            }
        }

        return hash
    }

    fun calculateSharpness(bitmap: Bitmap): Double {
        val width = bitmap.width
        val height = bitmap.height

        if (width < 3 || height < 3) return 0.0

        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        fun pixelLuminance(x: Int, y: Int): Int = luminance(pixels[y * width + x])

        var sum = 0.0
        var sumSquared = 0.0
        var count = 0

        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                val center = pixelLuminance(x, y)

                val laplacian =
                    pixelLuminance(x - 1, y) +
                            pixelLuminance(x + 1, y) +
                            pixelLuminance(x, y - 1) +
                            pixelLuminance(x, y + 1) -
                            4 * center

                sum += laplacian
                sumSquared += laplacian.toDouble() * laplacian
                count++
            }
        }

        val mean = sum / count

        return sumSquared / count - mean * mean
    }

    private fun luminance(
        bitmap: Bitmap,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
    ): Int {
        val pixel = bitmap[x * (width - 1) / 8, y * (height - 1) / 7]
        return luminance(pixel)
    }

    private fun luminance(pixel: Int): Int {
        val red = (pixel shr 16) and 0xFF
        val green = (pixel shr 8) and 0xFF
        val blue = pixel and 0xFF

        return (red * 299 + green * 587 + blue * 114) / 1000
    }
}