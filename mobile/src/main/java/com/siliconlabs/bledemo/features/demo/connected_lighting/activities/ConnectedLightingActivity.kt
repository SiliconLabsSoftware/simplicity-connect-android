package com.siliconlabs.bledemo.features.demo.connected_lighting.activities

import android.annotation.SuppressLint
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.ProgressBar
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.Toolbar
import androidx.lifecycle.lifecycleScope
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.base.activities.BaseDemoActivity
import com.siliconlabs.bledemo.bluetooth.ble.GattCharacteristic
import com.siliconlabs.bledemo.bluetooth.ble.GattService
import com.siliconlabs.bledemo.bluetooth.ble.TimeoutGattCallback
import com.siliconlabs.bledemo.databinding.ActivityLightBinding
import com.siliconlabs.bledemo.databinding.DialogInfoOkCancelBinding
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogDemoTypes
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogGattRequestLogger
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogRepository
import com.siliconlabs.bledemo.features.activity_log.host.ActivityLogCoordinator
import com.siliconlabs.bledemo.features.activity_log.host.ActivityLogHost
import com.siliconlabs.bledemo.features.activity_log.ui.LogFragment
import com.siliconlabs.bledemo.features.demo.connected_lighting.models.ConnectedLightingLogValueDecoder
import com.siliconlabs.bledemo.features.demo.connected_lighting.models.TriggerSource
import com.siliconlabs.bledemo.features.demo.connected_lighting.presenters.ConnectedLightingPresenter
import com.siliconlabs.bledemo.features.demo.connected_lighting.presenters.ConnectedLightingPresenter.BluetoothController
import com.siliconlabs.bledemo.features.demo.devkitsensor917.activities.DevKitSensor917Activity.Companion.IP_ADDRESS
import com.siliconlabs.bledemo.features.demo.wifi_commissioning.activities.WifiCommissioningActivity
import com.siliconlabs.bledemo.home_screen.activities.MainActivity
import com.siliconlabs.bledemo.utils.AppUtil
import com.siliconlabs.bledemo.utils.BLEUtils
import com.siliconlabs.bledemo.utils.Notifications
import com.siliconlabs.bledemo.utils.UuidUtils
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import timber.log.Timber
import java.util.UUID
import javax.inject.Inject

@SuppressLint("MissingPermission")
@AndroidEntryPoint
class ConnectedLightingActivity :
    BaseDemoActivity(),
    BluetoothController,
    ActivityLogHost {
    @Inject lateinit var activityLogRepository: ActivityLogRepository

    @Inject lateinit var activityLogCoordinator: ActivityLogCoordinator

    @Inject lateinit var activityLogGattRequestLogger: ActivityLogGattRequestLogger

    private var presenter: ConnectedLightingPresenter? = null
    private var gattService: GattService? = null
    private lateinit var binding: ActivityLightBinding
    private var initSourceAddress = false
    private var serviceHasBeenSet = false
    private var updateDelayed = false
    private var isInitializationComplete = false

    private var currentSessionId: String? = null
    private var sessionStartTime: Long = 0L
    private var sessionArchived = false
    private var isLogVisible = false
    private var pendingArchiveEndReason: String? = null
    private var protocolIdentifiedLogged = false
    private var exitingToDemos = false

    private val gattExitHelper by lazy {
        demoGattExitHelper(
            scope = lifecycleScope,
            isExitingOrFinishing = { exitingToDemos || isFinishing },
            onExitToDemos = { onDisconnectedExitToDemos() },
            onPrepareForDisconnect = { gatt ->
                presenter?.cancelPeriodicReads()
                disableLightingIndications(gatt)
            },
        )
    }

    // Progress bar views
    private lateinit var progressBar: ProgressBar
    private lateinit var progressOverlay: View

    // --- Light characteristic initialization retry bookkeeping (keeps old behavior: 1 retry only for TheDMP) ---
    private var lightInitAttempts = 0
    private var maxLightInitAttempts = LIGHT_INIT_MAX_ATTEMPTS_OTHERS

    // Service rediscovery state (to handle transient 0 services after cache refresh)
    private var serviceDiscoveryAttempts = 0
    private val maxServiceDiscoveryAttempts = 5
    private val serviceRediscoveryDelayMs = 1000L
    private var rediscoveryInFlight = false

    private val gattCallback: TimeoutGattCallback =
        object : TimeoutGattCallback() {
            override fun onConnectionStateChange(
                gatt: BluetoothGatt,
                status: Int,
                newState: Int,
            ) {
                super.onConnectionStateChange(gatt, status, newState)
                if (newState == BluetoothGatt.STATE_DISCONNECTED) {
                    Timber.tag(TAG).i("GATT disconnected (status=$status).")
                    onDemoDisconnected(status)
                }
            }

            override fun onServicesDiscovered(
                gatt: BluetoothGatt,
                status: Int,
            ) {
                super.onServicesDiscovered(gatt, status)
                gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                Timber.tag(TAG).d("Services discovered (status=$status). Total services: ${gatt.services?.size ?: 0}")
                val serviceCount = gatt.services?.size ?: 0
                if (status == BluetoothGatt.GATT_SUCCESS && serviceCount == 0) {
                    scheduleServiceRediscovery(gatt, reason = "Empty service list")
                    return
                }
                gattService =
                    getGattService().also {
                        Timber.tag(TAG).d("Selected lighting service: ${it?.name ?: "NONE"}")
                    }
                if (gattService == null) {
                    scheduleServiceRediscovery(gatt, reason = "Lighting service not found")
                    return
                }
                logProtocolIdentifiedIfNeeded()
                maxLightInitAttempts =
                    if (gattService == GattService.TheDMP) {
                        LIGHT_INIT_MAX_ATTEMPTS_DMP
                    } else {
                        LIGHT_INIT_MAX_ATTEMPTS_OTHERS
                    }

                val characteristic = getLightCharacteristic()
                if (characteristic != null) {
                    attemptLightCharacteristicRead(gatt, characteristic)
                } else {
                    scheduleServiceRediscovery(gatt, reason = "Light characteristic missing in service ${gattService?.name}")
                }
            }

            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                super.onCharacteristicRead(gatt, characteristic, status)
                println(
                    "ConnectedLightingActivity onCharacteristicRead: " + UuidUtils.getUuidText(characteristic.uuid) + " status: " + status,
                )
                if (GattCharacteristic.Light.uuid == characteristic.uuid) {
                    handleLightCharacteristicReadResult(gatt, characteristic, status)
                    return
                }

                if (status == BluetoothGatt.GATT_SUCCESS) {
                    handleCharacteristicUpdate(characteristic)
                } else {
                    Timber.tag(TAG).w("Characteristic read failed: ${UuidUtils.getUuidText(characteristic.uuid)} status: $status")
                    if (status == BluetoothGatt.GATT_READ_NOT_PERMITTED) {
                        Timber.tag(TAG).i("Read not permitted for ${UuidUtils.getUuidText(characteristic.uuid)}, continuing gracefully")
                    }
                    hideInitializationProgress()
                }

                if (GattCharacteristic.TriggerSource.uuid == characteristic.uuid) {
                    if (!initSourceAddress && status == BluetoothGatt.GATT_SUCCESS) {
                        initSourceAddress = true
                        val sourceAddressChar = characteristic.service.getCharacteristic(GattCharacteristic.SourceAddress.uuid)
                        activityLogGattRequestLogger.logReadRequest(connectionAddress, gatt, sourceAddressChar)
                        val success = gatt.readCharacteristic(sourceAddressChar)
                        if (!success) {
                            Timber.tag(TAG).w("Failed to initiate SourceAddress read, setting up notifications directly")
                            setupNotificationsForLight(gatt)
                        }
                    } else if (status != BluetoothGatt.GATT_SUCCESS) {
                        Timber.tag(TAG).w("TriggerSource read failed (status=$status), skipping SourceAddress and setting up notifications")
                        setupNotificationsForLight(gatt)
                    }
                } else if (GattCharacteristic.SourceAddress.uuid == characteristic.uuid) {
                    setupNotificationsForLight(gatt)
                }
            }

            override fun onDescriptorWrite(
                gatt: BluetoothGatt,
                descriptor: BluetoothGattDescriptor,
                status: Int,
            ) {
                super.onDescriptorWrite(gatt, descriptor, status)
                if (GattCharacteristic.Light.uuid == descriptor.characteristic.uuid) {
                    val triggerChar =
                        gatt
                            .getService(gattService!!.number)
                            ?.getCharacteristic(GattCharacteristic.TriggerSource.uuid)
                    activityLogGattRequestLogger.logEnableNotificationsRequest(connectionAddress, gatt, triggerChar)
                    val success: Boolean =
                        BLEUtils.setNotificationForCharacteristic(
                            gatt,
                            gattService,
                            GattCharacteristic.TriggerSource,
                            Notifications.INDICATE,
                        )
                    if (!success) {
                        disconnectWithModal()
                    }
                } else if (GattCharacteristic.TriggerSource.uuid == descriptor.characteristic.uuid) {
                    val sourceAddressChar =
                        gatt
                            .getService(gattService!!.number)
                            ?.getCharacteristic(GattCharacteristic.SourceAddress.uuid)
                    activityLogGattRequestLogger.logEnableNotificationsRequest(connectionAddress, gatt, sourceAddressChar)
                    val success: Boolean =
                        BLEUtils.setNotificationForCharacteristic(
                            gatt,
                            gattService,
                            GattCharacteristic.SourceAddress,
                            Notifications.INDICATE,
                        )
                    if (!success) {
                        disconnectWithModal()
                    }
                }
            }

            override fun onCharacteristicWrite(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                super.onCharacteristicWrite(gatt, characteristic, status)
                if (characteristic === getLightCharacteristic()) {
                    Log.d("onCharacteristicWrite", "" + status)
                    if (status == BluetoothGatt.GATT_SUCCESS) {
                        runOnUiThread {
                            val value = characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 0)
                            val isLightOn = value != 0
                            presenter?.onLightUpdated(isLightOn)
                        }
                    }
                }
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
            ) {
                super.onCharacteristicChanged(gatt, characteristic)
                updateDelayed = true
                handleCharacteristicUpdate(characteristic)
            }
        }

    private fun handleCharacteristicUpdate(characteristic: BluetoothGattCharacteristic) {
        val gattCharacteristic = GattCharacteristic.fromUuid(characteristic.uuid) ?: return
        when (gattCharacteristic) {
            GattCharacteristic.Light -> {
                runOnUiThread {
                    val value = characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 0)
                    val isLightOn = value != 0
                    presenter?.onLightUpdated(isLightOn)
                }
            }

            GattCharacteristic.TriggerSource -> {
                runOnUiThread {
                    val value = characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 0)
                    println("ConnectedLightingScreen ConnectedLightingActivity onCharacteristicUpdate: TriggerSource: $value")
                    if (presenter != null) {
                        val triggerSource = TriggerSource.forValue(value)
                        presenter?.onSourceUpdated(triggerSource)
                        if (triggerSource != TriggerSource.BLUETOOTH && updateDelayed) {
                            updateDelayed = false
                            presenter?.lightValueDelayed
                        }
                    }
                }
            }

            GattCharacteristic.SourceAddress -> {
                runOnUiThread {
                    var sourceAddress = ""
                    var i = 0
                    while (i < SOURCE_ADDRESS_LENGTH) {
                        val value = characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, i)
                        sourceAddress += String.format(if (i < SOURCE_ADDRESS_LENGTH - 1) "%02x:" else "%02x", value)
                        i++
                    }
                    presenter?.onSourceAddressUpdated(sourceAddress)
                }
            }

            else -> {}
        }
    }

    private fun attemptLightCharacteristicRead(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
    ) {
        lightInitAttempts++
        activityLogGattRequestLogger.logReadRequest(connectionAddress, gatt, characteristic)
        val success = gatt.readCharacteristic(characteristic)
        if (!success) {
            Timber.tag(TAG).e("Failed to read Light characteristic (attempt $lightInitAttempts/$maxLightInitAttempts)")
            if (shouldRetryLightInitialization()) {
                scheduleLightRetry(gatt, characteristic)
            } else {
                failInitialization("Light characteristic read failed; disconnecting.")
            }
        }
    }

    private fun handleLightCharacteristicReadResult(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        status: Int,
    ) {
        if (status == BluetoothGatt.GATT_SUCCESS) {
            handleCharacteristicUpdate(characteristic)
            hideInitializationProgress()
            val triggerChar = characteristic.service.getCharacteristic(GattCharacteristic.TriggerSource.uuid)
            activityLogGattRequestLogger.logReadRequest(connectionAddress, gatt, triggerChar)
            val success = gatt.readCharacteristic(triggerChar)
            if (!success) {
                disconnectWithModal()
            }
        } else {
            Timber.tag(TAG).w("Light characteristic read failed with status=$status (attempt $lightInitAttempts/$maxLightInitAttempts)")
            if (shouldRetryLightInitialization()) {
                scheduleLightRetry(gatt, characteristic)
            } else {
                hideInitializationProgress()
                if (gattService == GattService.TheDMP) {
                    Timber.tag(TAG).e("Final Light read failure for TheDMP; continuing without disconnect.")
                } else {
                    failInitialization("Light characteristic read failed; disconnecting.")
                }
            }
        }
    }

    private fun shouldRetryLightInitialization(): Boolean = lightInitAttempts < maxLightInitAttempts

    private fun scheduleLightRetry(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
    ) {
        Timber.tag(TAG).i("Scheduling Light characteristic retry (attempt ${lightInitAttempts + 1}/$maxLightInitAttempts)")
        lifecycleScope.launch {
            kotlinx.coroutines.delay(500)
            if (!isFinishing) {
                attemptLightCharacteristicRead(gatt, characteristic)
            }
        }
    }

    private fun failInitialization(reason: String) {
        Timber.tag(TAG).e(reason)
        hideInitializationProgress()
        disconnectWithModal()
    }

    private fun scheduleServiceRediscovery(
        gatt: BluetoothGatt,
        reason: String,
    ) {
        if (isFinishing) return
        if (serviceDiscoveryAttempts >= maxServiceDiscoveryAttempts) {
            Timber.tag(TAG).e("Service rediscovery failed after $serviceDiscoveryAttempts attempts. Reason: $reason")
            failInitialization("Light characteristic not found after retries; disconnecting.")
            return
        }
        if (rediscoveryInFlight) {
            Timber.tag(TAG).d("Rediscovery already in flight; skipping (reason: $reason)")
            return
        }
        serviceDiscoveryAttempts++
        rediscoveryInFlight = true
        Timber
            .tag(
                TAG,
            ).i("Scheduling service rediscovery attempt #$serviceDiscoveryAttempts in ${serviceRediscoveryDelayMs}ms (reason: $reason)")
        lifecycleScope.launch {
            kotlinx.coroutines.delay(serviceRediscoveryDelayMs)
            rediscoveryInFlight = false
            if (!isFinishing) {
                try {
                    gatt.discoverServices()
                } catch (ex: Exception) {
                    Timber.tag(TAG).e(ex, "discoverServices() threw on retry #$serviceDiscoveryAttempts")
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLightBinding.inflate(LayoutInflater.from(this))
        setContentView(binding.root)
        prepareToolBar()

        progressBar = binding.progressBarInitialization
        progressOverlay = binding.viewProgressOverlay
        showInitializationProgress()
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
                            this@ConnectedLightingActivity,
                            binding.logFragmentContainer,
                            this@ConnectedLightingActivity,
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
            closeSmartLockIfNeeded()
            finish()
        }
    }

    private fun refreshLogsButtonVisibility() {
        findViewById<View>(R.id.showLogs).visibility = if (isLogVisible) View.GONE else View.VISIBLE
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
        supportActionBar?.title = getString(R.string.title_Connected_Lighting)
        refreshLogsButtonVisibility()
        (supportFragmentManager.findFragmentByTag(ActivityLogCoordinator.LOG_FRAGMENT_TAG) as? LogFragment)
            ?.refreshConnectionState()
    }

    override fun getLiveLogDeviceAddress(): String? = connectionAddress

    override fun isLogHostDeviceConnected(): Boolean = service?.isGattConnected(connectionAddress) == true

    override fun onDisconnectedExitToDemos() {
        leaveDemo()
    }

    private fun showInitializationProgress() {
        runOnUiThread {
            if (!isFinishing) {
                progressBar.visibility = View.VISIBLE
                progressOverlay.visibility = View.VISIBLE
                isInitializationComplete = false
            }
        }
    }

    private fun hideInitializationProgress() {
        runOnUiThread {
            if (!isFinishing && !isInitializationComplete) {
                progressBar.visibility = View.GONE
                progressOverlay.visibility = View.GONE
                isInitializationComplete = true
            }
        }
    }

    private fun prepareToolBar() {
        AppUtil.setEdgeToEdge(window, this)
        setSupportActionBar(binding.toolbar)
        binding.toolbar.popupTheme = androidx.appcompat.R.style.ThemeOverlay_AppCompat_Light
        val actionBar = supportActionBar
        if (actionBar != null) {
            actionBar.setHomeAsUpIndicator(R.drawable.matter_back)
            actionBar.setDisplayHomeAsUpEnabled(true)
            actionBar.title = getString(R.string.title_Connected_Lighting)
        }
    }

    override fun onDestroy() {
        gattExitHelper.releaseGatt()
        if (!sessionArchived) {
            runBlocking {
                archiveSessionIfNeeded(END_REASON_DESTROY)
            }
        }
        hideInitializationProgress()
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        if (sessionArchived || isFinishing || exitingToDemos ||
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

    private fun closeSmartLockIfNeeded() {
        if (intent.getBooleanExtra(EXTRA_FROM_WIFI_COMMISSIONING, false)) {
            closeSmartLock()
        }
    }

    private fun closeSmartLock() {
        val resultIntent = Intent()
        resultIntent.putExtra(WifiCommissioningActivity.CLOSE, true)
        setResult(RESULT_OK, resultIntent)
    }

    private fun beginActivityLogSessionIfNeeded() {
        if (currentSessionId != null) return
        if (intent.getBooleanExtra(EXTRA_FROM_WIFI_COMMISSIONING, false)) {
            currentSessionId = intent.getStringExtra(EXTRA_ACTIVITY_LOG_SESSION_ID)
            intent.getStringExtra(EXTRA_ACTIVITY_LOG_KEY)?.let { connectionAddress = it }
            sessionStartTime =
                intent.getLongExtra(
                    EXTRA_ACTIVITY_LOG_SESSION_START_TIME,
                    System.currentTimeMillis(),
                )
        } else {
            currentSessionId = UUID.randomUUID().toString()
            sessionStartTime = System.currentTimeMillis()
        }
    }

    private fun isFromWifiCommissioningHandoff(): Boolean =
        intent.getBooleanExtra(EXTRA_FROM_WIFI_COMMISSIONING, false) &&
            intent.hasExtra(EXTRA_ACTIVITY_LOG_SESSION_ID)

    private fun logConnectedDeviceHandoffIfNeeded(address: String) {
        intent.getStringExtra(IP_ADDRESS)?.takeIf { it.isNotBlank() }?.let { ip ->
            activityLogRepository.addWifiCommissioningCompleteEntry(address, ip)
        }
    }

    override fun onBluetoothServiceBound() {
        serviceHasBeenSet = true
        beginActivityLogSessionIfNeeded()
        sessionArchived = false
        pendingArchiveEndReason = null
        protocolIdentifiedLogged = false
        gattExitHelper.reset()
        activityLogCoordinator.attachBluetoothService(service)
        connectionAddress?.let { address ->
            if (!isFromWifiCommissioningHandoff()) {
                activityLogRepository.clearLiveLogs(address)
                activityLogRepository.addDemoStartedEntry(address, sessionStartTime)
                activityLogRepository.addConnectedEntry(
                    address,
                    sessionStartTime + CONNECTED_LOG_OFFSET_MS,
                    gatt?.device?.name ?: getString(R.string.unknown),
                )
            } else {
                logConnectedDeviceHandoffIfNeeded(address)
            }
        }
        service?.registerGattCallback(true, gattCallback)
        service?.getActiveConnections()?.let { connDev ->
            if (connDev.isNotEmpty()) {
                val dev = connDev[0].connection.gatt
                if (gatt == null) {
                    gatt = dev
                    Timber.tag(TAG).d("Acquired existing GATT from service. Starting service discovery.")
                    lifecycleScope.launch { gatt?.discoverServices() }
                    if (connectionAddress == null) connectionAddress = gatt?.device?.address
                } else {
                    Timber.tag(TAG).d("Reusing existing GATT. Ensuring services ready.")
                    ensureServicesReady(forceRediscover = gatt?.services.isNullOrEmpty())
                }
            } else {
                Timber.tag(TAG).e("No active connections found.")
                hideInitializationProgress()
            }
        } ?: run {
            Timber.tag(TAG).e("Service is null or has no active connections.")
            hideInitializationProgress()
        }
    }

    private fun logProtocolIdentifiedIfNeeded() {
        val service = gattService ?: return
        val address = connectionAddress ?: return
        if (!protocolIdentifiedLogged) {
            activityLogRepository.addProtocolIdentifiedEntry(address, service)
            protocolIdentifiedLogged = true
        }
    }

    private suspend fun archiveSessionIfNeeded(endReason: String) {
        if (sessionArchived) return
        val sessionId = currentSessionId ?: return
        val address = connectionAddress ?: return
        activityLogRepository.addDemoStoppedEntry(address, demoStoppedDescription())
        val session =
            activityLogRepository.buildArchiveSession(
                id = sessionId,
                demoType = ActivityLogDemoTypes.CONNECTED_DEVICE,
                demoName = resolveArchiveDemoName(),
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

    private fun resolveArchiveDemoName(): String =
        ConnectedLightingLogValueDecoder.formatConnectedDeviceArchiveName(
            this,
            getString(R.string.title_Connected_Lighting),
            gattService,
        )

    private fun demoStoppedDescription(): String {
        val deviceLabel = gatt?.device?.name ?: getString(R.string.title_Connected_Lighting)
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
                closeSmartLockIfNeeded()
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
                    closeSmartLockIfNeeded()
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

    private fun ensureServicesReady(forceRediscover: Boolean = false) {
        val currentGatt = gatt ?: return
        if (forceRediscover || currentGatt.services.isNullOrEmpty()) {
            Timber.tag(TAG).d("Forcing service discovery (force=$forceRediscover, servicesSize=${currentGatt.services?.size ?: 0}).")
            lifecycleScope.launch { currentGatt.discoverServices() }
            return
        }
        if (gattService == null) {
            gattService = getGattService()
            Timber.tag(TAG).d("Resolved lighting GATT service without rediscovery: ${gattService?.name}")
            logProtocolIdentifiedIfNeeded()
        }
        if (gattService != null) {
            hideInitializationProgress()
        }
    }

    private fun disconnectWithModal() {
        runOnUiThread {
            if (!isFinishing && presenter != null) {
                presenter?.showDeviceDisconnectedDialog()
            } else if (!isFinishing && presenter == null) {
                val intent = Intent(this, MainActivity::class.java)
                intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                startActivity(intent)
                finish()
            }
        }
    }

    override fun setLightValue(lightOn: Boolean): Boolean {
        val characteristic = getLightCharacteristic() ?: return false
        characteristic.setValue(if (lightOn) 1 else 0, GattCharacteristic.Light.format, 0)
        activityLogGattRequestLogger.logWriteRequest(connectionAddress, gatt, characteristic)
        return gatt?.writeCharacteristic(characteristic)!!
    }

    override fun setPresenter(presenter: ConnectedLightingPresenter?) {
        this.presenter = presenter
    }

    override fun getLightValue(): Boolean {
        val characteristic = getLightCharacteristic() ?: return false
        activityLogGattRequestLogger.logReadRequest(connectionAddress, gatt, characteristic)
        return gatt?.readCharacteristic(characteristic)!!
    }

    private fun getLightCharacteristic(): BluetoothGattCharacteristic? {
        if (service == null) return null
        if (!service?.isGattConnected(connectionAddress)!!) return null
        gattService = getGattService()
        if (gattService != null) {
            presenter?.let { it.gattService = gattService }
            return gatt?.getService(gattService?.number)?.getCharacteristic(GattCharacteristic.Light.uuid)
        }
        return null
    }

    override fun leaveDemo() {
        if (exitingToDemos || isFinishing) return
        exitingToDemos = true
        lifecycleScope.launch {
            archiveSessionIfNeeded(String.format(END_REASON_DISCONNECT, 0))
            gattExitHelper.releaseGatt()
            closeSmartLockIfNeeded()
            navigateToMainActivityDemos()
        }
    }

    private fun navigateToMainActivityDemos() {
        if (isFinishing) return
        val intent = Intent(this@ConnectedLightingActivity, MainActivity::class.java)
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        startActivity(intent)
        finish()
    }

    private fun getGattService(): GattService? =
        when {
            gatt?.getService(GattService.ProprietaryLightService.number) != null -> GattService.ProprietaryLightService
            gatt?.getService(GattService.ZigbeeLightService.number) != null -> GattService.ZigbeeLightService
            gatt?.getService(GattService.ConnectLightService.number) != null -> GattService.ConnectLightService
            gatt?.getService(GattService.ThreadLightService.number) != null -> GattService.ThreadLightService
            gatt?.getService(GattService.TheDMP.number) != null -> GattService.TheDMP
            gatt?.getService(GattService.TheAmazonSideWalk.number) != null -> GattService.TheAmazonSideWalk
            else -> null
        }

    private fun setupNotificationsForLight(gatt: BluetoothGatt) {
        val lightChar = gatt.getService(gattService!!.number)?.getCharacteristic(GattCharacteristic.Light.uuid)
        activityLogGattRequestLogger.logEnableNotificationsRequest(connectionAddress, gatt, lightChar)
        val success: Boolean =
            BLEUtils.setNotificationForCharacteristic(
                gatt,
                gattService,
                GattCharacteristic.Light,
                Notifications.INDICATE,
            )
        if (!success) {
            Timber.tag(TAG).e("Failed to set Light notifications - this is critical, disconnecting")
            disconnectWithModal()
        } else {
            Timber.tag(TAG).d("Light notifications set up successfully")
        }
    }

    private fun disableLightingIndications(gatt: BluetoothGatt) {
        val service = gattService ?: getGattService() ?: return
        for (characteristic in listOf(
            GattCharacteristic.Light,
            GattCharacteristic.TriggerSource,
            GattCharacteristic.SourceAddress,
        )) {
            BLEUtils.setNotificationForCharacteristic(
                gatt,
                service,
                characteristic,
                Notifications.DISABLED,
            )
        }
    }

    companion object {
        private const val SOURCE_ADDRESS_LENGTH = 8
        const val EXTRA_FROM_WIFI_COMMISSIONING = "extra_from_wifi_commissioning"
        const val EXTRA_ACTIVITY_LOG_SESSION_ID = "extra_activity_log_session_id"
        const val EXTRA_ACTIVITY_LOG_KEY = "extra_activity_log_key"
        const val EXTRA_ACTIVITY_LOG_SESSION_START_TIME = "extra_activity_log_session_start_time"
        const val EXTRA_DEVICE_NAME = "extra_device_name"
        private const val TAG = "ConnectedLightingActivity"
        private const val LIGHT_INIT_MAX_ATTEMPTS_DMP = 2
        private const val LIGHT_INIT_MAX_ATTEMPTS_OTHERS = 1
        private const val END_REASON_DESTROY = "activity_destroyed"
        private const val END_REASON_DISCONNECT = "disconnect_status_%d"
        private const val CONNECTED_LOG_OFFSET_MS = 10L
        private const val DISCOVER_SERVICES_LOG_OFFSET_MS = 20L
    }
}
