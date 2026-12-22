package com.siliconlabs.bledemo.features.activity_log.ui

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.databinding.DialogInfoOkCancelBinding
import com.siliconlabs.bledemo.features.activity_log.data.CbapLogBucket
import com.siliconlabs.bledemo.features.activity_log.data.RangeTestLogBucket
import com.siliconlabs.bledemo.features.activity_log.data.model.ActivityLogMode
import com.siliconlabs.bledemo.home_screen.activities.MainActivity
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

@AndroidEntryPoint
class ActivityLogDetailFragment : Fragment() {
    private val viewModel: ActivityLogDetailViewModel by viewModels()
    private var selectedRangeTestBucket = RangeTestLogBucket.TX
    private var selectedCbapBucket = CbapLogBucket.CENTRAL
    private var dualBucketTabsConfigured = false
    private var activeDualBucketType: DualBucketDemoType? = null

    private var tvArchivedLogFirstTab: TextView? = null
    private var tvArchivedLogSecondTab: TextView? = null
    private var archivedLogBucketTabsStrip: View? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View? = inflater.inflate(R.layout.fragment_activity_log_detail, container, false)

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        val sessionId = requireArguments().getString(ARG_SESSION_ID) ?: return

        archivedLogBucketTabsStrip = view.findViewById(R.id.archived_log_bucket_tabs_strip)
        tvArchivedLogFirstTab = view.findViewById(R.id.tv_archived_log_tx_tab)
        tvArchivedLogSecondTab = view.findViewById(R.id.tv_archived_log_rx_tab)

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.activeBrowserDeviceAddress.collect { deviceAddress ->
                    if (deviceAddress == null) return@collect
                    activeDualBucketType = null
                    archivedLogBucketTabsStrip?.isVisible = false
                    showLogDetailFragment(
                        LogFragment.newInstance(
                            ActivityLogMode.LIVE,
                            deviceAddress = deviceAddress,
                        ),
                    )
                }
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.dualBucketDemoType.collect { demoType ->
                    if (viewModel.activeBrowserDeviceAddress.value != null) return@collect
                    activeDualBucketType = demoType
                    archivedLogBucketTabsStrip?.isVisible = demoType != null
                    if (demoType != null) {
                        configureDualBucketTabLabels(demoType)
                        if (!dualBucketTabsConfigured) {
                            setupDualBucketTabListeners(demoType)
                            dualBucketTabsConfigured = true
                        }
                        if (childFragmentManager.findFragmentByTag(ARCHIVED_LOG_FRAGMENT_TAG) == null) {
                            showArchivedDualBucket(demoType)
                        }
                    } else if (childFragmentManager.findFragmentByTag(ARCHIVED_LOG_FRAGMENT_TAG) == null) {
                        showLogDetailFragment(
                            LogFragment.newInstance(
                                ActivityLogMode.ARCHIVED,
                                sessionId = sessionId,
                            ),
                        )
                    }
                }
            }
        }

        updateToolbarTitle()

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.sessionTitle.collect { title ->
                    updateToolbarTitle(title)
                }
            }
        }
    }

    private fun configureDualBucketTabLabels(demoType: DualBucketDemoType) {
        when (demoType) {
            DualBucketDemoType.RANGE_TEST -> {
                tvArchivedLogFirstTab?.setText(R.string.activity_log_range_test_tab_tx)
                tvArchivedLogSecondTab?.setText(R.string.activity_log_range_test_tab_rx)
            }

            DualBucketDemoType.CBAP -> {
                tvArchivedLogFirstTab?.setText(R.string.activity_log_cbap_tab_central)
                tvArchivedLogSecondTab?.setText(R.string.activity_log_cbap_tab_peripheral)
            }
        }
    }

    private fun setupDualBucketTabListeners(demoType: DualBucketDemoType) {
        tvArchivedLogFirstTab?.setOnClickListener {
            when (activeDualBucketType ?: demoType) {
                DualBucketDemoType.RANGE_TEST -> {
                    selectArchivedRangeTestBucket(RangeTestLogBucket.TX, tvArchivedLogFirstTab)
                }

                DualBucketDemoType.CBAP -> {
                    selectArchivedCbapBucket(CbapLogBucket.CENTRAL, tvArchivedLogFirstTab)
                }
            }
        }
        tvArchivedLogSecondTab?.setOnClickListener {
            when (activeDualBucketType ?: demoType) {
                DualBucketDemoType.RANGE_TEST -> {
                    selectArchivedRangeTestBucket(RangeTestLogBucket.RX, tvArchivedLogSecondTab)
                }

                DualBucketDemoType.CBAP -> {
                    selectArchivedCbapBucket(CbapLogBucket.PERIPHERAL, tvArchivedLogSecondTab)
                }
            }
        }
        when (demoType) {
            DualBucketDemoType.RANGE_TEST -> {
                selectArchivedRangeTestBucket(selectedRangeTestBucket, firstTabForDemoType(demoType))
            }

            DualBucketDemoType.CBAP -> {
                selectArchivedCbapBucket(selectedCbapBucket, firstTabForDemoType(demoType))
            }
        }
    }

    private fun showArchivedDualBucket(demoType: DualBucketDemoType) {
        when (demoType) {
            DualBucketDemoType.RANGE_TEST -> showArchivedRangeTestBucket(selectedRangeTestBucket)
            DualBucketDemoType.CBAP -> showArchivedCbapBucket(selectedCbapBucket)
        }
    }

    private fun showLogDetailFragment(fragment: LogFragment) {
        childFragmentManager
            .beginTransaction()
            .replace(R.id.log_detail_container, fragment, ARCHIVED_LOG_FRAGMENT_TAG)
            .commit()
    }

    private fun selectArchivedRangeTestBucket(
        bucket: RangeTestLogBucket,
        selectedTab: TextView?,
    ) {
        selectedRangeTestBucket = bucket
        setTabUnselected(tvArchivedLogFirstTab)
        setTabUnselected(tvArchivedLogSecondTab)
        setTabSelected(selectedTab)
        showArchivedRangeTestBucket(bucket)
    }

    private fun selectArchivedCbapBucket(
        bucket: CbapLogBucket,
        selectedTab: TextView?,
    ) {
        selectedCbapBucket = bucket
        setTabUnselected(tvArchivedLogFirstTab)
        setTabUnselected(tvArchivedLogSecondTab)
        setTabSelected(selectedTab)
        showArchivedCbapBucket(bucket)
    }

    private fun showArchivedRangeTestBucket(bucket: RangeTestLogBucket) {
        val sessionId = requireArguments().getString(ARG_SESSION_ID) ?: return
        childFragmentManager
            .beginTransaction()
            .replace(
                R.id.log_detail_container,
                LogFragment.newArchivedRangeTestInstance(sessionId, bucket),
                ARCHIVED_LOG_FRAGMENT_TAG,
            ).commit()
    }

    private fun showArchivedCbapBucket(bucket: CbapLogBucket) {
        val sessionId = requireArguments().getString(ARG_SESSION_ID) ?: return
        childFragmentManager
            .beginTransaction()
            .replace(
                R.id.log_detail_container,
                LogFragment.newArchivedCbapInstance(sessionId, bucket),
                ARCHIVED_LOG_FRAGMENT_TAG,
            ).commit()
    }

    private fun firstTabForDemoType(demoType: DualBucketDemoType): TextView? =
        when (demoType) {
            DualBucketDemoType.RANGE_TEST -> {
                if (selectedRangeTestBucket == RangeTestLogBucket.RX) {
                    tvArchivedLogSecondTab
                } else {
                    tvArchivedLogFirstTab
                }
            }

            DualBucketDemoType.CBAP -> {
                if (selectedCbapBucket == CbapLogBucket.PERIPHERAL) {
                    tvArchivedLogSecondTab
                } else {
                    tvArchivedLogFirstTab
                }
            }
        }

    private fun setTabSelected(textView: TextView?) {
        textView?.setBackgroundResource(R.drawable.range_test_tab_selected)
        textView?.setTextColor(ContextCompat.getColor(requireContext(), R.color.silabs_primary_text))
        textView?.typeface = ResourcesCompat.getFont(requireContext(), R.font.stolzl_regular)
            ?: Typeface.DEFAULT
    }

    private fun setTabUnselected(textView: TextView?) {
        textView?.background = null
        textView?.setTextColor(ContextCompat.getColor(requireContext(), R.color.silabs_primary_text))
        textView?.typeface = ResourcesCompat.getFont(requireContext(), R.font.stolzl_regular)
            ?: Typeface.DEFAULT
    }

    override fun onResume() {
        super.onResume()
        (activity as? MainActivity)?.toggleMainNavigation(false)
        viewModel.loadSessionTitle()
        view?.post { updateToolbarTitle() }
    }

    private fun updateToolbarTitle(title: String? = viewModel.sessionTitle.value) {
        val displayTitle = currentToolbarTitle(title)
        activity?.title = displayTitle
        (activity as? AppCompatActivity)?.supportActionBar?.title = displayTitle
    }

    private fun currentToolbarTitle(title: String? = viewModel.sessionTitle.value): String =
        title?.takeIf { it.isNotBlank() }
            ?: arguments?.getString(ARG_SESSION_TITLE)?.takeIf { it.isNotBlank() }
            ?: getString(R.string.activity_log)

    fun showDeleteConfirmationDialog() {
        val binding = DialogInfoOkCancelBinding.inflate(layoutInflater)
        binding.tvDialogTitle.setText(R.string.activity_log_delete_title)
        binding.tvDialogContent.text =
            getString(
                R.string.activity_log_delete_message,
                currentToolbarTitle(),
            )
        binding.cbDontShowAgain.visibility = View.GONE
        binding.btnCancel.setText(R.string.cancel)
        binding.btnOk.setText(R.string.activity_log_delete_confirm)

        val dialog =
            AlertDialog
                .Builder(requireContext())
                .setView(binding.root)
                .create()

        binding.btnCancel.setOnClickListener { dialog.dismiss() }
        binding.btnOk.setOnClickListener {
            (childFragmentManager.findFragmentByTag(ARCHIVED_LOG_FRAGMENT_TAG) as? LogFragment)
                ?.clearArchivedLogs()
            dialog.dismiss()
        }

        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(
                (resources.displayMetrics.widthPixels * 0.85f).toInt(),
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            setDimAmount(0.55f)
        }
    }

    companion object {
        const val ARG_SESSION_ID = "sessionId"
        const val ARG_SESSION_TITLE = "sessionTitle"
        private const val ARCHIVED_LOG_FRAGMENT_TAG = "archived_activity_log_fragment"
    }
}
