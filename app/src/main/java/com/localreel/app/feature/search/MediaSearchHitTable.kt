package com.localreel.app.feature.search

/**
 * Flat primitive-array hit table holding up to [MAX_STORED_HITS] matched catalog entries
 * with zero per-hit object allocations. Decoded strings are materialized lazily on row render.
 */
class MediaSearchHitTable(
    initialCapacity: Int = 256,
    val maxStoredHits: Int = MAX_STORED_HITS
) {
    private var capacity: Int = initialCapacity.coerceIn(16, maxStoredHits.coerceAtLeast(16))
    var entryIndices: IntArray = IntArray(capacity)
        private set
    var matchStarts: IntArray = IntArray(capacity)
        private set
    var matchEnds: IntArray = IntArray(capacity)
        private set
    var flags: IntArray = IntArray(capacity)
        private set

    var size: Int = 0
        private set

    /** Exact count of all matches found, even past [maxStoredHits]. */
    var totalMatchCount: Int = 0
        private set

    val isTruncated: Boolean get() = totalMatchCount > size

    fun addHit(entryIndex: Int, matchStart: Int, matchEnd: Int, isFolder: Boolean): Boolean {
        totalMatchCount++
        if (size >= maxStoredHits) return false
        ensureCapacity(size + 1)
        val i = size
        entryIndices[i] = entryIndex
        matchStarts[i] = matchStart
        matchEnds[i] = matchEnd
        flags[i] = if (isFolder) FLAG_IS_FOLDER else 0
        size = i + 1
        return true
    }

    fun addOverflowCount(extra: Int) {
        if (extra > 0) totalMatchCount += extra
    }

    fun isFolderAt(index: Int): Boolean = (flags[index] and FLAG_IS_FOLDER) != 0

    fun snapshotCopy(): MediaSearchHitTable {
        val snap = MediaSearchHitTable(size.coerceAtLeast(16), maxStoredHits)
        if (size > 0) {
            System.arraycopy(entryIndices, 0, snap.entryIndices, 0, size)
            System.arraycopy(matchStarts, 0, snap.matchStarts, 0, size)
            System.arraycopy(matchEnds, 0, snap.matchEnds, 0, size)
            System.arraycopy(flags, 0, snap.flags, 0, size)
            snap.size = size
        }
        snap.totalMatchCount = totalMatchCount
        return snap
    }

    private fun ensureCapacity(needed: Int) {
        if (needed <= capacity) return
        val grown = minOf(maxStoredHits.coerceAtLeast(needed), maxOf(capacity * 2, needed))
        entryIndices = entryIndices.copyOf(grown)
        matchStarts = matchStarts.copyOf(grown)
        matchEnds = matchEnds.copyOf(grown)
        flags = flags.copyOf(grown)
        capacity = grown
    }

    companion object {
        const val MAX_STORED_HITS = 100_000
        const val FLAG_IS_FOLDER = 1
    }
}
