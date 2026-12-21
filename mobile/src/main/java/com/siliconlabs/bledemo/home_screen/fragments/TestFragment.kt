package com.siliconlabs.bledemo.home_screen.fragments

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import by.kirich1409.viewbindingdelegate.viewBinding
import com.google.android.material.tabs.TabLayoutMediator
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.databinding.FragmentTestBinding
import com.siliconlabs.bledemo.features.reliability_test.ReliabilityTestFragment
import com.siliconlabs.bledemo.features.reliability_test.ui.StressTestViewModel
import dagger.hilt.android.AndroidEntryPoint

/**
 * Home "Test" tab host: IOP (existing) | Reliability Test.
 *
 * Restores the Reliability sub-tab when returning from other bottom-nav destinations
 * if a GATT reliability session (running or completed) is still held in the
 * activity-scoped [StressTestViewModel].
 */
@AndroidEntryPoint
class TestFragment : Fragment() {
    private val binding by viewBinding(FragmentTestBinding::bind)
    private val reliabilityViewModel: StressTestViewModel by activityViewModels()

    private val pageChangeCallback =
        object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                reliabilityViewModel.setTestPagerIndex(position)
            }
        }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.fragment_test, container, false)

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        activity?.title = getString(R.string.main_navigation_test_title)

        binding.testViewPager2.adapter = TestPagerAdapter()
        // Tabs switch only via TabLayout click — disable swipe between IOP / Reliability.
        binding.testViewPager2.isUserInputEnabled = false
        TabLayoutMediator(binding.testTabLayout, binding.testViewPager2) { tab, position ->
            tab.text =
                when (position) {
                    0 -> getString(R.string.tab_iop_test)
                    1 -> getString(R.string.tab_reliability_test)
                    else -> null
                }
        }.attach()

        binding.testViewPager2.registerOnPageChangeCallback(pageChangeCallback)
        // After attach, restore Reliability (or last tab) so completed/running session UI
        // is visible when re-entering Test from another bottom-nav item.
        binding.testViewPager2.post {
            if (!isAdded) return@post
            binding.testViewPager2.setCurrentItem(
                reliabilityViewModel.preferredTestPagerIndex(),
                false,
            )
        }
    }

    override fun onDestroyView() {
        binding.testViewPager2.unregisterOnPageChangeCallback(pageChangeCallback)
        super.onDestroyView()
    }

    override fun onResume() {
        super.onResume()
        setStatusBarToolbarSeparatorVisible(false)
        // Nav may recreate this fragment; re-assert Reliability tab for an active session.
        binding.testViewPager2.post {
            if (!isAdded) return@post
            val preferred = reliabilityViewModel.preferredTestPagerIndex()
            if (binding.testViewPager2.currentItem != preferred) {
                binding.testViewPager2.setCurrentItem(preferred, false)
            }
        }
    }

    override fun onPause() {
        setStatusBarToolbarSeparatorVisible(true)
        super.onPause()
    }

    private fun setStatusBarToolbarSeparatorVisible(visible: Boolean) {
        activity?.findViewById<View>(R.id.statusBarToolbarSeparator)?.visibility =
            if (visible) View.VISIBLE else View.GONE
    }

    /**
     * Shows/hides the IOP | Reliability tab strip. Used when Reliability Configuration
     * is open so that screen can go immersive without leaving the Test host.
     */
    fun setTestTabStripVisible(visible: Boolean) {
        if (!isAdded || view == null) return
        binding.testTabStripContainer.visibility = if (visible) View.VISIBLE else View.GONE
    }

    private inner class TestPagerAdapter : FragmentStateAdapter(this) {
        override fun getItemCount() = 2

        override fun createFragment(position: Int): Fragment =
            when (position) {
                0 -> IopTestLandingFragment()
                1 -> ReliabilityTestFragment()
                else -> IopTestLandingFragment()
            }
    }
}
