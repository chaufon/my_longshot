package com.chaufon.mylongshot

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.provider.DocumentsContract
import android.widget.ScrollView

class SettingsActivity : Activity() {
    private lateinit var limit: Row
    private lateinit var float: Row
    private lateinit var tile: Row

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        actionBar?.setDisplayHomeAsUpEnabled(true)
        val column = column(this)
        fun row(title: Int, action: () -> Unit) = Row(this).apply {
            this.title.setText(title)
            onTap(action)
            column.addWide(this)
        }
        limit = row(R.string.limit) { chooseLimit() }
        row(R.string.folder) { openFolder() }.detail.text = getString(R.string.folder_detail, Captures.FOLDER)
        float = row(R.string.overlay) { Setup.openFloatPermission(this) }
        tile = row(R.string.tile) { Setup.addTile(this) { showState() } }
        setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(column) })
    }

    override fun onResume() {
        super.onResume()
        showState()
    }

    private fun showState() {
        limit.detail.text = getString(R.string.limit_detail, describe(Settings(this).limit))
        float.detail.setText(if (Setup.canFloat(this)) R.string.overlay_ok else R.string.overlay_missing)
        tile.detail.setText(if (Settings(this).tileAdded) R.string.tile_ok else R.string.tile_missing)
    }

    private fun describe(limit: Int) =
        if (limit == 0) getString(R.string.no_limit) else getString(R.string.pixels, limit)

    private fun chooseLimit() {
        val choices = Settings.LIMITS
        AlertDialog.Builder(this)
            .setTitle(R.string.limit)
            .setSingleChoiceItems(
                choices.map { describe(it) }.toTypedArray(), choices.indexOf(Settings(this).limit),
            ) { dialog, which ->
                Settings(this).limit = choices[which]
                dialog.dismiss()
                showState()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** Works where the phone has Android's own Files screen; elsewhere the path has to do. */
    private fun openFolder() = load({ Captures.all(this).isEmpty() }) { empty ->
        if (empty.getOrDefault(false)) {
            toast(getString(R.string.folder_empty)) // the folder may not exist yet
            return@load
        }
        val folder = DocumentsContract.buildDocumentUri(
            "com.android.externalstorage.documents", "primary:" + Captures.FOLDER,
        )
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(folder, DocumentsContract.Document.MIME_TYPE_DIR)
        try {
            startActivity(view)
        } catch (_: ActivityNotFoundException) {
            toast(getString(R.string.folder_no_app, Captures.FOLDER))
        } catch (_: SecurityException) {
            toast(getString(R.string.folder_no_app, Captures.FOLDER))
        }
    }
}
