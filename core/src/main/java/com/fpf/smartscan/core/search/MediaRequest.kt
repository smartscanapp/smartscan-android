package com.fpf.smartscan.core.search

import com.fpf.smartscan.core.media.MediaFilter
import com.fpf.smartscan.core.tag.Tag

sealed interface MediaRequest {
    val filter: MediaFilter

    data class SemanticSearch(
        override val filter: MediaFilter,
        val ids: List<Long>,
        val tag: Tag? = null
    ) : MediaRequest

    data class TagOnly(
        val tag: Tag,
        override val filter: MediaFilter,
    ) : MediaRequest

    data class DuplicatesOnly(
        override val filter: MediaFilter,
    ) : MediaRequest
}

fun MediaRequest.updateFilter(filter: MediaFilter): MediaRequest = when (this) {
        is MediaRequest.SemanticSearch -> copy(filter = filter)
        is MediaRequest.TagOnly -> copy(filter = filter)
        is MediaRequest.DuplicatesOnly -> copy(filter = filter)
    }