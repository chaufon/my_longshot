package com.chaufon.mylongshot

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

fun Context.dp(n: Int) = (n * resources.displayMetrics.density).toInt()

fun Context.toast(text: String) = Toast.makeText(applicationContext, text, Toast.LENGTH_LONG).show()

/** A line of text with a smaller one below it, as in Android's own settings, and an optional picture. */
class Row(context: Context, withPicture: Boolean = false) : LinearLayout(context) {
    val picture = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    val title = TextView(context).apply { setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Medium) }
    val detail = TextView(context).apply { setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small) }

    init {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = context.dp(72)
        setPadding(context.dp(20), context.dp(10), context.dp(20), context.dp(10))
        if (withPicture) addView(picture, LayoutParams(context.dp(66), context.dp(88)).apply { marginEnd = context.dp(16) })
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            addView(title)
            addView(detail)
        }, LayoutParams(0, WRAP_CONTENT, 1f))
    }

    fun onTap(action: () -> Unit) {
        val ripple = TypedValue()
        context.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)
        setBackgroundResource(ripple.resourceId)
        setOnClickListener { action() }
    }
}

val GREEN = Color.rgb(27, 110, 90)

/** A rounded button. The [main] action of a screen is filled; the others only have an outline. */
fun Activity.roundButton(text: Int, main: Boolean, action: () -> Unit) = Button(this).apply {
    setText(text)
    isAllCaps = false
    textSize = 16f
    stateListAnimator = null
    val shape = GradientDrawable().apply { cornerRadius = dp(28).toFloat() }
    if (main) {
        shape.setColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()), intArrayOf(Color.GRAY, GREEN)))
        setTextColor(Color.WHITE)
    } else {
        shape.setStroke(dp(1), Color.GRAY)
    }
    background = RippleDrawable(ColorStateList.valueOf(0x40808080), shape, GradientDrawable().apply {
        cornerRadius = dp(28).toFloat()
        setColor(Color.WHITE)
    })
    minimumHeight = dp(56)
    setOnClickListener { action() }
}

fun column(context: Context) = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

fun LinearLayout.addWide(view: View) = addView(view, MATCH_PARENT, WRAP_CONTENT)

private val background = Executors.newFixedThreadPool(2)

/** Runs [work] off the main thread, then [show] on it, unless the screen has closed meanwhile. */
fun <T> Activity.load(work: () -> T, show: (Result<T>) -> Unit) = background.execute {
    val result = try {
        Result.success(work())
    } catch (e: Exception) {
        Result.failure(e)
    } catch (e: OutOfMemoryError) {
        Result.failure(e)
    }
    runOnUiThread { if (!isDestroyed) show(result) }
}
