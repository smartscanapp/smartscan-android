package com.fpf.smartscan.core.data.paging

import com.fpf.smartscan.core.data.media.MediaMetadataRepository
import com.fpf.smartscan.core.media.MediaFilter
import com.fpf.smartscan.core.search.MediaRequest
import com.fpf.smartscan.core.search.SortBy

class SearchPagingSource(
    private val query: MediaRequest,
    private val mediaMetadataRepository: MediaMetadataRepository,
    sortBy: SortBy = SortBy.Date(),
    ) : MediaItemPagingSource(
    filter = query.filter,
    sortBy = sortBy
) {

    override suspend fun getMediaItems(
        filter: MediaFilter,
        sortBy: SortBy,
        pageSize: Int,
        offset: Int
    ): MediaPage {

        require(filter.mediaType != null) {
            "Media type must be provided"
        }

        return when(query) {
            is MediaRequest.SemanticSearch  -> {
                val pageIds = query.ids
                    .drop(offset)
                    .take(pageSize)

                val items = if(query.tag != null ){
                    mediaMetadataRepository.getByTag(
                        tagId = query.tag.id,
                        mediaIds = pageIds,
                        mediaType = filter.mediaType,
                        isDuplicate = filter.isDuplicate,
                        startDate = filter.startDate,
                        endDate = filter.endDate,
                    )
                }else{
                    mediaMetadataRepository.getByIds(
                        mediaIds = pageIds,
                        type = filter.mediaType,
                        isDuplicate = filter.isDuplicate,
                        startDate = filter.startDate,
                        endDate = filter.endDate,
                    )
                }
                val nextKey = if (offset + pageIds.size < query.ids.size) {
                    (offset / pageSize) + 1
                } else {
                    null
                }

                MediaPage(
                    items = items,
                    nextKey = nextKey
                )
            }

            is MediaRequest.TagOnly -> {
                val items = mediaMetadataRepository.getByTag(
                    tagId = query.tag.id,
                    mediaType = filter.mediaType,
                    startDate = filter.startDate,
                    endDate = filter.endDate,
                    offset = offset,
                    limit = pageSize
                )

                val nextKey = if (items.size == pageSize) {
                    (offset / pageSize) + 1
                } else {
                    null
                }
                MediaPage(
                    items = items,
                    nextKey =nextKey
                )
            }

            is MediaRequest.DuplicatesOnly -> {
                val items = mediaMetadataRepository.get(
                    mediaType = filter.mediaType,
                    isDuplicate = true,
                    startDate = filter.startDate,
                    endDate = filter.endDate,
                    offset = offset,
                    limit = pageSize
                )

                val nextKey = if (items.size == pageSize) {
                    (offset / pageSize) + 1
                } else {
                    null
                }

                MediaPage(
                    items = items,
                    nextKey = nextKey
                )
            }
        }
    }
}