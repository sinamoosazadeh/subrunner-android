package ir.subrunner.data

import android.content.Context
import ir.subrunner.database.SourceEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class CatalogEntry(
    val id: String,
    val name: String,
    val url: String,
    val kind: String,
    val tier: String,
    val region: String,
    val family: String = "",
    val default: Boolean = false,
)

@Serializable
data class CatalogFile(
    val version: Int = 1,
    val snapshotDate: String = "",
    val note: String = "",
    val sources: List<CatalogEntry> = emptyList(),
    val mirrors: Map<String, List<String>> = emptyMap(),
)

/**
 * Bundled Source catalog. Contains metadata and URLs only — never node credentials.
 * Regional sources are seeded disabled until the user selects that region (Section 5.3).
 */
object Catalog {

    private val json = Json { ignoreUnknownKeys = true }

    fun load(context: Context): CatalogFile = try {
        val text = context.assets.open("catalog/sources.json").bufferedReader().use { it.readText() }
        json.decodeFromString(CatalogFile.serializer(), text)
    } catch (e: Exception) {
        CatalogFile()
    }

    fun toEntities(catalog: CatalogFile, region: String, now: Long): List<SourceEntity> =
        catalog.sources.map { entry ->
            val isGlobal = entry.region == "GLOBAL"
            val enabled = when {
                !isGlobal -> entry.region == region
                else -> entry.default
            }
            SourceEntity(
                url = entry.url,
                canonicalUrl = ir.subrunner.network.UrlPolicy.canonicalize(entry.url) ?: entry.url,
                mirrorUrl = catalog.mirrors[entry.id]?.firstOrNull(),
                kind = entry.kind,
                tier = entry.tier,
                region = entry.region,
                family = entry.family,
                enabled = enabled,
                userAdded = false,
                displayName = entry.name,
                lastStatus = "NEW",
            )
        }
}
