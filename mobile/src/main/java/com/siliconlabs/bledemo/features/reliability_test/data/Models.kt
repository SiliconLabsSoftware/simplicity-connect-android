package com.siliconlabs.bledemo.features.reliability_test.data

import com.google.gson.annotations.SerializedName

object Uuids {
    object SimplePeripheral {
        const val SERVICE = "0000FFF0-0000-1000-8000-00805F9B34FB"
        const val CHAR1 = "0000FFF1-0000-1000-8000-00805F9B34FB"
        const val CHAR3 = "0000FFF3-0000-1000-8000-00805F9B34FB"
        const val CHAR4 = "0000FFF4-0000-1000-8000-00805F9B34FB"
    }

    object Terminal {
        const val SERVICE = "F000C0C0-0451-4000-B000-000000000000"
        const val DATA_IN = "F000C0C1-0451-4000-B000-000000000000"
        const val DATA_OUT = "F000C0C2-0451-4000-B000-000000000000"
    }

    const val CUSTOM_SERVICE_DEFAULT = "de8a5aac-a99b-c315-0c80-60d4cbb51224"
    const val CUSTOM_WRITE_DEFAULT = "5b026510-4088-c297-46d8-be6c736a087a"
    const val CUSTOM_NOTIFY_DEFAULT = "61a885a4-41c3-60d0-9a53-6d652a70d29c"

    const val CCCD = "00002902-0000-1000-8000-00805F9B34FB"
}

enum class GattServiceOption(
    val label: String,
) {
    SIMPLE_PERIPHERAL("Simple GATT Profiles"),
    DATA_STREAM("Data Stream"),
    CUSTOM("Custom"),
    ;

    companion object {
        fun fromLabel(label: String) = entries.firstOrNull { it.label == label } ?: CUSTOM
    }
}

enum class TestCase(
    val label: String,
) {
    WRITE_NOTIFY("write & receive notification"),
    WRITE_READ("write & read"),
    ;

    companion object {
        fun fromLabel(label: String) = entries.firstOrNull { it.label == label } ?: WRITE_NOTIFY
    }
}

enum class PhyOption(
    val value: Int,
    val label: String,
) {
    NO_PREFERENCE(0, "NO PREFERENCE"),
    LE_1M(1, "1M"),
    LE_2M(2, "2M"),
    LE_CODED(3, "LE CODED"),
    ;

    companion object {
        fun fromValue(v: Int) = entries.firstOrNull { it.value == v } ?: LE_1M
    }
}

enum class StopCondition(
    val label: String,
) {
    CONTINUE_ON_FAIL("Continue on fail"),
    STOP_ON_FIRST_FAIL("Stop on first fail"),
    STOP_AFTER_CONSECUTIVE_FAILS("Stop after X consecutive fails"),
    ;

    companion object {
        fun fromLabel(label: String) = entries.firstOrNull { it.label == label } ?: CONTINUE_ON_FAIL

        fun fromNameOrLabel(raw: String) =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
                ?: fromLabel(raw)
    }
}

/** How GATT write payloads are generated during reliability testing. */
enum class PayloadMode(
    val label: String,
) {
    RANDOM("Random"),
    FIXED_HEX("Fixed hex payload"),
    RANDOM_WITH_FIXED_SEED("Random with fixed seed"),
    ;

    companion object {
        fun fromLabel(label: String) = entries.firstOrNull { it.label == label } ?: RANDOM

        fun fromNameOrLabel(raw: String) =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
                ?: fromLabel(raw)
    }
}

/** User-selected Advanced Controls operation (radio choice). */
enum class GattOperationChoice(
    val label: String,
) {
    READ("Read"),
    WRITE("Write"),
    NOTIFY("Notify"),
    ;

    companion object {
        fun fromLabel(label: String) = entries.firstOrNull { it.label.equals(label, ignoreCase = true) } ?: WRITE

        fun fromNameOrLabel(raw: String) =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
                ?: fromLabel(raw)
    }
}

/**
 * Supported GATT operations for a characteristic in Advanced Controls.
 * Derived from characteristic properties; used to show/hide operation radios.
 */
enum class GattSupportedOperations(
    val label: String,
) {
    READ("Read"),
    WRITE("Write"),
    NOTIFY("Notify"),
    READ_WRITE("Read & Write"),
    READ_NOTIFY("Read & Notify"),
    WRITE_NOTIFY("Write & Notify"),
    READ_WRITE_NOTIFY("Read, Write & Notify"),
    ;

    val supportsRead: Boolean
        get() =
            this == READ ||
                this == READ_WRITE ||
                this == READ_NOTIFY ||
                this == READ_WRITE_NOTIFY

    val supportsWrite: Boolean
        get() =
            this == WRITE ||
                this == READ_WRITE ||
                this == WRITE_NOTIFY ||
                this == READ_WRITE_NOTIFY

    val supportsNotify: Boolean
        get() =
            this == NOTIFY ||
                this == READ_NOTIFY ||
                this == WRITE_NOTIFY ||
                this == READ_WRITE_NOTIFY

    fun availableChoices(): List<GattOperationChoice> =
        buildList {
            if (supportsRead) add(GattOperationChoice.READ)
            if (supportsWrite) add(GattOperationChoice.WRITE)
            if (supportsNotify) add(GattOperationChoice.NOTIFY)
        }

    companion object {
        fun fromFlags(
            canRead: Boolean,
            canWrite: Boolean,
            canNotify: Boolean,
        ): GattSupportedOperations? =
            when {
                canRead && canWrite && canNotify -> READ_WRITE_NOTIFY
                canRead && canWrite -> READ_WRITE
                canRead && canNotify -> READ_NOTIFY
                canWrite && canNotify -> WRITE_NOTIFY
                canRead -> READ
                canWrite -> WRITE
                canNotify -> NOTIFY
                else -> null
            }

        fun fromLabel(label: String) = entries.firstOrNull { it.label.equals(label, ignoreCase = true) }

        fun fromNameOrLabel(raw: String) =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
                ?: fromLabel(raw)
                // Legacy single-operation export values.
                ?: when (raw.trim().uppercase()) {
                    "READ" -> READ
                    "WRITE" -> WRITE
                    "NOTIFY" -> NOTIFY
                    else -> null
                }
    }
}

/** Write request type for Advanced Controls Write configuration. */
enum class WriteMethod(
    val label: String,
) {
    WITH_RESPONSE("With Response"),
    WITHOUT_RESPONSE("Without Response"),
    ;

    companion object {
        fun fromLabel(label: String) = entries.firstOrNull { it.label == label } ?: WITH_RESPONSE

        fun fromNameOrLabel(raw: String) =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
                ?: fromLabel(raw)
    }
}

const val NOTIFICATION_TIMEOUT_MS = 20_000L
const val SCAN_TIMEOUT_MS = 12_000L
const val DISCOVER_TIMEOUT_MS = 10_000L

/** Extra scan attempts after a timeout (total attempts = 1 + retries). */
const val SCAN_RETRY_COUNT = 1

/** Pause before each scan retry so the peripheral can resume advertising. */
const val SCAN_RETRY_DELAY_MS = 500L

/** Pause after GATT close so the next loop's scan is not racing re-advertise. */
const val POST_DISCONNECT_SETTLE_MS = 2_000L
const val CONNECT_TIMEOUT_MS = 5_000L
const val DISCONNECT_TIMEOUT_MS = 5_000L
const val WRITE_TIMEOUT_MS = 3_000L

data class TargetDevice(
    val name: String,
    val address: String? = null,
)

/** How a scanned advertisement relates to Bluetooth Mesh (if at all). */
enum class MeshAdvertisementKind {
    NONE,
    PROVISIONING,
    PROXY,
    BEACON,
}

data class ScannedDevice(
    val name: String,
    val address: String,
    val rssi: Int,
    val meshKind: MeshAdvertisementKind = MeshAdvertisementKind.NONE,
) {
    val isMesh: Boolean get() = meshKind != MeshAdvertisementKind.NONE
}

/** A discovered GATT characteristic (UUID only). */
data class DiscoveredGattChar(
    val uuid: String,
)

/** GATT service with characteristics grouped for custom stress-test selection. */
data class DiscoveredGattService(
    val serviceUuid: String,
    val writeChars: List<DiscoveredGattChar>,
    val notifyChars: List<DiscoveredGattChar>,
    val readWriteChars: List<DiscoveredGattChar>,
    /** Read-capable characteristics (for Advanced Controls operation filtering). */
    val readChars: List<DiscoveredGattChar> = emptyList(),
    /**
     * Every characteristic on the service, including ones with no read/write/notify
     * property, so the Advanced controls can list the full GATT layout.
     */
    val allChars: List<DiscoveredGattChar> = emptyList(),
) {
    /** Stable signature used to compare GATT layout across devices. */
    fun fingerprint(): String =
        buildString {
            append(TestUtils.normalizeUuid(serviceUuid))
            append("|W:")
            append(writeChars.map { TestUtils.normalizeUuid(it.uuid) }.sorted().joinToString(","))
            append("|N:")
            append(notifyChars.map { TestUtils.normalizeUuid(it.uuid) }.sorted().joinToString(","))
            append("|RW:")
            append(readWriteChars.map { TestUtils.normalizeUuid(it.uuid) }.sorted().joinToString(","))
            append("|ALL:")
            append(allChars.map { TestUtils.normalizeUuid(it.uuid) }.sorted().joinToString(","))
        }

    /** All unique characteristic UUIDs discovered on this service. */
    fun allCharacteristicUuids(): List<String> =
        (allChars + readChars + writeChars + notifyChars + readWriteChars)
            .map { it.uuid }
            .distinct()

    /** Supported operation flags for [charUuid] on this service. */
    fun operationSupportFor(charUuid: String): GattSupportedOperations? {
        val normalized = TestUtils.normalizeUuid(charUuid)
        val canRead =
            readChars.any { TestUtils.normalizeUuid(it.uuid) == normalized } ||
                readWriteChars.any { TestUtils.normalizeUuid(it.uuid) == normalized }
        val canWrite =
            writeChars.any { TestUtils.normalizeUuid(it.uuid) == normalized } ||
                readWriteChars.any { TestUtils.normalizeUuid(it.uuid) == normalized }
        val canNotify = notifyChars.any { TestUtils.normalizeUuid(it.uuid) == normalized }
        return GattSupportedOperations.fromFlags(canRead, canWrite, canNotify)
    }
}

object GattDiscoveryUtils {
    fun deviceFingerprint(services: List<DiscoveredGattService>): String = services.map { it.fingerprint() }.sorted().joinToString(";")
}

data class DeviceGattDiscoveryResult(
    val address: String,
    val deviceName: String,
    val services: List<DiscoveredGattService>,
)

data class TestParams(
    val devices: List<TargetDevice> = emptyList(),
    val pairAndBond: Boolean = false,
    val connectionPhy: Int = PhyOption.LE_1M.value,
    val gattDataTesting: Boolean = true,
    val mtuSize: Int = 100,
    val supportedService: GattServiceOption = GattServiceOption.CUSTOM,
    val customServiceUuid: String = Uuids.CUSTOM_SERVICE_DEFAULT,
    val customWriteCharUuid: String = Uuids.CUSTOM_WRITE_DEFAULT,
    val customNotifyCharUuid: String = Uuids.CUSTOM_NOTIFY_DEFAULT,
    val testCase: TestCase = TestCase.WRITE_NOTIFY,
    val delayBetweenGattTests: Long = 3000,
    val connectionDuration: Long = 3000,
    val delayBetweenMainLoops: Long = 1000,
    val writeDataSize: Int = 5,
    val expectedNotificationsSize: Int = 5,
    val numLoopsGattTest: Int = 3,
    val mainLoopNumber: Int = 5,
    val scanTimeoutMs: Long = SCAN_TIMEOUT_MS,
    val discoverTimeoutMs: Long = DISCOVER_TIMEOUT_MS,
    val connectTimeoutMs: Long = CONNECT_TIMEOUT_MS,
    val disconnectTimeoutMs: Long = DISCONNECT_TIMEOUT_MS,
    val stopCondition: StopCondition = StopCondition.CONTINUE_ON_FAIL,
    val consecutiveFailLimit: Int = 3,
    val connectRetryCount: Int = 0,
    val payloadMode: PayloadMode = PayloadMode.RANDOM,
    val fixedHexPayload: String = "",
    val payloadSeed: Long = 0L,
    /** Advanced controls: service that owns [operationCharUuid]. Blank when not used. */
    val operationServiceUuid: String = "",
    /** Advanced controls: characteristic the selected operation runs on. Blank when not used. */
    val operationCharUuid: String = "",
    val selectedOperation: GattOperationChoice = GattOperationChoice.WRITE,
    val writeMethod: WriteMethod = WriteMethod.WITH_RESPONSE,
) {
    val devicesNameList: List<String> get() = devices.map { it.name }

    /**
     * True when the engine should run [selectedOperation] on [operationCharUuid].
     * Independent of [gattDataTesting]: Advanced-only runs are allowed with GATT testing off
     * (no base GATT write path). UUIDs are blanked by the ViewModel when Extras is off.
     */
    val hasAdvancedOperation: Boolean
        get() = operationServiceUuid.isNotBlank() && operationCharUuid.isNotBlank()
}

/**
 * Portable GATT Stability / Reliability test configuration (no device selection).
 * Used for Configuration screen export / import JSON.
 */
data class GattStabilityConfiguration(
    val version: Int = CURRENT_VERSION,
    @SerializedName("pair_and_bond") val pairAndBond: Boolean = false,
    @SerializedName("connection_phy") val connectionPhy: Int = PhyOption.LE_1M.value,
    @SerializedName("gatt_data_testing") val gattDataTesting: Boolean = true,
    @SerializedName("mtu_size") val mtuSize: String = "100",
    @SerializedName("supported_service") val supportedService: String = GattServiceOption.CUSTOM.name,
    @SerializedName("custom_service_uuid") val customServiceUuid: String = Uuids.CUSTOM_SERVICE_DEFAULT,
    @SerializedName("custom_write_char_uuid") val customWriteCharUuid: String = Uuids.CUSTOM_WRITE_DEFAULT,
    @SerializedName("custom_notify_char_uuid") val customNotifyCharUuid: String = Uuids.CUSTOM_NOTIFY_DEFAULT,
    @SerializedName("test_case") val testCase: String = TestCase.WRITE_NOTIFY.name,
    @SerializedName("num_loops_gatt_test") val numLoopsGattTest: String = "3",
    @SerializedName("delay_between_gatt_tests_ms") val delayBetweenGattTests: String = "3000",
    @SerializedName("write_data_size") val writeDataSize: String = "5",
    @SerializedName("expected_notifications_size") val expectedNotificationsSize: String = "5",
    @SerializedName("main_loop_number") val mainLoopNumber: String = "5",
    @SerializedName("connection_duration_ms") val connectionDuration: String = "3000",
    @SerializedName("delay_between_main_loops_ms") val delayBetweenMainLoops: String = "1000",
    @SerializedName("extras_enabled") val extrasEnabled: Boolean = false,
    @SerializedName("scan_timeout_ms") val scanTimeoutMs: String = SCAN_TIMEOUT_MS.toString(),
    @SerializedName("discover_timeout_ms") val discoverTimeoutMs: String = DISCOVER_TIMEOUT_MS.toString(),
    @SerializedName("connect_timeout_ms") val connectTimeoutMs: String = CONNECT_TIMEOUT_MS.toString(),
    @SerializedName("disconnect_timeout_ms") val disconnectTimeoutMs: String = DISCONNECT_TIMEOUT_MS.toString(),
    @SerializedName("stop_condition") val stopCondition: String = StopCondition.CONTINUE_ON_FAIL.name,
    @SerializedName("consecutive_fail_limit") val consecutiveFailLimit: String = "3",
    @SerializedName("connect_retry_count") val connectRetryCount: String = "0",
    @SerializedName("gatt_operation") val gattOperation: String = GattSupportedOperations.WRITE.name,
    @SerializedName("selected_operation") val selectedOperation: String = GattOperationChoice.WRITE.name,
    @SerializedName("write_method") val writeMethod: String = WriteMethod.WITH_RESPONSE.name,
    @SerializedName("operation_char_uuid") val operationCharUuid: String = "",
    @SerializedName("operation_service_uuid") val operationServiceUuid: String = "",
    @SerializedName("payload_mode") val payloadMode: String = PayloadMode.RANDOM.name,
    @SerializedName("fixed_hex_payload") val fixedHexPayload: String = "",
    @SerializedName("payload_seed") val payloadSeed: String = "0",
) {
    companion object {
        const val CURRENT_VERSION = 1
    }
}

/** One expandable section on the run screen: a main-loop round on a specific device. */
data class TestRoundGroup(
    val key: String,
    val title: String,
    val subtitle: String,
    val isActive: Boolean = false,
    val results: List<TestResult> = emptyList(),
    val expanded: Boolean = true,
)

data class TestResult(
    @SerializedName("main_loop_number") var mainLoopNumber: Int = 0,
    @SerializedName("device_name") var deviceName: String = "",
    var connection: Boolean? = null,
    var bonded: Boolean? = null,
    var disconnected: Boolean? = null,
    @SerializedName("gatt_test_loop_number") var gattTestLoopNumber: Int? = null,
    var write: Boolean? = null,
    @SerializedName("got_expected_notification") var gotExpectedNotification: Boolean? = null,
    @SerializedName("read_expected_value") var readExpectedValue: Boolean? = null,
    var read: Boolean? = null,
    @SerializedName("test_pass") var testPass: Boolean = true,
    @SerializedName("error_message") var errorMessage: String? = null,
    @SerializedName("connection_duration_ms") var connectionDurationMs: Double? = null,
)

data class TestInfo(
    val date: String,
    val platform: String = "android",
    @SerializedName("device_model") val deviceModel: String,
    @SerializedName("os_version") val osVersion: String,
    @SerializedName("app_version") val appVersion: String,
    @SerializedName("total_execution_time_ms") var totalExecutionTimeMs: Double = 0.0,
)

data class TestParametersSnapshot(
    @SerializedName("devices_list") val devicesList: List<String>,
    @SerializedName("num_of_devices") val numOfDevices: Int,
    @SerializedName("num_of_main_loops") val numOfMainLoops: Int,
    @SerializedName("gatt_testing_selected") val gattTestingSelected: Boolean,
    @SerializedName("test_case") val testCase: String?,
    @SerializedName("supported_profile") val supportedProfile: String,
    @SerializedName("num_of_gatt_loops") val numOfGattLoops: Int,
    @SerializedName("pair_and_bond") val pairAndBond: Boolean,
)

data class TestData(
    val info: TestInfo,
    @SerializedName("test_parameters") val testParameters: TestParametersSnapshot,
    val results: MutableList<TestResult> = mutableListOf(),
)

enum class LogLevel { INFO, SUCCESS, WARNING, ERROR }

data class LogEntry(
    val message: String,
    val level: LogLevel,
    val timestampMs: Long = System.currentTimeMillis(),
)

data class TestStep(
    val id: String,
    val title: String,
    val desc: String,
    var progress: Float = 0f,
    val totalRounds: Int = 1,
    var currentRound: Int = 0,
)

object StepIds {
    const val SCAN = "scan"
    const val CONNECT = "connect"
    const val PAIR_AND_BOND = "pairAndBond"
    const val GATT_TESTING = "gattTesting"
    const val DISCONNECT = "disconnect"
}
