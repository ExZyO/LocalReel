# LocalReel

Offline-first Android local video & audio player combining a folder-hierarchy library, instant vertical-feed swiping, rich gesture controls, and a 32-bit float DSP/EQ engine.

## Features
- **Library:** Recursive folder scanning with hierarchy or flattened views, sorting, search, playlists, bookmarks, ratings, and playback rules.
- **Vertical feed player:** TikTok-style swiping between videos, swipe-right to exit, pinch to exit, hold for speed, edge brightness/volume, double-tap seek, PiP, and background play.
- **Scrubbing:** Live frame preview while dragging the seekbar; audio files get a waveform seekbar.
- **Export:** Lossless frame-grab screenshots, keyframe clip trimming, and animated GIF export with instant share.
- **Trash & vault:** Undo-delete trash bin with auto-purge, plus a biometric-locked private vault hidden from the gallery.
- **Audio:** AutoEQ headphone curves, per-device output profiles (speaker, Bluetooth, wired, USB DAC), smart silence skipping, and embedded chapter markers.

## Building
Builds run on GitHub Actions on every push to `main` and publish per-ABI release APKs to GitHub Releases. Release signing is done entirely from GitHub Actions secrets; no keystore or signing password is stored in this repository. The app version is defined once, as `baseVersionName` in `app/build.gradle.kts`.

## Licence
See [LICENSE](LICENSE).
