package com.siliconlabs.bledemo.features.demo.esl_demo.viewmodels

import android.bluetooth.BluetoothGattCharacteristic
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.siliconlabs.bledemo.bluetooth.ble.GattCharacteristic
import com.siliconlabs.bledemo.features.demo.esl_demo.model.EslCommand
import com.siliconlabs.bledemo.features.demo.esl_demo.model.EslCommandManager
import com.siliconlabs.bledemo.features.demo.esl_demo.model.EslDemoGroupManager
import com.siliconlabs.bledemo.features.demo.esl_demo.model.EslTimedTime
import com.siliconlabs.bledemo.features.demo.esl_demo.model.ImageUploadData
import com.siliconlabs.bledemo.features.demo.esl_demo.model.PingInfo
import com.siliconlabs.bledemo.features.demo.esl_demo.model.PingInfo.Companion.CORRECT_TLV_RESP_BASIC_STATE
import com.siliconlabs.bledemo.features.demo.esl_demo.model.QrCodeData
import com.siliconlabs.bledemo.features.demo.esl_demo.model.TagInfo
import com.siliconlabs.bledemo.features.demo.esl_demo.model.TagListItem
import com.siliconlabs.bledemo.utils.SingleLiveEvent
import com.siliconlabs.bledemo.utils.indexOrNull
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.Channel.Factory.CONFLATED
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.time.Duration.Companion.seconds

class EslDemoViewModel : ViewModel() {
    enum class DemoMode { ONE_TO_ONE, GROUP }

    private var oldTagsInfo = listOf<TagViewInfo>()
    private val _tagsInfo = MutableStateFlow<List<TagViewInfo>>(emptyList())
    val tagsInfo get() = _tagsInfo.asStateFlow()

    private val _viewState: MutableLiveData<ViewState> = MutableLiveData()
    val viewState: LiveData<ViewState> = _viewState
    private val _actionState: SingleLiveEvent<ActionState> = SingleLiveEvent()
    val actionState: SingleLiveEvent<ActionState> = _actionState

    val imageUploadData: MutableLiveData<ImageUploadData?> = MutableLiveData()
    var lastSentImageChunk: ByteArray? = null
        private set

    private val _groupLedBtnToggled = MutableStateFlow(false)
    val groupManager = EslDemoGroupManager()
    private val _demoMode = MutableStateFlow(DemoMode.ONE_TO_ONE)
    val demoMode get() = _demoMode.asStateFlow()
    private val _selectedGroupId = MutableStateFlow(EslDemoGroupManager.DEFAULT_GROUP_ID)
    val selectedGroupId get() = _selectedGroupId.asStateFlow()

    private val removedEslIdChannel = Channel<Int>(CONFLATED)

    private var pendingConnectionAddress: String? = null
    private var pendingAssignGroup: Pair<Int, Int>? = null // eslId to targetGroupId
    private var imageUploadCancelled = false

    /** Serialized move-tag work; overlapping connect/config overwrites caused AP instability. */
    private data class MoveRequest(
        val eslId: Int,
        val bleAddress: String,
        val targetGroupId: Int,
    )

    private val moveQueue = ArrayDeque<MoveRequest>()
    private var moveInProgress = false
    private var awaitingMoveDisconnect = false
    private var movePumpJob: Job? = null

    /** Last command written; used when AP response opcode is unknown (e.g. delete_timed). */
    private var lastSentCommand: EslCommand? = null

    /** Timed LED must not flip local LED UI until the scheduled time. */
    private var lastLedCommandWasTimed = false
    private var lastDisplayCommandWasTimed = false
    private var lastTimedCommandTime: String? = null
    private var lastTimedCommandGroupId: Int? = null

    /** Pending tag `led … --delay` until AP ACK; then silent ping syncs icon. */
    private var pendingDelayEslId: Int? = null

    /** Remaining `--delay` ms actually sent to the AP (after status-ping compensation). */
    private var pendingDelayMs: Long? = null

    /** Pending immediate tag `led off` (Reset LED) until AP ACK. */
    private var pendingResetEslId: Int? = null

    /** Jobs that wait until Delay/At-time, then enqueue silent ping (not paint icon). */
    private val ledSyncJobs = mutableMapOf<Int, Job>()

    /** Pending group `led … --delay` until AP ACK; then silent ping members. */
    private var pendingGroupDelayMs: Long? = null
    private var pendingGroupDelayGroupId: Int? = null

    /** Pending immediate group `led off all` (Reset LED) until AP ACK. */
    private var pendingGroupReset: Boolean = false
    private var pendingGroupResetGroupId: Int? = null
    private var groupLedSyncJob: Job? = null

    /**
     * Pending At-time (`-t`) LED until AP ACK; then silent ping at next HH:mm:ss.
     * Independent of relative `--delay` pending fields.
     */
    private var pendingAbsoluteLedIsGroup: Boolean = false
    private var pendingAbsoluteLedEslId: Int? = null
    private var pendingAbsoluteLedGroupId: Int? = null
    private var pendingAbsoluteLedTurnOn: Boolean = true

    /** Silent ping queue (eslId to groupId); no ping dialog / loading UI. */
    private val silentPingQueue = ArrayDeque<Pair<Int, Int?>>()
    private var silentPingInFlight = false
    private var silentPingEslIdInFlight: Int? = null
    private val silentPingRetryDone = mutableSetOf<Int>()
    private var silentPingBusyRetryJob: Job? = null

    /**
     * After status silent-ping(s), schedule opposite of Active LED with --delay or -t.
     * Distinct from post-fire sync pings.
     */
    private data class PendingToggleSchedule(
        val isGroup: Boolean,
        val eslId: Int?,
        val groupId: Int?,
        val delaySeconds: Int?,
        val time: String?,
        val expectedPingEslIds: MutableSet<Int>,
        /**
         * ElapsedRealtime when the user confirmed Delay/At-time.
         * Status ping before `--delay` can take ~1 PAwR interval; remaining delay is
         * compensated so wall-clock matches the dropdown (5s stays ~5s, not ~10s).
         */
        val requestedAtElapsedRealtime: Long = SystemClock.elapsedRealtime(),
    )

    private var pendingToggleSchedule: PendingToggleSchedule? = null

    /**
     * True after Delay/At-time LED CLI is written until AP ACK or failure.
     * Used to map generic failure to "already in progress" (BLE has no 0x0B code).
     */
    private var awaitingTimedLedScheduleAck = false

    private var eslCommandManager: EslCommandManager? = null
    private var timeoutJob: Job = createTimeoutJob()

    fun setEslCommandManager(manager: EslCommandManager) {
        eslCommandManager = manager
    }

    fun handleCharacteristicSubscription() {
        eslCommandManager?.subscribeToCharacteristic()
    }

    fun handleGattCommandProcessed() {
        eslCommandManager?.handleGattCommandProcessed()
    }

    fun toggleIsViewExpanded(
        tagInfoIndex: Int,
        isViewExpanded: Boolean,
    ) {
        _tagsInfo.value[tagInfoIndex].isViewExpanded = isViewExpanded
    }

    fun getImageArray(tagIndex: Int): Array<Uri?> = _tagsInfo.value[tagIndex].slotImages

    fun getTagIndex(tag: TagViewInfo): Int? = tagsInfo.value.indexOrNull(tag)

    fun connectTag(qrCodeData: QrCodeData) {
        if (_tagsInfo.value.find { it.tagInfo.bleAddress.uppercase() == qrCodeData.address.uppercase() } != null) {
            _actionState.postValue(ActionState.TagAlreadyExists)
        } else {
            pendingConnectionAddress = qrCodeData.address
            eslCommandManager?.connectTagByQr(qrCodeData)
            _viewState.postValue(ViewState.LoadingState(EslCommand.CONNECT))
        }
    }

    fun connectExistingTag(tagIndex: Int) {
        _tagsInfo.value[tagIndex].let {
            pendingConnectionAddress = it.tagInfo.bleAddress
            imageUploadCancelled = false
            eslCommandManager?.connectTagById(it.tagInfo.eslId, it.tagInfo.groupId)
            _viewState.postValue(ViewState.LoadingState(EslCommand.CONNECT))
        }
    }

    fun configureTag() {
        eslCommandManager?.configureTag()
        _viewState.postValue(ViewState.LoadingState(EslCommand.CONFIGURE))
    }

    fun disconnectTag() {
        clearPendingDelay()
        pendingResetEslId = null
        cancelAllLedSyncJobs()
        clearPendingGroupDelay()
        pendingGroupReset = false
        pendingGroupResetGroupId = null
        cancelGroupLedSyncJob()
        clearPendingAbsoluteLed()
        clearPendingToggleSchedule()
        awaitingTimedLedScheduleAck = false
        clearSilentPingState()
        eslCommandManager?.disconnectTag()
        pendingConnectionAddress = null
        _viewState.postValue(ViewState.LoadingState(EslCommand.DISCONNECT))
    }

    fun loadTagsInfo() {
        clearList()

        eslCommandManager?.loadTagsInfo()
        _viewState.postValue(ViewState.LoadingState(EslCommand.LOAD_INFO))
    }

    fun removeTag(index: Int) {
        viewModelScope.launch {
            val tag = _tagsInfo.value.getOrNull(index)?.tagInfo ?: return@launch
            val eslId = tag.eslId
            cancelLedSyncJob(eslId)
            if (pendingDelayEslId == eslId) clearPendingDelay()
            if (pendingResetEslId == eslId) pendingResetEslId = null
            clearPendingAbsoluteLedForTag(eslId)
            if (pendingToggleSchedule?.expectedPingEslIds?.contains(eslId) == true ||
                pendingToggleSchedule?.eslId == eslId
            ) {
                clearPendingToggleSchedule()
            }
            removeSilentPingForEslId(eslId)
            // Include -g so unassociate reaches tags in groups 1–2 (UI Group 2/3), not only group 0.
            eslCommandManager?.removeTag(eslId, tag.groupId)
            removedEslIdChannel.send(eslId)
            _viewState.postValue(ViewState.LoadingState(EslCommand.REMOVE))
        }
    }

    fun pingTag(index: Int) {
        val tag = _tagsInfo.value[index].tagInfo
        // Drop queued silent sync; if a silent ping is already in flight, treat its response as user ping.
        clearPendingToggleSchedule()
        silentPingQueue.clear()
        silentPingRetryDone.clear()
        silentPingBusyRetryJob?.cancel()
        silentPingBusyRetryJob = null
        if (silentPingInFlight) {
            silentPingInFlight = false
            silentPingEslIdInFlight = null
            lastSentCommand = EslCommand.PING
            _viewState.postValue(ViewState.LoadingState(EslCommand.PING))
            return
        }
        lastSentCommand = EslCommand.PING
        eslCommandManager?.pingTag(tag.eslId, tag.groupId)
        _viewState.postValue(ViewState.LoadingState(EslCommand.PING))
    }

    fun toggleLed(
        tagIndex: Int,
        time: String? = null,
    ) {
        val manager = eslCommandManager
        val tag = _tagsInfo.value.getOrNull(tagIndex)?.tagInfo
        if (manager == null || tag == null) {
            _actionState.postValue(ActionState.CommandError(EslCommand.TOGGLE_LED))
            return
        }
        // Now must not race a pending Delay/At-time; Reset LED remains the escape hatch.
        if (isTimedLedInProgressForTag(tag.eslId)) {
            _actionState.postValue(ActionState.TimedCommandInProgress)
            return
        }
        cancelLedSyncJob(tag.eslId)
        removeSilentPingForEslId(tag.eslId)
        clearPendingToggleSchedule()
        awaitingTimedLedScheduleAck = false
        if (pendingDelayEslId == tag.eslId) clearPendingDelay()
        pendingResetEslId = null
        val turnOn = !tag.isLedOn
        if (!time.isNullOrBlank()) {
            rememberAbsoluteLed(isGroup = false, eslId = tag.eslId, groupId = tag.groupId, turnOn = turnOn)
        } else {
            clearPendingAbsoluteLedForTag(tag.eslId)
        }
        rememberTimedCommand(time, tag.groupId)
        lastLedCommandWasTimed = !time.isNullOrBlank()
        lastSentCommand = EslCommand.TOGGLE_LED
        manager.toggleLed(
            shouldSubmitStateOn = turnOn,
            eslId = tag.eslId,
            groupId = tag.groupId,
            time = time,
        )
    }

    fun scheduleLed(
        tagIndex: Int,
        turnOn: Boolean,
        time: String,
    ) {
        val manager = eslCommandManager
        val tag = _tagsInfo.value.getOrNull(tagIndex)?.tagInfo
        if (manager == null || tag == null) {
            _actionState.postValue(ActionState.CommandError(EslCommand.TOGGLE_LED))
            return
        }
        cancelLedSyncJob(tag.eslId)
        removeSilentPingForEslId(tag.eslId)
        clearPendingToggleSchedule()
        if (pendingDelayEslId == tag.eslId) clearPendingDelay()
        pendingResetEslId = null
        rememberAbsoluteLed(isGroup = false, eslId = tag.eslId, groupId = tag.groupId, turnOn = turnOn)
        rememberTimedCommand(time, tag.groupId)
        lastLedCommandWasTimed = true
        lastSentCommand = EslCommand.TOGGLE_LED
        manager.toggleLed(
            shouldSubmitStateOn = turnOn,
            eslId = tag.eslId,
            groupId = tag.groupId,
            time = time,
        )
    }

    /**
     * Schedule opposite of cached Active LED with `--delay <ms>`.
     * Sent immediately (no status-ping gate) so wall-clock matches the delay dropdown
     * (5s/10s/30s/1m/5m). A pre-ping would add ~1 PAwR interval and double short presets.
     * After AP ACK, a silent ping syncs the icon.
     */
    fun scheduleLedAfterDelay(
        tagIndex: Int,
        delaySeconds: Int,
    ) {
        val manager = eslCommandManager
        val tag = _tagsInfo.value.getOrNull(tagIndex)?.tagInfo
        if (manager == null || tag == null || delaySeconds <= 0) {
            _actionState.postValue(ActionState.CommandError(EslCommand.TOGGLE_LED))
            return
        }
        if (isTimedLedInProgressForTag(tag.eslId)) {
            _actionState.postValue(ActionState.TimedCommandInProgress)
            return
        }
        cancelLedSyncJob(tag.eslId)
        removeSilentPingForEslId(tag.eslId)
        clearPendingToggleSchedule()
        clearPendingAbsoluteLedForTag(tag.eslId)
        if (pendingDelayEslId == tag.eslId) clearPendingDelay()
        pendingResetEslId = null
        val delayMs = delaySeconds * 1000L
        pendingDelayEslId = tag.eslId
        pendingDelayMs = delayMs
        rememberTimedCommand("${delaySeconds}s", tag.groupId)
        lastLedCommandWasTimed = false
        lastSentCommand = EslCommand.TOGGLE_LED
        awaitingTimedLedScheduleAck = true
        manager.toggleLed(
            shouldSubmitStateOn = !tag.isLedOn,
            eslId = tag.eslId,
            groupId = tag.groupId,
            delayMs = delayMs,
        )
    }

    /**
     * Status-ping tag, then schedule opposite of Active LED with `-t [time]`.
     */
    fun scheduleLedToggleAtTime(
        tagIndex: Int,
        time: String,
    ) {
        val tag = _tagsInfo.value.getOrNull(tagIndex)?.tagInfo
        val normalized = time.takeIf { it.isNotBlank() }
        if (eslCommandManager == null || tag == null || normalized == null) {
            _actionState.postValue(ActionState.CommandError(EslCommand.TOGGLE_LED))
            return
        }
        if (isTimedLedInProgressForTag(tag.eslId)) {
            _actionState.postValue(ActionState.TimedCommandInProgress)
            return
        }
        beginTagToggleSchedule(
            tag = tag,
            delaySeconds = null,
            time = normalized,
        )
    }

    /**
     * Immediate `led off … index=0 --absolute=0` (iOS Reset parity) to clear a pending timed LED
     * via the control-point `led` command; cancels local delay sync state.
     */
    fun resetLed(tagIndex: Int) {
        val manager = eslCommandManager
        val tag = _tagsInfo.value.getOrNull(tagIndex)?.tagInfo
        if (manager == null || tag == null) {
            _actionState.postValue(ActionState.CommandError(EslCommand.TOGGLE_LED))
            return
        }
        cancelLedSyncJob(tag.eslId)
        removeSilentPingForEslId(tag.eslId)
        clearPendingToggleSchedule()
        awaitingTimedLedScheduleAck = false
        if (pendingDelayEslId == tag.eslId) clearPendingDelay()
        clearPendingAbsoluteLedForTag(tag.eslId)
        pendingResetEslId = tag.eslId
        lastLedCommandWasTimed = false
        lastSentCommand = EslCommand.TOGGLE_LED
        manager.toggleLed(
            shouldSubmitStateOn = false,
            eslId = tag.eslId,
            groupId = tag.groupId,
            clearPendingTimed = true,
        )
    }

    fun isGroupLedOn(): Boolean = _groupLedBtnToggled.value

    fun setDemoMode(mode: DemoMode) {
        _demoMode.value = mode
    }

    fun selectGroup(groupId: Int) {
        val normalized = groupManager.normalizeGroupId(groupId)
        if (_selectedGroupId.value == normalized) return
        _selectedGroupId.value = normalized
        // Group Control LED icon follows the newly selected group (off when empty).
        val members = _tagsInfo.value.filter { it.tagInfo.groupId == normalized }
        val anyOn = members.any { it.tagInfo.isLedOn }
        if (_groupLedBtnToggled.value != anyOn) {
            _groupLedBtnToggled.value = anyOn
            _actionState.postValue(ActionState.GroupLedStateToggled(anyOn))
        }
    }

    fun membersOfSelectedGroup(): List<TagViewInfo> = _tagsInfo.value.filter { it.tagInfo.groupId == _selectedGroupId.value }

    fun tagsGroupedBySection(): List<Pair<EslDemoGroupManager.Group, List<TagViewInfo>>> =
        groupManager.allGroups().map { group ->
            group to _tagsInfo.value.filter { it.tagInfo.groupId == group.id }
        }

    fun isTagMoveInProgress(): Boolean = moveInProgress || moveQueue.isNotEmpty()

    /**
     * Queues connect → `config -i/-g` → disconnect (mirrors iOS SILESLAssignTagGroup).
     * Moves are serialized with a short settle delay so repeated reassignment stays stable.
     */
    fun moveTag(
        tagIndex: Int,
        targetGroupId: Int,
    ) {
        val tag = _tagsInfo.value.getOrNull(tagIndex)?.tagInfo ?: return
        if (groupManager.group(targetGroupId) == null) return
        if (tag.groupId == targetGroupId) return
        if (pendingAssignGroup?.first == tag.eslId && pendingAssignGroup?.second == targetGroupId) return

        // Drop duplicate queued moves for the same tag; keep the latest target.
        moveQueue.removeAll { it.eslId == tag.eslId }
        moveQueue.addLast(
            MoveRequest(
                eslId = tag.eslId,
                bleAddress = tag.bleAddress,
                targetGroupId = targetGroupId,
            ),
        )
        pumpMoveQueue()
    }

    private fun pumpMoveQueue() {
        if (moveInProgress) return
        while (true) {
            val next =
                moveQueue.removeFirstOrNull() ?: run {
                    _viewState.postValue(ViewState.IdleState(null))
                    return
                }
            val liveTag = _tagsInfo.value.firstOrNull { it.tagInfo.eslId == next.eslId }?.tagInfo
            if (liveTag == null) continue
            val liveGroupId = liveTag.groupId
            if (liveGroupId == next.targetGroupId) continue

            moveInProgress = true
            awaitingMoveDisconnect = false
            pendingAssignGroup = next.eslId to next.targetGroupId
            pendingConnectionAddress = liveTag.bleAddress
            lastSentCommand = EslCommand.CONNECT
            eslCommandManager?.connectTagById(next.eslId, liveGroupId)
            _viewState.postValue(ViewState.LoadingState(EslCommand.CONNECT))
            return
        }
    }

    private fun finishMoveStepAndContinue(scheduleNext: Boolean) {
        pendingAssignGroup = null
        awaitingMoveDisconnect = false
        moveInProgress = false
        movePumpJob?.cancel()
        if (!scheduleNext) {
            moveQueue.clear()
            _viewState.postValue(ViewState.IdleState(null))
            return
        }
        movePumpJob =
            viewModelScope.launch {
                delay(MOVE_SETTLE_DELAY_MS)
                pumpMoveQueue()
            }
    }

    private fun recoverMoveAfterFailure() {
        pendingAssignGroup = null
        if (!moveInProgress) return
        if (awaitingMoveDisconnect) {
            // Disconnect already in flight or failed — advance queue without looping.
            finishMoveStepAndContinue(scheduleNext = true)
            return
        }
        // Best-effort free the AP tag link, then continue remaining queued moves.
        awaitingMoveDisconnect = true
        lastSentCommand = EslCommand.DISCONNECT
        eslCommandManager?.disconnectTag()
        pendingConnectionAddress = null
        _viewState.postValue(ViewState.LoadingState(EslCommand.DISCONNECT))
    }

    /** Called when an ESL command times out while a move is active. */
    fun onMoveTimeout() {
        recoverMoveAfterFailure()
    }

    fun toggleAllLeds(time: String? = null) {
        val groupId = if (_demoMode.value == DemoMode.GROUP) _selectedGroupId.value else null
        // Now must not race a pending Delay/At-time; Reset LED remains the escape hatch.
        if (isTimedLedInProgressForGroup(groupId)) {
            _actionState.postValue(ActionState.TimedCommandInProgress)
            return
        }
        cancelGroupLedSyncJob()
        clearPendingGroupDelay()
        clearPendingToggleSchedule()
        awaitingTimedLedScheduleAck = false
        clearSilentPingState()
        pendingGroupReset = false
        pendingGroupResetGroupId = null
        val turnOn = !_groupLedBtnToggled.value
        if (!time.isNullOrBlank()) {
            rememberAbsoluteLed(isGroup = true, eslId = null, groupId = groupId, turnOn = turnOn)
        } else {
            clearPendingAbsoluteLedForGroup()
        }
        rememberTimedCommand(time, groupId)
        lastLedCommandWasTimed = !time.isNullOrBlank()
        lastSentCommand = EslCommand.TOGGLE_LED
        eslCommandManager?.toggleAllLeds(turnOn, groupId, time)
    }

    fun scheduleAllLeds(
        turnOn: Boolean,
        time: String,
    ) {
        val groupId = if (_demoMode.value == DemoMode.GROUP) _selectedGroupId.value else null
        cancelGroupLedSyncJob()
        clearPendingGroupDelay()
        clearPendingToggleSchedule()
        clearSilentPingState()
        pendingGroupReset = false
        pendingGroupResetGroupId = null
        rememberAbsoluteLed(isGroup = true, eslId = null, groupId = groupId, turnOn = turnOn)
        rememberTimedCommand(time, groupId)
        lastLedCommandWasTimed = true
        lastSentCommand = EslCommand.TOGGLE_LED
        eslCommandManager?.toggleAllLeds(turnOn, groupId, time)
    }

    /**
     * Schedule opposite of cached group LED state with `--delay <ms>`.
     * Same immediate send as [scheduleLedAfterDelay] so dropdown timings stay accurate.
     */
    fun scheduleAllLedsAfterDelay(delaySeconds: Int) {
        val manager = eslCommandManager
        if (manager == null || delaySeconds <= 0) {
            _actionState.postValue(ActionState.CommandError(EslCommand.TOGGLE_LED))
            return
        }
        val groupId = if (_demoMode.value == DemoMode.GROUP) _selectedGroupId.value else null
        if (isTimedLedInProgressForGroup(groupId)) {
            _actionState.postValue(ActionState.TimedCommandInProgress)
            return
        }
        val members = _tagsInfo.value.filter { groupId == null || it.tagInfo.groupId == groupId }
        if (members.isEmpty()) {
            _actionState.postValue(ActionState.CommandError(EslCommand.TOGGLE_LED))
            return
        }
        cancelGroupLedSyncJob()
        clearPendingGroupDelay()
        clearPendingToggleSchedule()
        clearPendingAbsoluteLedForGroup()
        clearSilentPingState()
        pendingGroupReset = false
        pendingGroupResetGroupId = null
        val delayMs = delaySeconds * 1000L
        val targetOn = !members.any { it.tagInfo.isLedOn }
        pendingGroupDelayMs = delayMs
        pendingGroupDelayGroupId = groupId
        rememberTimedCommand("${delaySeconds}s", groupId)
        lastLedCommandWasTimed = false
        lastSentCommand = EslCommand.TOGGLE_LED
        awaitingTimedLedScheduleAck = true
        manager.toggleAllLeds(
            shouldSubmitStateOn = targetOn,
            groupId = groupId,
            delayMs = delayMs,
        )
    }

    /**
     * Status-ping group members, then schedule opposite of any Active LED with `-t`.
     */
    fun scheduleAllLedsToggleAtTime(time: String) {
        val normalized = time.takeIf { it.isNotBlank() }
        if (eslCommandManager == null || normalized == null) {
            _actionState.postValue(ActionState.CommandError(EslCommand.TOGGLE_LED))
            return
        }
        val groupId = if (_demoMode.value == DemoMode.GROUP) _selectedGroupId.value else null
        if (isTimedLedInProgressForGroup(groupId)) {
            _actionState.postValue(ActionState.TimedCommandInProgress)
            return
        }
        beginGroupToggleSchedule(groupId = groupId, delaySeconds = null, time = normalized)
    }

    /**
     * Immediate `led off all … index=0 --absolute=0` (iOS Reset parity) for the selected group;
     * cancels local group delay sync state.
     */
    fun resetAllLeds() {
        val manager = eslCommandManager
        if (manager == null) {
            _actionState.postValue(ActionState.CommandError(EslCommand.TOGGLE_LED))
            return
        }
        val groupId = if (_demoMode.value == DemoMode.GROUP) _selectedGroupId.value else null
        cancelGroupLedSyncJob()
        clearPendingGroupDelay()
        clearPendingToggleSchedule()
        awaitingTimedLedScheduleAck = false
        clearSilentPingState()
        clearPendingAbsoluteLedForGroup()
        pendingGroupReset = true
        pendingGroupResetGroupId = groupId
        lastLedCommandWasTimed = false
        lastSentCommand = EslCommand.TOGGLE_LED
        manager.toggleAllLeds(
            shouldSubmitStateOn = false,
            groupId = groupId,
            clearPendingTimed = true,
        )
    }

    fun updateTagLedImage(
        imageIndex: Int,
        imageFilepath: String,
    ) {
        lastSentCommand = EslCommand.UPDATE_IMAGE
        eslCommandManager?.updateTagLedImage(imageIndex, imageFilepath)
    }

    fun displayTagLedImage(
        tagIndex: Int,
        imageIndex: Int,
        time: String? = null,
        delayMs: Long? = null,
    ) {
        val tag = _tagsInfo.value[tagIndex].tagInfo
        val scheduleLabel =
            when {
                !time.isNullOrBlank() -> time
                delayMs != null && delayMs > 0L -> "${delayMs / 1000L}s"
                else -> null
            }
        rememberTimedCommand(scheduleLabel, tag.groupId)
        lastDisplayCommandWasTimed = scheduleLabel != null
        lastSentCommand = EslCommand.DISPLAY_IMAGE
        eslCommandManager?.displayTagLedImage(
            tag.eslId,
            imageIndex,
            displayIndex = 0,
            groupId = tag.groupId,
            time = time,
            delayMs = delayMs,
        )
    }

    fun displayAllTagsImage(
        imageIndex: Int,
        time: String? = null,
        delayMs: Long? = null,
    ) {
        val groupId = if (_demoMode.value == DemoMode.GROUP) _selectedGroupId.value else null
        val scheduleLabel =
            when {
                !time.isNullOrBlank() -> time
                delayMs != null && delayMs > 0L -> "${delayMs / 1000L}s"
                else -> null
            }
        rememberTimedCommand(scheduleLabel, groupId)
        lastDisplayCommandWasTimed = scheduleLabel != null
        lastSentCommand = EslCommand.DISPLAY_IMAGE
        eslCommandManager?.displayAllTagsImage(
            imageIndex,
            displayIndex = 0,
            groupId = groupId,
            time = time,
            delayMs = delayMs,
        )
    }

    private fun rememberTimedCommand(
        time: String?,
        groupId: Int?,
    ) {
        lastTimedCommandTime = time?.takeIf { it.isNotBlank() }
        lastTimedCommandGroupId = groupId
    }

    private fun consumeTimedCommandScheduled(command: EslCommand): ActionState.TimedCommandScheduled {
        val scheduled =
            ActionState.TimedCommandScheduled(
                command = command,
                time = lastTimedCommandTime.orEmpty(),
                groupId = lastTimedCommandGroupId,
            )
        lastTimedCommandTime = null
        lastTimedCommandGroupId = null
        return scheduled
    }

    fun deleteTimedForTag(tagIndex: Int) {
        val tag = _tagsInfo.value.getOrNull(tagIndex)?.tagInfo ?: return
        lastSentCommand = EslCommand.DELETE_TIMED
        eslCommandManager?.deleteTimed(tag.eslId.toString(), tag.groupId)
        _viewState.postValue(ViewState.LoadingState(EslCommand.DELETE_TIMED))
    }

    fun deleteTimedForSelectedGroup() {
        val groupId = if (_demoMode.value == DemoMode.GROUP) _selectedGroupId.value else null
        lastSentCommand = EslCommand.DELETE_TIMED
        eslCommandManager?.deleteTimed("all", groupId)
        _viewState.postValue(ViewState.LoadingState(EslCommand.DELETE_TIMED))
    }

    private fun cleanupImageUpload() {
        lastSentImageChunk = null
        imageUploadData.postValue(null)
        imageUploadCancelled = false
    }

    fun handleCharacteristicChanged(char: BluetoothGattCharacteristic?) {
        clearTimeouts()

        char?.let {
            if (it.uuid == GattCharacteristic.EslControlPoint.uuid) {
                handleControlCharacteristicChanged(it)
            } else if (it.uuid == GattCharacteristic.EslTransferImage.uuid) {
                handleImageTransferCharacteristicChanged(it)
            }
        }
    }

    private fun clearList() {
        oldTagsInfo = _tagsInfo.value
        _tagsInfo.value = emptyList()
    }

    private fun handleControlCharacteristicChanged(char: BluetoothGattCharacteristic) {
        val responseCode = char.value[0].toInt()
        val executedCommand =
            EslCommand.fromCode(responseCode)
                ?: lastSentCommand?.takeIf { it == EslCommand.DELETE_TIMED }
        val commandStatus = char.value[1].toInt()

        if (commandStatus == ESL_COMMAND_STATUS_FAILURE) {
            if (silentPingInFlight && executedCommand == EslCommand.PING) {
                silentPingInFlight = false
                silentPingEslIdInFlight = null
                clearTimeouts()
                if (pendingToggleSchedule != null) {
                    clearPendingToggleSchedule()
                    clearSilentPingState()
                    _viewState.postValue(ViewState.IdleState(null))
                    _actionState.postValue(ActionState.CommandError(EslCommand.TOGGLE_LED))
                    return
                }
                pumpSilentPingQueue()
                return
            }
            val wasMoving = moveInProgress || pendingAssignGroup != null
            val timedLedScheduleFailed =
                awaitingTimedLedScheduleAck && executedCommand == EslCommand.TOGGLE_LED
            awaitingTimedLedScheduleAck = false
            pendingAssignGroup = null
            lastLedCommandWasTimed = false
            lastDisplayCommandWasTimed = false
            pendingDelayEslId?.let { cancelLedSyncJob(it) }
            clearPendingDelay()
            pendingResetEslId = null
            cancelGroupLedSyncJob()
            clearPendingGroupDelay()
            pendingGroupReset = false
            pendingGroupResetGroupId = null
            clearPendingAbsoluteLed()
            clearPendingToggleSchedule()
            clearSilentPingState()
            cleanupImageUpload()
            if (wasMoving) {
                _actionState.postValue(ActionState.CommandError(executedCommand))
                recoverMoveAfterFailure()
            } else if (timedLedScheduleFailed) {
                _viewState.postValue(ViewState.IdleState(null))
                _actionState.postValue(ActionState.TimedCommandInProgress)
            } else {
                _viewState.postValue(ViewState.IdleState(null))
                _actionState.postValue(ActionState.CommandError(executedCommand))
            }
        } else if (commandStatus == ESL_COMMAND_STATUS_SUCCESS) {
            when (executedCommand) {
                EslCommand.CONNECT -> {
                    val pendingAssign = pendingAssignGroup
                    if (pendingAssign != null) {
                        eslCommandManager?.assignGroup(pendingAssign.first, pendingAssign.second)
                        _viewState.postValue(ViewState.LoadingState(EslCommand.CONFIGURE))
                    } else if (_tagsInfo.value.find {
                            it.tagInfo.bleAddress.uppercase() == pendingConnectionAddress?.uppercase()
                        } == null
                    ) {
                        // new tag, proceed to configure
                        _viewState.postValue(ViewState.IdleState(DialogQuery.CONFIGURE_TAG))
                    } else {
                        // connecting to existing tag, to upload image
                        imageUploadData.value?.let {
                            if (!imageUploadCancelled) {
                                updateTagLedImage(it.slotIndex, it.filename)
                            }
                        }
                    }
                }

                EslCommand.DISCONNECT -> {
                    // Only the disconnect we issued after assign/recovery should advance the queue.
                    // A leftover AP disconnect notify must not complete the *next* in-flight move.
                    if (awaitingMoveDisconnect) {
                        finishMoveStepAndContinue(scheduleNext = true)
                    } else {
                        _viewState.postValue(ViewState.IdleState(null))
                        if (!moveInProgress) {
                            _actionState.postValue(ActionState.CommandSuccess(executedCommand))
                        }
                    }
                    imageUploadData.value?.let {
                        if (it.displayAfterUpload && !imageUploadCancelled) {
                            displayTagLedImage(it.tagIndex, it.slotIndex)
                        }
                        cleanupImageUpload()
                    }
                }

                EslCommand.CONFIGURE -> {
                    val pendingAssign = pendingAssignGroup
                    if (pendingAssign != null) {
                        pendingAssignGroup = null
                        val targetGroupId = groupManager.normalizeGroupId(pendingAssign.second)
                        findTagIndexById(pendingAssign.first)?.let { tagIndex ->
                            val updated = _tagsInfo.value.toMutableList()
                            val current = updated[tagIndex]
                            updated[tagIndex] =
                                current.copy(
                                    tagInfo = current.tagInfo.copy(groupId = targetGroupId),
                                )
                            _tagsInfo.value = updated
                        }
                        // Group Control follows the destination after a successful move.
                        selectGroup(targetGroupId)
                        _actionState.postValue(ActionState.TagMoved(pendingAssign.first, targetGroupId))
                        awaitingMoveDisconnect = true
                        eslCommandManager?.disconnectTag()
                        pendingConnectionAddress = null
                        _viewState.postValue(ViewState.LoadingState(EslCommand.DISCONNECT))
                    } else {
                        pendingConnectionAddress?.let {
                            val tagInfo =
                                TagInfo
                                    .parse(char.value.copyOfRange(2, char.value.size))
                                    .let { info ->
                                        info.copy(groupId = groupManager.normalizeGroupId(info.groupId))
                                    }
                            val tagViewInfo = TagViewInfo(tagInfo, arrayOfNulls(tagInfo.maxImageIndex + 1))

                            _tagsInfo.value = _tagsInfo.value + tagViewInfo
                            _actionState.postValue(ActionState.TagConfigured(tagViewInfo))
                        }

                        pendingConnectionAddress = null
                        _viewState.postValue(ViewState.IdleState(null))
                    }
                }

                EslCommand.TOGGLE_LED -> {
                    if (lastLedCommandWasTimed) {
                        lastLedCommandWasTimed = false
                        awaitingTimedLedScheduleAck = false
                        val time = lastTimedCommandTime
                        val isGroup = pendingAbsoluteLedIsGroup
                        val eslId = pendingAbsoluteLedEslId
                        val groupId = pendingAbsoluteLedGroupId
                        clearPendingAbsoluteLed()
                        _actionState.postValue(consumeTimedCommandScheduled(EslCommand.TOGGLE_LED))
                        val delayMs = time?.let { EslTimedTime.millisUntilNextOccurrence(it) }
                        if (delayMs != null) {
                            if (isGroup) {
                                startGroupLedSyncJob(groupId, delayMs, graceMs = AT_TIME_SYNC_GRACE_MS)
                            } else if (eslId != null) {
                                startLedSyncJob(eslId, delayMs, graceMs = AT_TIME_SYNC_GRACE_MS)
                            }
                        }
                        return
                    }
                    val delayEslId = pendingDelayEslId
                    val delayMs = pendingDelayMs
                    if (delayEslId != null && delayMs != null) {
                        awaitingTimedLedScheduleAck = false
                        clearPendingDelay()
                        _actionState.postValue(consumeTimedCommandScheduled(EslCommand.TOGGLE_LED))
                        startLedSyncJob(
                            delayEslId,
                            delayMs,
                            graceMs = DELAY_SYNC_GRACE_MS,
                        )
                        return
                    }
                    val groupDelayMs = pendingGroupDelayMs
                    if (groupDelayMs != null) {
                        awaitingTimedLedScheduleAck = false
                        val delayGroupId = pendingGroupDelayGroupId
                        clearPendingGroupDelay()
                        _actionState.postValue(consumeTimedCommandScheduled(EslCommand.TOGGLE_LED))
                        startGroupLedSyncJob(
                            delayGroupId,
                            groupDelayMs,
                            graceMs = DELAY_SYNC_GRACE_MS,
                        )
                        return
                    }
                    val resetEslId = pendingResetEslId
                    if (resetEslId != null) {
                        pendingResetEslId = null
                        setTagLedStateByEslId(resetEslId, isOn = false)
                        return
                    }
                    if (pendingGroupReset) {
                        val resetGroupId = pendingGroupResetGroupId
                        pendingGroupReset = false
                        pendingGroupResetGroupId = null
                        applyGroupLedState(isOn = false, filterGroupId = resetGroupId)
                        return
                    }
                    val eslId = char.value[2].toInt()

                    if (isGroupEslId(eslId)) {
                        _groupLedBtnToggled.apply { value = !value }
                        val filterGroupId =
                            if (_demoMode.value == DemoMode.GROUP) _selectedGroupId.value else null

                        _tagsInfo.value =
                            _tagsInfo.value.map {
                                if (filterGroupId == null || it.tagInfo.groupId == filterGroupId) {
                                    it.copy(
                                        tagInfo = it.tagInfo.copy(isLedOn = _groupLedBtnToggled.value),
                                    )
                                } else {
                                    it
                                }
                            }

                        _actionState.postValue(ActionState.GroupLedStateToggled(_groupLedBtnToggled.value))
                    } else {
                        findTagIndexById(eslId)?.let { tagIndex ->
                            val updatedList =
                                _tagsInfo.value.mapIndexed { index, tagViewInfo ->
                                    val newTagInfo =
                                        if (index == tagIndex) {
                                            val isLedOn = tagViewInfo.tagInfo.isLedOn
                                            tagViewInfo.tagInfo.copy(isLedOn = !isLedOn)
                                        } else {
                                            tagViewInfo.tagInfo
                                        }

                                    tagViewInfo.copy(tagInfo = newTagInfo)
                                }

                            _tagsInfo.value = updatedList
                        }
                    }
                }

                EslCommand.LOAD_INFO -> {
                    val tagListItem = TagListItem.parse(char.value.copyOfRange(2, char.value.size))
                    tagListItem.tagInfo?.let { info ->
                        val normalizedInfo =
                            info.copy(
                                groupId = groupManager.normalizeGroupId(info.groupId),
                            )
                        var tagViewInfo =
                            TagViewInfo(
                                normalizedInfo,
                                arrayOfNulls(normalizedInfo.maxImageIndex + 1),
                            )

                        oldTagsInfo.find { it.tagInfo.eslId == normalizedInfo.eslId }?.let { old ->
                            tagViewInfo =
                                tagViewInfo.copy(
                                    tagInfo = normalizedInfo.copy(isLedOn = old.tagInfo.isLedOn),
                                    slotImages = old.slotImages,
                                    isViewExpanded = old.isViewExpanded,
                                )
                        }

                        _tagsInfo.value = _tagsInfo.value + tagViewInfo
                    }

                    if (tagListItem.isLast) {
                        oldTagsInfo = emptyList()
                        _viewState.postValue(ViewState.IdleState(null))
                    }
                }

                EslCommand.UPDATE_IMAGE -> {
                    // apparently there's no additional info here besides command type and success msg
                    imageUploadData.value?.let {
                        val updatedList =
                            _tagsInfo.value.toList().apply {
                                this[it.tagIndex].slotImages[it.slotIndex] = it.uri
                            }

                        _tagsInfo.value = updatedList
                    }
                    _actionState.postValue(ActionState.CommandSuccess(executedCommand))
                    _viewState.postValue(ViewState.IdleState(null))
                    disconnectTag()
                    if (imageUploadData.value?.displayAfterUpload == false) {
                        cleanupImageUpload()
                    }
                }

                EslCommand.DISPLAY_IMAGE -> {
                    if (char.value.last().toInt() == IMAGE_UPLOAD_NO_IMAGE_ERROR) {
                        lastDisplayCommandWasTimed = false
                        _actionState.postValue(ActionState.ImageNotAvailable)
                    } else if (lastDisplayCommandWasTimed) {
                        lastDisplayCommandWasTimed = false
                        _actionState.postValue(consumeTimedCommandScheduled(EslCommand.DISPLAY_IMAGE))
                    } else {
                        _actionState.postValue(ActionState.CommandSuccess(executedCommand))
                    }
                }

                EslCommand.DELETE_TIMED -> {
                    _viewState.postValue(ViewState.IdleState(null))
                    _actionState.postValue(ActionState.CommandSuccess(EslCommand.DELETE_TIMED))
                }

                EslCommand.PING -> {
                    val pingInfo = PingInfo.parse(char.value.copyOfRange(2, char.value.size))
                    val wasSilent = silentPingInFlight
                    silentPingInFlight = false
                    silentPingEslIdInFlight = null

                    val basicStateOk = pingInfo.tlvResponseBasicState == CORRECT_TLV_RESP_BASIC_STATE
                    if (basicStateOk) {
                        val ledState = pingInfo.activeLed
                        val pingedTagIndex = tagsInfo.value.indexOrNull { it.tagInfo.eslId == pingInfo.eslId }

                        pingedTagIndex?.let {
                            val newTagsInfo = _tagsInfo.value.toMutableList()
                            val pingedTag = newTagsInfo[it]
                            val pingedTagInfo = pingedTag.tagInfo

                            newTagsInfo[it] =
                                pingedTag.copy(
                                    tagInfo =
                                        pingedTagInfo.copy(
                                            isLedOn = ledState,
                                            groupId = groupManager.normalizeGroupId(pingInfo.groupId),
                                        ),
                                )
                            _tagsInfo.value = newTagsInfo
                        }
                        refreshGroupLedFromMembers(groupManager.normalizeGroupId(pingInfo.groupId))
                    }

                    if (wasSilent) {
                        val pendingSchedule = pendingToggleSchedule
                        if (pendingSchedule != null) {
                            if (!basicStateOk) {
                                clearPendingToggleSchedule()
                                clearSilentPingState()
                                _viewState.postValue(ViewState.IdleState(null))
                                _actionState.postValue(ActionState.CommandError(EslCommand.TOGGLE_LED))
                                return
                            }
                            pendingSchedule.expectedPingEslIds.remove(pingInfo.eslId)
                            if (pendingSchedule.expectedPingEslIds.isEmpty()) {
                                pendingToggleSchedule = null
                                fireScheduledToggleFromStatus(pendingSchedule)
                            }
                            // LED Now/Delay/At-time never use the modal loader (TOGGLE_LED → "Unknown state").
                            _viewState.postValue(ViewState.IdleState(null))
                            pumpSilentPingQueue()
                        } else {
                            if (basicStateOk &&
                                pingInfo.pendingLedUpdate &&
                                !pingInfo.activeLed &&
                                pingInfo.eslId !in silentPingRetryDone
                            ) {
                                silentPingRetryDone.add(pingInfo.eslId)
                                viewModelScope.launch {
                                    delay(SILENT_PING_RETRY_DELAY_MS)
                                    enqueueSilentPing(
                                        pingInfo.eslId,
                                        groupManager.normalizeGroupId(pingInfo.groupId),
                                    )
                                }
                            }
                            _viewState.postValue(ViewState.IdleState(null))
                            pumpSilentPingQueue()
                        }
                    } else {
                        val actionStateValue =
                            when {
                                basicStateOk -> ActionState.TagPinged(pingInfo)
                                else -> ActionState.CommandError(executedCommand)
                            }
                        _actionState.postValue(actionStateValue)
                        _viewState.postValue(ViewState.IdleState(null))
                    }
                }

                EslCommand.REMOVE -> {
                    viewModelScope.launch {
                        val eslId = removedEslIdChannel.receive()
                        _tagsInfo.value.indexOrNull { it.tagInfo.eslId == eslId }?.let {
                            val updatedList = _tagsInfo.value.toMutableList().apply { removeAt(it) }
                            _tagsInfo.value = updatedList
                        }

                        _actionState.postValue(ActionState.TagRemoved(eslId))
                        _viewState.postValue(ViewState.IdleState(null))
                    }
                }

                else -> {
                    Unit
                }
            }
        }
    }

    private fun handleImageTransferCharacteristicChanged(char: BluetoothGattCharacteristic) {
        if (imageUploadCancelled) return
        val header = char.value.firstOrNull()
        val expectedHeaderValue = 0xef.toByte()
        if (header == expectedHeaderValue) {
            val rawOffset = char.value.sliceArray(IntRange(1, 4))
            val offset = ByteBuffer.wrap(rawOffset).order(ByteOrder.LITTLE_ENDIAN).int

            startTimeoutCount()
            imageUploadData.value?.let {
                val chunkLength = it.packetSize - 1
                val dataRange =
                    IntRange(offset, it.data.size.coerceAtMost(offset + chunkLength) - 1)
                val chunk = it.data.sliceArray(dataRange)
                lastSentImageChunk = byteArrayOf((if (it.data.size - offset <= chunkLength) 1 else 0).toByte()) + chunk
                eslCommandManager?.sendImageWrite(
                    data = chunk,
                    lastChunk = (it.data.size - offset <= chunkLength),
                )

                val percentage = (offset * 100f) / it.data.size
                _viewState.postValue(ViewState.LoadingState(EslCommand.UPDATE_IMAGE, percentage.toInt()))
            }
        } else {
            _viewState.postValue(ViewState.IdleState(null))
            _actionState.postValue(ActionState.CommandError(EslCommand.UPDATE_IMAGE))
            cleanupImageUpload()
            disconnectTag()
        }
    }

    private fun isGroupEslId(rawValue: Int) = rawValue == -1

    private fun findTagIndexById(eslId: Int): Int? = _tagsInfo.value.indexOrNull { it.tagInfo.eslId == eslId }

    fun startTimeoutCount() {
        clearTimeouts()
        timeoutJob = createTimeoutJob()
        timeoutJob.start()
    }

    private fun clearTimeouts() {
        timeoutJob.cancel()
    }

    private fun createTimeoutJob(): Job =
        viewModelScope.launch(start = CoroutineStart.LAZY) {
            delay(if (moveInProgress) MOVE_TIMEOUT else TIMEOUT)
            withContext(Dispatchers.Main.immediate) {
                if (silentPingInFlight) {
                    silentPingInFlight = false
                    silentPingEslIdInFlight = null
                    if (pendingToggleSchedule != null) {
                        clearPendingToggleSchedule()
                        clearSilentPingState()
                        _actionState.postValue(ActionState.CommandError(EslCommand.TOGGLE_LED))
                        return@withContext
                    }
                    pumpSilentPingQueue()
                    return@withContext
                }
                pendingDelayEslId?.let { cancelLedSyncJob(it) }
                clearPendingDelay()
                pendingResetEslId = null
                cancelGroupLedSyncJob()
                clearPendingGroupDelay()
                pendingGroupReset = false
                pendingGroupResetGroupId = null
                clearPendingAbsoluteLed()
                clearPendingToggleSchedule()
                awaitingTimedLedScheduleAck = false
                clearSilentPingState()
                _actionState.postValue(ActionState.Timeout)
            }
        }

    private fun clearPendingDelay() {
        pendingDelayEslId = null
        pendingDelayMs = null
    }

    private fun clearPendingGroupDelay() {
        pendingGroupDelayMs = null
        pendingGroupDelayGroupId = null
    }

    /**
     * Remaining `--delay` ms so wall-clock from user confirm ≈ selected duration.
     * Status ping before the CLI write can consume a large fraction of short presets (5s/10s).
     */
    private fun remainingDelayMsAfterStatusPing(
        delaySeconds: Int,
        requestedAtElapsedRealtime: Long,
    ): Long {
        val requestedMs = delaySeconds * 1000L
        val elapsedMs = SystemClock.elapsedRealtime() - requestedAtElapsedRealtime
        return (requestedMs - elapsedMs).coerceAtLeast(0L)
    }

    private fun rememberAbsoluteLed(
        isGroup: Boolean,
        eslId: Int?,
        groupId: Int?,
        turnOn: Boolean,
    ) {
        pendingAbsoluteLedIsGroup = isGroup
        pendingAbsoluteLedEslId = eslId
        pendingAbsoluteLedGroupId = groupId
        pendingAbsoluteLedTurnOn = turnOn
    }

    private fun clearPendingAbsoluteLed() {
        pendingAbsoluteLedIsGroup = false
        pendingAbsoluteLedEslId = null
        pendingAbsoluteLedGroupId = null
        pendingAbsoluteLedTurnOn = true
    }

    private fun clearPendingAbsoluteLedForTag(eslId: Int) {
        if (!pendingAbsoluteLedIsGroup && pendingAbsoluteLedEslId == eslId) {
            clearPendingAbsoluteLed()
        }
    }

    private fun clearPendingAbsoluteLedForGroup() {
        if (pendingAbsoluteLedIsGroup) {
            clearPendingAbsoluteLed()
        }
    }

    private fun setTagLedStateByEslId(
        eslId: Int,
        isOn: Boolean,
    ) {
        _tagsInfo.value =
            _tagsInfo.value.map { tagViewInfo ->
                if (tagViewInfo.tagInfo.eslId == eslId) {
                    tagViewInfo.copy(tagInfo = tagViewInfo.tagInfo.copy(isLedOn = isOn))
                } else {
                    tagViewInfo
                }
            }
    }

    private fun applyGroupLedState(
        isOn: Boolean,
        filterGroupId: Int?,
    ) {
        _groupLedBtnToggled.value = isOn
        _tagsInfo.value =
            _tagsInfo.value.map {
                if (filterGroupId == null || it.tagInfo.groupId == filterGroupId) {
                    it.copy(tagInfo = it.tagInfo.copy(isLedOn = isOn))
                } else {
                    it
                }
            }
        _actionState.postValue(ActionState.GroupLedStateToggled(isOn))
    }

    private fun startLedSyncJob(
        eslId: Int,
        delayMs: Long,
        graceMs: Long,
    ) {
        cancelLedSyncJob(eslId)
        ledSyncJobs[eslId] =
            viewModelScope.launch {
                delay(delayMs + graceMs)
                val tag = _tagsInfo.value.firstOrNull { it.tagInfo.eslId == eslId }?.tagInfo
                if (tag != null) {
                    enqueueSilentPing(tag.eslId, tag.groupId)
                }
                ledSyncJobs.remove(eslId)
            }
    }

    private fun cancelLedSyncJob(eslId: Int) {
        ledSyncJobs.remove(eslId)?.cancel()
    }

    private fun cancelAllLedSyncJobs() {
        ledSyncJobs.values.forEach { it.cancel() }
        ledSyncJobs.clear()
    }

    private fun startGroupLedSyncJob(
        filterGroupId: Int?,
        delayMs: Long,
        graceMs: Long,
    ) {
        cancelGroupLedSyncJob()
        groupLedSyncJob =
            viewModelScope.launch {
                delay(delayMs + graceMs)
                _tagsInfo.value
                    .filter { filterGroupId == null || it.tagInfo.groupId == filterGroupId }
                    .forEach { enqueueSilentPing(it.tagInfo.eslId, it.tagInfo.groupId) }
                groupLedSyncJob = null
            }
    }

    private fun cancelGroupLedSyncJob() {
        groupLedSyncJob?.cancel()
        groupLedSyncJob = null
    }

    private fun beginTagToggleSchedule(
        tag: TagInfo,
        delaySeconds: Int?,
        time: String?,
    ) {
        cancelLedSyncJob(tag.eslId)
        removeSilentPingForEslId(tag.eslId)
        clearPendingAbsoluteLedForTag(tag.eslId)
        if (pendingDelayEslId == tag.eslId) clearPendingDelay()
        pendingResetEslId = null
        clearPendingToggleSchedule()
        pendingToggleSchedule =
            PendingToggleSchedule(
                isGroup = false,
                eslId = tag.eslId,
                groupId = tag.groupId,
                delaySeconds = delaySeconds,
                time = time,
                expectedPingEslIds = mutableSetOf(tag.eslId),
            )
        enqueueSilentPing(tag.eslId, tag.groupId)
    }

    private fun beginGroupToggleSchedule(
        groupId: Int?,
        delaySeconds: Int?,
        time: String?,
    ) {
        cancelGroupLedSyncJob()
        clearPendingGroupDelay()
        clearPendingAbsoluteLedForGroup()
        pendingGroupReset = false
        pendingGroupResetGroupId = null
        clearPendingToggleSchedule()
        clearSilentPingState()
        val members = _tagsInfo.value.filter { groupId == null || it.tagInfo.groupId == groupId }
        if (members.isEmpty()) {
            _actionState.postValue(ActionState.CommandError(EslCommand.TOGGLE_LED))
            return
        }
        pendingToggleSchedule =
            PendingToggleSchedule(
                isGroup = true,
                eslId = null,
                groupId = groupId,
                delaySeconds = delaySeconds,
                time = time,
                expectedPingEslIds = members.map { it.tagInfo.eslId }.toMutableSet(),
            )
        members.forEach { enqueueSilentPing(it.tagInfo.eslId, it.tagInfo.groupId) }
    }

    private fun fireScheduledToggleFromStatus(schedule: PendingToggleSchedule) {
        val manager =
            eslCommandManager ?: run {
                _actionState.postValue(ActionState.CommandError(EslCommand.TOGGLE_LED))
                return
            }
        if (schedule.isGroup) {
            val members =
                _tagsInfo.value.filter {
                    schedule.groupId == null || it.tagInfo.groupId == schedule.groupId
                }
            val targetOn = !members.any { it.tagInfo.isLedOn }
            val delaySec = schedule.delaySeconds
            val time = schedule.time
            when {
                delaySec != null && delaySec > 0 -> {
                    val remainingMs =
                        remainingDelayMsAfterStatusPing(
                            delaySec,
                            schedule.requestedAtElapsedRealtime,
                        )
                    lastLedCommandWasTimed = false
                    lastSentCommand = EslCommand.TOGGLE_LED
                    if (remainingMs > 0L) {
                        pendingGroupDelayMs = remainingMs
                        pendingGroupDelayGroupId = schedule.groupId
                        rememberTimedCommand("${delaySec}s", schedule.groupId)
                        awaitingTimedLedScheduleAck = true
                        manager.toggleAllLeds(
                            shouldSubmitStateOn = targetOn,
                            groupId = schedule.groupId,
                            delayMs = remainingMs,
                        )
                    } else {
                        // Status ping already consumed the full delay — fire immediately.
                        awaitingTimedLedScheduleAck = false
                        manager.toggleAllLeds(
                            shouldSubmitStateOn = targetOn,
                            groupId = schedule.groupId,
                        )
                    }
                }

                !time.isNullOrBlank() -> {
                    rememberAbsoluteLed(
                        isGroup = true,
                        eslId = null,
                        groupId = schedule.groupId,
                        turnOn = targetOn,
                    )
                    rememberTimedCommand(time, schedule.groupId)
                    lastLedCommandWasTimed = true
                    lastSentCommand = EslCommand.TOGGLE_LED
                    awaitingTimedLedScheduleAck = true
                    manager.toggleAllLeds(
                        shouldSubmitStateOn = targetOn,
                        groupId = schedule.groupId,
                        time = time,
                    )
                }

                else -> {
                    _actionState.postValue(ActionState.CommandError(EslCommand.TOGGLE_LED))
                }
            }
            return
        }

        val eslId =
            schedule.eslId ?: run {
                _actionState.postValue(ActionState.CommandError(EslCommand.TOGGLE_LED))
                return
            }
        val tag =
            _tagsInfo.value.firstOrNull { it.tagInfo.eslId == eslId }?.tagInfo ?: run {
                _actionState.postValue(ActionState.CommandError(EslCommand.TOGGLE_LED))
                return
            }
        val targetOn = !tag.isLedOn
        val delaySec = schedule.delaySeconds
        val time = schedule.time
        when {
            delaySec != null && delaySec > 0 -> {
                val remainingMs =
                    remainingDelayMsAfterStatusPing(
                        delaySec,
                        schedule.requestedAtElapsedRealtime,
                    )
                lastLedCommandWasTimed = false
                lastSentCommand = EslCommand.TOGGLE_LED
                if (remainingMs > 0L) {
                    pendingDelayEslId = tag.eslId
                    pendingDelayMs = remainingMs
                    rememberTimedCommand("${delaySec}s", tag.groupId)
                    awaitingTimedLedScheduleAck = true
                    manager.toggleLed(
                        shouldSubmitStateOn = targetOn,
                        eslId = tag.eslId,
                        groupId = tag.groupId,
                        delayMs = remainingMs,
                    )
                } else {
                    // Status ping already consumed the full delay — fire immediately.
                    awaitingTimedLedScheduleAck = false
                    manager.toggleLed(
                        shouldSubmitStateOn = targetOn,
                        eslId = tag.eslId,
                        groupId = tag.groupId,
                    )
                }
            }

            !time.isNullOrBlank() -> {
                rememberAbsoluteLed(
                    isGroup = false,
                    eslId = tag.eslId,
                    groupId = tag.groupId,
                    turnOn = targetOn,
                )
                rememberTimedCommand(time, tag.groupId)
                lastLedCommandWasTimed = true
                lastSentCommand = EslCommand.TOGGLE_LED
                awaitingTimedLedScheduleAck = true
                manager.toggleLed(
                    shouldSubmitStateOn = targetOn,
                    eslId = tag.eslId,
                    groupId = tag.groupId,
                    time = time,
                )
            }

            else -> {
                _actionState.postValue(ActionState.CommandError(EslCommand.TOGGLE_LED))
            }
        }
    }

    private fun isTimedLedInProgressForTag(eslId: Int): Boolean {
        if (ledSyncJobs.containsKey(eslId)) return true
        if (pendingDelayEslId == eslId) return true
        if (!pendingAbsoluteLedIsGroup && pendingAbsoluteLedEslId == eslId) return true
        val pending = pendingToggleSchedule ?: return false
        return !pending.isGroup && pending.eslId == eslId
    }

    private fun isTimedLedInProgressForGroup(groupId: Int?): Boolean {
        if (groupLedSyncJob != null) return true
        if (pendingGroupDelayMs != null) {
            val pendingGroup = pendingGroupDelayGroupId
            if (groupId == null || pendingGroup == null || pendingGroup == groupId) return true
        }
        if (pendingAbsoluteLedIsGroup) {
            val pendingGroup = pendingAbsoluteLedGroupId
            if (groupId == null || pendingGroup == null || pendingGroup == groupId) return true
        }
        val pending = pendingToggleSchedule ?: return false
        if (!pending.isGroup) return false
        return groupId == null || pending.groupId == null || pending.groupId == groupId
    }

    private fun clearPendingToggleSchedule() {
        pendingToggleSchedule = null
    }

    private fun enqueueSilentPing(
        eslId: Int,
        groupId: Int?,
    ) {
        if (silentPingQueue.any { it.first == eslId }) return
        if (silentPingInFlight && silentPingEslIdInFlight == eslId) return
        silentPingQueue.addLast(eslId to groupId)
        pumpSilentPingQueue()
    }

    private fun removeSilentPingForEslId(eslId: Int) {
        silentPingQueue.removeAll { it.first == eslId }
        silentPingRetryDone.remove(eslId)
        if (silentPingEslIdInFlight == eslId) {
            // Response may still arrive; do not treat as silent if we supersede.
            silentPingInFlight = false
            silentPingEslIdInFlight = null
        }
    }

    private fun clearSilentPingState() {
        silentPingQueue.clear()
        silentPingInFlight = false
        silentPingEslIdInFlight = null
        silentPingRetryDone.clear()
        silentPingBusyRetryJob?.cancel()
        silentPingBusyRetryJob = null
    }

    private fun isBusyForSilentPing(): Boolean {
        if (moveInProgress || moveQueue.isNotEmpty()) return true
        if (imageUploadData.value != null) return true
        val state = _viewState.value
        return state is ViewState.LoadingState
    }

    private fun pumpSilentPingQueue() {
        if (silentPingInFlight) return
        if (silentPingQueue.isEmpty()) return
        if (isBusyForSilentPing()) {
            silentPingBusyRetryJob?.cancel()
            silentPingBusyRetryJob =
                viewModelScope.launch {
                    delay(SILENT_PING_BUSY_RETRY_MS)
                    pumpSilentPingQueue()
                }
            return
        }
        val next = silentPingQueue.removeFirstOrNull() ?: return
        val manager = eslCommandManager ?: return
        silentPingInFlight = true
        silentPingEslIdInFlight = next.first
        lastSentCommand = EslCommand.PING
        manager.pingTag(next.first, next.second)
    }

    private fun refreshGroupLedFromMembers(groupId: Int) {
        if (_demoMode.value != DemoMode.GROUP) return
        val members = _tagsInfo.value.filter { it.tagInfo.groupId == groupId }
        if (members.isEmpty()) return
        val anyOn = members.any { it.tagInfo.isLedOn }
        if (_groupLedBtnToggled.value == anyOn) return
        _groupLedBtnToggled.value = anyOn
        _actionState.postValue(ActionState.GroupLedStateToggled(anyOn))
    }

    data class TagViewInfo(
        val tagInfo: TagInfo,
        val slotImages: Array<Uri?>,
        var isViewExpanded: Boolean = false,
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (javaClass != other?.javaClass) return false

            other as TagViewInfo

            if (tagInfo != other.tagInfo) return false
            if (!slotImages.contentEquals(other.slotImages)) return false
            if (isViewExpanded != other.isViewExpanded) return false

            return true
        }

        override fun hashCode(): Int {
            var result = tagInfo.hashCode()
            result = 31 * result + slotImages.contentHashCode()
            result = 31 * result + isViewExpanded.hashCode()
            return result
        }
    }

    sealed class ViewState {
        data class IdleState(
            val dialogQuery: DialogQuery?,
        ) : ViewState()

        data class LoadingState(
            val commandBeingExecuted: EslCommand,
            val arg: Int? = null,
        ) : ViewState()
    }

    sealed class ActionState {
        data class CommandSuccess(
            val commandExecuted: EslCommand,
        ) : ActionState()

        data class CommandError(
            val failedCommand: EslCommand?,
        ) : ActionState()

        data class TagConfigured(
            val configuredTag: TagViewInfo,
        ) : ActionState()

        object TagAlreadyExists : ActionState()

        data class GroupLedStateToggled(
            val isGroupLedOn: Boolean,
        ) : ActionState()

        data class TagPinged(
            val pingInfo: PingInfo,
        ) : ActionState()

        data class TagRemoved(
            val eslId: Int,
        ) : ActionState()

        data class TagMoved(
            val eslId: Int,
            val groupId: Int,
        ) : ActionState()

        data class TimedCommandScheduled(
            val command: EslCommand,
            val time: String,
            val groupId: Int? = null,
        ) : ActionState()

        /** Delay/At-time rejected because a timed LED is already queued locally/on AP. */
        object TimedCommandInProgress : ActionState()

        data class UploadCancelled(
            val reason: CancelReason,
        ) : ActionState()

        object ImageNotAvailable : ActionState()

        object Timeout : ActionState()
    }

    enum class DialogQuery {
        CONFIGURE_TAG,
    }

    enum class CancelReason {
        USER_CANCELLED,
        TIMEOUT,
        ACCESS_POINT_ERROR,
        UNKNOWN,
    }

    companion object {
        private const val ESL_COMMAND_STATUS_SUCCESS = 0x00
        private const val ESL_COMMAND_STATUS_FAILURE = 0x01

        private const val IMAGE_UPLOAD_NO_IMAGE_ERROR = 0x05

        private val TIMEOUT = 10.seconds
        private val MOVE_TIMEOUT = 25.seconds
        private const val MOVE_SETTLE_DELAY_MS = 400L

        /** Extra wait after relative Delay before silent ping (AP settle). */
        private const val DELAY_SYNC_GRACE_MS = 500L

        /** Extra wait after At-time (phone vs AP clock skew). */
        private const val AT_TIME_SYNC_GRACE_MS = 1500L
        private const val SILENT_PING_RETRY_DELAY_MS = 2500L
        private const val SILENT_PING_BUSY_RETRY_MS = 500L
    }

    fun showImageUpdateCanceledDialog(context: Context) {
        val builder = AlertDialog.Builder(context)
        builder
            .setMessage(context.getString(com.siliconlabs.bledemo.R.string.esl_image_update_canceled))
            .setPositiveButton(android.R.string.ok) { dialog, _ ->
                dialog.dismiss()
            }
        builder.create().show()
    }

    fun handleCancelUploadImage(context: Context) {
        forceAbortImageUpload()
        _actionState.postValue(ActionState.UploadCancelled(CancelReason.USER_CANCELLED))
        showImageUpdateCanceledDialog(context)
    }

    /** Best-effort stop used when leaving the demo screen (iOS forceAbort parity). */
    fun forceAbortImageUpload() {
        if (imageUploadData.value == null) return
        imageUploadCancelled = true
        eslCommandManager?.cancelImageTransfer()
        _viewState.postValue(ViewState.IdleState(null))
        lastSentImageChunk = null
        imageUploadData.postValue(null)
        disconnectTag()
        imageUploadCancelled = false
    }
}
