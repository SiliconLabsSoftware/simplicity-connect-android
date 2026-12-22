package com.siliconlabs.bledemo.features.demo.matter_demo.fragments

import android.annotation.SuppressLint
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentTransaction
import androidx.lifecycle.lifecycleScope
import chip.devicecontroller.ChipClusters
import chip.devicecontroller.ChipDeviceController
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.databinding.FragmentMatterAirQualitySensorBinding
import com.siliconlabs.bledemo.databinding.FragmentMatterThermostatBinding
import com.siliconlabs.bledemo.features.demo.matter_demo.activities.MatterDemoActivity
import com.siliconlabs.bledemo.features.demo.matter_demo.controller.GenericChipDeviceListener
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterLightFragment.Companion.ARG_DEVICE_MODEL
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterLightFragment.Companion.INIT
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterLightFragment.Companion.ON_OFF_CLUSTER_ENDPOINT
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannerFragment.Companion.AQI
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannerFragment.Companion.SPACE
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterTemperatureSensorFragment.Companion.TEMPERATURE_UNIT
import com.siliconlabs.bledemo.features.demo.matter_demo.model.MatterActivityLogListener
import com.siliconlabs.bledemo.features.demo.matter_demo.model.MatterScannedResultModel
import com.siliconlabs.bledemo.features.demo.matter_demo.utils.ChipClient
import com.siliconlabs.bledemo.features.demo.matter_demo.utils.CustomProgressDialog
import com.siliconlabs.bledemo.features.demo.matter_demo.utils.FragmentUtils
import com.siliconlabs.bledemo.features.demo.matter_demo.utils.MatterDeviceReachability
import com.siliconlabs.bledemo.features.demo.matter_demo.utils.MatterOfflineWatcher
import com.siliconlabs.bledemo.features.demo.matter_demo.utils.MessageDialogFragment
import com.siliconlabs.bledemo.features.demo.matter_demo.utils.SharedPrefsUtils
import com.siliconlabs.bledemo.features.demo.matter_demo.utils.consumeMatterActivityLogBack
import com.siliconlabs.bledemo.utils.CustomToastManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber

class MatterAirQualitySensorFragment : Fragment() {
    private lateinit var dialog: MessageDialogFragment
    val dialogTag = "MessageDialog"
    private lateinit var mPrefs: SharedPreferences
    private val deviceController: ChipDeviceController
        get() = ChipClient.getDeviceController(requireContext())

    private lateinit var scope: CoroutineScope
    private lateinit var binding: FragmentMatterAirQualitySensorBinding
    private var deviceId: Long = INIT
    private var endpointId: Int = ON_OFF_CLUSTER_ENDPOINT
    private lateinit var model: MatterScannedResultModel
    private var customProgressDialog: CustomProgressDialog? = null
    private var airQualityStateLogged = false
    private var airQualitySubscriptionLogged = false
    private var lastAirQualityValue: Int? = null
    private var subscriptionJob: Job? = null
    private var subscriptionActive = false
    private var offlineWatcher: MatterOfflineWatcher? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mPrefs =
            requireContext().getSharedPreferences(
                MatterDemoActivity.MATTER_PREF,
                AppCompatActivity.MODE_PRIVATE,
            )
        if (requireArguments() != null) {
            model = requireArguments().getParcelable(ARG_DEVICE_MODEL)!!
            deviceId = model.deviceId
            Timber.tag(TAG).e("deviceID: $model")
        }
    }

    private suspend fun checkForDeviceStatus(): Boolean {
        val context = context ?: return false
        val connected = MatterDeviceReachability.isReachable(context, deviceId)
        if (!isAdded) {
            return false
        }
        model.isDeviceOnline = connected
        SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, connected)
        if (connected) {
            matterLogListener()?.onMatterDeviceConnected()
        } else {
            Timber.tag(TAG).w("Air quality device unreachable for nodeId $deviceId")
            showMessageDialog()
        }
        return connected
    }

    private fun startOfflineWatcher() {
        offlineWatcher?.cancel()
        offlineWatcher =
            MatterOfflineWatcher(
                scope = viewLifecycleOwner.lifecycleScope,
                context = requireContext(),
                nodeId = deviceId,
                isActive = { isAdded && subscriptionActive },
                onOffline = {
                    model.isDeviceOnline = false
                    SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, false)
                    removeProgress()
                    showMessageDialog()
                },
            ).also { it.start() }
    }

    private fun showMessageDialog() {
        try {
            if (isAdded && !requireActivity().isFinishing) {
                requireActivity().runOnUiThread {
                    if (!MessageDialogFragment.isDialogShowing()) {
                        dialog = MessageDialogFragment()
                        dialog.setMessage(getString(R.string.matter_device_offline_text))
                        dialog.setOnDismissListener {
                            removeProgress()
                            if (requireActivity().supportFragmentManager.backStackEntryCount > 0) {
                                requireActivity().supportFragmentManager.popBackStack()
                            } else {
                                FragmentUtils
                                    .getHost(
                                        this@MatterAirQualitySensorFragment,
                                        MatterAirQualitySensorFragment.CallBackHandler::class.java,
                                    ).onBackHandler()
                            }
                        }
                        val transaction: FragmentTransaction =
                            requireActivity().supportFragmentManager.beginTransaction()

                        dialog.show(transaction, dialogTag)
                    }
                }
            } else {
                Timber.e("device offline")
            }
        } catch (e: Exception) {
            Timber.e("device offline $e")
        }
    }

    private fun removeProgress() {
        if (customProgressDialog?.isShowing == true) {
            customProgressDialog?.dismiss()
        }
    }

    private fun showMatterProgressDialog(message: String) {
        customProgressDialog = CustomProgressDialog(requireContext())
        customProgressDialog!!.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        customProgressDialog!!.setMessage(message)
        customProgressDialog!!.setCanceledOnTouchOutside(false)
        customProgressDialog!!.show()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View? {
        binding = FragmentMatterAirQualitySensorBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        (activity as MatterDemoActivity).hideQRScanner()
        scope = viewLifecycleOwner.lifecycleScope
        deviceController
            .setCompletionListener(AirQualitySensorChipControllerCallback())

        if (deviceId != INIT) {
            showMatterProgressDialog(getString(R.string.matter_device_status))
            viewLifecycleOwner.lifecycleScope.launch {
                val connected = checkForDeviceStatus()
                if (isAdded) {
                    removeProgress()
                    if (connected) {
                        startBackgroundTask()
                    }
                }
            }
        }

        binding.btnReadValue.isLongClickable = false
        binding.btnReadValue.text = requireContext().getText(R.string.matter_temp_refresh)

        binding.btnReadValue.setOnClickListener {
            scope.launch { sendReadValueCommandClick() }
        }
        requireActivity().onBackPressedDispatcher.addCallback(
            requireActivity(),
            onBackPressedCallback,
        )
    }

    private fun startBackgroundTask() {
        if (subscriptionJob?.isActive == true) return
        subscriptionActive = true
        startOfflineWatcher()
        subscriptionJob =
            viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                while (subscriptionActive && isActive) {
                    try {
                        handleSubscription()
                        return@launch
                    } catch (error: Exception) {
                        if (subscriptionActive) {
                            Timber.tag(TAG).e(error, "Air quality subscription failed")
                            offlineWatcher?.recordFailure()
                            delay(SUBSCRIPTION_RETRY_DELAY_MS)
                        }
                    }
                }
            }
    }

    private fun stopBackgroundTask() {
        subscriptionActive = false
        subscriptionJob?.cancel()
        subscriptionJob = null
        offlineWatcher?.cancel()
        offlineWatcher = null
    }

    private fun matterLogListener(): MatterActivityLogListener? = activity as? MatterActivityLogListener

    override fun onDestroyView() {
        stopBackgroundTask()
        matterLogListener()?.onMatterAirQualityControlClosed()
        super.onDestroyView()
    }

    private val onBackPressedCallback =
        object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (this@MatterAirQualitySensorFragment.consumeMatterActivityLogBack()) return
                if (requireActivity().supportFragmentManager.backStackEntryCount > 0) {
                    requireActivity().supportFragmentManager.popBackStack()
                } else {
                    FragmentUtils
                        .getHost(
                            this@MatterAirQualitySensorFragment,
                            CallBackHandler::class.java,
                        ).onBackHandler()
                }
            }
        }

    private suspend fun getAirQualitySensorClusterForDevice(): ChipClusters.AirQualityCluster =
        ChipClusters.AirQualityCluster(
            ChipClient.getConnectedDevicePointer(requireContext(), deviceId),
            endpointId,
        )

    fun roundDoubleToInt(value: Double): Int {
        val roundedValue = (value + 0.5).toInt()
        return roundedValue
    }

    fun addDecimalPointToInteger(input: Int?): Double {
        // Convert the integer to a string
        val inputString = input.toString()

        // Check if the integer has exactly 4 digits
        if (inputString.length != 4) {
            throw IllegalArgumentException("Input must be a 4-digit integer.")
        }

        // Insert a decimal point after the first two digits
        val resultString = inputString.substring(0, 2) + "." + inputString.substring(2)

        // Convert the result string to a double
        return resultString.toDouble()
    }

    private suspend fun handleSubscription() {
        getAirQualitySensorClusterForDevice()
            .subscribeAirQualityAttribute(
                object : ChipClusters.IntegerAttributeCallback {
                    override fun onError(error: java.lang.Exception?) {
                        Timber.tag(TAG).e("Air quality subscription failure: $error")
                        offlineWatcher?.recordFailure()
                    }

                    @SuppressLint("SetTextI18n")
                    override fun onSuccess(value: Int) {
                        offlineWatcher?.recordSuccess()
                        if (!subscriptionActive || !isAdded || requireActivity().isFinishing) return
                        requireActivity().runOnUiThread {
                            if (!isAdded) return@runOnUiThread
                            SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, true)
                            displayAQIValue(value)
                            logAirQualityValue(value, fromRefresh = false)
                        }
                    }
                },
                0,
                10,
            )
    }

    private fun airQualityStateLabel(value: Int): String {
        val quality =
            when (value) {
                0 -> getString(R.string.matter_air_quality_sensor_unknown)
                1 -> getString(R.string.matter_air_quality_sensor_good)
                2 -> getString(R.string.matter_air_quality_sensor_fair)
                3 -> getString(R.string.matter_air_quality_sensor_moderate)
                4 -> getString(R.string.matter_air_quality_sensor_poor)
                5 -> getString(R.string.matter_air_quality_sensor_v_poor)
                6 -> getString(R.string.matter_air_quality_sensor_e_poor)
                else -> getString(R.string.matter_air_quality_sensor_unknown)
            }
        return "AQI $value - $quality"
    }

    private fun displayAQIValue(value: Int) {
        println("Sensor VAlue: $value")
        binding.txtValue.setText(AQI + value)
        binding.txtStatus.setText(
            when (value) {
                0 -> getString(R.string.matter_air_quality_sensor_unknown)
                1 -> getString(R.string.matter_air_quality_sensor_good)
                2 -> getString(R.string.matter_air_quality_sensor_fair)
                3 -> getString(R.string.matter_air_quality_sensor_moderate)
                4 -> getString(R.string.matter_air_quality_sensor_poor)
                5 -> getString(R.string.matter_air_quality_sensor_v_poor)
                6 -> getString(R.string.matter_air_quality_sensor_e_poor)
                else -> getString(R.string.matter_air_quality_sensor_unknown)
            },
        )
    }

    private suspend fun sendReadValueCommandClick() {
        val readCommand = getString(R.string.matter_temp_refresh)
        matterLogListener()?.onMatterAirQualityReadCommandSent(readCommand)
        getAirQualitySensorClusterForDevice().readAirQualityAttribute(
            object :
                ChipClusters.IntegerAttributeCallback {
                override fun onError(error: java.lang.Exception?) {
                    if (!isAdded) return
                    matterLogListener()?.onMatterAirQualityReadCommandResponse(
                        command = readCommand,
                        result = "Failed",
                        state = getString(R.string.unknown),
                    )
                    Timber.tag(TAG).e("read local temp command failure:$error")
                    offlineWatcher?.recordFailure()
                }

                @SuppressLint("SetTextI18n")
                override fun onSuccess(value: Int) {
                    offlineWatcher?.recordSuccess()
                    if (!isAdded || requireActivity().isFinishing) return
                    requireActivity().runOnUiThread {
                        if (!isAdded) return@runOnUiThread
                        SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, true)
                        displayAQIValue(value)
                        logAirQualityValue(value, fromRefresh = true)
                        matterLogListener()?.onMatterAirQualityReadCommandResponse(
                            command = readCommand,
                            result = "Success",
                            state = airQualityStateLabel(value),
                        )
                    }
                }
            },
        )
    }

    private fun showMessage(msg: String) {
        if (!isAdded) return
        requireActivity().runOnUiThread {
            if (!isAdded) return@runOnUiThread
            CustomToastManager.show(
                requireContext(),
                msg,
                5000,
            )
        }
    }

    inner class AirQualitySensorChipControllerCallback : GenericChipDeviceListener() {
        override fun onConnectDeviceComplete() {}

        override fun onCommissioningComplete(
            nodeId: Long,
            errorCode: Long,
        ) {
            Timber.d(TAG, "onCommissioningComplete for nodeId $nodeId: $errorCode")
            showMessage("Address update complete for nodeId $nodeId with code $errorCode")
        }

        override fun onNotifyChipConnectionClosed() {
            Timber.d(TAG, "onNotifyChipConnectionClosed")
        }

        override fun onCloseBleComplete() {
            Timber.d(TAG, "onCloseBleComplete")
        }

        override fun onError(error: Throwable?) {
            super.onError(error)
            Timber.d(TAG, "onError : $error")
        }
    }

    interface CallBackHandler {
        fun onBackHandler()
    }

    private fun logAirQualityValue(
        value: Int,
        fromRefresh: Boolean,
    ) {
        val state = airQualityStateLabel(value)
        when {
            fromRefresh -> {
                lastAirQualityValue = value
                airQualityStateLogged = true
                matterLogListener()?.onMatterAirQualityStateReceived(state, "Read")
            }

            !airQualityStateLogged -> {
                airQualityStateLogged = true
                lastAirQualityValue = value
                matterLogListener()?.onMatterAirQualityStateReceived(state, "Read")
            }

            lastAirQualityValue != value -> {
                lastAirQualityValue = value
                matterLogListener()?.onMatterAirQualityStateReceived(state, "Subscription")
            }
        }
        if (!fromRefresh && !airQualitySubscriptionLogged) {
            airQualitySubscriptionLogged = true
            matterLogListener()?.onMatterAirQualitySubscriptionStarted()
        }
    }

    companion object {
        private val TAG = Companion::class.java.simpleName.toString()
        private const val SUBSCRIPTION_RETRY_DELAY_MS = 2_000L

        fun newInstance(): MatterAirQualitySensorFragment = MatterAirQualitySensorFragment()
    }
}
