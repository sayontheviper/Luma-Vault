package com.example.camera

object ExifSegment {

    /** Returns the APP1 payload of a JPEG, starting with "Exif\0\0", or null if there is none. */
    fun extract(jpeg: ByteArray): ByteArray? {
        var i = 2
        while (i + 4 <= jpeg.size && jpeg[i] == 0xFF.toByte()) {
            val marker = jpeg[i + 1].toInt() and 0xFF
            if (marker == 0xDA) break
            val length = ((jpeg[i + 2].toInt() and 0xFF) shl 8) or (jpeg[i + 3].toInt() and 0xFF)
            val start = i + 4
            val end = i + 2 + length
            if (length < 2 || end > jpeg.size) break
            if (marker == 0xE1 && end - start >= 6 && String(jpeg, start, 4, Charsets.US_ASCII) == "Exif") {
                return jpeg.copyOfRange(start, end)
            }
            i = end
        }
        return null
    }
}
