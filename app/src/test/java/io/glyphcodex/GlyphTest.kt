package io.glyphcodex

import com.nothing.ketchum.Glyph
import com.nothing.ketchum.GlyphFrame
import org.junit.Assert.*
import org.junit.Test

class GlyphTest {
    @Test fun ordinaryAndroidPhonesNeverEnableGlyphEvenWithMatchingModelNumbers() {
        assertNull(glyphDevice("Google", "Pixel 8"))
        assertNull(glyphDevice("samsung", "A142"))
        assertNull(glyphDevice("Other", "A059"))
        assertNull(glyphDevice("Nothing", "A063"))
        assertEquals(Glyph.DEVICE_23111, glyphDevice("Nothing", "A142"))
        assertEquals(Glyph.DEVICE_23113, glyphDevice("NOTHING", "A142P"))
        assertEquals(Glyph.DEVICE_24111, glyphDevice("Nothing", "A059P"))
    }

    @Test fun sdkFramesOnlyIlluminateStripC() {
        for (device in listOf(Glyph.DEVICE_23111, Glyph.DEVICE_23113, Glyph.DEVICE_24111)) {
            val total = if (device == Glyph.DEVICE_24111) 20 else 24
            for (level in Brightness.entries.map { it.level }) for (lit in 0..total) {
                val frame = stripFrame(GlyphFrame.Builder(device), lit, total, level)
                assertEquals(if (total == 20) 36 else 26, frame.size)
                frame.forEachIndexed { i, brightness -> assertEquals(if (i < lit) level else 0, brightness) }
            }
        }
    }
}
