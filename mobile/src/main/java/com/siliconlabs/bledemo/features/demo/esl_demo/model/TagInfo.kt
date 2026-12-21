package com.siliconlabs.bledemo.features.demo.esl_demo.model

data class TagInfo(
    val bleAddress: String,
    val eslId: Int,
    val groupId: Int,
    val displayScreensNumber: Int,
    val maxImageIndex: Int,
    val sensorInfo: List<Int>,
    var isLedOn: Boolean,
    val pnpInfo: String,
    val lastStatus: Int,
) {
    constructor(
        eslId: Int,
        maxImageIndex: Int,
        displayScreensNumber: Int,
        bleAddress: String,
        sensorInfo: List<Int>,
        groupId: Int = EslDemoGroupManager.DEFAULT_GROUP_ID,
    ) : this(
        bleAddress,
        eslId,
        groupId,
        displayScreensNumber,
        maxImageIndex,
        sensorInfo,
        false,
        "placeholder",
        -1,
    )

    companion object {
        /**
         * Configure success payload: `[esl_id, max_index+1, display_count, ble_mac×17, sensors…]`
         */
        fun parse(rawCharacteristicValue: ByteArray): TagInfo {
            val eslId = rawCharacteristicValue[0].toUByte().toInt()
            val maxImageIndex = (rawCharacteristicValue[1].toInt() - 1).coerceAtLeast(0)
            val displayStringsNumber = rawCharacteristicValue[2].toInt()
            val btAddress = rawCharacteristicValue.copyOfRange(3, 20)
            val sensorsArray = rawCharacteristicValue.copyOfRange(20, rawCharacteristicValue.size)
            val sensorsList = prepareSensorsList(sensorsArray)

            return TagInfo(
                eslId,
                maxImageIndex,
                displayStringsNumber,
                String(btAddress),
                sensorsList,
                EslDemoGroupManager.DEFAULT_GROUP_ID,
            )
        }

        /**
         * List-item payload (after isLast byte): `[max_index+1, display_count, esl_lo, esl_hi, ble_mac×17, sensors…]`
         * Group ID is the high 7 bits of the ESL address word (iOS list decoder parity).
         */
        fun parseListItem(rawCharacteristicValue: ByteArray): TagInfo? {
            if (rawCharacteristicValue.size < 4 + 17) return null
            val maxImageIndex = (rawCharacteristicValue[0].toInt() - 1).coerceAtLeast(0)
            val displayStringsNumber = rawCharacteristicValue[1].toUByte().toInt()
            val eslAddressWord =
                rawCharacteristicValue[2].toUByte().toInt() or
                    (rawCharacteristicValue[3].toUByte().toInt() shl 8)
            val eslId = eslAddressWord and 0xFF
            val groupId = (eslAddressWord shr 8) and 0x7F
            val btAddress = rawCharacteristicValue.copyOfRange(4, 21)
            val sensorsArray =
                if (rawCharacteristicValue.size > 21) {
                    rawCharacteristicValue.copyOfRange(21, rawCharacteristicValue.size)
                } else {
                    ByteArray(0)
                }
            return TagInfo(
                eslId,
                maxImageIndex,
                displayStringsNumber,
                String(btAddress),
                prepareSensorsList(sensorsArray),
                groupId,
            )
        }

        private fun prepareSensorsList(sensorsArray: ByteArray): List<Int> =
            buildList {
                for (idx in sensorsArray.indices step 2) {
                    if (idx + 1 >= sensorsArray.size) break
                    val lo = sensorsArray[idx].toUByte().toInt()
                    val hi = sensorsArray[idx + 1].toUByte().toInt()
                    add(lo or (hi shl 8))
                }
            }
    }
}
