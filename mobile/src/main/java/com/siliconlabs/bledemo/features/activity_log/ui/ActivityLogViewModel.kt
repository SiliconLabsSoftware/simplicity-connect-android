package com.siliconlabs.bledemo.features.activity_log.ui

import android.content.Context
import android.content.Intent
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogFileExporter
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogRepository
import com.siliconlabs.bledemo.features.activity_log.data.BrowserActivityLogSessionManager
import com.siliconlabs.bledemo.features.activity_log.data.CbapLogBucket
import com.siliconlabs.bledemo.features.activity_log.data.EslLogBucket
import com.siliconlabs.bledemo.features.activity_log.data.RangeTestLogBucket
import com.siliconlabs.bledemo.features.activity_log.data.model.ActivityLogEntry
import com.siliconlabs.bledemo.features.activity_log.data.model.ActivityLogMode
import com.siliconlabs.bledemo.features.scan.browser.services.ShareLogServices
import com.siliconlabs.bledemo.utils.CustomToastManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

data class ActivityLogUiState(
    val entries: List<ActivityLogEntry> = emptyList(),
    val isReadOnly: Boolean = false,
    val isConnected: Boolean = true,
    val autoScrollEnabled: Boolean = true,
    val isSharing: Boolean = false,
    val isExporting: Boolean = false,
    val usePaging: Boolean = false,
    val detailsVisible: Boolean = true,
)

@HiltViewModel
class ActivityLogViewModel
    @Inject
    constructor(
        savedStateHandle: SavedStateHandle,
        private val repository: ActivityLogRepository,
        private val browserActivityLogSessionManager: BrowserActivityLogSessionManager,
        @ApplicationContext private val appContext: Context,
    ) : ViewModel() {
        private val mode: ActivityLogMode =
            savedStateHandle
                .get<String>(LogFragment.ARG_MODE)
                ?.let { runCatching { ActivityLogMode.valueOf(it) }.getOrNull() }
                ?: ActivityLogMode.LIVE
        private val deviceAddress: String? = savedStateHandle.get<String>(LogFragment.ARG_DEVICE_ADDRESS)
        private val sessionId: String? = savedStateHandle.get<String>(LogFragment.ARG_SESSION_ID)
        private val rangeTestSessionId: String? = savedStateHandle.get<String>(LogFragment.ARG_RANGE_TEST_SESSION_ID)
        private var rangeTestBucket: RangeTestLogBucket? =
            RangeTestLogBucket.fromName(savedStateHandle.get<String>(LogFragment.ARG_RANGE_TEST_BUCKET))
        private var rangeTestAddresses: List<String> =
            savedStateHandle.get<Array<String>>(LogFragment.ARG_RANGE_TEST_ADDRESSES)?.toList().orEmpty()
        private val eslSessionId: String? = savedStateHandle.get<String>(LogFragment.ARG_ESL_SESSION_ID)
        private var eslBucket: EslLogBucket? =
            EslLogBucket.fromName(savedStateHandle.get<String>(LogFragment.ARG_ESL_BUCKET))
        private var eslAddresses: List<String> =
            savedStateHandle.get<Array<String>>(LogFragment.ARG_ESL_ADDRESSES)?.toList().orEmpty()
        private val cbapSessionId: String? = savedStateHandle.get<String>(LogFragment.ARG_CBAP_SESSION_ID)
        private var cbapBucket: CbapLogBucket? =
            CbapLogBucket.fromName(savedStateHandle.get<String>(LogFragment.ARG_CBAP_BUCKET))

        private val isRangeTestLiveMode: Boolean =
            mode == ActivityLogMode.LIVE && !rangeTestSessionId.isNullOrBlank()
        private val isRangeTestArchivedMode: Boolean =
            mode == ActivityLogMode.ARCHIVED &&
                rangeTestBucket != null &&
                eslBucket == null &&
                cbapBucket == null
        private val isEslLiveMode: Boolean =
            mode == ActivityLogMode.LIVE && !eslSessionId.isNullOrBlank()
        private val isEslArchivedMode: Boolean =
            mode == ActivityLogMode.ARCHIVED && eslBucket != null
        private val isCbapLiveMode: Boolean =
            mode == ActivityLogMode.LIVE && !cbapSessionId.isNullOrBlank()
        private val isCbapArchivedMode: Boolean =
            mode == ActivityLogMode.ARCHIVED && cbapBucket != null

        private val _uiState =
            MutableStateFlow(
                ActivityLogUiState(
                    isReadOnly = mode == ActivityLogMode.ARCHIVED,
                    autoScrollEnabled = mode != ActivityLogMode.ARCHIVED,
                ),
            )
        val uiState: StateFlow<ActivityLogUiState> = _uiState.asStateFlow()

        private var pollingJob: Job? = null
        private var pagingFlow: Flow<PagingData<ActivityLogEntry>>? = null

        private val _sessionDeleted = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        val sessionDeleted: SharedFlow<Unit> = _sessionDeleted.asSharedFlow()

        init {
            when (mode) {
                ActivityLogMode.LIVE -> startLivePolling()
                ActivityLogMode.ARCHIVED -> loadArchivedSession()
            }
        }

        fun pagingEntries(): Flow<PagingData<ActivityLogEntry>>? = pagingFlow

        fun setAutoScrollEnabled(enabled: Boolean) {
            _uiState.update { it.copy(autoScrollEnabled = enabled) }
        }

        fun toggleDetailsVisible() {
            _uiState.update { it.copy(detailsVisible = !it.detailsVisible) }
        }

        fun setConnected(connected: Boolean) {
            _uiState.update { it.copy(isConnected = connected) }
        }

        fun <T> withSessionSeedEntriesSuppressed(block: () -> T): T = repository.withSessionSeedEntriesSuppressed(block)

        fun refreshConnectionStateFromRepository() {
            val connected = deviceAddress?.let { repository.isDeviceGattConnected(it) } ?: false
            refreshConnectionState(connected)
        }

        fun clearLogs() {
            when (mode) {
                ActivityLogMode.LIVE -> {
                    if (isRangeTestLiveMode) {
                        val session = rangeTestSessionId ?: return
                        val bucket = rangeTestBucket ?: return
                        repository.clearRangeTestBucket(session, bucket, repository.getRangeTestDeviceAddresses(session, bucket))
                        _uiState.update {
                            it.copy(entries = repository.getRangeTestLiveEntries(session, bucket))
                        }
                        return
                    }
                    if (isEslLiveMode) {
                        val session = eslSessionId ?: return
                        repository.clearEslCombinedLiveLogs(session)
                        _uiState.update {
                            it.copy(entries = repository.getEslCombinedLiveEntries(session))
                        }
                        return
                    }
                    if (isCbapLiveMode) {
                        val session = cbapSessionId ?: return
                        val bucket = cbapBucket ?: return
                        repository.clearCbapBucket(session, bucket)
                        _uiState.update {
                            it.copy(entries = repository.getCbapLiveEntries(session, bucket))
                        }
                        return
                    }
                    val address = deviceAddress ?: return
                    repository.clearLiveLogs(address)
                    _uiState.update { it.copy(entries = repository.getLiveEntries(address)) }
                }

                ActivityLogMode.ARCHIVED -> {
                    val id = sessionId ?: return
                    viewModelScope.launch {
                        withContext(Dispatchers.IO) {
                            repository.deleteArchivedSession(id)
                        }
                        pagingFlow = null
                        _uiState.update {
                            it.copy(entries = emptyList(), usePaging = false)
                        }
                        _sessionDeleted.emit(Unit)
                    }
                }
            }
        }

        fun shareLogs(context: Context) {
            viewModelScope.launch {
                val text = resolveFullLogText()
                if (text.isBlank()) return@launch
                _uiState.update { it.copy(isSharing = true) }
                context.startService(
                    Intent(context, ShareLogServices::class.java).apply {
                        putExtra(ShareLogServices.EXTRA_LOG_TEXT, text)
                    },
                )
                _uiState.update { it.copy(isSharing = false) }
            }
        }

        fun exportLogsToDownloads(context: Context) {
            if (_uiState.value.isExporting) return
            viewModelScope.launch {
                _uiState.update { it.copy(isExporting = true) }
                val appContext = context.applicationContext
                val text = resolveFullLogText()
                if (text.isBlank()) {
                    CustomToastManager.show(appContext, appContext.getString(R.string.activity_log_export_empty))
                    _uiState.update { it.copy(isExporting = false) }
                    return@launch
                }
                val fileName = resolveExportFileName()
                val result =
                    withContext(Dispatchers.IO) {
                        ActivityLogFileExporter.exportTextToDownloads(appContext, fileName, text)
                    }
                if (result.isSuccess) {
                    CustomToastManager.show(
                        appContext,
                        appContext.getString(R.string.activity_log_export_success, result.getOrThrow()),
                    )
                } else {
                    CustomToastManager.showError(appContext, appContext.getString(R.string.activity_log_export_failed))
                }
                _uiState.update { it.copy(isExporting = false) }
            }
        }

        fun updateRangeTestBucket(
            bucket: RangeTestLogBucket,
            deviceAddresses: List<String>,
        ) {
            rangeTestBucket = bucket
            rangeTestAddresses = deviceAddresses.toList()
            viewModelScope.launch {
                pollRangeTestEntriesOnce()
            }
        }

        fun updateRangeTestArchivedBucket(bucket: RangeTestLogBucket) {
            if (!isRangeTestArchivedMode) return
            rangeTestBucket = bucket
            pagingFlow = null
            loadArchivedSession()
        }

        fun refreshRangeTestEntries() {
            if (!isRangeTestLiveMode) return
            viewModelScope.launch {
                pollRangeTestEntriesOnce()
            }
        }

        fun updateEslBucket(
            bucket: EslLogBucket,
            deviceAddresses: List<String>,
        ) {
            eslBucket = bucket
            eslAddresses = deviceAddresses.toList()
            viewModelScope.launch {
                pollEslEntriesOnce()
            }
        }

        fun updateEslArchivedBucket(bucket: EslLogBucket) {
            if (!isEslArchivedMode) return
            eslBucket = bucket
            pagingFlow = null
            loadArchivedSession()
        }

        fun refreshEslEntries() {
            if (!isEslLiveMode) return
            viewModelScope.launch {
                pollEslEntriesOnce()
            }
        }

        fun updateCbapBucket(bucket: CbapLogBucket) {
            cbapBucket = bucket
            viewModelScope.launch {
                pollCbapEntriesOnce()
            }
        }

        fun updateCbapArchivedBucket(bucket: CbapLogBucket) {
            if (!isCbapArchivedMode) return
            cbapBucket = bucket
            pagingFlow = null
            loadArchivedSession()
        }

        fun refreshCbapEntries() {
            if (!isCbapLiveMode) return
            viewModelScope.launch {
                pollCbapEntriesOnce()
            }
        }

        private fun startLivePolling() {
            if (isRangeTestLiveMode) {
                startRangeTestPolling()
                return
            }
            if (isEslLiveMode) {
                startEslPolling()
                return
            }
            if (isCbapLiveMode) {
                startCbapPolling()
                return
            }
            val address = deviceAddress ?: return
            pollingJob?.cancel()
            pollingJob =
                viewModelScope.launch {
                    while (isActive) {
                        val entries =
                            withContext(Dispatchers.IO) {
                                repository.getLiveEntries(address)
                            }
                        // Connection state is owned by ActivityLogHost via LogFragment polling.
                        // Do not overwrite with GATT checks here — synthetic session keys
                        // (wifi_throughput:, energy_harvesting:, aws_iot:, …) are never GATT-connected
                        // and would falsely trigger the disconnect dialog.
                        _uiState.update { it.copy(entries = entries) }
                        delay(resolveLivePollIntervalMs(address))
                    }
                }
        }

        private fun resolveLivePollIntervalMs(deviceAddress: String): Long =
            if (browserActivityLogSessionManager.hasActiveSession(deviceAddress)) {
                BLE_BROWSER_POLL_INTERVAL_MS
            } else {
                POLL_INTERVAL_MS
            }

        private fun startRangeTestPolling() {
            val session = rangeTestSessionId ?: return
            pollingJob?.cancel()
            pollingJob =
                viewModelScope.launch {
                    while (isActive) {
                        pollRangeTestEntriesOnce()
                        delay(RANGE_TEST_POLL_INTERVAL_MS)
                    }
                }
        }

        private suspend fun pollRangeTestEntriesOnce() {
            val session = rangeTestSessionId ?: return
            val bucket = rangeTestBucket ?: return
            val entries =
                withContext(Dispatchers.IO) {
                    repository.getRangeTestLiveEntries(session, bucket)
                }
            _uiState.update { it.copy(entries = entries) }
        }

        private fun startEslPolling() {
            val session = eslSessionId ?: return
            pollingJob?.cancel()
            pollingJob =
                viewModelScope.launch {
                    while (isActive) {
                        pollEslEntriesOnce()
                        delay(ESL_POLL_INTERVAL_MS)
                    }
                }
        }

        private suspend fun pollEslEntriesOnce() {
            val session = eslSessionId ?: return
            val entries =
                withContext(Dispatchers.IO) {
                    if (eslBucket != null) {
                        repository.getEslLiveEntries(session, eslBucket!!)
                    } else {
                        repository.getEslCombinedLiveEntries(session)
                    }
                }
            _uiState.update { it.copy(entries = entries) }
        }

        private fun startCbapPolling() {
            val session = cbapSessionId ?: return
            pollingJob?.cancel()
            pollingJob =
                viewModelScope.launch {
                    while (isActive) {
                        pollCbapEntriesOnce()
                        delay(CBAP_POLL_INTERVAL_MS)
                    }
                }
        }

        private suspend fun pollCbapEntriesOnce() {
            val session = cbapSessionId ?: return
            val bucket = cbapBucket ?: return
            val entries =
                withContext(Dispatchers.IO) {
                    repository.getCbapLiveEntries(session, bucket)
                }
            _uiState.update { it.copy(entries = entries) }
        }

        fun refreshConnectionState(isConnected: Boolean) {
            _uiState.update { it.copy(isConnected = isConnected) }
        }

        private fun loadArchivedSession() {
            val id = sessionId ?: return
            viewModelScope.launch(Dispatchers.IO) {
                val count =
                    when {
                        isRangeTestArchivedMode && rangeTestBucket != null -> {
                            repository.entryCountForRangeTestArchivedSession(id, rangeTestBucket!!)
                        }

                        isEslArchivedMode && eslBucket != null -> {
                            repository.entryCountForEslArchivedSession(id, eslBucket!!)
                        }

                        isCbapArchivedMode && cbapBucket != null -> {
                            repository.entryCountForCbapArchivedSession(id, cbapBucket!!)
                        }

                        else -> {
                            repository.entryCountForSession(id)
                        }
                    }
                if (count > PAGING_THRESHOLD) {
                    pagingFlow =
                        Pager(
                            config = PagingConfig(pageSize = PAGE_SIZE, enablePlaceholders = false),
                            pagingSourceFactory = {
                                when {
                                    isRangeTestArchivedMode && rangeTestBucket != null -> {
                                        repository.pagingEntriesForRangeTestSession(id, rangeTestBucket!!)
                                    }

                                    isEslArchivedMode && eslBucket != null -> {
                                        repository.pagingEntriesForEslSession(id, eslBucket!!)
                                    }

                                    isCbapArchivedMode && cbapBucket != null -> {
                                        repository.pagingEntriesForCbapSession(id, cbapBucket!!)
                                    }

                                    else -> {
                                        repository.pagingEntriesForSession(id)
                                    }
                                }
                            },
                        ).flow
                    withContext(Dispatchers.Main) {
                        _uiState.update { it.copy(usePaging = true, entries = emptyList()) }
                    }
                } else {
                    val entries =
                        when {
                            isRangeTestArchivedMode && rangeTestBucket != null -> {
                                repository.loadArchivedRangeTestEntries(id, rangeTestBucket!!)
                            }

                            isEslArchivedMode && eslBucket != null -> {
                                repository.loadArchivedEslEntries(id, eslBucket!!)
                            }

                            isCbapArchivedMode && cbapBucket != null -> {
                                repository.loadArchivedCbapEntries(id, cbapBucket!!)
                            }

                            else -> {
                                repository.loadSession(id)?.entries.orEmpty()
                            }
                        }
                    withContext(Dispatchers.Main) {
                        _uiState.update { it.copy(entries = entries, usePaging = false) }
                    }
                }
            }
        }

        private fun buildShareText(
            entries: List<ActivityLogEntry>,
            header: String? = null,
        ): String {
            val body =
                entries.joinToString(separator = "\n") { entry ->
                    if (entry.details.isBlank()) {
                        "${entry.time} ${entry.title}"
                    } else {
                        "${entry.time} ${entry.title}\n${entry.details}"
                    }
                }
            return if (header.isNullOrBlank()) body else "$header\n$body"
        }

        private suspend fun resolveFullLogText(): String {
            val entries =
                withContext(Dispatchers.IO) {
                    when {
                        isRangeTestLiveMode -> {
                            val session = rangeTestSessionId ?: return@withContext emptyList()
                            val bucket = rangeTestBucket ?: return@withContext emptyList()
                            repository.getRangeTestLiveEntries(session, bucket)
                        }

                        isEslLiveMode -> {
                            val session = eslSessionId ?: return@withContext emptyList()
                            if (eslBucket != null) {
                                repository.getEslLiveEntries(session, eslBucket!!)
                            } else {
                                repository.getEslCombinedLiveEntries(session)
                            }
                        }

                        isRangeTestArchivedMode -> {
                            val id = sessionId ?: return@withContext emptyList()
                            val bucket = rangeTestBucket ?: return@withContext emptyList()
                            repository.loadArchivedRangeTestEntries(id, bucket)
                        }

                        isEslArchivedMode -> {
                            val id = sessionId ?: return@withContext emptyList()
                            val bucket = eslBucket ?: return@withContext emptyList()
                            repository.loadArchivedEslEntries(id, bucket)
                        }

                        isCbapLiveMode -> {
                            val session = cbapSessionId ?: return@withContext emptyList()
                            val bucket = cbapBucket ?: return@withContext emptyList()
                            repository.getCbapLiveEntries(session, bucket)
                        }

                        isCbapArchivedMode -> {
                            val id = sessionId ?: return@withContext emptyList()
                            val bucket = cbapBucket ?: return@withContext emptyList()
                            repository.loadArchivedCbapEntries(id, bucket)
                        }

                        else -> {
                            repository.getAllLogEntriesForExport(mode, deviceAddress, sessionId)
                        }
                    }
                }
            if (entries.isEmpty()) return ""
            return buildShareText(entries, appContext.getString(R.string.activity_log_export_header))
        }

        private suspend fun resolveExportFileName(): String {
            val timestamp = EXPORT_TIMESTAMP_FORMAT.format(Date())
            return when (mode) {
                ActivityLogMode.ARCHIVED -> {
                    val displayName = sessionId?.let { repository.getSessionDisplayName(it) } ?: "activity_log"
                    "${displayName}_$timestamp"
                }

                ActivityLogMode.LIVE -> {
                    when {
                        isRangeTestLiveMode -> {
                            val suffix = rangeTestBucket?.name?.lowercase(Locale.getDefault()) ?: "live"
                            "range_test_log_${suffix}_$timestamp"
                        }

                        isEslLiveMode -> {
                            "esl_log_$timestamp"
                        }

                        isCbapLiveMode -> {
                            val suffix = cbapBucket?.name?.lowercase(Locale.getDefault()) ?: "live"
                            "cbap_log_${suffix}_$timestamp"
                        }

                        else -> {
                            val suffix = deviceAddress?.replace(":", "")?.takeLast(8) ?: "live"
                            "activity_log_${suffix}_$timestamp"
                        }
                    }
                }
            }
        }

        override fun onCleared() {
            pollingJob?.cancel()
            super.onCleared()
        }

        companion object {
            private const val POLL_INTERVAL_MS = 2000L
            private const val BLE_BROWSER_POLL_INTERVAL_MS = 500L
            private const val RANGE_TEST_POLL_INTERVAL_MS = 500L
            private const val ESL_POLL_INTERVAL_MS = 500L
            private const val CBAP_POLL_INTERVAL_MS = 500L
            private const val PAGING_THRESHOLD = 500
            private const val PAGE_SIZE = 50
            private val EXPORT_TIMESTAMP_FORMAT = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault())
        }
    }
