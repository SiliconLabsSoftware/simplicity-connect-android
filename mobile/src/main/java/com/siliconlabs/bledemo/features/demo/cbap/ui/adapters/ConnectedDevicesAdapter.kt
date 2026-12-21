package com.siliconlabs.bledemo.features.demo.cbap.ui.adapters

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.siliconlabs.bledemo.databinding.ItemCbapConnectedDeviceBinding

data class ConnectedDeviceUi(
    val index: Int,
    val macAddress: String,
    val addressSuffix: String,
)

class ConnectedDevicesAdapter(
    private val onDeviceClick: (ConnectedDeviceUi) -> Unit,
    /** Long-press on a chip (opens the context menu); null keeps the chip tap-only. */
    private val onDeviceLongClick: ((ConnectedDeviceUi, View) -> Unit)? = null,
) : ListAdapter<ConnectedDeviceUi, ConnectedDevicesAdapter.VH>(Diff) {
    object Diff : DiffUtil.ItemCallback<ConnectedDeviceUi>() {
        override fun areItemsTheSame(
            oldItem: ConnectedDeviceUi,
            newItem: ConnectedDeviceUi,
        ): Boolean = oldItem.macAddress == newItem.macAddress

        override fun areContentsTheSame(
            oldItem: ConnectedDeviceUi,
            newItem: ConnectedDeviceUi,
        ): Boolean = oldItem == newItem
    }

    class VH(
        private val binding: ItemCbapConnectedDeviceBinding,
        private val onDeviceClick: (ConnectedDeviceUi) -> Unit,
        private val onDeviceLongClick: ((ConnectedDeviceUi, View) -> Unit)?,
    ) : RecyclerView.ViewHolder(binding.root) {
        @SuppressLint("SetTextI18n")
        fun bind(item: ConnectedDeviceUi) {
            binding.tvDeviceLabel.text = "D${item.index}"
            binding.tvDeviceAddress.text = item.addressSuffix
            binding.root.setOnClickListener { onDeviceClick(item) }
            if (onDeviceLongClick != null) {
                binding.root.setOnLongClickListener {
                    onDeviceLongClick.invoke(item, binding.root)
                    true
                }
            }
        }
    }

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): VH {
        val binding =
            ItemCbapConnectedDeviceBinding.inflate(
                LayoutInflater.from(parent.context),
                parent,
                false,
            )
        return VH(binding, onDeviceClick, onDeviceLongClick)
    }

    override fun onBindViewHolder(
        holder: VH,
        position: Int,
    ) {
        holder.bind(getItem(position))
    }

    companion object {
        fun fromDevicesMap(devicesMap: Map<String, BluetoothDevice>): List<ConnectedDeviceUi> =
            devicesMap.entries.mapIndexed { index, (mac, device) ->
                ConnectedDeviceUi(
                    index = index + 1,
                    macAddress = mac,
                    // Matches prior home grid (e.g. "30:0F") and design chips
                    addressSuffix = device.address.takeLast(5),
                )
            }
    }
}
