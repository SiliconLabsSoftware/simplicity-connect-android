package com.siliconlabs.bledemo.features.demo.cbap.ble.common

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.os.Handler
import android.os.Looper
import timber.log.Timber

class Discovery(
    private val container: DeviceContainer<BluetoothDeviceInfo>,
    private val host: BluetoothDiscoveryHost,
) : BluetoothService.Listener {
    interface BluetoothDiscoveryHost {
        fun isReady(): Boolean

        fun reDiscover()

        fun onAdapterDisabled()

        fun onAdapterEnabled()
    }

    interface DeviceContainer<T : BluetoothDeviceInfo> {
        fun flushContainer()

        fun updateWithDevices(devices: List<T>)
    }

    private val SERVICES: MutableList<CBAPGattService> = ArrayList()
    private val NAMES: MutableList<String> = ArrayList()
    private val MANUFACTURER_DATA: MutableList<ManufacturerDataFilter> = ArrayList()

    private var bluetoothBinding: BluetoothService.Binding? = null
    private var bluetoothService: BluetoothService? = null

    private var executeDiscovery = false
    private var isBluetoothEnabled = false
    private var isScanning = false
    private var isDeviceStarted = false
    private var isDeviceReady: Boolean? = null

    private val uiHandler = Handler(Looper.getMainLooper())
    private var pendingScanResults: List<BluetoothDeviceInfo>? = null
    private var scanResultsFlushScheduled = false

    private companion object {
        const val SCAN_RESULT_FLUSH_INTERVAL_MS = 300L
    }

    fun connect(context: Context) {
        bluetoothBinding =
            object : BluetoothService.Binding(context) {
                override fun onBound(service: BluetoothService?) {
                    bluetoothService?.removeListener(this@Discovery)
                    bluetoothService = service
                    bluetoothService?.let {
                        if (executeDiscovery) {
                            executeDiscovery = false
                            discoverDevices(true)
                        }
                    }
                }
            }
        bluetoothBinding?.bind()
    }

    fun disconnect() {
        stopDiscovery(true)
        bluetoothBinding?.unbind()
        bluetoothBinding = null
        bluetoothService = null
    }

    fun clearFilters() {
        Timber.i("clearFilters")
        SERVICES.clear()
        NAMES.clear()
        MANUFACTURER_DATA.clear()
    }

    fun addFilter(vararg services: CBAPGattService) {
        SERVICES.addAll(arrayOf(*services))
    }

    fun addFilter(vararg names: String) {
        NAMES.addAll(arrayOf(*names))
    }

    fun addFilter(vararg data: ManufacturerDataFilter) {
        MANUFACTURER_DATA.addAll(data)
    }

    fun startDiscovery(clearCachedDiscoveries: Boolean) {
        Timber.i("startDiscovery")
        if (clearCachedDiscoveries) {
            container.flushContainer()
        }
        if (bluetoothService != null) {
            executeDiscovery = false
            discoverDevices(false) // Don't clear devices container every time
        } else {
            Timber.e("startDiscovery | bluetoothService: ${null}")
            executeDiscovery = true
        }
    }

    fun clearDevicesCache() {
        bluetoothService?.clearCache()
    }

    fun stopDiscovery(clearCachedDiscoveries: Boolean) {
        // Drop any scan results still waiting to be delivered to the UI.
        uiHandler.removeCallbacks(flushScanResults)
        scanResultsFlushScheduled = false
        pendingScanResults = null
        // Cancelled before the service was bound: never start a deferred scan afterwards.
        executeDiscovery = false
        if (bluetoothService != null) {
            isScanning = false
            bluetoothService?.removeListener(this)
            bluetoothService?.stopDiscoveringDevices(true)
        }
        if (clearCachedDiscoveries) {
            container.flushContainer()
        }
    }

    private fun discoverDevices(clearCache: Boolean) {
        bluetoothService?.addListener(this@Discovery)
        isDeviceStarted = bluetoothService?.discoverDevicesOfInterest(clearCache)!!
    }

    override fun getScanFilters(): List<ScanFilterCompat> {
        // Always scan unfiltered. Service UUID / name matching is done in
        // matchesSoftwareFilter so CBAP+ (substring names, UUID in scan response
        // or raw AD) is not dropped by OEM hardware filters.
        return emptyList()
    }

    private fun matchesSoftwareFilter(info: BluetoothDeviceInfo): Boolean {
        if (SERVICES.isEmpty() && NAMES.isEmpty() && MANUFACTURER_DATA.isEmpty()) {
            return true
        }
        val record = info.scanInfo?.scanRecord
        val deviceName = record?.deviceName ?: info.scanInfo?.getDisplayName()
        if (NAMES.any { name ->
                !name.isNullOrBlank() && deviceName?.contains(name, ignoreCase = true) == true
            }
        ) {
            return true
        }
        val advertisedUuids = record?.serviceUuids
        if (SERVICES.any { service ->
                advertisedUuids?.any { it.uuid == service.number } == true
            }
        ) {
            return true
        }
        val raw = record?.bytes
        if (raw != null && SERVICES.any { containsUuidLittleEndian(raw, it.number) }) {
            return true
        }
        return false
    }

    private fun containsUuidLittleEndian(
        haystack: ByteArray,
        uuid: java.util.UUID,
    ): Boolean {
        val needle = ByteArray(16)
        var lsb = uuid.leastSignificantBits
        var msb = uuid.mostSignificantBits
        for (i in 0..7) {
            needle[i] = (lsb and 0xff).toByte()
            lsb = lsb ushr 8
        }
        for (i in 8..15) {
            needle[i] = (msb and 0xff).toByte()
            msb = msb ushr 8
        }
        if (haystack.size < 16) return false
        outer@ for (i in 0..haystack.size - 16) {
            for (j in 0..15) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return true
        }
        return false
    }

    override fun askForEnablingBluetoothAdapter(): Boolean = true

    override fun onStateChanged(bluetoothAdapterState: Int) {
        if (bluetoothAdapterState == BluetoothAdapter.STATE_OFF) {
            isDeviceStarted = false
            isScanning = false
            isDeviceReady = null

            if (isBluetoothEnabled) {
                isBluetoothEnabled = false
                host.onAdapterDisabled()
                // Adapter was off, but became turned on:
                // Allow restarting the adapter (askForEnablingBluetoothAdapter will be called at some point)
            }
        } else if (bluetoothAdapterState == BluetoothAdapter.STATE_ON) {
            if (!isBluetoothEnabled) {
                isBluetoothEnabled = true
                // The adapter was off and now turned on again. Re-start discovery to recover.
                host.onAdapterEnabled()
            }
        }
    }

    override fun onScanStarted() {
        isScanning = true
    }

    @SuppressLint("MissingPermission")
    override fun onScanResultUpdated(
        devices: List<BluetoothDeviceInfo>?,
        changedDeviceInfo: BluetoothDeviceInfo?,
    ) {
        val source = devices ?: return
        // LOW_LATENCY scanning reports hundreds of results per second. Filtering every
        // snapshot on the main thread starves touch handling (e.g. the Cancel button),
        // so coalesce updates and only process the most recent snapshot periodically.
        pendingScanResults = source
        if (!scanResultsFlushScheduled) {
            scanResultsFlushScheduled = true
            uiHandler.postDelayed(flushScanResults, SCAN_RESULT_FLUSH_INTERVAL_MS)
        }
    }

    private val flushScanResults =
        Runnable {
            scanResultsFlushScheduled = false
            val source = pendingScanResults ?: return@Runnable
            pendingScanResults = null
            val filtered = source.filter { matchesSoftwareFilter(it) }
            container.updateWithDevices(filtered)
        }

    override fun onScanEnded() {
        isScanning = false
        if (host.isReady()) {
            host.reDiscover()
        }
    }

    override fun onDeviceReady(
        device: BluetoothDevice?,
        isInteresting: Boolean,
    ) {
        val deviceIsConnected = (device != null) && isInteresting
        if (isDeviceReady != null && isDeviceReady == deviceIsConnected) {
            return
        }
        isDeviceReady = deviceIsConnected
    }

    override fun onCharacteristicChanged(
        characteristic: CBAPGattCharacteristic?,
        value: Any?,
    ) {
    }
}
