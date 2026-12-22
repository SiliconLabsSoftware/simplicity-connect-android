package com.siliconlabs.bledemo.features.demo.cbap.ble.peripheral

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGatt.GATT_SUCCESS
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.siliconlabs.bledemo.features.demo.cbap.ble.cbap.AssembleResult
import com.siliconlabs.bledemo.features.demo.cbap.ble.cbap.CBAPFraming
import com.siliconlabs.bledemo.features.demo.cbap.ble.cbap.CBAPPlusCertificate
import com.siliconlabs.bledemo.features.demo.cbap.ble.cbap.CBAPPlusECDH
import com.siliconlabs.bledemo.features.demo.cbap.ble.cbap.CBAPPlusPasskey
import com.siliconlabs.bledemo.features.demo.cbap.ble.common.CBAPGattCharacteristic
import com.siliconlabs.bledemo.features.demo.cbap.ble.utils.BondCompat
import com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel.CertificateStore
import timber.log.Timber
import java.security.PrivateKey
import java.util.UUID

/** Peripheral Full role. The EFR central drives each step; this side answers it. */
@SuppressLint("MissingPermission")
class PeripheralBleManager(
    private val context: Context,
) {
    interface PeripheralBleManagerListener {
        fun onAdvertisingStarted()

        fun onConnected(device: BluetoothDevice)

        fun onDisconnected(device: BluetoothDevice)

        fun onCertificateReceived(
            kind: String,
            length: Int,
        )

        fun onCertificateVerifyResult(status: Boolean)

        fun onSessionVerified()

        fun onPasskeyReady(
            device: BluetoothDevice,
            passkey: Int,
        )

        fun onError(message: String)

        fun onLog(
            isFromDevice: Boolean,
            message: String,
        )
    }

    var listener: PeripheralBleManagerListener? = null

    private var blePeripheral: PeripheralBle? = null
    private var isRunning = false
    private val certManager = CBAPPlusCertificate()
    private var devicePrivateKey: PrivateKey? = null
    private var activeDevice: BluetoothDevice? = null
    private var ephemeral: CBAPPlusECDH.Ephemeral? = null
    private var sessionKeys: CBAPPlusECDH.SessionKeys? = null
    private var passkeyFor: Pair<String, Int>? = null
    private var clearedStaleBond = false
    private val certificateAssembler = CBAPFraming.Assembler(CBAPFraming.CERTIFICATE_MAX_SIZE)
    private val sessionAssembler = CBAPFraming.Assembler(CBAPFraming.SESSION_LENGTH)
    private var certificateKind: String? = null
    private val indicateQueue = ArrayDeque<ByteArray>()
    private var indicateUuid: UUID? = null
    private var indicateLabel: String? = null
    private var inFlight: ByteArray? = null
    private var indicateFailures = 0
    private val mainHandler = Handler(Looper.getMainLooper())
    private val procedureTimeout =
        Runnable {
            listener?.onLog(false, "[CBAP] Procedure timed out after 30 s")
            blePeripheral?.disconnectConnected()
        }

    private val peripheralListener =
        object : PeripheralGattListener {
            override fun onConnectionStatusChanged(
                isConnected: Boolean,
                device: BluetoothDevice,
            ) {
                if (isConnected) {
                    resetConnection()
                    activeDevice = device
                    armTimeout()
                    listener?.onConnected(device)
                    if (device.bondState == BluetoothDevice.BOND_BONDED) {
                        listener?.onLog(
                            false,
                            "[CBAP] Local bond exists for ${device.address}. CBAP runs only if the central subscribes.",
                        )
                    }
                } else {
                    cancelTimeout()
                    wipeConnectionSecrets()
                    passkeyFor = null
                    activeDevice = null
                    listener?.onDisconnected(device)
                }
            }

            override fun onMtuChanged(mtu: Int) {
                listener?.onLog(false, "[CBAP] Peripheral MTU=$mtu, indication limit=${mtu - 3}")
            }

            override fun onBatchCertClientWritten(value: ByteArray): Int =
                acceptCertificate("batch", value) { der ->
                    certManager.storeRemoteBatch(der)
                    listener?.onCertificateReceived("batch", der.size)
                    listener?.onLog(true, "[CBAP] batch_cert_client complete ${der.size} B")
                }

            override fun onDeviceCertClientWritten(value: ByteArray): Int =
                acceptCertificate("device", value) { der ->
                    certManager.storeRemoteDevice(der)
                    listener?.onCertificateReceived("device", der.size)
                    listener?.onLog(true, "[CBAP] device_cert_client complete ${der.size} B")
                }

            override fun onSessionKeyClientWritten(value: ByteArray): Int {
                when (val result = sessionAssembler.accept(value)) {
                    is AssembleResult.Invalid -> {
                        listener?.onError("session_key_client: ${result.reason}")
                        disconnectSoon()
                        return BluetoothGatt.GATT_INVALID_ATTRIBUTE_LENGTH
                    }

                    is AssembleResult.NeedMore -> {
                        listener?.onLog(
                            false,
                            "[CBAP] session_key_client fragment ${value.size} B, assembled ${result.assembled}",
                        )
                        return GATT_SUCCESS
                    }

                    is AssembleResult.Complete -> {
                        listener?.onLog(false, "[CBAP] session_key_client complete ${result.value.size} B")
                        return finishRemoteSession(result.value)
                    }
                }
            }

            override fun onCentralSubscribed(characteristic: CBAPGattCharacteristic) {
                clearStaleBondIfNeeded()
                if (inFlight != null || indicateQueue.isNotEmpty()) {
                    listener?.onError("Overlapping indication requested for ${characteristic.name}")
                    return
                }
                when (characteristic) {
                    CBAPGattCharacteristic.BatchCertServer -> {
                        indicateLocal(
                            certManager.localBatchDer,
                            characteristic,
                            "batch_cert_server",
                        )
                    }

                    CBAPGattCharacteristic.DeviceCertServer -> {
                        indicateLocal(
                            certManager.localDeviceDer,
                            characteristic,
                            "device_cert_server",
                        )
                    }

                    CBAPGattCharacteristic.session_key_server -> {
                        indicateLocalSession()
                    }

                    CBAPGattCharacteristic.pairing_parameters_server -> {
                        indicatePairingParameters()
                    }

                    else -> {
                        listener?.onLog(false, "[CBAP] Ignoring subscription to ${characteristic.name}")
                    }
                }
            }

            override fun onNotificationSent(
                device: BluetoothDevice,
                status: Int,
            ) {
                if (status == GATT_SUCCESS) {
                    inFlight = null
                    indicateFailures = 0
                    sendNextIndicate()
                } else {
                    val again = inFlight
                    inFlight = null
                    if (again != null) indicateQueue.addFirst(again)
                    indicateFailures++
                    listener?.onLog(false, "[CBAP] Indication status=$status, resending ${indicateLabel ?: "value"}")
                    if (indicateFailures <= 3) {
                        sendNextIndicate()
                    } else {
                        listener?.onError("Indication failed for ${indicateLabel ?: "value"}")
                    }
                }
            }

            override fun onCentralDigitalWrite(value: ByteArray) {
                val on = value.isNotEmpty() && value[0] != 0.toByte()
                listener?.onLog(true, "[CBAP] Digital ${if (on) "ON" else "OFF"} (${value.size} B)")
            }
        }

    suspend fun startAdv(deviceName: String = "CBAP"): Boolean {
        if (isRunning) {
            Timber.w("[PeripheralBleManager] Already running")
            return true
        }
        if (!CertificateStore.hasAllDefaults) {
            listener?.onLog(
                false,
                "[CBAP ERROR] Select default FACTORY, BATCH, DEVICE, and private key",
            )
            return false
        }
        if (!certManager.loadLocalMaterials(context)) {
            listener?.onError("Failed to load local certificates")
            return false
        }
        devicePrivateKey = loadDeviceKey()
        if (devicePrivateKey == null) {
            listener?.onError("Failed to load the device private key")
            return false
        }

        val peripheral = PeripheralBle(context)
        peripheral.gattListener = peripheralListener
        if (!peripheral.setupGattServer()) {
            listener?.onError("Failed to start GATT server")
            return false
        }
        if (!peripheral.startAdvertising(deviceName)) {
            listener?.onLog(true, "[CBAP WARN] Advertising failed")
        } else {
            listener?.onAdvertisingStarted()
            listener?.onLog(
                false,
                "[CBAP] Legacy connectable advertising. CBAP UUID is in the advertising data.",
            )
        }
        blePeripheral = peripheral
        isRunning = true
        return true
    }

    fun stopPeripheralBleManager() {
        cancelTimeout()
        runCatching { blePeripheral?.stopAdvertising() }
        runCatching { blePeripheral?.stopServer() }
        blePeripheral = null
        isRunning = false
        wipeConnectionSecrets()
        CBAPPlusECDH.wipe(devicePrivateKey)
        devicePrivateKey = null
        listener?.onLog(false, "[I] Peripheral stopped")
    }

    fun isRunning(): Boolean = isRunning

    fun pendingPasskey(address: String): Int? = passkeyFor?.takeIf { it.first == address }?.second

    fun onBonded(address: String) {
        if (passkeyFor?.first == address) passkeyFor = null
        sessionKeys?.wipe()
        sessionKeys = null
    }

    private fun indicateLocal(
        der: ByteArray?,
        characteristic: CBAPGattCharacteristic,
        label: String,
    ) {
        if (der == null) {
            listener?.onError("$label is not loaded")
            disconnectSoon()
            return
        }
        beginIndicate(der, characteristic.uuid, label)
    }

    private fun indicateLocalSession() {
        if (certManager.remoteBatchDer == null || certManager.remoteDeviceDer == null) {
            listener?.onError("session_key_server subscribed before both certificates arrived")
            disconnectSoon()
            return
        }
        val verified = certManager.verifyRemoteChain()
        listener?.onCertificateVerifyResult(verified)
        if (!verified) {
            listener?.onLog(false, "[CBAP] Remote certificate chain verification failed")
            disconnectSoon()
            return
        }
        listener?.onLog(false, "[CBAP] Remote certificate chain verified")
        val deviceKey = devicePrivateKey
        if (deviceKey == null) {
            listener?.onError("Device private key missing")
            disconnectSoon()
            return
        }
        val generated = CBAPPlusECDH.generateEphemeral()
        val signature = CBAPPlusECDH.signPublicKey(deviceKey, generated.uncompressed)
        if (signature == null) {
            CBAPPlusECDH.wipe(generated)
            listener?.onError("Failed to sign the ephemeral session key")
            disconnectSoon()
            return
        }
        ephemeral = generated
        val session = generated.uncompressed + signature
        beginIndicate(session, CBAPGattCharacteristic.session_key_server.uuid, "session_key_server")
        session.fill(0)
    }

    private fun finishRemoteSession(value: ByteArray): Int {
        if (value.size != CBAPFraming.SESSION_LENGTH) {
            listener?.onError("session_key_client is ${value.size} B, expected 129")
            disconnectSoon()
            return BluetoothGatt.GATT_INVALID_ATTRIBUTE_LENGTH
        }
        val publicKey = certManager.remoteDevicePubKey
        val local = ephemeral
        if (publicKey == null || local == null || !CBAPPlusECDH.verifySession(value, publicKey)) {
            listener?.onError("session_key_client signature verification failed")
            disconnectSoon()
            return BluetoothGatt.GATT_FAILURE
        }
        sessionKeys =
            CBAPPlusECDH.deriveSessionKeys(
                local.keyPair.private,
                value.copyOfRange(0, CBAPPlusECDH.PUBLIC_KEY_LENGTH),
            )
        CBAPPlusECDH.wipe(local)
        ephemeral = null
        if (sessionKeys == null) {
            listener?.onError("ECDH key derivation failed")
            disconnectSoon()
            return BluetoothGatt.GATT_FAILURE
        }
        listener?.onSessionVerified()
        listener?.onLog(false, "[CBAP] session_key_client signature verified")
        return GATT_SUCCESS
    }

    private fun indicatePairingParameters() {
        val keys = sessionKeys
        val device = activeDevice
        if (keys == null || device == null) {
            listener?.onError("pairing_parameters_server subscribed before the session keys were ready")
            disconnectSoon()
            return
        }
        val passkey = CBAPPlusPasskey.generatePasskey()
        passkeyFor = device.address to passkey
        listener?.onPasskeyReady(device, passkey)
        val ciphertext =
            CBAPPlusPasskey.encrypt(
                passkey,
                CBAPPlusPasskey.IO_KEYBOARD_DISPLAY,
                keys.aesKey,
                keys.nonce,
            )
        keys.wipe()
        sessionKeys = null
        cancelTimeout()
        listener?.onLog(
            false,
            "[CBAP] pairing_parameters_server plaintext io=${CBAPPlusPasskey.IO_KEYBOARD_DISPLAY}, ciphertext ${ciphertext.size} B",
        )
        beginIndicate(
            ciphertext,
            CBAPGattCharacteristic.pairing_parameters_server.uuid,
            "pairing_parameters_server",
        )
    }

    private fun beginIndicate(
        payload: ByteArray,
        uuid: UUID,
        label: String,
    ) {
        val mtu = blePeripheral?.currentMtu() ?: 23
        val frames = CBAPFraming.frame(payload, CBAPFraming.payloadLimit(mtu))
        val limit = CBAPFraming.attValueLimit(mtu)
        if (frames.isEmpty() || frames.any { it.size > limit }) {
            listener?.onError("$label does not fit in MTU $mtu")
            disconnectSoon()
            return
        }
        indicateQueue.clear()
        frames.forEach { indicateQueue.addLast(it) }
        indicateUuid = uuid
        indicateLabel = label
        inFlight = null
        indicateFailures = 0
        listener?.onLog(
            false,
            "[CBAP] $label indicate ${payload.size} B in ${frames.size} fragment(s), MTU=$mtu",
        )
        sendNextIndicate()
    }

    private fun sendNextIndicate() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { sendNextIndicate() }
            return
        }
        if (inFlight != null) return
        val uuid = indicateUuid ?: return
        if (indicateQueue.isEmpty()) {
            listener?.onLog(false, "[CBAP] ${indicateLabel ?: "indication"} complete")
            indicateUuid = null
            indicateLabel = null
            return
        }
        val chunk = indicateQueue.removeFirst()
        inFlight = chunk
        if (blePeripheral?.indicateCharacteristic(uuid, chunk) != true) {
            indicateQueue.addFirst(chunk)
            inFlight = null
            indicateFailures++
            if (indicateFailures <= 1) {
                mainHandler.post { sendNextIndicate() }
            } else {
                listener?.onError("Failed to send ${indicateLabel ?: "indication"}")
            }
        }
    }

    private fun acceptCertificate(
        kind: String,
        value: ByteArray,
        onComplete: (ByteArray) -> Unit,
    ): Int {
        if (certificateKind != kind) {
            certificateAssembler.reset()
            certificateKind = kind
        }
        return when (val result = certificateAssembler.accept(value)) {
            is AssembleResult.Invalid -> {
                listener?.onError("${kind}_cert_client: ${result.reason}")
                disconnectSoon()
                BluetoothGatt.GATT_INVALID_ATTRIBUTE_LENGTH
            }

            is AssembleResult.NeedMore -> {
                listener?.onLog(
                    false,
                    "[CBAP] ${kind}_cert_client fragment ${value.size} B, assembled ${result.assembled}",
                )
                GATT_SUCCESS
            }

            is AssembleResult.Complete -> {
                if (result.value.size > CBAPFraming.CERTIFICATE_MAX_SIZE) {
                    listener?.onError("${kind}_cert_client is ${result.value.size} B")
                    disconnectSoon()
                    BluetoothGatt.GATT_INVALID_ATTRIBUTE_LENGTH
                } else {
                    certificateKind = null
                    onComplete(result.value)
                    GATT_SUCCESS
                }
            }
        }
    }

    private fun clearStaleBondIfNeeded() {
        val device = activeDevice ?: return
        if (clearedStaleBond || device.bondState != BluetoothDevice.BOND_BONDED) return
        clearedStaleBond = true
        listener?.onLog(
            false,
            "[CBAP] Central started CBAP while this phone still has a bond. Removing the stale bond.",
        )
        BondCompat.remove(device)
    }

    private fun resetConnection() {
        cancelTimeout()
        certManager.resetState()
        certificateAssembler.reset()
        sessionAssembler.reset()
        certificateKind = null
        wipeConnectionSecrets()
        indicateQueue.clear()
        inFlight = null
        indicateUuid = null
        indicateLabel = null
        indicateFailures = 0
        clearedStaleBond = false
        passkeyFor = null
    }

    private fun wipeConnectionSecrets() {
        ephemeral?.let { CBAPPlusECDH.wipe(it) }
        ephemeral = null
        sessionKeys?.wipe()
        sessionKeys = null
    }

    private fun loadDeviceKey(): PrivateKey? {
        val item = CertificateStore.defaultDevicePrivateKey ?: return null
        val bytes = context.contentResolver.openInputStream(item.uri)?.use { it.readBytes() } ?: return null
        return CBAPPlusECDH.loadPrivateKey(bytes)
    }

    private fun armTimeout() {
        // Disabled: bonded reconnect was disconnecting after 30s with
        // "Procedure timed out after 30 s" while the link was still valid.
        // mainHandler.removeCallbacks(procedureTimeout)
        // mainHandler.postDelayed(procedureTimeout, 30_000)
    }

    private fun cancelTimeout() {
        mainHandler.removeCallbacks(procedureTimeout)
    }

    private fun disconnectSoon() {
        mainHandler.post { blePeripheral?.disconnectConnected() }
    }
}
