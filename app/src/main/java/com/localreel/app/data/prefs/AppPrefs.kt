package com.localreel.app.data.prefs

import android.content.Context
import com.localreel.app.core.model.AspectMode
import com.localreel.app.core.model.AudioRouteState
import com.localreel.app.core.model.AudioRouteType
import com.localreel.app.core.model.BrowserViewMode
import com.localreel.app.core.model.DspSettings
import com.localreel.app.core.model.LayoutMode
import com.localreel.app.core.model.ParametricBand
import com.localreel.app.core.model.SortOption
import com.localreel.app.core.util.PowerampImporter
import com.localreel.app.feature.dsp.AutoEqDatabase
import com.localreel.app.feature.dsp.EqPreset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

class AppPrefs(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("localreel_prefs", Context.MODE_PRIVATE)
    private val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var dspPersistJob: Job? = null
    @Volatile private var pendingDspWrite: Pair<String, DspSettings>? = null

    private var activeRouteState: AudioRouteState = AudioRouteState(AudioRouteType.SPEAKER, "Phone Speaker")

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

    private val _gridColumns = MutableStateFlow(prefs.getInt(KEY_GRID_COLS, 2).coerceIn(2, 4))
    val gridColumns: StateFlow<Int> = _gridColumns.asStateFlow()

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

    private val _startFromBeginning = MutableStateFlow(prefs.getBoolean(KEY_START_FROM_BEGINNING, false))
    val startFromBeginning: StateFlow<Boolean> = _startFromBeginning.asStateFlow()

    private val _aspectMode = MutableStateFlow(readEnum(KEY_ASPECT, AspectMode.FIT))
    val aspectMode: StateFlow<AspectMode> = _aspectMode.asStateFlow()

    private val _edgeGestures = MutableStateFlow(prefs.getBoolean(KEY_EDGE_GESTURES, true))
    val edgeGestures: StateFlow<Boolean> = _edgeGestures.asStateFlow()

    private val _edgeLandscapeOnly = MutableStateFlow(prefs.getBoolean(KEY_EDGE_LANDSCAPE_ONLY, false))
    val edgeLandscapeOnly: StateFlow<Boolean> = _edgeLandscapeOnly.asStateFlow()

    private val _backgroundPlay = MutableStateFlow(prefs.getBoolean(KEY_BG_PLAY, false))
    val backgroundPlay: StateFlow<Boolean> = _backgroundPlay.asStateFlow()

    private val _checkUpdatesOnStartup = MutableStateFlow(prefs.getBoolean(KEY_CHECK_UPDATES_STARTUP, true))
    val checkUpdatesOnStartup: StateFlow<Boolean> = _checkUpdatesOnStartup.asStateFlow()

    private val _preferSoftwareDecoder = MutableStateFlow(prefs.getBoolean(KEY_SW_DECODER, false))
    val preferSoftwareDecoder: StateFlow<Boolean> = _preferSoftwareDecoder.asStateFlow()

    private val _subtitleSizeSp = MutableStateFlow(prefs.getInt(KEY_SUB_SIZE, 16).coerceIn(12, 24))
    val subtitleSizeSp: StateFlow<Int> = _subtitleSizeSp.asStateFlow()

    private val _subtitleBox = MutableStateFlow(prefs.getBoolean(KEY_SUB_BOX, true))
    val subtitleBox: StateFlow<Boolean> = _subtitleBox.asStateFlow()

    private val _perDeviceProfiles = MutableStateFlow(prefs.getBoolean(KEY_PER_DEVICE_DSP, true))
    val perDeviceProfiles: StateFlow<Boolean> = _perDeviceProfiles.asStateFlow()

    private val _dspSettings = MutableStateFlow(resolveDspForRoute(activeRouteState))
    val dspSettings: StateFlow<DspSettings> = _dspSettings.asStateFlow()

    private val _userPresets = MutableStateFlow(readUserPresets())
    val userPresets: StateFlow<List<EqPreset>> = _userPresets.asStateFlow()

    private val _sponsorBlockEnabled = MutableStateFlow(prefs.getBoolean(KEY_SPONSOR_BLOCK, true)); val sponsorBlockEnabled: StateFlow<Boolean> = _sponsorBlockEnabled.asStateFlow()
    private val _libassSubtitles = MutableStateFlow(prefs.getBoolean(KEY_LIBASS, true)); val libassSubtitles: StateFlow<Boolean> = _libassSubtitles.asStateFlow()
    private val _githubRepo = MutableStateFlow(prefs.getString(KEY_REPO, "ExZyO/LocalReel") ?: "ExZyO/LocalReel")
    val githubRepo: StateFlow<String> = _githubRepo.asStateFlow()

    fun onAudioRouteChanged(state: AudioRouteState) {
        flushPendingDspWrite()
        activeRouteState = state
        if (_perDeviceProfiles.value) _dspSettings.value = resolveDspForRoute(state)
    }

    fun onAudioRouteChanged(route: AudioRouteType) = onAudioRouteChanged(AudioRouteState(route, route.name))

    fun setPerDeviceProfiles(enabled: Boolean) {
        flushPendingDspWrite()
        prefs.edit().putBoolean(KEY_PER_DEVICE_DSP, enabled).apply()
        _perDeviceProfiles.value = enabled
        _dspSettings.value = resolveDspForRoute(activeRouteState)
    }

    fun updateDsp(transform: (DspSettings) -> DspSettings) {
        val next = transform(_dspSettings.value)
        if (next == _dspSettings.value) return
        _dspSettings.value = next
        val prefix = dspPrefix(activeRouteState)
        pendingDspWrite = prefix to next
        dspPersistJob?.cancel()
        dspPersistJob = persistScope.launch {
            delay(250L)
            val pair = pendingDspWrite ?: return@launch
            if (pair.first == prefix && pair.second === next) {
                pendingDspWrite = null
                writeDspForPrefix(pair.first, pair.second)
            }
        }
    }

    fun flushPendingDspWrite() {
        dspPersistJob?.cancel()
        dspPersistJob = null
        val pair = pendingDspWrite ?: return
        pendingDspWrite = null
        writeDspForPrefix(pair.first, pair.second)
    }

    fun saveUserPreset(preset: EqPreset) {
        val keepCategory = preset.category.takeIf { it.isNotBlank() && it != "Built-in" } ?: "User"
        val clean = preset.copy(category = keepCategory, isUser = true)
        val next = _userPresets.value.filterNot { it.name.equals(clean.name, ignoreCase = true) } + clean
        _userPresets.value = next
        writeUserPresets(next)
    }

    fun deleteUserPreset(name: String) {
        val next = _userPresets.value.filterNot { it.name.equals(name, ignoreCase = true) }
        _userPresets.value = next
        writeUserPresets(next)
    }

    fun exportLocalReelBackupJson(): String {
        flushPendingDspWrite()
        val allDspProfiles = JSONObject()
        for ((k, v) in prefs.all) {
            if (k.startsWith("dsp_") && k.endsWith("json_v2") && v is String && v.isNotBlank()) {
                runCatching { allDspProfiles.put(k, JSONObject(v)) }
            }
        }
        val root = JSONObject()
            .put("app", "LocalReel")
            .put("version", 4)
            .put("rootFolders", JSONArray(_rootFolders.value.toList()))
            .put("sortOption", _sortOption.value.name)
            .put("sortDescending", _sortDescending.value)
            .put("viewMode", _viewMode.value.name)
            .put("layoutMode", _layoutMode.value.name)
            .put("aspectMode", _aspectMode.value.name)
            .put("showFileExt", _showFileExt.value)
            .put("showDurationBadge", _showDurationBadge.value)
            .put("showHiddenFiles", _showHiddenFiles.value)
            .put("respectNomedia", _respectNomedia.value)
            .put("loopVideo", _loopVideo.value)
            .put("startFromBeginning", _startFromBeginning.value)
            .put("edgeGestures", _edgeGestures.value)
            .put("edgeLandscapeOnly", _edgeLandscapeOnly.value)
            .put("backgroundPlay", _backgroundPlay.value)
            .put("sponsorBlockEnabled", _sponsorBlockEnabled.value)
            .put("libassSubtitles", _libassSubtitles.value)
            .put("preferSoftwareDecoder", _preferSoftwareDecoder.value)
            .put("subtitleSizeSp", _subtitleSizeSp.value)
            .put("subtitleBox", _subtitleBox.value)
            .put("perDeviceProfiles", _perDeviceProfiles.value)
            .put("gridColumns", _gridColumns.value)
            .put("activeDsp", dspToJson(_dspSettings.value))
            .put("dspProfiles", allDspProfiles)
            .put("userPresets", JSONArray(serializePresetsJson(_userPresets.value)))
        return root.toString(2)
    }

    fun importLocalReelBackupJson(raw: String): Int {
        val root = JSONObject(raw)
        root.optJSONArray("rootFolders")?.let { arr ->
            val roots = LinkedHashSet<String>()
            for (i in 0 until arr.length()) {
                val r = arr.optString(i).trim()
                if (r.isNotEmpty()) roots += r
            }
            if (roots.isNotEmpty()) {
                prefs.edit().putStringSet(KEY_ROOTS, roots).apply()
                _rootFolders.value = roots
            }
        }
        root.optString("sortOption").takeIf { it.isNotBlank() }?.let { n ->
            SortOption.entries.firstOrNull { it.name == n }?.let(::setSortOption)
        }
        if (root.has("sortDescending")) setSortDescending(root.getBoolean("sortDescending"))
        root.optString("viewMode").takeIf { it.isNotBlank() }?.let { n ->
            BrowserViewMode.entries.firstOrNull { it.name == n }?.let(::setViewMode)
        }
        root.optString("layoutMode").takeIf { it.isNotBlank() }?.let { n ->
            LayoutMode.entries.firstOrNull { it.name == n }?.let(::setLayoutMode)
        }
        root.optString("aspectMode").takeIf { it.isNotBlank() }?.let { n ->
            AspectMode.entries.firstOrNull { it.name == n }?.let(::setAspectMode)
        }
        if (root.has("showFileExt")) setShowFileExt(root.getBoolean("showFileExt"))
        if (root.has("showDurationBadge")) setShowDurationBadge(root.getBoolean("showDurationBadge"))
        if (root.has("showHiddenFiles")) setShowHiddenFiles(root.getBoolean("showHiddenFiles"))
        if (root.has("respectNomedia")) setRespectNomedia(root.getBoolean("respectNomedia"))
        if (root.has("loopVideo")) setLoopVideo(root.getBoolean("loopVideo"))
        if (root.has("startFromBeginning")) setStartFromBeginning(root.getBoolean("startFromBeginning"))
        if (root.has("edgeGestures")) setEdgeGestures(root.getBoolean("edgeGestures"))
        if (root.has("edgeLandscapeOnly")) setEdgeLandscapeOnly(root.getBoolean("edgeLandscapeOnly"))
        if (root.has("backgroundPlay")) setBackgroundPlay(root.getBoolean("backgroundPlay"))
        if (root.has("sponsorBlockEnabled")) setSponsorBlockEnabled(root.getBoolean("sponsorBlockEnabled"))
        if (root.has("libassSubtitles")) setLibassSubtitles(root.getBoolean("libassSubtitles"))
        if (root.has("preferSoftwareDecoder")) setPreferSoftwareDecoder(root.getBoolean("preferSoftwareDecoder"))
        if (root.has("subtitleSizeSp")) setSubtitleSizeSp(root.getInt("subtitleSizeSp"))
        if (root.has("subtitleBox")) setSubtitleBox(root.getBoolean("subtitleBox"))
        if (root.has("perDeviceProfiles")) setPerDeviceProfiles(root.getBoolean("perDeviceProfiles"))
        if (root.has("gridColumns")) setGridColumns(root.getInt("gridColumns"))
        root.optJSONObject("dspProfiles")?.let { profs ->
            val ed = prefs.edit()
            val keys = profs.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                if (k.startsWith("dsp_") && k.endsWith("json_v2")) {
                    profs.optJSONObject(k)?.let { ed.putString(k, it.toString()) }
                }
            }
            ed.apply()
        }
        root.optJSONObject("activeDsp")?.let { obj -> updateDsp { jsonToDsp(obj) }; flushPendingDspWrite() }
        val presetsArr = root.optJSONArray("userPresets")
        var count = 0
        if (presetsArr != null) {
            PowerampImporter.parsePowerampEqJson(presetsArr.toString()).forEach {
                saveUserPreset(it); count++
            }
        }
        return count
    }

    fun addRootFolder(path: String) { val n = _rootFolders.value + path; prefs.edit().putStringSet(KEY_ROOTS, n).apply(); _rootFolders.value = n }
    fun removeRootFolder(path: String) { val n = _rootFolders.value - path; prefs.edit().putStringSet(KEY_ROOTS, n).apply(); _rootFolders.value = n }
    fun replaceRootFolder(oldPath: String, newPath: String) {
        if (oldPath !in _rootFolders.value) return
        val n = (_rootFolders.value - oldPath) + newPath; prefs.edit().putStringSet(KEY_ROOTS, n).apply(); _rootFolders.value = n
    }

    fun setSortOption(o: SortOption) { prefs.edit().putString(KEY_SORT, o.name).apply(); _sortOption.value = o }
    fun setSortDescending(d: Boolean) { prefs.edit().putBoolean(KEY_SORT_DESC, d).apply(); _sortDescending.value = d }
    fun setViewMode(m: BrowserViewMode) { prefs.edit().putString(KEY_VIEW_MODE, m.name).apply(); _viewMode.value = m }
    fun setLayoutMode(m: LayoutMode) { prefs.edit().putString(KEY_LAYOUT_MODE, m.name).apply(); _layoutMode.value = m }
    fun setGridColumns(cols: Int) { val c = cols.coerceIn(2, 4); prefs.edit().putInt(KEY_GRID_COLS, c).apply(); _gridColumns.value = c }
    fun setShowFileExt(e: Boolean) { prefs.edit().putBoolean(KEY_SHOW_EXT, e).apply(); _showFileExt.value = e }
    fun setShowDurationBadge(e: Boolean) { prefs.edit().putBoolean(KEY_SHOW_DUR, e).apply(); _showDurationBadge.value = e }
    fun setShowHiddenFiles(e: Boolean) { prefs.edit().putBoolean(KEY_SHOW_HIDDEN, e).apply(); _showHiddenFiles.value = e }
    fun setRespectNomedia(e: Boolean) { prefs.edit().putBoolean(KEY_RESPECT_NOMEDIA, e).apply(); _respectNomedia.value = e }
    fun setLoopVideo(e: Boolean) { prefs.edit().putBoolean(KEY_LOOP, e).apply(); _loopVideo.value = e }
    fun setStartFromBeginning(e: Boolean) { prefs.edit().putBoolean(KEY_START_FROM_BEGINNING, e).apply(); _startFromBeginning.value = e }
    fun setAspectMode(m: AspectMode) { prefs.edit().putString(KEY_ASPECT, m.name).apply(); _aspectMode.value = m }
    fun setEdgeGestures(e: Boolean) { prefs.edit().putBoolean(KEY_EDGE_GESTURES, e).apply(); _edgeGestures.value = e }
    fun setEdgeLandscapeOnly(e: Boolean) { prefs.edit().putBoolean(KEY_EDGE_LANDSCAPE_ONLY, e).apply(); _edgeLandscapeOnly.value = e }
    fun setLibassSubtitles(e: Boolean) { prefs.edit().putBoolean(KEY_LIBASS, e).apply(); _libassSubtitles.value = e }
    fun setSponsorBlockEnabled(e: Boolean) { prefs.edit().putBoolean(KEY_SPONSOR_BLOCK, e).apply(); _sponsorBlockEnabled.value = e }
    fun setBackgroundPlay(e: Boolean) { prefs.edit().putBoolean(KEY_BG_PLAY, e).apply(); _backgroundPlay.value = e }
    fun setCheckUpdatesOnStartup(e: Boolean) { prefs.edit().putBoolean(KEY_CHECK_UPDATES_STARTUP, e).apply(); _checkUpdatesOnStartup.value = e }
    fun setPreferSoftwareDecoder(e: Boolean) { prefs.edit().putBoolean(KEY_SW_DECODER, e).apply(); _preferSoftwareDecoder.value = e }
    fun setSubtitleSizeSp(sp: Int) { val v = sp.coerceIn(12, 24); prefs.edit().putInt(KEY_SUB_SIZE, v).apply(); _subtitleSizeSp.value = v }
    fun setSubtitleBox(e: Boolean) { prefs.edit().putBoolean(KEY_SUB_BOX, e).apply(); _subtitleBox.value = e }
    fun setGithubRepo(r: String) { val c = r.trim().ifBlank { "ExZyO/LocalReel" }; prefs.edit().putString(KEY_REPO, c).apply(); _githubRepo.value = c }
    fun getLastOpenedDir(): String? = prefs.getString(KEY_LAST_DIR, null)
    fun setLastOpenedDir(path: String?) { prefs.edit().apply { if (path == null) remove(KEY_LAST_DIR) else putString(KEY_LAST_DIR, path) }.apply() }

    private fun dspPrefix(state: AudioRouteState): String {
        if (!_perDeviceProfiles.value) return "dsp_GLOBAL_"
        val slug = if (state.route == AudioRouteType.BLUETOOTH || state.route == AudioRouteType.USB_DAC) AutoEqDatabase.deviceSlug(state.deviceName) else ""
        return if (slug.isNotEmpty()) "dsp_${state.route.name}_${slug}_" else "dsp_${state.route.name}_"
    }

    private fun resolveDspForRoute(state: AudioRouteState): DspSettings {
        val exactKey = dspPrefix(state)
        readSavedDsp(exactKey)?.let { return it }
        if (_perDeviceProfiles.value) {
            val routeKey = "dsp_${state.route.name}_"
            if (routeKey != exactKey) readSavedDsp(routeKey)?.let { return it }
            AutoEqDatabase.matchForRoute(state.route, state.deviceName)?.let { return AutoEqDatabase.toDefaultDsp(it) }
        }
        return DspSettings()
    }

    private fun readSavedDsp(p: String): DspSettings? =
        prefs.getString("${p}json_v2", null)?.takeIf { it.isNotBlank() }?.let { runCatching { jsonToDsp(JSONObject(it)) }.getOrNull() }

    private fun writeDspForPrefix(p: String, s: DspSettings) {
        prefs.edit().putString("${p}json_v2", dspToJson(s).toString()).apply()
    }

    private fun dspToJson(s: DspSettings): JSONObject = JSONObject()
        .put("eqEnabled", s.eqEnabled).put("toneEnabled", s.toneEnabled).put("limiterEnabled", s.limiterEnabled)
        .put("parametricMode", s.parametricMode).put("preampDb", s.preampDb.toDouble()).put("presetName", s.presetName)
        .put("bandsDb", JSONArray(s.bandsDb.map { it.toDouble() }))
        .put("parametricBands", JSONArray().apply {
            s.parametricBands.forEach { b ->
                put(JSONObject().put("type", b.type).put("channels", b.channels).put("frequency", b.frequency.toDouble())
                    .put("q", b.q.toDouble()).put("gain", b.gain.toDouble()).put("color", b.color))
            }
        })
        .put("bassBoost", s.bassBoost.toDouble()).put("trebleBoost", s.trebleBoost.toDouble())
        .put("balance", s.balance.toDouble()).put("stereoExpand", s.stereoExpand.toDouble()).put("mono", s.mono)
        .put("volumeBoost", s.volumeBoost).put("autoLevel", s.autoLevel).put("nightMode", s.nightMode).put("skipSilence", s.skipSilence).put("audioDelayMs", s.audioDelayMs).put("replayGainMode", s.replayGainMode)

    private fun jsonToDsp(o: JSONObject): DspSettings {
        val gArr = o.optJSONArray("bandsDb")
        val bands = if (gArr != null && gArr.length() == 10) List(10) { gArr.optDouble(it, 0.0).toFloat() } else List(10) { 0f }
        val pArr = o.optJSONArray("parametricBands")
        val pBands = buildList {
            if (pArr != null) for (i in 0 until pArr.length()) {
                val b = pArr.optJSONObject(i) ?: continue
                add(ParametricBand(b.optInt("type", 3), b.optInt("channels", 0), b.optDouble("frequency", 1000.0).toFloat(), b.optDouble("q", 0.707).toFloat(), b.optDouble("gain", 0.0).toFloat(), b.optInt("color", 0)))
            }
        }
        return DspSettings(
            eqEnabled = o.optBoolean("eqEnabled", false), toneEnabled = o.optBoolean("toneEnabled", true),
            limiterEnabled = o.optBoolean("limiterEnabled", true), parametricMode = o.optBoolean("parametricMode", false),
            preampDb = o.optDouble("preampDb", 0.0).toFloat(), presetName = o.optString("presetName", "Flat"),
            bandsDb = bands, parametricBands = pBands,
            bassBoost = o.optDouble("bassBoost", 0.0).toFloat(), trebleBoost = o.optDouble("trebleBoost", 0.0).toFloat(),
            balance = o.optDouble("balance", 0.0).toFloat(), stereoExpand = o.optDouble("stereoExpand", 0.0).toFloat(),
            mono = o.optBoolean("mono", false), volumeBoost = o.optInt("volumeBoost", 0).coerceIn(0, 100),
            autoLevel = o.optBoolean("autoLevel", false), nightMode = o.optBoolean("nightMode", false), skipSilence = o.optBoolean("skipSilence", false), audioDelayMs = o.optInt("audioDelayMs", 0).coerceIn(0, 500), replayGainMode = o.optInt("replayGainMode", 0).coerceIn(0, 2)
        )
    }

    private fun readUserPresets(): List<EqPreset> {
        val raw = prefs.getString(KEY_USER_PRESETS, null) ?: return emptyList()
        return runCatching { PowerampImporter.parsePowerampEqJson(raw) }.getOrDefault(emptyList())
    }

    private fun writeUserPresets(list: List<EqPreset>) {
        prefs.edit().putString(KEY_USER_PRESETS, serializePresetsJson(list)).apply()
    }

    private fun serializePresetsJson(list: List<EqPreset>): String {
        val arr = JSONArray()
        list.forEach { p ->
            val bArr = JSONArray()
            if (p.parametric) {
                p.parametricBands.forEach { b ->
                    bArr.put(JSONObject().put("type", b.type).put("channels", b.channels).put("frequency", b.frequency.toDouble())
                        .put("q", b.q.toDouble()).put("gain", b.gain.toDouble()).put("color", b.color))
                }
            } else {
                val freqs = floatArrayOf(32f, 64f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
                p.bandsDb.forEachIndexed { idx, g ->
                    bArr.put(JSONObject().put("type", 3).put("channels", 0).put("frequency", freqs.getOrElse(idx) { 1000f }.toDouble()).put("q", 1.41).put("gain", g.toDouble()).put("color", 0))
                }
            }
            arr.put(JSONObject().put("name", p.name).put("preamp", p.preampDb.toDouble()).put("parametric", p.parametric).put("bands", bArr))
        }
        return arr.toString()
    }

    private fun readRoots(): Set<String> = prefs.getStringSet(KEY_ROOTS, emptySet())?.toSet().orEmpty()
    private inline fun <reified T : Enum<T>> readEnum(key: String, default: T): T =
        enumValues<T>().firstOrNull { it.name == prefs.getString(key, default.name) } ?: default

    private companion object {
        const val KEY_ROOTS = "root_folders"; const val KEY_SORT = "sort_option_v2"; const val KEY_SORT_DESC = "sort_desc"
        const val KEY_VIEW_MODE = "view_mode"; const val KEY_LAYOUT_MODE = "layout_mode"; const val KEY_GRID_COLS = "grid_cols"
        const val KEY_SHOW_EXT = "show_ext"; const val KEY_SHOW_DUR = "show_dur"; const val KEY_SHOW_HIDDEN = "show_hidden"
        const val KEY_RESPECT_NOMEDIA = "respect_nomedia"; const val KEY_LOOP = "loop_video"; const val KEY_START_FROM_BEGINNING = "start_from_beginning"; const val KEY_ASPECT = "aspect_mode"
        const val KEY_EDGE_GESTURES = "edge_gestures"; const val KEY_EDGE_LANDSCAPE_ONLY = "edge_landscape_only"; const val KEY_BG_PLAY = "bg_play"; const val KEY_SW_DECODER = "sw_decoder"
        const val KEY_PER_DEVICE_DSP = "per_device_dsp"; const val KEY_USER_PRESETS = "user_eq_presets_v1"; const val KEY_SUB_SIZE = "sub_size_sp"; const val KEY_SUB_BOX = "sub_box"
        const val KEY_REPO = "github_repo"; const val KEY_CHECK_UPDATES_STARTUP = "check_updates_on_startup"; const val KEY_LAST_DIR = "last_opened_dir"; const val KEY_SPONSOR_BLOCK = "sponsor_block_enabled"; const val KEY_LIBASS = "libass_subtitles"
    }
}
