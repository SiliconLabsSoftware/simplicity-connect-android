package com.siliconlabs.bledemo.features.demo.cbap.ble.common

import android.bluetooth.BluetoothGattCharacteristic
import androidx.annotation.StringRes
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.features.demo.cbap.ble.common.values.ByteArrayValue
import com.siliconlabs.bledemo.features.demo.cbap.ble.common.values.ValueFactory
import com.siliconlabs.bledemo.features.demo.cbap.ble.utils.UuidUtils.parseIntFromUuidStart
import java.util.Locale
import java.util.UUID

/**
 * Standard CBAP + Automation IO GATT characteristics.
 */
enum class CBAPGattCharacteristic {
    DeviceName(0x00002a00, "org.bluetooth.characteristic.gap.device_name"),
    Appearance(
        0x00002a01,
        "org.bluetooth.characteristic.gap.appearance",
        BluetoothGattCharacteristic.FORMAT_UINT16,
    ),
    ServiceChange(
        0x00002a05,
        "org.bluetooth.characteristic.gatt.service_changed",
        ByteArrayValue.Factory(),
    ),
    ManufacturerName(0x00002a29, "org.bluetooth.characteristic.manufacturer_name_string"),
    ModelNumberString(0x00002a24, "org.bluetooth.characteristic.model_number_string"),
    SystemId(
        0x00002a23,
        "org.bluetooth.characteristic.system_id,",
        BluetoothGattCharacteristic.FORMAT_UINT32,
    ),
    HardwareRevision(0x00002a27, "org.bluetooth.characteristic.hardware_revision_string"),
    FirmwareRevision(0x00002a26, "org.bluetooth.characteristic.firmware_revision_string"),

    Digital(0x00002a56, "org.bluetooth.characteristic.digital"),

    BatchCertServer(
        "31186937-191a-402e-81b5-9e8e5b3d4ce9",
        "com.silabs.characteristic.batch_cert_server",
        BluetoothGattCharacteristic.FORMAT_UINT8,
        R.string.cbap_batch_cert_server,
    ),

    BatchCertClient(
        "315fd0f9-08aa-4a69-b6bd-daf6a2f325ca",
        "com.silabs.characteristic.batch_cert_client",
        BluetoothGattCharacteristic.FORMAT_UINT8,
        R.string.cbap_batch_cert_client,
    ),

    DeviceCertServer(
        "bb980811-8ce7-48c3-9b64-dc9bcea6ef16",
        "com.silabs.characteristic.device_cert_server",
        BluetoothGattCharacteristic.FORMAT_UINT8,
        R.string.cbap_device_cert_server,
    ),

    DeviceCertClient(
        "0cf6da9e-16f5-4fc9-99a2-ad4d84fd5066",
        "com.silabs.characteristic.device_cert_client",
        BluetoothGattCharacteristic.FORMAT_UINT8,
        R.string.cbap_device_cert_client,
    ),

    session_key_server(
        "1e8d4b2f-3e9d-5fcc-ab5b-9e6f4d4c7288",
        "com.silabs.characteristic.session_key_server",
        BluetoothGattCharacteristic.FORMAT_UINT8,
        R.string.cbap_session_key_server,
    ),

    session_key_client(
        "0d7c3a1f-2d8c-4ebb-9aa4-8f5e3c2b6177",
        "com.silabs.characteristic.session_key_client",
        BluetoothGattCharacteristic.FORMAT_UINT8,
        R.string.cbap_session_key_client,
    ),

    pairing_parameters_server(
        "30af514f-50bf-61ee-cdd7-b091906f946e",
        "com.silabs.characteristic.pairing_parameters_server",
        BluetoothGattCharacteristic.FORMAT_UINT8,
        R.string.cbap_pairing_parameters_server,
    ),
    ;

    // 1e8d4b2f-3e9d-5fcc-ab5b-9e6f4d4c7288
    // 0d7c3a1f-2d8c-4ebb-9aa4-8f5e3c2b6177
    // 30af514f-50bf-61ee-cdd7-b091906f946e
    val number: Int
    val type: String
    val format: Int

    @StringRes var customNameId: Int? = null
    private val valueFactory: ValueFactory<*>?
    val uuid: UUID

    constructor(number: Int, type: String, format: Int = 0) {
        this.number = number
        this.type = type
        this.format = format
        valueFactory = null
        uuid = UUID.fromString(String.format(Locale.US, FORMAT_STR, number))
        BluetoothLEGatt.GATT_CHARACTER_DESCS.put(number, this)
    }

    constructor(number: Int, type: String, valueFactory: ValueFactory<*>?) {
        this.number = number
        this.type = type
        format = -1
        this.valueFactory = valueFactory
        uuid = UUID.fromString(String.format(Locale.US, FORMAT_STR, number))
        BluetoothLEGatt.GATT_CHARACTER_DESCS.put(number, this)
    }

    constructor(uuid: String?, type: String, format: Int = 0, customNameId: Int? = null) {
        number = parseIntFromUuidStart(uuid!!)
        this.type = type
        this.format = format
        valueFactory = null
        this.uuid = UUID.fromString(uuid)
        BluetoothLEGatt.GATT_CHARACTER_DESCS.put(number, this)
        this.customNameId = customNameId
    }

    fun <T> createValue(valueBytes: BluetoothGattCharacteristic?): T {
        checkNotNull(valueFactory) { "valueFactory is null" }
        return valueFactory.create(valueBytes!!) as T
    }

    companion object {
        private const val FORMAT_STR = "%08x-0000-1000-8000-00805f9b34fb"

        fun fromUuid(uuid: UUID): CBAPGattCharacteristic? {
            for (characteristic in entries) {
                if (characteristic.uuid == uuid) return characteristic
            }
            return null
        }
    }
}
