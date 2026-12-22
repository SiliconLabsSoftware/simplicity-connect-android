package com.siliconlabs.bledemo.features.demo.esl_demo.dialogs

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.appcompat.widget.AppCompatButton
import androidx.core.os.bundleOf
import androidx.fragment.app.setFragmentResult
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.databinding.BottomSheetEslLedDelayBinding
import com.google.android.material.R as MaterialR

/**
 * Delay presets for relative LED on (`led on … --delay <ms>`).
 * Supports tag (One-to-One) and group broadcast scopes.
 */
class EslLedDelayBottomSheet : BottomSheetDialogFragment() {
    private var _binding: BottomSheetEslLedDelayBinding? = null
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
        _binding = BottomSheetEslLedDelayBinding.inflate(inflater, container, false)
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

        binding.btnLedDelayCancel.setOnClickListener { dismiss() }
        bindDuration(binding.btnLedDelay5s, scope, tagIndex, 5)
        bindDuration(binding.btnLedDelay10s, scope, tagIndex, 10)
        bindDuration(binding.btnLedDelay30s, scope, tagIndex, 30)
        bindDuration(binding.btnLedDelay1m, scope, tagIndex, 60)
        bindDuration(binding.btnLedDelay5m, scope, tagIndex, 300)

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

    private fun bindDuration(
        button: AppCompatButton,
        scope: String,
        tagIndex: Int,
        durationSeconds: Int,
    ) {
        button.setOnClickListener {
            setFragmentResult(
                REQUEST_KEY,
                bundleOf(
                    RESULT_SCOPE to scope,
                    RESULT_TAG_INDEX to tagIndex,
                    RESULT_DURATION_SECONDS to durationSeconds,
                ),
            )
            dismiss()
        }
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    companion object {
        const val REQUEST_KEY = "esl_led_delay"
        const val RESULT_TAG_INDEX = "tag_index"
        const val RESULT_SCOPE = "scope"
        const val RESULT_DURATION_SECONDS = "duration_seconds"
        const val SCOPE_TAG = "tag"
        const val SCOPE_GROUP = "group"
        const val FRAGMENT_TAG = "esl_led_delay_sheet"

        private const val ARG_TAG_INDEX = "tag_index"
        private const val ARG_SCOPE = "scope"

        fun newInstance(tagIndex: Int): EslLedDelayBottomSheet =
            EslLedDelayBottomSheet().apply {
                arguments =
                    bundleOf(
                        ARG_SCOPE to SCOPE_TAG,
                        ARG_TAG_INDEX to tagIndex,
                    )
            }

        fun newInstanceForGroup(): EslLedDelayBottomSheet =
            EslLedDelayBottomSheet().apply {
                arguments =
                    bundleOf(
                        ARG_SCOPE to SCOPE_GROUP,
                        ARG_TAG_INDEX to -1,
                    )
            }
    }
}
