package com.siliconlabs.bledemo.features.demo.matter_demo.fragments

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.material.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.view.MenuProvider
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import chip.devicecontroller.ChipClusters
import chip.devicecontroller.ChipDeviceController
import chip.devicecontroller.ChipStructs
import chip.devicecontroller.ChipStructs.AccessControlClusterAccessControlEntryStruct
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.databinding.FragmentMatterSmartSwitchLightControllerBinding
import com.siliconlabs.bledemo.features.demo.matter_demo.activities.MatterDemoActivity
import com.siliconlabs.bledemo.features.demo.matter_demo.adapters.MatterLightSwitchRVAdapter
import com.siliconlabs.bledemo.features.demo.matter_demo.controller.GenericChipDeviceListener
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterLightFragment.CallBackHandler
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterLightFragment.Companion.ARG_DEVICE_MODEL
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.COLOR_DIMMER_SWITCH
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.COLOR_TEMPERATURE_LIGHT_TYPE
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.DIMMABLE_Light_TYPE
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.DIMMER_SWITCH
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.ENHANCED_COLOR_LIGHT_TYPE
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.GENERIC_SWITCH
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.ON_OFF_LIGHT_SWITCH
import com.siliconlabs.bledemo.features.demo.matter_demo.fragments.MatterScannedResultFragment.Companion.ON_OFF_LIGHT_TYPE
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
import com.siliconlabs.bledemo.utils.BLEUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.Optional

class MatterLightControlSwitchFragment :
    Fragment(),
    (MatterScannedResultModel) -> Unit {
    private lateinit var binding: FragmentMatterSmartSwitchLightControllerBinding
    private var customProgressDialog: CustomProgressDialog? = null

    private lateinit var bindSwitchViewModel: MatterLightSwitchViewModel

    private lateinit var scope: CoroutineScope
    private val deviceController: ChipDeviceController
        get() = ChipClient.getDeviceController(requireContext())

    private lateinit var model: MatterScannedResultModel
    private lateinit var deviceList: ArrayList<MatterScannedResultModel>
    private lateinit var prefs: SharedPreferences
    private var matterLightSwitchAdapter: MatterLightSwitchRVAdapter? = null
    private var nodeIDSwitch: Long = 0
    private var nodeIDLight: Long = 0
    private var matterBindedItemName: String = ""
    private var operationsActive = false
    private var lastOnOffState: Boolean? = null
    private var onOffObservationJob: Job? = null
    private var offlineWatcher: MatterOfflineWatcher? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs =
            requireContext().getSharedPreferences(
                MatterDemoActivity.MATTER_PREF,
                Context.MODE_PRIVATE,
            )
        model = requireArguments().getParcelable(ARG_DEVICE_MODEL)!!
        deviceList = SharedPrefsUtils.retrieveSavedDevices(prefs)
        Log.e("MATTER_LIGHT_BINDING_CONTROL", "" + deviceList.toString())
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        super.onCreateView(inflater, container, savedInstanceState)
        binding =
            FragmentMatterSmartSwitchLightControllerBinding.inflate(
                inflater,
                container,
                false,
            )
        bindSwitchViewModel = ViewModelProvider(this)[MatterLightSwitchViewModel::class.java]
        binding.tvShowBindInfo.text = getString(R.string.binded_to_nothing)
        val wasBindSuccessful = prefs.getBoolean("is_bind_successful", false)
        val bindedDeviceName = prefs.getString("binded_device_name", null)
        val name = prefs.getString("unbind_enabled_for", null)
        if (name != null) {
            bindSwitchViewModel.enableUnbindForDevice(name)
        }
        val restoredList =
            SharedPrefsUtils.retrieveSavedDevices(prefs).map { device ->
                device.copy(
                    isAclWriteInProgress = false, // Always reset
                    isBindingInProgress = false, // Always reset
                    isBindingSuccessful = (wasBindSuccessful && device.matterName == bindedDeviceName),
                )
            }
        bindSwitchViewModel.updateDeviceStates(restoredList)

        bindSwitchViewModel.setBindingStatus(
            if (wasBindSuccessful && bindedDeviceName != null) {
                "Binded to: $bindedDeviceName"
            } else {
                getString(R.string.binded_to_nothing)
            },
        )
        return binding.root
    }

    @SuppressLint("SetTextI18n")
    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        operationsActive = true
        scope = viewLifecycleOwner.lifecycleScope
        deviceController.setCompletionListener(SwitchLightControlChipControllerCallback())
        println("MATTER FabricIndex: ${deviceController.fabricIndex}")
        println("MATTER NodeID: ${deviceController.controllerNodeId}")

        val deviceList = SharedPrefsUtils.retrieveSavedDevices(prefs)
        println("MATTER DeviceList: ${deviceList.size}")
        for (device in deviceList) {
            when (device.deviceType) {
                ON_OFF_LIGHT_TYPE, DIMMABLE_Light_TYPE,
                COLOR_TEMPERATURE_LIGHT_TYPE, ENHANCED_COLOR_LIGHT_TYPE,
                -> nodeIDLight = device.deviceId

                ON_OFF_LIGHT_SWITCH, DIMMER_SWITCH, COLOR_DIMMER_SWITCH,
                -> nodeIDSwitch = device.deviceId
            }
        }

        // Load the UI Related to Select Device to Bind
        if (deviceList.isNotEmpty()) {
            if (deviceList.any { it.deviceType != 260 }) {
                binding.layoutNoDevice.visibility = View.GONE
                binding.layoutViewLightBind.container.visibility = View.VISIBLE
                matterLightSwitchAdapter =
                    MatterLightSwitchRVAdapter(
                        deviceList,
                        selectedMatterName = null,
                        onLightSelected = { device ->
                            if (device.isBindingInProgress || device.isAclWriteInProgress) return@MatterLightSwitchRVAdapter
                            bindSwitchViewModel.selectLightForBinding(device.matterName)
                        },
                    )
                binding.layoutViewLightBind.rvMatterList.apply {
                    layoutManager = LinearLayoutManager(requireContext())
                    adapter = matterLightSwitchAdapter
                }
                bindSwitchViewModel.selectedLightNameForBinding.observe(viewLifecycleOwner) { name ->
                    matterLightSwitchAdapter?.setSelectedMatterName(name)
                    refreshBindStripUi()
                }
                bindSwitchViewModel.deviceStates.observe(viewLifecycleOwner) { updatedDevices ->
                    matterLightSwitchAdapter?.updateList(updatedDevices)
                    refreshBindStripUi()
                    maybeAutoSelectSingleBindableLight(updatedDevices)
                }
            } else {
                binding.layoutNoDevice.visibility = View.VISIBLE
            }
        }
        (activity as MatterDemoActivity).hideQRScanner()

        bindSwitchViewModel.bindingStatusText.observe(viewLifecycleOwner) { status ->
            binding.tvShowBindInfo.gravity = Gravity.CENTER
            binding.tvShowBindInfo.background =
                ContextCompat.getDrawable(
                    requireContext(),
                    R.drawable.channel_sounding_distance_value_box_bg,
                )
            binding.tvShowBindInfo.setTextColor(resources.getColor(R.color.silabs_inactive_light))
            binding.tvShowBindInfo.text = status
            refreshBindStripUi()
        }

        binding.unBindLightBtn.setOnClickListener {
            startUnbindForBoundDevice()
        }

        binding.tvShowBindInfo.setOnClickListener {
            if (binding.tvShowBindInfo.visibility != View.VISIBLE) return@setOnClickListener
            val idleText = getString(R.string.binded_to_nothing)
            if (binding.tvShowBindInfo.text?.toString() != idleText) return@setOnClickListener

            val devices = bindSwitchViewModel.deviceStates.value.orEmpty()
            val selectedName = bindSwitchViewModel.selectedLightNameForBinding.value
            val selected =
                selectedName
                    ?.let { name ->
                        devices.firstOrNull { it.matterName == name }
                    }?.takeIf { isBindableLightForSwitchUi(it) }

            if (selected == null) {
                Toast
                    .makeText(
                        requireContext(),
                        getString(R.string.matter_select_light_to_bind),
                        Toast.LENGTH_SHORT,
                    ).show()
                return@setOnClickListener
            }
            if (selected.isBindingInProgress || selected.isAclWriteInProgress) return@setOnClickListener
            startBindingFlow(selected)
        }

        bindSwitchViewModel.aclWriteError.observe(viewLifecycleOwner) {
            showErrorAndExit(
                "Binding failed due to resource exhaustion.Communication may still work temporarily,but binding is not secure.Hence please reset the " +
                    "boards(Light & Light Switch (Both)) as well as delete the matter commissioned devices(Light & Light Switch(Both) from the MatterList Screen)and " +
                    "then start binding again.",
            )
        }

        refreshBindStripUi()

        viewLifecycleOwner.lifecycleScope.launch {
            val switchNodeId = switchNodeId()
            if (switchNodeId != 0L) {
                connectSwitchDevice()
                startOfflineWatcher(switchNodeId)
            }
            val lightNodeId = lightNodeId()
            if (lightNodeId != 0L) {
                startOnOffObservation(lightNodeId)
            }
        }
    }

    override fun onDestroyView() {
        matterLogListener()?.onMatterSwitchControlClosed()
        stopActiveOperations()
        matterLightSwitchAdapter = null
        super.onDestroyView()
    }

    private fun stopActiveOperations() {
        operationsActive = false
        onOffObservationJob?.cancel()
        onOffObservationJob = null
        offlineWatcher?.cancel()
        offlineWatcher = null
        removeProgress()
    }

    private fun matterLogListener(): MatterActivityLogListener? = activity as? MatterActivityLogListener

    private fun switchNodeId(): Long {
        if (model.deviceId != 0L && isSwitchDeviceType(model.deviceType)) {
            return model.deviceId
        }
        return nodeIDSwitch
    }

    private fun lightNodeId(): Long = nodeIDLight

    private fun isSwitchDeviceType(deviceType: Int): Boolean =
        deviceType == ON_OFF_LIGHT_SWITCH ||
            deviceType == DIMMER_SWITCH ||
            deviceType == COLOR_DIMMER_SWITCH ||
            deviceType == GENERIC_SWITCH

    private suspend fun connectSwitchDevice(): Boolean {
        val switchNodeId = switchNodeId()
        if (switchNodeId == 0L) {
            return false
        }
        val context = context ?: return false
        val connected = MatterDeviceReachability.isReachable(context, switchNodeId)
        if (!canProcessChipCallback()) {
            return false
        }
        if (connected) {
            matterLogListener()?.onMatterDeviceConnected()
        } else {
            Timber.tag(TAG).w("Switch device unreachable for nodeId $switchNodeId")
        }
        return connected
    }

    private fun startOfflineWatcher(switchNodeId: Long) {
        offlineWatcher?.cancel()
        offlineWatcher =
            MatterOfflineWatcher(
                scope = viewLifecycleOwner.lifecycleScope,
                context = requireContext(),
                nodeId = switchNodeId,
                isActive = { canProcessChipCallback() },
                onOffline = {
                    SharedPrefsUtils.updateDeviceByDeviceId(prefs, switchNodeId, false)
                    removeProgress()
                    showOfflineDialog()
                },
            ).also { it.start() }
    }

    private fun showOfflineDialog() {
        if (!isAdded || requireActivity().isFinishing) return
        if (MessageDialogFragment.isDialogShowing()) return
        val dialog = MessageDialogFragment()
        dialog.setMessage(getString(R.string.matter_device_offline_text))
        dialog.setOnDismissListener {
            if (requireActivity().supportFragmentManager.backStackEntryCount > 0) {
                requireActivity().supportFragmentManager.popBackStack()
            } else {
                FragmentUtils
                    .getHost(
                        this@MatterLightControlSwitchFragment,
                        CallBackHandler::class.java,
                    ).onBackHandler()
            }
        }
        dialog.show(
            requireActivity().supportFragmentManager.beginTransaction(),
            OFFLINE_DIALOG_TAG,
        )
    }

    private fun startOnOffObservation(lightNodeId: Long) {
        onOffObservationJob?.cancel()
        lastOnOffState = null
        onOffObservationJob =
            viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                var onOffReadLogged = false
                var onOffSubscriptionStartedLogged = false
                while (coroutineContext.isActive && operationsActive) {
                    delay(1000)
                    if (!operationsActive) {
                        break
                    }
                    try {
                        val cluster =
                            ChipClusters.OnOffCluster(
                                ChipClient.getConnectedDevicePointer(requireContext(), lightNodeId),
                                LIGHT_END_POINT,
                            )
                        cluster.readOnOffAttribute(
                            object : ChipClusters.BooleanAttributeCallback {
                                override fun onSuccess(value: Boolean) {
                                    if (!canProcessChipCallback()) return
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
                                }

                                override fun onError(error: Exception?) {
                                    if (operationsActive) {
                                        Timber.tag(TAG).w("Bound light OnOff read failed: $error")
                                    }
                                }
                            },
                        )
                    } catch (error: Exception) {
                        if (operationsActive) {
                            Timber.tag(TAG).w(error, "Bound light OnOff observation failed")
                        }
                    }
                }
            }
    }

    private fun canProcessChipCallback(): Boolean = operationsActive && isAdded

    private fun runOnUiThreadIfActive(block: () -> Unit) {
        if (!canProcessChipCallback()) return
        requireActivity().runOnUiThread {
            if (!canProcessChipCallback()) return@runOnUiThread
            block()
        }
    }

    private fun isBindableLightForSwitchUi(device: MatterScannedResultModel): Boolean {
        if (device.deviceType == DIMMER_SWITCH) return false
        return when (device.deviceType) {
            DIMMABLE_Light_TYPE,
            ENHANCED_COLOR_LIGHT_TYPE,
            ON_OFF_LIGHT_TYPE,
            COLOR_TEMPERATURE_LIGHT_TYPE,
            -> true

            else -> false
        }
    }

    private fun maybeAutoSelectSingleBindableLight(devices: List<MatterScannedResultModel>) {
        val lights = devices.filter { isBindableLightForSwitchUi(it) }
        if (lights.size == 1) {
            bindSwitchViewModel.selectLightForBinding(lights.first().matterName)
        }
    }

    private fun startBindingFlow(selectedDevice: MatterScannedResultModel) {
        nodeIDLight = selectedDevice.deviceId
        nodeIDSwitch = switchNodeId()
        if (nodeIDLight == 0L || nodeIDSwitch == 0L) {
            Toast
                .makeText(
                    requireContext(),
                    "Missing switch or light node ID. Please re-open the demo.",
                    Toast.LENGTH_LONG,
                ).show()
            return
        }

        bindSwitchViewModel.updateDeviceBindingState(
            selectedDevice.matterName,
            inProgress = true,
        )
        bindSwitchViewModel.setBindingStatus("Binding in progress...")

        matterBindedItemName = selectedDevice.matterName
        prefs.edit().apply {
            putString(MATTER_BIND_ITEM_NAME, matterBindedItemName)
            apply()
        }
        matterLogListener()?.onMatterSwitchLightBindingStarted(nodeIDSwitch, nodeIDLight)
        scope.launch {
            showMatterProgressDialog("Binding...")
            bindSwitchToLight()
        }
    }

    /**
     * Header row: show Unbind only when a light row is successfully bound and not mid-unbind.
     * When Bind is shown and a light is selected (green tick), use a red Bind chip; otherwise
     * keep the inactive look. Selection styling only — binding click behavior is unchanged.
     */
    private fun refreshBindStripUi() {
        if (!this::binding.isInitialized) return
        val devices = bindSwitchViewModel.deviceStates.value.orEmpty()
        val showUnbind =
            devices.any { it.isBindingSuccessful && !it.isUnbindingInProgress }
        binding.tvShowBindInfo.visibility = if (showUnbind) View.GONE else View.VISIBLE
        binding.unBindLightBtn.visibility = if (showUnbind) View.VISIBLE else View.GONE
        binding.unBindLightBtn.isEnabled = showUnbind

        if (showUnbind) return

        val idleBindLabel = getString(R.string.binded_to_nothing)
        val showingIdleBind = binding.tvShowBindInfo.text?.toString() == idleBindLabel
        if (!showingIdleBind) return

        val hasSelection = !bindSwitchViewModel.selectedLightNameForBinding.value.isNullOrBlank()
        if (hasSelection) {
            binding.tvShowBindInfo.setBackgroundResource(R.drawable.cbap_btn_red_outline_pill)
            binding.tvShowBindInfo.setTextColor(
                ContextCompat.getColor(requireContext(), R.color.silabs_red),
            )
        } else {
            binding.tvShowBindInfo.background =
                ContextCompat.getDrawable(
                    requireContext(),
                    R.drawable.channel_sounding_distance_value_box_bg,
                )
            binding.tvShowBindInfo.setTextColor(
                ContextCompat.getColor(requireContext(), R.color.silabs_inactive_light),
            )
        }
    }

    private fun startUnbindForBoundDevice() {
        val deviceName =
            prefs.getString("binded_device_name", null)
                ?: bindSwitchViewModel.unbindEnableDeviceName.value
                ?: bindSwitchViewModel.deviceStates.value
                    ?.firstOrNull { it.isBindingSuccessful }
                    ?.matterName
        if (deviceName.isNullOrBlank()) {
            Toast
                .makeText(
                    requireContext(),
                    "No bound light to unbind.",
                    Toast.LENGTH_SHORT,
                ).show()
            return
        }
        showMatterProgressDialog("Unbinding...")
        bindSwitchViewModel.setUnbindingState(deviceName, inProgress = true)
        matterLogListener()?.onMatterSwitchLightUnbindStarted(nodeIDSwitch, nodeIDLight)
        scope.launch {
            unbindDeviceBinding(
                requireContext(),
                nodeIDSwitch,
                nodeIDLight,
                deviceName = deviceName,
            )
        }
    }

    /**
     * Bind Switch to Light following the same order as MatterOvenFragment:
     * Step 1: Write ACL on Light (target) to grant Switch permission
     * Step 2: Write Binding on Switch (source) in the ACL success callback
     */
    private suspend fun bindSwitchToLight() {
        val switchId = switchNodeId()
        val lightId = nodeIDLight
        Timber.tag(TAG).d(
            "bindSwitchToLight - Switch nodeId=$switchId, Light nodeId=$lightId, " +
                "controller fabricIndex=${deviceController.fabricIndex}",
        )
        try {
            val lightPtr = ChipClient.getConnectedDevicePointer(requireContext(), lightId)
            val aclCluster = ChipClusters.AccessControlCluster(lightPtr, ACL_CLUSTER_ENDPOINT)

            aclCluster.readAclAttribute(
                object :
                    ChipClusters.AccessControlCluster.AclAttributeCallback {
                    override fun onSuccess(value: MutableList<AccessControlClusterAccessControlEntryStruct>?) {
                        if (!canProcessChipCallback()) return

                        if (value.isNullOrEmpty()) {
                            Timber.tag(TAG).e("Light ACL is empty or invalid")
                            matterLogListener()?.onMatterSwitchLightBindingFailed(
                                "ACL Read",
                                "Light ACL is empty or invalid",
                            )
                            runOnUiThreadIfActive {
                                removeProgress()
                                showMessage("Failed to read Light ACL")
                            }
                            return
                        }

                        logAclEntries("Light ACL read", value)
                        matterLogListener()?.onMatterAclRead(lightId, value.size)

                        val switchAlreadyAuthorized =
                            value.any { entry ->
                                entry.subjects?.any { it.toLong() == switchId } == true
                            }

                        if (switchAlreadyAuthorized) {
                            Timber
                                .tag(TAG)
                                .d("Switch already authorized on Light. Writing binding directly.")
                            matterLogListener()?.onMatterAclVerify(true, switchId, lightId)
                            scope.launch { writeBindingOnSwitch() }
                            return
                        }

                        val lightFabricIndex =
                            value.firstOrNull()?.fabricIndex
                                ?: deviceController.fabricIndex

                        val aclWriteList = ArrayList<AccessControlClusterAccessControlEntryStruct>()
                        for (entry in value) {
                            aclWriteList.add(entry)
                        }

                        // auxiliaryType must be empty for CASE auth mode entries.
                        val switchEntry =
                            AccessControlClusterAccessControlEntryStruct(
                                ACL_OPERATE_PRIVILEGE,
                                ACL_CASE_AUTH_MODE,
                                arrayListOf(switchId),
                                null,
                                Optional.empty(),
                                lightFabricIndex,
                            )
                        aclWriteList.add(switchEntry)

                        logAclEntries("Light ACL write", aclWriteList)
                        matterLogListener()?.onMatterAclWriteSent(lightId, switchId, aclWriteList.size)
                        bindSwitchViewModel.updateAclWriteProgress(matterBindedItemName, true)
                        aclCluster.writeAclAttribute(
                            object : ChipClusters.DefaultClusterCallback {
                                override fun onSuccess() {
                                    if (!canProcessChipCallback()) return
                                    Timber.tag(TAG).d("ACL write success on Light")
                                    matterLogListener()?.onMatterAclWriteResponse(true, null)
                                    verifyAclAndWriteBinding(aclCluster, switchId)
                                }

                                override fun onError(e: Exception?) {
                                    if (!canProcessChipCallback()) return
                                    Timber.tag(TAG).e("ACL write failed on Light: ${e?.message}")
                                    matterLogListener()?.onMatterAclWriteResponse(false, e?.message)
                                    matterLogListener()?.onMatterSwitchLightBindingFailed(
                                        "ACL Write",
                                        e?.message ?: "ACL Write Error",
                                    )
                                    runOnUiThreadIfActive {
                                        removeProgress()
                                        showMessage("ACL Write Error")
                                        bindSwitchViewModel.setACLWriteError("ACL Write Error")
                                    }
                                }
                            },
                            aclWriteList,
                        )
                    }

                    override fun onError(error: Exception?) {
                        if (!canProcessChipCallback()) return
                        Timber.tag(TAG).e("Failed to read ACL from Light: ${error?.message}")
                        matterLogListener()?.onMatterSwitchLightBindingFailed(
                            "ACL Read",
                            error?.message ?: "Failed to read ACL",
                        )
                        runOnUiThreadIfActive {
                            removeProgress()
                            showMessage("Failed to read ACL: ${error?.message}")
                        }
                    }
                },
            )
        } catch (e: Exception) {
            if (!canProcessChipCallback()) return
            Timber.tag(TAG).e(e, "bindSwitchToLight failed")
            matterLogListener()?.onMatterSwitchLightBindingFailed(
                "ACL Operation",
                e.message ?: "Error during ACL operation",
            )
            runOnUiThreadIfActive {
                removeProgress()
                showMessage("Error during ACL operation: ${e.message}")
            }
        }
    }

    private fun logAclEntries(
        label: String,
        entries: List<AccessControlClusterAccessControlEntryStruct>,
    ) {
        Timber.tag(TAG).d("====== $label (${entries.size} entries) ======")
        entries.forEachIndexed { index, entry ->
            Timber.tag(TAG).d(
                "  ACL[$index] privilege=${entry.privilege}, authMode=${entry.authMode}, " +
                    "subjects=${entry.subjects}, targets=${entry.targets}, " +
                    "auxiliaryType=${entry.auxiliaryType}, fabricIndex=${entry.fabricIndex}",
            )
        }
        Timber.tag(TAG).d("============================================")
    }

    private fun verifyAclAndWriteBinding(
        aclCluster: ChipClusters.AccessControlCluster,
        switchId: Long,
    ) {
        aclCluster.readAclAttribute(
            object :
                ChipClusters.AccessControlCluster.AclAttributeCallback {
                override fun onSuccess(value: MutableList<AccessControlClusterAccessControlEntryStruct>?) {
                    if (!canProcessChipCallback()) return
                    val switchHasAccess =
                        value?.any { entry ->
                            entry.subjects?.any { it.toLong() == switchId } == true
                        } ?: false
                    Timber.tag(TAG).d("ACL verify: switch authorized on Light = $switchHasAccess")
                    matterLogListener()?.onMatterAclVerify(switchHasAccess, switchId, nodeIDLight)
                    if (switchHasAccess) {
                        scope.launch { writeBindingOnSwitch() }
                    } else {
                        Timber.tag(TAG).e("ACL verify failed: switch not present on Light after write")
                        matterLogListener()?.onMatterSwitchLightBindingFailed(
                            "ACL Verify",
                            "Switch not present on Light after ACL write",
                        )
                        runOnUiThreadIfActive {
                            removeProgress()
                            showMessage("ACL verification failed")
                        }
                    }
                }

                override fun onError(error: Exception?) {
                    if (!canProcessChipCallback()) return
                    Timber.tag(TAG).w(
                        "ACL verify read failed: ${error?.message}. Proceeding with binding anyway.",
                    )
                    matterLogListener()?.onMatterAclVerify(false, switchId, nodeIDLight)
                    scope.launch { writeBindingOnSwitch() }
                }
            },
        )
    }

    private suspend fun writeBindingOnSwitch() {
        val switchId = switchNodeId()
        val lightId = nodeIDLight
        Timber.tag(TAG).d("Writing Binding on Switch (nodeId=$switchId) -> Light (nodeId=$lightId)")
        try {
            val switchPtr = ChipClient.getConnectedDevicePointer(requireContext(), switchId)
            val aclCluster = ChipClusters.AccessControlCluster(switchPtr, ACL_CLUSTER_ENDPOINT)
            aclCluster.readAclAttribute(
                object :
                    ChipClusters.AccessControlCluster.AclAttributeCallback {
                    override fun onSuccess(value: MutableList<AccessControlClusterAccessControlEntryStruct>?) {
                        val switchFabricIndex =
                            value?.firstOrNull()?.fabricIndex
                                ?: deviceController.fabricIndex
                        Timber.tag(TAG).d(
                            "Switch device-side fabricIndex=$switchFabricIndex " +
                                "(controller fabricIndex=${deviceController.fabricIndex})",
                        )
                        writeBindingOnSwitch(switchPtr, switchFabricIndex)
                    }

                    override fun onError(error: Exception?) {
                        Timber.tag(TAG).w(
                            "Failed to read Switch ACL for fabric index: ${error?.message}. " +
                                "Falling back to controller fabricIndex ${deviceController.fabricIndex}",
                        )
                        writeBindingOnSwitch(switchPtr, deviceController.fabricIndex)
                    }
                },
            )
        } catch (e: Exception) {
            if (!canProcessChipCallback()) return
            Timber.tag(TAG).e(e, "writeBindingOnSwitch failed")
            matterLogListener()?.onMatterSwitchLightBindingFailed(
                "Binding Write",
                e.message ?: "Binding failed",
            )
            runOnUiThreadIfActive {
                removeProgress()
                showBindingMessage("Binding failed: ${e.message}")
            }
        }
    }

    private fun writeBindingOnSwitch(
        switchPtr: Long,
        fabricIndex: Int,
    ) {
        val switchId = switchNodeId()
        val lightId = nodeIDLight
        val bindStruct =
            ChipStructs
                .BindingClusterTargetStruct(
                    Optional.of(lightId),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    null,
                ).apply {
                    endpoint = Optional.of(LIGHT_END_POINT)
                    cluster = Optional.of(ON_OFF_CLUSTER_ID)
                    this.fabricIndex = fabricIndex
                }

        val bindingList = arrayListOf(bindStruct)
        Timber.tag(TAG).d(
            "Binding target: node=$lightId, endpoint=$LIGHT_END_POINT, " +
                "cluster=$ON_OFF_CLUSTER_ID, fabricIndex=$fabricIndex",
        )

        matterLogListener()?.onMatterBindingWriteSent(switchId, lightId, SWITCH_END_POINT)
        val bindingCluster = ChipClusters.BindingCluster(switchPtr, SWITCH_END_POINT)
        bindingCluster.writeBindingAttribute(
            object : ChipClusters.DefaultClusterCallback {
                override fun onError(error: Exception?) {
                    if (!canProcessChipCallback()) return
                    Timber.tag(TAG).e("Binding write failed: $error")
                    matterLogListener()?.onMatterBindingWriteResponse(
                        false,
                        SWITCH_END_POINT,
                        error?.message,
                    )
                    matterLogListener()?.onMatterSwitchLightBindingFailed(
                        "Binding Write",
                        error?.message ?: "Binding write failed",
                    )
                    runOnUiThreadIfActive {
                        removeProgress()
                        showBindingMessage("Error : $error")
                    }
                }

                override fun onSuccess() {
                    if (!canProcessChipCallback()) return
                    Timber.tag(TAG).d("Binding write success on Switch")
                    matterLogListener()?.onMatterBindingWriteResponse(true, SWITCH_END_POINT, null)
                    matterLogListener()?.onMatterSwitchLightBindingComplete(
                        switchId,
                        lightId,
                        SWITCH_END_POINT,
                    )
                    runOnUiThreadIfActive {
                        BLEUtils.MATTER_IS_LIGHT_SWITCH_BIND_SUCCESSFUL = true
                        handleBindingSuccess()
                    }
                }
            },
            bindingList,
        )
    }

    private fun handleBindingSuccess() {
        showMessage("Binding Success")
        removeProgress()
        bindSwitchViewModel.enableUnbindForDevice(matterBindedItemName)
        bindSwitchViewModel.updateAclWriteProgress(matterBindedItemName, false)
        bindSwitchViewModel.updateDeviceBindingState(
            matterBindedItemName,
            inProgress = false,
            success = true,
        )

        val cleanList =
            bindSwitchViewModel.deviceStates.value?.map {
                it.copy(isBindingInProgress = false, isAclWriteInProgress = false)
            } ?: emptyList()

        SharedPrefsUtils.saveDevicesToPref(
            prefs,
            cleanList as ArrayList<MatterScannedResultModel>,
        )
        bindSwitchViewModel.setBindingStatus("Binded to $matterBindedItemName")
    }

    private fun showMessage(message: String) {
        println("MATTER $message")
        runOnUiThreadIfActive {
            Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
            if (message.equals("Binding Success", true)) {
                prefs.edit().apply {
                    putBoolean("is_bind_successful", true)
                    putString("binded_device_name", matterBindedItemName)
                    putString("unbind_enabled_for", matterBindedItemName)
                    apply()
                }
            }
        }
    }

    private fun showErrorAndExit(message: String) {
        if (!canProcessChipCallback()) return
        scope.launch(Dispatchers.Main) {
            if (!canProcessChipCallback()) return@launch
            AlertDialog
                .Builder(requireContext())
                .setTitle("Alert")
                .setMessage(message)
                .setCancelable(false)
                .setPositiveButton("Ok") { dialog, _ ->
                    dialog.dismiss()
                    binding.tvShowBindInfo.text = "Binding Failed"
                    bindSwitchViewModel.resetDeviceStates()
                    val editor = prefs.edit()
                    editor.remove(MATTER_BIND_ITEM_NAME)
                    editor.remove("is_bind_successful")
                    editor.remove("binded_device_name")
                    editor.remove("unbind_enabled_for")
                    editor.apply()
                }.show()
        }
    }

    private fun showBindingMessage(message: String) {
        println("MATTER $message")
        runOnUiThreadIfActive {
            Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
        }
    }

    inner class SwitchLightControlChipControllerCallback : GenericChipDeviceListener() {
        override fun onConnectDeviceComplete() {}

        override fun onCommissioningComplete(
            nodeId: Long,
            errorCode: Long,
        ) {
            Timber.tag(TAG).d("onCommissioningComplete for nodeId $nodeId: $errorCode")
            if (canProcessChipCallback()) {
                showMessage("Address update complete for nodeId $nodeId with code $errorCode")
            }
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

    companion object {
        const val SWITCH_END_POINT = 1
        const val LIGHT_END_POINT = 1
        const val ON_OFF_CLUSTER_ID = 6L
        const val ACL_CLUSTER_ENDPOINT = 0
        const val ACL_OPERATE_PRIVILEGE = 3
        const val ACL_CASE_AUTH_MODE = 2
        const val MATTER_BIND_ITEM_NAME = "matter_binded_name"
        private const val TAG = "MatterLightControlSwitchFragment"
        private const val OFFLINE_DIALOG_TAG = "MessageDialog"

        fun newInstance(): MatterLightControlSwitchFragment = MatterLightControlSwitchFragment()
    }

    override fun invoke(p1: MatterScannedResultModel) {
        // DO NOT HANDLE ANYTHING HERE
    }

    suspend fun unbindDeviceBinding(
        context: Context,
        sourceNodeId: Long, // Usually the Switch
        targetNodeId: Long, // Usually the Light
        targetEndpointId: Int = 1, // Light's endpoint
        targetClusterId: Int = 6,
        deviceName: String, // OnOff or any bound cluster
    ) {
        val bindingCluster =
            ChipClusters.BindingCluster(
                ChipClient.getConnectedDevicePointer(context, sourceNodeId),
                SWITCH_END_POINT, // or dynamically passed if needed
            )

        bindingCluster.readBindingAttribute(
            object :
                ChipClusters.BindingCluster.BindingAttributeCallback {
                override fun onSuccess(bindings: MutableList<ChipStructs.BindingClusterTargetStruct>?) {
                    if (!canProcessChipCallback()) return
                    if (bindings.isNullOrEmpty()) {
                        runOnUiThreadIfActive {
                            removeProgress()
                            Timber.d("No bindings to remove")
                            matterLogListener()?.onMatterSwitchLightUnbindFailed("No bindings to remove")
                            bindSwitchViewModel.cancelUnbindingInProgress(deviceName)
                        }
                        return
                    }

                    val updatedBindings =
                        bindings.filterNot { binding ->
                            val nid = binding.node.orElse(null)
                            val eid = binding.endpoint.orElse(null)
                            val cid = binding.cluster.orElse(null)

                            nid == targetNodeId && eid == targetEndpointId && cid?.toInt() == targetClusterId
                        }

                    Log.e("unBinding ACL List:", "${ArrayList(updatedBindings)}")

                    matterLogListener()?.onMatterBindingWriteSent(
                        sourceNodeId,
                        targetNodeId,
                        SWITCH_END_POINT,
                    )
                    bindingCluster.writeBindingAttribute(
                        object : ChipClusters.DefaultClusterCallback {
                            override fun onSuccess() {
                                if (!canProcessChipCallback()) return
                                matterLogListener()?.onMatterBindingWriteResponse(
                                    true,
                                    SWITCH_END_POINT,
                                    null,
                                )
                                matterLogListener()?.onMatterSwitchLightUnbindComplete(
                                    sourceNodeId,
                                    SWITCH_END_POINT,
                                )
                                runOnUiThreadIfActive {
                                    removeProgress()
                                    Timber.d("Unbinding success")
                                    Toast
                                        .makeText(
                                            requireContext(),
                                            "Unbinding Success",
                                            Toast.LENGTH_LONG,
                                        ).show()

                                    val editor = prefs.edit()
                                    editor.remove(MATTER_BIND_ITEM_NAME)
                                    editor.remove("is_bind_successful")
                                    editor.remove("binded_device_name")
                                    editor.remove("unbind_enabled_for")
                                    editor.apply()
                                    bindSwitchViewModel.setUnbindingState(
                                        deviceName,
                                        inProgress = false,
                                    )

                                    bindSwitchViewModel.setBindingStatus(
                                        getString(R.string.binded_to_nothing),
                                    )
                                    bindSwitchViewModel.enableUnbindForDevice("")
                                }
                            }

                            override fun onError(e: Exception?) {
                                if (!canProcessChipCallback()) return
                                matterLogListener()?.onMatterBindingWriteResponse(
                                    false,
                                    SWITCH_END_POINT,
                                    e?.message,
                                )
                                matterLogListener()?.onMatterSwitchLightUnbindFailed(
                                    e?.message ?: "Unbinding write failed",
                                )
                                runOnUiThreadIfActive {
                                    removeProgress()
                                    Timber.e("Unbinding write failed: $e")
                                    bindSwitchViewModel.cancelUnbindingInProgress(deviceName)
                                    Toast
                                        .makeText(
                                            requireContext(),
                                            "Unbinding write failed",
                                            Toast.LENGTH_LONG,
                                        ).show()
                                }
                            }
                        },
                        ArrayList(updatedBindings),
                    )
                }

                override fun onError(error: Exception?) {
                    if (!canProcessChipCallback()) return
                    matterLogListener()?.onMatterSwitchLightUnbindFailed(
                        error?.message ?: "Error reading binding attribute",
                    )
                    runOnUiThreadIfActive {
                        Timber.e("Error reading binding attribute: $error")
                        removeProgress()
                        bindSwitchViewModel.cancelUnbindingInProgress(deviceName)
                        Toast
                            .makeText(requireContext(), "Unbinding write failed", Toast.LENGTH_LONG)
                            .show()
                    }
                }
            },
        )
    }

    private fun removeProgress() {
        if (!isAdded) return
        scope.launch(Dispatchers.Main) {
            if (!isAdded) return@launch
            if (customProgressDialog?.isShowing == true) {
                customProgressDialog?.dismiss()
            }
        }
    }

    private fun showMatterProgressDialog(message: String) {
        if (!canProcessChipCallback()) return
        scope.launch(Dispatchers.Main) {
            if (!canProcessChipCallback()) return@launch
            customProgressDialog = CustomProgressDialog(requireContext())
            customProgressDialog!!.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            customProgressDialog!!.setMessage(message)
            customProgressDialog!!.setCanceledOnTouchOutside(false)
            customProgressDialog!!.show()
        }
    }
}
