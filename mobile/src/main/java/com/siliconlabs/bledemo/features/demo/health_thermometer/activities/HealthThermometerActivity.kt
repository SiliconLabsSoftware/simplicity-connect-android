package com.siliconlabs.bledemo.features.demo.health_thermometer.activities

import android.annotation.SuppressLint
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.base.activities.BaseDemoActivity
import com.siliconlabs.bledemo.bluetooth.ble.GattCharacteristic
import com.siliconlabs.bledemo.bluetooth.ble.GattService
import com.siliconlabs.bledemo.bluetooth.ble.TimeoutGattCallback
import com.siliconlabs.bledemo.databinding.ActivityThermometerBinding
import com.siliconlabs.bledemo.databinding.DialogInfoOkCancelBinding
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogDemoTypes
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogGattRequestLogger
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogRepository
import com.siliconlabs.bledemo.features.activity_log.host.ActivityLogCoordinator
import com.siliconlabs.bledemo.features.activity_log.host.ActivityLogHost
import com.siliconlabs.bledemo.features.activity_log.ui.LogFragment
import com.siliconlabs.bledemo.features.demo.health_thermometer.models.TemperatureReading
import com.siliconlabs.bledemo.features.demo.health_thermometer.models.TemperatureReading.HtmType
import com.siliconlabs.bledemo.home_screen.activities.MainActivity
import com.siliconlabs.bledemo.home_screen.dialogs.SelectDeviceDialog
import com.siliconlabs.bledemo.utils.AppUtil
import com.siliconlabs.bledemo.utils.BLEUtils.setNotificationForCharacteristic
import com.siliconlabs.bledemo.utils.Notifications
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.UUID
import javax.inject.Inject

@SuppressLint("MissingPermission")
@AndroidEntryPoint
class HealthThermometerActivity :
    BaseDemoActivity(),
    ActivityLogHost {
    @Inject lateinit var activityLogRepository: ActivityLogRepository

    @Inject lateinit var activityLogCoordinator: ActivityLogCoordinator

    @Inject lateinit var activityLogGattRequestLogger: ActivityLogGattRequestLogger

    private var htmType = HtmType.UNKNOWN
    private var serviceHasBeenSet = false

    private var currentReading: TemperatureReading? = null
    private var currentType: TemperatureReading.Type = TemperatureReading.Type.FAHRENHEIT
    private lateinit var binding: ActivityThermometerBinding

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
            onPrepareForDisconnect = { gatt ->
                setNotificationForCharacteristic(
                    gatt,
                    GattService.HealthThermometer,
                    GattCharacteristic.Temperature,
                    Notifications.DISABLED,
                )
            },
        )
    }

    private val gattCallback: TimeoutGattCallback =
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
                val typeCharacteristic = getTemperatureTypeCharacteristic(gatt)
                if (typeCharacteristic != null) {
                    activityLogGattRequestLogger.logReadRequest(connectionAddress, gatt, typeCharacteristic)
                    gatt.readCharacteristic(typeCharacteristic)
                } else {
                    enableTemperatureIndicate(gatt)
                }
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
            ) {
                super.onCharacteristicChanged(gatt, characteristic)
                if (GattCharacteristic.fromUuid(characteristic.uuid) == GattCharacteristic.Temperature) {
                    val reading = TemperatureReading.fromCharacteristic(characteristic)
                    reading.htmType = htmType
                    var deviceName = gatt.device.name
                    if (TextUtils.isEmpty(deviceName)) {
                        deviceName = gatt.device.address
                    }
                    runOnUiThread {
                        setCurrentReading(reading)
                        binding.connectionDeviceName.text = deviceName
                    }
                }
            }

            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                super.onCharacteristicRead(gatt, characteristic, status)
                if (GattCharacteristic.fromUuid(characteristic.uuid) == GattCharacteristic.TemperatureType) {
                    htmType =
                        HtmType.values()[
                            characteristic.getIntValue(
                                BluetoothGattCharacteristic.FORMAT_UINT8,
                                0,
                            ),
                        ]
                    enableTemperatureIndicate(gatt)
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityThermometerBinding.inflate(LayoutInflater.from(this))
        setContentView(binding.root)
        prepareToolBar()
        applyTemperatureUnitUi(isFahrenheit = true)
        binding.thermoLargeTemperature.setCurrentType(currentType)
        binding.thermoUnitFTab.setOnClickListener { setTemperatureUnit(isFahrenheit = true) }
        binding.thermoUnitCTab.setOnClickListener { setTemperatureUnit(isFahrenheit = false) }
        setupBackNavigation()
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
                            this@HealthThermometerActivity,
                            binding.logFragmentContainer,
                            this@HealthThermometerActivity,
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
            navigateToMainActivityDemos()
        }
    }

    private fun refreshLogsButtonVisibility() {
        findViewById<View>(R.id.showLogs).visibility = if (isLogVisible) View.GONE else View.VISIBLE
    }

    private fun setTemperatureUnit(isFahrenheit: Boolean) {
        currentType =
            if (isFahrenheit) {
                TemperatureReading.Type.FAHRENHEIT
            } else {
                TemperatureReading.Type.CELSIUS
            }
        applyTemperatureUnitUi(isFahrenheit)
        binding.thermoLargeTemperature.setCurrentType(currentType)
        refreshUi()
    }

    private fun applyTemperatureUnitUi(isFahrenheit: Boolean) {
        val red = ContextCompat.getColor(this, R.color.silabs_redtheme_primary_color)
        val lightLine = ContextCompat.getColor(this, R.color.silabs_divider)
        val selectedH = resources.getDimensionPixelSize(R.dimen.thermo_tab_underline_selected)
        val unselectedH = resources.getDimensionPixelSize(R.dimen.thermo_tab_underline_unselected)
        binding.thermoUnitFUnderline.setBackgroundColor(if (isFahrenheit) red else lightLine)
        binding.thermoUnitCUnderline.setBackgroundColor(if (isFahrenheit) lightLine else red)
        binding.thermoUnitFUnderline.layoutParams =
            binding.thermoUnitFUnderline.layoutParams.apply {
                height = if (isFahrenheit) selectedH else unselectedH
            }
        binding.thermoUnitCUnderline.layoutParams =
            binding.thermoUnitCUnderline.layoutParams.apply {
                height = if (isFahrenheit) unselectedH else selectedH
            }
        binding.thermoUnitFUnderline.requestLayout()
        binding.thermoUnitCUnderline.requestLayout()
    }

    private fun prepareToolBar() {
        AppUtil.setEdgeToEdge(window, this)
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false
        binding.fakeStatusBar.setBackgroundColor(
            ContextCompat.getColor(this, R.color.silabs_redtheme_status_bar_color),
        )
        setSupportActionBar(binding.toolbar)
        binding.toolbar.popupTheme = androidx.appcompat.R.style.ThemeOverlay_AppCompat_Light
        val actionBar = supportActionBar
        if (actionBar != null) {
            actionBar.setHomeAsUpIndicator(R.drawable.matter_back)
            actionBar.setDisplayHomeAsUpEnabled(true)
            actionBar.title = getString(R.string.title_Health_Thermometer)
        }
        binding.toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }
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
        supportActionBar?.title = getString(R.string.activity_log)
        refreshLogsButtonVisibility()
    }

    override fun onLogFragmentHidden() {
        isLogVisible = false
        binding.logFragmentContainer.visibility = View.GONE
        binding.demoContentContainer.visibility = View.VISIBLE
        supportActionBar?.title = getString(R.string.title_Health_Thermometer)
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
                demoType = ActivityLogDemoTypes.HEALTH_THERMOMETER,
                demoName = getString(R.string.title_Health_Thermometer),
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
        val deviceLabel = gatt?.device?.name ?: getString(R.string.title_Health_Thermometer)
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

    override fun onResume() {
        super.onResume()
        if (sessionArchived || isFinishing || exitingToDemos ||
            gattExitHelper.isPendingExitAfterDisconnect || gatt != null
        ) {
            return
        }
        if (serviceHasBeenSet && service?.isGattConnected(connectionAddress) != true) {
            onDemoDisconnected(0)
        }
    }

    fun setCurrentReading(temperatureReading: TemperatureReading?) {
        currentReading = temperatureReading
        refreshUi()
    }

    private fun refreshUi() {
        if (currentReading != null) {
            binding.thermoLargeTemperature.setTemperature(currentReading)
            binding.thermoTypeValueText.text = getString(currentReading?.htmType?.nameResId!!)
            binding.thermoLargeTimeText.text = currentReading?.getFormattedTime()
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
        service?.registerGattCallback(true, gattCallback)
        gatt?.discoverServices()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val dialog =
            supportFragmentManager.findFragmentByTag("select_device_tag") as SelectDeviceDialog?
        if (dialog != null && dialog.isVisible) {
            dialog.dismiss()
        }
        if (!sessionArchived && currentSessionId != null) {
            runBlocking {
                archiveSessionIfNeeded(END_REASON_DEVICE_SWITCH)
            }
        }
        connectionAddress = intent.getStringExtra(SelectDeviceDialog.DEVICE_ADDRESS_EXTRA)
        currentSessionId = null
        sessionArchived = false
    }

    private fun getTemperatureCharacteristic(gatt: BluetoothGatt): BluetoothGattCharacteristic? =
        gatt
            .getService(GattService.HealthThermometer.number)
            ?.getCharacteristic(GattCharacteristic.Temperature.uuid)

    private fun getTemperatureTypeCharacteristic(gatt: BluetoothGatt): BluetoothGattCharacteristic? =
        gatt
            .getService(GattService.HealthThermometer.number)
            ?.getCharacteristic(GattCharacteristic.TemperatureType.uuid)

    private fun enableTemperatureIndicate(gatt: BluetoothGatt) {
        getTemperatureCharacteristic(gatt)?.let { characteristic ->
            activityLogGattRequestLogger.logEnableNotificationsRequest(
                connectionAddress,
                gatt,
                characteristic,
            )
        }
        setNotificationForCharacteristic(
            gatt,
            GattService.HealthThermometer,
            GattCharacteristic.Temperature,
            Notifications.INDICATE,
        )
    }

    companion object {
        private const val END_REASON_DESTROY = "activity_destroyed"
        private const val END_REASON_DISCONNECT = "disconnect_status_%d"
        private const val END_REASON_DEVICE_SWITCH = "device_switch"
        private const val CONNECTED_LOG_OFFSET_MS = 10L
        private const val DISCOVER_SERVICES_LOG_OFFSET_MS = 20L
    }
}
