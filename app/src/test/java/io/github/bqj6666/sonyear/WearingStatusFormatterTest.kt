package io.github.bqj6666.sonyear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WearingStatusFormatterTest {

    @Test
    fun hidesNullBlankNotStartedOutOfRangeAndUnknown() {
        assertNull(WearingStatusFormatter.format(null, null, zh = true, tw = false))
        assertNull(WearingStatusFormatter.format("", null, zh = true, tw = false))
        assertNull(WearingStatusFormatter.format("   ", "GOOD", zh = false, tw = false))
        assertNull(WearingStatusFormatter.format("NOT_STARTED", null, zh = true, tw = false))
        assertNull(WearingStatusFormatter.format("OUT_OF_RANGE", "GOOD", zh = true, tw = false))
        assertNull(WearingStatusFormatter.format("SOMETHING_ELSE", null, zh = false, tw = false))
    }

    @Test
    fun formatsStartedAndUnsuccessfulInAllLocales() {
        assertEquals("检测中", WearingStatusFormatter.format("STARTED", null, zh = true, tw = false))
        assertEquals("檢測中", WearingStatusFormatter.format("STARTED", null, zh = true, tw = true))
        assertEquals("Checking", WearingStatusFormatter.format("started", null, zh = false, tw = false))

        assertEquals("检测未通过", WearingStatusFormatter.format("COMPLETED_UNSUCCESSFULLY", null, zh = true, tw = false))
        assertEquals("檢測未通過", WearingStatusFormatter.format("COMPLETED_UNSUCCESSFULLY", "POOR", zh = true, tw = true))
        assertEquals("Check failed", WearingStatusFormatter.format("COMPLETED_UNSUCCESSFULLY", null, zh = false, tw = false))
    }

    @Test
    fun formatsCompletedSuccessfullyByFitResult() {
        assertEquals("贴合良好", WearingStatusFormatter.format("COMPLETED_SUCCESSFULLY", "GOOD", zh = true, tw = false))
        assertEquals("貼合良好", WearingStatusFormatter.format("COMPLETED_SUCCESSFULLY", "GOOD", zh = true, tw = true))
        assertEquals("Good seal", WearingStatusFormatter.format("COMPLETED_SUCCESSFULLY", "good", zh = false, tw = false))

        assertEquals("贴合欠佳", WearingStatusFormatter.format("COMPLETED_SUCCESSFULLY", "POOR", zh = true, tw = false))
        assertEquals("貼合欠佳", WearingStatusFormatter.format("COMPLETED_SUCCESSFULLY", "POOR", zh = true, tw = true))
        assertEquals("Adjust fit", WearingStatusFormatter.format("COMPLETED_SUCCESSFULLY", "POOR", zh = false, tw = false))

        assertEquals("已完成", WearingStatusFormatter.format("COMPLETED_SUCCESSFULLY", null, zh = true, tw = false))
        assertEquals("已完成", WearingStatusFormatter.format("COMPLETED_SUCCESSFULLY", "OUT_OF_RANGE", zh = true, tw = true))
        assertEquals("Completed", WearingStatusFormatter.format("COMPLETED_SUCCESSFULLY", "", zh = false, tw = false))
    }
}
