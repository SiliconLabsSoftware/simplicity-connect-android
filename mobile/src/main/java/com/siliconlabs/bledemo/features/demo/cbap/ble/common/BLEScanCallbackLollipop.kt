package com.siliconlabs.bledemo.features.demo.cbap.ble.common

import android.annotation.SuppressLint
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.os.Handler
import android.os.Looper
import com.siliconlabs.bledemo.features.demo.cbap.ble.common.CBAPGattService
import com.siliconlabs.bledemo.features.demo.cbap.ble.common.ScanRecordCompat
import com.siliconlabs.bledemo.features.demo.cbap.ble.common.ScanResultCompat.Companion.from
import timber.log.Timber

class BLEScanCallbackLollipop(
    private val service: BluetoothService,
) : ScanCallback() {
    private val handler: Handler = Handler(Looper.getMainLooper())

    @SuppressLint("MissingPermission")
    override fun onScanResult(
        callbackType: Int,
        result: ScanResult,
    ) {
        // Verbose logging of advertisement for analysis
        val sr = result.scanRecord
        val compat = ScanRecordCompat.from(sr)
        if (compat != null) {
            val name = compat.deviceName ?: "(no-name)"
            val uuids = compat.serviceUuids?.joinToString { it.uuid.toString() } ?: "[]"
            val flags = compat.advertiseFlags
            val tx = compat.txPowerLevel
            val hasCbap = compat.serviceUuids?.any { it.uuid == CBAPGattService.Cbap.number } == true
            Timber.i("[Scan] devName=$name flags=$flags tx=$tx uuids=$uuids hasCbap=$hasCbap")
            // Raw hex dump of every advertisement removed: it ran on the main thread for each
            // scan result and contributed to UI starvation during scanning.
        } else {
            Timber.i("[Scan] No ScanRecord available")
        }
        if (service.addDiscoveredDevice(from(result)!!)) {
            service.bluetoothAdapter?.bluetoothLeScanner?.stopScan(this)
        }
    }

    @SuppressLint("MissingPermission")
    override fun onBatchScanResults(results: List<ScanResult>) {
        for (result in results) {
            val sr = result.scanRecord
            val compat = ScanRecordCompat.from(sr)
            if (compat != null) {
                val name = compat.deviceName ?: "(no-name)"
                val uuids = compat.serviceUuids?.joinToString { it.uuid.toString() } ?: "[]"
                val flags = compat.advertiseFlags
                val tx = compat.txPowerLevel
                val hasCbap = compat.serviceUuids?.any { it.uuid == CBAPGattService.Cbap.number } == true
                Timber.i("[ScanBatch] devName=$name flags=$flags tx=$tx uuids=$uuids hasCbap=$hasCbap")
            }
            if (service.addDiscoveredDevice(from(result)!!)) {
                service.bluetoothAdapter?.bluetoothLeScanner?.stopScan(this)
                break
            }
        }
    }

    override fun onScanFailed(errorCode: Int) {
        Timber.e("[Scan] Failed: code=$errorCode")
        if (errorCode != SCAN_FAILED_ALREADY_STARTED) {
            handler.post { service.onDiscoveryCanceled() }
        }
    }
}
