package com.siliconlabs.bledemo.features.demo.esl_demo.adapters

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.common.views.DetailsRow
import com.siliconlabs.bledemo.databinding.AdapterEslGroupHeaderBinding
import com.siliconlabs.bledemo.databinding.AdapterEslTagInfoBinding
import com.siliconlabs.bledemo.features.demo.esl_demo.model.EslDemoGroupManager
import com.siliconlabs.bledemo.features.demo.esl_demo.model.TagInfo
import com.siliconlabs.bledemo.features.demo.esl_demo.viewmodels.EslDemoViewModel
import com.siliconlabs.bledemo.utils.RecyclerViewUtils

class TagInfoAdapter(
    val listener: Listener,
) : ListAdapter<TagInfoAdapter.Row, RecyclerView.ViewHolder>(RowDiffCallback()) {
    sealed class Row {
        data class Header(
            val group: EslDemoGroupManager.Group,
            val isSelected: Boolean,
            val memberCount: Int,
        ) : Row()

        data class Tag(
            val tagViewInfo: EslDemoViewModel.TagViewInfo,
            val absoluteIndex: Int,
            val groupName: String,
            val showMoveAction: Boolean,
            /** Group tab: compact row (no per-tag actions / expand); One-to-One keeps full card. */
            val compactGroupStyle: Boolean = false,
        ) : Row()
    }

    override fun getItemViewType(position: Int): Int =
        when (getItem(position)) {
            is Row.Header -> VIEW_TYPE_HEADER
            is Row.Tag -> VIEW_TYPE_TAG
        }

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): RecyclerView.ViewHolder =
        when (viewType) {
            VIEW_TYPE_HEADER -> {
                val binding =
                    AdapterEslGroupHeaderBinding.inflate(
                        LayoutInflater.from(parent.context),
                        parent,
                        false,
                    )
                HeaderViewHolder(binding, listener)
            }

            else -> {
                val binding =
                    AdapterEslTagInfoBinding.inflate(
                        LayoutInflater.from(parent.context),
                        parent,
                        false,
                    )
                TagInfoViewHolder(binding, listener).apply { setupUiListeners() }
            }
        }

    override fun onBindViewHolder(
        holder: RecyclerView.ViewHolder,
        position: Int,
    ) {
        when (val item = getItem(position)) {
            is Row.Header -> (holder as HeaderViewHolder).bind(item)
            is Row.Tag -> (holder as TagInfoViewHolder).bind(item)
        }
    }

    interface Listener {
        fun onExpandArrowClicked(
            index: Int,
            isViewExpanded: Boolean,
        )

        fun onLedButtonClicked(index: Int)

        fun onUploadImageClicked(index: Int)

        fun onDisplayImageClicked(index: Int)

        fun onPingButtonClicked(index: Int)

        fun onRemoveButtonClicked(index: Int)

        fun onMoveTagClicked(index: Int)

        fun onGroupHeaderClicked(groupId: Int)
    }

    private class RowDiffCallback : DiffUtil.ItemCallback<Row>() {
        override fun areItemsTheSame(
            oldItem: Row,
            newItem: Row,
        ): Boolean =
            when {
                oldItem is Row.Header && newItem is Row.Header -> {
                    oldItem.group.id == newItem.group.id
                }

                oldItem is Row.Tag && newItem is Row.Tag -> {
                    oldItem.tagViewInfo.tagInfo.eslId == newItem.tagViewInfo.tagInfo.eslId
                }

                else -> {
                    false
                }
            }

        override fun areContentsTheSame(
            oldItem: Row,
            newItem: Row,
        ): Boolean = oldItem == newItem
    }

    class HeaderViewHolder(
        private val binding: AdapterEslGroupHeaderBinding,
        private val listener: Listener,
    ) : RecyclerView.ViewHolder(binding.root) {
        fun bind(row: Row.Header) {
            val context = binding.root.context
            binding.tvGroupHeader.text =
                context.getString(
                    R.string.esl_group_name_with_count,
                    EslDemoGroupManager.displayOrdinal(row.group.id),
                    row.memberCount.coerceAtLeast(0),
                )
            binding.tvGroupSelected.visibility = if (row.isSelected) View.VISIBLE else View.GONE
            binding.btnSelectGroup.visibility = if (row.isSelected) View.GONE else View.VISIBLE
            binding.groupHeaderRoot.setBackgroundColor(
                context.getColor(
                    if (row.isSelected) R.color.silabs_ripple_blue else R.color.silabs_transparent,
                ),
            )
            // Any group can be selected (even with 0 tags); Group Control targets the selection.
            binding.root.setOnClickListener {
                if (!row.isSelected) listener.onGroupHeaderClicked(row.group.id)
            }
            binding.root.isClickable = !row.isSelected
            binding.btnSelectGroup.setOnClickListener {
                listener.onGroupHeaderClicked(row.group.id)
            }
            binding.btnSelectGroup.isEnabled = true
            binding.btnSelectGroup.isClickable = true
            binding.btnSelectGroup.setTextColor(
                context.getColor(R.color.silabs_redtheme_primary_color),
            )
        }
    }

    inner class TagInfoViewHolder(
        private val _binding: AdapterEslTagInfoBinding,
        private val listener: Listener,
    ) : RecyclerView.ViewHolder(_binding.root) {
        fun setupUiListeners() {
            _binding.apply {
                expandArrow.setOnClickListener {
                    RecyclerViewUtils.withProperAdapterPosition(this@TagInfoViewHolder) { pos ->
                        val row = getItem(pos) as? Row.Tag ?: return@withProperAdapterPosition
                        val newState = !row.tagViewInfo.isViewExpanded
                        row.tagViewInfo.isViewExpanded = newState
                        toggleDetailsVisibility(newState)
                        listener.onExpandArrowClicked(row.absoluteIndex, newState)
                    }
                }
                eslLightButton.setOnClickListener {
                    RecyclerViewUtils.withProperAdapterPosition(this@TagInfoViewHolder) { pos ->
                        val row = getItem(pos) as? Row.Tag ?: return@withProperAdapterPosition
                        listener.onLedButtonClicked(row.absoluteIndex)
                    }
                }
                eslUploadImageButton.setOnClickListener {
                    RecyclerViewUtils.withProperAdapterPosition(this@TagInfoViewHolder) { pos ->
                        val row = getItem(pos) as? Row.Tag ?: return@withProperAdapterPosition
                        listener.onUploadImageClicked(row.absoluteIndex)
                    }
                }
                eslDisplayImageButton.setOnClickListener {
                    RecyclerViewUtils.withProperAdapterPosition(this@TagInfoViewHolder) { pos ->
                        val row = getItem(pos) as? Row.Tag ?: return@withProperAdapterPosition
                        listener.onDisplayImageClicked(row.absoluteIndex)
                    }
                }
                eslPingTagButton.setOnClickListener {
                    RecyclerViewUtils.withProperAdapterPosition(this@TagInfoViewHolder) { pos ->
                        val row = getItem(pos) as? Row.Tag ?: return@withProperAdapterPosition
                        listener.onPingButtonClicked(row.absoluteIndex)
                    }
                }
                ibEslRemove.setOnClickListener {
                    RecyclerViewUtils.withProperAdapterPosition(this@TagInfoViewHolder) { pos ->
                        val row = getItem(pos) as? Row.Tag ?: return@withProperAdapterPosition
                        listener.onRemoveButtonClicked(row.absoluteIndex)
                    }
                }
                ibEslMoveTag.setOnClickListener {
                    RecyclerViewUtils.withProperAdapterPosition(this@TagInfoViewHolder) { pos ->
                        val row = getItem(pos) as? Row.Tag ?: return@withProperAdapterPosition
                        listener.onMoveTagClicked(row.absoluteIndex)
                    }
                }
            }
        }

        fun bind(row: Row.Tag) {
            val context = itemView.context
            val tagInfo = row.tagViewInfo.tagInfo
            val tagIdText = context.getString(R.string.esl_tag_id, tagInfo.eslId)

            _binding.apply {
                bleAddress.text = tagInfo.bleAddress
                eslTagId.text = tagIdText
                eslTagIdFooter.text = tagIdText
                eslLightButton.iconTint =
                    ColorStateList.valueOf(
                        context.getColor(
                            if (tagInfo.isLedOn) {
                                R.color.esl_led_on
                            } else {
                                R.color.esl_led_off
                            },
                        ),
                    )
                eslLightButton.isCheckable = false
                applyPresentation(row)
            }
        }

        private fun applyPresentation(row: Row.Tag) {
            val compact = row.compactGroupStyle
            val actionVisibility = if (compact) View.GONE else View.VISIBLE
            _binding.apply {
                eslLightButton.visibility = actionVisibility
                eslUploadImageButton.visibility = actionVisibility
                eslDisplayImageButton.visibility = actionVisibility
                ibEslRemove.visibility = actionVisibility
                expandArrow.visibility = actionVisibility
                eslTagId.visibility = if (compact) View.GONE else View.VISIBLE
                eslTagIdFooter.visibility = if (compact) View.VISIBLE else View.GONE
                ibEslMoveTag.visibility = if (row.showMoveAction) View.VISIBLE else View.GONE
                updateMoveTagConstraints(compact)
                prepareDetailRows(row.tagViewInfo.tagInfo, row.groupName)
                if (compact) {
                    eslTagDetails.visibility = View.GONE
                } else {
                    toggleDetailsVisibility(row.tagViewInfo.isViewExpanded)
                }
            }
        }

        private fun updateMoveTagConstraints(compact: Boolean) {
            val params = _binding.ibEslMoveTag.layoutParams as ConstraintLayout.LayoutParams
            if (compact) {
                params.endToStart = ConstraintLayout.LayoutParams.UNSET
                params.endToEnd = ConstraintLayout.LayoutParams.PARENT_ID
                params.topToTop = ConstraintLayout.LayoutParams.UNSET
                params.bottomToBottom = ConstraintLayout.LayoutParams.UNSET
                params.topToBottom = _binding.eslDivider.id
            } else {
                params.endToEnd = ConstraintLayout.LayoutParams.UNSET
                params.endToStart = _binding.expandArrow.id
                params.topToBottom = ConstraintLayout.LayoutParams.UNSET
                params.topToTop = _binding.eslLightButton.id
                params.bottomToBottom = _binding.eslLightButton.id
            }
            _binding.ibEslMoveTag.layoutParams = params
        }

        private fun toggleDetailsVisibility(shouldShowDetails: Boolean) {
            _binding.apply {
                expandArrow.setState(shouldShowDetails)
                eslTagDetails.visibility = if (shouldShowDetails) View.VISIBLE else View.GONE
            }
        }

        private fun prepareDetailRows(
            tagInfo: TagInfo,
            groupName: String,
        ) {
            val context = itemView.context
            _binding.eslTagDetails.apply {
                removeAllViews()
                addDetail(context.getString(R.string.esl_tag_max_image_index), tagInfo.maxImageIndex.toString())
                addDetail(context.getString(R.string.esl_tag_displays_count), tagInfo.displayScreensNumber.toString())
                addDetail(context.getString(R.string.esl_tag_group), groupName)
                addDetail(context.getString(R.string.esl_tag_sensors_data), buildSensorInfo(tagInfo.sensorInfo))
            }
        }

        private fun LinearLayout.addDetail(
            title: String,
            value: String,
        ) {
            addView(DetailsRow(context, title, value).binding.root)
        }

        private fun buildSensorInfo(sensorData: List<Int>): String {
            if (sensorData.isEmpty()) return itemView.context.getString(R.string.esl_unknown_sensor)
            return buildString {
                sensorData.forEachIndexed { index, data ->
                    val hex = data.toString(16).uppercase().padStart(SENSOR_HEX_LEN, '0')
                    append("0x")
                    append(hex)
                    append(" - ")
                    append(describeSensor(data))
                    if (index != sensorData.lastIndex) append("\n")
                }
            }
        }

        private fun describeSensor(data: Int): String {
            val context = itemView.context
            return when (data and 0xFFFF) {
                TEMPERATURE_SENSOR_PRESENT -> context.getString(R.string.esl_sensor_temperature)
                VOLTAGE_SENSOR_PRESENT -> context.getString(R.string.esl_sensor_input_voltage)
                else -> context.getString(R.string.esl_unknown_sensor)
            }
        }
    }

    companion object {
        private const val VIEW_TYPE_HEADER = 0
        private const val VIEW_TYPE_TAG = 1
        private const val VOLTAGE_SENSOR_PRESENT = 0x0054
        private const val TEMPERATURE_SENSOR_PRESENT = 0x0059
        private const val SENSOR_HEX_LEN = 4
    }
}
