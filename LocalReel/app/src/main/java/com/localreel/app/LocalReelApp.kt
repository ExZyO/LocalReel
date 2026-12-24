package com.localreel.app

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.video.VideoFrameDecoder
import com.localreel.app.data.db.LocalReelDatabase
import com.localreel.app.data.prefs.AppPrefs
import com.localreel.app.data.scanner.VideoRepository
import com.localreel.app.data.scanner.VideoScanner
import java.io.File

class LocalReelApp : Application(), SingletonImageLoader.Factory {

    val prefs: AppPrefs by lazy { AppPrefs(this) }
    val database: LocalReelDatabase by lazy { LocalReelDatabase.get(this) }
    val repository: VideoRepository by lazy {
        VideoRepository(
            context = this,
            dao = database.videoDao(),
            scanner = VideoScanner(database.videoDao())
        )
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(VideoFrameDecoder.Factory())
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.18)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(context.cacheDir, "video_thumbs"))
                    .maxSizeBytes(150L * 1024L * 1024L)
                    .build()
            }
            .build()
    }
}
