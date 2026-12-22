package com.siliconlabs.bledemo.features.demo.matter_demo.fragments

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentTransaction
import androidx.lifecycle.lifecycleScope
import chip.devicecontroller.ChipClusters
import chip.devicecontroller.ChipDeviceController
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.databinding.FragmentMatterWindowCoverBinding
import com.siliconlabs.bledemo.features.demo.matter_demo.activities.MatterDemoActivity
import com.siliconlabs.bledemo.features.demo.matter_demo.controller.GenericChipDeviceListener
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterLightFragment.Companion.ARG_DEVICE_MODEL
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterLightFragment.Companion.INIT
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterLightFragment.Companion.ON_OFF_CLUSTER_ENDPOINT
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterLightFragment.Companion.TIME_OUT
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
import kotlinx.coroutines.launch
import timber.log.Timber

class MatterWindowCoverFragment : Fragment() {
    private lateinit var dialog: MessageDialogFragment
    val dialogTag = "MessageDialog"
    private lateinit var mPrefs: SharedPreferences
    private val deviceController: ChipDeviceController
        get() = ChipClient.getDeviceController(requireContext())
    private var customProgressDialog: CustomProgressDialog? = null
    private lateinit var scope: CoroutineScope

    private var deviceId: Long = INIT
    private var endpointId: Int = ON_OFF_CLUSTER_ENDPOINT
    private lateinit var model: MatterScannedResultModel
    private lateinit var binding: FragmentMatterWindowCoverBinding
    private var operationsActive = false
    private var initialReadJob: Job? = null
    private var offlineWatcher: MatterOfflineWatcher? = null
    private var controlClosedLogged = false

    private fun matterLogListener(): MatterActivityLogListener? = activity as? MatterActivityLogListener

    private fun logControlClosedOnce() {
        if (controlClosedLogged) return
        controlClosedLogged = true
        matterLogListener()?.onMatterWindowCoverControlClosed()
    }

    private fun windowCommandOpen(): String = getString(R.string.activity_log_matter_window_cover_command_open)

    private fun windowCommandClose(): String = getString(R.string.activity_log_matter_window_cover_command_close)

    private fun windowCommandLift(): String = getString(R.string.activity_log_matter_window_cover_command_lift)

    private fun windowCommandTilt(): String = getString(R.string.activity_log_matter_window_cover_command_tilt)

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
            Timber.tag(TAG).w("Window cover device unreachable for nodeId $deviceId")
            showMessageDialog(getString(R.string.matter_device_offline_text))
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
                    showMessageDialog(getString(R.string.matter_device_offline_text))
                },
            ).also { it.start() }
    }

    private fun showMessageDialog(msg: String) {
        if (!operationsActive || !isAdded || requireActivity().isFinishing) {
            Timber.e("device offline")
            return
        }
        requireActivity().runOnUiThread {
            if (!operationsActive || !isAdded) return@runOnUiThread
            if (!MessageDialogFragment.isDialogShowing()) {
                dialog = MessageDialogFragment()
                dialog.setMessage(msg)
                dialog.setOnDismissListener {
                    removeProgress()

                    if (requireActivity().supportFragmentManager.backStackEntryCount > 0) {
                        requireActivity().supportFragmentManager.popBackStack()
                    } else {
                        FragmentUtils
                            .getHost(
                                this@MatterWindowCoverFragment,
                                CallBackHandler::class.java,
                            ).onBackHandler()
                    }
                }
                val transaction: FragmentTransaction =
                    requireActivity().supportFragmentManager.beginTransaction()

                dialog.show(transaction, dialogTag)
            }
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
        // Inflate the layout for this fragment
        binding = FragmentMatterWindowCoverBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        operationsActive = true
        scope = viewLifecycleOwner.lifecycleScope
        deviceController.setCompletionListener(WindowCoverChipControllerCallback())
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
        startOfflineWatcher()
        startInitialReads()
        binding.btnMatterWindowState.setImageResource(R.drawable.w0)
        binding.overlayImage.setImageResource(R.drawable.w0)

        binding.btnWindowClose.isLongClickable = false
        binding.btnWindowOpen.isLongClickable = false
        binding.btnWindowClose.text = requireContext().getText(R.string.matter_window_close)
        binding.btnWindowOpen.text = requireContext().getText(R.string.matter_window_open)

        binding.btnWindowLift.isLongClickable = false
        binding.btnWindowLift.isLongClickable = false
        binding.btnWindowLift.text = requireContext().getText(R.string.lift)

        binding.btnWindowTilt.isLongClickable = false
        binding.btnWindowTilt.isLongClickable = false
        binding.btnWindowTilt.text = requireContext().getText(R.string.tilt)

        binding.btnWindowOpen.setOnClickListener {
            showMatterProgressDialog(getString(R.string.matter_door_lock_in_progress))
            scope.launch {
                binding.etTilt.setText("0.0")
                binding.etLift.setText("0.0")
                sendWindowOpenCommandClick()
            }
        }

        binding.btnWindowClose.setOnClickListener {
            showMatterProgressDialog(getString(R.string.matter_door_lock_in_progress))
            scope.launch {
                binding.etTilt.setText("0.0")
                binding.etLift.setText("0.0")
                sendWindowCloseCommandClick()
            }
        }

        binding.btnWindowLift.setOnClickListener {
            showMatterProgressDialog(getString(R.string.matter_door_lock_in_progress))
            scope.launch {
                if (!binding.etLift.text.isNullOrEmpty()) {
                    var liftPtage =
                        binding.etLift.text
                            .toString()
                            .toIntOrNull()
                    if (liftPtage != null && liftPtage in 1..100) {
                        liftPtage = 100 - liftPtage
                        sendWindowLiftCommandClick(liftPtage)
                    } else {
                        removeProgress()
                        showMessage(getString(R.string.enter_valid_lift_value_error))
                    }
                } else {
                    removeProgress()
                    showMessage(getString(R.string.enter_lift_value_error))
                }
            }
        }
        binding.btnWindowTilt.setOnClickListener {
            showMatterProgressDialog(getString(R.string.matter_door_lock_in_progress))
            scope.launch {
                if (!binding.etTilt.text.isNullOrEmpty()) {
                    var tiltPtage =
                        binding.etTilt.text
                            .toString()
                            .toIntOrNull()
                    if (tiltPtage != null && tiltPtage in 1..100) {
                        tiltPtage = 100 - tiltPtage
                        sendWindowTiltCommandClick(tiltPtage)
                    } else {
                        removeProgress()
                        showMessage(getString(R.string.enter_valid_tilt_value_error))
                    }
                } else {
                    removeProgress()
                    showMessage(getString(R.string.enter_tilt_value_error))
                }
            }
        }
        (activity as MatterDemoActivity).hideQRScanner()

        // back handling
        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner,
            onBackPressedCallback,
        )

        binding.root.setOnTouchListener { v, event ->
            if (event.action == MotionEvent.ACTION_DOWN) {
                hideKeyboard()
            }
            false // Return false so the touch event can still propagate if needed
        }
    }

    private fun hideKeyboard() {
        val activity = activity ?: return
        val currentFocusView = activity.currentFocus ?: return

        // Clear focus from the EditText
        currentFocusView.clearFocus()

        // Hide the soft keyboard
        val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(currentFocusView.windowToken, 0)
    }

    private fun startInitialReads() {
        initialReadJob =
            viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                if (!operationsActive) return@launch
                try {
                    readTargetPositionLift()
                    if (operationsActive && isAdded) {
                        readTargetPositionTilt()
                    }
                } catch (error: Exception) {
                    if (operationsActive) {
                        Timber.tag(TAG).e(error, "Window cover initial read failed")
                    }
                }
            }
    }

    private fun stopActiveOperations() {
        operationsActive = false
        initialReadJob?.cancel()
        initialReadJob = null
        offlineWatcher?.cancel()
        offlineWatcher = null
        logControlClosedOnce()
    }

    override fun onDestroyView() {
        stopActiveOperations()
        super.onDestroyView()
    }

    private suspend fun readTargetPositionLift() {
        getWindowClusterForDevice().readTargetPositionLiftPercent100thsAttribute(
            object :
                ChipClusters.WindowCoveringCluster.TargetPositionLiftPercent100thsAttributeCallback {
                override fun onSuccess(value: Int?) {
                    if (!operationsActive || !isAdded || requireActivity().isFinishing) return
                    requireActivity().runOnUiThread {
                        if (!operationsActive || !isAdded) return@runOnUiThread
                        removeProgress()
                        when (value?.div(100)) {
                            0 -> {
                                binding.btnMatterWindowState.setImageResource(R.drawable.w0)
                                if (operationsActive && isAdded) {
                                    scope.launch {
                                        sendWindowOpenCommandClick()
                                    }
                                }
                            }

                            in 1..10 -> {
                                binding.btnMatterWindowState.setImageResource(R.drawable.w1)
                            }

                            in 11..20 -> {
                                binding.btnMatterWindowState.setImageResource(R.drawable.w2)
                            }

                            in 21..30 -> {
                                binding.btnMatterWindowState.setImageResource(R.drawable.w3)
                            }

                            in 31..40 -> {
                                binding.btnMatterWindowState.setImageResource(R.drawable.w4)
                            }

                            in 41..50 -> {
                                binding.btnMatterWindowState.setImageResource(R.drawable.w5)
                            }

                            in 51..60 -> {
                                binding.btnMatterWindowState.setImageResource(R.drawable.w6)
                            }

                            in 61..70 -> {
                                binding.btnMatterWindowState.setImageResource(R.drawable.w7)
                            }

                            in 71..80 -> {
                                binding.btnMatterWindowState.setImageResource(R.drawable.w8)
                            }

                            in 81..90 -> {
                                binding.btnMatterWindowState.setImageResource(R.drawable.w9)
                            }

                            in 91..100 -> {
                                binding.btnMatterWindowState.setImageResource(R.drawable.w10)
                            }

                            else -> {
                                Unit
                            }
                        }
                    }
                }

                override fun onError(ex: java.lang.Exception?) {
                    if (!operationsActive || !isAdded) return
                    requireActivity().runOnUiThread {
                        if (!operationsActive || !isAdded) return@runOnUiThread
                        removeProgress()
                        Timber.tag(TAG).e("Read LiftPercentage command failure: $ex")
                        offlineWatcher?.recordFailure()
                    }
                }
            },
        )
    }

    private suspend fun readTargetPositionTilt() {
        getWindowClusterForDevice().readTargetPositionTiltPercent100thsAttribute(
            object :
                ChipClusters.WindowCoveringCluster.TargetPositionTiltPercent100thsAttributeCallback {
                override fun onSuccess(value: Int?) {
                    if (!operationsActive || !isAdded || requireActivity().isFinishing) return
                    requireActivity().runOnUiThread {
                        if (!operationsActive || !isAdded) return@runOnUiThread
                        removeProgress()
                        when (value?.div(100)) {
                            in 0..10 -> binding.btnMatterWindowState.alpha = 0.1f
                            in 11..20 -> binding.btnMatterWindowState.alpha = 0.15f
                            in 21..30 -> binding.btnMatterWindowState.alpha = 0.25f
                            in 31..40 -> binding.btnMatterWindowState.alpha = 0.35f
                            in 41..50 -> binding.btnMatterWindowState.alpha = 0.45f
                            in 51..60 -> binding.btnMatterWindowState.alpha = 0.55f
                            in 61..70 -> binding.btnMatterWindowState.alpha = 0.65f
                            in 71..80 -> binding.btnMatterWindowState.alpha = 0.75f
                            in 81..90 -> binding.btnMatterWindowState.alpha = 0.85f
                            in 91..100 -> binding.btnMatterWindowState.alpha = 0.95f
                            else -> Unit
                        }
                    }
                }

                override fun onError(ex: java.lang.Exception?) {
                    if (!operationsActive || !isAdded) return
                    requireActivity().runOnUiThread {
                        if (!operationsActive || !isAdded) return@runOnUiThread
                        removeProgress()
                        Timber.tag(TAG).e("Read TiltPercentage command failure: $ex")
                        offlineWatcher?.recordFailure()
                    }
                }
            },
        )
    }

    private val onBackPressedCallback =
        object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (this@MatterWindowCoverFragment.consumeMatterActivityLogBack()) return
                logControlClosedOnce()
                if (requireActivity().supportFragmentManager.backStackEntryCount > 0) {
                    requireActivity().supportFragmentManager.popBackStack()
                } else {
                    FragmentUtils
                        .getHost(this@MatterWindowCoverFragment, CallBackHandler::class.java)
                        .onBackHandler()
                }
            }
        }

    private suspend fun sendWindowCloseCommandClick() {
        val command = windowCommandClose()
        matterLogListener()?.onMatterWindowCoverCommandSent(command)
        getWindowClusterForDevice().downOrClose(
            object : ChipClusters.DefaultClusterCallback {
                override fun onSuccess() {
                    if (!operationsActive || !isAdded) return
                    SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, true)
                    matterLogListener()?.onMatterWindowCoverCommandResponse(
                        command,
                        "Success",
                        "Closed",
                    )
                    requireActivity().runOnUiThread {
                        if (!operationsActive || !isAdded) return@runOnUiThread
                        Timber.tag(TAG).d("downOrClose command Success")
                        binding.btnMatterWindowState.alpha = 1.0f
                        binding.btnMatterWindowState.setImageResource(R.drawable.w10)
                        removeProgress()
                    }
                }

                override fun onError(error: Exception?) {
                    if (!operationsActive || !isAdded) return
                    SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, false)
                    matterLogListener()?.onMatterWindowCoverCommandResponse(
                        command,
                        "Failure",
                        error?.message,
                    )
                    Timber.tag(TAG).e("downOrClose command failure: $error")
                    requireActivity().runOnUiThread {
                        if (!operationsActive || !isAdded) return@runOnUiThread
                        showMessageDialog(getString(R.string.matter_device_offline_text))
                        removeProgress()
                    }
                }
            },
        )
    }

    private suspend fun sendWindowOpenCommandClick() {
        val command = windowCommandOpen()
        matterLogListener()?.onMatterWindowCoverCommandSent(command)
        getWindowClusterForDevice().upOrOpen(
            object : ChipClusters.DefaultClusterCallback {
                override fun onSuccess() {
                    if (!operationsActive || !isAdded) return
                    SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, true)
                    matterLogListener()?.onMatterWindowCoverCommandResponse(
                        command,
                        "Success",
                        "Open",
                    )
                    requireActivity().runOnUiThread {
                        if (!operationsActive || !isAdded) return@runOnUiThread
                        Timber.tag(TAG).d("upOrOpen command Success")
                        removeProgress()
                        binding.btnMatterWindowState.setImageResource(R.drawable.w0)
                    }
                }

                override fun onError(error: Exception?) {
                    if (!operationsActive || !isAdded) return
                    SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, false)
                    matterLogListener()?.onMatterWindowCoverCommandResponse(
                        command,
                        "Failure",
                        error?.message,
                    )
                    Timber.tag(TAG).e("upOrOpen command failure: $error")
                    requireActivity().runOnUiThread {
                        if (!operationsActive || !isAdded) return@runOnUiThread
                        showMessageDialog(getString(R.string.matter_device_offline_text))
                        removeProgress()
                    }
                }
            },
            TIME_OUT,
        )
    }

    private suspend fun sendWindowLiftCommandClick(liftPtage: Int) {
        val command = windowCommandLift()
        val positionLabel = "${100 - liftPtage}%"
        matterLogListener()?.onMatterWindowCoverCommandSent(command, positionLabel)
        getWindowClusterForDevice().goToLiftPercentage(
            object : ChipClusters.DefaultClusterCallback {
                override fun onSuccess() {
                    if (!operationsActive || !isAdded) return
                    SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, true)
                    matterLogListener()?.onMatterWindowCoverCommandResponse(
                        command,
                        "Success",
                        positionLabel,
                    )
                    Timber.tag(TAG).d("LiftPercentage command Success")
                    if (operationsActive && isAdded) {
                        scope.launch {
                            readTargetPositionLift()
                            if (isAdded) {
                                removeProgress()
                            }
                        }
                    }
                }

                override fun onError(error: Exception?) {
                    if (!operationsActive || !isAdded) return
                    SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, false)
                    matterLogListener()?.onMatterWindowCoverCommandResponse(
                        command,
                        "Failure",
                        error?.message,
                    )
                    Timber.tag(TAG).e("LiftPercentage command failure: $error")
                    requireActivity().runOnUiThread {
                        if (!operationsActive || !isAdded) return@runOnUiThread
                        showMessageDialog(getString(R.string.matter_device_offline_text))
                        removeProgress()
                    }
                }
            },
            liftPtage * 100,
        )
    }

    private suspend fun sendWindowTiltCommandClick(tiltPtage: Int) {
        val command = windowCommandTilt()
        val positionLabel = "${100 - tiltPtage}%"
        matterLogListener()?.onMatterWindowCoverCommandSent(command, positionLabel)
        getWindowClusterForDevice().goToTiltPercentage(
            object : ChipClusters.DefaultClusterCallback {
                override fun onSuccess() {
                    if (!operationsActive || !isAdded) return
                    SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, true)
                    matterLogListener()?.onMatterWindowCoverCommandResponse(
                        command,
                        "Success",
                        positionLabel,
                    )
                    Timber.tag(TAG).d("TiltPercentage command Success")
                    if (operationsActive && isAdded) {
                        scope.launch {
                            readTargetPositionTilt()
                            if (isAdded) {
                                removeProgress()
                            }
                        }
                    }
                }

                override fun onError(error: Exception?) {
                    if (!operationsActive || !isAdded) return
                    SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, false)
                    matterLogListener()?.onMatterWindowCoverCommandResponse(
                        command,
                        "Failure",
                        error?.message,
                    )
                    Timber.tag(TAG).e("TiltPercentage command failure: $error")
                    requireActivity().runOnUiThread {
                        if (!operationsActive || !isAdded) return@runOnUiThread
                        showMessageDialog(getString(R.string.matter_device_offline_text))
                        removeProgress()
                    }
                }
            },
            tiltPtage * 100,
        )
    }

    private suspend fun getWindowClusterForDevice(): ChipClusters.WindowCoveringCluster =
        ChipClusters.WindowCoveringCluster(
            ChipClient.getConnectedDevicePointer(requireContext(), deviceId),
            endpointId,
        )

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

    inner class WindowCoverChipControllerCallback : GenericChipDeviceListener() {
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
        private const val TAG = "MatterWindowCoverFragment"

        fun newInstance(): MatterWindowCoverFragment = MatterWindowCoverFragment()
    }
}
