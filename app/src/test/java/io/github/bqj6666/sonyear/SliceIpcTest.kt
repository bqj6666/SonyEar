package io.github.bqj6666.sonyear

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SliceIpcTest {
    @Test
    fun recognizesHostUri() {
        assertTrue(HearableSliceProvider.isHostUri("content", "com.google.android.gms.nearby.fastpair", "/hearable_control"))
        assertFalse(HearableSliceProvider.isHostUri("content", "com.evil", "/hearable_control"))
        assertFalse(HearableSliceProvider.isHostUri("content", "com.google.android.gms.nearby.fastpair", "/other"))
    }

    @Test
    fun recognizesSystemLifecycleMethods() {
        assertTrue(HearableSliceProvider.isSystemLifecycleCall(android.os.Process.SYSTEM_UID, "pin"))
        assertTrue(HearableSliceProvider.isSystemLifecycleCall(android.os.Process.SYSTEM_UID, "unpin"))
        assertFalse(HearableSliceProvider.isSystemLifecycleCall(10123, "pin"))
        assertFalse(HearableSliceProvider.isSystemLifecycleCall(android.os.Process.SYSTEM_UID, "bind_slice"))
    }
}
