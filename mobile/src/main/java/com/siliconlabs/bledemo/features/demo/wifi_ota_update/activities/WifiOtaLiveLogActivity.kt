package com.siliconlabs.bledemo.features.demo.wifi_ota_update.activities

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.MenuItem
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.databinding.ActivityWifiOtaLiveLogBinding
import com.siliconlabs.bledemo.features.activity_log.host.ActivityLogCoordinator
import com.siliconlabs.bledemo.features.activity_log.host.ActivityLogHost
import com.siliconlabs.bledemo.features.demo.wifi_ota_update.OtaSessionState
import com.siliconlabs.bledemo.utils.AppUtil
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class WifiOtaLiveLogActivity :
    AppCompatActivity(),
    ActivityLogHost {
    @Inject lateinit var activityLogCoordinator: ActivityLogCoordinator

    private lateinit var binding: ActivityWifiOtaLiveLogBinding
    private var deviceAddress: String? = null
    private var demoTitle: String? = null
    private var isLogVisible = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityWifiOtaLiveLogBinding.inflate(layoutInflater)
        setContentView(binding.root)

        deviceAddress = intent.getStringExtra(EXTRA_DEVICE_ADDRESS)
        demoTitle = intent.getStringExtra(EXTRA_DEMO_TITLE)

        prepareToolBar()
        setupBackNavigation()
        showActivityLog()
    }

    private fun prepareToolBar() {
        AppUtil.setEdgeToEdge(window, this)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.apply {
            setDisplayHomeAsUpEnabled(true)
            setHomeAsUpIndicator(R.drawable.matter_back)
            title = demoTitle ?: getString(R.string.activity_log)
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (isLogVisible) {
                        finish()
                    } else {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            },
        )
    }

    private fun showActivityLog() {
        val address = deviceAddress ?: return
        activityLogCoordinator.showLogFragment(
            activity = this,
            containerId = R.id.log_fragment_container,
            containerView = binding.logFragmentContainer,
            deviceAddress = address,
            host = this,
        )
    }

    override fun onLogFragmentShown() {
        isLogVisible = true
        binding.logFragmentContainer.visibility = android.view.View.VISIBLE
        supportActionBar?.title = demoTitle ?: getString(R.string.activity_log)
    }

    override fun onLogFragmentHidden() {
        isLogVisible = false
        binding.logFragmentContainer.visibility = android.view.View.GONE
        finish()
    }

    override fun getLiveLogDeviceAddress(): String? = deviceAddress

    override fun isLogHostDeviceConnected(): Boolean = OtaSessionState.isActive

    override fun onDisconnectedExitToDemos() {
        finish()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        when (item.itemId) {
            android.R.id.home -> {
                finish()
                true
            }

            else -> {
                super.onOptionsItemSelected(item)
            }
        }

    companion object {
        const val EXTRA_DEVICE_ADDRESS = "device_address"
        const val EXTRA_DEMO_TITLE = "demo_title"

        fun createIntent(
            context: Context,
            deviceAddress: String,
            demoTitle: String,
        ): Intent =
            Intent(context, WifiOtaLiveLogActivity::class.java).apply {
                putExtra(EXTRA_DEVICE_ADDRESS, deviceAddress)
                putExtra(EXTRA_DEMO_TITLE, demoTitle)
            }
    }
}
