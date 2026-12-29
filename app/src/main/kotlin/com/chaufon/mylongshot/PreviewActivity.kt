package com.chaufon.mylongshot

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import kotlin.concurrent.thread

/** The pop-up with the finished image. */
class PreviewActivity : Activity() {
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
        val file = Captures.latest(this) ?: return finish()
        val pad = (12 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        val info = TextView(this).apply { setPadding(0, 0, 0, pad) }
        val picture = ImageView(this).apply { adjustViewBounds = true }
        column.addView(info)
        column.addView(ScrollView(this).apply { addView(picture, MATCH_PARENT, WRAP_CONTENT) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        val buttons = LinearLayout(this)
        column.addView(buttons, MATCH_PARENT, WRAP_CONTENT)
        fun button(text: Int, action: (View) -> Unit) = buttons.addView(
            Button(this, null, android.R.attr.buttonBarButtonStyle).apply {
                setText(text)
                maxLines = 1
                setOnClickListener(action)
            },
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f),
        )
        button(R.string.copy) { copy(file) }
        button(R.string.share) { share(file) }
        button(R.string.save) { save(file, it) }
        button(R.string.delete) { file.delete(); finish() }
        setContentView(column)
        val screen = resources.displayMetrics
        window.setLayout(screen.widthPixels * 94 / 100, screen.heightPixels * 80 / 100)

        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, size)
        info.text = listOfNotNull(
            getString(R.string.size, size.outWidth, size.outHeight),
            getString(R.string.gap).takeIf { intent.getBooleanExtra(EXTRA_GAP, false) },
            getString(R.string.protected_screen).takeIf { intent.getBooleanExtra(EXTRA_BLACK, false) },
        ).joinToString("\n")
        thread {
            val bitmap = decodeSmall(file, size.outHeight)
            runOnUiThread { if (!isDestroyed) picture.setImageBitmap(bitmap) }
        }
    }

    /** The preview is reduced for very long images; the file itself keeps full quality. */
    private fun decodeSmall(file: File, height: Int): Bitmap? {
        var sample = 1
        while (height / sample > 10_000) sample *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        })
    }

    private fun copy(file: File) {
        getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newUri(contentResolver, getString(R.string.app_name), Captures.uri(file)))
        toast(getString(R.string.copied))
        finish()
    }

    private fun share(file: File) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, Captures.uri(file))
            clipData = ClipData.newUri(contentResolver, file.name, Captures.uri(file))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(send, null))
    }

    private fun save(file: File, button: View) {
        button.isEnabled = false
        thread {
            val message = try {
                Captures.saveToGallery(this, file)
                getString(R.string.saved)
            } catch (e: Exception) {
                runOnUiThread { button.isEnabled = true }
                getString(R.string.failed, e.toString())
            }
            runOnUiThread { toast(message) }
        }
    }

    private fun toast(text: String) = Toast.makeText(applicationContext, text, Toast.LENGTH_SHORT).show()

    companion object {
        const val EXTRA_GAP = "gap"
        const val EXTRA_BLACK = "black"
    }
}
