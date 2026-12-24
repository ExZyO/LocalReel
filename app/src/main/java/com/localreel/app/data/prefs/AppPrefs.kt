package com.localreel.app.data.prefs

import android.content.Context
import com.localreel.app.core.model.AspectMode
import com.localreel.app.core.model.AudioRouteType
import com.localreel.app.core.model.BrowserViewMode
import com.localreel.app.core.model.DspSettings
import com.localreel.app.core.model.LayoutMode
import com.localreel.app.core.model.SortOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AppPrefs(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("localreel_prefs", Context.MODE_PRIVATE)

    private var activeRoute: AudioRouteType = AudioRouteType.SPEAKER

    private val _rootFolders = MutableStateFlow(readRoots())
    val rootFolders: StateFlow<Set<String>> = _rootFolders.asStateFlow()

    private val _sortOption = MutableStateFlow(readEnum(KEY_SORT, SortOption.MODIFIED))
    val sortOption: StateFlow<SortOption> = _sortOption.asStateFlow()

    private val _sortDescending = MutableStateFlow(prefs.getBoolean(KEY_SORT_DESC, true))
    val sortDescending: StateFlow<Boolean> = _sortDescending.asStateFlow()

    private val _viewMode = MutableStateFlow(readEnum(KEY_VIEW_MODE, BrowserViewMode.HIERARCHY))
    val viewMode: StateFlow<BrowserViewMode> = _viewMode.asStateFlow()

    private val _layoutMode = MutableStateFlow(readEnum(KEY_LAYOUT_MODE, LayoutMode.GRID))
    val layoutMode: StateFlow<LayoutMode> = _layoutMode.asStateFlow()

    private val _showFileExt = MutableStateFlow(prefs.getBoolean(KEY_SHOW_EXT, false))
    val showFileExt: StateFlow<Boolean> = _showFileExt.asStateFlow()

    private val _showDurationBadge = MutableStateFlow(prefs.getBoolean(KEY_SHOW_DUR, true))
    val showDurationBadge: StateFlow<Boolean> = _showDurationBadge.asStateFlow()

    private val _showHiddenFiles = MutableStateFlow(prefs.getBoolean(KEY_SHOW_HIDDEN, false))
    val showHiddenFiles: StateFlow<Boolean> = _showHiddenFiles.asStateFlow()

    private val _respectNomedia = MutableStateFlow(prefs.getBoolean(KEY_RESPECT_NOMEDIA, true))
    val respectNomedia: StateFlow<Boolean> = _respectNomedia.asStateFlow()

    private val _loopVideo = MutableStateFlow(prefs.getBoolean(KEY_LOOP, true))
    val loopVideo: StateFlow<Boolean> = _loopVideo.asStateFlow()

    private val _aspectMode = MutableStateFlow(readEnum(KEY_ASPECT, AspectMode.FIT))
    val aspectMode: StateFlow<AspectMode> = _aspectMode.asStateFlow()

    private val _edgeGestures = MutableStateFlow(prefs.getBoolean(KEY_EDGE_GESTURES, true))
    val edgeGestures: StateFlow<Boolean> = _edgeGestures.asStateFlow()

    private val _backgroundPlay = MutableStateFlow(prefs.getBoolean(KEY_BG_PLAY, false))
    val backgroundPlay: StateFlow<Boolean> = _backgroundPlay.asStateFlow()

    private val _preferSoftwareDecoder = MutableStateFlow(prefs.getBoolean(KEY_SW_DECODER, false))
    val preferSoftwareDecoder: StateFlow<Boolean> = _preferSoftwareDecoder.asStateFlow()

    private val _perDeviceProfiles = MutableStateFlow(prefs.getBoolean(KEY_PER_DEVICE_DSP, true))
    val perDeviceProfiles: StateFlow<Boolean> = _perDeviceProfiles.asStateFlow()

    private val _dspSettings = MutableStateFlow(readDspForPrefix(dspPrefix(activeRoute)))
    val dspSettings: StateFlow<DspSettings> = _dspSettings.asStateFlow()

    private val _githubRepo = MutableStateFlow(prefs.getString(KEY_REPO, "ExZyO/LocalReel") ?: "ExZyO/LocalReel")
    val githubRepo: StateFlow<String> = _githubRepo.asStateFlow()

    fun onAudioRouteChanged(route: AudioRouteType) {
        activeRoute = route
        if (_perDeviceProfiles.value) {
            _dspSettings.value = readDspForPrefix(dspPrefix(route))
        }
    }

    fun setPerDeviceProfiles(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PER_DEVICE_DSP, enabled).apply()
        _perDeviceProfiles.value = enabled
        _dspSettings.value = readDspForPrefix(dspPrefix(activeRoute))
    }

    fun updateDsp(transform: (DspSettings) -> DspSettings) {
        val next = transform(_dspSettings.value)
        _dspSettings.value = next
        writeDspForPrefix(dspPrefix(activeRoute), next)
    }

    fun addRootFolder(path: String) {
        val next = _rootFolders.value + path
        prefs.edit().putStringSet(KEY_ROOTS, next).apply()
        _rootFolders.value = next
    }

    fun removeRootFolder(path: String) {
        val next = _rootFolders.value - path
        prefs.edit().putStringSet(KEY_ROOTS, next).apply()
        _rootFolders.value = next
    }

    fun replaceRootFolder(oldPath: String, newPath: String) {
        if (oldPath !in _rootFolders.value) return
        val next = (_rootFolders.value - oldPath) + newPath
        prefs.edit().putStringSet(KEY_ROOTS, next).apply()
        _rootFolders.value = next
    }

    fun setSortOption(option: SortOption) { prefs.edit().putString(KEY_SORT, option.name).apply(); _sortOption.value = option }
    fun setSortDescending(desc: Boolean) { prefs.edit().putBoolean(KEY_SORT_DESC, desc).apply(); _sortDescending.value = desc }
    fun setViewMode(mode: BrowserViewMode) { prefs.edit().putString(KEY_VIEW_MODE, mode.name).apply(); _viewMode.value = mode }
    fun setLayoutMode(mode: LayoutMode) { prefs.edit().putString(KEY_LAYOUT_MODE, mode.name).apply(); _layoutMode.value = mode }
    fun setShowFileExt(enabled: Boolean) { prefs.edit().putBoolean(KEY_SHOW_EXT, enabled).apply(); _showFileExt.value = enabled }
    fun setShowDurationBadge(enabled: Boolean) { prefs.edit().putBoolean(KEY_SHOW_DUR, enabled).apply(); _showDurationBadge.value = enabled }
    fun setShowHiddenFiles(enabled: Boolean) { prefs.edit().putBoolean(KEY_SHOW_HIDDEN, enabled).apply(); _showHiddenFiles.value = enabled }
    fun setRespectNomedia(enabled: Boolean) { prefs.edit().putBoolean(KEY_RESPECT_NOMEDIA, enabled).apply(); _respectNomedia.value = enabled }
    fun setLoopVideo(enabled: Boolean) { prefs.edit().putBoolean(KEY_LOOP, enabled).apply(); _loopVideo.value = enabled }
    fun setAspectMode(mode: AspectMode) { prefs.edit().putString(KEY_ASPECT, mode.name).apply(); _aspectMode.value = mode }
    fun setEdgeGestures(enabled: Boolean) { prefs.edit().putBoolean(KEY_EDGE_GESTURES, enabled).apply(); _edgeGestures.value = enabled }
    fun setBackgroundPlay(enabled: Boolean) { prefs.edit().putBoolean(KEY_BG_PLAY, enabled).apply(); _backgroundPlay.value = enabled }
    fun setPreferSoftwareDecoder(enabled: Boolean) { prefs.edit().putBoolean(KEY_SW_DECODER, enabled).apply(); _preferSoftwareDecoder.value = enabled }
    fun setGithubRepo(repo: String) {
        val clean = repo.trim().ifBlank { "ExZyO/LocalReel" }
        prefs.edit().putString(KEY_REPO, clean).apply()
        _githubRepo.value = clean
    }

    fun getLastOpenedDir(): String? = prefs.getString(KEY_LAST_DIR, null)
    fun setLastOpenedDir(path: String?) {
        prefs.edit().apply { if (path == null) remove(KEY_LAST_DIR) else putString(KEY_LAST_DIR, path) }.apply()
    }

    private fun dspPrefix(route: AudioRouteType): String =
        if (_perDeviceProfiles.value) "dsp_${route.name}_" else "dsp_GLOBAL_"

    private fun readDspForPrefix(p: String): DspSettings {
        val rawBands = prefs.getString("${p}bands", null)?.split(",")?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == 10 }
            ?: List(10) { 0f }
        return DspSettings(
            eqEnabled = prefs.getBoolean("${p}eq_on", false),
            presetName = prefs.getString("${p}preset", "Flat") ?: "Flat",
            bandsDb = rawBands,
            bassBoost = prefs.getFloat("${p}bass", 0f).coerceIn(0f, 1f),
            trebleBoost = prefs.getFloat("${p}treble", 0f).coerceIn(0f, 1f),
            stereoExpand = prefs.getFloat("${p}stereo", 0f).coerceIn(0f, 1f),
            volumeBoost = prefs.getInt("${p}boost", 0).coerceIn(0, 100),
            autoLevel = prefs.getBoolean("${p}agc", false),
            nightMode = prefs.getBoolean("${p}night", false),
            skipSilence = prefs.getBoolean("${p}skip_silence", false)
        )
    }

    private fun writeDspForPrefix(p: String, s: DspSettings) {
        prefs.edit()
            .putBoolean("${p}eq_on", s.eqEnabled)
            .putString("${p}preset", s.presetName)
            .putString("${p}bands", s.bandsDb.joinToString(","))
            .putFloat("${p}bass", s.bassBoost)
            .putFloat("${p}treble", s.trebleBoost)
            .putFloat("${p}stereo", s.stereoExpand)
            .putInt("${p}boost", s.volumeBoost.coerceIn(0, 100))
            .putBoolean("${p}agc", s.autoLevel)
            .putBoolean("${p}night", s.nightMode)
            .putBoolean("${p}skip_silence", s.skipSilence)
            .apply()
    }

    private fun readRoots(): Set<String> = prefs.getStringSet(KEY_ROOTS, emptySet())?.toSet().orEmpty()
    private inline fun <reified T : Enum<T>> readEnum(key: String, default: T): T =
        enumValues<T>().firstOrNull { it.name == prefs.getString(key, default.name) } ?: default

    private companion object {
        const val KEY_ROOTS = "root_folders"
        const val KEY_SORT = "sort_option_v2"
        const val KEY_SORT_DESC = "sort_desc"
        const val KEY_VIEW_MODE = "view_mode"
        const val KEY_LAYOUT_MODE = "layout_mode"
        const val KEY_SHOW_EXT = "show_ext"
        const val KEY_SHOW_DUR = "show_dur"
        const val KEY_SHOW_HIDDEN = "show_hidden"
        const val KEY_RESPECT_NOMEDIA = "respect_nomedia"
        const val KEY_LOOP = "loop_video"
        const val KEY_ASPECT = "aspect_mode"
        const val KEY_EDGE_GESTURES = "edge_gestures"
        const val KEY_BG_PLAY = "bg_play"
        const val KEY_SW_DECODER = "sw_decoder"
        const val KEY_PER_DEVICE_DSP = "per_device_dsp"
        const val KEY_REPO = "github_repo"
        const val KEY_LAST_DIR = "last_opened_dir"
    }
}
