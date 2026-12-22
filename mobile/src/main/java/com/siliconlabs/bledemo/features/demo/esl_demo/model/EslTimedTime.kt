package com.siliconlabs.bledemo.features.demo.esl_demo.model

import java.util.Calendar
import java.util.Locale
import java.util.regex.Pattern

/**
 * Parses and validates ESL AP `--time` / `-t` values (`hh:mm:ss` or `hh:mm:ss.f`).
 * The Access Point computes delay from its local clock; this helper only validates
 * the CLI string and provides phone-local “already passed today” hints.
 */
object EslTimedTime {
    private val TIME_PATTERN: Pattern =
        Pattern.compile(
            "^(\\d{1,2}):(\\d{2}):(\\d{2})(?:\\.(\\d))?$",
        )

    /**
     * @return normalized `hh:mm:ss` or `hh:mm:ss.f` on success, null if invalid
     */
    fun normalizeOrNull(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val matcher = TIME_PATTERN.matcher(trimmed)
        if (!matcher.matches()) return null

        val hours = matcher.group(1)?.toIntOrNull() ?: return null
        val minutes = matcher.group(2)?.toIntOrNull() ?: return null
        val seconds = matcher.group(3)?.toIntOrNull() ?: return null
        val fraction = matcher.group(4)

        if (hours !in 0..23 || minutes !in 0..59 || seconds !in 0..59) return null

        val base = String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
        return if (fraction != null) "$base.$fraction" else base
    }

    /**
     * Best-effort phone-local check: if [normalizedTime] is earlier than now today,
     * the AP (with no `--date`) will typically schedule it for tomorrow.
     */
    fun isLikelyTomorrow(
        normalizedTime: String,
        nowMillis: Long = System.currentTimeMillis(),
    ): Boolean {
        val target = parseTargetCalendar(normalizedTime, nowMillis) ?: return false
        val now = Calendar.getInstance().apply { timeInMillis = nowMillis }
        return !target.after(now)
    }

    /**
     * Milliseconds until the next phone-local occurrence of [normalizedTime].
     * If that clock time is not after now today, uses tomorrow (AP parity with no `--date`).
     */
    fun millisUntilNextOccurrence(
        normalizedTime: String,
        nowMillis: Long = System.currentTimeMillis(),
    ): Long {
        val target = parseTargetCalendar(normalizedTime, nowMillis) ?: return 0L
        val now = Calendar.getInstance().apply { timeInMillis = nowMillis }
        if (!target.after(now)) {
            target.add(Calendar.DAY_OF_YEAR, 1)
        }
        return (target.timeInMillis - nowMillis).coerceAtLeast(0L)
    }

    private fun parseTargetCalendar(
        normalizedTime: String,
        nowMillis: Long,
    ): Calendar? {
        val matcher = TIME_PATTERN.matcher(normalizedTime)
        if (!matcher.matches()) return null
        val hours = matcher.group(1)?.toIntOrNull() ?: return null
        val minutes = matcher.group(2)?.toIntOrNull() ?: return null
        val seconds = matcher.group(3)?.toIntOrNull() ?: return null
        return Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, hours)
            set(Calendar.MINUTE, minutes)
            set(Calendar.SECOND, seconds)
            set(Calendar.MILLISECOND, 0)
        }
    }
}
