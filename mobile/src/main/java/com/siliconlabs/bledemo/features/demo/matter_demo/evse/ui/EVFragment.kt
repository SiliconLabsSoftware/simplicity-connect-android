package com.siliconlabs.bledemo.features.demo.matter_demo.evse.ui

import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import chip.devicecontroller.ChipClusters
import chip.devicecontroller.ChipStructs
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.features.demo.matter_demo.activities.MatterDemoActivity
import com.siliconlabs.bledemo.features.demo.matter_demo.evse.presentation.EVViewModel
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterLightFragment.Companion.ARG_DEVICE_MODEL
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterLightFragment.Companion.INIT
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterLightFragment.Companion.ON_OFF_CLUSTER_ENDPOINT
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
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

@AndroidEntryPoint
class EVFragment : Fragment() {
    private val vm: EVViewModel by viewModels()

    private lateinit var mPrefs: SharedPreferences
    private lateinit var model: MatterScannedResultModel
    private var deviceId: Long = INIT
    private var endpointId: Int = ON_OFF_CLUSTER_ENDPOINT
    private var customProgressDialog: CustomProgressDialog? = null
    private lateinit var dialog: MessageDialogFragment
    private val dialogTag = "MessageDialog"

    // Compose state holder for mode cluster once available.
    private val energyEvseModeClusterState = mutableStateOf<ChipClusters.EnergyEvseModeCluster?>(null)

    // State holder for main EnergyEvseCluster (used for VehicleID + StateOfCharge + State)
    private val energyEvseClusterState = mutableStateOf<ChipClusters.EnergyEvseCluster?>(null)

    // Track if we've already processed an offline condition to avoid duplicate dialogs
    private var isDeviceMarkedOffline = false
    private var operationsActive = false
    private var composeView: ComposeView? = null
    private var lastLoggedCurrentModeId: Int? = null
    private var lastLoggedVehicleId: String? = null
    private var offlineWatcher: MatterOfflineWatcher? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mPrefs =
            requireContext().getSharedPreferences(
                MatterDemoActivity.MATTER_PREF,
                AppCompatActivity.MODE_PRIVATE,
            )
        if (arguments != null) {
            val argModel =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    requireArguments().getParcelable(ARG_DEVICE_MODEL, MatterScannedResultModel::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    requireArguments().getParcelable(ARG_DEVICE_MODEL)
                }
            model = argModel!!
            deviceId = model.deviceId
            Timber.tag(TAG).e("deviceID: $model")
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View =
        ComposeView(requireContext()).also { composeView = it }.apply {
            fitsSystemWindows = true
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
        }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        operationsActive = true
        bindActivityLogging()
        (activity as? MatterDemoActivity)?.hideQRScanner()
        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner,
            onBackPressedCallback,
        )
        if (deviceId != INIT) {
            showMatterProgressDialog(getString(R.string.matter_device_status))
            viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                val connected = checkForDeviceStatus()
                if (isAdded) {
                    removeProgress()
                    if (!connected) {
                        return@launch
                    }
                }
            }
        }
        composeView?.setContent {
            val modeCluster = energyEvseModeClusterState.value
            val evseCluster = energyEvseClusterState.value
            val uiState by vm.ui.collectAsState()

            // React to offline from ViewModel flow (watchdog / polling failures)
            LaunchedEffect(uiState.isOffline) {
                if (uiState.isOffline && !isDeviceMarkedOffline) {
                    handleOfflineFromViewModel()
                }
            }

            // Trigger vehicle ID read when cluster becomes available
            LaunchedEffect(evseCluster) {
                evseCluster?.let { readVehicleId(it) }
            }
            // Start observing EVSE attributes after the cluster is ready; stagger to avoid
            // flooding the device with concurrent reads right after connect.
            LaunchedEffect(evseCluster) {
                evseCluster?.let { cluster ->
                    delay(2000)
                    vm.startObservingChargingState(cluster)
                    delay(1000)
                    vm.startObservingStateOfCharge(cluster)
                }
            }

            // Once mode cluster becomes available, read SupportedModes + CurrentMode.
            LaunchedEffect(modeCluster) {
                modeCluster?.let { c ->
                    try {
                        c.readSupportedModesAttribute(
                            object : ChipClusters.EnergyEvseModeCluster.SupportedModesAttributeCallback {
                                override fun onSuccess(value: MutableList<ChipStructs.EnergyEvseModeClusterModeOptionStruct>?) {
                                    if (!canProcessChipCallback()) return
                                    Timber.d("Supported Modes: $value")
                                    val byId = linkedMapOf<Int, String>()
                                    value?.forEach { opt ->
                                        val label = opt.label ?: return@forEach
                                        val modeId: Int? =
                                            try {
                                                val direct =
                                                    try {
                                                        val f = opt.javaClass.getDeclaredField("mode")
                                                        f.isAccessible = true
                                                        (f.get(opt) as? Int)
                                                    } catch (_: Exception) {
                                                        null
                                                    }
                                                direct ?: run {
                                                    val m = opt.javaClass.methods.firstOrNull { it.name.startsWith("getMode") }
                                                    (m?.invoke(opt) as? Int)
                                                }
                                            } catch (_: Exception) {
                                                Timber.w("Unable to extract mode id from option struct")
                                                null
                                            }
                                        if (modeId != null) byId[modeId] = label
                                    }
                                    vm.setSupportedModeLabels(byId)
                                    vm.onDeviceConnected()
                                    if (vm.ui.value.currentModeId == null) {
                                        readCurrentMode(c)
                                    }
                                }

                                override fun onError(error: Exception?) {
                                    if (!canProcessChipCallback()) return
                                    Timber.e(error, "Failed to read SupportedModes attribute")
                                    runOnUiThreadIfActive {
                                        handleOfflineFromClusterError(error, "readSupportedModesAttribute")
                                        if (!isDeviceMarkedOffline) readCurrentMode(c)
                                    }
                                }
                            },
                        )
                    } catch (e: Exception) {
                        if (!canProcessChipCallback()) return@let
                        Timber.e(e, "Exception invoking readSupportedModesAttribute")
                        handleOfflineFromClusterError(e, "readSupportedModesAttribute invocation")
                        if (!isDeviceMarkedOffline) readCurrentMode(c)
                    }
                    if (!isDeviceMarkedOffline && canProcessChipCallback()) readCurrentMode(c)
                }
            }

            // Show EV screen whenever mode cluster is available, even if offline dialog is showing.
            if (modeCluster != null) {
                // UI once cluster is ready
                EVScreen(vm, modeCluster, onSelectMode = { modeId ->
                    changeEvseMode(modeId, modeCluster)
                })
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!operationsActive || !isAdded) return
        energyEvseModeClusterState.value?.let { readCurrentMode(it) }
        energyEvseClusterState.value?.let { readVehicleId(it) }
    }

    override fun onDestroyView() {
        matterLogListener()?.onMatterEvseControlClosed()
        vm.activityLogger = null
        stopActiveOperations()
        composeView = null
        super.onDestroyView()
    }

    private fun bindActivityLogging() {
        vm.activityLogger =
            object : EVViewModel.EvseActivityLogger {
                override fun onChargingStateObservationStarted() {
                    matterLogListener()?.onMatterEvseChargingStateObservationStarted()
                }

                override fun onChargingStateReceived(
                    state: String,
                    source: String,
                ) {
                    matterLogListener()?.onMatterEvseChargingStateReceived(state, source)
                }

                override fun onStateOfChargeReceived(
                    stateOfCharge: String?,
                    source: String,
                ) {
                    matterLogListener()?.onMatterEvseStateOfChargeReceived(stateOfCharge, source)
                }
            }
    }

    private fun matterLogListener(): MatterActivityLogListener? = activity as? MatterActivityLogListener

    private fun stopActiveOperations() {
        operationsActive = false
        offlineWatcher?.cancel()
        offlineWatcher = null
        vm.stopObserving()
        energyEvseModeClusterState.value = null
        energyEvseClusterState.value = null
        removeProgress()
    }

    private fun canProcessChipCallback(): Boolean = operationsActive && isAdded

    private fun runOnUiThreadIfActive(block: () -> Unit) {
        if (!canProcessChipCallback()) return
        requireActivity().runOnUiThread {
            if (!canProcessChipCallback()) return@runOnUiThread
            block()
        }
    }

    private fun changeEvseMode(
        modeId: Int,
        cluster: ChipClusters.EnergyEvseModeCluster,
    ) {
        if (!canProcessChipCallback() || isDeviceMarkedOffline) return
        // Log/print the requested new mode id before sending command
        val label = vm.ui.value.modeLabels[modeId] ?: getString(R.string.activity_log_matter_value_not_available)
        matterLogListener()?.onMatterEvseModeChangeCommandSent(modeId, label)
        Timber.i("Invoking changeToMode with newModeId=$modeId label=$label")
        println("EVSE changeToMode request newModeId=$modeId label=$label")
        showMatterProgressDialog(getString(R.string.changing_mode_message).ifEmpty { "Changing mode..." })
        try {
            cluster.changeToMode(
                object : ChipClusters.EnergyEvseModeCluster.ChangeToModeResponseCallback {
                    override fun onSuccess(
                        status: Int,
                        statusText: java.util.Optional<String?>,
                    ) {
                        if (!canProcessChipCallback()) return
                        Timber.d("changeToMode onSuccess status=$status text=${statusText.orElse("")} newModeId=$modeId")
                        println("EVSE changeToMode success newModeId=$modeId status=$status message=${statusText.orElse("")}")
                        runOnUiThreadIfActive {
                            removeProgress()
                            val modeLabel =
                                vm.ui.value.modeLabels[modeId]
                                    ?: getString(R.string.activity_log_matter_value_not_available)
                            if (status == 0) {
                                matterLogListener()?.onMatterEvseModeChangeCommandResponse(
                                    modeId = modeId,
                                    result = getString(R.string.activity_log_matter_result_success),
                                    modeLabel = modeLabel,
                                )
                                vm.selectModeId(modeId)
                            } else {
                                matterLogListener()?.onMatterEvseModeChangeCommandResponse(
                                    modeId = modeId,
                                    result = getString(R.string.activity_log_matter_result_failed),
                                    modeLabel = modeLabel,
                                )
                                Timber.w("Mode change reported non-zero status=$status for newModeId=$modeId")
                                handleOfflineFromClusterError(null, "changeToMode non-zero status=$status")
                            }
                        }
                    }

                    override fun onError(error: Exception?) {
                        if (!canProcessChipCallback()) return
                        val modeLabel =
                            vm.ui.value.modeLabels[modeId]
                                ?: getString(R.string.activity_log_matter_value_not_available)
                        matterLogListener()?.onMatterEvseModeChangeCommandResponse(
                            modeId = modeId,
                            result = getString(R.string.activity_log_matter_result_failed),
                            modeLabel = modeLabel,
                        )
                        Timber.e(error, "changeToMode failed for newModeId=$modeId")
                        println("EVSE changeToMode error newModeId=$modeId error=${error?.message}")
                        runOnUiThreadIfActive {
                            removeProgress()
                            handleOfflineFromClusterError(error, "changeToMode")
                        }
                    }
                },
                modeId,
            )
        } catch (e: Exception) {
            Timber.e(e, "Exception invoking changeToMode newModeId=$modeId")
            println("EVSE changeToMode exception newModeId=$modeId ex=${e.message}")
            removeProgress()
            handleOfflineFromClusterError(e, "changeToMode invocation")
        }
    }

    private suspend fun checkForDeviceStatus(): Boolean {
        return try {
            val context = context ?: return false
            if (!MatterDeviceReachability.isReachable(context, deviceId)) {
                throw IllegalStateException("EVSE device unreachable for nodeId $deviceId")
            }
            val devicePointer =
                withContext(Dispatchers.IO) {
                    ChipClient.getConnectedDevicePointer(requireContext(), deviceId)
                }
            if (!canProcessChipCallback()) {
                return false
            }
            startOfflineWatcher()
            model.isDeviceOnline = true
            SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, true)
            energyEvseModeClusterState.value =
                ChipClusters.EnergyEvseModeCluster(
                    devicePointer,
                    endpointId,
                )
            energyEvseClusterState.value =
                ChipClusters.EnergyEvseCluster(
                    devicePointer,
                    endpointId,
                )
            vm.onDeviceConnected()
            matterLogListener()?.onMatterDeviceConnected()
            true
        } catch (error: Exception) {
            Timber.tag(TAG).w(error, "EVSE device connection failed for nodeId $deviceId")
            if (!canProcessChipCallback()) {
                return false
            }
            model.isDeviceOnline = false
            SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, false)
            handleOfflineFromClusterError(error, "connectionFailure")
            false
        }
    }

    private fun startOfflineWatcher() {
        offlineWatcher?.cancel()
        offlineWatcher =
            MatterOfflineWatcher(
                scope = viewLifecycleOwner.lifecycleScope,
                context = requireContext(),
                nodeId = deviceId,
                isActive = { canProcessChipCallback() && !isDeviceMarkedOffline },
                onOffline = { handleOfflineFromClusterError(null, "reachability probe") },
            ).also { it.start() }
    }

    private val onBackPressedCallback =
        object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (this@EVFragment.consumeMatterActivityLogBack()) return
                if (requireActivity().supportFragmentManager.backStackEntryCount > 0) {
                    requireActivity().supportFragmentManager.popBackStack()
                } else {
                    FragmentUtils
                        .getHost(
                            this@EVFragment,
                            CallBackHandler::class.java,
                        ).onBackHandler()
                }
            }
        }

    private fun showMessageDialog() {
        try {
            if (!canProcessChipCallback() || requireActivity().isFinishing) {
                Timber.e("device offline")
                return
            }
            requireActivity().runOnUiThread {
                if (!canProcessChipCallback()) return@runOnUiThread
                if (!MessageDialogFragment.isDialogShowing()) {
                    dialog = MessageDialogFragment()
                    dialog.setMessage(getString(R.string.matter_device_offline_text))
                    dialog.setOnDismissListener {
                        // Previous behavior: ensure progress is already gone; just navigate back
                        removeProgress()
                        if (requireActivity().supportFragmentManager.backStackEntryCount > 0) {
                            requireActivity().supportFragmentManager.popBackStack()
                        } else {
                            FragmentUtils
                                .getHost(
                                    this@EVFragment,
                                    CallBackHandler::class.java,
                                ).onBackHandler()
                        }
                    }
                    dialog.show(
                        requireActivity().supportFragmentManager.beginTransaction(),
                        dialogTag,
                    )
                }
            }
        } catch (e: Exception) {
            Timber.e("device offline $e")
        }
    }

    private fun handleOfflineFromViewModel() {
        if (!canProcessChipCallback() || isDeviceMarkedOffline) return
        Timber.w("Device marked offline from ViewModel flow state")
        isDeviceMarkedOffline = true
        model.isDeviceOnline = false
        try {
            SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, false)
        } catch (_: Exception) {
        }
        // Keep existing EV UI visible; remove any progress overlay
        removeProgress()
        showMessageDialog()
    }

    private fun handleOfflineFromClusterError(
        error: Exception?,
        action: String,
    ) {
        if (!canProcessChipCallback() || isDeviceMarkedOffline) return
        Timber.w(error, "Marking device offline due to cluster error during $action")
        isDeviceMarkedOffline = true
        model.isDeviceOnline = false
        try {
            SharedPrefsUtils.updateDeviceByDeviceId(mPrefs, deviceId, false)
        } catch (e: Exception) {
            Timber.e(e, "Failed to persist offline state for deviceId=$deviceId")
        }
        // Keep existing EV UI visible; remove any progress overlay
        removeProgress()
        showMessageDialog()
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

    private fun readCurrentMode(cluster: ChipClusters.EnergyEvseModeCluster) {
        if (!canProcessChipCallback() || isDeviceMarkedOffline) return
        try {
            cluster.readCurrentModeAttribute(
                object : ChipClusters.IntegerAttributeCallback {
                    override fun onSuccess(value: Int) {
                        if (!canProcessChipCallback()) return
                        val modeLabel = vm.ui.value.modeLabels[value]
                        Timber.i("CurrentMode read from device: $value label=$modeLabel")
                        println("EVSE CurrentMode attribute value=$value label=$modeLabel")
                        vm.updateCurrentModeFromDevice(value)
                        vm.onDeviceConnected()
                        if (value != lastLoggedCurrentModeId) {
                            matterLogListener()?.onMatterEvseCurrentModeReceived(
                                modeId = value,
                                modeLabel = modeLabel,
                                source = if (lastLoggedCurrentModeId == null) "Read" else "Poll",
                            )
                            lastLoggedCurrentModeId = value
                        }
                    }

                    override fun onError(error: Exception?) {
                        if (!canProcessChipCallback()) return
                        Timber.w(error, "Failed to read CurrentMode attribute")
                    }
                },
            )
        } catch (e: Exception) {
            Timber.w(e, "Exception calling readCurrentModeAttribute")
        }
    }

    private fun readVehicleId(cluster: ChipClusters.EnergyEvseCluster) {
        if (!canProcessChipCallback() || isDeviceMarkedOffline) return
        try {
            cluster.readVehicleIDAttribute(
                object : ChipClusters.EnergyEvseCluster.VehicleIDAttributeCallback {
                    override fun onSuccess(value: String?) {
                        if (!canProcessChipCallback()) return
                        Timber.i("VehicleID attribute read: $value")
                        println("EVSE VehicleID attribute value=$value")
                        vm.setVehicleId(value)
                        vm.onDeviceConnected()
                        if (value != lastLoggedVehicleId) {
                            matterLogListener()?.onMatterEvseVehicleIdReceived(
                                vehicleId = value,
                                source = if (lastLoggedVehicleId == null) "Read" else "Poll",
                            )
                            lastLoggedVehicleId = value
                        }
                    }

                    override fun onError(error: Exception?) {
                        if (!canProcessChipCallback()) return
                        Timber.w(error, "Failed to read VehicleID attribute")
                    }
                },
            )
        } catch (e: Exception) {
            Timber.w(e, "Exception calling readVehicleIDAttribute")
        }
    }

    interface CallBackHandler {
        fun onBackHandler()
    }

    companion object {
        private val TAG = EVFragment::class.java.simpleName

        fun newInstance(): EVFragment = EVFragment()
    }
}
