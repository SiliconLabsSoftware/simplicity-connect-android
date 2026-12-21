package com.siliconlabs.bledemo.features.demo.matter_demo.fragments

import android.annotation.SuppressLint
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentTransaction
import androidx.lifecycle.lifecycleScope
import chip.devicecontroller.ChipClusters
import chip.devicecontroller.ChipDeviceController
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.databinding.FragmentMatterThermostatBinding
import com.siliconlabs.bledemo.features.demo.matter_demo.activities.MatterDemoActivity
import com.siliconlabs.bledemo.features.demo.matter_demo.controller.GenericChipDeviceListener
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterLightFragment.Companion.ARG_DEVICE_MODEL
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterLightFragment.Companion.INIT
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterLightFragment.Companion.ON_OFF_CLUSTER_ENDPOINT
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
import kotlinx.coroutines.launch
import timber.log.Timber
import kotlin.math.roundToInt

class MatterThermostatFragment : Fragment() {
    private lateinit var dialog: MessageDialogFragment
    val dialogTag = "MessageDialog"
    private lateinit var mPrefs: SharedPreferences
    private val deviceController: ChipDeviceController
        get() = ChipClient.getDeviceController(requireContext())

    private lateinit var scope: CoroutineScope
    private lateinit var binding: FragmentMatterThermostatBinding
    private var deviceId: Long = INIT
    private var endpointId: Int = ON_OFF_CLUSTER_ENDPOINT
    private lateinit var model: MatterScannedResultModel
    private var customProgressDialog: CustomProgressDialog? = null
    private var controlClosedLogged = false
    private var temperatureReadLogged = false
    private var lastTemperatureDisplay: String? = null
    private var offlineWatcher: MatterOfflineWatcher? = null

    private fun matterLogListener(): MatterActivityLogListener? = activity as? MatterActivityLogListener

    private fun logControlClosedOnce() {
        if (controlClosedLogged) return
        controlClosedLogged = true
        matterLogListener()?.onMatterThermostatControlClosed()
    }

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
        if (deviceId != null) {
            showMatterProgressDialog(getString(R.string.matter_device_status))

            // retrieveSavedDevices()
            CoroutineScope(Dispatchers.IO).launch {
                // This code will run asynchronously

                val resInfo = checkForDeviceStatus()
                if (resInfo) {
                    println("Operation was successful")
                    removeProgress()
                }
            }
        }
        // back handling
        requireActivity().onBackPressedDispatcher.addCallback(this, onBackPressedCallback)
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
            Timber.tag(TAG).w("Thermostat device unreachable for nodeId $deviceId")
            removeProgress()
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
                isActive = { isAdded },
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
                                        this@MatterThermostatFragment,
                                        CallBackHandler::class.java,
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
        binding = FragmentMatterThermostatBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        (activity as MatterDemoActivity).hideQRScanner()
        scope = viewLifecycleOwner.lifecycleScope
        deviceController.setCompletionListener(DoorChipControllerCallback())
        startOfflineWatcher()

        binding.btnReadValue.isLongClickable = false
        binding.btnReadValue.text = requireContext().getText(R.string.matter_temp_refresh)

        binding.btnReadValue.setOnClickListener {
            scope.launch { sendReadValueCommandClick() }
        }
        // Same pattern as the temperature sensor demo: subscribe as soon as the screen is open so
        // the reading appears without waiting for Refresh, and later reports keep it in sync.
        scope.launch { subscribeLocalTemperature() }
    }

    private val onBackPressedCallback =
        object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (this@MatterThermostatFragment.consumeMatterActivityLogBack()) return
                logControlClosedOnce()
                if (requireActivity().supportFragmentManager.backStackEntryCount > 0) {
                    requireActivity().supportFragmentManager.popBackStack()
                } else {
                    FragmentUtils
                        .getHost(this@MatterThermostatFragment, CallBackHandler::class.java)
                        .onBackHandler()
                }
            }
        }

    override fun onDestroyView() {
        logControlClosedOnce()
        offlineWatcher?.cancel()
        offlineWatcher = null
        super.onDestroyView()
    }

    private suspend fun getThermostatClusterForDevice(): ChipClusters.ThermostatCluster =
        ChipClusters.ThermostatCluster(
            ChipClient.getConnectedDevicePointer(requireContext(), deviceId),
            endpointId,
        )

    fun roundDoubleToInt(value: Double): Int = value.roundToInt()

    /** LocalTemperature is a signed value in hundredths of a degree Celsius. */
    fun addDecimalPointToInteger(input: Int?): Double {
        if (input == null) {
            return 0.0
        }
        return input / 100.0
    }

    private suspend fun subscribeLocalTemperature() {
        getThermostatClusterForDevice().subscribeLocalTemperatureAttribute(
            object : ChipClusters.ThermostatCluster.LocalTemperatureAttributeCallback {
                override fun onSuccess(value: Int?) {
                    SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, true)
                    showTemperature(value, SOURCE_SUBSCRIPTION)
                }

                override fun onError(ex: Exception?) {
                    SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, false)
                    Timber.tag(TAG).e("subscribe local temp failure:$ex")
                    showMessageDialog()
                }
            },
            MatterTemperatureSensorFragment.MIN_REFRESH_PERIOD_S,
            MatterTemperatureSensorFragment.MAX_REFRESH_PERIOD_S,
        )
    }

    private suspend fun sendReadValueCommandClick() {
        matterLogListener()?.onMatterThermostatReadCommandSent()
        getThermostatClusterForDevice().readLocalTemperatureAttribute(
            object :
                ChipClusters.ThermostatCluster.LocalTemperatureAttributeCallback {
                override fun onSuccess(value: Int?) {
                    offlineWatcher?.recordSuccess()
                    SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, true)
                    showTemperature(value, SOURCE_READ)
                }

                override fun onError(exe: Exception?) {
                    SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, false)
                    showMessageDialog()
                    Timber.tag(TAG).e("read local temp command failure:$exe")
                }
            },
        )
    }

    @SuppressLint("SetTextI18n")
    private fun showTemperature(
        value: Int?,
        source: String,
    ) {
        if (value == null) {
            Timber.tag(TAG).d("Local temperature reported as unavailable")
            return
        }
        if (!isAdded) return
        val activity = activity ?: return
        if (activity.isFinishing) return
        activity.runOnUiThread {
            if (!isAdded) return@runOnUiThread
            val display = SPACE + roundDoubleToInt(addDecimalPointToInteger(value)) + TEMPERATURE_UNIT
            binding.txtValue.text = display
            val trimmed = display.trim()
            when {
                !temperatureReadLogged -> {
                    temperatureReadLogged = true
                    lastTemperatureDisplay = trimmed
                    matterLogListener()?.onMatterThermostatTemperatureReceived(trimmed, SOURCE_READ)
                }

                source == SOURCE_READ || lastTemperatureDisplay != trimmed -> {
                    lastTemperatureDisplay = trimmed
                    matterLogListener()?.onMatterThermostatTemperatureReceived(trimmed, source)
                }
            }
        }
    }

    private fun showMessage(msg: String) {
        requireActivity().runOnUiThread {
            // Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
            CustomToastManager.show(
                requireContext(),
                msg,
                5000,
            )
        }
    }

    inner class DoorChipControllerCallback : GenericChipDeviceListener() {
        override fun onConnectDeviceComplete() {}

        override fun onCommissioningComplete(
            nodeId: Long,
            errorCode: Long,
        ) {
            Timber.d(TAG, "onCommissioningComplete for nodeId $nodeId: $errorCode")
            // showMessage("Address update complete for nodeId $nodeId with code $errorCode")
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

    companion object {
        private const val SOURCE_READ = "Read"
        private const val SOURCE_SUBSCRIPTION = "Subscription"

        private val TAG = Companion::class.java.simpleName.toString()

        fun newInstance(): MatterThermostatFragment = MatterThermostatFragment()
    }
}
