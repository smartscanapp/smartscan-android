package com.fpf.smartscan.ui.screens.concepts

import com.fpf.smartscan.core.concepts.Concept
import com.fpf.smartscan.core.media.BaseMediaFilter
import com.fpf.smartscan.core.media.MediaItem
import com.fpf.smartscan.core.search.SortBy

data class ConceptItemsState(
    val concept: Concept? = null,
    val filter: BaseMediaFilter = BaseMediaFilter(),
    val sortBy: SortBy = SortBy.Date(),
    val loading: Boolean = false,
    val mediaToView: MediaItem? = null,
)