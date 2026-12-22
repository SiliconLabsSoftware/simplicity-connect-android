package com.siliconlabs.bledemo.features.activity_log.data.local

import androidx.paging.PagingSource
import androidx.paging.PagingState
import com.siliconlabs.bledemo.features.activity_log.data.model.ActivityLogEntry

internal class ExpandedArchivedLogPagingSource(
    private val sessionId: String,
    private val dao: ActivityLogArchiveDao,
    private val expandEntry: (ArchivedLogEntryEntity) -> List<ActivityLogEntry>,
    private val entryFilter: ((List<ActivityLogEntry>) -> List<ActivityLogEntry>)? = null,
) : PagingSource<Int, ActivityLogEntry>() {
    private var cachedExpanded: List<ActivityLogEntry>? = null

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, ActivityLogEntry> =
        try {
            val expanded =
                cachedExpanded ?: dao
                    .getEntriesForSession(sessionId)
                    .flatMap(expandEntry)
                    .let { entries -> entryFilter?.invoke(entries) ?: entries }
                    .also { cachedExpanded = it }

            val offset = params.key ?: 0
            val end = minOf(offset + params.loadSize, expanded.size)
            if (offset >= expanded.size) {
                LoadResult.Page(emptyList(), prevKey = null, nextKey = null)
            } else {
                val page = expanded.subList(offset, end)
                LoadResult.Page(
                    data = page,
                    prevKey = if (offset == 0) null else maxOf(0, offset - params.loadSize),
                    nextKey = if (end < expanded.size) end else null,
                )
            }
        } catch (e: Exception) {
            LoadResult.Error(e)
        }

    override fun getRefreshKey(state: PagingState<Int, ActivityLogEntry>): Int? =
        state.anchorPosition?.let { anchor ->
            val page = state.closestPageToPosition(anchor)
            page?.prevKey?.plus(state.config.pageSize) ?: page?.nextKey?.minus(state.config.pageSize)
        }
}
