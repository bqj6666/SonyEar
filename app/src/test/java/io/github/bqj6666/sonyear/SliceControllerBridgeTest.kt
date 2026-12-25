package io.github.bqj6666.sonyear

import android.content.Context
import android.content.ContextWrapper
import android.util.AttributeSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SliceControllerBridgeTest {

    private class FakeSliceView

    private open class FakePreference {
        var key: String? = null
        var persistent: Boolean = true
        var visible: Boolean = true
        var parent: FakeGroup? = null

        fun isVisible(): Boolean = visible
    }

    private open class FakeGroup(private val ctx: Context?) {
        val children = mutableListOf<FakePreference>()

        fun getContext(): Context? = ctx

        fun findPreference(key: String): FakePreference? =
            children.firstOrNull { it.key == key }

        fun addPreference(pref: FakePreference): Boolean {
            pref.parent = this
            children.add(pref)
            return true
        }

        fun removePreference(pref: FakePreference): Boolean {
            val removed = children.remove(pref)
            if (removed && pref.parent === this) pref.parent = null
            return removed
        }
    }

    private class FakePreferenceScreen(ctx: Context?) : FakeGroup(ctx)
    private class FakePreferenceCategory(ctx: Context?) : FakeGroup(ctx)

    private class FakeSlicePreference(
        @Suppress("UNUSED_PARAMETER") ctx: Context?,
        @Suppress("UNUSED_PARAMETER") attrs: AttributeSet?,
    ) : FakePreference() {
        var mSliceView: FakeSliceView? = FakeSliceView()
    }

    private class FakeBrokenSlicePreference(
        @Suppress("UNUSED_PARAMETER") ctx: Context?,
        @Suppress("UNUSED_PARAMETER") attrs: AttributeSet?,
    ) : FakePreference() {
        var mSliceView: FakeSliceView? = null
    }

    private class FakeSlicePreferenceController(
        @Suppress("UNUSED_PARAMETER") ctx: Context?,
        val prefKey: String,
    ) {
        var mSlicePreference: FakeSlicePreference? = null
        var lastUri: Any? = null
        var started = false
        var stopped = false

        fun setSliceUri(uri: Any?) {
            lastUri = uri
        }

        fun displayPreference(screen: FakePreferenceScreen) {
            mSlicePreference = screen.findPreference(prefKey) as? FakeSlicePreference
        }

        fun onStart() {
            started = true
        }

        fun onStop() {
            stopped = true
        }
    }

    private class FakeNonBindingController(
        @Suppress("UNUSED_PARAMETER") ctx: Context?,
        @Suppress("UNUSED_PARAMETER") val prefKey: String,
    ) {
        init {
            lastInstance = this
        }

        var mSlicePreference: FakeSlicePreference? = null
        var lastUri: Any? = null
        var started = false
        var stopped = false

        fun setSliceUri(uri: Any?) {
            lastUri = uri
        }

        fun displayPreference(@Suppress("UNUSED_PARAMETER") screen: FakePreferenceScreen) {
            // Intentionally leaves mSlicePreference null to simulate a broken ROM controller.
        }

        fun onStart() {
            started = true
        }

        fun onStop() {
            stopped = true
        }

        companion object {
            var lastInstance: FakeNonBindingController? = null
        }
    }

    private fun testContext(): Context = ContextWrapper(null)

    @Test
    fun missingPreference_dynamicallyCreatesAddsBindsAndStarts() {
        val ctx = testContext()
        val screen = FakePreferenceScreen(ctx)
        val cat = FakePreferenceCategory(ctx)
        val fakeUri = "content://com.google.android.gms.nearby.fastpair/hearable_control"

        val ctrl = SliceControllerBridge.attachAndStartRaw(
            ctrlCls = FakeSlicePreferenceController::class.java,
            slicePrefCls = FakeSlicePreference::class.java,
            fallbackCtx = null,
            screen = screen,
            invisibleCat = cat,
            key = "bt_extra_control",
            uri = fakeUri,
        ) as? FakeSlicePreferenceController

        assertNotNull(ctrl)
        assertTrue(ctrl!!.started)
        assertFalse(ctrl.stopped)
        assertEquals(fakeUri, ctrl.lastUri)

        val added = screen.findPreference("bt_extra_control") as? FakeSlicePreference
        assertNotNull(added)
        assertSame(screen, added!!.parent)
        assertFalse(added.persistent)
        assertFalse(added.visible)
        assertSame(added, ctrl.mSlicePreference)
        assertEquals(1, screen.children.size)
    }

    @Test
    fun existingPreferenceInInvisibleCategory_movesToScreenWithoutDuplicates() {
        val ctx = testContext()
        val screen = FakePreferenceScreen(ctx)
        val cat = FakePreferenceCategory(ctx)
        val existing = FakeSlicePreference(ctx, null).apply { key = "bt_extra_control" }
        cat.addPreference(existing)

        val ctrl = SliceControllerBridge.attachAndStartRaw(
            ctrlCls = FakeSlicePreferenceController::class.java,
            slicePrefCls = FakeSlicePreference::class.java,
            fallbackCtx = ctx,
            screen = screen,
            invisibleCat = cat,
            key = "bt_extra_control",
            uri = "content://test/slice",
        ) as? FakeSlicePreferenceController

        assertNotNull(ctrl)
        assertTrue(ctrl!!.started)
        assertTrue(cat.children.isEmpty())
        assertEquals(1, screen.children.size)
        assertSame(existing, screen.findPreference("bt_extra_control"))
        assertSame(screen, existing.parent)
        assertSame(existing, ctrl.mSlicePreference)
    }

    @Test
    fun existingPreferenceOfWrongType_refusesToBindOrStart() {
        val ctx = testContext()
        val screen = FakePreferenceScreen(ctx)
        val wrong = FakePreference().apply { key = "bt_extra_control" }
        screen.addPreference(wrong)

        val ctrl = SliceControllerBridge.attachAndStartRaw(
            ctrlCls = FakeSlicePreferenceController::class.java,
            slicePrefCls = FakeSlicePreference::class.java,
            fallbackCtx = ctx,
            screen = screen,
            invisibleCat = null,
            key = "bt_extra_control",
            uri = "content://test/slice",
        )

        assertNull(ctrl)
        assertEquals(1, screen.children.size)
        assertSame(wrong, screen.findPreference("bt_extra_control"))
    }

    @Test
    fun slicePreferenceWithNullSliceView_refusesToBindOrStart() {
        val ctx = testContext()
        val screen = FakePreferenceScreen(ctx)

        val ctrl = SliceControllerBridge.attachAndStartRaw(
            ctrlCls = FakeSlicePreferenceController::class.java,
            slicePrefCls = FakeBrokenSlicePreference::class.java,
            fallbackCtx = ctx,
            screen = screen,
            invisibleCat = null,
            key = "bt_extra_control",
            uri = "content://test/slice",
        )

        assertNull(ctrl)
        assertTrue(screen.children.isEmpty())
    }

    @Test
    fun controllerLeavesSlicePreferenceNull_callsOnStopAndSkipsOnStart() {
        val ctx = testContext()
        val screen = FakePreferenceScreen(ctx)
        FakeNonBindingController.lastInstance = null

        val result = SliceControllerBridge.attachAndStartRaw(
            ctrlCls = FakeNonBindingController::class.java,
            slicePrefCls = FakeSlicePreference::class.java,
            fallbackCtx = ctx,
            screen = screen,
            invisibleCat = null,
            key = "bt_extra_control",
            uri = "content://test/slice",
        )

        assertNull(result)
        val instance = FakeNonBindingController.lastInstance
        assertNotNull(instance)
        assertTrue(instance!!.stopped)
        assertFalse(instance.started)
        // Preference was created on screen, controller failed to bind -> must not start.
        assertNotNull(screen.findPreference("bt_extra_control"))
    }

    @Test
    fun findBoundSlicePreference_handlesNullPrefAndNullSliceView() {
        val ctx = testContext()
        val ctrl = FakeSlicePreferenceController(ctx, "bt_extra_control")

        assertNull(SliceControllerBridge.findBoundSlicePreference(ctrl, FakeSlicePreference::class.java))

        val pref = FakeSlicePreference(ctx, null)
        ctrl.mSlicePreference = pref
        assertSame(pref, SliceControllerBridge.findBoundSlicePreference(ctrl, FakeSlicePreference::class.java))

        pref.mSliceView = null
        assertNull(SliceControllerBridge.findBoundSlicePreference(ctrl, FakeSlicePreference::class.java))
    }
}
