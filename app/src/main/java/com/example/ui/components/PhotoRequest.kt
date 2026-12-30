package com.example.ui.components

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import coil.request.ImageRequest
import com.example.data.PhotoVersions

/** A request for a saved photo that changes when the photo is written over. [side] caps its size. */
@Composable
fun photoRequest(uri: Uri, side: Int? = null): ImageRequest {
    val context = LocalContext.current
    val version = PhotoVersions.of(uri)
    return remember(uri, version, side) {
        ImageRequest.Builder(context)
            .data(uri)
            .setParameter("version", version)
            .apply { if (side != null) size(side, side) }
            .build()
    }
}
