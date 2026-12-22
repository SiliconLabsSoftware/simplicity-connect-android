package com.siliconlabs.bledemo.features.activity_log.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.paging.PagingDataAdapter
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.features.activity_log.data.model.ActivityLogEntry

internal object ActivityLogEntryDiffCallback : DiffUtil.ItemCallback<ActivityLogEntry>() {
    override fun areItemsTheSame(
        oldItem: ActivityLogEntry,
        newItem: ActivityLogEntry,
    ): Boolean =
        oldItem.time == newItem.time &&
            oldItem.title == newItem.title &&
            oldItem.details == newItem.details

    override fun areContentsTheSame(
        oldItem: ActivityLogEntry,
        newItem: ActivityLogEntry,
    ): Boolean = oldItem == newItem
}

class ActivityLogListAdapter : ListAdapter<ActivityLogEntry, ActivityLogListAdapter.LogViewHolder>(ActivityLogEntryDiffCallback) {
    var detailsVisible: Boolean = true

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): LogViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.adapter_log, parent, false)
        return LogViewHolder(view)
    }

    override fun onBindViewHolder(
        holder: LogViewHolder,
        position: Int,
    ) {
        holder.bind(getItem(position), position, detailsVisible)
    }

    class LogViewHolder(
        itemView: View,
    ) : RecyclerView.ViewHolder(itemView) {
        private val tvTime: TextView = itemView.findViewById(R.id.tv_log_time)
        private val tvTitle: TextView = itemView.findViewById(R.id.tv_log_title)
        private val tvDetails: TextView = itemView.findViewById(R.id.tv_log_details)
        private val logContainer: LinearLayout = itemView.findViewById(R.id.log_container)

        fun bind(
            entry: ActivityLogEntry,
            position: Int,
            detailsVisible: Boolean,
        ) {
            logContainer.setBackgroundColor(
                itemView.context.getColor(
                    if (position.rem(2) == 0) {
                        R.color.silabs_alternate_log_color_p2
                    } else {
                        R.color.silabs_alternate_log_color_p1
                    },
                ),
            )
            tvTime.text = entry.time
            tvTitle.text = entry.title
            tvDetails.text = entry.details
            tvDetails.isVisible = detailsVisible && entry.details.isNotBlank()
        }
    }
}

class ActivityLogPagingAdapter :
    PagingDataAdapter<ActivityLogEntry, ActivityLogListAdapter.LogViewHolder>(ActivityLogEntryDiffCallback) {
    var detailsVisible: Boolean = true

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): ActivityLogListAdapter.LogViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.adapter_log, parent, false)
        return ActivityLogListAdapter.LogViewHolder(view)
    }

    override fun onBindViewHolder(
        holder: ActivityLogListAdapter.LogViewHolder,
        position: Int,
    ) {
        getItem(position)?.let { holder.bind(it, position, detailsVisible) }
    }
}
