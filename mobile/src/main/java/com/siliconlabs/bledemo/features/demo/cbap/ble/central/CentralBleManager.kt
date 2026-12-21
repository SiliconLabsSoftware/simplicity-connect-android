package com.siliconlabs.bledemo.features.demo.cbap.ble.central

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothStatusCodes
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.siliconlabs.bledemo.features.demo.cbap.ble.cbap.AssembleResult
import com.siliconlabs.bledemo.features.demo.cbap.ble.cbap.CBAPFraming
import com.siliconlabs.bledemo.features.demo.cbap.ble.cbap.CBAPPlusCertificate
import com.siliconlabs.bledemo.features.demo.cbap.ble.cbap.CBAPPlusECDH
import com.siliconlabs.bledemo.features.demo.cbap.ble.cbap.CBAPPlusPasskey
import com.siliconlabs.bledemo.features.demo.cbap.ble.common.BluetoothService
import com.siliconlabs.bledemo.features.demo.cbap.ble.common.CBAPGattCharacteristic
import com.siliconlabs.bledemo.features.demo.cbap.ble.common.CBAPGattService
import com.siliconlabs.bledemo.features.demo.cbap.ble.common.ConnectedGatts
import com.siliconlabs.bledemo.features.demo.cbap.ble.common.TimeoutGattCallback
import com.siliconlabs.bledemo.features.demo.cbap.ble.utils.BLEUtils.setNotificationForCharacteristic
import com.siliconlabs.bledemo.features.demo.cbap.ble.utils.BondCompat
import com.siliconlabs.bledemo.features.demo.cbap.ble.utils.Notifications
import com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel.CertificateStore
import java.security.PrivateKey

/**
 * Central Full role.
 * Exchange batch and device certificates, session keys, then pairing parameters,
 * and only then pair. A bonded peer skips CBAP.
 *
 * Multi-connection: [BluetoothService] exposes a single GATT callback slot, so this
 * manager registers one demux that routes events to the matching per-MAC [Session].
 */
@SuppressLint("MissingPermission")
class CentralBleManager(
    private val context: android.content.Context,
) {
    private enum class Phase {
        IDLE,
        WAIT_MTU,
        DISCOVER,
        RECEIVE_BATCH,
        WRITE_BATCH,
        RECEIVE_DEVICE,
        WRITE_DEVICE,
        RECEIVE_SESSION,
        WRITE_SESSION,
        RECEIVE_PAIRING,
        PAIRING,
        BONDED_RECONNECT,
        DONE,
        FAILED,
    }

    private val sessions = mutableMapOf<String, Session>()

    /** Android bonds one peer at a time; queue the rest. */
    private var pairingInProgress: String? = null
    private val pairingWaiters = ArrayDeque<String>()
    var centralGattListener: CentralGattListener? = null

    private fun sessionFor(address: String?): Session? {
        if (address == null) return null
        return sessions.entries
            .firstOrNull {
                it.key.equals(address, ignoreCase = true)
            }?.value
    }

    /** Single callback registered on BluetoothService; fans out by peer address. */
    private val demuxCallback =
        object : TimeoutGattCallback() {
            override fun onTimeout() {
                sessions.values.filter { !it.linkUp }.forEach {
                    it.gattCallback.onTimeout()
                }
            }

            override fun onConnectionStateChange(
                gatt: BluetoothGatt,
                status: Int,
                newState: Int,
            ) {
                sessionFor(gatt.device.address)
                    ?.gattCallback
                    ?.onConnectionStateChange(gatt, status, newState)
            }

            override fun onServicesDiscovered(
                gatt: BluetoothGatt,
                status: Int,
            ) {
                sessionFor(gatt.device.address)
                    ?.gattCallback
                    ?.onServicesDiscovered(gatt, status)
            }

            override fun onCharacteristicWrite(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                sessionFor(gatt.device.address)
                    ?.gattCallback
                    ?.onCharacteristicWrite(gatt, characteristic, status)
            }

            override fun onDescriptorWrite(
                gatt: BluetoothGatt,
                descriptor: android.bluetooth.BluetoothGattDescriptor,
                status: Int,
            ) {
                sessionFor(gatt.device.address)
                    ?.gattCallback
                    ?.onDescriptorWrite(gatt, descriptor, status)
            }

            override fun onMtuChanged(
                gatt: BluetoothGatt,
                mtu: Int,
                status: Int,
            ) {
                sessionFor(gatt.device.address)
                    ?.gattCallback
                    ?.onMtuChanged(gatt, mtu, status)
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
            ) {
                sessionFor(gatt.device.address)
                    ?.gattCallback
                    ?.onCharacteristicChanged(gatt, characteristic, value)
            }

            @Deprecated("Deprecated in Java")
            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
            ) {
                sessionFor(gatt.device.address)
                    ?.gattCallback
                    ?.onCharacteristicChanged(gatt, characteristic)
            }
        }

    fun connect(device: BluetoothDevice): Boolean {
        val mac = device.address
        sessions.remove(mac)?.disconnect()
        releasePairing(mac)
        if (!CertificateStore.hasAllDefaults) {
            centralGattListener?.onLog(
                false,
                "[CBAP ERROR] Missing defaults: ${CertificateStore.missingDefaultsDescription}",
            )
            return false
        }
        val session = Session(context, device, centralGattListener)
        sessions[mac] = session
        centralGattListener?.onConnected(device)
        session.bindAndAttach()
        return true
    }

    fun disconnect(macAddress: String? = null) {
        if (macAddress == null) {
            sessions.values.forEach { it.disconnect() }
            sessions.clear()
            pairingInProgress = null
            pairingWaiters.clear()
            return
        }
        releasePairing(macAddress)
        sessions.remove(macAddress)?.disconnect()
    }

    private fun enqueuePairing(mac: String) {
        if (pairingInProgress == null || pairingInProgress == mac) {
            pairingInProgress = mac
            sessions[mac]?.performCreateBond()
            return
        }
        if (!pairingWaiters.contains(mac)) {
            pairingWaiters.add(mac)
            sessions[mac]?.logPublic("Pairing queued behind $pairingInProgress")
        }
    }

    private fun releasePairing(mac: String) {
        pairingWaiters.removeAll { it == mac }
        if (pairingInProgress != mac) return
        pairingInProgress = null
        while (pairingWaiters.isNotEmpty()) {
            val next = pairingWaiters.removeFirst()
            val session = sessions[next] ?: continue
            if (session.isAwaitingPairing()) {
                pairingInProgress = next
                session.performCreateBond()
                return
            }
        }
    }

    /** Disconnect one connected peer on user request; the session is dropped afterwards. */
    fun disconnectByUser(macAddress: String) {
        val session = sessions[macAddress]
        if (session == null) {
            centralGattListener?.onDisconnected(
                android.bluetooth.BluetoothAdapter
                    .getDefaultAdapter()
                    .getRemoteDevice(macAddress),
            )
            return
        }
        session.disconnectByUser()
    }

    fun setDeviceDigital(
        macAddress: String,
        state: Byte,
    ) {
        sessions[macAddress]?.writeUserDigital(state)
            ?: centralGattListener?.onLog(false, "[ERROR] No session for $macAddress")
    }

    fun pendingPasskey(address: String): Int? = sessions[address]?.pendingPasskey

    fun onBondState(
        address: String,
        bonded: Boolean,
    ) {
        sessions[address]?.onBondState(bonded)
    }

    private inner class Session(
        private val context: android.content.Context,
        private val device: BluetoothDevice,
        private val listener: CentralGattListener?,
    ) {
        private var bluetoothGatt: BluetoothGatt? = null
        private var bluetoothService: BluetoothService? = null
        private lateinit var binding: BluetoothService.Binding
        private val certManager = CBAPPlusCertificate()
        var linkUp: Boolean = false
            private set
        private val assembler = CBAPFraming.Assembler(CBAPFraming.CERTIFICATE_MAX_SIZE)
        private val mainHandler = Handler(Looper.getMainLooper())
        private var phase = Phase.IDLE
        private var attMtu = 23
        private var payloadLimit = CBAPFraming.payloadLimit(23)
        private var mtuRetries = 0
        private var ignoreStoredBond = false
        private var staleRecoveryUsed = false
        private var reconnectScheduled = false
        private var pairingStarted = false
        private var protocolDigital = false
        private var digitalAccepted = false
        private var digitalAttempts = 0
        private var probedAfterBondNone = false
        private var pendingCccd: CBAPGattCharacteristic? = null
        private val outbound = ArrayDeque<ByteArray>()
        private var outboundTarget: CBAPGattCharacteristic? = null
        private var outboundIndex = 0
        private var outboundTotal = 0
        private var writing = false
        private var devicePrivateKey: PrivateKey? = null
        private var sessionKeys: CBAPPlusECDH.SessionKeys? = null
        var pendingPasskey: Int? = null
            private set

        private val procedureTimeout =
            Runnable {
                if (phase != Phase.DONE && phase != Phase.FAILED && phase != Phase.PAIRING) {
                    fail(bluetoothGatt, "Procedure timed out after 30 s")
                }
            }
        private val pairingTimeout =
            Runnable {
                if (phase == Phase.PAIRING && !digitalAccepted) {
                    fail(bluetoothGatt, "Pairing timed out")
                }
            }

        private fun isMine(gatt: BluetoothGatt): Boolean = gatt.device.address.equals(device.address, ignoreCase = true)

        val gattCallback =
            object : TimeoutGattCallback() {
                override fun onTimeout() {
                    listener?.onError("BLE operation timed out")
                }

                override fun onConnectionStateChange(
                    gatt: BluetoothGatt,
                    status: Int,
                    newState: Int,
                ) {
                    if (!isMine(gatt)) return
                    when (newState) {
                        BluetoothGatt.STATE_CONNECTED -> {
                            if (status == BluetoothGatt.GATT_SUCCESS &&
                                (phase == Phase.IDLE || phase == Phase.FAILED)
                            ) {
                                listener?.onConnected(gatt.device)
                                beginAfterConnect(gatt)
                            }
                        }

                        BluetoothGatt.STATE_DISCONNECTED -> {
                            handleDisconnect(status)
                        }
                    }
                }

                override fun onMtuChanged(
                    gatt: BluetoothGatt,
                    mtu: Int,
                    status: Int,
                ) {
                    if (!isMine(gatt) || phase != Phase.WAIT_MTU) return
                    if (status == BluetoothGatt.GATT_SUCCESS && mtu < 64 && mtuRetries < 1) {
                        mtuRetries++
                        log("MTU $mtu is still the default. Requesting 517 again.")
                        gatt.requestMtu(REQUESTED_MTU)
                        return
                    }
                    attMtu = if (status == BluetoothGatt.GATT_SUCCESS) mtu else 23
                    payloadLimit = CBAPFraming.payloadLimit(attMtu)
                    log("MTU=$attMtu status=$status, fragment payload=$payloadLimit")
                    phase = Phase.DISCOVER
                    log("Discovering services")
                    gatt.discoverServices()
                }

                override fun onServicesDiscovered(
                    gatt: BluetoothGatt,
                    status: Int,
                ) {
                    if (!isMine(gatt) || phase != Phase.DISCOVER) return
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        fail(gatt, "Service discovery failed: $status")
                        return
                    }
                    bluetoothGatt = gatt
                    listener?.onServicesDiscovered(gatt)
                    val cbap = gatt.getService(CBAPGattService.Cbap.number)
                    if (cbap == null) {
                        fail(gatt, "CBAP service not found")
                        return
                    }
                    val missing = REQUIRED.filter { cbap.getCharacteristic(it.uuid) == null }
                    if (missing.isNotEmpty()) {
                        fail(gatt, "Missing ${missing.joinToString { it.name }}")
                        return
                    }
                    if (!certManager.loadLocalMaterials(context)) {
                        fail(gatt, "Load FACTORY/BATCH/DEVICE defaults failed")
                        return
                    }
                    devicePrivateKey = loadDeviceKey()
                    if (devicePrivateKey == null) {
                        fail(gatt, "Device private key missing")
                        return
                    }
                    if (!ignoreStoredBond && device.bondState == BluetoothDevice.BOND_BONDED) {
                        log("Already bonded with ${device.address}. Skipping CBAP.")
                        phase = Phase.BONDED_RECONNECT
                        writeProtocolDigital(gatt)
                        return
                    }
                    log("GATT discovery complete. Starting certificate exchange.")
                    phase = Phase.RECEIVE_BATCH
                    subscribe(gatt, CBAPGattCharacteristic.BatchCertServer)
                }

                override fun onDescriptorWrite(
                    gatt: BluetoothGatt,
                    descriptor: android.bluetooth.BluetoothGattDescriptor,
                    status: Int,
                ) {
                    if (!isMine(gatt)) return
                    val expected = pendingCccd ?: return
                    if (descriptor.characteristic.uuid != expected.uuid) return
                    pendingCccd = null
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        fail(gatt, "CCCD write failed for ${expected.name} status=$status")
                    } else {
                        log("Indications enabled on ${expected.name}")
                    }
                }

                override fun onCharacteristicWrite(
                    gatt: BluetoothGatt,
                    characteristic: BluetoothGattCharacteristic,
                    status: Int,
                ) {
                    if (!isMine(gatt)) return
                    if (characteristic.uuid == CBAPGattCharacteristic.Digital.uuid) {
                        if (protocolDigital) {
                            onDigitalStatus(gatt, status)
                        } else {
                            log("Digital write status=$status")
                        }
                        return
                    }
                    if (!writing) return
                    writing = false
                    val target = outboundTarget
                    if (target == null || characteristic.uuid != target.uuid) return
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        when (status) {
                            ATT_INSUFFICIENT_AUTHORIZATION -> {
                                outbound.clear()
                                if (device.bondState == BluetoothDevice.BOND_BONDED) {
                                    log("${target.name} status 0x08 Insufficient Authorization. Treating this as a bonded reconnect.")
                                    phase = Phase.BONDED_RECONNECT
                                    writeProtocolDigital(gatt)
                                } else {
                                    fail(gatt, "${target.name} status 0x08 Insufficient Authorization (not bonded)")
                                }
                            }

                            ATT_WRITE_REQUEST_REJECTED -> {
                                fail(gatt, "${target.name} status 0xFC Write Request Rejected (out of order)")
                            }

                            ATT_REQUEST_NOT_SUPPORTED -> {
                                fail(gatt, "${target.name} status 0x06 Request Not Supported (prepared or long write)")
                            }

                            else -> {
                                fail(gatt, "${target.name} write failed status=$status")
                            }
                        }
                        return
                    }
                    log("${target.name} fragment $outboundIndex/$outboundTotal acknowledged")
                    sendNext(gatt)
                }

                override fun onCharacteristicChanged(
                    gatt: BluetoothGatt,
                    characteristic: BluetoothGattCharacteristic,
                    value: ByteArray,
                ) {
                    if (!isMine(gatt)) return
                    handleIncoming(gatt, characteristic, value)
                }

                @Deprecated("Deprecated in Java")
                override fun onCharacteristicChanged(
                    gatt: BluetoothGatt,
                    characteristic: BluetoothGattCharacteristic,
                ) {
                    if (!isMine(gatt)) return
                    val value = characteristic.value ?: return
                    handleIncoming(gatt, characteristic, value)
                }
            }

        fun bindAndAttach() {
            binding =
                object : BluetoothService.Binding(context) {
                    override fun onBound(service: BluetoothService?) {
                        if (service == null) {
                            listener?.onError("Bluetooth service unavailable")
                            return
                        }
                        bluetoothService = service
                        // Demux is shared; re-register so this manager owns the service slot.
                        service.registerGattCallback(false, demuxCallback)
                        val existing = ConnectedGatts.getByAddress(device.address)
                        if (existing != null && service.isGattConnected(device.address)) {
                            bluetoothGatt = existing
                            beginAfterConnect(existing)
                            return
                        }
                        // Own the connect when the picker only handed off the device.
                        val started = service.connectGatt(device, false)
                        if (!started) {
                            listener?.onError("Failed to start GATT connection")
                        } else {
                            listener?.onLog(false, "[CBAP] Connecting to ${device.address}")
                        }
                    }
                }
            binding.bind()
        }

        fun disconnect() {
            cancelTimers()
            mainHandler.removeCallbacks(forceDisconnectNotify)
            releasePairing(device.address)
            bluetoothGatt?.disconnect()
        }

        fun isAwaitingPairing(): Boolean = phase == Phase.PAIRING && !digitalAccepted

        fun logPublic(message: String) = log(message)

        fun performCreateBond() {
            pairingStarted = true
            when (device.bondState) {
                BluetoothDevice.BOND_BONDED -> {
                    log("Link is already bonded. Writing Digital.")
                    writeProtocolDigital(bluetoothGatt ?: return)
                    releasePairing(device.address)
                }

                BluetoothDevice.BOND_BONDING -> {
                    log("Pairing is already in progress. Waiting for the Security Request result.")
                }

                else -> {
                    val started = device.createBond()
                    log("createBond returned $started")
                    if (!started) {
                        releasePairing(device.address)
                        fail(bluetoothGatt, "createBond returned false")
                    }
                }
            }
        }

        /** User-requested disconnect (context menu). */
        fun disconnectByUser() {
            disconnect()
            if (bluetoothGatt == null) bluetoothService?.disconnectGatt(device.address)
            // If the stack never reports STATE_DISCONNECTED (link not up yet, or gatt gone),
            // make sure the UI still drops the peer so it can be scanned / advertised again.
            mainHandler.removeCallbacks(forceDisconnectNotify)
            mainHandler.postDelayed(forceDisconnectNotify, FORCE_DISCONNECT_NOTIFY_MS)
        }

        private val forceDisconnectNotify =
            Runnable {
                linkUp = false
                cleanup()
                listener?.onDisconnected(device)
            }

        fun writeUserDigital(state: Byte) {
            protocolDigital = false
            val gatt = bluetoothGatt ?: return
            writeAtt(gatt, CBAPGattService.AutomationIO, CBAPGattCharacteristic.Digital, byteArrayOf(state))
        }

        fun onBondState(bonded: Boolean) {
            if (bonded) {
                pendingPasskey = null
                log("Bonded with ${device.address}")
                releasePairing(device.address)
                writeProtocolDigital(bluetoothGatt ?: return)
                return
            }
            if (reconnectScheduled) return
            if (pairingStarted && phase == Phase.PAIRING && !probedAfterBondNone && !digitalAccepted) {
                probedAfterBondNone = true
                releasePairing(device.address)
                log("Bond state is NONE after pairing. Probing Digital (EFR bonding may be off).")
                writeProtocolDigital(bluetoothGatt ?: return)
            }
        }

        private fun beginAfterConnect(gatt: BluetoothGatt) {
            if (phase != Phase.IDLE && phase != Phase.FAILED) return
            linkUp = true
            bluetoothGatt = gatt
            certManager.resetState()
            wipeSecrets()
            assembler.reset()
            outbound.clear()
            writing = false
            digitalAccepted = false
            digitalAttempts = 0
            protocolDigital = false
            pairingStarted = false
            probedAfterBondNone = false
            mtuRetries = 0
            pendingCccd = null
            phase = Phase.WAIT_MTU
            armProcedureTimeout()
            log("Connected. requestMtu($REQUESTED_MTU)")
            gatt.requestMtu(REQUESTED_MTU)
        }

        private fun handleDisconnect(status: Int) {
            if (!linkUp && phase == Phase.IDLE) return
            mainHandler.removeCallbacks(forceDisconnectNotify)
            val recover =
                phase == Phase.BONDED_RECONNECT && !digitalAccepted &&
                    !staleRecoveryUsed && status in STALE_BOND_STATUSES
            linkUp = false
            releasePairing(device.address)
            cleanup()
            listener?.onDisconnected(device)
            if (recover) recoverStaleBond(status)
        }

        private fun recoverStaleBond(status: Int) {
            staleRecoveryUsed = true
            ignoreStoredBond = true
            log("Encryption failed with status=$status. Removing the stale bond and running CBAP.")
            BondCompat.remove(device)
            if (reconnectScheduled) return
            reconnectScheduled = true
            mainHandler.postDelayed({
                reconnectScheduled = false
                log("Reconnecting to run CBAP")
                bluetoothService?.registerGattCallback(false, demuxCallback)
                val started = bluetoothService?.connectGatt(device, false) == true
                if (!started) listener?.onError("Reconnect after bond removal failed")
            }, 800)
        }

        private fun subscribe(
            gatt: BluetoothGatt,
            target: CBAPGattCharacteristic,
        ) {
            assembler.reset()
            pendingCccd = target
            log("Enable indications on ${target.name}")
            val ok =
                setNotificationForCharacteristic(
                    gatt,
                    CBAPGattService.Cbap,
                    target,
                    Notifications.INDICATE,
                )
            if (!ok) fail(gatt, "Failed to enable indications on ${target.name}")
        }

        private fun handleIncoming(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            val expected =
                when (phase) {
                    Phase.RECEIVE_BATCH -> CBAPGattCharacteristic.BatchCertServer
                    Phase.RECEIVE_DEVICE -> CBAPGattCharacteristic.DeviceCertServer
                    Phase.RECEIVE_SESSION -> CBAPGattCharacteristic.session_key_server
                    Phase.RECEIVE_PAIRING -> CBAPGattCharacteristic.pairing_parameters_server
                    else -> null
                } ?: return
            if (characteristic.uuid != expected.uuid) {
                log("Ignoring ${value.size} B on ${characteristic.uuid} during $phase")
                return
            }
            when (val result = assembler.accept(value)) {
                is AssembleResult.Invalid -> {
                    fail(gatt, "${expected.name}: ${result.reason}")
                }

                is AssembleResult.NeedMore -> {
                    log("${expected.name} fragment ${value.size} B, assembled ${result.assembled}")
                }

                is AssembleResult.Complete -> {
                    log("${expected.name} complete ${result.value.size} B")
                    onValueComplete(gatt, expected, result.value)
                }
            }
        }

        private fun onValueComplete(
            gatt: BluetoothGatt,
            source: CBAPGattCharacteristic,
            value: ByteArray,
        ) {
            when (source) {
                CBAPGattCharacteristic.BatchCertServer -> {
                    if (!acceptCertificate(value)) {
                        fail(gatt, "batch_cert_server is ${value.size} B")
                        return
                    }
                    certManager.storeRemoteBatch(value)
                    listener?.onCertificateReceived("batch", value.size)
                    val local = certManager.localBatchDer
                    if (local == null) {
                        fail(gatt, "Local batch certificate missing")
                        return
                    }
                    phase = Phase.WRITE_BATCH
                    startOutbound(gatt, CBAPGattCharacteristic.BatchCertClient, local)
                }

                CBAPGattCharacteristic.DeviceCertServer -> {
                    if (!acceptCertificate(value)) {
                        fail(gatt, "device_cert_server is ${value.size} B")
                        return
                    }
                    certManager.storeRemoteDevice(value)
                    listener?.onCertificateReceived("device", value.size)
                    val local = certManager.localDeviceDer
                    if (local == null) {
                        fail(gatt, "Local device certificate missing")
                        return
                    }
                    phase = Phase.WRITE_DEVICE
                    startOutbound(gatt, CBAPGattCharacteristic.DeviceCertClient, local)
                }

                CBAPGattCharacteristic.session_key_server -> {
                    onRemoteSession(gatt, value)
                }

                CBAPGattCharacteristic.pairing_parameters_server -> {
                    onPairingParameters(gatt, value)
                }

                else -> {
                    Unit
                }
            }
        }

        private fun onRemoteSession(
            gatt: BluetoothGatt,
            value: ByteArray,
        ) {
            if (value.size != CBAPFraming.SESSION_LENGTH) {
                fail(gatt, "session_key_server is ${value.size} B, expected ${CBAPFraming.SESSION_LENGTH}")
                return
            }
            val publicKey = certManager.remoteDevicePubKey
            if (publicKey == null || !CBAPPlusECDH.verifySession(value, publicKey)) {
                fail(gatt, "session_key_server signature verification failed")
                return
            }
            listener?.onSessionVerified()
            log("session_key_server signature verified")
            val deviceKey = devicePrivateKey
            if (deviceKey == null) {
                fail(gatt, "Device private key missing")
                return
            }
            val ephemeral = CBAPPlusECDH.generateEphemeral()
            val signature = CBAPPlusECDH.signPublicKey(deviceKey, ephemeral.uncompressed)
            if (signature == null) {
                CBAPPlusECDH.wipe(ephemeral)
                fail(gatt, "Failed to sign the ephemeral session key")
                return
            }
            val ours = ephemeral.uncompressed + signature
            sessionKeys =
                CBAPPlusECDH.deriveSessionKeys(
                    ephemeral.keyPair.private,
                    value.copyOfRange(0, CBAPPlusECDH.PUBLIC_KEY_LENGTH),
                )
            CBAPPlusECDH.wipe(ephemeral)
            if (sessionKeys == null || ours.size != CBAPFraming.SESSION_LENGTH) {
                ours.fill(0)
                fail(gatt, "ECDH key derivation failed")
                return
            }
            phase = Phase.WRITE_SESSION
            startOutbound(gatt, CBAPGattCharacteristic.session_key_client, ours)
            ours.fill(0)
        }

        private fun onPairingParameters(
            gatt: BluetoothGatt,
            value: ByteArray,
        ) {
            if (value.size != CBAPFraming.PAIRING_PARAMETERS_LENGTH) {
                fail(gatt, "pairing_parameters_server is ${value.size} B, expected 21")
                return
            }
            val keys = sessionKeys
            if (keys == null) {
                fail(gatt, "Session keys are missing")
                return
            }
            val plain = CBAPPlusPasskey.decrypt(value, keys.aesKey, keys.nonce)
            keys.wipe()
            sessionKeys = null
            if (plain == null) {
                fail(gatt, "pairing_parameters_server authentication failed")
                return
            }
            if (plain.passkey !in 0 until CBAPPlusPasskey.PASSKEY_LIMIT ||
                plain.ioCapability != CBAPPlusPasskey.IO_DISPLAY_ONLY
            ) {
                fail(
                    gatt,
                    "Rejected pairing parameters passkey=${plain.passkey} io=${plain.ioCapability}",
                )
                return
            }
            pendingPasskey = plain.passkey
            listener?.onPasskeyReady(device, plain.passkey)
            log("pairing_parameters_server decrypted, io=${plain.ioCapability}")
            phase = Phase.PAIRING
            mainHandler.removeCallbacks(procedureTimeout)
            mainHandler.postDelayed(pairingTimeout, PROCEDURE_TIMEOUT_MS)
            mainHandler.post { startPairing() }
        }

        private fun startPairing() {
            enqueuePairing(device.address)
        }

        private fun startOutbound(
            gatt: BluetoothGatt,
            target: CBAPGattCharacteristic,
            payload: ByteArray,
        ) {
            val frames = CBAPFraming.frame(payload, payloadLimit)
            val limit = CBAPFraming.attValueLimit(attMtu)
            if (frames.isEmpty() || frames.any { it.size > limit }) {
                fail(gatt, "${target.name} does not fit in ATT MTU $attMtu")
                return
            }
            outbound.clear()
            frames.forEach { outbound.addLast(it) }
            outboundTarget = target
            outboundIndex = 0
            outboundTotal = frames.size
            writing = false
            log("${target.name} write ${payload.size} B in ${frames.size} fragment(s)")
            sendNext(gatt)
        }

        private fun sendNext(gatt: BluetoothGatt) {
            if (writing) return
            val target = outboundTarget ?: return
            if (outbound.isEmpty()) {
                onOutboundComplete(gatt, target)
                return
            }
            val chunk = outbound.removeFirst()
            outboundIndex++
            val characteristic =
                gatt
                    .getService(CBAPGattService.Cbap.number)
                    ?.getCharacteristic(target.uuid)
            if (characteristic == null) {
                fail(gatt, "Missing ${target.name}")
                return
            }
            writing = true
            log("${target.name} fragment $outboundIndex/$outboundTotal, ${chunk.size} B")
            if (!writeAtt(gatt, characteristic, chunk)) {
                writing = false
                fail(gatt, "${target.name} write was not started")
            }
        }

        private fun onOutboundComplete(
            gatt: BluetoothGatt,
            target: CBAPGattCharacteristic,
        ) {
            when (target) {
                CBAPGattCharacteristic.BatchCertClient -> {
                    log("batch_cert_client write complete")
                    phase = Phase.RECEIVE_DEVICE
                    subscribe(gatt, CBAPGattCharacteristic.DeviceCertServer)
                }

                CBAPGattCharacteristic.DeviceCertClient -> {
                    log("device_cert_client write complete")
                    val verified = certManager.verifyRemoteChain()
                    listener?.onCertificateVerifyResult(verified)
                    if (!verified) {
                        fail(gatt, "Remote certificate chain verification failed")
                        return
                    }
                    log("Remote certificate chain verified")
                    phase = Phase.RECEIVE_SESSION
                    subscribe(gatt, CBAPGattCharacteristic.session_key_server)
                }

                CBAPGattCharacteristic.session_key_client -> {
                    log("session_key_client write complete")
                    phase = Phase.RECEIVE_PAIRING
                    subscribe(gatt, CBAPGattCharacteristic.pairing_parameters_server)
                }

                else -> {
                    Unit
                }
            }
        }

        private fun writeProtocolDigital(gatt: BluetoothGatt) {
            protocolDigital = true
            digitalAttempts++
            log("Writing Digital 0x01")
            val ok =
                writeAtt(
                    gatt,
                    CBAPGattService.AutomationIO,
                    CBAPGattCharacteristic.Digital,
                    byteArrayOf(0x01),
                )
            if (!ok) log("Digital characteristic is not available")
        }

        private fun onDigitalStatus(
            gatt: BluetoothGatt,
            status: Int,
        ) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                digitalAccepted = true
                protocolDigital = false
                pendingPasskey = null
                cancelTimers()
                wipeSecrets()
                phase = Phase.DONE
                releasePairing(device.address)
                log("Digital write accepted. Link is authenticated.")
                listener?.onAuthenticated(device)
                return
            }
            log("Digital write status=$status")
            val waitingForLink = phase == Phase.BONDED_RECONNECT || phase == Phase.PAIRING
            if (waitingForLink && digitalAttempts < 3 && status in AUTH_PENDING_STATUSES) {
                mainHandler.postDelayed({
                    if (!digitalAccepted && (phase == Phase.BONDED_RECONNECT || phase == Phase.PAIRING)) {
                        writeProtocolDigital(gatt)
                    }
                }, 400)
                return
            }
            if (phase == Phase.BONDED_RECONNECT && !staleRecoveryUsed) {
                gatt.disconnect()
                return
            }
            listener?.onError("Digital write failed: status=$status")
        }

        private fun writeAtt(
            gatt: BluetoothGatt,
            service: CBAPGattService,
            target: CBAPGattCharacteristic,
            value: ByteArray,
        ): Boolean {
            val characteristic =
                gatt.getService(service.number)?.getCharacteristic(target.uuid)
                    ?: return false
            return writeAtt(gatt, characteristic, value)
        }

        private fun writeAtt(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ): Boolean {
            if (value.size > CBAPFraming.attValueLimit(attMtu)) return false
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeCharacteristic(
                    characteristic,
                    value,
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT,
                ) == BluetoothStatusCodes.SUCCESS
            } else {
                characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                characteristic.value = value
                gatt.writeCharacteristic(characteristic)
            }
        }

        private fun acceptCertificate(value: ByteArray): Boolean = value.isNotEmpty() && value.size <= CBAPFraming.CERTIFICATE_MAX_SIZE

        private fun loadDeviceKey(): PrivateKey? {
            val item = CertificateStore.defaultDevicePrivateKey ?: return null
            val bytes =
                context.contentResolver.openInputStream(item.uri)?.use { it.readBytes() }
                    ?: return null
            return CBAPPlusECDH.loadPrivateKey(bytes)
        }

        private fun armProcedureTimeout() {
            // Disabled: bonded reconnect was disconnecting after 30s with
            // "Procedure timed out after 30 s" while the link was still valid.
            // mainHandler.removeCallbacks(procedureTimeout)
            // mainHandler.postDelayed(procedureTimeout, PROCEDURE_TIMEOUT_MS)
        }

        private fun cancelTimers() {
            mainHandler.removeCallbacks(procedureTimeout)
            mainHandler.removeCallbacks(pairingTimeout)
        }

        private fun wipeSecrets() {
            sessionKeys?.wipe()
            sessionKeys = null
            CBAPPlusECDH.wipe(devicePrivateKey)
            devicePrivateKey = null
            pendingPasskey = null
        }

        private fun cleanup() {
            cancelTimers()
            wipeSecrets()
            assembler.reset()
            outbound.clear()
            writing = false
            pendingCccd = null
            certManager.resetState()
            phase = Phase.IDLE
        }

        private fun fail(
            gatt: BluetoothGatt?,
            message: String,
        ) {
            if (phase == Phase.FAILED) return
            phase = Phase.FAILED
            cancelTimers()
            wipeSecrets()
            releasePairing(device.address)
            listener?.onError(message)
            gatt?.disconnect()
        }

        private fun log(message: String) {
            listener?.onLog(false, "[CBAP] $message")
        }
    }

    companion object {
        private const val REQUESTED_MTU = 517
        private const val PROCEDURE_TIMEOUT_MS = 30_000L
        private const val FORCE_DISCONNECT_NOTIFY_MS = 1_500L
        private const val ATT_REQUEST_NOT_SUPPORTED = 0x06
        private const val ATT_INSUFFICIENT_AUTHORIZATION = 0x08
        private const val ATT_WRITE_REQUEST_REJECTED = 0xFC
        private val AUTH_PENDING_STATUSES = setOf(5, 8, 15)
        private val STALE_BOND_STATUSES = setOf(5, 6, 8, 19, 22)
        private val REQUIRED =
            listOf(
                CBAPGattCharacteristic.BatchCertServer,
                CBAPGattCharacteristic.BatchCertClient,
                CBAPGattCharacteristic.DeviceCertServer,
                CBAPGattCharacteristic.DeviceCertClient,
                CBAPGattCharacteristic.session_key_server,
                CBAPGattCharacteristic.session_key_client,
                CBAPGattCharacteristic.pairing_parameters_server,
            )
    }
}
