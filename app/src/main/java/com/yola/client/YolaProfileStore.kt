package com.yola.client

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets

internal data class YolaNamedProfile(
    val name: String,
    val profileJson: String
)

internal object YolaProfileNameValidator {
    fun isValid(name: String): Boolean {
        val normalized = name.trim()
        return normalized.length in 1..24 &&
            normalized.any { !it.isWhitespace() } &&
            normalized.all { it.isLetterOrDigit() || it == ' ' || it == '_' || it == '-' }
    }
}

/**
 * Stores named YOLA configuration profiles.
 *
 * The active profile is also mirrored to the legacy "profile_json" key so the
 * preview screen and older code continue to read the same active configuration.
 */
internal class YolaProfileStore(
    private val preferences: SharedPreferences
) {
    companion object {
        private const val STORE_KEY = "profiles_store_json"
        private const val LEGACY_ACTIVE_KEY = "profile_json"
        private const val MAX_PROFILES = 8
        private const val MAX_PROFILE_BYTES = 64 * 1024
        private const val EMPTY_PROFILE = """{"schema_version":1,"modules":[]}"""
    }

    private val profiles = mutableListOf<YolaNamedProfile>()
    private var activeName: String = "Default"

    init {
        val savedStore = preferences.getString(STORE_KEY, null)
        if (savedStore.isNullOrBlank() || !restore(savedStore)) {
            val legacyProfile = preferences.getString(LEGACY_ACTIVE_KEY, null)
                ?.takeIf { it.isNotBlank() && isStructurallyValid(it) }
                ?: EMPTY_PROFILE
            profiles.clear()
            profiles += YolaNamedProfile("Default", legacyProfile)
            activeName = "Default"
            persist()
        } else {
            syncLegacyActiveProfile()
        }
    }

    fun profileNames(): List<String> = profiles.map { it.name }

    fun activeProfileName(): String = activeName

    fun activeProfileJson(): String =
        profiles.firstOrNull { it.name == activeName }?.profileJson ?: EMPTY_PROFILE

    fun exportActiveProfile(): String = activeProfileJson()

    fun selectProfile(name: String): Boolean {
        if (profiles.none { it.name == name }) return false
        activeName = name
        persist()
        return true
    }

    fun createProfile(name: String): String? {
        val normalized = name.trim()
        if (!YolaProfileNameValidator.isValid(normalized)) return "invalid_profile_name"
        if (profiles.any { it.name.equals(normalized, ignoreCase = true) }) return "profile_name_exists"
        if (profiles.size >= MAX_PROFILES) return "profile_limit_reached"

        profiles += YolaNamedProfile(normalized, activeProfileJson())
        activeName = normalized
        persist()
        return null
    }

    fun importProfile(name: String, profileJson: String): String? {
        val normalized = name.trim()
        if (!YolaProfileNameValidator.isValid(normalized)) return "invalid_profile_name"
        if (profiles.any { it.name.equals(normalized, ignoreCase = true) }) return "profile_name_exists"
        if (profiles.size >= MAX_PROFILES) return "profile_limit_reached"
        if (profileJson.toByteArray(StandardCharsets.UTF_8).size > MAX_PROFILE_BYTES) {
            return "profile_too_large"
        }
        if (!YolaNativeBridge.isAvailable) return "native_core_unavailable"

        val validation = YolaNativeBridge.validateProfile(profileJson)
        if (validation != "ok") return validation

        profiles += YolaNamedProfile(normalized, profileJson)
        activeName = normalized
        persist()
        return null
    }

    fun deleteActiveProfile(): Boolean {
        if (profiles.size <= 1) return false
        profiles.removeAll { it.name == activeName }
        activeName = profiles.first().name
        persist()
        return true
    }

    fun updateActiveProfile(profileJson: String): String? {
        if (!YolaNativeBridge.isAvailable) return "native_core_unavailable"
        val validation = YolaNativeBridge.validateProfile(profileJson)
        if (validation != "ok") return validation

        val index = profiles.indexOfFirst { it.name == activeName }
        if (index < 0) return "active_profile_missing"
        profiles[index] = profiles[index].copy(profileJson = profileJson)
        persist()
        return null
    }

    private fun restore(encoded: String): Boolean {
        return try {
            val root = JSONObject(encoded)
            if (root.optInt("schema_version", -1) != 1) return false
            val entries = root.optJSONArray("profiles") ?: return false
            if (entries.length() !in 1..MAX_PROFILES) return false

            val restored = mutableListOf<YolaNamedProfile>()
            val seenNames = mutableSetOf<String>()
            for (index in 0 until entries.length()) {
                val entry = entries.optJSONObject(index) ?: return false
                val name = entry.optString("name", "").trim()
                val profileJson = entry.optString("profile_json", "")
                if (!YolaProfileNameValidator.isValid(name)) return false
                if (!seenNames.add(name.lowercase())) return false
                if (!isStructurallyValid(profileJson)) return false
                if (YolaNativeBridge.isAvailable && YolaNativeBridge.validateProfile(profileJson) != "ok") {
                    return false
                }
                restored += YolaNamedProfile(name, profileJson)
            }

            profiles.clear()
            profiles.addAll(restored)
            val requestedActive = root.optString("active_profile", "")
            activeName = restored.firstOrNull { it.name == requestedActive }?.name ?: restored.first().name
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun isStructurallyValid(profileJson: String): Boolean = try {
        if (profileJson.toByteArray(StandardCharsets.UTF_8).size > MAX_PROFILE_BYTES) {
            false
        } else {
            val root = JSONObject(profileJson)
            root.optInt("schema_version", -1) == 1 && root.optJSONArray("modules") != null
        }
    } catch (_: Exception) {
        false
    }

    private fun persist() {
        val root = JSONObject().apply {
            put("schema_version", 1)
            put("active_profile", activeName)
            put("profiles", JSONArray().apply {
                profiles.forEach { profile ->
                    put(JSONObject().apply {
                        put("name", profile.name)
                        put("profile_json", profile.profileJson)
                    })
                }
            })
        }
        preferences.edit()
            .putString(STORE_KEY, root.toString())
            .putString(LEGACY_ACTIVE_KEY, activeProfileJson())
            .apply()
    }

    private fun syncLegacyActiveProfile() {
        preferences.edit().putString(LEGACY_ACTIVE_KEY, activeProfileJson()).apply()
    }
}
