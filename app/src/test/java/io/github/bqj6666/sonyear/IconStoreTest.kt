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

    @Test
    fun sideIconUrisAndCloudLeftRightSaveClearWork() {
        assertEquals("content://io.github.bqj6666.sonyear.prefs/sony_icon_left", IconStore.LEFT_URI)
        assertEquals("content://io.github.bqj6666.sonyear.prefs/sony_icon_right", IconStore.RIGHT_URI)
        assertEquals("content://io.github.bqj6666.sonyear.prefs/sony_icon_case", IconStore.CASE_URI)

        val dir = Files.createTempDirectory("sonyear-side-icon-test").toFile()
        try {
            val ctx = IconTestContext(dir)
            val png = byteArrayOf(1, 2, 3, 4)

            org.junit.Assert.assertTrue(IconStore.saveCloudLeft(ctx, "https://hpc-image.data-gateway.seeds.services/l.png", png))
            org.junit.Assert.assertTrue(IconStore.saveCloudRight(ctx, "https://hpc-image.data-gateway.seeds.services/r.png", png))
            org.junit.Assert.assertTrue(IconStore.hasCloudLeft(ctx))
            org.junit.Assert.assertTrue(IconStore.hasCloudRight(ctx))
            assertEquals("https://hpc-image.data-gateway.seeds.services/l.png", IconStore.savedCloudLeftUrl(ctx))
            assertEquals("https://hpc-image.data-gateway.seeds.services/r.png", IconStore.savedCloudRightUrl(ctx))
            assertEquals(2, IconStore.version(ctx))

            IconStore.clearCloudSideIcons(ctx)
            org.junit.Assert.assertFalse(IconStore.hasCloudLeft(ctx))
            org.junit.Assert.assertFalse(IconStore.hasCloudRight(ctx))
            org.junit.Assert.assertNull(IconStore.savedCloudLeftUrl(ctx))
            org.junit.Assert.assertNull(IconStore.savedCloudRightUrl(ctx))
            assertEquals(3, IconStore.version(ctx))

            // Calling clear again when nothing exists should not bump version.
            IconStore.clearCloudSideIcons(ctx)
            assertEquals(3, IconStore.version(ctx))
        } finally {
            dir.deleteRecursively()
        }
    }

    private class IconTestContext(private val dir: java.io.File) : android.content.ContextWrapper(null) {
        private val ints = mutableMapOf<String, Int>()
        private val strings = mutableMapOf<String, String?>()

        private val editor = java.lang.reflect.Proxy.newProxyInstance(
            android.content.SharedPreferences.Editor::class.java.classLoader,
            arrayOf(android.content.SharedPreferences.Editor::class.java),
        ) { self, method, args ->
            when (method.name) {
                "putInt" -> { ints[args[0] as String] = args[1] as Int; self }
                "putString" -> { strings[args[0] as String] = args[1] as? String; self }
                "remove" -> {
                    val key = args[0] as String
                    ints.remove(key)
                    strings.remove(key)
                    self
                }
                "apply" -> null
                "commit" -> true
                else -> self
            }
        } as android.content.SharedPreferences.Editor

        private val prefs = java.lang.reflect.Proxy.newProxyInstance(
            android.content.SharedPreferences::class.java.classLoader,
            arrayOf(android.content.SharedPreferences::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getInt" -> ints[args[0] as String] ?: args[1] as Int
                "getString" -> strings[args[0] as String] ?: args[1] as? String
                "contains" -> {
                    val key = args[0] as String
                    ints.containsKey(key) || strings.containsKey(key)
                }
                "edit" -> editor
                else -> null
            }
        } as android.content.SharedPreferences

        override fun getFilesDir(): java.io.File = dir
        override fun getSharedPreferences(name: String?, mode: Int): android.content.SharedPreferences = prefs
    }
}
