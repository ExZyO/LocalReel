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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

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
    val builtAtMs: Long = 0L
)

/**
 * Crawls a WebDAV (e.g. TorBox) or SMB share in the background and persists its entire directory tree
 * into a zero-heap [MmapCatalogStore] for instant ARM64 NEON SIMD search.
 */
object NetworkCatalogIndexer {

    private const val MAX_FOLDERS = 2_500
    private const val MAX_ENTRIES = 120_000
    private const val MAX_DEPTH = 10

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val stores = ConcurrentHashMap<String, MmapCatalogStore>()
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val states = ConcurrentHashMap<String, MutableStateFlow<NetworkIndexState>>()

    private fun cacheDir(context: Context): File = File(context.applicationContext.cacheDir, "net_catalogs")

    fun stateFlow(serverId: String): StateFlow<NetworkIndexState> =
        states.computeIfAbsent(serverId) { MutableStateFlow(NetworkIndexState(serverId = serverId)) }.asStateFlow()

    fun getStore(context: Context, serverId: String): MmapCatalogStore? {
        stores[serverId]?.let { return it }
        val opened = MmapCatalogStore.openReadOnly(cacheDir(context), safeKey(serverId)) ?: return null
        stores[serverId] = opened
        val flow = states.computeIfAbsent(serverId) { MutableStateFlow(NetworkIndexState(serverId = serverId)) }
        if (!flow.value.isIndexing) {
            flow.value = NetworkIndexState(
                serverId = serverId,
                isIndexing = false,
                indexedCount = opened.entryCount,
                ready = true,
                builtAtMs = opened.builtAtMs
            )
        }
        return opened
    }

    fun ensureIndexed(context: Context, server: NetworkServer, forceReindex: Boolean = false) {
        val dir = cacheDir(context)
        val key = safeKey(server.id)
        if (!forceReindex) {
            val existing = getStore(context, server.id)
            if (existing != null && existing.entryCount > 0) return
            if (activeJobs[server.id]?.isActive == true) return
        } else {
            activeJobs[server.id]?.cancel()
        }

        val flow = states.computeIfAbsent(server.id) { MutableStateFlow(NetworkIndexState(serverId = server.id)) }
        activeJobs[server.id] = scope.launch {
            flow.value = flow.value.copy(serverId = server.id, isIndexing = true, foldersScanned = 0)
            val collected = Collections.synchronizedList(ArrayList<CatalogWriteEntry>(512))
            val visited = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
            val foldersDone = AtomicInteger(0)
            val sem = Semaphore(if (server.protocol == NetworkProtocol.WEBDAV) 4 else 2)

            try {
                suspend fun walkLevel(paths: List<String>, depth: Int) {
                    if (depth > MAX_DEPTH || paths.isEmpty()) return
                    val nextLevel = Collections.synchronizedList(ArrayList<String>())
                    coroutineScope {
                        paths.map { rel ->
                            async {
                                if (collected.size >= MAX_ENTRIES || foldersDone.get() >= MAX_FOLDERS) return@async
                                if (!visited.add(rel)) return@async
                                val res = sem.withPermit {
                                    NetworkMediaClient.listDirectory(server, rel, forceRefresh = forceReindex && rel.isEmpty())
                                }
                                val listing = res.getOrNull() ?: return@async
                                for (f in listing.folders) {
                                    if (collected.size < MAX_ENTRIES) {
                                        collected.add(CatalogWriteEntry(f.relativePath, f.name, true, 0L, f.lastModified))
                                        nextLevel.add(f.relativePath)
                                    }
                                }
                                for (v in listing.videos) {
                                    if (collected.size < MAX_ENTRIES) {
                                        val vidRel = NetworkServerStore.parsePath(v.path)?.relativePath ?: v.name
                                        collected.add(CatalogWriteEntry(vidRel, v.name, false, v.sizeBytes, v.lastModified))
                                    }
                                }
                                val done = foldersDone.incrementAndGet()
                                if (done == 1 || done % 3 == 0) {
                                    flow.value = flow.value.copy(indexedCount = collected.size, foldersScanned = done)
                                }
                            }
                        }.awaitAll()
                    }
                    if (nextLevel.isNotEmpty() && collected.size < MAX_ENTRIES && foldersDone.get() < MAX_FOLDERS) {
                        walkLevel(nextLevel.toList(), depth + 1)
                    }
                }

                walkLevel(listOf(""), 0)
                val snapshot = synchronized(collected) { collected.toList() }
                if (snapshot.isNotEmpty() && MmapCatalogStore.writeAtomically(dir, key, snapshot)) {
                    val reopened = MmapCatalogStore.openReadOnly(dir, key)
                    if (reopened != null) {
                        stores.put(server.id, reopened)?.close()
                        flow.value = NetworkIndexState(
                            serverId = server.id,
                            isIndexing = false,
                            indexedCount = reopened.entryCount,
                            foldersScanned = foldersDone.get(),
                            ready = true,
                            builtAtMs = reopened.builtAtMs
                        )
                        return@launch
                    }
                }
                flow.value = flow.value.copy(isIndexing = false, indexedCount = snapshot.size, foldersScanned = foldersDone.get())
            } catch (e: CancellationException) {
                flow.value = flow.value.copy(isIndexing = false)
                throw e
            } catch (_: Throwable) {
                flow.value = flow.value.copy(isIndexing = false)
            }
        }
    }

    fun searchSortedIndices(store: MmapCatalogStore, query: String, sort: NetworkSortMode): Pair<IntArray, Int> {
        val table: MediaSearchHitTable = store.search(query)
        val count = table.size
        val indices = IntArray(count) { table.entryIndices[it] }
        if (count <= 1) return indices to table.totalMatchCount

        // Sort flat IntArray directly using primitive metadata arrays (lazy name decode only for NAME sorts).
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
        activeJobs.remove(serverId)?.cancel()
        stores.remove(serverId)?.close()
        states.remove(serverId)
        val dir = cacheDir(context)
        val key = safeKey(serverId)
        File(dir, "catalog_${key}_v1.bin").delete()
        File(dir, "catalog_${key}_v1.idx").delete()
    }

    fun closeAllOpenStores() {
        val copy = stores.keys.toList()
        for (k in copy) stores.remove(k)?.close()
    }

    private fun safeKey(id: String): String = id.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "default" }
}
