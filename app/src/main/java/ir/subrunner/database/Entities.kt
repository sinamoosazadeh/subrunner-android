package ir.subrunner.database

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "source",
    indices = [Index(value = ["canonicalUrl"], unique = true), Index(value = ["region"])],
)
data class SourceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val canonicalUrl: String,
    val mirrorUrl: String? = null,
    val kind: String,
    val tier: String,
    val region: String,
    val family: String,
    val supersededBy: String? = null,
    val enabled: Boolean,
    val userAdded: Boolean,
    val displayName: String,
    val etag: String? = null,
    val lastModified: String? = null,
    val lastFetchAt: Long? = null,
    val lastChangeAt: Long? = null,
    val lastStatus: String = "",
    val score: Double = 0.0,
    val consecutiveFailures: Int = 0,
    val quarantined: Boolean = false,
    val quarantineReason: String? = null,
    val contentHash: String? = null,
    val needsConsent: Boolean = false,
    val consentGranted: Boolean = false,
    val importedTotal: Long = 0,
    val importedSupported: Long = 0,
    val passedTotal: Long = 0,
)

@Entity(
    tableName = "node",
    indices = [Index(value = ["fingerprint"], unique = true), Index(value = ["protocol"]), Index(value = ["lastSeenAt"])],
)
data class NodeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fingerprint: String,
    val protocol: String,
    val host: String,
    val port: Int,
    val rawUri: String,
    val specJson: String,
    val displayName: String,
    val firstSeenAt: Long,
    val lastSeenAt: Long,
    val insecure: Boolean = false,
    val pinned: Boolean = false,
    val sourceCount: Int = 1,
)

@Entity(
    tableName = "node_source",
    primaryKeys = ["nodeId", "sourceId"],
    indices = [Index(value = ["sourceId"])],
)
data class NodeSourceEntity(
    val nodeId: Long,
    val sourceId: Long,
    val lastSeenAt: Long,
)

@Entity(tableName = "node_state", indices = [Index(value = ["status", "bestLatencyMs"]), Index(value = ["nextEligibleAt"])])
data class NodeStateEntity(
    @PrimaryKey val nodeId: Long,
    val status: String,
    val passStreak: Int = 0,
    val failStreak: Int = 0,
    val lastPassAt: Long? = null,
    val lastTestAt: Long? = null,
    val nextEligibleAt: Long = 0,
    val bestLatencyMs: Long? = null,
    val bestThroughputKbps: Int? = null,
    val confirmed: Boolean = false,
    val networkClass: String? = null,
    val lastFailCode: String? = null,
    val ttlExpiresAt: Long = 0,
)

@Entity(
    tableName = "test_result",
    indices = [Index(value = ["nodeId"]), Index(value = ["runId"]), Index(value = ["at"])],
)
data class TestResultEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val nodeId: Long,
    val runId: Long?,
    val at: Long,
    val networkClass: String,
    val stage: Int,
    val ok: Boolean,
    val failCode: String? = null,
    val tcpMs: Long? = null,
    val handshakeMs: Long? = null,
    val ttfbMs: Long? = null,
    val kbps: Int? = null,
    val engineVersion: String,
    val endpoint: String? = null,
)

@Entity(tableName = "run", indices = [Index(value = ["startedAt"])])
data class RunEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String,
    val startedAt: Long,
    val endedAt: Long? = null,
    val params: String = "",
    val counters: String = "",
    val state: String = "RUNNING",
)

/** Read model for the Passed screen and the dashboard. */
@Entity(
    tableName = "log_entry",
    indices = [Index(value = ["at"])],
)
data class LogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val at: Long,
    val level: String,
    val tag: String,
    val message: String,
)

data class NodeWithState(
    @Embedded val node: NodeEntity,
    @Embedded(prefix = "state_") val state: NodeStateEntity?,
)
