package com.siliconlabs.bledemo.features.reliability_test.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.util.Log
import com.siliconlabs.bledemo.features.reliability_test.data.DeviceGattDiscoveryResult
import com.siliconlabs.bledemo.features.reliability_test.data.DiscoveredGattChar
import com.siliconlabs.bledemo.features.reliability_test.data.DiscoveredGattService
import com.siliconlabs.bledemo.features.reliability_test.data.TestUtils
import com.siliconlabs.bledemo.features.reliability_test.data.Uuids
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Connects briefly to a device and discovers GATT services/characteristics
 * suitable for custom stress-test profiles.
 */
class BleGattDiscovery(
    private val context: Context,
) {
    private val bluetoothManager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private val adapter = bluetoothManager.adapter

    @SuppressLint("MissingPermission")
    fun discover(
        address: String,
        deviceName: String,
    ): DeviceGattDiscoveryResult {
        val device =
            adapter?.getRemoteDevice(address)
                ?: return DeviceGattDiscoveryResult(address, deviceName, emptyList())

        val connectLatch = CountDownLatch(1)
        val servicesLatch = CountDownLatch(1)
        var gattRef: BluetoothGatt? = null
        var services = emptyList<DiscoveredGattService>()
        var connectFailed = false

        val callback =
            object : BluetoothGattCallback() {
                override fun onConnectionStateChange(
                    gatt: BluetoothGatt,
                    status: Int,
                    newState: Int,
                ) {
                    when (newState) {
                        BluetoothProfile.STATE_CONNECTED -> {
                            // Drop Android's cached GATT table so a re-flashed firmware is re-read.
                            refreshGattCache(gatt)
                            gatt.discoverServices()
                        }

                        BluetoothProfile.STATE_DISCONNECTED -> {
                            connectLatch.countDown()
                            servicesLatch.countDown()
                        }
                    }
                    if (status != BluetoothGatt.GATT_SUCCESS &&
                        newState != BluetoothProfile.STATE_CONNECTED
                    ) {
                        connectFailed = true
                        connectLatch.countDown()
                        servicesLatch.countDown()
                    }
                }

                override fun onServicesDiscovered(
                    gatt: BluetoothGatt,
                    status: Int,
                ) {
                    if (status == BluetoothGatt.GATT_SUCCESS) {
                        services = buildServices(gatt)
                    }
                    gatt.disconnect()
                    servicesLatch.countDown()
                }
            }

        gattRef = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        val connected = connectLatch.await(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        if (connected && !connectFailed) {
            servicesLatch.await(SERVICES_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        }
        try {
            gattRef?.close()
        } catch (_: Exception) {
        }

        return DeviceGattDiscoveryResult(address, deviceName, services)
    }

    private fun buildServices(gatt: BluetoothGatt): List<DiscoveredGattService> {
        val result = mutableListOf<DiscoveredGattService>()
        for (service in gatt.services) {
            val serviceUuid = TestUtils.normalizeUuid(service.uuid.toString())
            service.characteristics.forEach { c ->
                Log.d(
                    TAG,
                    "service=$serviceUuid char=${c.uuid} props=0x${Integer.toHexString(c.properties)}" +
                        " excludedService=${serviceUuid in EXCLUDED_SERVICES}",
                )
            }
            if (serviceUuid in EXCLUDED_SERVICES) continue

            val writeChars =
                service.characteristics
                    .filter { it.canWrite() }
                    .map { DiscoveredGattChar(TestUtils.normalizeUuid(it.uuid.toString())) }
                    .distinctBy { it.uuid }

            val notifyChars =
                service.characteristics
                    .filter { it.canNotify() }
                    .map { DiscoveredGattChar(TestUtils.normalizeUuid(it.uuid.toString())) }
                    .distinctBy { it.uuid }

            val readWriteChars =
                service.characteristics
                    .filter { it.canRead() && it.canWrite() }
                    .map { DiscoveredGattChar(TestUtils.normalizeUuid(it.uuid.toString())) }
                    .distinctBy { it.uuid }

            val readChars =
                service.characteristics
                    .filter { it.canRead() }
                    .map { DiscoveredGattChar(TestUtils.normalizeUuid(it.uuid.toString())) }
                    .distinctBy { it.uuid }

            val allChars =
                service.characteristics
                    .map { DiscoveredGattChar(TestUtils.normalizeUuid(it.uuid.toString())) }
                    .distinctBy { it.uuid }

            // Keep every service that exposes characteristics (read-only ones included) so the
            // Advanced controls can show the whole layout.
            if (allChars.isEmpty()) continue

            result +=
                DiscoveredGattService(
                    serviceUuid = serviceUuid,
                    writeChars = writeChars,
                    notifyChars = notifyChars,
                    readWriteChars = readWriteChars,
                    readChars = readChars,
                    allChars = allChars,
                )
        }
        return result
    }

    /** Hidden platform API; same reflection approach as the CBAP BondCompat. */
    private fun refreshGattCache(gatt: BluetoothGatt) {
        runCatching {
            val refreshed = gatt.javaClass.getMethod("refresh").invoke(gatt) as? Boolean
            Log.d(TAG, "BluetoothGatt.refresh() -> $refreshed")
        }.onFailure { Log.w(TAG, "BluetoothGatt.refresh() unavailable: ${it.message}") }
    }

    private fun BluetoothGattCharacteristic.canWrite(): Boolean {
        val props = properties
        return props and BluetoothGattCharacteristic.PROPERTY_WRITE != 0 ||
            props and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0
    }

    private fun BluetoothGattCharacteristic.canNotify(): Boolean {
        val props = properties
        return props and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0 ||
            props and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0
    }

    private fun BluetoothGattCharacteristic.canRead(): Boolean = properties and BluetoothGattCharacteristic.PROPERTY_READ != 0

    companion object {
        private const val TAG = "BleGattDiscovery"
        private const val CONNECT_TIMEOUT_MS = 10_000L
        private const val SERVICES_TIMEOUT_MS = 10_000L

        private val EXCLUDED_SERVICES =
            setOf(
                "00001800-0000-1000-8000-00805F9B34FB",
                "00001801-0000-1000-8000-00805F9B34FB",
                // Device Information: read-only standard characteristics, not valid stress-test targets.
                "0000180A-0000-1000-8000-00805F9B34FB",
                TestUtils.normalizeUuid(Uuids.Terminal.SERVICE),
                TestUtils.normalizeUuid(Uuids.SimplePeripheral.SERVICE),
            )
    }
}
