package com.siliconlabs.bledemo.bluetooth.beacon_utils

import java.util.Locale

data class AdStructureField(
    val typeCode: Int,
    val typeName: String,
    val dataLength: Int,
)

data class BleAdvertisementStructure(
    val totalLength: Int,
    val fields: List<AdStructureField>,
    val serviceUuids: List<String>,
    val manufacturerCompanyIds: List<String>,
    val flagsValue: Int?,
    val txPowerLevel: Int?,
) {
    val adTypeSummary: String
        get() = fields.joinToString(", ") { "${it.typeName} (${it.dataLength} B)" }

    val serviceUuidSummary: String
        get() = if (serviceUuids.isEmpty()) "" else serviceUuids.joinToString(", ")

    val manufacturerIdSummary: String
        get() = if (manufacturerCompanyIds.isEmpty()) "" else manufacturerCompanyIds.joinToString(", ")

    companion object {
        private const val TYPE_FLAGS = 0x01
        private const val TYPE_UUID16_INCOMPLETE = 0x02
        private const val TYPE_UUID16_COMPLETE = 0x03
        private const val TYPE_UUID32_INCOMPLETE = 0x04
        private const val TYPE_UUID32_COMPLETE = 0x05
        private const val TYPE_UUID128_INCOMPLETE = 0x06
        private const val TYPE_UUID128_COMPLETE = 0x07
        private const val TYPE_TX_POWER = 0x0A
        private const val TYPE_SERVICE_DATA = 0x16
        private const val TYPE_MANUFACTURER = 0xFF

        private val TYPE_NAMES =
            mapOf(
                TYPE_FLAGS to "Flags",
                TYPE_UUID16_INCOMPLETE to "Incomplete UUID16",
                TYPE_UUID16_COMPLETE to "Complete UUID16",
                TYPE_UUID32_INCOMPLETE to "Incomplete UUID32",
                TYPE_UUID32_COMPLETE to "Complete UUID32",
                TYPE_UUID128_INCOMPLETE to "Incomplete UUID128",
                TYPE_UUID128_COMPLETE to "Complete UUID128",
                0x08 to "Short Name",
                0x09 to "Complete Name",
                TYPE_TX_POWER to "Tx Power",
                TYPE_SERVICE_DATA to "Service Data",
                TYPE_MANUFACTURER to "Manufacturer Data",
            )

        fun from(scanRecord: ByteArray?): BleAdvertisementStructure? {
            if (scanRecord == null || scanRecord.isEmpty()) return null

            val fields = mutableListOf<AdStructureField>()
            val serviceUuids = linkedSetOf<String>()
            val manufacturerIds = linkedSetOf<String>()
            var flagsValue: Int? = null
            var txPowerLevel: Int? = null

            var pos = 0
            while (pos < scanRecord.size) {
                val length = scanRecord[pos].toInt() and 0xFF
                if (length == 0) break
                val fieldEnd = pos + length + 1
                if (fieldEnd > scanRecord.size) break

                val type = scanRecord[pos + 1].toInt() and 0xFF
                val dataStart = pos + 2
                val dataLength = length - 1
                val typeName = TYPE_NAMES[type] ?: String.format(Locale.US, "Type 0x%02X", type)
                fields.add(AdStructureField(type, typeName, dataLength))

                when (type) {
                    TYPE_FLAGS -> {
                        if (dataLength >= 1) {
                            flagsValue = scanRecord[dataStart].toInt() and 0xFF
                        }
                    }

                    TYPE_UUID16_INCOMPLETE, TYPE_UUID16_COMPLETE -> {
                        parseUuid16List(scanRecord, dataStart, dataLength, serviceUuids)
                    }

                    TYPE_SERVICE_DATA -> {
                        if (dataLength >= 2) {
                            val uuid = formatUuid16(scanRecord[dataStart], scanRecord[dataStart + 1])
                            serviceUuids.add(uuid)
                        }
                    }

                    TYPE_MANUFACTURER -> {
                        if (dataLength >= 2) {
                            val companyId =
                                (scanRecord[dataStart + 1].toInt() and 0xFF shl 8) or
                                    (scanRecord[dataStart].toInt() and 0xFF)
                            manufacturerIds.add(String.format(Locale.US, "0x%04X", companyId))
                        }
                    }

                    TYPE_TX_POWER -> {
                        if (dataLength >= 1) {
                            txPowerLevel = scanRecord[dataStart].toInt()
                        }
                    }
                }

                pos = fieldEnd
            }

            return BleAdvertisementStructure(
                totalLength = scanRecord.size,
                fields = fields,
                serviceUuids = serviceUuids.toList(),
                manufacturerCompanyIds = manufacturerIds.toList(),
                flagsValue = flagsValue,
                txPowerLevel = txPowerLevel,
            )
        }

        private fun parseUuid16List(
            scanRecord: ByteArray,
            dataStart: Int,
            dataLength: Int,
            serviceUuids: MutableSet<String>,
        ) {
            var offset = 0
            while (offset + 1 < dataLength) {
                serviceUuids.add(formatUuid16(scanRecord[dataStart + offset], scanRecord[dataStart + offset + 1]))
                offset += 2
            }
        }

        private fun formatUuid16(
            lsb: Byte,
            msb: Byte,
        ): String =
            String.format(
                Locale.US,
                "0x%02X%02X",
                msb.toInt() and 0xFF,
                lsb.toInt() and 0xFF,
            )
    }
}
