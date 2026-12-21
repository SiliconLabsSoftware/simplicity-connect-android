package com.siliconlabs.bledemo.features.demo.cbap.ui.activities

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.MenuItem
import android.view.View
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.viewModels
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.databinding.ActivityCbapMainBinding
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogDemoTypes
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogRepository
import com.siliconlabs.bledemo.features.activity_log.data.CbapLogBucket
import com.siliconlabs.bledemo.features.activity_log.host.ActivityLogCoordinator
import com.siliconlabs.bledemo.features.activity_log.host.ActivityLogHost
import com.siliconlabs.bledemo.features.activity_log.ui.LogFragment
import com.siliconlabs.bledemo.features.demo.cbap.base.BaseActivity
import com.siliconlabs.bledemo.features.demo.cbap.ble.BleManager
import com.siliconlabs.bledemo.features.demo.cbap.ble.cbap.CertificateImport
import com.siliconlabs.bledemo.features.demo.cbap.ui.fragments.CertificateFragment
import com.siliconlabs.bledemo.features.demo.cbap.ui.fragments.HomeFragment
import com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel.CbapUiLog
import com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel.CertType
import com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel.CertificateItem
import com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel.CertificateStore
import com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel.CertificateViewModel
import com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel.MainViewModel
import com.siliconlabs.bledemo.features.demo.cbap.ui.views.BaseAlertDialog
import com.siliconlabs.bledemo.features.demo.cbap.ui.views.BluetoothEnableBar
import com.siliconlabs.bledemo.features.demo.cbap.ui.views.LocationInfoDialog
import com.siliconlabs.bledemo.features.demo.cbap.ui.views.SelectDeviceDialog
import com.siliconlabs.bledemo.features.demo.cbap.utils.CbapActivityLogFormatter
import com.siliconlabs.bledemo.utils.AppUtil
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.util.UUID
import javax.inject.Inject

@AndroidEntryPoint
@SuppressLint("MissingPermission")
class CbapDemoActivity :
    BaseActivity(),
    SelectDeviceDialog.OnDeviceConnectionListening,
    ActivityLogHost {
    // View binding for activity layout
    private lateinit var binding: ActivityCbapMainBinding

    // Custom bar to enable Bluetooth
    private lateinit var bluetoothEnableBar: BluetoothEnableBar

    // BLE manager for handling Bluetooth operations
    private lateinit var bleManager: BleManager

    // Main ViewModel for UI state
    private val mainViewModel: MainViewModel by viewModels()

    // Shared certificate state; launch routes Home only when all defaults are confirmed
    private val certificateViewModel: CertificateViewModel by viewModels()

    /** One-shot cold-start routing after certificates finish loading. */
    private var allowInitialCertificateRouting = false

    @Inject lateinit var activityLogRepository: ActivityLogRepository

    @Inject lateinit var activityLogCoordinator: ActivityLogCoordinator

    private lateinit var activityLogFormatter: CbapActivityLogFormatter

    private var currentSessionId: String? = null
    private var sessionStartTime: Long = 0L
    private var sessionArchived = false
    private var isLogVisible = false
    private var selectedLogBucket = CbapLogBucket.CENTRAL

    /**
     * High-priority back handler while live Activity Log is open.
     * Without re-prioritizing this callback, system back can pop [LogFragment]
     * via [androidx.fragment.app.FragmentManager.popBackStack] and leave demo content GONE.
     */
    private val logOverlayBackCallback =
        object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                hideLiveActivityLog()
            }
        }

    // Notification channel ID for pairing
    private val pairingChannelId = "PAIRING_CHANNEL"

    private var displayedPasskey: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createPairingNotificationChannel() // Setup notification channel

        binding = ActivityCbapMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        activityLogFormatter = CbapActivityLogFormatter(this)

        // Match MatterDemoActivity chrome (fake status bar + toolbar + edge-to-edge)
        AppUtil.setEdgeToEdge(window, this)
        applyNavigationBarInsets()
        setSupportActionBar(binding.toolbar)
        supportActionBar?.apply {
            setHomeAsUpIndicator(R.drawable.matter_back)
            setDisplayHomeAsUpEnabled(true)
            title = getString(R.string.cbap_demo_title)
        }

        beginActivityLogSessionIfNeeded()
        setupBackNavigation()
        setupLogBucketTabListeners()

        binding.showLogs.setOnClickListener {
            showActivityLog()
        }

        // Demo tile: all defaults confirmed → Home; otherwise Certificate setup.
        // Wait for DB load so hasAllDefaults is accurate before choosing root.
        allowInitialCertificateRouting = savedInstanceState == null
        certificateViewModel.init(applicationContext)
        certificateViewModel.hasLoaded.observe(this) { loaded ->
            if (loaded == true) {
                routeInitialRootForCertificates()
            }
        }

        binding.addCertificateImg.setOnClickListener {
            openCertificateFromHome()
        }

        supportFragmentManager.addOnBackStackChangedListener {
            updateToolbarForCurrentFragment()
            syncUiAfterLogBackStackChange()
        }

        if (savedInstanceState != null) {
            updateToolbarForCurrentFragment()
        }

        // Request required BLE permissions in one shot (avoid short-circuit chain)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val needed = mutableListOf<String>()
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN)
                != PackageManager.PERMISSION_GRANTED
            ) {
                needed += Manifest.permission.BLUETOOTH_SCAN
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED
            ) {
                needed += Manifest.permission.BLUETOOTH_CONNECT
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_ADVERTISE)
                != PackageManager.PERMISSION_GRANTED
            ) {
                needed += Manifest.permission.BLUETOOTH_ADVERTISE
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED
            ) {
                needed += Manifest.permission.ACCESS_FINE_LOCATION
            }
            if (needed.isNotEmpty()) {
                ActivityCompat.requestPermissions(this, needed.toTypedArray(), 700)
            }
        } else {
            askForLocationPermission()
        }

        bleManager = BleManager(this)
        // Listen for Bluetooth state changes
        bleManager.onBluetoothStateChanged = { enabled ->
            Timber.i("[CbapDemoActivity] Bluetooth state changed: enabled=$enabled")
            if (enabled) bluetoothEnableBar.hide() else bluetoothEnableBar.show()
        }
        // Listen for bond state changes
        bleManager.onBondStateChanged = {
            Timber.i("[CbapDemoActivity] Bond state changed")
        }
        bleManager.registerReceivers()

        bluetoothEnableBar = binding.bluetoothEnable.root
        bluetoothEnableBar.setOmBluetoothEnableButtonClickListener {
            bluetoothEnableBar.changeEnableBluetoothAdapterToConnecting()
            val enableBtIntent = Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)
            startActivity(enableBtIntent)
        }

        // Enable location button click
        binding.enableLocation.setOnClickListener {
            Timber.i("[CbapDemoActivity] enableLocation clicked")
            val enableLocationIntent = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            startActivity(enableLocationIntent)
        }

        // Show location info dialog
        binding.locationInfo.setOnClickListener {
            Timber.i("[CbapDemoActivity] locationInfo clicked")
            LocationInfoDialog().show(supportFragmentManager, "location_info_dialog")
        }

        // Observe ViewModel flows and LiveData
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    mainViewModel.showSelectDeviceDialog.collect {
                        Timber.i("[CbapDemoActivity] Showing SelectDeviceDialog from shared flow")
                        val profilesInfo =
                            listOf(Pair(R.string.cbap_demo_title, R.string.cbap_plus_service_name))
                        val selectDeviceDialog =
                            SelectDeviceDialog.newDialog(
                                R.string.cbap_dialog_cbap_title,
                                R.string.cbap_dialog_cbap_description,
                                profilesInfo,
                            )
                        selectDeviceDialog.callback =
                            object : SelectDeviceDialog.Callback {
                                override fun onCancel() {
                                    mainViewModel.onScanDialogCancelled()
                                }
                            }
                        selectDeviceDialog.show(supportFragmentManager, "show to connect")
                    }
                }
                launch {
                    mainViewModel.passkeyEvents.collect { event ->
                        val shortId = event.address.takeLast(5)
                        showPasskey("%06d".format(event.passkey))
                    }
                }
                launch {
                    mainViewModel.uiLogs.collect { log ->
                        bridgeUiLogToActivityLog(log)
                    }
                }
                launch {
                    mainViewModel.dismissConnectingOverlay.collect {
                        dismissModalDialog()
                    }
                }
            }
        }
        refreshLogsButtonVisibility()
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, logOverlayBackCallback)
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (consumeActivityLogBack()) return
                    val current =
                        supportFragmentManager.findFragmentById(binding.fragmentContainer.id)
                    // Certificate back must return to CBAP Home even while advertising/connected.
                    // Do not treat it as "exit peripheral → Demo".
                    if (current is CertificateFragment) {
                        handleCertificateBackPressed()
                        return
                    }
                    if (mainViewModel.currentMode.value == MainViewModel.Mode.ADVERTISING) {
                        val homeFragment = current as? HomeFragment

                        homeFragment?.showPeripheralLoading()

                        lifecycleScope.launch {
                            delay(4000)
                            homeFragment?.hidePeripheralLoading()
                            exitToDemoScreen(END_REASON_CONNECTION_TIMEOUT)
                        }
                        return
                    }
                    if (supportFragmentManager.backStackEntryCount > 0) {
                        supportFragmentManager.popBackStack()
                        return
                    }
                    finishCbap(END_REASON_USER_EXIT)
                }
            },
        )
    }

    /**
     * Back from Certificate: require all five defaults, then chain-validate them.
     * Incomplete or invalid → stay and show dialog (never silently navigate away).
     */
    private fun handleCertificateBackPressed() {
        // Avoid false "incomplete" while defaults are still loading from DB
        if (certificateViewModel.hasLoaded.value != true) {
            finishCbap(END_REASON_USER_EXIT)
            return
        }
        if (!CertificateStore.hasAllDefaults) {
            showCertificatesNotConfirmedDialog()
            return
        }
        lifecycleScope.launch {
            val error =
                withContext(Dispatchers.IO) {
                    CertificateImport.validateDefaultCertificates(this@CbapDemoActivity)
                }
            if (error != null) {
                showCertificateValidationErrorDialog(error)
                return@launch
            }
            navigateFromCertificateToHome()
        }
    }

    private fun navigateFromCertificateToHome() {
        if (supportFragmentManager.backStackEntryCount > 0) {
            // Opened from Home via cert tile — return to Home
            supportFragmentManager.popBackStack()
        } else {
            // Certificate was root (cold start) — go to CBAP Home
            showHomeAsRoot()
        }
    }

    private fun consumeActivityLogBack(): Boolean {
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
            restoreDemoUiAfterLogClosed()
        }
    }

    private fun restoreDemoUiAfterLogClosed() {
        isLogVisible = false
        logOverlayBackCallback.isEnabled = false
        binding.logFragmentContainer.visibility = View.GONE
        binding.demoContentContainer.visibility = View.VISIBLE
        updateToolbarForCurrentFragment()
        refreshLogsButtonVisibility()
    }

    private fun beginActivityLogSessionIfNeeded() {
        if (currentSessionId != null) return
        val sessionId = UUID.randomUUID().toString()
        currentSessionId = sessionId
        sessionStartTime = System.currentTimeMillis()
        sessionArchived = false
        activityLogRepository.clearCbapLiveLogs(sessionId)
        CbapLogBucket.entries.forEach { bucket ->
            seedActivityLogBucketMarkers(sessionId, bucket)
        }
        observeCertificateAttachments()
    }

    private fun seedActivityLogBucketMarkers(
        sessionId: String,
        bucket: CbapLogBucket,
    ) {
        activityLogRepository.addCbapDemoStartedEntry(sessionId, bucket, sessionStartTime)
        activityLogRepository.addCbapSeedEntry(
            sessionId,
            bucket,
            activityLogFormatter.sessionOpenedEntry(),
        )
        logAttachedCertificatesToActivityLog(sessionId, bucket)
    }

    private fun logAttachedCertificatesToActivityLog(
        sessionId: String,
        bucket: CbapLogBucket,
    ) {
        activityLogFormatter.attachedCertificatesEntries().forEach { entry ->
            activityLogRepository.addCbapSeedEntry(sessionId, bucket, entry)
        }
    }

    private var certificateAttachmentObserversRegistered = false
    private val lastLoggedCertificateUris = mutableMapOf<CertType, String>()

    private fun observeCertificateAttachments() {
        if (certificateAttachmentObserversRegistered) return
        certificateAttachmentObserversRegistered = true
        // Seed with current attachments so LiveData re-delivery after session start is not duplicated.
        CertificateStore.defaultRoot?.uri?.toString()?.let {
            lastLoggedCertificateUris[CertType.ROOT] = it
        }
        CertificateStore.defaultFactory?.uri?.toString()?.let {
            lastLoggedCertificateUris[CertType.FACTORY] = it
        }
        CertificateStore.defaultBatch?.uri?.toString()?.let {
            lastLoggedCertificateUris[CertType.BATCH] = it
        }
        CertificateStore.defaultDevice?.uri?.toString()?.let {
            lastLoggedCertificateUris[CertType.DEVICE] = it
        }
        CertificateStore.defaultDevicePrivateKey?.uri?.toString()?.let {
            lastLoggedCertificateUris[CertType.PRIVATE_KEY] = it
        }
        certificateViewModel.defaultRoot.observe(this) { item ->
            item?.let { logCertificateAttachmentChange(it) }
        }
        certificateViewModel.defaultFactory.observe(this) { item ->
            item?.let { logCertificateAttachmentChange(it) }
        }
        certificateViewModel.defaultBatch.observe(this) { item ->
            item?.let { logCertificateAttachmentChange(it) }
        }
        certificateViewModel.defaultDevice.observe(this) { item ->
            item?.let { logCertificateAttachmentChange(it) }
        }
        certificateViewModel.defaultDevicePrivateKey.observe(this) { item ->
            item?.let { logCertificateAttachmentChange(it) }
        }
    }

    private fun logCertificateAttachmentChange(item: CertificateItem) {
        val sessionId = currentSessionId ?: return
        if (sessionArchived) return
        val uri = item.uri.toString()
        if (lastLoggedCertificateUris[item.type] == uri) return
        lastLoggedCertificateUris[item.type] = uri
        val entry = activityLogFormatter.certificateAttachedEntry(item)
        CbapLogBucket.entries.forEach { bucket ->
            activityLogRepository.addCbapCentralRequestEntry(sessionId, bucket, entry)
        }
        refreshVisibleLogFragment()
    }

    private fun setupLogBucketTabListeners() {
        binding.tvLogCentralTab.setOnClickListener {
            selectLogBucketTab(CbapLogBucket.CENTRAL, binding.tvLogCentralTab)
        }
        binding.tvLogPeripheralTab.setOnClickListener {
            selectLogBucketTab(CbapLogBucket.PERIPHERAL, binding.tvLogPeripheralTab)
        }
    }

    private fun selectLogBucketTab(
        bucket: CbapLogBucket,
        selectedTab: TextView,
    ) {
        selectedLogBucket = bucket
        setTabUnselected(binding.tvLogCentralTab)
        setTabUnselected(binding.tvLogPeripheralTab)
        setTabSelected(selectedTab)
        refreshVisibleLogFragment()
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

    private fun bucketTabView(bucket: CbapLogBucket): TextView =
        when (bucket) {
            CbapLogBucket.CENTRAL -> binding.tvLogCentralTab
            CbapLogBucket.PERIPHERAL -> binding.tvLogPeripheralTab
        }

    private fun showActivityLog() {
        beginActivityLogSessionIfNeeded()
        val sessionId = currentSessionId ?: return
        activityLogCoordinator.showCbapLogFragment(
            activity = this,
            containerId = R.id.log_fragment_host,
            containerView = binding.logFragmentContainer,
            sessionId = sessionId,
            bucket = selectedLogBucket,
            host = this,
        )
    }

    private fun refreshVisibleLogFragment() {
        if (!isLogVisible) return
        findLiveLogFragment()?.let { fragment ->
            fragment.updateCbapBucket(selectedLogBucket)
            fragment.refreshCbapEntries()
            fragment.refreshConnectionState()
        }
    }

    private fun bridgeUiLogToActivityLog(log: CbapUiLog) {
        val sessionId = currentSessionId ?: return
        if (sessionArchived) return
        activityLogRepository.addCbapCentralRequestEntry(
            sessionId,
            log.bucket,
            activityLogFormatter.fromUiLog(log.isHighlight, log.message),
        )
        if (isLogVisible && log.bucket == selectedLogBucket) {
            findLiveLogFragment()?.refreshCbapEntries()
        }
    }

    private fun refreshLogsButtonVisibility() {
        val onCertificate =
            supportFragmentManager.findFragmentById(binding.fragmentContainer.id) is CertificateFragment
        binding.showLogs.visibility =
            if (isLogVisible || onCertificate) View.GONE else View.VISIBLE
    }

    override fun onLogFragmentShown() {
        isLogVisible = true
        binding.demoContentContainer.visibility = View.GONE
        binding.logFragmentContainer.visibility = View.VISIBLE
        selectLogBucketTab(selectedLogBucket, bucketTabView(selectedLogBucket))
        supportActionBar?.title = activityLogFormatter.demoName()
        binding.toolbar.title = activityLogFormatter.demoName()
        hideAddCertificateIcon()
        prioritizeLogOverlayBackCallback()
        refreshLogsButtonVisibility()
        findLiveLogFragment()?.refreshConnectionState()
    }

    override fun onLogFragmentHidden() {
        restoreDemoUiAfterLogClosed()
    }

    override fun getLiveLogDeviceAddress(): String? = currentSessionId?.let { "cbap:$it" }

    override fun isLogHostDeviceConnected(): Boolean = mainViewModel.isAnyPeerConnected()

    override fun suppressDisconnectedPrompt(): Boolean = true

    override fun onLiveActivityLogCleared() {
        if (sessionArchived) return
        val sessionId = currentSessionId ?: return
        seedActivityLogBucketMarkers(sessionId, selectedLogBucket)
        findLiveLogFragment()?.refreshCbapEntries()
        findLiveLogFragment()?.refreshConnectionState()
    }

    private suspend fun archiveSessionIfNeeded(endReason: String) {
        if (sessionArchived) return
        val sessionId = currentSessionId ?: return
        val entries = activityLogRepository.buildCbapArchiveEntries(sessionId)
        if (entries.isEmpty()) {
            sessionArchived = true
            return
        }
        val stopDescription =
            getString(
                R.string.activity_log_demo_stopped_description,
                activityLogFormatter.demoName(),
            )
        CbapLogBucket.entries.forEach { bucket ->
            if (!activityLogRepository.hasCbapDemoStoppedEntry(sessionId, bucket)) {
                activityLogRepository.addCbapDemoStoppedEntry(
                    sessionId,
                    bucket,
                    stopDescription,
                )
            }
        }
        val deviceLabel =
            activityLogFormatter.deviceLabel(
                centralAddresses = mainViewModel.connectedDevices.value.keys,
                peripheralPeerAddress = mainViewModel.connectedCentral.value?.address,
                wasAdvertising = mainViewModel.wasOrIsAdvertising(),
            )
        val session =
            activityLogRepository.buildArchiveSession(
                id = sessionId,
                demoType = ActivityLogDemoTypes.CBAP,
                demoName = activityLogFormatter.demoName(),
                deviceName = deviceLabel,
                deviceAddress = "cbap:$sessionId",
                startedAt = sessionStartTime,
                endedAt = System.currentTimeMillis(),
                endReason = endReason,
                lifecycleStopInfo = getString(R.string.activity_log_session_ended, endReason),
                entries = activityLogRepository.buildCbapArchiveEntries(sessionId),
            )
        activityLogCoordinator.finalizeDemoSession(session)
        sessionArchived = true
    }

    /** Leave CBAP and return to the main demo screen. */
    fun exitToDemoScreen(endReason: String = END_REASON_USER_EXIT) {
        finishCbap(endReason)
    }

    private fun finishCbap(endReason: String) {
        if (isLogVisible || findLiveLogFragment() != null) {
            hideLiveActivityLog()
        }
        lifecycleScope.launch {
            archiveSessionIfNeeded(endReason)
            finish()
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        if (item.itemId == android.R.id.home) {
            onBackPressedDispatcher.onBackPressed()
            true
        } else {
            super.onOptionsItemSelected(item)
        }

    override fun onResume() {
        Timber.i("[CbapDemoActivity] onResume")
        super.onResume()
        if (!bleManager.isBluetoothCurrentlyEnabled()) {
            bluetoothEnableBar.show()
        } else {
            bluetoothEnableBar.hide()
        }
        updateLocationBanner()
        bleManager.registerReceivers()
    }

    private fun updateLocationBanner() {
        val locationManager = getSystemService(LOCATION_SERVICE) as LocationManager
        val enabled = LocationManagerCompat.isLocationEnabled(locationManager)
        binding.locationDisabled.visibility = if (enabled) View.GONE else View.VISIBLE
    }

    /**
     * With edge-to-edge, pad the demo content so action buttons (Start Advertisement /
     * Scan Device) sit above the system navigation bar when one is present.
     * If navigationBars inset is 0, no extra bottom padding is applied.
     */
    private fun applyNavigationBarInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.demoContentContainer) { view, insets ->
            val navBottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            view.updatePadding(bottom = navBottom)
            insets
        }
        ViewCompat.requestApplyInsets(binding.demoContentContainer)
    }

    override fun onDestroy() {
        if (!sessionArchived) {
            runBlocking {
                archiveSessionIfNeeded(END_REASON_DESTROY)
            }
        }
        bleManager.unregisterReceivers()
        super.onDestroy()
    }

    override fun onDeviceConnected(bleDevice: BluetoothDevice) {
        Timber.d("[CbapDemoActivity] Device connected: name=${bleDevice.name}, address=${bleDevice.address}")
        mainViewModel.onDeviceConnected(bleDevice)
    }

    /**
     * In-screen passkey bar, same role as the iOS banner. The system pairing dialog
     * still appears on its own; dismiss only affects this bar.
     */
    private fun showPasskey(
        code: String,
        deviceShortId: String? = null,
    ) {
        if (isFinishing || isDestroyed) return
        displayedPasskey = code
        binding.passkeyCode.text = if (deviceShortId != null) "$code ($deviceShortId)" else code
        binding.passkeyCopied.visibility = View.GONE
        binding.passkeyBar.visibility = View.VISIBLE
        binding.passkeyToolbarCopy.visibility = View.GONE
        val title =
            if (deviceShortId != null) {
                getString(R.string.cbap_passkey_toolbar_title, "$code ($deviceShortId)")
            } else {
                getString(R.string.cbap_passkey_toolbar_title, code)
            }
        supportActionBar?.title = title
        binding.toolbar.title = title
        binding.passkeyCode.setOnClickListener(null)
        binding.passkeyToolbarCopy.setOnClickListener(null)
        binding.passkeyDismiss.setOnClickListener { dismissPasskeyBar() }
    }

    private fun dismissPasskeyBar() {
        displayedPasskey = null
        binding.passkeyBar.visibility = View.GONE
        binding.passkeyCopied.visibility = View.GONE
        binding.passkeyToolbarCopy.visibility = View.GONE
        updateToolbarForCurrentFragment()
    }

    private fun createPairingNotificationChannel() {
        val name = getString(R.string.cbap_pairing_channel_name)
        val descriptionText = getString(R.string.cbap_pairing_channel_desc)
        val importance = NotificationManager.IMPORTANCE_HIGH
        val channel =
            NotificationChannel(pairingChannelId, name, importance).apply {
                description = descriptionText
            }
        val notificationManager: NotificationManager =
            getSystemService(NotificationManager::class.java)
        notificationManager.createNotificationChannel(channel)
    }

    override fun onStop() {
        super.onStop()
        Timber.w("onStop")
    }

    fun hideAddCertificateIcon() {
        binding.addCertificateImg.visibility = View.GONE
    }

    fun showAddCertificateIcon() {
        if (isLogVisible) return
        binding.addCertificateImg.visibility = View.VISIBLE
    }

    fun updateTitleHome() {
        val title = getString(R.string.cbap_demo_title)
        supportActionBar?.title = title
        binding.toolbar.title = title
    }

    fun updateCertificateTile() {
        val title = getString(R.string.cbap_cert_tile)
        supportActionBar?.title = title
        binding.toolbar.title = title
    }

    private fun updateToolbarForCurrentFragment() {
        if (displayedPasskey != null) return
        if (isLogVisible) {
            hideAddCertificateIcon()
            supportActionBar?.title = activityLogFormatter.demoName()
            binding.toolbar.title = activityLogFormatter.demoName()
            return
        }
        when (supportFragmentManager.findFragmentById(binding.fragmentContainer.id)) {
            is CertificateFragment -> {
                updateCertificateTile()
                hideAddCertificateIcon()
            }

            else -> {
                updateTitleHome()
                showAddCertificateIcon()
            }
        }
        refreshLogsButtonVisibility()
    }

    /**
     * Cold start from Demo tile:
     * - All five defaults present AND chain-valid → CBAP Home
     * - Missing defaults or invalid default chain → Certificate screen
     *   (e.g. user set a dummy default, then exited / killed the app)
     */
    private fun routeInitialRootForCertificates() {
        if (!allowInitialCertificateRouting) return
        allowInitialCertificateRouting = false
        if (!CertificateStore.hasAllDefaults) {
            showCertificateAsRoot()
            return
        }
        lifecycleScope.launch {
            val error =
                withContext(Dispatchers.IO) {
                    CertificateImport.validateDefaultCertificates(this@CbapDemoActivity)
                }
            if (error != null) {
                showCertificateAsRoot()
            } else {
                showHomeAsRoot()
            }
        }
    }

    /** Opens Certificate above Home. Must use commit() — commitNow() forbids addToBackStack. */
    private fun openCertificateFromHome() {
        if (supportFragmentManager.findFragmentById(binding.fragmentContainer.id) is CertificateFragment) {
            return
        }
        supportFragmentManager
            .beginTransaction()
            .replace(binding.fragmentContainer.id, CertificateFragment())
            .addToBackStack(TAG_CERTIFICATE)
            .commit()
    }

    private fun showCertificatesNotConfirmedDialog() {
        val missing = CertificateStore.missingDefaultsDescription
        val message =
            if (missing.isBlank()) {
                getString(R.string.cbap_add_certificate_first)
            } else {
                getString(R.string.cbap_certificates_not_confirmed, missing)
            }
        BaseAlertDialog.showConfirm(
            context = this,
            title = getString(R.string.cbap_cert_tile),
            message = message,
            // OK stays on Certificate; Cancel leaves CBAP to Demo
            positiveText = getString(R.string.button_ok),
            negativeText = getString(R.string.cancel),
            onConfirm = null, // Stay on Certificate screen
            onCancel = { finishCbap(END_REASON_USER_EXIT) },
        )
    }

    /**
     * Validation failed when leaving Certificate:
     * OK → stay on Certificate so the user can fix defaults;
     * No → exit certificate management to Demo/Home (selections remain persisted).
     */
    private fun showCertificateValidationErrorDialog(message: String) {
        BaseAlertDialog.showConfirm(
            context = this,
            title = getString(R.string.cbap_certificate_import_failed),
            message = message,
            positiveText = getString(R.string.button_ok),
            negativeText = getString(R.string.cancel),
            onConfirm = null, // Stay on Certificate screen
            onCancel = { finishCbap(END_REASON_USER_EXIT) },
        )
    }

    private fun showCertificateAsRoot() {
        supportFragmentManager
            .beginTransaction()
            .replace(binding.fragmentContainer.id, CertificateFragment())
            .commit()
        supportFragmentManager.executePendingTransactions()
        updateToolbarForCurrentFragment()
    }

    private fun showHomeAsRoot() {
        if (supportFragmentManager.backStackEntryCount > 0) {
            supportFragmentManager.popBackStackImmediate(
                null,
                FragmentManager.POP_BACK_STACK_INCLUSIVE,
            )
        }
        supportFragmentManager
            .beginTransaction()
            .replace(binding.fragmentContainer.id, HomeFragment())
            .commit()
        supportFragmentManager.executePendingTransactions()
        updateToolbarForCurrentFragment()
    }

    companion object {
        private const val TAG_CERTIFICATE = "cbap_certificate"
        private const val END_REASON_USER_EXIT = "user_exit"
        private const val END_REASON_DESTROY = "destroy"
        const val END_REASON_CONNECTION_TIMEOUT = "connection_timeout"
    }
}
