package com.fpf.smartscan.core.search

import android.net.Uri
import android.os.Parcelable
import com.fpf.smartscan.core.media.MediaType
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.Serializable

@Parcelize
sealed interface SemanticSearchQuery : Parcelable {
    val ids: List<Long>?
    val mediaType: MediaType
    val startDate: Long?
    val endDate: Long?

    companion object {
        const val DESCRIPTION_SEARCH_PREFIX = "text:"
    }

    data class Image(
        val uri: Uri,
        override val mediaType: MediaType,
        override val startDate: Long? = null,
        override val endDate: Long? = null,
        override val ids: List<Long>? = null,
    ) : SemanticSearchQuery

    data class Text(
        val text: String,
        val isDescriptionSearch: Boolean = false,
        override val mediaType: MediaType,
        override val startDate: Long? = null,
        override val endDate: Long? = null,
        override val ids: List<Long>? = null,
    ) : SemanticSearchQuery
}