package dev.sonypods.config

/**
 * Lightweight app-local config shim for the decoupled Sony Tandem core.
 * Safe Listening polling is driven directly by the UI lifecycle in SonyEar.
 */
object ConfigManager {
    const val SC_SL_MODE_UNKNOWN = -1
    const val SC_SL_MODE_OFF = 0
    const val SC_SL_MODE_ON = 1

    data class Snapshot(
        val scSafeListeningMode: Int = SC_SL_MODE_OFF,
    )

    @Volatile
    private var snapshot = Snapshot()

    fun current(): Snapshot = snapshot

    fun setSafeListeningMode(mode: Int) {
        snapshot = snapshot.copy(scSafeListeningMode = mode)
    }
}
