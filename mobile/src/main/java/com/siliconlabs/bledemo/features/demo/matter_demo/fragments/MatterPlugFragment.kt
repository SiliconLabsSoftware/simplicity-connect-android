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
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentTransaction
import androidx.lifecycle.lifecycleScope
import chip.devicecontroller.ChipClusters
import chip.devicecontroller.ChipDeviceController
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.databinding.FragmentMatterPlugBinding
import com.siliconlabs.bledemo.features.demo.matter_demo.activities.MatterDemoActivity
import com.siliconlabs.bledemo.features.demo.matter_demo.controller.GenericChipDeviceListener
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterLightFragment.Companion.INIT
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterLightFragment.Companion.ON_OFF_CLUSTER_ENDPOINT
import com.siliconlabs.bledemo.features.demo.matter_demo.model.MatterActivityLogListener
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
import com.siliconlabs.bledemo.utils.CustomToastManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber

class MatterPlugFragment : Fragment() {
    private lateinit var dialog: MessageDialogFragment
    val dialogTag = "MessageDialog"
    private lateinit var mPrefs: SharedPreferences
    private val deviceController: ChipDeviceController
        get() = ChipClient.getDeviceController(requireContext())
    private var customProgressDialog: CustomProgressDialog? = null
    private lateinit var scope: CoroutineScope
    private lateinit var binding: FragmentMatterPlugBinding
    private var deviceId: Long = INIT
    private var endpointId: Int = ON_OFF_CLUSTER_ENDPOINT
    private lateinit var model: MatterScannedResultModel
    private var operationsActive = false
    private var lastOnOffState: Boolean? = null
    private var onOffObservationJob: Job? = null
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

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        binding = FragmentMatterPlugBinding.inflate(inflater, container, false)
        return binding.root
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
            Timber.tag(TAG).w("Plug device unreachable for nodeId $deviceId")
            showOfflinePlugUi()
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
                isActive = { isAdded && operationsActive },
                onOffline = {
                    model.isDeviceOnline = false
                    SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, false)
                    removeProgress()
                    showOfflinePlugUi()
                    showMessageDialog()
                },
            ).also { it.start() }
    }

    private fun showOfflinePlugUi() {
        if (!operationsActive || !isAdded || requireActivity().isFinishing) return
        requireActivity().runOnUiThread {
            if (!operationsActive || !isAdded) return@runOnUiThread
            binding.btnMatterDeviceState.setImageResource(R.drawable.matter_plug_off)
            binding.btnMatterDeviceState.setColorFilter(
                ContextCompat.getColor(requireContext(), R.color.silabs_grey),
                android.graphics.PorterDuff.Mode.SRC_IN,
            )
        }
    }

    private fun showMessageDialog() {
        try {
            if (!operationsActive || !isAdded || requireActivity().isFinishing) {
                Timber.e("device offline")
                return
            }
            requireActivity().runOnUiThread {
                if (!operationsActive || !isAdded) return@runOnUiThread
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
                                    this@MatterPlugFragment,
                                    CallBackHandler::class.java,
                                ).onBackHandler()
                        }
                    }
                    val transaction: FragmentTransaction =
                        requireActivity().supportFragmentManager.beginTransaction()

                    dialog.show(transaction, dialogTag)
                }
            }
        } catch (e: Exception) {
            Timber.e("Exception Occurred: $e")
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

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        operationsActive = true
        scope = viewLifecycleOwner.lifecycleScope
        deviceController.setCompletionListener(LightChipControllerCallback())
        if (deviceId != INIT) {
            showMatterProgressDialog(getString(R.string.matter_device_status))
            viewLifecycleOwner.lifecycleScope.launch {
                val connected = checkForDeviceStatus()
                if (isAdded) {
                    removeProgress()
                    if (!connected) {
                        return@launch
                    }
                    startOfflineWatcher()
                    startBackgroundTask()
                }
            }
        }
        binding.btnMatterDeviceState.setImageResource(R.drawable.matter_plug_off)
        binding.btnOn.isLongClickable = false
        binding.btnOff.isLongClickable = false
        binding.btnOff.text = requireContext().getText(R.string.matter_light_off_status)
        binding.btnOn.text = requireContext().getText(R.string.matter_light_on_status)

        binding.btnOn.setOnClickListener {
            scope.launch { sendOnCommandClick() }
        }

        binding.btnOff.setOnClickListener {
            scope.launch { sendOffCommandClick() }
        }
        (activity as MatterDemoActivity).hideQRScanner()

        // back handling
        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner,
            onBackPressedCallback,
        )
    }

    private fun stopActiveOperations() {
        operationsActive = false
    }

    private val onBackPressedCallback =
        object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (this@MatterPlugFragment.consumeMatterActivityLogBack()) return
                if (requireActivity().supportFragmentManager.backStackEntryCount > 0) {
                    requireActivity().supportFragmentManager.popBackStack()
                } else {
                    FragmentUtils
                        .getHost(this@MatterPlugFragment, CallBackHandler::class.java)
                        .onBackHandler()
                }
            }
        }

    private suspend fun getPlugCluster(): ChipClusters.OnOffCluster =
        ChipClusters.OnOffCluster(
            ChipClient.getConnectedDevicePointer(requireContext(), deviceId),
            endpointId,
        )

    private suspend fun sendOnCommandClick() {
        val onCommand = MatterLogValueFormatter.onOffStateOn(requireContext())
        matterLogListener()?.onMatterOnOffCommandSent(onCommand)
        getPlugCluster().on(
            object : ChipClusters.DefaultClusterCallback {
                override fun onSuccess() {
                    if (!operationsActive || !isAdded) return
                    SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, true)
                    imageForPlugOn()
                    matterLogListener()?.onMatterOnOffCommandResponse(
                        command = onCommand,
                        result = "Success",
                        state = onCommand,
                    )
                }

                @SuppressLint("TimberArgCount")
                override fun onError(ex: Exception) {
                    if (!operationsActive || !isAdded) return
                    SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, false)
                    Timber.tag(TAG).e("ON command failure: $ex")
                    matterLogListener()?.onMatterOnOffCommandResponse(
                        command = onCommand,
                        result = "Failed",
                        state = getString(R.string.unknown),
                    )
                    requireActivity().runOnUiThread {
                        if (!operationsActive || !isAdded) return@runOnUiThread
                        removeProgress()
                        showMessageDialog()
                    }
                }
            },
        )
    }

    private suspend fun sendOffCommandClick() {
        val offCommand = MatterLogValueFormatter.onOffStateOff(requireContext())
        matterLogListener()?.onMatterOnOffCommandSent(offCommand)
        getPlugCluster().off(
            object : ChipClusters.DefaultClusterCallback {
                override fun onSuccess() {
                    if (!operationsActive || !isAdded) return
                    SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, true)
                    imageForPlugOff()
                    matterLogListener()?.onMatterOnOffCommandResponse(
                        command = offCommand,
                        result = "Success",
                        state = offCommand,
                    )
                }

                override fun onError(ex: Exception) {
                    if (!operationsActive || !isAdded) return
                    SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, false)
                    Timber.tag(TAG).e("OFF command failure :$ex")
                    matterLogListener()?.onMatterOnOffCommandResponse(
                        command = offCommand,
                        result = "Failed",
                        state = getString(R.string.unknown),
                    )
                    requireActivity().runOnUiThread {
                        if (!operationsActive || !isAdded) return@runOnUiThread
                        removeProgress()
                        showMessageDialog()
                    }
                }
            },
        )
    }

    private fun imageForPlugOn() {
        if (!operationsActive || !isAdded) return
        requireActivity().runOnUiThread {
            if (!operationsActive || !isAdded) return@runOnUiThread
            binding.btnMatterDeviceState.setImageResource(R.drawable.matter_plug_on)
            binding.btnMatterDeviceState.clearColorFilter()
        }
    }

    private fun imageForPlugOff() {
        if (!operationsActive || !isAdded) return
        requireActivity().runOnUiThread {
            if (!operationsActive || !isAdded) return@runOnUiThread
            binding.btnMatterDeviceState.setImageResource(R.drawable.matter_plug_off)
            binding.btnMatterDeviceState.clearColorFilter()
        }
    }

    private fun startBackgroundTask() {
        onOffObservationJob =
            viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                var onOffReadLogged = false
                var onOffSubscriptionStartedLogged = false
                while (coroutineContext.isActive) {
                    delay(1000)
                    try {
                        getPlugCluster().readOnOffAttribute(
                            object : ChipClusters.BooleanAttributeCallback {
                                override fun onSuccess(value: Boolean) {
                                    offlineWatcher?.recordSuccess()
                                    if (!operationsActive || !isAdded) return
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
                                        imageForPlugOn()
                                    } else {
                                        imageForPlugOff()
                                    }
                                }

                                override fun onError(error: Exception?) {
                                    Timber.tag(TAG).w(error, "OnOff read failed")
                                    offlineWatcher?.recordFailure()
                                }
                            },
                        )
                    } catch (error: Exception) {
                        if (operationsActive && isAdded) {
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
        offlineWatcher?.cancel()
        offlineWatcher = null
    }

    private fun matterLogListener(): MatterActivityLogListener? = activity as? MatterActivityLogListener

    private fun showMessage(msg: String) {
        if (!operationsActive || !isAdded) return
        requireActivity().runOnUiThread {
            if (!operationsActive || !isAdded) return@runOnUiThread
            CustomToastManager.show(
                requireContext(),
                msg,
                5000,
            )
        }
    }

    override fun onDestroyView() {
        stopActiveOperations()
        stopBackgroundTask()
        matterLogListener()?.onMatterPlugControlClosed()
        model.isDeviceOnline = false
        super.onDestroyView()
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
            Timber.tag(TAG).d("onError: $error")
        }
    }

    interface CallBackHandler {
        fun onBackHandler()
    }

    companion object {
        private const val TAG = "MatterPlugFragment"
        const val ARG_DEVICE_MODEL = "device_model"

        fun newInstance(): MatterPlugFragment = MatterPlugFragment()
    }
}
