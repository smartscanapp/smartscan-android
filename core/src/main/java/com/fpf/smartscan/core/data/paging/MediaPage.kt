package com.fpf.smartscan.core.data.paging

import com.fpf.smartscan.core.media.MediaMetadata

data class MediaPage(
    val items: List<MediaMetadata>,
    val nextKey: Int?
)