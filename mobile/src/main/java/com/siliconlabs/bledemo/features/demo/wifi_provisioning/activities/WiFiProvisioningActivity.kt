package com.siliconlabs.bledemo.features.demo.wifi_provisioning.activities

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.gson.GsonBuilder
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.databinding.ActivityWifiProvisioningBinding
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogDemoTypes
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogRepository
import com.siliconlabs.bledemo.features.activity_log.host.ActivityLogCoordinator
import com.siliconlabs.bledemo.features.activity_log.host.ActivityLogHost
import com.siliconlabs.bledemo.features.activity_log.ui.LogFragment
import com.siliconlabs.bledemo.features.demo.matter_demo.utils.CustomProgressDialog
import com.siliconlabs.bledemo.features.demo.wifi_provisioning.adapters.APAdapter
import com.siliconlabs.bledemo.features.demo.wifi_provisioning.fragment.WiFiInputDialogFragment
import com.siliconlabs.bledemo.features.demo.wifi_provisioning.interfaces.WiFiProvisionInterface
import com.siliconlabs.bledemo.features.demo.wifi_provisioning.model.ScanResult
import com.siliconlabs.bledemo.utils.AppUtil
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import timber.log.Timber
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject

@AndroidEntryPoint
class WiFiProvisioningActivity :
    AppCompatActivity(),
    WiFiInputDialogFragment.DialogResultListener,
    ActivityLogHost {
    @Inject lateinit var activityLogRepository: ActivityLogRepository

    @Inject lateinit var activityLogCoordinator: ActivityLogCoordinator

    private lateinit var binding: ActivityWifiProvisioningBinding
    private var customProgressDialog: CustomProgressDialog? = null
    private lateinit var apAdapter: APAdapter
    private val scanResults = ArrayList<ScanResult>()
    private var clickedAccessPoint: ScanResult? = null
    private var wifiInputDialog: WiFiInputDialogFragment? = null
    private var isLogVisible = false
    private var currentSessionId: String? = null
    private var sessionLogKey: String? = null
    private var sessionStartTime = 0L
    private var sessionArchived = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityWifiProvisioningBinding.inflate(layoutInflater)
        setContentView(binding.root)
        AppUtil.setEdgeToEdge(window, this)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.apply {
            setHomeAsUpIndicator(R.drawable.matter_back)
            setDisplayHomeAsUpEnabled(true)
            title = getString(R.string.wifi_provisioning_label)
        }
        setupBackNavigation()
        initScannerPlaceHolder()
        if (isNetworkAvailable(this)) {
            beginActivityLogSession()
            binding.placeholder.visibility = View.GONE
            binding.scannerPlaceHolder.visibility = View.VISIBLE
            binding.scannerPlaceDesc.visibility = View.GONE
            showProgressDialog(getString(R.string.dev_kit_progress_bar_message))
            setupRecyclerView(apAdapter)
            lifecycleScope.launch {
                delay(INITIAL_SCAN_DELAY_MS)
                doInAPScanBackground(IP_ADDRESS)
            }
        } else {
            binding.scannerPlaceHolder.visibility = View.GONE
            binding.placeholder.visibility = View.VISIBLE
            binding.scannerPlaceDesc.visibility = View.GONE
            Toast
                .makeText(
                    this,
                    getString(R.string.wifi_provisioning_wifi_setting_on),
                    Toast.LENGTH_SHORT,
                ).show()
        }
        findViewById<View>(R.id.showLogs).setOnClickListener { showActivityLog() }
        refreshLogsButtonVisibility()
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

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (isLogVisible) {
                        activityLogCoordinator.hideLogFragment(
                            this@WiFiProvisioningActivity,
                            binding.logFragmentContainer,
                            this@WiFiProvisioningActivity,
                        )
                    } else {
                        exitDemo(END_REASON_USER_EXIT)
                    }
                }
            },
        )
    }

    private fun initScannerPlaceHolder() {
        binding.scannerPlace.layoutManager = LinearLayoutManager(this)
        apAdapter =
            APAdapter(
                scanResults,
                object : APAdapter.OnItemClickListener {
                    override fun onItemClick(
                        itemView: View?,
                        position: Int,
                    ) {
                        onAccessPointClicked(position)
                    }
                },
            )
    }

    private fun displayErrorMessage(code: Int) {
        val res =
            when (code) {
                404 -> getString(R.string.wifi_provisioning_error_404)
                405 -> getString(R.string.wifi_provisioning_error_405)
                400 -> getString(R.string.wifi_provisioning_error_400)
                else -> getString(R.string.wifi_provisioning_error_unknown)
            }
        showErrorDialog(res)
    }

    @SuppressLint("SetTextI18n")
    private suspend fun doInAPScanBackground(ipAddress: String) {
        val logKey = sessionLogKey ?: return
        logInitialDeviceActivity(ipAddress, logKey)

        val endpoint = formatHttpEndpoint(ipAddress, "/scan")
        val scanTargetLabel = getString(R.string.activity_log_wifi_provisioning_target_scan)
        logKey?.let {
            activityLogRepository.addWifiProvisioningHttpGetRequestEntry(it, endpoint, scanTargetLabel)
        }
        try {
            val response =
                withContext(Dispatchers.IO) {
                    val url = "http://$ipAddress"
                    val retro =
                        Retrofit
                            .Builder()
                            .baseUrl(url)
                            .addConverterFactory(GsonConverterFactory.create(provisioningGson))
                            .build()
                    retro.create(WiFiProvisionInterface::class.java).getWiFiProvisionScanner()
                }
            if (response.isSuccessful) {
                val data = response.body()
                logKey?.let {
                    activityLogRepository.addWifiProvisioningHttpResponseEntry(
                        sessionKey = it,
                        endpoint = endpoint,
                        targetLabel = scanTargetLabel,
                        statusCode = response.code(),
                        valueSummary = "${data?.scan_results?.size ?: 0} networks found",
                    )
                    activityLogRepository.addWifiProvisioningNetworksLoadedEntry(
                        it,
                        data?.scan_results?.size ?: 0,
                    )
                }
                withContext(Dispatchers.Main) {
                    if (data != null) {
                        removeProgress()
                        updateAdapter(data.scan_results)
                    } else {
                        logKey?.let {
                            activityLogRepository.addWifiProvisioningHttpFailedEntry(
                                sessionKey = it,
                                endpoint = endpoint,
                                targetLabel = scanTargetLabel,
                                errorMessage = "Empty response body",
                            )
                        }
                        hideScannerPlaceholder()
                        displayErrorMessage(response.code())
                    }
                }
            } else {
                logKey?.let {
                    activityLogRepository.addWifiProvisioningHttpFailedEntry(
                        sessionKey = it,
                        endpoint = endpoint,
                        targetLabel = scanTargetLabel,
                        errorMessage = "HTTP ${response.code()} ${response.message()}",
                    )
                }
                withContext(Dispatchers.Main) {
                    removeProgress()
                    hideScannerPlaceholder()
                    displayErrorMessage(response.code())
                }
                Timber.tag(TAG).e("API Scan Response failed:${response.message()}")
            }
        } catch (e: Exception) {
            logKey?.let {
                activityLogRepository.addWifiProvisioningHttpFailedEntry(
                    sessionKey = it,
                    endpoint = endpoint,
                    targetLabel = scanTargetLabel,
                    errorMessage = e.message ?: getString(R.string.unknown),
                )
            }
            withContext(Dispatchers.Main) {
                removeProgress()
                hideScannerPlaceholder()
                showErrorDialog(getString(R.string.wifi_provisioning_error_message_unable_connect_to_server))
            }
            Timber.tag(TAG).e("API Scan Exception occurred ${e.message}")
        }
    }

    private fun updateAdapter(scanResult: List<ScanResult>) {
        binding.scannerPlaceDesc.visibility = View.VISIBLE
        binding.scannerPlaceHolder.visibility = View.VISIBLE
        apAdapter.updateData(scanResult)
    }

    private fun hideScannerPlaceholder() {
        binding.placeholder.visibility = View.VISIBLE
        binding.scannerPlaceHolder.visibility = View.GONE
        binding.scannerPlace.visibility = View.GONE
    }

    private fun setupRecyclerView(apAdapter: APAdapter) {
        binding.scannerPlaceHolder.visibility = View.VISIBLE
        binding.scannerPlace.visibility = View.VISIBLE
        binding.scannerPlace.adapter = apAdapter
    }

    private fun showProgressDialog(message: String) {
        runOnUiThread {
            customProgressDialog = CustomProgressDialog(this)
            customProgressDialog!!.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            customProgressDialog!!.setMessage(message)
            customProgressDialog!!.show()
        }
    }

    private fun showWiFiProvisioningDialog(accessPoint: ScanResult?) {
        if (accessPoint != null && !accessPoint.requiresPassword()) {
            provisionAccessPoint(accessPoint, passphrase = "")
            return
        }
        if (accessPoint != null) {
            sessionLogKey?.let {
                activityLogRepository.addWifiPasswordRequestedEntry(it, accessPoint.ssid)
            }
            if (wifiInputDialog == null) {
                wifiInputDialog =
                    WiFiInputDialogFragment.newInstance(
                        accessPoint.ssid,
                        accessPoint.bssid,
                        accessPoint.rssi,
                        accessPoint.security_type,
                    )
                wifiInputDialog!!.show(supportFragmentManager, DIALOG_WIFI_PROV_INPUT_TAG)
            }
        }
    }

    private fun removeProgress() {
        if (customProgressDialog?.isShowing == true) {
            customProgressDialog?.dismiss()
        }
    }

    private fun onAccessPointClicked(position: Int) {
        clickedAccessPoint = apAdapter.getItem(position)
        val accessPoint = clickedAccessPoint ?: return
        removeAlert()
        sessionLogKey?.let {
            activityLogRepository.addWifiNetworkSelectedEntry(
                it,
                accessPoint.ssid,
                accessPoint.security_type,
            )
        }
        if (accessPoint.requiresPassword()) {
            showWiFiProvisioningDialog(accessPoint)
        } else {
            provisionAccessPoint(accessPoint, passphrase = "")
        }
    }

    private fun provisionAccessPoint(
        accessPoint: ScanResult,
        passphrase: String,
    ) {
        if (passphrase.isNotBlank()) {
            sessionLogKey?.let {
                activityLogRepository.addWifiPasswordSubmittedEntry(it, accessPoint.ssid, passphrase.length)
            }
        }
        showProgressDialog(getString(R.string.dev_kit_progress_bar_message))
        lifecycleScope.launch {
            doInAPConnectBackground(
                IP_ADDRESS,
                accessPoint.ssid,
                passphrase,
                accessPoint.security_type,
            )
        }
    }

    private fun isNetworkAvailable(context: Context?): Boolean {
        if (context == null) return false
        val connectivityManager =
            context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val capabilities =
                connectivityManager.getNetworkCapabilities(connectivityManager.activeNetwork)
            if (capabilities != null) {
                when {
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> return true
                }
            }
        } else {
            @Suppress("DEPRECATION")
            val activeNetworkInfo = connectivityManager.activeNetworkInfo
            @Suppress("DEPRECATION")
            if (activeNetworkInfo != null && activeNetworkInfo.isConnected) {
                return true
            }
        }
        return false
    }

    override fun onDestroy() {
        removeAlert()
        if (!sessionArchived) {
            runBlocking {
                archiveSessionIfNeeded(END_REASON_DESTROY)
            }
        }
        super.onDestroy()
    }

    private fun showProvisionSuccessAlert() {
        val customView = layoutInflater.inflate(R.layout.wifi_provision_success_dialog, null)
        val alertDialog =
            AlertDialog
                .Builder(this, R.style.CustomAlertDialog)
                .setView(customView)
                .create()
        alertDialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        alertDialog.setOnShowListener {
            val width = (resources.displayMetrics.widthPixels * 0.75).toInt()
            alertDialog.window?.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val submitButton = customView.findViewById<Button>(R.id.btnSubmit)
        submitButton.setOnClickListener {
            alertDialog.dismiss()
            lifecycleScope.launch {
                archiveSessionIfNeeded(END_REASON_PROVISION_SUCCESS)
                finish()
            }
        }
        alertDialog.show()
    }

    override fun onDialogResult(
        ssid: String,
        passphrase: String,
        securityType: String,
    ) {
        provisionAccessPoint(
            ScanResult(
                ssid = ssid,
                security_type = securityType,
                network_type = "",
                bssid = clickedAccessPoint?.bssid.orEmpty(),
                channel = clickedAccessPoint?.channel.orEmpty(),
                rssi = clickedAccessPoint?.rssi.orEmpty(),
            ),
            passphrase = passphrase,
        )
    }

    override fun onDialogCancel() {
        removeAlert()
    }

    @SuppressLint("SetTextI18n")
    private suspend fun doInAPConnectBackground(
        ipAddress: String,
        ssid: String,
        passphrase: String,
        securityType: String,
    ) {
        val logKey = sessionLogKey
        val endpoint = formatHttpEndpoint(ipAddress, "/connect")
        val connectTargetLabel = getString(R.string.activity_log_wifi_provisioning_target_connect)
        logKey?.let {
            activityLogRepository.addWifiProvisioningHttpPostRequestEntry(
                sessionKey = it,
                endpoint = endpoint,
                targetLabel = connectTargetLabel,
                bodySummary = "ssid=$ssid, security=$securityType, passphrase_length=${passphrase.length}",
            )
        }
        try {
            val response =
                withContext(Dispatchers.IO) {
                    val client =
                        OkHttpClient
                            .Builder()
                            .connectTimeout(CONNECT_TIMEOUT_SEC, TimeUnit.SECONDS)
                            .readTimeout(CONNECT_TIMEOUT_SEC, TimeUnit.SECONDS)
                            .writeTimeout(CONNECT_TIMEOUT_SEC, TimeUnit.SECONDS)
                            .build()
                    val url = "http://$ipAddress"
                    val retro =
                        Retrofit
                            .Builder()
                            .baseUrl(url)
                            .client(client)
                            .addConverterFactory(GsonConverterFactory.create(provisioningGson))
                            .build()
                    val body =
                        mapOf(
                            AP_SSID to ssid,
                            AP_PASSPHRASE to passphrase,
                            AP_SECURITY_TYPE to securityType,
                        )
                    retro
                        .create(WiFiProvisionInterface::class.java)
                        .setWiFiProvisionConnect(body)
                        .execute()
                }
            if (response.isSuccessful) {
                logKey?.let {
                    activityLogRepository.addWifiProvisioningHttpResponseEntry(
                        sessionKey = it,
                        endpoint = endpoint,
                        targetLabel = connectTargetLabel,
                        statusCode = response.code(),
                        valueSummary = response.body()?.status ?: "success",
                    )
                }
                withContext(Dispatchers.Main) {
                    removeProgress()
                    if (response.body() != null) {
                        removeAlert()
                        showProvisionSuccessAlert()
                    }
                }
            } else {
                logKey?.let {
                    activityLogRepository.addWifiProvisioningHttpFailedEntry(
                        sessionKey = it,
                        endpoint = endpoint,
                        targetLabel = connectTargetLabel,
                        errorMessage = "HTTP ${response.code()} ${response.message()}",
                    )
                }
                withContext(Dispatchers.Main) {
                    removeProgress()
                    Toast
                        .makeText(
                            baseContext,
                            "Failed to connect. Check your Wi-Fi connection",
                            Toast.LENGTH_SHORT,
                        ).show()
                }
            }
        } catch (e: Exception) {
            logKey?.let {
                activityLogRepository.addWifiProvisioningHttpFailedEntry(
                    sessionKey = it,
                    endpoint = endpoint,
                    targetLabel = connectTargetLabel,
                    errorMessage = e.message ?: getString(R.string.unknown),
                )
            }
            withContext(Dispatchers.Main) {
                removeProgress()
                Toast
                    .makeText(
                        baseContext,
                        getString(R.string.wifi_provisioning_error_message_unable_connect_to_server),
                        Toast.LENGTH_SHORT,
                    ).show()
            }
            Timber.tag(TAG).e("API Connect Exception occurred ${e.message}")
        }
    }

    private fun removeAlert() {
        wifiInputDialog?.let { dialog ->
            if (dialog.isAdded) {
                dialog.dismissAllowingStateLoss()
            }
            wifiInputDialog = null
        }
    }

    private fun showErrorDialog(title: String) {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCancelable(false)
        dialog.setContentView(R.layout.custom_wifi_provision_error_layout)

        val body = dialog.findViewById<TextView>(R.id.tvBody)
        body.text = title

        val noBtn = dialog.findViewById<TextView>(R.id.noBtn)
        noBtn.setOnClickListener {
            dialog.dismiss()
            lifecycleScope.launch {
                archiveSessionIfNeeded(END_REASON_ERROR_EXIT)
                finish()
            }
        }

        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.show()
    }

    override fun onLogFragmentShown() {
        isLogVisible = true
        binding.logFragmentContainer.visibility = View.VISIBLE
        binding.demoContentContainer.visibility = View.GONE
        supportActionBar?.title = getString(R.string.wifi_provisioning_label)
        refreshLogsButtonVisibility()
    }

    override fun onLogFragmentHidden() {
        isLogVisible = false
        binding.logFragmentContainer.visibility = View.GONE
        binding.demoContentContainer.visibility = View.VISIBLE
        supportActionBar?.title = getString(R.string.wifi_provisioning_label)
        refreshLogsButtonVisibility()
        (supportFragmentManager.findFragmentByTag(ActivityLogCoordinator.LOG_FRAGMENT_TAG) as? LogFragment)
            ?.refreshConnectionState()
    }

    override fun getLiveLogDeviceAddress(): String? = sessionLogKey

    override fun isLogHostDeviceConnected(): Boolean = !sessionArchived && isNetworkAvailable(this)

    override fun onLiveActivityLogCleared() {
        if (!isLogVisible) return
        val logKey = sessionLogKey ?: return
        if (!isLogHostDeviceConnected()) return
        val now = System.currentTimeMillis()
        activityLogRepository.clearLiveLogs(logKey)
        activityLogRepository.addDemoStartedEntry(logKey, now)
        lifecycleScope.launch {
            logInitialDeviceActivity(IP_ADDRESS, logKey)
            (supportFragmentManager.findFragmentByTag(ActivityLogCoordinator.LOG_FRAGMENT_TAG) as? LogFragment)
                ?.refreshConnectionState()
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

    private fun beginActivityLogSession() {
        val sessionId = UUID.randomUUID().toString()
        currentSessionId = sessionId
        sessionLogKey = "$SESSION_KEY_PREFIX:$sessionId"
        sessionStartTime = System.currentTimeMillis()
        sessionArchived = false
        sessionLogKey?.let { key ->
            activityLogRepository.clearLiveLogs(key)
            activityLogRepository.addDemoStartedEntry(key, sessionStartTime)
        }
    }

    private fun exitDemo(endReason: String) {
        if (sessionArchived) {
            finish()
            return
        }
        lifecycleScope.launch {
            archiveSessionIfNeeded(endReason)
            finish()
        }
    }

    private suspend fun archiveSessionIfNeeded(endReason: String) {
        if (sessionArchived) return
        val sessionId = currentSessionId ?: return
        val key = sessionLogKey ?: return
        activityLogRepository.addWifiProvisioningDisconnectedEntry(key)
        activityLogRepository.addDemoStoppedEntry(
            key,
            getString(R.string.activity_log_demo_stopped_description, getString(R.string.wifi_provisioning_label)),
        )
        val session =
            activityLogRepository.buildArchiveSession(
                id = sessionId,
                demoType = ActivityLogDemoTypes.WIFI_PROVISIONING,
                demoName = getString(R.string.wifi_provisioning_label),
                deviceName = IP_ADDRESS,
                deviceAddress = key,
                startedAt = sessionStartTime,
                endedAt = System.currentTimeMillis(),
                endReason = endReason,
                lifecycleStopInfo = getString(R.string.activity_log_session_ended, endReason),
            )
        activityLogCoordinator.finalizeDemoSession(session)
        sessionArchived = true
    }

    private fun formatHttpEndpoint(
        ipAddress: String,
        endpointPath: String,
    ): String = "http://$ipAddress$endpointPath"

    private suspend fun logInitialDeviceActivity(
        ipAddress: String,
        logKey: String,
    ) {
        val endpoint = formatHttpEndpoint(ipAddress, "/status_led")
        val statusLedTarget = getString(R.string.activity_log_wifi_provisioning_target_status_led)
        activityLogRepository.addWifiProvisioningHttpGetRequestEntry(logKey, endpoint, statusLedTarget)
        try {
            val response =
                withContext(Dispatchers.IO) {
                    val url = "http://$ipAddress"
                    val retro =
                        Retrofit
                            .Builder()
                            .baseUrl(url)
                            .addConverterFactory(GsonConverterFactory.create())
                            .build()
                    retro.create(WiFiProvisionInterface::class.java).getStatusLed()
                }
            if (!response.isSuccessful) {
                activityLogRepository.addWifiProvisioningHttpFailedEntry(
                    sessionKey = logKey,
                    endpoint = endpoint,
                    targetLabel = statusLedTarget,
                    errorMessage = "HTTP ${response.code()} ${response.message()}",
                )
            } else {
                val body = response.body()
                if (body == null) {
                    activityLogRepository.addWifiProvisioningHttpFailedEntry(
                        sessionKey = logKey,
                        endpoint = endpoint,
                        targetLabel = statusLedTarget,
                        errorMessage = getString(R.string.activity_log_wifi_provisioning_invalid_response_format),
                    )
                }
                activityLogRepository.addWifiProvisioningHttpResponseEntry(
                    sessionKey = logKey,
                    endpoint = endpoint,
                    targetLabel = statusLedTarget,
                    statusCode = response.code(),
                    valueSummary = body?.status_led.orEmpty(),
                )
            }
        } catch (e: Exception) {
            activityLogRepository.addWifiProvisioningHttpFailedEntry(
                sessionKey = logKey,
                endpoint = endpoint,
                targetLabel = statusLedTarget,
                errorMessage = e.message ?: getString(R.string.unknown),
            )
        }
        activityLogRepository.addWifiProvisioningDeviceConnectedEntry(logKey, ipAddress)
    }

    companion object {
        private const val IP_ADDRESS = "192.168.10.10"
        private val TAG = Companion::class.java.simpleName

        // Gson default escapes ' as \u0027; the dev kit HTTP server does not decode that.
        private val provisioningGson = GsonBuilder().disableHtmlEscaping().create()

        private const val DIALOG_WIFI_PROV_INPUT_TAG = "WiFiProvDialogFragmentTAG"
        private const val SESSION_KEY_PREFIX = "wifi_provisioning"
        private const val END_REASON_USER_EXIT = "user_exit"
        private const val END_REASON_DESTROY = "activity_destroyed"
        private const val END_REASON_ERROR_EXIT = "error_exit"
        private const val END_REASON_PROVISION_SUCCESS = "provision_success"
        private const val INITIAL_SCAN_DELAY_MS = 2000L
        private const val CONNECT_TIMEOUT_SEC = 60L
        const val AP_SSID = "ssid"
        const val AP_PASSPHRASE = "passphrase"
        const val AP_SECURITY_TYPE = "security_type"
    }
}
