# LocalReel — Architecture & Android Optimization Specification

## Core Features
- **Direct Folder Scanning:** Recursive filesystem scanning (`java.io.File.walkTopDown()`) via `MANAGE_EXTERNAL_STORAGE`, remembering the last opened directory across app launches.
- **File-Manager Grid Browser:** Poweramp-inspired adaptive card grid with pull-to-refresh, folder/video rename & delete, 1-tap Flatten toggle, right-edge A–Z fast scroller, floating action pill, live search, Share, and multi-select batch delete.
- **Sorting & Custom Order:** Modified Time (Newest/Oldest), Name (A–Z / Z–A), Size, Duration, Shuffle (seeded), and persisted Custom Order.
- **Vertical TikTok Feed:** Full-screen `VerticalPager` with sticky Clear Display + Immersive Mode, tap pause/play, double-tap ±10s seek with spring overlays, hold-for-2x speed, toggleable edge brightness/volume swipes, Fit/Fill toggle, 120Hz expanding scrubber, audio/subtitle tracks, loudness boost, media info, Share, and in-feed Rename/Delete/Sort.

## Optimization Standards
- **Adaptive Layouts & Config Continuity:** Edge-to-edge insets, responsive grid column sizing (`>= 2` columns scaling to landscape/tablets), `FLAG_KEEP_SCREEN_ON` during playback, and `configChanges` handling.
- **120Hz Compose Performance:** `@Immutable` UI models, `ImmutableList`/`ImmutableSet`, stable keys + `contentType` on lazy items, off-main-thread formatting/sorting, and `graphicsLayer` spring animations.
- **Hardware Decoder & Audio Quality:** Strict 3-player `ExoPlayer` pool (`prev`, `current`, `next`), 32-bit float PCM output + NextLib FFmpeg fallback, seamless frame-rate matching, `TextureView` + Coil poster handoff for zero black flash, and strict release on `ON_STOP`.
- **Offline & Bounded Caching:** Zero `INTERNET` permission. Coil 3 memory cache capped at 18% heap, 150 MB LRU disk cache. Room SQLite in WAL mode with incremental diff scanning.
- **Modularity & Release Shrinking:** Cohesive Kotlin files kept `<= 300` lines each, strict DRY, R8 full mode, resource shrinking, and ABI splits.
