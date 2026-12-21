package com.siliconlabs.bledemo.features.activity_log.data

import android.content.Context
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.bluetooth.services.BluetoothService
import com.siliconlabs.bledemo.features.activity_log.data.model.SessionIndexEntry
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BrowserActivityLogSessionManager
    @Inject
    constructor(
        private val repository: ActivityLogRepository,
        @ApplicationContext private val context: Context,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private val activeSessionsByAddress = ConcurrentHashMap<String, BrowserActivityLogSession>()
        private val activeSessionsById = ConcurrentHashMap<String, BrowserActivityLogSession>()
        private val suppressDisconnectArchive = ConcurrentHashMap.newKeySet<String>()
        private val archivingAddresses = ConcurrentHashMap.newKeySet<String>()

        @Volatile
        private var bluetoothService: BluetoothService? = null

        private val disconnectListener =
            BluetoothService.GattDisconnectListener { address, status ->
                onGattDisconnected(address, formatDisconnectEndReason(status))
            }

        fun attachBluetoothService(service: BluetoothService?) {
            bluetoothService?.removeGattDisconnectListener(disconnectListener)
            bluetoothService = service
            service?.addGattDisconnectListener(disconnectListener)
        }

        fun startOrResumeSession(
            deviceAddress: String,
            deviceName: String,
            demoName: String,
        ): BrowserActivityLogSession {
            activeSessionsByAddress[deviceAddress]?.let { return it }

            val startedAt = System.currentTimeMillis()
            val session =
                BrowserActivityLogSession(
                    sessionId = UUID.randomUUID().toString(),
                    deviceAddress = deviceAddress,
                    deviceName = deviceName,
                    demoName = demoName,
                    startedAt = startedAt,
                )
            activeSessionsByAddress[deviceAddress] = session
            activeSessionsById[session.sessionId] = session

            repository.clearLiveLogs(deviceAddress)
            repository.addConnectedEntry(
                deviceAddress,
                startedAt + CONNECTED_LOG_OFFSET_MS,
                deviceName,
            )
            return session
        }

        fun recordDiscoverServices(deviceAddress: String) {
            if (!hasActiveSession(deviceAddress)) return
            if (repository.hasDiscoverServicesEntry(deviceAddress)) return
            repository.addDiscoverServicesEntry(deviceAddress, System.currentTimeMillis())
        }

        fun getSessionByAddress(deviceAddress: String?): BrowserActivityLogSession? {
            if (deviceAddress.isNullOrBlank()) return null
            return activeSessionsByAddress[deviceAddress]
        }

        fun getSessionById(sessionId: String?): BrowserActivityLogSession? {
            if (sessionId.isNullOrBlank()) return null
            return activeSessionsById[sessionId]
        }

        fun hasActiveSession(deviceAddress: String?): Boolean {
            if (deviceAddress.isNullOrBlank()) return false
            return activeSessionsByAddress.containsKey(deviceAddress)
        }

        fun isActiveSession(sessionId: String?): Boolean {
            if (sessionId.isNullOrBlank()) return false
            return activeSessionsById.containsKey(sessionId)
        }

        fun activeSessionCount(): Int = activeSessionsById.size

        suspend fun totalDisplaySessionCount(): Int = repository.sessionCount() + activeSessionCount()

        fun setSuppressDisconnectArchive(
            deviceAddress: String?,
            suppress: Boolean,
        ) {
            if (deviceAddress.isNullOrBlank()) return
            if (suppress) {
                suppressDisconnectArchive.add(deviceAddress)
            } else {
                suppressDisconnectArchive.remove(deviceAddress)
            }
        }

        fun mergeWithActiveSessions(archivedSessions: List<SessionIndexEntry>): List<SessionIndexEntry> {
            val activeEntries =
                activeSessionsById.values.map { session ->
                    SessionIndexEntry(
                        id = session.sessionId,
                        demoType = ActivityLogDemoTypes.BLE_BROWSER,
                        demoName = session.demoName,
                        deviceName = session.deviceName,
                        startedAt = session.startedAt,
                        endedAt = System.currentTimeMillis(),
                        endReason = "",
                        eventCount = repository.getLiveEntries(session.deviceAddress).size,
                        customName = session.customName,
                        isActive = true,
                    )
                }
            return (activeEntries + archivedSessions).sortedByDescending { it.endedAt }
        }

        fun updateActiveSessionCustomName(
            sessionId: String,
            customName: String,
        ) {
            val session = activeSessionsById[sessionId] ?: return
            session.customName = ActivityLogSessionDisplay.normalizeCustomName(customName)
        }

        fun archiveSession(
            deviceAddress: String,
            endReason: String,
        ) {
            if (!hasActiveSession(deviceAddress) || archivingAddresses.contains(deviceAddress)) return
            archivingAddresses.add(deviceAddress)

            scope.launch(Dispatchers.IO) {
                try {
                    val session = activeSessionsByAddress.remove(deviceAddress) ?: return@launch
                    activeSessionsById.remove(session.sessionId)
                    suppressDisconnectArchive.remove(deviceAddress)

                    repository.addBleBrowserDisconnectedEntry(deviceAddress)
                    repository.addBleBrowserSessionEndedEntry(
                        deviceAddress,
                        session.deviceName.ifBlank { session.demoName },
                    )

                    val archivedSession =
                        repository
                            .buildArchiveSession(
                                id = session.sessionId,
                                demoType = ActivityLogDemoTypes.BLE_BROWSER,
                                demoName = session.demoName,
                                deviceName = session.deviceName,
                                deviceAddress = deviceAddress,
                                startedAt = session.startedAt,
                                endedAt = System.currentTimeMillis(),
                                endReason = endReason,
                                lifecycleStopInfo = context.getString(R.string.activity_log_session_ended, endReason),
                            ).copy(customName = session.customName)
                    repository.archiveSession(archivedSession)
                    repository.clearLiveLogs(deviceAddress)
                } finally {
                    archivingAddresses.remove(deviceAddress)
                }
            }
        }

        private fun onGattDisconnected(
            deviceAddress: String,
            endReason: String,
        ) {
            if (!hasActiveSession(deviceAddress)) return
            if (suppressDisconnectArchive.contains(deviceAddress)) return
            archiveSession(deviceAddress, endReason)
        }

        companion object {
            private const val CONNECTED_LOG_OFFSET_MS = 10L

            fun formatDisconnectEndReason(status: Int): String = "disconnect_status_$status"
        }
    }
