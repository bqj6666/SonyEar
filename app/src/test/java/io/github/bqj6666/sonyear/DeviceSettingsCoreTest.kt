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
    fun shouldServeConfig_respectsOfficialAndSettingsSelfDrawFlags() {
        assertFalse(DeviceSettingsCore.shouldServeConfig(officialEnabled = false, selfDrawPanel = false, isSettingsCaller = false))
        assertFalse(DeviceSettingsCore.shouldServeConfig(officialEnabled = false, selfDrawPanel = true, isSettingsCaller = true))
        assertFalse(DeviceSettingsCore.shouldServeConfig(officialEnabled = true, selfDrawPanel = true, isSettingsCaller = true))
        assertTrue(DeviceSettingsCore.shouldServeConfig(officialEnabled = true, selfDrawPanel = false, isSettingsCaller = true))
        assertTrue(DeviceSettingsCore.shouldServeConfig(officialEnabled = true, selfDrawPanel = true, isSettingsCaller = false))
        assertTrue(DeviceSettingsCore.shouldServeConfig(officialEnabled = true, selfDrawPanel = false, isSettingsCaller = false))
    }

    @Test
    fun matchesDeviceAddress_handlesExactBlankAndDualModeAliasNames() {
        assertFalse(DeviceSettingsCore.matchesDeviceAddress("AA:BB:CC:DD:EE:FF", null))
        assertFalse(DeviceSettingsCore.matchesDeviceAddress("AA:BB:CC:DD:EE:FF", ""))
        assertTrue(DeviceSettingsCore.matchesDeviceAddress("", "AA:BB:CC:DD:EE:FF"))
        assertTrue(DeviceSettingsCore.matchesDeviceAddress("aa:bb:cc:dd:ee:ff", "AA:BB:CC:DD:EE:FF"))
        assertTrue(
            DeviceSettingsCore.matchesDeviceAddress(
                requestedAddr = "11:22:33:44:55:66",
                connectedAddr = "AA:BB:CC:DD:EE:FF",
                requestedName = "WF-1000XM5",
                connectedName = "wf-1000xm5",
            ),
        )
        assertFalse(
            DeviceSettingsCore.matchesDeviceAddress(
                requestedAddr = "11:22:33:44:55:66",
                connectedAddr = "AA:BB:CC:DD:EE:FF",
                requestedName = "WH-1000XM5",
                connectedName = "WF-1000XM5",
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
        assertNull(cfg.settingGroups)

        val actionIdx = items.indexOfFirst { it.preferenceKey == "action_buttons" }
        val ancIdx = items.indexOfFirst { it.settingId == DeviceSettingId.DEVICE_SETTING_ID_ANC }
        val panelIdx = items.indexOfFirst { it.preferenceKey == DeviceDetailsPanel.KEY }
        val voiceIdx = items.indexOfFirst { it.settingId == DeviceSettingsCore.SETTING_ID_SONY_AMBIENT_VOICE }
        val windIdx = items.indexOfFirst { it.settingId == DeviceSettingsCore.SETTING_ID_SONY_WIND }
        val dseeIdx = items.indexOfFirst { it.settingId == DeviceSettingsCore.SETTING_ID_SONY_DSEE }
        val cqIdx = items.indexOfFirst { it.settingId == DeviceSettingsCore.SETTING_ID_SONY_CONN_QUALITY }
        val openIdx = items.indexOfFirst { it.settingId == DeviceSettingsCore.SETTING_ID_SONY_OPEN_APP }
        assertTrue(actionIdx >= 0)
        assertEquals(actionIdx + 1, ancIdx)
        assertEquals(ancIdx + 1, panelIdx)
        assertEquals(panelIdx + 1, voiceIdx)
        assertEquals(voiceIdx + 1, windIdx)
        assertEquals(windIdx + 1, dseeIdx)
        assertEquals(dseeIdx + 1, cqIdx)
        assertEquals(cqIdx + 1, openIdx)

        assertEquals(DeviceSettingsCore.SETTING_ID_SONY_PANEL, items[panelIdx].settingId)
        assertNull(items[actionIdx].groupIndex)
        assertNull(items[ancIdx].groupIndex)
        assertEquals(listOf(0, 0, 0, 0, 0, 0), listOf(panelIdx, voiceIdx, windIdx, dseeIdx, cqIdx, openIdx).map { items[it].groupIndex })

        for (ungroupedKey in listOf(
            "bt_device_slice_category",
            "device_companion_apps",
            "hearing_device_group",
            "bluetooth_related_tools",
            "device_details_footer",
        )) {
            assertNull("Expected $ungroupedKey ungrouped", items.first { it.preferenceKey == ungroupedKey }.groupIndex)
        }

        val expectedGroup1Keys = setOf(
            "device_stylus",
            "audio_sharing_control",
            "spatial_audio_group",
            "bluetooth_profiles",
            "bluetooth_audio_device_type_group",
            "bt_extra_options",
            "data_sync_group",
            "keyboard_settings",
            "game_controller_settings",
        )
        assertEquals(expectedGroup1Keys, items.filter { it.groupIndex == 1 }.mapNotNull { it.preferenceKey }.toSet())

        val providerIds = setOf(
            DeviceSettingId.DEVICE_SETTING_ID_ANC,
            DeviceSettingsCore.SETTING_ID_SONY_AMBIENT_VOICE,
            DeviceSettingsCore.SETTING_ID_SONY_WIND,
            DeviceSettingsCore.SETTING_ID_SONY_DSEE,
            DeviceSettingsCore.SETTING_ID_SONY_CONN_QUALITY,
            DeviceSettingsCore.SETTING_ID_SONY_OPEN_APP,
        )
        val providerItems = items.filter { it.settingId in providerIds }
        assertEquals(6, providerItems.size)
        for (item in providerItems) {
            assertNull(item.preferenceKey)
            assertEquals(HookIpc.APP, item.packageName)
            assertEquals(DeviceSettingsProviderService::class.java.name, item.className)
            assertEquals(DeviceSettingsCore.ACTION_DEVICE_SETTINGS_PROVIDER, item.intentAction)
            assertFalse(item.isOptional)
        }

        val builtins = items.filter { it.settingId !in providerIds }
        assertTrue(builtins.all { it.preferenceKey != null && it.packageName == null && it.className == null && it.intentAction == null })
        assertTrue(builtins.any { it.preferenceKey == "bluetooth_profiles" })
        assertTrue(builtins.any { it.preferenceKey == "device_details_footer" })
    }

    @Test
    fun shouldShowPanel_hidesEmptyPanelWhenNativeDelegated() {
        assertFalse(
            DeviceSettingsCore.shouldShowPanel(
                featDetailPanel = false,
                state = null,
                showAncRow = true,
                hideNativeDelegatedRows = false,
            ),
        )
        assertFalse(
            DeviceSettingsCore.shouldShowPanel(
                featDetailPanel = true,
                state = null,
                showAncRow = false,
                hideNativeDelegatedRows = true,
            ),
        )
        assertTrue(
            DeviceSettingsCore.shouldShowPanel(
                featDetailPanel = true,
                state = null,
                showAncRow = true,
                hideNativeDelegatedRows = false,
            ),
        )

        val ancState = ControlPanel.State(
            connected = true,
            ready = true,
            ancSupported = true,
            ancMode = SonyAncModel.UI_MODE_ANC,
            supportsAmbient = true,
            windSupported = true,
            dseeSupported = true,
            connQualitySupported = true,
        )
        assertFalse(
            DeviceSettingsCore.shouldShowPanel(
                featDetailPanel = true,
                state = ancState,
                showAncRow = false,
                hideNativeDelegatedRows = true,
            ),
        )
        assertFalse(
            DeviceSettingsCore.shouldShowPanel(
                featDetailPanel = true,
                state = ancState.copy(ancMode = SonyAncModel.UI_MODE_OFF),
                showAncRow = false,
                hideNativeDelegatedRows = true,
            ),
        )
        assertTrue(
            DeviceSettingsCore.shouldShowPanel(
                featDetailPanel = true,
                state = ancState.copy(ancMode = SonyAncModel.UI_MODE_AMBIENT),
                showAncRow = false,
                hideNativeDelegatedRows = true,
            ),
        )
        assertTrue(
            DeviceSettingsCore.shouldShowPanel(
                featDetailPanel = true,
                state = ancState,
                showAncRow = false,
                hideNativeDelegatedRows = false,
            ),
        )
    }

    @Test
    fun providerStateSignature_changesOnlyOnRenderedFields() {
        fun sig(
            connected: Boolean = true,
            ready: Boolean = true,
            ancSupported: Boolean = true,
            ancUiMode: Int = SonyAncModel.UI_MODE_ANC,
            supportsAmbient: Boolean = true,
            ambientVoice: Boolean = false,
            windSupported: Boolean = true,
            windOn: Boolean = false,
            dseeSupported: Boolean = true,
            dseeGen: String = "DSEE_HX_AI",
            dseeOn: Boolean = true,
            cqSupported: Boolean = true,
            cqMode: String = "SOUND_QUALITY_PRIOR",
            cqEnabled: Boolean = true,
            cqSwitching: Boolean = false,
            isSonyTarget: Boolean = true,
            langTag: String = "ZH_CN",
        ) = DeviceSettingsCore.providerStateSignature(
            connected = connected,
            ready = ready,
            ancSupported = ancSupported,
            ancUiMode = ancUiMode,
            supportsAmbient = supportsAmbient,
            ambientVoice = ambientVoice,
            windSupported = windSupported,
            windOn = windOn,
            dseeSupported = dseeSupported,
            dseeGen = dseeGen,
            dseeOn = dseeOn,
            cqSupported = cqSupported,
            cqMode = cqMode,
            cqEnabled = cqEnabled,
            cqSwitching = cqSwitching,
            isSonyTarget = isSonyTarget,
            langTag = langTag,
        )

        val base = sig()
        assertEquals(base, sig())
        val mutated = listOf(
            sig(connected = false),
            sig(ready = false),
            sig(ancSupported = false),
            sig(ancUiMode = SonyAncModel.UI_MODE_AMBIENT),
            sig(supportsAmbient = false),
            sig(ambientVoice = true),
            sig(windSupported = false),
            sig(windOn = true),
            sig(dseeSupported = false),
            sig(dseeGen = "DSEE_ULTIMATE"),
            sig(dseeOn = false),
            sig(cqSupported = false),
            sig(cqMode = "CONNECTION_QUALITY_PRIOR"),
            sig(cqEnabled = false),
            sig(cqSwitching = true),
            sig(isSonyTarget = false),
            sig(langTag = "EN"),
        )
        assertTrue(mutated.all { it != base })
    }

    @Test
    fun nextConnectionQualityMode_togglesBetweenSoundAndStable() {
        assertEquals(
            dev.sonypods.protocol.ConnectionQualityMode.CONNECTION_QUALITY_PRIOR,
            DeviceSettingsCore.nextConnectionQualityMode("SOUND_QUALITY_PRIOR"),
        )
        assertEquals(
            dev.sonypods.protocol.ConnectionQualityMode.SOUND_QUALITY_PRIOR,
            DeviceSettingsCore.nextConnectionQualityMode("CONNECTION_QUALITY_PRIOR"),
        )
        assertEquals(
            dev.sonypods.protocol.ConnectionQualityMode.SOUND_QUALITY_PRIOR,
            DeviceSettingsCore.nextConnectionQualityMode(""),
        )
        assertEquals(
            dev.sonypods.protocol.ConnectionQualityMode.SOUND_QUALITY_PRIOR,
            DeviceSettingsCore.nextConnectionQualityMode(null),
        )
    }

    @Test
    fun dseeTitle_mapsKnownGenerations() {
        assertEquals("DSEE HX", DeviceSettingsCore.dseeTitle("DSEE_HX"))
        assertEquals("DSEE Extreme", DeviceSettingsCore.dseeTitle("DSEE_HX_AI"))
        assertEquals("DSEE Ultimate", DeviceSettingsCore.dseeTitle("DSEE_ULTIMATE"))
        assertEquals("DSEE", DeviceSettingsCore.dseeTitle(""))
        assertEquals("DSEE", DeviceSettingsCore.dseeTitle(null))
    }

    @Test
    fun controlPanelHasVisibleContent_respectsNativeDelegation() {
        val delegatedOnly = ControlPanel.State(
            connected = true,
            ready = true,
            ancSupported = true,
            ancMode = SonyAncModel.UI_MODE_ANC,
            supportsAmbient = true,
            windSupported = true,
            dseeSupported = true,
            connQualitySupported = false,
        )
        assertFalse(ControlPanel.hasVisibleContent(delegatedOnly, showAncRow = false, hideNativeDelegatedRows = true))
        assertTrue(ControlPanel.hasVisibleContent(delegatedOnly, showAncRow = false, hideNativeDelegatedRows = false))
        assertTrue(ControlPanel.hasVisibleContent(delegatedOnly, showAncRow = true, hideNativeDelegatedRows = true))
        assertTrue(ControlPanel.hasVisibleContent(delegatedOnly.copy(ancMode = SonyAncModel.UI_MODE_AMBIENT), showAncRow = false, hideNativeDelegatedRows = true))
        assertFalse(ControlPanel.hasVisibleContent(delegatedOnly.copy(connQualitySupported = true), showAncRow = false, hideNativeDelegatedRows = true))
        assertTrue(ControlPanel.hasVisibleContent(delegatedOnly.copy(connQualitySupported = true), showAncRow = false, hideNativeDelegatedRows = false))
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

    @Test
    fun isLeAudioEnabled_detectsEnabledStringsCaseInsensitively() {
        assertFalse(DeviceSettingsCore.isLeAudioEnabled(null))
        assertFalse(DeviceSettingsCore.isLeAudioEnabled(""))
        assertFalse(DeviceSettingsCore.isLeAudioEnabled("DISABLE"))
        assertFalse(DeviceSettingsCore.isLeAudioEnabled("OFF"))
        assertTrue(DeviceSettingsCore.isLeAudioEnabled("ENABLE"))
        assertTrue(DeviceSettingsCore.isLeAudioEnabled("enable_le_audio"))
    }

    @Test
    fun connectionQualityConfirmMessage_includesRebootAndConditionalLc3Warning() {
        val zhNoLc3 = DeviceSettingsCore.connectionQualityConfirmMessage("稳定连接优先", false, Lang.Kind.ZH_CN)
        assertTrue(zhNoLc3.contains("重启"))
        assertFalse(zhNoLc3.contains("LC3"))

        val zhWithLc3 = DeviceSettingsCore.connectionQualityConfirmMessage("声音质量优先", true, Lang.Kind.ZH_CN)
        assertTrue(zhWithLc3.contains("重启"))
        assertTrue(zhWithLc3.contains("LC3"))
        assertTrue(zhWithLc3.contains("自动关闭"))

        val twWithLc3 = DeviceSettingsCore.connectionQualityConfirmMessage("聲音品質優先", true, Lang.Kind.ZH_TW)
        assertTrue(twWithLc3.contains("重新啟動"))
        assertTrue(twWithLc3.contains("LC3"))

        val enNoLc3 = DeviceSettingsCore.connectionQualityConfirmMessage("Stable connection", false, Lang.Kind.EN)
        assertTrue(enNoLc3.contains("reboot"))
        assertFalse(enNoLc3.contains("LC3"))

        val enWithLc3 = DeviceSettingsCore.connectionQualityConfirmMessage("Sound quality", true, Lang.Kind.EN)
        assertTrue(enWithLc3.contains("reboot"))
        assertTrue(enWithLc3.contains("LC3"))
    }

    @Test
    fun updateGuard_blocksPostPushBounceAndConnectFlipBetweenOffAndAmbient() {
        val guard = DeviceSettingsCore.UpdateGuard(
            registerSettleMs = 350L,
            bounceWindowMs = 500L,
            oscillationWindowMs = 2_000L,
            oscillationThreshold = 4,
            oscillationCooldownMs = 2_500L,
        )

        // 1. Connecting (!ready) pushes Off (0), then ready pushes Ambient (2).
        guard.recordAncPush(SonyAncModel.UI_MODE_OFF, nowMs = 1_000L)
        guard.recordAncPush(SonyAncModel.UI_MODE_AMBIENT, nowMs = 1_200L)

        // Settings immediately bounces back Off (0) 2ms later -> must be rejected.
        val bounceOff = guard.evaluateAncUpdate(
            requestedUiMode = SonyAncModel.UI_MODE_OFF,
            liveAncUiMode = SonyAncModel.UI_MODE_AMBIENT,
            ready = true,
            ancSupported = true,
            nowMs = 1_202L,
        )
        assertFalse(bounceOff.accepted)
        assertEquals("post_push_bounce", bounceOff.reason)

        // After bounce window settles, legitimate user tap to ANC (1) is accepted.
        val userTapAnc = guard.evaluateAncUpdate(
            requestedUiMode = SonyAncModel.UI_MODE_ANC,
            liveAncUiMode = SonyAncModel.UI_MODE_AMBIENT,
            ready = true,
            ancSupported = true,
            nowMs = 2_000L,
        )
        assertTrue(userTapAnc.accepted)

        // Provider pushes ANC (1) to both Settings and SystemUI -> must preserve prev = AMBIENT (2).
        guard.recordAncPush(SonyAncModel.UI_MODE_ANC, nowMs = 2_001L)
        guard.recordAncPush(SonyAncModel.UI_MODE_ANC, nowMs = 2_002L)

        // Both listeners bouncing back AMBIENT (2) must be rejected.
        val bounceAmbient1 = guard.evaluateAncUpdate(
            requestedUiMode = SonyAncModel.UI_MODE_AMBIENT,
            liveAncUiMode = SonyAncModel.UI_MODE_ANC,
            ready = true,
            ancSupported = true,
            nowMs = 2_004L,
        )
        assertFalse(bounceAmbient1.accepted)
        assertEquals("post_push_bounce", bounceAmbient1.reason)

        // Same-mode echo is always rejected.
        val sameMode = guard.evaluateAncUpdate(
            requestedUiMode = SonyAncModel.UI_MODE_ANC,
            liveAncUiMode = SonyAncModel.UI_MODE_ANC,
            ready = true,
            ancSupported = true,
            nowMs = 5_000L,
        )
        assertFalse(sameMode.accepted)
        assertEquals("already_in_mode", sameMode.reason)
    }

    @Test
    fun updateGuard_blocksInitialRegisterSettleAndTripsOscillationCooldown() {
        val guard = DeviceSettingsCore.UpdateGuard(
            registerSettleMs = 350L,
            bounceWindowMs = 500L,
            oscillationWindowMs = 2_000L,
            oscillationThreshold = 4,
            oscillationCooldownMs = 2_500L,
        )

        guard.recordForceRegister(nowMs = 1_000L)
        val duringSettle = guard.evaluateAncUpdate(
            requestedUiMode = SonyAncModel.UI_MODE_OFF,
            liveAncUiMode = SonyAncModel.UI_MODE_AMBIENT,
            ready = true,
            ancSupported = true,
            nowMs = 1_100L,
        )
        assertFalse(duringSettle.accepted)
        assertEquals("register_settle", duringSettle.reason)

        // Even without post-push timing, 4 rapid flips inside 2s trip cooldown.
        assertTrue(guard.evaluateAncUpdate(1, 2, true, true, 2_000L).accepted)
        assertTrue(guard.evaluateAncUpdate(2, 1, true, true, 2_600L).accepted)
        assertTrue(guard.evaluateAncUpdate(1, 2, true, true, 3_200L).accepted)
        val fourth = guard.evaluateAncUpdate(2, 1, true, true, 3_800L)
        assertFalse(fourth.accepted)
        assertEquals("oscillation_tripped", fourth.reason)

        val duringCooldown = guard.evaluateAncUpdate(0, 1, true, true, 4_500L)
        assertFalse(duringCooldown.accepted)
        assertEquals("oscillation_cooldown", duringCooldown.reason)

        val afterCooldown = guard.evaluateAncUpdate(0, 1, true, true, 6_400L)
        assertTrue(afterCooldown.accepted)
    }

    @Test
    fun updateGuard_blocksSwitchNoOpAndAmbientVoiceInsertionRebind() {
        val guard = DeviceSettingsCore.UpdateGuard()

        // No-op echo on Ambient Voice / Wind switch must be dropped so SonyHeadphoneRepository doesn't force mode.
        val noOp = guard.evaluateSwitchUpdate(
            settingId = DeviceSettingsCore.SETTING_ID_SONY_AMBIENT_VOICE,
            requestedChecked = true,
            liveChecked = true,
            supported = true,
            nowMs = 1_000L,
        )
        assertFalse(noOp.accepted)
        assertEquals("no_op", noOp.reason)

        // Entering AMBIENT_SOUND inserts 10005; rebind toggling voice right away is dropped.
        guard.recordAncPush(SonyAncModel.UI_MODE_ANC, nowMs = 2_000L)
        guard.recordSwitchPush(DeviceSettingsCore.SETTING_ID_SONY_AMBIENT_VOICE, checked = true, present = false, nowMs = 2_000L)

        guard.recordAncPush(SonyAncModel.UI_MODE_AMBIENT, nowMs = 2_600L)
        guard.recordSwitchPush(DeviceSettingsCore.SETTING_ID_SONY_AMBIENT_VOICE, checked = true, present = true, nowMs = 2_600L)

        val insertionBounce = guard.evaluateSwitchUpdate(
            settingId = DeviceSettingsCore.SETTING_ID_SONY_AMBIENT_VOICE,
            requestedChecked = false,
            liveChecked = true,
            supported = true,
            nowMs = 2_610L,
        )
        assertFalse(insertionBounce.accepted)
        assertEquals("just_inserted", insertionBounce.reason)

        // After bounce window expires, user toggling voice switch is accepted.
        val laterToggle = guard.evaluateSwitchUpdate(
            settingId = DeviceSettingsCore.SETTING_ID_SONY_AMBIENT_VOICE,
            requestedChecked = false,
            liveChecked = true,
            supported = true,
            nowMs = 3_200L,
        )
        assertTrue(laterToggle.accepted)

        // Subsequent push changing checked=true->false blocks immediate bounce back to true.
        guard.recordSwitchPush(DeviceSettingsCore.SETTING_ID_SONY_AMBIENT_VOICE, checked = false, present = true, nowMs = 3_205L)
        val switchBounce = guard.evaluateSwitchUpdate(
            settingId = DeviceSettingsCore.SETTING_ID_SONY_AMBIENT_VOICE,
            requestedChecked = true,
            liveChecked = false,
            supported = true,
            nowMs = 3_210L,
        )
        assertFalse(switchBounce.accepted)
        assertEquals("post_push_bounce", switchBounce.reason)
    }

    @Test
    fun ancIpcGuard_tripsOnRapidExternalPingPongAndResetsCleanly() {
        val guard = DeviceSettingsCore.AncIpcGuard(
            windowMs = 1_500L,
            maxTransitions = 4,
            cooldownMs = 2_000L,
        )
        assertTrue(guard.evaluateExternalTransition(SonyAncModel.UI_MODE_ANC, 1_000L).accepted)
        assertTrue(guard.evaluateExternalTransition(SonyAncModel.UI_MODE_AMBIENT, 1_100L).accepted)
        assertTrue(guard.evaluateExternalTransition(SonyAncModel.UI_MODE_ANC, 1_200L).accepted)
        val tripped = guard.evaluateExternalTransition(SonyAncModel.UI_MODE_AMBIENT, 1_300L)
        assertFalse(tripped.accepted)
        assertEquals("ipc_oscillation_tripped", tripped.reason)

        val blocked = guard.evaluateExternalTransition(SonyAncModel.UI_MODE_OFF, 2_000L)
        assertFalse(blocked.accepted)
        assertEquals("ipc_cooldown", blocked.reason)

        // Direct user UI action resets cooldown immediately.
        guard.reset()
        assertTrue(guard.evaluateExternalTransition(SonyAncModel.UI_MODE_OFF, 2_050L).accepted)
    }
}
