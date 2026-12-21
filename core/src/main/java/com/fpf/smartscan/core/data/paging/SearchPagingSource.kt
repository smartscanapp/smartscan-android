package com.fpf.smartscan.core.data.paging

import com.fpf.smartscan.core.data.media.MediaMetadataRepository
import com.fpf.smartscan.core.media.BaseMediaFilter
import com.fpf.smartscan.core.media.MediaFilter
import com.fpf.smartscan.core.media.MediaMetadata
import com.fpf.smartscan.core.search.SearchFilter
import com.fpf.smartscan.core.search.SortBy
import com.fpf.smartscan.core.tag.Tag

// TODO: Allow nullable resultIds
class SearchPagingSource(
    private val resultIds: List<Long>?,
    private val tag: Tag? = null,
    filter: MediaFilter = BaseMediaFilter(),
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

        require(filter.mediaType != null) {
            "Media type must be provided"
        }

        val isSemanticSearch = !resultIds.isNullOrEmpty()
        val isTagOnlySearch = tag != null && resultIds == null
        val isDuplicateOnlySearch = filter.isDuplicate == true && resultIds == null

        return when {
            isSemanticSearch -> {
                val pageIds = resultIds
                    .drop(offset)
                    .take(pageSize)

                val items = if(tag != null ){
                    mediaMetadataRepository.getByTag(
                        tagId = tag.id,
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

                MediaPage(
                    items = items,
                    nextKey = if (offset + pageIds.size < resultIds.size) offset + pageSize else null
                )
            }

            isTagOnlySearch -> {
                val items = mediaMetadataRepository.getByTag(
                    tagId = tag.id,
                    mediaType = filter.mediaType,
                    startDate = filter.startDate,
                    endDate = filter.endDate,
                    offset = offset,
                    limit = pageSize
                )

                MediaPage(
                    items = items,
                    nextKey = if (items.size == pageSize) offset + pageSize else null
                )
            }

            isDuplicateOnlySearch -> {
                val items = mediaMetadataRepository.get(
                    mediaType = filter.mediaType,
                    isDuplicate = true,
                    startDate = filter.startDate,
                    endDate = filter.endDate,
                    offset = offset,
                    limit = pageSize
                )

                MediaPage(
                    items = items,
                    nextKey = if (items.size == pageSize) offset + pageSize else null
                )
            }

            else -> MediaPage(
                items = emptyList(),
                nextKey = null
            )
        }
    }}