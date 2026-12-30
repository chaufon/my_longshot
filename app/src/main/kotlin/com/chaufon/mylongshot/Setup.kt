package com.chaufon.mylongshot

import android.app.Activity
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import android.widget.Toast

/** The two set-up steps. The main screen shows them until they are done; the settings always do. */
object Setup {
    fun canFloat(context: Context) = AndroidSettings.canDrawOverlays(context)

    fun openFloatPermission(activity: Activity) = activity.startActivity(
        Intent(AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${activity.packageName}")),
    )

    fun addTile(activity: Activity, onAdded: () -> Unit) {
        if (Build.VERSION.SDK_INT < 33) {
            Toast.makeText(activity, R.string.add_tile_manual, Toast.LENGTH_LONG).show()
            return
        }
        activity.getSystemService(StatusBarManager::class.java).requestAddTileService(
            ComponentName(activity, CaptureTileService::class.java),
            activity.getString(R.string.tile_label),
            Icon.createWithResource(activity, R.drawable.ic_tile),
            activity.mainExecutor,
        ) { result ->
            if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ||
                result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED
            ) {
                Settings(activity).tileAdded = true
                onAdded()
            }
        }
    }
}
