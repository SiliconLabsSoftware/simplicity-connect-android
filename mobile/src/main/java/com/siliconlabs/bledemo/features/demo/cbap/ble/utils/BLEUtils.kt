package com.siliconlabs.bledemo.features.demo.cbap.ble.utils

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattService
import com.siliconlabs.bledemo.features.demo.cbap.ble.common.CBAPGattCharacteristic
import com.siliconlabs.bledemo.features.demo.cbap.ble.common.CBAPGattService
import java.util.*

@SuppressLint("MissingPermission")
object BLEUtils {
    val CLIENT_CHARACTERISTIC_CONFIG_DESCRIPTOR: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    private fun setNotificationForCharacteristic(gatt: BluetoothGatt,
                                                 characteristic: BluetoothGattCharacteristic?,
                                                 gattDescriptor: UUID?,
                                                 value: Notifications
    ): Boolean {
        var written = false
        if (characteristic != null) {
            if (!gatt.setCharacteristicNotification(characteristic, value.isEnabled)) {
                return false
            }
            val descriptor = characteristic.getDescriptor(gattDescriptor)
            if (descriptor != null) {
                //writing this descriptor causes the device to send updates
                descriptor.value = value.descriptorValue
                written = gatt.writeDescriptor(descriptor)
            }
            return written
        }
        return false
    }

    fun setNotificationForCharacteristic(gatt: BluetoothGatt,
                                         characteristic: BluetoothGattCharacteristic?,
                                         value: Notifications
    ): Boolean {
        return setNotificationForCharacteristic(
            gatt,
            characteristic,
            CLIENT_CHARACTERISTIC_CONFIG_DESCRIPTOR,
            value
        )
    }

    /**
     * Set a Notification Setting for The Matching Characteristic of a Service
     *
     * @param gatt               The Bluetooth GATT
     * @param gattService        the service we must find and match
     * @param gattCharacteristic the characteristic we must find and match
     * @param gattDescriptor     the descriptor we must write to we must find and match
     * @param value              The exact setting we are setting
     * @return Whether the instruction to write passed or failed.
     */
    fun setNotificationForCharacteristic(gatt: BluetoothGatt,
                                         gattService: CBAPGattService?,
                                         gattCharacteristic: CBAPGattCharacteristic?,
                                         gattDescriptor: UUID?,
                                         value: Notifications
    ): Boolean {
        var written = false
        val services = gatt.services
        for (service in services) {
            val characteristic = getCharacteristic(service, gattService, gattCharacteristic)
            if (characteristic != null) {
                gatt.setCharacteristicNotification(characteristic, value.isEnabled)
                val descriptor = characteristic.getDescriptor(gattDescriptor)
                if (descriptor != null) {
                    //writing this descriptor causes the device to send updates
                    descriptor.value = value.descriptorValue
                    written = gatt.writeDescriptor(descriptor)
                }
                return written
            }
        }
        return false
    }

    /**
     * Set a Notification Setting for The Matching Characteristic of a Service
     *
     * @param gatt           The Bluetooth GATT
     * @param service        the service we must find and match
     * @param characteristic the characteristic we must find and match
     * @param value          The exact setting we are setting
     * @return Whether the instruction to write passed or failed.
     */
    fun setNotificationForCharacteristic(gatt: BluetoothGatt,
                                         service: CBAPGattService?,
                                         characteristic: CBAPGattCharacteristic?,
                                         value: Notifications
    ): Boolean {
        return setNotificationForCharacteristic(
            gatt,
            service,
            characteristic,
            CLIENT_CHARACTERISTIC_CONFIG_DESCRIPTOR,
            value
        )
    }

    /**
     * Search for a specific characteristic given a BluetoothGattService
     *
     * @param service              the service to search through
     * @param targetService        the service that you're looking for
     * @param targetCharacteristic the characteristic you're looking for
     * @return the characteristic, if it's found - null otherwise
     */
    private fun getCharacteristic(service: BluetoothGattService?,
                                  targetService: CBAPGattService?,
                                  targetCharacteristic: CBAPGattCharacteristic?): BluetoothGattCharacteristic? {
        if (service == null || targetService == null || targetCharacteristic == null) {
            return null
        }
        val gattService = CBAPGattService.fromUuid(service.uuid)
        if (gattService != null && gattService == targetService) {
            val characteristics = service.characteristics
            if (characteristics != null && characteristics.isNotEmpty()) {
                for (characteristic in characteristics) {
                    val gattCharacteristic = CBAPGattCharacteristic.fromUuid(characteristic.uuid)
                    if (gattCharacteristic != null && gattCharacteristic == targetCharacteristic) {
                        return characteristic
                    }
                }
            }
        }
        return null
    }

    fun writeForCharacteristic(gatt: BluetoothGatt,
                               gattService: CBAPGattService?,
                               gattCharacteristic: CBAPGattCharacteristic?,
                               value: ByteArray?): Boolean {
        val services = gatt.services
        for (service in services) {
            val characteristic = getCharacteristic(service, gattService, gattCharacteristic)
            if (characteristic != null) {
                characteristic.value = value
                return gatt.writeCharacteristic(characteristic)
            }
        }
        return false
    }

    fun writeForCharacteristicWithoutResponse(gatt: BluetoothGatt,
                                              gattService: CBAPGattService?,
                                              gattCharacteristic: CBAPGattCharacteristic?,
                                              value: ByteArray?): Boolean {
        val services = gatt.services
        for (service in services) {
            val characteristic = getCharacteristic(service, gattService, gattCharacteristic)
            if (characteristic != null) {
                characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                characteristic.value = value
                return gatt.writeCharacteristic(characteristic)
            }
        }
        return false
    }

    fun readForCharacteristic(gatt: BluetoothGatt,
                              gattService: CBAPGattService?,
                              gattCharacteristic: CBAPGattCharacteristic?): Boolean {
        val services = gatt.services
        for (service in services) {
            val characteristic = getCharacteristic(service, gattService, gattCharacteristic)
            if (characteristic != null) {
                return gatt.readCharacteristic(characteristic)
            }
        }
        return false
    }

    /**
     * Send data via indication (with confirmation/ACK from client)
     * Use this for GATT Server to send data to connected client
     *
     * @param gattServer     The Bluetooth GATT Server
     * @param device         The connected device to send indication to
     * @param characteristic The characteristic to send indication on
     * @param value          The data to send
     * @return true if indication was queued successfully, false otherwise
     */
    fun sendIndication(gattServer: BluetoothGattServer,
                       device: BluetoothDevice,
                       characteristic: BluetoothGattCharacteristic,
                       value: ByteArray): Boolean {
        characteristic.value = value
        return gattServer.notifyCharacteristicChanged(device, characteristic, true)
    }

    /**
     * Send data via notification (without confirmation from client)
     * Use this for GATT Server to send data to connected client
     *
     * @param gattServer     The Bluetooth GATT Server
     * @param device         The connected device to send notification to
     * @param characteristic The characteristic to send notification on
     * @param value          The data to send
     * @return true if notification was queued successfully, false otherwise
     */
    fun sendNotification(gattServer: BluetoothGattServer,
                         device: BluetoothDevice,
                         characteristic: BluetoothGattCharacteristic,
                         value: ByteArray): Boolean {
        characteristic.value = value
        return gattServer.notifyCharacteristicChanged(device, characteristic, false)
    }

    /**
     * Send data via indication to all connected devices
     *
     * @param gattServer     The Bluetooth GATT Server
     * @param devices        Set of connected devices
     * @param characteristic The characteristic to send indication on
     * @param value          The data to send
     * @return number of devices that indication was successfully queued for
     */
    fun sendIndicationToAll(gattServer: BluetoothGattServer,
                            devices: Set<BluetoothDevice>,
                            characteristic: BluetoothGattCharacteristic,
                            value: ByteArray): Int {
        characteristic.value = value
        var successCount = 0
        for (device in devices) {
            if (gattServer.notifyCharacteristicChanged(device, characteristic, true)) {
                successCount++
            }
        }
        return successCount
    }

    /**
     * Send data via notification to all connected devices
     *
     * @param gattServer     The Bluetooth GATT Server
     * @param devices        Set of connected devices
     * @param characteristic The characteristic to send notification on
     * @param value          The data to send
     * @return number of devices that notification was successfully queued for
     */
    fun sendNotificationToAll(gattServer: BluetoothGattServer,
                              devices: Set<BluetoothDevice>,
                              characteristic: BluetoothGattCharacteristic,
                              value: ByteArray): Int {
        characteristic.value = value
        var successCount = 0
        for (device in devices) {
            if (gattServer.notifyCharacteristicChanged(device, characteristic, false)) {
                successCount++
            }
        }
        return successCount
    }

    /**
     * Check if a characteristic supports indication
     *
     * @param characteristic The characteristic to check
     * @return true if indication is supported
     */
    fun supportsIndication(characteristic: BluetoothGattCharacteristic): Boolean {
        return (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
    }

    /**
     * Check if a characteristic supports notification
     *
     * @param characteristic The characteristic to check
     * @return true if notification is supported
     */
    fun supportsNotification(characteristic: BluetoothGattCharacteristic): Boolean {
        return (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0
    }

    /**
     * Check if CCCD is enabled for indication
     *
     * @param cccdValue The CCCD descriptor value
     * @return true if indication is enabled
     */
    fun isIndicationEnabled(cccdValue: ByteArray?): Boolean {
        return cccdValue?.contentEquals(BluetoothGattDescriptor.ENABLE_INDICATION_VALUE) == true
    }

    /**
     * Check if CCCD is enabled for notification
     *
     * @param cccdValue The CCCD descriptor value
     * @return true if notification is enabled
     */
    fun isNotificationEnabled(cccdValue: ByteArray?): Boolean {
        return cccdValue?.contentEquals(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == true
    }

    /**
     * Check if CCCD is enabled for either indication or notification
     *
     * @param cccdValue The CCCD descriptor value
     * @return true if either indication or notification is enabled
     */
    fun isIndicationOrNotificationEnabled(cccdValue: ByteArray?): Boolean {
        return isIndicationEnabled(cccdValue) || isNotificationEnabled(cccdValue)
    }

    fun supportsNotify(characteristic: BluetoothGattCharacteristic): Boolean {
        return characteristic.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY > 0
    }

    fun supportsIndicate(characteristic: BluetoothGattCharacteristic): Boolean {
        return characteristic.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE > 0
    }
}

