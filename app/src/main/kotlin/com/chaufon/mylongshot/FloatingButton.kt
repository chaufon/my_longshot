package com.chaufon.mylongshot

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/** The Start / Stop button that floats over other apps. It can be dragged until recording starts. */
class FloatingButton(context: Context, private val screenW: Int, private val screenH: Int, onMain: () -> Unit, onCancel: () -> Unit) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private val dp = context.resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val main = label(context, onMain).apply { setText(R.string.start) }
    private val cancel = label(context, onCancel).apply {
        text = "✕"
        contentDescription = context.getString(R.string.cancel)
    }
    private val view: LinearLayout = LinearLayout(context).apply {
        background = GradientDrawable().apply { cornerRadius = 28 * dp; setColor(Color.rgb(27, 110, 90)) }
        addView(main)
        addView(cancel)
    }
    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.END
        x = (8 * dp).toInt()
        y = screenH / 2
    }
    private var draggable = true
    private var shown = false

    fun show() {
        windows.addView(view, params)
        shown = true
    }

    fun remove() {
        if (shown) windows.removeView(view)
        shown = false
    }

    fun hide() { view.visibility = View.INVISIBLE }

    fun showText(text: Int) {
        draggable = false
        main.setText(text)
        cancel.visibility = View.GONE
        view.visibility = View.VISIBLE
    }

    /** Where the button is, over the full width it might reach, so any label fits. */
    fun mask(): Mask {
        val at = IntArray(2)
        view.getLocationOnScreen(at)
        val room = (6 * dp).toInt()
        return Mask(0, (at[1] - room).coerceIn(0, screenH), screenW, (at[1] + view.height + room).coerceIn(0, screenH))
    }

    @SuppressLint("ClickableViewAccessibility") // a tap still calls performClick
    private fun label(context: Context, action: () -> Unit): TextView = TextView(context).apply {
        setTextColor(Color.WHITE)
        textSize = 16f
        setPadding((18 * dp).toInt(), (14 * dp).toInt(), (18 * dp).toInt(), (14 * dp).toInt())
        setOnClickListener { action() }
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var dragging = false
        setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = params.x; startY = params.y; dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (draggable && (abs(dx) > slop || abs(dy) > slop)) dragging = true
                    if (dragging) {
                        // The lowest quarter is off limits: that part of the screen is added at the very end.
                        params.x = (startX - dx).toInt().coerceIn(0, maxOf(0, screenW - view.width))
                        params.y = (startY + dy).toInt().coerceIn(0, screenH * 3 / 5)
                        windows.updateViewLayout(view, params)
                    }
                }
                MotionEvent.ACTION_UP -> if (!dragging) v.performClick()
            }
            true
        }
    }
}
