package com.siliconlabs.bledemo.features.demo.thunderboard_demos

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.siliconlabs.bledemo.features.demo.thunderboard_demos.base.models.ThunderBoardDevice
import com.siliconlabs.bledemo.features.demo.thunderboard_demos.base.viewmodels.StatusViewModel
import com.siliconlabs.bledemo.features.demo.thunderboard_demos.demos.motion.viewmodels.MotionViewModel
import com.siliconlabs.bledemo.features.scan.browser.viewmodels.DeviceServicesViewModel
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

class StatusViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    @Test
    fun deviceFields_arePublishedAfterADeviceIsSet() {
        val bluetoothDevice = mockk<BluetoothDevice>()
        every { bluetoothDevice.name } returns "Board"
        every { bluetoothDevice.address } returns "AA:BB:CC:DD:EE:FF"
        val viewModel = StatusViewModel()
        viewModel.thunderboardDevice.value = ThunderBoardDevice(bluetoothDevice, "Kit")

        viewModel.setDeviceName("Renamed")
        viewModel.setModelNumber("BRD4166A")
        viewModel.setPowerSource(ThunderBoardDevice.PowerSource.COIN_CELL)
        viewModel.setBatteryLevel(80)
        viewModel.setFirmwareVersion("1.2.3")

        val device = viewModel.thunderboardDevice.value!!
        assertEquals("Renamed", device.name)
        assertEquals("BRD4166A", device.modelNumber)
        assertEquals(ThunderBoardDevice.PowerSource.COIN_CELL, device.powerSource)
        assertEquals(80, device.batteryLevel)
        assertEquals("1.2.3", device.firmwareVersion)
        assertEquals(ThunderBoardDevice.Type.THUNDERBOARD_SENSE, device.boardType)
    }

    @Test
    fun updates_doNothingUntilADeviceExists() {
        val viewModel = StatusViewModel()
        viewModel.setDeviceName("Ignored")
        assertEquals(null, viewModel.thunderboardDevice.value)
    }
}

class MotionViewModelTest {
    @Test
    fun resetOrientation_returnsFalseWithoutAConnection() {
        val characteristic = mockk<BluetoothGattCharacteristic>(relaxed = true)
        assertFalse(MotionViewModel().resetOrientation(null, characteristic))
    }

    @Test
    fun resetOrientation_writesTheResetCommand() {
        val characteristic = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val gatt = mockk<BluetoothGatt>()
        every { gatt.writeCharacteristic(characteristic) } returns true

        assertEquals(true, MotionViewModel().resetOrientation(gatt, characteristic))
        verify { characteristic.value = byteArrayOf(0x02) }
    }
}

class DeviceServicesViewModelTest {
    @Test
    fun deviceMode_startsNormalAndCanSwitchToDfu() {
        val viewModel = DeviceServicesViewModel()
        assertEquals(DeviceServicesViewModel.DeviceMode.NORMAL, viewModel.deviceMode)
        viewModel.deviceMode = DeviceServicesViewModel.DeviceMode.DFU
        assertEquals(DeviceServicesViewModel.DeviceMode.DFU, viewModel.deviceMode)
    }
}
