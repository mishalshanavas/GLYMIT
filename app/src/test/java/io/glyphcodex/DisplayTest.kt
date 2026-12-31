package io.glyphcodex

import org.junit.Assert.assertEquals
import org.junit.Test

class DisplayTest {
    @Test fun threePresetsDefaultToMedium() {
        assertEquals(listOf(803, 2000, 4000), Brightness.entries.map { it.level })
        assertEquals(Brightness.Medium, Brightness.restore(null))
        assertEquals(Brightness.Medium, Brightness.restore("128"))
        for (value in Brightness.entries) assertEquals(value, Brightness.restore(value.name))
    }

    @Test fun monitoringRequiresValidSignInAndConsent() {
        assertEquals(true, monitoringAllowed(true, true, false, false))
        assertEquals(false, monitoringAllowed(true, true, true, false))
        assertEquals(false, monitoringAllowed(false, true, true, false))
        assertEquals(false, monitoringAllowed(true, false, false, false))
        assertEquals(false, monitoringAllowed(true, true, false, true))
    }

    @Test fun accountsKeepsLastUsagePage() {
        assertEquals(Page.Weekly, usagePage(Page.Accounts, Page.Weekly))
        assertEquals(Page.Daily, usagePage(Page.Daily, Page.Weekly))
        assertEquals(Page.Daily, usagePage(Page.Accounts, Page.Daily))
    }

    @Test fun pollsOnOneMinuteIntervals() {
        assertEquals(62_000L, nextRefresh(2_000L))
    }

    @Test fun compactResetLabels() {
        assertEquals("Reset time unavailable", resetLabel(null, 1))
        assertEquals("Resetting…", resetLabel(90, 100))
        assertEquals("Resets in 42s", resetLabel(142, 100))
        assertEquals("Resets in 15m", resetLabel(1000, 100))
        assertEquals("Resets in 2h 30m", resetLabel(9100, 100))
        assertEquals("Resets in 1d 3h", resetLabel(97300, 100))
    }

    @Test fun exhaustedQuotaCountsDownInSeconds() {
        assertEquals("Resets in 1d 3h 0m 1s", resetLabel(97301, 100, showSeconds = true))
        assertEquals("Resets in 1m 0s", resetLabel(160, 100, showSeconds = true))
        assertEquals("Resets in 59s", resetLabel(160, 101, showSeconds = true))
        assertEquals("Resetting…", resetLabel(160, 160, showSeconds = true))
    }

    @Test fun onlyLockCpuForUsableLightsWhenScreenIsOffAndSensorNeedsIt() {
        assertEquals(true, needsCpu(1, false, false))
        assertEquals(false, needsCpu(0, false, false))
        assertEquals(false, needsCpu(1, true, false))
        assertEquals(false, needsCpu(1, false, true))
    }

    @Test fun smallPositiveUsageIsVisibleAndZeroStaysDark() {
        for (segments in listOf(20, 24)) {
            assertEquals(0, Window(18000, 0.0, null).lights(segments))
            assertEquals(1, Window(18000, 0.1, null).lights(segments))
            assertEquals(1, Window(18000, 1.0, null).lights(segments))
        }
        assertEquals("0%", usageLabel(0f))
        assertEquals("<1%", usageLabel(.1f))
        assertEquals("1%", usageLabel(1f))
        assertEquals(">99%", usageLabel(99.9f))
        assertEquals("100%", usageLabel(100f))
    }
    @Test fun remainingAndAuto() {
        val short = Window(18000,25.0,200)
        val week = Window(604800,80.0,105)
        val data = Reading(listOf(short,week),100)
        assertEquals(18,short.segments(24,true))
        assertEquals(6,short.segments(24,false))
        assertEquals(0,short.copy(used=0.0).segments(24,true))
        assertEquals(0,short.copy(used=100.0).segments(24,true))
        assertEquals("5h",short.shortName())
        assertEquals(Page.Weekly,data.tightest(101,Page.Daily))
        assertEquals(Page.Daily,data.tightest(105,Page.Weekly))
    }
    @Test fun confirmsResetAfterPreviousDeadline() {
        assertEquals(false,resetConfirmed(100,100,105))
        assertEquals(true,resetConfirmed(100,300,105))
        assertEquals(false,resetConfirmed(100,300,99))
    }
}
