package com.siliconlabs.bledemo.features.demo.range_test.activities

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.CountDownTimer
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.fragment.app.FragmentTransaction
import androidx.lifecycle.lifecycleScope
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.base.activities.BaseDemoActivity
import com.siliconlabs.bledemo.bluetooth.ble.*
import com.siliconlabs.bledemo.bluetooth.services.BluetoothService
import com.siliconlabs.bledemo.databinding.ActivityRangeTestBinding
import com.siliconlabs.bledemo.databinding.DialogInfoOkCancelBinding
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogDemoTypes
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogGattRequestLogger
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogRepository
import com.siliconlabs.bledemo.features.activity_log.data.RangeTestLogBucket
import com.siliconlabs.bledemo.features.activity_log.host.ActivityLogCoordinator
import com.siliconlabs.bledemo.features.activity_log.host.ActivityLogHost
import com.siliconlabs.bledemo.features.activity_log.ui.LogFragment
import com.siliconlabs.bledemo.features.demo.range_test.dialogs.RangeTestModeDialog
import com.siliconlabs.bledemo.features.demo.range_test.fragments.RangeTestFragment
import com.siliconlabs.bledemo.features.demo.range_test.models.*
import com.siliconlabs.bledemo.features.demo.range_test.presenters.RangeTestPresenter
import com.siliconlabs.bledemo.features.demo.range_test.presenters.RangeTestPresenter.Controller
import com.siliconlabs.bledemo.features.demo.range_test.presenters.RangeTestPresenter.RangeTestView
import com.siliconlabs.bledemo.home_screen.activities.MainActivity
import com.siliconlabs.bledemo.home_screen.dialogs.SelectDeviceDialog
import com.siliconlabs.bledemo.utils.AppUtil
import com.siliconlabs.bledemo.utils.BLEUtils.setNotificationForCharacteristic
import com.siliconlabs.bledemo.utils.CustomToastManager
import com.siliconlabs.bledemo.utils.Notifications
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.*
import java.util.concurrent.locks.Lock
import java.util.concurrent.locks.ReentrantLock
import javax.inject.Inject
import kotlin.math.abs

/**
 * @author Comarch S.A.
 */
@SuppressLint("MissingPermission")
@AndroidEntryPoint
class RangeTestActivity :
    BaseDemoActivity(),
    Controller,
    ActivityLogHost {
    @Inject lateinit var activityLogRepository: ActivityLogRepository

    @Inject lateinit var activityLogCoordinator: ActivityLogCoordinator

    @Inject lateinit var activityLogGattRequestLogger: ActivityLogGattRequestLogger

    private var currentSessionId: String? = null
    private var sessionStartTime: Long = 0L
    private var sessionArchived = false
    private val seededLogBuckets = mutableSetOf<RangeTestLogBucket>()
    private var isLogVisible = false
    private var selectedLogBucket = RangeTestLogBucket.TX
    private var pendingArchiveEndReason: String? = null
    private var exitingToDemos = false
    private var skipDemoScreenRestoreOnLogHidden = false
    private var suppressDisconnectUiForUserExit = false
    private val txDeviceAddresses = linkedSetOf<String>()
    private val rxDeviceAddresses = linkedSetOf<String>()
    private val loggedConnectedAddresses = mutableSetOf<String>()
    private val loggedModeSelectionForAddresses = mutableSetOf<String>()
    private val lastLoggedRunningState = mutableMapOf<String, Boolean>()
    private val lastLiveMetricsLogMs = mutableMapOf<String, Long>()
    private val lastRxAdvertisementAtMs = mutableMapOf<String, Long>()
    private val rxSessionLossHandled = mutableSetOf<String>()
    private var rxAdWatchJob: Job? = null

    private var lowerLimit: Int = 0
    private var upperLimit: Int = 0
    private var descriptor2906: BluetoothGattDescriptor? = null
    private var activeDeviceId = 1

    private var advertisementHandler: RangeTestAdvertisementHandler? = null

    private var presenter = RangeTestPresenter()
    private var processor = GattProcessor()

    private var setupData = true
    private var timerStarted = false

    private var retryAttempts = 0
    private lateinit var binding: ActivityRangeTestBinding
    private var txUpdateTimer: TxUpdateTimer? = null

    private val gattExitHelper by lazy {
        demoGattExitHelper(
            scope = lifecycleScope,
            isExitingOrFinishing = { exitingToDemos || isFinishing },
            onExitToDemos = { onDisconnectedExitToDemos() },
            onPrepareForDisconnect = { disconnectGatt ->
                advertisementHandler?.stopListening()
                stopRxAdvertisementWatch()
                txUpdateTimer?.cancel()
                service?.disconnectAllGatts()
                try {
                    listOf(
                        GattCharacteristic.RangeTestIsRunning,
                        GattCharacteristic.RangePhyConfig,
                        GattCharacteristic.RangeTestTxPower,
                        GattCharacteristic.RangeTestPacketsSend,
                        GattCharacteristic.RangeTestLog,
                    ).forEach { characteristic ->
                        setNotificationForCharacteristic(
                            disconnectGatt,
                            GattService.RangeTestService,
                            characteristic,
                            Notifications.DISABLED,
                        )
                    }
                } catch (_: Exception) {
                    // Best-effort.
                }
            },
        )
    }

    inner class TxUpdateTimer(
        private val deviceAddress: String,
    ) : CountDownTimer(Long.MAX_VALUE, TRANSMISSION_INTERVAL) {
        override fun onTick(millisUntilFinished: Long) {
            // Update sent packets when no onCharacteristicChanged callback invoked.
            presenter.getDeviceByAddress(deviceAddress)?.let {
                it.packetsSent = it.packetsSent?.plus(1)
                presenter.onPacketSentUpdated(deviceAddress, it.packetsSent ?: 0)
                maybeLogLiveMetrics(deviceAddress)
            }
        }

        override fun onFinish() {
            // nothing
        }
    }

    private fun retryConnectionAttempt() {
        retryAttempts++
        runOnUiThread {
            Handler(Looper.getMainLooper()).postDelayed({
                service?.connectGatt(
                    presenter.getDeviceInfo()?.device!!,
                    false,
                    timeoutGattCallback,
                )
            }, 1000)
        }
    }

    private val timeoutGattCallback =
        object : TimeoutGattCallback() {
            override fun onTimeout() {
                super.onTimeout()

                runOnUiThread {
                    showMessage(R.string.toast_connection_timed_out)
                    dismissModalDialog()
                    handleConnectionError()
                }
            }

            override fun onConnectionStateChange(
                gatt: BluetoothGatt?,
                status: Int,
                newState: Int,
            ) {
                super.onConnectionStateChange(gatt, status, newState)

                if (status == BluetoothGatt.GATT_SUCCESS) {
                    if (newState == BluetoothAdapter.STATE_CONNECTED) {
                        retryAttempts = 0
                        initTest(service)
                    }
                } else if (status == 133 && retryAttempts < RECONNECTION_RETRIES) {
                    retryConnectionAttempt()
                } else {
                    runOnUiThread {
                        showMessage(
                            ErrorCodes.getFailedConnectingToDeviceMessage(
                                presenter.getDeviceInfo()?.name,
                                status,
                            ),
                        )
                        dismissModalDialog()
                        handleConnectionError()
                    }
                }
            }
        }

    public override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRangeTestBinding.inflate(layoutInflater)

        setContentView(binding.root)
        prepareToolBar()
        setupUiListeners()
        setupBackNavigation()
        setupLogBucketTabListeners()
        findViewById<View>(R.id.showLogs).setOnClickListener { showActivityLog() }
        refreshLogsButtonVisibility()
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (isLogVisible) {
                        activityLogCoordinator.hideLogFragment(
                            this@RangeTestActivity,
                            binding.logFragmentContainer,
                            this@RangeTestActivity,
                        )
                    } else {
                        exitDemo()
                    }
                }
            },
        )
    }

    private fun setupLogBucketTabListeners() {
        binding.tvLogTxTab.setOnClickListener {
            selectLogBucketTab(RangeTestLogBucket.TX, binding.tvLogTxTab)
        }
        binding.tvLogRxTab.setOnClickListener {
            selectLogBucketTab(RangeTestLogBucket.RX, binding.tvLogRxTab)
        }
    }

    private fun selectLogBucketTab(
        bucket: RangeTestLogBucket,
        selectedTab: TextView,
    ) {
        selectedLogBucket = bucket
        setTabUnselected(binding.tvLogTxTab)
        setTabUnselected(binding.tvLogRxTab)
        setTabSelected(selectedTab)
        refreshVisibleLogFragment()
        updateRxAdvertisementWatch()
    }

    private fun refreshLogsButtonVisibility() {
        findViewById<View>(R.id.showLogs).visibility = if (isLogVisible) View.GONE else View.VISIBLE
    }

    private fun prepareToolBar() {
        AppUtil.setEdgeToEdge(window, this)
        setSupportActionBar(binding.toolbar)
        binding.toolbar.popupTheme = androidx.appcompat.R.style.ThemeOverlay_AppCompat_Light
        binding.toolbar.setTitleTextAppearance(this, R.style.RangeTestToolbarTitle)
        binding.toolbar.setTitleTextColor(ContextCompat.getColor(this, R.color.silabs_white))
        val actionBar = supportActionBar
        if (actionBar != null) {
            actionBar.setHomeAsUpIndicator(R.drawable.matter_back)
            actionBar.setDisplayHomeAsUpEnabled(true)
            actionBar.title = this.getString(R.string.title_Range_Test)
        }
    }

    private fun setupUiListeners() {
        binding.tvDevice1Tab.setOnClickListener {
            changeDevice(binding.tvDevice1Tab, 1)
        }

        binding.tvDevice2Tab.setOnClickListener {
            changeDevice(binding.tvDevice2Tab, 2)
        }

        binding.btnRangeTestEmptyConnect.setOnClickListener {
            showRangeTestSelectDeviceDialog(activeDeviceId)
        }
    }

    override fun onBluetoothServiceBound() {
        gattExitHelper.reset()
        selectTab(binding.tvDevice1Tab)
        changeDevice(binding.tvDevice1Tab, 1)
    }

    override fun onResume() {
        super.onResume()
        if (sessionArchived || isFinishing || exitingToDemos ||
            gattExitHelper.isPendingExitAfterDisconnect
        ) {
            return
        }
    }

    private fun switchCurrentDevice() {
        activeDeviceId =
            if (activeDeviceId == 1) {
                2
            } else {
                1
            }
        presenter.switchCurrentDevice()
    }

    private fun changeDevice(
        tvTab: TextView,
        which: Int,
        showDevicePickerIfEmpty: Boolean = true,
    ) {
        removeRangeTestFragment()
        activeDeviceId = which
        presenter.setCurrentDevice(which)
        runOnUiThread { selectTab(tvTab) }

        if (presenter.getDeviceInfo() == null) {
            if (showDevicePickerIfEmpty) {
                showRangeTestSelectDeviceDialog(which)
            } else {
                updateRangeTestEmptyState()
            }
        } else {
            showRangeTestFragment(presenter.getMode())
        }
    }

    private fun showRangeTestSelectDeviceDialog(which: Int) {
        if (isFinishing || isDestroyed || supportFragmentManager.isStateSaved) {
            updateRangeTestEmptyState()
            return
        }
        if (supportFragmentManager.findFragmentByTag(SELECT_DEVICE_DIALOG_TAG) != null) {
            return
        }

        val tvTab = if (which == 1) binding.tvDevice1Tab else binding.tvDevice2Tab
        val dialog = SelectDeviceDialog.newDialog(BluetoothService.GattConnectType.RANGE_TEST, service)
        dialog.setCallback(
            object : SelectDeviceDialog.RangeTestCallback {
                override fun getBluetoothDeviceInfo(info: BluetoothDeviceInfo?) {
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        showModalDialog(ConnectionStatus.CONNECTING) {
                            if (isFinishing) return@showModalDialog
                            presenter.getDeviceInfo()?.address?.let {
                                service?.clearConnectedGatt()
                                presenter.resetDeviceAt(which)
                            }
                            tvTab.text = getString(R.string.range_test_no_device)
                        }
                        tvTab.text = info?.device?.name
                    }

                    presenter.setDeviceInfo(info)
                    service?.let {
                        it.isNotificationEnabled = false
                        it.connectGatt(
                            presenter.getDeviceInfo()?.device!!,
                            false,
                            timeoutGattCallback,
                        )
                    }
                }

                override fun onCancel() {
                    switchCurrentDevice()
                    updateRangeTestEmptyState()
                }
            },
        )
        dialog.show(supportFragmentManager, SELECT_DEVICE_DIALOG_TAG)
    }

    override fun onPause() {
        super.onPause()
        if (isFinishing) {
            service?.registerGattCallback(false, null)
        }
    }

    override fun onDestroy() {
        syncGattForExitHelper()
        gattExitHelper.releaseGatt()
        if (!sessionArchived) {
            runBlocking {
                archiveSessionIfNeeded(END_REASON_DESTROY)
            }
        }
        service?.isNotificationEnabled = true
        advertisementHandler = null
        super.onDestroy()
    }

    override fun setView(view: RangeTestView?) {
        presenter.setView(view)
    }

    override fun initTestMode(mode: RangeTestMode?) {
        initTestView(mode, true)
        presenter.getDeviceInfo()?.address?.let { address ->
            logDeviceConfiguredForAddress(
                address,
                mode,
                presenter.getDeviceInfo()?.name ?: address,
            )
        }
    }

    override fun cancelTestMode() {
        dismissModalDialog()
        finish()
    }

    override fun updateTxPower(power: Int) {
        withGatt(SetValueGattAction(GattCharacteristic.RangeTestTxPower, power))
    }

    override fun updatePayloadLength(length: Int) {
        withGatt(SetValueGattAction(GattCharacteristic.RangeTestPayload, length))
    }

    override fun updateMaWindowSize(size: Int) {
        withGatt(SetValueGattAction(GattCharacteristic.RangeTestMaSize, size))
    }

    override fun updateChannel(channel: Int) {
        withGatt(SetValueGattAction(GattCharacteristic.RangeTestChannel, channel))
    }

    override fun updatePacketCount(count: Int) {
        withGatt(SetValueGattAction(GattCharacteristic.RangeTestPacketsRequired, count))
    }

    override fun updateRemoteId(id: Int) {
        withGatt(SetValueGattAction(GattCharacteristic.RangeTestDestinationId, id))
    }

    override fun updateSelfId(id: Int) {
        withGatt(SetValueGattAction(GattCharacteristic.RangeTestSourceId, id))
    }

    override fun updateUartLogEnabled(enabled: Boolean) {
        withGatt(SetValueGattAction(GattCharacteristic.RangeTestLog, enabled))
    }

    override fun toggleRunningState() {
        withGatt(
            SetValueGattAction(
                GattCharacteristic.RangeTestIsRunning,
                !presenter.getTestRunning(),
            ),
        )
    }

    override fun updatePhyConfig(id: Int) {
        withGatt(SetValueGattAction(GattCharacteristic.RangePhyConfig, id))
    }

    private fun initTestView(
        mode: RangeTestMode?,
        writeCharacteristic: Boolean,
    ) {
        presenter.setMode(mode)

        if (writeCharacteristic) {
            withGatt(SetValueGattAction(GattCharacteristic.RangeTestRadioMode, mode?.code!!))
        }

        showRangeTestFragment(presenter.getMode())
        if (!writeCharacteristic) {
            presenter.getDeviceInfo()?.address?.let { address ->
                logDeviceConfiguredForAddress(
                    address,
                    mode,
                    presenter.getDeviceInfo()?.name ?: address,
                )
            }
        }
    }

    private fun initTest(service: BluetoothService?) {
        val deviceAddress = presenter.getDeviceInfo()?.address
        val gatt: BluetoothGatt? = service?.getConnectedGatt(deviceAddress)

        if (gatt == null || !service.isGattConnected(deviceAddress)) {
            handleConnectionError()
        }

        setupData = true
        this.service = service
        ensureSessionId()
        activityLogCoordinator.attachBluetoothService(service)
        service?.registerGattCallback(false, processor)
        service?.refreshGattServices(service.connectedGatt)
    }

    private fun withGatt(action: GattAction) {
        if (presenter.getMode() == RangeTestMode.Rx && presenter.getTestRunning()) {
            return // Rx board is already disconnected and just transmits data through advertisement.
        }
        service?.let {
            val gatt = it.getConnectedGatt(presenter.getDeviceInfo()?.address)

            if (!it.isGattConnected()) {
                handleConnectionError()
                return
            }

            if (gatt == null) {
                handleConnectionError()
                return
            }

            action.run(gatt)
        } ?: handleConnectionError()
    }

    private fun initAdvertisementHandler(address: String) {
        advertisementHandler =
            object : RangeTestAdvertisementHandler(this, address) {
                override fun handleAdvertisementRecord(
                    manufacturerData: Int,
                    companyId: Int,
                    structureType: Int,
                    rssi: Int,
                    packetCount: Int,
                    packetReceived: Int,
                ) {
                    if (structureType == 0) {
                        markRxAdvertisementReceived(address)
                        presenter.onTestDataReceived(address, rssi, packetCount, packetReceived)
                        maybeLogLiveMetrics(address, rssi)
                    }
                }
            }
    }

    private fun handleConnectionError() {
        runOnUiThread {
            if (sessionArchived || isFinishing) return@runOnUiThread
            CustomToastManager.show(
                this@RangeTestActivity,
                getString(R.string.demo_range_toast_error),
                5000,
            )
            lifecycleScope.launch {
                archiveSessionIfNeeded(END_REASON_ERROR)
                finish()
            }
        }
    }

    private fun showModeSelectionDialog() {
        val modeDialog = RangeTestModeDialog()
        modeDialog.show(supportFragmentManager, "RANGE_TEST_MODE")
    }

    private fun removeRangeTestFragment() {
        val fragment = supportFragmentManager.findFragmentByTag(RANGE_TEST_FRAGMENT_TAG)
        if (fragment == null) {
            updateRangeTestEmptyState()
            return
        }
        commitFragmentTransaction(
            supportFragmentManager.beginTransaction().remove(fragment),
        )
        updateRangeTestEmptyState()
    }

    private fun showRangeTestFragment(mode: RangeTestMode?) {
        val arguments = Bundle()
        arguments.putInt(RangeTestFragment.ARG_MODE, mode?.code!!)

        val fragment = RangeTestFragment()
        fragment.arguments = arguments

        commitFragmentTransaction(
            supportFragmentManager
                .beginTransaction()
                .replace(R.id.fragment, fragment, RANGE_TEST_FRAGMENT_TAG),
        )
        updateRangeTestEmptyState()
    }

    private fun commitFragmentTransaction(transaction: FragmentTransaction) {
        if (isFinishing || isDestroyed) return
        if (supportFragmentManager.isStateSaved) {
            transaction.commitAllowingStateLoss()
        } else {
            transaction.commit()
            supportFragmentManager.executePendingTransactions()
        }
    }

    private fun updateRangeTestEmptyState() {
        val hasFragment =
            supportFragmentManager.findFragmentByTag(RANGE_TEST_FRAGMENT_TAG) != null
        val hasDevice = presenter.getDeviceInfo() != null
        binding.rangeTestEmptyState.visibility =
            if (!hasFragment && !hasDevice) View.VISIBLE else View.GONE
    }

    private fun getGenericAccessCharacteristic(characteristic: GattCharacteristic): BluetoothGattCharacteristic? {
        val gattService = service?.connectedGatt?.getService(GattService.GenericAccess.number)
        return gattService?.getCharacteristic(characteristic.uuid)
    }

    private fun getDeviceInformationCharacteristic(characteristic: GattCharacteristic): BluetoothGattCharacteristic? {
        val gattService = service?.connectedGatt?.getService(GattService.DeviceInformation.number)
        return gattService?.getCharacteristic(characteristic.uuid)
    }

    private fun getRangeTestCharacteristic(characteristic: GattCharacteristic): BluetoothGattCharacteristic? {
        val gattService = service?.connectedGatt?.getService(GattService.RangeTestService.number)
        return gattService?.getCharacteristic(characteristic.uuid)
    }

    private fun handleTxTimer(
        deviceAddress: String?,
        running: Boolean,
    ) {
        if (txUpdateTimer == null && deviceAddress != null) {
            runOnUiThread {
                txUpdateTimer = TxUpdateTimer(deviceAddress)
            }
        }

        if (running) {
            timerStarted = true
            txUpdateTimer?.cancel()
            txUpdateTimer?.start()
        } else {
            timerStarted = false
            txUpdateTimer?.cancel()
        }
    }

    private class GattCommand {
        enum class Type {
            Read,
            Write,
            Subscribe,
            ReadDescriptor,
        }

        val type: Type
        val gatt: BluetoothGatt?
        val characteristic: BluetoothGattCharacteristic?
        var descriptor: BluetoothGattDescriptor? = null

        constructor(
            type: Type,
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic?,
        ) {
            this.type = type
            this.gatt = gatt
            this.characteristic = characteristic
        }

        constructor(
            type: Type,
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            descriptor: BluetoothGattDescriptor,
        ) {
            this.type = type
            this.gatt = gatt
            this.characteristic = characteristic
            this.descriptor = descriptor
        }
    }

    private inner class GattProcessor : TimeoutGattCallback() {
        private val commands: Queue<GattCommand> = LinkedList()
        private val lock: Lock = ReentrantLock()
        private var processing = false

        private fun queueRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic?,
        ) {
            queue(GattCommand(GattCommand.Type.Read, gatt, characteristic))
        }

        private fun queueReadDescriptor(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            descriptor: BluetoothGattDescriptor,
        ) {
            queue(GattCommand(GattCommand.Type.ReadDescriptor, gatt, characteristic, descriptor))
        }

        fun queueWrite(
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic,
        ) {
            queue(GattCommand(GattCommand.Type.Write, gatt, characteristic))
        }

        private fun queueSubscribe(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic?,
        ) {
            queue(GattCommand(GattCommand.Type.Subscribe, gatt, characteristic))
        }

        private fun addToQueue(gattCommand: GattCommand) {
            commands.add(gattCommand)
        }

        private fun queue(command: GattCommand) {
            lock.lock()
            try {
                commands.add(command)
                if (!processing) {
                    processNextCommand()
                }
            } finally {
                lock.unlock()
            }
        }

        private fun processNextCommand() {
            var success = false

            val command = commands.poll()
            if (command?.gatt != null && command.characteristic != null) {
                val gatt = command.gatt
                val characteristic = command.characteristic

                logGattCommand(gatt, characteristic, command.type)

                success =
                    when (command.type) {
                        GattCommand.Type.Read -> {
                            gatt.readCharacteristic(characteristic)
                        }

                        GattCommand.Type.Write -> {
                            gatt.writeCharacteristic(characteristic)
                        }

                        GattCommand.Type.Subscribe -> {
                            val gattCharacteristic = GattCharacteristic.fromUuid(characteristic.uuid)
                            val gattService = GattService.fromUuid(characteristic.service.uuid)
                            setNotificationForCharacteristic(
                                gatt,
                                gattService,
                                gattCharacteristic,
                                Notifications.INDICATE,
                            )
                        }

                        GattCommand.Type.ReadDescriptor -> {
                            gatt.readDescriptor(command.descriptor)
                        }
                    }
            }

            processing = success

            dismissModalDialogWhenSetupCompleted()
        }

        private fun dismissModalDialogWhenSetupCompleted() {
            if (setupData && commands.isEmpty()) {
                setupData = false
                runOnUiThread { dismissModalDialog() }
            }
        }

        private fun handleCommandProcessed() {
            lock.lock()
            try {
                if (commands.isEmpty()) {
                    processing = false
                } else {
                    processNextCommand()
                }
            } finally {
                lock.unlock()
            }
        }

        override fun onConnectionStateChange(
            gatt: BluetoothGatt,
            status: Int,
            newState: Int,
        ) {
            super.onConnectionStateChange(gatt, status, newState)
            if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                if (gattExitHelper.onConnectionDisconnected()) return
                if (suppressDisconnectUiForUserExit || exitingToDemos || isFinishing) return
            }
            presenter.getDeviceByAddress(gatt.device.address)?.let {
                // Start RX: firmware drops GATT so stats arrive via advertisements.
                // Some stacks report 0x13 (19); others report Android GATT error 0x0101 (257).
                val expectedRxStartDisconnect =
                    it.mode == RangeTestMode.Rx &&
                        newState == BluetoothProfile.STATE_DISCONNECTED &&
                        (status == 19 || status == 257)

                if (expectedRxStartDisconnect) {
                    // "Start RX" results in disconnecting the board. Data comes through advertisement data.
                    if (isFinishing) return

                    synchronized(this@RangeTestActivity) {
                        initAdvertisementHandler(gatt.device.address)
                        markRxAdvertisementReceived(gatt.device.address)
                        advertisementHandler?.startListening()
                        presenter.onRunningStateUpdated(gatt.device.address, true)
                        presenter.setTestRunning(gatt.device.address, true)
                        logRxTestStarted(gatt.device.address)
                        logRunningStateIfNeeded(gatt.device.address, true)
                        updateRxAdvertisementWatch()
                    }
                }

                if (!expectedRxStartDisconnect && newState == BluetoothProfile.STATE_DISCONNECTED) {
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        dismissModalDialog()

                        if (it.mode == RangeTestMode.Tx && it.testRunning) {
                            onTxRunningDisconnect(gatt.device.address, status)
                            return@runOnUiThread
                        }

                        unregisterDeviceAddress(gatt.device.address)
                        clearAdvertisementSessionForAddress(gatt.device.address)
                        val resetDeviceId =
                            if (it === presenter.deviceState1) {
                                1
                            } else {
                                2
                            }
                        logDisconnectedForAddress(gatt.device.address)
                        showMessage(
                            ErrorCodes.getDeviceDisconnectedMessage(
                                presenter
                                    .getDeviceInfoAt(
                                        resetDeviceId,
                                    )?.name,
                                status,
                            ),
                        )
                        presenter.resetDeviceAt(resetDeviceId)
                        handleUnexpectedDisconnect(status, gatt.device.address)

                        if (resetDeviceId == 1) {
                            binding.tvDevice1Tab.text = getString(R.string.range_test_no_device)
                            changeDevice(binding.tvDevice1Tab, 1, showDevicePickerIfEmpty = false)
                        } else {
                            binding.tvDevice2Tab.text = getString(R.string.range_test_no_device)
                            changeDevice(binding.tvDevice2Tab, 2, showDevicePickerIfEmpty = false)
                        }
                    }
                }
            }
        }

        override fun onServicesDiscovered(
            gatt: BluetoothGatt,
            status: Int,
        ) {
            super.onServicesDiscovered(gatt, status)

            if (status != BluetoothGatt.GATT_SUCCESS) {
                handleConnectionError()
                return
            }

            addToQueue(
                GattCommand(
                    GattCommand.Type.Read,
                    gatt,
                    getRangeTestCharacteristic(GattCharacteristic.RangeTestIsRunning),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Read,
                    gatt,
                    getRangeTestCharacteristic(GattCharacteristic.RangeTestRadioMode),
                ),
            )

            addToQueue(
                GattCommand(
                    GattCommand.Type.Read,
                    gatt,
                    getGenericAccessCharacteristic(GattCharacteristic.DeviceName),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Read,
                    gatt,
                    getDeviceInformationCharacteristic(GattCharacteristic.ModelNumberString),
                ),
            )

            addToQueue(
                GattCommand(
                    GattCommand.Type.Read,
                    gatt,
                    getRangeTestCharacteristic(GattCharacteristic.RangePhyList),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Read,
                    gatt,
                    getRangeTestCharacteristic(GattCharacteristic.RangePhyConfig),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Read,
                    gatt,
                    getRangeTestCharacteristic(GattCharacteristic.RangeTestTxPower),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Read,
                    gatt,
                    getRangeTestCharacteristic(GattCharacteristic.RangeTestPacketsSend),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Read,
                    gatt,
                    getRangeTestCharacteristic(GattCharacteristic.RangeTestDestinationId),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Read,
                    gatt,
                    getRangeTestCharacteristic(GattCharacteristic.RangeTestSourceId),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Read,
                    gatt,
                    getRangeTestCharacteristic(GattCharacteristic.RangeTestPacketsRequired),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Read,
                    gatt,
                    getRangeTestCharacteristic(GattCharacteristic.RangeTestChannel),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Read,
                    gatt,
                    getRangeTestCharacteristic(GattCharacteristic.RangeTestPayload),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Read,
                    gatt,
                    getRangeTestCharacteristic(GattCharacteristic.RangeTestMaSize),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Read,
                    gatt,
                    getRangeTestCharacteristic(GattCharacteristic.RangeTestLog),
                ),
            )

            addToQueue(
                GattCommand(
                    GattCommand.Type.Subscribe,
                    gatt,
                    getRangeTestCharacteristic(GattCharacteristic.RangeTestIsRunning),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Subscribe,
                    gatt,
                    getRangeTestCharacteristic(GattCharacteristic.RangePhyConfig),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Subscribe,
                    gatt,
                    getRangeTestCharacteristic(GattCharacteristic.RangeTestTxPower),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Subscribe,
                    gatt,
                    getRangeTestCharacteristic(GattCharacteristic.RangeTestPacketsSend),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Subscribe,
                    gatt,
                    getRangeTestCharacteristic(GattCharacteristic.RangeTestDestinationId),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Subscribe,
                    gatt,
                    getRangeTestCharacteristic(GattCharacteristic.RangeTestSourceId),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Subscribe,
                    gatt,
                    getRangeTestCharacteristic(GattCharacteristic.RangeTestPacketsRequired),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Subscribe,
                    gatt,
                    getRangeTestCharacteristic(GattCharacteristic.RangeTestChannel),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Subscribe,
                    gatt,
                    getRangeTestCharacteristic(GattCharacteristic.RangeTestRadioMode),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Subscribe,
                    gatt,
                    getRangeTestCharacteristic(GattCharacteristic.RangeTestPayload),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Subscribe,
                    gatt,
                    getRangeTestCharacteristic(GattCharacteristic.RangeTestMaSize),
                ),
            )

            // Add to queue and start executing
            queueSubscribe(gatt, getRangeTestCharacteristic(GattCharacteristic.RangeTestLog))

            if (setupData) runOnUiThread { showModalDialog(ConnectionStatus.READING_DEVICE_STATE) }
        }

        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            super.onCharacteristicRead(gatt, characteristic, status)

            val descriptorUuid = UUID.fromString("00002906-0000-1000-8000-00805f9b34fb")
            if (characteristic != null) {
                descriptor2906 = characteristic.getDescriptor(descriptorUuid)
            }
            if (status != BluetoothGatt.GATT_SUCCESS) {
                handleConnectionError()
                return
            }

            handleCommandProcessed()

            val gattCharacteristic = GattCharacteristic.fromUuid(characteristic.uuid)

            if (gattCharacteristic != null) {
                updatePresenter(gatt, characteristic, gattCharacteristic)

                if (gattCharacteristic === GattCharacteristic.RangeTestTxPower || gattCharacteristic === GattCharacteristic.RangeTestPayload ||
                    gattCharacteristic === GattCharacteristic.RangeTestMaSize
                ) {
                    val descriptors = characteristic.descriptors
                    if (descriptors.size > 1) {
                        queueReadDescriptor(gatt, characteristic, descriptors[descriptors.size - 1])
                    }
                } else {
                    if (gattCharacteristic === GattCharacteristic.RangeTestChannel) {
                        val descriptors = characteristic.descriptors
                        if (descriptors.size > 1) {
                            descriptor2906?.let { queueReadDescriptor(gatt, characteristic, it) }
                        }
                    }
                }
            }
        }

        override fun onDescriptorRead(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int,
        ) {
            super.onDescriptorRead(gatt, descriptor, status)
            if (descriptor?.uuid == UUID.fromString("00002906-0000-1000-8000-00805f9b34fb")) {
                try {
                    val validRangeValue = descriptor.value
                    lowerLimit =
                        (validRangeValue[1].toInt() and 0xFF) shl 8 or (validRangeValue[0].toInt() and 0xFF)
                    upperLimit =
                        (validRangeValue[3].toInt() and 0xFF) shl 8 or (validRangeValue[2].toInt() and 0xFF)
                    RangeTestValues.setChannelsMinMax(lowerLimit, upperLimit)
                    val gattCharacteristic1 =
                        GattCharacteristic.fromUuid(descriptor.characteristic.uuid)
                    gattCharacteristic1?.let {
                        updatePresenter(gatt, descriptor, it)
                    }
                } catch (e: Exception) {
                    e.stackTrace
                }
            }
            if (status != BluetoothGatt.GATT_SUCCESS) {
                handleConnectionError()
                return
            }

            handleCommandProcessed()

            val gattCharacteristic = GattCharacteristic.fromUuid(descriptor.characteristic.uuid)

            gattCharacteristic?.let {
                updatePresenter(gatt, descriptor, it)
            }
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            super.onCharacteristicWrite(gatt, characteristic, status)

            if (status != BluetoothGatt.GATT_SUCCESS) {
                handleConnectionError()
                return
            }

            handleCommandProcessed()

            val gattCharacteristic = GattCharacteristic.fromUuid(characteristic.uuid)

            if (presenter.getMode() == RangeTestMode.Tx) {
                when (gattCharacteristic) {
                    GattCharacteristic.RangeTestIsRunning -> {
                        presenter.setTestRunning(
                            gatt.device.address,
                            characteristic.getIntValue(
                                BluetoothGattCharacteristic.FORMAT_UINT8,
                                0,
                            ) != 0,
                        )
                        setKeepScreenOn(presenter.getTestRunning())
                        handleTxTimer(gatt.device.address, presenter.getTestRunning())
                        presenter.onRunningStateUpdated(
                            gatt.device.address,
                            presenter.getTestRunning(),
                        )
                        logRunningStateIfNeeded(gatt.device.address, presenter.getTestRunning())
                    }

                    GattCharacteristic.RangeTestPacketsRequired -> {
                        val packetsRequired =
                            characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT16, 0)
                        val repeat = packetsRequired == RangeTestValues.PACKET_COUNT_REPEAT
                        presenter.onPacketRequiredUpdated(gatt.device.address, packetsRequired)
                        presenter.onPacketCountRepeatUpdated(gatt.device.address, repeat)
                    }

                    else -> {}
                }
            }

            if (gattCharacteristic === GattCharacteristic.RangePhyConfig) {
                queueRead(gatt, getRangeTestCharacteristic(GattCharacteristic.RangeTestPayload))
            }

            when (gattCharacteristic) {
                GattCharacteristic.RangeTestDestinationId,
                GattCharacteristic.RangeTestSourceId,
                GattCharacteristic.RangeTestPacketsRequired,
                GattCharacteristic.RangeTestChannel,
                GattCharacteristic.RangeTestTxPower,
                GattCharacteristic.RangeTestPayload,
                GattCharacteristic.RangeTestMaSize,
                GattCharacteristic.RangeTestLog,
                GattCharacteristic.RangePhyConfig,
                GattCharacteristic.RangePhyList,
                -> {
                    updatePresenter(
                        gatt,
                        characteristic,
                        gattCharacteristic,
                    )
                }

                else -> {}
            }
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int,
        ) {
            super.onDescriptorWrite(gatt, descriptor, status)

            if (status != BluetoothGatt.GATT_SUCCESS) {
                handleConnectionError()
                return
            }

            handleCommandProcessed()
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ) {
            super.onCharacteristicChanged(gatt, characteristic)

            val gattCharacteristic = GattCharacteristic.fromUuid(characteristic.uuid)

            gattCharacteristic?.let {
                updatePresenter(gatt, characteristic, it)
            }
        }

        private fun updatePresenter(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            gattCharacteristic: GattCharacteristic,
        ) {
            when (gattCharacteristic) {
                GattCharacteristic.DeviceName -> {
                    val deviceName = characteristic.getStringValue(0)
                    presenter.onDeviceNameUpdated(gatt.device.address, deviceName)
                }

                GattCharacteristic.ModelNumberString -> {
                    var modelNumber = characteristic.getStringValue(0)

                    val patternDuplicateOpn = "opn\\[.*]"
                    modelNumber = modelNumber.replaceFirst(patternDuplicateOpn.toRegex(), "")

                    presenter.onModelNumberUpdated(gatt.device.address, modelNumber)
                }

                GattCharacteristic.RangeTestDestinationId -> {
                    val remoteId =
                        characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 0)
                    presenter.onRemoteIdUpdated(gatt.device.address, remoteId)
                }

                GattCharacteristic.RangeTestSourceId -> {
                    val selfId =
                        characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 0)
                    presenter.onSelfIdUpdated(gatt.device.address, selfId)
                }

                GattCharacteristic.RangeTestPacketsSend -> {
                    val deviceResponding = presenter.getDeviceByAddress(gatt.device.address)
                    val packetsSent =
                        characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT16, 0)
                    if (deviceResponding?.testRunning == true) {
                        if (!timerStarted && packetsSent > 0) {
                            handleTxTimer(gatt.device.address, true)
                        }
                        presenter.onPacketSentUpdated(gatt.device.address, packetsSent)
                        maybeLogLiveMetrics(gatt.device.address)
                    }
                }

                GattCharacteristic.RangeTestPacketsRequired -> {
                    val packetsRequired =
                        characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT16, 0)
                    val repeat = packetsRequired == RangeTestValues.PACKET_COUNT_REPEAT

                    presenter.onPacketRequiredUpdated(gatt.device.address, packetsRequired)
                    presenter.onPacketCountRepeatUpdated(gatt.device.address, repeat)
                }

                GattCharacteristic.RangeTestChannel -> {
                    val channel =
                        characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT16, 0)
                    presenter.onChannelNumberUpdated(gatt.device.address, channel)
                }

                GattCharacteristic.RangeTestRadioMode -> {
                    val radioMode =
                        characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 0)
                    val rangeTestMode = RangeTestMode.fromCode(radioMode)

                    if (service?.connectedGatt == gatt) {
                        if (presenter.getMode() == null && presenter.getTestRunning()) {
                            initTestView(rangeTestMode, false)
                            presenter.onRunningStateUpdated(
                                gatt.device.address,
                                presenter.getTestRunning(),
                            )
                        } else if (presenter.getMode() != null) {
                            initTestView(rangeTestMode, false)
                        }
                    } else {
                        val otherSlot = if (activeDeviceId == 1) 2 else 1
                        presenter.setModeAt(otherSlot, rangeTestMode)
                        val deviceName = presenter.getDeviceInfoAt(otherSlot)?.name ?: gatt.device.name ?: gatt.device.address
                        logDeviceConfiguredForAddress(gatt.device.address, rangeTestMode, deviceName)
                    }
                }

                GattCharacteristic.RangeTestTxPower -> {
                    val txPower =
                        characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_SINT16, 0)
                    presenter.onTxPowerUpdated(gatt.device.address, txPower)
                }

                GattCharacteristic.RangeTestPayload -> {
                    val payloadLength =
                        characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 0)
                    presenter.onPayloadLengthUpdated(gatt.device.address, payloadLength)
                }

                GattCharacteristic.RangeTestMaSize -> {
                    val maWindowSize =
                        characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 0)
                    presenter.onMaWindowSizeUpdated(gatt.device.address, maWindowSize)
                }

                GattCharacteristic.RangeTestLog -> {
                    val log =
                        characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 0)
                    presenter.onUartLogEnabledUpdated(gatt.device.address, log != 0)
                }

                GattCharacteristic.RangeTestIsRunning -> {
                    presenter.getDeviceByAddress(gatt.device.address)?.let {
                        when (it.mode) {
                            null -> {
                                showModeSelectionDialog()
                            }

                            RangeTestMode.Tx -> {
                                presenter.setTestRunning(
                                    gatt.device.address,
                                    characteristic.getIntValue(
                                        BluetoothGattCharacteristic.FORMAT_UINT8,
                                        0,
                                    ) != 0,
                                )
                                handleTxTimer(gatt.device.address, it.testRunning)
                                presenter.onRunningStateUpdated(gatt.device.address, it.testRunning)
                                logRunningStateIfNeeded(gatt.device.address, it.testRunning)
                            }

                            else -> {}
                        }
                    }
                }

                GattCharacteristic.RangePhyConfig -> {
                    val phyConfig =
                        characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 0)
                    presenter.onPhyConfigUpdated(gatt.device.address, phyConfig)

                    val connectedGatt = service?.connectedGatt
                    if (connectedGatt != null) {
                        queueRead(
                            connectedGatt,
                            getRangeTestCharacteristic(GattCharacteristic.RangeTestPayload),
                        )
                    }
                }

                GattCharacteristic.RangePhyList -> {
                    val phyConfigs = LinkedHashMap<Int, String>()

                    val phyConfigsList = characteristic.getStringValue(0)
                    val phyConfigsListSplit = phyConfigsList.split(",".toRegex()).toTypedArray()

                    for (phyConfigPair in phyConfigsListSplit) {
                        val phyConfigPairSplit = phyConfigPair.split(":".toRegex()).toTypedArray()
                        if (phyConfigPairSplit.size == 2) {
                            val id = Integer.valueOf(phyConfigPairSplit[0])
                            val name = phyConfigPairSplit[1]
                            phyConfigs[id] = name
                        }
                    }

                    presenter.onPhyMapUpdated(gatt.device.address, phyConfigs)
                }

                else -> {}
            }
        }

        private fun updatePresenter(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            gattCharacteristic: GattCharacteristic,
        ) {
            val descriptorValues = descriptor.value

            if (descriptorValues.size % 2 != 0) {
                return
            }

            val firstValueArray = Arrays.copyOfRange(descriptorValues, 0, descriptorValues.size / 2)
            val secondValueArray =
                Arrays.copyOfRange(
                    descriptorValues,
                    descriptorValues.size / 2,
                    descriptorValues.size,
                )
            val wrappedFirstValue = ByteBuffer.wrap(firstValueArray).order(ByteOrder.LITTLE_ENDIAN)
            val wrappedSecondValue =
                ByteBuffer.wrap(secondValueArray).order(ByteOrder.LITTLE_ENDIAN)
            val rangeFrom: Int
            val rangeTo: Int

            when (gattCharacteristic) {
                GattCharacteristic.RangeTestTxPower -> {
                    rangeFrom = wrappedFirstValue.short.toInt()
                    rangeTo = wrappedSecondValue.short.toInt()
                    presenter.onTxPowerRangeUpdated(gatt.device.address, rangeFrom, rangeTo)
                }

                GattCharacteristic.RangeTestPayload -> {
                    rangeFrom = firstValueArray[0].toInt()
                    rangeTo = secondValueArray[0].toInt()
                    presenter.onPayloadLengthRangeUpdated(gatt.device.address, rangeFrom, rangeTo)
                }

                GattCharacteristic.RangeTestMaSize -> {
                    rangeFrom = abs(firstValueArray[0].toInt())
                    rangeTo = abs(secondValueArray[0].toInt())
                    presenter.onMaWindowSizeRangeUpdated(gatt.device.address, rangeFrom, rangeTo)
                }

                else -> {
                }
            }
        }
    }

    private fun setKeepScreenOn(enabled: Boolean) {
        runOnUiThread {
            if (enabled) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    private interface GattAction {
        fun run(gatt: BluetoothGatt?)
    }

    private inner class SetValueGattAction : GattAction {
        private val characteristic: GattCharacteristic
        private val value: Int

        constructor(characteristic: GattCharacteristic, value: Boolean) {
            this.characteristic = characteristic
            this.value = if (value) 1 else 0
        }

        constructor(characteristic: GattCharacteristic, value: Int) {
            this.characteristic = characteristic
            this.value = value
        }

        override fun run(gatt: BluetoothGatt?) {
            val characteristic = getRangeTestCharacteristic(characteristic) ?: return

            val currentValue = getCurrentValueOf(characteristic)
            if (currentValue == null || currentValue == value) {
                return
            }

            writeValueFor(gatt, characteristic)
        }

        private fun getCurrentValueOf(characteristic: BluetoothGattCharacteristic): Int? {
            val value = characteristic.value

            return if (value == null || value.isEmpty()) {
                null
            } else {
                characteristic.getIntValue(this.characteristic.format, 0)
            }
        }

        private fun writeValueFor(
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic,
        ) {
            characteristic.setValue(value, this.characteristic.format, 0)
            processor.queueWrite(gatt, characteristic)
        }
    }

    private fun selectTab(tvTab: TextView) {
        setTabUnselected(binding.tvDevice1Tab)
        setTabUnselected(binding.tvDevice2Tab)
        setTabSelected(tvTab)
    }

    private fun setTabSelected(textView: TextView?) {
        textView?.setBackgroundResource(R.drawable.range_test_tab_selected)
        textView?.setTextColor(ContextCompat.getColor(this, R.color.silabs_primary_text))
        textView?.typeface = ResourcesCompat.getFont(this, R.font.stolzl_regular)
            ?: Typeface.DEFAULT
    }

    private fun setTabUnselected(textView: TextView?) {
        textView?.background = null
        textView?.setTextColor(ContextCompat.getColor(this, R.color.silabs_primary_text))
        textView?.typeface = ResourcesCompat.getFont(this, R.font.stolzl_regular)
            ?: Typeface.DEFAULT
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        when (item.itemId) {
            android.R.id.home -> {
                onBackPressedDispatcher.onBackPressed()
                true
            }

            else -> {
                super.onOptionsItemSelected(item)
            }
        }

    private fun showActivityLog() {
        val sessionId = ensureSessionId()
        activityLogCoordinator.showRangeTestLogFragment(
            activity = this,
            containerId = R.id.log_fragment_host,
            containerView = binding.logFragmentContainer,
            sessionId = sessionId,
            bucket = selectedLogBucket,
            deviceAddresses = addressesForBucket(selectedLogBucket),
            host = this,
        )
    }

    private fun refreshVisibleLogFragment() {
        if (!isLogVisible) return
        (supportFragmentManager.findFragmentByTag(ActivityLogCoordinator.LOG_FRAGMENT_TAG) as? LogFragment)?.let { fragment ->
            fragment.updateRangeTestBucket(selectedLogBucket, addressesForBucket(selectedLogBucket))
            fragment.refreshRangeTestEntries()
            fragment.refreshConnectionState()
        }
    }

    override fun onLogFragmentShown() {
        isLogVisible = true
        binding.demoContentContainer.visibility = View.GONE
        binding.logFragmentContainer.visibility = View.VISIBLE
        selectLogBucketTab(selectedLogBucket, bucketTabView(selectedLogBucket))
        supportActionBar?.title = getString(R.string.activity_log)
        refreshLogsButtonVisibility()
        (supportFragmentManager.findFragmentByTag(ActivityLogCoordinator.LOG_FRAGMENT_TAG) as? LogFragment)
            ?.refreshConnectionState()
        updateRxAdvertisementWatch()
    }

    override fun onLogFragmentHidden() {
        isLogVisible = false
        stopRxAdvertisementWatch()
        binding.logFragmentContainer.visibility = View.GONE
        binding.demoContentContainer.visibility = View.VISIBLE
        supportActionBar?.title = getString(R.string.title_Range_Test)
        refreshLogsButtonVisibility()
        if (!skipDemoScreenRestoreOnLogHidden) {
            restoreDemoScreenContent()
        }
        skipDemoScreenRestoreOnLogHidden = false
    }

    private fun restoreDemoScreenContent() {
        val mode = presenter.getMode()
        val hasDevice = presenter.getDeviceInfo() != null
        if (hasDevice && mode != null) {
            val existingFragment = supportFragmentManager.findFragmentByTag(RANGE_TEST_FRAGMENT_TAG)
            if (existingFragment == null) {
                showRangeTestFragment(mode)
            } else {
                updateRangeTestEmptyState()
            }
        } else {
            removeRangeTestFragment()
            updateRangeTestEmptyState()
        }
    }

    override fun onLiveActivityLogCleared() {
        if (!isLogVisible) return
        val sessionId = currentSessionId ?: return
        val bucket = selectedLogBucket
        if (isRangeTestLogBucketConfigured(bucket) && !isRangeTestBucketConnected(bucket)) {
            activityLogRepository.addRangeTestDisconnectedEntry(sessionId, bucket)
        }
        refreshVisibleLogFragment()
    }

    override fun getLiveLogDeviceAddress(): String? = null

    override fun isLogHostDeviceConnected(): Boolean {
        if (isLogVisible) {
            // An unconfigured TX/RX tab has no device to lose. Keep the log page open
            // with empty entries instead of treating it as a disconnection.
            if (!isRangeTestLogBucketConfigured(selectedLogBucket)) {
                return true
            }
            return isRangeTestBucketConnected(selectedLogBucket)
        }
        return RangeTestLogBucket.entries.any { isRangeTestBucketConnected(it) }
    }

    private fun isRangeTestLogBucketConfigured(bucket: RangeTestLogBucket): Boolean =
        addressesForBucket(bucket).isNotEmpty() || seededLogBuckets.contains(bucket)

    private fun isRangeTestBucketConnected(bucket: RangeTestLogBucket): Boolean {
        val addresses = addressesForBucket(bucket)
        if (addresses.isEmpty()) {
            val activeDevice = presenter.getDeviceInfo() ?: return false
            val activeAddress = activeDevice.address
            val activeBucket =
                bucketForAddress(activeAddress)
                    ?: presenter.getDeviceByAddress(activeAddress)?.mode?.let { bucketForMode(it) }
            if (activeBucket != bucket) return false
            return isRangeTestAddressConnected(activeAddress)
        }
        return addresses.any(::isRangeTestAddressConnected)
    }

    private fun isRangeTestAddressConnected(address: String): Boolean {
        if (service?.isGattConnected(address) == true) return true
        val device = presenter.getDeviceByAddress(address) ?: return false
        if (device.mode == RangeTestMode.Rx && device.testRunning && advertisementHandler != null) {
            return isRxAdvertisementSessionActive(address)
        }
        return false
    }

    private fun markRxAdvertisementReceived(address: String) {
        lastRxAdvertisementAtMs[address] = System.currentTimeMillis()
        rxSessionLossHandled.remove(address)
    }

    private fun isRxAdvertisementSessionActive(address: String): Boolean {
        val lastAdAt = lastRxAdvertisementAtMs[address] ?: return false
        return System.currentTimeMillis() - lastAdAt <= RX_ADVERTISEMENT_STALE_MS
    }

    private fun updateRxAdvertisementWatch() {
        stopRxAdvertisementWatch()
        if (!isLogVisible || selectedLogBucket != RangeTestLogBucket.RX) return
        rxAdWatchJob =
            lifecycleScope.launch {
                while (isActive && isLogVisible && selectedLogBucket == RangeTestLogBucket.RX) {
                    checkRxAdvertisementStaleDisconnect()
                    delay(RX_AD_WATCH_INTERVAL_MS)
                }
            }
    }

    private fun stopRxAdvertisementWatch() {
        rxAdWatchJob?.cancel()
        rxAdWatchJob = null
    }

    private fun checkRxAdvertisementStaleDisconnect() {
        addressesForBucket(RangeTestLogBucket.RX).forEach { address ->
            val device = presenter.getDeviceByAddress(address) ?: return@forEach
            if (device.mode != RangeTestMode.Rx || !device.testRunning || advertisementHandler == null) {
                return@forEach
            }
            if (!isRxAdvertisementSessionActive(address)) {
                handleRxSessionLost(address)
            }
        }
    }

    private fun handleRxSessionLost(address: String) {
        if (sessionArchived || isFinishing || exitingToDemos) return
        if (!rxSessionLossHandled.add(address)) return
        clearAdvertisementSessionForAddress(address)
        logDisconnectedForAddress(address)
        handleUnexpectedDisconnect(0, address)
    }

    private fun clearAdvertisementSessionForAddress(address: String) {
        if (presenter.getDeviceByAddress(address)?.mode != RangeTestMode.Rx) return
        advertisementHandler?.stopListening()
        advertisementHandler = null
        presenter.setTestRunning(address, false)
        logRunningStateIfNeeded(address, false)
    }

    override fun onDisconnectedExitToDemos() {
        exitToDemosAfterDisconnect()
    }

    private fun exitToDemosAfterDisconnect() {
        if (exitingToDemos || isFinishing) return
        exitingToDemos = true
        suppressDisconnectUiForUserExit = false
        skipDemoScreenRestoreOnLogHidden = true
        stopRxAdvertisementWatch()
        if (isLogVisible) {
            activityLogCoordinator.hideLogFragment(
                this,
                binding.logFragmentContainer,
                this,
            )
        }
        lifecycleScope.launch {
            archiveSessionIfNeeded(String.format(END_REASON_DISCONNECT, 0))
            syncGattForExitHelper()
            gattExitHelper.releaseGatt()
            navigateToMainActivityDemos()
        }
    }

    private fun navigateToMainActivityDemos() {
        if (isFinishing) return
        val intent = Intent(this, MainActivity::class.java)
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        startActivity(intent)
        finish()
    }

    private fun exitDemo() {
        syncGattForExitHelper()
        if (!sessionArchived) {
            suppressDisconnectUiForUserExit = true
        }
        gattExitHelper.beginUserExit(sessionArchived) {
            suppressDisconnectUiForUserExit = false
            finish()
        }
    }

    private fun syncGattForExitHelper() {
        if (gatt == null) {
            gatt = service?.connectedGatt
                ?: listOfNotNull(
                    presenter.getDeviceInfo()?.address,
                    presenter.deviceState1.deviceInfo?.address,
                    presenter.deviceState2.deviceInfo?.address,
                ).firstNotNullOfOrNull { address -> service?.getConnectedGatt(address) }
        }
        if (connectionAddress == null) {
            connectionAddress = gatt?.device?.address
                ?: presenter.getDeviceInfo()?.address
        }
    }

    private suspend fun archiveSessionIfNeeded(endReason: String) {
        if (sessionArchived) return
        val sessionId = currentSessionId ?: return
        val stopBucket =
            when {
                seededLogBuckets.contains(RangeTestLogBucket.TX) -> RangeTestLogBucket.TX
                seededLogBuckets.contains(RangeTestLogBucket.RX) -> RangeTestLogBucket.RX
                else -> RangeTestLogBucket.TX
            }
        if (!activityLogRepository.hasRangeTestDemoStoppedEntry(sessionId, stopBucket)) {
            activityLogRepository.addRangeTestDemoStoppedEntry(
                sessionId,
                stopBucket,
                demoStoppedDescription(),
            )
        }
        val primaryAddress =
            txDeviceAddresses.firstOrNull()
                ?: rxDeviceAddresses.firstOrNull()
                ?: presenter.deviceState1.deviceInfo?.address
                ?: presenter.deviceState2.deviceInfo?.address
                ?: "range_test"
        val entries = activityLogRepository.buildRangeTestArchiveEntries(sessionId)
        val session =
            activityLogRepository.buildArchiveSession(
                id = sessionId,
                demoType = ActivityLogDemoTypes.RANGE_TEST,
                demoName = buildRangeTestArchiveDemoName(),
                deviceName = buildRangeTestArchiveDeviceName(),
                deviceAddress = primaryAddress,
                startedAt = sessionStartTime,
                endedAt = System.currentTimeMillis(),
                endReason = endReason,
                lifecycleStopInfo = getString(R.string.activity_log_session_ended, endReason),
                entries = entries,
            )
        activityLogCoordinator.finalizeDemoSession(session)
        sessionArchived = true
    }

    private fun buildRangeTestArchiveDemoName(): String {
        val hasTx = seededLogBuckets.contains(RangeTestLogBucket.TX)
        val hasRx = seededLogBuckets.contains(RangeTestLogBucket.RX)
        return when {
            hasTx && hasRx -> getString(R.string.activity_log_range_test_archive_demo_tx_rx)
            hasTx -> getString(R.string.activity_log_range_test_archive_demo_tx)
            hasRx -> getString(R.string.activity_log_range_test_archive_demo_rx)
            else -> getString(R.string.title_Range_Test)
        }
    }

    private fun buildRangeTestArchiveDeviceName(): String {
        val names = linkedSetOf<String>()
        presenter.deviceState1.deviceInfo
            ?.device
            ?.name
            ?.takeIf { it.isNotBlank() }
            ?.let(names::add)
        presenter.deviceState2.deviceInfo
            ?.device
            ?.name
            ?.takeIf { it.isNotBlank() }
            ?.let(names::add)
        return when (names.size) {
            0 -> getString(R.string.title_Range_Test)
            1 -> names.first()
            else -> names.joinToString(" + ")
        }
    }

    private fun demoStoppedDescription(): String =
        getString(R.string.activity_log_demo_stopped_description, getString(R.string.title_Range_Test))

    private fun onTxRunningDisconnect(
        address: String,
        status: Int,
    ) {
        if (sessionArchived || isFinishing || exitingToDemos) return
        txUpdateTimer?.cancel()
        presenter.setTestRunning(address, false)
        logRunningStateIfNeeded(address, false)
        logDisconnectedForAddress(address)
        handleUnexpectedDisconnect(status, address)
    }

    private fun handleUnexpectedDisconnect(
        status: Int,
        disconnectedAddress: String? = null,
    ) {
        if (sessionArchived || isFinishing || exitingToDemos) return
        if (isLogVisible) {
            val affectsVisibleBucket =
                disconnectedAddress == null ||
                    bucketForAddress(disconnectedAddress) == selectedLogBucket
            if (affectsVisibleBucket) {
                (supportFragmentManager.findFragmentByTag(ActivityLogCoordinator.LOG_FRAGMENT_TAG) as? LogFragment)
                    ?.refreshConnectionState()
            } else {
                refreshVisibleLogFragment()
            }
        } else {
            showConnectionLostDialog(status)
        }
    }

    private fun logDisconnectedForAddress(address: String) {
        val sessionId = currentSessionId ?: return
        val bucket = bucketForAddress(address) ?: return
        activityLogRepository.addRangeTestDisconnectedEntry(sessionId, bucket)
        refreshVisibleLogFragment()
    }

    private fun showConnectionLostDialog(status: Int) {
        runOnUiThread {
            if (isFinishing) return@runOnUiThread

            val dialogBinding = DialogInfoOkCancelBinding.inflate(layoutInflater)
            dialogBinding.tvDialogTitle.setText(R.string.status_connection_lost)
            dialogBinding.tvDialogContent.text =
                getString(R.string.status_connection_lost_long, getString(R.string.title_Range_Test))
            dialogBinding.cbDontShowAgain.visibility = View.GONE
            dialogBinding.btnOk.visibility = View.GONE
            dialogBinding.btnCancel.setText(R.string.return_to_demos)
            dialogBinding.btnOk.setText(R.string.view_activity_log)

            val dialog =
                AlertDialog
                    .Builder(this)
                    .setView(dialogBinding.root)
                    .setCancelable(false)
                    .create()

            dialogBinding.btnOk.setOnClickListener {
                dialog.dismiss()
                showActivityLog()
                (supportFragmentManager.findFragmentByTag(ActivityLogCoordinator.LOG_FRAGMENT_TAG) as? LogFragment)
                    ?.refreshConnectionState()
            }
            dialogBinding.btnCancel.setOnClickListener {
                dialog.dismiss()
                exitingToDemos = true
                lifecycleScope.launch {
                    archiveSessionIfNeeded(String.format(END_REASON_DISCONNECT, status))
                    syncGattForExitHelper()
                    gattExitHelper.releaseGatt()
                    navigateToMainActivityDemos()
                }
            }

            dialog.show()
            dialog.window?.apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                setLayout(
                    (resources.displayMetrics.widthPixels * 0.85f).toInt(),
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
                setDimAmount(0.55f)
            }
        }
    }

    private fun ensureSessionId(): String {
        if (currentSessionId == null) {
            currentSessionId = UUID.randomUUID().toString()
            sessionStartTime = System.currentTimeMillis()
            sessionArchived = false
            currentSessionId?.let { activityLogRepository.clearRangeTestSession(it) }
        }
        return currentSessionId!!
    }

    private fun bucketForMode(mode: RangeTestMode?): RangeTestLogBucket? =
        when (mode) {
            RangeTestMode.Tx -> RangeTestLogBucket.TX
            RangeTestMode.Rx -> RangeTestLogBucket.RX
            null -> null
        }

    private fun bucketForAddress(address: String): RangeTestLogBucket? =
        when {
            txDeviceAddresses.contains(address) -> RangeTestLogBucket.TX
            rxDeviceAddresses.contains(address) -> RangeTestLogBucket.RX
            else -> presenter.getDeviceByAddress(address)?.mode?.let { bucketForMode(it) }
        }

    private fun addressesForBucket(bucket: RangeTestLogBucket): List<String> =
        when (bucket) {
            RangeTestLogBucket.TX -> txDeviceAddresses.toList()
            RangeTestLogBucket.RX -> rxDeviceAddresses.toList()
        }

    private fun bucketTabView(bucket: RangeTestLogBucket): TextView =
        when (bucket) {
            RangeTestLogBucket.TX -> binding.tvLogTxTab
            RangeTestLogBucket.RX -> binding.tvLogRxTab
        }

    private fun registerDeviceForMode(
        address: String,
        mode: RangeTestMode,
    ) {
        val bucket = bucketForMode(mode) ?: return
        when (mode) {
            RangeTestMode.Tx -> {
                txDeviceAddresses.add(address)
                rxDeviceAddresses.remove(address)
            }

            RangeTestMode.Rx -> {
                rxDeviceAddresses.add(address)
                txDeviceAddresses.remove(address)
            }
        }
        currentSessionId?.let { sessionId ->
            RangeTestLogBucket.entries.forEach { otherBucket ->
                if (otherBucket != bucket) {
                    activityLogRepository.unregisterRangeTestDeviceAddress(sessionId, otherBucket, address)
                }
            }
            activityLogRepository.registerRangeTestDeviceAddress(sessionId, bucket, address)
        }
    }

    private fun unregisterDeviceAddress(address: String) {
        txDeviceAddresses.remove(address)
        rxDeviceAddresses.remove(address)
        loggedConnectedAddresses.remove(address)
        loggedModeSelectionForAddresses.remove(address)
        lastLoggedRunningState.remove(address)
        lastLiveMetricsLogMs.remove(address)
        lastRxAdvertisementAtMs.remove(address)
        rxSessionLossHandled.remove(address)
        currentSessionId?.let { sessionId ->
            RangeTestLogBucket.entries.forEach { bucket ->
                activityLogRepository.unregisterRangeTestDeviceAddress(sessionId, bucket, address)
            }
        }
    }

    private fun ensureBucketLifecycle(
        sessionId: String,
        bucket: RangeTestLogBucket,
    ) {
        if (!seededLogBuckets.add(bucket)) return
        activityLogRepository.addRangeTestDemoStartedEntry(sessionId, bucket, sessionStartTime)
    }

    private fun logDeviceConfiguredForAddress(
        address: String,
        mode: RangeTestMode?,
        deviceName: String,
    ) {
        val sessionId = ensureSessionId()
        val bucket = bucketForMode(mode) ?: return
        registerDeviceForMode(address, mode!!)
        ensureBucketLifecycle(sessionId, bucket)
        if (!loggedConnectedAddresses.contains(address)) {
            activityLogRepository.addRangeTestConnectedEntry(
                sessionId,
                bucket,
                System.currentTimeMillis(),
                deviceName,
            )
            loggedConnectedAddresses.add(address)
        }
        if (!loggedModeSelectionForAddresses.contains(address)) {
            activityLogRepository.addRangeTestModeSelectedEntry(sessionId, bucket, mode == RangeTestMode.Tx)
            loggedModeSelectionForAddresses.add(address)
        }
        refreshVisibleLogFragment()
    }

    private fun logRxTestStarted(address: String) {
        val sessionId = currentSessionId ?: return
        val bucket = bucketForAddress(address) ?: RangeTestLogBucket.RX
        activityLogRepository.addRangeTestRxTestStartedEntry(sessionId, bucket)
    }

    private fun logRunningStateIfNeeded(
        address: String,
        running: Boolean,
    ) {
        val sessionId = currentSessionId ?: return
        val device = presenter.getDeviceByAddress(address) ?: return
        val bucket = bucketForAddress(address) ?: bucketForMode(device.mode) ?: return
        val previous = lastLoggedRunningState[address]
        if (previous == running) return
        lastLoggedRunningState[address] = running
        activityLogRepository.addRangeTestRunningStateEntry(sessionId, bucket, running)
        if (previous == true && !running) {
            logMetricsSummary(sessionId, bucket, device)
        }
    }

    private fun logMetricsSummary(
        sessionId: String,
        bucket: RangeTestLogBucket,
        device: DeviceState,
        rssi: Int? = null,
        liveProgress: Boolean = false,
    ) {
        val primaryCount: Int
        val totalCount: Int
        val per: Float?
        val ma: Float?
        val resolvedRssi: Int?
        when (bucket) {
            RangeTestLogBucket.TX -> {
                primaryCount = device.packetsSent ?: 0
                totalCount = device.packetsRequired ?: device.packetsSent ?: 0
                per = null
                ma = device.ma
                resolvedRssi = null
            }

            RangeTestLogBucket.RX -> {
                primaryCount = device.lastPacketCount.takeIf { it >= 0 } ?: 0
                totalCount = device.packetsReceived ?: 0
                per = device.per
                ma = device.ma
                resolvedRssi = rssi
            }
        }
        if (liveProgress) {
            activityLogRepository.addRangeTestProgressEntry(
                sessionId,
                bucket,
                primaryCount,
                totalCount,
                per,
                ma,
                resolvedRssi,
            )
        } else {
            activityLogRepository.addRangeTestMetricsSummaryEntry(
                sessionId,
                bucket,
                primaryCount,
                totalCount,
                per,
                ma,
                resolvedRssi,
            )
        }
    }

    private fun maybeLogLiveMetrics(
        address: String,
        rssi: Int? = null,
    ) {
        val device = presenter.getDeviceByAddress(address) ?: return
        if (!device.testRunning) return
        val sessionId = currentSessionId ?: return
        val bucket = bucketForAddress(address) ?: bucketForMode(device.mode) ?: return
        val now = System.currentTimeMillis()
        val last = lastLiveMetricsLogMs[address] ?: 0L
        if (now - last < LIVE_METRICS_INTERVAL_MS) return
        lastLiveMetricsLogMs[address] = now
        logMetricsSummary(sessionId, bucket, device, rssi, liveProgress = true)
        refreshVisibleLogFragment()
    }

    private fun logGattCommand(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        type: GattCommand.Type,
    ) {
        val sessionId = currentSessionId ?: return
        val bucket =
            bucketForAddress(gatt.device.address)
                ?: presenter.getDeviceByAddress(gatt.device.address)?.mode?.let { bucketForMode(it) }
                ?: return
        when (type) {
            GattCommand.Type.Read -> {
                activityLogGattRequestLogger.logRangeTestReadRequest(
                    sessionId,
                    bucket,
                    gatt,
                    characteristic,
                )
            }

            GattCommand.Type.Write -> {
                activityLogGattRequestLogger.logRangeTestWriteRequest(
                    sessionId,
                    bucket,
                    gatt,
                    characteristic,
                )
            }

            GattCommand.Type.Subscribe -> {
                activityLogGattRequestLogger.logRangeTestEnableNotificationsRequest(
                    sessionId,
                    bucket,
                    gatt,
                    characteristic,
                )
            }

            GattCommand.Type.ReadDescriptor -> {
                Unit
            }
        }
    }

    companion object {
        private const val SELECT_DEVICE_DIALOG_TAG = "select_device_dialog"
        private const val RANGE_TEST_FRAGMENT_TAG = "tag_show_range_test_fragment"
        private const val RECONNECTION_RETRIES = 3
        private const val TRANSMISSION_INTERVAL: Long = 1000 / 13
        private const val END_REASON_USER_EXIT = "user_exit"
        private const val END_REASON_DESTROY = "activity_destroyed"
        private const val END_REASON_DISCONNECT = "disconnect_status_%d"
        private const val END_REASON_ERROR = "connection_error"
        private const val LIVE_METRICS_INTERVAL_MS = 2_000L
        private const val RX_ADVERTISEMENT_STALE_MS = 5_000L
        private const val RX_AD_WATCH_INTERVAL_MS = 1_000L
    }
}
