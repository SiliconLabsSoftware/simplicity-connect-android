package com.siliconlabs.bledemo.features.reliability_test.ble

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Interruptible replacement for `Thread.sleep` in the stress engine worker.
 * [trigger] wakes any thread blocked in [sleep] immediately, so Stop does not have to
 * wait for a configured delay or connection duration to elapse.
 */
class StopSignal {
    @Volatile private var latch = CountDownLatch(1)

    /** Re-arms the signal for a new run. */
    fun reset() {
        latch = CountDownLatch(1)
    }

    /** Wakes current and future [sleep] calls until the next [reset]. */
    fun trigger() {
        latch.countDown()
    }

    val isTriggered: Boolean get() = latch.count == 0L

    /**
     * Waits up to [ms] milliseconds.
     * @return true if the full duration elapsed, false if [trigger] cut it short.
     */
    fun sleep(ms: Long): Boolean {
        if (ms <= 0L) return !isTriggered
        return !latch.await(ms, TimeUnit.MILLISECONDS)
    }
}
