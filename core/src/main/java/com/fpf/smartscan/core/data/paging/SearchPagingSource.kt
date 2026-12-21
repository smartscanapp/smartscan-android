package com.fpf.smartscan.core.data.paging

import com.fpf.smartscan.core.data.media.MediaMetadataRepository
import com.fpf.smartscan.core.media.MediaFilter
import com.fpf.smartscan.core.media.MediaMetadata
import com.fpf.smartscan.core.search.SortBy

// TODO: Allow nullable resultIds
class SearchPagingSource(
    private val resultIds: List<Long>,
    filter: MediaFilter = MediaFilter(),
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
    ): List<MediaMetadata> {

        val activeResultIds = when (filter.isDuplicate) {
            null -> resultIds
            else -> {
                val duplicateIds = mediaMetadataRepository.getIds(
                    mediaIds = resultIds,
                    type = filter.mediaType,
                    isDuplicate = true
                ).toSet()

                // filter intentionally used to preserve semantic ordering of resultIds
                if (filter.isDuplicate) {
                    resultIds.filter { it in duplicateIds }
                } else {
                    resultIds.filterNot { it in duplicateIds }
                }
            }
        }

        val pageIds = activeResultIds
            .drop(offset)
            .take(pageSize + 1)

        if (pageIds.isEmpty()) {
            return emptyList()
        }


        require(filter.mediaType != null ){"Media type must be provided"}

        val items = mediaMetadataRepository.getByIds(
            mediaIds = pageIds,
            type = filter.mediaType,
        )
        val itemsById = items.associateBy { it.id }

        return pageIds.mapNotNull(itemsById::get)
    }
}