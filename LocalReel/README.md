# LocalReel

Fast, offline Android local video browser and TikTok-style vertical player built with Kotlin, Jetpack Compose, Media3 (ExoPlayer), NextLib (FFmpeg fallback), Coil 3, and Room (WAL).

## Build APK with GitHub Actions
1. Create a new GitHub repository and upload all files from this archive to the repo root (preserving `.github/workflows/build-apk.yml`).
2. Open the **Actions** tab on GitHub -> **Build LocalReel APK**.
3. Download the built artifact when green:
   - `LocalReel-Release-APKs`: R8-optimized `arm64-v8a`, `armeabi-v7a`, and `universal` APKs ready to install.
   - `LocalReel-Debug-APK`: Debug APK.
