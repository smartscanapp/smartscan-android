package com.fpf.smartscan.ui.screens.collections

import com.fpf.smartscan.core.collections.MediaCollection
import com.fpf.smartscan.core.media.BaseMediaFilter
import com.fpf.smartscan.core.media.MediaItem
import com.fpf.smartscan.core.search.SortBy
import com.fpf.smartscan.ui.shared.state.SelectionState

data class CollectionItemsState(
    val collection: MediaCollection? = null,
    val filter: BaseMediaFilter = BaseMediaFilter(),
    val sortBy: SortBy = SortBy.Date(),
    val loading: Boolean = false,
    val mediaToView: MediaItem? = null,
    val selection: SelectionState<MediaItem> = SelectionState(),
    val totalItems: Int = 0
)