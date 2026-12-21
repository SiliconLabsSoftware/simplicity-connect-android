package com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel

import android.annotation.SuppressLint
import android.app.Application
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.siliconlabs.bledemo.features.activity_log.data.CbapLogBucket
import com.siliconlabs.bledemo.features.demo.cbap.ble.central.CentralBleManager
import com.siliconlabs.bledemo.features.demo.cbap.ble.central.CentralGattListener
import com.siliconlabs.bledemo.features.demo.cbap.ble.peripheral.PeripheralBleManager
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import timber.log.Timber

@SuppressLint("MissingPermission")
class MainViewModel(
    application: Application,
) : AndroidViewModel(application) {
    private val _showSelectDeviceDialog = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val showSelectDeviceDialog: SharedFlow<Unit> = _showSelectDeviceDialog.asSharedFlow()

    private val _uiLogs = MutableSharedFlow<CbapUiLog>(extraBufferCapacity = 64)
    val uiLogs: SharedFlow<CbapUiLog> = _uiLogs

    private val _showStartAdvertisingMessage = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val showStartAdvertisingMessage: SharedFlow<Unit> = _showStartAdvertisingMessage.asSharedFlow()

    private val centralManager = CentralBleManager(application)
    private val peripheralManager = PeripheralBleManager(application)

    private val _connectedDevice = MutableStateFlow<BluetoothDevice?>(null)
    val connectedDevice: StateFlow<BluetoothDevice?> = _connectedDevice.asStateFlow()

    private var pairingReceiverRegistered: Boolean = false

    data class PasskeyEvent(
        val address: String,
        val passkey: Int,
    )

    private val _passkeyEvents = MutableSharedFlow<PasskeyEvent>(extraBufferCapacity = 1)
    val passkeyEvents: SharedFlow<PasskeyEvent> = _passkeyEvents.asSharedFlow()

    /** Emits when the Connecting overlay should be dismissed. */
    private val _dismissConnectingOverlay = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val dismissConnectingOverlay: SharedFlow<Unit> = _dismissConnectingOverlay.asSharedFlow()
    private val _bondedSuccessfully = MutableLiveData<Boolean>()
    val bondedSuccessfully: LiveData<Boolean> = _bondedSuccessfully
    private var peripheralRunning: Boolean = false
    private var isCentral: Boolean = false

    /**
     * When true, GATT clients that connect to this phone-as-peripheral may update
     * the "Central connected" UI. Cleared whenever Home is (re)opened or advertising stops
     * so a prior central-role visit cannot leave a false connected state.
     */
    private var acceptPeripheralClientUi: Boolean = false

    /**
     * When true, stop/teardown must not clear [connectedCentral] so the Disconnect panel
     * stays visible across Start/Stop Advertisement (phone peripheral, board central).
     */
    private var preserveConnectedCentralUi: Boolean = false

    private val _currentMode = MutableStateFlow(Mode.IDLE)
    val currentMode: StateFlow<Mode> = _currentMode.asStateFlow()
    private val _connectedDevices = MutableStateFlow<Map<String, BluetoothDevice>>(emptyMap())
    val connectedDevices: StateFlow<Map<String, BluetoothDevice>> = _connectedDevices.asStateFlow()

    /** Central that connected while this phone is advertising (peripheral mode). */
    private val _connectedCentral = MutableStateFlow<BluetoothDevice?>(null)
    val connectedCentral: StateFlow<BluetoothDevice?> = _connectedCentral.asStateFlow()

    private val deviceDigitalStates = mutableMapOf<String, Byte>()

    enum class Mode { IDLE, ADVERTISING, SCANNING }

    companion object {
        /**
         * Last device connected while phone was central (Scan Device).
         * Survives Activity/ViewModel recreation so a bonded reconnect of that same
         * board during a later Start Advertisement session is not shown as "Central connected".
         */
        @Volatile
        var lastCentralRolePeerAddress: String? = null
            private set
    }

    fun isAnyPeerConnected(): Boolean = _connectedDevices.value.isNotEmpty() || _connectedCentral.value != null

    fun wasOrIsAdvertising(): Boolean = peripheralRunning || _currentMode.value == Mode.ADVERTISING

    private fun emitUiLog(
        bucket: CbapLogBucket,
        isHighlight: Boolean,
        message: String,
    ) {
        _uiLogs.tryEmit(CbapUiLog(bucket, isHighlight, message))
    }

    private fun activeRoleBucket(): CbapLogBucket = if (isCentral) CbapLogBucket.CENTRAL else CbapLogBucket.PERIPHERAL

    init {
        setupCentralListener()
        setupPeripheralListener()
    }

    private fun setupCentralListener() {
        centralManager.centralGattListener =
            object : CentralGattListener {
                override fun onConnected(device: BluetoothDevice) {
                    emitUiLog(CbapLogBucket.CENTRAL, false, "[I] Connected to ${device.address}")
                    _connectedDevices.value += (device.address to device)
                    lastCentralRolePeerAddress = device.address
                    // Central-role session must not leave peripheral "Central connected" UI armed
                    acceptPeripheralClientUi = false
                    _connectedCentral.value = null
                }

                override fun onDisconnected(device: BluetoothDevice) {
                    _dismissConnectingOverlay.tryEmit(Unit)
                    _connectedDevice.value = null
                    emitUiLog(CbapLogBucket.CENTRAL, false, "[I] Disconnected ${device.address}")
                    _connectedDevices.value -= device.address
                    deviceDigitalStates.remove(device.address)
                }

                override fun onServicesDiscovered(gatt: BluetoothGatt) {
                    _dismissConnectingOverlay.tryEmit(Unit)
                    emitUiLog(CbapLogBucket.CENTRAL, false, "[I] Services discovered")
                }

                override fun onCertificateReceived(
                    kind: String,
                    length: Int,
                ) {
                    emitUiLog(
                        CbapLogBucket.CENTRAL,
                        true,
                        "[I] $kind certificate received ($length B)",
                    )
                }

                override fun onCertificateVerifyResult(status: Boolean) {
                    emitUiLog(
                        CbapLogBucket.CENTRAL,
                        true,
                        "[I] Certificate chain verify ${if (status) "successful" else "failed"} against FACTORY",
                    )
                }

                override fun onSessionVerified() {
                    emitUiLog(CbapLogBucket.CENTRAL, false, "[CBAP] Session signature verified")
                }

                override fun onPasskeyReady(
                    device: BluetoothDevice,
                    passkey: Int,
                ) {
                    showPasskey(CbapLogBucket.CENTRAL, device.address, passkey)
                }

                override fun onAuthenticated(device: BluetoothDevice) {
                    emitUiLog(
                        CbapLogBucket.CENTRAL,
                        false,
                        "[CBAP] Authenticated with ${device.address}",
                    )
                    _bondedSuccessfully.postValue(true)
                }

                override fun onError(message: String) {
                    _dismissConnectingOverlay.tryEmit(Unit)
                    emitUiLog(CbapLogBucket.CENTRAL, true, "[ERROR] $message")
                }

                override fun onLog(
                    isDebug: Boolean,
                    message: String,
                ) {
                    // GATT is up; CBAP protocol is starting (see CentralBleManager.beginAfterConnect).
                    if (message.startsWith("Connected. requestMtu")) {
                        _dismissConnectingOverlay.tryEmit(Unit)
                    }
                    emitUiLog(CbapLogBucket.CENTRAL, isDebug, message)
                }
            }
    }

    private fun setupPeripheralListener() {
        peripheralManager.listener =
            object : PeripheralBleManager.PeripheralBleManagerListener {
                override fun onAdvertisingStarted() {
                    emitUiLog(CbapLogBucket.PERIPHERAL, false, "[I] Peripheral: Advertising started")
                }

                override fun onConnected(device: BluetoothDevice) {
                    emitUiLog(
                        CbapLogBucket.PERIPHERAL,
                        false,
                        "[I] Peripheral: Client connected ${device.address}",
                    )
                    // Gate UI with session flag — ignores stale/bond noise after central-role visits
                    if (!acceptPeripheralClientUi || !peripheralRunning) {
                        Timber.i(
                            "[CBAP] Ignoring peripheral client UI for %s (accept=%s running=%s)",
                            device.address,
                            acceptPeripheralClientUi,
                            peripheralRunning,
                        )
                        return
                    }
                    // Same board used earlier via Scan Device often reconnects when we advertise
                    if (device.address.equals(lastCentralRolePeerAddress, ignoreCase = true)) {
                        emitUiLog(
                            CbapLogBucket.PERIPHERAL,
                            false,
                            "[CBAP] Ignoring reconnect from prior scanned device ${device.address}",
                        )
                        return
                    }
                    _connectedCentral.value = device
                }

                override fun onDisconnected(device: BluetoothDevice) {
                    val wasShownConnected = _connectedCentral.value != null
                    // Keep Disconnect visible after user Stop Advertisement; clear on real drop
                    // or explicit Disconnect.
                    if (!preserveConnectedCentralUi) {
                        _connectedCentral.value = null
                    }
                    preserveConnectedCentralUi = false
                    emitUiLog(
                        CbapLogBucket.PERIPHERAL,
                        false,
                        "[I] Peripheral: Client disconnected ${device.address}",
                    )
                    // Advertising stops once a central connects and is not resumed after it
                    // leaves; return to IDLE so Start Advertisement / Scan Device work again.
                    if (wasShownConnected && peripheralRunning) {
                        // GATT server callbacks run on a binder thread; tear down on main.
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            if (peripheralRunning) stopPeripheralInternal(emitLog = true)
                        }
                    }
                }

                override fun onCertificateReceived(
                    kind: String,
                    length: Int,
                ) {
                    emitUiLog(
                        CbapLogBucket.PERIPHERAL,
                        true,
                        "[I] Peripheral: $kind certificate received ($length B)",
                    )
                }

                override fun onCertificateVerifyResult(status: Boolean) {
                    emitUiLog(
                        CbapLogBucket.PERIPHERAL,
                        true,
                        "[I] Peripheral: Certificate verify ${if (status) "successful" else "failed"} against FACTORY",
                    )
                }

                override fun onSessionVerified() {
                    emitUiLog(
                        CbapLogBucket.PERIPHERAL,
                        false,
                        "[CBAP] Peripheral session signature verified",
                    )
                }

                override fun onPasskeyReady(
                    device: BluetoothDevice,
                    passkey: Int,
                ) {
                    showPasskey(CbapLogBucket.PERIPHERAL, device.address, passkey)
                }

                override fun onError(message: String) {
                    emitUiLog(CbapLogBucket.PERIPHERAL, false, "[CBAP ERROR] Peripheral: $message")
                }

                override fun onLog(
                    isFromDevice: Boolean,
                    message: String,
                ) {
                    emitUiLog(CbapLogBucket.PERIPHERAL, isFromDevice, message)
                }
            }
    }

    private val pairingReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) {
                val device = bluetoothDevice(intent)
                when (intent.action) {
                    BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                        val bondState =
                            intent.getIntExtra(
                                BluetoothDevice.EXTRA_BOND_STATE,
                                BluetoothDevice.BOND_NONE,
                            )
                        val address = device?.address
                        Timber.i("[Pairing] Bond state → $bondState dev=$address")
                        when (bondState) {
                            BluetoothDevice.BOND_BONDED -> {
                                emitUiLog(
                                    activeRoleBucket(),
                                    false,
                                    "[I] Bonded: ${address ?: "unknown"}",
                                )
                                if (address != null) {
                                    if (isCentral) centralManager.onBondState(address, true)
                                    peripheralManager.onBonded(address)
                                }
                                _bondedSuccessfully.postValue(true)
                            }

                            BluetoothDevice.BOND_BONDING -> {
                                emitUiLog(
                                    activeRoleBucket(),
                                    false,
                                    "[CBAP] Pairing ${address ?: "device"}",
                                )
                            }

                            BluetoothDevice.BOND_NONE -> {
                                if (address != null && isCentral) {
                                    centralManager.onBondState(address, false)
                                } else {
                                    emitUiLog(
                                        activeRoleBucket(),
                                        false,
                                        "[CBAP] Bond cleared for ${address ?: "device"}",
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

    private fun showPasskey(
        bucket: CbapLogBucket,
        address: String,
        passkey: Int,
    ) {
        if (passkey !in 0..999999) {
            emitUiLog(bucket, true, "[CBAP ERROR] Invalid passkey received")
            return
        }
        _passkeyEvents.tryEmit(PasskeyEvent(address, passkey))
        val shortId = address.takeLast(5)
        emitUiLog(
            bucket,
            false,
            "[CBAP] Passkey %06d for %s. Enter it in the system pairing dialog.".format(passkey, shortId),
        )
    }

    private fun bluetoothDevice(intent: Intent): BluetoothDevice? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }

    override fun onCleared() {
        super.onCleared()
        unregisterPairingReceiverIfNeeded()
        acceptPeripheralClientUi = false
        _connectedCentral.value = null
        // Always tear down both roles so leaving to Demo cannot leak links
        runCatching { centralManager.disconnect() }
        if (peripheralRunning) {
            peripheralManager.stopPeripheralBleManager()
            peripheralRunning = false
        }
    }

    fun sendDigitalCommandToggle(macAddress: String) {
        val currentState = deviceDigitalStates[macAddress] ?: 0
        val newState: Byte = if (currentState == 0.toByte()) 1 else 0
        centralManager.setDeviceDigital(macAddress, newState)
        deviceDigitalStates[macAddress] = newState
        emitUiLog(
            CbapLogBucket.CENTRAL,
            false,
            "[I] Toggled digital ($currentState->$newState) to $macAddress",
        )
    }

    fun onStopPeripheral() {
        stopPeripheralInternal(emitLog = false)
    }

    fun onStopAdvertisingClicked() {
        // Stop Advertisement must leave Disconnect panel visible if a board was connected
        preserveConnectedCentralUi = _connectedCentral.value != null
        stopPeripheralInternal(emitLog = true)
    }

    /**
     * Peripheral-mode Disconnect button: tear down and hide the connected-central panel.
     */
    fun onDisconnectPeripheralClicked() {
        preserveConnectedCentralUi = false
        _connectedCentral.value = null
        stopPeripheralInternal(emitLog = true)
    }

    private fun stopPeripheralInternal(emitLog: Boolean) {
        acceptPeripheralClientUi = false
        // Do not clear _connectedCentral here — Start/Stop Adv keep Disconnect visible.
        // Cleared by onDisconnectPeripheralClicked, Scan Device, prepareHome, or unexpected drop.
        _currentMode.value = Mode.IDLE
        unregisterPairingReceiverIfNeeded()
        if (!peripheralRunning) return
        peripheralManager.stopPeripheralBleManager()
        peripheralRunning = false
        if (emitLog) {
            emitUiLog(CbapLogBucket.PERIPHERAL, false, "[I] Peripheral stopped")
        }
    }

    fun onScanDeviceClicked() {
        preserveConnectedCentralUi = false
        if (_currentMode.value == Mode.ADVERTISING && peripheralRunning) {
            stopPeripheralInternal(emitLog = false)
        }
        isCentral = true
        acceptPeripheralClientUi = false
        _connectedCentral.value = null
        _currentMode.value = Mode.SCANNING
        _showSelectDeviceDialog.tryEmit(Unit)
        emitUiLog(
            CbapLogBucket.CENTRAL,
            false,
            "[I] Searching for any device advertising the CBAP Service.",
        )
        emitUiLog(CbapLogBucket.CENTRAL, false, "[I] Scanning started.")
    }

    /** User chose to disconnect a central-role peer (scanned device). */
    fun onDisconnectDeviceClicked(macAddress: String) {
        emitUiLog(CbapLogBucket.CENTRAL, false, "[I] Disconnecting $macAddress")
        centralManager.disconnectByUser(macAddress)
    }

    /** Disconnect button under the connected-device chips: drops every central-role peer. */
    fun onDisconnectAllDevicesClicked() {
        _connectedDevices.value.keys
            .toList()
            .forEach { onDisconnectDeviceClicked(it) }
    }

    /** User cancelled the scan device picker without connecting. */
    fun onScanDialogCancelled() {
        if (_currentMode.value != Mode.SCANNING) return
        _currentMode.value = Mode.IDLE
        emitUiLog(CbapLogBucket.CENTRAL, false, "[I] Scanning stopped.")
    }

    /**
     * Home screen ready: enable role buttons unless advertising is running.
     * Clears peripheral-client UI flag so returning from Demo after a central flow
     * cannot show a stale "Central connected" panel.
     */
    fun prepareHomeScreenActions() {
        if (_currentMode.value == Mode.ADVERTISING && peripheralRunning) return
        acceptPeripheralClientUi = false
        preserveConnectedCentralUi = false
        _connectedCentral.value = null
        _currentMode.value = Mode.IDLE
    }

    /** True when phone already has a central-role connection to a peripheral board. */
    fun hasCentralRolePeers(): Boolean = _connectedDevices.value.isNotEmpty()

    fun onStartAdvertisingClicked() {
        // Do not start peripheral advertising while connected as central to a board
        if (_connectedDevices.value.isNotEmpty()) {
            emitUiLog(
                CbapLogBucket.PERIPHERAL,
                false,
                "[CBAP WARN] Disconnect scanned device before starting advertisement",
            )
            return
        }
        // Keep previous connected-central UI (Disconnect) across Start Advertisement
        acceptPeripheralClientUi = false
        _currentMode.value = Mode.ADVERTISING
        _showStartAdvertisingMessage.tryEmit(Unit)
    }

    fun onDeviceConnected(device: BluetoothDevice) {
        _connectedDevice.value = device
        emitUiLog(CbapLogBucket.CENTRAL, false, "[I] Connection opened.")
        registerPairingReceiverIfNeeded()
        val started = centralManager.connect(device)
        // Return to IDLE so both role buttons stay available after picking a device
        if (_currentMode.value == Mode.SCANNING) {
            _currentMode.value = Mode.IDLE
        }
        if (!started) {
            _dismissConnectingOverlay.tryEmit(Unit)
        }
    }

    suspend fun startPeripheral(deviceName: String = "CBAP"): Boolean {
        isCentral = false
        if (peripheralRunning) {
            emitUiLog(CbapLogBucket.PERIPHERAL, false, "[CBAP WARN] Peripheral already running")
            return false
        }
        // Disarm new client UI until advertising actually starts; keep existing Disconnect panel
        acceptPeripheralClientUi = false
        registerPairingReceiverIfNeeded()
        val success = peripheralManager.startAdv(deviceName)
        if (success && _currentMode.value != Mode.ADVERTISING) {
            // Stop Advertisement was pressed while advertising was still starting.
            peripheralManager.stopPeripheralBleManager()
            unregisterPairingReceiverIfNeeded()
            return false
        }
        if (success) {
            peripheralRunning = true
            // Arm only after a successful Start Advertisement in this session
            acceptPeripheralClientUi = true
            emitUiLog(
                CbapLogBucket.PERIPHERAL,
                false,
                "[I] Peripheral: Started advertising as '$deviceName'",
            )
        } else {
            acceptPeripheralClientUi = false
            emitUiLog(CbapLogBucket.PERIPHERAL, false, "[CBAP ERROR] Failed to start peripheral")
        }
        return success
    }

    private fun registerPairingReceiverIfNeeded() {
        if (pairingReceiverRegistered) return
        val app = getApplication<Application>()
        val filter =
            android.content.IntentFilter().apply {
                addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            }
        val bucket = activeRoleBucket()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                app.registerReceiver(pairingReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                app.registerReceiver(pairingReceiver, filter)
            }
            pairingReceiverRegistered = true
            emitUiLog(bucket, true, "[CBAP INFO] Pairing receiver registered.")
        }.onFailure {
            Timber.w(it, "[Pairing] Register receiver failed")
            emitUiLog(bucket, true, "[CBAP WARN] Failed to register pairing receiver.")
        }
    }

    private fun unregisterPairingReceiverIfNeeded() {
        if (!pairingReceiverRegistered) return
        runCatching {
            getApplication<Application>().unregisterReceiver(pairingReceiver)
        }.onSuccess {
            pairingReceiverRegistered = false
        }
    }
}
