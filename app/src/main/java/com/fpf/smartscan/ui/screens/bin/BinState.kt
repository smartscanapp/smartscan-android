package com.fpf.smartscan.ui.screens.bin

import com.fpf.smartscan.core.media.BaseMediaFilter
import com.fpf.smartscan.core.media.MediaItem
import com.fpf.smartscan.ui.shared.state.SelectionState

data class BinState(
    val filter: BaseMediaFilter = BaseMediaFilter(),
    val loading: Boolean = false,
    val mediaToView: MediaItem? = null,
    val selection: SelectionState<MediaItem> = SelectionState(),
    val trashedIds: List<Long> = emptyList()
)