package com.fpf.smartscan.cloud.index

import android.util.Log
import com.fpf.smartscan.core.errors.AppException
import com.fpf.smartscan.core.index.BaseIndexListener
import com.fpf.smartscan.core.media.MediaItem
import com.fpflabs.llmconnect.HttpException


object CloudImageIndexListener : BaseIndexListener(
    tag = "CloudImageIndexListener"
) {
    override val itemName: String = "Image"

    override suspend fun onError( error: Exception, item: MediaItem) {
        if (error is HttpException) {
            when (error.statusCode) {
                401, 403 -> throw AppException.InvalidApiKey()
                429 ->  throw AppException.RateLimit()
            }
        }
        Log.e(tag, "Error during processing", error)
    }
}
