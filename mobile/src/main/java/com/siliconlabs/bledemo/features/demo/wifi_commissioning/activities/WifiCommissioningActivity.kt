package com.siliconlabs.bledemo.features.demo.wifi_commissioning.activities

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.ProgressDialog
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.pranavpandey.android.dynamic.toasts.DynamicToast
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.base.activities.BaseDemoActivity
import com.siliconlabs.bledemo.bluetooth.ble.GattCharacteristic
import com.siliconlabs.bledemo.bluetooth.ble.GattService
import com.siliconlabs.bledemo.bluetooth.ble.TimeoutGattCallback
import com.siliconlabs.bledemo.bluetooth.services.BluetoothService
import com.siliconlabs.bledemo.databinding.ActivityWifiCommissioningBinding
import com.siliconlabs.bledemo.databinding.DialogInfoOkCancelBinding
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogDemoTypes
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogGattRequestLogger
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogRepository
import com.siliconlabs.bledemo.features.activity_log.host.ActivityLogCoordinator
import com.siliconlabs.bledemo.features.activity_log.host.ActivityLogHost
import com.siliconlabs.bledemo.features.activity_log.ui.LogFragment
import com.siliconlabs.bledemo.features.demo.awsiot.AWSIOTDemoActivity
import com.siliconlabs.bledemo.features.demo.connected_lighting.activities.ConnectedLightingActivity
import com.siliconlabs.bledemo.features.demo.devkitsensor917.activities.DevKitSensor917Activity
import com.siliconlabs.bledemo.features.demo.devkitsensor917.activities.DevKitSensor917Activity.Companion.IP_ADDRESS
import com.siliconlabs.bledemo.features.demo.smartlock.activities.SmartLockActivity
import com.siliconlabs.bledemo.features.demo.wifi_commissioning.adapters.AccessPointsAdapter
import com.siliconlabs.bledemo.features.demo.wifi_commissioning.models.AccessPoint
import com.siliconlabs.bledemo.features.demo.wifi_commissioning.models.BoardCommand
import com.siliconlabs.bledemo.features.demo.wifi_commissioning.models.SecurityMode
import com.siliconlabs.bledemo.features.demo.wifi_commissioning.models.WifiCommissioningLogValueDecoder
import com.siliconlabs.bledemo.home_screen.activities.MainActivity
import com.siliconlabs.bledemo.utils.AppUtil
import com.siliconlabs.bledemo.utils.Converters
import com.siliconlabs.bledemo.utils.CustomToastManager
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import timber.log.Timber
import java.util.Arrays
import java.util.UUID
import javax.inject.Inject

/**
 * Created by harika on 18-04-2016.
 */
@AndroidEntryPoint
@SuppressLint("MissingPermission")
class WifiCommissioningActivity :
    BaseDemoActivity(),
    ActivityLogHost {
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
    private var handingOffToChildDemo = false
    private var skipDisconnectedToastOnDestroy = false

    private val gattExitHelper by lazy {
        demoGattExitHelper(
            scope = lifecycleScope,
            isExitingOrFinishing = { exitingToDemos || isFinishing },
            onExitToDemos = { onDisconnectedExitToDemos() },
            onPrepareForDisconnect = { disconnectGatt ->
                cancelJoinPolling()
                stopPullRefresh()
                handler.removeCallbacks(pullRefreshTimeoutRunnable)
                handler.removeCallbacks(connectionTimeoutHandler)
                handler.removeCallbacks(disconnectionTimeoutHandler)
                handler.removeCallbacks(timeoutRunnable)
                characteristicNotification?.let { notifyChar ->
                    disconnectGatt.setCharacteristicNotification(notifyChar, false)
                    notifyChar.getDescriptor(UUID.fromString(clientCharacteristicConfig))?.let { descriptor ->
                        descriptor.value = BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
                        disconnectGatt.writeDescriptor(descriptor)
                    }
                }
            },
        )
    }

    private lateinit var _binding: ActivityWifiCommissioningBinding
    private var progressDialog: ProgressDialog? = null
    private var disconnectProgressDialog: ProgressDialog? = null

    private var accessPointsAdapter: AccessPointsAdapter? = null
    private val accessPoints = ArrayList<AccessPoint>()
    private var isItemClicked = false
    private var clickedAccessPoint: AccessPoint? = null
    private var connectedAccessPoint: AccessPoint? = null

    private var characteristicWrite: BluetoothGattCharacteristic? = null
    private var characteristicRead: BluetoothGattCharacteristic? = null
    private var characteristicNotification: BluetoothGattCharacteristic? = null
    private val clientCharacteristicConfig = "00002902-0000-1000-8000-00805f9b34fb"

    private val unprintableCharsRegex = Regex("[\\x00-\\x1F]")

    private var sendCommand: BoardCommand.Send = BoardCommand.Send.UNKNOWN
    private var readCommand: BoardCommand.Response = BoardCommand.Response.UNKNOWN

    private val sleepForWrite: Long = 500
    private val sleepForRead: Long = 500
    private lateinit var sharedPref: SharedPreferences

    var connectType = BluetoothService.GattConnectType.WIFI_COMMISSIONING
    private val timeout = 75000L

    private val handler = Handler(Looper.getMainLooper())
    private var isPullRefreshScan = false
    private var isJoinPolling = false

    private val pullRefreshTimeoutRunnable =
        Runnable {
            isPullRefreshScan = false
            _binding.swipeRefreshContainer.isRefreshing = false
        }

    private val timeoutRunnable =
        Runnable {
            showToastOnUi("Timeout Expired")
            lifecycleScope.launch {
                delay(5000)
                finish() // Exit the screen
            }
        }

    private val joinPollingTimeoutHandler =
        Runnable {
            if (!isJoinPolling) return@Runnable
            isJoinPolling = false
            dismissProgressDialog()
            connectionAddress?.let { address ->
                activityLogRepository.addWifiReadPollingStoppedEntry(
                    address,
                    getString(R.string.activity_log_wifi_join_failed),
                )
            }
            handleAccessPointConnectionFailure()
        }

    private val hideAccessPointConnectionErrorBannerHandler =
        Runnable {
            hideAccessPointConnectionErrorBanner()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sharedPref = this.getSharedPreferences("WIFI_Comm_Pref", Context.MODE_PRIVATE)
        _binding = ActivityWifiCommissioningBinding.inflate(layoutInflater)
        setContentView(_binding.root)
        prepareToolBar()
        setupBackNavigation()
        connectType =
            ((intent?.getSerializableExtra("connectType") as? BluetoothService.GattConnectType)!!)
        setupRecyclerView()
        setupSwipeRefreshLayout()
        setupUiListeners()
        findViewById<View>(R.id.showLogs).setOnClickListener { showActivityLog() }
        refreshLogsButtonVisibility()
    }

    private fun prepareToolBar() {
        AppUtil.setEdgeToEdge(window, this)
        setSupportActionBar(_binding.toolbar)
        _binding.toolbar.popupTheme = androidx.appcompat.R.style.ThemeOverlay_AppCompat_Light
        val actionBar = supportActionBar
        if (actionBar != null) {
            actionBar.setHomeAsUpIndicator(R.drawable.matter_back)
            actionBar.setDisplayHomeAsUpEnabled(true)
            actionBar.title = this.getString(R.string.wifi_commissioning_label)
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (isLogVisible) {
                        activityLogCoordinator.hideLogFragment(
                            this@WifiCommissioningActivity,
                            _binding.logFragmentContainer,
                            this@WifiCommissioningActivity,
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

    private fun showActivityLog() {
        activityLogCoordinator.showLogFragment(
            activity = this,
            containerId = R.id.log_fragment_container,
            containerView = _binding.logFragmentContainer,
            deviceAddress = connectionAddress,
            host = this,
        )
    }

    override fun onLogFragmentShown() {
        isLogVisible = true
        _binding.demoContentContainer.visibility = View.GONE
        _binding.logFragmentContainer.visibility = View.VISIBLE
        supportActionBar?.title = getString(R.string.wifi_commissioning_label)
        refreshLogsButtonVisibility()
    }

    override fun onLogFragmentHidden() {
        isLogVisible = false
        _binding.logFragmentContainer.visibility = View.GONE
        _binding.demoContentContainer.visibility = View.VISIBLE
        supportActionBar?.title = getString(R.string.wifi_commissioning_label)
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
            activityLogRepository.addGattDiscoverServicesRequestEntry(
                address,
                now + DISCOVER_SERVICES_LOG_OFFSET_MS,
            )
        } else {
            activityLogRepository.addWifiCommissioningDisconnectedEntry(address)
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

    private suspend fun archiveSessionIfNeeded(endReason: String) {
        if (sessionArchived) return
        val sessionId = currentSessionId ?: return
        val address = connectionAddress ?: return
        activityLogRepository.addDemoStoppedEntry(address, demoStoppedDescription())
        val session =
            activityLogRepository.buildArchiveSession(
                id = sessionId,
                demoType = ActivityLogDemoTypes.WIFI_COMMISSIONING,
                demoName = getString(R.string.wifi_commissioning_label),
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
        val deviceLabel = gatt?.device?.name ?: getString(R.string.wifi_commissioning_label)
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
                androidx.appcompat.app.AlertDialog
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
        gattExitHelper.reset()
        activityLogCoordinator.attachBluetoothService(service)
        connectionAddress?.let { address ->
            activityLogRepository.clearLiveLogs(address)
            WifiCommissioningLogValueDecoder.setSelectedNetwork(address, null)
            activityLogRepository.addDemoStartedEntry(address, sessionStartTime)
            activityLogRepository.addConnectedEntry(
                address,
                sessionStartTime + CONNECTED_LOG_OFFSET_MS,
                gatt?.device?.name ?: getString(R.string.unknown),
            )
            activityLogRepository.addGattDiscoverServicesRequestEntry(
                address,
                sessionStartTime + DISCOVER_SERVICES_LOG_OFFSET_MS,
            )
        }
        service?.registerGattCallback(mBluetoothGattCallback)
        gatt?.discoverServices()
        showProgressDialogWithTimeout(getString(R.string.ble_detail_device_connection))
    }

    private fun setupRecyclerView() {
        accessPointsAdapter =
            AccessPointsAdapter(
                accessPoints,
                object : AccessPointsAdapter.OnItemClickListener {
                    override fun onItemClick(
                        itemView: View?,
                        position: Int,
                    ) {
                        onAccessPointClicked(position)
                    }
                },
            )
        _binding.wifiAccessPtsList.apply {
            adapter = accessPointsAdapter
            layoutManager = LinearLayoutManager(context)
        }
    }

    private fun setupSwipeRefreshLayout() {
        _binding.swipeRefreshContainer.setOnRefreshListener { refreshAccessPointsFromPull() }
        _binding.swipeRefreshContainer.setColorSchemeColors(
            ContextCompat.getColor(this, android.R.color.holo_red_dark),
            ContextCompat.getColor(this, android.R.color.holo_orange_dark),
            ContextCompat.getColor(this, android.R.color.holo_orange_light),
            ContextCompat.getColor(this, android.R.color.holo_red_light),
        )
    }

    private fun refreshAccessPointsFromPull() {
        if (connectedAccessPoint != null) {
            stopPullRefresh()
            return
        }
        if (gatt == null || characteristicWrite == null) {
            stopPullRefresh()
            showToastOnUi(getString(R.string.ble_detail_device_connection))
            return
        }
        isPullRefreshScan = true
        clickedAccessPoint = null
        accessPoints.clear()
        runOnUiThread { accessPointsAdapter?.notifyDataSetChanged() }
        handler.removeCallbacks(pullRefreshTimeoutRunnable)
        writeCommand(BoardCommand.Send.SCAN)
        handler.postDelayed(pullRefreshTimeoutRunnable, PULL_REFRESH_SCAN_TIMEOUT_MS)
    }

    private fun stopPullRefresh() {
        isPullRefreshScan = false
        handler.removeCallbacks(pullRefreshTimeoutRunnable)
        runOnUiThread { _binding.swipeRefreshContainer.isRefreshing = false }
    }

    private fun setupUiListeners() {
        _binding.disconnectBtn.setOnClickListener { showDisconnectionDialog() }
    }

    private fun showProgressDialog(message: String) {
        runOnUiThread {
            progressDialog?.dismiss()
            progressDialog =
                ProgressDialog.show(this, getString(R.string.empty_description), message)
            applyProgressDialogMessageStyle(progressDialog)
        }
    }

    private fun showDisconnectProgressDialog(message: String) {
        runOnUiThread {
            disconnectProgressDialog?.dismiss()
            disconnectProgressDialog =
                ProgressDialog.show(this, getString(R.string.empty_description), message)
            applyProgressDialogMessageStyle(disconnectProgressDialog)
            handler.postDelayed(disconnectionTimeoutHandler, timeout)
        }
    }

    private fun showProgressDialogWithTimeout(message: String) {
        runOnUiThread {
            progressDialog?.dismiss()
            progressDialog =
                ProgressDialog.show(this, getString(R.string.empty_description), message)
            applyProgressDialogMessageStyle(progressDialog)
            handler.postDelayed(connectionTimeoutHandler, timeout)
        }
    }

    private val connectionTimeoutHandler =
        Runnable {

            lifecycleScope.launch {

                if (progressDialog?.isShowing == true) {
                    progressDialog?.dismiss()
                    progressDialog = null
                    DynamicToast
                        .make(this@WifiCommissioningActivity, "Timeout Expired", 3000)
                        .show()
                    finish()
                }
            }
        }

    private val disconnectionTimeoutHandler =
        Runnable {

            lifecycleScope.launch {

                if (disconnectProgressDialog?.isShowing == true) {
                    disconnectProgressDialog?.dismiss()
                    disconnectProgressDialog = null
                    DynamicToast
                        .make(this@WifiCommissioningActivity, "Timeout Expired", 3000)
                        .show()
                    finish()
                }
            }
        }

    private fun dismissProgressDialog() {
        runOnUiThread { progressDialog?.dismiss() }
    }

    private fun dismissDisconnectProgressDialog() {
        handler.removeCallbacks(disconnectionTimeoutHandler)
        runOnUiThread { disconnectProgressDialog?.dismiss() }
    }

    private fun applyProgressDialogMessageStyle(dialog: ProgressDialog?) {
        val d = dialog ?: return
        val applyStyle: () -> Unit = {
            d.findViewById<TextView>(android.R.id.message)?.apply {
                ResourcesCompat
                    .getFont(this@WifiCommissioningActivity, R.font.stolzl_regular)
                    ?.let { tf ->
                        typeface = tf
                    }
                setTextColor(
                    ContextCompat.getColor(
                        this@WifiCommissioningActivity,
                        R.color.wifi_commissioning_progress_message,
                    ),
                )
            }
            Unit
        }
        d.window?.decorView?.post(applyStyle) ?: applyStyle()
    }

    private fun onAccessPointClicked(position: Int) {
        isItemClicked = true
        hideAccessPointConnectionErrorBanner()
        clickedAccessPoint = accessPointsAdapter?.getItem(position)
        clickedAccessPoint?.let { accessPoint ->
            connectionAddress?.let { address ->
                activityLogRepository.addWifiNetworkSelectedEntry(
                    address,
                    accessPoint.name,
                    WifiCommissioningLogValueDecoder.securityModeLabel(accessPoint.securityMode),
                )
                WifiCommissioningLogValueDecoder.setSelectedNetwork(address, accessPoint.name)
            }
        }
        showProgressDialog(getString(R.string.check_for_status))
        writeCommand(BoardCommand.Send.CHECK_CONNECTION)
    }

    private fun showToastOnUi(message: String) {
        runOnUiThread {
            CustomToastManager.show(
                this@WifiCommissioningActivity,
                message,
                5000,
            )
        }
    }

    private fun didAttemptSecuredJoin(): Boolean {
        val accessPoint = clickedAccessPoint ?: return false
        return accessPoint.securityMode.requiresPassword() &&
            !accessPoint.password.isNullOrEmpty()
    }

    private fun showAccessPointConnectionErrorBanner() {
        runOnUiThread {
            handler.removeCallbacks(hideAccessPointConnectionErrorBannerHandler)
            _binding.apConnectionErrorBanner.visibility = View.VISIBLE
            handler.postDelayed(
                hideAccessPointConnectionErrorBannerHandler,
                ACCESS_POINT_ERROR_BANNER_DURATION_MS,
            )
        }
    }

    private fun hideAccessPointConnectionErrorBanner() {
        runOnUiThread {
            handler.removeCallbacks(hideAccessPointConnectionErrorBannerHandler)
            _binding.apConnectionErrorBanner.visibility = View.GONE
        }
    }

    private fun handleAccessPointConnectionFailure() {
        cancelJoinPolling()
        if (didAttemptSecuredJoin()) {
            showAccessPointConnectionErrorBanner()
        } else {
            showToastOnUi(getString(R.string.ap_connect_fail))
        }
    }

    fun onAccessPointScanned(accessPoint: AccessPoint) {
        if (!isPullRefreshScan) {
            dismissProgressDialog()
        }
        accessPoints.add(accessPoint)
        runOnUiThread { accessPointsAdapter?.notifyDataSetChanged() }
    }

    fun onAccessPointConnection(isSuccessful: Boolean) {
        handler.removeCallbacks(connectionTimeoutHandler)
        dismissProgressDialog()
        if (isSuccessful) {
            hideAccessPointConnectionErrorBanner()
            println("DMP Connect Type : $connectType")
            when (connectType) {
                BluetoothService.GattConnectType.WIFI_COMMISSIONING -> {
                    showToastOnUi(getString(R.string.ap_connect))
                    connectedAccessPoint = clickedAccessPoint
                    connectedAccessPoint?.status = true
                    runOnUiThread { accessPointsAdapter?.notifyDataSetChanged() }
                }

                BluetoothService.GattConnectType.DEV_KIT_SENSOR -> {
                    showToastOnUi(getString(R.string.ap_connect))
                    connectedAccessPoint = clickedAccessPoint
                    connectedAccessPoint?.status = true
                    storeInfo(clickedAccessPoint!!.ipAddress!!)
                    println("BLE_PROV ipAddress:${clickedAccessPoint!!.ipAddress}")
                    launchDevKitSensorDemo(clickedAccessPoint!!.ipAddress!!)
                }

                BluetoothService.GattConnectType.AWS_DEMO -> {
                    showToastOnUi(getString(R.string.ap_connect))
                    connectedAccessPoint = clickedAccessPoint
                    connectedAccessPoint?.status = true
                    runOnUiThread { accessPointsAdapter?.notifyDataSetChanged() }
                    Handler(Looper.getMainLooper()).postDelayed({
                        launchAwsIotDemo(clickedAccessPoint!!.ipAddress!!)
                    }, 5000)
                }

                BluetoothService.GattConnectType.SMART_LOCK -> {
                    showToastOnUi(getString(R.string.ap_connect))
                    connectedAccessPoint = clickedAccessPoint
                    connectedAccessPoint?.status = true
                    storeInfo(clickedAccessPoint!!.ipAddress!!)
                    println("BLE_PROV ipAddress:${clickedAccessPoint!!.ipAddress}")
                    launchSmartLockDemo(clickedAccessPoint!!.ipAddress!!)
                }

                BluetoothService.GattConnectType.LIGHT -> {
                    showToastOnUi(getString(R.string.ap_connect))
                    connectedAccessPoint = clickedAccessPoint
                    connectedAccessPoint?.status = true
                    storeInfo(clickedAccessPoint!!.ipAddress!!)
                    println("DMP BLE_PROV ipAddress:${clickedAccessPoint!!.ipAddress}")
                    launchConnectedLightingDemo(clickedAccessPoint!!.ipAddress!!)
                }

                else -> {
                    null
                }
            }
        } else {
            handleAccessPointConnectionFailure()
        }
    }

    fun onAccessPointDisconnection(isSuccessful: Boolean) {
        dismissDisconnectProgressDialog()
        if (isSuccessful) {
            showToastOnUi(getString(R.string.ap_disconnect_success))
            when (connectType) {
                BluetoothService.GattConnectType.WIFI_COMMISSIONING -> {
                    handler.removeCallbacks(timeoutRunnable)
                    connectedAccessPoint = null
                    scanForAccessPoints()
                    toggleMainView(isAccessPointConnected = false)
                }

                BluetoothService.GattConnectType.DEV_KIT_SENSOR -> {
                    connectedAccessPoint = null
                    scanForAccessPoints()
                    toggleMainView(isAccessPointConnected = false)
                    showToastOnUi(getString(R.string.ap_disconnect_success))
                }

                BluetoothService.GattConnectType.AWS_DEMO -> {
                    connectedAccessPoint = null
                    scanForAccessPoints()
                    toggleMainView(isAccessPointConnected = false)
                    showToastOnUi(getString(R.string.ap_disconnect_success))
                }

                BluetoothService.GattConnectType.SMART_LOCK -> {
                    connectedAccessPoint = null
                    scanForAccessPoints()
                    toggleMainView(isAccessPointConnected = false)
                    showToastOnUi(getString(R.string.ap_disconnect_success))
                }

                BluetoothService.GattConnectType.LIGHT -> {
                    connectedAccessPoint = null
                    scanForAccessPoints()
                    toggleMainView(isAccessPointConnected = false)
                    showToastOnUi(getString(R.string.ap_disconnect_success))
                }

                else -> {
                    null
                }
            }
            handler.removeCallbacks(timeoutRunnable) // Remove timeout callback if success
        } else {
            showToastOnUi(getString(R.string.ap_disconnect_fail))
        }
    }

    fun isAccessPointConnected(isConnected: Boolean) {
        dismissProgressDialog()
        if (isConnected) {
            when (connectType) {
                BluetoothService.GattConnectType.WIFI_COMMISSIONING -> {
                    if (isItemClicked) { // Board already connected when clicking on item
                        showDisconnectionDialog()
                    } else { // Board connected when entering the app
                        toggleMainView(isAccessPointConnected = true)
                    }
                }

                BluetoothService.GattConnectType.DEV_KIT_SENSOR -> {
                    getInfo()?.takeIf { it.isNotBlank() }?.let { ip ->
                        launchDevKitSensorDemo(ip)
                    }
                }

                BluetoothService.GattConnectType.AWS_DEMO -> {
                    getInfo()?.takeIf { it.isNotBlank() }?.let { ip ->
                        launchAwsIotDemo(ip)
                    }
                }

                BluetoothService.GattConnectType.SMART_LOCK -> {
                    getInfo()?.takeIf { it.isNotBlank() }?.let { ip ->
                        launchSmartLockDemo(ip)
                    }
                }

                BluetoothService.GattConnectType.LIGHT -> {
                    getInfo()?.takeIf { it.isNotBlank() }?.let { ip ->
                        launchConnectedLightingDemo(ip)
                    }
                }

                else -> {
                    null
                }
            }
        } else {
            clickedAccessPoint?.let {
                // No board connected when clicking on item
                if (it.securityMode != SecurityMode.OPEN) {
                    connectionAddress?.let { address ->
                        activityLogRepository.addWifiPasswordRequestedEntry(address, it.name)
                    }
                    showPasswordDialog()
                } else {
                    it.password = getString(R.string.empty_description)
                    writeCommand(BoardCommand.Send.SSID, it.name)
                    showProgressDialog(getString(R.string.config_AP))
                }
            } ?: scanForAccessPoints() // No board connected when entering the app
        }
    }

    fun onFirmwareVersionReceived(firmwareVersion: String) {
        runOnUiThread { _binding.firmwareVersionTv.text = firmwareVersion }
        writeCommand(BoardCommand.Send.CHECK_CONNECTION)
    }

    private fun toggleMainView(isAccessPointConnected: Boolean) {
        runOnUiThread {
            _binding.apConnectedLayout.visibility =
                if (isAccessPointConnected) View.VISIBLE else View.GONE
            _binding.swipeRefreshContainer.visibility =
                if (isAccessPointConnected) View.GONE else View.VISIBLE
            if (isAccessPointConnected) {
                stopPullRefresh()
            }
        }
    }

    private fun showDisconnectionDialog() {
        val dialogMessage =
            if (connectedAccessPoint?.name == clickedAccessPoint?.name) {
                getString(R.string.disconnect_title)
            } else {
                getString(R.string.another_ap_connected)
            }

        AlertDialog.Builder(this).apply {
            setCancelable(false)
            setMessage(dialogMessage)
            setPositiveButton(getString(R.string.yes)) { dialog: DialogInterface, _: Int ->
                // showProgressDialog(getString(R.string.disconnect_ap))
                showDisconnectProgressDialog(getString(R.string.disconnect_ap))
                if (connectType == BluetoothService.GattConnectType.AWS_DEMO ||
                    connectType == BluetoothService.GattConnectType.SMART_LOCK || connectType == BluetoothService.GattConnectType.LIGHT
                ) {
                    handler.postDelayed(timeoutRunnable, timeout) // Schedule timeout
                    // handler.postDelayed({
                    writeCommand(BoardCommand.Send.DISCONNECTION)
                    dialog.cancel()
                    /*if (!isFinishing) {
                        showTimeOutMessageAndFinish()
                    }*/
                    // }, twentySeconds)
                } else {
                    writeCommand(BoardCommand.Send.DISCONNECTION)
                    dialog.cancel()
                }
            }
            setNegativeButton(getString(R.string.no)) { dialog: DialogInterface, _: Int ->
                isItemClicked = false
                dialog.cancel()
            }
            runOnUiThread {
                create()
                show()
            }
        }
    }

    private fun showPasswordDialog() {
        val dialogView = layoutInflater.inflate(R.layout.secured_ap_connect_dialog, null)
        val password = dialogView.findViewById<EditText>(R.id.password_et)
        // functionality for Hide and Un-hide the password
        password.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_UP) {
                // Check if the touch is on the drawable end (right side)
                val drawableEnd = password.compoundDrawablesRelative[2]
                if (drawableEnd != null && event.rawX >= (password.right - drawableEnd.bounds.width())) {
                    // Toggle password visibility
                    val isPasswordVisible = password.inputType == InputType.TYPE_CLASS_TEXT
                    if (isPasswordVisible) {
                        password.inputType =
                            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                        password.setCompoundDrawablesRelativeWithIntrinsicBounds(
                            0,
                            0,
                            R.drawable.visibility_off,
                            0,
                        )
                    } else {
                        password.inputType = InputType.TYPE_CLASS_TEXT
                        password.setCompoundDrawablesRelativeWithIntrinsicBounds(
                            0,
                            0,
                            R.drawable.baseline_remove_red_eye_24,
                            0,
                        )
                    }
                    // Move cursor to end after changing input type
                    password.setSelection(password.text.length)
                    true
                } else {
                    false
                }
            } else {
                false
            }
        }
        AlertDialog.Builder(this).apply {
            setView(dialogView)
            setTitle(clickedAccessPoint?.name)
            setPositiveButton(getString(R.string.connect_btn_txt)) { dialog: DialogInterface?, _: Int ->
                if (password.text.toString().isNotEmpty()) {
                    dialog?.dismiss()
                    showProgressDialog(getString(R.string.config_AP))
                    clickedAccessPoint?.let {
                        connectionAddress?.let { address ->
                            activityLogRepository.addWifiPasswordSubmittedEntry(
                                address,
                                it.name,
                                password.text.length,
                            )
                        }
                        it.password = password.text.toString()
                        writeCommand(BoardCommand.Send.SSID, it.name)
                    }
                } else {
                    showToastOnUi(getString(R.string.invalid_password))
                    dialog?.dismiss()
                }
            }
            setNegativeButton(getString(R.string.button_cancel)) { dialog: DialogInterface?, _: Int ->
                dialog?.dismiss()
            }
            runOnUiThread {
                create()
                show()
            }
        }
    }

    private fun scanForAccessPoints() {
        stopPullRefresh()
        hideAccessPointConnectionErrorBanner()
        clickedAccessPoint = null
        accessPoints.clear()
        runOnUiThread { accessPointsAdapter?.notifyDataSetChanged() }
        // showProgressDialog(getString(R.string.scanning_for_access_points))
        showProgressDialogWithTimeout(getString(R.string.scanning_for_access_points))
        // handlePopup(this,getString(R.string.scanning_for_access_points))
        writeCommand(BoardCommand.Send.SCAN)
    }

    private val mBluetoothGattCallback: TimeoutGattCallback =
        object : TimeoutGattCallback() {
            override fun onConnectionStateChange(
                gatt: BluetoothGatt,
                status: Int,
                newState: Int,
            ) {
                Timber.d("onConnectionStateChange; status = $status, newState = $newState")
                if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    Timber.e("onConnectionStateChange; status = $status, newState = $newState")
                    onDemoDisconnected(status)
                }
            }

            override fun onServicesDiscovered(
                gatt: BluetoothGatt,
                status: Int,
            ) {
                Timber.d("onServicesDiscovered; status = $status")
                gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                gatt.getService(GattService.WifiCommissioningService.number)?.let {
                    characteristicWrite =
                        it.getCharacteristic(GattCharacteristic.WifiCommissioningWrite.uuid)
                    characteristicRead =
                        it.getCharacteristic(GattCharacteristic.WifiCommissioningRead.uuid)
                    characteristicNotification =
                        it.getCharacteristic(GattCharacteristic.WifiCommissioningNotify.uuid)
                }

                if (gatt.setCharacteristicNotification(characteristicNotification, true)) {
                    Timber.d("Notifications enabled for ${characteristicNotification?.uuid}")
                    characteristicNotification?.let { logEnableNotificationsRequest(it) }
                    characteristicNotification
                        ?.getDescriptor(UUID.fromString(clientCharacteristicConfig))
                        ?.let {
                            it.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                            gatt.writeDescriptor(it)
                        }
                }

                writeCommand(BoardCommand.Send.GET_FIRMWARE_VERSION)
            }

            override fun onCharacteristicWrite(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                Timber.d("onCharacteristicWrite; characteristic = ${characteristic.uuid}, sendCommand = $sendCommand, status = $status")
                Timber.d("Raw data = ${Arrays.toString(characteristic.value)}")
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    when (sendCommand) {
                        BoardCommand.Send.SSID -> {
                            writeCommand(
                                BoardCommand.Send.SECURITY_TYPE,
                                clickedAccessPoint?.securityMode?.value?.toString()!!,
                            )
                        }

                        BoardCommand.Send.DISCONNECTION -> {
                            readOperation(WifiCommissioningLogValueDecoder.ReadContext.SINGLE_AFTER_WRITE)
                        }

                        BoardCommand.Send.SECURITY_TYPE -> {
                            if (clickedAccessPoint?.password!!.isNotEmpty()) {
                                writeCommand(BoardCommand.Send.PASSWORD, clickedAccessPoint?.password!!)
                            } else {
                                sendCommand = BoardCommand.Send.SSID
                                startJoinPolling()
                                readOperation(WifiCommissioningLogValueDecoder.ReadContext.POLLING_JOIN)
                            }
                        }

                        BoardCommand.Send.PASSWORD -> {
                            sendCommand = BoardCommand.Send.SSID
                            startJoinPolling()
                            readOperation(WifiCommissioningLogValueDecoder.ReadContext.POLLING_JOIN)
                        }

                        BoardCommand.Send.CHECK_CONNECTION -> {
                            sendCommand = BoardCommand.Send.CHECK_CONNECTION
                            readOperation(WifiCommissioningLogValueDecoder.ReadContext.SINGLE_AFTER_WRITE)
                        }

                        BoardCommand.Send.GET_FIRMWARE_VERSION -> {
                            sendCommand = BoardCommand.Send.GET_FIRMWARE_VERSION
                            readOperation(WifiCommissioningLogValueDecoder.ReadContext.SINGLE_AFTER_WRITE)
                        }

                        else -> {}
                    }
                }
            }

            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                Timber.d("onCharacteristicRead; characteristic = ${characteristic.uuid}, readCommand = $readCommand, status = $status")
                Timber.d("Raw data = ${Arrays.toString(characteristic.value)}")
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    readCommand =
                        BoardCommand.Response.fromInt(
                            characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 0),
                        )
                    val statusBit =
                        characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 1)

                    if (readCommand.value != sendCommand.value) {
                        readOperation(WifiCommissioningLogValueDecoder.ReadContext.SINGLE_AFTER_WRITE)
                    } else {
                        when (readCommand) {
                            BoardCommand.Response.CONNECTION -> {
                                if (statusBit == 1) {
                                    clickedAccessPoint?.macAddress =
                                        convertMacAddressToString(
                                            characteristic.value.copyOfRange(
                                                3,
                                                9,
                                            ),
                                        )
                                    clickedAccessPoint?.ipAddress =
                                        convertIpAddressToString(
                                            characteristic.value.copyOfRange(
                                                10,
                                                14,
                                            ),
                                        )
                                    completeJoinPolling()
                                    onAccessPointConnection(true)
                                } else if (isJoinPolling) {
                                    readOperation(WifiCommissioningLogValueDecoder.ReadContext.POLLING_JOIN)
                                } else {
                                    onAccessPointConnection(false)
                                }
                            }

                            BoardCommand.Response.DISCONNECTION -> {
                                onAccessPointDisconnection(statusBit == 1)
                            }

                            BoardCommand.Response.CHECK_CONNECTION -> {
                                isAccessPointConnected(statusBit == 1)
                            }

                            BoardCommand.Response.FIRMWARE_VERSION -> {
                                val bytes: ByteArray = characteristic.value
                                if (statusBit > 0) {
                                    val firmareVersionString =
                                        buildString {
                                            for ((index, byte) in bytes
                                                .sliceArray(FIRMWARE_BYTE_START_INDEX until FIRMWARE_BYTE_END_INDEX)
                                                .withIndex()) {
                                                if (index < 2) {
                                                    append(
                                                        byte
                                                            .toUByte()
                                                            .toString(RADIX_HEX)
                                                            .padStart(PADDING_LENGTH, '0'),
                                                    ) // Convert byte to hexadecimal string
                                                } else if (index != 7) {
                                                    append(".${byte.toUByte()}") // Append byte value with a dot separator
                                                }
                                            }
                                        }
                                    onFirmwareVersionReceived(firmareVersionString)
                                }
                            }

                            BoardCommand.Response.UNKNOWN -> {
                                if (sendCommand != BoardCommand.Send.SSID) {
                                    readOperation(WifiCommissioningLogValueDecoder.ReadContext.SINGLE_AFTER_WRITE)
                                }
                            }
                        }
                    }
                }
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
            ) {
                Timber.d("onCharacteristicChanged; characteristic = ${characteristic.uuid}")
                Timber.d("Raw data = ${Arrays.toString(characteristic.value)}")

                if (characteristic.uuid == GattCharacteristic.WifiCommissioningNotify.uuid) {
                    // Scanned access point info.
                    val rawName = characteristic.getStringValue(2)
                    val rawSecurityMode =
                        characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 0)
                    Timber.d("Raw access point name = $rawName")

                    onAccessPointScanned(
                        AccessPoint(
                            name = rawName.replace(unprintableCharsRegex, ""),
                            securityMode = SecurityMode.fromInt(rawSecurityMode),
                        ),
                    )
                }
            }
        }

    private fun writeCommand(command: BoardCommand.Send) {
        sendCommand = command
        if (command == BoardCommand.Send.SCAN) {
            connectionAddress?.let { activityLogRepository.addWifiScanStartedEntry(it) }
        }
        writeUntilSuccess(sendCommand.value.toString())
    }

    private fun writeCommand(
        command: BoardCommand.Send,
        additionalData: String,
    ) {
        sendCommand = command

        val stringToWrite =
            StringBuilder()
                .apply {
                    append(sendCommand.value)
                    if (additionalData.length < 10) append('0')
                    append(additionalData.length)
                    append(additionalData)
                }.toString()

        writeUntilSuccess(stringToWrite)
    }

    private fun writeUntilSuccess(dataToWrite: String) {
        Thread {
            var writeStatus = false
            while (!writeStatus) {
                writeStatus = writeToCharacteristic(gatt, characteristicWrite, dataToWrite)
                Thread.sleep(sleepForWrite)
            }
            Timber.d("Command $sendCommand written successfully")
        }.start()
    }

    private fun writeToCharacteristic(
        gatt: BluetoothGatt?,
        characteristic: BluetoothGattCharacteristic?,
        data: String,
    ): Boolean {
        return if (gatt != null && characteristic != null) {
            Timber.d("Data to write = $data")
            if (data.length > 100) {
                Timber.d("Attempt to write to characteristic with more then 64 bytes")
                return false
            }
            characteristic.setValue(data)
            activityLogGattRequestLogger.logWriteRequest(connectionAddress, gatt, characteristic)
            gatt.writeCharacteristic(characteristic)
        } else {
            Timber.d("Fail to write: null references")
            false
        }
    }

    private fun startJoinPolling() {
        if (isJoinPolling) return
        isJoinPolling = true
        handler.removeCallbacks(joinPollingTimeoutHandler)
        handler.postDelayed(joinPollingTimeoutHandler, JOIN_POLLING_TIMEOUT_MS)
        connectionAddress?.let { activityLogRepository.addWifiReadPollingStartedEntry(it) }
    }

    private fun completeJoinPolling() {
        if (!isJoinPolling) return
        handler.removeCallbacks(joinPollingTimeoutHandler)
        isJoinPolling = false
        connectionAddress?.let { address ->
            clickedAccessPoint?.name?.let { network ->
                activityLogRepository.addWifiNetworkConnectedEntry(address, network)
            }
            activityLogRepository.addWifiReadPollingStoppedEntry(
                address,
                getString(R.string.activity_log_wifi_join_succeeded),
            )
        }
    }

    private fun cancelJoinPolling() {
        handler.removeCallbacks(joinPollingTimeoutHandler)
        isJoinPolling = false
    }

    private fun readOperation(
        readContext: WifiCommissioningLogValueDecoder.ReadContext =
            WifiCommissioningLogValueDecoder.ReadContext.SINGLE_AFTER_WRITE,
    ) {
        Thread {
            characteristicRead?.let { characteristic ->
                WifiCommissioningLogValueDecoder.setReadContext(connectionAddress, readContext)
                activityLogGattRequestLogger.logReadRequest(connectionAddress, gatt, characteristic)
            }
            gatt?.readCharacteristic(characteristicRead)
            Thread.sleep(sleepForRead)
        }.start()
    }

    private fun logEnableNotificationsRequest(characteristic: BluetoothGattCharacteristic) {
        activityLogGattRequestLogger.logEnableNotificationsRequest(connectionAddress, gatt, characteristic)
    }

    private fun convertMacAddressToString(rawData: ByteArray): String =
        StringBuilder()
            .apply {
                rawData.forEachIndexed { index, byte ->
                    val hexValue = Integer.toHexString(Converters.getIntFromTwosComplement(byte))

                    append(hexValue)
                    if (hexValue.length == 1) insert(length - 1, '0')
                    if (index != rawData.size - 1) append(':')
                }
            }.toString()

    private fun convertIpAddressToString(rawData: ByteArray): String =
        StringBuilder()
            .apply {
                rawData.forEachIndexed { index, byte ->
                    append(Converters.getIntFromTwosComplement(byte))
                    if (index != rawData.size - 1) append('.')
                }
            }.toString()

    private fun isNetworkAvailable(context: Context?): Boolean {
        if (context == null) return false
        val connectivityManager =
            context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val capabilities =
                connectivityManager.getNetworkCapabilities(connectivityManager.activeNetwork)
            if (capabilities != null) {
                when {
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> {
                        return true
                    }
                }
            }
        } else {
            val activeNetworkInfo = connectivityManager.activeNetworkInfo
            if (activeNetworkInfo != null && activeNetworkInfo.isConnected) {
                return true
            }
        }
        return false
    }

    override fun onDestroy() {
        gattExitHelper.releaseGatt()
        if (!sessionArchived && !handingOffToChildDemo) {
            runBlocking {
                archiveSessionIfNeeded(END_REASON_DESTROY)
            }
        }
        super.onDestroy()
        progressDialog?.dismiss()
        handler.removeCallbacks(pullRefreshTimeoutRunnable)
        handler.removeCallbacks(timeoutRunnable)
        handler.removeCallbacks(disconnectionTimeoutHandler)
        handler.removeCallbacksAndMessages(null)
    }

    override fun shouldShowDeviceDisconnectedToast(): Boolean = !skipDisconnectedToastOnDestroy

    private fun storeInfo(info: String) {
        val ipInfo = sharedPref.edit()
        ipInfo.putString("ipaddress", info)
        ipInfo.apply()
    }

    private fun getInfo(): String? = sharedPref.getString("ipaddress", "")

    private fun launchAwsIotDemo(ipAddress: String) {
        handingOffToChildDemo = true
        storeInfo(ipAddress)
        println("BLE_PROV ipAddress:$ipAddress")
        activityLauncher.launch(buildAwsIotIntent(ipAddress))
    }

    private fun launchSmartLockDemo(ipAddress: String) {
        handingOffToChildDemo = true
        storeInfo(ipAddress)
        println("BLE_PROV ipAddress:$ipAddress")
        activityLauncher.launch(buildSmartLockIntent(ipAddress))
    }

    private fun launchConnectedLightingDemo(ipAddress: String) {
        handingOffToChildDemo = true
        storeInfo(ipAddress)
        println("BLE_PROV ipAddress:$ipAddress")
        activityLauncher.launch(buildConnectedLightingIntent(ipAddress))
    }

    private fun launchDevKitSensorDemo(ipAddress: String) {
        handingOffToChildDemo = true
        skipDisconnectedToastOnDestroy = true
        storeInfo(ipAddress)
        println("BLE_PROV ipAddress:$ipAddress")
        startActivity(buildDevKitSensorIntent(ipAddress))
        finish()
    }

    private fun buildAwsIotIntent(ipAddress: String): Intent {
        connectionAddress?.let { address ->
            activityLogRepository.addWifiCommissioningCompleteEntry(address, ipAddress)
        }
        return Intent(this, AWSIOTDemoActivity::class.java).apply {
            putExtra(IP_ADDRESS, ipAddress)
            putExtra(AWSIOTDemoActivity.EXTRA_FROM_WIFI_COMMISSIONING, true)
            currentSessionId?.let { putExtra(AWSIOTDemoActivity.EXTRA_ACTIVITY_LOG_SESSION_ID, it) }
            connectionAddress?.let { putExtra(AWSIOTDemoActivity.EXTRA_ACTIVITY_LOG_KEY, it) }
            putExtra(AWSIOTDemoActivity.EXTRA_ACTIVITY_LOG_SESSION_START_TIME, sessionStartTime)
            putExtra(
                AWSIOTDemoActivity.EXTRA_DEVICE_NAME,
                gatt?.device?.name ?: getString(R.string.unknown),
            )
        }
    }

    private fun buildSmartLockIntent(ipAddress: String): Intent =
        Intent(this, SmartLockActivity::class.java).apply {
            putExtra(IP_ADDRESS, ipAddress)
            putExtra(SmartLockActivity.EXTRA_FROM_WIFI_COMMISSIONING, true)
            currentSessionId?.let { putExtra(SmartLockActivity.EXTRA_ACTIVITY_LOG_SESSION_ID, it) }
            connectionAddress?.let { putExtra(SmartLockActivity.EXTRA_ACTIVITY_LOG_KEY, it) }
            putExtra(SmartLockActivity.EXTRA_ACTIVITY_LOG_SESSION_START_TIME, sessionStartTime)
            putExtra(
                SmartLockActivity.EXTRA_DEVICE_NAME,
                gatt?.device?.name ?: getString(R.string.unknown),
            )
        }

    private fun buildConnectedLightingIntent(ipAddress: String): Intent =
        Intent(this, ConnectedLightingActivity::class.java).apply {
            putExtra(IP_ADDRESS, ipAddress)
            putExtra(ConnectedLightingActivity.EXTRA_FROM_WIFI_COMMISSIONING, true)
            currentSessionId?.let { putExtra(ConnectedLightingActivity.EXTRA_ACTIVITY_LOG_SESSION_ID, it) }
            connectionAddress?.let { putExtra(ConnectedLightingActivity.EXTRA_ACTIVITY_LOG_KEY, it) }
            putExtra(ConnectedLightingActivity.EXTRA_ACTIVITY_LOG_SESSION_START_TIME, sessionStartTime)
            putExtra(
                ConnectedLightingActivity.EXTRA_DEVICE_NAME,
                gatt?.device?.name ?: getString(R.string.unknown),
            )
        }

    private fun buildDevKitSensorIntent(ipAddress: String): Intent =
        Intent(this, DevKitSensor917Activity::class.java).apply {
            putExtra(IP_ADDRESS, ipAddress)
            putExtra(DevKitSensor917Activity.EXTRA_FROM_WIFI_COMMISSIONING, true)
            currentSessionId?.let { putExtra(DevKitSensor917Activity.EXTRA_ACTIVITY_LOG_SESSION_ID, it) }
            connectionAddress?.let { putExtra(DevKitSensor917Activity.EXTRA_ACTIVITY_LOG_KEY, it) }
            putExtra(DevKitSensor917Activity.EXTRA_ACTIVITY_LOG_SESSION_START_TIME, sessionStartTime)
        }

    private val activityLauncher =
        registerForActivityResult(
            ActivityResultContracts.StartActivityForResult(),
            { result ->
                if (result.resultCode == RESULT_OK) {
                    val data = result.data
                    if (data != null) {
                        val close = result.data?.getBooleanExtra(CLOSE, false) ?: false
                        if (close) {
                            this.finish()
                        }
                    }
                }
            },
        )

    companion object {
        private const val PULL_REFRESH_SCAN_TIMEOUT_MS = 8_000L
        private const val RADIX_HEX = 16
        private const val PADDING_LENGTH = 2
        private const val FIRMWARE_BYTE_START_INDEX = 2
        private const val FIRMWARE_BYTE_END_INDEX = 11
        private const val END_REASON_DESTROY = "activity_destroyed"
        private const val END_REASON_DISCONNECT = "disconnect_status_%d"
        private const val CONNECTED_LOG_OFFSET_MS = 10L
        private const val DISCOVER_SERVICES_LOG_OFFSET_MS = 20L
        private const val JOIN_POLLING_TIMEOUT_MS = 60_000L
        private const val ACCESS_POINT_ERROR_BANNER_DURATION_MS = 3_000L
        const val CLOSE = "close_activity"
    }
}
