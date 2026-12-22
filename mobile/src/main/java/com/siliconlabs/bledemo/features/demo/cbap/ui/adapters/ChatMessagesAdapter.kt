package com.siliconlabs.bledemo.features.demo.cbap.ui.adapters

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.features.demo.cbap.ui.viewmodel.Command

// Adapter for displaying chat messages in a RecyclerView
class ChatMessagesAdapter : ListAdapter<Command, ChatMessagesAdapter.VH>(Diff) {
    // DiffUtil for efficient list updates
    object Diff : DiffUtil.ItemCallback<Command>() {
        // Check if items are the same
        override fun areItemsTheSame(
            oldItem: Command,
            newItem: Command,
        ): Boolean = oldItem === newItem || (oldItem.text == newItem.text && oldItem.isFromDevice == newItem.isFromDevice)

        // Check if contents are the same
        override fun areContentsTheSame(
            oldItem: Command,
            newItem: Command,
        ): Boolean = oldItem == newItem
    }

    // ViewHolder for a chat message item
    class VH(
        itemView: View,
    ) : RecyclerView.ViewHolder(itemView) {
        private val title: TextView = itemView.findViewById(R.id.tv_item_title)
        private val subtitle: TextView = itemView.findViewById(R.id.tv_item_subtitle)

        // Bind data to views
        fun bind(item: Command) {
            title.text = item.text
            subtitle.text = if (item.isFromDevice) "Device" else "App"
        }
    }

    // Create ViewHolder for a chat message
    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_cbap_chat_message, parent, false)
        return VH(v)
    }

    // Bind data to ViewHolder
    override fun onBindViewHolder(
        holder: VH,
        position: Int,
    ) {
        holder.bind(getItem(position))
    }
}
