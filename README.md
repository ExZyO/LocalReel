# LocalReel v2.0

Offline-first Android video & media player combining **Poweramp's library + 32-bit float DSP/EQ**, **MX Player's gesture controls, quick bar, landscape & background play**, and **TikTok-style instant vertical swiping**.

## Key Features (v2.0)
- **Hold & Smooth Frame-by-Frame Scrubbing:** Drag or hold horizontally anywhere on screen for smooth seeking; slow drags or sliding down locks into exact frame-by-frame precision (`SeekParameters.EXACT`), plus `-1f` / `+1f` frame-step buttons when paused.
- **Background Play (Foreground Service + MediaSession):** Tap Background Play to keep audio playing when closing the app or turning off the screen, complete with lock-screen & notification controls and a Poweramp-style mini-player bar.
- **In-App GitHub Updater & Build Monitor:** Check live GitHub Actions build status, inspect "What's New" release notes, and download & install new APKs straight inside the app.
- **Proper Landscape Mode + Rotate / Lock Rotation / Touch Lock:** Adaptive widescreen HUD with display-cutout safe padding, one-tap Portrait/Landscape switch, orientation lock, and MX-style screen touch lock.
- **Poweramp Library & 32-Bit Float 10-Band EQ/DSP:** Library categories, Grid/List + View Options sheet, Bookmarks, Resume Playback, and a zero-allocation 32-bit float DSP engine (10-band biquad EQ, Bass/Treble shelves, Stereo Expand, Auto-Level AGC, Night Mode compressor, and soft-clipping 200% boost).
- **MX Player Quick Bar:** HW/SW FFmpeg decoder toggle, 0.25x–4.0x speed bar, A–B Repeat, Sleep Timer, Mirror flip, Fit/Fill/Stretch, Audio/Subtitles, Media Info, and sticky TikTok 2-finger Clear Display.
