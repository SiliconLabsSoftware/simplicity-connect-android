package com.siliconlabs.bledemo.features.demo.range_test.presenters

import android.bluetooth.BluetoothDevice
import android.os.Looper
import com.siliconlabs.bledemo.bluetooth.ble.BluetoothDeviceInfo
import com.siliconlabs.bledemo.features.demo.range_test.models.RangeTestMode
import com.siliconlabs.bledemo.features.demo.range_test.models.TxPower
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.LinkedHashMap

class RangeTestPresenterTest {
    private val presenter = RangeTestPresenter()
    private val view = RecordingView()

    @Before
    fun setUp() {
        mockkStatic(Looper::class)
        val looper = mockk<Looper>()
        every { looper.thread } returns Thread.currentThread()
        every { Looper.getMainLooper() } returns looper
    }

    @After
    fun tearDown() {
        unmockkStatic(Looper::class)
    }

    @Test
    fun deviceAddressLookupAndSwitchIsolateTheActiveDevice() {
        presenter.setDeviceInfoAt(1, device("AA:BB"))
        presenter.setDeviceInfoAt(2, device("CC:DD"))
        presenter.setModeAt(1, RangeTestMode.Rx)
        presenter.setModeAt(2, RangeTestMode.Tx)
        presenter.setView(view)

        presenter.onDeviceNameUpdated("CC:DD", "Remote")
        assertNull(view.deviceName)
        assertEquals("Remote", presenter.deviceState2.deviceName)

        presenter.switchCurrentDevice()
        presenter.onDeviceNameUpdated("CC:DD", "Remote kit")
        assertEquals("Remote kit", view.deviceName)
        assertEquals(RangeTestMode.Tx, presenter.getMode())

        presenter.onDeviceNameUpdated("EE:FF", "Unknown")
        assertEquals("Remote kit", view.deviceName)
        assertNull(presenter.getDeviceByAddress("EE:FF"))
    }

    @Test
    fun packetSentIsStoredOnlyWhenItDoesNotExceedTheRequiredCount() {
        presenter.setDeviceInfo(device("AA:BB"))
        presenter.setView(view)

        presenter.onPacketRequiredUpdated("AA:BB", 10)
        presenter.onPacketSentUpdated("AA:BB", 11)
        assertNull(view.packetsSent)
        assertNull(presenter.currentDevice.packetsSent)

        presenter.onPacketSentUpdated("AA:BB", 10)
        assertEquals(10, view.packetsSent)
    }

    @Test
    fun rangesStepTxPowerByFivePayloadByOneAndWindowByDoubling() {
        presenter.setDeviceInfo(device("AA:BB"))
        presenter.currentDevice.txPower = TxPower(0)
        presenter.currentDevice.payloadLength = 6
        presenter.currentDevice.maWindowSize = 8
        presenter.setView(view)

        presenter.onTxPowerRangeUpdated("AA:BB", -5, 5)
        presenter.onPayloadLengthRangeUpdated("AA:BB", 5, 7)
        presenter.onMaWindowSizeRangeUpdated("AA:BB", 2, 16)

        assertEquals(listOf(-5, 0, 5), view.txPowers?.map { it.asCharacteristicValue() })
        assertEquals(listOf(5, 6, 7), view.payloadLengths)
        assertEquals(listOf(2, 4, 8, 16), view.maWindows)
    }

    @Test
    fun testDataComputesPacketErrorRateAndMovingAverage() {
        presenter.setDeviceInfo(device("AA:BB"))
        presenter.currentDevice.maWindowSize = 4
        presenter.setView(view)
        view.clearRecordedResults()

        presenter.onTestDataReceived("AA:BB", rssi = -40, packetCount = 100, packetReceived = 75)

        assertEquals(listOf(75 to 100), view.rx)
        assertEquals(25f, view.per.single(), 0.001f)
        assertEquals(625f, view.ma.single(), 0.001f)
        assertEquals(-40, view.rssi)
    }

    @Test
    fun aLowerPacketCountClearsTheRunningResults() {
        presenter.setDeviceInfo(device("AA:BB"))
        presenter.currentDevice.maWindowSize = 4
        presenter.setView(view)
        view.clearRecordedResults()

        presenter.onTestDataReceived("AA:BB", rssi = -40, packetCount = 10, packetReceived = 10)
        presenter.onTestDataReceived("AA:BB", rssi = -55, packetCount = 2, packetReceived = 2)

        assertEquals(1, view.cleared)
        assertEquals(0f, view.per[view.per.lastIndex - 1], 0.001f)
        assertEquals(listOf(10 to 10, 2 to 2), view.rx)
    }

    @Test
    fun setViewReplaysStoredStateAndResetClearsOneDevice() {
        presenter.setDeviceInfoAt(1, device("AA:BB"))
        presenter.setModeAt(1, RangeTestMode.Tx)
        presenter.setTestRunningAt(1, true)
        presenter.deviceState1.deviceName = "Kit"
        presenter.deviceState1.per = 12.5f
        presenter.deviceState1.ma = 3f
        presenter.deviceState1.packetsReceived = 8
        presenter.deviceState1.packetCount = 10
        presenter.deviceState1.phy = 2
        presenter.deviceState1.phyMap = linkedMapOf(2 to "2M")

        presenter.setView(view)

        assertEquals("Kit", view.deviceName)
        assertEquals(12.5f, view.per.single(), 0.001f)
        assertEquals(3f, view.ma.single(), 0.001f)
        assertEquals(listOf(8 to 10), view.rx)
        assertEquals(2, view.phy)

        presenter.resetDeviceAt(1)
        assertNull(presenter.getDeviceInfoAt(1))
        assertNull(presenter.deviceState1.mode)
        assertFalse(presenter.deviceState1.testRunning)
        assertEquals(RangeTestMode.Tx, RangeTestMode.fromCode(2))
        assertEquals(RangeTestMode.Rx, RangeTestMode.fromCode(1))
    }

    @Test
    fun fromCodeRejectsAnUnknownMode() {
        try {
            RangeTestMode.fromCode(9)
            throw AssertionError("Expected IllegalArgumentException")
        } catch (error: IllegalArgumentException) {
            assertTrue(error.message!!.contains("9"))
        }
    }

    private fun device(address: String): BluetoothDeviceInfo {
        val bluetoothDevice = mockk<BluetoothDevice>()
        every { bluetoothDevice.address } returns address
        return BluetoothDeviceInfo(bluetoothDevice)
    }

    private class RecordingView : RangeTestPresenter.RangeTestView {
        var deviceName: String? = null
        var txPowers: List<TxPower>? = null
        var payloadLengths: List<Int>? = null
        var maWindows: List<Int>? = null
        var packetsSent: Int? = null
        var phy: Int? = null
        var rssi: Int? = null
        var cleared = 0
        val per = mutableListOf<Float>()
        val ma = mutableListOf<Float>()
        val rx = mutableListOf<Pair<Int, Int>>()

        fun clearRecordedResults() {
            per.clear()
            ma.clear()
            rx.clear()
            cleared = 0
        }

        override fun runOnUiThread(runnable: Runnable?) {
            runnable?.run()
        }

        override fun showDeviceName(name: String?) {
            deviceName = name
        }

        override fun showModelNumber(
            number: String?,
            running: Boolean?,
        ) = Unit

        override fun showTxPower(
            power: TxPower?,
            values: List<TxPower>,
        ) {
            txPowers = values
        }

        override fun showPayloadLength(
            length: Int,
            values: List<Int>,
        ) {
            payloadLengths = values
        }

        override fun showMaWindowSize(
            size: Int,
            values: List<Int>,
        ) {
            maWindows = values
        }

        override fun showChannelNumber(number: Int) = Unit

        override fun showPacketCountRepeat(enabled: Boolean) = Unit

        override fun showPacketRequired(required: Int) = Unit

        override fun showPacketSent(sent: Int) {
            packetsSent = sent
        }

        override fun showPer(per: Float) {
            this.per.add(per)
        }

        override fun showMa(ma: Float) {
            this.ma.add(ma)
        }

        override fun showRemoteId(id: Int) = Unit

        override fun showSelfId(id: Int) = Unit

        override fun showUartLogEnabled(enabled: Boolean) = Unit

        override fun showRunningState(running: Boolean) = Unit

        override fun showTestRssi(rssi: Int) {
            this.rssi = rssi
        }

        override fun showTestRx(
            received: Int,
            required: Int,
        ) {
            rx.add(received to required)
        }

        override fun showPhy(
            phy: Int,
            values: LinkedHashMap<Int, String>,
        ) {
            this.phy = phy
        }

        override fun clearTestResults() {
            cleared++
        }
    }
}
