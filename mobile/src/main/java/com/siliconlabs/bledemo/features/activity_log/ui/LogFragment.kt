package com.siliconlabs.bledemo.features.activity_log.ui

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.paging.CombinedLoadStates
import androidx.paging.LoadState
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.databinding.DialogActivityLogDisconnectedBinding
import com.siliconlabs.bledemo.databinding.DialogInfoOkCancelBinding
import com.siliconlabs.bledemo.databinding.FragmentLogBinding
import com.siliconlabs.bledemo.features.activity_log.data.CbapLogBucket
import com.siliconlabs.bledemo.features.activity_log.data.EslLogBucket
import com.siliconlabs.bledemo.features.activity_log.data.RangeTestLogBucket
import com.siliconlabs.bledemo.features.activity_log.data.model.ActivityLogMode
import com.siliconlabs.bledemo.features.activity_log.host.ActivityLogHost
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

@AndroidEntryPoint
class LogFragment : Fragment() {
    private var _binding: FragmentLogBinding? = null
    private val binding get() = _binding!!

    private val viewModel: ActivityLogViewModel by viewModels()
    private val listAdapter = ActivityLogListAdapter()
    private val pagingAdapter = ActivityLogPagingAdapter()
    private var disconnectBanner: TextView? = null
    private var usingPaging = false
    private var scrollToEndJob: Job? = null
    private var userScrollingToEnd = false
    private var didInitialReadOnlyScroll = false
    private var latestLoadStates: CombinedLoadStates? = null
    private var disconnectedDialog: AlertDialog? = null
    private var hasShownDisconnectedDialog = false
    private var lastDetailsVisible: Boolean? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setHasOptionsMenu(true)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentLogBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        if (parentFragment !is ActivityLogDetailFragment) {
            activity?.title = getString(R.string.activity_log)
        }
        setupDisconnectBanner()
        setupRecyclerView()
        setupWindowInsets()
        setupUiListeners()
        observeUiState()
        observeSessionDeleted()
        startLiveConnectionMonitoring()
        updateConnectionFromHost()
    }

    private fun startLiveConnectionMonitoring() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (isActive) {
                    if (!viewModel.uiState.value.isReadOnly) {
                        updateConnectionFromHost()
                    }
                    delay(LIVE_CONNECTION_POLL_INTERVAL_MS)
                }
            }
        }
    }

    private fun setupDisconnectBanner() {
        disconnectBanner =
            TextView(requireContext()).apply {
                layoutParams =
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                setBackgroundColor(requireContext().getColor(R.color.bar_with_additional_info))
                setPadding(
                    resources.getDimensionPixelSize(R.dimen.space_S),
                    resources.getDimensionPixelSize(R.dimen.space_XS),
                    resources.getDimensionPixelSize(R.dimen.space_S),
                    resources.getDimensionPixelSize(R.dimen.space_XS),
                )
                setTextColor(requireContext().getColor(R.color.silabs_black))
                text = getString(R.string.activity_log_disconnected_banner)
                visibility = View.GONE
            }
        (binding.root as ViewGroup).addView(disconnectBanner, 0)
    }

    private fun setupRecyclerView() {
        binding.rvLog.layoutManager =
            LinearLayoutManager(requireContext(), RecyclerView.VERTICAL, false).apply {
                stackFromEnd = !viewModel.uiState.value.isReadOnly
            }
        binding.rvLog.adapter = listAdapter
        binding.rvLog.addOnScrollListener(
            object : RecyclerView.OnScrollListener() {
                override fun onScrollStateChanged(
                    recyclerView: RecyclerView,
                    newState: Int,
                ) {
                    super.onScrollStateChanged(recyclerView, newState)
                    if (!viewModel.uiState.value.isReadOnly) {
                        viewModel.setAutoScrollEnabled(!recyclerView.canScrollVertically(1))
                    }
                    activity?.invalidateOptionsMenu()
                }
            },
        )
    }

    private fun setupWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            view.updatePadding(
                bottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom,
            )
            insets
        }
        ViewCompat.requestApplyInsets(binding.root)
    }

    private fun setupUiListeners() {
        binding.btnShare.setOnClickListener {
            viewModel.shareLogs(requireContext())
        }
    }

    private fun observeSessionDeleted() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.sessionDeleted.collect {
                    if (parentFragment is ActivityLogDetailFragment) {
                        findNavController().navigateUp()
                    }
                }
            }
        }
    }

    private fun observeUiState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.uiState.collect { state ->
                        val currentBinding = _binding ?: return@collect
                        disconnectBanner?.isVisible =
                            !state.isConnected && !state.isReadOnly && !shouldSuppressDisconnectedPrompt()
                        maybeShowDisconnectedDialog(state)
                        currentBinding.btnShare.isEnabled = state.entries.isNotEmpty() || state.usePaging

                        val detailsVisibilityChanged =
                            lastDetailsVisible != null && lastDetailsVisible != state.detailsVisible
                        lastDetailsVisible = state.detailsVisible
                        listAdapter.detailsVisible = state.detailsVisible
                        pagingAdapter.detailsVisible = state.detailsVisible

                        if (state.usePaging && !usingPaging) {
                            usingPaging = true
                            currentBinding.rvLog.adapter = pagingAdapter
                            observePaging()
                        } else if (!state.usePaging) {
                            if (detailsVisibilityChanged) {
                                listAdapter.notifyDataSetChanged()
                            } else {
                                listAdapter.submitList(state.entries) {
                                    val callbackBinding = _binding ?: return@submitList
                                    when {
                                        state.autoScrollEnabled && state.entries.isNotEmpty() -> {
                                            jumpToLogPosition(callbackBinding.rvLog, state.entries.lastIndex)
                                        }

                                        state.isReadOnly && state.entries.isNotEmpty() -> {
                                            jumpToLogPosition(callbackBinding.rvLog, 0)
                                        }
                                    }
                                }
                            }
                        }
                        if (usingPaging && detailsVisibilityChanged) {
                            pagingAdapter.notifyDataSetChanged()
                        }
                        currentBinding.rvLog.post { activity?.invalidateOptionsMenu() }
                    }
                }
            }
        }
    }

    private fun canScrollDownLog(): Boolean = hasMorePagedItems() || lastLogPosition() > 0

    private fun isLogScrollable(): Boolean {
        val recyclerView = _binding?.rvLog ?: return false
        return recyclerView.canScrollVertically(-1) || recyclerView.canScrollVertically(1)
    }

    private fun hasMorePagedItems(): Boolean {
        if (!usingPaging || pagingAdapter.itemCount <= 0) return false
        val append = latestLoadStates?.append ?: return false
        return append is LoadState.Loading ||
            (append is LoadState.NotLoading && !append.endOfPaginationReached)
    }

    private fun lastLogPosition(): Int =
        if (usingPaging) {
            pagingAdapter.itemCount - 1
        } else {
            listAdapter.currentList.lastIndex
        }

    private fun jumpToLogPosition(
        recyclerView: RecyclerView,
        position: Int,
    ) {
        if (position < 0) return
        val layoutManager = recyclerView.layoutManager as? LinearLayoutManager ?: return
        layoutManager.scrollToPositionWithOffset(position, 0)
        if (position == lastLogPosition() && position > 0) {
            recyclerView.post { pinItemToBottom(recyclerView, position) }
        }
    }

    private fun pinItemToBottom(
        recyclerView: RecyclerView,
        position: Int,
        attempt: Int = 0,
    ) {
        if (attempt > PIN_BOTTOM_MAX_ATTEMPTS) return
        val layoutManager = recyclerView.layoutManager as? LinearLayoutManager ?: return
        val view = layoutManager.findViewByPosition(position)
        if (view == null) {
            layoutManager.scrollToPositionWithOffset(position, 0)
            recyclerView.post { pinItemToBottom(recyclerView, position, attempt + 1) }
            return
        }
        val viewportBottom = recyclerView.height - recyclerView.paddingBottom
        val offset = viewportBottom - view.height
        layoutManager.scrollToPositionWithOffset(position, offset)
        recyclerView.post {
            val laidOut = layoutManager.findViewByPosition(position) ?: return@post
            val overflow = laidOut.bottom - (recyclerView.height - recyclerView.paddingBottom)
            if (overflow > 0) {
                recyclerView.scrollBy(0, overflow)
            }
        }
    }

    private fun scrollToTopOfLog() {
        scrollToEndJob?.cancel()
        scrollToEndJob = null
        userScrollingToEnd = false
        // Auto-scroll keeps re-pinning the list to the newest entry on every poll, which would
        // undo this jump before it becomes visible. Leaving the tail is an explicit user action.
        if (!viewModel.uiState.value.isReadOnly) {
            viewModel.setAutoScrollEnabled(false)
        }
        jumpToLogPosition(binding.rvLog, 0)
        binding.rvLog.post { activity?.invalidateOptionsMenu() }
    }

    private fun scrollToBottomOfLog() {
        if (!viewModel.uiState.value.isReadOnly) {
            viewModel.setAutoScrollEnabled(true)
        }
        if (usingPaging) {
            scrollPagingToEnd()
            return
        }
        jumpToLogPosition(binding.rvLog, lastLogPosition())
        binding.rvLog.post { activity?.invalidateOptionsMenu() }
    }

    private fun scrollPagingToEnd() {
        val recyclerView = _binding?.rvLog ?: return
        userScrollingToEnd = true
        scrollToEndJob?.cancel()
        scrollToEndJob =
            viewLifecycleOwner.lifecycleScope.launch {
                try {
                    var hops = 0
                    var stuckRetries = 0
                    while (isActive && hops < SCROLL_PAGING_MAX_HOPS) {
                        hops++
                        val lastPosition = pagingAdapter.itemCount - 1
                        jumpToLogPosition(recyclerView, lastPosition)
                        recyclerView.post { recyclerView.scrollBy(0, 1) }

                        val appendState = latestLoadStates?.append
                        if (appendState is LoadState.Error) return@launch
                        if (appendState is LoadState.NotLoading && appendState.endOfPaginationReached) {
                            recyclerView.post { pinItemToBottom(recyclerView, pagingAdapter.itemCount - 1) }
                            return@launch
                        }

                        val countBefore = pagingAdapter.itemCount
                        val progressed =
                            withTimeoutOrNull(SCROLL_PAGING_PAGE_TIMEOUT_MS) {
                                pagingAdapter.loadStateFlow.first { states ->
                                    val append = states.append
                                    pagingAdapter.itemCount > countBefore ||
                                        (append is LoadState.NotLoading && append.endOfPaginationReached) ||
                                        append is LoadState.Error
                                }
                            }
                        if (progressed != null && pagingAdapter.itemCount > countBefore) {
                            stuckRetries = 0
                            continue
                        }
                        if (progressed == null && pagingAdapter.itemCount == countBefore) {
                            jumpToLogPosition(recyclerView, pagingAdapter.itemCount - 1)
                            delay(SCROLL_PAGING_RETRY_DELAY_MS)
                            val retryAppend = latestLoadStates?.append
                            if (retryAppend is LoadState.NotLoading &&
                                !retryAppend.endOfPaginationReached &&
                                pagingAdapter.itemCount == countBefore
                            ) {
                                stuckRetries++
                                if (stuckRetries >= SCROLL_PAGING_STUCK_LIMIT) {
                                    recyclerView.post { pinItemToBottom(recyclerView, pagingAdapter.itemCount - 1) }
                                    return@launch
                                }
                            }
                        }
                    }
                    recyclerView.post { pinItemToBottom(recyclerView, pagingAdapter.itemCount - 1) }
                } finally {
                    userScrollingToEnd = false
                    activity?.invalidateOptionsMenu()
                }
            }
    }

    private fun observePaging() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.pagingEntries()?.collectLatest { pagingData ->
                    didInitialReadOnlyScroll = false
                    pagingAdapter.submitData(pagingData)
                }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            pagingAdapter.loadStateFlow.collect { loadStates ->
                latestLoadStates = loadStates
                if (loadStates.refresh is LoadState.NotLoading) {
                    val count = pagingAdapter.itemCount
                    if (count > 0) {
                        val state = viewModel.uiState.value
                        val currentBinding = _binding ?: return@collect
                        when {
                            userScrollingToEnd -> {
                                Unit
                            }

                            state.autoScrollEnabled -> {
                                jumpToLogPosition(currentBinding.rvLog, count - 1)
                            }

                            state.isReadOnly && !didInitialReadOnlyScroll -> {
                                didInitialReadOnlyScroll = true
                                jumpToLogPosition(currentBinding.rvLog, 0)
                            }
                        }
                        currentBinding.rvLog.post { activity?.invalidateOptionsMenu() }
                    }
                }
            }
        }
    }

    private fun maybeShowDisconnectedDialog(state: ActivityLogUiState) {
        if (shouldSuppressDisconnectedPrompt()) return
        if (state.isReadOnly) return
        if (state.isConnected) {
            hasShownDisconnectedDialog = false
            disconnectedDialog?.dismiss()
            disconnectedDialog = null
            return
        }
        if (hasShownDisconnectedDialog || disconnectedDialog?.isShowing == true) return
        if (!isAdded || activity == null) return

        hasShownDisconnectedDialog = true
        val dialogBinding = DialogActivityLogDisconnectedBinding.inflate(layoutInflater)
        dialogBinding.tvDisconnectedTitle.text = "Device Disconnected or Connection Ended"

        disconnectedDialog =
            AlertDialog
                .Builder(requireContext())
                .setView(dialogBinding.root)
                .setOnDismissListener { disconnectedDialog = null }
                .create()
                .also { dialog ->
                    dialog.setCancelable(false)
                    dialogBinding.btnDisconnectedOk.setOnClickListener {
                        dialog.dismiss()
                        (activity as? ActivityLogHost)?.onDisconnectedExitToDemos()
                    }
                    dialog.show()
                    dialog.window?.apply {
                        setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                        setLayout(
                            (resources.displayMetrics.widthPixels * 0.75f).toInt(),
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        )
                        setDimAmount(0.55f)
                    }
                }
    }

    fun refreshConnectionState() {
        updateConnectionFromHost()
    }

    private fun notifyLiveActivityLogCleared() {
        if (viewModel.uiState.value.isReadOnly) return
        val host = activity as? ActivityLogHost
        if (host != null) {
            viewModel.withSessionSeedEntriesSuppressed { host.onLiveActivityLogCleared() }
        }
        updateConnectionFromHost()
    }

    fun clearArchivedLogs() {
        viewModel.clearLogs()
    }

    private fun showDeleteConfirmationDialog() {
        val binding = DialogInfoOkCancelBinding.inflate(layoutInflater)
        binding.tvDialogTitle.setText(R.string.activity_log_delete_title)
        binding.tvDialogContent.text =
            getString(
                R.string.activity_log_delete_message,
                getString(R.string.activity_log),
            )
        binding.cbDontShowAgain.visibility = View.GONE
        binding.btnCancel.setText(R.string.cancel)
        binding.btnOk.setText(R.string.activity_log_delete_confirm)

        val dialog =
            AlertDialog
                .Builder(requireContext())
                .setView(binding.root)
                .create()

        binding.btnCancel.setOnClickListener { dialog.dismiss() }
        binding.btnOk.setOnClickListener {
            viewModel.clearLogs()
            dialog.dismiss()
            notifyLiveActivityLogCleared()
        }

        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(
                (resources.displayMetrics.widthPixels * 0.85f).toInt(),
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            setDimAmount(0.55f)
        }
    }

    private fun updateConnectionFromHost() {
        val host = activity as? ActivityLogHost ?: return
        if (isMatterDemoSession()) {
            viewModel.refreshConnectionState(isConnected = true)
            return
        }
        viewModel.refreshConnectionState(host.isLogHostDeviceConnected())
    }

    private fun isMatterDemoSession(): Boolean = arguments?.getString(ARG_DEVICE_ADDRESS)?.startsWith("matter_demo:") == true

    private fun shouldSuppressDisconnectedPrompt(): Boolean =
        isMatterDemoSession() ||
            (activity as? ActivityLogHost)?.suppressDisconnectedPrompt() == true

    override fun onResume() {
        super.onResume()
        updateConnectionFromHost()
    }

    override fun onCreateOptionsMenu(
        menu: Menu,
        inflater: MenuInflater,
    ) {
        inflater.inflate(R.menu.menu_logs, menu)
    }

    override fun onPrepareOptionsMenu(menu: Menu) {
        val state = viewModel.uiState.value
        val hasLogContent = state.entries.isNotEmpty() || state.usePaging
        val recyclerView = _binding?.rvLog
        val isMatterDemo = isMatterDemoSession()
        if (recyclerView != null && hasLogContent) {
            menu.findItem(R.id.menu_icon_scroll_to_top)?.isEnabled =
                recyclerView.canScrollVertically(-1)
            menu.findItem(R.id.menu_icon_scroll_to_bottom)?.isEnabled = canScrollDownLog()
        } else {
            menu.findItem(R.id.menu_icon_scroll_to_top)?.isEnabled = false
            menu.findItem(R.id.menu_icon_scroll_to_bottom)?.isEnabled = false
        }
        menu.findItem(R.id.menu_icon_clear_logs)?.isEnabled = hasLogContent
        if (isMatterDemo) {
            menu.findItem(R.id.menu_icon_export_logs)?.isVisible = false
            menu.findItem(R.id.menu_icon_toggle_log_details)?.isVisible = false
        } else {
            menu.findItem(R.id.menu_icon_export_logs)?.isVisible = true
            menu.findItem(R.id.menu_icon_export_logs)?.isEnabled = hasLogContent && !state.isExporting
            updateDetailsToggleMenuItem(menu, state.detailsVisible)
        }
        menu.findItem(R.id.show_logs)?.isVisible = false
        menu.findItem(R.id.request_priority)?.isVisible = false
        menu.findItem(R.id.request_mtu)?.isVisible = false
    }

    private fun updateDetailsToggleMenuItem(
        menu: Menu,
        detailsVisible: Boolean,
    ) {
        val toggleItem = menu.findItem(R.id.menu_icon_toggle_log_details) ?: return
        if (detailsVisible) {
            toggleItem.setIcon(R.drawable.ic_activity_log_visibility_off)
            toggleItem.setTitle(R.string.activity_log_hide_details)
        } else {
            toggleItem.setIcon(R.drawable.ic_activity_log_visibility_on)
            toggleItem.setTitle(R.string.activity_log_show_details)
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        when (item.itemId) {
            R.id.menu_icon_toggle_log_details -> {
                viewModel.toggleDetailsVisible()
                true
            }

            R.id.menu_icon_scroll_to_top -> {
                scrollToTopOfLog()
                true
            }

            R.id.menu_icon_scroll_to_bottom -> {
                scrollToBottomOfLog()
                true
            }

            R.id.menu_icon_clear_logs -> {
                val detailParent = parentFragment as? ActivityLogDetailFragment
                if (detailParent != null) {
                    detailParent.showDeleteConfirmationDialog()
                } else {
                    showDeleteConfirmationDialog()
                }
                true
            }

            R.id.menu_icon_export_logs -> {
                viewModel.exportLogsToDownloads(requireContext())
                true
            }

            android.R.id.home -> {
                requireActivity().onBackPressedDispatcher.onBackPressed()
                true
            }

            else -> {
                super.onOptionsItemSelected(item)
            }
        }

    override fun onDestroyView() {
        scrollToEndJob?.cancel()
        scrollToEndJob = null
        userScrollingToEnd = false
        didInitialReadOnlyScroll = false
        latestLoadStates = null
        disconnectedDialog?.dismiss()
        disconnectedDialog = null
        hasShownDisconnectedDialog = false
        lastDetailsVisible = null
        _binding = null
        disconnectBanner = null
        super.onDestroyView()
    }

    fun updateRangeTestBucket(
        bucket: RangeTestLogBucket,
        deviceAddresses: List<String>,
    ) {
        viewModel.updateRangeTestBucket(bucket, deviceAddresses)
    }

    fun updateRangeTestArchivedBucket(bucket: RangeTestLogBucket) {
        viewModel.updateRangeTestArchivedBucket(bucket)
    }

    fun refreshRangeTestEntries() {
        viewModel.refreshRangeTestEntries()
    }

    fun updateEslBucket(
        bucket: EslLogBucket,
        deviceAddresses: List<String>,
    ) {
        viewModel.updateEslBucket(bucket, deviceAddresses)
    }

    fun updateEslArchivedBucket(bucket: EslLogBucket) {
        viewModel.updateEslArchivedBucket(bucket)
    }

    fun refreshEslEntries() {
        viewModel.refreshEslEntries()
    }

    fun updateCbapBucket(bucket: CbapLogBucket) {
        viewModel.updateCbapBucket(bucket)
    }

    fun updateCbapArchivedBucket(bucket: CbapLogBucket) {
        viewModel.updateCbapArchivedBucket(bucket)
    }

    fun refreshCbapEntries() {
        viewModel.refreshCbapEntries()
    }

    companion object {
        private const val LIVE_CONNECTION_POLL_INTERVAL_MS = 500L
        private const val SCROLL_PAGING_PAGE_TIMEOUT_MS = 2_000L
        private const val SCROLL_PAGING_RETRY_DELAY_MS = 150L
        private const val SCROLL_PAGING_MAX_HOPS = 200
        private const val SCROLL_PAGING_STUCK_LIMIT = 3
        private const val PIN_BOTTOM_MAX_ATTEMPTS = 5
        const val ARG_MODE = "mode"
        const val ARG_DEVICE_ADDRESS = "device_address"
        const val ARG_SESSION_ID = "session_id"
        const val ARG_RANGE_TEST_SESSION_ID = "range_test_session_id"
        const val ARG_RANGE_TEST_BUCKET = "range_test_bucket"
        const val ARG_RANGE_TEST_ADDRESSES = "range_test_addresses"
        const val ARG_ESL_SESSION_ID = "esl_session_id"
        const val ARG_ESL_BUCKET = "esl_bucket"
        const val ARG_ESL_ADDRESSES = "esl_addresses"
        const val ARG_CBAP_SESSION_ID = "cbap_session_id"
        const val ARG_CBAP_BUCKET = "cbap_bucket"

        fun newInstance(
            mode: ActivityLogMode,
            deviceAddress: String? = null,
            sessionId: String? = null,
        ): LogFragment =
            LogFragment().apply {
                arguments =
                    Bundle().apply {
                        putString(ARG_MODE, mode.name)
                        deviceAddress?.let { putString(ARG_DEVICE_ADDRESS, it) }
                        sessionId?.let { putString(ARG_SESSION_ID, it) }
                    }
            }

        fun newRangeTestInstance(
            sessionId: String,
            bucket: RangeTestLogBucket,
            deviceAddresses: List<String>,
        ): LogFragment =
            LogFragment().apply {
                arguments =
                    Bundle().apply {
                        putString(ARG_MODE, ActivityLogMode.LIVE.name)
                        putString(ARG_RANGE_TEST_SESSION_ID, sessionId)
                        putString(ARG_RANGE_TEST_BUCKET, bucket.name)
                        putStringArray(ARG_RANGE_TEST_ADDRESSES, deviceAddresses.toTypedArray())
                    }
            }

        fun newArchivedRangeTestInstance(
            sessionId: String,
            bucket: RangeTestLogBucket,
        ): LogFragment =
            LogFragment().apply {
                arguments =
                    Bundle().apply {
                        putString(ARG_MODE, ActivityLogMode.ARCHIVED.name)
                        putString(ARG_SESSION_ID, sessionId)
                        putString(ARG_RANGE_TEST_BUCKET, bucket.name)
                    }
            }

        fun newEslInstance(sessionId: String): LogFragment =
            LogFragment().apply {
                arguments =
                    Bundle().apply {
                        putString(ARG_MODE, ActivityLogMode.LIVE.name)
                        putString(ARG_ESL_SESSION_ID, sessionId)
                    }
            }

        fun newArchivedEslInstance(
            sessionId: String,
            bucket: EslLogBucket,
        ): LogFragment =
            LogFragment().apply {
                arguments =
                    Bundle().apply {
                        putString(ARG_MODE, ActivityLogMode.ARCHIVED.name)
                        putString(ARG_SESSION_ID, sessionId)
                        putString(ARG_ESL_BUCKET, bucket.name)
                    }
            }

        fun newCbapInstance(
            sessionId: String,
            bucket: CbapLogBucket,
        ): LogFragment =
            LogFragment().apply {
                arguments =
                    Bundle().apply {
                        putString(ARG_MODE, ActivityLogMode.LIVE.name)
                        putString(ARG_CBAP_SESSION_ID, sessionId)
                        putString(ARG_CBAP_BUCKET, bucket.name)
                    }
            }

        fun newArchivedCbapInstance(
            sessionId: String,
            bucket: CbapLogBucket,
        ): LogFragment =
            LogFragment().apply {
                arguments =
                    Bundle().apply {
                        putString(ARG_MODE, ActivityLogMode.ARCHIVED.name)
                        putString(ARG_SESSION_ID, sessionId)
                        putString(ARG_CBAP_BUCKET, bucket.name)
                    }
            }
    }
}
