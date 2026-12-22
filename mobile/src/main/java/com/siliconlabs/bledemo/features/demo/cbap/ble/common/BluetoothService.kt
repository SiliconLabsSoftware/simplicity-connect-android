package com.siliconlabs.bledemo.features.demo.cbap.ble.common

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.preference.PreferenceManager
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.siliconlabs.bledemo.features.demo.cbap.ble.common.parsing.ScanRecordParser
import com.siliconlabs.bledemo.features.demo.cbap.ble.utils.LocalService
import timber.log.Timber
import java.lang.reflect.Method
import java.util.Timer
import java.util.TimerTask
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@SuppressLint("MissingPermission")
class BluetoothService : LocalService<BluetoothService>() {
    companion object {
        private const val CONNECTION_TIMEOUT = 60000
        private const val SCAN_DEVICE_TIMEOUT = 5000
        private const val SCAN_SNAPSHOT_INTERVAL = 250
        private const val RSSI_UPDATE_FREQUENCY = 120000
        private const val PREF_KEY_SAVED_DEVICES = "_pref_key_saved_devs_"
    }

    abstract class Binding(
        context: Context,
    ) : LocalService.Binding<BluetoothService>(context) {
        override fun getServiceClass(): Class<BluetoothService> = BluetoothService::class.java
    }

    class Receiver : BroadcastReceiver() {
        override fun onReceive(
            context: Context,
            intent: Intent,
        ) {
            Timber.i(
                "BluetoothService Receiver - onReceive " +
                    "- intent.action: ${intent.action}",
            )

            if (BluetoothAdapter.ACTION_STATE_CHANGED == intent.action) {
                val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, 0)
                synchronized(currentState) {
                    currentState.set(state)
                    for (service in registeredServices) {
                        service.notifyBluetoothStateChange(state)
                    }
                }
            } else if (BluetoothAdapter.ACTION_DISCOVERY_FINISHED == intent.action) {
                var restart = false
                for (service in registeredServices) {
                    if (service.notifyDiscoverFinished()) {
                        restart = true
                    }
                }
                if (restart) {
                    registeredServices[0].bluetoothAdapter?.startDiscovery()
                }
            }
        }

        companion object {
            val currentState = AtomicInteger(0)
            val registeredServices: MutableList<BluetoothService> = ArrayList()
        }
    }

    interface Listener {
        /**
         * If this returns a non-empty list, scanned devices will be matched by the
         * return filters. A device will be scanned and recognized if it advertisement matches
         * one or more filters returned by this method.
         *
         *
         * An empty list (or null) will match every bluetooth device, i.e. no filtering.
         *
         * @return The filters by which the BLE scanning will be filtered.
         */
        fun getScanFilters(): List<ScanFilterCompat>?

        /**
         * This method should get the user's permission (at least the first time around) to
         * enable the bluetooth automatically when necessary.
         *
         * @return True only if the user allows the code to automatically enable the bluetooth adapter.
         */
        fun askForEnablingBluetoothAdapter(): Boolean

        /**
         * Called when the Bluetooth-adapter state changes.
         *
         * @param bluetoothAdapterState State of the adapter.
         */
        fun onStateChanged(bluetoothAdapterState: Int)

        /**
         * Called when a discovery of bluetooth devices has started.
         */
        fun onScanStarted()

        /**
         * Called when a new bluetooth device has ben discovered or when an already discovered bluetooth
         * device's information has been updated.
         *
         * @param devices           List of all bluetooth devices currently discovered by the scan since [.onScanStarted].
         * @param changedDeviceInfo Indicates which device in 'devices' is new or updated (can be ignored).
         */
        fun onScanResultUpdated(
            devices: List<BluetoothDeviceInfo>?,
            changedDeviceInfo: BluetoothDeviceInfo?,
        )

        /**
         * Called when the current discovery process has ended.
         * Note that this method may be called more than once after a call to [.onScanStarted].
         */
        fun onScanEnded()

        /**
         * Called when a interesting device is ready to be used for communication (it is connected and ready).
         * It is possible that after this method is called with a non-null device parameter, it can be called
         * with a null device parameter value later when the device gets disconnected or some other
         * error occurs.
         *
         * @param device Device that is the currently selected device or null if something went wrong.
         */
        fun onDeviceReady(
            device: BluetoothDevice?,
            isInteresting: Boolean,
        )

        /**
         * Called when a device is connected and one of its characteristics has changed.
         *
         * @param characteristic The characteristic.
         * @param value          The new value of the characteristic.
         */
        fun onCharacteristicChanged(
            characteristic: CBAPGattCharacteristic?,
            value: Any?,
        )
    }

    private val mReceiver: BroadcastReceiver = BScanCallback(this)
    private val interestingDevices: MutableMap<String, BluetoothDeviceInfo?> = LinkedHashMap()
    private val discoveredDevices: MutableMap<String, BluetoothDeviceInfo> = LinkedHashMap()
    private val knownDevice = AtomicReference<BluetoothDevice?>()
    private val currentState = Receiver.currentState
    private val listeners = Listeners()

    private lateinit var savedInterestingDevices: SharedPreferences
    private lateinit var bluetoothManager: BluetoothManager
    private lateinit var handler: Handler

    private var prevBluetoothState = 0
    private var discoveryStarted = false
    private var isDestroyed = false
    private var usable = true

    private var bluetoothGattServer: BluetoothGattServer? = null

    private var bluetoothLEGatt: BluetoothLEGatt? = null
    private var bleScannerCallback: Any? = null
    private val scanSnapshotPending =
        java.util.concurrent.atomic
            .AtomicBoolean(false)

    @Volatile
    private var lastChangedAddress: String? = null
    var bluetoothAdapter: BluetoothAdapter? = null
    var connectedGatt: BluetoothGatt? = null
        private set

    private val scanTimeout =
        Runnable {
            stopScanning()
        }

    private val rssiUpdate =
        object : Runnable {
            override fun run() {
                connectedGatt?.let { gatt ->
                    gatt.readRemoteRssi()
                    handler.postDelayed(this, RSSI_UPDATE_FREQUENCY.toLong())
                }
            }
        }

    private val connectionTimeout =
        Runnable {
            connectedGatt?.let { gatt ->
                Timber.d("timeout called")
                gatt.disconnect()
                gatt.close()
                extraGattCallback?.onTimeout()
            }
        }

    /**
     * Preference whose [.PREF_KEY_SAVED_DEVICES] key will have a set addresses of known devices.
     * Note that this list only grows... since we don't expect a phone/device to come into contact with many
     * interesting devices, this is fine. In the future we may want to back this by a LRU list or something similar to purge
     * device-addresses that have been used a long time ago.
     */

    override fun onCreate() {
        super.onCreate()
        Timber.d("BluetoothService onCreate")
        bluetoothManager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
        bluetoothAdapter = bluetoothManager.adapter

        if (bluetoothAdapter == null) {
            stopSelf()
            return
        }

        if (usable) {
            usable = packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)
        }

        savedInterestingDevices = PreferenceManager.getDefaultSharedPreferences(this)
        handler = Handler(Looper.getMainLooper())

        knownDevice.set(null)
        discoveredDevices.clear()
        interestingDevices.clear()

        synchronized(currentState) { currentState.set(bluetoothAdapter?.state!!) }

        registerExportAwareReceiver(mReceiver, IntentFilter(BluetoothDevice.ACTION_FOUND))
        Receiver.registeredServices.add(this)
        registerExportAwareReceiver(
            bluetoothReceiver,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
        )
    }

    private fun registerExportAwareReceiver(
        receiver: BroadcastReceiver,
        filter: IntentFilter,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(receiver, filter, RECEIVER_EXPORTED)
        } else {
            registerReceiver(receiver, filter)
        }
    }

    private val bluetoothReceiver: BroadcastReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) {
                Timber.d("BluetoothService bluetoothReceiver onReceive - intent.action: ${intent.action}")
                if (intent.action == BluetoothAdapter.ACTION_STATE_CHANGED) {
                    when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                        BluetoothAdapter.STATE_OFF -> clearAllGatts()
                    }
                }
            }
        }

    override fun onDestroy() {
        Timber.d("BluetoothService onDestroy")
        isDestroyed = true
        handler.removeCallbacks(scanTimeout)
        stopScanning()
        stopDiscovery()
        clearAllGatts()
        unregisterReceiver(mReceiver)
        unregisterReceiver(bluetoothReceiver)
        Receiver.registeredServices.remove(this)
        bluetoothLEGatt?.cancel()
        bluetoothGattServer?.close()

        super.onDestroy()
    }

    fun addListener(listener: Listener) {
        synchronized(currentState) {
            if (!listeners.contains(listener)) {
                notifyInitialStateForListener(listener)
                listeners.add(listener)
            }
        }
    }

    private fun notifyInitialStateForListener(listener: Listener) {
        handler.post {
            val state = Receiver.currentState.get()
            if (state == BluetoothAdapter.STATE_ON) {
                listener.onStateChanged(state)
                if (discoveryStarted) {
                    listener.onScanStarted()
                }
            } else {
                listener.onStateChanged(state)
            }
        }
    }

    fun removeListener(listener: Listener?) {
        synchronized(currentState) {
            listeners.remove(listener)
        }
    }

    /**
     * Reads the value of a characteristic of the currently connected device.
     *
     * @param characteristic Characteristic whose value will be read.
     */
    fun read(characteristic: CBAPGattCharacteristic) {
        if (bluetoothLEGatt == null) {
            listeners.onCharacteristicChanged(characteristic, null)
            return
        }
        bluetoothLEGatt?.read(characteristic.number)
    }

    /**
     * This method discovers which devices of interest are available.
     *
     *
     * If this method returns true (discovery started), the caller should wait for the onScanXXX methods of
     * [BluetoothService.Listener].
     *
     * @param clearCache True if the cache/list of the currently discovered devices should be cleared.
     * @return True if discovery started.
     */
    fun discoverDevicesOfInterest(clearCache: Boolean): Boolean {
        if (!bluetoothAdapter?.isEnabled!!) {
            Timber.e("discoverDevicesOfInterest | bluetoothAdapter?.isEnabled: ${bluetoothAdapter?.isEnabled}")
            return false
        }
        discoveryStarted = true
        listeners.onScanStarted()
        if (clearCache) {
            synchronized(discoveredDevices) {
                discoveredDevices.clear()
                interestingDevices.clear()
            }
        }
        startDiscovery()
        return true
    }

    fun clearCache() {
        synchronized(discoveredDevices) {
            discoveredDevices.clear()
            interestingDevices.clear()
        }
    }

    fun stopDiscoveringDevices(clearCache: Boolean) {
        cancelPendingScanSnapshot()
        if (discoveryStarted) {
            if (clearCache) {
                synchronized(discoveredDevices) {
                    discoveredDevices.clear()
                    interestingDevices.clear()
                }
            }
            stopDiscovery()
            if (!scanDiscoveredDevices()) {
                onScanningCanceled()
            }
        }
    }

    /**
     * If the call [.startOrDiscoverDeviceOfInterest] returned true, a device is currently connected or about to be connected.
     * This method will disconnected from the currently connected device or about any ongoing attempt to connect.
     */
    private fun stopConnectedDevice() {
        bluetoothLEGatt?.cancel()
        bluetoothLEGatt = null
    }

    private fun startDiscovery() {
        Timber.i("startDiscovery")
        if (bluetoothAdapter == null) {
            bluetoothManager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
            bluetoothAdapter = bluetoothManager.adapter
        }
        handler.removeCallbacks(scanTimeout)
        if (usable) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val granted =
                    ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.BLUETOOTH_SCAN,
                    ) == PackageManager.PERMISSION_GRANTED
                if (!granted) {
                    Timber.e("startDiscovery aborted: BLUETOOTH_SCAN not granted")
                    onDiscoveryCanceled()
                    return
                }
            }
            val scanner = bluetoothAdapter?.bluetoothLeScanner
            if (scanner == null) {
                Timber.e("startDiscovery aborted: bluetoothLeScanner is null")
                onDiscoveryCanceled()
                return
            }
            val scannerCallback: ScanCallback = BLEScanCallbackLollipop(this)
            bleScannerCallback = scannerCallback
            val settings =
                ScanSettings
                    .Builder()
                    .setLegacy(false)
                    .setReportDelay(0)
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                    .build()
            try {
                // null filters = scan all advertisements; Discovery applies CBAP software filter
                scanner.startScan(listeners.scanFilterL as List<ScanFilter?>?, settings, scannerCallback)
                Timber.i("LE startScan requested (filters=${listeners.scanFilterL})")
            } catch (se: SecurityException) {
                Timber.e(se, "startScan SecurityException")
                onDiscoveryCanceled()
            } catch (e: Exception) {
                Timber.e(e, "startScan failed")
                onDiscoveryCanceled()
            }
        } else {
            if (!bluetoothAdapter?.startDiscovery()!!) {
                onDiscoveryCanceled()
            }
        }
    }

    fun onDiscoveryCanceled() {
        if (discoveryStarted) {
            discoveryStarted = false
            listeners.onScanEnded()
        }
    }

    private fun stopDiscovery() {
        if (bluetoothAdapter == null) {
            return
        }
        if (usable) {
            if (bluetoothAdapter?.bluetoothLeScanner == null) {
                return
            }
            if (bleScannerCallback != null) {
                bluetoothAdapter?.bluetoothLeScanner?.stopScan(bleScannerCallback as ScanCallback?)
            }
        } else if (bluetoothAdapter?.isDiscovering!!) {
            bluetoothAdapter?.cancelDiscovery()
        }
    }

    private fun stopScanning() {
        var leGattsToClose: MutableCollection<BluetoothLEGatt?>
        synchronized(discoveredDevices) {
            leGattsToClose = ArrayList(discoveredDevices.size)
            for (devInfo in discoveredDevices.values) {
                leGattsToClose.add(devInfo.gattHandle as BluetoothLEGatt?)
            }
        }
        BluetoothLEGatt.cancelAll(leGattsToClose)
    }

    private fun setKnownDevice(device: BluetoothDevice?) {
        knownDevice.set(device)
    }

    fun notifyBluetoothStateChange(newState: Int) {
        if (newState == BluetoothAdapter.STATE_TURNING_OFF) {
            stopScanning()
            stopConnectedDevice()
        }

        handler.post {
            if (prevBluetoothState != newState) {
                when (newState) {
                    BluetoothAdapter.STATE_OFF -> {
                        if (discoveryStarted) {
                            discoveryStarted = false
                            listeners.onScanEnded()
                        }
                        synchronized(discoveredDevices) {
                            discoveredDevices.clear()
                            interestingDevices.clear()
                        }
                        setKnownDevice(null)
                        listeners.onDeviceReady(null, false)
                        listeners.onStateChanged(newState)
                    }

                    BluetoothAdapter.STATE_ON -> {
                        listeners.onStateChanged(newState)
                    }

                    else -> {
                        listeners.onStateChanged(newState)
                    }
                }
                prevBluetoothState = newState
            }
        }
    }

    fun notifyDiscoverFinished(): Boolean {
        if (usable) {
            return false
        }
        val continueScanning = !isDestroyed && knownDevice.get() == null
        if (!continueScanning) {
            if (discoveryStarted) {
                discoveryStarted = false
                listeners.onScanEnded()
            }
        }
        return continueScanning
    }

    fun addDiscoveredDevice(result: ScanResultCompat): Boolean {
        Timber.d("addDiscoveredDevice: $result")
        if (knownDevice.get() != null) {
            return true
        }
        val device = result.device
        var devInfo: BluetoothDeviceInfo?
        synchronized(discoveredDevices) {
            val address = device?.address!!
            devInfo = discoveredDevices[address]
            if (devInfo == null) {
                devInfo = BluetoothDeviceInfo()
                devInfo.device = device
                discoveredDevices[address] = devInfo
            } else {
                devInfo.device = device
            }
            devInfo.scanInfo = result
            if (!devInfo.isConnectable) {
                devInfo.isConnectable = result.isConnectable
            }
            devInfo.count++
            if (devInfo.timestampLast == 0L) {
                devInfo.timestampLast = result.timestampNanos
            } else {
                devInfo.setIntervalIfLower(result.timestampNanos - devInfo.timestampLast)
                devInfo.timestampLast = result.timestampNanos
            }
            devInfo.rawData = ScanRecordParser.getRawAdvertisingDate(result.scanRecord?.bytes)
            devInfo.isNotOfInterest = false
            devInfo.isOfInterest = true
            if (!interestingDevices.containsKey(address)) {
                interestingDevices[address] = devInfo
            }
            lastChangedAddress = address
        }

        // Scan callbacks are delivered on the main thread at a very high rate. Cloning every
        // discovered device for every single result starves the UI (Cancel button stops
        // responding), so publish at most one snapshot per SCAN_SNAPSHOT_INTERVAL.
        if (!listeners.isEmpty() && scanSnapshotPending.compareAndSet(false, true)) {
            handler.postDelayed(publishScanSnapshot, SCAN_SNAPSHOT_INTERVAL.toLong())
        }

        return false
    }

    private val publishScanSnapshot =
        Runnable {
            scanSnapshotPending.set(false)
            if (isDestroyed || !discoveryStarted || listeners.isEmpty()) {
                return@Runnable
            }
            val listenerResult: ArrayList<BluetoothDeviceInfo>
            val listenerChanged: BluetoothDeviceInfo?
            synchronized(discoveredDevices) {
                listenerResult = ArrayList(discoveredDevices.size)
                for (di in discoveredDevices.values) {
                    listenerResult.add(di.clone())
                }
                listenerChanged = lastChangedAddress?.let { discoveredDevices[it]?.clone() }
            }
            listeners.onScanResultUpdated(listenerResult, listenerChanged)
        }

    /** Drops a snapshot that has not been delivered yet (scan stopped / cancelled). */
    private fun cancelPendingScanSnapshot() {
        handler.removeCallbacks(publishScanSnapshot)
        scanSnapshotPending.set(false)
    }

    private fun scanDiscoveredDevices(): Boolean {
        Timber.d("called")
        handler.removeCallbacks(scanTimeout)
        handler.postDelayed(scanTimeout, SCAN_DEVICE_TIMEOUT.toLong())
        if (knownDevice.get() != null) {
            return false
        }
        var devInfo: BluetoothDeviceInfo? = null
        synchronized(discoveredDevices) {
            val devices: Collection<BluetoothDeviceInfo> = discoveredDevices.values
            for (di in devices) {
                if (di.isUnDiscovered()) {
                    devInfo = di
                    break
                }
            }
            if (devInfo == null) {
                Timber.d("called: Nothing left!")
                return false
            }
            val devInfoForDiscovery: BluetoothDeviceInfo = devInfo
            devInfoForDiscovery.discover(
                object : BluetoothLEGatt(this@BluetoothService, devInfoForDiscovery.device) {
                    override fun setGattServices(services: List<BluetoothGattService>?) {
                        super.setGattServices(services)
                        close()
                        updateDiscoveredDevice(devInfoForDiscovery, interestingServices, true)
                    }
                },
            )
        }
        Timber.d(" called: Next up is ${devInfo?.device?.address}")
        return true
    }

    private fun onScanningCanceled() {
        handler.removeCallbacks(scanTimeout)
        if (discoveryStarted) {
            discoveryStarted = false
            listeners.onScanEnded()
        }
    }

    @SuppressLint("UseKtx")
    fun updateDiscoveredDevice(
        devInfo: BluetoothDeviceInfo,
        services: List<BluetoothGattService?>?,
        keepScanning: Boolean,
    ) {
        var listenerResult: ArrayList<BluetoothDeviceInfo>?
        var listenerChanged: BluetoothDeviceInfo?

        synchronized(discoveredDevices) {
            devInfo.gattHandle = null
            if (services == null) {
                devInfo.serviceDiscoveryFailed = true
            } else {
                devInfo.serviceDiscoveryFailed = false
                devInfo.isOfInterest = services.isNotEmpty()
                devInfo.isNotOfInterest = services.isEmpty()
            }
            devInfo.areServicesBeingDiscovered = false
            if (devInfo.isOfInterest) {
                interestingDevices[devInfo.device.address] = devInfo
                val devices = savedInterestingDevices.getStringSet(PREF_KEY_SAVED_DEVICES, null)
                val knownDevices: MutableSet<String> = devices?.let { HashSet(it) } ?: HashSet()
                knownDevices.add(devInfo.device.address)
                savedInterestingDevices.edit { putStringSet(PREF_KEY_SAVED_DEVICES, knownDevices) }
            }
            if (!listeners.isEmpty()) {
                listenerResult = ArrayList(discoveredDevices.size)
                listenerChanged = devInfo.clone()
                for (di in discoveredDevices.values) {
                    listenerResult.add(di.clone())
                }
            } else {
                listenerResult = null
                listenerChanged = null
            }
        }

        handler.post {
            var resumeScanning = !isDestroyed && keepScanning
            if (resumeScanning) {
                resumeScanning = scanDiscoveredDevices()
            }
            if (listenerResult != null) {
                listeners.onScanResultUpdated(listenerResult, listenerChanged)
            }
            if (!resumeScanning) {
                onScanningCanceled()
            }
        }
    }

    fun disconnectGatt(deviceAddress: String): Boolean {
        ConnectedGatts.getByAddress(deviceAddress)?.let {
            ConnectedGatts.clearGatt(deviceAddress)
            if (connectedGatt?.device?.address == deviceAddress) {
                connectedGatt = null
            }

            handler.removeCallbacks(rssiUpdate)
            handler.removeCallbacks(connectionTimeout)
            return true
        }
        return false
    }

    fun discoverGattServices() {
        connectedGatt?.discoverServices()
    }

    private fun refreshGattDB(gatt: BluetoothGatt) {
        refreshDeviceCache(gatt)
        Timer().schedule(
            object : TimerTask() {
                override fun run() {
                    gatt.discoverServices()
                }
            },
            500,
        )
    }

    private fun refreshDeviceCache(gatt: BluetoothGatt?): Boolean {
        try {
            Timber.d("refreshDevice Called")
            val localMethod: Method = gatt?.javaClass?.getMethod("refresh")!!
            val bool: Boolean = (localMethod.invoke(gatt, *arrayOfNulls(0)) as Boolean)
            Timber.d("refreshDevice bool: $bool")
            return bool
        } catch (localException: Exception) {
            Timber.d("An exception occurred while refreshing device")
        }
        return false
    }

    fun clearConnectedGatt() {
        Timber.d("clearGatt() called")

        handler.removeCallbacks(rssiUpdate)
        handler.removeCallbacks(connectionTimeout)

        connectedGatt?.apply {
            ConnectedGatts.clearGatt(device.address)
        }
        connectedGatt = null
    }

    fun clearAllGatts() {
        Timber.d("clearAllGatts() called")

        handler.removeCallbacks(rssiUpdate)
        handler.removeCallbacks(connectionTimeout)

        ConnectedGatts.clearAllGatts()
        connectedGatt = null
    }

    fun registerGattCallback(
        requestRssiUpdates: Boolean,
        callback: TimeoutGattCallback?,
    ) {
        handler.removeCallbacks(rssiUpdate)
        if (requestRssiUpdates) {
            handler.post(rssiUpdate)
        }
        extraGattCallback = callback
    }

    fun isGattConnected(): Boolean =
        connectedGatt != null &&
            ConnectedGatts.isGattWithAddressConnected(connectedGatt?.device?.address!!) &&
            bluetoothManager.getConnectionState(connectedGatt?.device, BluetoothProfile.GATT) == BluetoothProfile.STATE_CONNECTED

    fun isGattConnected(deviceAddress: String?): Boolean =
        if (deviceAddress == null) {
            false
        } else {
            ConnectedGatts.isGattWithAddressConnected(deviceAddress) &&
                bluetoothManager.getConnectedDevices(BluetoothProfile.GATT).any {
                    it.address == deviceAddress
                }
        }

    fun getConnectedGatt(deviceAddress: String?): BluetoothGatt? {
        Timber.d("[BluetoothService] getConnectedGatt called for: $deviceAddress")

        deviceAddress?.let {
            val gatt = ConnectedGatts.getByAddress(it)
            Timber.d("[BluetoothService] ConnectedGatts.getByAddress returned: ${gatt?.device?.address ?: "null"}")

            if (gatt != null) {
                connectedGatt = gatt
                Timber.i("[BluetoothService] Successfully retrieved GATT for $deviceAddress")
            } else {
                Timber.w("[BluetoothService] No GATT found for $deviceAddress in ConnectedGatts")
                Timber.d("[BluetoothService] Current connectedGatt: ${connectedGatt?.device?.address ?: "null"}")
            }
        } ?: run {
            Timber.e("[BluetoothService] getConnectedGatt called with null deviceAddress")
        }

        return connectedGatt
    }

    fun connectGatt(callback: TimeoutGattCallback? = null) {
        callback?.let {
            extraGattCallback = callback
        }
    }

    fun connectGatt(
        device: BluetoothDevice,
        requestRssiUpdates: Boolean,
    ): Boolean {
        stopDiscovery()
        connectedGatt =
            if (usable) {
                device.connectGatt(this, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
            } else {
                device.connectGatt(this, false, gattCallback)
            }

        handler.postDelayed(connectionTimeout, CONNECTION_TIMEOUT.toLong())
        connectedGatt?.let {
            if (requestRssiUpdates) {
                handler.post(rssiUpdate)
            } else {
                handler.removeCallbacks(rssiUpdate)
            }
            return true
        }

        return false
    }

    private var extraGattCallback: TimeoutGattCallback? = null

    fun registerGattCallback(callback: TimeoutGattCallback) {
        extraGattCallback = callback
    }

    private val gattCallback: BluetoothGattCallback =
        object : BluetoothGattCallback() {
            override fun onConnectionStateChange(
                gatt: BluetoothGatt,
                status: Int,
                newState: Int,
            ) {
                super.onConnectionStateChange(gatt, status, newState)

                Timber.d(
                    "[BluetoothService] onConnectionStateChange - device: ${gatt.device.address}, status: $status, newState: $newState",
                )

                handler.removeCallbacks(connectionTimeout)

                if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                    Timber.i("[BluetoothService] GATT_SUCCESS & STATE_CONNECTED - adding to ConnectedGatts for ${gatt.device.address}")
                    ConnectedGatts.addOrSwap(gatt.device.address, gatt)
                    Timber.d("[BluetoothService] GATT added to ConnectedGatts successfully")
                } else if (status != BluetoothGatt.GATT_SUCCESS) {
                    Timber.e("[BluetoothService] Connection failed with status: $status for ${gatt.device.address}")
                }

                if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    Timber.i("[BluetoothService] STATE_DISCONNECTED - removing GATT for ${gatt.device.address}")
                    disconnectGatt(gatt.device.address)
                }

                ConnectedGatts.removePendingConnection(gatt.device.address)
                Timber.d("[BluetoothService] Calling extraGattCallback for ${gatt.device.address}")
                extraGattCallback?.onConnectionStateChange(gatt, status, newState)
            }

            override fun onServicesDiscovered(
                gatt: BluetoothGatt,
                status: Int,
            ) {
                super.onServicesDiscovered(gatt, status)
                extraGattCallback?.onServicesDiscovered(gatt, status)
            }

            override fun onCharacteristicWrite(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                super.onCharacteristicWrite(gatt, characteristic, status)
                extraGattCallback?.onCharacteristicWrite(gatt, characteristic, status)
            }

            override fun onDescriptorRead(
                gatt: BluetoothGatt,
                descriptor: BluetoothGattDescriptor,
                status: Int,
            ) {
                super.onDescriptorRead(gatt, descriptor, status)
                extraGattCallback?.onDescriptorRead(gatt, descriptor, status)
            }

            override fun onDescriptorWrite(
                gatt: BluetoothGatt,
                descriptor: BluetoothGattDescriptor,
                status: Int,
            ) {
                super.onDescriptorWrite(gatt, descriptor, status)
                extraGattCallback?.onDescriptorWrite(gatt, descriptor, status)
            }

            override fun onReliableWriteCompleted(
                gatt: BluetoothGatt,
                status: Int,
            ) {
                super.onReliableWriteCompleted(gatt, status)
                extraGattCallback?.onReliableWriteCompleted(gatt, status)
            }

            override fun onReadRemoteRssi(
                gatt: BluetoothGatt,
                rssi: Int,
                status: Int,
            ) {
                super.onReadRemoteRssi(gatt, rssi, status)
                extraGattCallback?.onReadRemoteRssi(gatt, rssi, status)
            }

            override fun onMtuChanged(
                gatt: BluetoothGatt,
                mtu: Int,
                status: Int,
            ) {
                super.onMtuChanged(gatt, mtu, status)
                extraGattCallback?.onMtuChanged(gatt, mtu, status)
            }

            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                super.onCharacteristicRead(gatt, characteristic, status)
                extraGattCallback?.onCharacteristicRead(gatt, characteristic, status)
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
            ) {
                super.onCharacteristicChanged(gatt, characteristic)
                extraGattCallback?.onCharacteristicChanged(gatt, characteristic)
            }

            override fun onPhyUpdate(
                gatt: BluetoothGatt?,
                txPhy: Int,
                rxPhy: Int,
                status: Int,
            ) {
                super.onPhyUpdate(gatt, txPhy, rxPhy, status)
                extraGattCallback?.onPhyUpdate(gatt, txPhy, rxPhy, status)
            }
        }

    private class Listeners :
        ArrayList<Listener>(),
        Listener {
        val scanFilterL: List<*>?
            get() {
                val scanFiltersCompat = getScanFilters()
                val scanFilters: MutableList<ScanFilter>? =
                    if (scanFiltersCompat != null) {
                        ArrayList(scanFiltersCompat.size)
                    } else {
                        null
                    }
                return if (scanFiltersCompat != null) {
                    for (scanFilterCompat in scanFiltersCompat) {
                        scanFilters?.add(scanFilterCompat.createScanFilter())
                    }
                    if (scanFilters?.isEmpty()!!) null else scanFilters
                } else {
                    null
                }
            }

        override fun getScanFilters(): List<ScanFilterCompat>? {
            val result: MutableList<ScanFilterCompat> = ArrayList()
            for (listener in this) {
                val scanFilters = listener.getScanFilters()
                if (scanFilters != null) {
                    for (scanFilter in scanFilters) {
                        if (!result.contains(scanFilter)) {
                            result.add(scanFilter)
                        }
                    }
                }
            }
            return if (result.isEmpty()) null else result
        }

        override fun askForEnablingBluetoothAdapter(): Boolean {
            for (listener in this) {
                if (listener.askForEnablingBluetoothAdapter()) {
                    return true
                }
            }
            return false
        }

        override fun onStateChanged(bluetoothAdapterState: Int) {
            for (listener in this) {
                listener.onStateChanged(bluetoothAdapterState)
            }
        }

        override fun onScanStarted() {
            for (listener in this) {
                listener.onScanStarted()
            }
        }

        override fun onScanResultUpdated(
            devices: List<BluetoothDeviceInfo>?,
            changedDeviceInfo: BluetoothDeviceInfo?,
        ) {
            for (listener in this) {
                listener.onScanResultUpdated(devices, changedDeviceInfo)
            }
        }

        override fun onScanEnded() {
            for (listener in this) {
                listener.onScanEnded()
            }
        }

        override fun onDeviceReady(
            device: BluetoothDevice?,
            isInteresting: Boolean,
        ) {
            for (listener in this) {
                listener.onDeviceReady(device, isInteresting)
            }
        }

        override fun onCharacteristicChanged(
            characteristic: CBAPGattCharacteristic?,
            value: Any?,
        ) {
            for (listener in this) {
                listener.onCharacteristicChanged(characteristic, value)
            }
        }
    }
}
