package com.siliconlabs.bledemo.features.demo.channel_sounding.utils

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ReflectorBondUtilsTest {
    private val adapter = mockk<BluetoothAdapter>()
    private val device = mockk<BluetoothDevice>()

    @Before
    fun setUp() {
        mockkStatic(BluetoothAdapter::class)
        every { BluetoothAdapter.getDefaultAdapter() } returns adapter
        every { device.address } returns "aa:bb:cc:dd:ee:ff"
        every { adapter.bondedDevices } returns setOf(device)
    }

    @After
    fun tearDown() {
        unmockkStatic(BluetoothAdapter::class)
    }

    @Test
    fun bondedLookupIsCaseInsensitive() {
        assertTrue(ReflectorBondUtils.isDeviceBonded("AA:BB:CC:DD:EE:FF"))
        assertFalse(ReflectorBondUtils.isDeviceBonded("11:22:33:44:55:66"))
        assertSame(device, ReflectorBondUtils.findBondedDevice("AA:BB:CC:DD:EE:FF"))
    }

    @Test
    fun aMissingAdapterOrUnbondedDeviceDoesNotRemoveABond() {
        every { BluetoothAdapter.getDefaultAdapter() } returns null
        assertFalse(ReflectorBondUtils.isDeviceBonded("AA:BB:CC:DD:EE:FF"))

        every { BluetoothAdapter.getDefaultAdapter() } returns adapter
        every { device.bondState } returns BluetoothDevice.BOND_NONE
        assertFalse(ReflectorBondUtils.removeBondSilently("AA:BB:CC:DD:EE:FF"))
    }
}
