package com.siliconlabs.bledemo.features.demo.matter_demo.fragments

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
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
import com.google.android.material.button.MaterialButton
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.databinding.FragmentMatterDoorLightBinding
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
import com.siliconlabs.bledemo.features.demo.matter_demo.utils.consumeMatterActivityLogBack
import com.siliconlabs.bledemo.features.demo.matter_demo.utils.MatterDeviceReachability
import com.siliconlabs.bledemo.features.demo.matter_demo.utils.MatterOfflineWatcher
import com.siliconlabs.bledemo.features.demo.matter_demo.utils.MessageDialogFragment
import com.siliconlabs.bledemo.features.demo.matter_demo.utils.SharedPrefsUtils
import com.siliconlabs.bledemo.utils.CustomToastManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import java.util.Optional
import java.util.concurrent.atomic.AtomicBoolean


class MatterDoorLockFragment : Fragment() {

    private lateinit var dialog: MessageDialogFragment
    private val dialogTag = "MessageDialog"
    private val deviceController: ChipDeviceController
        get() = ChipClient.getDeviceController(requireContext())
    private lateinit var mPrefs: SharedPreferences

    private lateinit var scope: CoroutineScope
    private lateinit var binding: FragmentMatterDoorLightBinding
    private var deviceId: Long = INIT
    private var endpointId: Int = ON_OFF_CLUSTER_ENDPOINT
    private lateinit var model: MatterScannedResultModel
    private var customProgressDialog: CustomProgressDialog? = null
    private var lockStateLogged = false
    private var lockSubscriptionLogged = false
    private var subscriptionJob: Job? = null
    private var subscriptionActive = false
    private var lastLockState: Int? = null
    private val resubscribeNeeded = AtomicBoolean(true)
    private var offlineWatcher: MatterOfflineWatcher? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mPrefs = requireContext().getSharedPreferences(
            MatterDemoActivity.MATTER_PREF,
            AppCompatActivity.MODE_PRIVATE
        )
        if (requireArguments() != null) {
            model = requireArguments().getParcelable(ARG_DEVICE_MODEL)!!
            deviceId = model.deviceId
            Timber.tag(TAG).e("deviceID: $model")
        }
    }


    private suspend fun checkForDeviceStatus(): Boolean {
        val context = context ?: return false
        // Right after the app is started there is no CASE session yet, so the first probe can time
        // out while the node is still being resolved. Confirm with a second attempt before telling
        // the user the lock is offline, the same way the offline watcher confirms before reporting.
        var connected = MatterDeviceReachability.isReachable(context, deviceId)
        if (!connected && isAdded) {
            delay(ENTRY_PROBE_RETRY_DELAY_MS)
            connected = MatterDeviceReachability.isReachable(context, deviceId)
        }
        if (!isAdded) {
            return false
        }
        model.isDeviceOnline = connected
        SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, connected)
        if (connected) {
            matterLogListener()?.onMatterDeviceConnected()
        } else {
            Timber.tag(TAG).w("Door lock device unreachable for nodeId $deviceId")
            showMessageDialog()
        }
        return connected
    }

    private fun startOfflineWatcher() {
        offlineWatcher?.cancel()
        offlineWatcher = MatterOfflineWatcher(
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

    private fun removeProgress() {
        if (customProgressDialog?.isShowing() == true) {
            customProgressDialog?.dismiss()
        }
    }

    private fun showMatterProgressDialog(message: String) {
        customProgressDialog = CustomProgressDialog(requireContext())
        customProgressDialog!!.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        customProgressDialog!!.setCanceledOnTouchOutside(false)
        customProgressDialog!!.setMessage(message)
        customProgressDialog!!.show()
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = FragmentMatterDoorLightBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        (activity as MatterDemoActivity).hideQRScanner()
        scope = viewLifecycleOwner.lifecycleScope
        deviceController.setCompletionListener(DoorChipControllerCallback())
        if (deviceId != INIT) {
            showMatterProgressDialog(getString(R.string.matter_device_status))
            viewLifecycleOwner.lifecycleScope.launch {
                val connected = checkForDeviceStatus()
                if (isAdded) {
                    removeProgress()
                    if (!connected) {
                        return@launch
                    }
                }
            }
        }
        //startBackgroundTask()
        binding.btnMatterDeviceState.setImageResource(R.drawable.door_lock)
        binding.txtClusterName.text = requireContext().getText(R.string.matter_door_title)
        binding.btnOn.icon = ContextCompat.getDrawable(requireActivity(), R.drawable.ic_btn_lock)
        binding.btnOn.iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
        binding.btnOn.iconPadding = resources.getDimensionPixelSize(R.dimen.matter_8dp)
        binding.btnOn.iconTint = ColorStateList.valueOf(
            ContextCompat.getColor(
                requireContext(),
                R.color.silabs_redtheme_primary_color
            )
        )

        binding.btnOn.isLongClickable = false
        binding.btnOff.isLongClickable = false

        binding.btnOn.text = requireContext().getText(R.string.matter_locked_status)
        binding.btnOff.text = requireContext().getText(R.string.matter_unlock_status)
        binding.btnOff.icon = ContextCompat.getDrawable(requireActivity(), R.drawable.ic_btn_unlock)
        binding.btnOff.iconTint = ColorStateList.valueOf(
            ContextCompat.getColor(
                requireContext(),
                R.color.silabs_redtheme_primary_color
            )
        )
        binding.btnOff.iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
        binding.btnOff.iconPadding = resources.getDimensionPixelSize(R.dimen.matter_2dp)
        binding.btnToggle.visibility = View.GONE
        binding.btnOn.setOnClickListener {
            showMatterProgressDialog(getString(R.string.matter_door_lock_in_progress))
            scope.launch {
                sendLockCommandClick()
            }
        }

        binding.btnOff.setOnClickListener {
            showMatterProgressDialog(getString(R.string.matter_door_lock_in_progress))
            scope.launch {
                sendUnlockCommandClick()
            }
        }
        //back handling
        requireActivity().onBackPressedDispatcher.addCallback(
            requireActivity(),
            onBackPressedCallback
        )
        scope.launch {
            readLockState(requireActivity())
        }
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
                                FragmentUtils.getHost(
                                    this@MatterDoorLockFragment,
                                    CallBackHandler::class.java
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
            Timber.e("device offline :$e")
        }

    }

    private val onBackPressedCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            if (this@MatterDoorLockFragment.consumeMatterActivityLogBack()) return
            if (requireActivity().supportFragmentManager.backStackEntryCount > 0) {
                requireActivity().supportFragmentManager.popBackStack();
            } else {
                FragmentUtils.getHost(this@MatterDoorLockFragment, CallBackHandler::class.java)
                    .onBackHandler()
            }
        }
    }

    private suspend fun getLockUnlockClusterForDevice(): ChipClusters.DoorLockCluster {
        return getLockUnlockClusterForDevice(requireContext())
    }

    private suspend fun getLockUnlockClusterForDevice(context: Context): ChipClusters.DoorLockCluster {
        return ChipClusters.DoorLockCluster(
            ChipClient.getConnectedDevicePointer(context, deviceId),
            endpointId
        )
    }

    /**
     * Reads the current lock state once so the screen shows the real state immediately, instead of
     * sitting on its placeholder icon until the first subscription report arrives.
     */
    private suspend fun readLockState(context: Context) {
        getLockUnlockClusterForDevice(context).readLockStateAttribute(
            object : ChipClusters.DoorLockCluster.LockStateAttributeCallback {
                override fun onSuccess(value: Int?) {
                    offlineWatcher?.recordSuccess()
                    onLockStateReported(value)
                }

                override fun onError(ex: java.lang.Exception?) {
                    Timber.tag(TAG).e("Lock state read failed: $ex")
                    offlineWatcher?.recordFailure()
                }
            }
        )
    }

    private suspend fun handleSubscription(context: Context) {
        getLockUnlockClusterForDevice(context).subscribeLockStateAttribute(
            object : ChipClusters.DoorLockCluster.LockStateAttributeCallback {
                override fun onSuccess(value: Int?) {
                    offlineWatcher?.recordSuccess()
                    onLockStateReported(value)
                }

                override fun onError(ex: java.lang.Exception?) {
                    Timber.tag(TAG).e("LockStateAttributeCallback Error $ex")
                    offlineWatcher?.recordFailure()
                    resubscribeNeeded.set(true)
                }

            },
            MatterTemperatureSensorFragment.MIN_REFRESH_PERIOD_S,
            MatterTemperatureSensorFragment.MAX_REFRESH_PERIOD_S
        )
    }

    /** Cluster callbacks arrive on Matter threads, so the icon is updated on the main thread. */
    private fun onLockStateReported(value: Int?) {
        if (!subscriptionActive || !isAdded) return
        val activity = activity ?: return
        if (activity.isFinishing) return
        activity.runOnUiThread {
            if (!subscriptionActive || !isAdded) return@runOnUiThread
            val stateLabel = lockStateLabel(value)
            if (stateLabel != null) {
                when {
                    !lockStateLogged -> {
                        lockStateLogged = true
                        matterLogListener()?.onMatterLockStateReceived(stateLabel, "Read")
                    }

                    lastLockState != value -> {
                        matterLogListener()?.onMatterLockStateReceived(stateLabel, "Subscription")
                    }
                }
                lastLockState = value
            }
            when (value) {
                LOCK_STATE_LOCKED -> {
                    binding.btnMatterDeviceState.setImageResource(R.drawable.door_lock)
                }

                LOCK_STATE_UNLOCKED -> {
                    binding.btnMatterDeviceState.setImageResource(R.drawable.door_unlock)
                }

                else -> Timber.tag(TAG).d("Unhandled lock state value: $value")
            }
        }
    }

    private fun lockStateLabel(value: Int?): String? {
        return when (value) {
            LOCK_STATE_LOCKED -> getString(R.string.activity_log_value_door_locked)
            LOCK_STATE_UNLOCKED -> getString(R.string.activity_log_value_door_unlocked)
            else -> null
        }
    }

    /**
     * Keeps the lock state subscription alive for as long as the screen is open.
     *
     * One attempt is not enough. A cold app start has no CASE session yet, so the first attempt can
     * fail while the node is still being resolved, and a device that reboots silently drops an
     * established subscription. Both cases are retried here, and every attempt reads the attribute
     * first so the icon matches the device even before reports resume.
     */
    private fun startBackgroundTask() {
        if (subscriptionJob?.isActive == true) return
        if (!lockSubscriptionLogged) {
            lockSubscriptionLogged = true
            matterLogListener()?.onMatterLockSubscriptionStarted()
        }
        subscriptionActive = true
        resubscribeNeeded.set(true)
        startOfflineWatcher()
        val appContext = requireContext().applicationContext
        subscriptionJob = viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            while (isActive && subscriptionActive) {
                if (resubscribeNeeded.compareAndSet(true, false)) {
                    try {
                        // Bounded so a stalled connection attempt cannot hold the shared connection
                        // lock and starve the offline watcher's probe.
                        val attempted = withTimeoutOrNull(SUBSCRIPTION_ATTEMPT_TIMEOUT_MS) {
                            readLockState(appContext)
                            handleSubscription(appContext)
                        }
                        if (attempted == null) {
                            Timber.tag(TAG).w("Lock state subscription attempt timed out; retrying")
                            offlineWatcher?.recordFailure()
                            resubscribeNeeded.set(true)
                        }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        if (subscriptionActive) {
                            Timber.tag(TAG).e(error, "Lock state subscription failed; retrying")
                        }
                        offlineWatcher?.recordFailure()
                        resubscribeNeeded.set(true)
                    }
                }
                delay(SUBSCRIPTION_RETRY_DELAY_MS)
            }
        }
    }

    private fun stopBackgroundTask() {
        subscriptionActive = false
        subscriptionJob?.cancel()
        subscriptionJob = null
    }

    private fun matterLogListener(): MatterActivityLogListener? {
        return activity as? MatterActivityLogListener
    }

    override fun onDestroyView() {
        stopBackgroundTask()
        matterLogListener()?.onMatterDoorControlClosed()
        super.onDestroyView()
    }

    private suspend fun sendLockCommandClick() {
        val lockCommand = getString(R.string.matter_locked_status)
        val lockedState = getString(R.string.activity_log_value_door_locked)
        matterLogListener()?.onMatterLockCommandSent(lockCommand)
        getLockUnlockClusterForDevice().lockDoor(
            object : ChipClusters.DefaultClusterCallback {
                override fun onSuccess() {
                    if (!isAdded) return
                    requireActivity().runOnUiThread {
                        if (!isAdded) return@runOnUiThread
                        removeProgress()
                        Timber.tag(TAG).e("Lock command Success")
                        SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, true)
                        binding.btnMatterDeviceState.setImageResource(R.drawable.door_lock)
                        matterLogListener()?.onMatterLockCommandResponse(
                            command = lockCommand,
                            result = "Success",
                            state = lockedState,
                        )
                    }
                }

                override fun onError(error: Exception?) {
                    if (!isAdded) return
                    requireActivity().runOnUiThread {
                        if (!isAdded) return@runOnUiThread
                        removeProgress()
                        SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, false)
                        matterLogListener()?.onMatterLockCommandResponse(
                            command = lockCommand,
                            result = "Failed",
                            state = getString(R.string.unknown),
                        )
                        showMessageDialog()
                    }
                }
            }, Optional.empty(),
            DOOR_LOCK_COMMAND_TIMEOUT_MS
        )
    }


    private suspend fun sendUnlockCommandClick() {
        val unlockCommand = getString(R.string.matter_unlock_status)
        val unlockedState = getString(R.string.activity_log_value_door_unlocked)
        matterLogListener()?.onMatterLockCommandSent(unlockCommand)
        getLockUnlockClusterForDevice().unlockDoor(
            object : ChipClusters.DefaultClusterCallback {
                override fun onSuccess() {
                    if (!isAdded) return
                    requireActivity().runOnUiThread {
                        if (!isAdded) return@runOnUiThread
                        removeProgress()
                        Timber.tag(TAG).e("Unlock command Success")
                        SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, true)
                        binding.btnMatterDeviceState.setImageResource(R.drawable.door_unlock)
                        matterLogListener()?.onMatterLockCommandResponse(
                            command = unlockCommand,
                            result = "Success",
                            state = unlockedState,
                        )
                    }
                }

                @SuppressLint("TimberArgCount")
                override fun onError(error: Exception?) {
                    if (!isAdded) return
                    requireActivity().runOnUiThread {
                        if (!isAdded) return@runOnUiThread
                        removeProgress()
                        SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, false)
                        Timber.tag(TAG).e("Unlock command failure: $error")
                        matterLogListener()?.onMatterLockCommandResponse(
                            command = unlockCommand,
                            result = "Failed",
                            state = getString(R.string.unknown),
                        )
                        showMessageDialog()
                    }
                }

            }, Optional.empty(),
            DOOR_LOCK_COMMAND_TIMEOUT_MS
        )
    }

    private fun showMessage(msg: String) {
        requireActivity().runOnUiThread {
            // Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
            CustomToastManager.show(
                requireContext(), msg, 5000
            )
        }
    }


    inner class DoorChipControllerCallback : GenericChipDeviceListener() {
        override fun onConnectDeviceComplete() {}

        override fun onCommissioningComplete(nodeId: Long, errorCode: Long) {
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
            Timber.tag(TAG).d("onError : $error")
        }
    }

    interface CallBackHandler {
        fun onBackHandler()
    }

    companion object {
        private val TAG = Companion::class.java.simpleName.toString()
        private const val LOCK_STATE_LOCKED = 1
        private const val LOCK_STATE_UNLOCKED = 2
        private const val DOOR_LOCK_COMMAND_TIMEOUT_MS = 5000
        private const val SUBSCRIPTION_RETRY_DELAY_MS = 2_000L
        private const val SUBSCRIPTION_ATTEMPT_TIMEOUT_MS = 15_000L
        private const val ENTRY_PROBE_RETRY_DELAY_MS = 500L

        fun newInstance(): MatterDoorLockFragment = MatterDoorLockFragment()
    }

}


