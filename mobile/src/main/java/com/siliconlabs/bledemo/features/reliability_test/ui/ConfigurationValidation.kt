package com.siliconlabs.bledemo.features.reliability_test.ui

import com.siliconlabs.bledemo.features.reliability_test.data.GattOperationChoice
import com.siliconlabs.bledemo.features.reliability_test.data.PayloadMode
import com.siliconlabs.bledemo.features.reliability_test.data.StopCondition
import com.siliconlabs.bledemo.features.reliability_test.data.TestCase
import com.siliconlabs.bledemo.features.reliability_test.data.TestUtils
import java.math.BigInteger

/**
 * Shared Configuration-screen validation for numeric fields and start gating.
 * Dropdown selection rules stay here so UI disable + ViewModel agree.
 */
object ConfigurationValidation {
    const val KEY_SCAN_TIMEOUT = "scanTimeoutMs"
    const val KEY_DISCOVER_TIMEOUT = "discoverTimeoutMs"
    const val KEY_CONNECT_TIMEOUT = "connectTimeoutMs"
    const val KEY_DISCONNECT_TIMEOUT = "disconnectTimeoutMs"
    const val KEY_CONSECUTIVE_FAILS = "consecutiveFailLimit"
    const val KEY_CONNECT_RETRY = "connectRetryCount"
    const val KEY_FIXED_HEX_PAYLOAD = "fixedHexPayload"
    const val KEY_PAYLOAD_SEED = "payloadSeed"
    const val KEY_MAIN_LOOP = "mainLoopNumber"
    const val KEY_DELAY_MAIN_LOOPS = "delayBetweenMainLoops"
    const val KEY_CONNECTION_DURATION = "connectionDuration"
    const val KEY_GATT_ITERATIONS = "numLoopsGattTest"
    const val KEY_DELAY_GATT = "delayBetweenGattTests"
    const val KEY_MTU = "mtuSize"
    const val KEY_WRITE_SIZE = "writeDataSize"
    const val KEY_EXPECTED_NOTIFY_SIZE = "expectedNotificationsSize"

    /** Connection and GATT iteration counts. */
    const val MAX_COUNT = 100_000

    /** Connect retry count. */
    const val MAX_RETRY_COUNT = 1_000

    /** Consecutive fail limit. */
    const val MAX_CONSECUTIVE_FAILS = 100

    /** Delays, durations and timeouts in milliseconds (60 s). */
    const val MAX_DURATION_MS = 60_000L

    /** Write payload size and expected notification size in bytes. */
    const val MAX_DATA_SIZE = 512

    /** Digit caps for the number inputs so huge values cannot be typed. */
    const val MAX_DIGITS_COUNT = 6
    const val MAX_DIGITS_RETRY = 4
    const val MAX_DIGITS_CONSECUTIVE_FAILS = 3
    const val MAX_DIGITS_DURATION = 5
    const val MAX_DIGITS_DATA_SIZE = 3
    const val MAX_DIGITS_MTU = 3
    const val MAX_DIGITS_SEED = 19

    /** Max input length (digits) for the number field backing [key]. */
    fun maxDigitsFor(key: String): Int =
        when (key) {
            KEY_MAIN_LOOP, KEY_GATT_ITERATIONS -> {
                MAX_DIGITS_COUNT
            }

            KEY_CONNECT_RETRY -> {
                MAX_DIGITS_RETRY
            }

            KEY_CONSECUTIVE_FAILS -> {
                MAX_DIGITS_CONSECUTIVE_FAILS
            }

            KEY_DELAY_MAIN_LOOPS, KEY_CONNECTION_DURATION, KEY_DELAY_GATT,
            KEY_SCAN_TIMEOUT, KEY_DISCOVER_TIMEOUT, KEY_CONNECT_TIMEOUT, KEY_DISCONNECT_TIMEOUT,
            -> {
                MAX_DIGITS_DURATION
            }

            KEY_WRITE_SIZE, KEY_EXPECTED_NOTIFY_SIZE -> {
                MAX_DIGITS_DATA_SIZE
            }

            KEY_MTU -> {
                MAX_DIGITS_MTU
            }

            KEY_PAYLOAD_SEED -> {
                MAX_DIGITS_SEED
            }

            else -> {
                MAX_DIGITS_SEED
            }
        }

    /** Per-field errors for inline display under number inputs. */
    fun numericFieldErrors(state: StressTestUiState): Map<String, String> {
        val errors = linkedMapOf<String, String>()

        putIntError(
            errors,
            KEY_MAIN_LOOP,
            state.mainLoopNumber,
            "Number of connection iterations",
            min = 1,
            max = MAX_COUNT,
        )
        putLongError(
            errors,
            KEY_DELAY_MAIN_LOOPS,
            state.delayBetweenMainLoops,
            "Delay between main loops",
            max = MAX_DURATION_MS,
        )

        if (!state.gattDataTesting) {
            putLongError(
                errors,
                KEY_CONNECTION_DURATION,
                state.connectionDuration,
                "Connection duration",
                max = MAX_DURATION_MS,
            )
        } else {
            putIntError(
                errors,
                KEY_GATT_ITERATIONS,
                state.numLoopsGattTest,
                "Number of GATT iterations",
                min = 1,
                max = MAX_COUNT,
            )
            putLongError(
                errors,
                KEY_DELAY_GATT,
                state.delayBetweenGattTests,
                "Delay between GATT iterations",
                max = MAX_DURATION_MS,
            )
            putMtuError(errors, state.mtuSize)
            putIntError(
                errors,
                KEY_WRITE_SIZE,
                state.writeDataSize,
                "Write data size",
                min = 1,
                max = MAX_DATA_SIZE,
            )
            if (state.testCase == TestCase.WRITE_NOTIFY) {
                putIntError(
                    errors,
                    KEY_EXPECTED_NOTIFY_SIZE,
                    state.expectedNotificationsSize,
                    "Expected notification size",
                    min = 1,
                    max = MAX_DATA_SIZE,
                )
            }
        }

        if (state.advanced.extrasEnabled) {
            putLongError(
                errors,
                KEY_SCAN_TIMEOUT,
                state.advanced.scanTimeoutMs,
                "Scan timeout",
                min = 1L,
                max = MAX_DURATION_MS,
            )
            putLongError(
                errors,
                KEY_DISCOVER_TIMEOUT,
                state.advanced.discoverTimeoutMs,
                "Discover timeout",
                min = 1L,
                max = MAX_DURATION_MS,
            )
            putLongError(
                errors,
                KEY_CONNECT_TIMEOUT,
                state.advanced.connectTimeoutMs,
                "Connect timeout",
                min = 1L,
                max = MAX_DURATION_MS,
            )
            putLongError(
                errors,
                KEY_DISCONNECT_TIMEOUT,
                state.advanced.disconnectTimeoutMs,
                "Disconnect timeout",
                min = 1L,
                max = MAX_DURATION_MS,
            )
            putIntError(
                errors,
                KEY_CONNECT_RETRY,
                state.advanced.connectRetryCount,
                "Connect retry count",
                max = MAX_RETRY_COUNT,
            )
            if (state.advanced.stopCondition == StopCondition.STOP_AFTER_CONSECUTIVE_FAILS) {
                putIntError(
                    errors,
                    KEY_CONSECUTIVE_FAILS,
                    state.advanced.consecutiveFailLimit,
                    "Consecutive fails (X)",
                    min = 1,
                    max = MAX_CONSECUTIVE_FAILS,
                )
            }
            // Payload settings apply only when the Write radio is selected.
            if (state.advanced.selectedOperation == GattOperationChoice.WRITE) {
                when (state.advanced.payloadMode) {
                    PayloadMode.FIXED_HEX -> {
                        val hex = state.advanced.fixedHexPayload
                        when {
                            hex.isBlank() -> {
                                errors[KEY_FIXED_HEX_PAYLOAD] = "Fixed hex payload is required"
                            }

                            !TestUtils.isValidHexPayload(hex) -> {
                                errors[KEY_FIXED_HEX_PAYLOAD] =
                                    "Fixed hex payload must be even-length hex"
                            }
                        }
                    }

                    PayloadMode.RANDOM_WITH_FIXED_SEED -> {
                        putLongError(
                            errors,
                            KEY_PAYLOAD_SEED,
                            state.advanced.payloadSeed,
                            "Payload seed",
                        )
                    }

                    PayloadMode.RANDOM -> {
                        Unit
                    }
                }
            }
        }
        return errors
    }

    /**
     * Full gate for Start Test / goToTestRun (devices, dropdowns, numerics).
     * @return first error message, or null if ready.
     */
    fun validate(state: StressTestUiState): String? {
        if (state.selectedDevices.isEmpty()) return "Select at least one device"
        if (state.gattDataTesting) {
            if (state.availableGattServices.isEmpty()) {
                return "No custom GATT services discovered on selected device(s)"
            }
            if (state.selectedCustomServiceUuid.isNullOrBlank()) {
                return "Select a service UUID"
            }
            // The GATT data testing write characteristic is always written to; with Advanced
            // controls on, the advanced characteristic is exercised in addition to it.
            if (state.customWriteCharUuid.isBlank()) {
                return "Select a write characteristic UUID"
            }
            if (state.advanced.extrasEnabled) {
                advancedOperationError(state)?.let { return it }
            } else if (state.testCase == TestCase.WRITE_NOTIFY && state.customNotifyCharUuid.isBlank()) {
                return "Select a notify characteristic UUID"
            }
        } else if (state.advanced.extrasEnabled) {
            // Advanced-only mode (GATT data testing off): require a valid Advanced characteristic.
            if (state.availableGattServices.isEmpty()) {
                return "No custom GATT services discovered on selected device(s)"
            }
            advancedOperationError(state)?.let { return it }
        }
        return numericFieldErrors(state).values.firstOrNull()
    }

    fun isReadyToStart(state: StressTestUiState): Boolean = validate(state) == null

    /** The engine runs the Advanced operation on the selected characteristic, so it must support it. */
    private fun advancedOperationError(state: StressTestUiState): String? {
        val advanced = state.advanced
        if (advanced.operationCharUuid.isBlank() || advanced.operationServiceUuid.isBlank()) {
            return "Select a characteristic UUID in Advanced controls"
        }
        val support =
            supportedOperationsForChar(
                state.availableGattServices,
                advanced.operationServiceUuid,
                advanced.operationCharUuid,
            )
        val choices = support?.availableChoices().orEmpty()
        return if (advanced.selectedOperation !in choices) {
            "Selected characteristic does not support ${advanced.selectedOperation.label}"
        } else {
            null
        }
    }

    private fun putIntError(
        dest: MutableMap<String, String>,
        key: String,
        raw: String,
        label: String,
        min: Int = 0,
        max: Int = Int.MAX_VALUE,
    ) {
        requireNonNegativeInt(raw, label, min, max)?.let { dest[key] = it }
    }

    private fun putLongError(
        dest: MutableMap<String, String>,
        key: String,
        raw: String,
        label: String,
        min: Long = 0L,
        max: Long = Long.MAX_VALUE,
    ) {
        requireNonNegativeLong(raw, label, min, max)?.let { dest[key] = it }
    }

    private fun putMtuError(
        dest: MutableMap<String, String>,
        raw: String,
    ) {
        if (raw.isBlank()) {
            dest[KEY_MTU] = "MTU is required"
            return
        }
        val value = raw.trim().toBigIntegerOrNull()
        when {
            value == null -> {
                dest[KEY_MTU] = "MTU must be a number"
            }

            value.signum() < 0 -> {
                dest[KEY_MTU] = "MTU cannot be negative"
            }

            value < BigInteger.valueOf(27) || value > BigInteger.valueOf(251) -> {
                dest[KEY_MTU] = "MTU size must be between 27 and 251"
            }
        }
    }

    fun requireNonNegativeInt(
        raw: String,
        label: String,
        min: Int = 0,
        max: Int = Int.MAX_VALUE,
    ): String? = requireInRange(raw, label, min.toLong(), max.toLong())

    fun requireNonNegativeLong(
        raw: String,
        label: String,
        min: Long = 0L,
        max: Long = Long.MAX_VALUE,
    ): String? = requireInRange(raw, label, min, max)

    /**
     * Parses with [BigInteger] so values beyond Int/Long range report "must be at most"
     * instead of the misleading "must be a number".
     */
    private fun requireInRange(
        raw: String,
        label: String,
        min: Long,
        max: Long,
    ): String? {
        if (raw.isBlank()) return "$label is required"
        val value = raw.trim().toBigIntegerOrNull() ?: return "$label must be a number"
        return when {
            value.signum() < 0 -> "$label cannot be negative"
            value < BigInteger.valueOf(min) -> "$label must be at least $min"
            value > BigInteger.valueOf(max) -> "$label must be at most $max"
            else -> null
        }
    }
}
