package com.reelcounter.app.ui.reports

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AvTimer
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.reelcounter.app.R
import com.reelcounter.app.data.Days
import com.reelcounter.app.data.ReelRepository
import com.reelcounter.app.data.TrackedApp
import com.reelcounter.app.ui.components.Bar
import com.reelcounter.app.ui.components.BarChart
import com.reelcounter.app.ui.components.DonutChart
import com.reelcounter.app.ui.components.EmptyState
import com.reelcounter.app.ui.components.SectionHeader
import com.reelcounter.app.ui.components.Segment
import com.reelcounter.app.ui.components.StatCard
import com.reelcounter.app.ui.formatDuration
import com.reelcounter.app.ui.formatHour
import com.reelcounter.app.ui.formatShortDay
import com.reelcounter.app.ui.uiColor
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private val shortDate: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportsScreen(onOpenDay: (String) -> Unit) {
    val context = LocalContext.current.applicationContext
    val vm: ReportsViewModel = viewModel(factory = ReportsViewModel.factory(ReelRepository.get(context)))
    val selected by vm.selectedRange.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()

    val ranges = ReportRange.entries
    val rangeLabels = listOf(
        stringResource(R.string.reports_range_week),
        stringResource(R.string.reports_range_month),
        stringResource(R.string.reports_range_quarter),
    )

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                stringResource(R.string.reports_title),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
        item {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                ranges.forEachIndexed { index, r ->
                    SegmentedButton(
                        selected = r == selected,
                        onClick = { vm.select(r) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = ranges.size),
                    ) {
                        Text(rangeLabels[index])
                    }
                }
            }
        }

        val current = state.range == selected && !state.loading
        if (!current) {
            item {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            return@LazyColumn
        }
        if (state.totalCount == 0) {
            item {
                EmptyState(
                    title = stringResource(R.string.reports_empty_title),
                    message = stringResource(R.string.reports_empty_message),
                    modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                )
            }
            if (state.insights.isNotEmpty()) {
                item { SectionHeader(stringResource(R.string.reports_insights)) }
                items(state.insights, key = { it::class.java.name }) { InsightRow(it) }
            }
            return@LazyColumn
        }

        item { SummaryStats(state) }

        item {
            val weekly = state.range == ReportRange.QUARTER
            SectionHeader(
                stringResource(if (weekly) R.string.reports_weekly_chart else R.string.reports_daily_chart)
            )
        }
        item { CountsChart(state, onOpenDay) }

        item { SectionHeader(stringResource(R.string.reports_app_share)) }
        item { ShareCard(state) }

        item { SectionHeader(stringResource(R.string.reports_peak_hours)) }
        item { PeakHoursCard(state.hourly) }

        if (state.insights.isNotEmpty()) {
            item { SectionHeader(stringResource(R.string.reports_insights)) }
            items(state.insights, key = { it::class.java.name }) { InsightRow(it) }
        }
    }
}

@Composable
private fun SummaryStats(state: ReportsUiState) {
    val n = state.days.size.coerceAtLeast(1)
    val avg = (state.totalCount.toFloat() / n).roundToInt()
    val period = stringResource(R.string.reports_last_n_days, state.range.days)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCard(
                title = stringResource(R.string.reports_total_reels),
                value = state.totalCount.toString(),
                modifier = Modifier.weight(1f),
                subtitle = period,
                icon = Icons.Rounded.PlayCircle,
            )
            StatCard(
                title = stringResource(R.string.reports_daily_average),
                value = avg.toString(),
                modifier = Modifier.weight(1f),
                subtitle = stringResource(R.string.reports_reels_per_day),
                icon = Icons.Rounded.DateRange,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCard(
                title = stringResource(R.string.reports_total_watch_time),
                value = formatDuration(state.totalDurationMs),
                modifier = Modifier.weight(1f),
                subtitle = period,
                icon = Icons.Rounded.Timer,
            )
            StatCard(
                title = stringResource(R.string.reports_avg_watch_time),
                value = formatDuration(state.totalDurationMs / n),
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.AvTimer,
            )
        }
    }
}

private fun stackedSegments(counts: Map<TrackedApp, Int>): List<Segment> =
    TrackedApp.entries.mapNotNull { app ->
        val c = counts[app] ?: 0
        if (c > 0) Segment(c.toFloat(), app.uiColor()) else null
    }

@Composable
private fun CountsChart(state: ReportsUiState, onOpenDay: (String) -> Unit) {
    val weekly = state.range == ReportRange.QUARTER
    val bars: List<Bar> = remember(state) {
        if (weekly) {
            // Group into 7-day buckets ending today, oldest first.
            val idx = state.days.indices.toList().reversed().chunked(7).reversed().map { it.reversed() }
            idx.mapIndexed { i, bucket ->
                val merged = HashMap<TrackedApp, Int>()
                for (d in bucket) {
                    for ((app, c) in state.dailyPerApp[d]) merged[app] = (merged[app] ?: 0) + c
                }
                val showLabel = (idx.size - 1 - i) % 2 == 0
                val label = if (showLabel) Days.parse(state.days[bucket.first()]).format(shortDate) else ""
                Bar(label, stackedSegments(merged))
            }
        } else {
            val n = state.days.size
            state.days.mapIndexed { i, day ->
                val label = when {
                    n <= 7 -> formatShortDay(day)
                    (n - 1 - i) % 5 == 0 -> Days.parse(day).dayOfMonth.toString()
                    else -> ""
                }
                Bar(label, stackedSegments(state.dailyPerApp[i]))
            }
        }
    }
    val limitLine = when {
        state.dailyLimit <= 0 -> null
        weekly -> state.dailyLimit * 7f
        else -> state.dailyLimit.toFloat()
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(16.dp)) {
            BarChart(
                bars = bars,
                modifier = Modifier.fillMaxWidth().height(200.dp),
                highlightIndex = bars.lastIndex.takeIf { it >= 0 },
                limitLine = limitLine,
                onBarClick = if (weekly) null else { i -> state.days.getOrNull(i)?.let(onOpenDay) },
            )
            if (!weekly) {
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.reports_chart_tap_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ShareCard(state: ReportsUiState) {
    val total = state.perApp.sumOf { it.second }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            DonutChart(
                slices = state.perApp.map { (app, c) -> Segment(c.toFloat(), app.uiColor()) },
                centerText = total.toString(),
                centerSubText = stringResource(R.string.reports_reels),
                modifier = Modifier.size(180.dp),
            )
            Spacer(Modifier.height(16.dp))
            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                state.perApp.forEach { (app, c) ->
                    val pct = if (total == 0) 0 else (c * 100f / total).roundToInt()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(10.dp)
                                .background(app.uiColor(), CircleShape)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "${app.displayName} ${app.feedName}",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            stringResource(R.string.reports_legend_value, c, pct),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PeakHoursCard(hourly: List<Int>) {
    val color = MaterialTheme.colorScheme.primary
    val busiest = Insights.busiestHour(hourly)
    val bars = remember(hourly, color) {
        hourly.mapIndexed { h, c ->
            Bar(
                label = if (h % 6 == 0) formatHour(h) else "",
                segments = if (c > 0) listOf(Segment(c.toFloat(), color)) else emptyList(),
            )
        }
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        BarChart(
            bars = bars,
            modifier = Modifier.fillMaxWidth().height(160.dp).padding(16.dp),
            highlightIndex = busiest,
        )
    }
}

@Composable
internal fun InsightRow(insight: Insight) {
    val card = insight.toCard()
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    card.icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            Spacer(Modifier.width(16.dp))
            Column {
                Text(card.title, style = MaterialTheme.typography.titleSmall)
                Text(
                    card.detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
