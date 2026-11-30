package com.fpf.smartscan.core.data.clusters

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.fpf.smartscan.core.media.MediaType
import kotlinx.coroutines.flow.Flow


// Crossref count used as prototypeSize to always use crossrefs as source of truth
// and so Flow automatically retriggers when crossrefs change
@Dao
interface ClusterMetadataDao {

    @Query(
        """
        SELECT meta.*
        FROM cluster_metadata AS meta
        INNER JOIN media_cluster_crossref AS crossref
            ON meta.clusterId = crossref.clusterId
        WHERE crossref.mediaId = :mediaId
          AND crossref.mediaType = :mediaType
        """
    )
    suspend fun getClustersForMedia(mediaId: Long, mediaType: MediaType): List<ClusterMetadataEntity>
    @Query(
        """
    SELECT DISTINCT meta.*
    FROM cluster_metadata AS meta
    INNER JOIN media_cluster_crossref AS crossref
        ON meta.clusterId = crossref.clusterId
    WHERE crossref.mediaId IN (:mediaIds)
      AND crossref.mediaType = :mediaType
    """
    )
    suspend fun getClustersForMedia(mediaIds: List<Long>, mediaType: MediaType): List<ClusterMetadataEntity>


    @Query("""
    SELECT
        c.clusterId,
        c.label,
        COUNT(*) AS prototypeSize,
        SUM(CASE WHEN m.type = 0 THEN 1 ELSE 0 END) AS imageCount,
        SUM(CASE WHEN m.type = 0 AND m.isDuplicate = 1 THEN 1 ELSE 0 END) AS duplicateImageCount,
        (
            SELECT r.mediaId
            FROM media_cluster_crossref r
            JOIN media_metadata mm
                ON mm.id = r.mediaId
                AND mm.type = r.mediaType
            WHERE r.clusterId = c.clusterId
              AND mm.isTrashed = 0
            ORDER BY mm.dateAdded DESC, mm.id DESC
            LIMIT 1
        ) AS thumbNailId,
        (
            SELECT r.mediaType
            FROM media_cluster_crossref r
            JOIN media_metadata mm
                ON mm.id = r.mediaId
                AND mm.type = r.mediaType
            WHERE r.clusterId = c.clusterId
              AND mm.isTrashed = 0
            ORDER BY mm.dateAdded DESC, mm.id DESC
            LIMIT 1
        ) AS thumbNailType
    FROM cluster_metadata c
    JOIN media_cluster_crossref ref
        ON ref.clusterId = c.clusterId
    JOIN media_metadata m
        ON m.id = ref.mediaId
        AND m.type = ref.mediaType
        AND m.isTrashed = 0
    GROUP BY c.clusterId
    ORDER BY prototypeSize DESC
""")
    fun getCollections(): Flow<List<AutoCollectionData>>

    @Query("""
    SELECT
        c.clusterId,
        c.label,
        COUNT(*) AS prototypeSize,
        SUM(CASE WHEN m.type = 0 THEN 1 ELSE 0 END) AS imageCount,
        SUM(CASE WHEN m.type = 0 AND m.isDuplicate = 1 THEN 1 ELSE 0 END) AS duplicateImageCount,
        (
            SELECT r.mediaId
            FROM media_cluster_crossref r
            JOIN media_metadata mm
                ON mm.id = r.mediaId
                AND mm.type = r.mediaType
            WHERE r.clusterId = c.clusterId
              AND mm.isTrashed = 0
            ORDER BY mm.dateAdded DESC, mm.id DESC
            LIMIT 1
        ) AS thumbNailId,
        (
            SELECT r.mediaType
            FROM media_cluster_crossref r
            JOIN media_metadata mm
                ON mm.id = r.mediaId
                AND mm.type = r.mediaType
            WHERE r.clusterId = c.clusterId
              AND mm.isTrashed = 0
            ORDER BY mm.dateAdded DESC, mm.id DESC
            LIMIT 1
        ) AS thumbNailType
    FROM cluster_metadata c
    JOIN media_cluster_crossref ref
        ON ref.clusterId = c.clusterId
    JOIN media_metadata m
        ON m.id = ref.mediaId
        AND m.type = ref.mediaType
        AND m.isTrashed = 0
    WHERE c.clusterId IN (:clusterIds)
    GROUP BY c.clusterId
    ORDER BY prototypeSize DESC
""")
    fun getCollections(clusterIds: List<Long>): List<AutoCollectionData>

    @Query("""
    SELECT metadata.*, COUNT(crossRef.mediaId) AS prototypeSize
    FROM cluster_metadata metadata
    JOIN media_cluster_crossref crossRef ON metadata.clusterId = crossRef.clusterId
    GROUP BY metadata.clusterId
""")
    suspend fun get(): List<ClusterMetadataEntity>

    @Query("""
    SELECT metadata.*, COUNT(crossRef.mediaId) AS prototypeSize
    FROM cluster_metadata metadata
    JOIN media_cluster_crossref crossRef ON metadata.clusterId = crossRef.clusterId
    WHERE metadata.clusterId IN (:ids)
    GROUP BY metadata.clusterId
""")
    suspend fun get(ids: List<Long>): List<ClusterMetadataEntity>

    @Query("SELECT clusterId FROM cluster_metadata metadata")
    suspend fun getIds(): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(clusters: List<ClusterMetadataEntity>): List<Long>

    @Update
    suspend fun update(clusters: List<ClusterMetadataEntity>)

    @Transaction
    @Query("DELETE FROM cluster_metadata WHERE clusterId IN (:ids)")
    suspend fun delete(ids: List<Long>)

    @Query("SELECT COUNT(*) FROM cluster_metadata WHERE prototypeSize >= :minSize")
    suspend fun count(minSize: Int = 1): Int

    @Query("DELETE FROM cluster_metadata")
    suspend fun clear()

}

