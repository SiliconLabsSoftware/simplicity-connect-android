package com.siliconlabs.bledemo.features.demo.esl_demo.fragments

import android.annotation.SuppressLint
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.content.Context
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.View
import android.webkit.MimeTypeMap
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import by.kirich1409.viewbindingdelegate.viewBinding
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.base.activities.BaseActivity
import com.siliconlabs.bledemo.bluetooth.ble.TimeoutGattCallback
import com.siliconlabs.bledemo.bluetooth.services.BluetoothService
import com.siliconlabs.bledemo.common.other.CardViewListDecoration
import com.siliconlabs.bledemo.databinding.FragmentEslTagDataBinding
import com.siliconlabs.bledemo.features.demo.esl_demo.activities.EslDemoActivity
import com.siliconlabs.bledemo.features.demo.esl_demo.adapters.TagInfoAdapter
import com.siliconlabs.bledemo.features.demo.esl_demo.dialogs.EslDisplayImageDialog
import com.siliconlabs.bledemo.features.demo.esl_demo.dialogs.EslLedDelayBottomSheet
import com.siliconlabs.bledemo.features.demo.esl_demo.dialogs.EslLoadedImagesDialog
import com.siliconlabs.bledemo.features.demo.esl_demo.dialogs.EslLoadingDialog
import com.siliconlabs.bledemo.features.demo.esl_demo.dialogs.EslMoveTagBottomSheet
import com.siliconlabs.bledemo.features.demo.esl_demo.dialogs.EslPingInfoDialog
import com.siliconlabs.bledemo.features.demo.esl_demo.dialogs.EslPromptDialog
import com.siliconlabs.bledemo.features.demo.esl_demo.dialogs.EslRemoveTagDialog
import com.siliconlabs.bledemo.features.demo.esl_demo.dialogs.EslScheduleLedBottomSheet
import com.siliconlabs.bledemo.features.demo.esl_demo.dialogs.EslUploadImageDialog
import com.siliconlabs.bledemo.features.demo.esl_demo.model.EslCommand
import com.siliconlabs.bledemo.features.demo.esl_demo.model.EslCommandManager
import com.siliconlabs.bledemo.features.demo.esl_demo.model.EslDemoGroupManager
import com.siliconlabs.bledemo.features.demo.esl_demo.model.EslTimedTime
import com.siliconlabs.bledemo.features.demo.esl_demo.model.ImageUploadData
import com.siliconlabs.bledemo.features.demo.esl_demo.model.PingInfo
import com.siliconlabs.bledemo.features.demo.esl_demo.model.QrCodeData
import com.siliconlabs.bledemo.features.demo.esl_demo.viewmodels.EslDemoViewModel
import com.siliconlabs.bledemo.utils.Constants
import com.siliconlabs.bledemo.utils.CustomToastManager
import com.siliconlabs.bledemo.utils.showOnce
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.Calendar
import java.util.Locale

class TagDataFragment :
    Fragment(R.layout.fragment_esl_tag_data),
    EslLoadingDialog.EslLoadingCallBack {
    private var saveImageIndex: Int? = null
    private var lastPingTagIndex: Int? = null
    private val binding by viewBinding(FragmentEslTagDataBinding::bind)
    private val viewModel by viewModels<EslDemoViewModel>()

    private lateinit var tagInfoAdapter: TagInfoAdapter

    private var eslLoadingDialog: EslLoadingDialog? = null
    private var chunkSize: Int = with(Constants) { MIN_ALLOWED_MTU - ATT_HEADER_SIZE }

    private var callBackESLLoadingDialog: EslLoadingDialog.EslLoadingCallBack? = null

    /**
     * AP image_update is per connected tag / one transfer at a time.
     * Queues cover: multiple slots on one tag, and group fan-out across members.
     */
    private data class QueuedImageUpload(
        val tagIndex: Int,
        val slotIndex: Int,
        val uri: Uri,
        val displayAfterUpload: Boolean,
        /** First item after configure can skip connect (tag already connected). */
        val alreadyConnected: Boolean = false,
    )

    private val pendingImageUploadQueue: ArrayDeque<QueuedImageUpload> = ArrayDeque()

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)

        initNoTagsContainer()
        setupUiListeners()
        setupRecyclerView()
        setupDataObservers()
        setupMoveTagResultListener()
        setupScheduleLedResultListeners()
    }

    /** Called from activity mode tabs (Range Test–style). UI selection stays in the activity. */
    fun setDemoMode(mode: EslDemoViewModel.DemoMode) {
        viewModel.setDemoMode(mode)
    }

    override fun onDestroyView() {
        abortInFlightUpload()
        super.onDestroyView()
    }

    override fun onAttach(context: Context) {
        super.onAttach(context)
        try {
            callBackESLLoadingDialog = this
        } catch (e: Exception) {
            Log.e("TAG_DATA_FRAGMENT", "${e.message}")
        }
    }

    fun abortInFlightUpload() {
        viewModel.forceAbortImageUpload()
        clearPendingImageUploadQueue()
    }

    private fun setupUiListeners() {
        binding.apply {
            ibEslGroupLed.setOnClickListener {
                if (!requireSelectedGroupHasMembers()) return@setOnClickListener
                showScheduleLedSheetForGroup()
            }
            ibEslUploadImage.setOnClickListener {
                if (!requireSelectedGroupHasMembers()) return@setOnClickListener
                showImageUploadDialog(
                    arrayOfNulls(GROUP_DISPLAY_SLOTS_COUNT),
                    loadedImagesDialogGroupCallback,
                )
            }
            ibEslDisplayImage.setOnClickListener {
                if (!requireSelectedGroupHasMembers()) return@setOnClickListener
                showImageDisplayDialog(
                    arrayOfNulls(GROUP_DISPLAY_SLOTS_COUNT),
                    loadedImagesDialogGroupCallback,
                )
            }
            ibEslGroupControlInfo.setOnClickListener {
                showGroupControlInfoDialog()
            }
        }
    }

    /** Group Control no-ops when the selected group has no tags. */
    private fun requireSelectedGroupHasMembers(): Boolean {
        if (viewModel.membersOfSelectedGroup().isNotEmpty()) return true
        (requireActivity() as BaseActivity).showMessage(getString(R.string.esl_group_empty))
        return false
    }

    private fun setupMoveTagResultListener() {
        childFragmentManager.setFragmentResultListener(
            EslMoveTagBottomSheet.REQUEST_KEY,
            viewLifecycleOwner,
        ) { _, bundle ->
            val tagIndex = bundle.getInt(EslMoveTagBottomSheet.RESULT_TAG_INDEX, -1)
            val groupId = bundle.getInt(EslMoveTagBottomSheet.RESULT_GROUP_ID, -1)
            if (tagIndex < 0 || groupId < 0) return@setFragmentResultListener
            viewModel.moveTag(tagIndex, groupId)
        }
    }

    private fun setupScheduleLedResultListeners() {
        childFragmentManager.setFragmentResultListener(
            EslScheduleLedBottomSheet.REQUEST_KEY,
            viewLifecycleOwner,
        ) { _, bundle ->
            val scope =
                bundle.getString(EslScheduleLedBottomSheet.RESULT_SCOPE)
                    ?: EslScheduleLedBottomSheet.SCOPE_TAG
            val tagIndex = bundle.getInt(EslScheduleLedBottomSheet.RESULT_TAG_INDEX, -1)
            val action = bundle.getString(EslScheduleLedBottomSheet.RESULT_ACTION)
            if (scope == EslScheduleLedBottomSheet.SCOPE_GROUP) {
                if (!requireSelectedGroupHasMembers()) return@setFragmentResultListener
                when (action) {
                    EslScheduleLedBottomSheet.ACTION_NOW -> {
                        val targetState = !viewModel.isGroupLedOn()
                        (activity as? EslDemoActivity)?.logGroupLedState(targetState)
                        viewModel.toggleAllLeds()
                    }

                    EslScheduleLedBottomSheet.ACTION_DELAY -> {
                        EslLedDelayBottomSheet
                            .newInstanceForGroup()
                            .showOnce(childFragmentManager, EslLedDelayBottomSheet.FRAGMENT_TAG)
                    }

                    EslScheduleLedBottomSheet.ACTION_AT_TIME -> {
                        showScheduleLedTimePickerForGroup()
                    }

                    EslScheduleLedBottomSheet.ACTION_RESET -> {
                        viewModel.resetAllLeds()
                    }
                }
                return@setFragmentResultListener
            }
            if (tagIndex < 0) return@setFragmentResultListener
            when (action) {
                EslScheduleLedBottomSheet.ACTION_NOW -> {
                    viewModel.toggleLed(tagIndex)
                }

                EslScheduleLedBottomSheet.ACTION_DELAY -> {
                    EslLedDelayBottomSheet
                        .newInstance(tagIndex)
                        .showOnce(childFragmentManager, EslLedDelayBottomSheet.FRAGMENT_TAG)
                }

                EslScheduleLedBottomSheet.ACTION_AT_TIME -> {
                    showScheduleLedTimePicker(tagIndex)
                }

                EslScheduleLedBottomSheet.ACTION_RESET -> {
                    viewModel.resetLed(tagIndex)
                }
            }
        }
        childFragmentManager.setFragmentResultListener(
            EslLedDelayBottomSheet.REQUEST_KEY,
            viewLifecycleOwner,
        ) { _, bundle ->
            val scope =
                bundle.getString(EslLedDelayBottomSheet.RESULT_SCOPE)
                    ?: EslLedDelayBottomSheet.SCOPE_TAG
            val delaySeconds = bundle.getInt(EslLedDelayBottomSheet.RESULT_DURATION_SECONDS, -1)
            if (delaySeconds <= 0) return@setFragmentResultListener
            if (scope == EslLedDelayBottomSheet.SCOPE_GROUP) {
                if (!requireSelectedGroupHasMembers()) return@setFragmentResultListener
                viewModel.scheduleAllLedsAfterDelay(delaySeconds)
                return@setFragmentResultListener
            }
            val tagIndex = bundle.getInt(EslLedDelayBottomSheet.RESULT_TAG_INDEX, -1)
            if (tagIndex < 0) return@setFragmentResultListener
            viewModel.scheduleLedAfterDelay(tagIndex, delaySeconds)
        }
    }

    private fun setupRecyclerView() {
        tagInfoAdapter = TagInfoAdapter(adapterListener)

        binding.rvTagInfoList.apply {
            adapter = tagInfoAdapter
            layoutManager = LinearLayoutManager(requireContext(), RecyclerView.VERTICAL, false)
            addItemDecoration(CardViewListDecoration())

            val itemAnimator = itemAnimator as SimpleItemAnimator
            itemAnimator.supportsChangeAnimations = false
        }
    }

    private fun setupDataObservers() {
        viewModel.viewState.observe(viewLifecycleOwner) { state ->
            when (state) {
                is EslDemoViewModel.ViewState.IdleState -> {
                    dismissLoadingDialog()
                    state.dialogQuery?.let {
                        if (it == EslDemoViewModel.DialogQuery.CONFIGURE_TAG) {
                            (activity as? EslDemoActivity)?.logProvisioningState()
                        }
                        EslPromptDialog(it, eslPromptDialogCallback)
                            .showOnce(childFragmentManager, ESL_DIALOG_TAG)
                    }
                }

                is EslDemoViewModel.ViewState.LoadingState -> {
                    if (state.commandBeingExecuted == EslCommand.UPDATE_IMAGE) {
                        val uploadData = viewModel.imageUploadData.value
                        val totalBytes = uploadData?.data?.size ?: 0
                        val percent = state.arg?.toFloat() ?: 0f
                        if (percent.toInt() == 0) {
                            (activity as? EslDemoActivity)?.resetImageTransferProgressLogging()
                        }
                        if (totalBytes > 0) {
                            val transferredBytes = ((percent / 100f) * totalBytes).toInt()
                            (activity as? EslDemoActivity)?.logImageTransferProgress(
                                transferredBytes = transferredBytes,
                                totalBytes = totalBytes,
                                percent = (transferredBytes * 100f) / totalBytes,
                                chunkData = viewModel.lastSentImageChunk,
                            )
                        }
                    }
                    showLoadingDialog(state.commandBeingExecuted, state.arg)
                }
            }
        }

        viewModel.actionState.observe(viewLifecycleOwner) { state ->
            when (state) {
                is EslDemoViewModel.ActionState.CommandSuccess -> {
                    if (state.commandExecuted == EslCommand.UPDATE_IMAGE) {
                        viewModel.imageUploadData.value?.let { uploadData ->
                            val totalBytes = uploadData.data.size
                            (activity as? EslDemoActivity)?.logImageTransferProgress(
                                transferredBytes = totalBytes,
                                totalBytes = totalBytes,
                                percent = 100f,
                                chunkData = viewModel.lastSentImageChunk,
                            )
                        }
                        (activity as? EslDemoActivity)?.resetImageTransferProgressLogging()
                    }
                    if (state.commandExecuted == EslCommand.DISCONNECT) {
                        maybeContinueImageUploadQueue()
                    }
                    if (state.commandExecuted == EslCommand.DELETE_TIMED) {
                        (activity as? EslDemoActivity)?.logDeleteTimed(succeeded = true)
                    }
                    (requireActivity() as BaseActivity)
                        .showMessage(getSuccessMessage(state.commandExecuted))
                }

                is EslDemoViewModel.ActionState.CommandError -> {
                    if (state.failedCommand == EslCommand.UPDATE_IMAGE) {
                        (activity as? EslDemoActivity)?.resetImageTransferProgressLogging()
                        (activity as? EslDemoActivity)?.logImageUploadFailed(
                            R.string.activity_log_esl_error_command_failure,
                        )
                    }
                    if (state.failedCommand == EslCommand.DELETE_TIMED) {
                        (activity as? EslDemoActivity)?.logDeleteTimed(succeeded = false)
                    }
                    if (pendingImageUploadQueue.isNotEmpty()) {
                        clearPendingImageUploadQueue()
                    }
                    (requireActivity() as BaseActivity)
                        .showMessage(getErrorMessage(state.failedCommand))
                }

                is EslDemoViewModel.ActionState.TagAlreadyExists -> {
                    (requireActivity() as BaseActivity)
                        .showMessage(getString(R.string.tag_already_provisioned_message))
                }

                is EslDemoViewModel.ActionState.TagConfigured -> {
                    toggleMainContainer(isAnyTagConfigured = true)

                    viewModel.getTagIndex(state.configuredTag)?.let {
                        showImageUploadDialog(
                            viewModel.getImageArray(it),
                            uploadImageAfterTagConfigureCallback(it),
                        )
                    }
                }

                is EslDemoViewModel.ActionState.GroupLedStateToggled -> {
                    toggleGroupLedImage(state.isGroupLedOn)
                }

                is EslDemoViewModel.ActionState.TagPinged -> {
                    showPingDialog(state.pingInfo)
                }

                is EslDemoViewModel.ActionState.TagRemoved -> {
                    (activity as? EslDemoActivity)?.logTagUnassociated(state.eslId)
                    handleTagRemove()
                }

                is EslDemoViewModel.ActionState.TagMoved -> {
                    val groupName =
                        getString(
                            R.string.esl_group_name,
                            EslDemoGroupManager.displayOrdinal(state.groupId),
                        )
                    (activity as? EslDemoActivity)?.logTagMoved(state.eslId, groupName)
                    (requireActivity() as BaseActivity)
                        .showMessage(getString(R.string.esl_move_tag_success, groupName))
                }

                is EslDemoViewModel.ActionState.TimedCommandScheduled -> {
                    val groupLabel =
                        state.groupId?.let {
                            getString(R.string.esl_group_name, EslDemoGroupManager.displayOrdinal(it))
                        }
                    (activity as? EslDemoActivity)?.logTimedCommandScheduled(
                        commandName = state.command.message,
                        time = state.time,
                        groupLabel = groupLabel,
                    )
                    (requireActivity() as BaseActivity)
                        .showMessage(getString(R.string.esl_timed_scheduled_success))
                }

                is EslDemoViewModel.ActionState.TimedCommandInProgress -> {
                    val message = getString(R.string.esl_timed_led_in_progress)
                    CustomToastManager.showError(requireActivity(), message)
                }

                is EslDemoViewModel.ActionState.ImageNotAvailable -> {
                    (requireActivity() as BaseActivity)
                        .showMessage(getString(R.string.no_image_to_display))
                }

                is EslDemoViewModel.ActionState.Timeout -> {
                    if (isImageUploadInFlight()) {
                        (activity as? EslDemoActivity)?.logImageUploadFailed(
                            R.string.activity_log_esl_error_timeout,
                        )
                    }
                    handleTimeout()
                }

                is EslDemoViewModel.ActionState.UploadCancelled -> {
                    clearPendingImageUploadQueue()
                    (activity as? EslDemoActivity)?.resetImageTransferProgressLogging()
                    (activity as? EslDemoActivity)?.logImageUploadCancelled()
                }

                else -> {
                    Unit
                }
            }
        }

        lifecycleScope.launch {
            combine(
                viewModel.tagsInfo,
                viewModel.demoMode,
                viewModel.selectedGroupId,
            ) { tags, mode, selectedGroupId ->
                Triple(tags, mode, selectedGroupId)
            }.collect { (tags, mode, selectedGroupId) ->
                toggleMainContainer(tags.isNotEmpty())
                updateModeUi(mode, selectedGroupId)
                tagInfoAdapter.submitList(buildAdapterRows(tags, mode, selectedGroupId))
            }
        }
    }

    private fun updateModeUi(
        mode: EslDemoViewModel.DemoMode,
        selectedGroupId: Int,
    ) {
        val isGroupMode = mode == EslDemoViewModel.DemoMode.GROUP
        // iOS parity: Group control bar only in Group tab; One-to-One is per-tag actions only.
        binding.eslGroupControlSection.visibility = if (isGroupMode) View.VISIBLE else View.GONE
        binding.ibEslUploadImage.visibility = View.GONE
        binding.ibEslUploadImage.isEnabled = false
        binding.ibEslGroupControlInfo.visibility = if (isGroupMode) View.VISIBLE else View.GONE
        binding.tvEslControlGroupLabel.text =
            if (isGroupMode) {
                getString(
                    R.string.esl_group_control_title,
                    EslDemoGroupManager.displayOrdinal(selectedGroupId),
                )
            } else {
                getString(R.string.esl_label_control_group)
            }
        binding.tvEslListSectionTitle.text =
            if (isGroupMode) {
                getString(R.string.esl_label_groups)
            } else {
                getString(R.string.esl_label_configured_tags)
            }
    }

    private fun buildAdapterRows(
        tags: List<EslDemoViewModel.TagViewInfo>,
        mode: EslDemoViewModel.DemoMode,
        selectedGroupId: Int,
    ): List<TagInfoAdapter.Row> {
        return if (mode == EslDemoViewModel.DemoMode.GROUP) {
            buildList {
                viewModel.groupManager.allGroups().forEach { group ->
                    val members = tags.filter { it.tagInfo.groupId == group.id }
                    add(
                        TagInfoAdapter.Row.Header(
                            group = group,
                            isSelected = group.id == selectedGroupId,
                            memberCount = members.size,
                        ),
                    )
                    members.forEach { tagViewInfo ->
                        val index = tags.indexOfFirst { it.tagInfo.eslId == tagViewInfo.tagInfo.eslId }
                        if (index < 0) return@forEach
                        add(
                            TagInfoAdapter.Row.Tag(
                                tagViewInfo = tagViewInfo,
                                absoluteIndex = index,
                                groupName =
                                    getString(
                                        R.string.esl_group_name,
                                        EslDemoGroupManager.displayOrdinal(group.id),
                                    ),
                                showMoveAction = true,
                                compactGroupStyle = true,
                            ),
                        )
                    }
                }
            }
        } else {
            tags.mapIndexed { index, tagViewInfo ->
                TagInfoAdapter.Row.Tag(
                    tagViewInfo = tagViewInfo,
                    absoluteIndex = index,
                    groupName =
                        getString(
                            R.string.esl_group_name,
                            viewModel.groupManager.displayOrdinalFor(tagViewInfo.tagInfo.groupId),
                        ),
                    showMoveAction = true,
                    compactGroupStyle = false,
                )
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun prepareGatt(
        service: BluetoothService,
        gatt: BluetoothGatt?,
    ) {
        service.registerGattCallback(false, eslGattCallback)
        gatt?.discoverServices()
    }

    fun connectTag(qrCodeData: QrCodeData) {
        viewModel.connectTag(qrCodeData)
    }

    fun disconnectTag() {
        viewModel.disconnectTag()
    }

    fun loadTags() = viewModel.loadTagsInfo()

    private fun initNoTagsContainer() {
        binding.containerNoTagsConfigured.apply {
            image.setImageResource(R.drawable.ic_esl_no_tag)
            textPrimary.text = getString(R.string.no_tags_primary_text)
            textSecondary.text = getString(R.string.no_tags_secondary_text)
        }
    }

    /**
     * Swaps empty-state vs tag list / group control only.
     * Mode tabs strip stays visible regardless of tag count.
     */
    private fun toggleMainContainer(isAnyTagConfigured: Boolean) {
        binding.apply {
            containerNoTagsConfigured.root.visibility =
                if (isAnyTagConfigured) View.GONE else View.VISIBLE
            containerTagsConfigured.visibility =
                if (isAnyTagConfigured) View.VISIBLE else View.GONE
        }
    }

    private fun toggleGroupLedImage(isGroupLedOn: Boolean) {
        context?.let {
            binding.ibEslGroupLed.iconTint =
                ColorStateList.valueOf(
                    it.getColor(
                        if (isGroupLedOn) {
                            R.color.esl_led_on
                        } else {
                            R.color.esl_led_off
                        },
                    ),
                )
        }
    }

    private fun showLoadingDialog(
        command: EslCommand,
        customTextData: Int? = null,
    ) {
        val customText = customTextData?.let { getCustomText(command, it) }

        eslLoadingDialog?.cancelUploadOperation(callBackESLLoadingDialog)
        eslLoadingDialog?.setText(command, customText) ?: run {
            eslLoadingDialog =
                EslLoadingDialog(command, customText).also {
                    it.showOnce(childFragmentManager, EslLoadingDialog.FRAGMENT_NAME)
                }
        }
    }

    private fun getCustomText(
        command: EslCommand,
        arg: Int,
    ): String? =
        when (command) {
            EslCommand.UPDATE_IMAGE -> R.string.image_update_progress
            else -> null
        }?.let { getString(it, arg) }

    private fun dismissLoadingDialog() {
        eslLoadingDialog?.dismiss()
        eslLoadingDialog = null
    }

    private fun isImageUploadInFlight(): Boolean {
        if (viewModel.imageUploadData.value != null) return true
        val state = viewModel.viewState.value
        return state is EslDemoViewModel.ViewState.LoadingState &&
            state.commandBeingExecuted == EslCommand.UPDATE_IMAGE
    }

    private fun eslGroupLabel(): String =
        getString(
            R.string.esl_group_name,
            EslDemoGroupManager.displayOrdinal(viewModel.selectedGroupId.value),
        )

    private fun handleTagRemove() {
        (requireActivity() as BaseActivity).showMessage(getSuccessMessage(EslCommand.REMOVE))
    }

    private fun handleTimeout() {
        dismissLoadingDialog()
        clearPendingImageUploadQueue()
        (requireActivity() as BaseActivity).showMessage(getString(R.string.esl_timeout))

        if (viewModel.isTagMoveInProgress()) {
            viewModel.onMoveTimeout()
            return
        }

        viewModel.viewState.value.let {
            if (it is EslDemoViewModel.ViewState.LoadingState &&
                it.commandBeingExecuted !in listOf(EslCommand.CONNECT, EslCommand.DISCONNECT)
            ) {
                viewModel.disconnectTag()
            } else {
                dismissLoadingDialog()
            }
        }
    }

    private fun getSuccessMessage(command: EslCommand): String =
        getString(
            when (command) {
                EslCommand.DISCONNECT -> R.string.disconnect_tag_success
                EslCommand.UPDATE_IMAGE -> R.string.image_update_success
                EslCommand.DISPLAY_IMAGE -> R.string.image_display_success
                EslCommand.REMOVE -> R.string.remove_tag_success
                EslCommand.DELETE_TIMED -> R.string.esl_delete_timed_success
                else -> R.string.unknown_state
            },
        )

    private fun getErrorMessage(command: EslCommand?): String =
        getString(
            when (command) {
                EslCommand.CONNECT -> R.string.connect_tag_error
                EslCommand.CONFIGURE -> R.string.configure_tag_error
                EslCommand.PING -> R.string.ping_error
                EslCommand.DISCONNECT -> R.string.disconnect_tag_error
                EslCommand.REMOVE -> R.string.remove_tag_error
                EslCommand.UPDATE_IMAGE -> R.string.image_update_error
                EslCommand.DISPLAY_IMAGE -> R.string.image_display_error
                EslCommand.TOGGLE_LED -> R.string.esl_timed_led_error
                EslCommand.DELETE_TIMED -> R.string.esl_delete_timed_error
                else -> R.string.unknown_state
            },
        )

    private val loadedImagesDialogGroupCallback =
        object : EslLoadedImagesDialog.Callback {
            override fun onUploadButtonClicked(
                uploads: List<EslLoadedImagesDialog.PendingImageUpload>,
                displayAfterUpload: Boolean,
            ) {
                // AP supports per-tag image_update only; fan out slots × members sequentially.
                val members = viewModel.membersOfSelectedGroup()
                if (members.isEmpty()) {
                    (requireActivity() as BaseActivity).showMessage(getString(R.string.esl_group_empty))
                    return
                }
                if (uploads.isEmpty()) return
                (activity as? EslDemoActivity)?.logGroupImageUpload(eslGroupLabel())
                val tagIndices =
                    members.mapNotNull { member ->
                        viewModel.tagsInfo.value
                            .indexOfFirst { it.tagInfo.eslId == member.tagInfo.eslId }
                            .takeIf { it >= 0 }
                    }
                val queue = mutableListOf<QueuedImageUpload>()
                for (upload in uploads.sortedBy { it.slotIndex }) {
                    for (memberTagIndex in tagIndices) {
                        queue.add(
                            QueuedImageUpload(
                                tagIndex = memberTagIndex,
                                slotIndex = upload.slotIndex,
                                uri = upload.uri,
                                displayAfterUpload = false,
                            ),
                        )
                    }
                }
                if (displayAfterUpload && queue.isNotEmpty()) {
                    // Display only after the final transfer completes.
                    val last = queue.last()
                    queue[queue.lastIndex] = last.copy(displayAfterUpload = true)
                }
                enqueueImageUploads(queue)
            }

            override fun onDisplayButtonClicked(
                slotIndex: Int,
                time: String?,
                delayMs: Long?,
            ) {
                val scheduleLabel = time ?: delayMs?.let { "${it / 1000L}s" }
                (activity as? EslDemoActivity)?.logGroupDisplay(eslGroupLabel(), scheduleLabel)
                viewModel.displayAllTagsImage(slotIndex, time = time, delayMs = delayMs)
            }

            override fun onCancelButtonClicked() = Unit

            override fun onShowingUploadDialogAgain() {
                showImageUploadDialog(arrayOfNulls(GROUP_DISPLAY_SLOTS_COUNT), this)
            }
        }

    private fun enqueueImageUploads(uploads: List<QueuedImageUpload>) {
        if (uploads.isEmpty()) return
        pendingImageUploadQueue.clear()
        pendingImageUploadQueue.addAll(uploads)
        maybeContinueImageUploadQueue()
    }

    private fun maybeContinueImageUploadQueue() {
        val next = pendingImageUploadQueue.removeFirstOrNull() ?: return
        if (next.alreadyConnected) {
            startFileUploadAfterConfigure(
                uri = next.uri,
                slotIndex = next.slotIndex,
                tagIndex = next.tagIndex,
                displayAfterUpload = next.displayAfterUpload,
            )
        } else {
            startFileUpload(
                uri = next.uri,
                slotIndex = next.slotIndex,
                tagIndex = next.tagIndex,
                displayAfterUpload = next.displayAfterUpload,
            )
        }
    }

    private fun clearPendingImageUploadQueue() {
        pendingImageUploadQueue.clear()
    }

    private fun getTagLoadedImagesDialogCallback(tagIndex: Int) =
        object : EslLoadedImagesDialog.Callback {
            override fun onUploadButtonClicked(
                uploads: List<EslLoadedImagesDialog.PendingImageUpload>,
                displayAfterUpload: Boolean,
            ) {
                val sorted = uploads.sortedBy { it.slotIndex }
                enqueueImageUploads(
                    sorted.mapIndexed { index, upload ->
                        QueuedImageUpload(
                            tagIndex = tagIndex,
                            slotIndex = upload.slotIndex,
                            uri = upload.uri,
                            displayAfterUpload = displayAfterUpload && index == sorted.lastIndex,
                        )
                    },
                )
            }

            override fun onDisplayButtonClicked(
                slotIndex: Int,
                time: String?,
                delayMs: Long?,
            ) {
                viewModel.displayTagLedImage(tagIndex, slotIndex, time = time, delayMs = delayMs)
            }

            override fun onCancelButtonClicked() = Unit

            override fun onShowingUploadDialogAgain() {
                showImageUploadDialog(viewModel.getImageArray(tagIndex), this)
            }
        }

    private fun uploadImageAfterTagConfigureCallback(tagIndex: Int) =
        object : EslLoadedImagesDialog.Callback {
            override fun onUploadButtonClicked(
                uploads: List<EslLoadedImagesDialog.PendingImageUpload>,
                displayAfterUpload: Boolean,
            ) {
                val sorted = uploads.sortedBy { it.slotIndex }
                enqueueImageUploads(
                    sorted.mapIndexed { index, upload ->
                        QueuedImageUpload(
                            tagIndex = tagIndex,
                            slotIndex = upload.slotIndex,
                            uri = upload.uri,
                            displayAfterUpload = displayAfterUpload && index == sorted.lastIndex,
                            // First transfer uses the still-open configure connection.
                            alreadyConnected = index == 0,
                        )
                    },
                )
            }

            override fun onDisplayButtonClicked(
                slotIndex: Int,
                time: String?,
                delayMs: Long?,
            ) {
                viewModel.displayTagLedImage(tagIndex, slotIndex, time = time, delayMs = delayMs)
            }

            override fun onCancelButtonClicked() {
                viewModel.disconnectTag()
            }

            override fun onShowingUploadDialogAgain() {
                showImageUploadDialog(viewModel.getImageArray(tagIndex), this)
            }
        }

    private fun startFileUpload(
        uri: Uri,
        slotIndex: Int,
        tagIndex: Int,
        displayAfterUpload: Boolean,
    ) {
        val imageFileData = readImage(uri) ?: return
        val imageUploadData =
            prepareImageUploadData(uri, imageFileData, slotIndex, tagIndex, displayAfterUpload)
        viewModel.imageUploadData.value = imageUploadData
        viewModel.connectExistingTag(tagIndex)
    }

    private fun startFileUploadAfterConfigure(
        uri: Uri,
        slotIndex: Int,
        tagIndex: Int,
        displayAfterUpload: Boolean,
    ) {
        val imageFileData = readImage(uri) ?: return
        val imageUploadData =
            prepareImageUploadData(uri, imageFileData, slotIndex, tagIndex, displayAfterUpload)
        viewModel.imageUploadData.value = imageUploadData
        viewModel.updateTagLedImage(imageUploadData.slotIndex, imageUploadData.filename)
    }

    private fun prepareImageUploadData(
        uri: Uri,
        imageFileData: ByteArray,
        slotIndex: Int,
        tagIndex: Int,
        displayAfterUpload: Boolean,
    ): ImageUploadData {
        val mimetype = requireContext().contentResolver.getType(uri)
        val extension =
            MimeTypeMap.getSingleton().getExtensionFromMimeType(mimetype)
                ?: uri.lastPathSegment
                    ?.substringAfterLast('.', missingDelimiterValue = "")
                    ?.takeIf { it.isNotBlank() }
        val filename = if (extension != null) "image.$extension" else "image"

        return ImageUploadData(
            uri,
            filename,
            imageFileData,
            slotIndex,
            tagIndex,
            displayAfterUpload,
            chunkSize,
        )
    }

    private fun readImage(uri: Uri): ByteArray? =
        try {
            val imageInputStream = this.requireContext().contentResolver.openInputStream(uri)
            val size = imageInputStream!!.available()
            val temp = ByteArray(size)
            imageInputStream.read(temp)
            imageInputStream.close()
            temp
        } catch (e: Exception) {
            Timber.d(e, "Couldn't open image")
            null
        }

    private fun showImageDisplayDialog(
        imageArray: Array<Uri?>,
        callback: EslLoadedImagesDialog.Callback,
    ) {
        showDialogFragment(EslDisplayImageDialog(imageArray, callback))
    }

    private fun showImageUploadDialog(
        imageArray: Array<Uri?>,
        callback: EslLoadedImagesDialog.Callback,
    ) {
        showDialogFragment(EslUploadImageDialog(imageArray, callback))
    }

    private fun showPingDialog(pingInfo: PingInfo) {
        val tagIndex = lastPingTagIndex
        val canDeleteTimed = pingInfo.pendingLedUpdate || pingInfo.pendingDisplayUpdate
        showDialogFragment(
            EslPingInfoDialog(
                pingInfo = pingInfo,
                onDeleteTimed =
                    if (canDeleteTimed && tagIndex != null) {
                        { viewModel.deleteTimedForTag(tagIndex) }
                    } else {
                        null
                    },
            ),
        )
    }

    private fun showScheduleLedSheet(tagIndex: Int) {
        EslScheduleLedBottomSheet
            .newInstance(tagIndex)
            .showOnce(childFragmentManager, EslScheduleLedBottomSheet.FRAGMENT_TAG)
    }

    private fun showScheduleLedSheetForGroup() {
        EslScheduleLedBottomSheet
            .newInstanceForGroup()
            .showOnce(childFragmentManager, EslScheduleLedBottomSheet.FRAGMENT_TAG)
    }

    private fun showScheduleLedTimePicker(tagIndex: Int) {
        showScheduleLedTimePickerInternal { normalized ->
            viewModel.scheduleLedToggleAtTime(tagIndex, normalized)
        }
    }

    private fun showScheduleLedTimePickerForGroup() {
        showScheduleLedTimePickerInternal { normalized ->
            viewModel.scheduleAllLedsToggleAtTime(normalized)
        }
    }

    private fun showScheduleLedTimePickerInternal(onSchedule: (String) -> Unit) {
        val now = Calendar.getInstance()
        val picker =
            MaterialTimePicker
                .Builder()
                .setTimeFormat(TimeFormat.CLOCK_24H)
                .setHour(now.get(Calendar.HOUR_OF_DAY))
                .setMinute(now.get(Calendar.MINUTE))
                .setTitleText(R.string.esl_schedule_time_title)
                .setPositiveButtonText(R.string.esl_schedule_time_action)
                .build()
        picker.addOnPositiveButtonClickListener {
            val time = String.format(Locale.US, "%02d:%02d:00", picker.hour, picker.minute)
            val normalized = EslTimedTime.normalizeOrNull(time)
            if (normalized == null) {
                (requireActivity() as BaseActivity).showMessage(
                    getString(R.string.esl_timed_invalid_time),
                )
                return@addOnPositiveButtonClickListener
            }
            if (EslTimedTime.isLikelyTomorrow(normalized)) {
                (requireActivity() as BaseActivity).showMessage(
                    getString(R.string.esl_timed_tomorrow_warning),
                )
            }
            onSchedule(normalized)
        }
        picker.show(childFragmentManager, ESL_SCHEDULE_TIME_PICKER_TAG)
    }

    private fun showRemoveDialog(index: Int) {
        showDialogFragment(EslRemoveTagDialog { viewModel.removeTag(index) })
    }

    private fun showGroupControlInfoDialog() {
        val context = context ?: return
        AlertDialog
            .Builder(context)
            .setTitle(R.string.esl_group_control_info_title)
            .setMessage(R.string.esl_group_control_info_message)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun showMoveTagDialog(index: Int) {
        val tag =
            viewModel.tagsInfo.value
                .getOrNull(index)
                ?.tagInfo ?: return
        val destinations = viewModel.groupManager.allGroups().filter { it.id != tag.groupId }
        if (destinations.isEmpty()) {
            (requireActivity() as BaseActivity).showMessage(
                getString(R.string.esl_move_tag_no_destination),
            )
            return
        }
        EslMoveTagBottomSheet
            .newInstance(
                tagIndex = index,
                eslId = tag.eslId,
                currentGroupId = tag.groupId,
            ).showOnce(childFragmentManager, EslMoveTagBottomSheet.FRAGMENT_TAG)
    }

    fun showDialogFragment(
        dialog: DialogFragment,
        tag: String = ESL_DIALOG_TAG,
    ) {
        dialog.showOnce(childFragmentManager, tag)
    }

    private val eslPromptDialogCallback =
        object : EslPromptDialog.EslDialogCallback {
            override fun handlePositiveDialogAction(dialogQuery: EslDemoViewModel.DialogQuery) {
                when (dialogQuery) {
                    EslDemoViewModel.DialogQuery.CONFIGURE_TAG -> viewModel.configureTag()
                }
            }

            override fun handleNegativeDialogAction(dialogQuery: EslDemoViewModel.DialogQuery) {
                when (dialogQuery) {
                    EslDemoViewModel.DialogQuery.CONFIGURE_TAG -> viewModel.disconnectTag()
                }
            }
        }

    private val adapterListener: TagInfoAdapter.Listener =
        object : TagInfoAdapter.Listener {
            override fun onExpandArrowClicked(
                index: Int,
                isViewExpanded: Boolean,
            ) {
                viewModel.toggleIsViewExpanded(index, isViewExpanded)
            }

            override fun onLedButtonClicked(index: Int) {
                showScheduleLedSheet(index)
            }

            override fun onUploadImageClicked(index: Int) {
                showImageUploadDialog(
                    viewModel.getImageArray(index),
                    getTagLoadedImagesDialogCallback(index),
                )
            }

            override fun onDisplayImageClicked(index: Int) {
                saveImageIndex = index
                showImageDisplayDialog(
                    viewModel.getImageArray(index),
                    getTagLoadedImagesDialogCallback(index),
                )
            }

            override fun onPingButtonClicked(index: Int) {
                lastPingTagIndex = index
                viewModel.pingTag(index)
            }

            override fun onRemoveButtonClicked(index: Int) {
                showRemoveDialog(index)
            }

            override fun onMoveTagClicked(index: Int) {
                showMoveTagDialog(index)
            }

            override fun onGroupHeaderClicked(groupId: Int) {
                viewModel.selectGroup(groupId)
            }
        }

    private val eslGattCallback =
        object : TimeoutGattCallback() {
            override fun onMtuChanged(
                gatt: BluetoothGatt?,
                mtu: Int,
                status: Int,
            ) {
                super.onMtuChanged(gatt, mtu, status)

                if (status == BluetoothGatt.GATT_SUCCESS) {
                    chunkSize = mtu - Constants.ATT_HEADER_SIZE
                    viewModel.imageUploadData.value?.packetSize = chunkSize
                }

                Timber.d("onMtuChanged(): chunkSize = $chunkSize")

                viewModel.setEslCommandManager(EslCommandManager(gatt, viewModel::startTimeoutCount))
                viewModel.handleCharacteristicSubscription()
                viewModel.loadTagsInfo()
            }

            override fun onConnectionStateChange(
                gatt: BluetoothGatt?,
                status: Int,
                newState: Int,
            ) {
                super.onConnectionStateChange(gatt, status, newState)
                val activity = activity as? EslDemoActivity ?: return

                if (newState == BluetoothGatt.STATE_DISCONNECTED) {
                    // Route all AP link drops through the demo disconnect handler.
                    // Immediate finish() on non-SUCCESS status was ejecting the ESL screen
                    // during repeated tag moves under BLE stress.
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        activity.runOnUiThread {
                            activity.showMessage(
                                getString(R.string.device_terminated_connection, status),
                            )
                        }
                    }
                    activity.handleOnDeviceDisconnected()
                }
            }

            @SuppressLint("MissingPermission")
            override fun onServicesDiscovered(
                gatt: BluetoothGatt?,
                status: Int,
            ) {
                super.onServicesDiscovered(gatt, status)
                gatt?.requestMtu(Constants.MAX_ALLOWED_MTU)
            }

            override fun onCharacteristicWrite(
                gatt: BluetoothGatt?,
                characteristic: BluetoothGattCharacteristic?,
                status: Int,
            ) {
                super.onCharacteristicWrite(gatt, characteristic, status)
                viewModel.handleGattCommandProcessed()
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt?,
                characteristic: BluetoothGattCharacteristic?,
            ) {
                super.onCharacteristicChanged(gatt, characteristic)
                viewModel.handleCharacteristicChanged(characteristic)
            }

            override fun onDescriptorWrite(
                gatt: BluetoothGatt?,
                descriptor: BluetoothGattDescriptor?,
                status: Int,
            ) {
                super.onDescriptorWrite(gatt, descriptor, status)
                viewModel.handleGattCommandProcessed()
            }
        }

    companion object {
        private const val GROUP_DISPLAY_SLOTS_COUNT = 2
        private const val ESL_SCHEDULE_TIME_PICKER_TAG = "esl_schedule_time_picker"
        const val ESL_DIALOG_TAG = "esl_dialog_tag"
    }

    override fun onUploadingImageCancelledButtonClicked() {
        val builder = AlertDialog.Builder(requireContext())
        builder
            .setMessage(getString(R.string.do_you_want_to_cancel_this_image_upload))
            .setPositiveButton(getString(R.string.button_yes)) { dialog, _ ->
                clearPendingImageUploadQueue()
                viewModel.handleCancelUploadImage(requireContext())
                dialog.dismiss()
            }.setNegativeButton(getString(R.string.button_cancel)) { dialog, _ ->
                dialog.dismiss()
            }
        builder.create().show()
    }
}
