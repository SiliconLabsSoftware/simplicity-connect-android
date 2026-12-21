package com.siliconlabs.bledemo.features.demo.energyharvesting

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.view.MenuItem
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.databinding.ActivityEnergyHarvestingBinding
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogDemoTypes
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogRepository
import com.siliconlabs.bledemo.features.activity_log.host.ActivityLogCoordinator
import com.siliconlabs.bledemo.features.activity_log.host.ActivityLogHost
import com.siliconlabs.bledemo.features.activity_log.ui.LogFragment
import com.siliconlabs.bledemo.features.demo.energyharvesting.bluetooth.EnergyHarvestingBluetoothService
import com.siliconlabs.bledemo.features.demo.energyharvesting.data.PersistentVoltageLogger
import com.siliconlabs.bledemo.features.demo.energyharvesting.domain.data.FakeEnergyRepository
import com.siliconlabs.bledemo.features.demo.energyharvesting.domain.usecase.GetDeviceStatusUseCase
import com.siliconlabs.bledemo.features.demo.energyharvesting.presentation.EnergyViewModel
import com.siliconlabs.bledemo.features.demo.energyharvesting.presentation.EnergyVmFactory
import com.siliconlabs.bledemo.features.demo.energyharvesting.ui.EnergyScreen
import com.siliconlabs.bledemo.utils.AppUtil
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.UUID
import javax.inject.Inject

@AndroidEntryPoint
class EnergyHarvestingActivity :
    AppCompatActivity(),
    ActivityLogHost,
    EnergyHarvestingActivityLogListener {
    @Inject lateinit var activityLogRepository: ActivityLogRepository

    @Inject lateinit var activityLogCoordinator: ActivityLogCoordinator

    private lateinit var binding: ActivityEnergyHarvestingBinding
    private lateinit var viewModel: EnergyViewModel
    private lateinit var voltageLogger: PersistentVoltageLogger

    private var bleService: EnergyHarvestingBluetoothService? = null
    private var serviceBound = false
    private var collectorsStarted = false

    private var currentSessionId: String? = null
    private var sessionLogKey: String? = null
    private var sessionStartTime: Long = 0L
    private var sessionArchived = false
    private var isLogVisible = false
    private var sessionDeviceLabel: String? = null
    private var deviceFoundLogged = false
    private var scanningActive = false
    private var lastAdvertisementAtMs = 0L
    private var exitingAfterDisconnect = false

    private val connection =
        object : ServiceConnection {
            override fun onServiceConnected(
                name: ComponentName?,
                binder: IBinder?,
            ) {
                val localBinder = binder as? EnergyHarvestingBluetoothService.LocalBinder
                bleService = localBinder?.getService()
                serviceBound = bleService != null
                if (serviceBound) {
                    bleService?.start()
                    onEnergyHarvestingScanStarted()
                    startCollectors()
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                serviceBound = false
                bleService = null
                scanningActive = false
                refreshVisibleLogFragment()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityEnergyHarvestingBinding.inflate(layoutInflater)
        setContentView(binding.root)
        AppUtil.setEdgeToEdge(window, this)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.apply {
            setHomeAsUpIndicator(R.drawable.matter_back)
            setDisplayHomeAsUpEnabled(true)
            setTitle(R.string.energy_harvesting_demo_title)
        }
        binding.toolbar.popupTheme = androidx.appcompat.R.style.ThemeOverlay_AppCompat_Light
        setupBackNavigation()
        beginSessionIfNeeded()

        voltageLogger = PersistentVoltageLogger(applicationContext)
        val repo = FakeEnergyRepository()
        val vmFactory =
            EnergyVmFactory(
                getDeviceStatus = GetDeviceStatusUseCase(repo),
                voltageLogger = voltageLogger,
            )
        viewModel = ViewModelProvider(this, vmFactory)[EnergyViewModel::class.java]

        binding.energyComposeView.setContent {
            MaterialTheme(colorScheme = lightColorScheme()) {
                val uiState by viewModel.ui.collectAsState()
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = Color.Transparent,
                ) { innerPadding ->
                    Surface(color = Color.Transparent) {
                        val scrollState = rememberScrollState()
                        EnergyScreen(
                            state = uiState,
                            modifier =
                                Modifier
                                    .padding(innerPadding)
                                    .verticalScroll(scrollState),
                        )
                    }
                }
            }
        }

        val intent = Intent(this, EnergyHarvestingBluetoothService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
        bindService(intent, connection, Context.BIND_AUTO_CREATE)
        findViewById<View>(R.id.showLogs).setOnClickListener { showActivityLog() }
        refreshLogsButtonVisibility()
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

    private fun refreshLogsButtonVisibility() {
        findViewById<View>(R.id.showLogs).visibility = if (isLogVisible) View.GONE else View.VISIBLE
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (isLogVisible) {
                        activityLogCoordinator.hideLogFragment(
                            this@EnergyHarvestingActivity,
                            binding.logFragmentContainer,
                            this@EnergyHarvestingActivity,
                        )
                        return
                    }
                    exitDemo()
                }
            },
        )
    }

    private fun exitDemo() {
        if (sessionArchived) {
            clearVoltageHistory()
            finish()
            return
        }
        lifecycleScope.launch {
            archiveSessionIfNeeded(END_REASON_USER_EXIT)
            clearVoltageHistory()
            finish()
        }
    }

    private fun showActivityLog() {
        beginSessionIfNeeded()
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
        supportActionBar?.title = getString(R.string.activity_log)
        refreshLogsButtonVisibility()
    }

    override fun onLogFragmentHidden() {
        isLogVisible = false
        binding.logFragmentContainer.visibility = View.GONE
        binding.demoContentContainer.visibility = View.VISIBLE
        supportActionBar?.title = getString(R.string.energy_harvesting_demo_title)
        refreshLogsButtonVisibility()
    }

    override fun getLiveLogDeviceAddress(): String? = sessionLogKey

    override fun isLogHostDeviceConnected(): Boolean {
        if (sessionArchived || !serviceBound || exitingAfterDisconnect) return false
        // Still searching — treat as connected so the disconnect dialog does not fire
        // before the first advertisement from the EH Sensor.
        if (lastAdvertisementAtMs == 0L) return scanningActive
        // Connected while advertisements keep arriving. When the board is reset or
        // unplugged, ads stop and this becomes false after the presence timeout.
        return System.currentTimeMillis() - lastAdvertisementAtMs <= DEVICE_PRESENCE_TIMEOUT_MS
    }

    override fun onDisconnectedExitToDemos() {
        if (isFinishing || sessionArchived || exitingAfterDisconnect) return
        exitingAfterDisconnect = true
        lifecycleScope.launch {
            archiveSessionIfNeeded(END_REASON_DEVICE_LOST)
            clearVoltageHistory()
            finish()
        }
    }

    override fun onLiveActivityLogCleared() {
        val logKey = sessionLogKey ?: return
        if (isLogHostDeviceConnected()) {
            val now = System.currentTimeMillis()
            activityLogRepository.clearLiveLogs(logKey)
            activityLogRepository.addDemoStartedEntry(logKey, now)
            activityLogRepository.addEnergyHarvestingScanStartedEntry(logKey)
            deviceFoundLogged = false
            sessionDeviceLabel?.let { label ->
                if (label != getString(R.string.energy_harvesting_demo_title)) {
                    activityLogRepository.addEnergyHarvestingDeviceFoundEntry(logKey, label, null)
                    deviceFoundLogged = true
                }
            }
        } else {
            activityLogRepository.addEnergyHarvestingScanStoppedEntry(logKey)
            scanningActive = false
        }
        refreshVisibleLogFragment()
    }

    override fun onEnergyHarvestingScanStarted() {
        beginSessionIfNeeded()
        val logKey = sessionLogKey ?: return
        if (scanningActive) return
        scanningActive = true
        activityLogRepository.addEnergyHarvestingScanStartedEntry(logKey)
        refreshVisibleLogFragment()
    }

    override fun onEnergyHarvestingDeviceFound(
        deviceAddress: String,
        deviceIdentifier: String?,
    ) {
        if (deviceFoundLogged) return
        beginSessionIfNeeded()
        val logKey = sessionLogKey ?: return
        deviceFoundLogged = true
        sessionDeviceLabel = deviceAddress
        activityLogRepository.addEnergyHarvestingDeviceFoundEntry(
            logKey,
            deviceAddress,
            deviceIdentifier,
        )
        refreshVisibleLogFragment()
    }

    override fun onEnergyHarvestingAdvertisement(
        voltageMv: Int?,
        rssi: Int,
        advIntervalMs: Int,
        deviceAddress: String?,
    ) {
        beginSessionIfNeeded()
        val logKey = sessionLogKey ?: return
        scanningActive = true
        lastAdvertisementAtMs = System.currentTimeMillis()
        activityLogRepository.addEnergyHarvestingAdvertisementEntry(
            logKey,
            voltageMv,
            rssi,
            advIntervalMs,
            deviceAddress,
        )
        refreshVisibleLogFragment()
    }

    override fun onEnergyHarvestingScanStopped() {
        val logKey = sessionLogKey ?: return
        if (!scanningActive) return
        scanningActive = false
        activityLogRepository.addEnergyHarvestingScanStoppedEntry(logKey)
        refreshVisibleLogFragment()
    }

    private fun beginSessionIfNeeded() {
        if (sessionLogKey != null) return
        val sessionId = UUID.randomUUID().toString()
        val logKey = "$SESSION_KEY_PREFIX:$sessionId"
        currentSessionId = sessionId
        sessionLogKey = logKey
        sessionStartTime = System.currentTimeMillis()
        sessionArchived = false
        sessionDeviceLabel = getString(R.string.energy_harvesting_demo_title)
        deviceFoundLogged = false
        lastAdvertisementAtMs = 0L
        activityLogRepository.clearLiveLogs(logKey)
        activityLogRepository.addDemoStartedEntry(logKey, sessionStartTime)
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
        onEnergyHarvestingScanStopped()
        if (!activityLogRepository.hasDemoStoppedEntry(logKey)) {
            activityLogRepository.addDemoStoppedEntry(
                logKey,
                getString(
                    R.string.activity_log_demo_stopped_description,
                    getString(R.string.energy_harvesting_demo_title),
                ),
            )
        }
        val session =
            activityLogRepository.buildArchiveSession(
                id = sessionId,
                demoType = ActivityLogDemoTypes.ENERGY_HARVESTING,
                demoName = getString(R.string.energy_harvesting_demo_title),
                deviceName = sessionDeviceLabel ?: getString(R.string.energy_harvesting_demo_title),
                deviceAddress = logKey,
                startedAt = sessionStartTime,
                endedAt = System.currentTimeMillis(),
                endReason = endReason,
                lifecycleStopInfo = getString(R.string.activity_log_session_ended, endReason),
            )
        activityLogCoordinator.finalizeDemoSession(session)
        sessionArchived = true
    }

    private fun startCollectors() {
        if (collectorsStarted) return
        val svc = bleService ?: return
        collectorsStarted = true
        lifecycleScope.launch {
            svc.deviceAddresses.collect { addr ->
                viewModel.onDeviceAddress(addr)
                onEnergyHarvestingDeviceFound(addr, null)
            }
        }
        lifecycleScope.launch {
            svc.deviceIdentifiers.collect { id ->
                viewModel.onDeviceIdentifier(id)
            }
        }
        lifecycleScope.launch {
            svc.emittedVoltages.collect { list ->
                list.forEach { mv -> viewModel.onNewVoltage(mv) }
            }
        }
        lifecycleScope.launch {
            svc.rssiUpdates.collect { rssi ->
                viewModel.onRssiUpdate(rssi)
            }
        }
        lifecycleScope.launch {
            svc.advIntervalMs.collect { interval ->
                viewModel.onAdvInterval(interval.toDouble())
            }
        }
        lifecycleScope.launch {
            svc.sampleEvents.collect { sample ->
                sample.deviceAddress?.let { addr ->
                    onEnergyHarvestingDeviceFound(addr, sample.deviceIdentifier)
                }
                if (sample.voltageMv != null) {
                    onEnergyHarvestingAdvertisement(
                        voltageMv = sample.voltageMv,
                        rssi = sample.rssi,
                        advIntervalMs = sample.advIntervalMs,
                        deviceAddress = sample.deviceAddress,
                    )
                }
            }
        }
    }

    private fun clearVoltageHistory() {
        if (::voltageLogger.isInitialized) voltageLogger.clear()
    }

    override fun onDestroy() {
        if (serviceBound) {
            unbindService(connection)
            serviceBound = false
        }
        if (!sessionArchived) {
            runBlocking {
                archiveSessionIfNeeded(END_REASON_DESTROY)
            }
        }
        clearVoltageHistory()
        super.onDestroy()
    }

    companion object {
        private const val SESSION_KEY_PREFIX = "energy_harvesting"
        private const val END_REASON_USER_EXIT = "user_exit"
        private const val END_REASON_DESTROY = "activity_destroyed"
        private const val END_REASON_DEVICE_LOST = "device_lost"

        /** ~3x expected ~5s EH advertisement interval; covers reset / unplug only. */
        private const val DEVICE_PRESENCE_TIMEOUT_MS = 15_000L
    }
}
