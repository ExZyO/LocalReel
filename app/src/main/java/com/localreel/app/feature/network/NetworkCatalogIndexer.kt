package com.localreel.app.feature.network

import android.content.Context
import com.localreel.app.feature.search.CatalogWriteEntry
import com.localreel.app.feature.search.MediaSearchHitTable
import com.localreel.app.feature.search.MmapCatalogStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

enum class NetworkSortMode(val label: String) {
    NAME_ASC("Name (A → Z)"),
    NAME_DESC("Name (Z → A)"),
    DATE_NEW("Date (Newest)"),
    DATE_OLD("Date (Oldest)"),
    SIZE_LARGE("Size (Largest)"),
    SIZE_SMALL("Size (Smallest)")
}

data class NetworkIndexState(
    val serverId: String = "",
    val isIndexing: Boolean = false,
    val indexedCount: Int = 0,
    val foldersScanned: Int = 0,
    val ready: Boolean = false,
    val rateLimited: Boolean = false,
    val builtAtMs: Long = 0L
)

/**
 * Politely crawls a WebDAV (e.g. TorBox) or SMB share in the background on [Dispatchers.IO]
 * and persists its directory tree into a zero-heap [MmapCatalogStore] for instant NEON search.
 *
 * Strictly zero main-thread disk I/O, paced WebDAV requests to avoid HTTP 429 rate limits,
 * and automatic backoff + partial-progress save if a server rate-limits mid-crawl.
 */
object NetworkCatalogIndexer {

    private const val MAX_FOLDERS = 2_000
    private const val MAX_ENTRIES = 120_000
    private const val MAX_DEPTH = 8
    private const val WEBDAV_PACE_MS = 180L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val stores = ConcurrentHashMap<String, MmapCatalogStore>()
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val states = ConcurrentHashMap<String, MutableStateFlow<NetworkIndexState>>()

    private fun cacheDir(context: Context): File = File(context.applicationContext.cacheDir, "net_catalogs")

    fun stateFlow(serverId: String): StateFlow<NetworkIndexState> =
        states.computeIfAbsent(serverId) { MutableStateFlow(NetworkIndexState(serverId = serverId)) }.asStateFlow()

    /** Pure O(1) RAM lookup safe to call during Compose composition (zero disk I/O). */
    fun getLoadedStore(serverId: String): MmapCatalogStore? = stores[serverId]

    /** Opens existing catalog strictly on [Dispatchers.IO]. */
    suspend fun getOrOpenStore(context: Context, serverId: String): MmapCatalogStore? {
        stores[serverId]?.let { return it }
        return withContext(Dispatchers.IO) {
            stores[serverId]?.let { return@withContext it }
            val opened = MmapCatalogStore.openReadOnly(cacheDir(context), safeKey(serverId)) ?: return@withContext null
            stores[serverId] = opened
            val flow = states.computeIfAbsent(serverId) { MutableStateFlow(NetworkIndexState(serverId = serverId)) }
            if (!flow.value.isIndexing) {
                flow.value = NetworkIndexState(
                    serverId = serverId,
                    isIndexing = false,
                    indexedCount = opened.entryCount,
                    ready = true,
                    rateLimited = false,
                    builtAtMs = opened.builtAtMs
                )
            }
            opened
        }
    }

    /**
     * Loads any cached on-disk catalog on [Dispatchers.IO], and if absent (or [forceReindex])
     * runs a polite rate-limit-aware background crawl. Safe to call from main thread (zero blocking).
     */
    fun ensureIndexed(context: Context, server: NetworkServer, forceReindex: Boolean = false) {
        val appCtx = context.applicationContext
        if (!forceReindex && activeJobs[server.id]?.isActive == true) return
        if (forceReindex) activeJobs[server.id]?.cancel()

        val flow = states.computeIfAbsent(server.id) { MutableStateFlow(NetworkIndexState(serverId = server.id)) }
        activeJobs[server.id] = scope.launch {
            val dir = cacheDir(appCtx)
            val key = safeKey(server.id)
            if (!forceReindex) {
                val existing = getOrOpenStore(appCtx, server.id)
                if (existing != null && existing.entryCount > 0) return@launch
            }

            // Give the user's initial live root folder fetch a brief head-start before background crawling
            if (!forceReindex) delay(450L)

            flow.value = flow.value.copy(serverId = server.id, isIndexing = true, foldersScanned = 0, rateLimited = false)
            val collected = ArrayList<CatalogWriteEntry>(512)
            val visited = HashSet<String>()
            val queue = ArrayDeque<Pair<String, Int>>()
            queue.addLast("" to 0)
            var foldersDone = 0
            var rateLimitHits = 0
            var hitRateLimitStop = false
            val isWebDav = server.protocol == NetworkProtocol.WEBDAV

            try {
                while (queue.isNotEmpty() && collected.size < MAX_ENTRIES && foldersDone < MAX_FOLDERS) {
                    val (rel, depth) = queue.removeFirst()
                    if (depth > MAX_DEPTH || !visited.add(rel)) continue

                    if (isWebDav && foldersDone > 0) delay(WEBDAV_PACE_MS)

                    val res = NetworkMediaClient.listDirectory(server, rel, forceRefresh = forceReindex && rel.isEmpty())
                    val err = res.exceptionOrNull()
                    if (err is WebDavRateLimitException) {
                        rateLimitHits++
                        if (rateLimitHits >= 3) {
                            hitRateLimitStop = true
                            break
                        }
                        delay(((err.retryAfterSec + rateLimitHits * 2).coerceIn(2, 10)) * 1000L)
                        visited.remove(rel)
                        queue.addFirst(rel to depth)
                        continue
                    }

                    val listing = res.getOrNull() ?: continue
                    rateLimitHits = 0
                    for (f in listing.folders) {
                        if (collected.size < MAX_ENTRIES) {
                            collected.add(CatalogWriteEntry(f.relativePath, f.name, true, 0L, f.lastModified))
                            if (depth + 1 <= MAX_DEPTH) queue.addLast(f.relativePath to (depth + 1))
                        }
                    }
                    for (v in listing.videos) {
                        if (collected.size < MAX_ENTRIES) {
                            val vidRel = NetworkServerStore.parsePath(v.path)?.relativePath ?: v.name
                            collected.add(CatalogWriteEntry(vidRel, v.name, false, v.sizeBytes, v.lastModified))
                        }
                    }
                    foldersDone++
                    if (foldersDone == 1 || foldersDone % 3 == 0) {
                        flow.value = flow.value.copy(indexedCount = collected.size, foldersScanned = foldersDone)
                    }
                }

                // Always commit what was indexed (even if paused early due to TorBox 429)
                if (collected.isNotEmpty() && MmapCatalogStore.writeAtomically(dir, key, collected)) {
                    val reopened = MmapCatalogStore.openReadOnly(dir, key)
                    if (reopened != null) {
                        stores.put(server.id, reopened)?.close()
                        flow.value = NetworkIndexState(
                            serverId = server.id,
                            isIndexing = false,
                            indexedCount = reopened.entryCount,
                            foldersScanned = foldersDone,
                            ready = true,
                            rateLimited = hitRateLimitStop,
                            builtAtMs = reopened.builtAtMs
                        )
                        return@launch
                    }
                }
                flow.value = flow.value.copy(isIndexing = false, indexedCount = collected.size, foldersScanned = foldersDone, rateLimited = hitRateLimitStop)
            } catch (e: CancellationException) {
                flow.value = flow.value.copy(isIndexing = false)
                throw e
            } catch (_: Throwable) {
                flow.value = flow.value.copy(isIndexing = false, rateLimited = hitRateLimitStop)
            }
        }
    }

    fun searchSortedIndices(store: MmapCatalogStore, query: String, sort: NetworkSortMode): Pair<IntArray, Int> {
        val table: MediaSearchHitTable = store.search(query)
        val count = table.size
        val indices = IntArray(count) { table.entryIndices[it] }
        if (count <= 1) return indices to table.totalMatchCount

        val boxed = Array(count) { indices[it] }
        val nameCache = if (sort == NetworkSortMode.NAME_ASC || sort == NetworkSortMode.NAME_DESC) HashMap<Int, String>(count) else null
        fun nameOf(idx: Int): String = nameCache?.getOrPut(idx) {
            store.decodeEntry(idx)?.name?.lowercase().orEmpty()
        } ?: ""

        val cmp = Comparator<Int> { a, b ->
            val da = store.isDir(a); val db = store.isDir(b)
            if (da != db) return@Comparator if (da) -1 else 1
            when (sort) {
                NetworkSortMode.NAME_ASC -> nameOf(a).compareTo(nameOf(b))
                NetworkSortMode.NAME_DESC -> nameOf(b).compareTo(nameOf(a))
                NetworkSortMode.DATE_NEW -> store.lastModified(b).compareTo(store.lastModified(a))
                NetworkSortMode.DATE_OLD -> store.lastModified(a).compareTo(store.lastModified(b))
                NetworkSortMode.SIZE_LARGE -> store.sizeBytes(b).compareTo(store.sizeBytes(a))
                NetworkSortMode.SIZE_SMALL -> store.sizeBytes(a).compareTo(store.sizeBytes(b))
            }
        }
        boxed.sortWith(cmp)
        for (i in 0 until count) indices[i] = boxed[i]
        return indices to table.totalMatchCount
    }

    fun clearServer(context: Context, serverId: String) {
        val appCtx = context.applicationContext
        activeJobs.remove(serverId)?.cancel()
        stores.remove(serverId)?.close()
        states.remove(serverId)
        scope.launch {
            val dir = cacheDir(appCtx)
            val key = safeKey(serverId)
            File(dir, "catalog_${key}_v1.bin").delete()
            File(dir, "catalog_${key}_v1.idx").delete()
        }
    }

    fun closeAllOpenStores() {
        val copy = stores.keys.toList()
        for (k in copy) stores.remove(k)?.close()
    }

    private fun safeKey(id: String): String = id.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "default" }
}
