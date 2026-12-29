package com.chaufon.mylongshot

import android.app.Activity
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/** Set-up screen: allow the floating button, add the tile. */
class MainActivity : Activity() {
    private lateinit var overlay: Button
    private lateinit var last: Button

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val pad = (24 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(pad, pad, pad, pad)
        }
        column.addView(TextView(this).apply { setText(R.string.intro); textSize = 16f; setPadding(0, 0, 0, pad) })
        fun button(text: Int, action: () -> Unit) = Button(this).apply {
            setText(text)
            setOnClickListener { action() }
            column.addView(this, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        overlay = button(R.string.grant_overlay) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        button(R.string.add_tile) { addTile() }
        button(R.string.capture_now) { startActivity(Intent(this, ConsentActivity::class.java)) }
        last = button(R.string.last_capture) { startActivity(Intent(this, PreviewActivity::class.java)) }
        setContentView(column)
    }

    override fun onResume() {
        super.onResume()
        val allowed = Settings.canDrawOverlays(this)
        overlay.isEnabled = !allowed
        overlay.setText(if (allowed) R.string.overlay_ok else R.string.grant_overlay)
        last.visibility = if (Captures.latest(this) == null) View.GONE else View.VISIBLE
    }

    private fun addTile() {
        if (Build.VERSION.SDK_INT >= 33) {
            getSystemService(StatusBarManager::class.java).requestAddTileService(
                ComponentName(this, CaptureTileService::class.java),
                getString(R.string.tile_label),
                Icon.createWithResource(this, R.drawable.ic_tile),
                mainExecutor,
            ) { }
        } else {
            Toast.makeText(this, R.string.add_tile_manual, Toast.LENGTH_LONG).show()
        }
    }
}
