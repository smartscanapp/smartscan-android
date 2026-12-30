package com.fpf.smartscan.core.media

import android.content.ContentUris
import android.net.Uri
import android.provider.MediaStore
import coil3.compose.AsyncImagePainter
import android.util.Log
import java.io.FileNotFoundException
import java.lang.SecurityException

const val TAG = "MediaError"
fun onMediaLoadingError( error: AsyncImagePainter.State.Error, onDelete: (Long, MediaType) -> Unit) {
    when (val throwable = error.result.throwable) {
        is SecurityException,
        is FileNotFoundException -> {
            val uri = error.result.request.data
            val id = ContentUris.parseId(uri as Uri)
            if(uri.toString().startsWith(MediaStore.Images.Media.EXTERNAL_CONTENT_URI.toString())){
                onDelete(id, MediaType.IMAGE)
            }else if(uri.toString().startsWith(MediaStore.Video.Media.EXTERNAL_CONTENT_URI.toString())){
                onDelete(id, MediaType.VIDEO)
            }
        }

        else -> {
            Log.e(TAG, "Unhandled media error", throwable)
        }
    }
}
