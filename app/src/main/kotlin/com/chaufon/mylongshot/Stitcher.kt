package com.chaufon.mylongshot

import kotlin.math.abs

/** Receives finished rows, in the order the user scrolled through them. */
fun interface RowSink {
    fun row(pixels: IntArray, offset: Int)
}

/** The part of the screen covered by our own floating button. [right] and [bottom] are exclusive. */
data class Mask(val left: Int, val top: Int, val right: Int, val bottom: Int)

/**
 * Joins screen frames taken while the user scrolls by hand. No Android classes, so it runs in unit tests.
 *
 * Each frame is compared with the last frame that was joined. Rows are fingerprinted in narrow column
 * segments, and the shift that most changed segments agree on is the scroll distance. A frame that
 * can't be matched is skipped, never guessed, so the user can scroll back and carry on.
 *
 * The first clear movement fixes the direction. When the user scrolls up, frames are flipped so the
 * same code handles both cases; [reversed] then says that the rows came out bottom first.
 *
 * With a [limit], the image never gets more rows than that. Once it is [full], later frames only clean
 * what is already there. The cut is made in the content, so a fixed bar at that end stays whole.
 */
class Stitcher(private val w: Int, private val h: Int, limit: Int = 0, private val sink: RowSink) {
    enum class Result { JOINED, STILL, LOST }

    /** Fill this with the next frame, then call [add]. A new array may be used after each call. */
    var input = IntArray(w * h)
        private set
    var reversed = false
        private set
    var full = false
        private set

    private val limit = if (limit > 0) maxOf(limit, h) else Int.MAX_VALUE
    private var ref = IntArray(w * h)
    private var hasRef = false
    private var locked = false

    private val usable = w - w / 25 // leaves out the scroll bar at the right edge
    private var refHash = IntArray(SEGMENTS * h)
    private var curHash = IntArray(SEGMENTS * h)
    private val head = IntArray(TABLE)
    private val next = IntArray(SEGMENTS * h)
    private val votes = IntArray(2 * h + 1)

    // Content coordinates: row 0 is the first row of the first frame.
    private var pos = 0
    private var maxPos = 0
    private var fixedStart = h // unmoving rows at the side we scroll away from
    private var fixedEnd = 0 // rows kept back at the side we scroll towards, and added once at the end
    private var tail = IntArray(0)
    private var tailMask: Mask? = null
    private var fixedBar = h // the real fixed bar within the tail

    // Rows not yet sent to the sink, because the floating button may still have to be painted over.
    private val pending = IntArray(2 * h * w)
    private val dirty = BooleanArray(2 * h)
    private var pendingTop = 0
    private var pendingCount = 0

    /** Set [last] for the final frame, which is joined even after a tiny movement. */
    fun add(mask: Mask?, last: Boolean = false): Result {
        if (!hasRef) {
            hash(input, refHash)
            index()
            swapFrames()
            hasRef = true
            return Result.STILL
        }
        if (reversed) flip(input)
        hash(input, curHash)
        val shift = findShift()
        if (shift == null) return Result.LOST
        val needed = if (last || locked) 1 else h / 10
        if (shift != 0 && abs(shift) < needed) return Result.STILL
        if (shift == 0) {
            if (last) {
                if (locked) absorb(mask) else ref = input.also { input = ref }
            }
            return Result.STILL
        }
        val d = if (locked) shift else lock(shift)
        pos += d
        // Blank content just past a fixed bar looks fixed too; later frames reveal the bar's real edge.
        fixedStart = minOf(fixedStart, fixedRows(d, fromStart = true))
        fixedBar = minOf(fixedBar, fixedRows(d, fromStart = false, flipped(mask)))
        absorb(mask)
        swapFrames()
        refHash = curHash.also { curHash = refHash }
        index()
        return Result.JOINED
    }

    fun finish() {
        if (!locked) {
            if (hasRef) for (y in 0 until h) sink.row(ref, y * w)
            return
        }
        flush(pendingTop + pendingCount)
        for (y in 0 until fixedEnd) sink.row(tail, y * w)
    }

    private fun swapFrames() {
        ref = input.also { input = ref }
    }

    private fun lock(shift: Int): Int {
        locked = true
        if (shift < 0) {
            reversed = true
            flip(ref)
            flip(input)
            hash(ref, refHash)
            hash(input, curHash)
        }
        // Keeping back a fifth of the screen also stops small floating buttons in other apps repeating.
        fixedEnd = fixedRows(abs(shift), fromStart = false).coerceIn(h / 5, h * 45 / 100)
        tail = ref.copyOfRange((h - fixedEnd) * w, h * w)
        pendingCount = h - fixedEnd
        System.arraycopy(ref, 0, pending, 0, pendingCount * w)
        return abs(shift)
    }

    private fun flipped(mask: Mask?) =
        if (reversed && mask != null) mask.copy(top = h - mask.bottom, bottom = h - mask.top) else mask

    private fun Mask?.covers(y: Int) = this != null && y >= top && y < bottom

    /** Uses the current frame, which sits at [pos]: cleans old rows, adds new ones, updates the tail. */
    private fun absorb(screenMask: Mask?) {
        val mask = flipped(screenMask)
        if (pos >= maxPos && !full) cleanEdgeFromTail(mask)
        if (pos + h >= limit && !full) {
            full = true
            fixedEnd = minOf(fixedEnd, fixedBar)
            tail = IntArray(fixedEnd * w)
        }
        val end = h - fixedEnd
        if (mask != null || dirty.any { it }) cleanDirtyRows(mask, end)
        cleanPendingEdge(mask, end)
        flush(pos)
        for (y in pendingTop + pendingCount until minOf(pos + end, limit - fixedEnd)) {
            val screenY = y - pos
            val i = y - pendingTop
            System.arraycopy(input, screenY * w, pending, i * w, w)
            dirty[i] = mask.covers(screenY)
            if (dirty[i]) dirtyColumns = mask
            pendingCount++
        }
        if (pos >= maxPos || full) {
            maxPos = maxOf(pos, maxPos)
            System.arraycopy(input, end * w, tail, 0, tail.size)
            tailMask = mask
        }
    }

    /** The same content was in the tail one step ago, when the scroll bar was elsewhere. */
    private fun cleanEdgeFromTail(mask: Mask?) {
        val start = h - fixedEnd
        val moved = pos - maxPos
        cleanEdge(tail, 0, input, start - moved, fixedEnd - fixedBar.coerceAtMost(fixedEnd)) { n ->
            start - moved + n >= fixedStart && !mask.covers(start - moved + n) && !tailMask.covers(start + n)
        }
    }

    private fun cleanPendingEdge(mask: Mask?, end: Int) {
        val first = pendingTop - pos
        cleanEdge(input, first, pending, 0, pendingCount) { n ->
            first + n in fixedStart until end && !mask.covers(first + n) && !dirty[n]
        }
    }

    /**
     * Compares the right edge of two copies of the same [count] rows, [a] and [b], and where they differ
     * puts the copy without the scroll bar in [b]. A bar shows as a step in colour at its own two sides,
     * so the copy with the smaller step is kept. Judging [RUN] rows together keeps this sound on photos.
     * Only pixels that were really on the screen are used.
     */
    private inline fun cleanEdge(
        a: IntArray, aRow: Int, b: IntArray, bRow: Int, count: Int, usableRow: (Int) -> Boolean,
    ) {
        var n = 0
        while (n < count) {
            var size = 0
            var left = w
            var right = -1
            while (n + size < count && size < RUN && usableRow(n + size)) {
                val ai = (aRow + n + size) * w
                val bi = (bRow + n + size) * w
                var differs = false
                for (x in usable until w) if ((a[ai + x] xor b[bi + x]) and 0xFFFFFF != 0) {
                    differs = true
                    if (x < left) left = x
                    if (x > right) right = x
                }
                if (!differs) break
                size++
            }
            if (size > 0 && step(a, aRow + n, size, left, right) < step(b, bRow + n, size, left, right)) {
                for (k in n until n + size) {
                    System.arraycopy(a, (aRow + k) * w + left, b, (bRow + k) * w + left, right - left + 1)
                }
            }
            n += maxOf(size, 1)
        }
    }

    private fun step(px: IntArray, row: Int, rows: Int, left: Int, right: Int): Long {
        var sum = 0L
        for (y in row until row + rows) {
            sum += difference(px[y * w + left], px[y * w + left - 1])
            if (right < w - 1) sum += difference(px[y * w + right], px[y * w + right + 1])
        }
        return sum
    }

    private fun difference(p: Int, q: Int) =
        abs((p and 0xFF) - (q and 0xFF)) + abs((p shr 8 and 0xFF) - (q shr 8 and 0xFF)) +
            abs((p shr 16 and 0xFF) - (q shr 16 and 0xFF))

    private var dirtyColumns: Mask? = null

    /**
     * Repaints rows that were under our button, once they have moved clear of it. A row could only be
     * missed if the content jumped by nearly half a screen between two frames, twice in a row.
     */
    private fun cleanDirtyRows(mask: Mask?, end: Int) {
        val columns = dirtyColumns ?: return
        val left = columns.left.coerceIn(0, w)
        val right = columns.right.coerceIn(left, w)
        for (i in 0 until pendingCount) {
            if (!dirty[i]) continue
            val screenY = pendingTop + i - pos
            if (screenY < fixedStart || screenY >= end) continue
            if (mask.covers(screenY)) continue
            System.arraycopy(input, screenY * w + left, pending, i * w + left, right - left)
            dirty[i] = false
        }
    }

    /** Sends every pending row before content row [until] to the sink. */
    private fun flush(until: Int) {
        val n = (until - pendingTop).coerceIn(0, pendingCount)
        if (n == 0) return
        for (i in 0 until n) sink.row(pending, i * w)
        System.arraycopy(pending, n * w, pending, 0, (pendingCount - n) * w)
        System.arraycopy(dirty, n, dirty, 0, pendingCount - n)
        dirty.fill(false, pendingCount - n, pendingCount)
        pendingTop += n
        pendingCount -= n
    }

    private fun flip(px: IntArray) {
        val row = IntArray(w)
        for (y in 0 until h / 2) {
            val a = y * w
            val b = (h - 1 - y) * w
            System.arraycopy(px, a, row, 0, w)
            System.arraycopy(px, b, px, a, w)
            System.arraycopy(row, 0, px, b, w)
        }
    }

    private fun hash(px: IntArray, out: IntArray) {
        for (y in 0 until h) for (s in 0 until SEGMENTS) {
            var v = s + 1
            for (i in y * w + usable * s / SEGMENTS until y * w + usable * (s + 1) / SEGMENTS) {
                v = v * 31 + (px[i] and 0xFFFFFF)
            }
            v = v xor (v ushr 15)
            out[y * SEGMENTS + s] = v * -0x61c88647
        }
    }

    /** True where a segment differs from the one above it; plain areas say nothing about movement. */
    private fun informative(hashes: IntArray, i: Int) =
        i >= SEGMENTS && hashes[i] != hashes[i - SEGMENTS]

    private fun slot(hash: Int) = (hash xor (hash ushr 16)) and (TABLE - 1)

    private fun index() {
        head.fill(-1)
        for (i in refHash.indices) {
            if (!informative(refHash, i)) continue
            val s = slot(refHash[i])
            next[i] = head[s]
            head[s] = i
        }
    }

    /** How far the content moved since [ref]: positive when scrolling down, 0 if still, null if unknown. */
    private fun findShift(): Int? {
        votes.fill(0)
        var changed = 0
        var same = 0
        val hits = IntArray(MAX_REPEATS)
        for (i in curHash.indices) {
            if (!informative(curHash, i)) continue
            if (curHash[i] == refHash[i]) { same++; continue }
            changed++
            var n = 0
            var j = head[slot(curHash[i])]
            while (j >= 0) {
                if (refHash[j] == curHash[i] && j % SEGMENTS == i % SEGMENTS) {
                    if (n == MAX_REPEATS) { n = 0; break }
                    hits[n++] = j
                }
                j = next[j]
            }
            for (k in 0 until n) votes[hits[k] / SEGMENTS - i / SEGMENTS + h]++
        }
        if (changed < MIN_VOTES || changed * 50 < same) return 0

        votes[h] = 0
        val top = votes.max()
        var best = 0
        for (d in 1 until h) { // on a near tie, the shortest movement wins
            if (votes[h + d] >= MIN_VOTES && votes[h + d] * 10 >= top * 9) { best = d; break }
            if (votes[h - d] >= MIN_VOTES && votes[h - d] * 10 >= top * 9) { best = -d; break }
        }
        if (best != 0) {
            var match = 0
            var total = 0
            for (y in maxOf(0, -best) until minOf(h, h - best)) for (s in 0 until SEGMENTS) {
                val i = y * SEGMENTS + s
                if (!informative(curHash, i) || curHash[i] == refHash[i]) continue
                total++
                if (refHash[i + best * SEGMENTS] == curHash[i]) match++
            }
            if (match >= MIN_VOTES && match * 4 >= total) return best
        }
        return if (same >= changed * 3) 0 else null // e.g. a small animation on a page at rest
    }

    /**
     * The height of the bar that stayed in place while the content moved by [d]. Rows that can't be judged,
     * because they are under [mask] or changed by themselves (a clock), count only if a fixed row follows.
     */
    private fun fixedRows(d: Int, fromStart: Boolean, mask: Mask? = null): Int {
        var fixed = 0
        for (n in 0 until h) {
            val y = if (fromStart) n else h - 1 - n
            if (mask.covers(y)) continue
            var changed = 0
            var moved = 0
            for (s in 0 until SEGMENTS) {
                val i = y * SEGMENTS + s
                if (refHash[i] == curHash[i]) continue
                changed++
                val from = i + d * SEGMENTS
                val to = i - d * SEGMENTS
                if (from in refHash.indices && refHash[from] == curHash[i] ||
                    to in curHash.indices && curHash[to] == refHash[i]
                ) moved++
            }
            if (changed <= SEGMENTS / 4) fixed = n + 1 else if (moved * 2 >= changed) return fixed
        }
        return fixed
    }

    private companion object {
        const val SEGMENTS = 16
        const val TABLE = 1 shl 17
        const val MAX_REPEATS = 4
        const val MIN_VOTES = 40
        const val RUN = 16
    }
}
