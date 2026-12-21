package com.siliconlabs.bledemo.features.demo.cbap.ble.common

import java.util.UUID

/**
 * Shared BLE constants used by both Peripheral and Central roles
 */
object BleConstants {
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    // Certificate chunk markers
    const val CERT_CHUNK_MORE_FOLLOWS: Byte = 0x00
    const val CERT_CHUNK_LAST: Byte = 0x01

    // Default chunk size (MTU - 3 ATT header - 1 status byte)
    const val DEFAULT_CERT_CHUNK_LEN = 244
}

