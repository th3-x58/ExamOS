package com.examos.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CommonUtilsTest {

    @Test
    fun `text normalizer strips question numbers and detects high similarity`() {
        val a = "Q.12) What is the time complexity of binary search?"
        val b = "What is the time complexity of binary search"
        val sim = TextNormalizer.similarity(a, b)
        assertTrue("Expected similarity >= 0.95 but was $sim", sim >= 0.95f)
    }

    @Test
    fun `countdown formatter handles hours and minutes cleanly`() {
        assertEquals("05:09", TimeFormatters.formatCountdown(309_000L))
        assertEquals("01:02:03", TimeFormatters.formatCountdown(3723_000L))
        assertEquals("00:00", TimeFormatters.formatCountdown(-500L))
    }
}
