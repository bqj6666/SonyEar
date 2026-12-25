package io.github.bqj6666.sonyear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OverviewLayoutPrefsTest {
    @Test
    fun normalizesDuplicatesAndUnknownIds() {
        val normalized = OverviewLayoutPrefs.normalizeOrder("sound_audio,unknown,sound_audio,anc_control")
        assertEquals(OverviewLayoutPrefs.CARD_SOUND_AUDIO, normalized[0])
        assertEquals(OverviewLayoutPrefs.CARD_ANC_CONTROL, normalized[1])
        assertEquals(OverviewLayoutPrefs.DEFAULT_ORDER.size, normalized.size)
        assertTrue(normalized.containsAll(OverviewLayoutPrefs.DEFAULT_ORDER))
    }

    @Test
    fun moveAndHideRoundTrip() {
        val moved = OverviewLayoutPrefs.moveItem(OverviewLayoutPrefs.DEFAULT_ORDER, 0, 2)
        assertEquals(OverviewLayoutPrefs.DEFAULT_ORDER[0], moved[2])

        val hidden = OverviewLayoutPrefs.parseHidden("multipoint,bogus,extra_features")
        assertEquals(setOf(OverviewLayoutPrefs.CARD_MULTIPOINT, OverviewLayoutPrefs.CARD_EXTRA_FEATURES), hidden)
        assertEquals("multipoint,extra_features", OverviewLayoutPrefs.serializeHidden(hidden))
    }
}
