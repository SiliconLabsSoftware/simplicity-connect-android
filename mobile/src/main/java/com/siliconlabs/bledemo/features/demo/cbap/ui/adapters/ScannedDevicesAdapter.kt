package com.siliconlabs.bledemo.features.demo.cbap.ui.adapters

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.os.Handler
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.siliconlabs.bledemo.features.demo.cbap.ble.common.BluetoothDeviceInfo
import com.siliconlabs.bledemo.features.demo.cbap.ble.common.Discovery
import com.siliconlabs.bledemo.features.demo.cbap.ble.utils.FilterDeviceParams
import java.util.Collections
import java.util.Locale
import java.util.Timer
import java.util.TimerTask

/**
 * Adapter for displaying scanned Bluetooth devices in a RecyclerView.
 * Handles device sorting, filtering, and periodic cleanup of outdated devices.
 */
open class ScannedDevicesAdapter(
    private val generator: DeviceInfoViewHolder.Generator,
) : RecyclerView.Adapter<DeviceInfoViewHolder>(),
    Discovery.DeviceContainer<BluetoothDeviceInfo> {
    // Handler for posting UI updates
    private val handler = Handler()

    // Timer for periodic device cleanup
    private var timer = Timer()

    // Flags for update state
    private var updatePending = false
    private var runUpdater = true
    private var comp = 5 // Current comparator index

    // Filtering parameters
    private var filterDeviceParams: FilterDeviceParams? = null

    // Device info tracking
    private val mostRecentInfoAge: MutableMap<BluetoothDeviceInfo, Long> = HashMap()
    private val mostRecentDevicesInfo: MutableList<BluetoothDeviceInfo> = ArrayList()
    private val devicesInfo: MutableList<BluetoothDeviceInfo> = ArrayList()
    private var currentDevicesInfo: List<BluetoothDeviceInfo>? = null

    // Comparators for sorting devices
    private val reverseItemsComparator =
        Comparator<BluetoothDeviceInfo> { lhs, rhs ->
            val lName = lhs?.scanInfo?.getDisplayName()!!
            val rName = rhs?.scanInfo?.getDisplayName()
            rName?.compareTo(lName)!!
        }
    private val rssiComparator =
        Comparator<BluetoothDeviceInfo> { lhs, rhs ->
            val lrssi = lhs?.scanInfo?.rssi
            val rrssi = rhs?.scanInfo?.rssi!!
            lrssi?.compareTo(rrssi)!!
        }
    private val reverseRssiComparator =
        Comparator<BluetoothDeviceInfo> { lhs, rhs ->
            val lrssi = lhs?.scanInfo?.rssi!!
            val rrssi = rhs?.scanInfo?.rssi
            rrssi?.compareTo(lrssi)!!
        }
    private val itemsComparator =
        Comparator<BluetoothDeviceInfo> { lhs, rhs ->
            val lName = lhs?.scanInfo?.getDisplayName()
            val rName = rhs?.scanInfo?.getDisplayName()!!
            lName?.compareTo(rName)!!
        }
    private val timeComparator =
        Comparator<BluetoothDeviceInfo> { lhs, rhs ->
            val lTimestampNanos = lhs?.scanInfo?.timestampNanos
            val rTimestampNanos = rhs?.scanInfo?.timestampNanos!!
            lTimestampNanos?.compareTo(rTimestampNanos)!!
        }

    // Runnable for delayed device list update
    private val delayedUpdater = Runnable { updateDevicesInfo() }

    // Sort devices using selected comparator
    private fun sort(
        comparator: Int,
        resetDeviceList: Boolean,
    ) {
        comp = comparator
        when (comparator) {
            0 -> sortDevices(itemsComparator, resetDeviceList)
            1 -> sortDevices(reverseItemsComparator, resetDeviceList)
            2 -> sortDevices(rssiComparator, resetDeviceList)
            3 -> sortDevices(reverseRssiComparator, resetDeviceList)
            4 -> sortDevices(timeComparator, resetDeviceList)
            else -> sortDevices(reverseRssiComparator, resetDeviceList)
        }
    }

    override fun getItemCount(): Int = devicesInfo.size

    override fun getItemId(position: Int): Long {
        val info: BluetoothDeviceInfo = devicesInfo[position]
        return info.device.address
            .hashCode()
            .toLong()
    }

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): DeviceInfoViewHolder = generator.generate(parent)

    override fun onBindViewHolder(
        holder: DeviceInfoViewHolder,
        position: Int,
    ) {
        // Only bind if Bluetooth is enabled
        if (BluetoothAdapter.getDefaultAdapter() != null && !BluetoothAdapter.getDefaultAdapter().isEnabled) {
            return
        }
        val info = devicesInfo[position]
        holder.setData(info, position, itemCount)
    }

    /**
     * Start periodic timer to remove outdated devices.
     */
    fun setTimer() {
        timer.cancel()
        timer = Timer()
        timer.schedule(
            object : TimerTask() {
                override fun run() {
                    removeOldDevices()
                }
            },
            0,
            PERIOD_UPDATE_REMOVE_OUTDATED_HTM,
        )
    }

    // Update device list with new scan results
    private fun updateWith(devicesInfo: List<BluetoothDeviceInfo>) {
        currentDevicesInfo = devicesInfo
        if (this.devicesInfo.isEmpty()) {
            if (filterDeviceParams == null || filterDeviceParams?.isEmptyFilter == true) {
                updateDevicesInfo()
            } else if (!updatePending) {
                updatePending = true
                handler.postDelayed(delayedUpdater, DISCOVERY_UPDATE_PERIOD / 2)
            }
        } else if (!updatePending && runUpdater) {
            updatePending = true
            handler.postDelayed(delayedUpdater, DISCOVERY_UPDATE_PERIOD / 2)
        }
    }

    // Remove devices that have not been seen recently
    private fun removeOldDevices() {
        val now = System.currentTimeMillis()
        val iter: MutableIterator<Map.Entry<BluetoothDeviceInfo, Long>> = mostRecentInfoAge.entries.iterator()
        while (iter.hasNext()) {
            val ageEntry = iter.next()
            val age = now - ageEntry.value
            if (age > MAX_AGE) {
                mostRecentDevicesInfo.remove(ageEntry.key)
                iter.remove()
            }
        }
        handler.post { updateDevicesInfo() }
    }

    /**
     * Update the device list and notify the adapter.
     */
    @SuppressLint("NotifyDataSetChanged")
    private fun updateDevicesInfo() {
        prepareDevicesInfo(currentDevicesInfo)
        currentDevicesInfo = emptyList()
        updatePending = false
        resetDeviceList()
        sort(comp, false)
        filterDeviceParams?.let { fdp -> filterDevices(fdp, false) }
        notifyDataSetChanged()
    }

    // Prepare device info for display and remove duplicates
    private fun prepareDevicesInfo(devicesInfo: List<BluetoothDeviceInfo>?) {
        val now = System.currentTimeMillis()
        if (devicesInfo != null && devicesInfo.isNotEmpty()) {
            for (devInfo in devicesInfo) {
                val clone = devInfo.clone()
                clone.isOfInterest = true
                clone.isNotOfInterest = false
                clone.serviceDiscoveryFailed = false
                val index = mostRecentDevicesInfo.indexOf(clone)
                if (index >= 0) {
                    val cachedInfo: BluetoothDeviceInfo = mostRecentDevicesInfo[index]
                    val timestampDiff = clone.scanInfo?.timestampNanos!! - cachedInfo.scanInfo?.timestampNanos!!
                    if (timestampDiff != 0L) {
                        cachedInfo.scanInfo?.getDisplayName()
                        mostRecentDevicesInfo[index] = clone
                        mostRecentInfoAge[devInfo] = now
                    }
                } else {
                    mostRecentDevicesInfo.add(devInfo)
                    mostRecentInfoAge[devInfo] = now
                }
            }
        }
        // Remove duplicates
        val duplicatedDeviceInfo: Set<BluetoothDeviceInfo> = HashSet(mostRecentDevicesInfo)
        mostRecentDevicesInfo.clear()
        mostRecentDevicesInfo.addAll(duplicatedDeviceInfo)
    }

    // Reset the device list to match the most recent devices
    private fun resetDeviceList() {
        if (devicesInfo.isEmpty()) {
            devicesInfo.addAll(mostRecentDevicesInfo)
        } else {
            for (device in mostRecentDevicesInfo) {
                val btInfo = mostRecentDevicesInfo[mostRecentDevicesInfo.indexOf(device)]
                if (devicesInfo.contains(btInfo)) {
                    val index = devicesInfo.indexOf(device)
                    devicesInfo.removeAt(index)
                    devicesInfo.add(index, btInfo)
                } else {
                    devicesInfo.add(devicesInfo.size, btInfo)
                }
            }
            val iter = devicesInfo.iterator()
            while (iter.hasNext()) {
                val btinfo = iter.next()
                if (!mostRecentDevicesInfo.contains(btinfo)) {
                    iter.remove()
                }
            }
        }
    }

    // Sort devices using the provided comparator
    private fun sortDevices(
        comparator: java.util.Comparator<BluetoothDeviceInfo>?,
        resetDeviceList: Boolean,
    ) {
        if (resetDeviceList) {
            resetDeviceList()
        }
        if (devicesInfo.isNotEmpty()) {
            Collections.sort(devicesInfo, comparator)
        }
    }

    // Filter devices based on filter parameters
    private fun filterDevices(
        filterDeviceParams: FilterDeviceParams,
        resetDeviceList: Boolean,
    ) {
        this.filterDeviceParams = filterDeviceParams
        if (resetDeviceList) {
            resetDeviceList()
        }
        if (this.filterDeviceParams?.isEmptyFilter == true) return
        val deviceIterator = devicesInfo.iterator()
        while (deviceIterator.hasNext()) {
            val device = deviceIterator.next()
            if (filterDeviceParams.isRssiFlag && device.rssi < filterDeviceParams.rssiValue) {
                deviceIterator.remove()
                continue
            }
            if (filterDeviceParams.advertising != null && filterDeviceParams.advertising != "") {
                if (device.scanInfo != null && device.scanInfo?.advertData != null && device.scanInfo?.advertData?.isNotEmpty() == true) {
                    var containText = false
                    if (device.rawData
                            ?.lowercase(
                                Locale.getDefault(),
                            )?.contains(filterDeviceParams.advertising!!.lowercase(Locale.getDefault())) ==
                        true
                    ) {
                        containText = true
                    }
                    if (device.address != null && device.address != "" &&
                        device.address
                            ?.lowercase(
                                Locale.getDefault(),
                            )?.contains(filterDeviceParams.advertising?.lowercase(Locale.getDefault())!!) ==
                        true
                    ) {
                        containText = true
                    }
                    if (!containText) {
                        deviceIterator.remove()
                        continue
                    }
                }
            }
            if (filterDeviceParams.isOnlyFavourite) {
                deviceIterator.remove()
                continue
            }
            if (filterDeviceParams.isOnlyConnectable && !device.isConnectable) {
                deviceIterator.remove()
                continue
            }
        }
    }

    // Clear all device lists and notify adapter
    fun clear() {
        mostRecentDevicesInfo.clear()
        mostRecentInfoAge.clear()
        if (devicesInfo.isNotEmpty()) {
            devicesInfo.clear()
            notifyDataSetChanged()
        }
    }

    // Discovery.DeviceContainer implementation
    override fun flushContainer() {
        clear()
    }

    override fun updateWithDevices(devices: List<BluetoothDeviceInfo>) {
        updateWith(devices)
    }

    // Get current list of devices
    fun getDevicesInfo(): List<BluetoothDeviceInfo> = devicesInfo

    companion object {
        private const val MAX_AGE: Long = 15000 // Max age for device info in ms
        private const val PERIOD_UPDATE_REMOVE_OUTDATED_HTM: Long = 6000 // Cleanup period in ms
        private const val DISCOVERY_UPDATE_PERIOD: Long = 4000 // Update period in ms
    }
}
