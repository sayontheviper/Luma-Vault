package com.example.camera

import android.content.Context

/** Economy mode: a lighter viewfinder and less work per shot. Off unless turned on in Settings. */
object DeviceTier {

    private const val PREFS = "economy"
    private const val KEY = "on"

    fun economy(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)

    fun setEconomy(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
    }
}
