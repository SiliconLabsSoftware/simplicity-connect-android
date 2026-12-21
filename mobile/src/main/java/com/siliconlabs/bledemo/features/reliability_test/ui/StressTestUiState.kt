package com.siliconlabs.bledemo.features.reliability_test.ui

import com.siliconlabs.bledemo.features.reliability_test.data.DiscoveredGattService
import com.siliconlabs.bledemo.features.reliability_test.data.GattServiceOption
import com.siliconlabs.bledemo.features.reliability_test.data.LogEntry
import com.siliconlabs.bledemo.features.reliability_test.data.PhyOption
import com.siliconlabs.bledemo.features.reliability_test.data.ScannedDevice
import com.siliconlabs.bledemo.features.reliability_test.data.TargetDevice
import com.siliconlabs.bledemo.features.reliability_test.data.TestCase
import com.siliconlabs.bledemo.features.reliability_test.data.TestData
import com.siliconlabs.bledemo.features.reliability_test.data.TestResult
import com.siliconlabs.bledemo.features.reliability_test.data.TestRoundGroup
import com.siliconlabs.bledemo.features.reliability_test.data.TestStep
import com.siliconlabs.bledemo.features.reliability_test.data.Uuids

/**
 * Reliability-test UI state.
 * Named distinctly (not [UiState]) to avoid kapt stub / incremental classpath clashes.
 */
data class StressTestUiState(
    val screen: AppScreen = AppScreen.DEVICE_SELECT,
    val scannedDevices: List<ScannedDevice> = emptyList(),
    val selectedAddresses: Set<String> = emptySet(),
    /** Case-insensitive device-name filter; empty = show full scan list. */
    val deviceNameQuery: String = "",
    val isScanning: Boolean = false,
    val scanError: String? = null,
    val isDiscovering: Boolean = false,
    val discoveryStatus: String = "",
    val showDeviceMismatchDialog: Boolean = false,
    val availableGattServices: List<DiscoveredGattService> = emptyList(),
    val selectedCustomServiceUuid: String? = null,
    val selectedDevices: List<TargetDevice> = emptyList(),
    val pairAndBond: Boolean = false,
    val connectionPhy: PhyOption = PhyOption.LE_1M,
    val gattDataTesting: Boolean = true,
    val mtuSize: String = "100",
    val supportedService: GattServiceOption = GattServiceOption.CUSTOM,
    val customServiceUuid: String = Uuids.CUSTOM_SERVICE_DEFAULT,
    val customWriteCharUuid: String = Uuids.CUSTOM_WRITE_DEFAULT,
    val customNotifyCharUuid: String = Uuids.CUSTOM_NOTIFY_DEFAULT,
    val testCase: TestCase = TestCase.WRITE_NOTIFY,
    val numLoopsGattTest: String = "3",
    val delayBetweenGattTests: String = "3000",
    val writeDataSize: String = "5",
    val expectedNotificationsSize: String = "5",
    val mainLoopNumber: String = "5",
    val connectionDuration: String = "3000",
    val delayBetweenMainLoops: String = "1000",
    val advanced: AdvancedControlsState = AdvancedControlsState(),
    val validationError: String? = null,
    val isRunning: Boolean = false,
    val status: String = "Select devices to begin",
    val logs: List<LogEntry> = emptyList(),
    val steps: List<TestStep> = emptyList(),
    val currentDevice: String = "",
    val deviceIndex: Int = 0,
    val deviceCount: Int = 0,
    val mainLoop: Int = 0,
    val mainLoopTotal: Int = 0,
    val liveResults: List<TestResult> = emptyList(),
    val roundGroups: List<TestRoundGroup> = emptyList(),
    val lastResults: TestData? = null,
    /** Non-null while a Reliability Activity Log session can be opened live. */
    val activityLogSessionKey: String? = null,
)
