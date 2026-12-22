package com.siliconlabs.bledemo.features.activity_log.ui

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.InputFilter
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.PopupMenu
import androidx.appcompat.widget.Toolbar
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.siliconlabs.bledemo.R
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogDemoTypes
import com.siliconlabs.bledemo.features.activity_log.data.ActivityLogSessionDisplay
import com.siliconlabs.bledemo.features.activity_log.data.model.ActivityLogSessionSort
import com.siliconlabs.bledemo.features.activity_log.data.model.SessionIndexEntry
import com.siliconlabs.bledemo.home_screen.activities.MainActivity
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@AndroidEntryPoint
class RecentActivityLogsFragment : Fragment() {
    private val viewModel: RecentActivityLogsViewModel by viewModels()
    private lateinit var recyclerView: RecyclerView
    private lateinit var emptyView: TextView
    private lateinit var adapter: SessionCardAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setHasOptionsMenu(true)
        adapter =
            SessionCardAdapter(
                onSessionClick = { session ->
                    val sessionTitle =
                        if (ActivityLogSessionDisplay.isBleBrowserDemo(session.demoType)) {
                            ActivityLogSessionDisplay.displayBleBrowserName(
                                requireContext(),
                                session.customName,
                                session.deviceName,
                            )
                        } else {
                            ActivityLogSessionDisplay.displayName(
                                session.customName,
                                session.demoType,
                                session.demoName,
                            )
                        }
                    findNavController().navigate(
                        R.id.action_recentActivityLogsFragment_to_activityLogDetailFragment,
                        bundleOf(
                            ActivityLogDetailFragment.ARG_SESSION_ID to session.id,
                            ActivityLogDetailFragment.ARG_SESSION_TITLE to sessionTitle,
                        ),
                    )
                },
                onEditClick = { session -> showRenameDialog(session) },
            )
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View? = inflater.inflate(R.layout.fragment_recent_activity_logs, container, false)

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        activity?.title = getString(R.string.recent_activity_logs_title)
        recyclerView = view.findViewById(R.id.rv_sessions)
        emptyView = view.findViewById(R.id.tv_empty)
        recyclerView.layoutManager = LinearLayoutManager(requireContext())
        recyclerView.adapter = adapter

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.sessions.collect { sessions ->
                    adapter.submitList(sessions)
                    emptyView.isVisible = sessions.isEmpty()
                    recyclerView.isVisible = sessions.isNotEmpty()
                    activity?.invalidateOptionsMenu()
                }
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (isActive) {
                    if (viewModel.sessions.value.any {
                            ActivityLogSessionDisplay.isBleBrowserDemo(it.demoType) && it.isActive
                        }
                    ) {
                        viewModel.loadSessions()
                    }
                    delay(BLE_BROWSER_ACTIVE_SESSION_REFRESH_MS)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        (activity as? MainActivity)?.toggleMainNavigation(false)
        viewModel.loadSessions()
    }

    override fun onCreateOptionsMenu(
        menu: Menu,
        inflater: MenuInflater,
    ) {
        inflater.inflate(R.menu.menu_recent_activity_logs, menu)
    }

    override fun onPrepareOptionsMenu(menu: Menu) {
        menu.findItem(R.id.menu_sort_activity_logs)?.isEnabled = viewModel.sessions.value.isNotEmpty()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        when (item.itemId) {
            R.id.menu_sort_activity_logs -> {
                showSortMenu()
                true
            }

            R.id.clear_all_activity_logs -> {
                viewModel.clearAllHistory()
                true
            }

            else -> {
                super.onOptionsItemSelected(item)
            }
        }

    private fun showSortMenu() {
        val toolbar = requireActivity().findViewById<Toolbar>(R.id.toolbar) ?: return
        val anchor = toolbar.findViewById<View>(R.id.menu_sort_activity_logs) ?: toolbar
        PopupMenu(requireContext(), anchor).apply {
            inflate(R.menu.menu_recent_activity_logs_sort_popup)
            when (viewModel.currentSort.value) {
                ActivityLogSessionSort.NAME -> menu.findItem(R.id.action_sort_by_name)?.isChecked = true
                ActivityLogSessionSort.DATE_TIME -> menu.findItem(R.id.action_sort_by_date_time)?.isChecked = true
            }
            setOnMenuItemClickListener { menuItem ->
                when (menuItem.itemId) {
                    R.id.action_sort_by_name -> viewModel.setSortOrder(ActivityLogSessionSort.NAME)
                    R.id.action_sort_by_date_time -> viewModel.setSortOrder(ActivityLogSessionSort.DATE_TIME)
                    else -> return@setOnMenuItemClickListener false
                }
                true
            }
            show()
        }
    }

    private fun showRenameDialog(session: SessionIndexEntry) {
        val dialogView = layoutInflater.inflate(R.layout.dialog_activity_log_rename_session, null)
        val titleView = dialogView.findViewById<TextView>(R.id.tv_dialog_title)
        val contextView = dialogView.findViewById<TextView>(R.id.tv_session_context)
        val nameInput = dialogView.findViewById<EditText>(R.id.et_session_name)
        val cancelButton = dialogView.findViewById<MaterialButton>(R.id.btn_cancel)
        val saveButton = dialogView.findViewById<MaterialButton>(R.id.btn_save)

        titleView.setText(R.string.activity_log_rename_session_title)
        contextView.text =
            if (ActivityLogSessionDisplay.isBleBrowserDemo(session.demoType)) {
                getBleBrowserCardTitle(session)
            } else {
                ActivityLogSessionDisplay.formatDemoNameForDisplay(session.demoType, session.demoName)
            }
        nameInput.apply {
            setText(
                if (ActivityLogSessionDisplay.isBleBrowserDemo(session.demoType)) {
                    getBleBrowserCardTitle(session)
                } else {
                    ActivityLogSessionDisplay.displayName(session.customName, session.demoType, session.demoName)
                },
            )
            filters = arrayOf(InputFilter.LengthFilter(ActivityLogSessionDisplay.MAX_CUSTOM_NAME_LENGTH))
            setSelection(text?.length ?: 0)
        }

        val dialog =
            AlertDialog
                .Builder(requireContext())
                .setView(dialogView)
                .create()

        cancelButton.setOnClickListener { dialog.dismiss() }
        saveButton.setOnClickListener {
            val value = nameInput.text?.toString().orEmpty()
            if (value.trim().length > ActivityLogSessionDisplay.MAX_CUSTOM_NAME_LENGTH) {
                return@setOnClickListener
            }
            viewModel.renameSession(session.id, value)
            dialog.dismiss()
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

    private fun getBleBrowserCardTitle(session: SessionIndexEntry): String =
        ActivityLogSessionDisplay.displayBleBrowserName(
            requireContext(),
            session.customName,
            session.deviceName,
        )

    private class SessionCardAdapter(
        private val onSessionClick: (SessionIndexEntry) -> Unit,
        private val onEditClick: (SessionIndexEntry) -> Unit,
    ) : RecyclerView.Adapter<SessionCardAdapter.SessionViewHolder>() {
        private var sessions: List<SessionIndexEntry> = emptyList()

        fun submitList(items: List<SessionIndexEntry>) {
            sessions = items
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(
            parent: ViewGroup,
            viewType: Int,
        ): SessionViewHolder {
            val view =
                LayoutInflater
                    .from(parent.context)
                    .inflate(R.layout.adapter_session_card, parent, false)
            return SessionViewHolder(view)
        }

        override fun onBindViewHolder(
            holder: SessionViewHolder,
            position: Int,
        ) {
            holder.bind(
                session = sessions[position],
                onSessionClick = onSessionClick,
                onEditClick = onEditClick,
            )
        }

        override fun getItemCount(): Int = sessions.size

        class SessionViewHolder(
            itemView: View,
        ) : RecyclerView.ViewHolder(itemView) {
            private val title: TextView = itemView.findViewById(R.id.tv_demo_name)
            private val demoName: TextView = itemView.findViewById(R.id.tv_session_demo_name)
            private val eventCount: TextView = itemView.findViewById(R.id.tv_event_count)
            private val endedAt: TextView = itemView.findViewById(R.id.tv_ended_at)
            private val editButton: ImageButton = itemView.findViewById(R.id.btn_edit_session_name)

            fun bind(
                session: SessionIndexEntry,
                onSessionClick: (SessionIndexEntry) -> Unit,
                onEditClick: (SessionIndexEntry) -> Unit,
            ) {
                val context = itemView.context
                if (ActivityLogSessionDisplay.isBleBrowserDemo(session.demoType)) {
                    title.text =
                        ActivityLogSessionDisplay.displayBleBrowserName(
                            context,
                            session.customName,
                            session.deviceName,
                        )
                    demoName.visibility = View.VISIBLE
                    eventCount.visibility = View.VISIBLE
                    val statusLabel =
                        if (session.isActive) {
                            context.getString(R.string.activity_log_ble_browser_status_active)
                        } else {
                            context.getString(R.string.activity_log_ble_browser_status_completed)
                        }
                    demoName.text = context.getString(R.string.activity_log_ble_browser_status_value, statusLabel)
                    eventCount.text =
                        context.getString(
                            R.string.activity_log_session_total_events_value,
                            session.eventCount,
                        )
                    endedAt.text =
                        context.getString(
                            R.string.activity_log_session_date_value,
                            ActivityLogSessionDisplay.formatSessionDate(
                                if (session.isActive) session.startedAt else session.endedAt,
                            ),
                        )
                } else {
                    val formattedDemoName =
                        ActivityLogSessionDisplay.formatDemoNameForDisplay(
                            session.demoType,
                            session.demoName,
                        )
                    title.text = ActivityLogSessionDisplay.displayName(session.customName, formattedDemoName)
                    demoName.visibility = View.VISIBLE
                    eventCount.visibility = View.VISIBLE
                    val demoNameValue =
                        if (session.demoType == ActivityLogDemoTypes.MATTER_DEMO) {
                            context.getString(R.string.matter_demo_title)
                        } else {
                            formattedDemoName
                        }
                    demoName.text =
                        context.getString(
                            R.string.activity_log_session_demo_name_value,
                            demoNameValue,
                        )
                    eventCount.text =
                        context.getString(
                            R.string.activity_log_session_total_events_value,
                            session.eventCount,
                        )
                    endedAt.text =
                        context.getString(
                            R.string.activity_log_session_date_value,
                            ActivityLogSessionDisplay.formatSessionDate(session.endedAt),
                        )
                }
                itemView.setOnClickListener { onSessionClick(session) }
                editButton.setOnClickListener { onEditClick(session) }
            }
        }
    }

    companion object {
        private const val BLE_BROWSER_ACTIVE_SESSION_REFRESH_MS = 500L
    }
}
