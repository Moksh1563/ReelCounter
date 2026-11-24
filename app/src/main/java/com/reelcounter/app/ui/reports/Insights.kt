package com.reelcounter.app.ui.reports

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingFlat
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.reelcounter.app.R
import com.reelcounter.app.data.Days
import com.reelcounter.app.data.TrackedApp
import com.reelcounter.app.ui.formatDayLabel
import com.reelcounter.app.ui.formatDuration
import com.reelcounter.app.ui.formatHour
import kotlin.math.roundToInt

/** One computed observation about a period. Presentation lives in [toCard]. */
sealed interface Insight {
    data class BestDay(val day: String, val count: Int) : Insight
    data class WorstDay(val day: String, val count: Int) : Insight

    /** [days] consecutive days at or under [limit], ending today. 0 means today is already over. */
    data class Streak(val days: Int, val limit: Int) : Insight
    data class OverLimit(val days: Int, val outOf: Int, val limit: Int) : Insight
    data class Trend(val current: Int, val previous: Int, val periodDays: Int) : Insight {
        /** Percent change vs the previous period, or null when there is nothing to compare with. */
        val percent: Int?
            get() = if (previous == 0) null else ((current - previous) * 100.0 / previous).roundToInt()
    }
    data class TopApp(val app: TrackedApp, val count: Int, val sharePercent: Int) : Insight
    data class BusiestHour(val hour: Int, val count: Int) : Insight
    data class TimeEquivalent(val durationMs: Long) : Insight
}

/** Everything [Insights.compute] needs. [days] and [totals] are parallel lists, oldest first. */
data class InsightInput(
    val days: List<String>,
    val totals: List<Int>,
    val today: String,
    val dailyLimit: Int,
    val previousTotal: Int,
    val perApp: List<Pair<TrackedApp, Int>>,
    val hourly: List<Int>,
    val totalDurationMs: Long,
    /** Count for every day with data, across all history (for streaks). */
    val allDayCounts: Map<String, Int>,
)

data class InsightCard(val icon: ImageVector, val title: String, val detail: String)

/** Pure insight calculations. */
object Insights {

    fun compute(input: InsightInput): List<Insight> {
        val total = input.totals.sum()
        if (total == 0 && input.previousTotal == 0) return emptyList()
        val out = mutableListOf<Insight>()

        out += Insight.Trend(total, input.previousTotal, input.days.size)

        if (input.dailyLimit > 0) {
            out += Insight.Streak(
                streakUnderLimit(input.allDayCounts, input.today, input.dailyLimit),
                input.dailyLimit,
            )
            out += Insight.OverLimit(
                daysOverLimit(input.totals, input.dailyLimit),
                input.days.size,
                input.dailyLimit,
            )
        }

        val worst = worstDay(input.days, input.totals)
        val best = bestDay(input.days, input.totals, input.today)
        if (best != null && best.day != worst?.day) out += best
        if (worst != null) out += worst

        topApp(input.perApp)?.let { out += it }
        busiestHour(input.hourly)?.let { out += Insight.BusiestHour(it, input.hourly[it]) }
        if (input.totalDurationMs >= 60_000L) out += Insight.TimeEquivalent(input.totalDurationMs)
        return out
    }

    /** Lowest non-zero day, ignoring today because it is not finished yet. */
    fun bestDay(days: List<String>, totals: List<Int>, today: String): Insight.BestDay? =
        days.indices
            .filter { days[it] != today && totals[it] > 0 }
            .minByOrNull { totals[it] }
            ?.let { Insight.BestDay(days[it], totals[it]) }

    /** Highest day in the period. */
    fun worstDay(days: List<String>, totals: List<Int>): Insight.WorstDay? =
        days.indices
            .filter { totals[it] > 0 }
            .maxByOrNull { totals[it] }
            ?.let { Insight.WorstDay(days[it], totals[it]) }

    /**
     * Consecutive days at or under [limit], counting back from yesterday, plus today when
     * today is under too. Returns 0 when today is already over. Days before the first
     * recorded day are not counted.
     */
    fun streakUnderLimit(counts: Map<String, Int>, today: String, limit: Int): Int {
        if (limit <= 0) return 0
        if ((counts[today] ?: 0) > limit) return 0
        val first = counts.keys.minOrNull() ?: return 1
        val firstDate = Days.parse(first)
        var streak = 1
        var d = Days.parse(today).minusDays(1)
        while (!d.isBefore(firstDate) && (counts[Days.keyOf(d)] ?: 0) <= limit) {
            streak++
            d = d.minusDays(1)
        }
        return streak
    }

    fun daysOverLimit(totals: List<Int>, limit: Int): Int =
        if (limit <= 0) 0 else totals.count { it > limit }

    fun topApp(perApp: List<Pair<TrackedApp, Int>>): Insight.TopApp? {
        val total = perApp.sumOf { it.second }
        val top = perApp.maxByOrNull { it.second } ?: return null
        if (total == 0 || top.second == 0) return null
        return Insight.TopApp(top.first, top.second, (top.second * 100.0 / total).roundToInt())
    }

    /** Hour index with the most reels, or null when all are zero. */
    fun busiestHour(hourly: List<Int>): Int? {
        val max = hourly.maxOrNull() ?: return null
        if (max <= 0) return null
        return hourly.indexOf(max)
    }
}

@Composable
fun Insight.toCard(): InsightCard = when (this) {
    is Insight.BestDay -> InsightCard(
        Icons.Rounded.ThumbUp,
        stringResource(R.string.reports_insight_best_title),
        stringResource(R.string.reports_insight_best_detail, formatDayLabel(day), count),
    )
    is Insight.WorstDay -> InsightCard(
        Icons.Rounded.Whatshot,
        stringResource(R.string.reports_insight_worst_title),
        stringResource(R.string.reports_insight_worst_detail, formatDayLabel(day), count),
    )
    is Insight.Streak -> InsightCard(
        Icons.Rounded.LocalFireDepartment,
        stringResource(R.string.reports_insight_streak_title),
        if (days > 0) {
            pluralStringResource(R.plurals.reports_insight_streak_detail, days, days, limit)
        } else {
            stringResource(R.string.reports_insight_streak_none, limit)
        },
    )
    is Insight.OverLimit -> InsightCard(
        Icons.Rounded.Warning,
        stringResource(R.string.reports_insight_over_title),
        stringResource(R.string.reports_insight_over_detail, days, outOf, limit),
    )
    is Insight.Trend -> {
        val p = percent
        InsightCard(
            when {
                p == null || p == 0 -> Icons.AutoMirrored.Rounded.TrendingFlat
                p > 0 -> Icons.AutoMirrored.Rounded.TrendingUp
                else -> Icons.AutoMirrored.Rounded.TrendingDown
            },
            stringResource(R.string.reports_insight_trend_title),
            when {
                p == null -> stringResource(R.string.reports_insight_trend_new, periodDays)
                p == 0 -> stringResource(R.string.reports_insight_trend_same, periodDays, previous)
                p > 0 -> stringResource(R.string.reports_insight_trend_up, p, periodDays, previous)
                else -> stringResource(R.string.reports_insight_trend_down, -p, periodDays, previous)
            },
        )
    }
    is Insight.TopApp -> InsightCard(
        Icons.Rounded.EmojiEvents,
        stringResource(R.string.reports_insight_top_app_title),
        stringResource(
            R.string.reports_insight_top_app_detail,
            app.displayName, app.feedName, count, sharePercent,
        ),
    )
    is Insight.BusiestHour -> InsightCard(
        Icons.Rounded.Schedule,
        stringResource(R.string.reports_insight_hour_title),
        stringResource(R.string.reports_insight_hour_detail, formatHour(hour), count),
    )
    is Insight.TimeEquivalent -> {
        val text = formatDuration(durationMs)
        val minutes = durationMs / 60_000.0
        val detail = when {
            minutes >= 120 -> {
                val n = (minutes / 120.0).roundToInt().coerceAtLeast(1)
                pluralStringResource(R.plurals.reports_equiv_movies, n, text, n)
            }
            minutes >= 22 -> {
                val n = (minutes / 22.0).roundToInt().coerceAtLeast(1)
                pluralStringResource(R.plurals.reports_equiv_episodes, n, text, n)
            }
            else -> {
                val n = (minutes / 3.5).roundToInt().coerceAtLeast(1)
                pluralStringResource(R.plurals.reports_equiv_songs, n, text, n)
            }
        }
        InsightCard(Icons.Rounded.Movie, stringResource(R.string.reports_insight_time_title), detail)
    }
}
