package com.chaufon.mylongshot

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import android.util.Size
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ScrollView
import kotlin.math.abs

/** Cuts rows off the top and bottom of the capture given as the intent's data, and returns the result's. */
class CropActivity : Activity() {
    private var capture: Capture? = null
    private var crop: CropView? = null
    private var saving = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        actionBar?.setDisplayHomeAsUpEnabled(true)
        val capture = intent.data?.let { Captures.find(this, it) } ?: return finish()
        this.capture = capture
        val scroll = ScrollView(this).apply { fitsSystemWindows = true }
        setContentView(scroll)
        load({ Captures.size(this, capture).let { it to Captures.preview(this, capture, it)!! } }) { result ->
            result.onSuccess { (size, bitmap) ->
                crop = CropView(this, scroll, bitmap, size).also { scroll.addView(it, MATCH_PARENT, WRAP_CONTENT) }
                state?.let { crop?.set(it.getInt("top"), it.getInt("bottom", size.height)) }
                invalidateOptionsMenu()
            }.onFailure { toast(getString(R.string.failed, it.toString())); finish() }
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        crop?.let { out.putInt("top", it.top()); out.putInt("bottom", it.bottom()) }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(R.string.save).setEnabled(crop != null && !saving).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) finish() else askName()
        return true
    }

    private fun askName() {
        val capture = capture ?: return
        val name = EditText(this).apply { setText(capture.name); setSingleLine(); setSelectAllOnFocus(true) }
        val frame = FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(name) }
        AlertDialog.Builder(this)
            .setTitle(R.string.save_as)
            .setMessage(R.string.save_as_detail)
            .setView(frame)
            .setPositiveButton(R.string.save) { _, _ ->
                val typed = name.text.toString().trim().removeSuffix(".png").replace('/', '_')
                save(capture, typed.ifEmpty { capture.name })
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun save(capture: Capture, name: String) {
        val view = crop ?: return
        val top = view.top()
        val bottom = view.bottom()
        saving = true
        invalidateOptionsMenu()
        load({ Captures.crop(applicationContext, capture, top, bottom, name) }) { result ->
            result.onSuccess {
                setResult(RESULT_OK, Intent().setData(it))
                finish()
            }.onFailure {
                saving = false
                invalidateOptionsMenu()
                toast(getString(R.string.failed, it.toString()))
            }
        }
    }
}

/** The whole picture at full width, inside [scroll], with a handle at each end of the part to keep. */
@SuppressLint("ViewConstructor") // never used from XML
private class CropView(context: Context, private val scroll: ScrollView, private val bitmap: Bitmap, private val size: Size) :
    View(context) {
    private var top = 0f // in rows of the file
    private var bottom = size.height.toFloat()
    private var held = NONE
    private var grip = 0f // from the finger to the line it holds
    private var fingerY = 0f // on the visible part of the screen
    private val shade = Paint().apply { color = Color.argb(160, 0, 0, 0) }
    private val accent = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = GREEN }
    private val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; strokeWidth = context.dp(2).toFloat() }
    private val filter = Paint(Paint.FILTER_BITMAP_FLAG)

    init { contentDescription = context.getString(R.string.crop_help) }

    fun top() = top.toInt()
    fun bottom() = bottom.toInt()
    fun set(top: Int, bottom: Int) { this.top = top.toFloat(); this.bottom = bottom.toFloat(); invalidate() }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        setMeasuredDimension(w, (w.toLong() * size.height / size.width).toInt())
    }

    private fun toView(row: Float) = row * height / size.height

    /** The handles lie inside the part to keep, so they can be reached at both ends of the picture. */
    private fun handle(which: Int): RectF {
        val w = context.dp(72).toFloat()
        val h = context.dp(32).toFloat()
        val y = if (which == TOP) toView(top) else toView(bottom) - h
        return RectF((width - w) / 2, y, (width + w) / 2, y + h)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawBitmap(bitmap, null, Rect(0, 0, width, height), filter)
        val a = toView(top)
        val b = toView(bottom)
        val line = context.dp(3)
        canvas.drawRect(0f, 0f, width.toFloat(), a, shade)
        canvas.drawRect(0f, b, width.toFloat(), height.toFloat(), shade)
        canvas.drawRect(0f, a, width.toFloat(), a + line, accent)
        canvas.drawRect(0f, b - line, width.toFloat(), b, accent)
        for (which in listOf(TOP, BOTTOM)) {
            val r = handle(which)
            canvas.drawRoundRect(r, context.dp(8).toFloat(), context.dp(8).toFloat(), accent)
            for (dy in listOf(-4, 4)) {
                val y = r.centerY() + context.dp(dy)
                canvas.drawLine(r.centerX() - context.dp(14), y, r.centerX() + context.dp(14), y, mark)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility") // dragging only; there is nothing to click
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val room = context.dp(20).toFloat()
                held = listOf(TOP, BOTTOM)
                    .filter { handle(it).apply { inset(-2 * room, -room) }.contains(e.x, e.y) }
                    .minByOrNull { abs(handle(it).centerY() - e.y) } ?: NONE
                if (held == NONE) return false // the scroll view takes it
                scroll.requestDisallowInterceptTouchEvent(true)
                grip = toView(if (held == TOP) top else bottom) - e.y
                fingerY = e.y - scroll.scrollY
                postOnAnimation(::nearEdge)
            }
            MotionEvent.ACTION_MOVE -> { fingerY = e.y - scroll.scrollY; moveHeld() }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> held = NONE
        }
        return true
    }

    private fun moveHeld() {
        val row = (fingerY + scroll.scrollY + grip) * size.height / height
        val least = context.dp(80).toFloat() * size.height / height // keeps the two handles apart
        if (held == TOP) top = row.coerceIn(0f, maxOf(0f, bottom - least))
        if (held == BOTTOM) bottom = row.coerceIn(minOf(size.height.toFloat(), top + least), size.height.toFloat())
        invalidate()
    }

    /** Scrolls while a held handle is near the top or bottom of the screen. */
    private fun nearEdge() {
        if (held == NONE) return
        val zone = context.dp(56)
        val step = when {
            fingerY < zone -> fingerY - zone
            fingerY > scroll.height - zone -> fingerY - (scroll.height - zone)
            else -> 0f
        } / 4
        val towardsEnd = held == TOP && step > 0 || held == BOTTOM && step < 0 || moved
        if (step != 0f && towardsEnd) {
            scroll.scrollBy(0, step.toInt())
            moveHeld()
        }
        postOnAnimation(::nearEdge)
    }

    private val moved get() = held == TOP && top > 0 || held == BOTTOM && bottom < size.height

    private companion object {
        const val NONE = 0
        const val TOP = 1
        const val BOTTOM = 2
    }
}
