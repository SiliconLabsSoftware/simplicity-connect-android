package com.siliconlabs.bledemo.features.demo.matter_demo.utils

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Shared reachability check for the Matter control demos.
 *
 * A device pointer is not proof of reachability: the controller hands back its cached CASE session
 * without sending any traffic, so a device that lost power still looks connected. Reachability is
 * therefore confirmed with a real attribute read.
 */
object MatterDeviceReachability {
    const val CONFIRMATION_FAILURES = 2
    const val MONITOR_INTERVAL_MS = 5_000L

    private const val TAG = "MatterReachability"

    suspend fun isReachable(
        context: Context,
        nodeId: Long,
    ): Boolean =
        try {
            ChipClient.probeDeviceConnection(context.applicationContext, nodeId)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Timber.tag(TAG).w(error, "Reachability probe failed for nodeId $nodeId")
            false
        }
}

/**
 * Reports a control screen's device as offline once it stops answering.
 *
 * Every demo reaches the device differently (polled reads, subscriptions, or commands only), so
 * reachability is tracked with its own probe loop rather than relying on each screen's cluster
 * traffic. Demos that do have read callbacks can additionally feed them in through [recordSuccess]
 * and [recordFailure] for faster detection. A probe must fail [MatterDeviceReachability
 * .CONFIRMATION_FAILURES] times in a row before [onOffline] is invoked, which keeps a momentary
 * network hiccup from closing a screen that is still usable. [onOffline] runs at most once, on the
 * main thread.
 */
class MatterOfflineWatcher(
    private val scope: CoroutineScope,
    context: Context,
    private val nodeId: Long,
    private val isActive: () -> Boolean,
    private val onOffline: () -> Unit,
) {
    private val appContext = context.applicationContext
    private val offlineReported = AtomicBoolean(false)
    private val failures = AtomicInteger(0)
    private var monitorJob: Job? = null
    private var verifyJob: Job? = null

    /** Starts the periodic reachability probe. Safe to call more than once. */
    fun start(intervalMs: Long = MatterDeviceReachability.MONITOR_INTERVAL_MS) {
        if (monitorJob?.isActive == true) return
        monitorJob =
            scope.launch(Dispatchers.IO) {
                while (coroutineContext.isActive && !offlineReported.get()) {
                    delay(intervalMs)
                    if (!isActive()) continue
                    if (MatterDeviceReachability.isReachable(appContext, nodeId)) {
                        failures.set(0)
                    } else if (failures.incrementAndGet() >= MatterDeviceReachability.CONFIRMATION_FAILURES) {
                        reportOffline()
                        return@launch
                    }
                }
            }
    }

    fun recordSuccess() {
        failures.set(0)
    }

    /** Safe to call from Matter callback threads. */
    fun recordFailure() {
        if (offlineReported.get() || verifyJob?.isActive == true) return
        if (failures.incrementAndGet() < MatterDeviceReachability.CONFIRMATION_FAILURES) return
        verifyJob =
            scope.launch(Dispatchers.IO) {
                if (MatterDeviceReachability.isReachable(appContext, nodeId)) {
                    failures.set(0)
                } else {
                    reportOffline()
                }
            }
    }

    fun cancel() {
        monitorJob?.cancel()
        monitorJob = null
        verifyJob?.cancel()
        verifyJob = null
    }

    private suspend fun reportOffline() {
        if (!isActive() || !offlineReported.compareAndSet(false, true)) return
        Timber.tag(TAG).w("Device $nodeId confirmed offline")
        withContext(Dispatchers.Main) {
            if (isActive()) {
                onOffline()
            }
        }
    }

    private companion object {
        private const val TAG = "MatterOfflineWatcher"
    }
}
