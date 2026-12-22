package com.siliconlabs.bledemo.features.demo.throughput.viewmodels

import android.bluetooth.BluetoothGattCharacteristic
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import com.siliconlabs.bledemo.bluetooth.ble.GattCharacteristic
import com.siliconlabs.bledemo.features.demo.throughput.models.PhyStatus
import com.siliconlabs.bledemo.features.demo.throughput.utils.Converter
import timber.log.Timber
import java.util.Timer
import java.util.TimerTask

data class DataTransferMetrics(
    val speedBitsPerSec: Int,
    val packetCount: Int,
    val pduSize: Int,
    val isUpload: Boolean,
    val notifications: Boolean,
    val testActive: Boolean,
)

class ThroughputViewModel : ViewModel() {
    private val _phyStatus: MutableLiveData<PhyStatus> = MutableLiveData()
    val phyStatus = _phyStatus
    private val _mtuSize: MutableLiveData<Int> = MutableLiveData()
    val mtuSize: LiveData<Int> = _mtuSize
    private val _pduSize: MutableLiveData<Int> = MutableLiveData()
    val pduSize: LiveData<Int> = _pduSize
    private val _connectionInterval: MutableLiveData<Double> = MutableLiveData()
    val connectionInterval = _connectionInterval
    private val _slaveLatency: MutableLiveData<Double> = MutableLiveData()
    val slaveLatency = _slaveLatency
    private val _supervisionTimeout: MutableLiveData<Int> = MutableLiveData()
    val supervisionTimeout: LiveData<Int> = _supervisionTimeout
    private val _throughputSpeed: MutableLiveData<Int> = MutableLiveData()
    val throughputSpeed: LiveData<Int> = _throughputSpeed
    private val _dataTransferMetrics = MutableLiveData<DataTransferMetrics>()
    val dataTransferMetrics: LiveData<DataTransferMetrics> = _dataTransferMetrics
    private val _throughputResult = MutableLiveData<ByteArray>()
    val throughputResult: LiveData<ByteArray> = _throughputResult

    private var bitsCounted: Int = 0
    private var packetsCounted: Int = 0
    private var timerTask: TimerTask? = null
    private var timer: Timer? = null

    val isDownloadActive: MutableLiveData<Boolean> = MutableLiveData(false)
    var isUploadActive = false
    var isDownloadingNotifications = true
    private var uploadUsesNotifications = true

    fun updateDownload(
        characteristic: BluetoothGattCharacteristic,
        gattCharacteristic: GattCharacteristic,
    ) {
        when (gattCharacteristic) {
            GattCharacteristic.ThroughputPhyStatus -> {
                updatePhyStatus(characteristic)
            }

            GattCharacteristic.ThroughputConnectionInterval -> {
                updateConnectionInterval(characteristic)
            }

            GattCharacteristic.ThroughputSlaveLatency -> {
                updateSlaveLatency(characteristic)
            }

            GattCharacteristic.ThroughputSupervisionTimeout -> {
                updateSupervisionTimeout(characteristic)
            }

            GattCharacteristic.ThroughputMtuSize -> {
                updateMtuSize(characteristic)
            }

            GattCharacteristic.ThroughputPduSize -> {
                updatePduSize(characteristic)
            }

            GattCharacteristic.ThroughputTransmissionOn -> {
                val toggleOn = (characteristic.value[0] == 1.toByte())
                toggleTestState(toggleOn, false)
            }

            GattCharacteristic.ThroughputIndications -> {
                isDownloadingNotifications = false
                addBitsToCount(characteristic.value.size)
            }

            GattCharacteristic.ThroughputNotifications -> {
                isDownloadingNotifications = true
                addBitsToCount(characteristic.value.size)
            }

            GattCharacteristic.ThroughputResult -> {
                characteristic.value?.let { _throughputResult.postValue(it) }
            }

            else -> { }
        }
    }

    fun addBitsToCount(packetSize: Int) {
        bitsCounted += packetSize * 8
        packetsCounted++
    }

    fun setUploadUsesNotifications(notifications: Boolean) {
        uploadUsesNotifications = notifications
    }

    fun currentUploadUsesNotifications(): Boolean = uploadUsesNotifications

    fun toggleTestState(
        toggleOn: Boolean,
        isUpload: Boolean,
    ) {
        Timber.d("Toggle test state. IsActive = %s, isUpload = %s", toggleOn, isUpload)
        if (toggleOn) {
            if (isUpload) {
                isUploadActive = true
            } else {
                isDownloadActive.postValue(true)
            }
        } else {
            if (isUpload) {
                isUploadActive = false
            } else {
                isDownloadActive.postValue(false)
            }
        }
        toggleClock(toggleOn)
    }

    private fun toggleClock(toggleOn: Boolean) {
        when (toggleOn) {
            true -> {
                startTimer()
            }

            false -> {
                publishDataTransferMetrics(testActive = false, speedBitsPerSec = 0, packetCount = 0)
                cancelTimer()
                updateSpeed(0)
                bitsCounted = 0
                packetsCounted = 0
            }
        }
    }

    private fun startTimer() {
        if (timer == null) {
            timer = Timer()
            timerTask = PeriodicSpeedUpdate()
            timer?.scheduleAtFixedRate(timerTask, DISPLAY_REFRESH_PERIOD, DISPLAY_REFRESH_PERIOD)
        }
    }

    private fun cancelTimer() {
        bitsCounted = 0
        packetsCounted = 0
        timerTask?.cancel()
        timer?.cancel()
        timer?.purge()
        timerTask = null
        timer = null
    }

    private fun updateSpeed(number: Int) {
        _throughputSpeed.postValue(number)
    }

    private fun publishDataTransferMetrics(
        testActive: Boolean,
        speedBitsPerSec: Int,
        packetCount: Int,
    ) {
        val pdu = pduSize.value ?: 0
        val isUpload = isUploadActive
        val notifications = if (isUpload) uploadUsesNotifications else isDownloadingNotifications
        _dataTransferMetrics.postValue(
            DataTransferMetrics(
                speedBitsPerSec = speedBitsPerSec,
                packetCount = packetCount,
                pduSize = pdu,
                isUpload = isUpload,
                notifications = notifications,
                testActive = testActive,
            ),
        )
    }

    private fun updatePhyStatus(characteristic: BluetoothGattCharacteristic) {
        _phyStatus.postValue(Converter.getPhyStatus(characteristic.value[0]))
    }

    private fun updateConnectionInterval(characteristic: BluetoothGattCharacteristic) {
        _connectionInterval.postValue(Converter.getInterval(characteristic.value))
    }

    private fun updateSlaveLatency(characteristic: BluetoothGattCharacteristic) {
        _slaveLatency.postValue(Converter.getLatency(characteristic.value))
    }

    private fun updateSupervisionTimeout(characteristic: BluetoothGattCharacteristic) {
        _supervisionTimeout.postValue(Converter.getSupervisionTimeout(characteristic.value))
    }

    private fun updatePduSize(characteristic: BluetoothGattCharacteristic) {
        _pduSize.postValue(Converter.getPduValue(characteristic.value[0]))
    }

    private fun updateMtuSize(characteristic: BluetoothGattCharacteristic) {
        _mtuSize.postValue(Converter.getMtuValue(characteristic.value[0]))
    }

    private inner class PeriodicSpeedUpdate : TimerTask() {
        override fun run() {
            val speed = (bitsCounted * 1000 / DISPLAY_REFRESH_PERIOD).toInt()
            val packets = packetsCounted
            updateSpeed(speed)
            publishDataTransferMetrics(
                testActive = true,
                speedBitsPerSec = speed,
                packetCount = packets,
            )
            bitsCounted = 0
            packetsCounted = 0
        }
    }

    companion object {
        const val DISPLAY_REFRESH_PERIOD: Long = 200
    }
}
