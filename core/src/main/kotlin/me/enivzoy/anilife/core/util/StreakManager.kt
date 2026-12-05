package me.enivzoy.anilife.core.util

import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class StreakUpdate(
    val current: Int,
    val longest: Int,
    val lastOpenedDate: String,
    val newDay: Boolean,
)

object StreakManager {
    fun update(
        today: LocalDate,
        lastOpenedDate: String,
        currentStreak: Int,
        longestStreak: Int,
    ): StreakUpdate {
        val previous = runCatching { LocalDate.parse(lastOpenedDate) }.getOrNull()
        val current = currentStreak.coerceAtLeast(0)
        val longest = longestStreak.coerceAtLeast(0)
        if (previous == null) {
            return StreakUpdate(
                current = 1,
                longest = maxOf(longest, 1),
                lastOpenedDate = today.toString(),
                newDay = true,
            )
        }
        val days = ChronoUnit.DAYS.between(previous, today)
        val next = when {
            days == 0L -> current
            days == 1L -> (current + 1).coerceAtLeast(1)
            else -> 1
        }
        return StreakUpdate(
            current = next,
            longest = maxOf(longest, next),
            lastOpenedDate = today.toString(),
            newDay = days != 0L,
        )
    }
}