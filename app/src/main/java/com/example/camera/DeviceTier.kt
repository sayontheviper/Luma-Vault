package com.example.camera

import android.app.ActivityManager
import android.content.Context

/** Tells modest phones apart, so the viewfinder can be made lighter for them. */
object DeviceTier {

    /** Phones sold with 4 GB of memory or less, which report a little under that. */
    fun isModest(context: Context): Boolean {
        val manager = context.getSystemService(ActivityManager::class.java) ?: return false
        val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        return manager.isLowRamDevice || memory.totalMem < 4_600_000_000L
    }
}
