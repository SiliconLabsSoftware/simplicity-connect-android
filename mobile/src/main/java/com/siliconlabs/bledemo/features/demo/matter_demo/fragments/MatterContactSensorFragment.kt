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
import com.siliconlabs.bledemo.databinding.FragmentMatterContactSensorBinding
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

class MatterContactSensorFragment : Fragment() {
    private lateinit var dialog: MessageDialogFragment
    private val dialogTag = "MessageDialog"
    private val deviceController: ChipDeviceController
        get() = ChipClient.getDeviceController(requireContext())
    private lateinit var mPrefs: SharedPreferences
    private lateinit var scope: CoroutineScope
    private lateinit var binding: FragmentMatterContactSensorBinding
    private var deviceId: Long = INIT
    private var endpointId: Int = ON_OFF_CLUSTER_ENDPOINT
    private lateinit var model: MatterScannedResultModel
    private var customProgressDialog: CustomProgressDialog? = null
    private var observationJob: Job? = null
    private var operationsActive = false
    private var lastContactState: Boolean? = null
    private var contactStateReadLogged = false
    private var contactSubscriptionStartedLogged = false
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
        binding = FragmentMatterContactSensorBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        operationsActive = true
        scope = viewLifecycleOwner.lifecycleScope
        (activity as MatterDemoActivity).hideQRScanner()
        deviceController.setCompletionListener(ContactSensorChipControllerCallback())
        binding.imageContactSensorClose.visibility = View.GONE
        binding.imageContactSensorOpen.visibility = View.VISIBLE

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
            Timber.tag(TAG).w("Contact sensor unreachable for nodeId $deviceId")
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
                isActive = { isAdded && operationsActive },
                onOffline = {
                    model.isDeviceOnline = false
                    SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, false)
                    removeProgress()
                    showMessageDialog()
                },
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
                            Timber.tag(TAG).w(error, "Contact state read failed")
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
        matterLogListener()?.onMatterContactSensorControlClosed()
        super.onDestroyView()
    }

    private val onBackPressedCallback =
        object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (this@MatterContactSensorFragment.consumeMatterActivityLogBack()) return
                if (requireActivity().supportFragmentManager.backStackEntryCount > 0) {
                    requireActivity().supportFragmentManager.popBackStack()
                } else {
                    FragmentUtils
                        .getHost(
                            this@MatterContactSensorFragment,
                            CallBackHandler::class.java,
                        ).onBackHandler()
                }
            }
        }

    private suspend fun getContactSensorClusterForDevice(): ChipClusters.BooleanStateCluster =
        ChipClusters.BooleanStateCluster(
            ChipClient.getConnectedDevicePointer(requireContext(), deviceId),
            endpointId,
        )

    private suspend fun sendReadValue() {
        getContactSensorClusterForDevice().readStateValueAttribute(
            object : ChipClusters.BooleanAttributeCallback {
                override fun onSuccess(value: Boolean) {
                    offlineWatcher?.recordSuccess()
                    if (!operationsActive || !isAdded) return
                    SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, true)
                    val state = MatterLogValueFormatter.contactSensorStateLabel(requireContext(), value)
                    when {
                        !contactStateReadLogged -> {
                            contactStateReadLogged = true
                            matterLogListener()?.onMatterContactSensorStateReceived(state, "Read")
                            lastContactState = value
                            if (!contactSubscriptionStartedLogged) {
                                contactSubscriptionStartedLogged = true
                                matterLogListener()?.onMatterContactSensorSubscriptionStarted()
                            }
                        }

                        lastContactState != value -> {
                            lastContactState = value
                            matterLogListener()?.onMatterContactSensorStateReceived(state, "Subscription")
                        }
                    }
                    requireActivity().runOnUiThread {
                        if (!operationsActive || !isAdded) return@runOnUiThread
                        if (value) {
                            binding.imageContactSensorOpen.visibility = View.GONE
                            binding.imageContactSensorClose.visibility = View.VISIBLE
                        } else {
                            binding.imageContactSensorOpen.visibility = View.VISIBLE
                            binding.imageContactSensorClose.visibility = View.GONE
                        }
                    }
                }

                override fun onError(error: Exception?) {
                    Timber.tag(TAG).e("error readStateValueAttribute :$error")
                    offlineWatcher?.recordFailure()
                }
            },
        )
    }

    private fun showMessageDialog() {
        try {
            if (!operationsActive || !isAdded || requireActivity().isFinishing) return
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
                                    this@MatterContactSensorFragment,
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
            Timber.e(TAG, "Exception Occurred: $e")
        }
    }

    inner class ContactSensorChipControllerCallback : GenericChipDeviceListener() {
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
        private val TAG = Companion::class.java.simpleName
        private const val COUNTDOWN_INTERVAL = 500L
        private const val STATE_POLL_INTERVAL_MS = 2000L

        fun newInstance(): MatterContactSensorFragment = MatterContactSensorFragment()
    }
}
