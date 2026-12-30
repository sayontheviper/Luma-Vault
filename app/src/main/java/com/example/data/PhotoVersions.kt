package com.example.data

import android.net.Uri
import androidx.compose.runtime.mutableStateMapOf

/** Counts the times a photo has been written over, so that pictures of it are loaded afresh. */
object PhotoVersions {
    private val versions = mutableStateMapOf<Uri, Int>()

    fun of(uri: Uri): Int = versions[uri] ?: 0

    fun changed(uri: Uri) {
        versions[uri] = of(uri) + 1
    }
}
