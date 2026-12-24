package com.fpf.smartscan.core.data.paging

import com.fpf.smartscan.core.media.MediaItem

data class MediaPage(
    val items: List<MediaItem>,
    val nextKey: Int?
)