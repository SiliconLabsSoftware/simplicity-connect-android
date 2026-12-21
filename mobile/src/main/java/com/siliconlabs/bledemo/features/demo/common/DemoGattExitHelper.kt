package com.siliconlabs.bledemo.features.demo.common

import android.bluetooth.BluetoothGatt
import com.siliconlabs.bledemo.bluetooth.services.BluetoothService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Shared GATT teardown / toolbar-back exit helper for BLE demo activities.
 *
 * Flow for user back:
 * 1. [beginUserExit] disables demo notifications (via [Host.prepareForDisconnect]), disconnects,
 *    and waits for [onConnectionDisconnected] (or a timeout).
 * 2. Host archives + navigates via [Host.exitToDemosAfterDisconnect].
 * 3. [releaseGatt] closes the local client so the peripheral can advertise again.
 *
 * Does not change [BluetoothService] internals — only uses public disconnect/unregister APIs
 * plus an Activity-held [BluetoothGatt] close.
 */
class DemoGattExitHelper(
    private val scope: CoroutineScope,
    private val host: Host,
) {
    interface Host {
        fun isExitingOrFinishing(): Boolean

        fun bluetoothService(): BluetoothService?

        fun connectionAddress(): String?

        fun gatt(): BluetoothGatt?

        fun clearGatt()

        /** Optional: turn off notifications/indications before disconnect. */
        fun prepareForDisconnect(gatt: BluetoothGatt) {}

        fun exitToDemosAfterDisconnect()

        fun runOnUiThread(action: () -> Unit)
    }

    @Volatile
    var isPendingExitAfterDisconnect: Boolean = false
        private set

    fun reset() {
        isPendingExitAfterDisconnect = false
    }

    /**
     * Starts user-initiated exit (toolbar / system back).
     * @param sessionArchived if true, only release GATT and invoke [onSessionAlreadyArchived].
     */
    fun beginUserExit(
        sessionArchived: Boolean,
        onSessionAlreadyArchived: () -> Unit,
    ) {
        if (host.isExitingOrFinishing()) return
        if (sessionArchived) {
            releaseGatt()
            onSessionAlreadyArchived()
            return
        }
        isPendingExitAfterDisconnect = true
        releaseGatt(disconnectOnly = true)
        scope.launch {
            delay(DISCONNECT_TIMEOUT_MS)
            if (!isPendingExitAfterDisconnect || host.isExitingOrFinishing()) return@launch
            isPendingExitAfterDisconnect = false
            host.exitToDemosAfterDisconnect()
        }
    }

    /**
     * Call from the demo GATT [BluetoothGatt.STATE_DISCONNECTED] handler.
     * @return true if this was a pending user-exit and the host exit path was triggered.
     */
    fun onConnectionDisconnected(): Boolean {
        if (!isPendingExitAfterDisconnect) return false
        isPendingExitAfterDisconnect = false
        host.runOnUiThread {
            if (!host.isExitingOrFinishing()) host.exitToDemosAfterDisconnect()
        }
        return true
    }

    /**
     * @param disconnectOnly stop notifications + disconnect, keep callback registered for
     * STATE_DISCONNECTED. Otherwise unregister, disconnect, and [BluetoothGatt.close].
     */
    fun releaseGatt(disconnectOnly: Boolean = false) {
        val localGatt = host.gatt()
        localGatt?.let {
            try {
                host.prepareForDisconnect(it)
            } catch (_: Exception) {
                // Best-effort.
            }
        }
        val address = host.connectionAddress() ?: localGatt?.device?.address
        val service = host.bluetoothService()
        address?.let { service?.disconnectGatt(it) }
        try {
            localGatt?.disconnect()
        } catch (_: Exception) {
            // Best-effort.
        }
        if (disconnectOnly) return
        service?.unregisterGattCallback()
        host.clearGatt()
        try {
            localGatt?.close()
        } catch (_: Exception) {
            // May already be closed by the service callback.
        }
    }

    companion object {
        private const val DISCONNECT_TIMEOUT_MS = 2_000L
    }
}
