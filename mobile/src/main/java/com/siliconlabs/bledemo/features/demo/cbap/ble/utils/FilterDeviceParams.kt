package com.siliconlabs.bledemo.features.demo.cbap.ble.utils

import android.content.Context
import com.siliconlabs.bledemo.features.demo.cbap.ble.utils.StringUtils.removeWhitespaceAndCommaIfNeeded

class FilterDeviceParams(
    var name: String?,
    var advertising: String?,
    var rssiValue: Int,
    var isRssiFlag: Boolean,
    var isOnlyFavourite: Boolean,
    var isOnlyConnectable: Boolean,
    var isOnlyBonded: Boolean,
) {
    val isEmptyFilter: Boolean
        get() = (
            (name == null || name == "") &&
                (advertising == null || advertising == "") &&
                !isRssiFlag &&
                !isOnlyFavourite &&
                !isOnlyConnectable &&
                !isOnlyBonded
        )

    fun getActiveFilterText(context: Context): String {
        val sb = StringBuilder()

        name?.let { name ->
            if (name.isNotEmpty()) {
                appendFilterData(sb, name)
            }
        }

        advertising?.let { advData ->
            if (advData.isNotEmpty()) {
                appendFilterData(sb, "0x".plus(advData))
            }
        }

        if (isRssiFlag) {
            appendFilterData(sb, "> ".plus(rssiValue).plus("dBm"))
        }

        if (isOnlyFavourite) {
            appendFilterData(sb, "favourites")
        }

        if (isOnlyConnectable) {
            appendFilterData(sb, "connectable")
        }

        if (isOnlyBonded) {
            appendFilterData(sb, "bonded")
        }

        removeWhitespaceAndCommaIfNeeded(sb)
        return sb.toString()
    }

    private fun appendFilterData(
        sb: StringBuilder,
        text: String,
    ) {
        sb.append(text).append(", ")
    }
}
