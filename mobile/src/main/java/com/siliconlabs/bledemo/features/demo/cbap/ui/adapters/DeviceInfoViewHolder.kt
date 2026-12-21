package com.siliconlabs.bledemo.features.demo.cbap.ui.adapters

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.siliconlabs.bledemo.features.demo.cbap.ble.common.BluetoothDeviceInfo

// Abstract ViewHolder for displaying Bluetooth device info in a RecyclerView
abstract class DeviceInfoViewHolder(
    itemView: View?,
) : RecyclerView.ViewHolder(itemView!!),
    View.OnClickListener {
    // Listener for item click events
    private var onClickListener: View.OnClickListener? = null

    // Bind device info data to the ViewHolder
    abstract fun setData(
        info: BluetoothDeviceInfo,
        position: Int,
        size: Int,
    )

    // Handle click event and delegate to external listener
    override fun onClick(v: View) {
        onClickListener?.onClick(v)
    }

    // Set external click listener for this ViewHolder
    fun setOnClickListener(onClickListener: View.OnClickListener?) {
        this.onClickListener = onClickListener
    }

    // Generator for creating DeviceInfoViewHolder instances with a specific layout
    abstract class Generator(
        private val layoutResId: Int,
    ) {
        // Inflate layout and create a DeviceInfoViewHolder
        fun generate(parent: ViewGroup): DeviceInfoViewHolder {
            val li = LayoutInflater.from(parent.context)
            val itemView = li.inflate(layoutResId, parent, false)
            return generate(itemView)
        }

        // Create DeviceInfoViewHolder from a View
        abstract fun generate(itemView: View): DeviceInfoViewHolder
    }
}
