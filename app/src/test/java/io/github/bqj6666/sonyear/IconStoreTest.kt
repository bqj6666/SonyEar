package io.github.bqj6666.sonyear

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import java.nio.file.Files

class IconStoreTest {
    @Test
    fun encodePngCapsAt512AndReturnsFirstFittingPayload() {
        val seen = mutableListOf<Int>()
        val payload = byteArrayOf(1, 2, 3, 4)
        val result = IconStore.encodePng(2048) { target ->
            seen.add(target)
            payload
        }
        assertArrayEquals(payload, result)
        assertEquals(listOf(512), seen)
    }

    @Test
    fun encodePngDownscalesUntilUnderMaxBytes() {
        val seen = mutableListOf<Int>()
        val small = byteArrayOf(42)
        val result = IconStore.encodePng(512) { target ->
            seen.add(target)
            if (target > 300) ByteArray(IconStore.MAX_BYTES + 1) else small
        }
        assertArrayEquals(small, result)
        assertEquals(listOf(512, 384, 288), seen)
    }

    @Test
    fun encodePngRejectsEmptyOrOversizedPayloads() {
        assertThrows(IOException::class.java) {
            IconStore.encodePng(256) { ByteArray(0) }
        }
        assertThrows(IOException::class.java) {
            IconStore.encodePng(128) { ByteArray(IconStore.MAX_BYTES + 1) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            IconStore.encodePng(0) { byteArrayOf(1) }
        }
    }

    @Test
    fun replaceLocalAtomicallyWritesAndReplacesFile() {
        val dir = Files.createTempDirectory("sonyear-icon-test").toFile()
        try {
            val target = dir.resolve(IconStore.CUSTOM_FILE_NAME)
            val v1 = byteArrayOf(1, 2, 3)
            val v2 = byteArrayOf(9, 8, 7, 6)

            IconStore.replaceLocal(target, v1)
            assertArrayEquals(v1, target.readBytes())

            IconStore.replaceLocal(target, v2)
            assertArrayEquals(v2, target.readBytes())
            assertEquals(listOf(IconStore.CUSTOM_FILE_NAME), dir.list()?.toList())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun replaceLocalRejectsEmptyOrTooLargeBytes() {
        val dir = Files.createTempDirectory("sonyear-icon-test-err").toFile()
        try {
            val target = dir.resolve(IconStore.CUSTOM_FILE_NAME)
            assertThrows(IllegalArgumentException::class.java) {
                IconStore.replaceLocal(target, ByteArray(0))
            }
            assertThrows(IllegalArgumentException::class.java) {
                IconStore.replaceLocal(target, ByteArray(IconStore.MAX_BYTES + 1))
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun findOpaqueBounds_trimsTransparentMarginsAndRespectsThreshold() {
        val w = 10
        val h = 10
        val pixels = IntArray(w * h)
        // Faint shadow pixel below default threshold (alpha = 10)
        pixels[0 * w + 0] = (10 shl 24) or 0xFFFFFF
        // Opaque region covering x=[3..6], y=[2..7]
        for (y in 2..7) {
            for (x in 3..6) {
                pixels[y * w + x] = (255 shl 24) or 0x112233
            }
        }
        assertArrayEquals(intArrayOf(3, 2, 7, 8), IconStore.findOpaqueBounds(pixels, w, h))
        assertArrayEquals(intArrayOf(0, 0, 7, 8), IconStore.findOpaqueBounds(pixels, w, h, alphaThreshold = 5))
    }

    @Test
    fun findOpaqueBounds_handlesTightTransparentAndInvalidInputs() {
        val tight = IntArray(4) { (200 shl 24) }
        assertArrayEquals(intArrayOf(0, 0, 2, 2), IconStore.findOpaqueBounds(tight, 2, 2))

        val empty = IntArray(9)
        org.junit.Assert.assertNull(IconStore.findOpaqueBounds(empty, 3, 3))
        org.junit.Assert.assertNull(IconStore.findOpaqueBounds(tight, 0, 2))
        org.junit.Assert.assertNull(IconStore.findOpaqueBounds(tight, 2, 3))
    }
}
