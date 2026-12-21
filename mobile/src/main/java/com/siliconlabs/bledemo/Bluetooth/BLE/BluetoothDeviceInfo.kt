package com.siliconlabs.bledemo.bluetooth.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.util.Log
import androidx.core.util.isEmpty
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.bluetooth.beacon_utils.BleFormat
import com.siliconlabs.bledemo.bluetooth.beacon_utils.BleFormat.Companion.getFormat
import com.siliconlabs.bledemo.bluetooth.beacon_utils.findmy.FindMyInfo
import com.siliconlabs.bledemo.bluetooth.beacon_utils.findmy.FindMySubtype
import kotlin.math.min

class BluetoothDeviceInfo(
    var device: BluetoothDevice,
    var isFavorite: Boolean = false,
) : Cloneable {
    var connectionState = ConnectionState.DISCONNECTED
    var isConnectable = false

    var bleFormat: BleFormat? = null
    var scanInfo: ScanResultCompat? = null
    var rawData: String? = null

    var intervalNanos = 0L
    var count = 0
    var timestampLast: Long = 0

    /** Sticky Complete/Short Local Name so nameless OF frames do not erase a real name. */
    private var cachedAdvertisedName: String? = null

    public override fun clone(): BluetoothDeviceInfo {
        val retVal: BluetoothDeviceInfo
        try {
            retVal = super.clone() as BluetoothDeviceInfo
            retVal.device = device
            retVal.scanInfo = scanInfo
            retVal.bleFormat = bleFormat
            retVal.connectionState = connectionState
            retVal.isConnectable = isConnectable
            retVal.isFavorite = isFavorite
            retVal.rawData = rawData
            retVal.cachedAdvertisedName = cachedAdvertisedName
            return retVal
        } catch (e: CloneNotSupportedException) {
            Log.e("clone", "Could not clone$e")
        }
        return BluetoothDeviceInfo(device)
    }

    override fun equals(other: Any?): Boolean {
        if (other !is BluetoothDeviceInfo) {
            return false
        }
        return device == other.device
    }

    override fun hashCode(): Int = device.hashCode()

    override fun toString(): String = scanInfo.toString()

    fun getBleFormat(shouldCheckAgain: Boolean): BleFormat {
        if (bleFormat == null || shouldCheckAgain) {
            bleFormat = getFormat(this)
        }
        return bleFormat!!
    }

    fun setIntervalIfLower(intervalNanos: Long) {
        if (intervalNanos <= 0L) return
        if (this.intervalNanos == 0L) {
            this.intervalNanos = intervalNanos
        } else if (intervalNanos < this.intervalNanos * 0.7 && count < 10) {
            this.intervalNanos = intervalNanos
        } else if (intervalNanos < this.intervalNanos + 3000000) {
            val limitedCount = min(count, 10)
            this.intervalNanos =
                (this.intervalNanos * (limitedCount - 1) + intervalNanos) / limitedCount
        } else if (intervalNanos < this.intervalNanos * 1.4) {
            this.intervalNanos = (this.intervalNanos * 29 + intervalNanos) / 30
        }
    }

    fun rememberAdvertisedNameFrom(result: ScanResultCompat?) {
        val fromLocal =
            result
                ?.scanRecord
                ?.deviceName
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        if (fromLocal != null) {
            cachedAdvertisedName = fromLocal
        }
    }

    /**
     * Best available display name for list rows.
     * Priority:
     * 1. Sticky / current Complete/Short Local Name / BluetoothDevice.name
     * 2. Find My AirTag (no local name) → "AirTag"
     * 3. Find My device (no local name) → "N/A"
     * 4. "N/A"
     */
    @SuppressLint("MissingPermission")
    fun getDisplayName(context: Context): String {
        advertisedOrCachedName()?.let { return it }
        return when (findMySubtype()) {
            FindMySubtype.AIR_TAG -> context.getString(R.string.find_my_subtype_air_tag)
            else -> context.getString(R.string.not_advertising_shortcut)
        }
    }

    val name: String
        @SuppressLint("MissingPermission")
        get() =
            advertisedOrCachedName()
                ?: when (findMySubtype()) {
                    FindMySubtype.AIR_TAG -> "AirTag"
                    else -> null
                }
                ?: "N/A"

    @SuppressLint("MissingPermission")
    private fun advertisedOrCachedName(): String? =
        cachedAdvertisedName?.takeIf { it.isNotBlank() }
            ?: scanInfo
                ?.scanRecord
                ?.deviceName
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            ?: device.name?.trim()?.takeIf { it.isNotEmpty() }

    private fun findMySubtype(): FindMySubtype? {
        if ((bleFormat ?: getBleFormat(shouldCheckAgain = false)) != BleFormat.FIND_MY) return null
        return FindMyInfo.from(this)?.subtype
    }

    val advertData: ArrayList<String?>
        get() = scanInfo?.advertData ?: arrayListOf()

    var rssi: Int
        get() = scanInfo?.rssi ?: 0
        set(rssi) {
            scanInfo?.rssi = rssi
        }

    val address: String
        get() = device.address

    val manufacturer: DeviceManufacturer
        get() =
            scanInfo?.scanRecord?.manufacturerSpecificData?.let {
                println("---------------MAnufacture:$it")
                if (it.isEmpty()) {
                    DeviceManufacturer.UNKNOWN
                } else {
                    when (it.keyAt(0)) {
                        MANUFACTURER_VALUE_WINDOWS -> DeviceManufacturer.WINDOWS
                        else -> DeviceManufacturer.UNKNOWN
                    }
                }
            } ?: DeviceManufacturer.UNKNOWN

    enum class DeviceManufacturer {
        WINDOWS,
        ANDROID,
        UNKNOWN,
    }

    enum class ConnectionState {
        CONNECTED,
        CONNECTING,
        DISCONNECTED,
    }

    companion object {
        private const val MANUFACTURER_VALUE_WINDOWS = 6
    }
}
