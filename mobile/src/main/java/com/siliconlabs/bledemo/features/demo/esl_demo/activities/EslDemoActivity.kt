package com.siliconlabs.bledemo.features.demo.esl_demo.activities

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.lifecycleScope
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.base.activities.BaseDemoActivity
import com.siliconlabs.bledemo.bluetooth.ble.GattCharacteristic
import com.siliconlabs.bledemo.bluetooth.ble.GattService
import com.siliconlabs.bledemo.databinding.ActivityEslDemoBinding
import com.siliconlabs.bledemo.databinding.DialogInfoOkCancelBinding
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogDemoTypes
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogRepository
import com.siliconlabs.bledemo.features.activity_log.data.EslLogBucket
import com.siliconlabs.bledemo.features.activity_log.host.ActivityLogCoordinator
import com.siliconlabs.bledemo.features.activity_log.host.ActivityLogHost
import com.siliconlabs.bledemo.features.activity_log.ui.LogFragment
import com.siliconlabs.bledemo.features.demo.esl_demo.fragments.TagDataFragment
import com.siliconlabs.bledemo.features.demo.esl_demo.model.QrCodeData
import com.siliconlabs.bledemo.features.demo.esl_demo.viewmodels.EslDemoViewModel
import com.siliconlabs.bledemo.home_screen.activities.MainActivity
import com.siliconlabs.bledemo.utils.AppUtil
import com.siliconlabs.bledemo.utils.BLEUtils
import com.siliconlabs.bledemo.utils.CustomToastManager
import com.siliconlabs.bledemo.utils.Notifications
import dagger.hilt.android.AndroidEntryPoint
import io.github.g00fy2.quickie.QRResult
import io.github.g00fy2.quickie.ScanCustomCode
import io.github.g00fy2.quickie.config.BarcodeFormat
import io.github.g00fy2.quickie.config.ScannerConfig
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.UUID
import javax.inject.Inject

@AndroidEntryPoint
class EslDemoActivity :
    BaseDemoActivity(),
    ActivityLogHost {
    @Inject lateinit var activityLogRepository: ActivityLogRepository

    @Inject lateinit var activityLogCoordinator: ActivityLogCoordinator

    private lateinit var binding: ActivityEslDemoBinding
    private lateinit var tagDataFragment: TagDataFragment

    private var currentSessionId: String? = null
    private var sessionStartTime: Long = 0L
    private var sessionArchived = false
    private var isLogVisible = false
    private var pendingArchiveEndReason: String? = null
    private var exitingToDemos = false
    private var serviceHasBeenSet = false
    private val seededLogBuckets = mutableSetOf<EslLogBucket>()
    private var lastLoggedImageTransferPercent = -1

    private val gattExitHelper by lazy {
        demoGattExitHelper(
            scope = lifecycleScope,
            isExitingOrFinishing = { exitingToDemos || isFinishing },
            onExitToDemos = { onDisconnectedExitToDemos() },
            onPrepareForDisconnect = { disconnectGatt ->
                if (::tagDataFragment.isInitialized) {
                    tagDataFragment.abortInFlightUpload()
                    tagDataFragment.disconnectTag()
                }
                BLEUtils.setNotificationForCharacteristic(
                    disconnectGatt,
                    GattService.EslDemoService,
                    GattCharacteristic.EslControlPoint,
                    Notifications.DISABLED,
                )
                BLEUtils.setNotificationForCharacteristic(
                    disconnectGatt,
                    GattService.EslDemoService,
                    GattCharacteristic.EslTransferImage,
                    Notifications.DISABLED,
                )
            },
        )
    }

    private val scanCustomCode = registerForActivityResult(ScanCustomCode(), ::handleScanResult)
    private val scannerConfig =
        ScannerConfig.build {
            setBarcodeFormats(listOf(BarcodeFormat.FORMAT_QR_CODE))
            setOverlayStringRes(R.string.scan_qr_code)
            setShowCloseButton(true)
            setShowTorchToggle(true)
            setUseFrontCamera(false)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding =
            ActivityEslDemoBinding.inflate(layoutInflater).also {
                setContentView(it.root)
            }
        initDefaultFragment()
        prepareToolBar()
        setupModeTabs()
        setupBackNavigation()
        binding.refresh.setOnClickListener { tagDataFragment.loadTags() }
        binding.scanQRCode.setOnClickListener { showQrCodeScanner() }
        binding.showLogs.setOnClickListener { showActivityLog() }
        refreshLogsButtonVisibility()
    }

    /**
     * One to One / Group tabs — same TextView + track pattern as Range Test device tabs.
     * Only switches demo mode; no other ESL behavior changes.
     */
    private fun setupModeTabs() {
        binding.tvEslModeOneToOne.setOnClickListener {
            selectModeTab(binding.tvEslModeOneToOne)
            tagDataFragment.setDemoMode(EslDemoViewModel.DemoMode.ONE_TO_ONE)
        }
        binding.tvEslModeGroup.setOnClickListener {
            selectModeTab(binding.tvEslModeGroup)
            tagDataFragment.setDemoMode(EslDemoViewModel.DemoMode.GROUP)
        }
        selectModeTab(binding.tvEslModeOneToOne)
    }

    private fun selectModeTab(selectedTab: TextView) {
        setModeTabUnselected(binding.tvEslModeOneToOne)
        setModeTabUnselected(binding.tvEslModeGroup)
        setModeTabSelected(selectedTab)
    }

    private fun setModeTabSelected(textView: TextView) {
        textView.setBackgroundResource(R.drawable.range_test_tab_selected)
        textView.setTextColor(ContextCompat.getColor(this, R.color.silabs_primary_text))
        textView.typeface = ResourcesCompat.getFont(this, R.font.stolzl_regular) ?: Typeface.DEFAULT
    }

    private fun setModeTabUnselected(textView: TextView) {
        textView.background = null
        textView.setTextColor(ContextCompat.getColor(this, R.color.silabs_primary_text))
        textView.typeface = ResourcesCompat.getFont(this, R.font.stolzl_regular) ?: Typeface.DEFAULT
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (isLogVisible) {
                        activityLogCoordinator.hideLogFragment(
                            this@EslDemoActivity,
                            binding.logFragmentContainer,
                            this@EslDemoActivity,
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
        binding.toolbar.popupTheme = androidx.appcompat.R.style.ThemeOverlay_AppCompat_Light
        val actionBar = supportActionBar
        if (actionBar != null) {
            actionBar.setHomeAsUpIndicator(R.drawable.matter_back)
            actionBar.setDisplayHomeAsUpEnabled(true)
            actionBar.title = getString(R.string.esl_demo_bar_title)
        }
    }

    private fun refreshLogsButtonVisibility() {
        val toolbarActionVisibility = if (isLogVisible) View.GONE else View.VISIBLE
        binding.showLogs.visibility = toolbarActionVisibility
        binding.refresh.visibility = toolbarActionVisibility
        binding.scanQRCode.visibility = toolbarActionVisibility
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
        activityLogCoordinator.showEslLogFragment(
            activity = this,
            containerId = R.id.log_fragment_host,
            containerView = binding.logFragmentContainer,
            sessionId = sessionId,
            host = this,
        )
    }

    private fun refreshVisibleLogFragment() {
        if (!isLogVisible) return
        (supportFragmentManager.findFragmentByTag(ActivityLogCoordinator.LOG_FRAGMENT_TAG) as? LogFragment)?.let { fragment ->
            fragment.refreshEslEntries()
            fragment.refreshConnectionState()
        }
    }

    override fun onLogFragmentShown() {
        isLogVisible = true
        binding.demoContentContainer.visibility = View.GONE
        binding.eslModeTabsStrip.visibility = View.GONE
        binding.logFragmentContainer.visibility = View.VISIBLE
        supportActionBar?.title = getString(R.string.demo_item_title_esl_demo)
        refreshLogsButtonVisibility()
        (supportFragmentManager.findFragmentByTag(ActivityLogCoordinator.LOG_FRAGMENT_TAG) as? LogFragment)
            ?.refreshConnectionState()
    }

    override fun onLogFragmentHidden() {
        isLogVisible = false
        binding.logFragmentContainer.visibility = View.GONE
        binding.eslModeTabsStrip.visibility = View.VISIBLE
        binding.demoContentContainer.visibility = View.VISIBLE
        supportActionBar?.title = getString(R.string.esl_demo_bar_title)
        refreshLogsButtonVisibility()
        (supportFragmentManager.findFragmentByTag(ActivityLogCoordinator.LOG_FRAGMENT_TAG) as? LogFragment)
            ?.refreshConnectionState()
    }

    override fun getLiveLogDeviceAddress(): String? = null

    override fun isLogHostDeviceConnected(): Boolean = service?.isGattConnected(connectionAddress) == true

    override fun onLiveActivityLogCleared() {
        if (!isLogVisible) return
        val sessionId = currentSessionId ?: return
        if (!isLogHostDeviceConnected()) {
            activityLogRepository.addEslDisconnectedEntry(sessionId, EslLogBucket.ACCESS_POINT)
        }
        lastLoggedImageTransferPercent = -1
        refreshVisibleLogFragment()
    }

    fun logImageTransferProgress(
        transferredBytes: Int,
        totalBytes: Int,
        percent: Float,
        chunkData: ByteArray? = null,
    ) {
        val sessionId = currentSessionId ?: return
        if (totalBytes <= 0) return
        val clampedPercent = percent.coerceIn(0f, 100f)
        val milestonePercent = clampedPercent.toInt()
        if (milestonePercent < lastLoggedImageTransferPercent) {
            lastLoggedImageTransferPercent = -1
        }
        if (milestonePercent <= lastLoggedImageTransferPercent) return
        for (milestone in (lastLoggedImageTransferPercent + 1)..milestonePercent) {
            if (milestone == 0 || milestone % IMAGE_TRANSFER_LOG_STEP_PERCENT == 0 || milestone == 100) {
                val milestoneTransferred = ((milestone / 100f) * totalBytes).toInt()
                val milestonePercentExact = (milestoneTransferred * 100f) / totalBytes
                activityLogRepository.addEslImageTransferProgressEntry(
                    sessionId = sessionId,
                    transferredBytes = milestoneTransferred,
                    totalBytes = totalBytes,
                    percent = milestonePercentExact,
                    chunkData = if (milestone == milestonePercent) chunkData else null,
                )
            }
        }
        lastLoggedImageTransferPercent = milestonePercent
        refreshVisibleLogFragment()
    }

    fun resetImageTransferProgressLogging() {
        lastLoggedImageTransferPercent = -1
    }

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
        if (::tagDataFragment.isInitialized) {
            tagDataFragment.abortInFlightUpload()
        }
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
        if (!activityLogRepository.hasEslDemoStoppedEntry(sessionId, EslLogBucket.ACCESS_POINT)) {
            activityLogRepository.addEslDemoStoppedEntry(
                sessionId,
                EslLogBucket.ACCESS_POINT,
                demoStoppedDescription(),
            )
        }
        val entries = activityLogRepository.buildEslArchiveEntries(sessionId)
        val session =
            activityLogRepository.buildArchiveSession(
                id = sessionId,
                demoType = ActivityLogDemoTypes.ESL_DEMO,
                demoName = getString(R.string.demo_item_title_esl_demo),
                deviceName = gatt?.device?.name ?: getString(R.string.unknown),
                deviceAddress = address,
                startedAt = sessionStartTime,
                endedAt = System.currentTimeMillis(),
                endReason = endReason,
                lifecycleStopInfo = getString(R.string.activity_log_session_ended, endReason),
                entries = entries,
            )
        activityLogCoordinator.finalizeDemoSession(session)
        sessionArchived = true
    }

    private fun demoStoppedDescription(): String {
        val deviceLabel = gatt?.device?.name ?: getString(R.string.demo_item_title_esl_demo)
        return getString(R.string.activity_log_demo_stopped_description, deviceLabel)
    }

    fun handleOnDeviceDisconnected() {
        onDemoDisconnected(0)
    }

    private fun onDemoDisconnected(status: Int) {
        if (sessionArchived || isFinishing || exitingToDemos) return

        if (gattExitHelper.onConnectionDisconnected()) return

        currentSessionId?.let { sessionId ->
            activityLogRepository.addEslDemoStoppedEntry(
                sessionId,
                EslLogBucket.ACCESS_POINT,
                demoStoppedDescription(),
            )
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

    private fun handleScannedQrCode(qrCodeData: QrCodeData) {
        currentSessionId?.let { sessionId ->
            activityLogRepository.addEslProvisioningStartedEntry(sessionId)
            connectionAddress?.let { address ->
                activityLogRepository.registerEslDeviceAddress(sessionId, EslLogBucket.TAG, address)
                ensureBucketLifecycle(sessionId, EslLogBucket.TAG)
            }
        }
        tagDataFragment.connectTag(qrCodeData)
        refreshVisibleLogFragment()
    }

    fun logProvisioningState() {
        currentSessionId?.let {
            activityLogRepository.addEslProvisioningStateEntry(it)
            refreshVisibleLogFragment()
        }
    }

    fun logGroupLedState(isOn: Boolean) {
        currentSessionId?.let {
            activityLogRepository.addEslGroupLedEntry(it, isOn)
            refreshVisibleLogFragment()
        }
    }

    fun logImageOptimized(
        originalWidth: Int,
        originalHeight: Int,
        optimizedWidth: Int,
        optimizedHeight: Int,
        approximateSizeKb: Int,
    ) {
        currentSessionId?.let {
            activityLogRepository.addEslImageOptimizedEntry(
                it,
                originalWidth,
                originalHeight,
                optimizedWidth,
                optimizedHeight,
                approximateSizeKb,
            )
            refreshVisibleLogFragment()
        }
    }

    fun logImageUploadOriginal() {
        currentSessionId?.let {
            activityLogRepository.addEslImageUploadOriginalEntry(it)
            refreshVisibleLogFragment()
        }
    }

    fun logImageUploadCancelled() {
        currentSessionId?.let {
            activityLogRepository.addEslImageUploadCancelledEntry(it)
            refreshVisibleLogFragment()
        }
    }

    fun logImageUploadFailed(categoryResId: Int) {
        currentSessionId?.let {
            activityLogRepository.addEslImageUploadFailedEntry(it, categoryResId)
            refreshVisibleLogFragment()
        }
    }

    fun logTimedCommandScheduled(
        commandName: String,
        time: String,
        groupLabel: String?,
    ) {
        currentSessionId?.let {
            activityLogRepository.addEslTimedCommandScheduledEntry(it, commandName, time, groupLabel)
            refreshVisibleLogFragment()
        }
    }

    fun logTagMoved(
        eslId: Int,
        groupLabel: String,
    ) {
        currentSessionId?.let {
            activityLogRepository.addEslTagMovedEntry(it, eslId, groupLabel)
            refreshVisibleLogFragment()
        }
    }

    fun logTagUnassociated(eslId: Int) {
        currentSessionId?.let {
            activityLogRepository.addEslTagUnassociatedEntry(it, eslId)
            refreshVisibleLogFragment()
        }
    }

    fun logDeleteTimed(succeeded: Boolean) {
        currentSessionId?.let {
            activityLogRepository.addEslDeleteTimedEntry(it, succeeded)
            refreshVisibleLogFragment()
        }
    }

    fun logGroupDisplay(
        groupLabel: String,
        time: String?,
    ) {
        currentSessionId?.let {
            activityLogRepository.addEslGroupDisplayEntry(it, groupLabel, time)
            refreshVisibleLogFragment()
        }
    }

    fun logGroupImageUpload(groupLabel: String) {
        currentSessionId?.let {
            activityLogRepository.addEslGroupImageUploadEntry(it, groupLabel)
            refreshVisibleLogFragment()
        }
    }

    private fun showQrCodeScanner() {
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            showScannerFragment()
        } else {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), CAMERA_PERMISSION_REQUEST_CODE)
        }
    }

    private fun initDefaultFragment() {
        tagDataFragment = TagDataFragment()
        supportFragmentManager
            .beginTransaction()
            .apply {
                add(binding.eslDemoFragmentContainer.id, tagDataFragment)
            }.commit()
    }

    private fun showScannerFragment() {
        currentSessionId?.let { activityLogRepository.addEslQrScanStartedEntry(it) }
        scanCustomCode.launch(scannerConfig)
    }

    private fun handleScanResult(result: QRResult) {
        when (result) {
            is QRResult.QRSuccess -> handleScanSuccess(result)
            is QRResult.QRError -> handleScanError(result)
            else -> Unit
        }
    }

    private fun handleScanSuccess(result: QRResult.QRSuccess) {
        val qrCodeData = QrCodeData.decode(result.content.rawValue.toString())
        if (qrCodeData.isValid()) {
            handleScannedQrCode(qrCodeData)
        } else {
            showLongToast(getString(R.string.qr_code_unrecognized))
        }
    }

    private fun handleScanError(result: QRResult.QRError) {
        showLongToast(getString(R.string.qr_scan_error, result.exception.message ?: "unknown"))
    }

    private fun showLongToast(message: String) {
        runOnUiThread {
            CustomToastManager.show(this@EslDemoActivity, message, 5000)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == CAMERA_PERMISSION_REQUEST_CODE) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                showScannerFragment()
            }
        }
    }

    override fun onBluetoothServiceBound() {
        serviceHasBeenSet = true
        currentSessionId = UUID.randomUUID().toString()
        sessionStartTime = System.currentTimeMillis()
        sessionArchived = false
        pendingArchiveEndReason = null
        exitingToDemos = false
        gattExitHelper.reset()
        seededLogBuckets.clear()
        activityLogCoordinator.attachBluetoothService(service)
        val sessionId = currentSessionId!!
        connectionAddress?.let { address ->
            activityLogRepository.clearEslSession(sessionId)
            EslLogBucket.entries.forEach { bucket ->
                activityLogRepository.registerEslDeviceAddress(sessionId, bucket, address)
            }
            ensureBucketLifecycle(sessionId, EslLogBucket.ACCESS_POINT)
            activityLogRepository.addEslConnectedEntry(
                sessionId,
                EslLogBucket.ACCESS_POINT,
                sessionStartTime + CONNECTED_LOG_OFFSET_MS,
                gatt?.device?.name ?: getString(R.string.unknown),
            )
        }
        service?.let { tagDataFragment.prepareGatt(it, gatt) }
    }

    private fun ensureSessionId(): String {
        if (currentSessionId == null) {
            currentSessionId = UUID.randomUUID().toString()
            sessionStartTime = System.currentTimeMillis()
            sessionArchived = false
            currentSessionId?.let { activityLogRepository.clearEslSession(it) }
        }
        return currentSessionId!!
    }

    private fun ensureBucketLifecycle(
        sessionId: String,
        bucket: EslLogBucket,
    ) {
        if (!seededLogBuckets.add(bucket)) return
        activityLogRepository.addEslDemoStartedEntry(sessionId, bucket, sessionStartTime)
    }

    companion object {
        private const val CAMERA_PERMISSION_REQUEST_CODE = 201
        private const val END_REASON_DESTROY = "activity_destroyed"
        private const val END_REASON_DISCONNECT = "disconnect_status_%d"
        private const val CONNECTED_LOG_OFFSET_MS = 10L
        private const val IMAGE_TRANSFER_LOG_STEP_PERCENT = 5
    }
}
