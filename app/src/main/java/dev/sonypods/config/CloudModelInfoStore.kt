package dev.sonypods.config

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * App-process local storage for the Sony cloud model catalog.
 */
object CloudModelInfoStore {
    const val PREFERENCES_NAME = "cloud_model_info_preference"
    const val PREF_KEY_MODEL_INFO_LIST_JSON = "MODEL_INFO_LIST_JSON"
    const val PREF_KEY_MODEL_INFO_LIST_JSON_SAVE_MILLIS = "MODEL_INFO_LIST_JSON_SAVE_MILLIS"

    private const val MAX_JSON_BYTES = 2 * 1024 * 1024

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun preferences(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    fun readCachedJson(prefs: SharedPreferences): String? =
        prefs.getString(PREF_KEY_MODEL_INFO_LIST_JSON, null)
            ?.takeIf { it.isNotBlank() && it.toByteArray(Charsets.UTF_8).size <= MAX_JSON_BYTES }

    fun savedAtMillis(prefs: SharedPreferences): Long =
        prefs.getLong(PREF_KEY_MODEL_INFO_LIST_JSON_SAVE_MILLIS, 0L)

    fun encodeRecords(records: List<CloudModelInfo>): String {
        val raw = json.encodeToString(ListSerializer(CloudModelInfo.serializer()), records)
        require(raw.toByteArray(Charsets.UTF_8).size <= MAX_JSON_BYTES) {
            "cloud model catalog exceeds $MAX_JSON_BYTES bytes"
        }
        return raw
    }

    fun parseRecords(raw: String?): List<CloudModelInfo> = runCatching {
        if (raw.isNullOrBlank() || raw.toByteArray(Charsets.UTF_8).size > MAX_JSON_BYTES) {
            return@runCatching emptyList()
        }
        json.decodeFromString(ListSerializer(CloudModelInfo.serializer()), raw)
    }.getOrDefault(emptyList())

    fun saveCachedJson(prefs: SharedPreferences, records: List<CloudModelInfo>): String {
        val raw = encodeRecords(records)
        prefs.edit()
            .putString(PREF_KEY_MODEL_INFO_LIST_JSON, raw)
            .putLong(PREF_KEY_MODEL_INFO_LIST_JSON_SAVE_MILLIS, System.currentTimeMillis())
            .apply()
        return raw
    }
}
