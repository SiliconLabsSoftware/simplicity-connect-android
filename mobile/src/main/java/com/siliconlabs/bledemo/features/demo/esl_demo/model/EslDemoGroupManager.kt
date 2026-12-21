package com.siliconlabs.bledemo.features.demo.esl_demo.model

/**
 * Fixed three-group registry mapped to ESL Address group IDs 0…2.
 * Mirrors iOS [SILESLDemoGroupManager].
 *
 * Protocol / CLI use 0-based IDs (`-g 0|1|2`). UI labels are 1-based
 * (Group 1 / 2 / 3), matching iOS — see [displayOrdinal].
 */
class EslDemoGroupManager {
    data class Group(
        val id: Int,
        val name: String,
    )

    private val groups: List<Group> =
        FIXED_GROUP_IDS.map { id ->
            Group(id = id, name = "Group ${displayOrdinal(id)}")
        }

    fun group(id: Int): Group? = groups.firstOrNull { it.id == id }

    fun allGroups(): List<Group> = groups

    fun members(
        groupId: Int,
        tags: List<TagInfo>,
    ): List<TagInfo> = tags.filter { it.groupId == groupId }

    fun normalizeGroupId(groupId: Int): Int = if (group(groupId) != null) groupId else DEFAULT_GROUP_ID

    /** 1-based UI ordinal for [groupId] (iOS parity). */
    fun displayOrdinalFor(groupId: Int): Int = displayOrdinal(normalizeGroupId(groupId))

    companion object {
        const val DEFAULT_GROUP_ID = 0
        const val MAX_GROUPS = 3
        val FIXED_GROUP_IDS = listOf(0, 1, 2)

        /**
         * Convert ESL protocol group id (0…2) to UI label number (1…3).
         * Does not change CLI/`-g` values — display only.
         */
        fun displayOrdinal(groupId: Int): Int {
            val id = if (groupId in FIXED_GROUP_IDS) groupId else DEFAULT_GROUP_ID
            return id + 1
        }
    }
}
