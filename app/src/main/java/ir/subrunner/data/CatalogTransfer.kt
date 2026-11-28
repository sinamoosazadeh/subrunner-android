package ir.subrunner.data

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import ir.subrunner.database.AppDatabase
import ir.subrunner.database.NodeEntity
import ir.subrunner.database.NodeStateEntity
import ir.subrunner.domain.ParseOutcome
import ir.subrunner.parser.NodeUriParser
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Catalog backup and restore.
 *
 * The exported document contains working credentials (it is a backup of the user's own catalog).
 * It is written to app-private storage and only shared through the FileProvider when the owner asks.
 */
object CatalogTransfer {

    @Serializable
    data class ExportNode(
        val uri: String,
        val displayName: String,
        val protocol: String,
        val status: String = "NEW",
        val bestLatencyMs: Long? = null,
        val kbps: Int? = null,
        val lastPassAt: Long? = null,
        val pinned: Boolean = false,
    )

    @Serializable
    data class ExportFile(
        val format: Int = 1,
        val app: String = "SubRunner",
        val version: String = "",
        val exportedAt: Long = 0,
        val nodes: List<ExportNode> = emptyList(),
    )

    data class ImportResult(val imported: Int, val rejected: Int, val duplicates: Int)

    private val json = Json { prettyPrint = true; encodeDefaults = true; ignoreUnknownKeys = true }

    suspend fun export(
        context: Context,
        nodes: List<NodeEntity>,
        states: Map<Long, NodeStateEntity>,
        versionName: String,
    ): File {
        val document = ExportFile(
            version = versionName,
            exportedAt = System.currentTimeMillis(),
            nodes = nodes.map { entity ->
                val state = states[entity.id]
                ExportNode(
                    uri = entity.rawUri,
                    displayName = entity.displayName,
                    protocol = entity.protocol,
                    status = state?.status ?: "NEW",
                    bestLatencyMs = state?.bestLatencyMs,
                    kbps = state?.bestThroughputKbps,
                    lastPassAt = state?.lastPassAt,
                    pinned = entity.pinned,
                )
            },
        )
        val dir = File(context.filesDir, "export").apply { mkdirs() }
        val file = File(dir, "subrunner-catalog-${System.currentTimeMillis()}.json")
        file.writeText(json.encodeToString(ExportFile.serializer(), document))
        return file
    }

    suspend fun import(context: Context, uri: Uri, database: AppDatabase, maxBytes: Int = 25 * 1024 * 1024): ImportResult {
        val text = context.contentResolver.openInputStream(uri)?.use { stream ->
            stream.readNBytes(maxBytes + 1)
        } ?: return ImportResult(0, 0, 0)
        if (text.size > maxBytes) return ImportResult(0, 0, 0)
        val document = runCatching {
            json.decodeFromString(ExportFile.serializer(), text.toString(Charsets.UTF_8))
        }.getOrNull() ?: return ImportResult(0, 0, 0)

        var imported = 0
        var rejected = 0
        var duplicates = 0
        val now = System.currentTimeMillis()
        database.withTransactionCompat {
            for (entry in document.nodes) {
                when (val outcome = NodeUriParser.parse(entry.uri, optInSocksHttp = true)) {
                    is ParseOutcome.Accepted -> {
                        val node = outcome.node
                        val existing = database.importDao().byFingerprint(node.fingerprint)
                        if (existing != null) {
                            duplicates++
                            continue
                        }
                        val id = database.importDao().insert(
                            NodeEntity(
                                fingerprint = node.fingerprint,
                                protocol = node.protocol.name,
                                host = node.host,
                                port = node.port,
                                rawUri = node.rawUri,
                                specJson = NodeCodec.encode(node),
                                displayName = node.displayName.ifBlank { entry.displayName },
                                firstSeenAt = now,
                                lastSeenAt = now,
                                insecure = node.insecure,
                                pinned = entry.pinned,
                            ),
                        )
                        if (id > 0) {
                            database.importDao().insertState(
                                NodeStateEntity(
                                    nodeId = id,
                                    status = entry.status,
                                    bestLatencyMs = entry.bestLatencyMs,
                                    bestThroughputKbps = entry.kbps,
                                    lastPassAt = entry.lastPassAt,
                                    confirmed = entry.status == "PASSED" && entry.lastPassAt != null,
                                    ttlExpiresAt = (entry.lastPassAt ?: 0L) + 24L * 60L * 60L * 1000L,
                                ),
                            )
                            imported++
                        } else {
                            duplicates++
                        }
                    }
                    is ParseOutcome.Rejected -> rejected++
                }
            }
        }
        database.importDao().refreshSourceCounts()
        return ImportResult(imported, rejected, duplicates)
    }
}

private suspend fun AppDatabase.withTransactionCompat(block: suspend () -> Unit) {
    androidx.room.withTransaction { block() }
}
