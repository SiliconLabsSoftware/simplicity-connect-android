package com.siliconlabs.bledemo.features.reliability_test.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.random.Random

object TestUtils {
    fun hold(ms: Long) {
        if (ms > 0) Thread.sleep(ms)
    }

    fun generateRandomBytes(count: Int): ByteArray {
        val bytes = ByteArray(count)
        Random.nextBytes(bytes)
        return bytes
    }

    fun generateRandomBytes(
        count: Int,
        random: Random,
    ): ByteArray {
        val bytes = ByteArray(count)
        random.nextBytes(bytes)
        return bytes
    }

    /** Accepts optional spaces/`0x` prefixes; returns null if empty or not valid hex. */
    fun parseHexPayload(raw: String): ByteArray? {
        val cleaned =
            raw
                .trim()
                .removePrefix("0x")
                .removePrefix("0X")
                .replace(" ", "")
                .replace(":", "")
                .replace("-", "")
        if (cleaned.isEmpty() || cleaned.length % 2 != 0) return null
        if (!cleaned.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        return ByteArray(cleaned.length / 2) { i ->
            cleaned.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    fun isValidHexPayload(raw: String): Boolean = parseHexPayload(raw) != null

    fun currentDateTimeString(): String {
        val sdf = SimpleDateFormat("MM-dd-yyyy_HH_mm_ss", Locale.US)
        return sdf.format(Date())
    }

    fun timeStamp(): String {
        val sdf = SimpleDateFormat("HH:mm:ss", Locale.US)
        return sdf.format(Date())
    }

    fun normalizeUuid(raw: String): String {
        val value = raw.trim().uppercase(Locale.US)
        return when {
            value.matches(Regex("^0X[0-9A-F]{4}$")) -> {
                val short = value.removePrefix("0X")
                "0000$short-0000-1000-8000-00805F9B34FB"
            }

            value.matches(Regex("^[0-9A-F]{4}$")) -> {
                "0000$value-0000-1000-8000-00805F9B34FB"
            }

            value.matches(Regex("^[0-9A-F]{8}$")) -> {
                "$value-0000-1000-8000-00805F9B34FB"
            }

            else -> {
                value
            }
        }
    }

    fun isValidUuid(uuid: String): Boolean {
        val value = uuid.trim()
        val uuid16 = Regex("^0x[0-9a-fA-F]{4}$")
        val uuid32 = Regex("^[0-9a-fA-F]{8}$")
        val uuid128 =
            Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
        return uuid16.matches(value) || uuid32.matches(value) || uuid128.matches(value)
    }

    fun toUuid(raw: String): UUID = UUID.fromString(normalizeUuid(raw))

    fun bytesEqual(
        a: ByteArray?,
        b: ByteArray?,
    ): Boolean {
        if (a == null || b == null) return false
        if (a.size != b.size) return false
        return a.contentEquals(b)
    }

    fun toHex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    fun numPassed(data: TestData): Int = data.results.count { it.testPass }
}
