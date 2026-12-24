package com.localreel.app.data.prefs

import android.content.Context
import com.localreel.app.core.model.SortOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AppPrefs(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("localreel_prefs", Context.MODE_PRIVATE)

    private val _rootFolders = MutableStateFlow(readRoots())
    val rootFolders: StateFlow<Set<String>> = _rootFolders.asStateFlow()

    private val _sortOption = MutableStateFlow(readSortOption())
    val sortOption: StateFlow<SortOption> = _sortOption.asStateFlow()

    private val _flattenFolders = MutableStateFlow(prefs.getBoolean(KEY_FLATTEN, false))
    val flattenFolders: StateFlow<Boolean> = _flattenFolders.asStateFlow()

    private val _loopVideo = MutableStateFlow(prefs.getBoolean(KEY_LOOP, true))
    val loopVideo: StateFlow<Boolean> = _loopVideo.asStateFlow()

    private val _fillScreen = MutableStateFlow(prefs.getBoolean(KEY_FILL_SCREEN, false))
    val fillScreen: StateFlow<Boolean> = _fillScreen.asStateFlow()

    private val _edgeGestures = MutableStateFlow(prefs.getBoolean(KEY_EDGE_GESTURES, true))
    val edgeGestures: StateFlow<Boolean> = _edgeGestures.asStateFlow()

    private val _volumeBoost = MutableStateFlow(prefs.getInt(KEY_VOLUME_BOOST, 0).coerceIn(0, 100))
    val volumeBoost: StateFlow<Int> = _volumeBoost.asStateFlow()

    private val _autoLevel = MutableStateFlow(prefs.getBoolean(KEY_AUTO_LEVEL, false))
    val autoLevel: StateFlow<Boolean> = _autoLevel.asStateFlow()

    private val _nightMode = MutableStateFlow(prefs.getBoolean(KEY_NIGHT_MODE, false))
    val nightMode: StateFlow<Boolean> = _nightMode.asStateFlow()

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

    fun setSortOption(option: SortOption) {
        prefs.edit().putString(KEY_SORT, option.name).apply()
        _sortOption.value = option
    }

    fun setFlattenFolders(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_FLATTEN, enabled).apply()
        _flattenFolders.value = enabled
    }

    fun setLoopVideo(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_LOOP, enabled).apply()
        _loopVideo.value = enabled
    }

    fun setFillScreen(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_FILL_SCREEN, enabled).apply()
        _fillScreen.value = enabled
    }

    fun setEdgeGestures(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_EDGE_GESTURES, enabled).apply()
        _edgeGestures.value = enabled
    }

    fun setVolumeBoost(percent: Int) {
        val clamped = percent.coerceIn(0, 100)
        prefs.edit().putInt(KEY_VOLUME_BOOST, clamped).apply()
        _volumeBoost.value = clamped
    }

    fun setAutoLevel(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_LEVEL, enabled).apply()
        _autoLevel.value = enabled
    }

    fun setNightMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_NIGHT_MODE, enabled).apply()
        _nightMode.value = enabled
    }

    fun getLastOpenedDir(): String? = prefs.getString(KEY_LAST_DIR, null)

    fun setLastOpenedDir(path: String?) {
        prefs.edit().apply {
            if (path == null) remove(KEY_LAST_DIR) else putString(KEY_LAST_DIR, path)
        }.apply()
    }

    private fun readRoots(): Set<String> = prefs.getStringSet(KEY_ROOTS, emptySet())?.toSet().orEmpty()

    private fun readSortOption(): SortOption {
        val saved = prefs.getString(KEY_SORT, SortOption.MODIFIED_DESC.name)
        return SortOption.entries.firstOrNull { it.name == saved } ?: SortOption.MODIFIED_DESC
    }

    private companion object {
        const val KEY_ROOTS = "root_folders"
        const val KEY_SORT = "sort_option"
        const val KEY_FLATTEN = "flatten_folders"
        const val KEY_LOOP = "loop_video"
        const val KEY_FILL_SCREEN = "fill_screen"
        const val KEY_EDGE_GESTURES = "edge_gestures"
        const val KEY_VOLUME_BOOST = "volume_boost"
        const val KEY_AUTO_LEVEL = "auto_level"
        const val KEY_NIGHT_MODE = "night_mode"
        const val KEY_LAST_DIR = "last_opened_dir"
    }
}
