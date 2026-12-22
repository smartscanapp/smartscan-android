
package com.fpf.smartscan.core.data.paging

import com.fpf.smartscan.core.data.media.MediaMetadataRepository
import com.fpf.smartscan.core.media.BaseMediaFilter
import com.fpf.smartscan.core.media.MediaFilter
import com.fpf.smartscan.core.search.SortBy

class BinPagingSource(
    private val trashedIds: List<Long>,
    filter: BaseMediaFilter = BaseMediaFilter(),
    sortBy: SortBy = SortBy.Date(),
    private val mediaMetadataRepository: MediaMetadataRepository,
) : MediaItemPagingSource(
    filter = filter,
    sortBy = sortBy
) {

    override suspend fun getMediaItems(
        filter: MediaFilter,
        sortBy: SortBy,
        pageSize: Int,
        offset: Int
    ): MediaPage {

        val pageIds = trashedIds
            .drop(offset)
            .take(pageSize)

        if (pageIds.isEmpty()) {
            return MediaPage(
                items = emptyList(),
                nextKey = null
            )
        }

        val items = mediaMetadataRepository.getByIds(
            mediaIds = pageIds,
            type = filter.mediaType,
            isTrashed = true
        )

        val hasMore = offset + pageIds.size < trashedIds.size
        val nextKey = if (hasMore) {
            (offset / pageSize) + 1
        } else {
            null
        }
        return MediaPage(
            items = items,
            nextKey = nextKey
        )
    }
}
