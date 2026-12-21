package com.siliconlabs.bledemo.features.demo.cbap.ui.fragments

import android.bluetooth.BluetoothDevice
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.widget.PopupMenu
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.flexbox.FlexDirection
import com.google.android.flexbox.FlexWrap
import com.google.android.flexbox.FlexboxLayoutManager
import com.google.android.flexbox.JustifyContent
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.databinding.FragmentCbapHomeBinding
import com.siliconlabs.bledemo.features.demo.cbap.ui.activities.CbapDemoActivity
import com.siliconlabs.bledemo.features.demo.cbap.ui.adapters.ChatMessagesAdapter
import com.siliconlabs.bledemo.features.demo.cbap.ui.adapters.ConnectedDeviceUi
import com.siliconlabs.bledemo.features.demo.cbap.ui.adapters.ConnectedDevicesAdapter
import com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel.CertificateItem
import com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel.CertificateViewModel
import com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel.MainViewModel
import com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel.MessageViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber

class HomeFragment : Fragment() {
    private var _binding: FragmentCbapHomeBinding? = null
    private val binding get() = _binding!!

    private val mainViewModel: MainViewModel by activityViewModels()
    private val messageViewModel: MessageViewModel by activityViewModels()
    private val certificateViewModel: CertificateViewModel by activityViewModels()

    private lateinit var chatAdapter: ChatMessagesAdapter
    private lateinit var connectedDevicesAdapter: ConnectedDevicesAdapter

    override fun onAttach(context: Context) {
        super.onAttach(context)
        Timber.i("HomeFragment: onAttach called")
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        Timber.i("HomeFragment: onCreateView called")
        _binding = FragmentCbapHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        Timber.i("HomeFragment: onViewCreated called")
        (activity as CbapDemoActivity).showAddCertificateIcon()
        (activity as CbapDemoActivity).updateTitleHome()

        chatAdapter = ChatMessagesAdapter()
        binding.rvChatMessages.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = chatAdapter
        }

        connectedDevicesAdapter =
            ConnectedDevicesAdapter(
                onDeviceClick = { device ->
                    mainViewModel.sendDigitalCommandToggle(device.macAddress)
                    Timber.i("Connected device chip clicked: toggle ${device.macAddress}")
                },
                onDeviceLongClick = { device, anchor -> showDeviceContextMenu(device, anchor) },
            )
        binding.rvConnectedDevices.apply {
            layoutManager =
                FlexboxLayoutManager(requireContext()).apply {
                    flexDirection = FlexDirection.ROW
                    flexWrap = FlexWrap.WRAP
                    justifyContent = JustifyContent.FLEX_START
                }
            adapter = connectedDevicesAdapter
        }

        certificateViewModel.init(requireContext().applicationContext)
        certificateViewModel.items.observe(viewLifecycleOwner) { items ->
            updateHomeContentVisibility(items)
        }

        // On Home launch, both role buttons enabled (unless already advertising)
        mainViewModel.prepareHomeScreenActions()
        updateActionButtonsForMode(mainViewModel.currentMode.value)

        binding.btnStartAdv.setOnClickListener {
            if (mainViewModel.currentMode.value == MainViewModel.Mode.ADVERTISING) {
                // Button acts as "Stop Advertisement" while advertising
                Timber.i("Stop Advertisement button clicked")
                binding.peripheralLoadingOverlay.visibility = View.VISIBLE
                viewLifecycleOwner.lifecycleScope.launch {
                    delay(4000)
                    binding.peripheralLoadingOverlay.visibility = View.GONE
                }
                mainViewModel.onStopAdvertisingClicked()
                updateCentralConnectedPanel(mainViewModel.connectedCentral.value)
                return@setOnClickListener
            }
            Timber.i("Start Advertising button clicked")
            // Block dual-role: already connected as central to a peripheral board
            if (mainViewModel.hasCentralRolePeers()) {
                updateActionButtonsForMode(mainViewModel.currentMode.value)
                return@setOnClickListener
            }
            hideScanConnectionPanel()
            messageViewModel.clearMessage()
            mainViewModel.onStartAdvertisingClicked()
            updateCentralConnectedPanel(mainViewModel.connectedCentral.value)
        }

        binding.btnScanDevice.setOnClickListener {
            if (mainViewModel.currentMode.value == MainViewModel.Mode.SCANNING) {
                // Button acts as "Stop Scan" while scanning
                Timber.i("Stop Scan button clicked")
                stopScan()
                return@setOnClickListener
            }
            Timber.i("Scan Device button clicked")
            hideCentralConnectedPanel()
            binding.layoutConnection.visibility = View.VISIBLE
            messageViewModel.clearMessage()
            mainViewModel.onScanDeviceClicked()
        }

        binding.btnDisconnectDevices.setOnClickListener {
            Timber.i("Disconnect button clicked")
            mainViewModel.onDisconnectAllDevicesClicked()
        }

        binding.btnStopAdvertising.setOnClickListener {
            // Peripheral Disconnect: clear connected panel; Start/Stop Adv leave it visible
            Timber.i("Disconnect button clicked")
            mainViewModel.onDisconnectPeripheralClicked()
            hideCentralConnectedPanel()
            binding.peripheralLoadingOverlay.visibility = View.VISIBLE

            viewLifecycleOwner.lifecycleScope.launch {
                delay(4000)
                binding.peripheralLoadingOverlay.visibility = View.GONE
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    mainViewModel.showStartAdvertisingMessage.collect {
                        Timber.i("HomeFragment: start advertising event received")
                        val started = mainViewModel.startPeripheral("CBAP")
                        updateActionButtonsForMode(
                            if (started) {
                                MainViewModel.Mode.ADVERTISING
                            } else {
                                mainViewModel.currentMode.value
                            },
                        )
                        updateCentralConnectedPanel(mainViewModel.connectedCentral.value)
                    }
                }

                launch {
                    mainViewModel.connectedCentral.collect { device ->
                        updateCentralConnectedPanel(device)
                    }
                }
                launch {
                    mainViewModel.uiLogs.collect { log ->
                        if (log.isHighlight) {
                            messageViewModel.deviceAddMessage(log.message)
                        } else {
                            messageViewModel.appAddMessage(log.message)
                        }
                    }
                }
                launch {
                    messageViewModel.commands.observe(viewLifecycleOwner) { list ->
                        chatAdapter.submitList(list)
                        if (list.isNotEmpty()) {
                            binding.rvChatMessages.post {
                                binding.rvChatMessages.scrollToPosition(list.size - 1)
                            }
                        }
                    }
                }
                launch {
                    mainViewModel.connectedDevices.collect { devicesMap ->
                        updateConnectedDevices(devicesMap)
                    }
                }
                launch {
                    mainViewModel.currentMode.collect { mode ->
                        updateActionButtonsForMode(mode)
                        if (mode != MainViewModel.Mode.SCANNING) {
                            // Keep scan panel only while scanning / devices present
                            if (mainViewModel.connectedDevices.value.isEmpty()) {
                                hideScanConnectionPanel()
                            }
                        }
                    }
                }
            }
        }
    }

    private fun updateHomeContentVisibility(items: List<CertificateItem>) {
        binding.layoutNoCertificate.visibility = View.GONE
        binding.rvChatMessages.visibility = View.VISIBLE
    }

    /**
     * Mutual exclusion + role safety:
     * - Advertising: both actions disabled
     * - Scanning: Start Advertisement disabled
     * - Central-role peer connected: Start Advertisement disabled (avoid dual-role bug)
     */
    private fun updateActionButtonsForMode(mode: MainViewModel.Mode) {
        val hasCentralRolePeers = mainViewModel.hasCentralRolePeers()
        when (mode) {
            MainViewModel.Mode.ADVERTISING -> {
                // Start Advertisement becomes Stop Advertisement
                binding.btnStartAdv.isEnabled = true
                binding.btnStartAdv.setText(R.string.cbap_home_fragment_stop_adv)
                binding.btnScanDevice.isEnabled = false
                binding.btnScanDevice.setText(R.string.cbap_home_fragment_scan_device)
            }

            MainViewModel.Mode.SCANNING -> {
                binding.btnStartAdv.isEnabled = false
                binding.btnStartAdv.setText(R.string.cbap_home_fragment_start_adv)
                // Scan Device becomes Stop Scan
                binding.btnScanDevice.isEnabled = true
                binding.btnScanDevice.setText(R.string.cbap_home_fragment_stop_scan)
            }

            MainViewModel.Mode.IDLE -> {
                binding.btnStartAdv.isEnabled = !hasCentralRolePeers
                binding.btnStartAdv.setText(R.string.cbap_home_fragment_start_adv)
                binding.btnScanDevice.isEnabled = true
                binding.btnScanDevice.setText(R.string.cbap_home_fragment_scan_device)
            }
        }
    }

    /** Stops an ongoing scan: closes the device picker (which stops BLE scanning). */
    private fun stopScan() {
        val picker =
            requireActivity()
                .supportFragmentManager
                .findFragmentByTag(SCAN_DIALOG_TAG) as? DialogFragment
        picker?.dismissAllowingStateLoss()
        mainViewModel.onScanDialogCancelled()
    }

    /** Long-press on a connected device chip: context menu with Disconnect. */
    private fun showDeviceContextMenu(
        device: ConnectedDeviceUi,
        anchor: View,
    ) {
        PopupMenu(requireContext(), anchor).apply {
            menu.add(R.string.cbap_disconnect_device)
            setOnMenuItemClickListener {
                Timber.i("Disconnect requested for ${device.macAddress}")
                mainViewModel.onDisconnectDeviceClicked(device.macAddress)
                true
            }
            show()
        }
    }

    private fun updateConnectedDevices(devicesMap: Map<String, BluetoothDevice>) {
        val items = ConnectedDevicesAdapter.fromDevicesMap(devicesMap)
        connectedDevicesAdapter.submitList(items)
        binding.tvConnectedDevicesCount.text = items.size.toString()
        binding.btnDisconnectDevices.visibility =
            if (items.isNotEmpty()) View.VISIBLE else View.GONE
        // Refresh Start Advertisement enablement when central-role peers change
        updateActionButtonsForMode(mainViewModel.currentMode.value)
        if (items.isNotEmpty()) {
            // Phone is central — never show peripheral "Central connected" panel
            hideCentralConnectedPanel()
            binding.layoutConnection.visibility = View.VISIBLE
        } else if (mainViewModel.currentMode.value != MainViewModel.Mode.SCANNING) {
            hideScanConnectionPanel()
        }
    }

    private fun updateCentralConnectedPanel(device: BluetoothDevice?) {
        if (device == null) {
            hideCentralConnectedPanel()
            return
        }
        hideScanConnectionPanel()
        binding.tvCentralAddress.text = formatCentralAddress(device.address)
        binding.layoutCentralConnected.visibility = View.VISIBLE
    }

    private fun formatCentralAddress(address: String): String {
        // Screenshot style: last 8 hex digits without colons (e.g. D3C4C192)
        return address.replace(":", "").takeLast(8).uppercase()
    }

    private fun hideCentralConnectedPanel() {
        binding.layoutCentralConnected.visibility = View.GONE
    }

    private fun hideScanConnectionPanel() {
        binding.layoutConnection.visibility = View.GONE
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    override fun onResume() {
        super.onResume()
        Timber.i("onResume")
        if (mainViewModel.currentMode.value == MainViewModel.Mode.ADVERTISING) {
            viewLifecycleOwner.lifecycleScope.launch {
                mainViewModel.startPeripheral("CBAP")
            }
        }
        // Restore panels after rotation / resume
        updateCentralConnectedPanel(mainViewModel.connectedCentral.value)
        updateConnectedDevices(mainViewModel.connectedDevices.value)
    }

    override fun onStop() {
        super.onStop()
        Timber.i("onStop")
    }

    private companion object {
        /** Must match the tag used by CbapDemoActivity when showing SelectDeviceDialog. */
        const val SCAN_DIALOG_TAG = "show to connect"
    }

    fun showPeripheralLoading() {
        binding.peripheralLoadingOverlay.visibility = View.VISIBLE
    }

    fun hidePeripheralLoading() {
        binding.peripheralLoadingOverlay.visibility = View.GONE
    }
}
