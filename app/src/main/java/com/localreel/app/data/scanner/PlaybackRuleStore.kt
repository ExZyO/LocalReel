package com.localreel.app.data.scanner

import androidx.compose.runtime.Immutable
import com.localreel.app.core.model.LibraryCategory
import com.localreel.app.data.db.PlaybackRuleDao
import com.localreel.app.data.db.PlaybackRuleEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Immutable
data class EffectivePlaybackRule(
    val startFromBeginning: Boolean,
    val clipStartMs: Long?,
    val clipEndMs: Long?
) {
    val hasCustomWindow: Boolean get() = (clipStartMs != null && clipStartMs > 0L) || clipEndMs != null
}

class PlaybackRuleStore(
    private val dao: PlaybackRuleDao,
    scope: CoroutineScope
) {
    private val _rules = MutableStateFlow<Map<String, PlaybackRuleEntity>>(emptyMap())
    val rules: StateFlow<Map<String, PlaybackRuleEntity>> = _rules.asStateFlow()

    init {
        scope.launch {
            dao.observeAll().collect { list ->
                _rules.value = list.associateBy { it.targetKey }
            }
        }
    }

    fun getDirectRule(targetKey: String): PlaybackRuleEntity? = _rules.value[targetKey]

    /**
     * Resolves playback rules in priority order (most specific wins per field):
     * Video Rule -> Nearest Folder Rule (parent..ancestors) -> Category/Playlist Rule -> Global Default.
     */
    fun resolveEffective(
        videoPath: String,
        category: LibraryCategory?,
        globalStartFromBeginning: Boolean,
        playlistId: Long? = null
    ): EffectivePlaybackRule = resolveFromMap(_rules.value, videoPath, category, globalStartFromBeginning, playlistId)

    suspend fun saveRule(
        targetKey: String,
        targetType: String,
        startFromBeginning: Int,
        clipStartMs: Long?,
        clipEndMs: Long?
    ) = withContext(Dispatchers.IO) {
        val entity = PlaybackRuleEntity(
            targetKey = targetKey,
            targetType = targetType,
            startFromBeginning = startFromBeginning,
            clipStartMs = clipStartMs?.coerceAtLeast(0L) ?: PlaybackRuleEntity.UNSET_MS,
            clipEndMs = clipEndMs?.takeIf { it > 0L } ?: PlaybackRuleEntity.UNSET_MS
        )
        if (entity.isEmpty()) dao.deleteByKey(targetKey) else dao.upsert(entity)
    }

    suspend fun saveBatchVideoRules(
        videoPaths: Collection<String>,
        startFromBeginning: Int,
        clipStartMs: Long?,
        clipEndMs: Long?
    ) = withContext(Dispatchers.IO) {
        if (videoPaths.isEmpty()) return@withContext
        val startMs = clipStartMs?.coerceAtLeast(0L) ?: PlaybackRuleEntity.UNSET_MS
        val endMs = clipEndMs?.takeIf { it > 0L } ?: PlaybackRuleEntity.UNSET_MS
        if (startFromBeginning == PlaybackRuleEntity.INHERIT && startMs < 0L && endMs < 0L) {
            dao.deleteByKeys(videoPaths.map { PlaybackRuleEntity.videoKey(it) })
        } else {
            dao.upsertAll(
                videoPaths.map { path ->
                    PlaybackRuleEntity(
                        targetKey = PlaybackRuleEntity.videoKey(path),
                        targetType = PlaybackRuleEntity.TYPE_VIDEO,
                        startFromBeginning = startFromBeginning,
                        clipStartMs = startMs,
                        clipEndMs = endMs
                    )
                }
            )
        }
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) { dao.deleteAll() }

    suspend fun remapVideoPath(oldPath: String, newPath: String) = withContext(Dispatchers.IO) {
        val oldKey = PlaybackRuleEntity.videoKey(oldPath)
        val existing = _rules.value[oldKey] ?: return@withContext
        dao.deleteByKey(oldKey)
        dao.upsert(existing.copy(targetKey = PlaybackRuleEntity.videoKey(newPath)))
    }

    suspend fun remapFolderPath(oldPath: String, newPath: String) = withContext(Dispatchers.IO) {
        val prefix = "$oldPath${File.separator}"
        val snapshot = dao.getAllSnapshot()
        for (rule in snapshot) {
            val rawPath = rule.targetKey.substringAfter(':', "")
            if (rawPath == oldPath || rawPath.startsWith(prefix)) {
                val updatedPath = if (rawPath == oldPath) newPath else newPath + rawPath.removePrefix(oldPath)
                dao.deleteByKey(rule.targetKey)
                dao.upsert(rule.copy(targetKey = "${rule.targetType}:$updatedPath"))
            }
        }
    }

    companion object {
        fun resolveFromMap(
            map: Map<String, PlaybackRuleEntity>,
            videoPath: String,
            category: LibraryCategory?,
            globalStartFromBeginning: Boolean,
            playlistId: Long? = null
        ): EffectivePlaybackRule {
            val chain = ArrayList<PlaybackRuleEntity>(6)
            map[PlaybackRuleEntity.videoKey(videoPath)]?.let { chain += it }
            if (!videoPath.startsWith("content://") && !videoPath.startsWith("yt://") && !videoPath.startsWith("yta://")) {
                var dir: File? = File(videoPath).parentFile
                var guard = 0
                while (dir != null && guard++ < 16) {
                    map[PlaybackRuleEntity.folderKey(dir.absolutePath)]?.let { chain += it }
                    dir = dir.parentFile
                }
            }
            if (playlistId != null) map[PlaybackRuleEntity.playlistKey(playlistId)]?.let { chain += it }
            if (category != null) map[PlaybackRuleEntity.categoryKey(category.name)]?.let { chain += it }

            val startMode = chain.firstOrNull { it.startFromBeginning != PlaybackRuleEntity.INHERIT }?.startFromBeginning
            val startFromBeginning = when (startMode) {
                PlaybackRuleEntity.FROM_BEGINNING -> true
                PlaybackRuleEntity.RESUME -> false
                else -> globalStartFromBeginning
            }
            val clipStart = chain.firstOrNull { it.clipStartMs >= 0L }?.clipStartMs
            val clipEnd = chain.firstOrNull { it.clipEndMs > 0L }?.clipEndMs
            val validEnd = if (clipEnd != null && clipEnd > (clipStart ?: 0L) + 300L) clipEnd else null
            return EffectivePlaybackRule(startFromBeginning, clipStart, validEnd)
        }
    }
}
