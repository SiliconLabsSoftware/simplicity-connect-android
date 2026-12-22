package com.siliconlabs.bledemo.features.demo.thunderboard_demos.demos.motion.activities

import android.annotation.SuppressLint
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.Observer
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.badlogic.gdx.backends.android.AndroidFragmentApplication
import com.google.android.material.appbar.MaterialToolbar
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.bluetooth.ble.GattCharacteristic
import com.siliconlabs.bledemo.bluetooth.ble.GattService
import com.siliconlabs.bledemo.bluetooth.ble.TimeoutGattCallback
import com.siliconlabs.bledemo.databinding.ActivityMotionBinding
import com.siliconlabs.bledemo.databinding.DialogInfoOkCancelBinding
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogDemoTypes
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogGattRequestLogger
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogRepository
import com.siliconlabs.bledemo.features.activity_log.host.ActivityLogCoordinator
import com.siliconlabs.bledemo.features.activity_log.host.ActivityLogHost
import com.siliconlabs.bledemo.features.activity_log.ui.LogFragment
import com.siliconlabs.bledemo.features.demo.thunderboard_demos.base.activities.ThunderboardActivity
import com.siliconlabs.bledemo.features.demo.thunderboard_demos.base.utils.SensorChecker
import com.siliconlabs.bledemo.features.demo.thunderboard_demos.base.utils.SensorChecker.ThunderboardSensor
import com.siliconlabs.bledemo.features.demo.thunderboard_demos.demos.motion.viewmodels.MotionViewModel
import com.siliconlabs.bledemo.home_screen.activities.MainActivity
import com.siliconlabs.bledemo.home_screen.dialogs.SelectDeviceDialog
import com.siliconlabs.bledemo.utils.AppUtil
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import timber.log.Timber
import java.util.UUID
import javax.inject.Inject

@AndroidEntryPoint
class MotionActivity :
    ThunderboardActivity(),
    AndroidFragmentApplication.Callbacks,
    ActivityLogHost {
    override fun exit() {
        finish()
    }

    @Inject lateinit var activityLogRepository: ActivityLogRepository

    @Inject lateinit var activityLogCoordinator: ActivityLogCoordinator

    @Inject lateinit var activityLogGattRequestLogger: ActivityLogGattRequestLogger

    private var calibratingDialog: AlertDialog? = null
    private var gdxFragment: MotionGdxFragment? = null

    private lateinit var viewModel: MotionViewModel
    private lateinit var binding: ActivityMotionBinding

    private var currentSessionId: String? = null
    private var sessionStartTime: Long = 0L
    private var sessionArchived = false
    private var isLogVisible = false
    private var pendingArchiveEndReason: String? = null
    private var exitingToDemos = false
    private var serviceHasBeenSet = false

    private var latestOrientation: FloatArray? = null
    private var latestAcceleration: FloatArray? = null
    private var lastMotionDataLogAtMs = 0L
    private var isCalibrating = false

    private val gattExitHelper by lazy {
        demoGattExitHelper(
            scope = lifecycleScope,
            isExitingOrFinishing = { exitingToDemos || isFinishing },
            onExitToDemos = { onDisconnectedExitToDemos() },
            onPrepareForDisconnect = {
                clearMotionNotifications()
                getDeviceCharacteristicForLog(
                    GattService.BatteryService,
                    GattCharacteristic.BatteryLevel,
                )?.let { characteristic ->
                    gattQueue.queueCancelNotifications(characteristic)
                }
            },
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding =
            ActivityMotionBinding
                .inflate(LayoutInflater.from(this), null, false)
        mainSection?.addView(binding.root)
        viewModel = ViewModelProvider(this).get(MotionViewModel::class.java)
        prepareToolBar()
        setupClickListeners()
        setupDataListeners()
        setupDataInitialValues()
        setupBackNavigation()

        val modelType = intent.getStringExtra(SelectDeviceDialog.MODEL_TYPE_EXTRA)
        initializeAnimation(modelType)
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
                            this@MotionActivity,
                            binding.logFragmentContainer,
                            this@MotionActivity,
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

        setSupportActionBar(binding.toolbar)
        supportActionBar?.apply {
            setHomeAsUpIndicator(R.drawable.matter_back)
            setDisplayHomeAsUpEnabled(true)
            setTitle(R.string.motion_demo_title)
        }
        (binding.toolbar as? MaterialToolbar)?.isTitleCentered = false
    }

    private fun refreshLogsButtonVisibility() {
        findViewById<View>(R.id.showLogs).visibility = if (isLogVisible) View.GONE else View.VISIBLE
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
        supportActionBar?.title = getString(R.string.motion_demo_title)
        refreshLogsButtonVisibility()
    }

    override fun onLogFragmentHidden() {
        isLogVisible = false
        binding.logFragmentContainer.visibility = View.GONE
        binding.demoContentContainer.visibility = View.VISIBLE
        supportActionBar?.title = getString(R.string.motion_demo_title)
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
            activityLogRepository.addMotionDisconnectedEntry(address)
        }
        (supportFragmentManager.findFragmentByTag(ActivityLogCoordinator.LOG_FRAGMENT_TAG) as? LogFragment)
            ?.refreshConnectionState()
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
                demoType = ActivityLogDemoTypes.MOTION,
                demoName = getString(R.string.motion_demo_title),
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
        val deviceLabel = gatt?.device?.name ?: getString(R.string.motion_demo_title)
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
        if (!setup) queueMotionNotificationsSetup()
        if (sessionArchived || isFinishing || exitingToDemos || isCalibrating ||
            gattExitHelper.isPendingExitAfterDisconnect
        ) {
            return
        }
        if (serviceHasBeenSet && service == null ||
            service != null && service?.isGattConnected(connectionAddress) != true
        ) {
            onDemoDisconnected(0)
        }
    }

    override fun onPause() {
        super.onPause()
        // Dialogs (Calibrate, clear-log confirm) pause the activity; tearing down notifications
        // here can drop the link and trigger a false disconnect popup in Activity Log.
        if (isLogVisible || isCalibrating || isFinishing) return
        clearMotionNotifications()
    }

    override fun onBluetoothServiceBound() {
        serviceHasBeenSet = true
        currentSessionId = UUID.randomUUID().toString()
        sessionStartTime = System.currentTimeMillis()
        sessionArchived = false
        pendingArchiveEndReason = null
        gattExitHelper.reset()
        latestOrientation = null
        latestAcceleration = null
        lastMotionDataLogAtMs = 0L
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

    private fun clearMotionNotifications() {
        gattQueue.let {
            it.queueCancelNotifications(getMotionCharacteristic(GattCharacteristic.Calibration))
            it.queueCancelNotifications(getMotionCharacteristic(GattCharacteristic.Acceleration))
            it.queueCancelNotifications(getMotionCharacteristic(GattCharacteristic.Orientation))
        }
    }

    private fun setAcceleration(
        x: Float,
        y: Float,
        z: Float,
    ) {
        val accelerationString = getString(R.string.motion_acceleration_g)
        binding.motionDemoAccelerationParent.accelerationX.text = String.format(accelerationString, x)
        binding.motionDemoAccelerationParent.accelerationY.text = String.format(accelerationString, y)
        binding.motionDemoAccelerationParent.accelerationZ.text = String.format(accelerationString, z)
    }

    private fun setOrientation(
        x: Float,
        y: Float,
        z: Float,
    ) {
        val degreeString = getString(R.string.motion_orientation_degree)
        binding.motionDemoOrientationParent.orientationX.text = String.format(degreeString, x)
        binding.motionDemoOrientationParent.orientationY.text = String.format(degreeString, y)
        binding.motionDemoOrientationParent.orientationZ.text = String.format(degreeString, z)
        gdxFragment?.setOrientation(x, y, z)
    }

    private fun setupClickListeners() {
        binding.calibrate.setOnClickListener {
            getMotionCharacteristic(GattCharacteristic.Calibration)?.let { characteristic ->
                activityLogGattRequestLogger.logWriteRequest(connectionAddress, gatt, characteristic)
            }
            popupCalibratingDialog()
            Handler(Looper.getMainLooper()).postDelayed({
                viewModel.calibrate(gatt)
            }, 600)
        }
    }

    private fun setupDataListeners() {
        viewModel.acceleration.observe(
            this,
            Observer {
                setAcceleration(it[0], it[1], it[2])
            },
        )
        viewModel.orientation.observe(
            this,
            Observer {
                setOrientation(it[0], it[1], it[2])
            },
        )
    }

    private fun setupDataInitialValues() {
        viewModel.acceleration.postValue(floatArrayOf(0f, 0f, 0f))
        viewModel.orientation.postValue(floatArrayOf(0f, 0f, 0f))
    }

    private fun maybeLogMotionData() {
        val orientation = latestOrientation ?: return
        val acceleration = latestAcceleration ?: return
        val address = connectionAddress ?: return
        val now = SystemClock.elapsedRealtime()
        if (now - lastMotionDataLogAtMs < MOTION_DATA_LOG_INTERVAL_MS) return
        lastMotionDataLogAtMs = now
        activityLogRepository.addMotionDataEntry(
            deviceAddress = address,
            orientationX = orientation[0],
            orientationY = orientation[1],
            orientationZ = orientation[2],
            accelerationX = acceleration[0],
            accelerationY = acceleration[1],
            accelerationZ = acceleration[2],
        )
    }

    private fun popupCalibratingDialog() {
        isCalibrating = true
        calibratingDialog =
            AlertDialog
                .Builder(this)
                .apply {
                    setTitle(R.string.motion_calibrating)
                    setCancelable(true)
                    setMessage(R.string.motion_calibrating_message)
                    setOnDismissListener { isCalibrating = false }
                }.create()
        calibratingDialog?.show()
        calibratingDialog?.let { applyMotionAlertTypography(it) }
    }

    private fun closeCalibratingDialog() {
        isCalibrating = false
        calibratingDialog?.dismiss()
    }

    private fun setCalibrateVisible(enabled: Boolean) {
        binding.calibrate.visibility =
            if (enabled) {
                View.VISIBLE
            } else {
                View.INVISIBLE
            }
    }

    private fun initializeAnimation(modelType: String?) {
        setCalibrateVisible(false)
        val color = getColor(R.color.silabs_white)
        val fragmentTag = "motion_gdx_fragment"
        val existing = supportFragmentManager.findFragmentByTag(fragmentTag) as? MotionGdxFragment
        if (existing == null) {
            val created = MotionGdxFragment.newInstance(color, modelType)
            supportFragmentManager
                .beginTransaction()
                .replace(binding.carAnimation.id, created, fragmentTag)
                .commit()
            gdxFragment = created
        } else {
            gdxFragment = existing
        }
        gdxFragment?.setOnSceneLoadedListener(
            object : MotionGdxFragment.OnSceneLoadedListener {
                override fun onSceneLoaded() {
                    runOnUiThread { setCalibrateVisible(true) }
                }
            },
        )
    }

    @SuppressLint("MissingPermission")
    private fun showBrokenSensorsMessage(brokenSensors: Set<ThunderboardSensor>) {
        runOnUiThread {
            val dialog =
                AlertDialog
                    .Builder(this)
                    .apply {
                        setTitle(getString(R.string.sensor_malfunction_dialog_title))
                        setMessage(
                            getString(
                                R.string.critical_sensor_malfunction_dialog_message,
                                TextUtils.join(", ", brokenSensors),
                            ),
                        )
                        setPositiveButton(getString(R.string.button_ok)) { _, _ ->
                            gatt?.disconnect() ?: onDemoDisconnected(0)
                        }
                        setCancelable(false)
                    }.show()
            applyMotionAlertTypography(dialog)
        }
    }

    private fun applyMotionAlertTypography(dialog: AlertDialog) {
        val titleColor = getColor(R.color.silabs_redtheme_primary_color)
        val messageColor = getColor(R.color.silabs_redtheme_scanner_body_text_color)
        dialog.findViewById<TextView>(android.R.id.title)?.apply {
            ResourcesCompat.getFont(this@MotionActivity, R.font.stolzl_medium)?.let { typeface = it }
            setTextColor(titleColor)
        }
        dialog.findViewById<TextView>(android.R.id.message)?.apply {
            ResourcesCompat.getFont(this@MotionActivity, R.font.helvetica_neue_medium)?.let { typeface = it }
            setTextColor(messageColor)
        }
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

    private fun queueMotionNotificationsSetup() {
        gattQueue.let {
            getMotionCharacteristic(GattCharacteristic.Acceleration)?.let { characteristic ->
                logEnableNotifications(characteristic)
                it.queueNotify(characteristic)
            }
            getMotionCharacteristic(GattCharacteristic.Orientation)?.let { characteristic ->
                logEnableNotifications(characteristic)
                it.queueNotify(characteristic)
            }
            getMotionCharacteristic(GattCharacteristic.Calibration)?.let { characteristic ->
                logEnableNotifications(characteristic)
                it.queueIndicate(characteristic)
            }
        }
    }

    private fun logRead(characteristic: BluetoothGattCharacteristic) {
        activityLogGattRequestLogger.logReadRequest(connectionAddress, gatt, characteristic)
    }

    private fun logEnableNotifications(characteristic: BluetoothGattCharacteristic) {
        activityLogGattRequestLogger.logEnableNotificationsRequest(connectionAddress, gatt, characteristic)
    }

    private fun getMotionCharacteristic(characteristic: GattCharacteristic): BluetoothGattCharacteristic? =
        gatt?.getService(GattService.Motion.number)?.getCharacteristic(characteristic.uuid)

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
                queueMotionNotificationsSetup()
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
                        statusFragment.handleBaseCharacteristic(
                            characteristic,
                        )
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
                if (status != BluetoothGatt.GATT_SUCCESS) return

                if (characteristic.uuid == GattCharacteristic.Calibration.uuid) {
                    when (characteristic.value[0]) {
                        0x01.toByte() -> {
                            viewModel.resetOrientation(gatt, characteristic)
                        }

                        0x02.toByte() -> {
                            closeCalibratingDialog()
                        }

                        else -> {}
                    }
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
                        statusFragment.handleBaseCharacteristic(
                            characteristic,
                        )
                    }

                    GattCharacteristic.Acceleration -> {
                        val accelerationX = characteristic.getIntValue(gattCharacteristic.format, 0)
                        val accelerationY = characteristic.getIntValue(gattCharacteristic.format, 2)
                        val accelerationZ = characteristic.getIntValue(gattCharacteristic.format, 4)
                        Timber.d("Acceleration; X = $accelerationX, Y = $accelerationY, Z = $accelerationZ")

                        if (setup) {
                            sensorChecker.checkIfMotionSensorBroken(
                                ThunderboardSensor.Acceleration,
                                accelerationX,
                                accelerationY,
                                accelerationZ,
                            )
                        }

                        val values =
                            floatArrayOf(
                                accelerationX / 1000f,
                                accelerationY / 1000f,
                                accelerationZ / 1000f,
                            )
                        viewModel.acceleration.postValue(values)
                        latestAcceleration = values
                        maybeLogMotionData()
                    }

                    GattCharacteristic.Orientation -> {
                        val orientationX = characteristic.getIntValue(gattCharacteristic.format, 0)
                        val orientationY = characteristic.getIntValue(gattCharacteristic.format, 2)
                        val orientationZ = characteristic.getIntValue(gattCharacteristic.format, 4)
                        Timber.d("Orientation; X = $orientationX, Y = $orientationY, Z = $orientationZ")

                        if (setup) {
                            sensorChecker.checkIfMotionSensorBroken(
                                ThunderboardSensor.Orientation,
                                orientationX,
                                orientationY,
                                orientationZ,
                            )
                            val brokenSensors =
                                sensorChecker.motionSensors
                                    .filter {
                                        it.value == SensorChecker.SensorState.BROKEN
                                    }.keys
                            setup = false
                            dismissModalDialog()

                            if (brokenSensors.isNotEmpty()) {
                                clearMotionNotifications()
                                showBrokenSensorsMessage(brokenSensors)
                            }
                        }

                        val values =
                            floatArrayOf(
                                orientationX / 100f,
                                orientationY / 100f,
                                orientationZ / 100f,
                            )
                        viewModel.orientation.postValue(values)
                        latestOrientation = values
                        maybeLogMotionData()
                    }

                    GattCharacteristic.Calibration -> {
                        when (characteristic.value[1]) {
                            0x01.toByte() -> {
                                viewModel.resetOrientation(
                                    gatt,
                                    characteristic,
                                )
                            }

                            else -> {}
                        }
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
                gattQueue.handleCommandProcessed()
            }
        }

    companion object {
        private const val END_REASON_DESTROY = "activity_destroyed"
        private const val END_REASON_DISCONNECT = "disconnect_status_%d"
        private const val CONNECTED_LOG_OFFSET_MS = 10L
        private const val DISCOVER_SERVICES_LOG_OFFSET_MS = 20L
        private const val MOTION_DATA_LOG_INTERVAL_MS = 500L
    }
}
