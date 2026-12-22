package com.siliconlabs.bledemo.utils

import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.Test

class GattQueueTest {
    private val gatt = mockk<BluetoothGatt>(relaxed = true)
    private val first = mockk<BluetoothGattCharacteristic>(relaxed = true)
    private val second = mockk<BluetoothGattCharacteristic>(relaxed = true)

    @Test
    fun theNextCommandWaitsUntilTheCurrentOneFinishes() {
        every { gatt.readCharacteristic(first) } returns true
        every { gatt.writeCharacteristic(second) } returns true
        val queue = GattQueue(gatt)

        queue.queueRead(first)
        queue.queueWrite(second)
        verify { gatt.readCharacteristic(first) }
        verify(exactly = 0) { gatt.writeCharacteristic(second) }

        queue.handleCommandProcessed()
        verifyOrder {
            gatt.readCharacteristic(first)
            gatt.writeCharacteristic(second)
        }
    }

    @Test
    fun aRejectedCommandLetsTheFollowingCommandRunImmediately() {
        every { gatt.readCharacteristic(first) } returns false
        every { gatt.writeCharacteristic(second) } returns true
        val queue = GattQueue(gatt)

        queue.queueRead(first)
        queue.queueWrite(second)

        verifyOrder {
            gatt.readCharacteristic(first)
            gatt.writeCharacteristic(second)
        }
    }

    @Test
    fun aMissingCharacteristicIsSkipped() {
        every { gatt.writeCharacteristic(second) } returns true
        val queue = GattQueue(gatt)

        queue.queueRead(null)
        queue.queueWrite(second)

        verify { gatt.writeCharacteristic(second) }
    }
}
