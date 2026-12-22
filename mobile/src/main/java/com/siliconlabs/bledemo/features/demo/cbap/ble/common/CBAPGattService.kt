package com.siliconlabs.bledemo.features.demo.cbap.ble.common

import androidx.annotation.StringRes
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.features.demo.cbap.ble.utils.UuidUtils.parseIntFromUuidStart
import java.util.Locale
import java.util.UUID

enum class CBAPGattService {
    GenericAccess(
        0x00001800,
        "org.bluetooth.service.generic_access",
        CBAPGattCharacteristic.DeviceName,
        CBAPGattCharacteristic.Appearance,
    ),
    GenericAttribute(
        0x00001801,
        "org.bluetooth.service.generic_attribute",
        CBAPGattCharacteristic.ServiceChange,
    ),
    DeviceInformation(
        0x0000180a,
        "org.bluetooth.service.device_information",
        CBAPGattCharacteristic.ManufacturerName,
        CBAPGattCharacteristic.ModelNumberString,
        CBAPGattCharacteristic.SystemId,
        CBAPGattCharacteristic.HardwareRevision,
        CBAPGattCharacteristic.FirmwareRevision,
    ),

    Cbap(
        "d8818cc6-8147-414d-918e-dd40d0285610",
        "com.silabs.service.cbap",
        R.string.cbap_plus_service_name,
        CBAPGattCharacteristic.BatchCertServer,
        CBAPGattCharacteristic.BatchCertClient,
        CBAPGattCharacteristic.DeviceCertServer,
        CBAPGattCharacteristic.DeviceCertClient,
        CBAPGattCharacteristic.session_key_server,
        CBAPGattCharacteristic.session_key_client,
        CBAPGattCharacteristic.pairing_parameters_server,
    ),

    AutomationIO(
        0x00001815,
        "org.bluetooth.service.automation_io",
        CBAPGattCharacteristic.Digital,
    ),
    ;

    val number: UUID
    val type: String

    @StringRes var customNameId: Int? = null
    private val availableCharacteristics: Array<CBAPGattCharacteristic>

    constructor(number: Int, type: String, vararg availableCharacteristics: CBAPGattCharacteristic) {
        this.number = UUID.fromString(String.format(Locale.US, FORMAT_STR, number))
        this.type = type
        this.availableCharacteristics = arrayOf(*availableCharacteristics)
        BluetoothLEGatt.GATT_SERVICE_DESCS.put(number, this)
    }

    constructor(uuid: String?, type: String, vararg availableCharacteristics: CBAPGattCharacteristic) {
        number = UUID.fromString(uuid)
        this.type = type
        this.availableCharacteristics = arrayOf(*availableCharacteristics)
        val key = parseIntFromUuidStart(uuid!!)
        BluetoothLEGatt.GATT_SERVICE_DESCS.put(key, this)
    }

    constructor(uuid: String?, type: String, customNameId: Int, vararg availableCharacteristics: CBAPGattCharacteristic) {
        number = UUID.fromString(uuid)
        this.type = type
        this.availableCharacteristics = arrayOf(*availableCharacteristics)
        this.customNameId = customNameId
        val key = parseIntFromUuidStart(uuid!!)
        BluetoothLEGatt.GATT_SERVICE_DESCS.put(key, this)
    }

    companion object {
        private const val FORMAT_STR = "%08x-0000-1000-8000-00805f9b34fb"
        val UUID_MASK = UUID.fromString("0000ffff-0000-0000-0000-000000000000")

        fun fromUuid(uuid: UUID): CBAPGattService? {
            for (service in entries) {
                if (service.number == uuid) return service
            }
            return null
        }
    }
}
