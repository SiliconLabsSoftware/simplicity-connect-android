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
import com.siliconlabs.bledemo.databinding.BottomSheetEslMoveTagBinding
import com.siliconlabs.bledemo.features.demo.esl_demo.model.EslDemoGroupManager
import com.google.android.material.R as MaterialR

/**
 * iOS-style action sheet for moving one ESL tag to another fixed group.
 * Visual pattern matches [OvenRangeHoodBindingBottomSheetFragment].
 */
class EslMoveTagBottomSheet : BottomSheetDialogFragment() {
    private var _binding: BottomSheetEslMoveTagBinding? = null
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
        _binding = BottomSheetEslMoveTagBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        val tagIndex = arguments?.getInt(ARG_TAG_INDEX, -1) ?: -1
        val eslId = arguments?.getInt(ARG_ESL_ID, -1) ?: -1
        val currentGroupId = arguments?.getInt(ARG_CURRENT_GROUP_ID, -1) ?: -1
        if (tagIndex < 0 || eslId < 0) {
            dismissAllowingStateLoss()
            return
        }

        binding.tvMoveTagEslId.text = getString(R.string.esl_move_tag_esl_id, eslId)
        binding.btnMoveTagCancel.setOnClickListener { dismiss() }

        val destinations = EslDemoGroupManager().allGroups().filter { it.id != currentGroupId }
        if (destinations.isEmpty()) {
            dismissAllowingStateLoss()
            return
        }

        bindDestination(binding.btnMoveDestination0, destinations.getOrNull(0), tagIndex)
        val second = destinations.getOrNull(1)
        if (second == null) {
            binding.dividerMoveDestinations.visibility = View.GONE
            binding.btnMoveDestination1.visibility = View.GONE
        } else {
            bindDestination(binding.btnMoveDestination1, second, tagIndex)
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

    private fun bindDestination(
        button: AppCompatButton,
        group: EslDemoGroupManager.Group?,
        tagIndex: Int,
    ) {
        if (group == null) {
            button.visibility = View.GONE
            return
        }
        button.visibility = View.VISIBLE
        button.text = getString(R.string.esl_group_name, EslDemoGroupManager.displayOrdinal(group.id))
        button.setOnClickListener {
            setFragmentResult(
                REQUEST_KEY,
                bundleOf(
                    RESULT_TAG_INDEX to tagIndex,
                    RESULT_GROUP_ID to group.id,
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
        const val REQUEST_KEY = "esl_move_tag"
        const val RESULT_TAG_INDEX = "tag_index"
        const val RESULT_GROUP_ID = "group_id"
        const val FRAGMENT_TAG = "esl_move_tag_sheet"

        private const val ARG_TAG_INDEX = "tag_index"
        private const val ARG_ESL_ID = "esl_id"
        private const val ARG_CURRENT_GROUP_ID = "current_group_id"

        fun newInstance(
            tagIndex: Int,
            eslId: Int,
            currentGroupId: Int,
        ): EslMoveTagBottomSheet =
            EslMoveTagBottomSheet().apply {
                arguments =
                    bundleOf(
                        ARG_TAG_INDEX to tagIndex,
                        ARG_ESL_ID to eslId,
                        ARG_CURRENT_GROUP_ID to currentGroupId,
                    )
            }
    }
}
