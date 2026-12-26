package io.github.bqj6666.sonyear

import android.content.Context
import android.util.Log
import dev.sonypods.config.CloudModelInfoNetwork
import dev.sonypods.config.CloudModelInfoStore
import dev.sonypods.data.SonyHeadphoneUiState
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * App-process manager for fetching the official Sony cloud model catalog
 * and caching the matched model render PNG into [IconStore.cloudFile].
 */
object SonyCloudImageManager {
    private const val TAG = "SonyEar/CloudImage"
    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 12_000
    private const val MAX_DOWNLOAD_BYTES = 4 * 1024 * 1024

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val catalogMutex = Mutex()
    private val inFlightUrls = ConcurrentHashMap.newKeySet<String>()
    private val inFlightModels = ConcurrentHashMap.newKeySet<String>()
    private val failedUrls = ConcurrentHashMap.newKeySet<String>()
    private val failedModels = ConcurrentHashMap.newKeySet<String>()

    fun onState(context: Context, state: SonyHeadphoneUiState, onCatalogUpdated: () -> Unit = {}) {
        val app = context.applicationContext ?: context
        if (state.connectedDevice == null) return
        val modelName = state.deviceInfo.modelName?.takeIf { it.isNotBlank() }
        val imageUrl = state.deviceInfo.modelImageUrl?.takeIf { it.isNotBlank() }
        val leftUrl = state.deviceInfo.modelLeftImageUrl?.takeIf { it.isNotBlank() }
        val rightUrl = state.deviceInfo.modelRightImageUrl?.takeIf { it.isNotBlank() }

        if (imageUrl != null && imageUrl != IconStore.savedCloudUrl(app) && leftUrl == null && rightUrl == null) {
            IconStore.clearCloudSideIcons(app)
        }
        if (imageUrl != null) {
            ensureImageDownloaded(app, imageUrl)
        } else if (modelName != null) {
            ensureCatalogForModel(app, modelName, onCatalogUpdated)
        }
        if (leftUrl != null) {
            ensureSideImageDownloaded(
                context = app,
                imageUrl = leftUrl,
                fmtKey = CLOUD_LEFT_ICON_FMT_KEY,
                savedUrl = { IconStore.savedCloudLeftUrl(app) },
                hasFile = { IconStore.hasCloudLeft(app) },
                save = { url, png -> IconStore.saveCloudLeft(app, url, png) },
            )
        }
        if (rightUrl != null) {
            ensureSideImageDownloaded(
                context = app,
                imageUrl = rightUrl,
                fmtKey = CLOUD_RIGHT_ICON_FMT_KEY,
                savedUrl = { IconStore.savedCloudRightUrl(app) },
                hasFile = { IconStore.hasCloudRight(app) },
                save = { url, png -> IconStore.saveCloudRight(app, url, png) },
            )
        }
    }

    private fun ensureCatalogForModel(
        context: Context,
        modelName: String,
        onCatalogUpdated: () -> Unit,
    ) {
        val normalized = modelName.trim().lowercase(Locale.ROOT)
        if (normalized in failedModels || !inFlightModels.add(normalized)) return
        scope.launch {
            try {
                catalogMutex.withLock {
                    if (normalized in failedModels) return@withLock
                    val prefs = CloudModelInfoStore.preferences(context)
                    val existing = CloudModelInfoStore.parseRecords(CloudModelInfoStore.readCachedJson(prefs))
                    if (existing.any { it.modelName?.trim()?.lowercase(Locale.ROOT) == normalized }) {
                        return@withLock
                    }
                    val fetched = runCatching { CloudModelInfoNetwork.fetchCatalog() }
                        .onFailure { Log.w(TAG, "cloud catalog fetch failed for $modelName", it) }
                        .getOrNull()
                        ?.takeIf { it.isNotEmpty() }
                    if (fetched == null) {
                        failedModels.add(normalized)
                        return@withLock
                    }
                    runCatching { CloudModelInfoStore.saveCachedJson(prefs, fetched) }
                        .onFailure { Log.w(TAG, "failed saving cloud catalog", it) }
                    if (fetched.any { it.modelName?.trim()?.lowercase(Locale.ROOT) == normalized }) {
                        onCatalogUpdated()
                    } else {
                        failedModels.add(normalized)
                    }
                }
            } finally {
                inFlightModels.remove(normalized)
            }
        }
    }

    private const val CLOUD_ICON_FMT_KEY = "cloud_icon_fmt"
    private const val CLOUD_LEFT_ICON_FMT_KEY = "cloud_left_icon_fmt"
    private const val CLOUD_RIGHT_ICON_FMT_KEY = "cloud_right_icon_fmt"
    private const val CLOUD_ICON_FMT_VERSION = 3

    private fun ensureImageDownloaded(context: Context, imageUrl: String) {
        ensureSideImageDownloaded(
            context = context,
            imageUrl = imageUrl,
            fmtKey = CLOUD_ICON_FMT_KEY,
            savedUrl = { IconStore.savedCloudUrl(context) },
            hasFile = { IconStore.hasCloud(context) },
            save = { url, png -> IconStore.saveCloud(context, url, png) },
        )
    }

    private fun ensureSideImageDownloaded(
        context: Context,
        imageUrl: String,
        fmtKey: String,
        savedUrl: () -> String?,
        hasFile: () -> Boolean,
        save: (String, ByteArray) -> Boolean,
    ) {
        val prefs = context.getSharedPreferences("cfg", Context.MODE_PRIVATE)
        val fmtOk = prefs.getInt(fmtKey, 0) >= CLOUD_ICON_FMT_VERSION
        if (fmtOk && imageUrl == savedUrl() && hasFile()) return
        if (imageUrl in failedUrls || !inFlightUrls.add(imageUrl)) return
        scope.launch {
            try {
                val raw = downloadBytes(imageUrl)
                if (raw == null || raw.isEmpty()) {
                    failedUrls.add(imageUrl)
                    return@launch
                }
                val png = IconStore.decodeAndNormalizePng(raw)
                if (save(imageUrl, png)) {
                    prefs.edit().putInt(fmtKey, CLOUD_ICON_FMT_VERSION).apply()
                    CtrlBus.postDcChanged()
                }
            } catch (t: Throwable) {
                failedUrls.add(imageUrl)
                Log.w(TAG, "cloud image download failed url=$imageUrl", t)
            } finally {
                inFlightUrls.remove(imageUrl)
            }
        }
    }

    private fun downloadBytes(urlString: String): ByteArray? {
        if (!urlString.startsWith("https://")) return null
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
        }
        return try {
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.use { input ->
                val buffer = ByteArray(8192)
                val out = java.io.ByteArrayOutputStream()
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_DOWNLOAD_BYTES) return null
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
        } finally {
            conn.disconnect()
        }
    }
}
