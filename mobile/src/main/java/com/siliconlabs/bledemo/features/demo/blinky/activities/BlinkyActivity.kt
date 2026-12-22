package com.siliconlabs.bledemo.features.demo.blinky.activities

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.Toolbar
import androidx.lifecycle.Observer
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
import com.siliconlabs.bledemo.features.demo.blinky.models.LightState
import com.siliconlabs.bledemo.features.demo.blinky.viewmodels.BlinkyViewModel
import com.siliconlabs.bledemo.features.demo.thunderboard_demos.base.fragments.StatusFragment
import com.siliconlabs.bledemo.features.demo.thunderboard_demos.base.models.ThunderBoardDevice
import com.siliconlabs.bledemo.home_screen.activities.MainActivity
import com.siliconlabs.bledemo.home_screen.dialogs.SelectDeviceDialog
import com.siliconlabs.bledemo.utils.AppUtil
import com.siliconlabs.bledemo.utils.BLEUtils
import com.siliconlabs.bledemo.utils.Notifications
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.*
import java.util.concurrent.locks.Lock
import java.util.concurrent.locks.ReentrantLock
import javax.inject.Inject

@AndroidEntryPoint
class BlinkyActivity :
    BaseDemoActivity(),
    ActivityLogHost {
    private lateinit var viewModel: BlinkyViewModel
    private val processor = GattProcessor()
    private var isDeviceThunderboard = false
    lateinit var mToolbar: Toolbar
    private var statusFragment: StatusFragment? = null

    @Inject lateinit var activityLogRepository: ActivityLogRepository

    @Inject lateinit var activityLogCoordinator: ActivityLogCoordinator

    @Inject lateinit var activityLogGattRequestLogger: ActivityLogGattRequestLogger

    private var currentSessionId: String? = null
    private var sessionStartTime: Long = 0L
    private var sessionArchived = false
    private var isLogVisible = false
    private var pendingArchiveEndReason: String? = null
    private var exitingToDemos = false

    private val gattExitHelper by lazy {
        demoGattExitHelper(
            scope = lifecycleScope,
            isExitingOrFinishing = { exitingToDemos || isFinishing },
            onExitToDemos = { onDisconnectedExitToDemos() },
            onPrepareForDisconnect = { disconnectGatt ->
                if (isDeviceThunderboard) {
                    BLEUtils.setNotificationForCharacteristic(
                        disconnectGatt,
                        getDigitalCharacteristicWithNotify(),
                        Notifications.DISABLED,
                    )
                } else {
                    BLEUtils.setNotificationForCharacteristic(
                        disconnectGatt,
                        GattService.BlinkyExample,
                        GattCharacteristic.ReportButton,
                        Notifications.DISABLED,
                    )
                }
            },
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_blinky)
        viewModel = ViewModelProvider(this).get(BlinkyViewModel::class.java)
        mToolbar = findViewById(R.id.toolbar)
        val boardType = intent.extras?.getString(SelectDeviceDialog.MODEL_TYPE_EXTRA, "Unknown") ?: "Unknown"
        if (boardType == "BRD4184A" || boardType == "BRD4184B") isDeviceThunderboard = true
        prepareToolBar()
        observeChanges()
        setupBackNavigation()
        findViewById<View>(R.id.showLogs).setOnClickListener { showActivityLog() }
        refreshLogsButtonVisibility()
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    processHomeAsUpAction()
                }
            },
        )
    }

    private fun processHomeAsUpAction() {
        if (isLogVisible) {
            activityLogCoordinator.hideLogFragment(
                this@BlinkyActivity,
                findViewById(R.id.log_fragment_container),
                this@BlinkyActivity,
            )
            return
        }
        exitDemo()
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
            actionBar.title = this.getString(R.string.title_Blinky)
        }
        mToolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }
    }

    override fun onSupportNavigateUp(): Boolean {
        onBackPressedDispatcher.onBackPressed()
        return true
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
        findViewById<View>(R.id.log_fragment_container).visibility = View.VISIBLE
        supportActionBar?.title = getString(R.string.activity_log)
        refreshLogsButtonVisibility()
    }

    override fun onLogFragmentHidden() {
        isLogVisible = false
        findViewById<View>(R.id.log_fragment_container).visibility = View.GONE
        findViewById<View>(R.id.demo_content_container).visibility = View.VISIBLE
        supportActionBar?.title = getString(R.string.title_Blinky)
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

    override fun onDestroy() {
        gattExitHelper.releaseGatt()
        if (!sessionArchived) {
            runBlocking {
                archiveSessionIfNeeded(END_REASON_DESTROY)
            }
        }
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
                demoType = ActivityLogDemoTypes.BLINKY,
                demoName = getString(R.string.title_Blinky),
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
        val deviceLabel = gatt?.device?.name ?: getString(R.string.title_Blinky)
        return getString(R.string.activity_log_demo_stopped_description, deviceLabel)
    }

    private fun onDemoDisconnected(status: Int) {
        if (sessionArchived || isFinishing || exitingToDemos) return

        if (gattExitHelper.onConnectionDisconnected()) return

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
        if (isDeviceThunderboard) {
            statusFragment =
                (
                    supportFragmentManager.findFragmentById(
                        R.id
                            .status_fragment,
                    ) as StatusFragment
                ).apply {
                    val preferredName = intent.getStringExtra(SelectDeviceDialog.DEVICE_NAME_EXTRA)
                    viewModel.thunderboardDevice.value =
                        ThunderBoardDevice(gatt?.device!!, preferredName)
                    viewModel.state.postValue(BluetoothProfile.STATE_CONNECTED)
                }
            findViewById<LinearLayout>(R.id.thunderboard_fragment_container).visibility = View.VISIBLE
        }
        service?.registerGattCallback(true, processor)
        gatt?.discoverServices()
    }

    private fun observeChanges() {
        viewModel.lightState.observe(
            this,
            Observer { state ->
                when (state) {
                    LightState.TOGGLING_ON -> {
                        gatt?.let { processor.switchLightOn(it) }
                    }

                    LightState.TOGGLING_OFF -> {
                        gatt?.let { processor.switchLightOff(it) }
                    }

                    else -> {
                    }
                }
            },
        )
    }

    private fun getBlinkyCharacteristic(characteristic: GattCharacteristic): BluetoothGattCharacteristic? {
        val gattService = gatt?.getService(GattService.BlinkyExample.number)
        return gattService?.getCharacteristic(characteristic.uuid)
    }

    private fun getFirmwareRevisionCharacteristic(): BluetoothGattCharacteristic? {
        val gattService = gatt?.getService(GattService.DeviceInformation.number)
        return gattService?.getCharacteristic(GattCharacteristic.FirmwareRevision.uuid)
    }

    private fun getPowerSourceCharacteristic(): BluetoothGattCharacteristic? {
        val gattService = gatt?.getService(GattService.PowerSource.number)
        return gattService?.getCharacteristic(GattCharacteristic.PowerSource.uuid)
    }

    private fun getBatteryLevelCharacteristic(): BluetoothGattCharacteristic? {
        val gattService = gatt?.getService(GattService.BatteryService.number)
        return gattService?.getCharacteristic(GattCharacteristic.BatteryLevel.uuid)
    }

    private fun getDigitalCharacteristicWithNotify(): BluetoothGattCharacteristic? {
        val gattService = gatt?.getService(GattService.AutomationIo.number)
        gattService?.characteristics?.forEach {
            // There are 2 "Digital" characteristics on 4184A/B device
            if (it.uuid == GattCharacteristic.Digital.uuid &&
                it.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY == 0x10
            ) {
                return it
            }
        }
        return null
    }

    private fun getDigitalCharacteristicWithWrite(): BluetoothGattCharacteristic? {
        val gattService = gatt?.getService(GattService.AutomationIo.number)
        gattService?.characteristics?.forEach {
            if (it.uuid == GattCharacteristic.Digital.uuid &&
                it.properties and BluetoothGattCharacteristic.PROPERTY_WRITE == 0x08
            ) {
                return it
            }
        }
        return null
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
        }
    }

    private inner class GattProcessor : TimeoutGattCallback() {
        private val commands: Queue<GattCommand> = LinkedList()
        private val lock: Lock = ReentrantLock()
        private var processing = false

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

        private fun queueNotify(
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic?,
        ) {
            queue(GattCommand(GattCommand.Type.Notify, gatt, characteristic))
        }

        fun switchLightOn(gatt: BluetoothGatt) {
            val characteristicToWrite =
                if (isDeviceThunderboard) {
                    getDigitalCharacteristicWithWrite()
                } else {
                    getBlinkyCharacteristic(GattCharacteristic.LedControl)
                }
            characteristicToWrite?.apply {
                value = byteArrayOf(1)
                queueWrite(gatt, this)
            }
        }

        fun switchLightOff(gatt: BluetoothGatt) {
            val characteristicToWrite =
                if (isDeviceThunderboard) {
                    getDigitalCharacteristicWithWrite()
                } else {
                    getBlinkyCharacteristic(GattCharacteristic.LedControl)
                }
            characteristicToWrite?.apply {
                value = byteArrayOf(0)
                queueWrite(gatt, this)
            }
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

        @SuppressLint("MissingPermission")
        private fun processNextCommand() {
            var success = false
            val command = commands.poll()

            if (command?.gatt != null && command.characteristic != null) {
                val gatt = command.gatt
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

                        GattCommand.Type.Notify -> {
                            activityLogGattRequestLogger.logEnableNotificationsRequest(
                                connectionAddress,
                                gatt,
                                characteristic,
                            )
                            val gattCharacteristic = GattCharacteristic.fromUuid(characteristic.uuid)
                            val gattService = GattService.fromUuid(characteristic.service.uuid)
                            BLEUtils.setNotificationForCharacteristic(gatt, gattService, gattCharacteristic, Notifications.NOTIFY)
                        }
                    }
            }
            processing = success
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
            super.onServicesDiscovered(gatt, status)

            if (isDeviceThunderboard) {
                queueRead(gatt, getDigitalCharacteristicWithWrite())
                queueNotify(gatt, getDigitalCharacteristicWithNotify())

                queueRead(gatt, getFirmwareRevisionCharacteristic())
                queueRead(gatt, getPowerSourceCharacteristic())
                queueRead(gatt, getBatteryLevelCharacteristic())
            } else {
                queueRead(gatt, getBlinkyCharacteristic(GattCharacteristic.LedControl))
                queueNotify(gatt, getBlinkyCharacteristic(GattCharacteristic.ReportButton))
            }
        }

        override fun onCharacteristicRead(
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            super.onCharacteristicRead(gatt, characteristic, status)
            handleCommandProcessed()

            when (GattCharacteristic.fromUuid(characteristic.uuid)) {
                GattCharacteristic.LedControl,
                GattCharacteristic.Digital,
                -> {
                    viewModel.handleLightStateChanges(characteristic)
                }

                GattCharacteristic.FirmwareRevision,
                GattCharacteristic.PowerSource,
                GattCharacteristic.BatteryLevel,
                -> {
                    statusFragment?.handleBaseCharacteristic(characteristic)
                }

                else -> { }
            }
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            super.onCharacteristicWrite(gatt, characteristic, status)
            handleCommandProcessed()

            val gattCharacteristic = GattCharacteristic.fromUuid(characteristic.uuid)
            when (gattCharacteristic) {
                GattCharacteristic.LedControl,
                GattCharacteristic.Digital,
                -> {
                    viewModel.handleLightStateChanges(characteristic)
                }

                else -> { }
            }
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic,
        ) {
            super.onCharacteristicChanged(gatt, characteristic)

            val gattCharacteristic = GattCharacteristic.fromUuid(characteristic.uuid)
            when (gattCharacteristic) {
                GattCharacteristic.ReportButton,
                GattCharacteristic.Digital,
                -> {
                    viewModel.handleButtonStateChanges(characteristic)
                }

                else -> { }
            }
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt?,
            descriptor: BluetoothGattDescriptor?,
            status: Int,
        ) {
            super.onDescriptorWrite(gatt, descriptor, status)
            handleCommandProcessed()
        }
    }

    companion object {
        private const val END_REASON_USER_EXIT = "user_exit"
        private const val END_REASON_DESTROY = "activity_destroyed"
        private const val END_REASON_DISCONNECT = "disconnect_status_%d"
        private const val CONNECTED_LOG_OFFSET_MS = 10L
        private const val DISCOVER_SERVICES_LOG_OFFSET_MS = 20L
    }
}
