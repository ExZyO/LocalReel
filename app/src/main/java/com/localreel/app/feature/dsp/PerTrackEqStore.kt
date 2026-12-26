package com.localreel.app.feature.dsp

import android.content.Context
import com.localreel.app.core.model.DspSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject

/**
 * Lightweight per-track EQ preset binding store (kept separate from AppPrefs).
 * When a track has an assigned preset, it overrides the active route's EQ automatically
 * and reverts to the per-device profile as soon as playback moves to another track.
 */
class PerTrackEqStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _assignments = MutableStateFlow(loadMap())
    val assignments: StateFlow<Map<String, String>> = _assignments.asStateFlow()
    private var cachedUserPresetsRef: List<EqPreset>? = null
    private var cachedAllPresets: List<EqPreset> = EqPresets.BUILT_IN + AutoEqDatabase.PROFILES

    fun getPresetName(path: String?): String? = path?.let { _assignments.value[it] }

    fun getAllSnapshot(): Map<String, String> = _assignments.value

    fun importAll(imported: Map<String, String>): Int {
        if (imported.isEmpty()) return 0
        var added = 0
        var updated: Map<String, String> = emptyMap()
        _assignments.update { cur ->
            val next = LinkedHashMap(cur)
            for ((k, v) in imported) {
                if (k.isNotBlank() && v.isNotBlank()) { next[k] = v; added++ }
            }
            next.also { updated = it }
        }
        if (added > 0) persistMap(updated)
        return added
    }

    fun assignPreset(path: String, presetName: String) {
        if (path.isBlank() || presetName.isBlank()) return
        var updated: Map<String, String> = emptyMap()
        _assignments.update { cur -> (cur + (path to presetName)).also { updated = it } }
        persistMap(updated)
    }

    fun clearTrack(path: String) {
        var changed = false
        var updated: Map<String, String> = emptyMap()
        _assignments.update { cur ->
            if (path !in cur) cur
            else { changed = true; (cur - path).also { updated = it } }
        }
        if (changed) persistMap(updated)
    }

    fun remapPath(oldPath: String, newPath: String) {
        var changed = false
        var updated: Map<String, String> = emptyMap()
        _assignments.update { cur ->
            val existing = cur[oldPath] ?: return@update cur
            changed = true
            ((cur - oldPath) + (newPath to existing)).also { updated = it }
        }
        if (changed) persistMap(updated)
    }

    fun remapFolderPrefix(oldDir: String, newDir: String) {
        val oldPrefix = oldDir.trimEnd('/') + "/"
        val newPrefix = newDir.trimEnd('/') + "/"
        var changed = false
        var updated: Map<String, String> = emptyMap()
        _assignments.update { cur ->
            val next = LinkedHashMap<String, String>(cur.size)
            for ((k, v) in cur) {
                if (k.startsWith(oldPrefix)) {
                    next[newPrefix + k.removePrefix(oldPrefix)] = v
                    changed = true
                } else {
                    next[k] = v
                }
            }
            if (changed) next.also { updated = it } else cur
        }
        if (changed) persistMap(updated)
    }

    fun resolveEffectiveDsp(
        path: String?,
        baseDsp: DspSettings,
        userPresets: List<EqPreset>
    ): DspSettings {
        if (cachedUserPresetsRef !== userPresets) {
            cachedUserPresetsRef = userPresets
            cachedAllPresets = userPresets + EqPresets.BUILT_IN + AutoEqDatabase.PROFILES
        }
        return resolveEffectiveDsp(
            assignedPresetName = getPresetName(path),
            baseDsp = baseDsp,
            allPresets = cachedAllPresets
        )
    }

    private fun loadMap(): Map<String, String> {
        val raw = prefs.getString(KEY_MAP, null) ?: return emptyMap()
        return fromJson(raw)
    }

    private fun persistMap(map: Map<String, String>) {
        prefs.edit().putString(KEY_MAP, toJson(map)).apply()
    }

    companion object {
        private const val PREFS_NAME = "localreel_track_eq"
        private const val KEY_MAP = "track_eq_map_v1"

        fun resolveEffectiveDsp(
            assignedPresetName: String?,
            baseDsp: DspSettings,
            allPresets: List<EqPreset>
        ): DspSettings {
            if (assignedPresetName.isNullOrBlank()) return baseDsp
            val preset = allPresets.firstOrNull { it.name.equals(assignedPresetName, ignoreCase = true) }
                ?: return baseDsp
            return EqPresets.applyPreset(baseDsp, preset).copy(eqEnabled = true)
        }

        fun toJson(map: Map<String, String>): String {
            val obj = JSONObject()
            for ((k, v) in map) obj.put(k, v)
            return obj.toString()
        }

        fun fromJson(raw: String): Map<String, String> {
            val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
            val out = LinkedHashMap<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optString(k)
                if (k.isNotBlank() && v.isNotBlank()) out[k] = v
            }
            return out
        }
    }
}
