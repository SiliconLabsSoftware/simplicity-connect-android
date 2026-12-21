package com.siliconlabs.bledemo.features.demo.matter_demo.fragments

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.OnBackPressedCallback
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentTransaction
import androidx.lifecycle.lifecycleScope
import chip.devicecontroller.ChipClusters
import chip.devicecontroller.ChipDeviceController
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.databinding.FragmentMatterDoorLightBinding
import com.siliconlabs.bledemo.features.demo.matter_demo.activities.MatterDemoActivity
import com.siliconlabs.bledemo.features.demo.matter_demo.controller.GenericChipDeviceListener
import com.siliconlabs.bledemo.features.demo.matter_demo.model.MatterActivityLogListener
import com.siliconlabs.bledemo.features.demo.matter_demo.model.MatterOnOffCommandContext
import com.siliconlabs.bledemo.features.demo.matter_demo.model.MatterScannedResultModel
import com.siliconlabs.bledemo.features.demo.matter_demo.utils.ChipClient
import com.siliconlabs.bledemo.features.demo.matter_demo.utils.CustomProgressDialog
import com.siliconlabs.bledemo.features.demo.matter_demo.utils.FragmentUtils
import com.siliconlabs.bledemo.features.demo.matter_demo.utils.MatterDeviceReachability
import com.siliconlabs.bledemo.features.demo.matter_demo.utils.MatterLogValueFormatter
import com.siliconlabs.bledemo.features.demo.matter_demo.utils.MatterOfflineWatcher
import com.siliconlabs.bledemo.features.demo.matter_demo.utils.MessageDialogFragment
import com.siliconlabs.bledemo.features.demo.matter_demo.utils.SharedPrefsUtils
import com.siliconlabs.bledemo.features.demo.matter_demo.utils.consumeMatterActivityLogBack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber

class MatterLightFragment : Fragment() {
    private lateinit var dialog: MessageDialogFragment
    private var customProgressDialog: CustomProgressDialog? = null
    private val dialogTag = "MessageDialog"
    private val deviceController: ChipDeviceController
        get() = ChipClient.getDeviceController(requireContext())
    private lateinit var scope: CoroutineScope
    private lateinit var binding: FragmentMatterDoorLightBinding
    private var deviceId: Long = 0
    private var endpointId: Int = ON_OFF_CLUSTER_ENDPOINT
    private lateinit var model: MatterScannedResultModel
    private lateinit var mPrefs: SharedPreferences
    private var currLightStatus: Boolean = false
    private var lastOnOffState: Boolean? = null
    private var onOffObservationJob: Job? = null
    private var offlineWatcher: MatterOfflineWatcher? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mPrefs =
            requireContext().getSharedPreferences(
                MatterDemoActivity.MATTER_PREF,
                Context.MODE_PRIVATE,
            )

        model = requireArguments().getParcelable(ARG_DEVICE_MODEL)!!
        deviceId = model.deviceId
        Timber.tag(TAG).d("deviceID: $model")

        showMatterProgressDialog(getString(R.string.matter_device_status))

        // retrieveSavedDevices()
        CoroutineScope(Dispatchers.IO).launch {
            // This code will run asynchronously
            val results = checkForDeviceStatus()
            if (results) {
                println("Operation was successful")
                removeProgress()
            }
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
                                        this@MatterLightFragment,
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
                Timber.tag(TAG).e("device offline")
            }
        } catch (e: Exception) {
            Timber.e("Exception Occurred $e")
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
    ): View {
        binding = FragmentMatterDoorLightBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        scope = viewLifecycleOwner.lifecycleScope
        deviceController.setCompletionListener(LightChipControllerCallback())
        // Show bulb immediately; live On/Off tint updates when the first cluster read returns.
        imageForLightOff()
        startOfflineWatcher()
        startBackgroundTask()
        binding.btnOn.isLongClickable = false
        binding.btnOff.isLongClickable = false
        binding.btnOff.text = requireContext().getText(R.string.matter_light_off_status)
        binding.btnOn.text = requireContext().getText(R.string.matter_light_on_status)
        binding.btnToggle.text = requireContext().getText(R.string.matter_light_toggle_status)

        binding.btnOn.setOnClickListener {
            scope.launch {
                sendOnCommandClick()
            }
        }

        binding.btnOff.setOnClickListener {
            scope.launch { sendOffCommandClick() }
        }

        binding.btnToggle.setOnClickListener {
            scope.launch { sendToggleCommandClicked() }
        }
        (activity as MatterDemoActivity).hideQRScanner()

        // back handling
        requireActivity().onBackPressedDispatcher.addCallback(
            requireActivity(),
            onBackPressedCallback,
        )
    }

    private val onBackPressedCallback =
        object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (this@MatterLightFragment.consumeMatterActivityLogBack()) return
                if (isAdded) {
                    if (requireActivity().supportFragmentManager.backStackEntryCount > 0) {
                        requireActivity().supportFragmentManager.popBackStack()
                    } else {
                        FragmentUtils
                            .getHost(this@MatterLightFragment, CallBackHandler::class.java)
                            .onBackHandler()
                    }
                }
            }
        }

    private suspend fun getOnOffClusterForDevice(): ChipClusters.OnOffCluster =
        ChipClusters.OnOffCluster(
            ChipClient.getConnectedDevicePointer(requireContext(), deviceId),
            endpointId,
        )

    private suspend fun sendOnCommandClick() {
        val commandContext = onOffCommandContext(MatterLogValueFormatter.OnOffCommand.ON)
        val onCommand = MatterLogValueFormatter.onOffStateOn(requireContext())
        matterLogListener()?.onMatterOnOffCommandSent(onCommand)
        getOnOffClusterForDevice().on(
            object : ChipClusters.DefaultClusterCallback {
                override fun onSuccess() {
                    imageForLightOn()
                    SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, true)
                    matterLogListener()?.onMatterOnOffCommandResponse(
                        command = onCommand,
                        result = "Success",
                        state = onCommand,
                    )
                }

                override fun onError(ex: Exception) {
                    SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, false)
                    Timber.tag(TAG).e("ON command failure $ex")
                    matterLogListener()?.onMatterOnOffCommandResponse(
                        command = onCommand,
                        result = "Failed",
                        state = getString(R.string.unknown),
                    )
                    showMessageDialog()
                }
            },
            TIME_OUT,
        )
    }

    private suspend fun sendOffCommandClick() {
        val commandContext = onOffCommandContext(MatterLogValueFormatter.OnOffCommand.OFF)
        val offCommand = MatterLogValueFormatter.onOffStateOff(requireContext())
        matterLogListener()?.onMatterOnOffCommandSent(offCommand)
        getOnOffClusterForDevice().off(
            object : ChipClusters.DefaultClusterCallback {
                override fun onSuccess() {
                    SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, true)
                    imageForLightOff()
                    matterLogListener()?.onMatterOnOffCommandResponse(
                        command = offCommand,
                        result = "Success",
                        state = offCommand,
                    )
                }

                override fun onError(ex: Exception) {
                    SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, false)
                    Timber.tag(TAG).e("OFF command failure $ex")
                    matterLogListener()?.onMatterOnOffCommandResponse(
                        command = offCommand,
                        result = "Failed",
                        state = getString(R.string.unknown),
                    )
                    showMessageDialog()
                }
            },
        )
    }

    private suspend fun sendToggleCommandClicked() {
        val commandContext = onOffCommandContext(MatterLogValueFormatter.OnOffCommand.TOGGLE)
        matterLogListener()?.onMatterOnOffCommandSent(getString(R.string.matter_light_toggle_status))
        getOnOffClusterForDevice().toggle(
            object : ChipClusters.DefaultClusterCallback {
                override fun onSuccess() {
                    val resultValue =
                        if (currLightStatus) {
                            imageForLightOff()
                            MatterLogValueFormatter.onOffStateOff(requireContext())
                        } else {
                            imageForLightOn()
                            MatterLogValueFormatter.onOffStateOn(requireContext())
                        }
                    matterLogListener()?.onMatterOnOffCommandResponse(
                        command = getString(R.string.matter_light_toggle_status),
                        result = "Success",
                        state = resultValue,
                    )
                }

                override fun onError(ex: Exception) {
                    SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, false)
                    Timber.tag(TAG).e("OFF command failure:$ex")
                    matterLogListener()?.onMatterOnOffCommandResponse(
                        command = getString(R.string.matter_light_toggle_status),
                        result = "Failed",
                        state = getString(R.string.unknown),
                    )
                }
            },
        )
    }

    private fun onOffCommandContext(command: MatterLogValueFormatter.OnOffCommand): MatterOnOffCommandContext =
        MatterOnOffCommandContext(
            nodeId = deviceId,
            endpointId = endpointId,
            command = command,
            deviceName = model.matterName,
        )

    private fun imageForLightOff() {
        if (isAdded) {
            requireActivity().runOnUiThread {
                binding.btnMatterDeviceState.setImageResource(R.drawable.matter_light)
                binding.btnMatterDeviceState.setColorFilter(
                    ContextCompat.getColor(requireContext(), R.color.silabs_rebranding_2373_matter_image_disable_color),
                    android.graphics.PorterDuff.Mode.SRC_IN,
                )
            }
            currLightStatus = false
        }
    }

    private fun imageForLightOn() {
        if (isAdded) {
            requireActivity().runOnUiThread {
                binding.btnMatterDeviceState.setImageResource(R.drawable.matter_light)
                binding.btnMatterDeviceState.setColorFilter(
                    ContextCompat.getColor(requireContext(), R.color.silabs_yellow),
                    android.graphics.PorterDuff.Mode.SRC_IN,
                )
            }
            currLightStatus = true
        }
    }

    inner class LightChipControllerCallback : GenericChipDeviceListener() {
        override fun onConnectDeviceComplete() {}

        override fun onCommissioningComplete(
            nodeId: Long,
            errorCode: Long,
        ) {
            Timber.tag(TAG).d("onCommissioningComplete for nodeId $nodeId: $errorCode")
            // showMessage("Address update complete for nodeId $nodeId with code $errorCode")
        }

        override fun onNotifyChipConnectionClosed() {
            Timber.tag(TAG).d("onNotifyChipConnectionClosed")
        }

        override fun onCloseBleComplete() {
            Timber.tag(TAG).d("onCloseBleComplete")
        }

        override fun onError(error: Throwable?) {
            super.onError(error)
            println("MatterLight OnError: $error")
            Timber.tag(TAG).e("OnError: $error")
        }
    }

    interface CallBackHandler {
        fun onBackHandler()
    }

    private fun startBackgroundTask() {
        onOffObservationJob =
            viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                var onOffReadLogged = false
                var onOffSubscriptionStartedLogged = false
                var firstPoll = true
                while (coroutineContext.isActive) {
                    // Skip delay before the first read so the icon can update ASAP after commissioning.
                    if (!firstPoll) {
                        delay(1000)
                    }
                    firstPoll = false
                    try {
                        getOnOffClusterForDevice().readOnOffAttribute(
                            object :
                                ChipClusters.BooleanAttributeCallback {
                                override fun onSuccess(value: Boolean) {
                                    offlineWatcher?.recordSuccess()
                                    if (!isAdded) return
                                    val state = MatterLogValueFormatter.onOffStateLabel(requireContext(), value)
                                    when {
                                        !onOffReadLogged -> {
                                            onOffReadLogged = true
                                            matterLogListener()?.onMatterOnOffStateReceived(state, "Read")
                                            lastOnOffState = value
                                            if (!onOffSubscriptionStartedLogged) {
                                                onOffSubscriptionStartedLogged = true
                                                matterLogListener()?.onMatterOnOffSubscriptionStarted()
                                            }
                                        }

                                        lastOnOffState != value -> {
                                            lastOnOffState = value
                                            matterLogListener()?.onMatterOnOffStateReceived(state, "Subscription")
                                        }
                                    }
                                    if (value) {
                                        imageForLightOn()
                                    } else {
                                        imageForLightOff()
                                    }
                                }

                                override fun onError(error: java.lang.Exception?) {
                                    Timber.tag(TAG).w(error, "OnOff read failed")
                                    offlineWatcher?.recordFailure()
                                }
                            },
                        )
                    } catch (error: Exception) {
                        if (isAdded) {
                            Timber.tag(TAG).w(error, "OnOff read failed")
                        }
                        offlineWatcher?.recordFailure()
                    }
                }
            }
    }

    private fun stopBackgroundTask() {
        onOffObservationJob?.cancel()
        onOffObservationJob = null
    }

    private fun matterLogListener(): MatterActivityLogListener? = activity as? MatterActivityLogListener

    override fun onDestroyView() {
        matterLogListener()?.onMatterLightControlClosed()
        super.onDestroyView()
        offlineWatcher?.cancel()
        offlineWatcher = null
        stopBackgroundTask()
    }

    companion object {
        private const val TAG = "MatterLightFragment"

        const val ON_OFF_CLUSTER_ENDPOINT = 1

        const val ARG_DEVICE_MODEL = "device_model"
        const val ARG_DEVICE_INFO = "device_info"
        const val TIME_OUT = 900
        const val INIT = 0L

        fun newInstance(): MatterLightFragment = MatterLightFragment()
    }
}
