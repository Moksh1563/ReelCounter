package com.reelcounter.app.ui.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.reelcounter.app.R
import com.reelcounter.app.data.ReelRepository
import com.reelcounter.app.ui.components.AppBreakdownList
import com.reelcounter.app.ui.components.Bar
import com.reelcounter.app.ui.components.BarChart
import com.reelcounter.app.ui.components.EmptyState
import com.reelcounter.app.ui.components.SectionHeader
import com.reelcounter.app.ui.components.Segment
import com.reelcounter.app.ui.components.StatCard
import com.reelcounter.app.ui.formatDayLabel
import com.reelcounter.app.ui.formatDuration
import com.reelcounter.app.ui.formatHour
import com.reelcounter.app.ui.formatTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayDetailScreen(day: String, onBack: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val vm: DayDetailViewModel = viewModel(
        key = "day-detail-$day",
        factory = DayDetailViewModel.factory(ReelRepository.get(context), day),
    )
    val state by vm.state.collectAsStateWithLifecycle()

    // The app's outer Scaffold already pads for system bars, so this one adds no insets.
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text(formatDayLabel(day)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.reports_back),
                        )
                    }
                },
                windowInsets = WindowInsets(0, 0, 0, 0),
            )
        },
    ) { padding ->
        if (state.loading) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }
        if (state.count == 0 && state.durationMs == 0L) {
            EmptyState(
                title = stringResource(R.string.reports_day_empty_title),
                message = stringResource(R.string.reports_day_empty_message),
                modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
            )
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { DayStats(state) }
            if (state.dailyLimit > 0) {
                item { SectionHeader(stringResource(R.string.reports_day_vs_limit)) }
                item { LimitCard(state.count, state.dailyLimit) }
            }
            if (state.rows.isNotEmpty()) {
                item { SectionHeader(stringResource(R.string.reports_day_by_app)) }
                item { AppBreakdownList(state.rows, Modifier.fillMaxWidth()) }
            }
            item { SectionHeader(stringResource(R.string.reports_day_hourly)) }
            item { HourlyCard(state.hourly) }
        }
    }
}

@Composable
private fun DayStats(state: DayDetailUiState) {
    val none = stringResource(R.string.reports_day_none)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCard(
                title = stringResource(R.string.reports_day_reels),
                value = state.count.toString(),
                modifier = Modifier.weight(1f),
                subtitle = if (state.dailyLimit > 0) {
                    stringResource(R.string.reports_day_of_limit, state.dailyLimit)
                } else {
                    stringResource(R.string.reports_day_no_limit)
                },
                icon = Icons.Rounded.PlayCircle,
            )
            StatCard(
                title = stringResource(R.string.reports_day_watch_time),
                value = formatDuration(state.durationMs),
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.Timer,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCard(
                title = stringResource(R.string.reports_day_sessions),
                value = state.sessions.toString(),
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.History,
            )
            StatCard(
                title = stringResource(R.string.reports_day_first_reel),
                value = state.firstViewMs?.let { formatTime(it) } ?: none,
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.WbSunny,
            )
            StatCard(
                title = stringResource(R.string.reports_day_last_reel),
                value = state.lastViewMs?.let { formatTime(it) } ?: none,
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.Bedtime,
            )
        }
    }
}

@Composable
private fun LimitCard(count: Int, limit: Int) {
    val over = count > limit
    val fraction = (count.toFloat() / limit).coerceIn(0f, 1f)
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                if (over) {
                    stringResource(R.string.reports_day_limit_over, count - limit, limit)
                } else {
                    stringResource(R.string.reports_day_limit_under, limit - count, limit)
                },
                style = MaterialTheme.typography.bodyLarge,
                color = if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth().height(8.dp),
                color = if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun HourlyCard(hourly: List<Int>) {
    val color = MaterialTheme.colorScheme.primary
    val busiest = hourly.withIndex().maxByOrNull { it.value }?.takeIf { it.value > 0 }?.index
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
