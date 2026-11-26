package com.reelcounter.app.ui.goals

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.reelcounter.app.R
import com.reelcounter.app.data.Badge
import com.reelcounter.app.data.ReelRepository
import com.reelcounter.app.ui.components.EmptyState
import com.reelcounter.app.ui.formatShortDay

/**
 * Self-contained goals card: current and best streak, the last 7 days as dots, and earned
 * badges. Owns its [GoalsViewModel]; drop it anywhere in a scrolling column.
 */
@Composable
fun GoalsCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val vm: GoalsViewModel = viewModel(factory = GoalsViewModel.factory(ReelRepository.get(context)))
    val state by vm.state.collectAsStateWithLifecycle()
    if (state.loading) return

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        if (!state.hasData) {
            EmptyState(
                title = stringResource(R.string.goals_empty_title),
                message = stringResource(R.string.goals_empty_text),
            )
        } else {
            GoalsContent(state)
        }
    }
}

@Composable
private fun GoalsContent(state: GoalsUiState) {
    val s = state.summary
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = stringResource(R.string.goals_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Column {
            Text(
                text = pluralStringResource(R.plurals.goals_days, s.current, s.current),
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = stringResource(R.string.goals_current_label) + " · " + stringResource(
                    R.string.goals_best,
                    pluralStringResource(R.plurals.goals_days, s.best, s.best),
                ),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        WeekDots(state)
        Text(
            text = if (state.dailyLimit > 0) {
                stringResource(R.string.goals_rule_limit, state.dailyLimit)
            } else {
                stringResource(R.string.goals_rule_zero)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Badges(s.badges)
    }
}

@Composable
private fun WeekDots(state: GoalsUiState) {
    val s = state.summary
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = if (state.dailyLimit > 0) {
                stringResource(R.string.goals_week_under, s.daysUnderLimitThisWeek)
            } else {
                stringResource(R.string.goals_week_zero, s.daysUnderLimitThisWeek)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            s.lastSevenDays.forEachIndexed { i, under ->
                val label = formatShortDay(state.lastSevenKeys.getOrElse(i) { "" })
                val cd = if (under) {
                    stringResource(R.string.goals_day_under_cd, label)
                } else {
                    stringResource(R.string.goals_day_over_cd, label)
                }
                Dot(filled = under, description = cd)
            }
        }
    }
}

@Composable
private fun Dot(filled: Boolean, description: String) {
    val primary = MaterialTheme.colorScheme.primary
    val base = Modifier
        .size(14.dp)
        .clip(CircleShape)
        .semantics { contentDescription = description }
    Box(
        if (filled) {
            base.background(primary)
        } else {
            base.border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape)
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Badges(badges: List<Badge>) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(R.string.goals_badges),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (badges.isEmpty()) {
            Text(
                text = stringResource(R.string.goals_no_badges),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            badges.forEach { badge ->
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        text = stringResource(badge.labelRes()),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

private fun Badge.labelRes(): Int = when (this) {
    Badge.FIRST_DAY_UNDER -> R.string.goals_badge_first_day
    Badge.STREAK_3 -> R.string.goals_badge_streak_3
    Badge.STREAK_7 -> R.string.goals_badge_streak_7
    Badge.STREAK_30 -> R.string.goals_badge_streak_30
    Badge.ZERO_DAY -> R.string.goals_badge_zero_day
    Badge.HALVED -> R.string.goals_badge_halved
}
