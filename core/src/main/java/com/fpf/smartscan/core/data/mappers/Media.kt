package com.fpf.smartscan.core.data.mappers

import com.fpf.smartscan.core.data.media.HideableMediaEntity
import com.fpf.smartscan.core.data.media.MediaMetadataEntity
import com.fpf.smartscan.core.media.MediaItem

fun MediaMetadataEntity.toDomain(): MediaItem = MediaItem(
    id=id,
    type = type,
    dateAdded = dateAdded,
    description=description
)

fun MediaItem.toEntity(): MediaMetadataEntity =
    MediaMetadataEntity(
        id = id,
        type = type,
        dateAdded = dateAdded,
        description = description,
        isTrashed = isTrashed,
        isDuplicate = isDuplicate

    )

fun MediaItem.toItem(): MediaItem = MediaItem(
    id=id,
    type=type,
    dateAdded=dateAdded,
    description=description,
    isTrashed = isTrashed,
    isDuplicate = isDuplicate,
    isHidden = isHidden
)

fun HideableMediaEntity.toDomain(): MediaItem = MediaItem(
    id=media.id,
    type=media.type,
    dateAdded=media.dateAdded,
    description=media.description,
    isTrashed = media.isTrashed,
    isDuplicate =media.isDuplicate,
    isHidden = isHidden
)
