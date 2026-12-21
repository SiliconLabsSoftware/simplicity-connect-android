package com.siliconlabs.bledemo.features.reliability_test

import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.MenuProvider
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.databinding.FragmentReliabilityTestBinding
import com.siliconlabs.bledemo.features.activity_log.host.ActivityLogCoordinator
import com.siliconlabs.bledemo.features.activity_log.host.ActivityLogHost
import com.siliconlabs.bledemo.features.activity_log.ui.LogFragment
import com.siliconlabs.bledemo.features.reliability_test.ui.AppScreen
import com.siliconlabs.bledemo.features.reliability_test.ui.StressTestApp
import com.siliconlabs.bledemo.features.reliability_test.ui.StressTestViewModel
import com.siliconlabs.bledemo.home_screen.activities.MainActivity
import com.siliconlabs.bledemo.home_screen.fragments.TestFragment
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Hosts the Reliability (BLE stress) test Compose UI under the Test tab,
 * plus live Activity Log overlay (same pattern as ESL Demo).
 *
 * ViewModel is activity-scoped so leaving via bottom navigation and returning keeps the
 * in-progress / finished GATT reliability session (screen, progress, engine).
 */
@AndroidEntryPoint
class ReliabilityTestFragment :
    Fragment(),
    ActivityLogHost {
    private val stressTestViewModel: StressTestViewModel by activityViewModels()

    @Inject lateinit var activityLogCoordinator: ActivityLogCoordinator

    private var binding: FragmentReliabilityTestBinding? = null
    private var isLogVisible = false

    /** True while Configuration / Test Run has hidden Test tabs + bottom nav. */
    private var immersiveChromeHidden = false

    /**
     * Handles system / LogFragment toolbar back while the live log is open.
     * Re-registered on show so it runs before FragmentManager's back-stack callback
     * (otherwise the log is popped and Compose stays GONE → empty screen).
     */
    private val logBackCallback =
        object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                hideActivityLog()
            }
        }

    /** Safety net when LogFragment is popped without going through [hideActivityLog]. */
    private val backStackListener =
        FragmentManager.OnBackStackChangedListener {
            syncUiAfterLogBackStackChange()
        }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val viewBinding = FragmentReliabilityTestBinding.inflate(inflater, container, false)
        binding = viewBinding
        val composeView =
            ComposeView(requireContext()).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
                setContent {
                    MaterialTheme {
                        StressTestApp(
                            vm = stressTestViewModel,
                            onShowActivityLog = { showActivityLog() },
                        )
                    }
                }
            }
        viewBinding.reliabilityComposeHost.addView(
            composeView,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        return viewBinding.root
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, logBackCallback)
        requireActivity().supportFragmentManager.addOnBackStackChangedListener(backStackListener)
        binding?.reliabilityLogBack?.setOnClickListener { hideActivityLog() }

        // RESUMED = only while this ViewPager page is primary (avoids duplicate help with IOP).
        requireActivity().addMenuProvider(
            object : MenuProvider {
                override fun onCreateMenu(
                    menu: Menu,
                    menuInflater: MenuInflater,
                ) {
                    menuInflater.inflate(R.menu.menu_test_fragment, menu)
                }

                override fun onMenuItemSelected(menuItem: MenuItem): Boolean =
                    when (menuItem.itemId) {
                        R.id.info_dialog -> {
                            AlertDialog
                                .Builder(requireContext())
                                .setTitle(R.string.reliability_test_help_title)
                                .setMessage(R.string.reliability_test_help_message)
                                .setPositiveButton(android.R.string.ok, null)
                                .show()
                            true
                        }

                        else -> {
                            false
                        }
                    }
            },
            viewLifecycleOwner,
            Lifecycle.State.RESUMED,
        )

        // Hide IOP|Reliability tabs + bottom nav on Configuration and GATT Reliability Test.
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                stressTestViewModel.state
                    .map {
                        it.screen == AppScreen.CONFIGURATION ||
                            it.screen == AppScreen.TEST_RUN
                    }.distinctUntilChanged()
                    .collect { hideChrome ->
                        setImmersiveChromeHidden(hideChrome)
                    }
            }
        }
    }

    override fun onDestroyView() {
        requireActivity().supportFragmentManager.removeOnBackStackChangedListener(backStackListener)
        if (isLogVisible || findLiveLogFragment() != null) {
            hideActivityLog()
        }
        setImmersiveChromeHidden(false)
        restoreComposeUi()
        binding = null
        super.onDestroyView()
    }

    private fun setImmersiveChromeHidden(hidden: Boolean) {
        immersiveChromeHidden = hidden
        (parentFragment as? TestFragment)?.setTestTabStripVisible(!hidden)
        (activity as? MainActivity)?.toggleMainNavigation(isOn = !hidden)
    }

    override fun onResume() {
        super.onResume()
        val screen = stressTestViewModel.state.value.screen
        setImmersiveChromeHidden(
            screen == AppScreen.CONFIGURATION || screen == AppScreen.TEST_RUN,
        )
    }

    private fun showActivityLog() {
        val activity = activity as? FragmentActivity ?: return
        val viewBinding = binding ?: return
        val logKey = stressTestViewModel.liveActivityLogKey() ?: return
        activityLogCoordinator.showLogFragment(
            activity = activity,
            containerId = R.id.reliability_log_fragment_host,
            containerView = viewBinding.reliabilityLogFragmentContainer,
            deviceAddress = logKey,
            host = this,
        )
    }

    private fun hideActivityLog() {
        val activity = activity as? FragmentActivity ?: return
        val viewBinding = binding
        if (viewBinding != null) {
            activityLogCoordinator.hideLogFragment(
                activity = activity,
                containerView = viewBinding.reliabilityLogFragmentContainer,
                host = this,
            )
        } else {
            // View already torn down — still remove the log fragment from the activity FM.
            activity.supportFragmentManager
                .findFragmentByTag(ActivityLogCoordinator.LOG_FRAGMENT_TAG)
                ?.let { fragment ->
                    activity.supportFragmentManager
                        .beginTransaction()
                        .remove(fragment)
                        .commitNowAllowingStateLoss()
                }
            restoreComposeUi()
        }
    }

    override fun onLogFragmentShown() {
        isLogVisible = true
        binding?.reliabilityComposeHost?.visibility = View.GONE
        binding?.reliabilityLogFragmentContainer?.visibility = View.VISIBLE
        // Re-add so this callback is invoked before FragmentManager's back-stack pop.
        logBackCallback.remove()
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, logBackCallback)
        logBackCallback.isEnabled = true
        findLiveLogFragment()?.refreshConnectionState()
    }

    override fun onLogFragmentHidden() {
        restoreComposeUi()
    }

    private fun syncUiAfterLogBackStackChange() {
        if (binding == null) return
        val logStillPresent = findLiveLogFragment() != null
        if (!logStillPresent &&
            (isLogVisible || binding?.reliabilityComposeHost?.visibility != View.VISIBLE)
        ) {
            restoreComposeUi()
        }
    }

    private fun restoreComposeUi() {
        isLogVisible = false
        logBackCallback.isEnabled = false
        binding?.reliabilityLogFragmentContainer?.visibility = View.GONE
        binding?.reliabilityComposeHost?.visibility = View.VISIBLE
    }

    private fun findLiveLogFragment(): LogFragment? =
        activity
            ?.supportFragmentManager
            ?.findFragmentByTag(ActivityLogCoordinator.LOG_FRAGMENT_TAG) as? LogFragment

    override fun getLiveLogDeviceAddress(): String? = stressTestViewModel.liveActivityLogKey()

    override fun isLogHostDeviceConnected(): Boolean {
        // Stress test connects/disconnects repeatedly; suppress disconnect UX.
        return true
    }

    override fun suppressDisconnectedPrompt(): Boolean = true

    override fun onLiveActivityLogCleared() {
        stressTestViewModel.onLiveActivityLogCleared()
        findLiveLogFragment()?.refreshConnectionState()
    }
}
