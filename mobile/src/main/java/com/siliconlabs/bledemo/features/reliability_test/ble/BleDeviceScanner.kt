package com.siliconlabs.bledemo.features.reliability_test.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanRecord
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.os.SystemClock
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.features.reliability_test.data.MeshAdvertisementKind
import com.siliconlabs.bledemo.features.reliability_test.data.ScannedDevice
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Continuous BLE scanner for the device-selection screen.
 *
 * Includes Bluetooth Mesh advertisements (Provisioning 0x1827, Proxy 0x1828, Mesh Beacon),
 * including nameless Mesh nodes that standard GATT name filtering would drop.
 *
 * Refresh clears the in-memory list without stop/start when the scan session is alive, to avoid
 * Android's LE scan start/stop throttle (~5 registrations / 30s).
 */
class BleDeviceScanner(
    context: Context,
) {
    interface Listener {
        fun onDevicesUpdated(devices: List<ScannedDevice>)

        fun onScanError(
            message: String,
            errorCode: Int? = null,
        )
    }

    private val appContext = context.applicationContext
    private val adapter: BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
    private val mainHandler = Handler(Looper.getMainLooper())
    private val found = ConcurrentHashMap<String, ScannedDevice>()
    private val displayOrder = mutableListOf<String>()
    private val lock = Any()

    @Volatile private var listener: Listener? = null

    /** True while we believe LE scan callbacks should arrive. */
    @Volatile private var scanning = false

    /** True after a successful [android.bluetooth.le.BluetoothLeScanner.startScan] until stopScan. */
    @Volatile private var callbackRegistered = false

    @Volatile private var lastSortAtMs = 0L

    @Volatile private var lastStartAtElapsedMs = 0L

    @Volatile private var lastResultAtElapsedMs = 0L

    private val callback =
        object : ScanCallback() {
            @SuppressLint("MissingPermission")
            override fun onScanResult(
                callbackType: Int,
                result: ScanResult,
            ) {
                lastResultAtElapsedMs = SystemClock.elapsedRealtime()
                val record = result.scanRecord
                val meshKind = detectMeshKind(record)
                val localName =
                    result.device.name
                        ?: record
                            ?.deviceName
                            ?.trim()
                            ?.takeIf { it.isNotEmpty() }

                // Named GATT devices, or Mesh (often nameless) — skip other nameless noise.
                if (localName.isNullOrEmpty() && meshKind == MeshAdvertisementKind.NONE) return

                val address = result.device.address
                val previous = found[address]
                val resolvedKind =
                    when {
                        meshKind != MeshAdvertisementKind.NONE -> meshKind
                        else -> previous?.meshKind ?: MeshAdvertisementKind.NONE
                    }
                val displayName =
                    when {
                        !localName.isNullOrEmpty() -> localName
                        !previous?.name.isNullOrBlank() -> previous!!.name
                        else -> meshDisplayName(resolvedKind)
                    }

                val device =
                    ScannedDevice(
                        name = displayName,
                        address = address,
                        rssi = result.rssi,
                        meshKind = resolvedKind,
                    )
                found[address] = device
                publish(forceSort = false)
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.forEach { onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, it) }
            }

            override fun onScanFailed(errorCode: Int) {
                // Scan is already running with this callback — treat as healthy, not a failure.
                if (errorCode == SCAN_FAILED_ALREADY_STARTED) {
                    synchronized(lock) {
                        callbackRegistered = true
                        scanning = true
                    }
                    return
                }
                synchronized(lock) {
                    scanning = false
                    callbackRegistered = false
                }
                val message = scanErrorMessage(errorCode)
                mainHandler.post { listener?.onScanError(message, errorCode) }
            }
        }

    private fun scanErrorMessage(errorCode: Int): String = messageForScanError(errorCode)

    private fun meshDisplayName(kind: MeshAdvertisementKind): String =
        when (kind) {
            MeshAdvertisementKind.PROVISIONING -> {
                appContext.getString(R.string.reliability_test_mesh_provisioning)
            }

            MeshAdvertisementKind.PROXY -> {
                appContext.getString(R.string.reliability_test_mesh_proxy)
            }

            MeshAdvertisementKind.BEACON -> {
                appContext.getString(R.string.reliability_test_mesh_beacon)
            }

            MeshAdvertisementKind.NONE -> {
                appContext.getString(R.string.not_advertising_shortcut)
            }
        }

    fun setListener(l: Listener?) {
        listener = l
    }

    fun isScanning(): Boolean = scanning || callbackRegistered

    fun lastStartElapsedRealtime(): Long = lastStartAtElapsedMs

    /**
     * True when a scan session is registered and either still within the post-start grace
     * window or has received an advertisement recently.
     */
    fun isScanLikelyAlive(staleAfterMs: Long = SCAN_STALE_MS): Boolean {
        if (!isScanning()) return false
        val now = SystemClock.elapsedRealtime()
        if (now - lastStartAtElapsedMs <= staleAfterMs) return true
        return lastResultAtElapsedMs > 0L && now - lastResultAtElapsedMs <= staleAfterMs
    }

    /**
     * Start a new LE scan. No-op if a session is already registered — use [clearResults]
     * to reset the list without burning an Android startScan quota slot.
     */
    @SuppressLint("MissingPermission")
    fun start() {
        synchronized(lock) {
            if (scanning || callbackRegistered) {
                // Recover desynced flags if OS still has our callback registered.
                scanning = true
                callbackRegistered = true
                return
            }
            val scanner = adapter?.bluetoothLeScanner
            if (adapter == null || !adapter.isEnabled || scanner == null) {
                mainHandler.post {
                    listener?.onScanError("Bluetooth is unavailable or disabled", errorCode = null)
                }
                return
            }
            found.clear()
            displayOrder.clear()
            lastSortAtMs = 0L
            lastResultAtElapsedMs = 0L
            publish(forceSort = true)
            val settings =
                ScanSettings
                    .Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                    .build()
            try {
                scanner.startScan(null, settings, callback)
                callbackRegistered = true
                scanning = true
                lastStartAtElapsedMs = SystemClock.elapsedRealtime()
            } catch (e: Exception) {
                callbackRegistered = false
                scanning = false
                mainHandler.post {
                    listener?.onScanError(e.message ?: "Failed to start scan", errorCode = null)
                }
            }
        }
    }

    /**
     * Clear the in-memory device list only. Does **not** start or stop LE scanning.
     * ViewModel owns start/stop so Android's startScan throttle can be respected.
     */
    fun clearResults() {
        clear()
    }

    /**
     * @deprecated Use [clearResults] while scanning, or ViewModel-owned [start]/[stop].
     * Kept as a clear-only helper so accidental calls cannot bypass throttle accounting.
     */
    fun refresh() {
        clearResults()
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        synchronized(lock) {
            try {
                if (callbackRegistered || scanning) {
                    adapter?.bluetoothLeScanner?.stopScan(callback)
                }
            } catch (_: Exception) {
            }
            callbackRegistered = false
            scanning = false
        }
    }

    fun clear() {
        found.clear()
        displayOrder.clear()
        lastSortAtMs = 0L
        publish(forceSort = true)
    }

    /**
     * New devices appear immediately (appended). RSSI updates in place.
     * Re-sort by dBm at most once every [SORT_INTERVAL_MS] so the list does not jump while selecting.
     */
    private fun publish(forceSort: Boolean) {
        val now = System.currentTimeMillis()
        val shouldSort = forceSort || now - lastSortAtMs >= SORT_INTERVAL_MS

        synchronized(displayOrder) {
            found.keys.forEach { address ->
                if (!displayOrder.contains(address)) displayOrder.add(address)
            }
            displayOrder.removeAll { it !in found.keys }

            if (shouldSort) {
                displayOrder.sortWith { a, b ->
                    val left = found[a]
                    val right = found[b]
                    val rssiCompare = (right?.rssi ?: Int.MIN_VALUE).compareTo(left?.rssi ?: Int.MIN_VALUE)
                    if (rssiCompare != 0) rssiCompare else (left?.name ?: "").compareTo(right?.name ?: "")
                }
                lastSortAtMs = now
            }
        }

        val list =
            synchronized(displayOrder) {
                displayOrder.mapNotNull { found[it] }
            }
        mainHandler.post { listener?.onDevicesUpdated(list) }
    }

    companion object {
        private const val SORT_INTERVAL_MS = 2_000L

        /** After this with no ads (and past start grace), treat the session as dead. */
        const val SCAN_STALE_MS = 20_000L

        private val MESH_PROVISIONING_UUID: UUID =
            UUID.fromString("00001827-0000-1000-8000-00805F9B34FB")
        private val MESH_PROXY_UUID: UUID =
            UUID.fromString("00001828-0000-1000-8000-00805F9B34FB")

        private const val AD_TYPE_UUIDS_16_PARTIAL = 0x02
        private const val AD_TYPE_UUIDS_16_COMPLETE = 0x03
        private const val AD_TYPE_SERVICE_DATA_16 = 0x16
        private const val AD_TYPE_MESH_BEACON = 0x2B
        private const val MESH_PROVISIONING_UUID_16 = 0x1827
        private const val MESH_PROXY_UUID_16 = 0x1828

        /** Android [ScanCallback] error codes (API 21+). */
        const val SCAN_FAILED_ALREADY_STARTED = 1
        const val SCAN_FAILED_APPLICATION_REGISTRATION_FAILED = 2
        const val SCAN_FAILED_INTERNAL_ERROR = 3
        const val SCAN_FAILED_FEATURE_UNSUPPORTED = 4
        const val SCAN_FAILED_OUT_OF_HARDWARE_RESOURCES = 5
        const val SCAN_FAILED_SCANNING_TOO_FREQUENTLY = 6

        fun messageForScanError(errorCode: Int): String =
            when (errorCode) {
                SCAN_FAILED_ALREADY_STARTED -> {
                    "Scan already in progress"
                }

                SCAN_FAILED_APPLICATION_REGISTRATION_FAILED,
                SCAN_FAILED_SCANNING_TOO_FREQUENTLY,
                -> {
                    "Scan temporarily limited by Android. Wait a few seconds, then try again."
                }

                SCAN_FAILED_INTERNAL_ERROR -> {
                    "Scan failed due to an internal Bluetooth error"
                }

                SCAN_FAILED_FEATURE_UNSUPPORTED -> {
                    "BLE scanning is not supported on this device"
                }

                SCAN_FAILED_OUT_OF_HARDWARE_RESOURCES -> {
                    "Scan failed: out of hardware resources"
                }

                else -> {
                    "Scan failed (code $errorCode)"
                }
            }

        fun detectMeshKind(record: ScanRecord?): MeshAdvertisementKind {
            if (record == null) return MeshAdvertisementKind.NONE

            if (hasUuid(record, MESH_PROXY_UUID) || hasServiceDataUuid(record, MESH_PROXY_UUID)) {
                return MeshAdvertisementKind.PROXY
            }
            if (hasUuid(record, MESH_PROVISIONING_UUID) ||
                hasServiceDataUuid(record, MESH_PROVISIONING_UUID)
            ) {
                return MeshAdvertisementKind.PROVISIONING
            }

            val bytes = record.bytes ?: return MeshAdvertisementKind.NONE
            return parseMeshKindFromRaw(bytes)
        }

        private fun hasUuid(
            record: ScanRecord,
            expected: UUID,
        ): Boolean =
            record.serviceUuids.orEmpty().any { parcel ->
                parcel.uuid == expected || uuid16Matches(parcel, expected)
            }

        private fun hasServiceDataUuid(
            record: ScanRecord,
            expected: UUID,
        ): Boolean =
            record.serviceData?.keys.orEmpty().any { parcel ->
                parcel.uuid == expected || uuid16Matches(parcel, expected)
            }

        private fun uuid16Matches(
            parcel: ParcelUuid,
            expected: UUID,
        ): Boolean {
            val s = parcel.uuid.toString().lowercase(Locale.US)
            val e = expected.toString().lowercase(Locale.US)
            return s == e || s.contains(e.substring(4, 8))
        }

        private fun parseMeshKindFromRaw(bytes: ByteArray): MeshAdvertisementKind {
            var index = 0
            var sawProvisioning = false
            var sawProxy = false
            var sawBeacon = false
            while (index < bytes.size) {
                val length = bytes[index].toInt() and 0xFF
                if (length == 0) break
                val fieldEnd = index + length + 1
                if (fieldEnd > bytes.size) break
                val type = bytes[index + 1].toInt() and 0xFF
                when (type) {
                    AD_TYPE_UUIDS_16_PARTIAL, AD_TYPE_UUIDS_16_COMPLETE -> {
                        var pos = index + 2
                        while (pos + 1 < fieldEnd) {
                            val uuid16 =
                                (bytes[pos].toInt() and 0xFF) or
                                    ((bytes[pos + 1].toInt() and 0xFF) shl 8)
                            when (uuid16) {
                                MESH_PROXY_UUID_16 -> sawProxy = true
                                MESH_PROVISIONING_UUID_16 -> sawProvisioning = true
                            }
                            pos += 2
                        }
                    }

                    AD_TYPE_SERVICE_DATA_16 -> {
                        if (length >= 3) {
                            val uuid16 =
                                (bytes[index + 2].toInt() and 0xFF) or
                                    ((bytes[index + 3].toInt() and 0xFF) shl 8)
                            when (uuid16) {
                                MESH_PROXY_UUID_16 -> sawProxy = true
                                MESH_PROVISIONING_UUID_16 -> sawProvisioning = true
                            }
                        }
                    }

                    AD_TYPE_MESH_BEACON -> {
                        sawBeacon = true
                    }
                }
                index = fieldEnd
            }
            return when {
                sawProxy -> MeshAdvertisementKind.PROXY
                sawProvisioning -> MeshAdvertisementKind.PROVISIONING
                sawBeacon -> MeshAdvertisementKind.BEACON
                else -> MeshAdvertisementKind.NONE
            }
        }
    }
}
