package com.siliconlabs.bledemo.features.reliability_test.ui

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogDemoTypes
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogRepository
import com.siliconlabs.bledemo.features.reliability_test.ble.BleDeviceScanner
import com.siliconlabs.bledemo.features.reliability_test.ble.BleGattDiscovery
import com.siliconlabs.bledemo.features.reliability_test.ble.BleStressEngine
import com.siliconlabs.bledemo.features.reliability_test.data.CONNECT_TIMEOUT_MS
import com.siliconlabs.bledemo.features.reliability_test.data.DISCONNECT_TIMEOUT_MS
import com.siliconlabs.bledemo.features.reliability_test.data.DISCOVER_TIMEOUT_MS
import com.siliconlabs.bledemo.features.reliability_test.data.DiscoveredGattService
import com.siliconlabs.bledemo.features.reliability_test.data.GattDiscoveryUtils
import com.siliconlabs.bledemo.features.reliability_test.data.GattOperationChoice
import com.siliconlabs.bledemo.features.reliability_test.data.GattServiceOption
import com.siliconlabs.bledemo.features.reliability_test.data.GattStabilityConfiguration
import com.siliconlabs.bledemo.features.reliability_test.data.GattSupportedOperations
import com.siliconlabs.bledemo.features.reliability_test.data.LogEntry
import com.siliconlabs.bledemo.features.reliability_test.data.PayloadMode
import com.siliconlabs.bledemo.features.reliability_test.data.PhyOption
import com.siliconlabs.bledemo.features.reliability_test.data.ReliabilityActivityLogFormatter
import com.siliconlabs.bledemo.features.reliability_test.data.SCAN_TIMEOUT_MS
import com.siliconlabs.bledemo.features.reliability_test.data.ScannedDevice
import com.siliconlabs.bledemo.features.reliability_test.data.StopCondition
import com.siliconlabs.bledemo.features.reliability_test.data.TargetDevice
import com.siliconlabs.bledemo.features.reliability_test.data.TestCase
import com.siliconlabs.bledemo.features.reliability_test.data.TestData
import com.siliconlabs.bledemo.features.reliability_test.data.TestParams
import com.siliconlabs.bledemo.features.reliability_test.data.TestResult
import com.siliconlabs.bledemo.features.reliability_test.data.TestRoundGroup
import com.siliconlabs.bledemo.features.reliability_test.data.TestStep
import com.siliconlabs.bledemo.features.reliability_test.data.TestUtils
import com.siliconlabs.bledemo.features.reliability_test.data.Uuids
import com.siliconlabs.bledemo.features.reliability_test.data.WriteMethod
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import kotlin.concurrent.thread

@HiltViewModel
class StressTestViewModel
    @Inject
    constructor(
        application: Application,
        private val activityLogRepository: ActivityLogRepository,
    ) : AndroidViewModel(application),
        BleStressEngine.Listener,
        BleDeviceScanner.Listener {
        companion object {
            const val TEST_PAGER_IOP = 0
            const val TEST_PAGER_RELIABILITY = 1

            /** Matches [androidx.core.content.FileProvider] authority in AndroidManifest. */
            private const val FILE_PROVIDER_AUTHORITY = "com.siliconlabs.bledemo.provider"

            /** Ignore rapid Refresh taps for clear-list / restart scheduling. */
            private const val REFRESH_DEBOUNCE_MS = 1_200L

            /**
             * Minimum gap between [BleDeviceScanner.start] calls when scan is stopped.
             * Android allows roughly 5 startScan registrations per ~30s.
             */
            private const val SCAN_RESTART_COOLDOWN_MS = 8_000L

            /** Sliding window used to stay under Android's startScan throttle. */
            private const val SCAN_START_WINDOW_MS = 30_000L

            /** Max startScan attempts inside [SCAN_START_WINDOW_MS] (leave headroom under ~5). */
            private const val MAX_SCAN_STARTS_PER_WINDOW = 3

            /** Delay before retrying after SCAN_FAILED_* throttle errors. */
            private const val SCAN_THROTTLE_RETRY_MS = 30_000L
        }

        private val appContext = application.applicationContext
        private val engine = BleStressEngine(appContext)
        private val scanner = BleDeviceScanner(appContext)
        private val gattDiscovery = BleGattDiscovery(appContext)
        private val activityLogFormatter = ReliabilityActivityLogFormatter(appContext)
        private val _state = MutableStateFlow(StressTestUiState())
        val state: StateFlow<StressTestUiState> = _state.asStateFlow()

        /** Last IOP / Reliability tab inside the Test bottom-nav destination. */
        @Volatile
        private var testPagerIndex: Int = TEST_PAGER_IOP

        private var currentSessionId: String? = null
        private var sessionLogKey: String? = null
        private var sessionStartTime: Long = 0L
        private var sessionArchived: Boolean = true
        private var sessionDevices: List<TargetDevice> = emptyList()
        private var sessionParams: TestParams? = null
        private var userRequestedStop: Boolean = false

        private val mainHandler = Handler(Looper.getMainLooper())
        private var lastRefreshAtElapsedMs = 0L
        private var lastForcedRestartAtElapsedMs = 0L
        private var scanRetryRunnable: Runnable? = null

        /** ElapsedRealtime timestamps of recent [BleDeviceScanner.start] calls. */
        private val recentScanStartAtElapsedMs = ArrayDeque<Long>()

        /** Synthetic key for live [LogFragment] polling (`gatt_reliability:$id`). */
        fun liveActivityLogKey(): String? = sessionLogKey

        init {
            engine.setListener(this)
            scanner.setListener(this)
        }

        fun update(block: (StressTestUiState) -> StressTestUiState) {
            _state.update(block)
        }

        fun setTestPagerIndex(index: Int) {
            testPagerIndex = index.coerceIn(TEST_PAGER_IOP, TEST_PAGER_RELIABILITY)
        }

        /**
         * Tab to show when the Test bottom-nav item is opened again.
         * Prefer Reliability whenever a GATT reliability session UI is active or finished
         * so the user returns to that screen (e.g. completed status) instead of IOP.
         */
        fun preferredTestPagerIndex(): Int {
            val s = _state.value
            val reliabilitySessionVisible =
                s.screen == AppScreen.CONFIGURATION ||
                    s.screen == AppScreen.TEST_RUN ||
                    s.isRunning ||
                    s.lastResults != null
            return if (reliabilitySessionVisible) TEST_PAGER_RELIABILITY else testPagerIndex
        }

        /**
         * Start (or keep) device selection scanning.
         * If a scan session is already alive, does not stop/start (avoids OS throttle).
         */
        fun startDeviceScan() {
            requestBleScanStart(forceRestart = false, userInitiated = false)
        }

        /**
         * Refresh button:
         * - Debounced; rapid taps show a short wait hint (no extra startScan).
         * - Alive scan session: clear the device list only (no stop/start).
         * - Dead / stopped scan: rate-limited restart, or a single deferred start when
         *   Android's startScan throttle would be hit — so Refresh recovers without leaving
         *   the screen.
         */
        fun refreshDeviceScan() {
            val now = SystemClock.elapsedRealtime()
            _state.update { it.copy(validationError = null) }
            if (now - lastRefreshAtElapsedMs < REFRESH_DEBOUNCE_MS) {
                _state.update {
                    it.copy(
                        scanError = appContext.getString(R.string.reliability_test_refresh_wait),
                    )
                }
                return
            }
            lastRefreshAtElapsedMs = now

            if (scanner.isScanLikelyAlive()) {
                _state.update {
                    it.copy(scanError = null, validationError = null, isScanning = true)
                }
                scanner.clearResults()
                return
            }

            // Session missing or stale — recover without requiring leave/re-enter.
            requestBleScanStart(forceRestart = scanner.isScanning(), userInitiated = true)
        }

        fun stopDeviceScan() {
            cancelScheduledScanRetry()
            scanner.stop()
            _state.update { it.copy(isScanning = false) }
        }

        /**
         * Starts LE scan now when safe; otherwise schedules one deferred start so the user
         * is not stuck after ~5 rapid Refresh taps (Android startScan throttle).
         *
         * @param forceRestart stop an existing (likely stale) session before starting again.
         */
        private fun requestBleScanStart(
            forceRestart: Boolean,
            userInitiated: Boolean,
        ) {
            if (!forceRestart && scanner.isScanLikelyAlive()) {
                _state.update {
                    it.copy(scanError = null, validationError = null, isScanning = true)
                }
                if (userInitiated) scanner.clearResults()
                return
            }

            val now = SystemClock.elapsedRealtime()
            pruneRecentScanStarts(now)

            val cooldownRemaining = SCAN_RESTART_COOLDOWN_MS - (now - lastForcedRestartAtElapsedMs)
            val windowFull = recentScanStartAtElapsedMs.size >= MAX_SCAN_STARTS_PER_WINDOW
            if (cooldownRemaining > 0L || windowFull) {
                val windowWait =
                    if (windowFull) {
                        (
                            recentScanStartAtElapsedMs.firstOrNull()?.let { SCAN_START_WINDOW_MS - (now - it) }
                                ?: SCAN_THROTTLE_RETRY_MS
                        ).coerceAtLeast(1_000L)
                    } else {
                        0L
                    }
                val delayMs = maxOf(cooldownRemaining, windowWait, 1_000L)
                _state.update {
                    it.copy(
                        scanError =
                            appContext.getString(
                                if (windowFull) {
                                    R.string.reliability_test_scan_throttled
                                } else {
                                    R.string.reliability_test_scan_restarting
                                },
                            ),
                        validationError = null,
                        // Keep showing Scanning… when a session may still be registered.
                        isScanning = scanner.isScanning(),
                    )
                }
                scheduleScanStart(delayMs, stopFirst = forceRestart || scanner.isScanning())
                return
            }

            performBleScanStart(stopFirst = forceRestart || scanner.isScanning())
        }

        private fun performBleScanStart(stopFirst: Boolean = false) {
            if (!stopFirst && scanner.isScanLikelyAlive()) {
                _state.update {
                    it.copy(scanError = null, validationError = null, isScanning = true)
                }
                return
            }
            val now = SystemClock.elapsedRealtime()
            cancelScheduledScanRetry()
            if (stopFirst || scanner.isScanning()) {
                scanner.stop()
            }
            lastForcedRestartAtElapsedMs = now
            recentScanStartAtElapsedMs.addLast(now)
            pruneRecentScanStarts(now)

            _state.update { it.copy(scanError = null, validationError = null, isScanning = true) }
            scanner.start()
            if (!scanner.isScanning()) {
                // Synchronous failure (BT off) or startScan rejected; onScanError may also run.
                _state.update { it.copy(isScanning = false) }
                if (_state.value.screen == AppScreen.DEVICE_SELECT) {
                    scheduleScanStart(SCAN_THROTTLE_RETRY_MS, stopFirst = false)
                }
            }
        }

        private fun pruneRecentScanStarts(now: Long = SystemClock.elapsedRealtime()) {
            while (recentScanStartAtElapsedMs.isNotEmpty() &&
                now - recentScanStartAtElapsedMs.first() > SCAN_START_WINDOW_MS
            ) {
                recentScanStartAtElapsedMs.removeFirst()
            }
        }

        private fun cancelScheduledScanRetry() {
            scanRetryRunnable?.let { mainHandler.removeCallbacks(it) }
            scanRetryRunnable = null
        }

        /** Schedules a single scan start; coalesces overlapping Refresh / throttle retries. */
        private fun scheduleScanStart(
            delayMs: Long,
            stopFirst: Boolean = false,
        ) {
            cancelScheduledScanRetry()
            val delay = delayMs.coerceAtLeast(500L)
            val retry =
                Runnable {
                    scanRetryRunnable = null
                    if (_state.value.screen != AppScreen.DEVICE_SELECT) return@Runnable
                    if (!stopFirst && scanner.isScanLikelyAlive()) {
                        _state.update {
                            it.copy(scanError = null, isScanning = true)
                        }
                        return@Runnable
                    }
                    performBleScanStart(stopFirst = stopFirst || scanner.isScanning())
                }
            scanRetryRunnable = retry
            mainHandler.postDelayed(retry, delay)
        }

        private fun scheduleScanRetryAfterThrottle() {
            _state.update {
                it.copy(
                    scanError = appContext.getString(R.string.reliability_test_scan_throttled),
                    isScanning = false,
                )
            }
            // Always stop leftover registration before the deferred start.
            scheduleScanStart(SCAN_THROTTLE_RETRY_MS, stopFirst = true)
        }

        fun toggleDeviceSelection(device: ScannedDevice) {
            _state.update { s ->
                val next = s.selectedAddresses.toMutableSet()
                if (!next.add(device.address)) next.remove(device.address)
                s.copy(selectedAddresses = next)
            }
        }

        fun setDeviceNameQuery(query: String) {
            _state.update { it.copy(deviceNameQuery = query) }
        }

        fun goToConfiguration() {
            val s = _state.value
            val selected = s.scannedDevices.filter { it.address in s.selectedAddresses }
            if (selected.isEmpty()) {
                _state.update { it.copy(validationError = "Select at least one device") }
                return
            }
            setTestPagerIndex(TEST_PAGER_RELIABILITY)
            stopDeviceScan()
            _state.update {
                it.copy(
                    validationError = null,
                    isDiscovering = true,
                    discoveryStatus = "Discovering GATT on ${selected.size} device(s)…",
                    showDeviceMismatchDialog = false,
                )
            }

            thread(name = "GattDiscovery") {
                try {
                    val results =
                        selected.map { device ->
                            gattDiscovery.discover(device.address, device.name)
                        }

                    if (selected.size > 1) {
                        val fingerprints = results.map { GattDiscoveryUtils.deviceFingerprint(it.services) }
                        val mismatch = fingerprints.any { it != fingerprints.first() }
                        if (mismatch) {
                            _state.update {
                                it.copy(
                                    isDiscovering = false,
                                    discoveryStatus = "",
                                    showDeviceMismatchDialog = true,
                                )
                            }
                            return@thread
                        }
                    }

                    // Connect fail / timeout returns empty services — stay on Select Devices
                    // with error; do not restart scan (user can Refresh if needed).
                    if (results.any { it.services.isEmpty() }) {
                        _state.update {
                            it.copy(
                                isDiscovering = false,
                                discoveryStatus = "",
                                isScanning = false,
                                validationError =
                                    appContext.getString(
                                        R.string.reliability_test_gatt_discovery_failed,
                                    ),
                            )
                        }
                        return@thread
                    }

                    val services = results.first().services
                    // Services may now include read-only ones; prefer one the Custom test can write to.
                    val defaultService =
                        services.firstOrNull {
                            it.writeChars.isNotEmpty() || it.readWriteChars.isNotEmpty()
                        } ?: services.firstOrNull()
                    val defaultWrite =
                        defaultService?.writeChars?.firstOrNull()?.uuid
                            ?: defaultService?.readWriteChars?.firstOrNull()?.uuid
                    val defaultNotify = defaultService?.notifyChars?.firstOrNull()?.uuid
                    _state.update { s ->
                        val defaultServiceUuid = defaultService?.serviceUuid
                        s.copy(
                            isDiscovering = false,
                            discoveryStatus = "",
                            validationError = null,
                            selectedDevices = selected.map { d -> TargetDevice(d.name, d.address) },
                            availableGattServices = services,
                            selectedCustomServiceUuid = defaultServiceUuid,
                            customServiceUuid = defaultServiceUuid ?: Uuids.CUSTOM_SERVICE_DEFAULT,
                            customWriteCharUuid = defaultWrite ?: Uuids.CUSTOM_WRITE_DEFAULT,
                            customNotifyCharUuid = defaultNotify ?: Uuids.CUSTOM_NOTIFY_DEFAULT,
                            supportedService = GattServiceOption.CUSTOM,
                            advanced = s.advanced.withResolvedChar(services, defaultServiceUuid),
                            screen = AppScreen.CONFIGURATION,
                        )
                    }
                } catch (e: Exception) {
                    _state.update {
                        it.copy(
                            isDiscovering = false,
                            discoveryStatus = "",
                            isScanning = false,
                            validationError =
                                appContext.getString(
                                    R.string.reliability_test_gatt_discovery_failed,
                                ),
                        )
                    }
                }
            }
        }

        fun dismissDeviceMismatchDialog() {
            _state.update {
                it.copy(
                    showDeviceMismatchDialog = false,
                    selectedAddresses = emptySet(),
                )
            }
            goToDeviceSelect()
        }

        fun goToDeviceSelect() {
            val wasRunning = _state.value.isRunning || engine.isRunning()
            stopTest()
            // If a run is stopping, let onFinished archive (includes remaining logs + summary).
            if (!wasRunning) {
                archiveSessionIfNeeded(ReliabilityActivityLogFormatter.END_REASON_BACK)
            }
            releaseLiveActivityLogKey()
            _state.update { s ->
                // List is refreshed from live scan; keep current rows until first scan publish.
                s.copy(
                    screen = AppScreen.DEVICE_SELECT,
                    validationError = null,
                    isDiscovering = false,
                    discoveryStatus = "",
                    showDeviceMismatchDialog = false,
                    availableGattServices = emptyList(),
                    selectedCustomServiceUuid = null,
                    activityLogSessionKey = null,
                )
            }
            startDeviceScan()
        }

        /** Toolbar + system back from Configuration — same path. */
        fun onConfigurationBack() {
            goToDeviceSelect()
        }

        fun goToTestRun() {
            val error = validateConfig()
            if (error != null) {
                _state.update { it.copy(validationError = error) }
                return
            }
            setTestPagerIndex(TEST_PAGER_RELIABILITY)
            _state.update {
                it.copy(
                    validationError = null,
                    screen = AppScreen.TEST_RUN,
                    steps = emptyList(),
                    liveResults = emptyList(),
                    roundGroups = emptyList(),
                    logs = emptyList(),
                    lastResults = null,
                    currentDevice = "",
                    mainLoop = 0,
                    status = "Ready to start",
                )
            }
        }

        fun backToConfiguration() {
            if (_state.value.isRunning) return
            archiveSessionIfNeeded(ReliabilityActivityLogFormatter.END_REASON_BACK)
            releaseLiveActivityLogKey()
            _state.update {
                it.copy(
                    screen = AppScreen.CONFIGURATION,
                    validationError = null,
                    // Drop previous run UI state so re-entering the run screen is clean.
                    steps = emptyList(),
                    liveResults = emptyList(),
                    roundGroups = emptyList(),
                    logs = emptyList(),
                    lastResults = null,
                    currentDevice = "",
                    mainLoop = 0,
                    status = "Ready to start",
                    activityLogSessionKey = null,
                )
            }
        }

        /** Toolbar + system back from Test Run — same path; blocked while running. */
        fun onTestRunBack() {
            backToConfiguration()
        }

        fun onCustomServiceSelected(serviceUuid: String) {
            val service =
                _state.value.availableGattServices.firstOrNull {
                    it.serviceUuid == serviceUuid
                } ?: return
            val writeUuid =
                service.writeChars.firstOrNull()?.uuid
                    ?: service.readWriteChars.firstOrNull()?.uuid
                    ?: ""
            val notifyUuid = service.notifyChars.firstOrNull()?.uuid ?: ""
            _state.update { s ->
                s.copy(
                    selectedCustomServiceUuid = serviceUuid,
                    customServiceUuid = serviceUuid,
                    customWriteCharUuid = writeUuid,
                    customNotifyCharUuid = notifyUuid,
                    advanced = s.advanced.withResolvedChar(s.availableGattServices, serviceUuid),
                )
            }
        }

        fun onCustomWriteCharSelected(charUuid: String) {
            _state.update {
                it.copy(
                    customWriteCharUuid = charUuid,
                    testCase =
                        if (charUuid == it.customNotifyCharUuid) {
                            TestCase.WRITE_READ
                        } else {
                            TestCase.WRITE_NOTIFY
                        },
                )
            }
        }

        fun onCustomNotifyCharSelected(charUuid: String) {
            _state.update {
                it.copy(
                    customNotifyCharUuid = charUuid,
                    testCase =
                        if (charUuid == it.customWriteCharUuid) {
                            TestCase.WRITE_READ
                        } else {
                            TestCase.WRITE_NOTIFY
                        },
                )
            }
        }

        fun onServiceSelected(service: GattServiceOption) {
            // Reliability test always uses Custom GATT profile.
            _state.update {
                it.copy(supportedService = GattServiceOption.CUSTOM)
            }
        }

        fun toggleRoundExpanded(key: String) {
            _state.update { s ->
                s.copy(
                    roundGroups =
                        s.roundGroups.map { group ->
                            if (group.key == key) group.copy(expanded = !group.expanded) else group
                        },
                )
            }
        }

        private fun validateConfig(): String? = ConfigurationValidation.validate(_state.value)

        /**
         * Keeps digits only, rejects negatives and clamps to [max] for imported config strings.
         * Values beyond Long range (all digits) are clamped as well.
         */
        private fun sanitizeNonNegativeNumeric(
            raw: String,
            fallback: String,
            max: Long = Long.MAX_VALUE,
        ): String {
            val trimmed = raw.trim()
            val digits = trimmed.filter { it.isDigit() }
            val parsed = trimmed.toBigIntegerOrNull()
            val maxBig = java.math.BigInteger.valueOf(max)
            return when {
                parsed == null -> {
                    digits.ifEmpty { fallback }.let { d ->
                        if ((d.toBigIntegerOrNull() ?: java.math.BigInteger.ZERO) > maxBig) max.toString() else d
                    }
                }

                parsed.signum() < 0 -> {
                    "0"
                }

                parsed > maxBig -> {
                    max.toString()
                }

                else -> {
                    parsed.toString()
                }
            }
        }

        private fun buildParamsOrError(): Pair<TestParams?, String?> {
            validateConfig()?.let { return null to it }
            val s = _state.value
            val params =
                TestParams(
                    devices = s.selectedDevices,
                    pairAndBond = s.pairAndBond,
                    connectionPhy = s.connectionPhy.value,
                    gattDataTesting = s.gattDataTesting,
                    mtuSize = s.mtuSize.toIntOrNull() ?: 100,
                    supportedService = GattServiceOption.CUSTOM,
                    customServiceUuid = TestUtils.normalizeUuid(s.customServiceUuid),
                    customWriteCharUuid = TestUtils.normalizeUuid(s.customWriteCharUuid),
                    customNotifyCharUuid = TestUtils.normalizeUuid(s.customNotifyCharUuid),
                    testCase = s.testCase,
                    delayBetweenGattTests = s.delayBetweenGattTests.toLongOrNull() ?: 3000,
                    connectionDuration = s.connectionDuration.toLongOrNull() ?: 3000,
                    delayBetweenMainLoops = s.delayBetweenMainLoops.toLongOrNull() ?: 1000,
                    writeDataSize = s.writeDataSize.toIntOrNull() ?: 5,
                    expectedNotificationsSize = s.expectedNotificationsSize.toIntOrNull() ?: 5,
                    numLoopsGattTest = s.numLoopsGattTest.toIntOrNull() ?: 3,
                    mainLoopNumber = s.mainLoopNumber.toIntOrNull() ?: 5,
                    // Extras off → engine defaults; on → validated user values (no silent empty→default).
                    scanTimeoutMs =
                        if (s.advanced.extrasEnabled) {
                            checkNotNull(s.advanced.scanTimeoutMs.toLongOrNull())
                        } else {
                            SCAN_TIMEOUT_MS
                        },
                    discoverTimeoutMs =
                        if (s.advanced.extrasEnabled) {
                            checkNotNull(s.advanced.discoverTimeoutMs.toLongOrNull())
                        } else {
                            DISCOVER_TIMEOUT_MS
                        },
                    connectTimeoutMs =
                        if (s.advanced.extrasEnabled) {
                            checkNotNull(s.advanced.connectTimeoutMs.toLongOrNull())
                        } else {
                            CONNECT_TIMEOUT_MS
                        },
                    disconnectTimeoutMs =
                        if (s.advanced.extrasEnabled) {
                            checkNotNull(s.advanced.disconnectTimeoutMs.toLongOrNull())
                        } else {
                            DISCONNECT_TIMEOUT_MS
                        },
                    stopCondition =
                        if (s.advanced.extrasEnabled) {
                            s.advanced.stopCondition
                        } else {
                            StopCondition.CONTINUE_ON_FAIL
                        },
                    consecutiveFailLimit =
                        if (s.advanced.extrasEnabled) {
                            // Only required in UI when stop-after-X is selected; otherwise keep a safe default.
                            (s.advanced.consecutiveFailLimit.toIntOrNull() ?: 3).coerceAtLeast(1)
                        } else {
                            3
                        },
                    connectRetryCount =
                        if (s.advanced.extrasEnabled) {
                            checkNotNull(s.advanced.connectRetryCount.toIntOrNull()).coerceAtLeast(0)
                        } else {
                            0
                        },
                    // Extras off → Random. Extras + Write radio → validated payload.
                    payloadMode =
                        if (s.advanced.extrasEnabled &&
                            s.advanced.selectedOperation == GattOperationChoice.WRITE
                        ) {
                            s.advanced.payloadMode
                        } else {
                            PayloadMode.RANDOM
                        },
                    fixedHexPayload =
                        if (s.advanced.extrasEnabled &&
                            s.advanced.selectedOperation == GattOperationChoice.WRITE
                        ) {
                            s.advanced.fixedHexPayload
                        } else {
                            ""
                        },
                    payloadSeed =
                        if (s.advanced.extrasEnabled &&
                            s.advanced.selectedOperation == GattOperationChoice.WRITE
                        ) {
                            s.advanced.payloadSeed.toLongOrNull() ?: 0L
                        } else {
                            0L
                        },
                    // Advanced operation only applies with Extras on; otherwise the Custom write/notify path runs.
                    operationServiceUuid = if (s.advanced.extrasEnabled) s.advanced.operationServiceUuid else "",
                    operationCharUuid = if (s.advanced.extrasEnabled) s.advanced.operationCharUuid else "",
                    selectedOperation = s.advanced.selectedOperation,
                    writeMethod = s.advanced.writeMethod,
                )
            return params to null
        }

        fun startTest() {
            val (params, error) = buildParamsOrError()
            if (params == null) {
                _state.update { it.copy(validationError = error) }
                return
            }
            setTestPagerIndex(TEST_PAGER_RELIABILITY)
            _state.update {
                it.copy(
                    validationError = null,
                    logs = emptyList(),
                    steps = emptyList(),
                    liveResults = emptyList(),
                    roundGroups = emptyList(),
                    lastResults = null,
                    status = "Starting…",
                    screen = AppScreen.TEST_RUN,
                )
            }
            beginActivityLogSession(params)
            val ctx = getApplication<Application>()
            engine.start(
                params = params,
                deviceModel = Build.MODEL,
                osVersion = Build.VERSION.RELEASE,
                appVersion =
                    try {
                        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "1.0.0"
                    } catch (_: Exception) {
                        "1.0.0"
                    },
            )
        }

        fun stopTest() {
            if (engine.isRunning()) {
                userRequestedStop = true
            }
            engine.stop()
        }

        fun exportResultsJson(context: Context): android.net.Uri? {
            val data = _state.value.lastResults ?: return null
            val gson = GsonBuilder().setPrettyPrinting().create()
            val file = File(context.cacheDir, "test_results_${TestUtils.currentDateTimeString()}.json")
            file.writeText(gson.toJson(data))
            return FileProvider.getUriForFile(context, FILE_PROVIDER_AUTHORITY, file)
        }

        fun exportLogs(context: Context): android.net.Uri? {
            val text = _state.value.logs.joinToString("\n") { it.message }
            if (text.isBlank()) return null
            val file = File(context.cacheDir, "logs_${TestUtils.currentDateTimeString()}.txt")
            file.writeText(text)
            return FileProvider.getUriForFile(context, FILE_PROVIDER_AUTHORITY, file)
        }

        fun buildConfigurationSnapshot(): GattStabilityConfiguration {
            val s = _state.value
            return GattStabilityConfiguration(
                pairAndBond = s.pairAndBond,
                connectionPhy = s.connectionPhy.value,
                gattDataTesting = s.gattDataTesting,
                mtuSize = s.mtuSize,
                supportedService = GattServiceOption.CUSTOM.name,
                customServiceUuid = s.customServiceUuid,
                customWriteCharUuid = s.customWriteCharUuid,
                customNotifyCharUuid = s.customNotifyCharUuid,
                testCase = s.testCase.name,
                numLoopsGattTest = s.numLoopsGattTest,
                delayBetweenGattTests = s.delayBetweenGattTests,
                writeDataSize = s.writeDataSize,
                expectedNotificationsSize = s.expectedNotificationsSize,
                mainLoopNumber = s.mainLoopNumber,
                connectionDuration = s.connectionDuration,
                delayBetweenMainLoops = s.delayBetweenMainLoops,
                extrasEnabled = s.advanced.extrasEnabled,
                scanTimeoutMs = s.advanced.scanTimeoutMs,
                discoverTimeoutMs = s.advanced.discoverTimeoutMs,
                connectTimeoutMs = s.advanced.connectTimeoutMs,
                disconnectTimeoutMs = s.advanced.disconnectTimeoutMs,
                stopCondition = s.advanced.stopCondition.name,
                consecutiveFailLimit = s.advanced.consecutiveFailLimit,
                connectRetryCount = s.advanced.connectRetryCount,
                gattOperation = s.advanced.operation.name,
                selectedOperation = s.advanced.selectedOperation.name,
                writeMethod = s.advanced.writeMethod.name,
                operationCharUuid = s.advanced.operationCharUuid,
                operationServiceUuid = s.advanced.operationServiceUuid,
                payloadMode = s.advanced.payloadMode.name,
                fixedHexPayload = s.advanced.fixedHexPayload,
                payloadSeed = s.advanced.payloadSeed,
            )
        }

        /**
         * Saves the configuration JSON to the device Downloads folder (no share sheet).
         * @return Result with the saved file name on success.
         */
        fun exportConfigurationToDownloads(context: Context): Result<String> {
            val config = buildConfigurationSnapshot()
            val gson = GsonBuilder().setPrettyPrinting().create()
            val json = gson.toJson(config)
            val fileName = "gatt_stability_config_${TestUtils.currentDateTimeString()}.json"
            return try {
                val resolver = context.contentResolver
                val contentValues =
                    ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                        put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    }
                val uri =
                    resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValues)
                        ?: return Result.failure(IOException("Failed to create file in Downloads"))
                resolver.openOutputStream(uri)?.bufferedWriter()?.use { writer ->
                    writer.write(json)
                } ?: return Result.failure(IOException("Failed to open output stream"))
                Result.success(fileName)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

        /**
         * Applies a previously exported configuration JSON to the Configuration screen.
         * @return null on success, or an error message
         */
        fun importConfigurationJson(json: String): String? {
            return try {
                val config =
                    Gson().fromJson(json, GattStabilityConfiguration::class.java)
                        ?: return "Invalid configuration file"
                applyConfiguration(config)
                null
            } catch (e: Exception) {
                "Failed to import configuration: ${e.message}"
            }
        }

        fun importConfigurationFromUri(
            context: Context,
            uri: android.net.Uri,
        ): String? {
            return try {
                val json =
                    context.contentResolver
                        .openInputStream(uri)
                        ?.bufferedReader()
                        ?.use { it.readText() }
                        ?: return "Could not read configuration file"
                importConfigurationJson(json)
            } catch (e: Exception) {
                "Failed to import configuration: ${e.message}"
            }
        }

        private fun applyConfiguration(config: GattStabilityConfiguration) {
            val testCase =
                runCatching { TestCase.valueOf(config.testCase) }
                    .getOrElse { TestCase.fromLabel(config.testCase) }
            val phy = PhyOption.fromValue(config.connectionPhy)

            val customService = TestUtils.normalizeUuid(config.customServiceUuid)
            val customWrite = TestUtils.normalizeUuid(config.customWriteCharUuid)
            val customNotify = TestUtils.normalizeUuid(config.customNotifyCharUuid)

            _state.update { s ->
                val matchedServiceUuid =
                    s.availableGattServices
                        .firstOrNull {
                            TestUtils.normalizeUuid(it.serviceUuid) == customService
                        }?.serviceUuid

                s.copy(
                    pairAndBond = config.pairAndBond,
                    connectionPhy = phy,
                    gattDataTesting = config.gattDataTesting,
                    mtuSize = sanitizeNonNegativeNumeric(config.mtuSize, "100", 251L),
                    supportedService = GattServiceOption.CUSTOM,
                    customServiceUuid = config.customServiceUuid,
                    customWriteCharUuid = config.customWriteCharUuid,
                    customNotifyCharUuid = config.customNotifyCharUuid,
                    selectedCustomServiceUuid = matchedServiceUuid ?: s.selectedCustomServiceUuid,
                    testCase = testCase,
                    numLoopsGattTest = sanitizeNonNegativeNumeric(config.numLoopsGattTest, "3", ConfigurationValidation.MAX_COUNT.toLong()),
                    delayBetweenGattTests =
                        sanitizeNonNegativeNumeric(
                            config.delayBetweenGattTests,
                            "3000",
                            ConfigurationValidation.MAX_DURATION_MS,
                        ),
                    writeDataSize = sanitizeNonNegativeNumeric(config.writeDataSize, "5", ConfigurationValidation.MAX_DATA_SIZE.toLong()),
                    expectedNotificationsSize =
                        sanitizeNonNegativeNumeric(
                            config.expectedNotificationsSize,
                            "5",
                            ConfigurationValidation.MAX_DATA_SIZE.toLong(),
                        ),
                    mainLoopNumber = sanitizeNonNegativeNumeric(config.mainLoopNumber, "5", ConfigurationValidation.MAX_COUNT.toLong()),
                    connectionDuration =
                        sanitizeNonNegativeNumeric(
                            config.connectionDuration,
                            "3000",
                            ConfigurationValidation.MAX_DURATION_MS,
                        ),
                    delayBetweenMainLoops =
                        sanitizeNonNegativeNumeric(
                            config.delayBetweenMainLoops,
                            "1000",
                            ConfigurationValidation.MAX_DURATION_MS,
                        ),
                    advanced =
                        AdvancedControlsState(
                            extrasEnabled = config.extrasEnabled,
                            scanTimeoutMs =
                                sanitizeNonNegativeNumeric(
                                    config.scanTimeoutMs,
                                    SCAN_TIMEOUT_MS.toString(),
                                    ConfigurationValidation.MAX_DURATION_MS,
                                ),
                            discoverTimeoutMs =
                                sanitizeNonNegativeNumeric(
                                    config.discoverTimeoutMs,
                                    DISCOVER_TIMEOUT_MS.toString(),
                                    ConfigurationValidation.MAX_DURATION_MS,
                                ),
                            connectTimeoutMs =
                                sanitizeNonNegativeNumeric(
                                    config.connectTimeoutMs,
                                    CONNECT_TIMEOUT_MS.toString(),
                                    ConfigurationValidation.MAX_DURATION_MS,
                                ),
                            disconnectTimeoutMs =
                                sanitizeNonNegativeNumeric(
                                    config.disconnectTimeoutMs,
                                    DISCONNECT_TIMEOUT_MS.toString(),
                                    ConfigurationValidation.MAX_DURATION_MS,
                                ),
                            stopCondition = StopCondition.fromNameOrLabel(config.stopCondition),
                            consecutiveFailLimit =
                                sanitizeNonNegativeNumeric(
                                    config.consecutiveFailLimit,
                                    "3",
                                    ConfigurationValidation.MAX_CONSECUTIVE_FAILS.toLong(),
                                ),
                            connectRetryCount =
                                sanitizeNonNegativeNumeric(
                                    config.connectRetryCount,
                                    "0",
                                    ConfigurationValidation.MAX_RETRY_COUNT.toLong(),
                                ),
                            operation =
                                GattSupportedOperations.fromNameOrLabel(config.gattOperation)
                                    ?: GattSupportedOperations.WRITE,
                            selectedOperation = GattOperationChoice.fromNameOrLabel(config.selectedOperation),
                            writeMethod = WriteMethod.fromNameOrLabel(config.writeMethod),
                            operationCharUuid = config.operationCharUuid,
                            // Gson bypasses defaults, so configs exported before this field read as null.
                            operationServiceUuid = (config.operationServiceUuid as String?).orEmpty(),
                            payloadMode = PayloadMode.fromNameOrLabel(config.payloadMode),
                            fixedHexPayload = config.fixedHexPayload,
                            payloadSeed = sanitizeNonNegativeNumeric(config.payloadSeed, "0"),
                        ),
                    validationError = null,
                )
            }

            // If imported service exists on device, refresh char selections when possible.
            val s = _state.value
            val matched =
                s.availableGattServices.firstOrNull {
                    TestUtils.normalizeUuid(it.serviceUuid) == customService
                }
            if (matched != null) {
                onCustomServiceSelected(matched.serviceUuid)
                val writeMatch =
                    (matched.writeChars + matched.readWriteChars).firstOrNull {
                        TestUtils.normalizeUuid(it.uuid) == customWrite
                    }
                if (writeMatch != null) onCustomWriteCharSelected(writeMatch.uuid)
                val notifyMatch =
                    matched.notifyChars.firstOrNull {
                        TestUtils.normalizeUuid(it.uuid) == customNotify
                    }
                if (notifyMatch != null) onCustomNotifyCharSelected(notifyMatch.uuid)
                // Restore intended test case after char selection side-effects.
                _state.update { it.copy(testCase = testCase) }
            }
            // Ensure Advanced Controls UUID + derived Operations are populated.
            _state.update { current ->
                current.copy(
                    advanced =
                        current.advanced.withResolvedChar(
                            current.availableGattServices,
                            current.selectedCustomServiceUuid,
                        ),
                )
            }
        }

        private fun rebuildRoundGroups(
            results: List<TestResult>,
            currentDevice: String,
            currentMainLoop: Int,
            expandedKeys: Map<String, Boolean>,
            isRunning: Boolean,
        ): List<TestRoundGroup> {
            val order = linkedMapOf<String, MutableList<TestResult>>()
            results.forEach { result ->
                val key = "${result.mainLoopNumber}|${result.deviceName}"
                order.getOrPut(key) { mutableListOf() }.add(result)
            }
            // Ensure active round appears even before first result
            if (isRunning && currentDevice.isNotBlank() && currentMainLoop > 0) {
                val activeKey = "$currentMainLoop|$currentDevice"
                order.putIfAbsent(activeKey, mutableListOf())
            }
            return order.map { (key, groupResults) ->
                val parts = key.split("|", limit = 2)
                val round = parts.getOrNull(0)?.toIntOrNull() ?: 0
                val device = parts.getOrNull(1).orEmpty()
                // Only while running — keep last device/loop for header after finish.
                val active = isRunning && device == currentDevice && round == currentMainLoop
                TestRoundGroup(
                    key = key,
                    title = "Test Round $round",
                    subtitle = "Device: $device",
                    isActive = active,
                    results = groupResults.toList(),
                    expanded = expandedKeys[key] ?: true,
                )
            }
        }

        override fun onDevicesUpdated(devices: List<ScannedDevice>) {
            _state.update { s ->
                val liveAddresses = devices.mapTo(mutableSetOf()) { it.address }
                // Scanner clear publishes [] — clear UI but keep selection until live results arrive.
                // Then drop selection for addresses that are no longer advertising (iOS-aligned).
                val nextSelected =
                    if (devices.isEmpty()) {
                        s.selectedAddresses
                    } else {
                        s.selectedAddresses.filterTo(mutableSetOf()) { it in liveAddresses }
                    }
                s.copy(
                    scannedDevices =
                        mergeSelectedIntoScanList(
                            scanned = devices,
                            selectedAddresses = nextSelected,
                            previousScanned = s.scannedDevices,
                        ),
                    selectedAddresses = nextSelected,
                    isScanning = scanner.isScanning(),
                )
            }
        }

        /**
         * Stable list order while scanning stays on:
         * 1) selected that are still advertising (top), preserving prior relative order
         * 2) non-selected that are still in the live scan, preserving prior order
         * 3) newly seen addresses append at the end of the non-selected block
         * Live scan RSSI/name update in place — no RSSI re-sort reshuffle.
         * Devices that stop advertising drop on the next scan publish (e.g. Refresh), including selected.
         */
        private fun mergeSelectedIntoScanList(
            scanned: List<ScannedDevice>,
            selectedAddresses: Set<String>,
            previousScanned: List<ScannedDevice>,
        ): List<ScannedDevice> {
            val liveByAddress = scanned.associateBy { it.address }

            val selectedOrdered = LinkedHashMap<String, ScannedDevice>()
            for (prev in previousScanned) {
                if (prev.address !in selectedAddresses) continue
                val live = liveByAddress[prev.address] ?: continue
                selectedOrdered[prev.address] = live
            }
            for (addr in selectedAddresses) {
                if (addr in selectedOrdered) continue
                liveByAddress[addr]?.let { selectedOrdered[addr] = it }
            }

            val nonSelectedOrdered = LinkedHashMap<String, ScannedDevice>()
            for (prev in previousScanned) {
                if (prev.address in selectedAddresses) continue
                val live = liveByAddress[prev.address] ?: continue
                nonSelectedOrdered[prev.address] = live
            }
            for (device in scanned) {
                if (device.address in selectedAddresses) continue
                // Existing slot: refresh RSSI/name. New address: append at end.
                nonSelectedOrdered[device.address] = device
            }

            return selectedOrdered.values.toList() + nonSelectedOrdered.values.toList()
        }

        override fun onScanError(
            message: String,
            errorCode: Int?,
        ) {
            _state.update {
                it.copy(
                    scanError = message,
                    isScanning = scanner.isScanning(),
                )
            }
            val throttled =
                errorCode == BleDeviceScanner.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED ||
                    errorCode == BleDeviceScanner.SCAN_FAILED_SCANNING_TOO_FREQUENTLY
            if (throttled && _state.value.screen == AppScreen.DEVICE_SELECT) {
                scheduleScanRetryAfterThrottle()
            }
        }

        override fun onLog(entry: LogEntry) {
            _state.update { it.copy(logs = it.logs + entry) }
            sessionLogKey?.takeIf { !sessionArchived }?.let { logKey ->
                activityLogRepository.addCentralRequestEntry(
                    logKey,
                    activityLogFormatter.fromLogEntry(entry),
                )
            }
        }

        override fun onStatus(status: String) {
            _state.update { it.copy(status = status) }
        }

        override fun onStepsChanged(steps: List<TestStep>) {
            _state.update { it.copy(steps = steps) }
        }

        override fun onProgress(
            deviceName: String,
            deviceIndex: Int,
            deviceCount: Int,
            mainLoop: Int,
            mainLoopTotal: Int,
        ) {
            _state.update { s ->
                val expanded = s.roundGroups.associate { it.key to it.expanded }
                s.copy(
                    currentDevice = deviceName,
                    deviceIndex = deviceIndex,
                    deviceCount = deviceCount,
                    mainLoop = mainLoop,
                    mainLoopTotal = mainLoopTotal,
                    roundGroups =
                        rebuildRoundGroups(
                            s.liveResults,
                            deviceName,
                            mainLoop,
                            expanded,
                            isRunning = true,
                        ),
                )
            }
        }

        override fun onResultAdded(result: TestResult) {
            _state.update { s ->
                val live = s.liveResults + result
                val expanded = s.roundGroups.associate { it.key to it.expanded }
                s.copy(
                    liveResults = live,
                    roundGroups =
                        rebuildRoundGroups(
                            live,
                            s.currentDevice,
                            s.mainLoop,
                            expanded,
                            isRunning = s.isRunning,
                        ),
                )
            }
            sessionLogKey?.takeIf { !sessionArchived }?.let { logKey ->
                activityLogRepository.addCentralRequestEntry(
                    logKey,
                    activityLogFormatter.fromTestResult(result),
                )
            }
        }

        override fun onRunningChanged(running: Boolean) {
            _state.update { it.copy(isRunning = running) }
        }

        override fun onFinished(
            data: TestData,
            logs: List<LogEntry>,
        ) {
            _state.update { s ->
                val expanded = s.roundGroups.associate { it.key to it.expanded }
                // Keep currentDevice / mainLoop for the status header; isRunning=false
                // clears isActive so the last round is not left "In progress...".
                s.copy(
                    lastResults = data,
                    logs = logs,
                    liveResults = data.results.toList(),
                    isRunning = false,
                    status = "Test Finished!",
                    roundGroups =
                        rebuildRoundGroups(
                            data.results.toList(),
                            s.currentDevice,
                            s.mainLoop,
                            expanded,
                            isRunning = false,
                        ),
                )
            }
            sessionLogKey?.takeIf { !sessionArchived }?.let { logKey ->
                activityLogRepository.addCentralRequestEntry(
                    logKey,
                    activityLogFormatter.summaryEntry(data),
                )
            }
            val endReason =
                if (userRequestedStop) {
                    ReliabilityActivityLogFormatter.END_REASON_STOPPED
                } else {
                    ReliabilityActivityLogFormatter.END_REASON_FINISHED
                }
            userRequestedStop = false
            archiveSessionIfNeeded(endReason)
        }

        override fun onCleared() {
            cancelScheduledScanRetry()
            scanner.setListener(null)
            scanner.stop()
            engine.setListener(null)
            engine.stop()
            archiveSessionIfNeeded(ReliabilityActivityLogFormatter.END_REASON_DESTROYED)
            releaseLiveActivityLogKey()
            super.onCleared()
        }

        /** Re-seed after user clears the live Activity Log (same contract as ESL / demos). */
        fun onLiveActivityLogCleared() {
            val logKey = sessionLogKey ?: return
            if (sessionArchived) return
            val params = sessionParams ?: return
            activityLogRepository.addDemoStartedEntry(logKey, sessionStartTime)
            activityLogRepository.addCentralRequestEntry(
                logKey,
                activityLogFormatter.configEntry(params),
            )
        }

        private fun beginActivityLogSession(params: TestParams) {
            // Finish any prior unarchived run before starting a new one.
            archiveSessionIfNeeded(ReliabilityActivityLogFormatter.END_REASON_BACK)
            releaseLiveActivityLogKey()

            val sessionId = UUID.randomUUID().toString()
            val logKey = "gatt_reliability:$sessionId"
            currentSessionId = sessionId
            sessionLogKey = logKey
            sessionStartTime = System.currentTimeMillis()
            sessionArchived = false
            sessionDevices = params.devices
            sessionParams = params
            userRequestedStop = false

            activityLogRepository.clearLiveLogs(logKey)
            activityLogRepository.addDemoStartedEntry(logKey, sessionStartTime)
            activityLogRepository.addCentralRequestEntry(
                logKey,
                activityLogFormatter.configEntry(params),
            )
            _state.update { it.copy(activityLogSessionKey = logKey) }
        }

        private fun archiveSessionIfNeeded(endReason: String) {
            if (sessionArchived) return
            val sessionId = currentSessionId ?: return
            val logKey = sessionLogKey ?: return
            sessionArchived = true

            val demoName = appContext.getString(R.string.reliability_test_help_title)
            val deviceLabel = activityLogFormatter.deviceLabel(sessionDevices)
            activityLogRepository.addDemoStoppedEntry(
                logKey,
                appContext.getString(R.string.activity_log_demo_stopped_description, demoName),
            )
            val session =
                activityLogRepository.buildArchiveSession(
                    id = sessionId,
                    demoType = ActivityLogDemoTypes.GATT_RELIABILITY,
                    demoName = demoName,
                    deviceName = deviceLabel,
                    deviceAddress = logKey,
                    startedAt = sessionStartTime,
                    endedAt = System.currentTimeMillis(),
                    endReason = activityLogFormatter.endReasonLabel(endReason),
                    lifecycleStopInfo =
                        appContext.getString(
                            R.string.activity_log_session_ended,
                            activityLogFormatter.endReasonLabel(endReason),
                        ),
                )
            // Keep live custom entries + sessionLogKey so Live Activity Log remains viewable
            // until the user leaves Test Run (releaseLiveActivityLogKey).
            viewModelScope.launch {
                activityLogRepository.archiveSession(session)
            }
            currentSessionId = null
        }

        private fun releaseLiveActivityLogKey() {
            sessionLogKey?.let { key ->
                activityLogRepository.clearLiveLogs(key)
            }
            sessionLogKey = null
            sessionParams = null
            sessionDevices = emptyList()
        }
    }
