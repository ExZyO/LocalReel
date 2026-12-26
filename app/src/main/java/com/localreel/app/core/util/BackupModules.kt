package com.localreel.app.core.util

import androidx.compose.runtime.Immutable

enum class BackupModule(val title: String, val subtitle: String) {
    LIBRARY_SETTINGS("Library & Browser Settings", "Watched folders, sort, grid/list layout, badges & update repo"),
    PLAYBACK_SETTINGS("Playback & Subtitle Defaults", "Loop, resume mode, aspect, edge swipes, SponsorBlock, libass & subtitles"),
    PLAYER_LAYOUT("Player Layout & Button Order", "Custom Portrait & Landscape top bar, quick strip & bottom buttons"),
    PLAYER_STYLE("Player Button Style", "Corner roundness, button size, background & border opacity"),
    PLAYER_GESTURES_HUD("Gestures, Auto-Hide & Mini-HUD", "Horizontal swipe, double-tap skip, hold speed, auto-hide & clock/battery"),
    AUDIO_DSP_PROFILES("Audio EQ & Device DSP Profiles", "Active EQ/DSP state & per-device Bluetooth/Speaker/USB-DAC profiles"),
    USER_EQ_PRESETS("Custom User EQ Presets", "All saved graphic & parametric user presets"),
    PER_TRACK_EQ("Per-Track EQ Overrides", "Automatic per-file EQ preset assignments"),
    VIDEO_STATS("Ratings, Resume & Play History", "Star ratings, play counts, last played & resume positions"),
    BOOKMARKS("Timestamps & Bookmarks", "All saved video bookmarks & notes"),
    PLAYBACK_RULES("Start / End & Resume Rules", "Per-video, per-folder, per-playlist & per-category rules"),
    PLAYLISTS("Custom Playlists", "All custom playlists & YouTube playlists"),
    NETWORK_SERVERS("Network Shares (WebDAV / SMB)", "Saved TorBox WebDAV & SMB server profiles")
}

@Immutable
data class BackupSelection(
    val modules: Set<BackupModule> = BackupModule.entries.toSet(),
    val includeNetworkPasswords: Boolean = true
)

@Immutable
data class BackupInspection(
    val version: Int,
    val availableModules: Set<BackupModule>,
    val moduleDetails: Map<BackupModule, String>,
    val hasNetworkPasswords: Boolean
)
