package com.fpf.smartscan.core.search

import android.net.Uri

sealed interface SearchQuery {
    val filter: SearchFilter

    companion object {
        const val DESCRIPTION_SEARCH_PREFIX = "text:"
    }

    data class ImageQuery(
        val uri: Uri,
        override val filter: SearchFilter = SearchFilter(),
    ) : SearchQuery

    data class TextQuery(
        val text: String,
        val isDescriptionSearch: Boolean = false,
        override val filter: SearchFilter = SearchFilter(),
    ) : SearchQuery
}