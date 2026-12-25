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
}
