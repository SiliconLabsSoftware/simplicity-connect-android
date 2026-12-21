package com.siliconlabs.bledemo.features.demo.cbap.ble.utils

object StringUtils {

    const val HEX_VALUES = "0123456789abcdefABCDEF"

    fun getStringWithoutWhitespaces(text: String): String {
        return text.replace(" ".toRegex(), "")
    }

    fun getStringWithoutColons(text: String?): String {
        if (text == null || text == "") return ""
        val result = StringBuilder()
        val splittedStrings = text.split(":".toRegex()).toTypedArray()
        for (str in splittedStrings) {
            result.append(str)
        }
        return result.toString()
    }

    fun removeWhitespaceAndCommaIfNeeded(sb: StringBuilder) {
        val len = sb.length

        if (len >= 2 && sb[len - 1] == ' ' && sb[len - 2] == ',') {
            sb.setLength(len - 2)
        }
    }

    /**
     * Make a byte array nonnull by either returning the original byte array if non-null or an empty bytearray
     *
     * @param source byte array to make nonnull
     * @return the source byte array or an empty array if source was null
     */
    fun nonnullOf(source: ByteArray?): ByteArray {
        return source ?: ByteArray(0)
    }

    fun ByteArray.asHexString(): String {
        return this.asFormattedHexString(null)
    }

    fun ByteArray.asFormattedHexString(separator: String?): String {
        var resultString = ""
        for ((index, value) in this.iterator().withIndex()) {
            resultString += value.asHexString()
            if (separator != null && index < (this.size - 1)) resultString += separator
        }
        return resultString
    }

    fun Byte.asHexString(): String {
        var hexString = this.toUByte().toString(16).uppercase()
        if (this.toUInt() < 16u) hexString = "0$hexString"
        return hexString
    }
}

