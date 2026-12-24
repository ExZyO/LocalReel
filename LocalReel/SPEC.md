# LocalReel — Architecture & Android Optimization Specification

## Core Features
- **Direct Folder Scanning:** Recursive filesystem scanning (`java.io.File.walkTopDown()`) of user-selected root folders via `MANAGE_EXTERNAL_STORAGE` without slow SAF wrappers.
- **File-Manager Grid Browser:** Poweramp-inspired adaptive card grid with folder navigation, 1-tap Flatten (All Subfolders) toggle, right-edge A–Z fast scroller, floating action pill, live search, and multi-select batch delete.
- **Sorting & Custom Order:** Modified Time (Newest/Oldest), Name (A–Z / Z–A), Size, Duration, Shuffle (seeded), and persisted Custom Order.
- **Instant File Management:** In-place Rename and Delete from both the browser and the vertical video feed, keeping disk, Room DB, UI state, and Android MediaStore synchronized.
- **Vertical TikTok Feed:** Full-screen `VerticalPager` honoring the active sort/custom/shuffle order with preloaded adjacent clips, tap pause/play, double-tap ±10s seek, hold-for-2x speed, Fit/Fill toggle, and in-feed Rename/Delete/Sort.

## Optimization Standards
- **Adaptive Layouts & Config Continuity:** Edge-to-edge insets, dynamic grid column sizing from container width (`>= 2` columns on phones, scaling on landscape/tablets), and `configChanges` handling so rotation preserves decoders and playback position.
- **120Hz Compose Performance:** `@Immutable` UI models, `ImmutableList`/`ImmutableSet`, stable keys + `contentType` on lazy items, off-main-thread formatting/sorting, and snapshot-scoped recompositions.
- **Hardware Decoder & Memory Discipline:** Strict 3-player `ExoPlayer` pool (`prev`, `current`, `next`) with recycled instances, `TextureView` to avoid `SurfaceView` Z-order flicker during vertical flings, local-storage `DefaultLoadControl` tuning, hardware-first decoding with NextLib FFmpeg fallback, and full release on `ON_STOP`.
- **Offline & Bounded Caching:** Zero `INTERNET` permission. Coil 3 memory cache capped at 18% heap, 150 MB LRU disk cache, downsampled video frame thumbnails keyed by `path + lastModified + size`. Room SQLite in WAL mode with incremental diff scanning.
- **Modularity & Release Shrinking:** Cohesive Kotlin files kept `<= 300` lines each, shared utilities/dialogs with zero duplication, R8 full mode, resource shrinking, and ABI splits.
