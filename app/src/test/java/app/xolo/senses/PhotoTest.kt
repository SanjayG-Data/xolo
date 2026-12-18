package app.xolo.senses

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoTest {
    @Test fun tgaHeaderAndPixels() {
        // 2 x 1: an opaque red pixel, then a half-transparent blue one.
        val tga = Photo.tga(intArrayOf(0xFFFF0000.toInt(), 0x800000FF.toInt()), 2, 1)
        assertEquals(20 + 2 * 4, tga.size)
        assertEquals(2, tga[0].toInt()) // 2-byte ID (padding)
        assertEquals(2, tga[2].toInt()) // uncompressed true-colour
        assertEquals(2, tga[12].toInt()); assertEquals(0, tga[13].toInt()) // width 2
        assertEquals(1, tga[14].toInt()); assertEquals(0, tga[15].toInt()) // height 1
        assertEquals(32, tga[16].toInt())
        assertEquals(0x28, tga[17].toInt()) // top-down, 8 alpha bits
        // BGRA
        assertArrayEquals(byteArrayOf(0, 0, 0xFF.toByte(), 0xFF.toByte()), tga.copyOfRange(20, 24))
        assertArrayEquals(byteArrayOf(0xFF.toByte(), 0, 0, 0x80.toByte()), tga.copyOfRange(24, 28))
    }

    @Test fun bigSizes() {
        val tga = Photo.tga(IntArray(768 * 576), 768, 576)
        assertEquals(0, tga[12].toInt()); assertEquals(3, tga[13].toInt()) // 768 = 0x0300
        assertEquals(0x40, tga[14].toInt()); assertEquals(2, tga[15].toInt()) // 576 = 0x0240
    }

    @Test fun fitKeepsShape() {
        assertEquals(768 to 576, Photo.fit(960, 720))
        assertEquals(576 to 768, Photo.fit(720, 960))
        assertEquals(640 to 480, Photo.fit(640, 480)) // small enough already
    }
}
