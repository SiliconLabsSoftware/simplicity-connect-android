package com.siliconlabs.bledemo.features.iop_test.test_cases.ota

import android.content.ContentResolver
import android.content.Context
import android.content.res.AssetManager
import android.database.Cursor
import android.net.Uri
import android.provider.OpenableColumns
import com.siliconlabs.bledemo.features.iop_test.models.IopBoard
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class OtaFileManagerTest {
    private val context = mockk<Context>(relaxed = true)
    private val manager = OtaFileManager(context)

    @Test
    fun onlyAGblNameIsAccepted() {
        manager.otaFilename = "firmware.gbl"
        assertTrue(manager.hasCorrectFileExtension())

        manager.otaFilename = "APP.GBL"
        assertTrue(manager.hasCorrectFileExtension())

        manager.otaFilename = "firmware.bin"
        assertFalse(manager.hasCorrectFileExtension())
    }

    @Test
    fun acknowledgedAndPlainImagesAreLoadedFromTheBoardAsset() {
        val assets = mockk<AssetManager>()
        every { context.assets } returns assets
        every { assets.open("iop/1.2.0/iop-4181a-update.gbl") } returns ByteArrayInputStream(byteArrayOf(1, 2, 3))
        every { assets.open("iop/1.2.0/iop-4181a.gbl") } returns ByteArrayInputStream(byteArrayOf(4, 5))

        manager.findGblFile("1.2.0", IopBoard.BRD_4181A, isTestAck = true)
        assertEquals("iop-4181a-update.gbl", manager.otaFilename)
        assertArrayEquals(byteArrayOf(1, 2, 3), manager.otaFile)

        manager.findGblFile("1.2.0", IopBoard.BRD_4181A, isTestAck = false)
        assertEquals("iop-4181a.gbl", manager.otaFilename)
        assertArrayEquals(byteArrayOf(4, 5), manager.otaFile)
    }

    @Test
    fun aContentUriUsesTheDisplayNameAndAFileUriUsesTheLastPathSegment() {
        val resolver = mockk<ContentResolver>()
        val cursor = mockk<Cursor>(relaxed = true)
        val contentUri = mockk<Uri>()
        every { context.contentResolver } returns resolver
        every { resolver.query(contentUri, null, null, null, null) } returns cursor
        every { contentUri.scheme } returns "content"
        every { cursor.moveToFirst() } returns true
        every { cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME) } returns 0
        every { cursor.getString(0) } returns "update.gbl"

        manager.readFilename(contentUri)
        assertEquals("update.gbl", manager.otaFilename)

        val fileUri = mockk<Uri>()
        every { fileUri.scheme } returns "file"
        every { fileUri.path } returns "/storage/firmware.gbl"
        manager.readFilename(fileUri)
        assertEquals("firmware.gbl", manager.otaFilename)
    }

    @Test
    fun readFileCopiesTheSelectedBytes() {
        val resolver = mockk<ContentResolver>()
        val uri = mockk<Uri>()
        every { context.contentResolver } returns resolver
        every { resolver.openInputStream(uri) } returns ByteArrayInputStream(byteArrayOf(9, 8, 7))

        manager.readFile(uri)

        assertArrayEquals(byteArrayOf(9, 8, 7), manager.otaFile)
    }
}
