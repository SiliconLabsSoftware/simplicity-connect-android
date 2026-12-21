package com.siliconlabs.bledemo.features.activity_log.ui

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogDemoTypes
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogRepository
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogSessionDisplay
import com.siliconlabs.bledemo.features.activity_log.data.BrowserActivityLogSessionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class ActivityLogDetailViewModel
    @Inject
    constructor(
        savedStateHandle: SavedStateHandle,
        private val repository: ActivityLogRepository,
        private val browserActivityLogSessionManager: BrowserActivityLogSessionManager,
        @ApplicationContext private val appContext: Context,
    ) : ViewModel() {
        private val sessionId: String =
            savedStateHandle.get<String>(ActivityLogDetailFragment.ARG_SESSION_ID)
                ?: savedStateHandle.get<String>("sessionId")
                ?: ""

        private val _sessionTitle =
            MutableStateFlow(
                savedStateHandle
                    .get<String>(ActivityLogDetailFragment.ARG_SESSION_TITLE)
                    ?.takeIf { it.isNotBlank() },
            )
        val sessionTitle: StateFlow<String?> = _sessionTitle.asStateFlow()

        private val _isRangeTestSession = MutableStateFlow(false)
        val isRangeTestSession: StateFlow<Boolean> = _isRangeTestSession.asStateFlow()

        private val _dualBucketDemoType = MutableStateFlow<DualBucketDemoType?>(null)
        val dualBucketDemoType: StateFlow<DualBucketDemoType?> = _dualBucketDemoType.asStateFlow()

        private val _activeBrowserDeviceAddress = MutableStateFlow<String?>(null)
        val activeBrowserDeviceAddress: StateFlow<String?> = _activeBrowserDeviceAddress.asStateFlow()

        init {
            loadSessionTitle()
            loadSessionMetadata()
        }

        fun loadSessionTitle() {
            if (sessionId.isEmpty()) return
            viewModelScope.launch {
                if (browserActivityLogSessionManager.isActiveSession(sessionId)) {
                    val session = browserActivityLogSessionManager.getSessionById(sessionId)
                    if (session != null) {
                        _sessionTitle.value =
                            ActivityLogSessionDisplay.displayBleBrowserName(
                                appContext,
                                session.customName,
                                session.deviceName,
                            )
                    }
                    return@launch
                }
                val title =
                    withContext(Dispatchers.IO) {
                        repository.getSessionDisplayName(sessionId)
                    }
                if (!title.isNullOrBlank()) {
                    _sessionTitle.value = title
                }
            }
        }

        private fun loadSessionMetadata() {
            if (sessionId.isEmpty()) return
            viewModelScope.launch {
                if (browserActivityLogSessionManager.isActiveSession(sessionId)) {
                    _activeBrowserDeviceAddress.value =
                        browserActivityLogSessionManager.getSessionById(sessionId)?.deviceAddress
                    _isRangeTestSession.value = false
                    _dualBucketDemoType.value = null
                    return@launch
                }
                val demoType =
                    withContext(Dispatchers.IO) {
                        repository.getSessionDemoType(sessionId)
                    }
                _isRangeTestSession.value = demoType == ActivityLogDemoTypes.RANGE_TEST
                _dualBucketDemoType.value =
                    when (demoType) {
                        ActivityLogDemoTypes.RANGE_TEST -> DualBucketDemoType.RANGE_TEST
                        ActivityLogDemoTypes.CBAP -> DualBucketDemoType.CBAP
                        else -> null
                    }
            }
        }
    }
