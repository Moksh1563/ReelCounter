package com.reelcounter.app.ui.today

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.reelcounter.app.R
import com.reelcounter.app.data.ReelRepository
import com.reelcounter.app.data.TrackedApp
import com.reelcounter.app.service.ServiceStatus
import com.reelcounter.app.service.WatcherStatus
import com.reelcounter.app.ui.components.AppBreakdownList
import com.reelcounter.app.ui.components.Bar
import com.reelcounter.app.ui.components.BarChart
import com.reelcounter.app.ui.components.EmptyState
import com.reelcounter.app.ui.components.ProgressRing
import com.reelcounter.app.ui.components.ScreenHeader
import com.reelcounter.app.ui.components.SectionHeader
import com.reelcounter.app.ui.components.Segment
import com.reelcounter.app.ui.components.StatCard
import com.reelcounter.app.ui.formatDuration
import com.reelcounter.app.ui.formatHour
import com.reelcounter.app.ui.formatLongDate
import com.reelcounter.app.ui.formatTime
import com.reelcounter.app.ui.goals.GoalsCard
import com.reelcounter.app.ui.uiColor
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun TodayScreen(onOpenDay: (String) -> Unit) {
    val context = LocalContext.current
    val repo = remember { ReelRepository.get(context.applicationContext) }
    val vm: TodayViewModel = viewModel(factory = TodayViewModel.factory(repo))
    val state by vm.state.collectAsStateWithLifecycle()
    val running by ServiceStatus.running.collectAsStateWithLifecycle()
    val liveFeed by ServiceStatus.liveFeed.collectAsStateWithLifecycle()

    var enabled by remember { mutableStateOf(ServiceStatus.isEnabled(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        enabled = ServiceStatus.isEnabled(context)
    }
    val serviceOn = enabled || running
    // "Only on in Instagram & YouTube": the service is off by design outside those apps, so no nag.
    val watcher by WatcherStatus.state.collectAsStateWithLifecycle()
    val watcherReady = watcher.running && !watcher.needsSetup

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "header") {
            ScreenHeader(
                title = stringResource(R.string.ui_today_title),
                subtitle = formatLongDate(state.day),
            )
        }

        if (!serviceOn && watcherReady) {
            item(key = "watcher_ready") { WatcherReadyCard() }
        } else if (!serviceOn) {
            item(key = "setup") { SetupCard() }
        }

        if (state.loading) {
            item(key = "loading") {
                Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        } else {
            item(key = "hero") { HeroCard(state = state, liveFeed = liveFeed) }
            item(key = "stats") { StatGrid(state) }
            item(key = "goals") { GoalsCard() }

            item(key = "apps_header") { SectionHeader(stringResource(R.string.ui_today_by_app)) }
            item(key = "apps") {
                if (state.rows.isEmpty()) {
                    EmptyState(
                        title = stringResource(R.string.ui_today_empty_title),
                        message = stringResource(R.string.ui_today_empty_message),
                    )
                } else {
                    SurfaceCard { AppBreakdownList(state.rows, Modifier.padding(16.dp)) }
                }
            }

            item(key = "hourly_header") { SectionHeader(stringResource(R.string.ui_today_through_day)) }
            item(key = "hourly") { HourlyCard(state) }

            item(key = "compare_header") { SectionHeader(stringResource(R.string.ui_today_compare)) }
            item(key = "compare") { CompareCard(state) }

            item(key = "details") {
                TextButton(
                    onClick = { onOpenDay(state.day) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.ui_today_open_details))
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Rounded.ChevronRight, contentDescription = null)
                }
            }
        }
    }
}

@Composable
private fun SurfaceCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        content()
    }
}

// ---------------------------------------------------------------- Hero

@Composable
private fun HeroCard(state: TodayUiState, liveFeed: TrackedApp?) {
    val animatedCount by animateIntAsState(
        targetValue = state.count,
        animationSpec = tween(durationMillis = 700),
        label = "count",
    )
    val limit = state.dailyLimit
    val progress = if (limit > 0) state.count / limit.toFloat() else 0f
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(durationMillis = 900),
        label = "progress",
    )
    val over = limit > 0 && state.count >= limit
    val onContainer = MaterialTheme.colorScheme.onPrimaryContainer
    // Keep the last non-null feed so the chip can animate out with its text intact.
    var lastFeed by remember { mutableStateOf<TrackedApp?>(null) }
    LaunchedEffect(liveFeed) {
        if (liveFeed != null) lastFeed = liveFeed
    }
    val chipFeed = liveFeed ?: lastFeed

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(32.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AnimatedVisibility(
                visible = liveFeed != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                chipFeed?.let { LiveChip(it, Modifier.padding(bottom = 16.dp)) }
            }

            ProgressRing(
                progress = if (limit > 0) animatedProgress else 0f,
                color = if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                overflowColor = MaterialTheme.colorScheme.error,
                trackColor = onContainer.copy(alpha = 0.12f),
                strokeWidth = 18.dp,
                modifier = Modifier.size(232.dp),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = animatedCount.toString(),
                        style = MaterialTheme.typography.displayLarge,
                        color = onContainer,
                    )
                    Text(
                        text = stringResource(R.string.ui_hero_reels_today),
                        style = MaterialTheme.typography.titleSmall,
                        color = onContainer.copy(alpha = 0.75f),
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            val limitText = when {
                limit <= 0 -> stringResource(R.string.ui_hero_no_limit)
                over && state.count > limit -> stringResource(R.string.ui_hero_over_limit, state.count - limit, limit)
                over -> stringResource(R.string.ui_hero_limit_reached, limit)
                else -> stringResource(R.string.ui_hero_left, limit - state.count, limit)
            }
            Surface(
                shape = CircleShape,
                color = if (over) MaterialTheme.colorScheme.errorContainer else onContainer.copy(alpha = 0.08f),
            ) {
                Text(
                    text = limitText,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (over) MaterialTheme.colorScheme.onErrorContainer else onContainer,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun LiveChip(app: TrackedApp, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "live")
    val pulse by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0.3f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 800), RepeatMode.Reverse),
        label = "pulse",
    )
    val color = app.uiColor()
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(10.dp)
                    .graphicsLayer { alpha = pulse }
                    .clip(CircleShape)
                    .background(color),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.ui_live_watching, app.displayName, app.feedName),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

// ---------------------------------------------------------------- Stats

@Composable
private fun StatGrid(state: TodayUiState) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StatCard(
                title = stringResource(R.string.ui_stat_time_watched),
                value = formatDuration(state.durationMs),
                icon = Icons.Rounded.Schedule,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            StatCard(
                title = stringResource(R.string.ui_stat_sessions),
                value = state.sessions.toString(),
                icon = Icons.Rounded.PlayCircle,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StatCard(
                title = stringResource(R.string.ui_stat_avg_per_reel),
                value = state.avgSecondsPerReel?.let { stringResource(R.string.ui_seconds_short, it) }
                    ?: stringResource(R.string.ui_dash),
                icon = Icons.Rounded.Speed,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            StatCard(
                title = stringResource(R.string.ui_stat_first_reel),
                value = state.firstViewAt?.let { formatTime(it) } ?: stringResource(R.string.ui_dash),
                subtitle = state.lastViewAt?.let { stringResource(R.string.ui_stat_last_reel, formatTime(it)) },
                icon = Icons.Rounded.WbSunny,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }
    }
}

// ---------------------------------------------------------------- Hourly

@Composable
private fun HourlyCard(state: TodayUiState) {
    val barColor = MaterialTheme.colorScheme.primary
    val bars = remember(state.hourly, barColor) {
        state.hourly.mapIndexed { hour, count ->
            Bar(
                label = if (hour % 6 == 0) formatHour(hour) else "",
                segments = listOf(Segment(count.toFloat(), barColor)),
            )
        }
    }
    val peak = state.peakHour
    SurfaceCard {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = if (peak != null) {
                    stringResource(R.string.ui_hourly_peak, formatHour(peak), state.hourly[peak])
                } else {
                    stringResource(R.string.ui_hourly_none)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            BarChart(
                bars = bars,
                highlightIndex = peak,
                modifier = Modifier.fillMaxWidth().height(170.dp),
            )
        }
    }
}

// ---------------------------------------------------------------- Comparison

@Composable
private fun CompareCard(state: TodayUiState) {
    SurfaceCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ComparisonLine(
                label = stringResource(R.string.ui_compare_yesterday, state.yesterdayCount),
                current = state.count,
                reference = state.yesterdayCount.toFloat(),
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            if (state.weekDaysWithData > 0) {
                ComparisonLine(
                    label = stringResource(R.string.ui_compare_week, state.weekAverage.roundToInt()),
                    current = state.count,
                    reference = state.weekAverage,
                )
            } else {
                Text(
                    text = stringResource(R.string.ui_compare_week_none),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ComparisonLine(label: String, current: Int, reference: Float) {
    val diff = current - reference
    val rounded = abs(diff).roundToInt()
    val icon: ImageVector
    val tint: Color
    val text: String
    when {
        rounded >= 1 && diff > 0f -> {
            icon = Icons.Rounded.ArrowUpward
            tint = MaterialTheme.colorScheme.error
            text = stringResource(R.string.ui_compare_more, rounded)
        }
        rounded >= 1 && diff < 0f -> {
            icon = Icons.Rounded.ArrowDownward
            tint = MaterialTheme.colorScheme.tertiary
            text = stringResource(R.string.ui_compare_fewer, rounded)
        }
        else -> {
            icon = Icons.Rounded.Remove
            tint = MaterialTheme.colorScheme.onSurfaceVariant
            text = stringResource(R.string.ui_compare_same)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(tint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (reference > 0f && rounded >= 1) {
            val pct = (diff / reference * 100f).roundToInt()
            Text(
                text = (if (pct > 0) "+" else "") + pct + "%",
                style = MaterialTheme.typography.labelLarge,
                color = tint,
            )
        }
    }
}

// ---------------------------------------------------------------- Setup

/** Shown instead of [SetupCard] while the watcher keeps the service off outside Instagram / YouTube. */
@Composable
private fun WatcherReadyCard() {
    SurfaceCard {
        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Text(
                text = stringResource(R.string.watcher_ready),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun SetupCard() {
    val context = LocalContext.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val onContainer = MaterialTheme.colorScheme.onSecondaryContainer
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(onContainer.copy(alpha = 0.1f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.AccessibilityNew, contentDescription = null, tint = onContainer, modifier = Modifier.size(32.dp))
            }
            Text(
                text = stringResource(R.string.ui_setup_title),
                style = MaterialTheme.typography.headlineSmall,
                color = onContainer,
            )
            Text(
                text = stringResource(R.string.ui_setup_body),
                style = MaterialTheme.typography.bodyMedium,
                color = onContainer,
            )
            SetupPoint(stringResource(R.string.ui_setup_point_detect), onContainer)
            SetupPoint(stringResource(R.string.ui_setup_point_private), onContainer)
            SetupPoint(stringResource(R.string.ui_setup_point_nothing_stored), onContainer)
            Text(
                text = stringResource(R.string.ui_setup_steps),
                style = MaterialTheme.typography.bodySmall,
                color = onContainer.copy(alpha = 0.8f),
            )
            Button(
                onClick = { openAccessibilitySettings(context) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.ui_setup_open_settings))
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f),
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text(
                            text = stringResource(R.string.ui_setup_restricted_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.ui_setup_restricted_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(
                            onClick = { openAppInfo(context) },
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                        ) {
                            Text(stringResource(R.string.ui_setup_open_app_info))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupPoint(text: String, color: Color) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(
            Icons.Rounded.CheckCircle,
            contentDescription = null,
            tint = color,
            modifier = Modifier.padding(top = 1.dp).size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = color)
    }
}

internal fun openAccessibilitySettings(context: Context) {
    val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        openAppInfo(context)
    }
}

internal fun openAppInfo(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        // Nothing sensible to fall back to.
    }
}
