package com.siliconlabs.bledemo.features.demo.esl_demo.dialogs

import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Toast
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.features.demo.esl_demo.model.EslTimedTime
import java.util.Calendar
import java.util.Locale

class EslDisplayImageDialog(
    imageArray: Array<Uri?>,
    callback: Callback,
    private val blankSlotAllowed: Boolean = true,
) : EslLoadedImagesDialog(imageArray, callback) {
    private enum class ScheduleMode { NOW, DELAY, AT_TIME }

    private var scheduleMode = ScheduleMode.NOW
    private var selectedDelaySeconds: Int = DEFAULT_DELAY_SECONDS
    private var selectedHour: Int = 0
    private var selectedMinute: Int = 0

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        setSingleCenteredButtonMode(singleCentered = true)
        binding.eslTimedDisplayContainer.visibility = View.VISIBLE
        initScheduleDefaults()
        setupScheduleUi()
        updateScheduleUi()
    }

    override fun getDialogTitle(): String = getString(R.string.dialog_display_image_title)

    override fun getDialogMessage(): String = getString(R.string.dialog_display_image_message)

    override fun getDialogNote(): String = getString(R.string.dialog_loaded_images_note)

    override fun getPositiveButtonText(): String = getString(R.string.dialog_btn_display)

    override fun onPositiveButtonClicked() {
        val slot = slotIndex ?: return
        when (scheduleMode) {
            ScheduleMode.NOW -> {
                super.onPositiveButtonClicked()
                callback.onDisplayButtonClicked(slot, time = null, delayMs = null)
            }

            ScheduleMode.DELAY -> {
                if (selectedDelaySeconds <= 0) {
                    Toast
                        .makeText(
                            requireContext(),
                            R.string.esl_display_select_delay,
                            Toast.LENGTH_SHORT,
                        ).show()
                    return
                }
                super.onPositiveButtonClicked()
                callback.onDisplayButtonClicked(
                    slot,
                    time = null,
                    delayMs = selectedDelaySeconds * 1000L,
                )
            }

            ScheduleMode.AT_TIME -> {
                val time =
                    String.format(
                        Locale.US,
                        "%02d:%02d:00",
                        selectedHour,
                        selectedMinute,
                    )
                val normalized = EslTimedTime.normalizeOrNull(time)
                if (normalized == null) {
                    Toast
                        .makeText(
                            requireContext(),
                            R.string.esl_timed_invalid_time,
                            Toast.LENGTH_SHORT,
                        ).show()
                    return
                }
                if (EslTimedTime.isLikelyTomorrow(normalized)) {
                    Toast
                        .makeText(
                            requireContext(),
                            R.string.esl_timed_tomorrow_warning,
                            Toast.LENGTH_LONG,
                        ).show()
                }
                super.onPositiveButtonClicked()
                callback.onDisplayButtonClicked(slot, time = normalized, delayMs = null)
            }
        }
    }

    override fun onSlotClicked(index: Int) {
        if (blankSlotAllowed || loadedImagesAdapter.isChosenSlotNotEmpty()) {
            super.onSlotClicked(index)
            binding.btnPositiveAction.isEnabled = true
            setSingleCenteredButtonMode(singleCentered = false)
        } else {
            binding.btnPositiveAction.isEnabled = false
            showMessage(R.string.no_image_to_display)
        }
    }

    private fun initScheduleDefaults() {
        val now = Calendar.getInstance()
        selectedHour = now.get(Calendar.HOUR_OF_DAY)
        selectedMinute = now.get(Calendar.MINUTE)
        selectedDelaySeconds = DEFAULT_DELAY_SECONDS
        binding.tvEslDisplayAtTime.text = formatAtTimeLabel()
    }

    private fun setupScheduleUi() {
        binding.eslDisplayScheduleToggle.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            scheduleMode =
                when (checkedId) {
                    R.id.btn_esl_display_schedule_delay -> ScheduleMode.DELAY
                    R.id.btn_esl_display_schedule_at_time -> ScheduleMode.AT_TIME
                    else -> ScheduleMode.NOW
                }
            updateScheduleUi()
        }

        binding.eslDisplayDelayChips.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            selectedDelaySeconds =
                when (checkedId) {
                    R.id.btn_esl_display_delay_5s -> 5
                    R.id.btn_esl_display_delay_10s -> 10
                    R.id.btn_esl_display_delay_30s -> 30
                    R.id.btn_esl_display_delay_1m -> 60
                    R.id.btn_esl_display_delay_5m -> 300
                    else -> DEFAULT_DELAY_SECONDS
                }
        }

        binding.tvEslDisplayAtTime.setOnClickListener { showAtTimePicker() }
    }

    private fun updateScheduleUi() {
        binding.eslDisplayDelayChips.visibility =
            if (scheduleMode == ScheduleMode.DELAY) View.VISIBLE else View.GONE
        binding.tvEslDisplayAtTime.visibility =
            if (scheduleMode == ScheduleMode.AT_TIME) View.VISIBLE else View.GONE
        binding.btnPositiveAction.text =
            when (scheduleMode) {
                ScheduleMode.NOW -> {
                    getString(R.string.dialog_btn_display)
                }

                ScheduleMode.DELAY, ScheduleMode.AT_TIME -> {
                    getString(R.string.dialog_btn_display_schedule)
                }
            }
    }

    private fun showAtTimePicker() {
        val picker =
            MaterialTimePicker
                .Builder()
                .setTimeFormat(TimeFormat.CLOCK_24H)
                .setHour(selectedHour)
                .setMinute(selectedMinute)
                .setTitleText(R.string.esl_schedule_time_title)
                .setPositiveButtonText(android.R.string.ok)
                .build()
        picker.addOnPositiveButtonClickListener {
            selectedHour = picker.hour
            selectedMinute = picker.minute
            binding.tvEslDisplayAtTime.text = formatAtTimeLabel()
        }
        picker.show(parentFragmentManager, ESL_DISPLAY_TIME_PICKER_TAG)
    }

    private fun formatAtTimeLabel(): String = String.format(Locale.US, "%02d:%02d", selectedHour, selectedMinute)

    companion object {
        private const val DEFAULT_DELAY_SECONDS = 10
        private const val ESL_DISPLAY_TIME_PICKER_TAG = "esl_display_time_picker"
    }
}
