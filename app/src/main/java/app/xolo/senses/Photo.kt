package app.xolo.senses

/**
 * One photo for the AI ("what colour are my glasses?"), only when asked. It lives in memory just
 * long enough to be shown to the AI, then it is dropped: never written to a file, never sent anywhere.
 *
 * Encoded as an uncompressed 32-bit TGA, the same way Google's AI Edge Gallery passes pictures to
 * LiteRT-LM (fast to make and to read). Pure logic, unit-tested.
 */
object Photo {
    /** Longest side of the photo given to the AI (enough for colours and objects, small and quick). */
    const val MAX_SIDE = 768

    /**
     * [argb] holds width × height pixels, row by row from the top-left (Android's Bitmap.getPixels).
     * Returns a TGA file: 18-byte header (+2 padding bytes as an image ID), then BGRA pixels, top-down.
     */
    fun tga(argb: IntArray, width: Int, height: Int): ByteArray {
        require(width in 1..0xFFFF && height in 1..0xFFFF && argb.size >= width * height)
        val out = ByteArray(20 + width * height * 4)
        out[0] = 2 // image ID length: 2 padding bytes, so the pixels start 4-byte aligned
        out[2] = 2 // uncompressed true-colour
        out[12] = (width and 0xFF).toByte(); out[13] = (width shr 8 and 0xFF).toByte()
        out[14] = (height and 0xFF).toByte(); out[15] = (height shr 8 and 0xFF).toByte()
        out[16] = 32 // bits per pixel
        out[17] = 0x28 // top-down rows, 8 alpha bits
        var o = 20
        for (i in 0 until width * height) {
            val p = argb[i]
            out[o++] = (p and 0xFF).toByte() // blue
            out[o++] = (p shr 8 and 0xFF).toByte() // green
            out[o++] = (p shr 16 and 0xFF).toByte() // red
            out[o++] = (p ushr 24).toByte() // alpha
        }
        return out
    }

    /** The size to scale a [width] × [height] picture to, so its longest side is at most [MAX_SIDE]. */
    fun fit(width: Int, height: Int, max: Int = MAX_SIDE): Pair<Int, Int> {
        val longest = maxOf(width, height)
        if (longest <= max) return width to height
        val scale = max.toFloat() / longest
        return maxOf(1, Math.round(width * scale)) to maxOf(1, Math.round(height * scale))
    }
}
