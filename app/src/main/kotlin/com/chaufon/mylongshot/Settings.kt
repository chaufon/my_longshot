package com.chaufon.mylongshot

import android.content.Context

/** What the app remembers between uses. */
class Settings(context: Context) {
    private val stored = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** The tallest image a capture may make, in pixels. 0 means no limit. */
    var limit: Int
        get() = stored.getInt("limit", LIMITS.first())
        set(value) = stored.edit().putInt("limit", value).apply()

    /** Android can't be asked whether the tile is in the panel, so this records what it last told us. */
    var tileAdded: Boolean
        get() = stored.getBoolean("tile", false)
        set(value) { if (value != tileAdded) stored.edit().putBoolean("tile", value).apply() }

    companion object { val LIMITS = listOf(6_000, 12_000, 20_000, 0) }
}
