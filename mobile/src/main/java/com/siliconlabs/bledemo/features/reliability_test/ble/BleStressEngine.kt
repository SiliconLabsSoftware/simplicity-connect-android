package com.siliconlabs.bledemo.features.reliability_test.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.siliconlabs.bledemo.features.reliability_test.data.GattOperationChoice
import com.siliconlabs.bledemo.features.reliability_test.data.GattServiceOption
import com.siliconlabs.bledemo.features.reliability_test.data.LogEntry
import com.siliconlabs.bledemo.features.reliability_test.data.LogLevel
import com.siliconlabs.bledemo.features.reliability_test.data.NOTIFICATION_TIMEOUT_MS
import com.siliconlabs.bledemo.features.reliability_test.data.POST_DISCONNECT_SETTLE_MS
import com.siliconlabs.bledemo.features.reliability_test.data.PayloadMode
import com.siliconlabs.bledemo.features.reliability_test.data.PhyOption
import com.siliconlabs.bledemo.features.reliability_test.data.SCAN_RETRY_COUNT
import com.siliconlabs.bledemo.features.reliability_test.data.StepIds
import com.siliconlabs.bledemo.features.reliability_test.data.StopCondition
import com.siliconlabs.bledemo.features.reliability_test.data.TargetDevice
import com.siliconlabs.bledemo.features.reliability_test.data.TestCase
import com.siliconlabs.bledemo.features.reliability_test.data.TestData
import com.siliconlabs.bledemo.features.reliability_test.data.TestInfo
import com.siliconlabs.bledemo.features.reliability_test.data.TestParametersSnapshot
import com.siliconlabs.bledemo.features.reliability_test.data.TestParams
import com.siliconlabs.bledemo.features.reliability_test.data.TestResult
import com.siliconlabs.bledemo.features.reliability_test.data.TestStep
import com.siliconlabs.bledemo.features.reliability_test.data.TestUtils
import com.siliconlabs.bledemo.features.reliability_test.data.Uuids
import com.siliconlabs.bledemo.features.reliability_test.data.WRITE_TIMEOUT_MS
import com.siliconlabs.bledemo.features.reliability_test.data.WriteMethod
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.random.Random

/**
 * Native Kotlin port of SimpleLink Connect StressTestScenario.
 * Runs on a background thread; UI receives callbacks on the main thread.
 */
class BleStressEngine(
    private val context: Context,
) {
    interface Listener {
        fun onLog(entry: LogEntry)

        fun onStatus(status: String)

        fun onStepsChanged(steps: List<TestStep>)

        fun onProgress(
            deviceName: String,
            deviceIndex: Int,
            deviceCount: Int,
            mainLoop: Int,
            mainLoopTotal: Int,
        )

        fun onResultAdded(result: TestResult)

        fun onRunningChanged(running: Boolean)

        fun onFinished(
            data: TestData,
            logs: List<LogEntry>,
        )
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val bluetoothManager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private val adapter: BluetoothAdapter? = bluetoothManager.adapter

    @Volatile private var listener: Listener? = null

    @Volatile private var stopRequested = false
    private val stopSignal = StopSignal()

    @Volatile private var worker: Thread? = null

    @Volatile private var activeScanCallback: ScanCallback? = null

    private val logs = mutableListOf<LogEntry>()
    private var steps = mutableListOf<TestStep>()
    private var params = TestParams()
    private var testData: TestData? = null

    private var gatt: BluetoothGatt? = null
    private var discoveredDevice: BluetoothDevice? = null

    private var serviceUuid: UUID = TestUtils.toUuid(Uuids.Terminal.SERVICE)
    private var writeCharUuid: UUID = TestUtils.toUuid(Uuids.Terminal.DATA_IN)
    private var notifyCharUuid: UUID = TestUtils.toUuid(Uuids.Terminal.DATA_OUT)
    private var readWriteCharUuid: UUID = TestUtils.toUuid(Uuids.SimplePeripheral.CHAR1)

    // GATT data testing targets (before any Advanced controls override). When Advanced controls
    // are enabled, the test also writes to this characteristic in addition to the advanced one.
    private var baseServiceUuid: UUID = serviceUuid
    private var baseWriteCharUuid: UUID = writeCharUuid
    private var baseReadWriteCharUuid: UUID = readWriteCharUuid

    private var connectLatch: CountDownLatch? = null
    private var servicesLatch: CountDownLatch? = null
    private var mtuLatch: CountDownLatch? = null
    private var writeLatch: CountDownLatch? = null
    private var readLatch: CountDownLatch? = null
    private var notifyEnableLatch: CountDownLatch? = null
    private var firstNotifyLatch: CountDownLatch? = null
    private var notifyPayloadLatch: CountDownLatch? = null
    private var disconnectLatch: CountDownLatch? = null
    private var bondLatch: CountDownLatch? = null

    private var writeSuccess = false
    private var readValue: ByteArray? = null
    private var expectedMtu = 23
    private var negotiatedMtu = 23
    private val notificationBytes = AtomicInteger(0)
    private val waitingFirstNotify = AtomicBoolean(false)
    private val waitingPayloadNotify = AtomicBoolean(false)
    private var consecutiveFails = 0

    /** Seeded RNG for [PayloadMode.RANDOM_WITH_FIXED_SEED]; otherwise unused. */
    private var writePayloadRandom: Random = Random.Default

    fun setListener(l: Listener?) {
        listener = l
    }

    fun isRunning(): Boolean = worker?.isAlive == true

    fun start(
        params: TestParams,
        deviceModel: String,
        osVersion: String,
        appVersion: String,
    ) {
        if (isRunning()) return
        this.params = params
        stopRequested = false
        stopSignal.reset()
        logs.clear()
        steps.clear()
        writePayloadRandom =
            when (params.payloadMode) {
                PayloadMode.RANDOM_WITH_FIXED_SEED -> Random(params.payloadSeed)
                else -> Random.Default
            }

        worker =
            thread(name = "BleStressEngine", start = true) {
                try {
                    runScenario(deviceModel, osVersion, appVersion)
                } catch (t: Throwable) {
                    addLog("Fatal error: ${t.message}", LogLevel.ERROR)
                    Log.e(TAG, "Fatal", t)
                } finally {
                    cleanupGatt()
                    mainHandler.post { listener?.onRunningChanged(false) }
                    val data = testData
                    if (data != null) {
                        mainHandler.post { listener?.onFinished(data, logs.toList()) }
                    }
                }
            }
        mainHandler.post { listener?.onRunningChanged(true) }
    }

    fun stop() {
        stopRequested = true
        // Wake the worker if it is sleeping between iterations / during connection duration.
        stopSignal.trigger()
        try {
            activeScanCallback?.let { callback ->
                adapter?.bluetoothLeScanner?.stopScan(callback)
            }
        } catch (_: Exception) {
        } finally {
            activeScanCallback = null
        }
        cleanupGatt()
        connectLatch?.countDown()
        servicesLatch?.countDown()
        mtuLatch?.countDown()
        writeLatch?.countDown()
        readLatch?.countDown()
        notifyEnableLatch?.countDown()
        firstNotifyLatch?.countDown()
        notifyPayloadLatch?.countDown()
        disconnectLatch?.countDown()
        bondLatch?.countDown()
        addLog("Test stopped!", LogLevel.INFO)
    }

    private fun runScenario(
        deviceModel: String,
        osVersion: String,
        appVersion: String,
    ) {
        if (adapter == null || !adapter.isEnabled) {
            addLog("Bluetooth adapter unavailable or disabled", LogLevel.ERROR)
            return
        }
        if (params.devices.isEmpty()) {
            addLog("Your Device List is empty, please add a device", LogLevel.WARNING)
            return
        }

        resolveUuids()
        consecutiveFails = 0
        val startTime = System.nanoTime()
        testData =
            TestData(
                info =
                    TestInfo(
                        date = TestUtils.currentDateTimeString(),
                        deviceModel = deviceModel,
                        osVersion = osVersion,
                        appVersion = appVersion,
                    ),
                testParameters =
                    TestParametersSnapshot(
                        devicesList = params.devicesNameList,
                        numOfDevices = params.devices.size,
                        numOfMainLoops = params.mainLoopNumber,
                        gattTestingSelected = params.gattDataTesting,
                        testCase = params.testCase.label,
                        supportedProfile = params.supportedService.label,
                        numOfGattLoops = params.numLoopsGattTest,
                        pairAndBond = params.pairAndBond,
                    ),
            )

        addLog(
            "Start Running Test Scenario on ${params.devices.size} device(s), " +
                "${params.mainLoopNumber} main loops each",
            LogLevel.INFO,
        )

        params.devices.forEachIndexed { deviceIndex, target ->
            if (stopRequested) return
            // Give the controller / prior peripheral time before switching targets.
            if (deviceIndex > 0) {
                addLog(
                    "Sleeping before next device for ${params.delayBetweenMainLoops} ms",
                    LogLevel.WARNING,
                )
                if (!waitMs(params.delayBetweenMainLoops)) return
            }
            buildSteps(target.name)
            for (mainLoop in 1..params.mainLoopNumber) {
                if (stopRequested) return
                if (mainLoop > 1) {
                    addLog(
                        "Sleeping before next iteration for ${params.delayBetweenMainLoops} ms",
                        LogLevel.WARNING,
                    )
                    if (!waitMs(params.delayBetweenMainLoops)) return
                    resetStepProgress()
                }
                publishProgress(target.name, deviceIndex + 1, params.devices.size, mainLoop)
                addLog("Main Loop $mainLoop / ${params.mainLoopNumber} on ${target.name}", LogLevel.INFO)
                val iterationPassed = executeMainLoop(target, mainLoop)
                // A user stop is not a failure; do not feed it into the stop condition.
                if (stopRequested) return
                if (shouldStopAfterIteration(iterationPassed)) {
                    addLog(
                        "Stop condition met (${params.stopCondition.label}); ending test early",
                        LogLevel.WARNING,
                    )
                    return
                }
            }
            addLog("Finished Main Loops for ${target.name}", LogLevel.SUCCESS)
        }

        val endTime = System.nanoTime()
        testData?.info?.totalExecutionTimeMs = (endTime - startTime) / 1_000_000.0
        addLog("Test Finished!", LogLevel.SUCCESS)
    }

    private fun resolveUuids() {
        when (params.supportedService) {
            GattServiceOption.SIMPLE_PERIPHERAL -> {
                serviceUuid = TestUtils.toUuid(Uuids.SimplePeripheral.SERVICE)
                writeCharUuid = TestUtils.toUuid(Uuids.SimplePeripheral.CHAR3)
                notifyCharUuid = TestUtils.toUuid(Uuids.SimplePeripheral.CHAR4)
                readWriteCharUuid = TestUtils.toUuid(Uuids.SimplePeripheral.CHAR1)
            }

            GattServiceOption.DATA_STREAM -> {
                serviceUuid = TestUtils.toUuid(Uuids.Terminal.SERVICE)
                writeCharUuid = TestUtils.toUuid(Uuids.Terminal.DATA_IN)
                notifyCharUuid = TestUtils.toUuid(Uuids.Terminal.DATA_OUT)
                readWriteCharUuid = writeCharUuid
            }

            GattServiceOption.CUSTOM -> {
                serviceUuid = TestUtils.toUuid(params.customServiceUuid)
                writeCharUuid = TestUtils.toUuid(params.customWriteCharUuid)
                notifyCharUuid = TestUtils.toUuid(params.customNotifyCharUuid)
                readWriteCharUuid = writeCharUuid
            }
        }
        baseServiceUuid = serviceUuid
        baseWriteCharUuid = writeCharUuid
        baseReadWriteCharUuid = readWriteCharUuid
        if (params.hasAdvancedOperation) {
            // Advanced controls: the operation targets one characteristic in its own service.
            // The GATT data testing write characteristic (base*) is exercised as well.
            val advancedChar = TestUtils.toUuid(params.operationCharUuid)
            serviceUuid = TestUtils.toUuid(params.operationServiceUuid)
            writeCharUuid = advancedChar
            notifyCharUuid = advancedChar
            readWriteCharUuid = advancedChar
        }
    }

    private fun buildSteps(deviceName: String) {
        val list =
            mutableListOf(
                TestStep(
                    id = StepIds.SCAN,
                    title = "Scan and Discover Device",
                    desc = "Start scanning and look for $deviceName device",
                    totalRounds = params.mainLoopNumber,
                ),
            )
        if (params.pairAndBond) {
            list +=
                TestStep(
                    id = StepIds.PAIR_AND_BOND,
                    title = "Pair and Bond",
                    desc = "Create bond with discovered device",
                    totalRounds = params.mainLoopNumber,
                )
        }
        list +=
            TestStep(
                id = StepIds.CONNECT,
                title = "Connect to the Device",
                desc = "Establish connection, set PHY and exchange MTU",
                totalRounds = params.mainLoopNumber,
            )
        if (params.gattDataTesting) {
            val writeTarget =
                if (params.testCase == TestCase.WRITE_READ &&
                    params.supportedService == GattServiceOption.SIMPLE_PERIPHERAL
                ) {
                    Uuids.SimplePeripheral.CHAR1
                } else {
                    baseWriteCharUuid.toString()
                }
            val payloadDesc = advancedPayloadDesc()
            val desc =
                if (params.hasAdvancedOperation) {
                    val advancedDesc = advancedOperationStepDesc(payloadDesc)
                    "$advancedDesc Also write $payloadDesc to $writeTarget" +
                        if (params.testCase == TestCase.WRITE_READ) " and read it back." else "."
                } else if (params.testCase == TestCase.WRITE_NOTIFY) {
                    "Write $payloadDesc to $writeTarget and wait for notification " +
                        "of size ${params.expectedNotificationsSize}, ${params.numLoopsGattTest} times."
                } else {
                    "Write $payloadDesc to $writeTarget and read its value, " +
                        "${params.numLoopsGattTest} times."
                }
            list +=
                TestStep(
                    id = StepIds.GATT_TESTING,
                    title = "Execute GATT Testing",
                    desc = desc,
                    totalRounds = params.mainLoopNumber * params.numLoopsGattTest,
                )
        } else if (params.hasAdvancedOperation) {
            // Advanced-only: GATT data testing off, but Extras operation still runs.
            list +=
                TestStep(
                    id = StepIds.GATT_TESTING,
                    title = "Execute Advanced GATT Operation",
                    desc = advancedOperationStepDesc(advancedPayloadDesc()),
                    totalRounds = params.mainLoopNumber,
                )
        }
        list +=
            TestStep(
                id = StepIds.DISCONNECT,
                title = "Disconnect",
                desc = "Disconnecting from $deviceName",
                totalRounds = params.mainLoopNumber,
            )
        steps = list
        publishSteps()
    }

    /** @return true if this main-loop iteration passed overall. */
    private fun executeMainLoop(
        target: TargetDevice,
        mainLoop: Int,
    ): Boolean {
        val deviceName = target.name
        val result =
            TestResult(
                mainLoopNumber = mainLoop,
                deviceName = deviceName,
                testPass = true,
            )
        val resultsBefore = testData?.results?.size ?: 0

        bumpRound(StepIds.SCAN)
        setProgress(StepIds.SCAN, 0.15f)

        val device = scanForDevice(target)
        if (device == null) {
            if (stopRequested) return true
            result.connection = false
            result.bonded = false
            result.testPass = false
            result.errorMessage =
                "Scanning timed out after ${params.scanTimeoutMs} ms, device not found"
            pushResult(result)
            setProgress(StepIds.SCAN, 1f)
            return false
        }
        setProgress(StepIds.SCAN, 1f)
        discoveredDevice = device

        if (params.pairAndBond) {
            bumpRound(StepIds.PAIR_AND_BOND)
            setProgress(StepIds.PAIR_AND_BOND, 0.2f)
            val bonded = ensureBonded(device, result)
            setProgress(StepIds.PAIR_AND_BOND, 1f)
            if (!bonded) {
                if (stopRequested) return true
                pushResult(result)
                return false
            }
        }

        bumpRound(StepIds.CONNECT)
        setProgress(StepIds.CONNECT, 0.1f)
        val connectionStart = System.nanoTime()
        val connected = connectWithRetry(device, result)
        if (!connected) {
            if (stopRequested) return true
            pushResult(result)
            setProgress(StepIds.CONNECT, 1f)
            settleAfterDisconnect()
            return false
        }
        setProgress(StepIds.CONNECT, 1f)

        when {
            params.gattDataTesting -> {
                runGattLoops(result)
            }

            params.hasAdvancedOperation -> {
                // New mode: Advanced Write/Read/Notify without base GATT data-testing write.
                runAdvancedOnly(result)
                if (stopRequested) return true
                addLog(
                    "Sleeping before disconnect for ${params.connectionDuration} ms",
                    LogLevel.WARNING,
                )
                if (!waitMs(params.connectionDuration)) return true
            }

            else -> {
                addLog(
                    "Sleeping before disconnect for ${params.connectionDuration} ms",
                    LogLevel.WARNING,
                )
                // Stopped mid-sleep: end this iteration now without recording a partial result.
                if (!waitMs(params.connectionDuration)) return true
                result.testPass = true
                pushResult(result)
            }
        }
        if (stopRequested) return true

        bumpRound(StepIds.DISCONNECT)
        setProgress(StepIds.DISCONNECT, 0.3f)
        val disconnected = disconnect()
        val connectionDuration = (System.nanoTime() - connectionStart) / 1_000_000.0
        testData
            ?.results
            ?.lastOrNull {
                it.deviceName == deviceName && it.mainLoopNumber == mainLoop
            }?.let {
                it.connectionDurationMs = connectionDuration
                it.disconnected = disconnected
                if (!disconnected) {
                    it.testPass = false
                    it.errorMessage = (it.errorMessage ?: "") + " Disconnect failed"
                }
            }
        setProgress(StepIds.DISCONNECT, 1f)
        settleAfterDisconnect()

        val iterationResults = testData?.results?.drop(resultsBefore).orEmpty()
        return iterationResults.isEmpty() || iterationResults.all { it.testPass }
    }

    private fun shouldStopAfterIteration(iterationPassed: Boolean): Boolean {
        if (iterationPassed) {
            consecutiveFails = 0
            return false
        }
        consecutiveFails += 1
        return when (params.stopCondition) {
            StopCondition.CONTINUE_ON_FAIL -> {
                false
            }

            StopCondition.STOP_ON_FIRST_FAIL -> {
                true
            }

            StopCondition.STOP_AFTER_CONSECUTIVE_FAILS -> {
                consecutiveFails >= params.consecutiveFailLimit.coerceAtLeast(1)
            }
        }
    }

    private fun connectWithRetry(
        device: BluetoothDevice,
        result: TestResult,
    ): Boolean {
        val totalAttempts = 1 + params.connectRetryCount.coerceAtLeast(0)
        for (attempt in 1..totalAttempts) {
            if (stopRequested) return false
            if (attempt > 1) {
                addLog(
                    "Retry connect attempt $attempt/$totalAttempts",
                    LogLevel.WARNING,
                )
                settleAfterDisconnect()
                result.connection = null
                result.testPass = true
                result.errorMessage = null
            }
            if (connect(device, result)) return true
            cleanupGatt()
        }
        return false
    }

    /** Let ADV / controller recover before the next scan. */
    private fun settleAfterDisconnect() {
        if (stopRequested) return
        addLog(
            "Settling after disconnect for $POST_DISCONNECT_SETTLE_MS ms",
            LogLevel.WARNING,
        )
        waitMs(POST_DISCONNECT_SETTLE_MS)
    }

    /**
     * Stop-aware replacement for `Thread.sleep`.
     * @return true if the full wait elapsed, false if the test was stopped meanwhile.
     */
    private fun waitMs(ms: Long): Boolean = stopSignal.sleep(ms) && !stopRequested

    /**
     * Scan with a couple of retries. After connect/disconnect stress, Android or the
     * peripheral can miss a single 12s window; a short pause + rescan recovers without
     * changing pass criteria when the device truly is gone.
     */
    private fun scanForDevice(target: TargetDevice): BluetoothDevice? {
        val totalAttempts = 1 + SCAN_RETRY_COUNT
        for (attempt in 1..totalAttempts) {
            if (stopRequested) return null
            if (attempt > 1) {
                addLog(
                    "Scan attempt $attempt/$totalAttempts after ${params.scanTimeoutMs} ms",
                    LogLevel.WARNING,
                )
                if (!waitMs(params.scanTimeoutMs)) return null
            }
            val device = scanForDeviceOnce(target)
            if (device != null) return device
            if (attempt < totalAttempts) {
                addLog(
                    "Scan attempt $attempt/$totalAttempts timed out, will retry",
                    LogLevel.WARNING,
                )
            }
        }
        return null
    }

    @SuppressLint("MissingPermission")
    private fun scanForDeviceOnce(target: TargetDevice): BluetoothDevice? {
        val scanner = adapter?.bluetoothLeScanner ?: return null
        val found = AtomicBoolean(false)
        var device: BluetoothDevice? = null
        val latch = CountDownLatch(1)
        val targetName = target.name.lowercase()
        val targetAddress = target.address?.uppercase()

        val callback =
            object : ScanCallback() {
                override fun onScanResult(
                    callbackType: Int,
                    result: ScanResult,
                ) {
                    val addressMatch =
                        targetAddress != null &&
                            result.device.address.equals(targetAddress, ignoreCase = true)
                    val name = result.device.name ?: result.scanRecord?.deviceName
                    val nameMatch = name != null && name.lowercase() == targetName
                    if (addressMatch || nameMatch) {
                        if (found.compareAndSet(false, true)) {
                            device = result.device
                            addLog("Found requested peripheral!", LogLevel.SUCCESS)
                            try {
                                scanner.stopScan(this)
                            } catch (_: Exception) {
                            } finally {
                                activeScanCallback = null
                            }
                            latch.countDown()
                        }
                    }
                }

                override fun onScanFailed(errorCode: Int) {
                    addLog("Failed Scanning errorCode=$errorCode", LogLevel.ERROR)
                    latch.countDown()
                }
            }

        val settings =
            ScanSettings
                .Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build()

        val label =
            if (target.address != null) {
                "${target.name} (${target.address})"
            } else {
                target.name
            }
        addLog("Scanning... search for peripheral $label", LogLevel.INFO)
        activeScanCallback = callback
        try {
            scanner.startScan(null, settings, callback)
        } catch (e: Exception) {
            activeScanCallback = null
            addLog("Failed Scanning ${e.message}", LogLevel.ERROR)
            return null
        }

        val ok = latch.await(params.scanTimeoutMs, TimeUnit.MILLISECONDS)
        try {
            scanner.stopScan(callback)
        } catch (_: Exception) {
        } finally {
            activeScanCallback = null
        }
        addLog("Stop Scanning", LogLevel.INFO)

        if (!ok || device == null) {
            addLog("Scanning Timeout after ${params.scanTimeoutMs} ms", LogLevel.ERROR)
            return null
        }
        return device
    }

    @SuppressLint("MissingPermission")
    private fun ensureBonded(
        device: BluetoothDevice,
        result: TestResult,
    ): Boolean {
        if (device.bondState == BluetoothDevice.BOND_BONDED) {
            result.bonded = true
            addLog("Peripheral already bond.", LogLevel.INFO)
            return true
        }
        addLog("Trying to bond peripheral ${device.address}", LogLevel.INFO)
        setProgress(StepIds.PAIR_AND_BOND, 0.4f)
        bondLatch = CountDownLatch(1)
        val started = device.createBond()
        if (!started) {
            result.bonded = false
            result.testPass = false
            result.errorMessage = "createBond returned false"
            addLog("Bonded Failed: createBond returned false", LogLevel.ERROR)
            return false
        }
        // Bonding completion is async via broadcast; wait a bit and re-check state
        val deadline = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < deadline && !stopRequested) {
            if (device.bondState == BluetoothDevice.BOND_BONDED) {
                result.bonded = true
                addLog("Device Bonded", LogLevel.SUCCESS)
                return true
            }
            if (device.bondState == BluetoothDevice.BOND_NONE &&
                System.currentTimeMillis() > deadline - 1000
            ) {
                break
            }
            if (!waitMs(250)) break
        }
        result.bonded = false
        result.testPass = false
        result.errorMessage = "Bonding failed or timed out"
        addLog("Bonded Failed: timeout", LogLevel.ERROR)
        return false
    }

    @SuppressLint("MissingPermission")
    private fun connect(
        device: BluetoothDevice,
        result: TestResult,
    ): Boolean {
        addLog("Trying connect to peripheral ${device.address}", LogLevel.INFO)
        connectLatch = CountDownLatch(1)
        servicesLatch = CountDownLatch(1)

        val phy =
            when (PhyOption.fromValue(params.connectionPhy)) {
                PhyOption.LE_2M -> BluetoothDevice.PHY_LE_2M_MASK
                PhyOption.LE_CODED -> BluetoothDevice.PHY_LE_CODED_MASK
                PhyOption.LE_1M, PhyOption.NO_PREFERENCE -> BluetoothDevice.PHY_LE_1M_MASK
            }

        gatt =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE, phy)
            } else {
                device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
            }

        val connected =
            connectLatch?.await(params.connectTimeoutMs, TimeUnit.MILLISECONDS) == true
        if (!connected || gatt == null) {
            addLog("Peripheral connection timeout", LogLevel.ERROR)
            result.connection = false
            result.testPass = false
            result.errorMessage = "Peripheral connection timeout"
            cleanupGatt()
            return false
        }

        addLog("Device Connected", LogLevel.SUCCESS)
        result.connection = true
        setProgress(StepIds.CONNECT, 0.5f)

        // Ask the stack for a high-priority connection (interval/latency update).
        // Note: BluetoothGattCallback.onConnectionUpdated is not a public SDK API, so
        // interval/latency cannot be observed here; PHY changes use onPhyUpdate.
        try {
            val accepted = gatt?.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
            addLog(
                "requestConnectionPriority(HIGH) accepted=$accepted",
                LogLevel.INFO,
            )
        } catch (e: Exception) {
            addLog("requestConnectionPriority failed: ${e.message}", LogLevel.WARNING)
        }

        gatt?.discoverServices()
        val servicesOk =
            servicesLatch?.await(params.discoverTimeoutMs, TimeUnit.MILLISECONDS) == true
        if (!servicesOk) {
            addLog("Service discovery timeout", LogLevel.ERROR)
            result.connection = false
            result.testPass = false
            result.errorMessage = "Service discovery timeout"
            cleanupGatt()
            return false
        }
        addLog("Services discovered", LogLevel.SUCCESS)
        return true
    }

    private fun advancedPayloadDesc(): String =
        when (params.payloadMode) {
            PayloadMode.FIXED_HEX -> {
                "fixed hex payload (${params.fixedHexPayload})"
            }

            PayloadMode.RANDOM_WITH_FIXED_SEED -> {
                "${params.writeDataSize} seeded-random bytes (seed=${params.payloadSeed})"
            }

            PayloadMode.RANDOM -> {
                "${params.writeDataSize} random bytes"
            }
        }

    private fun advancedOperationStepDesc(payloadDesc: String): String =
        when (params.selectedOperation) {
            GattOperationChoice.WRITE -> {
                "Write $payloadDesc (${params.writeMethod.label.lowercase()}) to " +
                    "${params.operationCharUuid}" +
                    if (params.gattDataTesting) {
                        ", ${params.numLoopsGattTest} times."
                    } else {
                        " (Advanced-only)."
                    }
            }

            GattOperationChoice.READ -> {
                "Read ${params.operationCharUuid}" +
                    if (params.gattDataTesting) {
                        ", ${params.numLoopsGattTest} times."
                    } else {
                        " (Advanced-only)."
                    }
            }

            GattOperationChoice.NOTIFY -> {
                "Enable notifications on ${params.operationCharUuid} and wait for a " +
                    "notification" +
                    if (params.gattDataTesting) {
                        ", ${params.numLoopsGattTest} times."
                    } else {
                        " (Advanced-only)."
                    }
            }
        }

    private fun exchangeMtuForGattTesting() {
        expectedMtu = params.mtuSize.coerceIn(27, 251)
        mtuLatch = CountDownLatch(1)
        addLog("Requesting MTU: $expectedMtu", LogLevel.INFO)
        gatt?.requestMtu(expectedMtu)
        mtuLatch?.await(5_000, TimeUnit.MILLISECONDS)
        addLog("MTU Size After Exchange: $negotiatedMtu", LogLevel.INFO)
    }

    private fun runGattLoops(connectionResult: TestResult) {
        setProgress(StepIds.GATT_TESTING, 0.1f)
        exchangeMtuForGattTesting()
        setProgress(StepIds.GATT_TESTING, 0.2f)

        val advanced = if (params.hasAdvancedOperation) params.selectedOperation else null
        val usesNotifications =
            if (advanced != null) {
                advanced == GattOperationChoice.NOTIFY
            } else {
                params.testCase == TestCase.WRITE_NOTIFY
            }

        if (usesNotifications) {
            if (!enableNotifications(waitForFirstSimplePeripheral = advanced == null)) {
                connectionResult.write = false
                connectionResult.testPass = false
                connectionResult.errorMessage =
                    connectionResult.errorMessage ?: "Failed enabling notifications"
                pushResult(connectionResult)
                return
            }
            setProgress(StepIds.GATT_TESTING, 0.4f)
        }

        for (gattLoop in 1..params.numLoopsGattTest) {
            if (stopRequested) return
            if (gattLoop > 1) {
                addLog(
                    "Sleeping before next gatt test for ${params.delayBetweenGattTests} ms",
                    LogLevel.WARNING,
                )
                if (!waitMs(params.delayBetweenGattTests)) return
            }
            bumpRound(StepIds.GATT_TESTING)
            addLog("GATT Loop $gattLoop / ${params.numLoopsGattTest}", LogLevel.INFO)

            val loopResult =
                TestResult(
                    mainLoopNumber = connectionResult.mainLoopNumber,
                    deviceName = connectionResult.deviceName,
                    gattTestLoopNumber = gattLoop,
                    connection = true,
                    bonded = connectionResult.bonded,
                    testPass = true,
                )

            when (advanced) {
                GattOperationChoice.WRITE -> {
                    executeAdvancedWrite(loopResult)
                }

                GattOperationChoice.READ -> {
                    executeAdvancedRead(loopResult)
                }

                GattOperationChoice.NOTIFY -> {
                    executeAdvancedNotify(loopResult)
                }

                null -> {
                    if (params.testCase == TestCase.WRITE_NOTIFY) {
                        executeWriteNotify(loopResult)
                    } else {
                        executeWriteRead(loopResult)
                    }
                }
            }
            // Base GATT write only when Perform GATT Data Testing is on (this method).
            if (advanced != null && !stopRequested) {
                executeBaseWriteAlongsideAdvanced(loopResult)
            }
            pushResult(loopResult)
            setProgress(StepIds.GATT_TESTING, 1f)
        }

        if (usesNotifications) {
            disableNotifications()
        }
        addLog("Finished GATT loops for ${connectionResult.deviceName}", LogLevel.SUCCESS)
    }

    /**
     * Advanced Controls operation with Perform GATT Data Testing off.
     * Runs the selected Advanced Write/Read/Notify once; does **not** write the base
     * GATT data-testing characteristic (existing GATT-on + Advanced path unchanged).
     */
    private fun runAdvancedOnly(connectionResult: TestResult) {
        setProgress(StepIds.GATT_TESTING, 0.1f)
        exchangeMtuForGattTesting()
        setProgress(StepIds.GATT_TESTING, 0.2f)

        val operation = params.selectedOperation
        val usesNotifications = operation == GattOperationChoice.NOTIFY
        if (usesNotifications) {
            if (!enableNotifications(waitForFirstSimplePeripheral = false)) {
                connectionResult.write = false
                connectionResult.testPass = false
                connectionResult.errorMessage =
                    connectionResult.errorMessage ?: "Failed enabling notifications"
                pushResult(connectionResult)
                return
            }
            setProgress(StepIds.GATT_TESTING, 0.4f)
        }

        bumpRound(StepIds.GATT_TESTING)
        addLog(
            "Advanced-only ${operation.label} on ${params.operationCharUuid}",
            LogLevel.INFO,
        )

        val loopResult =
            TestResult(
                mainLoopNumber = connectionResult.mainLoopNumber,
                deviceName = connectionResult.deviceName,
                gattTestLoopNumber = 1,
                connection = true,
                bonded = connectionResult.bonded,
                testPass = true,
            )
        when (operation) {
            GattOperationChoice.WRITE -> executeAdvancedWrite(loopResult)
            GattOperationChoice.READ -> executeAdvancedRead(loopResult)
            GattOperationChoice.NOTIFY -> executeAdvancedNotify(loopResult)
        }
        pushResult(loopResult)
        setProgress(StepIds.GATT_TESTING, 1f)

        if (usesNotifications) {
            disableNotifications()
        }
        addLog(
            "Finished Advanced-only operation for ${connectionResult.deviceName}",
            LogLevel.SUCCESS,
        )
    }

    @SuppressLint("MissingPermission")
    private fun enableNotifications(waitForFirstSimplePeripheral: Boolean): Boolean {
        val gattLocal = gatt ?: return false
        val service = gattLocal.getService(serviceUuid)
        if (service == null) {
            addLog("Service not found: $serviceUuid", LogLevel.ERROR)
            return false
        }
        val characteristic = service.getCharacteristic(notifyCharUuid)
        if (characteristic == null) {
            addLog("Notify characteristic not found: $notifyCharUuid", LogLevel.ERROR)
            return false
        }

        addLog("Enabling Notifications", LogLevel.INFO)
        gattLocal.setCharacteristicNotification(characteristic, true)
        val cccd = characteristic.getDescriptor(TestUtils.toUuid(Uuids.CCCD))
        if (cccd == null) {
            addLog("CCCD descriptor missing", LogLevel.ERROR)
            return false
        }

        notifyEnableLatch = CountDownLatch(1)
        val waitFirst =
            waitForFirstSimplePeripheral &&
                params.supportedService == GattServiceOption.SIMPLE_PERIPHERAL
        if (waitFirst) {
            waitingFirstNotify.set(true)
            firstNotifyLatch = CountDownLatch(1)
        }

        val wrote = writeDescriptorCompat(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
        if (!wrote) {
            addLog("Failed to write CCCD", LogLevel.ERROR)
            return false
        }
        val enabled = notifyEnableLatch?.await(5_000, TimeUnit.MILLISECONDS) == true
        if (!enabled) {
            addLog("Timeout enabling notifications", LogLevel.ERROR)
            return false
        }
        addLog("Enable notification", LogLevel.SUCCESS)

        if (waitFirst) {
            val got = firstNotifyLatch?.await(NOTIFICATION_TIMEOUT_MS, TimeUnit.MILLISECONDS) == true
            waitingFirstNotify.set(false)
            if (!got) {
                addLog("Timeout waiting for the first notification", LogLevel.ERROR)
                return false
            }
        }
        return true
    }

    @SuppressLint("MissingPermission")
    private fun disableNotifications() {
        val gattLocal = gatt ?: return
        val service = gattLocal.getService(serviceUuid) ?: return
        val characteristic = service.getCharacteristic(notifyCharUuid) ?: return
        gattLocal.setCharacteristicNotification(characteristic, false)
        characteristic.getDescriptor(TestUtils.toUuid(Uuids.CCCD))?.let {
            writeDescriptorCompat(it, BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE)
        }
    }

    private fun executeWriteNotify(result: TestResult) {
        notificationBytes.set(0)
        waitingPayloadNotify.set(true)
        notifyPayloadLatch = CountDownLatch(1)

        val payload =
            buildWritePayload(result) ?: run {
                waitingPayloadNotify.set(false)
                return
            }
        val ok = writeCharacteristic(writeCharUuid, payload, result)
        if (!ok) {
            waitingPayloadNotify.set(false)
            return
        }

        val got = notifyPayloadLatch?.await(NOTIFICATION_TIMEOUT_MS, TimeUnit.MILLISECONDS) == true
        waitingPayloadNotify.set(false)
        if (!got) {
            addLog("Notification timeout after $NOTIFICATION_TIMEOUT_MS ms", LogLevel.ERROR)
            result.gotExpectedNotification = false
            result.testPass = false
            result.errorMessage = "Notification timeout after $NOTIFICATION_TIMEOUT_MS ms"
            return
        }

        val size = notificationBytes.get()
        when {
            size == params.expectedNotificationsSize -> {
                result.gotExpectedNotification = true
            }

            size > params.expectedNotificationsSize -> {
                result.gotExpectedNotification = false
                result.testPass = false
                result.errorMessage = "Notification size does not match to expected size"
            }

            else -> {
                result.gotExpectedNotification = false
                result.testPass = false
                result.errorMessage =
                    "Received notification size $size / ${params.expectedNotificationsSize}"
            }
        }
    }

    /** Advanced Write: write the payload with the chosen method; pass when the write succeeds. */
    private fun executeAdvancedWrite(result: TestResult) {
        val withResponse = params.writeMethod == WriteMethod.WITH_RESPONSE
        val characteristic = gatt?.getService(serviceUuid)?.getCharacteristic(writeCharUuid)
        val props = characteristic?.properties ?: 0
        val supported =
            if (withResponse) {
                props and BluetoothGattCharacteristic.PROPERTY_WRITE != 0
            } else {
                props and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0
            }
        if (characteristic != null && !supported) {
            result.write = false
            result.testPass = false
            result.errorMessage = "Characteristic does not support ${params.writeMethod.label} writes"
            addLog(result.errorMessage ?: "", LogLevel.ERROR)
            return
        }
        val payload = buildWritePayload(result) ?: return
        val writeType =
            if (withResponse) {
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            } else {
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            }
        writeCharacteristic(writeCharUuid, payload, result, writeType)
    }

    /** Advanced Read: read the characteristic; pass when a value is returned. */
    private fun executeAdvancedRead(result: TestResult) {
        readCharacteristic(readWriteCharUuid, result)
    }

    /** Advanced Notify: pass when at least one notification arrives within the timeout. */
    private fun executeAdvancedNotify(result: TestResult) {
        waitingFirstNotify.set(true)
        firstNotifyLatch = CountDownLatch(1)
        val got = firstNotifyLatch?.await(NOTIFICATION_TIMEOUT_MS, TimeUnit.MILLISECONDS) == true
        waitingFirstNotify.set(false)
        if (stopRequested) return
        if (got) {
            result.gotExpectedNotification = true
        } else {
            addLog("Notification timeout after $NOTIFICATION_TIMEOUT_MS ms", LogLevel.ERROR)
            result.gotExpectedNotification = false
            result.testPass = false
            result.errorMessage = "Notification timeout after $NOTIFICATION_TIMEOUT_MS ms"
        }
    }

    /**
     * With Advanced controls enabled, also write to the GATT data testing write characteristic
     * (and read it back for the Write & Read test case). Runs on a scratch result so it can't
     * mask an Advanced operation failure; any failure is merged into [result].
     */
    private fun executeBaseWriteAlongsideAdvanced(result: TestResult) {
        val charUuid =
            if (params.supportedService == GattServiceOption.SIMPLE_PERIPHERAL &&
                params.testCase == TestCase.WRITE_READ
            ) {
                baseReadWriteCharUuid
            } else {
                baseWriteCharUuid
            }
        // Even when this is the same characteristic as the advanced one, write it again so the
        // peripheral sees one write per selection (two per loop).
        addLog("Writing to GATT data testing characteristic: $charUuid", LogLevel.INFO)

        // If the advanced operation is a Write on this same characteristic, reuse its write type.
        val sameAsAdvancedWrite =
            params.selectedOperation == GattOperationChoice.WRITE &&
                baseServiceUuid == serviceUuid && charUuid == writeCharUuid
        val writeType =
            if (sameAsAdvancedWrite && params.writeMethod == WriteMethod.WITHOUT_RESPONSE) {
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            } else {
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            }

        val scratch =
            TestResult(
                mainLoopNumber = result.mainLoopNumber,
                deviceName = result.deviceName,
                gattTestLoopNumber = result.gattTestLoopNumber,
                connection = true,
                testPass = true,
            )
        val payload = buildWritePayload(scratch)
        var ok =
            payload != null &&
                writeCharacteristic(
                    charUuid,
                    payload,
                    scratch,
                    writeType,
                    serviceUuid = baseServiceUuid,
                )
        if (ok && params.testCase == TestCase.WRITE_READ && payload != null) {
            val data = readCharacteristic(charUuid, scratch, baseServiceUuid)
            ok = data != null && TestUtils.bytesEqual(data, payload)
            if (data != null && !ok) {
                scratch.errorMessage = "Read value does not match to the write value"
            }
        }
        if (!ok) {
            result.testPass = false
            result.write = false
            val msg = "GATT data testing characteristic $charUuid: ${scratch.errorMessage ?: "write failed"}"
            result.errorMessage =
                listOfNotNull(
                    result.errorMessage?.takeIf { it.isNotEmpty() },
                    msg,
                ).joinToString("; ")
        }
    }

    private fun executeWriteRead(result: TestResult) {
        setProgress(StepIds.GATT_TESTING, 0.2f)
        val charUuid =
            if (params.supportedService == GattServiceOption.SIMPLE_PERIPHERAL) {
                readWriteCharUuid
            } else {
                writeCharUuid
            }
        val payload = buildWritePayload(result) ?: return
        val wrote = writeCharacteristic(charUuid, payload, result)
        if (!wrote) return
        setProgress(StepIds.GATT_TESTING, 0.4f)

        val data = readCharacteristic(charUuid, result) ?: return
        setProgress(StepIds.GATT_TESTING, 1f)
        if (TestUtils.bytesEqual(data, payload)) {
            result.readExpectedValue = true
            result.testPass = true
            result.errorMessage = ""
        } else {
            result.readExpectedValue = false
            result.testPass = false
            result.errorMessage = "Read value does not match to the write value"
        }
    }

    /**
     * Builds the next GATT write payload from Advanced Controls payload mode.
     * Default [PayloadMode.RANDOM] preserves prior random-byte behavior.
     */
    private fun buildWritePayload(result: TestResult): ByteArray? =
        when (params.payloadMode) {
            PayloadMode.RANDOM -> {
                TestUtils.generateRandomBytes(params.writeDataSize)
            }

            PayloadMode.RANDOM_WITH_FIXED_SEED -> {
                TestUtils.generateRandomBytes(params.writeDataSize, writePayloadRandom)
            }

            PayloadMode.FIXED_HEX -> {
                val parsed = TestUtils.parseHexPayload(params.fixedHexPayload)
                if (parsed == null) {
                    result.write = false
                    result.testPass = false
                    result.errorMessage = "Invalid fixed hex payload"
                    addLog("Invalid fixed hex payload: ${params.fixedHexPayload}", LogLevel.ERROR)
                    null
                } else {
                    parsed
                }
            }
        }

    @SuppressLint("MissingPermission")
    private fun writeCharacteristic(
        charUuid: UUID,
        payload: ByteArray,
        result: TestResult,
        writeType: Int = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT,
        serviceUuid: UUID = this.serviceUuid,
    ): Boolean {
        val gattLocal = gatt
        val service = gattLocal?.getService(serviceUuid)
        val characteristic = service?.getCharacteristic(charUuid)
        if (gattLocal == null || characteristic == null) {
            addLog("Write char missing: $charUuid", LogLevel.ERROR)
            result.write = false
            result.testPass = false
            result.errorMessage = "Write characteristic not found"
            return false
        }

        addLog(
            "Trying to write ${payload.toList()} (${payload.size} size) to service: $serviceUuid, char: $charUuid",
            LogLevel.WARNING,
        )
        writeSuccess = false
        writeLatch = CountDownLatch(1)
        val ok = writeCharacteristicCompat(characteristic, payload, writeType)
        if (!ok) {
            addLog("Write error: writeCharacteristic returned false", LogLevel.ERROR)
            result.write = false
            result.testPass = false
            result.errorMessage = "Failed Writing: writeCharacteristic returned false"
            return false
        }
        val completed = writeLatch?.await(WRITE_TIMEOUT_MS, TimeUnit.MILLISECONDS) == true
        if (writeType == BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE && !completed) {
            // Write-without-response has no ATT acknowledgement; the stack accepting the
            // request is the success criterion.
            addLog("Written without response: ${payload.toList()}", LogLevel.SUCCESS)
            result.write = true
            return true
        }
        if (!completed || !writeSuccess) {
            addLog("Write error: timeout or status failure", LogLevel.ERROR)
            result.write = false
            result.testPass = false
            result.errorMessage = "Failed Writing: timeout or status failure"
            return false
        }
        addLog("Written: ${payload.toList()}", LogLevel.SUCCESS)
        result.write = true
        return true
    }

    @SuppressLint("MissingPermission")
    private fun readCharacteristic(
        charUuid: UUID,
        result: TestResult,
        serviceUuid: UUID = this.serviceUuid,
    ): ByteArray? {
        val gattLocal = gatt
        val characteristic = gattLocal?.getService(serviceUuid)?.getCharacteristic(charUuid)
        if (gattLocal == null || characteristic == null) {
            addLog("Read char missing: $charUuid", LogLevel.ERROR)
            result.read = false
            result.testPass = false
            result.errorMessage = "Failed Reading from Characteristic $charUuid"
            return null
        }
        readValue = null
        readLatch = CountDownLatch(1)
        if (!gattLocal.readCharacteristic(characteristic)) {
            addLog("Read Error: readCharacteristic returned false", LogLevel.ERROR)
            result.read = false
            result.testPass = false
            result.errorMessage = "Failed Reading from Characteristic $charUuid"
            return null
        }
        val ok = readLatch?.await(5_000, TimeUnit.MILLISECONDS) == true
        val value = readValue
        if (!ok || value == null) {
            addLog("Read Error: timeout", LogLevel.ERROR)
            result.read = false
            result.testPass = false
            result.errorMessage = "Failed Reading from Characteristic $charUuid: timeout"
            return null
        }
        addLog("Read: ${value.toList()}", LogLevel.SUCCESS)
        result.read = true
        return value
    }

    @SuppressLint("MissingPermission")
    private fun disconnect(): Boolean {
        val gattLocal = gatt ?: return true
        disconnectLatch = CountDownLatch(1)
        gattLocal.disconnect()
        val ok =
            disconnectLatch?.await(params.disconnectTimeoutMs, TimeUnit.MILLISECONDS) == true
        cleanupGatt()
        if (ok) {
            addLog("Peripheral disconnected!", LogLevel.SUCCESS)
        } else {
            addLog("Error while disconnecting peripheral: timeout", LogLevel.ERROR)
        }
        return ok
    }

    @SuppressLint("MissingPermission")
    private fun cleanupGatt() {
        try {
            gatt?.close()
        } catch (_: Exception) {
        }
        gatt = null
    }

    @SuppressLint("MissingPermission")
    private fun writeCharacteristicCompat(
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray,
        writeType: Int = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT,
    ): Boolean {
        val gattLocal = gatt ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gattLocal.writeCharacteristic(
                characteristic,
                value,
                writeType,
            ) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            characteristic.value = value
            characteristic.writeType = writeType
            @Suppress("DEPRECATION")
            gattLocal.writeCharacteristic(characteristic)
        }
    }

    @SuppressLint("MissingPermission")
    private fun writeDescriptorCompat(
        descriptor: BluetoothGattDescriptor,
        value: ByteArray,
    ): Boolean {
        val gattLocal = gatt ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gattLocal.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            descriptor.value = value
            @Suppress("DEPRECATION")
            gattLocal.writeDescriptor(descriptor)
        }
    }

    private val gattCallback =
        object : BluetoothGattCallback() {
            override fun onConnectionStateChange(
                gatt: BluetoothGatt,
                status: Int,
                newState: Int,
            ) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    connectLatch?.countDown()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    disconnectLatch?.countDown()
                    connectLatch?.countDown()
                }
            }

            override fun onServicesDiscovered(
                gatt: BluetoothGatt,
                status: Int,
            ) {
                servicesLatch?.countDown()
            }

            override fun onMtuChanged(
                gatt: BluetoothGatt,
                mtu: Int,
                status: Int,
            ) {
                negotiatedMtu = mtu
                mtuLatch?.countDown()
            }

            override fun onPhyUpdate(
                gatt: BluetoothGatt,
                txPhy: Int,
                rxPhy: Int,
                status: Int,
            ) {
                val level = if (status == BluetoothGatt.GATT_SUCCESS) LogLevel.SUCCESS else LogLevel.WARNING
                addLog(
                    "onPhyUpdate status=$status txPhy=$txPhy rxPhy=$rxPhy",
                    level,
                )
            }

            @Deprecated("Deprecated in Java")
            override fun onCharacteristicWrite(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                writeSuccess = status == BluetoothGatt.GATT_SUCCESS
                writeLatch?.countDown()
            }

            @Deprecated("Deprecated in Java")
            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                @Suppress("DEPRECATION")
                readValue = if (status == BluetoothGatt.GATT_SUCCESS) characteristic.value else null
                readLatch?.countDown()
            }

            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
                status: Int,
            ) {
                readValue = if (status == BluetoothGatt.GATT_SUCCESS) value else null
                readLatch?.countDown()
            }

            @Deprecated("Deprecated in Java")
            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
            ) {
                @Suppress("DEPRECATION")
                handleNotification(characteristic.uuid, characteristic.value ?: ByteArray(0))
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
            ) {
                handleNotification(characteristic.uuid, value)
            }

            @Deprecated("Deprecated in Java")
            override fun onDescriptorWrite(
                gatt: BluetoothGatt,
                descriptor: BluetoothGattDescriptor,
                status: Int,
            ) {
                notifyEnableLatch?.countDown()
            }
        }

    private fun handleNotification(
        charUuid: UUID,
        value: ByteArray,
    ) {
        if (!charUuid.toString().equals(notifyCharUuid.toString(), ignoreCase = true) &&
            !charUuid.toString().contains(notifyCharUuid.toString().takeLast(4), ignoreCase = true)
        ) {
            // still accept short UUID matches
            val short = notifyCharUuid.toString().replace("-", "").takeLast(4)
            if (!charUuid.toString().contains(short, ignoreCase = true)) return
        }

        if (waitingFirstNotify.get()) {
            addLog("First Notification Received: ${TestUtils.toHex(value)}", LogLevel.SUCCESS)
            waitingFirstNotify.set(false)
            firstNotifyLatch?.countDown()
            return
        }

        if (waitingPayloadNotify.get()) {
            notificationBytes.addAndGet(value.size)
            addLog("Got Notification ${value.toList()} with size: ${value.size}", LogLevel.SUCCESS)
            val total = notificationBytes.get()
            when {
                total >= params.expectedNotificationsSize -> {
                    waitingPayloadNotify.set(false)
                    notifyPayloadLatch?.countDown()
                }

                else -> {
                    addLog(
                        "Waiting for notification size ${params.expectedNotificationsSize - total}",
                        LogLevel.INFO,
                    )
                }
            }
        }
    }

    // ---- UI helpers ----

    private fun pushResult(result: TestResult) {
        testData?.results?.add(result)
        val snapshot = result.copy()
        mainHandler.post { listener?.onResultAdded(snapshot) }
    }

    private fun addLog(
        message: String,
        level: LogLevel,
    ) {
        val entry = LogEntry("[${TestUtils.timeStamp()}] $message", level)
        synchronized(logs) { logs += entry }
        Log.d(TAG, message)
        mainHandler.post {
            listener?.onLog(entry)
            if (level != LogLevel.INFO) listener?.onStatus(message)
        }
    }

    private fun publishSteps() {
        val snapshot = steps.map { it.copy() }
        mainHandler.post { listener?.onStepsChanged(snapshot) }
    }

    private fun publishProgress(
        deviceName: String,
        deviceIndex: Int,
        deviceCount: Int,
        mainLoop: Int,
    ) {
        mainHandler.post {
            listener?.onProgress(
                deviceName,
                deviceIndex,
                deviceCount,
                mainLoop,
                params.mainLoopNumber,
            )
        }
    }

    private fun setProgress(
        stepId: String,
        progress: Float,
    ) {
        steps.find { it.id == stepId }?.progress = progress.coerceIn(0f, 1f)
        publishSteps()
    }

    private fun bumpRound(stepId: String) {
        steps.find { it.id == stepId }?.let { it.currentRound += 1 }
        publishSteps()
    }

    private fun resetStepProgress() {
        steps.forEach { it.progress = 0f }
        publishSteps()
    }

    companion object {
        private const val TAG = "BleStressEngine"
    }
}
