package io.glyphcodex

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class UsageTest {
    @Test fun widgetOrdersPagesByResetAndSkipsExpiredWindows() {
        val resets = mapOf(Page.Daily to 200L, Page.Weekly to 150L)
        assertEquals(listOf(Page.Weekly, Page.Daily), quotaPages(resets, 100))
        assertEquals(listOf(Page.Daily), quotaPages(resets, 150))
        assertTrue(quotaPages(resets, 200).isEmpty())
        assertEquals(listOf(Page.Weekly), quotaPages(mapOf(Page.Weekly to 0L), 100))
        assertEquals(listOf(Page.Daily, Page.Weekly), quotaPages(mapOf(Page.Weekly to 0L, Page.Daily to 200L), 100))
    }

    @Test fun widgetPrioritizesAStillExhaustedWindow() {
        val resets = mapOf(Page.Daily to 150L, Page.Weekly to 200L)
        assertEquals(listOf(Page.Weekly, Page.Daily), quotaPages(resets, 100, setOf(Page.Weekly)))
        assertEquals(listOf(Page.Weekly), quotaPages(resets, 150, setOf(Page.Daily)))
    }

    @Test fun widgetMarksOldAndLegacyReadingsStale() {
        assertFalse(widgetReadingIsStale(100, 1899))
        assertTrue(widgetReadingIsStale(100, 1900))
        assertTrue(widgetReadingIsStale(0, 100))
        assertTrue(widgetReadingIsStale(100, 99))
    }

    @Test fun gaugesMatchHardware() {
        for (total in listOf(20, 24)) {
            for (step in 0..4) {
                assertEquals(total * step / 4, Window(18000, step * 25.0, null).lights(total))
            }
        }
    }

    @Test fun choosesWindowByDurationAndExpiresAtReset() {
        val sample = JSONObject("""{"rate_limit":{
          "primary_window":{"limit_window_seconds":604800,"used_percent":79,"reset_at":1200},
          "secondary_window":{"limit_window_seconds":18000,"used_percent":12.5,"reset_after_seconds":15}
        }}""")
        val data = Reading.parse(sample, 1000)
        val short = data.window(Page.Daily)!!
        val week = data.window(Page.Weekly)!!
        assertEquals("Weekly", week.label)
        assertEquals("5 hours", short.label)
        assertEquals(3, short.lights(24))
        assertTrue(data.fresh(short, 1014))
        assertFalse(data.fresh(short, 1015))
        assertFalse(data.fresh(week, 1120))
        assertFalse(data.fresh(week, 999))
    }

    @Test fun noInventedQuota() {
        assertNull(Reading.parse(JSONObject(), 100).window(Page.Daily))
        val payload = JSONObject("""{"rate_limit":{
          "primary_window":{"limit_window_seconds":18000},
          "secondary_window":{"limit_window_seconds":604800,"used_percent":103}
        }}""")
        val data = Reading.parse(payload, 100)
        assertEquals(1, data.windows.size)
        assertNull(data.window(Page.Daily))
        assertNull(data.window(Page.Accounts))
        assertEquals(20, data.window(Page.Weekly)!!.lights(20))
    }

    @Test fun flipMustBeStableAndLiftClearsImmediately() {
        val detector = FlipDetector()
        assertFalse(detector.sample(9.8f, 0))
        assertFalse(detector.sample(-9.7f, 100))
        assertFalse(detector.sample(-8.0f, 500))
        assertFalse(detector.sample(-9.7f, 650))
        assertFalse(detector.sample(-9.7f, 1149))
        assertTrue(detector.sample(-9.8f, 1150))
        assertTrue(detector.sample(-8.0f, 1250))
        assertFalse(detector.sample(-3.0f, 1300))
    }
}
