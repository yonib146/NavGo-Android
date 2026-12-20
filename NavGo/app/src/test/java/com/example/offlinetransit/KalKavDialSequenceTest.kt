package com.example.offlinetransit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KalKavDialSequenceTest {
    @Test
    fun buildsDialUriWithMenuStopHashAndLineInOrder() {
        assertEquals(
            "tel:1700707050,,1,,20451%23,,18",
            KalKavDialSequence.buildTelUri("20451", "18")
        )
    }

    @Test
    fun stripsNonDigitsAndLimitsInputLength() {
        assertEquals(
            "tel:1700707050,,1,,204511%23,,1234",
            KalKavDialSequence.buildTelUri("20-451-1abc", "line 12345")
        )
    }

    @Test
    fun requiresBothStopAndLineNumbers() {
        assertNull(KalKavDialSequence.buildTelUri("", "18"))
        assertNull(KalKavDialSequence.buildTelUri("20451", ""))
    }
}
