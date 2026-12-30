package com.chaufon.mylongshot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Random
import javax.imageio.ImageIO

private const val W = 400
private const val H = 900
private const val HEADER = 90
private const val FOOTER = 70

/** A fake phone: a page of text-like rows behind a fixed header and footer. */
class Phone(val length: Int, val wallpaper: Boolean = false, val fab: Boolean = false, photo: Boolean = false, val timer: Boolean = false, seed: Long = 1) {
    val view = H - HEADER - FOOTER
    val maxScroll = length - view
    private val page = IntArray(W * length) { if (wallpaper) -1 else 0xFFFFFF }

    init {
        val r = Random(seed)
        var y = 12
        while (y < length - 60) {
            val tall = 30 + r.nextInt(120)
            val left = if (r.nextBoolean()) 10 else 90
            for (yy in y until minOf(y + tall, length)) for (x in left until left + 280) page[yy * W + x] = 0xE8F0E0
            var line = y + 8
            while (line + 12 < minOf(y + tall, length)) {
                var x = left + 10
                while (x < left + 255) {
                    val glyph = r.nextInt()
                    for (gy in 0 until 10) for (gx in 0 until 6) {
                        if ((glyph ushr ((gy / 2 * 6 + gx) % 32)) and 1 == 1) page[(line + gy) * W + x + gx] = 0x202020
                    }
                    x += 8
                }
                line += 18
            }
            y += tall + 14
        }
        // A photo-like texture over the right half, up to the edge.
        if (photo) for (yy in 1000 until 3000) for (x in 200 until W) {
            val shade = 120 + (60 * Math.sin(yy / 37.0) + 50 * Math.sin(x / 23.0 + yy / 90.0)).toInt() + r.nextInt(8)
            page[yy * W + x] = shade * 0x010101
        }
    }

    fun pageRow(x: Int, y: Int) = page[y * W + x]

    fun draw(scroll: Int, px: IntArray, mask: Mask? = null, clock: Int = 0, bar: Int = 0) {
        // The scroll bar's thumb is [bar] rows long, and moves down the screen as the page scrolls.
        val thumb = HEADER + (view - bar) * scroll / maxScroll
        for (y in 0 until H) for (x in 0 until W) {
            px[y * W + x] = when {
                mask != null && x in mask.left until mask.right && y in mask.top until mask.bottom -> 0xFF00FF
                // Android's capture timer, wide enough to change a third of the row
                timer && y in 4..28 && x in 40..180 -> (x * 5 + y * 3 + clock * 77) and 0xFF
                y < HEADER -> if (y in 5..15 && x in 10..40) (x * 7 + y * 13 + clock) and 0xFF else 0x336699 + y / 30
                y >= H - FOOTER -> 0x993366 + (x / 40) * (y % 7)
                bar > 0 && x in 388..395 && y in thumb until thumb + bar -> 0x909090
                fab && x in 320..370 && y in 760..810 -> 0x00FFFF
                else -> page[(y - HEADER + scroll) * W + x].let {
                    if (it != -1) it else 0xD0D8C0 + ((x * 31 + y * 17 + x * y) and 0xF)
                }
            }
        }
    }
}

/** Runs the stitcher over a [Phone] and checks every pixel. */
abstract class StitcherChecks {
    protected class Out : RowSink {
        val rows = ArrayList<IntArray>()
        override fun row(pixels: IntArray, offset: Int) { rows.add(pixels.copyOfRange(offset, offset + W)) }
    }

    protected fun run(
        phone: Phone, scrolls: List<Int>, mask: Mask? = null, limit: Int = 0, bar: Int = 0,
    ): Triple<List<IntArray>, List<Stitcher.Result>, Stitcher> {
        val out = Out()
        val s = Stitcher(W, H, limit, out)
        val results = scrolls.mapIndexed { i, scroll ->
            val edge = i == 0 || i == scrolls.lastIndex // the app hides its button for these two
            val m = if (edge) null else mask
            phone.draw(scroll, s.input, m, clock = i, bar = if (edge) 0 else bar) // no bar while the page is at rest
            s.add(m, last = i == scrolls.lastIndex)
        }
        s.finish()
        return Triple(if (s.reversed) out.rows.reversed() else out.rows, results, s)
    }

    /** Checks header, every content row from..to, and footer. */
    protected fun check(rows: List<IntArray>, phone: Phone, from: Int, to: Int, skipWallpaper: Boolean = false) {
        assertEquals(HEADER + (to - from) + FOOTER, rows.size)
        for (y in from until to) for (x in 0 until W) {
            val want = phone.pageRow(x, y)
            if (want == -1 && skipWallpaper) continue
            if (rows[HEADER + y - from][x] != want) throw AssertionError("wrong pixel at x=$x, page row $y")
        }
    }

    protected fun path(from: Int, to: Int, maxStep: Int, seed: Long = 5): List<Int> {
        val r = Random(seed)
        val list = arrayListOf(from)
        while (list.last() != to) {
            val step = r.nextInt(maxStep + 1)
            list += if (to > from) minOf(to, list.last() + step) else maxOf(to, list.last() - step)
        }
        return list + to
    }
}

class StitcherTest : StitcherChecks() {
    @Test fun scrollDown() {
        val p = Phone(8000)
        val (rows, _, s) = run(p, path(0, p.maxScroll, 350))
        assertEquals(false, s.reversed)
        check(rows, p, 0, 8000)
    }

    @Test fun scrollUp() {
        val p = Phone(8000)
        val (rows, _, s) = run(p, path(p.maxScroll, 0, 350))
        assertTrue(s.reversed)
        check(rows, p, 0, 8000)
    }

    @Test fun slowScrollAndStoppingPartWay() {
        val p = Phone(4000)
        val (rows, _, _) = run(p, path(100, 1503, 9))
        check(rows, p, 100, 1503 + p.view)
    }

    @Test fun changingDirectionDoesNotRepeatContent() {
        val p = Phone(6000)
        val (rows, _, _) = run(p, path(0, 2000, 200) + path(2000, 900, 200) + path(900, 3000, 200))
        check(rows, p, 0, 3000 + p.view)
    }

    @Test fun endingAfterScrollingBackKeepsTheFurthestContent() {
        val p = Phone(6000)
        val (rows, _, _) = run(p, path(0, 2000, 200) + path(2000, 1200, 200))
        check(rows, p, 0, 2000 + p.view)
    }

    @Test fun floatingButtonIsPaintedOver() {
        val p = Phone(8000)
        val mask = Mask(300, 480, 400, 560)
        check(run(p, path(0, p.maxScroll, 350), mask).first, p, 0, 8000)
        check(run(p, path(p.maxScroll, 0, 350), mask).first, p, 0, 8000)
    }

    @Test fun otherAppsFloatingButtonAppearsOnce() {
        val p = Phone(5000, fab = true)
        val rows = run(p, path(0, p.maxScroll, 200)).first
        assertEquals(5000 + HEADER + FOOTER, rows.size)
        assertEquals(51, rows.count { it[345] == 0x00FFFF })
    }

    @Test fun chatWithFixedWallpaper() {
        val p = Phone(8000, wallpaper = true)
        check(run(p, path(p.maxScroll, 0, 250)).first, p, 0, 8000, skipWallpaper = true)
        check(run(p, path(0, p.maxScroll, 250)).first, p, 0, 8000, skipWallpaper = true)
    }

    @Test fun aJumpIsReportedAndCanBeRecovered() {
        val p = Phone(8000)
        val (rows, results, _) = run(p, listOf(0, 200, 400, 2500, 2600, 700, 900, 1100, 1100))
        assertEquals(Stitcher.Result.LOST, results[3])
        assertEquals(Stitcher.Result.LOST, results[4])
        assertEquals(Stitcher.Result.JOINED, results[5])
        check(rows, p, 0, 1100 + p.view)
    }

    @Test fun withoutScrollingItIsAnOrdinaryScreenshot() {
        val p = Phone(3000)
        check(run(p, listOf(50, 50, 50)).first, p, 50, 50 + p.view)
    }

    @Test fun theLimitCutsTheEndWhenScrollingDown() {
        val p = Phone(8000)
        val (rows, _, s) = run(p, path(0, p.maxScroll, 350), limit = 3000)
        assertTrue(s.full)
        assertEquals(3000, rows.size)
        check(rows, p, 0, 3000 - HEADER - FOOTER)
        for (y in H - FOOTER until H) assertEquals(0x993366 + 5 * (y % 7), rows[3000 - H + y][200]) // the footer is still complete
    }

    @Test fun theLimitCutsTheTopWhenScrollingUp() {
        val p = Phone(8000)
        val (rows, _, s) = run(p, path(p.maxScroll, 0, 350), limit = 3000)
        assertTrue(s.full)
        assertEquals(3000, rows.size)
        check(rows, p, 8000 - (3000 - HEADER - FOOTER), 8000)
        assertEquals(0x336699, rows[0][200]) // the header is still complete
    }

    @Test fun aCaptureShorterThanTheLimitIsNotCut() {
        val p = Phone(2000)
        val (rows, _, s) = run(p, path(0, p.maxScroll, 200), limit = 6000)
        assertEquals(false, s.full)
        check(rows, p, 0, 2000)
    }

    @Test fun scrollBarMarksAreReplaced() {
        for (bar in listOf(40, 120, 250)) for (step in listOf(40, 200, 350)) {
            val p = Phone(6000)
            check(run(p, path(0, p.maxScroll, step), bar = bar).first, p, 0, 6000)
            check(run(p, path(p.maxScroll, 0, step), bar = bar).first, p, 0, 6000)
            check(run(p, path(0, p.maxScroll, step), bar = bar, limit = 3000).first, p, 0, 3000 - HEADER - FOOTER)
        }
    }

    @Test fun aRunningTimerInTheStatusBarDoesNotCutTheHeader() {
        val p = Phone(6000, photo = true, timer = true)
        val up = run(p, path(p.maxScroll, 0, 100), bar = 120, limit = 5000).first
        check(up, p, 6000 - (5000 - HEADER - FOOTER), 6000)
        for (y in 30 until HEADER) assertEquals(0x336699 + y / 30, up[y][200])
        check(run(p, path(0, p.maxScroll, 100), bar = 120).first, p, 0, 6000)
    }

    @Test fun picturesThatReachTheEdgeAreNotDamagedByTheScrollBar() {
        val p = Phone(6000, photo = true)
        check(run(p, path(0, p.maxScroll, 100), bar = 120).first, p, 0, 6000)
        check(run(p, path(p.maxScroll, 0, 100), bar = 120).first, p, 0, 6000)
    }

    @Test fun phoneSizedFramesAreFastEnough() {
        val w = 1080
        val h = 2400
        val page = IntArray(w * 12000)
        val r = Random(1)
        for (y in 0 until 12000) if (y % 40 < 24) for (x in 60 until 900) page[y * w + x] = r.nextInt() and 0xFFFFFF
        var rows = 0
        val s = Stitcher(w, h) { _, _ -> rows++ }
        var nanos = 0L
        for (i in 0..80) {
            System.arraycopy(page, i * 120 * w, s.input, 0, w * h)
            val t = System.nanoTime()
            s.add(null, last = i == 80)
            nanos += System.nanoTime() - t
        }
        s.finish()
        println("average per frame: ${nanos / 81 / 1000} microseconds")
        assertEquals(12000, rows)
    }

    @Test fun pngIsReadableInBothOrders() {
        val r = Random(3)
        val rows = List(1000) { IntArray(W) { r.nextInt() and 0xFFFFFF } }
        for (reversed in listOf(false, true)) {
            val out = File.createTempFile("test", ".png")
            RowStore(W, File.createTempFile("rows", ".tmp")).use { store ->
                rows.forEach { store.row(it, 0) }
                out.outputStream().use { store.writePng(it, reversed) }
            }
            val image = ImageIO.read(out)
            assertEquals(1000, image.height)
            for (y in 0 until 1000) for (x in 0 until W) {
                val p = (if (reversed) rows[999 - y] else rows[y])[x]
                val rgb = (p and 0xFF shl 16) or (p and 0xFF00) or (p shr 16 and 0xFF)
                assertEquals(rgb, image.getRGB(x, y) and 0xFFFFFF)
            }
            out.delete()
        }
    }
}

/** Slow, so in a class of its own: Gradle runs the two side by side. */
class StitcherRandomTest : StitcherChecks() {
    private fun randomRuns(seeds: IntProgression, maxStep: Int, up: Boolean, mask: Mask?) {
        for (seed in seeds.map { it.toLong() }) {
            val p = Phone(5000, seed = seed)
            val route = path(0, p.maxScroll, 20 + Random(seed).nextInt(maxStep - 19), seed)
            check(run(p, if (up) route.reversed().let { it + it.last() } else route, mask).first, p, 0, 5000)
        }
    }

    @Test fun randomPagesAndSpeeds() {
        randomRuns(10 until 40, 490, up = false, mask = null)
        randomRuns(40 until 70, 490, up = true, mask = null)
    }

    // Rows hidden by the button are recoverable while one step can't carry them from the button to
    // behind the fixed bar: 480 - 90 pixels when scrolling down, and (900 - 560) - 70 when scrolling up.
    @Test fun randomPagesAndSpeedsWithButton() {
        val mask = Mask(300, 480, 400, 560)
        randomRuns(60 until 110, 390, up = false, mask = mask)
        randomRuns(60 until 110, 270, up = true, mask = mask)
    }

    /** What the app does: it stops at the limit, though the page may keep moving for a moment. */
    @Test fun randomRunsStoppedAtTheLimit() {
        val r = Random(9)
        for (seed in 200L until 260L) {
            val up = seed % 2 == 0L
            val p = Phone(6000, seed = seed)
            val route = path(0, p.maxScroll, 20 + r.nextInt(250), seed).let { if (up) it.reversed() else it }
            val limit = 1500 + r.nextInt(3000)
            val mask = Mask(300, 480, 400, 560)
            val out = Out()
            val s = Stitcher(W, H, limit, out)
            var extra = 1 + r.nextInt(6)
            for ((i, scroll) in route.withIndex()) {
                val last = s.full && --extra == 0 || i == route.lastIndex
                val m = if (i == 0 || last) null else mask
                p.draw(scroll, s.input, m, clock = i)
                s.add(m, last)
                if (last) break
            }
            s.finish()
            val content = limit - HEADER - FOOTER
            if (up) check(out.rows.reversed(), p, 6000 - content, 6000) else check(out.rows, p, 0, content)
        }
    }
}
