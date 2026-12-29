package com.example.camera

import android.app.ActivityManager
import android.content.Context

/** Economy mode: a lighter viewfinder and less work per shot, for modest phones. */
object DeviceTier {

    private const val PREFS = "economy"
    private const val KEY = "on"

    /** Economy mode as chosen in Settings; until then, on for modest phones. */
    fun economy(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return if (prefs.contains(KEY)) prefs.getBoolean(KEY, false) else isModest(context)
    }

    fun setEconomy(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
    }

    /** Phones sold with 4 GB of memory or less, which report a little under that. */
    private fun isModest(context: Context): Boolean {
        val manager = context.getSystemService(ActivityManager::class.java) ?: return false
        val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        return manager.isLowRamDevice || memory.totalMem < 4_600_000_000L
    }
}
