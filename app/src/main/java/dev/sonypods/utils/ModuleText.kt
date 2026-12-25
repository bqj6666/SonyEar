package dev.sonypods.utils

import android.content.Context

/**
 * Resolves module string resources from the SonyEar app or any hooked host process.
 */
object ModuleText {
    private const val MODULE_PACKAGE = "io.github.bqj6666.sonyear"

    fun get(context: Context, resId: Int, vararg args: Any?): String = runCatching {
        val ctx = if (context.packageName == MODULE_PACKAGE) context else context.createPackageContext(
            MODULE_PACKAGE,
            Context.CONTEXT_IGNORE_SECURITY,
        )
        if (args.isEmpty()) ctx.resources.getString(resId) else ctx.resources.getString(resId, *args)
    }.getOrDefault("")
}
