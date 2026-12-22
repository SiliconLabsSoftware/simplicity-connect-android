package com.siliconlabs.bledemo.features.demo.esl_demo.dialogs

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.os.bundleOf
import androidx.fragment.app.setFragmentResult
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.databinding.BottomSheetEslScheduleLedBinding
import com.google.android.material.R as MaterialR

/**
 * Schedule LED sheet: Now / Delay… / At time… / Reset LED
 * Delay/At time toggle based on live ping status (on↔off).
 * Supports tag (One-to-One) and group broadcast scopes.
 */
class EslScheduleLedBottomSheet : BottomSheetDialogFragment() {
    private var _binding: BottomSheetEslScheduleLedBinding? = null
    private val binding get() = _binding!!

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setStyle(STYLE_NORMAL, R.style.ThemeOverlay_App_BottomSheetDialog)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = BottomSheetEslScheduleLedBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        val scope = arguments?.getString(ARG_SCOPE) ?: SCOPE_TAG
        val tagIndex = arguments?.getInt(ARG_TAG_INDEX, -1) ?: -1
        if (scope == SCOPE_TAG && tagIndex < 0) {
            dismissAllowingStateLoss()
            return
        }

        binding.btnScheduleLedCancel.setOnClickListener { dismiss() }
        binding.btnScheduleLedNow.setOnClickListener {
            deliver(scope, tagIndex, ACTION_NOW)
        }
        binding.btnScheduleLedDelay.setOnClickListener {
            deliver(scope, tagIndex, ACTION_DELAY)
        }
        binding.btnScheduleLedAtTime.setOnClickListener {
            deliver(scope, tagIndex, ACTION_AT_TIME)
        }
        binding.btnScheduleLedReset.setOnClickListener {
            deliver(scope, tagIndex, ACTION_RESET)
        }

        dialog?.setOnShowListener {
            val bottomSheet = dialog?.findViewById<FrameLayout>(MaterialR.id.design_bottom_sheet)
            bottomSheet?.let { sheet ->
                val params = sheet.layoutParams
                if (params is ViewGroup.MarginLayoutParams) {
                    val margin = resources.getDimensionPixelSize(R.dimen.matter_16dp)
                    params.leftMargin = margin
                    params.rightMargin = margin
                    params.bottomMargin = margin
                    sheet.layoutParams = params
                }
            }
        }
    }

    private fun deliver(
        scope: String,
        tagIndex: Int,
        action: String,
    ) {
        setFragmentResult(
            REQUEST_KEY,
            bundleOf(
                RESULT_SCOPE to scope,
                RESULT_TAG_INDEX to tagIndex,
                RESULT_ACTION to action,
            ),
        )
        dismiss()
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    companion object {
        const val REQUEST_KEY = "esl_schedule_led"
        const val RESULT_TAG_INDEX = "tag_index"
        const val RESULT_SCOPE = "scope"
        const val RESULT_ACTION = "action"
        const val ACTION_NOW = "now"
        const val ACTION_DELAY = "delay"
        const val ACTION_AT_TIME = "at_time"
        const val ACTION_RESET = "reset"
        const val SCOPE_TAG = "tag"
        const val SCOPE_GROUP = "group"
        const val FRAGMENT_TAG = "esl_schedule_led_sheet"

        private const val ARG_TAG_INDEX = "tag_index"
        private const val ARG_SCOPE = "scope"

        fun newInstance(tagIndex: Int): EslScheduleLedBottomSheet =
            EslScheduleLedBottomSheet().apply {
                arguments =
                    bundleOf(
                        ARG_SCOPE to SCOPE_TAG,
                        ARG_TAG_INDEX to tagIndex,
                    )
            }

        fun newInstanceForGroup(): EslScheduleLedBottomSheet =
            EslScheduleLedBottomSheet().apply {
                arguments =
                    bundleOf(
                        ARG_SCOPE to SCOPE_GROUP,
                        ARG_TAG_INDEX to -1,
                    )
            }
    }
}
