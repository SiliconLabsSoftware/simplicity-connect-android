package com.siliconlabs.bledemo.features.demo.thunderboard_demos.demos.blinky_thunderboard.activities

import android.annotation.SuppressLint
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.core.view.WindowCompat
import androidx.lifecycle.Observer
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.bluetooth.ble.GattCharacteristic
import com.siliconlabs.bledemo.bluetooth.ble.GattService
import com.siliconlabs.bledemo.bluetooth.ble.TimeoutGattCallback
import com.siliconlabs.bledemo.databinding.ActivityBlinkyThunderboardBinding
import com.siliconlabs.bledemo.databinding.DialogInfoOkCancelBinding
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogDemoTypes
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogGattRequestLogger
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogRepository
import com.siliconlabs.bledemo.features.activity_log.host.ActivityLogCoordinator
import com.siliconlabs.bledemo.features.activity_log.host.ActivityLogHost
import com.siliconlabs.bledemo.features.activity_log.ui.LogFragment
import com.siliconlabs.bledemo.features.demo.thunderboard_demos.base.activities.ThunderboardActivity
import com.siliconlabs.bledemo.features.demo.thunderboard_demos.base.models.ThunderBoardDevice
import com.siliconlabs.bledemo.features.demo.thunderboard_demos.demos.blinky_thunderboard.control.ColorLEDControl
import com.siliconlabs.bledemo.features.demo.thunderboard_demos.demos.blinky_thunderboard.control.ColorLEDControl.ColorLEDControlListener
import com.siliconlabs.bledemo.features.demo.thunderboard_demos.demos.blinky_thunderboard.model.LedRGBState
import com.siliconlabs.bledemo.features.demo.thunderboard_demos.demos.blinky_thunderboard.viewmodels.BlinkyThunderboardViewModel
import com.siliconlabs.bledemo.home_screen.activities.MainActivity
import com.siliconlabs.bledemo.home_screen.dialogs.SelectDeviceDialog
import com.siliconlabs.bledemo.utils.AppUtil
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.Locale
import java.util.UUID
import javax.inject.Inject

@AndroidEntryPoint
class BlinkyThunderboardActivity :
    ThunderboardActivity(),
    ColorLEDControlListener,
    ActivityLogHost {
    @Inject lateinit var activityLogRepository: ActivityLogRepository

    @Inject lateinit var activityLogCoordinator: ActivityLogCoordinator

    @Inject lateinit var activityLogGattRequestLogger: ActivityLogGattRequestLogger

    private lateinit var ledsControl: View
    private lateinit var colorLEDControl: ColorLEDControl

    private lateinit var viewModel: BlinkyThunderboardViewModel
    private lateinit var binding: ActivityBlinkyThunderboardBinding

    private var currentSessionId: String? = null
    private var sessionStartTime: Long = 0L
    private var sessionArchived = false
    private var isLogVisible = false
    private var pendingArchiveEndReason: String? = null
    private var exitingToDemos = false
    private var serviceHasBeenSet = false
    private var lastButton0: Boolean? = null
    private var lastButton1: Boolean? = null

    private val gattExitHelper by lazy {
        demoGattExitHelper(
            scope = lifecycleScope,
            isExitingOrFinishing = { exitingToDemos || isFinishing },
            onExitToDemos = { onDisconnectedExitToDemos() },
            onPrepareForDisconnect = { disconnectGatt ->
                val digitalNotify = getDigitalNotifyCharacteristic()
                val batteryLevel =
                    disconnectGatt
                        .getService(GattService.BatteryService.number)
                        ?.getCharacteristic(GattCharacteristic.BatteryLevel.uuid)
                digitalNotify?.let { gattQueue.queueCancelNotifications(it) }
                batteryLevel?.let { gattQueue.queueCancelNotifications(it) }
            },
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = ActivityBlinkyThunderboardBinding.inflate(LayoutInflater.from(this), null, false)

        binding.led0.apply {
            thumbTintList = null
            trackTintList = null
        }
        binding.led1.apply {
            thumbTintList = null
            trackTintList = null
        }

        colorLEDControl = binding.colorLedControl
        ledsControl = binding.ledsControl
        val powerSourceIntent = intent.getIntExtra(SelectDeviceDialog.POWER_SOURCE_EXTRA, 0)
        val modelNumberIntent = intent.getStringExtra(SelectDeviceDialog.MODEL_TYPE_EXTRA)
        setControlsVisibility(ThunderBoardDevice.PowerSource.fromInt(powerSourceIntent), modelNumberIntent)

        mainSection?.addView(binding.root)

        viewModel = ViewModelProvider(this).get(BlinkyThunderboardViewModel::class.java)

        setupDataListeners(modelNumberIntent)
        setupUiListeners()
        prepareToolBar()
        setupBackNavigation()
        binding.showLogs.setOnClickListener { showActivityLog() }
        refreshLogsButtonVisibility()
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (isLogVisible) {
                        activityLogCoordinator.hideLogFragment(
                            this@BlinkyThunderboardActivity,
                            binding.logFragmentContainer,
                            this@BlinkyThunderboardActivity,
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

    private fun prepareToolBar() {
        AppUtil.setEdgeToEdge(window, this)
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false
        setSupportActionBar(binding.toolbar)
        val actionBar = supportActionBar
        if (actionBar != null) {
            actionBar.setHomeAsUpIndicator(R.drawable.matter_back)
            actionBar.setDisplayHomeAsUpEnabled(true)
            actionBar.title = getString(R.string.thunderboard_io_demo_title)
        }
        binding.toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }
    }

    private fun refreshLogsButtonVisibility() {
        binding.showLogs.visibility = if (isLogVisible) View.GONE else View.VISIBLE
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
            containerView = binding.logFragmentContainer,
            deviceAddress = connectionAddress,
            host = this,
        )
    }

    override fun onLogFragmentShown() {
        isLogVisible = true
        binding.demoContentContainer.visibility = View.GONE
        binding.logFragmentContainer.visibility = View.VISIBLE
        supportActionBar?.title = getString(R.string.thunderboard_io_demo_title)
        refreshLogsButtonVisibility()
    }

    override fun onLogFragmentHidden() {
        isLogVisible = false
        binding.logFragmentContainer.visibility = View.GONE
        binding.demoContentContainer.visibility = View.VISIBLE
        supportActionBar?.title = getString(R.string.thunderboard_io_demo_title)
        refreshLogsButtonVisibility()
        (supportFragmentManager.findFragmentByTag(ActivityLogCoordinator.LOG_FRAGMENT_TAG) as? LogFragment)
            ?.refreshConnectionState()
    }

    override fun getLiveLogDeviceAddress(): String? = connectionAddress

    override fun isLogHostDeviceConnected(): Boolean = service?.isGattConnected(connectionAddress) == true

    override fun onDisconnectedExitToDemos() {
        exitToDemosAfterDisconnect()
    }

    override fun onLiveActivityLogCleared() {
        if (!isLogVisible) return
        val address = connectionAddress ?: return
        if (isLogHostDeviceConnected()) {
            val now = System.currentTimeMillis()
            activityLogRepository.addDemoStartedEntry(address, now)
            activityLogRepository.addConnectedEntry(
                address,
                now + CONNECTED_LOG_OFFSET_MS,
                gatt?.device?.name ?: getString(R.string.unknown),
            )
            activityLogRepository.addDiscoverServicesEntry(
                address,
                now + DISCOVER_SERVICES_LOG_OFFSET_MS,
            )
        } else {
            activityLogRepository.addThunderboardDisconnectedEntry(address)
        }
        (supportFragmentManager.findFragmentByTag(ActivityLogCoordinator.LOG_FRAGMENT_TAG) as? LogFragment)
            ?.refreshConnectionState()
    }

    @SuppressLint("DefaultLocale")
    private fun exitToDemosAfterDisconnect() {
        if (exitingToDemos || isFinishing) return
        exitingToDemos = true
        lifecycleScope.launch {
            archiveSessionIfNeeded(String.format(Locale.US, END_REASON_DISCONNECT, 0))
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
                demoType = ActivityLogDemoTypes.BLINKY_THUNDERBOARD,
                demoName = getString(R.string.thunderboard_io_demo_title),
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
        val deviceLabel = gatt?.device?.name ?: getString(R.string.thunderboard_io_demo_title)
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

    @SuppressLint("DefaultLocale")
    private fun showConnectionLostDialog(status: Int) {
        runOnUiThread {
            if (isFinishing) return@runOnUiThread

            val deviceLabel = intent.getStringExtra(SelectDeviceDialog.DEVICE_NAME_EXTRA) ?: getString(R.string.unknown)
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

    override fun onBluetoothServiceBound() {
        serviceHasBeenSet = true
        currentSessionId = UUID.randomUUID().toString()
        sessionStartTime = System.currentTimeMillis()
        sessionArchived = false
        pendingArchiveEndReason = null
        lastButton0 = null
        lastButton1 = null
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
        super.onBluetoothServiceBound()
        intent.getStringExtra(SelectDeviceDialog.DEVICE_NAME_EXTRA)?.let { scanName ->
            statusFragment.viewModel.thunderboardDevice.value?.apply {
                name = scanName
                statusFragment.viewModel.thunderboardDevice.postValue(this)
            }
        }
    }

    private fun setupUiListeners() {
        binding.led0.setOnCheckedChangeListener { _, isChecked ->
            var action = 0
            if (isChecked) action = BlinkyThunderboardViewModel.LED_0_ON
            if (binding.led1.isChecked) action = action or BlinkyThunderboardViewModel.LED_1_ON

            getDigitalWriteCharacteristic()?.apply {
                value = byteArrayOf(action.toByte())
                logWrite(this)
                gattQueue.queueWrite(this)
            }
        }
        binding.led1.setOnCheckedChangeListener { _, isChecked ->
            var action = 0
            if (isChecked) action = BlinkyThunderboardViewModel.LED_1_ON
            if (binding.led0.isChecked) action = action or BlinkyThunderboardViewModel.LED_0_ON

            getDigitalWriteCharacteristic()?.apply {
                value = byteArrayOf(action.toByte())
                logWrite(this)
                gattQueue.queueWrite(this)
            }
        }
        colorLEDControl.setColorLEDControlListener(this)
    }

    private fun setupDataListeners(modelNumber: String?) {
        viewModel.button0.observe(this, Observer { binding.switch0.setChecked(it) })
        viewModel.button1.observe(this, Observer { binding.switch1.setChecked(it) })
        viewModel.led0.observe(
            this,
            Observer {
                if (it != binding.led0.isChecked) binding.led0.isChecked = it
            },
        )
        viewModel.led1.observe(
            this,
            Observer {
                if (it != binding.led1.isChecked) binding.led1.isChecked = it
            },
        )

        if (modelNumber in ThunderBoardDevice.BLINKY_THUNDERBOARD_MODELS) {
            viewModel.colorLed.observe(
                this,
                Observer {
                    colorLEDControl.setColorLEDsUI(it)
                },
            )
        }
        viewModel.rgbLedMask.observe(
            this,
            Observer {
                getRgbLedCharacteristic()?.let { characteristic ->
                    logRead(characteristic)
                    gattQueue.queueRead(characteristic)
                }
                getDigitalNotifyCharacteristic()?.let { characteristic ->
                    logEnableNotifications(characteristic)
                    gattQueue.queueNotify(characteristic)
                }
                dismissModalDialog()
            },
        )
    }

    private fun sendColorLedCommand(rgbState: LedRGBState) {
        val data =
            byteArrayOf(
                (if (rgbState.on) viewModel.rgbLedMask.value!! else 0x00).toByte(),
                (rgbState.red and 0xff).toByte(),
                (rgbState.green and 0xff).toByte(),
                (rgbState.blue and 0xff).toByte(),
            )
        getRgbLedCharacteristic()?.apply {
            value = data
            logWrite(this)
            gattQueue.queueWrite(this)
        }
    }

    private fun setControlsVisibility(
        powerSource: ThunderBoardDevice.PowerSource,
        modelNumber: String?,
    ) {
        if (modelNumber == ThunderBoardDevice.THUNDERBOARD_MODEL_DEV_KIT_V1 ||
            modelNumber == ThunderBoardDevice.THUNDERBOARD_MODEL_DEV_KIT_V2
        ) {
            ledsControl.visibility = View.GONE
        }

        if (modelNumber == ThunderBoardDevice.THUNDERBOARD_MODEL_SENSE &&
            powerSource == ThunderBoardDevice.PowerSource.COIN_CELL
        ) {
            colorLEDControl.visibility = View.GONE
        }
    }

    @SuppressLint("MissingPermission")
    private fun initControls() {
        if (statusFragment.viewModel.thunderboardDevice.value
                ?.boardType != ThunderBoardDevice.Type.THUNDERBOARD_SENSE &&
            statusFragment.viewModel.thunderboardDevice.value
                ?.boardType != ThunderBoardDevice.Type.THUNDERBOARD_DEV_KIT
        ) {
            runOnUiThread { colorLEDControl.visibility = View.GONE }
        }

        getRgbLedMaskDescriptor()?.let {
            gatt?.readDescriptor(it)
        } ?: viewModel.rgbLedMask.postValue(0x0f)
    }

    override fun updateColorLEDs(ledRGBState: LedRGBState) {
        connectionAddress?.let { address ->
            activityLogRepository.addRgbColorSetEntry(address, ledRGBState)
        }
        sendColorLedCommand(ledRGBState)
    }

    override fun onLedUpdateStop() {
        gattQueue.clearAllButLast()
    }

    override fun queueReadingDeviceCharacteristics() {
        gattQueue.let {
            if (statusFragment.viewModel.thunderboardDevice.value
                    ?.name == null
            ) {
                getDeviceCharacteristicForLog(GattService.GenericAccess, GattCharacteristic.DeviceName)
                    ?.let { characteristic ->
                        logRead(characteristic)
                        it.queueRead(characteristic)
                    }
            }
            getDeviceCharacteristicForLog(GattService.DeviceInformation, GattCharacteristic.ModelNumberString)
                ?.let { characteristic ->
                    logRead(characteristic)
                    it.queueRead(characteristic)
                }
            getDeviceCharacteristicForLog(GattService.BatteryService, GattCharacteristic.BatteryLevel)
                ?.let { characteristic ->
                    logRead(characteristic)
                    it.queueRead(characteristic)
                }
            getDeviceCharacteristicForLog(GattService.PowerSource, GattCharacteristic.PowerSource)
                ?.let { characteristic ->
                    logRead(characteristic)
                    it.queueRead(characteristic)
                }
            getDeviceCharacteristicForLog(GattService.DeviceInformation, GattCharacteristic.FirmwareRevision)
                ?.let { characteristic ->
                    logRead(characteristic)
                    it.queueRead(characteristic)
                }
            getDeviceCharacteristicForLog(GattService.BatteryService, GattCharacteristic.BatteryLevel)
                ?.let { characteristic ->
                    logEnableNotifications(characteristic)
                    it.queueNotify(characteristic)
                }
        }
    }

    private fun getDeviceCharacteristicForLog(
        gattService: GattService,
        characteristic: GattCharacteristic,
    ): BluetoothGattCharacteristic? = gatt?.getService(gattService.number)?.getCharacteristic(characteristic.uuid)

    private fun logRead(characteristic: BluetoothGattCharacteristic) {
        activityLogGattRequestLogger.logReadRequest(connectionAddress, gatt, characteristic)
    }

    private fun logWrite(characteristic: BluetoothGattCharacteristic) {
        activityLogGattRequestLogger.logWriteRequest(connectionAddress, gatt, characteristic)
    }

    private fun logEnableNotifications(characteristic: BluetoothGattCharacteristic) {
        activityLogGattRequestLogger.logEnableNotificationsRequest(connectionAddress, gatt, characteristic)
    }

    private fun logBtnStateIfChanged(
        button0: Boolean,
        button1: Boolean,
    ) {
        val address = connectionAddress ?: return
        if (lastButton0 != null && lastButton0 != button0) {
            activityLogRepository.addBtnStateEntry(address, 0, button0)
        }
        if (lastButton1 != null && lastButton1 != button1) {
            activityLogRepository.addBtnStateEntry(address, 1, button1)
        }
        lastButton0 = button0
        lastButton1 = button1
    }

    private fun getDigitalWriteCharacteristic(): BluetoothGattCharacteristic? =
        gatt
            ?.getService(
                GattService.AutomationIo.number,
            )?.characteristics
            ?.filter { it.uuid == GattCharacteristic.Digital.uuid }
            ?.first { it.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0 }

    private fun getDigitalNotifyCharacteristic(): BluetoothGattCharacteristic? =
        gatt
            ?.getService(
                GattService.AutomationIo.number,
            )?.characteristics
            ?.filter { it.uuid == GattCharacteristic.Digital.uuid }
            ?.first { it.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0 }

    private fun getRgbLedCharacteristic(): BluetoothGattCharacteristic? =
        gatt
            ?.getService(GattService.UserInterface.number)
            ?.getCharacteristic(GattCharacteristic.RgbLeds.uuid)

    private fun getRgbLedMaskDescriptor(): BluetoothGattDescriptor? =
        gatt
            ?.getService(GattService.UserInterface.number)
            ?.getCharacteristic(GattCharacteristic.RgbLeds.uuid)
            ?.getDescriptor(LED_MASK_DESCRIPTOR)

    override val gattCallback: TimeoutGattCallback =
        object : TimeoutGattCallback() {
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
                gatt: BluetoothGatt,
                status: Int,
            ) {
                super.onServicesDiscovered(gatt, status)
                if (status != BluetoothGatt.GATT_SUCCESS) return

                queueReadingDeviceCharacteristics()
            }

            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                super.onCharacteristicRead(gatt, characteristic, status)
                gattQueue.handleCommandProcessed()
                if (status != BluetoothGatt.GATT_SUCCESS) return

                val gattCharacteristic = GattCharacteristic.fromUuid(characteristic.uuid)

                when (gattCharacteristic) {
                    GattCharacteristic.DeviceName,
                    GattCharacteristic.ModelNumberString,
                    GattCharacteristic.BatteryLevel,
                    GattCharacteristic.PowerSource,
                    GattCharacteristic.FirmwareRevision,
                    -> {
                        statusFragment.handleBaseCharacteristic(characteristic)
                    }

                    GattCharacteristic.RgbLeds -> {
                        val on = characteristic.getIntValue(gattCharacteristic.format, 0)
                        val red = characteristic.getIntValue(gattCharacteristic.format, 1)
                        val green = characteristic.getIntValue(gattCharacteristic.format, 2)
                        val blue = characteristic.getIntValue(gattCharacteristic.format, 3)
                        val ledState =
                            LedRGBState(
                                on != null && on != 0,
                                red ?: 0,
                                green ?: 0,
                                blue ?: 0,
                            )
                        viewModel.colorLed.postValue(ledState)
                    }

                    else -> {}
                }
            }

            override fun onCharacteristicWrite(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                super.onCharacteristicWrite(gatt, characteristic, status)
                gattQueue.handleCommandProcessed()
                if (status != BluetoothGatt.GATT_SUCCESS) return

                val gattCharacteristic = GattCharacteristic.fromUuid(characteristic.uuid)

                when (gattCharacteristic) {
                    GattCharacteristic.Digital -> {
                        val led0State =
                            (characteristic.value[0].toInt() and BlinkyThunderboardViewModel.LED_0_ON) != 0
                        val led1State =
                            (characteristic.value[0].toInt() and BlinkyThunderboardViewModel.LED_1_ON) != 0
                        viewModel.led0.postValue(led0State)
                        viewModel.led1.postValue(led1State)
                    }

                    GattCharacteristic.RgbLeds -> {
                        val on = characteristic.getIntValue(gattCharacteristic.format, 0)
                        val red = characteristic.getIntValue(gattCharacteristic.format, 1)
                        val green = characteristic.getIntValue(gattCharacteristic.format, 2)
                        val blue = characteristic.getIntValue(gattCharacteristic.format, 3)
                        val ledState =
                            LedRGBState(
                                on != null && on != 0,
                                red ?: 0,
                                green ?: 0,
                                blue ?: 0,
                            )
                        viewModel.colorLed.postValue(ledState)
                    }

                    else -> {}
                }
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
            ) {
                super.onCharacteristicChanged(gatt, characteristic)

                val gattCharacteristic = GattCharacteristic.fromUuid(characteristic.uuid)

                when (gattCharacteristic) {
                    GattCharacteristic.BatteryLevel,
                    GattCharacteristic.PowerSource,
                    -> {
                        statusFragment.handleBaseCharacteristic(characteristic)
                    }

                    GattCharacteristic.Digital -> {
                        val button0State =
                            (characteristic.value[0].toInt() and BlinkyThunderboardViewModel.BUTTON_0_ON) != 0
                        val button1State =
                            (characteristic.value[0].toInt() and BlinkyThunderboardViewModel.BUTTON_1_ON) != 0
                        logBtnStateIfChanged(button0State, button1State)
                        viewModel.button0.postValue(button0State)
                        viewModel.button1.postValue(button1State)
                    }

                    else -> {}
                }
            }

            override fun onDescriptorRead(
                gatt: BluetoothGatt?,
                descriptor: BluetoothGattDescriptor?,
                status: Int,
            ) {
                super.onDescriptorRead(gatt, descriptor, status)

                if (descriptor?.uuid == LED_MASK_DESCRIPTOR) {
                    val mask = descriptor?.value?.getOrNull(0)?.toInt() ?: 0
                    viewModel.rgbLedMask.postValue(mask)
                }
            }

            override fun onDescriptorWrite(
                gatt: BluetoothGatt,
                descriptor: BluetoothGattDescriptor,
                status: Int,
            ) {
                super.onDescriptorWrite(gatt, descriptor, status)
                gattQueue.handleCommandProcessed()
                if (status != BluetoothGatt.GATT_SUCCESS) return

                when (descriptor.characteristic.uuid) {
                    GattCharacteristic.BatteryLevel.uuid -> {
                        initControls()
                    }

                    else -> {}
                }
            }
        }

    companion object {
        private val LED_MASK_DESCRIPTOR: UUID? = UUID.fromString("1c694489-8825-45cc-8720-28b54b1fbf00")
        private const val END_REASON_USER_EXIT = "user_exit"
        private const val END_REASON_DESTROY = "activity_destroyed"
        private const val END_REASON_DISCONNECT = "disconnect_status_%d"
        private const val CONNECTED_LOG_OFFSET_MS = 10L
        private const val DISCOVER_SERVICES_LOG_OFFSET_MS = 20L
    }
}
