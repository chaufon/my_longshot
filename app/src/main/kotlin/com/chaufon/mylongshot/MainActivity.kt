package com.chaufon.mylongshot

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.text.format.DateUtils
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView

/** Start a capture, and every capture so far. The set-up buttons show only while they are needed. */
class MainActivity : Activity() {
    private lateinit var float: Button
    private lateinit var tile: Button
    private lateinit var start: Button
    private lateinit var intro: TextView
    private val captures = CaptureList()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val top = column(this).apply { setPadding(dp(20), dp(12), dp(20), dp(12)) }
        fun button(text: Int, main: Boolean, action: () -> Unit) = roundButton(text, main, action).also {
            top.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(12) })
        }
        float = button(R.string.grant_overlay, main = true) { Setup.openFloatPermission(this) }
        start = button(R.string.capture_now, main = true) { startActivity(Intent(this, ConsentActivity::class.java)) }
        tile = button(R.string.add_tile, main = false) { Setup.addTile(this) { tile.visibility = View.GONE } }
        intro = TextView(this).apply { setText(R.string.intro); textSize = 16f; visibility = View.GONE }
        top.addWide(intro)
        setContentView(ListView(this).apply {
            fitsSystemWindows = true
            divider = null
            addHeaderView(top, null, false)
            adapter = captures
            setOnItemClickListener { _, _, position, _ ->
                val capture = getItemAtPosition(position) as Capture
                startActivity(Intent(this@MainActivity, PreviewActivity::class.java).setData(capture.uri))
            }
        })
    }

    override fun onResume() {
        super.onResume()
        val allowed = Setup.canFloat(this)
        float.visibility = if (allowed) View.GONE else View.VISIBLE
        start.isEnabled = allowed
        tile.visibility = if (Settings(this).tileAdded) View.GONE else View.VISIBLE
        load({ Captures.moveFromOldStorage(this); Captures.all(this) }) { result ->
            result.onSuccess {
                captures.show(it)
                intro.visibility = if (it.isEmpty()) View.VISIBLE else View.GONE
            }.onFailure { toast(getString(R.string.failed, it.toString())) }
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(R.string.settings).setIcon(R.drawable.ic_settings).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        startActivity(Intent(this, SettingsActivity::class.java))
        return true
    }

    private class Loaded(val picture: Bitmap?, val detail: String)

    private inner class CaptureList : BaseAdapter() {
        private var items = emptyList<Capture>()
        private val loaded = HashMap<Capture, Loaded>()

        fun show(captures: List<Capture>) {
            items = captures
            loaded.clear() // a crop may have changed a picture
            notifyDataSetChanged()
        }

        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, old: View?, parent: ViewGroup): View {
            val row = old as? Row ?: Row(this@MainActivity, withPicture = true)
            val capture = items[position]
            row.tag = capture
            row.title.text = DateUtils.formatDateTime(
                this@MainActivity, capture.taken,
                DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
            )
            val known = loaded[capture]
            row.picture.setImageBitmap(known?.picture)
            row.detail.text = listOfNotNull(capture.name, known?.detail).joinToString("\n")
            if (known == null) {
                load({
                    val size = Captures.size(this@MainActivity, capture)
                    Loaded(
                        Captures.thumbnail(this@MainActivity, capture, dp(66)),
                        getString(R.string.size, size.width, size.height),
                    )
                }) { result ->
                    val done = result.getOrElse { Loaded(null, getString(R.string.unreadable)) }
                    loaded[capture] = done
                    if (row.tag == capture) {
                        row.picture.setImageBitmap(done.picture)
                        row.detail.text = capture.name + "\n" + done.detail
                    }
                }
            }
            return row
        }
    }
}
