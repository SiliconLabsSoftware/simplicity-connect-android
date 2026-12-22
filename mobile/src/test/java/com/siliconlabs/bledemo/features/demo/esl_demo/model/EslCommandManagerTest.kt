package com.siliconlabs.bledemo.features.demo.esl_demo.model

import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattService
import com.siliconlabs.bledemo.bluetooth.ble.GattCharacteristic
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class EslCommandManagerTest {
    private val gatt = mockk<BluetoothGatt>(relaxed = true)
    private val service = mockk<BluetoothGattService>(relaxed = true)
    private val control = mockk<BluetoothGattCharacteristic>(relaxed = true)
    private val image = mockk<BluetoothGattCharacteristic>(relaxed = true)
    private val controlWrites = mutableListOf<ByteArray>()
    private val imageWrites = mutableListOf<ByteArray>()
    private var timeouts = 0
    private lateinit var manager: EslCommandManager

    @Before
    fun setUp() {
        every { gatt.getService(any()) } returns service
        every { service.getCharacteristic(GattCharacteristic.EslControlPoint.uuid) } returns control
        every { service.getCharacteristic(GattCharacteristic.EslTransferImage.uuid) } returns image
        every { control.setValue(any<ByteArray>()) } answers {
            controlWrites.add(firstArg())
            true
        }
        every { image.setValue(any<ByteArray>()) } answers {
            imageWrites.add(firstArg())
            true
        }
        manager = EslCommandManager(gatt) { timeouts++ }
    }

    @Test
    fun tagCommandsAreSpaceSeparatedTextWrittenToTheControlPoint() {
        manager.connectTagById(3)
        manager.configureTag()
        manager.toggleLed(shouldSubmitStateOn = true, eslId = 2)
        manager.toggleAllLeds(shouldSubmitStateOn = false)
        manager.displayAllTagsImage(imageIndex = 1, displayIndex = 0)
        manager.removeTag(4)

        assertEquals(
            listOf(
                "connect 3",
                "config full",
                "led on 2",
                "led off all",
                "display_image all 1 0",
                "unassociate 4",
            ),
            controlWrites.map { String(it) },
        )
        assertEquals(6, timeouts)
    }

    @Test
    fun imageChunksStartWithALastChunkFlag() {
        manager.sendImageWrite(byteArrayOf(0x10, 0x20), lastChunk = false)
        manager.sendImageWrite(byteArrayOf(0x30), lastChunk = true)

        assertArrayEquals(byteArrayOf(0x00, 0x10, 0x20), imageWrites[0])
        assertArrayEquals(byteArrayOf(0x01, 0x30), imageWrites[1])
        assertEquals(2, timeouts)
    }

    @Test
    fun commandLookupReturnsNullForAnUnusedCode() {
        assertEquals(EslCommand.PING, EslCommand.fromCode(8))
        assertNull(EslCommand.fromCode(4))
    }
}
