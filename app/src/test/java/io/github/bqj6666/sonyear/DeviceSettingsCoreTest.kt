package io.github.bqj6666.sonyear

import com.android.settingslib.bluetooth.devicesettings.DeviceSettingId
import com.android.settingslib.bluetooth.devicesettings.MultiTogglePreference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceSettingsCoreTest {

    @Test
    fun resolveMetadataField_interceptsSonyOfficialPanelOnly() {
        assertEquals(
            HookIpc.APP,
            DeviceSettingsCore.resolveMetadataField(
                fieldKey = DeviceSettingsCore.KEY_META_PACKAGE,
                isSony = true,
                officialEnabled = true,
                selfDrawPanel = false,
                isSystemUi = false,
            ),
        )
        assertEquals(
            DeviceSettingsConfigService::class.java.name,
            DeviceSettingsCore.resolveMetadataField(
                fieldKey = DeviceSettingsCore.KEY_META_CLASS,
                isSony = true,
                officialEnabled = true,
                selfDrawPanel = false,
                isSystemUi = false,
            ),
        )
        assertEquals(
            DeviceSettingsCore.ACTION_DEVICE_SETTINGS_CONFIG,
            DeviceSettingsCore.resolveMetadataField(
                fieldKey = DeviceSettingsCore.KEY_META_ACTION,
                isSony = true,
                officialEnabled = true,
                selfDrawPanel = false,
                isSystemUi = false,
            ),
        )

        // Settings self-draw mode passes through (does not override Metadata 25).
        assertNull(
            DeviceSettingsCore.resolveMetadataField(
                fieldKey = DeviceSettingsCore.KEY_META_PACKAGE,
                isSony = true,
                officialEnabled = true,
                selfDrawPanel = true,
                isSystemUi = false,
            ),
        )

        // SystemUI Volume Panel ignores Settings' selfDrawPanel choice.
        assertEquals(
            HookIpc.APP,
            DeviceSettingsCore.resolveMetadataField(
                fieldKey = DeviceSettingsCore.KEY_META_PACKAGE,
                isSony = true,
                officialEnabled = true,
                selfDrawPanel = true,
                isSystemUi = true,
            ),
        )

        // Disabled official toggle, non-Sony device, or unrelated keys pass through.
        assertNull(
            DeviceSettingsCore.resolveMetadataField(
                fieldKey = DeviceSettingsCore.KEY_META_PACKAGE,
                isSony = true,
                officialEnabled = false,
                selfDrawPanel = false,
                isSystemUi = true,
            ),
        )
        assertNull(
            DeviceSettingsCore.resolveMetadataField(
                fieldKey = DeviceSettingsCore.KEY_META_PACKAGE,
                isSony = false,
                officialEnabled = true,
                selfDrawPanel = false,
                isSystemUi = false,
            ),
        )
        assertNull(
            DeviceSettingsCore.resolveMetadataField(
                fieldKey = "HEARABLE_CONTROL_SLICE_WITH_WIDTH",
                isSony = true,
                officialEnabled = true,
                selfDrawPanel = false,
                isSystemUi = false,
            ),
        )
    }

    @Test
    fun buildConfig_placesAncAndPanelAfterActionButtonsWithCleanEndpoints() {
        val cfg = DeviceSettingsCore.buildConfig(
            appPackage = HookIpc.APP,
            providerClassName = DeviceSettingsProviderService::class.java.name,
        )
        val items = cfg.mainContentItems
        assertTrue(cfg.moreSettingsItems.isEmpty())
        assertNull(cfg.moreSettingsHelpItem)

        val actionIdx = items.indexOfFirst { it.preferenceKey == "action_buttons" }
        val ancIdx = items.indexOfFirst { it.settingId == DeviceSettingId.DEVICE_SETTING_ID_ANC }
        val panelIdx = items.indexOfFirst { it.preferenceKey == DeviceDetailsPanel.KEY }
        assertTrue(actionIdx >= 0)
        assertEquals(actionIdx + 1, ancIdx)
        assertEquals(ancIdx + 1, panelIdx)

        val ancItem = items[ancIdx]
        assertNull(ancItem.preferenceKey)
        assertEquals(HookIpc.APP, ancItem.packageName)
        assertEquals(DeviceSettingsProviderService::class.java.name, ancItem.className)
        assertEquals(DeviceSettingsCore.ACTION_DEVICE_SETTINGS_PROVIDER, ancItem.intentAction)
        assertFalse(ancItem.isOptional)

        val builtins = items.filter { it.settingId != DeviceSettingId.DEVICE_SETTING_ID_ANC }
        assertTrue(builtins.all { it.preferenceKey != null && it.packageName == null && it.className == null && it.intentAction == null })
        assertTrue(builtins.any { it.preferenceKey == "bluetooth_profiles" })
        assertTrue(builtins.any { it.preferenceKey == "device_details_footer" })
    }

    @Test
    fun mapAncSnapshot_coversAllLifecycleStatesWithNonNegativeIndex() {
        assertNull(
            DeviceSettingsCore.mapAncSnapshot(
                DeviceSettingsCore.AncSnapshot(connected = false, ready = false, ancSupported = false, ancMode = -1),
            ),
        )
        assertNull(
            DeviceSettingsCore.mapAncSnapshot(
                DeviceSettingsCore.AncSnapshot(connected = true, ready = true, ancSupported = false, ancMode = 1),
            ),
        )

        val connecting = DeviceSettingsCore.mapAncSnapshot(
            DeviceSettingsCore.AncSnapshot(connected = true, ready = false, ancSupported = false, ancMode = -1),
        )
        assertNotNull(connecting)
        assertEquals(0, connecting!!.stateIndex)
        assertFalse(connecting.isActive)
        assertFalse(connecting.isAllowedChangingState)

        val ancOn = DeviceSettingsCore.mapAncSnapshot(
            DeviceSettingsCore.AncSnapshot(connected = true, ready = true, ancSupported = true, ancMode = SonyAncModel.UI_MODE_ANC),
        )
        assertNotNull(ancOn)
        assertEquals(1, ancOn!!.stateIndex)
        assertTrue(ancOn.isActive)
        assertTrue(ancOn.isAllowedChangingState)

        val unknownMode = DeviceSettingsCore.mapAncSnapshot(
            DeviceSettingsCore.AncSnapshot(connected = true, ready = true, ancSupported = true, ancMode = -1),
        )
        assertNotNull(unknownMode)
        assertEquals(0, unknownMode!!.stateIndex)
        assertFalse(unknownMode.isActive)
        assertTrue(unknownMode.isAllowedChangingState)
    }

    @Test
    fun mapSelectedIndexToUiMode_mapsSupportedModesAndRejectsOutOfBounds() {
        assertEquals(SonyAncModel.UI_MODE_OFF, DeviceSettingsCore.mapSelectedIndexToUiMode(0))
        assertEquals(SonyAncModel.UI_MODE_ANC, DeviceSettingsCore.mapSelectedIndexToUiMode(1))
        assertEquals(SonyAncModel.UI_MODE_AMBIENT, DeviceSettingsCore.mapSelectedIndexToUiMode(2))
        assertNull(DeviceSettingsCore.mapSelectedIndexToUiMode(-1))
        assertNull(DeviceSettingsCore.mapSelectedIndexToUiMode(3))
    }

    @Test(expected = IllegalArgumentException::class)
    fun multiTogglePreference_rejectsNegativeStateLikeAosp() {
        MultiTogglePreference(
            title = "Noise Control",
            toggleInfos = emptyList(),
            state = -1,
            isActive = false,
            isAllowedChangingState = false,
        )
    }
}
