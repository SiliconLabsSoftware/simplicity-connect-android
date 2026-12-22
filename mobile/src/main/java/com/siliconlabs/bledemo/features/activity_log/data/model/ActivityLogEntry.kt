package com.siliconlabs.bledemo.features.activity_log.data.model

data class ActivityLogEntry(
    val time: String,
    val title: String,
    val details: String,
    val pinToTop: Boolean = false,
) {
    val info: String get() = if (details.isBlank()) title else "$title\n$details"

    companion object {
        fun fromStoredInfo(
            time: String,
            info: String,
        ): ActivityLogEntry {
            val lines = info.lines()
            if (lines.isEmpty()) return ActivityLogEntry(time, "", "")
            if (lines.size == 1) return ActivityLogEntry(time, lines[0], "")
            return ActivityLogEntry(time, lines.first(), lines.drop(1).joinToString("\n"))
        }
    }
}
