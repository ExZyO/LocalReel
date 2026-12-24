package com.localreel.app.feature.dsp

import android.content.Context
import com.localreel.app.core.model.DspSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

    fun getPresetName(path: String?): String? = path?.let { _assignments.value[it] }

    fun assignPreset(path: String, presetName: String) {
        if (path.isBlank() || presetName.isBlank()) return
        val next = _assignments.value + (path to presetName)
        _assignments.value = next
        persistMap(next)
    }

    fun clearTrack(path: String) {
        if (path !in _assignments.value) return
        val next = _assignments.value - path
        _assignments.value = next
        persistMap(next)
    }

    fun remapPath(oldPath: String, newPath: String) {
        val existing = _assignments.value[oldPath] ?: return
        val next = (_assignments.value - oldPath) + (newPath to existing)
        _assignments.value = next
        persistMap(next)
    }

    fun resolveEffectiveDsp(
        path: String?,
        baseDsp: DspSettings,
        userPresets: List<EqPreset>
    ): DspSettings = resolveEffectiveDsp(
        assignedPresetName = getPresetName(path),
        baseDsp = baseDsp,
        allPresets = userPresets + EqPresets.BUILT_IN + AutoEqDatabase.PROFILES
    )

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
