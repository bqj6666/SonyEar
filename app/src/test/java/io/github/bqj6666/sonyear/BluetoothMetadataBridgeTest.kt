package io.github.bqj6666.sonyear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BluetoothMetadataBridgeTest {

    private val twsSnapshot = BluetoothMetadataBridge.DeviceMetaSnapshot(
        connected = true,
        ready = true,
        connectedAddress = "AC:80:0A:FE:23:AA",
        officialEnabled = true,
        selfDrawPanel = false,
        hasIcon = true,
        iconVer = 3,
        formFactor = BatteryStore.FORM_TRUE_WIRELESS,
        battSingle = -1,
        battLeft = 92,
        battRight = 85,
        battCase = 43,
        battSystem = 90,
    )

    @Test
    fun overallBattery_prefersSingleThenMinBudsThenCaseThenSystem() {
        assertEquals(77, BluetoothMetadataBridge.overallBattery(twsSnapshot.copy(battSingle = 77)))
        assertEquals(85, BluetoothMetadataBridge.overallBattery(twsSnapshot))
        assertEquals(92, BluetoothMetadataBridge.overallBattery(twsSnapshot.copy(battRight = -1)))
        assertEquals(43, BluetoothMetadataBridge.overallBattery(twsSnapshot.copy(battLeft = -1, battRight = -1)))
        assertEquals(90, BluetoothMetadataBridge.overallBattery(twsSnapshot.copy(battLeft = -1, battRight = -1, battCase = -1)))
        assertEquals(-1, BluetoothMetadataBridge.overallBattery(BluetoothMetadataBridge.DeviceMetaSnapshot()))
    }

    @Test
    fun upsertXmlTag_replacesExistingOrAppends() {
        val raw = "<FOO>bar</FOO><DEVICE_SETTINGS_CONFIG_PACKAGE_NAME>old.pkg</DEVICE_SETTINGS_CONFIG_PACKAGE_NAME>"
        val updated = BluetoothMetadataBridge.upsertXmlTag(raw, "DEVICE_SETTINGS_CONFIG_PACKAGE_NAME", "new.pkg")
        assertEquals("<FOO>bar</FOO><DEVICE_SETTINGS_CONFIG_PACKAGE_NAME>new.pkg</DEVICE_SETTINGS_CONFIG_PACKAGE_NAME>", updated)
        val appended = BluetoothMetadataBridge.upsertXmlTag(updated, "BAR", "baz")
        assertTrue(appended.endsWith("<BAR>baz</BAR>"))
    }

    @Test
    fun resolveMetadata_fastPairFieldsRespectsFlagsAndInjectsSliceForSystemUi() {
        val settingsBytes = BluetoothMetadataBridge.resolveMetadata(
            key = BluetoothMetadataBridge.METADATA_FAST_PAIR_CUSTOMIZED_FIELDS,
            original = "<OTHER>1</OTHER>".toByteArray(),
            address = "AC:80:0A:FE:23:AA",
            snapshot = twsSnapshot,
            isSystemUi = false,
        )!!
        val settingsXml = settingsBytes.toString(Charsets.UTF_8)
        assertTrue(settingsXml.contains("<OTHER>1</OTHER>"))
        assertTrue(settingsXml.contains("<DEVICE_SETTINGS_CONFIG_PACKAGE_NAME>${HookIpc.APP}</DEVICE_SETTINGS_CONFIG_PACKAGE_NAME>"))
        assertTrue(settingsXml.contains("<DEVICE_SETTINGS_CONFIG_CLASS>${DeviceSettingsConfigService::class.java.name}</DEVICE_SETTINGS_CONFIG_CLASS>"))
        assertTrue(settingsXml.contains("<DEVICE_SETTINGS_CONFIG_ACTION>${DeviceSettingsCore.ACTION_DEVICE_SETTINGS_CONFIG}</DEVICE_SETTINGS_CONFIG_ACTION>"))
        assertTrue(!settingsXml.contains(BluetoothMetadataBridge.KEY_HEARABLE_CONTROL_SLICE))

        // Settings self-draw mode passes through; SystemUI still receives metadata + Slice fallback.
        assertNull(
            BluetoothMetadataBridge.resolveMetadata(
                key = BluetoothMetadataBridge.METADATA_FAST_PAIR_CUSTOMIZED_FIELDS,
                original = null,
                address = "AC:80:0A:FE:23:AA",
                snapshot = twsSnapshot.copy(selfDrawPanel = true),
                isSystemUi = false,
            ),
        )
        val sysUiXml = BluetoothMetadataBridge.resolveMetadata(
            key = BluetoothMetadataBridge.METADATA_FAST_PAIR_CUSTOMIZED_FIELDS,
            original = null,
            address = "AC:80:0A:FE:23:AA",
            snapshot = twsSnapshot.copy(selfDrawPanel = true),
            isSystemUi = true,
        )!!.toString(Charsets.UTF_8)
        assertTrue(sysUiXml.contains("<DEVICE_SETTINGS_CONFIG_PACKAGE_NAME>${HookIpc.APP}</DEVICE_SETTINGS_CONFIG_PACKAGE_NAME>"))
        assertTrue(sysUiXml.contains("<${BluetoothMetadataBridge.KEY_HEARABLE_CONTROL_SLICE}>content://${HearableSliceProvider.AUTHORITY}/hearable"))
        assertTrue(sysUiXml.contains("view_width=</${BluetoothMetadataBridge.KEY_HEARABLE_CONTROL_SLICE}>"))

        // Existing Slice tag is preserved verbatim.
        val existingSlice = "<${BluetoothMetadataBridge.KEY_HEARABLE_CONTROL_SLICE}>content://custom/slice</${BluetoothMetadataBridge.KEY_HEARABLE_CONTROL_SLICE}>"
        val preserved = BluetoothMetadataBridge.resolveMetadata(
            key = BluetoothMetadataBridge.METADATA_FAST_PAIR_CUSTOMIZED_FIELDS,
            original = existingSlice.toByteArray(),
            address = "AC:80:0A:FE:23:AA",
            snapshot = twsSnapshot,
            isSystemUi = true,
        )!!.toString(Charsets.UTF_8)
        assertTrue(preserved.contains(existingSlice))

        // Official toggle disabled passes through even for SystemUI.
        assertNull(
            BluetoothMetadataBridge.resolveMetadata(
                key = BluetoothMetadataBridge.METADATA_FAST_PAIR_CUSTOMIZED_FIELDS,
                original = null,
                address = "AC:80:0A:FE:23:AA",
                snapshot = twsSnapshot.copy(officialEnabled = false),
                isSystemUi = true,
            ),
        )
    }

    @Test
    fun resolveMetadata_iconDeviceTypeAndBatteryPreserveOriginal() {
        assertEquals(
            "${IconStore.URI}?v=3",
            BluetoothMetadataBridge.resolveMetadata(
                key = BluetoothMetadataBridge.METADATA_MAIN_ICON,
                original = null,
                address = "AC:80:0A:FE:23:AA",
                snapshot = twsSnapshot,
                isSystemUi = false,
            )!!.toString(Charsets.UTF_8),
        )
        assertNull(
            BluetoothMetadataBridge.resolveMetadata(
                key = BluetoothMetadataBridge.METADATA_MAIN_ICON,
                original = "content://existing".toByteArray(),
                address = "AC:80:0A:FE:23:AA",
                snapshot = twsSnapshot,
                isSystemUi = false,
            ),
        )
        assertNull(
            BluetoothMetadataBridge.resolveMetadata(
                key = BluetoothMetadataBridge.METADATA_MAIN_ICON,
                original = null,
                address = "AC:80:0A:FE:23:AA",
                snapshot = twsSnapshot.copy(hasIcon = false),
                isSystemUi = false,
            ),
        )

        assertEquals(
            BluetoothMetadataBridge.DEVICE_TYPE_DEFAULT,
            BluetoothMetadataBridge.resolveMetadata(
                key = BluetoothMetadataBridge.METADATA_DEVICE_TYPE,
                original = ByteArray(0),
                address = "AC:80:0A:FE:23:AA",
                snapshot = twsSnapshot,
                isSystemUi = true,
            )!!.toString(Charsets.UTF_8),
        )

        assertEquals(
            "85",
            BluetoothMetadataBridge.resolveMetadata(
                key = BluetoothMetadataBridge.METADATA_MAIN_BATTERY,
                original = null,
                address = "ac:80:0a:fe:23:aa",
                snapshot = twsSnapshot,
                isSystemUi = false,
            )!!.toString(Charsets.UTF_8),
        )
        assertNull(
            BluetoothMetadataBridge.resolveMetadata(
                key = BluetoothMetadataBridge.METADATA_MAIN_BATTERY,
                original = null,
                address = "11:22:33:44:55:66",
                snapshot = twsSnapshot,
                isSystemUi = false,
            ),
        )
        assertNull(
            BluetoothMetadataBridge.resolveMetadata(
                key = BluetoothMetadataBridge.METADATA_IS_UNTETHERED_HEADSET,
                original = null,
                address = "AC:80:0A:FE:23:AA",
                snapshot = twsSnapshot,
                isSystemUi = false,
            ),
        )
    }

    @Test
    fun isRelevantMetadataKey_coversAllSingleAndUntetheredKeys() {
        val expected = listOf(5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 17, 18, 25)
        for (k in expected) {
            assertTrue("expected key $k to be relevant", BluetoothMetadataBridge.isRelevantMetadataKey(k))
        }
        assertTrue(!BluetoothMetadataBridge.isRelevantMetadataKey(0))
        assertTrue(!BluetoothMetadataBridge.isRelevantMetadataKey(16))
        assertTrue(!BluetoothMetadataBridge.isRelevantMetadataKey(99))
    }

    @Test
    fun resolveMetadata_singleIconModeOverridesNativeUntetheredTags() {
        assertEquals(
            "false",
            BluetoothMetadataBridge.resolveMetadata(
                key = BluetoothMetadataBridge.METADATA_IS_UNTETHERED_HEADSET,
                original = "true".toByteArray(Charsets.UTF_8),
                address = "AC:80:0A:FE:23:AA",
                snapshot = twsSnapshot.copy(untetheredHeader = false),
                isSystemUi = false,
            )!!.toString(Charsets.UTF_8),
        )
        assertEquals(
            BluetoothMetadataBridge.DEVICE_TYPE_DEFAULT,
            BluetoothMetadataBridge.resolveMetadata(
                key = BluetoothMetadataBridge.METADATA_DEVICE_TYPE,
                original = BluetoothMetadataBridge.DEVICE_TYPE_UNTETHERED_HEADSET.toByteArray(Charsets.UTF_8),
                address = "AC:80:0A:FE:23:AA",
                snapshot = twsSnapshot.copy(untetheredHeader = false),
                isSystemUi = false,
            )!!.toString(Charsets.UTF_8),
        )
    }

    @Test
    fun resolveMetadata_untetheredModeEmitsThreeIconsBatteriesAndCharging() {
        val snap = twsSnapshot.copy(untetheredHeader = true)
        assertEquals(
            "true",
            BluetoothMetadataBridge.resolveMetadata(
                key = BluetoothMetadataBridge.METADATA_IS_UNTETHERED_HEADSET,
                original = null,
                address = "AC:80:0A:FE:23:AA",
                snapshot = snap,
                isSystemUi = false,
            )!!.toString(Charsets.UTF_8),
        )
        assertEquals(
            BluetoothMetadataBridge.DEVICE_TYPE_UNTETHERED_HEADSET,
            BluetoothMetadataBridge.resolveMetadata(
                key = BluetoothMetadataBridge.METADATA_DEVICE_TYPE,
                original = BluetoothMetadataBridge.DEVICE_TYPE_DEFAULT.toByteArray(Charsets.UTF_8),
                address = "AC:80:0A:FE:23:AA",
                snapshot = snap,
                isSystemUi = false,
            )!!.toString(Charsets.UTF_8),
        )
        assertEquals(
            "${IconStore.LEFT_URI}?v=3",
            BluetoothMetadataBridge.resolveMetadata(
                key = BluetoothMetadataBridge.METADATA_UNTETHERED_LEFT_ICON,
                original = null,
                address = "AC:80:0A:FE:23:AA",
                snapshot = snap,
                isSystemUi = false,
            )!!.toString(Charsets.UTF_8),
        )
        assertEquals(
            "${IconStore.RIGHT_URI}?v=3",
            BluetoothMetadataBridge.resolveMetadata(
                key = BluetoothMetadataBridge.METADATA_UNTETHERED_RIGHT_ICON,
                original = ByteArray(0),
                address = "AC:80:0A:FE:23:AA",
                snapshot = snap,
                isSystemUi = false,
            )!!.toString(Charsets.UTF_8),
        )
        assertEquals(
            "${IconStore.CASE_URI}?v=3",
            BluetoothMetadataBridge.resolveMetadata(
                key = BluetoothMetadataBridge.METADATA_UNTETHERED_CASE_ICON,
                original = null,
                address = "AC:80:0A:FE:23:AA",
                snapshot = snap,
                isSystemUi = false,
            )!!.toString(Charsets.UTF_8),
        )
        assertNull(
            BluetoothMetadataBridge.resolveMetadata(
                key = BluetoothMetadataBridge.METADATA_UNTETHERED_LEFT_ICON,
                original = "content://native/left".toByteArray(Charsets.UTF_8),
                address = "AC:80:0A:FE:23:AA",
                snapshot = snap,
                isSystemUi = false,
            ),
        )
        assertEquals(
            "92",
            BluetoothMetadataBridge.resolveMetadata(
                key = BluetoothMetadataBridge.METADATA_UNTETHERED_LEFT_BATTERY,
                original = null,
                address = "ac:80:0a:fe:23:aa",
                snapshot = snap,
                isSystemUi = false,
            )!!.toString(Charsets.UTF_8),
        )
        assertEquals(
            "85",
            BluetoothMetadataBridge.resolveMetadata(
                key = BluetoothMetadataBridge.METADATA_UNTETHERED_RIGHT_BATTERY,
                original = "50".toByteArray(Charsets.UTF_8),
                address = "AC:80:0A:FE:23:AA",
                snapshot = snap,
                isSystemUi = false,
            )!!.toString(Charsets.UTF_8),
        )
        assertEquals(
            "43",
            BluetoothMetadataBridge.resolveMetadata(
                key = BluetoothMetadataBridge.METADATA_UNTETHERED_CASE_BATTERY,
                original = null,
                address = "AC:80:0A:FE:23:AA",
                snapshot = snap,
                isSystemUi = false,
            )!!.toString(Charsets.UTF_8),
        )
        assertEquals(
            "-1",
            BluetoothMetadataBridge.resolveMetadata(
                key = BluetoothMetadataBridge.METADATA_UNTETHERED_LEFT_BATTERY,
                original = "99".toByteArray(Charsets.UTF_8),
                address = "AC:80:0A:FE:23:AA",
                snapshot = snap.copy(battLeft = -1),
                isSystemUi = false,
            )!!.toString(Charsets.UTF_8),
        )
        assertNull(
            BluetoothMetadataBridge.resolveMetadata(
                key = BluetoothMetadataBridge.METADATA_UNTETHERED_LEFT_BATTERY,
                original = null,
                address = "11:22:33:44:55:66",
                snapshot = snap,
                isSystemUi = false,
            ),
        )
        for (chargeKey in listOf(
            BluetoothMetadataBridge.METADATA_UNTETHERED_LEFT_CHARGING,
            BluetoothMetadataBridge.METADATA_UNTETHERED_RIGHT_CHARGING,
            BluetoothMetadataBridge.METADATA_UNTETHERED_CASE_CHARGING,
        )) {
            assertEquals(
                "false",
                BluetoothMetadataBridge.resolveMetadata(
                    key = chargeKey,
                    original = null,
                    address = "AC:80:0A:FE:23:AA",
                    snapshot = snap,
                    isSystemUi = false,
                )!!.toString(Charsets.UTF_8),
            )
            assertNull(
                BluetoothMetadataBridge.resolveMetadata(
                    key = chargeKey,
                    original = "true".toByteArray(Charsets.UTF_8),
                    address = "AC:80:0A:FE:23:AA",
                    snapshot = snap,
                    isSystemUi = false,
                ),
            )
        }

        // Over-ear headset stays single-icon even when untetheredHeader toggle is true.
        val overEar = twsSnapshot.copy(
            untetheredHeader = true,
            formFactor = BatteryStore.FORM_HEADSET,
            battSingle = 80,
            battLeft = -1,
            battRight = -1,
            battCase = -1,
        )
        assertTrue(!overEar.useUntetheredHeader)
        assertNull(
            BluetoothMetadataBridge.resolveMetadata(
                key = BluetoothMetadataBridge.METADATA_IS_UNTETHERED_HEADSET,
                original = null,
                address = "AC:80:0A:FE:23:AA",
                snapshot = overEar,
                isSystemUi = false,
            ),
        )
        assertTrue(
            BluetoothMetadataBridge.headerRefreshSignature(twsSnapshot.copy(untetheredHeader = false)) !=
                BluetoothMetadataBridge.headerRefreshSignature(snap),
        )
    }

    @Test
    fun resolveBatteryLevel_matchesConnectedAddressAndSkipsSameValue() {
        assertEquals(85, BluetoothMetadataBridge.resolveBatteryLevel(-1, "ac:80:0a:fe:23:aa", twsSnapshot))
        assertEquals(85, BluetoothMetadataBridge.resolveBatteryLevel(100, "AC:80:0A:FE:23:AA", twsSnapshot))
        assertNull(BluetoothMetadataBridge.resolveBatteryLevel(85, "AC:80:0A:FE:23:AA", twsSnapshot))
        assertNull(BluetoothMetadataBridge.resolveBatteryLevel(-1, "00:11:22:33:44:55", twsSnapshot))
        assertNull(BluetoothMetadataBridge.resolveBatteryLevel(-1, "AC:80:0A:FE:23:AA", twsSnapshot.copy(connected = false)))
    }

    @Test
    fun formatTwsHeaderSummary_appendsAndDeduplicates() {
        assertEquals(
            "已开启 · 左 92% · 右 85% · 盒 43%",
            BluetoothMetadataBridge.formatTwsHeaderSummary("已开启", twsSnapshot, zh = true, tw = false),
        )
        assertEquals(
            "L 92% · R 85% · C 43%",
            BluetoothMetadataBridge.formatTwsHeaderSummary("", twsSnapshot, zh = false, tw = false),
        )
        assertNull(
            BluetoothMetadataBridge.formatTwsHeaderSummary(
                "已开启 · 左 92% · 右 85% · 盒 43%",
                twsSnapshot,
                zh = true,
                tw = false,
            ),
        )
        assertNull(
            BluetoothMetadataBridge.formatTwsHeaderSummary(
                "Active · L 92% · R 85% · C 43%",
                twsSnapshot,
                zh = false,
                tw = false,
            ),
        )
        assertEquals(
            "已开启 · 左 88% · 右 85% · 盒 43%",
            BluetoothMetadataBridge.formatTwsHeaderSummary(
                "已开启 · 左 92% · 右 85% · 盒 43%",
                twsSnapshot.copy(battLeft = 88),
                zh = true,
                tw = false,
            ),
        )
        val noCase = twsSnapshot.copy(battCase = -1)
        assertEquals(
            "已开启 · 左 92% · 右 85%",
            BluetoothMetadataBridge.formatTwsHeaderSummary("已开启", noCase, zh = true, tw = false),
        )
        assertNull(
            BluetoothMetadataBridge.formatTwsHeaderSummary("已开启 · 左 92% · 右 85%", noCase, zh = true, tw = false),
        )
        assertEquals(
            "已开启 · 左 88% · 右 85%",
            BluetoothMetadataBridge.formatTwsHeaderSummary(
                "已开启 · 左 92% · 右 85%",
                noCase.copy(battLeft = 88),
                zh = true,
                tw = false,
            ),
        )
        assertNull(
            BluetoothMetadataBridge.formatTwsHeaderSummary(
                "80%",
                twsSnapshot.copy(battLeft = -1, battRight = -1, battCase = -1, battSingle = 80),
                zh = true,
                tw = false,
            ),
        )
    }

    @Test
    fun headerRefreshSignature_tracksBatteryAndIconChanges() {
        val base = BluetoothMetadataBridge.headerRefreshSignature(twsSnapshot)
        assertEquals(base, BluetoothMetadataBridge.headerRefreshSignature(twsSnapshot.copy(ready = false)))
        assertEquals(base, BluetoothMetadataBridge.headerRefreshSignature(twsSnapshot.copy(selfDrawPanel = true)))
        assertTrue(BluetoothMetadataBridge.headerRefreshSignature(twsSnapshot.copy(connected = false)) != base)
        assertTrue(BluetoothMetadataBridge.headerRefreshSignature(twsSnapshot.copy(hasIcon = false)) != base)
        assertTrue(BluetoothMetadataBridge.headerRefreshSignature(twsSnapshot.copy(iconVer = 4)) != base)
        assertTrue(BluetoothMetadataBridge.headerRefreshSignature(twsSnapshot.copy(battSingle = 70)) != base)
        assertTrue(BluetoothMetadataBridge.headerRefreshSignature(twsSnapshot.copy(battLeft = 90)) != base)
        assertTrue(BluetoothMetadataBridge.headerRefreshSignature(twsSnapshot.copy(battRight = 80)) != base)
        assertTrue(BluetoothMetadataBridge.headerRefreshSignature(twsSnapshot.copy(battCase = 40)) != base)
        assertTrue(BluetoothMetadataBridge.headerRefreshSignature(twsSnapshot.copy(battSystem = 88)) != base)
    }

    @Test
    fun extractAndRemoveXmlTag_handlesMissingAndPresentTags() {
        val raw = "<FOO>1</FOO><BAR>hello</BAR>"
        assertEquals("1", BluetoothMetadataBridge.extractXmlTag(raw, "FOO"))
        assertEquals("hello", BluetoothMetadataBridge.extractXmlTag(raw, "BAR"))
        assertNull(BluetoothMetadataBridge.extractXmlTag(raw, "MISSING"))
        assertEquals("<FOO>1</FOO>", BluetoothMetadataBridge.removeXmlTag(raw, "BAR"))
        assertEquals(raw, BluetoothMetadataBridge.removeXmlTag(raw, "MISSING"))
    }

    @Test
    fun buildPersistedFastPairFields_mergesCleansAndBoundsMetadata() {
        val addr = "AC:80:0A:FE:23:AA"
        val enabled = BluetoothMetadataBridge.buildPersistedFastPairFields(
            original = "<OTHER>ok</OTHER>".toByteArray(),
            address = addr,
            officialEnabled = true,
        )!!
        val enabledXml = enabled.toString(Charsets.UTF_8)
        assertTrue(enabledXml.contains("<OTHER>ok</OTHER>"))
        assertTrue(enabledXml.contains("<${DeviceSettingsCore.KEY_META_PACKAGE}>${HookIpc.APP}</${DeviceSettingsCore.KEY_META_PACKAGE}>"))
        assertTrue(enabledXml.contains("<${DeviceSettingsCore.KEY_META_CLASS}>${DeviceSettingsConfigService::class.java.name}</${DeviceSettingsCore.KEY_META_CLASS}>"))
        assertTrue(enabledXml.contains("<${DeviceSettingsCore.KEY_META_ACTION}>${DeviceSettingsCore.ACTION_DEVICE_SETTINGS_CONFIG}</${DeviceSettingsCore.KEY_META_ACTION}>"))
        assertTrue(enabledXml.contains("<${BluetoothMetadataBridge.KEY_HEARABLE_CONTROL_SLICE}>content://${HearableSliceProvider.AUTHORITY}/hearable"))

        // Idempotent when already persisted.
        assertNull(
            BluetoothMetadataBridge.buildPersistedFastPairFields(
                original = enabled,
                address = addr,
                officialEnabled = true,
            ),
        )

        // Disabling removes only SonyEar tags and SonyEar slice URI.
        val cleaned = BluetoothMetadataBridge.buildPersistedFastPairFields(
            original = enabled,
            address = addr,
            officialEnabled = false,
        )!!.toString(Charsets.UTF_8)
        assertEquals("<OTHER>ok</OTHER>", cleaned)

        // Disabling does NOT touch a third-party provider's metadata.
        val thirdParty = "<${DeviceSettingsCore.KEY_META_PACKAGE}>com.google.android.gms</${DeviceSettingsCore.KEY_META_PACKAGE}><${BluetoothMetadataBridge.KEY_HEARABLE_CONTROL_SLICE}>content://com.google.android.gms.nearby.fastpair/hearable</${BluetoothMetadataBridge.KEY_HEARABLE_CONTROL_SLICE}>".toByteArray()
        assertNull(
            BluetoothMetadataBridge.buildPersistedFastPairFields(
                original = thirdParty,
                address = addr,
                officialEnabled = false,
            ),
        )

        // Respects Bluetooth metadata max length (2048 bytes).
        val oversized = ("<PAD>" + "x".repeat(BluetoothMetadataBridge.METADATA_MAX_LENGTH) + "</PAD>").toByteArray()
        assertNull(
            BluetoothMetadataBridge.buildPersistedFastPairFields(
                original = oversized,
                address = addr,
                officialEnabled = true,
            ),
        )
    }
}
