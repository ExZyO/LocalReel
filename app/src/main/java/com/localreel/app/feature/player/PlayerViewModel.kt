package com.localreel.app.feature.player

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.localreel.app.core.model.ChapterItem
import com.localreel.app.core.model.FeedLaunchRequest
import com.localreel.app.core.model.SortOption
import com.localreel.app.core.model.VideoItem
import com.localreel.app.feature.media.SponsorSegment
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class PlayerUiState(
    val activeSort: SortOption = SortOption.MODIFIED,
    val sortDesc: Boolean = true,
    val isPaused: Boolean = false,
    val pauseBurstVisible: Boolean = false,
    val isMuted: Boolean = false,
    val uiHidden: Boolean = false,
    val isTouchLocked: Boolean = false,
    val mirrored: Boolean = false,
    val playbackSpeed: Float = 1f,
    val holdSpeed: Float? = null,
    val isSkippingSilence: Boolean = false,
    val orientationMode: OrientationMode = OrientationMode.AUTO,
    val videoWidth: Int = 16,
    val videoHeight: Int = 9,
    val abPointA: Long? = null,
    val abPointB: Long? = null,
    val sleepEndAtMs: Long? = null,
    val resumeBannerMs: Long? = null,
    val seekFeedbackSec: Int? = null,
    val edgeHudKind: EdgeAdjustKind? = null,
    val edgeHudValue: Float = 0.5f,
    val subtitleText: String = "",
    val scrubbingPosMs: Long? = null,
    val horizontalScrubOriginMs: Long? = null,
    val scrubFineMode: Boolean = false,
    val chapters: List<ChapterItem> = emptyList(),
    val sponsorSegments: List<SponsorSegment> = emptyList(),
    val waveformBars: FloatArray? = null,
    val previewBitmap: ImageBitmap? = null,
    val activeModal: FeedModal = FeedModal.NONE,
    val renameTarget: VideoItem? = null,
    val deleteTarget: VideoItem? = null,
    val poolEpoch: Int = 0,
    val showStatsHud: Boolean = false,
    val showFrameTools: Boolean = false,
    val editingLayout: Boolean = false
) {
    val effectiveSpeed: Float get() = holdSpeed ?: playbackSpeed
    val abLabel: String? get() = when { abPointA != null && abPointB != null -> "A-B ON"; abPointA != null -> "Set B"; else -> null }
    val sleepMinutesLeft: Int? get() = sleepEndAtMs?.let { ((it - System.currentTimeMillis()) / 60_000L).toInt().coerceAtLeast(1) }
}

class PlayerViewModel : ViewModel() {
    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    val queue: SnapshotStateList<VideoItem> = mutableStateListOf()
    private val keyAliases = HashMap<String, String>()
    private var justRenamedPath: String? = null
    private var pauseBurstJob: Job? = null
    private var seekFeedbackJob: Job? = null
    private var lastRequestId: Int = 0

    fun isBoundTo(request: FeedLaunchRequest): Boolean = System.identityHashCode(request) == lastRequestId

    fun bindSession(request: FeedLaunchRequest) {
        val id = System.identityHashCode(request)
        if (id == lastRequestId) return
        lastRequestId = id
        queue.clear(); queue.addAll(request.videos)
        keyAliases.clear(); justRenamedPath = null
        _state.update { PlayerUiState(activeSort = request.sortOption, sortDesc = request.sortDescending, uiHidden = it.uiHidden) }
    }

    fun stableKeyFor(path: String): String = keyAliases[path] ?: path

    fun registerInPlaceRename(oldPath: String, newPath: String) {
        keyAliases[newPath] = keyAliases[oldPath] ?: oldPath
        justRenamedPath = newPath
    }

    fun consumeRenamedPath(path: String): Boolean = (justRenamedPath == path).also { if (it) justRenamedPath = null }

    fun updateRatingInQueue(path: String, stars: Int) {
        val idx = queue.indexOfFirst { it.path == path }
        if (idx >= 0) queue[idx] = queue[idx].copy(rating = stars)
    }

    fun replaceQueue(reordered: List<VideoItem>, sort: SortOption, desc: Boolean) {
        queue.clear(); queue.addAll(reordered)
        _state.update { it.copy(activeSort = sort, sortDesc = desc, poolEpoch = it.poolEpoch + 1) }
    }

    fun update(block: (PlayerUiState) -> PlayerUiState) { _state.update(block) }

    fun resetForNewClip() {
        _state.update { it.copy(isPaused = false, holdSpeed = null, subtitleText = "", scrubbingPosMs = null, horizontalScrubOriginMs = null, scrubFineMode = false, abPointA = null, abPointB = null, isSkippingSilence = false, previewBitmap = null, sponsorSegments = emptyList(), showFrameTools = false) }
    }

    fun togglePlayPause() {
        var nowPlaying = false
        _state.update { cur -> val nextPaused = !cur.isPaused; nowPlaying = !nextPaused; cur.copy(isPaused = nextPaused, pauseBurstVisible = !nextPaused) }
        pauseBurstJob?.cancel()
        if (nowPlaying) pauseBurstJob = viewModelScope.launch { delay(280L); _state.update { it.copy(pauseBurstVisible = false) } }
    }

    fun flashSeekDelta(deltaSec: Int) {
        _state.update { it.copy(seekFeedbackSec = deltaSec) }
        seekFeedbackJob?.cancel()
        seekFeedbackJob = viewModelScope.launch { delay(650L); _state.update { it.copy(seekFeedbackSec = null) } }
    }

    fun cycleAbRepeat(currentPosMs: Long) {
        _state.update { s ->
            val a = s.abPointA
            when {
                a == null -> s.copy(abPointA = currentPosMs)
                s.abPointB == null -> if (currentPosMs > a + 300L) s.copy(abPointB = currentPosMs) else s.copy(abPointA = null)
                else -> s.copy(abPointA = null, abPointB = null)
            }
        }
    }

    fun bumpPool() { _state.update { it.copy(poolEpoch = it.poolEpoch + 1) } }
    fun dismissModals() { _state.update { it.copy(activeModal = FeedModal.NONE, renameTarget = null, deleteTarget = null) } }
}
