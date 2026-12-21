package com.siliconlabs.bledemo.features.demo.cbap.ble.peripheral

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattCharacteristic.PERMISSION_READ
import android.bluetooth.BluetoothGattCharacteristic.PERMISSION_WRITE
import android.bluetooth.BluetoothGattCharacteristic.PERMISSION_WRITE_ENCRYPTED_MITM
import android.bluetooth.BluetoothGattCharacteristic.PROPERTY_INDICATE
import android.bluetooth.BluetoothGattCharacteristic.PROPERTY_READ
import android.bluetooth.BluetoothGattCharacteristic.PROPERTY_WRITE
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import androidx.annotation.RequiresPermission
import androidx.core.content.ContextCompat
import com.siliconlabs.bledemo.features.demo.cbap.ble.common.CBAPGattCharacteristic
import com.siliconlabs.bledemo.features.demo.cbap.ble.common.CBAPGattService
import com.siliconlabs.bledemo.features.demo.cbap.ble.utils.BLEUtils.supportsIndicate
import com.siliconlabs.bledemo.features.demo.cbap.ble.utils.BLEUtils.supportsNotify
import com.siliconlabs.bledemo.features.demo.cbap.ble.utils.GattStatus
import com.siliconlabs.bledemo.features.demo.cbap.ble.utils.StringUtils.asHexString
import com.siliconlabs.bledemo.features.demo.cbap.ble.utils.StringUtils.nonnullOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import java.util.Objects
import java.util.UUID

/** GATT server and legacy advertising for a CBAP+ peripheral. */
class PeripheralBle(
    private val context: Context,
) {
    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private val bluetoothAdapter = bluetoothManager.adapter
    private var gattServer: BluetoothGattServer? = null
    private var advertiser: BluetoothLeAdvertiser? = null
    private var connectedDevices: BluetoothDevice? = null
    private var advertiseCallback: AdvertiseCallback? = null
    private var isAdvertising = false
    private val indicateChars = mutableMapOf<UUID, BluetoothGattCharacteristic>()

    @Volatile
    private var attMtu = 23
    private var serviceAdded: CompletableDeferred<Int>? = null

    private val cbapServiceUuid: UUID = CBAPGattService.Cbap.number
    private val automationIOServiceUuid: UUID = CBAPGattService.AutomationIO.number
    private val enabledIndications = mutableMapOf<UUID, MutableSet<BluetoothDevice>>()
    private val writeLongDescriptorTemporaryBytes = HashMap<BluetoothGattDescriptor, ByteArray>()
    private val mainHandler = Handler(Looper.getMainLooper())

    companion object {
        val CCC_DESCRIPTOR_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }

    var gattListener: PeripheralGattListener? = null

    fun currentMtu(): Int = attMtu

    private val gattCallback =
        object : BluetoothGattServerCallback() {
            @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
            override fun onConnectionStateChange(
                device: BluetoothDevice,
                status: Int,
                newState: Int,
            ) {
                Timber.i("[Peripheral] Connection state: ${device.address} status=$status newState=$newState")
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    connectedDevices = device
                    attMtu = 23
                    gattServer?.connect(device, false)
                    gattListener?.onConnectionStatusChanged(true, device)
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    if (connectedDevices?.address == device.address) connectedDevices = null
                    enabledIndications.values.forEach { it.remove(device) }
                    gattListener?.onConnectionStatusChanged(false, device)
                }
            }

            override fun onServiceAdded(
                status: Int,
                service: BluetoothGattService,
            ) {
                Timber.i("[Peripheral] Service added: ${service.uuid} status=$status")
                serviceAdded?.complete(status)
            }

            override fun onMtuChanged(
                device: BluetoothDevice,
                mtu: Int,
            ) {
                attMtu = mtu
                Timber.i("[Peripheral] MTU=$mtu indication limit=${mtu - 3}")
                gattListener?.onMtuChanged(mtu)
            }

            @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
            override fun onCharacteristicReadRequest(
                device: BluetoothDevice,
                requestId: Int,
                offset: Int,
                characteristic: BluetoothGattCharacteristic,
            ) {
                if (characteristic.uuid != CBAPGattCharacteristic.Digital.uuid) {
                    gattServer?.sendResponse(
                        device,
                        requestId,
                        BluetoothGatt.GATT_READ_NOT_PERMITTED,
                        offset,
                        null,
                    )
                    return
                }
                val value = byteArrayOf(0x00)
                if (offset > value.size) {
                    gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_INVALID_OFFSET, offset, null)
                    return
                }
                gattServer?.sendResponse(
                    device,
                    requestId,
                    BluetoothGatt.GATT_SUCCESS,
                    offset,
                    value.copyOfRange(offset, value.size),
                )
            }

            @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
            override fun onCharacteristicWriteRequest(
                device: BluetoothDevice,
                requestId: Int,
                characteristic: BluetoothGattCharacteristic,
                preparedWrite: Boolean,
                responseNeeded: Boolean,
                offset: Int,
                value: ByteArray,
            ) {
                if (preparedWrite || offset != 0) {
                    Timber.w("[Peripheral] Rejecting prepared or offset write on ${characteristic.uuid}")
                    if (responseNeeded) {
                        gattServer?.sendResponse(
                            device,
                            requestId,
                            BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED,
                            offset,
                            null,
                        )
                    }
                    return
                }
                val status =
                    when (characteristic.uuid) {
                        CBAPGattCharacteristic.BatchCertClient.uuid -> {
                            gattListener?.onBatchCertClientWritten(value) ?: BluetoothGatt.GATT_FAILURE
                        }

                        CBAPGattCharacteristic.DeviceCertClient.uuid -> {
                            gattListener?.onDeviceCertClientWritten(value) ?: BluetoothGatt.GATT_FAILURE
                        }

                        CBAPGattCharacteristic.session_key_client.uuid -> {
                            gattListener?.onSessionKeyClientWritten(value) ?: BluetoothGatt.GATT_FAILURE
                        }

                        CBAPGattCharacteristic.Digital.uuid -> {
                            gattListener?.onCentralDigitalWrite(value)
                            BluetoothGatt.GATT_SUCCESS
                        }

                        else -> {
                            BluetoothGatt.GATT_FAILURE
                        }
                    }
                if (responseNeeded) {
                    gattServer?.sendResponse(device, requestId, status, offset, null)
                }
            }

            @SuppressLint("BinaryOperationInTimber")
            @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
            override fun onDescriptorWriteRequest(
                device: BluetoothDevice,
                requestId: Int,
                descriptor: BluetoothGattDescriptor,
                preparedWrite: Boolean,
                responseNeeded: Boolean,
                offset: Int,
                value: ByteArray,
            ) {
                val safeValue = nonnullOf(value)
                val characteristic =
                    Objects.requireNonNull(
                        descriptor.characteristic,
                        "Descriptor does not have characteristic",
                    )
                Timber.i(
                    "write descriptor %s request <%s> offset %d for <%s>",
                    if (responseNeeded) "WITH_RESPONSE" else "WITHOUT_RESPONSE",
                    value.asHexString(),
                    offset,
                    descriptor.uuid,
                )

                mainHandler.post {
                    var status = GattStatus.SUCCESS
                    if (descriptor.uuid == CCC_DESCRIPTOR_UUID) {
                        status = checkCccDescriptorValue(safeValue, characteristic)
                    } else if (preparedWrite) {
                        if (offset == 0) {
                            writeLongDescriptorTemporaryBytes[descriptor] = safeValue
                        } else {
                            val temporaryBytes = writeLongDescriptorTemporaryBytes[descriptor]
                            if (temporaryBytes != null && offset == temporaryBytes.size) {
                                writeLongDescriptorTemporaryBytes[descriptor] = temporaryBytes + safeValue
                            } else {
                                status = GattStatus.INVALID_OFFSET
                            }
                        }
                    }

                    if (status == GattStatus.SUCCESS && !preparedWrite && Build.VERSION.SDK_INT < 33) {
                        descriptor.value = safeValue
                    }

                    if (responseNeeded) {
                        gattServer?.sendResponse(device, requestId, status.value, offset, safeValue)
                    }

                    if (status == GattStatus.SUCCESS &&
                        descriptor.uuid == CCC_DESCRIPTOR_UUID &&
                        safeValue.contentEquals(BluetoothGattDescriptor.ENABLE_INDICATION_VALUE)
                    ) {
                        val charUuid = descriptor.characteristic.uuid
                        enabledIndications.getOrPut(charUuid) { mutableSetOf() }.add(device)
                        val subscribed = CBAPGattCharacteristic.fromUuid(charUuid)
                        if (subscribed != null) gattListener?.onCentralSubscribed(subscribed)
                    } else if (status == GattStatus.SUCCESS && descriptor.uuid == CCC_DESCRIPTOR_UUID) {
                        enabledIndications[descriptor.characteristic.uuid]?.remove(device)
                    }
                }
            }

            @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
            override fun onNotificationSent(
                device: BluetoothDevice,
                status: Int,
            ) {
                gattListener?.onNotificationSent(device, status)
            }
        }

    private fun addCccd(characteristic: BluetoothGattCharacteristic) {
        val cccDescriptor =
            BluetoothGattDescriptor(
                CCC_DESCRIPTOR_UUID,
                BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE,
            )
        characteristic.addDescriptor(cccDescriptor)
    }

    private fun checkCccDescriptorValue(
        safeValue: ByteArray,
        characteristic: BluetoothGattCharacteristic,
    ): GattStatus {
        var status = GattStatus.SUCCESS
        if (safeValue.size != 2) {
            status = GattStatus.INVALID_ATTRIBUTE_VALUE_LENGTH
        } else if (!(
                safeValue.contentEquals(BluetoothGattDescriptor.ENABLE_INDICATION_VALUE) ||
                    safeValue.contentEquals(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) ||
                    safeValue.contentEquals(BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE)
            )
        ) {
            status = GattStatus.VALUE_NOT_ALLOWED
        } else if (!supportsIndicate(characteristic) &&
            safeValue.contentEquals(BluetoothGattDescriptor.ENABLE_INDICATION_VALUE)
        ) {
            status = GattStatus.REQUEST_NOT_SUPPORTED
        } else if (!supportsNotify(characteristic) &&
            safeValue.contentEquals(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
        ) {
            status = GattStatus.REQUEST_NOT_SUPPORTED
        }
        return status
    }

    private fun indicateOnly(uuid: UUID): BluetoothGattCharacteristic =
        BluetoothGattCharacteristic(uuid, PROPERTY_INDICATE, 0).also {
            addCccd(it)
            indicateChars[uuid] = it
        }

    private fun writeOnly(uuid: UUID): BluetoothGattCharacteristic = BluetoothGattCharacteristic(uuid, PROPERTY_WRITE, PERMISSION_WRITE)

    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    suspend fun setupGattServer(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }

        Timber.i("[Peripheral] Starting GATT server")
        gattServer = bluetoothManager.openGattServer(context, gattCallback) ?: return false

        val cbapService = BluetoothGattService(cbapServiceUuid, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        cbapService.addCharacteristic(indicateOnly(CBAPGattCharacteristic.BatchCertServer.uuid))
        cbapService.addCharacteristic(writeOnly(CBAPGattCharacteristic.BatchCertClient.uuid))
        cbapService.addCharacteristic(indicateOnly(CBAPGattCharacteristic.DeviceCertServer.uuid))
        cbapService.addCharacteristic(writeOnly(CBAPGattCharacteristic.DeviceCertClient.uuid))
        cbapService.addCharacteristic(indicateOnly(CBAPGattCharacteristic.session_key_server.uuid))
        cbapService.addCharacteristic(writeOnly(CBAPGattCharacteristic.session_key_client.uuid))
        cbapService.addCharacteristic(indicateOnly(CBAPGattCharacteristic.pairing_parameters_server.uuid))
        if (!addService(cbapService)) return false

        val automationIOService =
            BluetoothGattService(automationIOServiceUuid, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        automationIOService.addCharacteristic(
            BluetoothGattCharacteristic(
                CBAPGattCharacteristic.Digital.uuid,
                PROPERTY_WRITE or PROPERTY_READ,
                PERMISSION_WRITE_ENCRYPTED_MITM or PERMISSION_READ,
            ),
        )
        return addService(automationIOService)
    }

    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private suspend fun addService(service: BluetoothGattService): Boolean {
        val waiter = CompletableDeferred<Int>()
        serviceAdded = waiter
        if (gattServer?.addService(service) != true) return false
        val status = withTimeoutOrNull(3_000) { waiter.await() } ?: return false
        return status == BluetoothGatt.GATT_SUCCESS
    }

    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    fun indicateCharacteristic(
        uuid: UUID,
        value: ByteArray,
    ): Boolean {
        if (value.size > (attMtu - 3).coerceAtLeast(1)) {
            Timber.e("[Peripheral] Indication of ${value.size} B exceeds MTU $attMtu")
            return false
        }
        val char = indicateChars[uuid] ?: return false
        val device = connectedDevices ?: return false
        val server = gattServer ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            server.notifyCharacteristicChanged(device, char, true, value) == BluetoothStatusCodes.SUCCESS
        } else {
            char.value = value
            server.notifyCharacteristicChanged(device, char, true)
        }
    }

    @RequiresPermission(allOf = [Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE])
    fun startAdvertising(deviceName: String = "CBAP"): Boolean {
        if (!bluetoothAdapter.isEnabled) return false
        if (!bluetoothAdapter.isMultipleAdvertisementSupported) {
            Timber.w("[Peripheral] Multiple advertisement not supported")
            return false
        }
        stopAdvertising()
        advertiser = bluetoothAdapter.bluetoothLeAdvertiser ?: return false

        val settings =
            AdvertiseSettings
                .Builder()
                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
                .setConnectable(true)
                .build()

        val data =
            AdvertiseData
                .Builder()
                .setIncludeDeviceName(false)
                .setIncludeTxPowerLevel(false)
                .addServiceUuid(ParcelUuid(cbapServiceUuid))
                .build()

        val scanResponse =
            AdvertiseData
                .Builder()
                .setIncludeDeviceName(true)
                .setIncludeTxPowerLevel(false)
                .build()

        if (deviceName.isNotBlank()) bluetoothAdapter.name = deviceName

        advertiseCallback =
            object : AdvertiseCallback() {
                override fun onStartSuccess(settingsInEffect: AdvertiseSettings) {
                    isAdvertising = true
                    Timber.i("[Peripheral] Legacy connectable advertising started, CBAP UUID in adv data, name in scan response")
                }

                override fun onStartFailure(errorCode: Int) {
                    isAdvertising = false
                    Timber.e("[Peripheral] Advertising start failed: code=$errorCode")
                }
            }
        advertiser?.startAdvertising(settings, data, scanResponse, advertiseCallback)
        return true
    }

    @RequiresPermission(allOf = [Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT])
    fun stopAdvertising() {
        if (!isAdvertising && advertiseCallback == null) return
        advertiseCallback?.let { advertiser?.stopAdvertising(it) }
        advertiser = null
        advertiseCallback = null
        isAdvertising = false
    }

    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    fun disconnectConnected() {
        connectedDevices?.let { runCatching { gattServer?.cancelConnection(it) } }
    }

    @RequiresPermission(allOf = [Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE])
    fun stopServer() {
        connectedDevices?.let { runCatching { gattServer?.cancelConnection(it) } }
        gattServer?.apply {
            clearServices()
            close()
        }
        gattServer = null
        connectedDevices = null
        enabledIndications.clear()
        indicateChars.clear()
        attMtu = 23
    }

    fun isCurrentlyAdvertising(): Boolean = isAdvertising
}
