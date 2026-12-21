package com.siliconlabs.bledemo.features.demo.matter_demo.activities

import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.MenuItem
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import chip.devicecontroller.ChipDeviceController
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.databinding.ActivityMatterDemoBinding
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogDemoTypes
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogRepository
import com.siliconlabs.bledemo.features.activity_log.host.ActivityLogCoordinator
import com.siliconlabs.bledemo.features.activity_log.host.ActivityLogHost
import com.siliconlabs.bledemo.features.activity_log.ui.LogFragment
import com.siliconlabs.bledemo.features.demo.matter_demo.dishwasher_demo.view.MatterDishwasherFragment
import com.siliconlabs.bledemo.features.demo.matter_demo.evse.ui.EVFragment
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterAirQualitySensorFragment
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterContactSensorFragment
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterDoorLockFragment
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterLightControlSwitchFragment
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterLightFragment
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterMultipleSensorFragment
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterOccupancySensorFragment
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterOvenFragment
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterPlugFragment
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterRangeHoodFragment
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannerFragment
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterTemperatureSensorFragment
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterThermostatFragment
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterWifiInputDialogFragment
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterWindowCoverFragment
import com.siliconlabs.bledemo.features.demo.matter_demo.model.MatterActivityLogListener
import com.siliconlabs.bledemo.features.demo.matter_demo.model.MatterQrPayloadContext
import com.siliconlabs.bledemo.features.demo.matter_demo.model.MatterScannedResultModel
import com.siliconlabs.bledemo.features.demo.matter_demo.model.MatterSessionState
import com.siliconlabs.bledemo.features.demo.matter_demo.model.ProvisionNetworkType
import com.siliconlabs.bledemo.features.demo.matter_demo.utils.ChipClient
import com.siliconlabs.bledemo.features.demo.matter_demo.utils.CustomProgressDialog
import com.siliconlabs.bledemo.features.demo.matter_demo.utils.MatterDeviceTypeLabelResolver
import com.siliconlabs.bledemo.features.demo.matter_demo.utils.SharedPrefsUtils
import com.siliconlabs.bledemo.utils.AppUtil
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.util.UUID
import javax.inject.Inject

@AndroidEntryPoint
class MatterDemoActivity :
    AppCompatActivity(),
    ActivityLogHost,
    MatterActivityLogListener,
    MatterScannerFragment.CallBack,
    MatterScannedResultFragment.Callback,
    MatterThermostatFragment.CallBackHandler,
    MatterLightFragment.CallBackHandler,
    MatterWifiInputDialogFragment.CallBackHandler,
    MatterDoorLockFragment.CallBackHandler,
    MatterWindowCoverFragment.CallBackHandler,
    MatterOccupancySensorFragment.CallBackHandler,
    MatterMultipleSensorFragment.CallBackHandler,
    MatterOvenFragment.CallBackHandler,
    MatterRangeHoodFragment.CallBackHandler {
    @Inject lateinit var activityLogRepository: ActivityLogRepository

    @Inject lateinit var activityLogCoordinator: ActivityLogCoordinator

    private lateinit var binding: ActivityMatterDemoBinding
    private var scannedDeviceList = ArrayList<MatterScannedResultModel>()
    private lateinit var mPrefs: SharedPreferences
    private lateinit var deviceController: ChipDeviceController
    private var customProgressDialog: CustomProgressDialog? = null
    private var networkType: ProvisionNetworkType? = null
    private var shouldContinueOperation = true
    private var count: Int = 0

    // Throttle / debounce maps to avoid spamming connection attempts & logs
    private val lastFailureTimeMs = mutableMapOf<Long, Long>()
    private val lastAttemptTimeMs = mutableMapOf<Long, Long>()
    private val consecutiveFailures = mutableMapOf<Long, Int>()
    private var pollInProgress = false
    private var pollJob: Job? = null
    private var deviceStatusPollingEnabled = true
    private var activeControlDeviceId: Long? = null

    private var currentSessionId: String? = null
    private var sessionLogKey: String? = null
    private var sessionStartTime: Long = 0L
    private var sessionArchived = false
    private var isLogVisible = false
    private var activeNetworkType: String? = null
    private var activeDeviceType: Int? = null
    private var lastLightDeviceName: String? = null

    /**
     * High-priority back handler while live Activity Log is open.
     * Device fragments also register activity-scoped back callbacks; without re-prioritizing
     * this one, system back pops [LogFragment] via [popBackStack] and leaves demo content GONE.
     */
    private val logOverlayBackCallback =
        object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                hideLiveActivityLog()
            }
        }

    // Backoff settings (tune as needed)
    private val failureBackoffMs = 15_000L // wait 15s after a failure before retrying that node
    private val attemptMinIntervalMs = 3_000L // don't attempt the same node more than once every 3s

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Timber.tag(TAG).e(" onCreate")
        binding = ActivityMatterDemoBinding.inflate(layoutInflater)
        mPrefs = this.getSharedPreferences("your_preference_name", MODE_PRIVATE)
        setContentView(binding.root)
        AppUtil.setEdgeToEdge(window, this)
        setSupportActionBar(binding.toolbar)
        binding.toolbar.popupTheme = androidx.appcompat.R.style.ThemeOverlay_AppCompat_Light
        deviceController = ChipClient.getDeviceController(this)
        ChipClient.startDnssd(this)

        val actionBar = supportActionBar
        if (actionBar != null) {
            actionBar.setHomeAsUpIndicator(R.drawable.matter_back)
            actionBar.setDisplayHomeAsUpEnabled(true)
            title = getString(R.string.matter_demo_title)
        }
        beginActivityLogSessionIfNeeded()
        setupBackNavigation()
        binding.scanQRCode.setOnClickListener {
            val fragment = MatterScannerFragment.newInstance()
            showFragment(
                fragment,
                fragment::class.java.simpleName,
            )
        }
        binding.showLogs.setOnClickListener {
            showActivityLog()
        }
        binding.refresh.setOnClickListener {
            count = 0
            if (SharedPrefsUtils.retrieveSavedDevices(mPrefs).isNotEmpty()) {
                showMatterProgressDialog(getString(R.string.matter_device_status))
                // Cancel any existing poll and force immediate parallel refresh
                pollJob?.cancel()
                performLongRunningOperation(force = true)
            }
        }
        startPeriodictFunction()
        sendToScanResultFragment()
        supportFragmentManager.addOnBackStackChangedListener {
            updateDeviceStatusPollingForVisibleFragment()
            refreshLogsButtonVisibility()
            syncUiAfterLogBackStackChange()
        }
        refreshLogsButtonVisibility()
    }

    private fun refreshLogsButtonVisibility() {
        binding.showLogs.visibility =
            if (shouldShowLogsToolbarButton()) View.VISIBLE else View.GONE
    }

    private fun shouldShowLogsToolbarButton(): Boolean {
        if (isLogVisible) return false
        val top = supportFragmentManager.findFragmentById(R.id.matter_container)
        return top != null &&
            top !is MatterScannedResultFragment &&
            top !is MatterScannerFragment
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, logOverlayBackCallback)
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (consumeActivityLogBack()) return
                    val top = supportFragmentManager.findFragmentById(R.id.matter_container)
                    when {
                        top is MatterScannedResultFragment -> finishDemo(END_REASON_USER_EXIT)
                        top is MatterDishwasherFragment -> top.handleDishwasherBackNavigationUI()
                        supportFragmentManager.backStackEntryCount > 0 -> supportFragmentManager.popBackStack()
                        else -> finishDemo(END_REASON_USER_EXIT)
                    }
                }
            },
        )
    }

    /**
     * Closes the live Activity Log overlay if it is showing.
     * Called from Activity / toolbar back and from Matter device fragment back handlers
     * so system back never pops [LogFragment] while leaving [demoContentContainer] hidden.
     *
     * @return true if the back event was consumed by hiding the log
     */
    fun consumeActivityLogBack(): Boolean {
        if (!isLogVisible && findLiveLogFragment() == null) return false
        hideLiveActivityLog()
        return true
    }

    private fun hideLiveActivityLog() {
        activityLogCoordinator.hideLogFragment(
            this,
            binding.logFragmentContainer,
            this,
        )
    }

    private fun prioritizeLogOverlayBackCallback() {
        logOverlayBackCallback.remove()
        onBackPressedDispatcher.addCallback(this, logOverlayBackCallback)
        logOverlayBackCallback.isEnabled = true
    }

    private fun findLiveLogFragment(): LogFragment? =
        supportFragmentManager
            .findFragmentByTag(ActivityLogCoordinator.LOG_FRAGMENT_TAG) as? LogFragment

    private fun syncUiAfterLogBackStackChange() {
        val logStillPresent = findLiveLogFragment() != null
        if (!logStillPresent &&
            (isLogVisible || binding.demoContentContainer.visibility != View.VISIBLE)
        ) {
            // LogFragment was popped (e.g. child popBackStack) without hideLogFragment.
            restoreDemoUiAfterLogClosed()
        }
    }

    private fun restoreDemoUiAfterLogClosed() {
        isLogVisible = false
        logOverlayBackCallback.isEnabled = false
        binding.logFragmentContainer.visibility = View.GONE
        binding.demoContentContainer.visibility = View.VISIBLE
        supportActionBar?.title = getString(R.string.matter_demo_title)
        restoreMatterToolbarActions()
        refreshLogsButtonVisibility()
    }

    private fun beginActivityLogSessionIfNeeded() {
        if (sessionLogKey != null) return
        val sessionId = UUID.randomUUID().toString()
        currentSessionId = sessionId
        sessionLogKey = "matter_demo:$sessionId"
        sessionStartTime = System.currentTimeMillis()
        sessionArchived = false
        sessionLogKey?.let { key ->
            activityLogRepository.clearLiveLogs(key)
            activityLogRepository.addDemoStartedEntry(key, sessionStartTime)
        }
    }

    private fun showActivityLog() {
        beginActivityLogSessionIfNeeded()
        val logKey = sessionLogKey ?: return
        activityLogCoordinator.showLogFragment(
            activity = this,
            containerId = R.id.log_fragment_container,
            containerView = binding.logFragmentContainer,
            deviceAddress = logKey,
            host = this,
        )
    }

    private fun refreshVisibleLogFragment() {
        if (!isLogVisible) return
        (supportFragmentManager.findFragmentByTag(ActivityLogCoordinator.LOG_FRAGMENT_TAG) as? LogFragment)
            ?.refreshConnectionState()
    }

    override fun onLogFragmentShown() {
        isLogVisible = true
        binding.demoContentContainer.visibility = View.GONE
        binding.logFragmentContainer.visibility = View.VISIBLE
        supportActionBar?.title = matterDemoName()
        hideQRScanner()
        prioritizeLogOverlayBackCallback()
        refreshLogsButtonVisibility()
        findLiveLogFragment()?.refreshConnectionState()
    }

    override fun onLogFragmentHidden() {
        restoreDemoUiAfterLogClosed()
    }

    private fun restoreMatterToolbarActions() {
        val top = supportFragmentManager.findFragmentById(R.id.matter_container)
        if (top is MatterScannedResultFragment || top is MatterScannerFragment) {
            showQRScanner()
        } else {
            hideQRScanner()
        }
    }

    override fun getLiveLogDeviceAddress(): String? = sessionLogKey

    override fun isLogHostDeviceConnected(): Boolean = MatterSessionState.isDeviceConnected

    private fun networkTypeLabel(networkType: String): String {
        val normalized = networkType.trim().lowercase()
        val wifiLabel = getString(R.string.matter_wifi)
        val threadLabel = getString(R.string.matter_thread)
        return when (normalized) {
            MatterScannerFragment.INPUT_NETWORK_WIFI_TYPE_SELECTED,
            "wi-fi",
            wifiLabel.lowercase(),
            -> wifiLabel

            MatterScannerFragment.INPUT_NETWORK_THREAD_TYPE_SELECTED,
            threadLabel.lowercase(),
            -> threadLabel

            else -> networkType
        }
    }

    private fun resolveCommissionedVia(model: MatterScannedResultModel): String {
        val stored = model.commissionedVia?.takeIf { it.isNotBlank() }
        val fromSession = activeNetworkType?.takeIf { it.isNotBlank() }
        val resolved = stored ?: fromSession
        return if (resolved.isNullOrBlank()) {
            getString(R.string.unknown)
        } else {
            networkTypeLabel(resolved)
        }
    }

    private fun matterDemoName(): String {
        val deviceLabel = activeDeviceType?.let { MatterDeviceTypeLabelResolver.sessionLabel(this, it) }
        val networkLabel = activeNetworkType?.let { networkTypeLabel(it) }
        return if (!deviceLabel.isNullOrBlank() && !networkLabel.isNullOrBlank()) {
            getString(R.string.matter_demo_session_name, deviceLabel, networkLabel)
        } else {
            getString(R.string.matter_demo_title)
        }
    }

    private fun updateActiveDeviceType(deviceType: Int) {
        activeDeviceType = deviceType
        refreshMatterDemoTitle()
    }

    private fun refreshMatterDemoTitle() {
        if (isLogVisible) {
            supportActionBar?.title = matterDemoName()
        }
    }

    private suspend fun archiveSessionIfNeeded(endReason: String) {
        if (sessionArchived) return
        val sessionId = currentSessionId ?: return
        val logKey = sessionLogKey ?: return
        val entries = activityLogRepository.getLiveEntries(logKey)
        if (entries.isEmpty()) {
            sessionArchived = true
            return
        }
        if (!activityLogRepository.hasDemoStoppedEntry(logKey)) {
            activityLogRepository.addDemoStoppedEntry(
                logKey,
                getString(
                    R.string.activity_log_demo_stopped_description,
                    matterDemoName(),
                ),
            )
        }
        val session =
            activityLogRepository.buildArchiveSession(
                id = sessionId,
                demoType = ActivityLogDemoTypes.MATTER_DEMO,
                demoName = matterDemoName(),
                deviceName = lastLightDeviceName ?: getString(R.string.matter_tile),
                deviceAddress = logKey,
                startedAt = sessionStartTime,
                endedAt = System.currentTimeMillis(),
                endReason = endReason,
                lifecycleStopInfo = getString(R.string.activity_log_session_ended, endReason),
            )
        activityLogCoordinator.finalizeDemoSession(session)
        sessionArchived = true
    }

    private fun finishDemo(endReason: String) {
        MatterSessionState.isDeviceConnected = false
        lifecycleScope.launch {
            archiveSessionIfNeeded(endReason)
            finish()
        }
    }

    override fun onMatterCommissioningScreenOpened() =
        withLog {
            activityLogRepository.addMatterCommissioningScreenOpenedEntry(it)
        }

    override fun onMatterCommissioningStep1() =
        withLog {
            activityLogRepository.addMatterCommissioningStep1Entry(it)
        }

    override fun onMatterQrScannerStarted() =
        withLog {
            activityLogRepository.addMatterQrScannerStartedEntry(it)
        }

    override fun onMatterQrCodeDetected(
        rawPayload: String,
        payloadLength: Int,
    ) = withLog {
        activityLogRepository.addMatterQrCodeDetectedEntry(it, rawPayload, payloadLength)
    }

    override fun onMatterQrScannerStopped(reason: String) =
        withLog {
            activityLogRepository.addMatterQrScannerStoppedEntry(it, reason)
        }

    override fun onMatterQrPayloadParseStarted(inputMethod: String) =
        withLog {
            activityLogRepository.addMatterQrPayloadParseStartedEntry(it, inputMethod)
        }

    override fun onMatterCommissioningStep2(qrContext: MatterQrPayloadContext) =
        withLog {
            activityLogRepository.addMatterCommissioningStep2Entry(it, qrContext)
        }

    override fun onMatterCameraQrPayloadParsed(qrContext: MatterQrPayloadContext) =
        withLog {
            activityLogRepository.addMatterCameraQrPayloadParsedEntry(it, qrContext)
        }

    override fun onMatterQrInfoConfirmed() =
        withLog {
            activityLogRepository.addMatterQrInfoConfirmedEntry(it)
        }

    override fun onMatterNetworkModeSelected(transport: String) =
        withLog {
            activeNetworkType = transport
            refreshMatterDemoTitle()
            activityLogRepository.addMatterNetworkModeSelectedEntry(it, transport)
        }

    override fun onMatterWifiCredentialsSubmitted(ssid: String) =
        withLog {
            activityLogRepository.addMatterWifiCredentialsSubmittedEntry(it, ssid)
        }

    override fun onMatterThreadDatasetSubmitted() =
        withLog {
            activityLogRepository.addMatterThreadDatasetSubmittedEntry(it)
        }

    override fun onMatterBlePairingStarted(deviceId: Long) =
        withLog {
            activityLogRepository.addMatterBlePairingStartedEntry(it, deviceId)
        }

    override fun onMatterCommissioningStep3(deviceId: Long) =
        withLog {
            activityLogRepository.addMatterCommissioningStep3Entry(it, deviceId)
        }

    override fun onMatterCommissioningStep4(deviceId: Long) =
        withLog {
            activityLogRepository.addMatterCommissioningStep4Entry(it, deviceId)
        }

    override fun onMatterCommissioningSessionEstablished() =
        withLog {
            activityLogRepository.addMatterCommissioningSessionEstablishedEntry(it)
        }

    override fun onMatterNetworkCredentialsSent(
        ssid: String?,
        transport: String,
    ) = withLog {
        activityLogRepository.addMatterNetworkCredentialsSentEntry(it, ssid, transport)
    }

    override fun onMatterProductIdentityRead(
        vendorId: Int,
        productId: Int,
    ) = withLog {
        activityLogRepository.addMatterProductIdentityReadEntry(it, vendorId, productId)
    }

    override fun onMatterCommissioningStep5(
        vendorId: Int,
        productId: Int,
    ) = withLog {
        activityLogRepository.addMatterCommissioningStep5Entry(it, vendorId, productId)
    }

    override fun onMatterCommissioningStep6(deviceId: Long) =
        withLog {
            activityLogRepository.addMatterCommissioningStep6Entry(it, deviceId)
        }

    override fun onMatterCommissioningStep7(
        ssid: String?,
        transport: String,
    ) = withLog {
        activityLogRepository.addMatterCommissioningStep7Entry(it, ssid, transport)
    }

    override fun onMatterCommissioningStep8() =
        withLog {
            activityLogRepository.addMatterCommissioningStep8Entry(it)
        }

    override fun onMatterCommissioningStatusUpdate(
        status: String,
        phase: String,
        transport: String,
        deviceId: Long,
        vendorId: Int,
        productId: Int,
        discriminator: Int,
        ssid: String?,
        networkCredentialsSent: Boolean,
    ) = withLog {
        activityLogRepository.addMatterCommissioningStatusUpdateEntry(
            it,
            status,
            phase,
            transport,
            deviceId,
            vendorId,
            productId,
            discriminator,
            ssid,
            networkCredentialsSent,
        )
    }

    override fun onMatterCommissioningStep9() =
        withLog {
            activityLogRepository.addMatterCommissioningStep9Entry(it)
        }

    override fun onMatterCommissioningComplete(nodeId: Long) =
        withLog {
            activityLogRepository.addMatterCommissioningCompleteEntry(it, nodeId)
        }

    override fun onMatterDescriptorReadStarted(nodeId: Long) =
        withLog {
            activityLogRepository.addMatterDescriptorReadStartedEntry(it, nodeId)
        }

    override fun onMatterDeviceTypeDiscovered(
        deviceType: Int,
        deviceTypeLabel: String,
    ) = withLog {
        activityLogRepository.addMatterDeviceTypeDiscoveredEntry(it, deviceType, deviceTypeLabel)
    }

    override fun onMatterCommissioningStep10(
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
    ) = withLog {
        updateActiveDeviceType(deviceType)
        activityLogRepository.addMatterCommissioningStep10Entry(it, nodeId, deviceType, deviceTypeLabel)
    }

    override fun onMatterBleScanFailed() =
        withLog {
            activityLogRepository.addMatterBleScanFailedEntry(it)
        }

    override fun onMatterCommissioningFailed(errorCode: Long) {
        withLog { activityLogRepository.addMatterCommissioningFailedEntry(it, errorCode) }
    }

    override fun onMatterCommissioningTimeout() {
        withLog { activityLogRepository.addMatterCommissioningTimeoutEntry(it) }
    }

    override fun onMatterDeviceSaved(
        title: String,
        nodeId: Long,
        deviceType: Int,
        commissionedVia: String,
    ) {
        lastLightDeviceName = title
        updateActiveDeviceType(deviceType)
        activeNetworkType = commissionedVia
        withLog { activityLogRepository.addMatterDeviceSavedEntry(it, title, nodeId, deviceType, commissionedVia) }
    }

    override fun onMatterLightControlOpened(
        deviceName: String,
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
        commissionedVia: String,
    ) {
        lastLightDeviceName = deviceName
        withLog {
            activityLogRepository.addMatterLightControlOpenedEntry(
                it,
                deviceName,
                nodeId,
                deviceType,
                deviceTypeLabel,
                commissionedVia,
            )
        }
    }

    override fun onMatterDeviceConnected() {
        MatterSessionState.isDeviceConnected = true
        withLog { activityLogRepository.addMatterDeviceConnectedEntry(it) }
    }

    override fun onMatterOnOffStateReceived(
        state: String,
        source: String,
    ) = withLog {
        activityLogRepository.addMatterOnOffStateReceivedEntry(it, state, source)
    }

    override fun onMatterOnOffSubscriptionStarted() =
        withLog {
            activityLogRepository.addMatterOnOffSubscriptionStartedEntry(it)
        }

    override fun onMatterOnOffCommandSent(command: String) =
        withLog {
            activityLogRepository.addMatterOnOffCommandSentEntry(it, command)
        }

    override fun onMatterOnOffCommandResponse(
        command: String,
        result: String,
        state: String,
    ) = withLog {
        MatterSessionState.isDeviceConnected = true
        activityLogRepository.addMatterOnOffCommandResponseEntry(it, command, result, state)
    }

    override fun onMatterLightControlClosed() =
        withLog {
            activityLogRepository.addMatterLightControlClosedEntry(it)
        }

    override fun onMatterPlugControlOpened(
        deviceName: String,
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
        commissionedVia: String,
    ) {
        lastLightDeviceName = deviceName
        withLog {
            activityLogRepository.addMatterPlugControlOpenedEntry(
                it,
                deviceName,
                nodeId,
                deviceType,
                deviceTypeLabel,
                commissionedVia,
            )
        }
    }

    override fun onMatterPlugControlClosed() =
        withLog {
            activityLogRepository.addMatterPlugControlClosedEntry(it)
        }

    override fun onMatterDishwasherControlOpened(
        deviceName: String,
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
        commissionedVia: String,
    ) {
        lastLightDeviceName = deviceName
        withLog {
            activityLogRepository.addMatterDishwasherControlOpenedEntry(
                it,
                deviceName,
                nodeId,
                deviceType,
                deviceTypeLabel,
                commissionedVia,
            )
        }
    }

    override fun onMatterDishwasherControlClosed() =
        withLog {
            activityLogRepository.addMatterDishwasherControlClosedEntry(it)
        }

    override fun onMatterDishwasherOperationalStateReceived(
        state: String,
        source: String,
    ) = withLog {
        activityLogRepository.addMatterDishwasherOperationalStateReceivedEntry(it, state, source)
    }

    override fun onMatterDishwasherOperationalStateObservationStarted() =
        withLog {
            activityLogRepository.addMatterDishwasherOperationalStateObservationStartedEntry(it)
        }

    override fun onMatterDishwasherCommandSent(command: String) =
        withLog {
            activityLogRepository.addMatterDishwasherCommandSentEntry(it, command)
        }

    override fun onMatterDishwasherCommandResponse(
        command: String,
        result: String,
        state: String,
    ) = withLog {
        MatterSessionState.isDeviceConnected = true
        activityLogRepository.addMatterDishwasherCommandResponseEntry(it, command, result, state)
    }

    override fun onMatterSwitchControlOpened(
        deviceName: String,
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
        commissionedVia: String,
    ) {
        lastLightDeviceName = deviceName
        withLog {
            activityLogRepository.addMatterSwitchControlOpenedEntry(
                it,
                deviceName,
                nodeId,
                deviceType,
                deviceTypeLabel,
                commissionedVia,
            )
        }
    }

    override fun onMatterSwitchControlClosed() =
        withLog {
            activityLogRepository.addMatterSwitchControlClosedEntry(it)
        }

    override fun onMatterDoorControlOpened(
        deviceName: String,
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
        commissionedVia: String,
    ) {
        lastLightDeviceName = deviceName
        withLog {
            activityLogRepository.addMatterDoorControlOpenedEntry(
                it,
                deviceName,
                nodeId,
                deviceType,
                deviceTypeLabel,
                commissionedVia,
            )
        }
    }

    override fun onMatterLockStateReceived(
        state: String,
        source: String,
    ) = withLog {
        activityLogRepository.addMatterLockStateReceivedEntry(it, state, source)
    }

    override fun onMatterLockSubscriptionStarted() =
        withLog {
            activityLogRepository.addMatterLockSubscriptionStartedEntry(it)
        }

    override fun onMatterLockCommandSent(command: String) =
        withLog {
            activityLogRepository.addMatterLockCommandSentEntry(it, command)
        }

    override fun onMatterLockCommandResponse(
        command: String,
        result: String,
        state: String,
    ) = withLog {
        MatterSessionState.isDeviceConnected = true
        activityLogRepository.addMatterLockCommandResponseEntry(it, command, result, state)
    }

    override fun onMatterDoorControlClosed() =
        withLog {
            activityLogRepository.addMatterDoorControlClosedEntry(it)
        }

    override fun onMatterAirQualityControlOpened(
        deviceName: String,
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
        commissionedVia: String,
    ) {
        lastLightDeviceName = deviceName
        withLog {
            activityLogRepository.addMatterAirQualityControlOpenedEntry(
                it,
                deviceName,
                nodeId,
                deviceType,
                deviceTypeLabel,
                commissionedVia,
            )
        }
    }

    override fun onMatterAirQualityStateReceived(
        state: String,
        source: String,
    ) = withLog {
        activityLogRepository.addMatterAirQualityStateReceivedEntry(it, state, source)
    }

    override fun onMatterAirQualitySubscriptionStarted() =
        withLog {
            activityLogRepository.addMatterAirQualitySubscriptionStartedEntry(it)
        }

    override fun onMatterAirQualityReadCommandSent(command: String) =
        withLog {
            activityLogRepository.addMatterAirQualityReadCommandSentEntry(it, command)
        }

    override fun onMatterAirQualityReadCommandResponse(
        command: String,
        result: String,
        state: String,
    ) = withLog {
        MatterSessionState.isDeviceConnected = true
        activityLogRepository.addMatterAirQualityReadCommandResponseEntry(it, command, result, state)
    }

    override fun onMatterAirQualityControlClosed() =
        withLog {
            activityLogRepository.addMatterAirQualityControlClosedEntry(it)
        }

    override fun onMatterContactSensorControlOpened(
        deviceName: String,
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
        commissionedVia: String,
    ) {
        lastLightDeviceName = deviceName
        withLog {
            activityLogRepository.addMatterContactSensorControlOpenedEntry(
                it,
                deviceName,
                nodeId,
                deviceType,
                deviceTypeLabel,
                commissionedVia,
            )
        }
    }

    override fun onMatterContactSensorStateReceived(
        state: String,
        source: String,
    ) = withLog {
        activityLogRepository.addMatterContactSensorStateReceivedEntry(it, state, source)
    }

    override fun onMatterContactSensorSubscriptionStarted() =
        withLog {
            activityLogRepository.addMatterContactSensorSubscriptionStartedEntry(it)
        }

    override fun onMatterContactSensorControlClosed() =
        withLog {
            activityLogRepository.addMatterContactSensorControlClosedEntry(it)
        }

    override fun onMatterOccupancySensorControlOpened(
        deviceName: String,
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
        commissionedVia: String,
    ) {
        lastLightDeviceName = deviceName
        withLog {
            activityLogRepository.addMatterOccupancySensorControlOpenedEntry(
                it,
                deviceName,
                nodeId,
                deviceType,
                deviceTypeLabel,
                commissionedVia,
            )
        }
    }

    override fun onMatterOccupancySensorStateReceived(
        state: String,
        source: String,
    ) = withLog {
        activityLogRepository.addMatterOccupancySensorStateReceivedEntry(it, state, source)
    }

    override fun onMatterOccupancySensorSubscriptionStarted() =
        withLog {
            activityLogRepository.addMatterOccupancySensorSubscriptionStartedEntry(it)
        }

    override fun onMatterOccupancySensorControlClosed() =
        withLog {
            activityLogRepository.addMatterOccupancySensorControlClosedEntry(it)
        }

    override fun onMatterMultipleSensorControlOpened(
        deviceName: String,
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
        commissionedVia: String,
    ) {
        lastLightDeviceName = deviceName
        withLog {
            activityLogRepository.addMatterMultipleSensorControlOpenedEntry(
                it,
                deviceName,
                nodeId,
                deviceType,
                deviceTypeLabel,
                commissionedVia,
            )
        }
    }

    override fun onMatterMultipleSensorTemperatureReceived(
        value: String,
        source: String,
    ) = withLog {
        activityLogRepository.addMatterMultipleSensorTemperatureReceivedEntry(it, value, source)
    }

    override fun onMatterMultipleSensorHumidityReceived(
        value: String,
        source: String,
    ) = withLog {
        activityLogRepository.addMatterMultipleSensorHumidityReceivedEntry(it, value, source)
    }

    override fun onMatterMultipleSensorControlClosed() =
        withLog {
            activityLogRepository.addMatterMultipleSensorControlClosedEntry(it)
        }

    override fun onMatterThermostatControlOpened(
        deviceName: String,
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
        commissionedVia: String,
    ) {
        lastLightDeviceName = deviceName
        withLog {
            activityLogRepository.addMatterThermostatControlOpenedEntry(
                it,
                deviceName,
                nodeId,
                deviceType,
                deviceTypeLabel,
                commissionedVia,
            )
        }
    }

    override fun onMatterThermostatReadCommandSent() =
        withLog {
            activityLogRepository.addMatterThermostatReadCommandSentEntry(it)
        }

    override fun onMatterThermostatTemperatureReceived(
        temperature: String,
        source: String,
    ) = withLog {
        MatterSessionState.isDeviceConnected = true
        activityLogRepository.addMatterThermostatTemperatureReceivedEntry(it, temperature, source)
    }

    override fun onMatterThermostatControlClosed() =
        withLog {
            activityLogRepository.addMatterThermostatControlClosedEntry(it)
        }

    override fun onMatterWindowCoverControlOpened(
        deviceName: String,
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
        commissionedVia: String,
    ) {
        lastLightDeviceName = deviceName
        withLog {
            activityLogRepository.addMatterWindowCoverControlOpenedEntry(
                it,
                deviceName,
                nodeId,
                deviceType,
                deviceTypeLabel,
                commissionedVia,
            )
        }
    }

    override fun onMatterWindowCoverCommandSent(
        command: String,
        positionLabel: String?,
    ) = withLog {
        activityLogRepository.addMatterWindowCoverCommandSentEntry(it, command, positionLabel)
    }

    override fun onMatterWindowCoverCommandResponse(
        command: String,
        result: String,
        positionLabel: String?,
    ) = withLog {
        MatterSessionState.isDeviceConnected = true
        activityLogRepository.addMatterWindowCoverCommandResponseEntry(it, command, result, positionLabel)
    }

    override fun onMatterWindowCoverControlClosed() =
        withLog {
            activityLogRepository.addMatterWindowCoverControlClosedEntry(it)
        }

    override fun onMatterTemperatureSensorControlOpened(
        deviceName: String,
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
        commissionedVia: String,
    ) {
        lastLightDeviceName = deviceName
        withLog {
            activityLogRepository.addMatterTemperatureSensorControlOpenedEntry(
                it,
                deviceName,
                nodeId,
                deviceType,
                deviceTypeLabel,
                commissionedVia,
            )
        }
    }

    override fun onMatterTemperatureSensorTemperatureReceived(
        temperature: String,
        source: String,
    ) = withLog {
        MatterSessionState.isDeviceConnected = true
        activityLogRepository.addMatterTemperatureSensorTemperatureReceivedEntry(it, temperature, source)
    }

    override fun onMatterTemperatureSensorSubscriptionStarted() =
        withLog {
            activityLogRepository.addMatterTemperatureSensorSubscriptionStartedEntry(it)
        }

    override fun onMatterTemperatureSensorControlClosed() =
        withLog {
            activityLogRepository.addMatterTemperatureSensorControlClosedEntry(it)
        }

    override fun onMatterOvenModeCommandSent(
        modeId: Int,
        modeLabel: String,
    ) = withLog {
        activityLogRepository.addMatterOvenModeCommandSentEntry(it, modeId, modeLabel)
    }

    override fun onMatterOvenModeCommandResponse(
        modeId: Int,
        result: String,
        modeLabel: String,
    ) = withLog {
        MatterSessionState.isDeviceConnected = true
        activityLogRepository.addMatterOvenModeCommandResponseEntry(it, modeId, result, modeLabel)
    }

    override fun onMatterWifiCredentialsDialogOpened() =
        withLog {
            activityLogRepository.addMatterWifiCredentialsDialogOpenedEntry(it)
        }

    override fun onMatterThreadDatasetDialogOpened() =
        withLog {
            activityLogRepository.addMatterThreadDatasetDialogOpenedEntry(it)
        }

    override fun onMatterDescriptorReadFailed(errorMessage: String) =
        withLog {
            activityLogRepository.addMatterDescriptorReadFailedEntry(it, errorMessage)
        }

    override fun onMatterEvseControlOpened(
        deviceName: String,
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
        commissionedVia: String,
    ) {
        lastLightDeviceName = deviceName
        withLog {
            activityLogRepository.addMatterEvseControlOpenedEntry(
                it,
                deviceName,
                nodeId,
                deviceType,
                deviceTypeLabel,
                commissionedVia,
            )
        }
    }

    override fun onMatterEvseControlClosed() =
        withLog {
            activityLogRepository.addMatterEvseControlClosedEntry(it)
        }

    override fun onMatterEvseChargingStateReceived(
        state: String,
        source: String,
    ) = withLog {
        activityLogRepository.addMatterEvseChargingStateReceivedEntry(it, state, source)
    }

    override fun onMatterEvseChargingStateObservationStarted() =
        withLog {
            activityLogRepository.addMatterEvseChargingStateObservationStartedEntry(it)
        }

    override fun onMatterEvseStateOfChargeReceived(
        stateOfCharge: String?,
        source: String,
    ) = withLog {
        activityLogRepository.addMatterEvseStateOfChargeReceivedEntry(it, stateOfCharge, source)
    }

    override fun onMatterEvseModeChangeCommandSent(
        modeId: Int,
        modeLabel: String,
    ) = withLog {
        activityLogRepository.addMatterEvseModeChangeCommandSentEntry(it, modeId, modeLabel)
    }

    override fun onMatterEvseModeChangeCommandResponse(
        modeId: Int,
        result: String,
        modeLabel: String,
    ) = withLog {
        MatterSessionState.isDeviceConnected = true
        activityLogRepository.addMatterEvseModeChangeCommandResponseEntry(it, modeId, result, modeLabel)
    }

    override fun onMatterEvseCurrentModeReceived(
        modeId: Int,
        modeLabel: String?,
        source: String,
    ) = withLog {
        activityLogRepository.addMatterEvseCurrentModeReceivedEntry(it, modeId, modeLabel, source)
    }

    override fun onMatterEvseVehicleIdReceived(
        vehicleId: String?,
        source: String,
    ) = withLog {
        activityLogRepository.addMatterEvseVehicleIdReceivedEntry(it, vehicleId, source)
    }

    override fun onMatterOvenControlOpened(
        deviceName: String,
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
        commissionedVia: String,
    ) {
        lastLightDeviceName = deviceName
        withLog {
            activityLogRepository.addMatterOvenControlOpenedEntry(
                it,
                deviceName,
                nodeId,
                deviceType,
                deviceTypeLabel,
                commissionedVia,
            )
        }
    }

    override fun onMatterOvenControlClosed() =
        withLog {
            activityLogRepository.addMatterOvenControlClosedEntry(it)
        }

    override fun onMatterRangeHoodControlOpened(
        deviceName: String,
        nodeId: Long,
        deviceType: Int,
        deviceTypeLabel: String,
        commissionedVia: String,
    ) {
        lastLightDeviceName = deviceName
        withLog {
            activityLogRepository.addMatterRangeHoodControlOpenedEntry(
                it,
                deviceName,
                nodeId,
                deviceType,
                deviceTypeLabel,
                commissionedVia,
            )
        }
    }

    override fun onMatterRangeHoodControlClosed() =
        withLog {
            activityLogRepository.addMatterRangeHoodControlClosedEntry(it)
        }

    override fun onMatterRangeHoodFanCommandSent(command: String) =
        withLog {
            activityLogRepository.addMatterRangeHoodFanCommandSentEntry(it, command)
        }

    override fun onMatterRangeHoodFanCommandResponse(
        command: String,
        result: String,
        state: String,
    ) = withLog {
        MatterSessionState.isDeviceConnected = true
        activityLogRepository.addMatterRangeHoodFanCommandResponseEntry(it, command, result, state)
    }

    override fun onMatterRangeHoodFanStateReceived(
        state: String,
        source: String,
    ) = withLog {
        activityLogRepository.addMatterRangeHoodFanStateReceivedEntry(it, state, source)
    }

    override fun onMatterRangeHoodFanStateObservationStarted() =
        withLog {
            activityLogRepository.addMatterRangeHoodFanStateObservationStartedEntry(it)
        }

    override fun onMatterOvenRangeHoodBindingStarted(
        ovenNodeId: Long,
        rangeHoodNodeId: Long,
    ) = withLog {
        activityLogRepository.addMatterOvenRangeHoodBindingStartedEntry(it, ovenNodeId, rangeHoodNodeId)
    }

    override fun onMatterAclRead(
        targetNodeId: Long,
        entryCount: Int,
    ) = withLog {
        activityLogRepository.addMatterAclReadEntry(it, targetNodeId, entryCount)
    }

    override fun onMatterAclWriteSent(
        targetNodeId: Long,
        subjectNodeId: Long,
        entryCount: Int,
    ) = withLog {
        activityLogRepository.addMatterAclWriteSentEntry(it, targetNodeId, subjectNodeId, entryCount)
    }

    override fun onMatterAclWriteResponse(
        success: Boolean,
        errorMessage: String?,
    ) = withLog {
        activityLogRepository.addMatterAclWriteResponseEntry(it, success, errorMessage)
    }

    override fun onMatterAclVerify(
        passed: Boolean,
        ovenNodeId: Long,
        rangeHoodNodeId: Long,
    ) = withLog {
        activityLogRepository.addMatterAclVerifyEntry(it, passed, ovenNodeId, rangeHoodNodeId)
    }

    override fun onMatterBindingWriteSent(
        sourceNodeId: Long,
        targetNodeId: Long,
        endpoint: Int,
    ) = withLog {
        activityLogRepository.addMatterBindingWriteSentEntry(it, sourceNodeId, targetNodeId, endpoint)
    }

    override fun onMatterBindingWriteResponse(
        success: Boolean,
        endpoint: Int,
        errorMessage: String?,
    ) = withLog {
        activityLogRepository.addMatterBindingWriteResponseEntry(it, success, endpoint, errorMessage)
    }

    override fun onMatterOvenRangeHoodBindingComplete(
        ovenNodeId: Long,
        rangeHoodNodeId: Long,
        endpoint: Int,
    ) = withLog {
        activityLogRepository.addMatterOvenRangeHoodBindingCompleteEntry(
            it,
            ovenNodeId,
            rangeHoodNodeId,
            endpoint,
        )
    }

    override fun onMatterOvenRangeHoodBindingFailed(
        phase: String,
        errorMessage: String,
    ) = withLog {
        activityLogRepository.addMatterOvenRangeHoodBindingFailedEntry(it, phase, errorMessage)
    }

    override fun onMatterOvenRangeHoodUnbindStarted(
        ovenNodeId: Long,
        rangeHoodNodeId: Long?,
    ) = withLog {
        activityLogRepository.addMatterOvenRangeHoodUnbindStartedEntry(it, ovenNodeId, rangeHoodNodeId)
    }

    override fun onMatterOvenRangeHoodUnbindComplete(
        ovenNodeId: Long,
        endpoint: Int,
    ) = withLog {
        activityLogRepository.addMatterOvenRangeHoodUnbindCompleteEntry(it, ovenNodeId, endpoint)
    }

    override fun onMatterOvenRangeHoodUnbindFailed(errorMessage: String) =
        withLog {
            activityLogRepository.addMatterOvenRangeHoodUnbindFailedEntry(it, errorMessage)
        }

    override fun onMatterSwitchLightBindingStarted(
        switchNodeId: Long,
        lightNodeId: Long,
    ) = withLog {
        activityLogRepository.addMatterSwitchLightBindingStartedEntry(it, switchNodeId, lightNodeId)
    }

    override fun onMatterSwitchLightBindingComplete(
        switchNodeId: Long,
        lightNodeId: Long,
        endpoint: Int,
    ) = withLog {
        activityLogRepository.addMatterSwitchLightBindingCompleteEntry(
            it,
            switchNodeId,
            lightNodeId,
            endpoint,
        )
    }

    override fun onMatterSwitchLightBindingFailed(
        phase: String,
        errorMessage: String,
    ) = withLog {
        activityLogRepository.addMatterSwitchLightBindingFailedEntry(it, phase, errorMessage)
    }

    override fun onMatterSwitchLightUnbindStarted(
        switchNodeId: Long,
        lightNodeId: Long?,
    ) = withLog {
        activityLogRepository.addMatterSwitchLightUnbindStartedEntry(it, switchNodeId, lightNodeId)
    }

    override fun onMatterSwitchLightUnbindComplete(
        switchNodeId: Long,
        endpoint: Int,
    ) = withLog {
        activityLogRepository.addMatterSwitchLightUnbindCompleteEntry(it, switchNodeId, endpoint)
    }

    override fun onMatterSwitchLightUnbindFailed(errorMessage: String) =
        withLog {
            activityLogRepository.addMatterSwitchLightUnbindFailedEntry(it, errorMessage)
        }

    private inline fun withLog(block: (String) -> Unit) {
        val logKey = sessionLogKey ?: return
        block(logKey)
        refreshVisibleLogFragment()
    }

    private var periodicJob: Job? = null

    private fun startPeriodictFunction() {
        if (periodicJob?.isActive == true) return
        shouldContinueOperation = true
        periodicJob =
            lifecycleScope.launch(Dispatchers.Default) {
                while (shouldContinueOperation) {
                    performLongRunningOperation()
                    delay(DELAY_TIMEOUT)
                }
            }
    }

    private fun stopPeriodicOperation() {
        shouldContinueOperation = false
        periodicJob?.cancel()
        periodicJob = null
        pollJob?.cancel()
        pollJob = null
        pollInProgress = false
    }

    fun stopMatterScanning() {
        Timber.tag(TAG).d("Stopping Matter scanning")
        stopPeriodicOperation()
        ChipClient.stopDnssd(this)
        removeProgress()
    }

    private fun prepareList(scannedDeviceListPrep: ArrayList<MatterScannedResultModel>) {
        val bundle = Bundle()
        bundle.putParcelableArrayList(ARG_DEVICE_LIST, scannedDeviceListPrep)
        val fragment = MatterScannedResultFragment.newInstance()
        fragment.arguments = bundle
        supportFragmentManager
            .beginTransaction()
            .replace(
                binding.matterContainer.id,
                fragment,
                fragment.javaClass.simpleName,
            ).addToBackStack(null)
            .commit()
    }

    private fun removeProgress() {
        if (customProgressDialog?.isShowing == true) {
            customProgressDialog?.dismiss()
        }
    }

    private fun showMatterProgressDialog(message: String) {
        customProgressDialog = CustomProgressDialog(this)
        customProgressDialog!!.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        customProgressDialog!!.setMessage(message)
        customProgressDialog!!.setCanceledOnTouchOutside(false)
        customProgressDialog!!.show()
    }

    override fun onResume() {
        super.onResume()
        Timber.tag(TAG).e(" onResume")
        ChipClient.startDnssd(this)
        count = 0
        // onPause tears the poll loop down, so it has to be brought back or device status would
        // stay frozen at whatever it was before the activity lost focus.
        startPeriodictFunction()
    }

    override fun onPause() {
        super.onPause()
        Timber.tag(TAG).e(" onPause")
        stopMatterScanning()
    }

    override fun onStart() {
        super.onStart()
        Timber.tag(TAG).e(" onStart")
    }

    // Provide ability to force a poll (manual refresh) ignoring backoff/debounce.
    // Forced mode: runs probes in parallel to minimize total latency.
    private fun performLongRunningOperation(force: Boolean = false) {
        if (!deviceStatusPollingEnabled) {
            removeProgress()
            return
        }
        if (force) {
            // Cancel any in-flight poll first for clean parallel attempts
            pollJob?.cancel()
            pollInProgress = false
        } else if (pollInProgress) {
            Timber.tag(TAG).v("Skip poll: already running")
            return
        }
        val savedDevices = SharedPrefsUtils.retrieveSavedDevices(mPrefs)
        if (savedDevices.isEmpty()) {
            removeProgress()
            return
        }
        pollInProgress = true
        pollJob =
            lifecycleScope.launch(Dispatchers.IO) {
                try {
                    if (force) {
                        // Parallel probes
                        coroutineScope {
                            savedDevices.forEach { dev ->
                                launch { getStatus(dev.deviceId, forceAttempt = true) }
                            }
                        }
                    } else {
                        // Sequential probes (periodic)
                        for (dev in savedDevices) {
                            getStatus(dev.deviceId, forceAttempt = false)
                        }
                    }
                } catch (_: CancellationException) {
                    // Polling was cancelled because the user opened a device control screen.
                } finally {
                    pollInProgress = false
                    removeProgress()
                }
            }
    }

    private suspend fun getStatus(
        deviceId: Long,
        forceAttempt: Boolean = false,
    ) = withContext(Dispatchers.Default) {
        if (!isDeviceStatusProbeAllowed(deviceId)) {
            return@withContext
        }
        val now = System.currentTimeMillis()
        if (!forceAttempt) {
            val lastFail = lastFailureTimeMs[deviceId] ?: 0L
            // The long backoff only applies once the device is already shown as offline; while a
            // failure is still unconfirmed we retry quickly so the row greys out without much delay.
            val isConfirmedOffline =
                (consecutiveFailures[deviceId] ?: 0) >= OFFLINE_CONFIRMATION_FAILURES
            if (isConfirmedOffline && now - lastFail < failureBackoffMs) {
                Timber.tag(TAG).d("Skipping device $deviceId (backoff ${(failureBackoffMs - (now - lastFail))}ms left)")
                return@withContext
            }
            val lastAttempt = lastAttemptTimeMs[deviceId] ?: 0L
            if (now - lastAttempt < attemptMinIntervalMs) {
                Timber.tag(TAG).v("Debouncing attempt for $deviceId (interval ${(attemptMinIntervalMs - (now - lastAttempt))}ms left)")
                return@withContext
            }
        } else {
            // Forced attempt: clear previous failure timing so item can re-enable instantly
            lastFailureTimeMs[deviceId] = 0L
        }
        lastAttemptTimeMs[deviceId] = now
        try {
            val connected = ChipClient.probeDeviceConnection(this@MatterDemoActivity, deviceId)
            if (!isDeviceStatusProbeAllowed(deviceId)) {
                return@withContext
            }
            if (connected) {
                consecutiveFailures.remove(deviceId)
                SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, true)
                updateListIfVisibleSingle(deviceId, true)
            } else {
                recordProbeFailure(deviceId, forceAttempt)
            }
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            if (!isDeviceStatusProbeAllowed(deviceId)) {
                return@withContext
            }
            Timber.tag(TAG).e(ex, "Unexpected exception probing device $deviceId")
            recordProbeFailure(deviceId, forceAttempt)
        }
    }

    /**
     * A manual refresh is an explicit request for the current state, so a single failed probe is
     * reported straight away. Background polls wait for a second failure to keep a momentary
     * network hiccup from greying out a device that is still there.
     */
    private fun recordProbeFailure(
        deviceId: Long,
        forceAttempt: Boolean,
    ) {
        lastFailureTimeMs[deviceId] = System.currentTimeMillis()
        val failures = (consecutiveFailures[deviceId] ?: 0) + 1
        if (forceAttempt || failures >= OFFLINE_CONFIRMATION_FAILURES) {
            consecutiveFailures[deviceId] = maxOf(failures, OFFLINE_CONFIRMATION_FAILURES)
            markDeviceOffline(deviceId)
        } else {
            consecutiveFailures[deviceId] = failures
            Timber.tag(TAG).d("Device $deviceId probe failed once; awaiting confirmation")
        }
    }

    private fun isDeviceStatusProbeAllowed(deviceId: Long): Boolean = deviceStatusPollingEnabled && deviceId != activeControlDeviceId

    private fun pauseDeviceStatusPolling(activeDeviceId: Long? = null) {
        deviceStatusPollingEnabled = false
        activeControlDeviceId = activeDeviceId
        pollJob?.cancel()
        pollInProgress = false
    }

    private fun resumeDeviceStatusPolling() {
        deviceStatusPollingEnabled = true
        activeControlDeviceId = null
    }

    private fun updateDeviceStatusPollingForVisibleFragment() {
        val top = supportFragmentManager.findFragmentById(R.id.matter_container)
        when (top) {
            is MatterScannedResultFragment -> resumeDeviceStatusPolling()
            is MatterScannerFragment -> pauseDeviceStatusPolling()
            null -> Unit
            else -> pauseDeviceStatusPolling(activeControlDeviceId)
        }
    }

    private fun updateListIfVisibleSingle(
        deviceId: Long,
        isOnline: Boolean,
    ) {
        val fragment =
            supportFragmentManager.findFragmentById(
                R.id.matter_container,
            ) as? com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment
        fragment?.applyDeviceOnlineStatus(deviceId, isOnline)
    }

    // Removed heavy fragment recreation from incremental updates; keep method for full rebuild if needed elsewhere.
    private fun updateListIfVisibleFull() {
        val fragment = supportFragmentManager.findFragmentById(R.id.matter_container)
        if (fragment is com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment) {
            fragment.refreshAllFromPrefs()
        }
    }

    private fun markDeviceOffline(deviceId: Long) {
        SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, false)
        updateListIfVisibleSingle(deviceId, false)
    }

    override fun onDestroy() {
        MatterSessionState.isDeviceConnected = false
        if (!sessionArchived) {
            runBlocking {
                archiveSessionIfNeeded(END_REASON_DESTROY)
            }
        }
        super.onDestroy()
        stopPeriodicOperation()
    }

    fun hideQRScanner() {
        binding.scanQRCode.visibility = View.GONE
        binding.refresh.visibility = View.GONE
        refreshLogsButtonVisibility()
    }

    fun showQRScanner() {
        if (isLogVisible) return
        binding.scanQRCode.visibility = View.VISIBLE
        binding.refresh.visibility = View.VISIBLE
        refreshLogsButtonVisibility()
    }

    private fun showFragment(
        fragment: Fragment,
        tag: String? = null,
    ) {
        val fManager = supportFragmentManager
        val fTransaction = fManager.beginTransaction()

        fTransaction
            .replace(binding.matterContainer.id, fragment, tag)
            .addToBackStack(null)
            .commit()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(MatterScannerFragment.ARG_PROVISION_NETWORK_TYPE, networkType?.name)

        super.onSaveInstanceState(outState)
    }

    override fun onCommissionCompleteLoadData(matterScannedResultModel: MatterScannedResultModel) {
        Timber.tag(TAG).e("on commission complete add $matterScannedResultModel ")
        updateActiveDeviceType(matterScannedResultModel.deviceType)
        scannedDeviceList.add(matterScannedResultModel)
        SharedPrefsUtils.saveDevicesToPref(mPrefs, scannedDeviceList)
        sendToScanResultFragment()
    }

    private fun sendToScanResultFragment() {
        val bundle = Bundle()
        scannedDeviceList = SharedPrefsUtils.retrieveSavedDevices(mPrefs)
        bundle.putParcelableArrayList(ARG_DEVICE_LIST, scannedDeviceList)
        val fragment = MatterScannedResultFragment.newInstance()
        fragment.arguments = bundle
        supportFragmentManager
            .beginTransaction()
            .replace(
                binding.matterContainer.id,
                fragment,
                fragment.javaClass.simpleName,
            ).commit()
    }

    override fun navigateToDemo(
        matterDemoFragment: Fragment,
        model: MatterScannedResultModel,
    ) {
        pauseDeviceStatusPolling(model.deviceId)
        updateActiveDeviceType(model.deviceType)
        val transport = resolveCommissionedVia(model)
        activeNetworkType = transport
        refreshMatterDemoTitle()
        val deviceTypeLabel = MatterDeviceTypeLabelResolver.label(this, model.deviceType)
        when (matterDemoFragment) {
            is MatterLightFragment -> {
                onMatterLightControlOpened(
                    deviceName = model.matterName,
                    nodeId = model.deviceId,
                    deviceType = model.deviceType,
                    deviceTypeLabel = deviceTypeLabel,
                    commissionedVia = transport,
                )
            }

            is MatterPlugFragment -> {
                onMatterPlugControlOpened(
                    deviceName = model.matterName,
                    nodeId = model.deviceId,
                    deviceType = model.deviceType,
                    deviceTypeLabel = deviceTypeLabel,
                    commissionedVia = transport,
                )
            }

            is MatterDishwasherFragment -> {
                onMatterDishwasherControlOpened(
                    deviceName = model.matterName,
                    nodeId = model.deviceId,
                    deviceType = model.deviceType,
                    deviceTypeLabel = deviceTypeLabel,
                    commissionedVia = transport,
                )
            }

            is MatterDoorLockFragment -> {
                onMatterDoorControlOpened(
                    deviceName = model.matterName,
                    nodeId = model.deviceId,
                    deviceType = model.deviceType,
                    deviceTypeLabel = deviceTypeLabel,
                    commissionedVia = transport,
                )
            }

            is MatterAirQualitySensorFragment -> {
                onMatterAirQualityControlOpened(
                    deviceName = model.matterName,
                    nodeId = model.deviceId,
                    deviceType = model.deviceType,
                    deviceTypeLabel = deviceTypeLabel,
                    commissionedVia = transport,
                )
            }

            is MatterContactSensorFragment -> {
                onMatterContactSensorControlOpened(
                    deviceName = model.matterName,
                    nodeId = model.deviceId,
                    deviceType = model.deviceType,
                    deviceTypeLabel = deviceTypeLabel,
                    commissionedVia = transport,
                )
            }

            is MatterOccupancySensorFragment -> {
                onMatterOccupancySensorControlOpened(
                    deviceName = model.matterName,
                    nodeId = model.deviceId,
                    deviceType = model.deviceType,
                    deviceTypeLabel = deviceTypeLabel,
                    commissionedVia = transport,
                )
            }

            is MatterMultipleSensorFragment -> {
                onMatterMultipleSensorControlOpened(
                    deviceName = model.matterName,
                    nodeId = model.deviceId,
                    deviceType = model.deviceType,
                    deviceTypeLabel = deviceTypeLabel,
                    commissionedVia = transport,
                )
            }

            is MatterLightControlSwitchFragment -> {
                onMatterSwitchControlOpened(
                    deviceName = model.matterName,
                    nodeId = model.deviceId,
                    deviceType = model.deviceType,
                    deviceTypeLabel = deviceTypeLabel,
                    commissionedVia = transport,
                )
            }

            is MatterOvenFragment -> {
                onMatterOvenControlOpened(
                    deviceName = model.matterName,
                    nodeId = model.deviceId,
                    deviceType = model.deviceType,
                    deviceTypeLabel = deviceTypeLabel,
                    commissionedVia = transport,
                )
            }

            is MatterRangeHoodFragment -> {
                onMatterRangeHoodControlOpened(
                    deviceName = model.matterName,
                    nodeId = model.deviceId,
                    deviceType = model.deviceType,
                    deviceTypeLabel = deviceTypeLabel,
                    commissionedVia = transport,
                )
            }

            is EVFragment -> {
                onMatterEvseControlOpened(
                    deviceName = model.matterName,
                    nodeId = model.deviceId,
                    deviceType = model.deviceType,
                    deviceTypeLabel = deviceTypeLabel,
                    commissionedVia = transport,
                )
            }

            is MatterThermostatFragment -> {
                onMatterThermostatControlOpened(
                    deviceName = model.matterName,
                    nodeId = model.deviceId,
                    deviceType = model.deviceType,
                    deviceTypeLabel = deviceTypeLabel,
                    commissionedVia = transport,
                )
            }

            is MatterWindowCoverFragment -> {
                onMatterWindowCoverControlOpened(
                    deviceName = model.matterName,
                    nodeId = model.deviceId,
                    deviceType = model.deviceType,
                    deviceTypeLabel = deviceTypeLabel,
                    commissionedVia = transport,
                )
            }

            is MatterTemperatureSensorFragment -> {
                onMatterTemperatureSensorControlOpened(
                    deviceName = model.matterName,
                    nodeId = model.deviceId,
                    deviceType = model.deviceType,
                    deviceTypeLabel = deviceTypeLabel,
                    commissionedVia = transport,
                )
            }
        }
        val bundle = Bundle()
        bundle.putParcelable(ARG_DEVICE_MODEL, model)
        matterDemoFragment.arguments = bundle

        supportFragmentManager
            .beginTransaction()
            .replace(
                binding.matterContainer.id,
                matterDemoFragment,
                matterDemoFragment.javaClass.simpleName,
            ).addToBackStack(null)
            .commit()
    }

    private fun backHandler() {
        val bundle = Bundle()
        scannedDeviceList = SharedPrefsUtils.retrieveSavedDevices(mPrefs)
        bundle.putParcelableArrayList(ARG_DEVICE_LIST, scannedDeviceList)

        val fragment = MatterScannedResultFragment.newInstance()
        fragment.arguments = bundle
        supportFragmentManager
            .beginTransaction()
            .replace(
                binding.matterContainer.id,
                fragment,
                fragment.javaClass.simpleName,
            ).addToBackStack(null)
            .commit()
    }

    override fun onBackHandler() {
        backHandler()
    }

    private fun processHomeAsUpAction() {
        if (consumeActivityLogBack()) return
        val top = supportFragmentManager.findFragmentById(R.id.matter_container)
        when {
            top is MatterScannedResultFragment -> finishDemo(END_REASON_USER_EXIT)
            top is MatterDishwasherFragment -> top.handleDishwasherBackNavigationUI()
            supportFragmentManager.backStackEntryCount > 0 -> supportFragmentManager.popBackStack()
            else -> finishDemo(END_REASON_USER_EXIT)
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        processHomeAsUpAction()
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        when (item.itemId) {
            android.R.id.home -> {
                processHomeAsUpAction()
                true
            }

            else -> {
                super.onOptionsItemSelected(item)
            }
        }

    companion object {
        private const val TAG = "MatterDemoActivity"
        private const val ARG_DEVICE_LIST = "device_list"
        private const val ARG_DEVICE_MODEL = "device_model"
        private const val DELAY_TIMEOUT = 8000L
        private const val OFFLINE_CONFIRMATION_FAILURES = 2
        private const val END_REASON_USER_EXIT = "user_exit"
        private const val END_REASON_DESTROY = "activity_destroyed"
        const val MATTER_PREF = "your_preference_name"
    }
}
