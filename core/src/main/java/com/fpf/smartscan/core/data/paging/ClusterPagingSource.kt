package com.fpf.smartscan.core.data.paging

import com.fpf.smartscan.core.data.media.MediaMetadataRepository
import com.fpf.smartscan.core.media.BaseMediaFilter
import com.fpf.smartscan.core.media.MediaFilter
import com.fpf.smartscan.core.search.SortBy

class ClusterPagingSource(
    filter: BaseMediaFilter = BaseMediaFilter(),
    sortBy: SortBy = SortBy.Date(),
    private val clusterId: Long?,
    private val mediaMetadataRepository: MediaMetadataRepository,
) : MediaItemPagingSource(filter = filter, sortBy = sortBy) {

    override suspend fun getMediaItems(
        filter: MediaFilter,
        sortBy: SortBy,
        pageSize: Int,
        offset: Int
    ): MediaPage {
        if(clusterId == null) return MediaPage(emptyList(), null)

        val items = mediaMetadataRepository.getByCluster(
            clusterId,
            type = filter.mediaType,
            limit = pageSize + 1,
            offset = offset,
            ascending = sortBy.ascending,
            isDuplicate = false
        )

        val hasMore = items.size > pageSize
        val nextKey  = if (hasMore) (offset / pageSize) + 1 else null

        return MediaPage(
            items = if (hasMore) items.dropLast(1) else items,
            nextKey = nextKey
        )
    }
}