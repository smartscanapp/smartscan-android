package com.fpf.smartscan.core.data.media

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.fpf.smartscan.core.data.MediaIdType
import com.fpf.smartscan.core.data.clusters.ClusterVote
import com.fpf.smartscan.core.media.MediaType

@Dao
interface MediaMetadataDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(items: List<MediaMetadataEntity>)

    @Update
    suspend fun update(items: List<MediaMetadataEntity>)

    @Query("""
        SELECT * 
        FROM media_metadata 
        WHERE id IN (:mediaIds) 
            AND (:mediaType IS NULL OR type = :mediaType)
            AND isTrashed = :isTrashed
            AND (:isDuplicate IS NULL OR isDuplicate = :isDuplicate)
            AND (:startDate IS NULL OR dateAdded >= :startDate)
            AND (:endDate IS NULL OR dateAdded <= :endDate)
            """
    )
    suspend fun getByIds(
        mediaIds: List<Long>,
        mediaType: MediaType?,
        isTrashed: Boolean,
        isDuplicate: Boolean?,
        startDate: Long?,
        endDate: Long?,
    ): List<MediaMetadataEntity>


    @Query("""
        SELECT * 
        FROM media_metadata 
        WHERE (:mediaType IS NULL OR type = :mediaType)
            AND isTrashed = :isTrashed
            AND (:isDuplicate IS NULL OR isDuplicate = :isDuplicate)
            AND (:startDate IS NULL OR dateAdded >= :startDate)
            AND (:endDate IS NULL OR dateAdded <= :endDate)
        LIMIT :limit OFFSET :offset

            """
    )
    suspend fun get(
        limit: Int,
        offset: Int,
        mediaType: MediaType?,
        isTrashed: Boolean,
        isDuplicate: Boolean?,
        startDate: Long?,
        endDate: Long?,
    ): List<MediaMetadataEntity>


    @Query("""
        SELECT * 
        FROM media_metadata 
        WHERE (:mediaType IS NULL OR type = :mediaType)
            AND isTrashed = :isTrashed
            AND (:isDuplicate IS NULL OR isDuplicate = :isDuplicate)
            AND (:startDate IS NULL OR dateAdded >= :startDate)
            AND (:endDate IS NULL OR dateAdded <= :endDate)
            """
    )
    suspend fun get(
        mediaType: MediaType?,
        isTrashed: Boolean,
        isDuplicate: Boolean?,
        startDate: Long?,
        endDate: Long?,
    ): List<MediaMetadataEntity>

    @Query("""
        SELECT id 
        FROM media_metadata 
        WHERE (:type IS NULL OR type = :type)
            AND( :isTrashed IS NULL OR isTrashed = :isTrashed)
            AND (:isDuplicate IS NULL OR isDuplicate = :isDuplicate)
            """
    )
    suspend fun getIds(type: MediaType?, isTrashed: Boolean?, isDuplicate: Boolean?): List<Long>

    @Query("""
        SELECT id 
        FROM media_metadata 
        WHERE (:type IS NULL OR type = :type)
            AND( :isTrashed IS NULL OR isTrashed = :isTrashed)
            AND (:isDuplicate IS NULL OR isDuplicate = :isDuplicate)
            AND ( id IN (:mediaIds))
            """
    )
    suspend fun getIds(mediaIds: List<Long>, type: MediaType?, isTrashed: Boolean?, isDuplicate: Boolean?): List<Long>


    @Query("""
        SELECT id, type
        FROM media_metadata
        WHERE isTrashed = 0
            AND NOT EXISTS (
                SELECT 1
                FROM media_cluster_crossref c
                WHERE c.mediaId = media_metadata.id
                AND c.mediaType = media_metadata.type
        )
        """
    )
    suspend fun getUnclusteredItemIds(): List<MediaIdType>


    @Query("""
    SELECT COUNT(*)
    FROM media_metadata
    WHERE id IN (:mediaIds)
        AND( isTrashed = :isTrashed)
        AND (:mediaType IS NULL OR type = :mediaType)
        AND (:isDuplicate IS NULL OR isDuplicate = :isDuplicate)
        AND (:startDate IS NULL OR dateAdded >= :startDate)
        AND (:endDate IS NULL OR dateAdded <= :endDate)
""")
    suspend fun count(
        mediaIds: List<Long>,
        mediaType: MediaType?,
        isTrashed: Boolean,
        isDuplicate: Boolean?,
        startDate: Long?,
        endDate: Long?,
    ): Int

    @Query("""
    SELECT COUNT(*)
    FROM media_metadata
    WHERE isTrashed = :isTrashed
        AND (:mediaType IS NULL OR type = :mediaType)
        AND (:isDuplicate IS NULL OR isDuplicate = :isDuplicate)
        AND (:startDate IS NULL OR dateAdded >= :startDate)
        AND (:endDate IS NULL OR dateAdded <= :endDate)
""")
    suspend fun count(
        mediaType: MediaType?,
        isTrashed: Boolean,
        isDuplicate: Boolean?,
        startDate: Long?,
        endDate: Long?,
    ): Int

    // TAG QUERIES

    @Query("""
    SELECT m.*
    FROM media_metadata m
    INNER JOIN tag_crossref c
        ON c.mediaId = m.id
        AND c.mediaType = m.type
    WHERE c.tagId = :tagId
        AND m.isTrashed = 0
        AND (:mediaType IS NULL OR m.type = :mediaType)
        AND (:startDate IS NULL OR m.dateAdded >= :startDate)
        AND (:endDate IS NULL OR m.dateAdded <= :endDate)
        AND (:isDuplicate IS NULL OR m.isDuplicate = :isDuplicate)
    ORDER BY m.dateAdded DESC, m.id DESC
    LIMIT :limit OFFSET :offset
""")
    suspend fun getByTagDesc(
        tagId: Long,
        limit: Int,
        offset: Int,
        mediaType: MediaType?,
        startDate: Long?,
        endDate: Long?,
        isDuplicate: Boolean?
    ): List<MediaMetadataEntity>

    @Query("""
    SELECT m.*
    FROM media_metadata m
    INNER JOIN tag_crossref c
        ON c.mediaId = m.id
        AND c.mediaType = m.type
    WHERE c.tagId = :tagId
        AND m.isTrashed = 0
        AND (:mediaType IS NULL OR m.type = :mediaType)
        AND (:startDate IS NULL OR m.dateAdded >= :startDate)
        AND (:endDate IS NULL OR m.dateAdded <= :endDate)
        AND (:isDuplicate IS NULL OR m.isDuplicate = :isDuplicate)
    ORDER BY m.dateAdded ASC, m.id ASC
    LIMIT :limit OFFSET :offset
""")
    suspend fun getByTagAsc(
        tagId: Long,
        limit: Int,
        offset: Int,
        mediaType: MediaType?,
        startDate: Long?,
        endDate: Long?,
        isDuplicate: Boolean?,
    ): List<MediaMetadataEntity>


    @Query("""
    SELECT m.*
    FROM media_metadata m
    INNER JOIN tag_crossref c
        ON c.mediaId = m.id
        AND c.mediaType = m.type
    WHERE c.tagId = :tagId
        AND m.isTrashed = 0
        AND (:mediaType IS NULL OR m.type = :mediaType)
        AND (:startDate IS NULL OR m.dateAdded >= :startDate)
        AND (:endDate IS NULL OR m.dateAdded <= :endDate)
        AND (:isDuplicate IS NULL OR m.isDuplicate = :isDuplicate)
    ORDER BY m.dateAdded DESC, m.id DESC
""")
    suspend fun getByTag(
        tagId: Long,
        mediaType: MediaType?,
        startDate: Long?,
        endDate: Long?,
        isDuplicate: Boolean?
    ): List<MediaMetadataEntity>

    @Query("""
    SELECT m.*
    FROM media_metadata m
    INNER JOIN tag_crossref c
        ON c.mediaId = m.id
        AND c.mediaType = m.type
    WHERE c.tagId = :tagId
        AND m.isTrashed = 0
        AND m.id IN (:mediaIds)
        AND (:mediaType IS NULL OR m.type = :mediaType)
        AND (:startDate IS NULL OR m.dateAdded >= :startDate)
        AND (:endDate IS NULL OR m.dateAdded <= :endDate)
        AND (:isDuplicate IS NULL OR m.isDuplicate = :isDuplicate)
    ORDER BY m.dateAdded DESC, m.id DESC
""")
    suspend fun getByTag(
        tagId: Long,
        mediaIds: List<Long>,
        mediaType: MediaType?,
        startDate: Long?,
        endDate: Long?,
        isDuplicate: Boolean?
    ): List<MediaMetadataEntity>


    @Query("""
    SELECT m.id
    FROM media_metadata m
    INNER JOIN tag_crossref c
        ON c.mediaId = m.id
        AND c.mediaType = m.type
    WHERE c.tagId = :tagId
        AND m.isTrashed = 0
        AND (:mediaType IS NULL OR m.type = :mediaType)
        AND (:startDate IS NULL OR m.dateAdded >= :startDate)
        AND (:endDate IS NULL OR m.dateAdded <= :endDate)
        AND (:isDuplicate IS NULL OR m.isDuplicate = :isDuplicate)
    ORDER BY m.dateAdded DESC, m.id DESC
""")
    suspend fun getIdsByTag(
        tagId: Long,
        mediaType: MediaType?,
        startDate: Long?,
        endDate: Long?,
        isDuplicate: Boolean?
    ): List<Long>



    @Query("""
    SELECT DISTINCT m.*
    FROM media_metadata m
    INNER JOIN tag_crossref c
        ON c.mediaId = m.id
        AND c.mediaType = m.type
    WHERE c.tagId IN (:tagIds)
        AND m.description IS NULL
        AND m.isTrashed = 0
        AND (:mediaType IS NULL OR m.type = :mediaType)
""")
    suspend fun getByTagsWithoutDescription(
        tagIds: List<Long>,
        mediaType: MediaType?
    ): List<MediaMetadataEntity>


    @Query("""
    SELECT COUNT(*)
    FROM media_metadata m
    INNER JOIN tag_crossref c
        ON c.mediaId = m.id
        AND c.mediaType = m.type
    WHERE c.tagId = :tagId
        AND isTrashed = :isTrashed
        AND (:mediaType IS NULL OR type = :mediaType)
        AND (:isDuplicate IS NULL OR isDuplicate = :isDuplicate)
        AND (:startDate IS NULL OR m.dateAdded >= :startDate)
        AND (:endDate IS NULL OR m.dateAdded <= :endDate)
""")
    suspend fun countByTag(
        tagId: Long,
        mediaType: MediaType?,
        isTrashed: Boolean,
        isDuplicate: Boolean?,
        startDate: Long?,
        endDate: Long?,
    ): Int

    @Query("""
    SELECT COUNT(*)
    FROM media_metadata m
    INNER JOIN tag_crossref c
        ON c.mediaId = m.id
        AND c.mediaType = m.type
    WHERE c.tagId = :tagId
        AND m.id IN (:mediaIds)
        AND isTrashed = :isTrashed
        AND (:mediaType IS NULL OR type = :mediaType)
        AND (:isDuplicate IS NULL OR isDuplicate = :isDuplicate)
        AND (:startDate IS NULL OR m.dateAdded >= :startDate)
        AND (:endDate IS NULL OR m.dateAdded <= :endDate)
""")
    suspend fun countByTag(
        tagId: Long,
        mediaIds: List<Long>,
        mediaType: MediaType?,
        isTrashed: Boolean,
        isDuplicate: Boolean?,
        startDate: Long?,
        endDate: Long?,
    ): Int

    // CLUSTER QUERIES

    @Query("""
    SELECT m.*
    FROM media_metadata m
    INNER JOIN media_cluster_crossref c
        ON c.mediaId = m.id
        AND c.mediaType = m.type
    WHERE c.clusterId = :clusterId
        AND m.isTrashed = 0
        AND (:mediaType IS NULL OR m.type = :mediaType)
        AND (:isDuplicate IS NULL OR m.isDuplicate = :isDuplicate)
    ORDER BY m.dateAdded DESC, m.id DESC
    LIMIT :limit OFFSET :offset
""")
    suspend fun getByClusterDesc(
        clusterId: Long,
        limit: Int,
        offset: Int,
        mediaType: MediaType?,
        isDuplicate: Boolean?
    ): List<MediaMetadataEntity>

    @Query("""
    SELECT m.*
    FROM media_metadata m
    INNER JOIN media_cluster_crossref c
        ON c.mediaId = m.id
        AND c.mediaType = m.type
    WHERE c.clusterId = :clusterId
        AND m.isTrashed = 0
        AND (:mediaType IS NULL OR m.type = :mediaType)
        AND (:isDuplicate IS NULL OR m.isDuplicate = :isDuplicate)
    ORDER BY m.dateAdded ASC, m.id ASC
    LIMIT :limit OFFSET :offset
""")
    suspend fun getByClusterAsc(
        clusterId: Long,
        limit: Int,
        offset: Int,
        mediaType: MediaType?,
        isDuplicate: Boolean?
    ): List<MediaMetadataEntity>

    @Query("""
    SELECT m.*
    FROM media_metadata m
    INNER JOIN media_cluster_crossref c
        ON c.mediaId = m.id
        AND c.mediaType = m.type
    WHERE c.clusterId = :clusterId
        AND m.isTrashed = 0
        AND (:mediaType IS NULL OR m.type = :mediaType)
        AND (:isDuplicate IS NULL OR m.isDuplicate = :isDuplicate)
    ORDER BY m.dateAdded DESC, m.id DESC
""")
    suspend fun getByCluster(
        clusterId: Long,
        mediaType: MediaType?,
        isDuplicate: Boolean?
    ): List<MediaMetadataEntity>


    @Query("""
    SELECT m.*
    FROM media_metadata m
    INNER JOIN media_cluster_crossref c
        ON c.mediaId = m.id
        AND c.mediaType = m.type
    WHERE c.clusterId IN (:clusterIds)
        AND m.isTrashed = 0
        AND m.description IS NULL
        AND (:mediaType IS NULL OR m.type = :mediaType)
""")
    suspend fun getByClustersWithoutDescription(
        clusterIds: List<Long>,
        mediaType: MediaType?
    ): List<MediaMetadataEntity>

    // Concept queries
    @Query("""
    SELECT m.*, c.isHidden
    FROM media_metadata m
    INNER JOIN concept_crossref c
        ON c.mediaId = m.id
        AND c.mediaType = m.type
    WHERE c.conceptId = :conceptId
        AND m.isTrashed = 0
        AND (:mediaType IS NULL OR m.type = :mediaType)
        AND (:showHidden IS NULL OR c.isHidden = :showHidden)
        AND (:minSimilarity IS NULL OR c.similarity >= :minSimilarity)
    ORDER BY m.dateAdded DESC, m.id DESC
    LIMIT :limit OFFSET :offset
""")
    suspend fun getByConceptSortedByDateDesc(
        conceptId: Long,
        limit: Int,
        offset: Int,
        mediaType: MediaType?,
        minSimilarity: Float?,
        showHidden: Boolean?
    ): List<HideableMediaEntity>

    @Query("""
    SELECT m.*, c.isHidden
    FROM media_metadata m
    INNER JOIN concept_crossref c
        ON c.mediaId = m.id
        AND c.mediaType = m.type
    WHERE c.conceptId = :conceptId
        AND m.isTrashed = 0
        AND (:mediaType IS NULL OR m.type = :mediaType)
        AND (:showHidden IS NULL OR c.isHidden = :showHidden)
        AND (:minSimilarity IS NULL OR c.similarity >= :minSimilarity)
    ORDER BY m.dateAdded ASC, m.id ASC
    LIMIT :limit OFFSET :offset
""")
    suspend fun getByConceptSortedByDateAsc(
        conceptId: Long,
        limit: Int,
        offset: Int,
        mediaType: MediaType?,
        minSimilarity: Float?,
        showHidden: Boolean?
    ): List<HideableMediaEntity>


    @Query("""
    SELECT m.*
    FROM media_metadata m
    INNER JOIN concept_crossref c
        ON c.mediaId = m.id
        AND c.mediaType = m.type
    WHERE c.conceptId = :conceptId
        AND m.isTrashed = 0
        AND (:mediaType IS NULL OR m.type = :mediaType)
        AND (:showHidden IS NULL OR c.isHidden = :showHidden)
        AND (:minSimilarity IS NULL OR c.similarity >= :minSimilarity)
    ORDER BY m.dateAdded DESC, m.id DESC
""")
    suspend fun getByConcept(
        conceptId: Long,
        mediaType: MediaType?,
        minSimilarity: Float?,
        showHidden: Boolean?
    ): List<MediaMetadataEntity>

    @Query("""
    SELECT m.*, c.isHidden
    FROM media_metadata m
    INNER JOIN concept_crossref c
        ON c.mediaId = m.id
        AND c.mediaType = m.type
    WHERE c.conceptId = :conceptId
        AND m.isTrashed = 0
        AND (:mediaType IS NULL OR m.type = :mediaType)
        AND (:minSimilarity IS NULL OR c.similarity >= :minSimilarity)
        AND (:showHidden IS NULL OR c.isHidden = :showHidden)
    ORDER BY c.similarity DESC, m.id DESC
    LIMIT :limit OFFSET :offset
""")
    suspend fun getByConceptSortedBySimilarityDesc(
        conceptId: Long,
        limit: Int,
        offset: Int,
        mediaType: MediaType?,
        minSimilarity: Float?,
        showHidden: Boolean?
    ): List<HideableMediaEntity>

    @Query("""
    SELECT m.*, c.isHidden
    FROM media_metadata m
    INNER JOIN concept_crossref c
        ON c.mediaId = m.id
        AND c.mediaType = m.type
    WHERE c.conceptId = :conceptId
        AND m.isTrashed = 0
        AND (:mediaType IS NULL OR m.type = :mediaType)
        AND (:showHidden IS NULL OR c.isHidden = :showHidden)
        AND (:minSimilarity IS NULL OR c.similarity >= :minSimilarity)
    ORDER BY c.similarity ASC, m.id ASC
    LIMIT :limit OFFSET :offset
""")
    suspend fun getByConceptSortedBySimilarityAsc(
        conceptId: Long,
        limit: Int,
        offset: Int,
        mediaType: MediaType?,
        minSimilarity: Float?,
        showHidden: Boolean?
    ): List<HideableMediaEntity>

    @Query("""
        DELETE FROM media_metadata
        WHERE id IN (:mediaIds)
          AND type = :type
    """)
    suspend fun deleteByIds(mediaIds: List<Long>, type: MediaType)

    @Query("DELETE FROM media_metadata")
    suspend fun clear()

    @Query("""
    UPDATE media_metadata
    SET isDuplicate = 1
    WHERE id IN (:mediaIds)
      AND type = :type
""")
    suspend fun markDuplicates(mediaIds: List<Long>, type: MediaType)

    @Query("""
    SELECT c.clusterId, COUNT(*) AS voteCount
    FROM tag_crossref t
    INNER JOIN media_cluster_crossref c
        ON c.mediaId = t.mediaId
        AND c.mediaType = t.mediaType
    INNER JOIN media_metadata m
        ON m.id = t.mediaId
        AND m.type = t.mediaType
    WHERE t.tagId = :tagId
        AND m.isTrashed = 0
        AND m.type = :mediaType
        AND m.isDuplicate = 0
    GROUP BY c.clusterId
    ORDER BY voteCount DESC
""")
    suspend fun getClusterVotesByTag(
        tagId: Long,
        mediaType: MediaType,
    ): List<ClusterVote>

}