package io.github.bqj6666.sonyear

import android.content.Context
import android.net.Uri
import android.util.AttributeSet
import android.util.Log
import java.lang.reflect.Field

/**
 * Reflection helper that safely ensures a valid `SlicePreference` (with non-null `SliceView`)
 * is bound on `PreferenceScreen` before starting `SlicePreferenceController`.
 *
 * On Android 15 QPR2 / 16+, `bluetooth_device_details_fragment.xml` no longer declares
 * `bt_extra_control`, so calling `SlicePreferenceController.onStart()` blindly triggers a
 * fatal `NullPointerException` in `SlicePreferenceController.onChanged()`.
 */
internal object SliceControllerBridge {
    private const val TAG = "SonyEar"

    fun hasValidSliceView(slicePref: Any?): Boolean {
        if (slicePref == null) return false
        val field = findField(slicePref.javaClass) { f ->
            f.name == "mSliceView" || f.type.simpleName == "SliceView"
        } ?: return true
        return runCatching {
            field.isAccessible = true
            field.get(slicePref) != null
        }.getOrDefault(false)
    }

    fun findBoundSlicePreference(ctrl: Any?, slicePrefCls: Class<*>?): Any? {
        if (ctrl == null) return null
        val namedField = findField(ctrl.javaClass) { it.name == "mSlicePreference" }
        if (namedField != null) {
            val value = runCatching {
                namedField.isAccessible = true
                namedField.get(ctrl)
            }.getOrNull() ?: return null
            if (slicePrefCls != null && !slicePrefCls.isInstance(value)) return null
            return value.takeIf { hasValidSliceView(it) }
        }
        val typedField = findField(ctrl.javaClass) { f ->
            (slicePrefCls != null && slicePrefCls.isAssignableFrom(f.type)) ||
                f.type.simpleName == "SlicePreference"
        } ?: return null
        val value = runCatching {
            typedField.isAccessible = true
            typedField.get(ctrl)
        }.getOrNull() ?: return null
        if (slicePrefCls != null && !slicePrefCls.isInstance(value)) return null
        return value.takeIf { hasValidSliceView(it) }
    }

    fun ensureSlicePreference(
        slicePrefCls: Class<*>,
        fallbackCtx: Context?,
        screen: Any,
        invisibleCat: Any?,
        key: String,
    ): Any? {
        val existing = HookHelper.callMethod(screen, "findPreference", key)
            ?: invisibleCat?.let { HookHelper.callMethod(it, "findPreference", key) }

        if (existing != null) {
            if (!slicePrefCls.isInstance(existing) || !hasValidSliceView(existing)) {
                Log.w(TAG, "SlicePreference '$key' invalid type/view: ${existing.javaClass.name}")
                return null
            }
            val parent = HookHelper.callMethod(existing, "getParent")
            if (parent != null && parent !== screen) {
                HookHelper.callMethod(parent, "removePreference", existing)
                HookHelper.callMethod(screen, "addPreference", existing)
            }
            return existing
        }

        val prefCtx = (HookHelper.callMethod(screen, "getContext") as? Context)
            ?: fallbackCtx
            ?: return null

        val created = instantiateSlicePreference(slicePrefCls, prefCtx) ?: return null
        if (!hasValidSliceView(created)) {
            Log.w(TAG, "Created SlicePreference '$key' has null SliceView; aborting")
            return null
        }

        HookHelper.callMethod(created, "setKey", key)
        HookHelper.callMethod(created, "setPersistent", false)
        HookHelper.callMethod(created, "setVisible", false)
        HookHelper.callMethod(screen, "addPreference", created)

        val verified = HookHelper.callMethod(screen, "findPreference", key)
        if (verified == null || !slicePrefCls.isInstance(verified) || !hasValidSliceView(verified)) {
            Log.w(TAG, "Failed to verify added SlicePreference '$key' on screen")
            return null
        }
        return verified
    }

    fun attachAndStart(
        ctrlCls: Class<*>,
        slicePrefCls: Class<*>,
        fallbackCtx: Context?,
        screen: Any,
        invisibleCat: Any?,
        key: String,
        uri: Uri,
    ): Any? = attachAndStartRaw(ctrlCls, slicePrefCls, fallbackCtx, screen, invisibleCat, key, uri)

    internal fun attachAndStartRaw(
        ctrlCls: Class<*>,
        slicePrefCls: Class<*>,
        fallbackCtx: Context?,
        screen: Any,
        invisibleCat: Any?,
        key: String,
        uri: Any?,
    ): Any? {
        ensureSlicePreference(slicePrefCls, fallbackCtx, screen, invisibleCat, key) ?: return null
        val prefCtx = (HookHelper.callMethod(screen, "getContext") as? Context)
            ?: fallbackCtx
            ?: return null
        val ctrl = runCatching {
            val ctor = ctrlCls.getDeclaredConstructor(Context::class.java, String::class.java)
            ctor.isAccessible = true
            ctor.newInstance(prefCtx, key)
        }.onFailure {
            Log.w(TAG, "Failed to construct ${ctrlCls.name}: $it")
        }.getOrNull() ?: return null

        HookHelper.callMethod(ctrl, "setSliceUri", uri)
        HookHelper.callMethod(ctrl, "displayPreference", screen)

        if (findBoundSlicePreference(ctrl, slicePrefCls) == null) {
            Log.w(TAG, "SlicePreferenceController did not bind valid SlicePreference for '$key'; skipping onStart")
            runCatching { HookHelper.callMethod(ctrl, "onStop") }
            return null
        }

        HookHelper.callMethod(ctrl, "onStart")
        return ctrl
    }

    private fun instantiateSlicePreference(slicePrefCls: Class<*>, ctx: Context): Any? {
        runCatching {
            val ctor = slicePrefCls.getDeclaredConstructor(Context::class.java, AttributeSet::class.java)
            ctor.isAccessible = true
            return ctor.newInstance(ctx, null)
        }
        return runCatching {
            val ctor = slicePrefCls.getDeclaredConstructor(Context::class.java)
            ctor.isAccessible = true
            ctor.newInstance(ctx)
        }.onFailure {
            Log.w(TAG, "Failed to instantiate ${slicePrefCls.name}: $it")
        }.getOrNull()
    }

    private fun findField(cls: Class<*>, predicate: (Field) -> Boolean): Field? {
        var cur: Class<*>? = cls
        while (cur != null && cur != Any::class.java) {
            val match = cur.declaredFields.firstOrNull(predicate)
            if (match != null) return match
            cur = cur.superclass
        }
        return null
    }
}
