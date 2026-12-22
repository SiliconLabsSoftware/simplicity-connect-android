package com.siliconlabs.bledemo.features.reliability_test.data

import android.content.Context
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogMessageFormatter
import com.siliconlabs.bledemo.features.activity_log.data.model.ActivityLogEntry

/**
 * Maps GATT Reliability run artifacts into [ActivityLogEntry] records.
 * Full fidelity: config, every engine log line, every round result, final summary.
 */
class ReliabilityActivityLogFormatter(
    private val context: Context,
) {
    fun configEntry(params: TestParams): ActivityLogEntry {
        val devices =
            params.devices.joinToString("\n") { device ->
                val address = device.address?.ifBlank { null } ?: "—"
                "- ${device.name} ($address)"
            }
        val phyLabel = PhyOption.fromValue(params.connectionPhy).label
        val details =
            buildString {
                appendLine("Devices (${params.devices.size}):")
                appendLine(devices.ifBlank { "- (none)" })
                appendLine("Pair and bond: ${params.pairAndBond}")
                appendLine("PHY: $phyLabel")
                appendLine("GATT data testing: ${params.gattDataTesting}")
                appendLine("Main loops: ${params.mainLoopNumber}")
                appendLine("Delay between main loops (ms): ${params.delayBetweenMainLoops}")
                if (params.gattDataTesting) {
                    appendLine("Test case: ${params.testCase.label}")
                    appendLine("Service UUID: ${params.customServiceUuid}")
                    appendLine("Write characteristic UUID: ${params.customWriteCharUuid}")
                    appendLine("Notify characteristic UUID: ${params.customNotifyCharUuid}")
                    appendLine("GATT iterations: ${params.numLoopsGattTest}")
                    appendLine("Delay between GATT iterations (ms): ${params.delayBetweenGattTests}")
                    appendLine("MTU: ${params.mtuSize}")
                    appendLine("Write data size: ${params.writeDataSize}")
                    appendLine("Expected notification size: ${params.expectedNotificationsSize}")
                    if (params.hasAdvancedOperation) {
                        appendLine("Advanced characteristic UUID: ${params.operationCharUuid}")
                        appendLine("Advanced service UUID: ${params.operationServiceUuid}")
                        appendLine("Advanced operation: ${params.selectedOperation.label}")
                        if (params.selectedOperation == GattOperationChoice.WRITE) {
                            appendLine("Write method: ${params.writeMethod.label}")
                        }
                    }
                } else {
                    appendLine("Connection duration (ms): ${params.connectionDuration}")
                    if (params.hasAdvancedOperation) {
                        appendLine("Advanced-only (GATT data testing off)")
                        appendLine("Advanced characteristic UUID: ${params.operationCharUuid}")
                        appendLine("Advanced service UUID: ${params.operationServiceUuid}")
                        appendLine("Advanced operation: ${params.selectedOperation.label}")
                        if (params.selectedOperation == GattOperationChoice.WRITE) {
                            appendLine("Write method: ${params.writeMethod.label}")
                        }
                    }
                }
                appendLine("Scan timeout (ms): ${params.scanTimeoutMs}")
                appendLine("Discover timeout (ms): ${params.discoverTimeoutMs}")
                appendLine("Connect timeout (ms): ${params.connectTimeoutMs}")
                appendLine("Disconnect timeout (ms): ${params.disconnectTimeoutMs}")
                appendLine("Stop condition: ${params.stopCondition.label}")
                appendLine("Consecutive fail limit: ${params.consecutiveFailLimit}")
                appendLine("Connect retry count: ${params.connectRetryCount}")
                appendLine("Payload mode: ${params.payloadMode.label}")
                when (params.payloadMode) {
                    PayloadMode.FIXED_HEX -> {
                        append("Fixed hex payload: ${params.fixedHexPayload}")
                    }

                    PayloadMode.RANDOM_WITH_FIXED_SEED -> {
                        append("Payload seed: ${params.payloadSeed}")
                    }

                    PayloadMode.RANDOM -> {
                        append("Payload seed: —")
                    }
                }
            }
        return ActivityLogEntry(
            time = ActivityLogMessageFormatter.formatTime(System.currentTimeMillis()),
            title = context.getString(R.string.reliability_test_activity_log_config_title),
            details = details,
        )
    }

    fun fromLogEntry(entry: LogEntry): ActivityLogEntry {
        val time = ActivityLogMessageFormatter.formatTime(entry.timestampMs)
        return ActivityLogEntry(
            time = time,
            title = entry.level.name,
            details = entry.message,
        )
    }

    fun fromTestResult(result: TestResult): ActivityLogEntry {
        val outcome =
            if (result.testPass) {
                context.getString(R.string.reliability_test_activity_log_round_pass)
            } else {
                context.getString(R.string.reliability_test_activity_log_round_fail)
            }
        val title =
            context.getString(
                R.string.reliability_test_activity_log_round_title,
                result.mainLoopNumber,
                outcome,
            )
        val details =
            buildString {
                appendLine("Device: ${result.deviceName}")
                appendLine("Main loop: ${result.mainLoopNumber}")
                appendLine("Passed: ${result.testPass}")
                appendLine("Connection: ${result.connection}")
                appendLine("Bonded: ${result.bonded}")
                appendLine("Disconnected: ${result.disconnected}")
                appendLine("GATT loop: ${result.gattTestLoopNumber}")
                appendLine("Write: ${result.write}")
                appendLine("Got expected notification: ${result.gotExpectedNotification}")
                appendLine("Read expected value: ${result.readExpectedValue}")
                appendLine("Read: ${result.read}")
                appendLine("Connection duration (ms): ${result.connectionDurationMs}")
                val error = result.errorMessage?.takeIf { it.isNotBlank() }
                if (error != null) {
                    append("Error: $error")
                } else {
                    append("Error: —")
                }
            }
        return ActivityLogEntry(
            time = ActivityLogMessageFormatter.formatTime(System.currentTimeMillis()),
            title = title,
            details = details,
        )
    }

    fun summaryEntry(data: TestData): ActivityLogEntry {
        val results = data.results
        val passed = results.count { it.testPass }
        val total = results.size
        val info = data.info
        val params = data.testParameters
        val details =
            buildString {
                appendLine("Passed: $passed / $total")
                appendLine("Date: ${info.date}")
                appendLine("Platform: ${info.platform}")
                appendLine("Device model: ${info.deviceModel}")
                appendLine("OS version: ${info.osVersion}")
                appendLine("App version: ${info.appVersion}")
                appendLine("Total execution time (ms): ${info.totalExecutionTimeMs}")
                appendLine("Devices (${params.numOfDevices}): ${params.devicesList.joinToString(", ")}")
                appendLine("Main loops: ${params.numOfMainLoops}")
                appendLine("GATT testing: ${params.gattTestingSelected}")
                appendLine("Test case: ${params.testCase ?: "—"}")
                appendLine("Profile: ${params.supportedProfile}")
                appendLine("GATT loops: ${params.numOfGattLoops}")
                append("Pair and bond: ${params.pairAndBond}")
            }
        return ActivityLogEntry(
            time = ActivityLogMessageFormatter.formatTime(System.currentTimeMillis()),
            title = context.getString(R.string.reliability_test_activity_log_summary_title),
            details = details,
        )
    }

    fun deviceLabel(devices: List<TargetDevice>): String {
        if (devices.isEmpty()) return context.getString(R.string.unknown)
        val joined = devices.joinToString(", ") { it.name.ifBlank { context.getString(R.string.unknown) } }
        return joined.take(MAX_DEVICE_LABEL_LENGTH)
    }

    fun endReasonLabel(endReason: String): String =
        when (endReason) {
            END_REASON_FINISHED -> {
                context.getString(R.string.reliability_test_activity_log_end_finished)
            }

            END_REASON_STOPPED -> {
                context.getString(R.string.reliability_test_activity_log_end_stopped)
            }

            END_REASON_BACK -> {
                context.getString(R.string.reliability_test_activity_log_end_back)
            }

            END_REASON_DESTROYED -> {
                context.getString(R.string.reliability_test_activity_log_end_destroyed)
            }

            else -> {
                endReason
            }
        }

    companion object {
        const val END_REASON_FINISHED = "finished"
        const val END_REASON_STOPPED = "stopped"
        const val END_REASON_BACK = "back"
        const val END_REASON_DESTROYED = "destroyed"
        private const val MAX_DEVICE_LABEL_LENGTH = 120
    }
}
