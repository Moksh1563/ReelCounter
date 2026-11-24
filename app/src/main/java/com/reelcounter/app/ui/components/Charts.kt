package com.reelcounter.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** One coloured piece of a stacked bar or donut. */
data class Segment(val value: Float, val color: Color)

/** A stacked bar; its height is the sum of its segments. */
data class Bar(val label: String, val segments: List<Segment>) {
    val total: Float
        get() = segments.sumOf { it.value.coerceAtLeast(0f).toDouble() }.toFloat()
}

/**
 * Stacked bar chart drawn on a Canvas. Labels sit under the bars (pass "" to skip one).
 * When [highlightIndex] is set that bar is drawn at full alpha with its total above it,
 * the others at 55%. [limitLine] draws a dashed horizontal line at that value.
 */
@Composable
fun BarChart(
    bars: List<Bar>,
    modifier: Modifier = Modifier,
    highlightIndex: Int? = null,
    limitLine: Float? = null,
    onBarClick: ((Int) -> Unit)? = null,
) {
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val valueStyle = MaterialTheme.typography.labelSmall.copy(
        color = MaterialTheme.colorScheme.onSurface,
        fontWeight = FontWeight.Bold,
    )
    val baselineColor = MaterialTheme.colorScheme.outlineVariant
    val limitColor = MaterialTheme.colorScheme.error
    val stubColor = MaterialTheme.colorScheme.surfaceVariant

    val tapModifier = if (onBarClick != null && bars.isNotEmpty()) {
        Modifier.pointerInput(bars.size, onBarClick) {
            detectTapGestures { pos ->
                val slot = size.width.toFloat() / bars.size
                if (slot > 0f) onBarClick((pos.x / slot).toInt().coerceIn(0, bars.size - 1))
            }
        }
    } else {
        Modifier
    }

    val chartDescription = bars.withIndex().joinToString(prefix = "Bar chart: ") { (i, bar) ->
        "${bar.label.ifEmpty { "Bar ${i + 1}" }} ${formatValue(bar.total)}"
    }

    Canvas(modifier.semantics { contentDescription = chartDescription }.then(tapModifier)) {
        if (bars.isEmpty() || size.width <= 0f || size.height <= 0f) return@Canvas

        val textH = measurer.measure("0", labelStyle).size.height.toFloat()
        val gap = 4.dp.toPx()
        val chartTop = textH + gap
        val chartBottom = size.height - textH - gap
        val chartH = (chartBottom - chartTop).coerceAtLeast(1f)

        val maxTotal = max(bars.maxOf { it.total }, limitLine ?: 0f)
        val scale = if (maxTotal > 0f) chartH / maxTotal else 0f
        val slot = size.width / bars.size
        val barW = min(slot * 0.62f, 32.dp.toPx()).coerceAtLeast(1f)
        val radius = min(barW / 2f, 6.dp.toPx())
        val stubH = 2.dp.toPx()

        drawLine(
            color = baselineColor,
            start = Offset(0f, chartBottom),
            end = Offset(size.width, chartBottom),
            strokeWidth = 1.dp.toPx(),
        )

        bars.forEachIndexed { i, bar ->
            val alpha = if (highlightIndex == null || highlightIndex == i) 1f else 0.55f
            val cx = slot * i + slot / 2f
            val left = cx - barW / 2f
            val total = bar.total

            if (total <= 0f || scale == 0f) {
                drawRoundRect(
                    color = stubColor,
                    topLeft = Offset(left, chartBottom - stubH),
                    size = Size(barW, stubH),
                    cornerRadius = CornerRadius(stubH / 2f),
                    alpha = alpha,
                )
            } else {
                val barTop = chartBottom - total * scale
                val clip = Path().apply {
                    addRoundRect(
                        RoundRect(
                            left = left,
                            top = barTop,
                            right = left + barW,
                            bottom = chartBottom,
                            topLeftCornerRadius = CornerRadius(radius),
                            topRightCornerRadius = CornerRadius(radius),
                        )
                    )
                }
                clipPath(clip) {
                    var y = chartBottom
                    bar.segments.forEach { seg ->
                        val v = seg.value.coerceAtLeast(0f)
                        if (v > 0f) {
                            val h = v * scale
                            drawRect(
                                color = seg.color,
                                topLeft = Offset(left, y - h),
                                size = Size(barW, h + 0.5f), // tiny overlap hides seams between segments
                                alpha = alpha,
                            )
                            y -= h
                        }
                    }
                }
                if (highlightIndex == i) {
                    val layout = measurer.measure(formatValue(total), valueStyle)
                    val x = (cx - layout.size.width / 2f)
                        .coerceIn(0f, max(0f, size.width - layout.size.width))
                    val y = (barTop - layout.size.height - 2.dp.toPx()).coerceAtLeast(0f)
                    drawText(layout, topLeft = Offset(x, y))
                }
            }

            if (bar.label.isNotEmpty()) {
                val layout = measurer.measure(bar.label, labelStyle, maxLines = 1)
                val x = (cx - layout.size.width / 2f)
                    .coerceIn(0f, max(0f, size.width - layout.size.width))
                drawText(layout, topLeft = Offset(x, chartBottom + gap), alpha = alpha)
            }
        }

        if (limitLine != null && limitLine > 0f && scale > 0f) {
            val y = chartBottom - limitLine * scale
            drawLine(
                color = limitColor,
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()), 0f),
            )
        }
    }
}

private fun formatValue(v: Float): String {
    val r = v.roundToInt()
    return if (abs(v - r) < 0.05f) r.toString() else String.format(Locale.US, "%.1f", v)
}

/** Ring chart with a small gap between slices and two lines of text in the middle. */
@Composable
fun DonutChart(
    slices: List<Segment>,
    centerText: String,
    centerSubText: String,
    modifier: Modifier = Modifier,
) {
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val sliceValues = slices.filter { it.value > 0f }.joinToString(", ") { formatValue(it.value) }
    val donutDescription = buildString {
        append("Donut chart: ")
        append(listOf(centerText, centerSubText).filter { it.isNotEmpty() }.joinToString(" "))
        if (sliceValues.isNotEmpty()) append(". Slices: ").append(sliceValues)
    }
    // clearAndSetSemantics so the centre Texts are not announced a second time.
    Box(
        modifier.clearAndSetSemantics { contentDescription = donutDescription },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = size.minDimension * 0.13f
            val d = size.minDimension - stroke
            if (d <= 0f) return@Canvas
            val topLeft = Offset((size.width - d) / 2f, (size.height - d) / 2f)
            val arcSize = Size(d, d)
            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke),
            )
            val positive = slices.filter { it.value > 0f }
            val total = positive.sumOf { it.value.toDouble() }.toFloat()
            if (total > 0f) {
                val gapDeg = if (positive.size > 1) 2.5f else 0f
                var start = -90f
                positive.forEach { s ->
                    val sweep = s.value / total * 360f
                    drawArc(
                        color = s.color,
                        startAngle = start + gapDeg / 2f,
                        sweepAngle = (sweep - gapDeg).coerceAtLeast(0.5f),
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = stroke, cap = StrokeCap.Butt),
                    )
                    start += sweep
                }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = centerText,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            if (centerSubText.isNotEmpty()) {
                Text(
                    text = centerSubText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
