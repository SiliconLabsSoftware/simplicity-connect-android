package com.siliconlabs.bledemo.features.demo.throughput.activities

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.*
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.Toolbar
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.base.activities.BaseDemoActivity
import com.siliconlabs.bledemo.bluetooth.ble.GattCharacteristic
import com.siliconlabs.bledemo.bluetooth.ble.GattService
import com.siliconlabs.bledemo.bluetooth.ble.TimeoutGattCallback
import com.siliconlabs.bledemo.databinding.DialogInfoOkCancelBinding
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogDemoTypes
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogGattRequestLogger
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogRepository
import com.siliconlabs.bledemo.features.activity_log.host.ActivityLogCoordinator
import com.siliconlabs.bledemo.features.activity_log.host.ActivityLogHost
import com.siliconlabs.bledemo.features.activity_log.ui.LogFragment
import com.siliconlabs.bledemo.features.demo.throughput.models.UpdateTest
import com.siliconlabs.bledemo.features.demo.throughput.utils.PeripheralManager
import com.siliconlabs.bledemo.features.demo.throughput.viewmodels.DataTransferMetrics
import com.siliconlabs.bledemo.features.demo.throughput.viewmodels.ThroughputViewModel
import com.siliconlabs.bledemo.home_screen.activities.MainActivity
import com.siliconlabs.bledemo.utils.AppUtil
import com.siliconlabs.bledemo.utils.BLEUtils
import com.siliconlabs.bledemo.utils.CustomToastManager
import com.siliconlabs.bledemo.utils.Notifications
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.*
import java.util.concurrent.locks.Lock
import java.util.concurrent.locks.ReentrantLock
import javax.inject.Inject

@AndroidEntryPoint
@SuppressLint("MissingPermission")
class ThroughputActivity :
    BaseDemoActivity(),
    ActivityLogHost {
    private lateinit var viewModel: ThroughputViewModel
    private val processor = GattProcessor()
    private val serverProcessor = GattServerProcessor()
    private var setupData = true
    lateinit var mToolbar: Toolbar
    private var updateTest: UpdateTest? = null

    @Inject lateinit var activityLogRepository: ActivityLogRepository

    @Inject lateinit var activityLogCoordinator: ActivityLogCoordinator

    @Inject lateinit var activityLogGattRequestLogger: ActivityLogGattRequestLogger

    private var currentSessionId: String? = null
    private var sessionStartTime: Long = 0L
    private var sessionArchived = false
    private var isLogVisible = false
    private var pendingArchiveEndReason: String? = null
    private var exitingToDemos = false
    private var serviceHasBeenSet = false
    private var wasDownloadActive = false
    private var wasUploadActive = false
    private var lastLoggedTestModeNotifications: Boolean? = null

    private val gattExitHelper by lazy {
        demoGattExitHelper(
            scope = lifecycleScope,
            isExitingOrFinishing = { exitingToDemos || isFinishing },
            onExitToDemos = { onDisconnectedExitToDemos() },
            onPrepareForDisconnect = { gatt ->
                updateTest?.stopTransmitting()
                processor.cancelPendingCallbacks()
                disableThroughputNotifications(gatt)
            },
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_throughput)
        mToolbar = findViewById(R.id.toolbar)
        viewModel = ViewModelProvider(this).get(ThroughputViewModel::class.java)
        prepareToolBar()
        setupBackNavigation()
        observeThroughputLogging()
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
                            this@ThroughputActivity,
                            findViewById(R.id.log_fragment_container),
                            this@ThroughputActivity,
                        )
                    } else {
                        exitDemo()
                    }
                }
            },
        )
    }

    private fun exitDemo() {
        gattExitHelper.beginUserExit(sessionArchived) {
            finish()
        }
    }

    private fun refreshLogsButtonVisibility() {
        findViewById<View>(R.id.showLogs).visibility = if (isLogVisible) View.GONE else View.VISIBLE
    }

    private fun prepareToolBar() {
        AppUtil.setEdgeToEdge(window, this)
        setSupportActionBar(mToolbar)
        mToolbar.popupTheme = androidx.appcompat.R.style.ThemeOverlay_AppCompat_Light
        val actionBar = supportActionBar
        if (actionBar != null) {
            actionBar.setHomeAsUpIndicator(R.drawable.matter_back)
            actionBar.setDisplayHomeAsUpEnabled(true)
            actionBar.title = getString(R.string.title_Throughput)
        }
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
        activityLogCoordinator.showLogFragment(
            activity = this,
            containerId = R.id.log_fragment_container,
            containerView = findViewById(R.id.log_fragment_container),
            deviceAddress = connectionAddress,
            host = this,
        )
    }

    override fun onLogFragmentShown() {
        isLogVisible = true
        findViewById<View>(R.id.demo_content_container).visibility = View.GONE
        supportActionBar?.title = getString(R.string.activity_log)
        refreshLogsButtonVisibility()
    }

    override fun onLogFragmentHidden() {
        isLogVisible = false
        findViewById<View>(R.id.demo_content_container).visibility = View.VISIBLE
        supportActionBar?.title = getString(R.string.title_Throughput)
        refreshLogsButtonVisibility()
        (supportFragmentManager.findFragmentByTag(ActivityLogCoordinator.LOG_FRAGMENT_TAG) as? LogFragment)
            ?.refreshConnectionState()
    }

    override fun getLiveLogDeviceAddress(): String? = connectionAddress

    override fun isLogHostDeviceConnected(): Boolean = service?.isGattConnected(connectionAddress) == true

    override fun onDisconnectedExitToDemos() {
        exitToDemosAfterDisconnect()
    }

    private fun exitToDemosAfterDisconnect() {
        if (exitingToDemos || isFinishing) return
        exitingToDemos = true
        lifecycleScope.launch {
            archiveSessionIfNeeded(String.format(END_REASON_DISCONNECT, 0))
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

    override fun onResume() {
        super.onResume()
        if (sessionArchived || isFinishing || exitingToDemos ||
            gattExitHelper.isPendingExitAfterDisconnect
        ) {
            return
        }
        if (serviceHasBeenSet && (
                service == null ||
                    service?.isGattConnected(connectionAddress) != true
            )
        ) {
            onDemoDisconnected(0)
        }
    }

    override fun onDestroy() {
        gattExitHelper.releaseGatt()
        if (!sessionArchived) {
            runBlocking {
                archiveSessionIfNeeded(END_REASON_DESTROY)
            }
        }
        PeripheralManager.clearThroughputServer(service)
        super.onDestroy()
    }

    private suspend fun archiveSessionIfNeeded(endReason: String) {
        if (sessionArchived) return
        val sessionId = currentSessionId ?: return
        val address = connectionAddress ?: return
        activityLogRepository.addDemoStoppedEntry(address, demoStoppedDescription())
        val session =
            activityLogRepository.buildArchiveSession(
                id = sessionId,
                demoType = ActivityLogDemoTypes.THROUGHPUT,
                demoName = getString(R.string.title_Throughput),
                deviceName = gatt?.device?.name ?: getString(R.string.unknown),
                deviceAddress = address,
                startedAt = sessionStartTime,
                endedAt = System.currentTimeMillis(),
                endReason = endReason,
                lifecycleStopInfo = getString(R.string.activity_log_session_ended, endReason),
            )
        activityLogCoordinator.finalizeDemoSession(session)
        sessionArchived = true
    }

    private fun demoStoppedDescription(): String {
        val deviceLabel = gatt?.device?.name ?: getString(R.string.title_Throughput)
        return getString(R.string.activity_log_demo_stopped_description, deviceLabel)
    }

    private fun onDemoDisconnected(status: Int) {
        if (sessionArchived || isFinishing || exitingToDemos) return

        if (gattExitHelper.onConnectionDisconnected()) return

        updateTest?.stopTransmitting()
        updateTest = null

        connectionAddress?.let { address ->
            activityLogRepository.addDemoStoppedEntry(address, demoStoppedDescription())
        }

        val endReason = pendingArchiveEndReason
        if (endReason != null) {
            pendingArchiveEndReason = null
            lifecycleScope.launch {
                archiveSessionIfNeeded(endReason)
                gattExitHelper.releaseGatt()
                finish()
            }
            return
        }

        handleUnexpectedDisconnect(status)
    }

    private fun handleUnexpectedDisconnect(status: Int) {
        if (sessionArchived || isFinishing || exitingToDemos) return
        if (isLogVisible) {
            (supportFragmentManager.findFragmentByTag(ActivityLogCoordinator.LOG_FRAGMENT_TAG) as? LogFragment)
                ?.refreshConnectionState()
        } else {
            showConnectionLostDialog(status)
        }
    }

    private fun showConnectionLostDialog(status: Int) {
        runOnUiThread {
            if (isFinishing) return@runOnUiThread

            val deviceLabel = gatt?.device?.name ?: getString(R.string.unknown)
            val dialogBinding = DialogInfoOkCancelBinding.inflate(layoutInflater)
            dialogBinding.tvDialogTitle.setText(R.string.status_connection_lost)
            dialogBinding.tvDialogContent.text =
                getString(R.string.status_connection_lost_long, deviceLabel)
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

    override fun onBluetoothServiceBound() {
        serviceHasBeenSet = true
        currentSessionId = UUID.randomUUID().toString()
        sessionStartTime = System.currentTimeMillis()
        sessionArchived = false
        pendingArchiveEndReason = null
        gattExitHelper.reset()
        activityLogCoordinator.attachBluetoothService(service)
        connectionAddress?.let { address ->
            activityLogRepository.clearLiveLogs(address)
            activityLogRepository.addDemoStartedEntry(address, sessionStartTime)
            activityLogRepository.addConnectedEntry(
                address,
                sessionStartTime + CONNECTED_LOG_OFFSET_MS,
                gatt?.device?.name ?: getString(R.string.unknown),
            )
        }

        PeripheralManager.stopAdvertising(service)
        showModalDialog(ConnectionStatus.READING_DEVICE_STATE)

        service?.also {
            it.registerGattCallback(false, processor)
            it.registerGattServerCallback(serverProcessor)
        }
        gatt?.discoverServices()
    }

    private fun observeThroughputLogging() {
        viewModel.dataTransferMetrics.observe(this) { metrics ->
            logDataTransfer(metrics)
        }
        viewModel.isDownloadActive.observe(this) { active ->
            val isActive = active == true
            if (isActive == wasDownloadActive) return@observe
            wasDownloadActive = isActive
        }
    }

    private fun logDataTransfer(metrics: DataTransferMetrics) {
        val address = connectionAddress ?: return
        val pduSize = metrics.pduSize.takeIf { it > 0 } ?: viewModel.pduSize.value ?: return
        activityLogRepository.addDataTransferEntry(
            deviceAddress = address,
            speedBitsPerSec = metrics.speedBitsPerSec,
            packetCount = metrics.packetCount,
            pduSize = pduSize,
            isUpload = metrics.isUpload,
            notifications = metrics.notifications,
        )
    }

    fun onTestModeChanged(notifications: Boolean) {
        if (viewModel.isUploadActive || viewModel.isDownloadActive.value == true) return
        if (lastLoggedTestModeNotifications == notifications) return
        lastLoggedTestModeNotifications = notifications
        connectionAddress?.let { address ->
            activityLogRepository.addTestModeChangedEntry(address, notifications)
        }
    }

    fun initializeTestModeLogging(notifications: Boolean) {
        lastLoggedTestModeNotifications = notifications
    }

    fun startUploadTest(withNotifications: Boolean): Boolean {
        val mtu = viewModel.mtuSize.value
        val pdu = viewModel.pduSize.value
        if (mtu == null || pdu == null) {
            CustomToastManager.show(
                this,
                getString(R.string.activity_log_throughput_connection_params_not_ready),
                3000,
            )
            return false
        }
        viewModel.setUploadUsesNotifications(withNotifications)
        connectionAddress?.let { address ->
            activityLogRepository.addThroughputTransmissionWriteRequestEntry(address, toggleOn = true)
        }
        updateTest = UpdateTest(service, viewModel, withNotifications)
        wasUploadActive = true
        return true
    }

    fun stopUploadTest() {
        if (wasUploadActive) {
            connectionAddress?.let { address ->
                activityLogRepository.addThroughputTransmissionWriteRequestEntry(address, toggleOn = false)
            }
            wasUploadActive = false
        }
        updateTest?.stopTransmitting()
        updateTest = null
    }

    private fun getRemoteThroughputCharacteristic(characteristic: GattCharacteristic): BluetoothGattCharacteristic? {
        val gattService = gatt?.getService(GattService.ThroughputTestService.number)
        return gattService?.getCharacteristic(characteristic.uuid)
    }

    private fun getRemoteThroughputInformationCharacteristic(characteristic: GattCharacteristic): BluetoothGattCharacteristic? {
        val gattService = gatt?.getService(GattService.ThroughputInformationService.number)
        return gattService?.getCharacteristic(characteristic.uuid)
    }

    private fun disableThroughputNotifications(gatt: BluetoothGatt) {
        val infoCharacteristics =
            listOf(
                GattCharacteristic.ThroughputPhyStatus,
                GattCharacteristic.ThroughputConnectionInterval,
                GattCharacteristic.ThroughputSlaveLatency,
                GattCharacteristic.ThroughputSupervisionTimeout,
                GattCharacteristic.ThroughputPduSize,
                GattCharacteristic.ThroughputMtuSize,
            )
        for (characteristic in infoCharacteristics) {
            BLEUtils.setNotificationForCharacteristic(
                gatt,
                GattService.ThroughputInformationService,
                characteristic,
                Notifications.DISABLED,
            )
        }
        val testCharacteristics =
            listOf(
                GattCharacteristic.ThroughputNotifications,
                GattCharacteristic.ThroughputIndications,
                GattCharacteristic.ThroughputTransmissionOn,
                GattCharacteristic.ThroughputResult,
            )
        for (characteristic in testCharacteristics) {
            BLEUtils.setNotificationForCharacteristic(
                gatt,
                GattService.ThroughputTestService,
                characteristic,
                Notifications.DISABLED,
            )
        }
    }

    private class GattCommand(
        val type: Type,
        val gatt: BluetoothGatt?,
        val characteristic: BluetoothGattCharacteristic?,
    ) {
        enum class Type {
            Read,
            Write,
            Notify,
            Indicate,
            PhyUpdate,
        }
    }

    private inner class GattProcessor : TimeoutGattCallback() {
        private val handler: Handler = Handler(Looper.getMainLooper())
        private val commands: Queue<GattCommand> = LinkedList()
        private val lock: Lock = ReentrantLock()
        private var processing = false

        private val phyUpdateTimeoutRunnable =
            Runnable {
                handleCommandProcessed()
            }

        fun cancelPendingCallbacks() {
            handler.removeCallbacks(phyUpdateTimeoutRunnable)
        }

        private fun queueRead(
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic?,
        ) {
            queue(GattCommand(GattCommand.Type.Read, gatt, characteristic))
        }

        fun queueWrite(
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic?,
        ) {
            queue(GattCommand(GattCommand.Type.Write, gatt, characteristic))
        }

        private fun queueIndicate(
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic?,
        ) {
            queue(GattCommand(GattCommand.Type.Indicate, gatt, characteristic))
        }

        private fun queueNotify(
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic?,
        ) {
            queue(GattCommand(GattCommand.Type.Notify, gatt, characteristic))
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

            command?.gatt?.let { gatt ->
                val characteristic = command.characteristic

                success =
                    when (command.type) {
                        GattCommand.Type.Read -> {
                            activityLogGattRequestLogger.logReadRequest(
                                connectionAddress,
                                gatt,
                                characteristic,
                            )
                            gatt.readCharacteristic(characteristic)
                        }

                        GattCommand.Type.Write -> {
                            activityLogGattRequestLogger.logWriteRequest(
                                connectionAddress,
                                gatt,
                                characteristic,
                            )
                            gatt.writeCharacteristic(characteristic)
                        }

                        GattCommand.Type.Indicate -> {
                            activityLogGattRequestLogger.logEnableNotificationsRequest(
                                connectionAddress,
                                gatt,
                                characteristic,
                            )
                            val gattCharacteristic = GattCharacteristic.fromUuid(characteristic!!.uuid)
                            val gattService = GattService.fromUuid(characteristic.service.uuid)
                            BLEUtils.setNotificationForCharacteristic(
                                gatt,
                                gattService,
                                gattCharacteristic,
                                Notifications.INDICATE,
                            )
                        }

                        GattCommand.Type.Notify -> {
                            activityLogGattRequestLogger.logEnableNotificationsRequest(
                                connectionAddress,
                                gatt,
                                characteristic,
                            )
                            val gattCharacteristic = GattCharacteristic.fromUuid(characteristic!!.uuid)
                            val gattService = GattService.fromUuid(characteristic.service.uuid)
                            BLEUtils.setNotificationForCharacteristic(
                                gatt,
                                gattService,
                                gattCharacteristic,
                                Notifications.NOTIFY,
                            )
                        }

                        GattCommand.Type.PhyUpdate -> {
                            connectionAddress?.let { address ->
                                activityLogRepository.addPhyUpdateRequestEntry(address)
                            }
                            gatt.setPreferredPhy(
                                BluetoothDevice.PHY_LE_2M_MASK,
                                BluetoothDevice.PHY_LE_2M_MASK,
                                BluetoothDevice.PHY_OPTION_NO_PREFERRED,
                            )
                            handler.postDelayed(phyUpdateTimeoutRunnable, 2000)
                            true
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
            if (newState == BluetoothGatt.STATE_DISCONNECTED) {
                onDemoDisconnected(status)
            }
        }

        override fun onServicesDiscovered(
            gatt: BluetoothGatt?,
            status: Int,
        ) {
            gatt?.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
            addToQueue(GattCommand(GattCommand.Type.PhyUpdate, gatt, null))

            addToQueue(
                GattCommand(
                    GattCommand.Type.Notify,
                    gatt,
                    getRemoteThroughputInformationCharacteristic(GattCharacteristic.ThroughputPhyStatus),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Notify,
                    gatt,
                    getRemoteThroughputInformationCharacteristic(GattCharacteristic.ThroughputConnectionInterval),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Notify,
                    gatt,
                    getRemoteThroughputInformationCharacteristic(GattCharacteristic.ThroughputSlaveLatency),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Notify,
                    gatt,
                    getRemoteThroughputInformationCharacteristic(GattCharacteristic.ThroughputSupervisionTimeout),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Notify,
                    gatt,
                    getRemoteThroughputInformationCharacteristic(GattCharacteristic.ThroughputPduSize),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Notify,
                    gatt,
                    getRemoteThroughputInformationCharacteristic(GattCharacteristic.ThroughputMtuSize),
                ),
            )

            addToQueue(
                GattCommand(
                    GattCommand.Type.Read,
                    gatt,
                    getRemoteThroughputInformationCharacteristic(GattCharacteristic.ThroughputPhyStatus),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Read,
                    gatt,
                    getRemoteThroughputInformationCharacteristic(GattCharacteristic.ThroughputConnectionInterval),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Read,
                    gatt,
                    getRemoteThroughputInformationCharacteristic(GattCharacteristic.ThroughputSlaveLatency),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Read,
                    gatt,
                    getRemoteThroughputInformationCharacteristic(GattCharacteristic.ThroughputSupervisionTimeout),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Read,
                    gatt,
                    getRemoteThroughputInformationCharacteristic(GattCharacteristic.ThroughputPduSize),
                ),
            )
            addToQueue(
                GattCommand(
                    GattCommand.Type.Read,
                    gatt,
                    getRemoteThroughputInformationCharacteristic(GattCharacteristic.ThroughputMtuSize),
                ),
            )

            addToQueue(
                GattCommand(GattCommand.Type.Notify, gatt, getRemoteThroughputCharacteristic(GattCharacteristic.ThroughputNotifications)),
            )
            addToQueue(
                GattCommand(GattCommand.Type.Indicate, gatt, getRemoteThroughputCharacteristic(GattCharacteristic.ThroughputIndications)),
            )
            addToQueue(
                GattCommand(GattCommand.Type.Notify, gatt, getRemoteThroughputCharacteristic(GattCharacteristic.ThroughputTransmissionOn)),
            )
            queueIndicate(gatt, getRemoteThroughputCharacteristic(GattCharacteristic.ThroughputResult))
        }

        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            handleCommandProcessed()

            val gattCharacteristic = GattCharacteristic.fromUuid(characteristic.uuid)
            gattCharacteristic?.let {
                viewModel.updateDownload(characteristic, it)
            }
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic?,
            status: Int,
        ) {
            handleCommandProcessed()
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt?,
            descriptor: BluetoothGattDescriptor?,
            status: Int,
        ) {
            handleCommandProcessed()
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ) {
            val gattCharacteristic = GattCharacteristic.fromUuid(characteristic.uuid)
            gattCharacteristic?.let {
                viewModel.updateDownload(characteristic, it)
            }
        }

        override fun onPhyUpdate(
            gatt: BluetoothGatt?,
            txPhy: Int,
            rxPhy: Int,
            status: Int,
        ) {
            super.onPhyUpdate(gatt, txPhy, rxPhy, status)
            handler.removeCallbacks(phyUpdateTimeoutRunnable)
            handleCommandProcessed()
        }
    }

    private inner class GattServerProcessor : BluetoothGattServerCallback() {
        override fun onNotificationSent(
            device: BluetoothDevice,
            status: Int,
        ) {
            if (viewModel.isUploadActive) {
                updateTest?.updateUpload()
            }
        }
    }

    companion object {
        private const val END_REASON_DESTROY = "activity_destroyed"
        private const val END_REASON_DISCONNECT = "disconnect_status_%d"
        private const val CONNECTED_LOG_OFFSET_MS = 10L
        private const val DISCOVER_SERVICES_LOG_OFFSET_MS = 20L
    }
}
