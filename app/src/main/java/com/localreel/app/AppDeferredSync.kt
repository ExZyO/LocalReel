package com.localreel.app

import com.localreel.app.core.model.AudioRouteState
import com.localreel.app.core.model.AudioRouteType
import com.localreel.app.core.model.DspSettings
import com.localreel.app.core.util.AudioOutputMonitor
import com.localreel.app.data.prefs.AppPrefs
import com.localreel.app.feature.dsp.PerTrackEqStore
import com.localreel.app.feature.player.ReelPlayerPool
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Audio-route + DSP sync, started post-first-frame (MainActivity) or on
 * feed open, whichever first -- never from Application.onCreate, where
 * touching the lazy delegates verified Cast/NextLib/libass/NewPipe/Room
 * classes on the cold path (Neon cold426 run-from-apk).
 *
 * Route state lives here so cold UI never instantiates the monitor
 * (AudioManager.getDevices / AudioPortEventHandler lock) for first frame.
 * Monitor construction runs on IO, off the main thread. Collectors apply
 * DSP only to an already-created pool; a later-created pool resolves
 * fresh DSP in syncWindow, and the route collector's initial emission
 * corrects per-device DSP within frames of start.
 */
class AppDeferredSync(
    private val scope: CoroutineScope,
    private val monitorProvider: () -> AudioOutputMonitor,
    private val prefsProvider: () -> AppPrefs,
    private val trackEqProvider: () -> PerTrackEqStore,
    private val poolIfCreated: () -> ReelPlayerPool?,
    private val currentPath: () -> String?,
    private val resolveDsp: (String?) -> DspSettings
) {
    private val _routeState = MutableStateFlow(AudioRouteState(AudioRouteType.SPEAKER, "Phone Speaker"))
    val routeState: StateFlow<AudioRouteState> = _routeState.asStateFlow()
    private var started = false

    fun ensureStarted() {
        if (started) return
        started = true
        scope.launch {
            val monitor = withContext(Dispatchers.IO) { monitorProvider() }
            monitor.routeState.collect { state ->
                _routeState.value = state
                prefsProvider().onAudioRouteChanged(state)
                poolIfCreated()?.applyActiveDsp(resolveDsp(currentPath()))
            }
        }
        scope.launch { trackEqProvider().assignments.collect { poolIfCreated()?.applyActiveDsp(resolveDsp(currentPath())) } }
        scope.launch { prefsProvider().dspSettings.collect { poolIfCreated()?.applyActiveDsp(resolveDsp(currentPath())) } }
    }
}
