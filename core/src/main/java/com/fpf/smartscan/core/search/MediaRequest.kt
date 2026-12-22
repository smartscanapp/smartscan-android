package com.fpf.smartscan.core.search

import android.net.Uri
import com.fpf.smartscan.core.media.MediaFilter
import com.fpf.smartscan.core.tag.Tag

sealed interface MediaRequest {
    val filter: MediaFilter

    sealed interface SemanticSearch : MediaRequest {
        val ids: List<Long>
    }

    data class SemanticTextSearch(
        override val filter: MediaFilter,
        override val ids: List<Long>,
        val parsedQuery: ParsedQuery,
    ) : SemanticSearch

    data class SemanticImageSearch(
        override val filter: MediaFilter,
        override val ids: List<Long>,
        val uri: Uri
    ) : SemanticSearch

    data class TagOnly(
        val tag: Tag,
        override val filter: MediaFilter,
    ) : MediaRequest

    data class DuplicatesOnly(
        override val filter: MediaFilter,
    ) : MediaRequest
}
fun MediaRequest.updateFilter(filter: MediaFilter): MediaRequest = when (this) {
        is MediaRequest.SemanticImageSearch -> copy(filter = filter)
        is MediaRequest.SemanticTextSearch -> copy(filter = filter)
        is MediaRequest.TagOnly -> copy(filter = filter)
        is MediaRequest.DuplicatesOnly -> copy(filter = filter)
    }