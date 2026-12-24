package com.fpf.smartscan.core.data.tags

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.fpf.smartscan.core.media.MediaType
import kotlinx.coroutines.flow.Flow


@Dao
interface TagDao {
    @Query("SELECT * FROM media_tag")
    fun getAllFlow(): Flow<List<TagEntity>>

    @Query("SELECT * FROM media_tag")
    suspend fun getAll(): List<TagEntity>

    @Query("SELECT * FROM media_tag WHERE name in (:names)")
    suspend fun getByNames(names: List<String>): List<TagEntity>

    @Query("SELECT * FROM media_tag WHERE id in (:ids)")
    suspend fun getByIds(ids: List<Long>): List<TagEntity>

    @Query(
        """
    SELECT DISTINCT tag.*
    FROM media_tag AS tag
    INNER JOIN tag_crossref AS crossref
        ON tag.id = crossref.tagId
    WHERE crossref.mediaType = :mediaType
    """
    )
    suspend fun getTagsByMediaType(mediaType: MediaType): List<TagEntity>

    @Query(
        """
        SELECT tag.*
        FROM media_tag AS tag
        INNER JOIN tag_crossref AS crossref
            ON tag.id = crossref.tagId
        WHERE crossref.mediaId = :mediaId
          AND crossref.mediaType = :mediaType
        """
    )
    suspend fun getTagsForMedia(mediaId: Long, mediaType: MediaType): List<TagEntity>

    // Crossref count used as size to always use crossrefs as source of truth
    // and importantly so Flow automatically retriggers when crossrefs change
    @Query("""
    SELECT
        t.id AS tagId,
        t.name,
        COUNT(*) AS size,
        SUM(CASE WHEN m.type = 0 THEN 1 ELSE 0 END) AS imageCount,
        SUM(CASE WHEN m.type = 0 AND m.isDuplicate = 1 THEN 1 ELSE 0 END) AS duplicateImageCount,
        (
            SELECT c.mediaId
            FROM tag_crossref c
            JOIN media_metadata mm
                ON mm.id = c.mediaId
                AND mm.type = c.mediaType
            WHERE c.tagId = t.id
              AND mm.isTrashed = 0
            ORDER BY mm.dateAdded DESC, mm.id DESC
            LIMIT 1
        ) AS thumbNailId,
        (
            SELECT c.mediaType
            FROM tag_crossref c
            JOIN media_metadata mm
                ON mm.id = c.mediaId
                AND mm.type = c.mediaType
            WHERE c.tagId = t.id
              AND mm.isTrashed = 0
            ORDER BY mm.dateAdded DESC, mm.id DESC
            LIMIT 1
        ) AS thumbNailType
    FROM media_tag t
    JOIN tag_crossref ref
        ON ref.tagId = t.id
    JOIN media_metadata m
        ON m.id = ref.mediaId
        AND m.type = ref.mediaType
        AND m.isTrashed = 0
    GROUP BY t.id
    ORDER BY size DESC
""")
    fun getCollections(): Flow<List<TagCollectionData>>

    @Query("""
    SELECT
        t.id AS tagId,
        t.name,
        COUNT(*) AS size,
        SUM(CASE WHEN m.type = 0 THEN 1 ELSE 0 END) AS imageCount,
        SUM(CASE WHEN m.type = 0 AND m.isDuplicate = 1 THEN 1 ELSE 0 END) AS duplicateImageCount,
        (
            SELECT c.mediaId
            FROM tag_crossref c
            JOIN media_metadata mm
                ON mm.id = c.mediaId
                AND mm.type = c.mediaType
            WHERE c.tagId = t.id
              AND mm.isTrashed = 0
            ORDER BY mm.dateAdded DESC, mm.id DESC
            LIMIT 1
        ) AS thumbNailId,
        (
            SELECT c.mediaType
            FROM tag_crossref c
            JOIN media_metadata mm
                ON mm.id = c.mediaId
                AND mm.type = c.mediaType
            WHERE c.tagId = t.id
              AND mm.isTrashed = 0
            ORDER BY mm.dateAdded DESC, mm.id DESC
            LIMIT 1
        ) AS thumbNailType
    FROM media_tag t
    JOIN tag_crossref ref
        ON ref.tagId = t.id
    JOIN media_metadata m
        ON m.id = ref.mediaId
        AND m.type = ref.mediaType
        AND m.isTrashed = 0
    WHERE t.id IN (:tagIds)
    GROUP BY t.id
    ORDER BY size DESC
""")
    suspend fun getCollections(tagIds: List<Long>): List<TagCollectionData>

    // MUST use ignore. Using replace will cause cascading deletes of cross refs
    @Transaction
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(imageTags: List<TagEntity>): List<Long>

    @Update
    suspend fun update(imageTags: List<TagEntity>)

    @Delete
    suspend fun delete(imageTags: List<TagEntity>)

    @Query("DELETE FROM media_tag WHERE name in (:names)")
    suspend fun deleteByNames(names: List<String>)

    @Query("DELETE FROM media_tag WHERE id in (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM media_tag")
    suspend fun clear()
}