package ir.subrunner.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class PassedRow(
    val id: Long,
    val fingerprint: String,
    val protocol: String,
    val host: String,
    val port: Int,
    val displayName: String,
    val insecure: Boolean,
    val pinned: Boolean,
    val bestLatencyMs: Long?,
    val bestThroughputKbps: Int?,
    val confirmed: Boolean,
    val networkClass: String?,
    val lastPassAt: Long?,
    val ttlExpiresAt: Long,
    val status: String,
    val specJson: String,
)

data class StatusCount(
    val status: String,
    val total: Long,
)

data class ReasonCount(
    val reason: String,
    val total: Long,
)

@Dao
interface SourceDao {
    @Query("SELECT * FROM source ORDER BY tier ASC, score DESC, displayName ASC")
    fun observeAll(): Flow<List<SourceEntity>>

    @Query("SELECT * FROM source WHERE enabled = 1")
    suspend fun enabled(): List<SourceEntity>

    @Query("SELECT * FROM source ORDER BY id ASC")
    suspend fun all(): List<SourceEntity>

    @Query("SELECT * FROM source WHERE id = :id")
    suspend fun byId(id: Long): SourceEntity?

    @Query("SELECT * FROM source WHERE canonicalUrl = :canonicalUrl LIMIT 1")
    suspend fun byCanonicalUrl(canonicalUrl: String): SourceEntity?

    @Query("SELECT COUNT(*) FROM source")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(source: SourceEntity): Long

    @Update
    suspend fun update(source: SourceEntity)

    @Query("UPDATE source SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("DELETE FROM source WHERE id = :id AND userAdded = 1")
    suspend fun deleteUserSource(id: Long)

    @Query(
        "UPDATE source SET lastFetchAt = :at, lastStatus = :status, etag = :etag, lastModified = :lastModified, " +
            "consecutiveFailures = :failures WHERE id = :id",
    )
    suspend fun recordFetch(id: Long, at: Long, status: String, etag: String?, lastModified: String?, failures: Int)

    @Query("UPDATE source SET contentHash = :hash, lastChangeAt = :at WHERE id = :id")
    suspend fun recordChange(id: Long, hash: String, at: Long)

    @Query("UPDATE source SET score = :score, quarantined = :quarantined, quarantineReason = :reason WHERE id = :id")
    suspend fun recordScore(id: Long, score: Double, quarantined: Boolean, reason: String?)

    @Query("UPDATE source SET passedTotal = :passed, importedTotal = :imported, importedSupported = :supported WHERE id = :id")
    suspend fun recordYield(id: Long, passed: Long, imported: Long, supported: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(sources: List<SourceEntity>)

    @Query("SELECT COUNT(*) FROM source WHERE enabled = 1")
    suspend fun enabledCount(): Int

    @Query("UPDATE source SET enabled = 0 WHERE region != 'GLOBAL' AND userAdded = 0")
    suspend fun disableRegional()

    @Query("UPDATE source SET enabled = 1 WHERE region = :region AND userAdded = 0")
    suspend fun enableRegion(region: String)

    @Query("UPDATE source SET enabled = 1 WHERE region = 'GLOBAL' AND userAdded = 0 AND tier IN ('S','META')")
    suspend fun enableGlobalDefaults()
}

@Dao
interface NodeDao {
    @Query("SELECT * FROM node WHERE fingerprint = :fingerprint LIMIT 1")
    suspend fun byFingerprint(fingerprint: String): NodeEntity?

    @Query("SELECT * FROM node WHERE id = :id")
    suspend fun byId(id: Long): NodeEntity?

    @Query("SELECT * FROM node WHERE id IN (:ids)")
    suspend fun byIds(ids: List<Long>): List<NodeEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(node: NodeEntity): Long

    @Query("UPDATE node SET lastSeenAt = :seenAt, displayName = :displayName WHERE id = :id")
    suspend fun touch(id: Long, seenAt: Long, displayName: String)

    @Query("UPDATE node SET pinned = :pinned WHERE id = :id")
    suspend fun setPinned(id: Long, pinned: Boolean)

    @Query("DELETE FROM node WHERE id = :id AND pinned = 0")
    suspend fun deleteUnpinned(id: Long)

    @Query("SELECT COUNT(*) FROM node")
    suspend fun count(): Long

    @Query("SELECT COUNT(*) FROM node WHERE insecure = 1")
    suspend fun insecureCount(): Long

    @Query("SELECT * FROM node WHERE lastSeenAt < :threshold AND pinned = 0 LIMIT :limit")
    suspend fun stale(threshold: Long, limit: Int): List<NodeEntity>

    @Query("DELETE FROM node WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun linkSource(link: NodeSourceEntity)

    @Query("SELECT COUNT(*) FROM node_source WHERE sourceId = :sourceId AND nodeId = :nodeId")
    suspend fun linkExists(sourceId: Long, nodeId: Long): Int

    @Query("UPDATE node_source SET lastSeenAt = :at WHERE nodeId = :nodeId AND sourceId = :sourceId")
    suspend fun touchLink(nodeId: Long, sourceId: Long, at: Long)

    @Query("SELECT COUNT(DISTINCT sourceId) FROM node_source WHERE nodeId = :nodeId")
    suspend fun sourceCount(nodeId: Long): Int

    @Query("UPDATE node SET sourceCount = :count WHERE id = :nodeId")
    suspend fun updateSourceCount(nodeId: Long, count: Int)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertState(state: NodeStateEntity)

    @Update
    suspend fun updateState(state: NodeStateEntity)

    @Query("SELECT * FROM node_state WHERE nodeId = :nodeId")
    suspend fun state(nodeId: Long): NodeStateEntity?

    @Query("SELECT * FROM node_state WHERE nodeId IN (:ids)")
    suspend fun statesByIds(ids: List<Long>): List<NodeStateEntity>

    @Query("UPDATE node_state SET status = :status WHERE status = 'PASSED' AND ttlExpiresAt < :now")
    suspend fun expirePassed(now: Long, status: String): Int

    @Query("SELECT COUNT(*) FROM node_state WHERE status = 'PASSED'")
    fun observePassedCount(): Flow<Long>

    @Query("SELECT status, COUNT(*) AS total FROM node_state GROUP BY status")
    fun observeStatusCounts(): Flow<List<StatusCount>>

    @Insert
    suspend fun insertTestResult(result: TestResultEntity): Long

    @Query("SELECT failCode AS reason, COUNT(*) AS total FROM test_result WHERE ok = 0 AND failCode IS NOT NULL GROUP BY failCode ORDER BY total DESC LIMIT 40")
    fun observeFailures(): Flow<List<ReasonCount>>

    @Query("SELECT * FROM test_result ORDER BY at DESC LIMIT :limit")
    fun observeRecentResults(limit: Int): Flow<List<TestResultEntity>>

    // --- Passed list (keyset pagination, no OFFSET scans) ---
    @Query(
        """
        SELECT n.id AS id, n.fingerprint AS fingerprint, n.protocol AS protocol, n.host AS host, n.port AS port,
               n.displayName AS displayName, n.insecure AS insecure, n.pinned AS pinned,
               s.bestLatencyMs AS bestLatencyMs, s.bestThroughputKbps AS bestThroughputKbps,
               s.confirmed AS confirmed, s.networkClass AS networkClass, s.lastPassAt AS lastPassAt,
               s.ttlExpiresAt AS ttlExpiresAt, s.status AS status, n.specJson AS specJson
        FROM node n JOIN node_state s ON s.nodeId = n.id
        WHERE s.status = 'PASSED'
          AND (:includeInsecure = 1 OR n.insecure = 0)
          AND (:protocol = '' OR n.protocol = :protocol)
          AND (:search = '' OR n.displayName LIKE '%' || :search || '%' OR n.host LIKE '%' || :search || '%')
          AND (:networkClass = '' OR s.networkClass = :networkClass)
          AND (:confirmedOnly = 0 OR s.confirmed = 1)
          AND (s.bestLatencyMs IS NOT NULL)
          AND (s.bestLatencyMs > :afterLatency OR (s.bestLatencyMs = :afterLatency AND n.id > :afterId))
        ORDER BY s.bestLatencyMs ASC, n.id ASC
        LIMIT :limit
        """,
    )
    suspend fun passedPage(
        includeInsecure: Int,
        protocol: String,
        search: String,
        networkClass: String,
        confirmedOnly: Int,
        afterLatency: Long,
        afterId: Long,
        limit: Int,
    ): List<PassedRow>

    @Query("SELECT COUNT(*) FROM node_state s JOIN node n ON n.id = s.nodeId WHERE s.status = 'PASSED'")
    fun observePassedTotal(): Flow<Long>

    @Query("SELECT * FROM node_state ORDER BY bestLatencyMs ASC LIMIT :limit")
    suspend fun bestStates(limit: Int): List<NodeStateEntity>

    @Query("SELECT * FROM node")
    suspend fun allNodes(): List<NodeEntity>

    // --- Repository queries -------------------------------------------------

    @Query(
        "SELECT n.* FROM node n LEFT JOIN node_state s ON s.nodeId = n.id " +
            "WHERE s.nodeId IS NULL OR s.status = 'NEW' ORDER BY n.lastSeenAt DESC, n.id ASC LIMIT :limit",
    )
    suspend fun untested(limit: Int): List<NodeEntity>

    @Query(
        "SELECT n.* FROM node n JOIN node_state s ON s.nodeId = n.id " +
            "WHERE s.status = 'PASSED' AND s.ttlExpiresAt > :now AND (:includeInsecure = 1 OR n.insecure = 0) " +
            "ORDER BY s.bestLatencyMs ASC, s.bestThroughputKbps DESC LIMIT :limit",
    )
    suspend fun bestPassed(now: Long, includeInsecure: Int, limit: Int): List<NodeEntity>

    @Query(
        "SELECT n.* FROM node n JOIN node_state s ON s.nodeId = n.id " +
            "WHERE s.status = :status ORDER BY s.bestLatencyMs ASC LIMIT :limit",
    )
    suspend fun byState(status: String, limit: Int): List<NodeEntity>

    @Query(
        "SELECT n.* FROM node n WHERE n.displayName LIKE :query OR n.host LIKE :query " +
            "ORDER BY n.id DESC LIMIT :limit",
    )
    suspend fun search(query: String, limit: Int): List<NodeEntity>

    @Query("SELECT s.status AS status, COUNT(*) AS total FROM node_state s GROUP BY s.status")
    suspend fun statusCounts(): List<StatusCount>

    @Query("UPDATE node_state SET status = :status WHERE nodeId = :nodeId")
    suspend fun setStatus(nodeId: Long, status: String)

    @Query("SELECT COUNT(*) FROM node WHERE sourceCount > 1")
    fun observeMultiSourceCount(): Flow<Long>

    @Query("DELETE FROM test_result WHERE nodeId = :nodeId AND id NOT IN (SELECT id FROM test_result WHERE nodeId = :nodeId ORDER BY at DESC LIMIT :keep)")
    suspend fun trimResults(nodeId: Long, keep: Int)

    @Query("SELECT * FROM test_result WHERE runId = :runId ORDER BY at DESC LIMIT 500")
    suspend fun resultsByRun(runId: Long): List<TestResultEntity>

    @Query("SELECT COUNT(*) FROM node_state WHERE status = 'PASSED' AND confirmed = 1")
    fun observeConfirmedCount(): Flow<Long>
}

@Dao
interface RunDao {
    @Insert
    suspend fun insert(run: RunEntity): Long

    @Update
    suspend fun update(run: RunEntity)

    @Query("SELECT * FROM run WHERE id = :id")
    suspend fun byId(id: Long): RunEntity?

    @Query("SELECT * FROM run ORDER BY startedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<RunEntity>>

    @Query("UPDATE run SET state = :state, endedAt = :endedAt, counters = :counters WHERE id = :id")
    suspend fun finish(id: Long, state: String, endedAt: Long, counters: String)

    @Query("SELECT * FROM run WHERE state = 'RUNNING' ORDER BY startedAt DESC")
    suspend fun running(): List<RunEntity>

    @Query("UPDATE run SET state = 'ABANDONED', endedAt = :now WHERE state = 'RUNNING'")
    suspend fun abandonRunning(now: Long): Int
}

@Dao
interface LogDao {
    @Insert
    suspend fun insert(entry: LogEntity)

    @Query("SELECT * FROM log_entry ORDER BY at DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<LogEntity>>

    @Query("SELECT * FROM log_entry WHERE message LIKE '%' || :query || '%' OR tag LIKE '%' || :query || '%' ORDER BY at DESC LIMIT :limit")
    suspend fun search(query: String, limit: Int): List<LogEntity>

    @Query("DELETE FROM log_entry WHERE id NOT IN (SELECT id FROM log_entry ORDER BY at DESC LIMIT :keep)")
    suspend fun trim(keep: Int)

    @Query("DELETE FROM log_entry")
    suspend fun clear()
}

@Dao
interface ImportDao {
    @Transaction
    suspend fun upsertNode(
        node: NodeEntity,
        sourceId: Long?,
        now: Long,
        newNodeState: NodeStateEntity,
    ): Pair<Long, Boolean> {
        val existing = byFingerprint(node.fingerprint)
        val nodeId: Long
        val isNew: Boolean
        if (existing == null) {
            nodeId = insert(node)
            if (nodeId <= 0L) {
                // Concurrent insert won the race; fall back to the existing row.
                val raced = byFingerprint(node.fingerprint) ?: return -1L to false
                touch(raced.id, now, node.displayName)
                nodeId = raced.id
                isNew = false
            } else {
                insertState(newNodeState.copy(nodeId = nodeId))
                isNew = true
            }
        } else {
            touch(existing.id, now, node.displayName)
            nodeId = existing.id
            isNew = false
        }
        if (sourceId != null) {
            if (linkExists(sourceId, nodeId) == 0) {
                linkSource(NodeSourceEntity(nodeId = nodeId, sourceId = sourceId, lastSeenAt = now))
            } else {
                touchLink(nodeId, sourceId, now)
            }
        }
        return nodeId to isNew
    }

    /** Keeps `node.sourceCount` truthful after a batch (provenance badges and dedupe stats). */
    @Transaction
    suspend fun refreshSourceCounts() {
        syncSourceCounts()
    }

    @Query("UPDATE node SET sourceCount = (SELECT COUNT(*) FROM node_source WHERE node_source.nodeId = node.id) WHERE sourceCount != (SELECT COUNT(*) FROM node_source WHERE node_source.nodeId = node.id)")
    suspend fun syncSourceCounts(): Int

    @Query("SELECT * FROM node WHERE fingerprint = :fingerprint LIMIT 1")
    suspend fun byFingerprint(fingerprint: String): NodeEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(node: NodeEntity): Long

    @Query("UPDATE node SET lastSeenAt = :seenAt, displayName = :displayName WHERE id = :id")
    suspend fun touch(id: Long, seenAt: Long, displayName: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertState(state: NodeStateEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun linkSource(link: NodeSourceEntity)

    @Query("SELECT COUNT(*) FROM node_source WHERE sourceId = :sourceId AND nodeId = :nodeId")
    suspend fun linkExists(sourceId: Long, nodeId: Long): Int

    @Query("UPDATE node_source SET lastSeenAt = :at WHERE nodeId = :nodeId AND sourceId = :sourceId")
    suspend fun touchLink(nodeId: Long, sourceId: Long, at: Long)
}
