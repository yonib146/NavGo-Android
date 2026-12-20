package com.example.offlinetransit

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class RavKavScannerApduTest {
    @Test
    fun selectAidCommandUsesIso7816SelectByNameAndLe() {
        val command = RavKavScanner.buildSelectAidCommand()
        assertEquals(16, command.size)
        assertArrayEquals(
            byteArrayOf(
                0x00, 0xA4.toByte(), 0x04, 0x00, 0x0A,
                0x63, 0x64, 0x63, 0x00, 0x00, 0x00, 0x00, 0x32, 0x32, 0x31,
                0x00
            ),
            command
        )
    }
}
