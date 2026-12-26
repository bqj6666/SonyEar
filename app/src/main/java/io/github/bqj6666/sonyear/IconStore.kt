package io.github.bqj6666.sonyear

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Popup icon store supporting both:
 * 1. User-picked override (`sony_custom_icon.png`)
 * 2. Auto-fetched official Sony model render (`sony_cloud_icon.png`)
 *
 * Served cross-process via [PrefsProvider] at `content://io.github.bqj6666.sonyear.prefs/sony_icon`
 * with zero Root requirement.
 */
object IconStore {
    private const val TAG = "SonyEar/IconStore"

    const val CUSTOM_FILE_NAME = "sony_custom_icon.png"
    const val CLOUD_FILE_NAME = "sony_cloud_icon.png"
    const val CLOUD_LEFT_FILE_NAME = "sony_cloud_left.png"
    const val CLOUD_RIGHT_FILE_NAME = "sony_cloud_right.png"
    const val FALLBACK_LEFT_FILE_NAME = "sony_fallback_left.png"
    const val FALLBACK_RIGHT_FILE_NAME = "sony_fallback_right.png"
    const val FALLBACK_CASE_FILE_NAME = "sony_fallback_case.png"
    const val CLOUD_URL_KEY = "cloud_icon_url"
    const val CLOUD_LEFT_URL_KEY = "cloud_left_icon_url"
    const val CLOUD_RIGHT_URL_KEY = "cloud_right_icon_url"
    const val FALLBACK_ICON_VER_KEY = "fallback_icon_ver"
    const val FALLBACK_ICON_VER = 1
    const val KEY_VER = "icon_ver"
    const val URI = "content://io.github.bqj6666.sonyear.prefs/sony_icon"
    const val LEFT_URI = "content://io.github.bqj6666.sonyear.prefs/sony_icon_left"
    const val RIGHT_URI = "content://io.github.bqj6666.sonyear.prefs/sony_icon_right"
    const val CASE_URI = "content://io.github.bqj6666.sonyear.prefs/sony_icon_case"
    const val MAX_BYTES = 1024 * 1024

    private val fallbackLock = Any()

    @JvmStatic
    fun customFile(ctx: Context): File = File(ctx.filesDir, CUSTOM_FILE_NAME)

    @JvmStatic
    fun cloudFile(ctx: Context): File = File(ctx.filesDir, CLOUD_FILE_NAME)

    @JvmStatic
    fun cloudLeftFile(ctx: Context): File = File(ctx.filesDir, CLOUD_LEFT_FILE_NAME)

    @JvmStatic
    fun cloudRightFile(ctx: Context): File = File(ctx.filesDir, CLOUD_RIGHT_FILE_NAME)

    /** Effective icon file served to the popup: user override takes priority over cloud artwork. */
    @JvmStatic
    fun effectiveFile(ctx: Context): File? {
        val custom = customFile(ctx)
        if (custom.exists() && custom.length() > 0) return custom
        val cloud = cloudFile(ctx)
        if (cloud.exists() && cloud.length() > 0) return cloud
        return null
    }

    /** Effective left bud icon for 3-icon Untethered Headset headers: cloud art or neutral fallback PNG. */
    @JvmStatic
    fun effectiveLeftFile(ctx: Context): File? {
        val cloud = cloudLeftFile(ctx)
        if (cloud.exists() && cloud.length() > 0) return cloud
        return ensureFallbackPng(ctx, FALLBACK_LEFT_FILE_NAME, R.drawable.ic_tws_left)
    }

    /** Effective right bud icon for 3-icon Untethered Headset headers: cloud art or neutral fallback PNG. */
    @JvmStatic
    fun effectiveRightFile(ctx: Context): File? {
        val cloud = cloudRightFile(ctx)
        if (cloud.exists() && cloud.length() > 0) return cloud
        return ensureFallbackPng(ctx, FALLBACK_RIGHT_FILE_NAME, R.drawable.ic_tws_right)
    }

    /** Effective charging case icon for 3-icon Untethered Headset headers (neutral fallback PNG). */
    @JvmStatic
    fun effectiveCaseFile(ctx: Context): File? =
        ensureFallbackPng(ctx, FALLBACK_CASE_FILE_NAME, R.drawable.ic_tws_case)

    private fun ensureFallbackPng(ctx: Context, fileName: String, drawableRes: Int): File? {
        synchronized(fallbackLock) {
            return try {
                val target = File(ctx.filesDir, fileName)
                val sp = ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE)
                val verKey = "${FALLBACK_ICON_VER_KEY}_$fileName"
                if (target.exists() && target.length() > 0 && sp.getInt(verKey, 0) == FALLBACK_ICON_VER) {
                    return target
                }
                val drawable = ctx.getDrawable(drawableRes) ?: return null
                val size = 256
                val inset = 24
                val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                val png = try {
                    val canvas = android.graphics.Canvas(bmp)
                    drawable.setBounds(inset, inset, size - inset, size - inset)
                    drawable.draw(canvas)
                    ByteArrayOutputStream().use { out ->
                        if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                            throw IOException("Fallback PNG encoding failed")
                        }
                        out.toByteArray()
                    }
                } finally {
                    bmp.recycle()
                }
                replaceLocal(target, png)
                sp.edit().putInt(verKey, FALLBACK_ICON_VER).apply()
                target
            } catch (t: Throwable) {
                Log.w(TAG, "ensureFallbackPng failed for $fileName", t)
                null
            }
        }
    }

    @JvmStatic
    fun hasCustom(ctx: Context?): Boolean {
        val c = ctx ?: return false
        return runCatching { customFile(c).let { it.exists() && it.length() > 0 } }.getOrDefault(false)
    }

    @JvmStatic
    fun hasCloud(ctx: Context?): Boolean {
        val c = ctx ?: return false
        return runCatching { cloudFile(c).let { it.exists() && it.length() > 0 } }.getOrDefault(false)
    }

    @JvmStatic
    fun hasCloudLeft(ctx: Context?): Boolean {
        val c = ctx ?: return false
        return runCatching { cloudLeftFile(c).let { it.exists() && it.length() > 0 } }.getOrDefault(false)
    }

    @JvmStatic
    fun hasCloudRight(ctx: Context?): Boolean {
        val c = ctx ?: return false
        return runCatching { cloudRightFile(c).let { it.exists() && it.length() > 0 } }.getOrDefault(false)
    }

    @JvmStatic
    fun version(ctx: Context?): Int =
        ctx?.getSharedPreferences("cfg", Context.MODE_PRIVATE)?.getInt(KEY_VER, 0) ?: 0

    @JvmStatic
    fun savedCloudUrl(ctx: Context?): String? =
        ctx?.getSharedPreferences("cfg", Context.MODE_PRIVATE)?.getString(CLOUD_URL_KEY, null)

    @JvmStatic
    fun savedCloudLeftUrl(ctx: Context?): String? =
        ctx?.getSharedPreferences("cfg", Context.MODE_PRIVATE)?.getString(CLOUD_LEFT_URL_KEY, null)

    @JvmStatic
    fun savedCloudRightUrl(ctx: Context?): String? =
        ctx?.getSharedPreferences("cfg", Context.MODE_PRIVATE)?.getString(CLOUD_RIGHT_URL_KEY, null)

    @JvmStatic
    fun saveCustom(ctx: Context?, png: ByteArray): Boolean {
        val c = ctx ?: return false
        if (png.isEmpty() || png.size > MAX_BYTES) return false
        return try {
            replaceLocal(customFile(c), png)
            bump(c)
            Log.i(TAG, "custom icon saved: ${png.size}B ver=${version(c)}")
            true
        } catch (t: Throwable) {
            Log.e(TAG, "saveCustom failed", t)
            false
        }
    }

    @JvmStatic
    fun clearCustom(ctx: Context?): Boolean {
        val c = ctx ?: return false
        return try {
            customFile(c).delete()
            bump(c)
            Log.i(TAG, "custom icon cleared, ver=${version(c)}")
            true
        } catch (t: Throwable) {
            Log.e(TAG, "clearCustom failed", t)
            false
        }
    }

    @JvmStatic
    fun saveCloud(ctx: Context?, url: String, png: ByteArray): Boolean {
        val c = ctx ?: return false
        return saveCloudAsset(c, cloudFile(c), CLOUD_URL_KEY, url, png, "cloud icon")
    }

    @JvmStatic
    fun saveCloudLeft(ctx: Context?, url: String, png: ByteArray): Boolean {
        val c = ctx ?: return false
        return saveCloudAsset(c, cloudLeftFile(c), CLOUD_LEFT_URL_KEY, url, png, "cloud left icon")
    }

    @JvmStatic
    fun saveCloudRight(ctx: Context?, url: String, png: ByteArray): Boolean {
        val c = ctx ?: return false
        return saveCloudAsset(c, cloudRightFile(c), CLOUD_RIGHT_URL_KEY, url, png, "cloud right icon")
    }

    @JvmStatic
    fun clearCloudSideIcons(ctx: Context?) {
        val c = ctx ?: return
        runCatching {
            val leftExisted = cloudLeftFile(c).delete()
            val rightExisted = cloudRightFile(c).delete()
            val sp = c.getSharedPreferences("cfg", Context.MODE_PRIVATE)
            val hadUrls = sp.contains(CLOUD_LEFT_URL_KEY) || sp.contains(CLOUD_RIGHT_URL_KEY)
            if (leftExisted || rightExisted || hadUrls) {
                sp.edit()
                    .remove(CLOUD_LEFT_URL_KEY)
                    .remove(CLOUD_RIGHT_URL_KEY)
                    .apply()
                if (leftExisted || rightExisted) {
                    bump(c)
                }
            }
        }
    }

    private fun saveCloudAsset(
        ctx: Context,
        target: File,
        urlKey: String,
        url: String,
        png: ByteArray,
        label: String,
    ): Boolean {
        if (png.isEmpty() || png.size > MAX_BYTES) return false
        return try {
            replaceLocal(target, png)
            ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE).edit()
                .putString(urlKey, url)
                .apply()
            bump(ctx)
            Log.i(TAG, "$label saved: ${png.size}B ver=${version(ctx)}")
            true
        } catch (t: Throwable) {
            Log.e(TAG, "$label save failed", t)
            false
        }
    }

    fun readPng(ctx: Context, uri: Uri): ByteArray {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            ?: throw IOException("Cannot open the selected image")
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw IOException("Cannot decode the selected image")
        }
        var sample = 1
        while (bounds.outWidth / sample > 1024 || bounds.outHeight / sample > 1024) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: throw IOException("Cannot decode the selected image")
        try {
            return compressBitmapToPng(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    fun decodeAndNormalizePng(rawBytes: ByteArray): ByteArray {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw IOException("Cannot decode downloaded image")
        }
        var sample = 1
        while (bounds.outWidth / sample > 1024 || bounds.outHeight / sample > 1024) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts)
            ?: throw IOException("Cannot decode downloaded image")
        try {
            return compressBitmapToPng(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    /**
     * Returns tight opaque bounding box `[left, top, rightExclusive, bottomExclusive]`
     * for an ARGB pixel buffer, or `null` when all pixels fall below [alphaThreshold].
     */
    @JvmStatic
    @JvmOverloads
    fun findOpaqueBounds(
        pixels: IntArray,
        width: Int,
        height: Int,
        alphaThreshold: Int = 12,
    ): IntArray? {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return null
        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1
        for (y in 0 until height) {
            val rowOff = y * width
            for (x in 0 until width) {
                val alpha = (pixels[rowOff + x] ushr 24) and 0xFF
                if (alpha >= alphaThreshold) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        return if (maxX >= minX && maxY >= minY) intArrayOf(minX, minY, maxX + 1, maxY + 1) else null
    }

    private fun compressBitmapToPng(bitmap: Bitmap): ByteArray {
        val srcW = bitmap.width
        val srcH = bitmap.height
        val argb = if (bitmap.config == Bitmap.Config.ARGB_8888) bitmap else {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        }
        val bounds = try {
            val src = argb ?: bitmap
            val pixels = IntArray(srcW * srcH)
            src.getPixels(pixels, 0, srcW, 0, 0, srcW, srcH)
            findOpaqueBounds(pixels, srcW, srcH)
        } catch (_: Throwable) {
            null
        } finally {
            if (argb != null && argb !== bitmap) argb.recycle()
        }
        val srcRect = if (bounds != null) {
            android.graphics.Rect(bounds[0], bounds[1], bounds[2], bounds[3])
        } else {
            android.graphics.Rect(0, 0, srcW, srcH)
        }
        val cropW = srcRect.width()
        val cropH = srcRect.height()
        val longSide = maxOf(cropW, cropH)
        return encodePng(longSide) { target ->
            val square = Bitmap.createBitmap(target, target, Bitmap.Config.ARGB_8888)
            val usable = maxOf(1f, target * 0.94f)
            val scale = usable / longSide.toFloat()
            val dstW = maxOf(1, Math.round(cropW * scale))
            val dstH = maxOf(1, Math.round(cropH * scale))
            val left = (target - dstW) / 2f
            val top = (target - dstH) / 2f
            try {
                val canvas = android.graphics.Canvas(square)
                val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
                val dst = android.graphics.RectF(left, top, left + dstW, top + dstH)
                canvas.drawBitmap(bitmap, srcRect, dst, paint)
                ByteArrayOutputStream().use { out ->
                    if (!square.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                        throw IOException("PNG encoding failed")
                    }
                    out.toByteArray()
                }
            } finally {
                square.recycle()
            }
        }
    }

    internal fun encodePng(longSide: Int, encode: (Int) -> ByteArray): ByteArray {
        require(longSide > 0)
        var target = minOf(longSide, 512)
        repeat(4) {
            val png = encode(target)
            if (png.isEmpty()) throw IOException("PNG encoding failed")
            if (png.size <= MAX_BYTES) return png
            target = (target * 0.75f).toInt()
            if (target < 128) throw IOException("Image exceeds 1 MB")
        }
        throw IOException("Image exceeds 1 MB")
    }

    internal fun replaceLocal(file: File, png: ByteArray) {
        require(png.isNotEmpty() && png.size <= MAX_BYTES)
        val tmp = File.createTempFile("sonyear-icon-", ".png", file.parentFile)
        try {
            tmp.outputStream().use { out ->
                out.write(png)
                out.fd.sync()
            }
            Files.move(
                tmp.toPath(),
                file.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } finally {
            tmp.delete()
        }
    }

    private fun bump(ctx: Context) {
        val sp = ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE)
        sp.edit().putInt(KEY_VER, sp.getInt(KEY_VER, 0) + 1).apply()
    }
}
