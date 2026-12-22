package com.siliconlabs.bledemo.features.demo.devkitsensor917.activities

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.view.MenuItem
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.databinding.Activity917DevKitSensorLayoutBinding
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogDemoTypes
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogRepository
import com.siliconlabs.bledemo.features.activity_log.host.ActivityLogCoordinator
import com.siliconlabs.bledemo.features.activity_log.host.ActivityLogHost
import com.siliconlabs.bledemo.features.activity_log.ui.LogFragment
import com.siliconlabs.bledemo.features.demo.devkitsensor917.APIInterface
import com.siliconlabs.bledemo.features.demo.devkitsensor917.model.SensorsResponse
import com.siliconlabs.bledemo.features.demo.devkitsensor917.utils.DevKitSensorActivityLogger
import com.siliconlabs.bledemo.features.demo.devkitsensor917.utils.DevKitSensorChecker
import com.siliconlabs.bledemo.features.demo.devkitsensor917.utils.DevKitSensorControl
import com.siliconlabs.bledemo.features.demo.devkitsensor917.utils.DevKitSensorSharedData
import com.siliconlabs.bledemo.features.demo.matter_demo.utils.CustomProgressDialog
import com.siliconlabs.bledemo.utils.AppUtil
import com.siliconlabs.bledemo.utils.CustomToastManager
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import timber.log.Timber
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject

@AndroidEntryPoint
class DevKitSensor917Activity :
    AppCompatActivity(),
    ActivityLogHost,
    DevKitSensorActivityLogger {
    @Inject lateinit var activityLogRepository: ActivityLogRepository

    @Inject lateinit var activityLogCoordinator: ActivityLogCoordinator

    private lateinit var binding: Activity917DevKitSensorLayoutBinding
    private val devKitSensorChecker = DevKitSensorChecker()
    private val controls =
        mutableMapOf<DevKitSensorChecker.DevkitSensor917BoardSensor, DevKitSensorControl>()
    private var customProgressDialog: CustomProgressDialog? = null

    private var currentSessionId: String? = null
    private var sessionLogKey: String? = null
    private var sessionStartTime = 0L
    private var sessionArchived = false
    private var isLogVisible = false
    private var deviceIpAddress: String? = null
    private var sensorReachable = false
    private var initialSensorLoadCompleted = false
    private var wasSensorConnected = false
    private var exitingAfterDisconnect = false

    @SuppressLint("SuspiciousIndentation")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = Activity917DevKitSensorLayoutBinding.inflate(layoutInflater)
        setContentView(binding.root)
        AppUtil.setEdgeToEdge(window, this)
        binding.toolbar.popupTheme = androidx.appcompat.R.style.ThemeOverlay_AppCompat_Light
        setSupportActionBar(binding.toolbar)
        supportActionBar?.apply {
            setHomeAsUpIndicator(R.drawable.matter_back)
            setDisplayHomeAsUpEnabled(true)
            title = getString(R.string.dev_kit_sensor_917_title)
        }
        binding.toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }
        setupBackNavigation()
        binding.showLogs.setOnClickListener { showActivityLog() }
        refreshLogsButtonVisibility()

        val ipAddress = intent.getStringExtra(IP_ADDRESS)
        deviceIpAddress = ipAddress
        if (isNetworkAvailable(this) && ipAddress != null) {
            beginActivityLogSession(ipAddress)
            binding.envGridPlace.visibility = View.VISIBLE
            binding.envGrid.visibility = View.VISIBLE
            binding.placeholder.visibility = View.GONE
            showProgressDialog(getString(R.string.dev_kit_progress_bar_message))
            initGrid(ipAddress)
            lifecycleScope.launch {
                doInSensorBackground(ipAddress)
            }
            startSensorReachabilityMonitoring()
        } else {
            binding.envGridPlace.visibility = View.GONE
            binding.envGrid.visibility = View.GONE
            binding.placeholder.visibility = View.VISIBLE
            CustomToastManager.showError(
                this@DevKitSensor917Activity,
                "Please turn the WiFi Setting",
                5000,
            )
        }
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

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (isLogVisible) {
                        activityLogCoordinator.hideLogFragment(
                            this@DevKitSensor917Activity,
                            binding.logFragmentContainer,
                            this@DevKitSensor917Activity,
                        )
                    } else {
                        exitDemo()
                    }
                }
            },
        )
    }

    private fun exitDemo() {
        if (sessionArchived) {
            finish()
            return
        }
        lifecycleScope.launch {
            archiveSessionIfNeeded(END_REASON_USER_EXIT)
            finish()
        }
    }

    private fun showActivityLog() {
        val logKey = sessionLogKey ?: return
        activityLogCoordinator.showLogFragment(
            activity = this,
            containerId = R.id.log_fragment_container,
            containerView = binding.logFragmentContainer,
            deviceAddress = logKey,
            host = this,
        )
    }

    override fun onLogFragmentShown() {
        isLogVisible = true
        binding.logFragmentContainer.visibility = View.VISIBLE
        binding.demoContentContainer.visibility = View.GONE
        supportActionBar?.title = getString(R.string.activity_log)
        refreshLogsButtonVisibility()
    }

    override fun onResume() {
        super.onResume()
        val connected = isLogHostDeviceConnected()
        if (wasSensorConnected && !connected && !sessionArchived && !isFinishing) {
            onSensorDisconnected()
        }
        wasSensorConnected = connected
        if (isLogVisible) {
            (supportFragmentManager.findFragmentByTag(ActivityLogCoordinator.LOG_FRAGMENT_TAG) as? LogFragment)
                ?.refreshConnectionState()
        }
    }

    override fun onLogFragmentHidden() {
        isLogVisible = false
        binding.logFragmentContainer.visibility = View.GONE
        binding.demoContentContainer.visibility = View.VISIBLE
        supportActionBar?.title = getString(R.string.dev_kit_sensor_917_title)
        refreshLogsButtonVisibility()
        (supportFragmentManager.findFragmentByTag(ActivityLogCoordinator.LOG_FRAGMENT_TAG) as? LogFragment)
            ?.refreshConnectionState()
    }

    override fun getLiveLogDeviceAddress(): String? = sessionLogKey

    override fun isLogHostDeviceConnected(): Boolean {
        if (sessionArchived || deviceIpAddress == null || !isNetworkAvailable(this)) {
            return false
        }
        if (!initialSensorLoadCompleted) {
            return true
        }
        return sensorReachable
    }

    override fun suppressDisconnectedPrompt(): Boolean = true

    override fun onDisconnectedExitToDemos() {
        if (isFinishing || sessionArchived || exitingAfterDisconnect) return
        exitingAfterDisconnect = true
        lifecycleScope.launch {
            archiveSessionIfNeeded(END_REASON_NETWORK_LOST)
            finish()
        }
    }

    override fun onLiveActivityLogCleared() {
        if (!isLogVisible) return
        val logKey = sessionLogKey ?: return
        if (isLogHostDeviceConnected()) {
            val now = System.currentTimeMillis()
            activityLogRepository.clearLiveLogs(logKey)
            activityLogRepository.addDemoStartedEntry(logKey, now)
            deviceIpAddress?.let { activityLogRepository.addDevKitSensorConnectedEntry(logKey, it) }
            wasSensorConnected = true
        } else {
            activityLogRepository.addDevKitSensorDisconnectedEntry(logKey)
            sensorReachable = false
            wasSensorConnected = false
        }
        (supportFragmentManager.findFragmentByTag(ActivityLogCoordinator.LOG_FRAGMENT_TAG) as? LogFragment)
            ?.refreshConnectionState()
    }

    override fun onDestroy() {
        if (!sessionArchived) {
            kotlinx.coroutines.runBlocking {
                archiveSessionIfNeeded(END_REASON_DESTROY)
            }
        }
        super.onDestroy()
    }

    private fun beginActivityLogSession(ipAddress: String) {
        if (currentSessionId != null) return
        if (isFromWifiCommissioningHandoff()) {
            currentSessionId = intent.getStringExtra(EXTRA_ACTIVITY_LOG_SESSION_ID)
            sessionLogKey = intent.getStringExtra(EXTRA_ACTIVITY_LOG_KEY)
            sessionStartTime =
                intent.getLongExtra(
                    EXTRA_ACTIVITY_LOG_SESSION_START_TIME,
                    System.currentTimeMillis(),
                )
            sessionArchived = false
            sessionLogKey?.let { key ->
                activityLogRepository.addDevKitSensorConnectedEntry(key, ipAddress)
            }
            return
        }
        val sessionId = UUID.randomUUID().toString()
        currentSessionId = sessionId
        sessionLogKey = "$SESSION_KEY_PREFIX:$sessionId"
        sessionStartTime = System.currentTimeMillis()
        sessionArchived = false
        val logKey = sessionLogKey ?: return
        activityLogRepository.clearLiveLogs(logKey)
        activityLogRepository.addDemoStartedEntry(logKey, sessionStartTime)
        activityLogRepository.addDevKitSensorConnectedEntry(logKey, ipAddress)
    }

    private fun isFromWifiCommissioningHandoff(): Boolean =
        intent.getBooleanExtra(EXTRA_FROM_WIFI_COMMISSIONING, false) &&
            intent.hasExtra(EXTRA_ACTIVITY_LOG_SESSION_ID)

    private suspend fun archiveSessionIfNeeded(endReason: String) {
        if (sessionArchived) return
        val sessionId = currentSessionId ?: return
        val logKey = sessionLogKey ?: return
        logDisconnectedIfNeeded()
        activityLogRepository.addDemoStoppedEntry(logKey, demoStoppedDescription())
        val session =
            activityLogRepository.buildArchiveSession(
                id = sessionId,
                demoType = ActivityLogDemoTypes.DEV_KIT_SENSOR_917,
                demoName = getString(R.string.dev_kit_sensor_917_title),
                deviceName = deviceIpAddress ?: getString(R.string.unknown),
                deviceAddress = logKey,
                startedAt = sessionStartTime,
                endedAt = System.currentTimeMillis(),
                endReason = endReason,
                lifecycleStopInfo = getString(R.string.activity_log_session_ended, endReason),
            )
        activityLogCoordinator.finalizeDemoSession(session)
        sessionArchived = true
    }

    private fun demoStoppedDescription(): String =
        getString(
            R.string.activity_log_demo_stopped_description,
            getString(R.string.dev_kit_sensor_917_title),
        )

    private fun logDisconnectedIfNeeded() {
        val logKey = sessionLogKey ?: return
        activityLogRepository.addDevKitSensorDisconnectedEntry(logKey)
        sensorReachable = false
    }

    private fun onSensorDisconnected() {
        logDisconnectedIfNeeded()
        wasSensorConnected = false
        if (isLogVisible) {
            (supportFragmentManager.findFragmentByTag(ActivityLogCoordinator.LOG_FRAGMENT_TAG) as? LogFragment)
                ?.refreshConnectionState()
        } else {
            showConnectionLostDialog()
        }
    }

    private fun showConnectionLostDialog() {
        if (isFinishing || sessionArchived || exitingAfterDisconnect) return
        val deviceLabel = deviceIpAddress ?: getString(R.string.unknown)
        AlertDialog
            .Builder(this)
            .setTitle(R.string.status_connection_lost)
            .setMessage(getString(R.string.status_connection_lost_long, deviceLabel))
            .setPositiveButton(R.string.view_activity_log) { _, _ ->
                showActivityLog()
                (supportFragmentManager.findFragmentByTag(ActivityLogCoordinator.LOG_FRAGMENT_TAG) as? LogFragment)
                    ?.refreshConnectionState()
            }.setNegativeButton(R.string.return_to_demos) { _, _ ->
                exitingAfterDisconnect = true
                lifecycleScope.launch {
                    archiveSessionIfNeeded(END_REASON_NETWORK_LOST)
                    finish()
                }
            }.setCancelable(false)
            .show()
    }

    private fun markSensorReachable() {
        initialSensorLoadCompleted = true
        sensorReachable = true
        wasSensorConnected = true
    }

    private fun markSensorUnreachable() {
        if (!initialSensorLoadCompleted || !sensorReachable || sessionArchived) return
        sensorReachable = false
        onSensorDisconnected()
    }

    private fun startSensorReachabilityMonitoring() {
        lifecycleScope.launch {
            while (isActive && !sessionArchived) {
                delay(SENSOR_REACHABILITY_POLL_INTERVAL_MS)
                val ip = deviceIpAddress
                if (
                    ip.isNullOrBlank() ||
                    !initialSensorLoadCompleted ||
                    !sensorReachable ||
                    !isNetworkAvailable(this@DevKitSensor917Activity)
                ) {
                    continue
                }
                if (!probeSensorReachability(ip)) {
                    markSensorUnreachable()
                }
            }
        }
    }

    private suspend fun probeSensorReachability(ipAddress: String): Boolean =
        withContext(Dispatchers.IO) {
            try {
                val client =
                    OkHttpClient
                        .Builder()
                        .connectTimeout(SENSOR_PROBE_TIMEOUT_SEC, TimeUnit.SECONDS)
                        .readTimeout(SENSOR_PROBE_TIMEOUT_SEC, TimeUnit.SECONDS)
                        .build()
                val retrofit =
                    Retrofit
                        .Builder()
                        .baseUrl("http://$ipAddress")
                        .client(client)
                        .addConverterFactory(GsonConverterFactory.create())
                        .build()
                retrofit.create(APIInterface::class.java).getTempStatus().isSuccessful
            } catch (e: Exception) {
                Timber.tag(TAG).d("Sensor reachability probe failed: ${e.message}")
                false
            }
        }

    override fun logHttpGetRequest(endpoint: String) {
        val logKey = sessionLogKey ?: return
        activityLogRepository.addDevKitSensorHttpGetRequestEntry(logKey, formatHttpEndpoint(endpoint))
    }

    override fun logHttpGetResponse(
        endpoint: String,
        statusCode: Int,
        valueSummary: String,
    ) {
        val logKey = sessionLogKey ?: return
        activityLogRepository.addDevKitSensorHttpGetResponseEntry(
            logKey,
            formatHttpEndpoint(endpoint),
            statusCode,
            valueSummary,
        )
    }

    override fun logHttpPostRequest(
        endpoint: String,
        bodySummary: String,
    ) {
        val logKey = sessionLogKey ?: return
        activityLogRepository.addDevKitSensorHttpPostRequestEntry(
            logKey,
            formatHttpEndpoint(endpoint),
            bodySummary,
        )
    }

    override fun logHttpPostResponse(
        endpoint: String,
        statusCode: Int,
        valueSummary: String,
    ) {
        val logKey = sessionLogKey ?: return
        activityLogRepository.addDevKitSensorHttpPostResponseEntry(
            logKey,
            formatHttpEndpoint(endpoint),
            statusCode,
            valueSummary,
        )
    }

    private fun formatHttpEndpoint(endpoint: String): String {
        if (endpoint.startsWith("http://") || endpoint.startsWith("https://")) {
            return endpoint
        }
        val ip = deviceIpAddress ?: return endpoint
        val path = if (endpoint.startsWith("/")) endpoint else "/$endpoint"
        return "http://$ip$path"
    }

    @SuppressLint("SetTextI18n")
    private suspend fun doInSensorBackground(ipAddress: String) {
        withContext(Dispatchers.IO) {
            delay(3000L)
            val endpoint = ENDPOINT_ALL_SENSORS
            logHttpGetRequest(endpoint)
            try {
                val retro = createRetrofit(ipAddress)
                val response = retro.create(APIInterface::class.java).getAllSensor()
                if (response.isSuccessful) {
                    val data = response.body()
                    val summary = buildAllSensorsSummary(data)
                    logHttpGetResponse(endpoint, response.code(), summary)
                    sessionLogKey?.let { key ->
                        activityLogRepository.addDevKitSensorAllSensorsLoadedEntry(key, summary)
                    }
                    markSensorReachable()
                    withContext(Dispatchers.Main) {
                        if (data != null) {
                            controls.values.forEach { it.fetchData(data) }
                            removeProgress()
                        }
                    }
                } else {
                    logHttpGetResponse(endpoint, response.code(), response.message())
                    markSensorUnreachable()
                    removeProgress()
                    runOnUiThread {
                        CustomToastManager.show(
                            this@DevKitSensor917Activity,
                            "API All Sensors Response failed",
                            5000,
                        )
                    }
                    Timber.tag(TAG).e("API All Sensors Response failed:${response.message()}")
                }
            } catch (e: Exception) {
                logHttpGetResponse(endpoint, 0, e.message ?: getString(R.string.unknown))
                markSensorUnreachable()
                removeProgress()
                Timber.tag(TAG).e("API All Sensors Exception occurred ${e.message}")
                runOnUiThread {
                    CustomToastManager.show(
                        this@DevKitSensor917Activity,
                        getString(R.string.wifi_sensor_same_network_hint),
                        5000,
                    )
                }
            }
        }
    }

    private fun buildAllSensorsSummary(data: SensorsResponse?): String {
        if (data == null) return getString(R.string.unknown)
        return listOf(
            "${getString(R.string.environment_temp)}: ${data.temperature.temperature_celcius} °C",
            "${getString(R.string.environment_humidity)}: ${data.humidity.humidity_percentage} %",
            "${getString(R.string.environment_ambient)}: ${data.light.ambient_light_lux} lx",
        ).joinToString(", ")
    }

    private fun initGrid(ipAddress: String) {
        binding.envGrid.apply {
            devKitSensorChecker.devKitSensors
                .filter {
                    it.value == DevKitSensorChecker.DevkitSensorState.WORKING
                }.forEach {
                    val control =
                        DevKitSensorControl(
                            this.context,
                            getString(getTileDescription(it.key)),
                            ContextCompat.getDrawable(this.context, getTileIcon(it.key)),
                        )
                    addView(control.sensorDemoGridItemBinding.root)
                    control.setListener(DevKitSensorSharedData.sensorDescription.toString(), ipAddress)
                    control.setActivityLogger(this@DevKitSensor917Activity)
                    controls[it.key] = control
                }
        }
    }

    @StringRes
    private fun getTileDescription(sensor: DevKitSensorChecker.DevkitSensor917BoardSensor): Int =
        when (sensor) {
            DevKitSensorChecker.DevkitSensor917BoardSensor.Temperature -> R.string.environment_temp
            DevKitSensorChecker.DevkitSensor917BoardSensor.Humidity -> R.string.environment_humidity
            DevKitSensorChecker.DevkitSensor917BoardSensor.AmbientLight -> R.string.environment_ambient
            DevKitSensorChecker.DevkitSensor917BoardSensor.Motion -> R.string.dev_kit_sensor_917_motion
            DevKitSensorChecker.DevkitSensor917BoardSensor.LED -> R.string.dev_kit_sensor_917_led
            else -> 0
        }

    @DrawableRes
    private fun getTileIcon(sensor: DevKitSensorChecker.DevkitSensor917BoardSensor): Int =
        when (sensor) {
            DevKitSensorChecker.DevkitSensor917BoardSensor.Temperature -> R.drawable.icon_temp
            DevKitSensorChecker.DevkitSensor917BoardSensor.Humidity -> R.drawable.icon_environment
            DevKitSensorChecker.DevkitSensor917BoardSensor.AmbientLight -> R.drawable.icon_light
            DevKitSensorChecker.DevkitSensor917BoardSensor.Motion -> R.drawable.icon_dks_917_motion
            DevKitSensorChecker.DevkitSensor917BoardSensor.LED -> R.drawable.icon_dks_917_led
            else -> 0
        }

    private fun removeProgress() {
        runOnUiThread {
            if (customProgressDialog?.isShowing() == true) {
                customProgressDialog?.dismiss()
            }
        }
    }

    private fun showProgressDialog(message: String) {
        runOnUiThread {
            customProgressDialog = CustomProgressDialog(this)
            customProgressDialog!!.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            customProgressDialog!!.setMessage(message)
            customProgressDialog!!.show()
        }
    }

    private fun isNetworkAvailable(context: Context?): Boolean {
        if (context == null) return false
        val connectivityManager =
            context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val capabilities =
                connectivityManager.getNetworkCapabilities(connectivityManager.activeNetwork)
            return capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
        val activeNetworkInfo = connectivityManager.activeNetworkInfo
        return activeNetworkInfo != null && activeNetworkInfo.isConnected
    }

    private fun createRetrofit(ipAddress: String): Retrofit =
        Retrofit
            .Builder()
            .baseUrl("http://$ipAddress")
            .addConverterFactory(GsonConverterFactory.create())
            .build()

    companion object {
        const val IP_ADDRESS = "ip_address"
        const val EXTRA_FROM_WIFI_COMMISSIONING = "extra_from_wifi_commissioning"
        const val EXTRA_ACTIVITY_LOG_SESSION_ID = "extra_activity_log_session_id"
        const val EXTRA_ACTIVITY_LOG_KEY = "extra_activity_log_key"
        const val EXTRA_ACTIVITY_LOG_SESSION_START_TIME = "extra_activity_log_session_start_time"
        private const val SESSION_KEY_PREFIX = "dev_kit_sensor_917"
        private const val ENDPOINT_ALL_SENSORS = "/all_sensors"
        private const val END_REASON_USER_EXIT = "user_exit"
        private const val END_REASON_DESTROY = "activity_destroyed"
        private const val END_REASON_NETWORK_LOST = "network_lost"
        private const val SENSOR_REACHABILITY_POLL_INTERVAL_MS = 500L
        private const val SENSOR_PROBE_TIMEOUT_SEC = 2L
        private val TAG = DevKitSensor917Activity::class.java.simpleName
    }

    interface ResponseListener {
        fun fetchData(response: SensorsResponse?)
    }
}
