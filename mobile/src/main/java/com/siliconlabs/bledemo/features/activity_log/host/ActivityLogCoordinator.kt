package com.siliconlabs.bledemo.features.activity_log.host

import android.view.View
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogRepository
import com.siliconlabs.bledemo.features.activity_log.data.BrowserActivityLogSessionManager
import com.siliconlabs.bledemo.features.activity_log.data.CbapLogBucket
import com.siliconlabs.bledemo.features.activity_log.data.RangeTestLogBucket
import com.siliconlabs.bledemo.features.activity_log.data.model.ActivityLogMode
import com.siliconlabs.bledemo.features.activity_log.data.model.ArchivedDemoSession
import com.siliconlabs.bledemo.features.activity_log.ui.LogFragment
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ActivityLogCoordinator
    @Inject
    constructor(
        private val repository: ActivityLogRepository,
        private val browserActivityLogSessionManager: BrowserActivityLogSessionManager,
    ) {
        fun showLogFragment(
            activity: FragmentActivity,
            containerId: Int,
            containerView: View,
            deviceAddress: String?,
            host: ActivityLogHost,
            tag: String = LOG_FRAGMENT_TAG,
        ) {
            if (activity.supportFragmentManager.findFragmentByTag(tag) != null) {
                containerView.visibility = View.VISIBLE
                host.onLogFragmentShown()
                return
            }
            activity.supportFragmentManager
                .beginTransaction()
                .add(
                    containerId,
                    LogFragment.newInstance(ActivityLogMode.LIVE, deviceAddress),
                    tag,
                ).addToBackStack(tag)
                .commit()
            containerView.visibility = View.VISIBLE
            host.onLogFragmentShown()
        }

        fun showRangeTestLogFragment(
            activity: FragmentActivity,
            containerId: Int,
            containerView: View,
            sessionId: String,
            bucket: RangeTestLogBucket,
            deviceAddresses: List<String>,
            host: ActivityLogHost,
            tag: String = LOG_FRAGMENT_TAG,
        ) {
            val existing = activity.supportFragmentManager.findFragmentByTag(tag) as? LogFragment
            if (existing != null) {
                existing.updateRangeTestBucket(bucket, deviceAddresses)
                containerView.visibility = View.VISIBLE
                host.onLogFragmentShown()
                return
            }
            activity.supportFragmentManager
                .beginTransaction()
                .add(
                    containerId,
                    LogFragment.newRangeTestInstance(sessionId, bucket, deviceAddresses),
                    tag,
                ).addToBackStack(tag)
                .commit()
            containerView.visibility = View.VISIBLE
            host.onLogFragmentShown()
        }

        fun showCbapLogFragment(
            activity: FragmentActivity,
            containerId: Int,
            containerView: View,
            sessionId: String,
            bucket: CbapLogBucket,
            host: ActivityLogHost,
            tag: String = LOG_FRAGMENT_TAG,
        ) {
            val existing = activity.supportFragmentManager.findFragmentByTag(tag) as? LogFragment
            if (existing != null) {
                existing.updateCbapBucket(bucket)
                containerView.visibility = View.VISIBLE
                host.onLogFragmentShown()
                return
            }
            activity.supportFragmentManager
                .beginTransaction()
                .add(
                    containerId,
                    LogFragment.newCbapInstance(sessionId, bucket),
                    tag,
                ).addToBackStack(tag)
                .commit()
            containerView.visibility = View.VISIBLE
            host.onLogFragmentShown()
        }

        fun showEslLogFragment(
            activity: FragmentActivity,
            containerId: Int,
            containerView: View,
            sessionId: String,
            host: ActivityLogHost,
            tag: String = LOG_FRAGMENT_TAG,
        ) {
            val existing = activity.supportFragmentManager.findFragmentByTag(tag) as? LogFragment
            if (existing != null) {
                existing.refreshEslEntries()
                containerView.visibility = View.VISIBLE
                host.onLogFragmentShown()
                return
            }
            activity.supportFragmentManager
                .beginTransaction()
                .add(
                    containerId,
                    LogFragment.newEslInstance(sessionId),
                    tag,
                ).addToBackStack(tag)
                .commit()
            containerView.visibility = View.VISIBLE
            host.onLogFragmentShown()
        }

        fun hideLogFragment(
            activity: FragmentActivity,
            containerView: View,
            host: ActivityLogHost,
            tag: String = LOG_FRAGMENT_TAG,
        ) {
            if (activity.supportFragmentManager.popBackStackImmediate(tag, FragmentManager.POP_BACK_STACK_INCLUSIVE)) {
                // back stack entry removed with fragment
            } else {
                activity.supportFragmentManager.findFragmentByTag(tag)?.let { fragment ->
                    activity.supportFragmentManager
                        .beginTransaction()
                        .remove(fragment)
                        .commitNowAllowingStateLoss()
                }
            }
            containerView.visibility = View.GONE
            host.onLogFragmentHidden()
        }

        suspend fun finalizeDemoSession(session: ArchivedDemoSession) {
            repository.archiveSession(session)
        }

        fun attachBluetoothService(service: com.siliconlabs.bledemo.bluetooth.services.BluetoothService?) {
            repository.attachBluetoothService(service)
            browserActivityLogSessionManager.attachBluetoothService(service)
        }

        companion object {
            const val LOG_FRAGMENT_TAG = "activity_log_fragment"
        }
    }
