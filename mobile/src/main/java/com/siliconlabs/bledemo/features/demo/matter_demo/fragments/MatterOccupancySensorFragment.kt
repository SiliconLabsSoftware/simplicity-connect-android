package com.siliconlabs.bledemo.features.demo.matter_demo.fragments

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
import com.siliconlabs.bledemo.databinding.FragmentMatterOccupancySensorBinding
import com.siliconlabs.bledemo.features.demo.matter_demo.activities.MatterDemoActivity
import com.siliconlabs.bledemo.features.demo.matter_demo.controller.GenericChipDeviceListener
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterLightFragment.Companion.ARG_DEVICE_MODEL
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

class MatterOccupancySensorFragment : Fragment() {
    private lateinit var dialog: MessageDialogFragment
    private val dialogTag = "MessageDialog"
    private lateinit var mPrefs: SharedPreferences
    private val deviceController: ChipDeviceController
        get() = ChipClient.getDeviceController(requireContext())
    private var customProgressDialog: CustomProgressDialog? = null
    private lateinit var binding: FragmentMatterOccupancySensorBinding
    private var deviceId: Long = INIT
    private var endpointId: Int = ON_OFF_CLUSTER_ENDPOINT
    private lateinit var model: MatterScannedResultModel
    private var observationJob: Job? = null
    private var operationsActive = false
    private var lastOccupancyState: Boolean? = null
    private var occupancyReadLogged = false
    private var occupancySubscriptionStartedLogged = false
    private var offlineWatcher: MatterOfflineWatcher? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mPrefs =
            requireContext().getSharedPreferences(
                MatterDemoActivity.MATTER_PREF,
                AppCompatActivity.MODE_PRIVATE,
            )
        model = requireArguments().getParcelable(ARG_DEVICE_MODEL)!!
        deviceId = model.deviceId
        Timber.tag(TAG).e("deviceID: $model")
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        binding = FragmentMatterOccupancySensorBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        operationsActive = true
        (activity as MatterDemoActivity).hideQRScanner()
        deviceController.setCompletionListener(OccupancySensorChipControllerCallback())
        binding.imageOccupancyNo.visibility = View.VISIBLE
        binding.imageOccupancyDetected.visibility = View.GONE

        if (deviceId != INIT) {
            showMatterProgressDialog(getString(R.string.matter_device_status))
            viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                val connected = checkForDeviceStatus()
                if (isAdded) {
                    withContext(Dispatchers.Main) {
                        removeProgress()
                        if (connected) {
                            startBackgroundTask()
                        }
                    }
                }
            }
        }

        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner,
            onBackPressedCallback,
        )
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
            Timber.tag(TAG).w("Occupancy sensor unreachable for nodeId $deviceId")
            removeProgress()
            stopBackgroundTask()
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
                onOffline = { handleDeviceOffline() },
            ).also { it.start() }
    }

    private fun startBackgroundTask() {
        startOfflineWatcher()
        observationJob =
            viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                while (coroutineContext.isActive && operationsActive) {
                    try {
                        sendReadValue()
                    } catch (error: Exception) {
                        if (operationsActive && isAdded) {
                            Timber.tag(TAG).w(error, "Occupancy read failed")
                        }
                        offlineWatcher?.recordFailure()
                    }
                    delay(STATE_POLL_INTERVAL_MS)
                }
            }
    }

    private fun stopBackgroundTask() {
        observationJob?.cancel()
        observationJob = null
        offlineWatcher?.cancel()
        offlineWatcher = null
    }

    private fun matterLogListener(): MatterActivityLogListener? = activity as? MatterActivityLogListener

    private fun handleDeviceOffline() {
        if (!operationsActive) return
        operationsActive = false
        stopBackgroundTask()
        SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, false)
        if (isAdded) {
            requireActivity().runOnUiThread {
                showMessageDialog()
            }
        }
    }

    private suspend fun getOccupancySensorClusterForDevice(): ChipClusters.OccupancySensingCluster =
        ChipClusters.OccupancySensingCluster(
            ChipClient.getConnectedDevicePointer(requireContext(), deviceId),
            endpointId,
        )

    private suspend fun sendReadValue() {
        getOccupancySensorClusterForDevice().readOccupancyAttribute(
            object :
                ChipClusters.IntegerAttributeCallback {
                override fun onSuccess(value: Int) {
                    offlineWatcher?.recordSuccess()
                    if (!operationsActive || !isAdded) return
                    SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, true)
                    val isOccupied = value > 0
                    val state = MatterLogValueFormatter.occupancyStateLabel(requireContext(), isOccupied)
                    when {
                        !occupancyReadLogged -> {
                            occupancyReadLogged = true
                            matterLogListener()?.onMatterOccupancySensorStateReceived(state, "Read")
                            lastOccupancyState = isOccupied
                            if (!occupancySubscriptionStartedLogged) {
                                occupancySubscriptionStartedLogged = true
                                matterLogListener()?.onMatterOccupancySensorSubscriptionStarted()
                            }
                        }

                        lastOccupancyState != isOccupied -> {
                            lastOccupancyState = isOccupied
                            matterLogListener()?.onMatterOccupancySensorStateReceived(state, "Subscription")
                        }
                    }
                    Timber.tag(TAG).d("Occupancy Value: $value")
                    requireActivity().runOnUiThread {
                        if (!operationsActive || !isAdded) return@runOnUiThread
                        if (isOccupied) {
                            binding.imageOccupancyNo.visibility = View.GONE
                            binding.imageOccupancyDetected.visibility = View.VISIBLE
                        } else {
                            binding.imageOccupancyNo.visibility = View.VISIBLE
                            binding.imageOccupancyDetected.visibility = View.GONE
                        }
                    }
                }

                override fun onError(error: Exception?) {
                    Timber.tag(TAG).e(error, "error readOccupancySensorType")
                    offlineWatcher?.recordFailure()
                }
            },
        )
    }

    private fun showMessageDialog() {
        try {
            if (!isAdded || requireActivity().isFinishing) return
            requireActivity().runOnUiThread {
                if (!isAdded) return@runOnUiThread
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
                                    this@MatterOccupancySensorFragment,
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
            Timber.tag(TAG).e(e, "Exception showing offline dialog")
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

    override fun onDestroyView() {
        operationsActive = false
        stopBackgroundTask()
        matterLogListener()?.onMatterOccupancySensorControlClosed()
        super.onDestroyView()
    }

    private val onBackPressedCallback =
        object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (this@MatterOccupancySensorFragment.consumeMatterActivityLogBack()) return
                if (requireActivity().supportFragmentManager.backStackEntryCount > 0) {
                    requireActivity().supportFragmentManager.popBackStack()
                } else {
                    FragmentUtils
                        .getHost(
                            this@MatterOccupancySensorFragment,
                            CallBackHandler::class.java,
                        ).onBackHandler()
                }
            }
        }

    inner class OccupancySensorChipControllerCallback : GenericChipDeviceListener() {
        override fun onConnectDeviceComplete() {}

        override fun onCommissioningComplete(
            nodeId: Long,
            errorCode: Long,
        ) {
            Timber.tag(TAG).d("onCommissioningComplete for nodeId $nodeId: $errorCode")
        }

        override fun onNotifyChipConnectionClosed() {
            Timber.tag(TAG).d("onNotifyChipConnectionClosed")
        }

        override fun onCloseBleComplete() {
            Timber.tag(TAG).d("onCloseBleComplete")
        }

        override fun onError(error: Throwable?) {
            super.onError(error)
            Timber.tag(TAG).d("onError : $error")
        }
    }

    interface CallBackHandler {
        fun onBackHandler()
    }

    companion object {
        private val TAG = MatterOccupancySensorFragment::class.java.simpleName
        private const val COUNTDOWN_INTERVAL = 500L
        private const val STATE_POLL_INTERVAL_MS = 2000L

        fun newInstance(): MatterOccupancySensorFragment = MatterOccupancySensorFragment()
    }
}
