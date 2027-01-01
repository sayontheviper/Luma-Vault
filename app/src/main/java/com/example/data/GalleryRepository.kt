package com.example.data

import androidx.exifinterface.media.ExifInterface
import android.content.ClipData
import java.io.File
import androidx.core.content.FileProvider
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.model.CapturedPhoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Zero-permission MediaStore reader/deleter scoped strictly to photos captured by Luma Vault
 * inside DCIM/LumaVault.
 */
class GalleryRepository(private val context: Context) {

    suspend fun loadVaultPhotos(): List<CapturedPhoto> = withContext(Dispatchers.IO) {
        val photos = mutableListOf<CapturedPhoto>()
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }

        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT,
            MediaStore.Images.Media.SIZE,
        )

        val selection: String
        val selectionArgs: Array<String>
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            selection = "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?"
            selectionArgs = arrayOf("%${Environment.DIRECTORY_DCIM}/LumaVault%")
        } else {
            selection = "${MediaStore.Images.Media.DISPLAY_NAME} LIKE ?"
            selectionArgs = arrayOf("LV_%")
        }

        try {
            context.contentResolver.query(
                collection,
                projection,
                selection,
                selectionArgs,
                "${MediaStore.Images.Media.DATE_ADDED} DESC",
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
                val wCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
                val hCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val name = cursor.getString(nameCol) ?: "LV_Photo.jpg"
                    val dateSec = cursor.getLong(dateCol)
                    val w = cursor.getInt(wCol)
                    val h = cursor.getInt(hCol)
                    val size = cursor.getLong(sizeCol)
                    val uri = ContentUris.withAppendedId(collection, id)
                    val mp = if (w > 0 && h > 0) {
                        String.format(Locale.US, "%.1f MP", (w.toLong() * h.toLong()) / 1_000_000f)
                    } else {
                        "—"
                    }
                    val sizeMb = String.format(Locale.US, "%.1f MB", size / (1024f * 1024f))
                    photos.add(
                        CapturedPhoto(
                            uri = uri,
                            displayName = name,
                            dateAddedSec = dateSec,
                            width = w,
                            height = h,
                            sizeBytes = size,
                            megapixelsLabel = mp,
                            exifSummary = "${w}×${h} · $mp · $sizeMb",
                        )
                    )
                }
            }
        } catch (_: Exception) {
        }
        photos
    }

    suspend fun deletePhoto(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.delete(uri, null, null) > 0
        } catch (_: Exception) {
            false
        }
    }

    fun sharePhotos(uris: List<Uri>) {
        val list = ArrayList(uris)
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, list)
            // The chooser passes read access on for everything listed here
            clipData = ClipData.newRawUri(null, list.first()).apply {
                list.drop(1).forEach { addItem(ClipData.Item(it)) }
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share Photos").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        })
    }

    /** The 35mm-equivalent focal length each photo was taken at, read from the file. */
    suspend fun focalLengths(uris: List<Uri>): Map<Uri, Int> = withContext(Dispatchers.IO) {
        buildMap {
            for (uri in uris) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use {
                        ExifInterface(it).getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, 0)
                    }
                }.getOrNull()?.let { put(uri, it) }
            }
        }
    }

    fun sharePhoto(uri: Uri) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = context.contentResolver.getType(uri) ?: "image/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Share Photo").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }

    /**
     * Opens one app straight away with the photo, if it is installed. Returns false if none of
     * [packages] is there. Call off the main thread: a HEIC photo is copied to JPEG first,
     * which those apps are sure to read.
     */
    fun shareTo(uri: Uri, vararg packages: String): Boolean {
        var photo = uri
        var type = context.contentResolver.getType(uri) ?: "image/jpeg"
        if (type == "image/heic" || type == "image/heif") {
            val converted = runCatching {
                val folder = File(context.cacheDir, "share").apply { mkdirs() }
                val copy = File(folder, "luma_share.jpg")
                val bitmap = context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it)
                } ?: error("Couldn't read HEIC photo")
                try {
                    copy.outputStream().use {
                        if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 100, it)) {
                            error("Couldn't convert HEIC photo")
                        }
                    }
                } finally {
                    bitmap.recycle()
                }
                photo = FileProvider.getUriForFile(context, "${context.packageName}.updates", copy)
                type = "image/jpeg"
            }.isSuccess
            if (!converted) return false
        }
        for (name in packages) {
            val intent = Intent(Intent.ACTION_SEND).apply {
                setPackage(name)
                this.type = type
                putExtra(Intent.EXTRA_STREAM, photo)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(intent)
                return true
            } catch (_: ActivityNotFoundException) {
            }
        }
        return false
    }

    fun openExternal(uri: Uri) {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, context.contentResolver.getType(uri) ?: "image/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }
}
