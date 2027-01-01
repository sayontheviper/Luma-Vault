package com.example.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/** Puts a finished picture file into DCIM/LumaVault. */
object VaultStore {

    fun insert(context: Context, file: File, fileName: String, width: Int, height: Int): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, if (fileName.endsWith(".heic")) "image/heic" else "image/jpeg")
            put(MediaStore.Images.Media.WIDTH, width)
            put(MediaStore.Images.Media.HEIGHT, height)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_DCIM}/LumaVault")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }

        val uri = resolver.insert(collection, values)
            ?: throw IllegalStateException("Could not create MediaStore entry")

        try {
            val output = resolver.openOutputStream(uri)
                ?: throw IllegalStateException("Could not open the photo")
            output.use { out ->
                file.inputStream().use { it.copyTo(out) }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
            }
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return uri
    }

    /**
     * Writes [file] over the photo at [uri]. Returns false, leaving the photo as it was, if this
     * app may not change it. If writing fails part way, the old picture is put back.
     */
    fun replace(context: Context, uri: Uri, file: File, width: Int, height: Int): Boolean {
        val resolver = context.contentResolver
        fun write(from: File) {
            val out = resolver.openOutputStream(uri, "wt") ?: throw IllegalStateException("Could not open the photo")
            out.use { to -> from.inputStream().use { it.copyTo(to) } }
        }
        val backup = File.createTempFile("luma_backup_", ".tmp", context.cacheDir)
        try {
            resolver.openInputStream(uri)!!.use { from -> backup.outputStream().use { from.copyTo(it) } }
            try {
                write(file)
            } catch (e: SecurityException) {
                return false
            } catch (e: Exception) {
                runCatching { write(backup) }
                throw e
            }
        } finally {
            backup.delete()
        }
        runCatching {
            val size = ContentValues().apply {
                put(MediaStore.Images.Media.WIDTH, width)
                put(MediaStore.Images.Media.HEIGHT, height)
            }
            resolver.update(uri, size, null, null)
        }
        return true
    }
}
