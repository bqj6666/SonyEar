package io.github.bqj6666.sonyear

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HookIpcTest {
    private val ownUid = 10100
    private val gmsUid = 10020
    private val settingsUid = 1000
    private val sysUiUid = 10050
    private val scUid = 10200
    private val evilUid = 10999

    private val resolver: (String) -> Int = { pkg ->
        when (pkg) {
            HookIpc.GMS -> gmsUid
            HookIpc.SETTINGS -> settingsUid
            HookIpc.SYSTEM_UI -> sysUiUid
            HookIpc.SOUND_CONNECT -> scUid
            else -> throw IllegalArgumentException("unknown $pkg")
        }
    }

    @Test
    fun allowsOwnUidAlways() {
        assertTrue(HookIpc.allows(ownUid, ownUid, allowSettings = false, allowSoundConnect = false, installedUid = resolver))
    }

    @Test
    fun allowsGmsAlways() {
        assertTrue(HookIpc.allows(gmsUid, ownUid, allowSettings = false, allowSoundConnect = false, installedUid = resolver))
    }

    @Test
    fun respectsSettingsFlag() {
        assertTrue(HookIpc.allows(settingsUid, ownUid, allowSettings = true, allowSoundConnect = false, installedUid = resolver))
        assertFalse(HookIpc.allows(settingsUid, ownUid, allowSettings = false, allowSoundConnect = false, installedUid = resolver))
    }

    @Test
    fun respectsSoundConnectFlag() {
        assertTrue(HookIpc.allows(scUid, ownUid, allowSettings = false, allowSoundConnect = true, installedUid = resolver))
        assertFalse(HookIpc.allows(scUid, ownUid, allowSettings = true, allowSoundConnect = false, installedUid = resolver))
    }

    @Test
    fun respectsSystemUiFlag() {
        assertTrue(HookIpc.allows(sysUiUid, ownUid, allowSettings = false, allowSoundConnect = false, allowSystemUi = true, installedUid = resolver))
        assertFalse(HookIpc.allows(sysUiUid, ownUid, allowSettings = true, allowSoundConnect = true, allowSystemUi = false, installedUid = resolver))
    }

    @Test
    fun matchesAppIdAcrossMultiUserAndRejectsNegativeUid() {
        assertTrue(HookIpc.allows(100000 + sysUiUid, ownUid, allowSettings = false, allowSoundConnect = false, allowSystemUi = true, installedUid = resolver))
        assertTrue(HookIpc.allows(100000 + settingsUid, ownUid, allowSettings = true, allowSoundConnect = false, allowSystemUi = false, installedUid = resolver))
        assertFalse(HookIpc.allows(-1, ownUid, allowSettings = true, allowSoundConnect = true, allowSystemUi = true, installedUid = resolver))
    }

    @Test
    fun rejectsUntrustedUid() {
        assertFalse(HookIpc.allows(evilUid, ownUid, allowSettings = true, allowSoundConnect = true, allowSystemUi = true, installedUid = resolver))
    }

    @Test
    fun allowsExpectedHookEventsAndRejectsUnknown() {
        assertTrue(PrefsProvider.isAllowedHookEvent(EnvProbe.ACTION_FASTPAIR_PONG))
        assertTrue(PrefsProvider.isAllowedHookEvent(EnvProbe.ACTION_SYSTEMUI_PONG))
        assertTrue(PrefsProvider.isAllowedHookEvent(PrefsProvider.ACTION_FP_CONNECTED))
        assertTrue(PrefsProvider.isAllowedHookEvent(PrefsProvider.ACTION_LE_ADDR_FOUND))
        assertTrue(PrefsProvider.isAllowedHookEvent(HeadsetReceiver.ACTION_OFFICIAL_LEASE_ACQUIRE))
        assertTrue(PrefsProvider.isAllowedHookEvent(HeadsetReceiver.ACTION_OFFICIAL_LEASE_RELEASE))
        assertFalse(PrefsProvider.isAllowedHookEvent("io.github.bqj6666.sonyear.EVIL"))
        assertFalse(PrefsProvider.isAllowedHookEvent(null))
    }

    @Test
    fun classifiesBroadcastEventsCorrectly() {
        assertTrue(PrefsProvider.isBroadcastEvent(EnvProbe.ACTION_FASTPAIR_PONG))
        assertTrue(PrefsProvider.isBroadcastEvent(EnvProbe.ACTION_SYSTEMUI_PONG))
        assertTrue(PrefsProvider.isBroadcastEvent(PrefsProvider.ACTION_FP_CONNECTED))
        assertTrue(PrefsProvider.isBroadcastEvent(PrefsProvider.ACTION_LE_ADDR_FOUND))
        assertFalse(PrefsProvider.isBroadcastEvent(AncBridge.ACTION_FP_MODE_CHANGED))
        assertFalse(PrefsProvider.isBroadcastEvent(HeadsetReceiver.ACTION_OFFICIAL_LEASE_ACQUIRE))
        assertFalse(PrefsProvider.isBroadcastEvent(HeadsetReceiver.ACTION_OFFICIAL_LEASE_RELEASE))
        assertFalse(PrefsProvider.isBroadcastEvent(null))
    }

    @Test
    fun matchesPackageUid_supportsMultiUserAndHandlesErrors() {
        assertTrue(HookIpc.matchesPackageUid(sysUiUid, HookIpc.SYSTEM_UI, resolver))
        assertTrue(HookIpc.matchesPackageUid(100000 + sysUiUid, HookIpc.SYSTEM_UI, resolver))
        assertFalse(HookIpc.matchesPackageUid(settingsUid, HookIpc.SYSTEM_UI, resolver))
        assertFalse(HookIpc.matchesPackageUid(-1, HookIpc.SYSTEM_UI, resolver))
        assertFalse(HookIpc.matchesPackageUid(evilUid, "com.missing.pkg", resolver))
    }
}
