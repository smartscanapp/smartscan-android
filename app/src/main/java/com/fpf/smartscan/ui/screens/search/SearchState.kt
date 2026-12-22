package com.fpf.smartscan.ui.screens.search

import android.net.Uri
import com.fpf.smartscan.core.media.BaseMediaFilter
import com.fpf.smartscan.core.media.MediaItem
import com.fpf.smartscan.core.media.MediaType
import com.fpf.smartscan.core.search.MediaRequest
import com.fpf.smartscan.core.search.SortBy
import com.fpf.smartscan.ui.shared.state.SelectionState

data class SearchState(
    val mediaRequest: MediaRequest? = null,
    val queryImage: Uri? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val resultToView: MediaItem? = null,
    val selection: SelectionState<MediaItem> = SelectionState(),
    val filter: BaseMediaFilter = BaseMediaFilter(mediaType = MediaType.IMAGE),
    val sortBy: SortBy = SortBy.Date(),
    val recentSearches: List<String> = emptyList(),
    val totalResults: Int? = null
){
    val mediaType: MediaType
        get()=filter.mediaType?: MediaType.IMAGE

    val hasResult: Boolean = totalResults != null && mediaRequest != null
}