package dev.sonypods.hook

/**
 * Lightweight logger shim for the decoupled Sony Tandem core.
 * Writes to Android logcat and forwards to an optional sink (wired to AppLog in the app process).
 */
object Log {
    @Volatile
    var sink: ((priority: Int, tag: String, message: String) -> Unit)? = null

    private fun emit(priority: Int, tag: String, message: String, throwable: Throwable? = null) {
        val text = if (throwable == null) {
            message
        } else {
            "$message\n${android.util.Log.getStackTraceString(throwable)}"
        }
        runCatching { android.util.Log.println(priority, tag, text) }
        runCatching { sink?.invoke(priority, tag, text) }
    }

    fun v(tag: String, message: String) = emit(android.util.Log.VERBOSE, tag, message)

    fun i(tag: String, message: String) = emit(android.util.Log.INFO, tag, message)

    fun d(tag: String, message: String) = emit(android.util.Log.DEBUG, tag, message)

    fun d(tag: String, message: String, throwable: Throwable) =
        emit(android.util.Log.DEBUG, tag, message, throwable)

    fun w(tag: String, message: String) = emit(android.util.Log.WARN, tag, message)

    fun w(tag: String, message: String, throwable: Throwable) =
        emit(android.util.Log.WARN, tag, message, throwable)

    fun e(tag: String, message: String) = emit(android.util.Log.ERROR, tag, message)

    fun e(tag: String, message: String, throwable: Throwable) =
        emit(android.util.Log.ERROR, tag, message, throwable)
}
