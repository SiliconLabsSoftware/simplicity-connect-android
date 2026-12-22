package com.siliconlabs.bledemo.features.activity_log.data.local

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction

@Dao
interface ActivityLogArchiveDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: ArchivedSessionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEntries(entries: List<ArchivedLogEntryEntity>)

    @Transaction
    suspend fun insertSessionWithEntries(
        session: ArchivedSessionEntity,
        entries: List<ArchivedLogEntryEntity>,
    ) {
        insertSession(session)
        insertEntries(entries)
    }

    @Query("SELECT * FROM archived_sessions ORDER BY endedAt DESC")
    suspend fun listSessions(): List<ArchivedSessionEntity>

    @Query("SELECT COUNT(*) FROM archived_sessions")
    suspend fun sessionCount(): Int

    @Query("SELECT * FROM archived_sessions WHERE id = :sessionId LIMIT 1")
    suspend fun getSession(sessionId: String): ArchivedSessionEntity?

    @Query(
        "SELECT * FROM archived_log_entries WHERE sessionId = :sessionId ORDER BY position ASC",
    )
    suspend fun getEntriesForSession(sessionId: String): List<ArchivedLogEntryEntity>

    @Query(
        "SELECT * FROM archived_log_entries WHERE sessionId = :sessionId ORDER BY position ASC",
    )
    fun pagingEntriesForSession(sessionId: String): PagingSource<Int, ArchivedLogEntryEntity>

    @Query("SELECT COUNT(*) FROM archived_log_entries WHERE sessionId = :sessionId")
    suspend fun entryCountForSession(sessionId: String): Int

    @Query("DELETE FROM archived_sessions")
    suspend fun clearAllSessions()

    @Query("DELETE FROM archived_log_entries")
    suspend fun clearAllEntries()

    @Query("UPDATE archived_sessions SET customName = :customName WHERE id = :sessionId")
    suspend fun updateSessionCustomName(
        sessionId: String,
        customName: String?,
    )

    @Query("DELETE FROM archived_sessions WHERE id = :sessionId")
    suspend fun deleteSession(sessionId: String)

    @Query("DELETE FROM archived_log_entries WHERE sessionId = :sessionId")
    suspend fun deleteEntriesForSession(sessionId: String)

    @Query("DELETE FROM archived_sessions WHERE endedAt < :cutoffEpochMs")
    suspend fun deleteSessionsEndedBefore(cutoffEpochMs: Long): Int

    @Query(
        """
        DELETE FROM archived_log_entries
        WHERE sessionId NOT IN (SELECT id FROM archived_sessions)
        """,
    )
    suspend fun deleteOrphanedEntries(): Int

    /**
     * Removes archived sessions whose [ArchivedSessionEntity.endedAt] is older than [cutoffEpochMs].
     * Live (in-memory) Activity Log data is not touched. Returns deleted session count.
     */
    @Transaction
    suspend fun pruneSessionsEndedBefore(cutoffEpochMs: Long): Int {
        val deletedSessions = deleteSessionsEndedBefore(cutoffEpochMs)
        // FK CASCADE removes entries for deleted sessions; this sweeps any orphans.
        deleteOrphanedEntries()
        return deletedSessions
    }

    @Transaction
    suspend fun clearAll() {
        clearAllEntries()
        clearAllSessions()
    }
}
