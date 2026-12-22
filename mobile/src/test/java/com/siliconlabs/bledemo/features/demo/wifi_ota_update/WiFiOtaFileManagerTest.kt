package com.siliconlabs.bledemo.features.demo.wifi_ota_update

import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.OpenableColumns
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class WiFiOtaFileManagerTest {
    private val context = mockk<Context>(relaxed = true)
    private val manager = WiFiOtaFileManager(context)

    @Test
    fun onlyAnRpsNameIsAccepted() {
        manager.otaFilename = "firmware.rps"
        assertTrue(manager.hasCorrectFileExtensionRPS())

        manager.otaFilename = "APP.RPS"
        assertTrue(manager.hasCorrectFileExtensionRPS())

        manager.otaFilename = "firmware.gbl"
        assertFalse(manager.hasCorrectFileExtensionRPS())
    }

    @Test
    fun theDisplayNameAndFileBytesAreReadFromTheSelectedUri() {
        val resolver = mockk<ContentResolver>()
        val cursor = mockk<Cursor>(relaxed = true)
        val uri = mockk<Uri>()
        every { context.contentResolver } returns resolver
        every { uri.scheme } returns "content"
        every { resolver.query(uri, null, null, null, null) } returns cursor
        every { cursor.moveToFirst() } returns true
        every { cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME) } returns 0
        every { cursor.getString(0) } returns "update.rps"
        every { resolver.openInputStream(uri) } returns ByteArrayInputStream(byteArrayOf(9, 8))

        manager.readFilename(uri)
        manager.readFile(uri)

        assertEquals("update.rps", manager.otaFilename)
        assertArrayEquals(byteArrayOf(9, 8), manager.otaFile)
    }
}
