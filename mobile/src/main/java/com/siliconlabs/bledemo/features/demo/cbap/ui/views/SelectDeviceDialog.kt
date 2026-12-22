package com.siliconlabs.bledemo.features.demo.cbap.ui.views

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.content.DialogInterface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.databinding.FragmentCbapSelectDeviceDialogBinding
import com.siliconlabs.bledemo.features.demo.cbap.base.BaseActivity
import com.siliconlabs.bledemo.features.demo.cbap.base.BaseDialogFragment
import com.siliconlabs.bledemo.features.demo.cbap.ble.common.BluetoothDeviceInfo
import com.siliconlabs.bledemo.features.demo.cbap.ble.common.CBAPGattService
import com.siliconlabs.bledemo.features.demo.cbap.ble.common.Discovery
import com.siliconlabs.bledemo.features.demo.cbap.ui.adapters.DeviceInfoViewHolder
import com.siliconlabs.bledemo.features.demo.cbap.ui.adapters.ScannedDevicesAdapter
import timber.log.Timber
import kotlin.math.max

class SelectDeviceDialog :
    BaseDialogFragment(),
    Discovery.BluetoothDiscoveryHost {
    private var _binding: FragmentCbapSelectDeviceDialogBinding? = null
    private val binding get() = _binding!!

    private lateinit var adapter: ScannedDevicesAdapter
    private lateinit var layoutManager: LinearLayoutManager
    private lateinit var profilesInfo: ArrayList<Int>
    private lateinit var discovery: Discovery

    /** Host sets this before show(); used for Cancel / outside dismiss. */
    var callback: Callback? = null
    private var descriptionInfo = 0
    private var titleInfo = 0
    private var listener: OnDeviceConnectionListening? = null
    private var allowAutoRediscover = true
    private var isConnecting = false

    /** True when user cancelled (button / back / outside); false when a device was chosen. */
    private var cancelledByUser = false

    private val mainHandler = Handler(Looper.getMainLooper())
    private val rediscoverRunnable =
        Runnable {
            if (isAdded && isResumed && allowAutoRediscover && !isConnecting) {
                reDiscover(false)
            }
        }

    interface OnDeviceConnectionListening {
        fun onDeviceConnected(bleDevice: BluetoothDevice)
    }

    override fun onAttach(context: Context) {
        super.onAttach(context)
        Timber.i("[onAttach] Dialog attached to context: $context")

        listener =
            if (context is OnDeviceConnectionListening) {
                context
            } else {
                throw RuntimeException("$context must implement OnDeviceConnectionListening")
            }

        adapter =
            ScannedDevicesAdapter(
                object :
                    DeviceInfoViewHolder.Generator(R.layout.adapter_cbap_bluetooth_device) {
                    override fun generate(itemView: View): DeviceInfoViewHolder {
                        return ViewHolder(itemView) { holder ->
                            if (isConnecting) return@ViewHolder
                            val adapterPos = holder.bindingAdapterPosition
                            if (adapterPos == RecyclerView.NO_POSITION) return@ViewHolder
                            val devices = adapter.getDevicesInfo()
                            if (adapterPos !in devices.indices) return@ViewHolder
                            connect(devices[adapterPos])
                        }
                    }
                },
            )

        discovery = Discovery(adapter, this)
        adapter.setTimer()
        discovery.connect(context)
        // Single-column list: a 3-column grid left almost no width for name/address text.
        layoutManager = LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false)
    }

    override fun onDetach() {
        Timber.i("[onDetach] Dialog detaching and cleaning up")
        mainHandler.removeCallbacks(rediscoverRunnable)
        allowAutoRediscover = false
        discovery.disconnect()
        super.onDetach()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Timber.i("[onCreate] Dialog created. savedInstanceState=$savedInstanceState")
        arguments?.let { args ->
            titleInfo = args.getInt(TITLE_INFO)
            descriptionInfo = args.getInt(DESC_INFO)
            profilesInfo = args.getIntegerArrayList(PROFILES_INFO)!!
        }
        adapter.setHasStableIds(true)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        Timber.i("[onCreateView] Inflating dialog view")
        _binding = FragmentCbapSelectDeviceDialogBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        Timber.i("[onViewCreated] View created")
        binding.buttonCancel.setOnClickListener {
            Timber.i("[buttonCancel] Cancel button clicked")
            dismissDialog()
        }
        initializeRecyclerView()
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.apply {
            val width = (resources.displayMetrics.widthPixels * 0.9f).toInt()
            setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT)
            clearFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        }
        dialog?.setCanceledOnTouchOutside(true)
    }

    override fun onPause() {
        super.onPause()
        Timber.i("onPause")
        mainHandler.removeCallbacks(rediscoverRunnable)
        discovery.stopDiscovery(false)
    }

    override fun onResume() {
        super.onResume()
        allowAutoRediscover = true
        isConnecting = false
        discovery.clearDevicesCache()
        adapter.clear()
        val adapterEnabled = BluetoothAdapter.getDefaultAdapter()?.isEnabled == true
        if (adapterEnabled && dialog?.window != null) {
            reDiscover(true)
        } else if (!adapterEnabled) {
            Timber.w("[onResume] Bluetooth disabled; dismissing dialog")
            cancelledByUser = true
            dismissAllowingStateLoss()
        }
    }

    override fun onDestroyView() {
        mainHandler.removeCallbacks(rediscoverRunnable)
        _binding = null
        super.onDestroyView()
    }

    override fun onCancel(dialog: DialogInterface) {
        // System back / touch outside — same cleanup as Cancel button
        cancelledByUser = true
        allowAutoRediscover = false
        mainHandler.removeCallbacks(rediscoverRunnable)
        if (::discovery.isInitialized) {
            runCatching { discovery.stopDiscovery(true) }
        }
        super.onCancel(dialog)
    }

    override fun onDismiss(dialog: DialogInterface) {
        if (cancelledByUser && !isConnecting) {
            callback?.onCancel()
        }
        super.onDismiss(dialog)
    }

    private fun dismissDialog() {
        cancelledByUser = true
        allowAutoRediscover = false
        mainHandler.removeCallbacks(rediscoverRunnable)
        // Stop scanning first so no further scan results are queued on the main thread,
        // then dismiss (always, even if stopping the scan throws).
        if (::discovery.isInitialized) {
            runCatching { discovery.stopDiscovery(true) }
        }
        dismissAllowingStateLoss()
    }

    private fun initializeRecyclerView() {
        binding.list.layoutManager = layoutManager
        binding.list.setHasFixedSize(true)
        binding.list.adapter = adapter
        binding.list.isNestedScrollingEnabled = true
    }

    private fun startDiscovery(
        discovery: Discovery,
        clearCachedDiscoveries: Boolean,
    ) {
        Timber.i(
            "[startDiscovery] Starting BLE device discovery. clearCachedDiscoveries=$clearCachedDiscoveries",
        )
        discovery.clearFilters()
        discovery.addFilter(CBAPGattService.Cbap)
        discovery.addFilter("CBAP")
        discovery.startDiscovery(clearCachedDiscoveries)
    }

    private fun reDiscover(clearCachedDiscoveries: Boolean) {
        Timber.i("[reDiscover] clearCachedDiscoveries=$clearCachedDiscoveries")
        if (BluetoothAdapter.getDefaultAdapter()?.isEnabled != true) {
            Timber.w("[reDiscover] Bluetooth adapter is not enabled")
            return
        }
        if (isConnecting) return
        if (clearCachedDiscoveries) {
            discovery.clearDevicesCache()
            adapter.clear()
        }
        startDiscovery(discovery, clearCachedDiscoveries)
    }

    /**
     * Hand off immediately so the UI does not wait for GATT inside this dialog.
     * [CentralBleManager] owns the single connect path after [OnDeviceConnectionListening].
     */
    private fun connect(deviceInfo: BluetoothDeviceInfo) {
        Timber.i("[connect] Handing off device: ${deviceInfo.device.address}")
        if (isConnecting) return
        isConnecting = true
        cancelledByUser = false
        allowAutoRediscover = false
        mainHandler.removeCallbacks(rediscoverRunnable)
        discovery.stopDiscovery(false)

        val host = activity as? BaseActivity
        host?.showModalDialog(BaseActivity.ConnectionStatus.CONNECTING) {
            // User cancelled the connecting overlay before CBAP attach finished.
            isConnecting = false
            allowAutoRediscover = true
        }

        val device = deviceInfo.device
        // Notify first so central connect can start, then close the picker.
        listener?.onDeviceConnected(device)
        dismissAllowingStateLoss()
    }

    override fun isReady(): Boolean = isAdded && isResumed && allowAutoRediscover && !isConnecting

    override fun reDiscover() {
        // Debounce auto-restart so scan failures cannot freeze the UI thread.
        mainHandler.removeCallbacks(rediscoverRunnable)
        mainHandler.postDelayed(rediscoverRunnable, REDISCOVER_DELAY_MS)
    }

    override fun onAdapterDisabled() {}

    override fun onAdapterEnabled() {
        if (isReady()) reDiscover()
    }

    class ViewHolder(
        itemView: View,
        private val onDeviceClicked: (ViewHolder) -> Unit,
    ) : DeviceInfoViewHolder(itemView) {
        private var protocolIcon: ImageView = itemView.findViewById(android.R.id.icon2)
        private var icon: ImageView = itemView.findViewById(android.R.id.icon)
        var title: TextView = itemView.findViewById(android.R.id.title)

        init {
            itemView.isClickable = true
            itemView.isFocusable = true
            itemView.setOnClickListener { onDeviceClicked(this) }
        }

        @SuppressLint("SetTextI18n", "MissingPermission")
        override fun setData(
            info: BluetoothDeviceInfo,
            position: Int,
            size: Int,
        ) {
            val scanInfo = info.scanInfo
            val displayName = resolveDisplayName(info)
            val displayAddress = resolveDisplayAddress(info)
            // Match expected row format: "CBAP F4:B3:B1:E8:30:0F"
            title.text = "$displayName $displayAddress"
            title.setTextColor(
                ContextCompat.getColor(itemView.context, R.color.silabs_redtheme_header_text_color),
            )
            title.visibility = View.VISIBLE
            val rssi = max(0, (scanInfo?.rssi ?: -100) + 80)
            icon.setImageLevel(rssi)
            protocolIcon.visibility = View.GONE
            Timber.i(
                "[ViewHolder.setData] Device: name=%s address=%s rssi=%s pos=%d/%d",
                displayName,
                displayAddress,
                scanInfo?.rssi,
                position,
                size,
            )
        }

        private fun resolveDisplayName(info: BluetoothDeviceInfo): String {
            info.scanInfo?.getDisplayName()?.takeIf { it.isNotBlank() && it != "NA" }?.let {
                return it
            }
            info.scanInfo
                ?.scanRecord
                ?.deviceName
                ?.takeIf { it.isNotBlank() }
                ?.let { return it }
            return try {
                info.device.name?.takeIf { it.isNotBlank() } ?: "NA"
            } catch (_: SecurityException) {
                "NA"
            }
        }

        private fun resolveDisplayAddress(info: BluetoothDeviceInfo): String {
            info.scanInfo?.getDisplayAddress()?.takeIf { it.isNotBlank() && it != "NA" }?.let {
                return it
            }
            return try {
                info.device.address?.takeIf { it.isNotBlank() } ?: "NA"
            } catch (_: SecurityException) {
                "NA"
            }
        }
    }

    interface Callback {
        fun onCancel()
    }

    companion object {
        private const val TITLE_INFO = "_title_info_"
        private const val DESC_INFO = "_desc_info_"
        private const val PROFILES_INFO = "_profiles_info_"
        private const val REDISCOVER_DELAY_MS = 2_000L

        fun newDialog(
            titleInfo: Int,
            descriptionInfo: Int,
            profilesInfo: List<Pair<Int, Int>>,
        ): SelectDeviceDialog {
            Timber.i(
                "[newDialog] Creating dialog. titleInfo=$titleInfo, descriptionInfo=$descriptionInfo, profilesInfo=$profilesInfo",
            )
            val dialog = SelectDeviceDialog()
            val args = Bundle()
            args.putInt(TITLE_INFO, titleInfo)
            args.putInt(DESC_INFO, descriptionInfo)
            val profilesInfoList = ArrayList<Int>()
            for (profileInfo in profilesInfo) {
                profilesInfoList.add(profileInfo.first)
                profilesInfoList.add(profileInfo.second)
            }
            args.putIntegerArrayList(PROFILES_INFO, profilesInfoList)
            dialog.arguments = args
            dialog.isCancelable = true
            return dialog
        }
    }
}
