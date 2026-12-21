package com.siliconlabs.bledemo.features.demo.throughput.viewmodels

import android.bluetooth.BluetoothGattCharacteristic
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.siliconlabs.bledemo.bluetooth.ble.GattCharacteristic
import com.siliconlabs.bledemo.features.demo.throughput.models.PhyStatus
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ThroughputViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private val viewModel = ThroughputViewModel()

    @Test
    fun updateDownload_mapsPhyMtuAndPduBytes() {
        viewModel.updateDownload(characteristic(0x02), GattCharacteristic.ThroughputPhyStatus)
        viewModel.updateDownload(characteristic(0xFF), GattCharacteristic.ThroughputMtuSize)
        viewModel.updateDownload(characteristic(0xF0), GattCharacteristic.ThroughputPduSize)

        assertEquals(PhyStatus.PHY_2M, viewModel.phyStatus.value)
        assertEquals(255, viewModel.mtuSize.value)
        assertEquals(240, viewModel.pduSize.value)
    }

    @Test
    fun updateDownload_scalesConnectionParameters() {
        val sixUnits =
            mockk<BluetoothGattCharacteristic> {
                every { value } returns byteArrayOf(0x06, 0x00)
            }
        viewModel.updateDownload(sixUnits, GattCharacteristic.ThroughputConnectionInterval)
        viewModel.updateDownload(sixUnits, GattCharacteristic.ThroughputSlaveLatency)
        viewModel.updateDownload(
            mockk { every { value } returns byteArrayOf(0x64, 0x00) },
            GattCharacteristic.ThroughputSupervisionTimeout,
        )

        assertEquals(7.5, viewModel.connectionInterval.value!!, 0.001)
        assertEquals(7.5, viewModel.slaveLatency.value!!, 0.001)
        assertEquals(1000, viewModel.supervisionTimeout.value)
    }

    @Test
    fun transmissionToggle_tracksUploadAndDownloadSeparately() {
        viewModel.toggleTestState(toggleOn = true, isUpload = true)
        assertTrue(viewModel.isUploadActive)
        assertEquals(false, viewModel.isDownloadActive.value)

        viewModel.updateDownload(characteristic(1), GattCharacteristic.ThroughputTransmissionOn)
        assertTrue(viewModel.isDownloadActive.value!!)

        viewModel.toggleTestState(toggleOn = false, isUpload = true)
        viewModel.toggleTestState(toggleOn = false, isUpload = false)
        assertFalse(viewModel.isUploadActive)
        assertEquals(false, viewModel.isDownloadActive.value)
        assertEquals(0, viewModel.throughputSpeed.value)
    }

    @Test
    fun notificationsAndIndications_recordWhichStreamIsActive() {
        viewModel.updateDownload(characteristic(0, 0, 0, 0), GattCharacteristic.ThroughputNotifications)
        assertTrue(viewModel.isDownloadingNotifications)

        viewModel.updateDownload(characteristic(0, 0), GattCharacteristic.ThroughputIndications)
        assertFalse(viewModel.isDownloadingNotifications)
    }

    private fun characteristic(vararg values: Int): BluetoothGattCharacteristic =
        mockk {
            every { value } returns values.map { it.toByte() }.toByteArray()
        }
}
