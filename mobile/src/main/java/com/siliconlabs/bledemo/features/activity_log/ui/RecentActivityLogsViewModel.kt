package com.siliconlabs.bledemo.features.activity_log.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogMessageFormatter
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogRepository
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogSessionDisplay
import com.siliconlabs.bledemo.features.activity_log.data.BrowserActivityLogSessionManager
import com.siliconlabs.bledemo.features.activity_log.data.model.ActivityLogSessionSort
import com.siliconlabs.bledemo.features.activity_log.data.model.SessionIndexEntry
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import javax.inject.Inject

@HiltViewModel
class RecentActivityLogsViewModel
    @Inject
    constructor(
        private val repository: ActivityLogRepository,
        private val browserActivityLogSessionManager: BrowserActivityLogSessionManager,
        private val activityLogMessageFormatter: ActivityLogMessageFormatter,
        @ApplicationContext private val appContext: Context,
    ) : ViewModel() {
        private val _sessions = MutableStateFlow<List<SessionIndexEntry>>(emptyList())
        val sessions: StateFlow<List<SessionIndexEntry>> = _sessions.asStateFlow()

        private val _currentSort = MutableStateFlow(ActivityLogSessionSort.DATE_TIME)
        val currentSort: StateFlow<ActivityLogSessionSort> = _currentSort.asStateFlow()

        fun loadSessions() {
            viewModelScope.launch {
                val archived =
                    withContext(Dispatchers.IO) {
                        // Safety net if WorkManager was delayed: prune before showing the list.
                        repository.pruneArchivedSessionsOlderThan()
                        repository.listSessions()
                    }
                val list = browserActivityLogSessionManager.mergeWithActiveSessions(archived)
                _sessions.value = applySort(list)
            }
        }

        fun setSortOrder(sort: ActivityLogSessionSort) {
            if (_currentSort.value == sort) return
            _currentSort.value = sort
            _sessions.value = applySort(_sessions.value)
        }

        fun clearAllHistory() {
            viewModelScope.launch {
                withContext(Dispatchers.IO) { repository.clearAllArchivedSessions() }
                loadSessions()
            }
        }

        fun renameSession(
            sessionId: String,
            customName: String,
        ) {
            viewModelScope.launch {
                val currentSession = _sessions.value.firstOrNull { it.id == sessionId }
                val previousName = currentSession?.let { sessionDisplayName(it) }.orEmpty()
                val normalizedCustomName = ActivityLogSessionDisplay.normalizeCustomName(customName)
                val newName = resolveRenamedSessionDisplayName(currentSession, normalizedCustomName)
                val shouldLogRename = previousName.isNotBlank() && previousName != newName

                withContext(Dispatchers.IO) {
                    if (shouldLogRename) {
                        val renameEntry =
                            activityLogMessageFormatter.createBleBrowserSessionRenamedEntry(
                                previousName,
                                newName,
                            )
                        if (browserActivityLogSessionManager.isActiveSession(sessionId)) {
                            browserActivityLogSessionManager.getSessionById(sessionId)?.deviceAddress?.let { address ->
                                repository.addCentralRequestEntry(address, renameEntry)
                            }
                        } else {
                            repository.appendSessionEntry(sessionId, renameEntry)
                        }
                    }
                    if (browserActivityLogSessionManager.isActiveSession(sessionId)) {
                        browserActivityLogSessionManager.updateActiveSessionCustomName(sessionId, customName)
                    } else {
                        repository.updateSessionCustomName(sessionId, customName)
                    }
                }
                loadSessions()
            }
        }

        private fun resolveRenamedSessionDisplayName(
            session: SessionIndexEntry?,
            normalizedCustomName: String?,
        ): String {
            if (session == null) return normalizedCustomName.orEmpty()
            return if (ActivityLogSessionDisplay.isBleBrowserDemo(session.demoType)) {
                ActivityLogSessionDisplay.displayBleBrowserName(
                    appContext,
                    normalizedCustomName,
                    session.deviceName,
                )
            } else {
                ActivityLogSessionDisplay.displayName(
                    normalizedCustomName,
                    session.demoType,
                    session.demoName,
                )
            }
        }

        private fun applySort(list: List<SessionIndexEntry>): List<SessionIndexEntry> =
            when (_currentSort.value) {
                ActivityLogSessionSort.NAME -> {
                    list.sortedWith(
                        compareBy<SessionIndexEntry> { sessionDisplayName(it).lowercase(Locale.getDefault()) }
                            .thenByDescending { it.endedAt },
                    )
                }

                ActivityLogSessionSort.DATE_TIME -> {
                    list.sortedByDescending { it.endedAt }
                }
            }

        private fun sessionDisplayName(session: SessionIndexEntry): String =
            if (ActivityLogSessionDisplay.isBleBrowserDemo(session.demoType)) {
                ActivityLogSessionDisplay.displayBleBrowserName(
                    appContext,
                    session.customName,
                    session.deviceName,
                )
            } else {
                ActivityLogSessionDisplay.displayName(session.customName, session.demoType, session.demoName)
            }
    }
