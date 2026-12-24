# LocalReel v3.0

Offline-first Android local video & audio player combining **Poweramp's library + 32-bit float DSP/AutoEQ**, **MX Player's gesture controls, quick bar, landscape, PiP & background play**, and **TikTok-style instant vertical swiping**.

## What's New in v3.0
- **Live Scrub Frame Preview & Audio Waveform Seekbar:** Hovering or dragging the seekbar shows a live decoded video frame preview above your thumb; audio files render an interactive 64-bar amplitude waveform seekbar.
- **Picture-in-Picture (PiP):** One-tap floating window with Previous / Play-Pause / Next system controls and automatic PiP on Android 12+.
- **Instant Clip Trimmer, Frame-Grab Screenshot & Animated GIF Export:** 1-tap lossless PNG frame capture, zero-reencode MP4 keyframe trimming, and pure-Kotlin GIF89a export with instant Share.
- **Undo-Delete Trash Bin (7-Day Recycle):** Soft-delete moves files atomically to `.localreel_trash` with an instant **Undo** snackbar and 7-day auto-purge.
- **AutoEQ Headphone Database & Per-Device Output Profiles:** 28 built-in AutoEQ headphone curves plus automatic DSP profile switching for Speaker, Bluetooth, Wired, and USB DAC.
- **Biometric Private Vault:** Fingerprint/Face/PIN-locked hidden vault (`.localreel_vault` + `.nomedia`) that stays hidden from Android Gallery and auto-relocks on background.
- **Smart Auto-Skip Silence & Embedded Chapter Markers:** Real-time 32-bit float RMS silence skipping (auto 2.5x over dead air) plus MKV/MP4 chapter parsing with scrubber tick marks and 1-tap chapter jumping.
