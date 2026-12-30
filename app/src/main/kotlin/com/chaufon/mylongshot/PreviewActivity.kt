package com.chaufon.mylongshot

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** The pop-up with one capture, given as the intent's data. */
class PreviewActivity : Activity() {
    private var shown: Capture? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        show()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        show()
    }

    private fun show() {
        val capture = intent.data?.let { Captures.find(this, it) }
        if (capture == null) {
            toast(getString(R.string.gone))
            return finish()
        }
        shown = capture
        val pad = dp(12)
        val column = column(this).apply { setPadding(pad, pad, pad, pad) }
        val info = TextView(this).apply { text = capture.name; setPadding(0, 0, 0, pad) }
        val picture = ImageView(this).apply { adjustViewBounds = true }
        column.addView(info)
        column.addView(ScrollView(this).apply { addView(picture, MATCH_PARENT, WRAP_CONTENT) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        val buttons = LinearLayout(this)
        column.addWide(buttons)
        fun button(text: Int, action: () -> Unit) = buttons.addView(
            Button(this, null, android.R.attr.buttonBarButtonStyle).apply {
                setText(text)
                maxLines = 1
                setOnClickListener { action() }
            },
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f),
        )
        button(R.string.copy) { copy(capture) }
        button(R.string.share) { share(capture) }
        button(R.string.crop) {
            @Suppress("DEPRECATION") // the replacement needs the AndroidX library
            startActivityForResult(Intent(this, CropActivity::class.java).setData(capture.uri), 1)
        }
        button(R.string.delete) { confirmDelete(capture) }
        setContentView(column)
        val screen = resources.displayMetrics
        window.setLayout(screen.widthPixels * 94 / 100, screen.heightPixels * 80 / 100)

        load({ Captures.size(this, capture).let { it to Captures.preview(this, capture, it) } }) { result ->
            if (shown !== capture) return@load
            result.onSuccess { (size, bitmap) ->
                info.text = listOfNotNull(
                    capture.name,
                    getString(R.string.size, size.width, size.height),
                    getString(R.string.stopped_at_limit).takeIf { intent.getBooleanExtra(EXTRA_FULL, false) },
                    getString(R.string.gap).takeIf { intent.getBooleanExtra(EXTRA_GAP, false) },
                    getString(R.string.protected_screen).takeIf { intent.getBooleanExtra(EXTRA_BLACK, false) },
                ).joinToString("\n")
                picture.setImageBitmap(bitmap)
            }.onFailure { info.text = getString(R.string.failed, it.toString()) }
        }
    }

    @Deprecated("The replacement needs the AndroidX library")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (resultCode != RESULT_OK || data?.data == null) return
        setIntent(Intent(this, PreviewActivity::class.java).setData(data.data))
        show()
    }

    private fun copy(capture: Capture) {
        getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newUri(contentResolver, getString(R.string.app_name), capture.uri))
        toast(getString(R.string.copied))
        finish()
    }

    private fun share(capture: Capture) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, capture.uri)
            clipData = ClipData.newUri(contentResolver, capture.name, capture.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(send, null))
    }

    private fun confirmDelete(capture: Capture) {
        AlertDialog.Builder(this)
            .setMessage(R.string.delete_question)
            .setPositiveButton(R.string.delete) { _, _ -> Captures.delete(this, capture); finish() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    companion object {
        const val EXTRA_GAP = "gap"
        const val EXTRA_BLACK = "black"
        const val EXTRA_FULL = "full"
    }
}
