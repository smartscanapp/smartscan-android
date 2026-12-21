package com.fpf.smartscan.core.data.paging

import androidx.paging.PagingSource
import androidx.paging.PagingState
import com.fpf.smartscan.core.data.mappers.toItem
import com.fpf.smartscan.core.media.BaseMediaFilter
import com.fpf.smartscan.core.media.MediaFilter
import com.fpf.smartscan.core.media.MediaItem
import com.fpf.smartscan.core.search.SortBy

abstract class MediaItemPagingSource(
    private val filter: MediaFilter = BaseMediaFilter(),
    private val sortBy: SortBy = SortBy.Date(),
) : PagingSource<Int, MediaItem>() {

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, MediaItem> {
        return try {
            val page = params.key ?: 0
            val pageSize = params.loadSize
            val offset = page * pageSize

            val mediaPage = getMediaItems(
                filter = filter,
                sortBy = sortBy,
                pageSize = pageSize,
                offset = offset
            )

            LoadResult.Page(
                data = mediaPage.items.map { it.toItem() },
                prevKey = if (page == 0) null else page - 1,
                nextKey = mediaPage.nextKey
            )
        } catch (e: Exception) {
            LoadResult.Error(e)
        }
    }

    override fun getRefreshKey(state: PagingState<Int, MediaItem>): Int? {
        return state.anchorPosition?.let { pos ->
            state.closestPageToPosition(pos)?.prevKey?.plus(1)
                ?: state.closestPageToPosition(pos)?.nextKey?.minus(1)
        }
    }

    protected abstract suspend fun getMediaItems(
        filter: MediaFilter,
        sortBy: SortBy,
        pageSize: Int,
        offset: Int
    ): MediaPage
}