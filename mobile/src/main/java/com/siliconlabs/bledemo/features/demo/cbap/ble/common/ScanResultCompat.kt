package com.siliconlabs.bledemo.features.demo.cbap.ble.common

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.le.ScanResult
import com.siliconlabs.bledemo.features.demo.cbap.ble.common.parsing.ScanRecordParser
import java.util.ArrayList

class ScanResultCompat {
    var device: BluetoothDevice? = null
    var rssi = 0
    var scanRecord: ScanRecordCompat? = null
    var timestampNanos: Long = 0
    lateinit var advertData: ArrayList<String?>

    var isConnectable = false
    var isLegacy = true

    // Data for no legacy devices -- Bluetooth 5 advertising extension --
    var dataStatus = 0
    var primaryPhy = 0
    var secondaryPhy = 0
    var advertisingSetID = 0
    var txPower = 0
    var periodicAdvertisingInterval = 0

    @SuppressLint("MissingPermission")
    fun getDisplayName(): String {
        // Prefer advertised local name — available from scan without CONNECT.
        scanRecord?.deviceName?.takeIf { it.isNotBlank() }?.let { return it }
        val bondedName =
            try {
                device?.name?.takeIf { it.isNotBlank() }
            } catch (_: SecurityException) {
                null
            }
        return bondedName ?: "NA"
    }

    fun getDisplayAddress(): String {
        val address =
            try {
                device?.address
            } catch (_: SecurityException) {
                null
            }
        return address?.takeIf { it.isNotBlank() } ?: "NA"
    }

    fun toString(o: Any?): String = o?.toString() ?: "null"

    override fun toString(): String =
        (
            "ScanResult{" + "device=" + device + ", scanRecord=" +
                toString(scanRecord) + ", rssi=" + rssi + ", timestampNanos=" +
                timestampNanos + '}'
        )

    companion object {
        fun from(lollipopScanResult: Any?): ScanResultCompat? {
            if (lollipopScanResult == null) {
                return null
            }

            val sr = lollipopScanResult as ScanResult

            return ScanResultCompat().apply {
                device = sr.device
                rssi = sr.rssi
                scanRecord = ScanRecordCompat.from(sr.scanRecord)
                advertData = ScanRecordParser.getAdvertisements(sr.scanRecord?.bytes)
                timestampNanos = sr.timestampNanos

                isConnectable = sr.isConnectable
                isLegacy = sr.isLegacy
                dataStatus = sr.dataStatus
                primaryPhy = sr.primaryPhy
                secondaryPhy = sr.secondaryPhy
                advertisingSetID = sr.advertisingSid
                txPower = sr.txPower
                periodicAdvertisingInterval = sr.periodicAdvertisingInterval
            }
        }
    }
}
