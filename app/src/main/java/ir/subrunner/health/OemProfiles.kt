package ir.subrunner.health

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * OEM battery/autostart guidance shipped as data (the `profiles` asset directory) so profiles can be
 * corrected without an app update. Nothing here executes vendor code or requests special access
 * silently: every step opens a public settings screen and is shown to the user first.
 */
@Serializable
data class OemProfile(
    val id: String,
    val vendor: String,
    val deviceClass: String,
    val titleEn: String,
    val titleFa: String,
    val stepsEn: List<String> = emptyList(),
    val stepsFa: List<String> = emptyList(),
    val components: List<String> = emptyList(),
    val sources: List<String> = emptyList(),
    val verified: Boolean = false,
) {
    fun title(language: String) = if (language == "fa") titleFa else titleEn
    fun steps(language: String) = if (language == "fa") stepsFa else stepsEn
}

@Serializable
data class OemProfileFile(
    val version: Int = 1,
    val profiles: List<OemProfile> = emptyList(),
)

class OemProfiles(private val profiles: List<OemProfile>) {

    fun all(): List<OemProfile> = profiles

    fun forDevice(manufacturer: String, model: String): OemProfile? {
        val vendor = manufacturer.lowercase()
        val device = model.lowercase()
        return profiles.firstOrNull { profile ->
            vendor.contains(profile.vendor) && (profile.id != "poco" || device.contains("23122"))
        } ?: profiles.firstOrNull { vendor.contains(it.vendor) && it.id != "poco" }
            ?: profiles.firstOrNull { it.id == "generic" }
    }

    fun byId(id: String): OemProfile? = profiles.firstOrNull { it.id == id }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun load(context: Context): OemProfiles {
            val assets = runCatching { context.assets.list("profiles").orEmpty().toList() }
                .getOrDefault(emptyList())
            val parsed = assets.filter { it.endsWith(".json") }.mapNotNull { name ->
                runCatching {
                    val text = context.assets.open("profiles/$name").bufferedReader().use { it.readText() }
                    json.decodeFromString(OemProfileFile.serializer(), text)
                }.getOrNull()
            }
            val profiles = parsed.flatMap { it.profiles }
            return OemProfiles(profiles)
        }
    }
}
