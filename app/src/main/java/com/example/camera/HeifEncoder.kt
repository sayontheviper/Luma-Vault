package com.example.camera

import android.graphics.Bitmap
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.heifwriter.HeifWriter
import java.io.File

/** HEIC saving for devices with Android 9+ and an HEVC or HEIC encoder. */
object HeifEncoder {

    val isSupported: Boolean by lazy {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { codec ->
                codec.isEncoder && codec.supportedTypes.any {
                    it.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, ignoreCase = true) ||
                        it.equals("image/vnd.android.heic", ignoreCase = true)
                }
            }
        }.getOrDefault(false)
    }

    /** Writes [bitmap] (already upright) to [target]. Throws if the device encoder fails. */
    @RequiresApi(Build.VERSION_CODES.P)
    fun encode(bitmap: Bitmap, target: File, writeExif: (File) -> Unit) {
        val exif = exifBlock(target.parentFile, writeExif)
        val writer = HeifWriter.Builder(
            target.absolutePath, bitmap.width, bitmap.height, HeifWriter.INPUT_MODE_BITMAP,
        ).setQuality(100).setMaxImages(1).build()
        try {
            writer.start()
            if (exif != null) writer.addExifData(0, exif, 0, exif.size)
            writer.addBitmap(bitmap)
            writer.stop(30_000)
        } finally {
            writer.close()
        }
        check(target.length() > 0) { "Empty HEIC file" }
    }

    /**
     * ExifInterface cannot write into HEIC, so the tags are written to a tiny JPEG and its
     * Exif block is handed to the HEIC writer.
     */
    private fun exifBlock(dir: File?, writeExif: (File) -> Unit): ByteArray? {
        val temp = File.createTempFile("luma_exif_", ".jpg", dir)
        return try {
            val pixel = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
            temp.outputStream().use { pixel.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            pixel.recycle()
            writeExif(temp)
            ExifSegment.extract(temp.readBytes())
        } finally {
            temp.delete()
        }
    }
}
