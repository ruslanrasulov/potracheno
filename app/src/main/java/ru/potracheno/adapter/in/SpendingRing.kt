package ru.potracheno.adapter.`in`

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.potracheno.expenses.domain.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import ru.potracheno.categories.domain.*
import java.math.BigInteger
import java.math.MathContext
import kotlin.math.*

@Composable
internal fun RingIcon() {
    val color = LocalContentColor.current
    Canvas(Modifier.size(24.dp)) {
        drawArc(color, 4f, 262f, false, Offset(4.dp.toPx(), 4.dp.toPx()), size * (2f / 3), style = Stroke(4.dp.toPx()))
        drawArc(color, -90f, 90f, true, Offset(2.dp.toPx(), 2.dp.toPx()), size * (5f / 6))
    }
}

private fun Sector.color(): Color = when (val shade = category?.color) {
    null -> if (key == GroupKey.Other) Color(0xff64748b) else Color(0xffb1b5b8)
    is Rgb -> Color(shade.value or 0xff000000.toInt())
    is CategoryColor -> when (shade) {
        CategoryColor.RED -> Color(0xffe34840)
        CategoryColor.ORANGE -> Color(0xffff9a15)
        CategoryColor.YELLOW -> Color(0xffedc132)
        CategoryColor.GREEN -> Color(0xff00a651)
        CategoryColor.BLUE -> Color(0xff298cf3)
        CategoryColor.PURPLE -> Color(0xff9961e6)
        CategoryColor.PINK -> Color(0xffed65a1)
        CategoryColor.CYAN -> Color(0xff18bcd7)
        CategoryColor.BROWN -> Color(0xff97634e)
        CategoryColor.GRAY -> Color(0xff82878b)
        CategoryColor.TEAL -> Color(0xff109b90)
        CategoryColor.INDIGO -> Color(0xff535aca)
    }
}

private class Slice(val sector: Sector, val start: Float, val end: Float) {
    val color = sector.color()
    val angle = Math.toRadians(((start + end) / 2 - 90).toDouble())
    val direction = Offset(cos(angle).toFloat(), sin(angle).toFloat())
    val right = direction.x >= 0
    var anchor = Offset.Zero
}

private fun Spending.slices(): List<Slice> {
    var accumulated = BigInteger.ZERO
    var previous = 0f
    return sectors.map {
        accumulated += it.share.amount
        val end = accumulated.toBigDecimal().divide(denominator.toBigDecimal(), MathContext.DECIMAL128).toFloat() * 360f
        Slice(it, previous, end).also { previous = end }
    }
}

@Composable
internal fun SpendingRing(page: AnalyticsPage, select: (GroupKey) -> Unit) {
    val slices = remember(page.spending) { page.spending.slices() }
    val background = MaterialTheme.colorScheme.background
    val amount = page.spending.total.rubles() + " ₽"
    Layout(modifier = Modifier.fillMaxWidth().testTag("chart"), content = {
        slices.forEach { slice ->
            Text(slice.sector.name + "\n" + slice.sector.share.percent,
                Modifier.testTag("slice-" + slice.sector.name).clickable { select(slice.sector.key) },
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp, letterSpacing = 0.sp), fontWeight = FontWeight.Bold,
                textAlign = if (slice.right) TextAlign.Start else TextAlign.End)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Потрачено", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(amount, Modifier.testTag("analytics-total"), fontWeight = FontWeight.Bold, fontSize = 17.sp)
        }
        Canvas(Modifier.pointerInput(slices, page.highlight) {
            detectTapGestures { point ->
                val radius = size.width * 0.255f
                for (slice in slices) {
                    val shift = if (slice.sector.key == page.highlight) 5.dp.toPx() else 0f
                    val delta = point - Offset(size.width / 2f, size.height / 2f) - slice.direction * shift
                    val angle = (Math.toDegrees(atan2(delta.y, delta.x).toDouble()) + 450) % 360
                    if (delta.getDistance() in radius * 0.6f..radius && angle >= slice.start && angle < slice.end) {
                        select(slice.sector.key)
                        break
                    }
                }
            }
        }) {
            val radius = size.width * 0.255f
            val stroke = Stroke(radius * 0.4f)
            if (slices.isEmpty()) drawCircle(Color(0xffb1b5b8), radius * 0.8f, style = stroke)
            for (slice in slices) {
                val origin = center + slice.direction * (if (slice.sector.key == page.highlight) 5.dp.toPx() else 0f)
                val top = origin - Offset(radius * 0.8f, radius * 0.8f)
                val gap = if (slices.size == 1) 0f else min(1.2f, (slice.end - slice.start) / 4)
                drawArc(slice.color, slice.start - 90 + gap / 2, slice.end - slice.start - gap, false,
                    top, Size(radius * 1.6f, radius * 1.6f), style = stroke)
                val dot = origin + slice.direction * (radius * 0.91f)
                val sign = if (slice.right) 1 else -1
                val elbow = Offset(center.x + sign * radius * 1.045f, slice.anchor.y)
                drawLine(slice.color, dot, elbow, 1.5.dp.toPx())
                drawLine(slice.color, elbow, slice.anchor, 1.5.dp.toPx())
                drawCircle(background, 4.dp.toPx(), dot)
                drawCircle(slice.color, 2.5.dp.toPx(), dot)
            }
        }
    }) { children, constraints ->
        val width = constraints.maxWidth
        val labels = slices.indices.map { children[it].measure(Constraints(maxWidth = (width * .215f).toInt())) }
        val sides = slices.indices.groupBy { slices[it].right }.values.map { indices -> indices.sortedBy { slices[it].direction.y } }
        val gap = 6.dp.roundToPx()
        val height = max((width * .6f).toInt(), sides.maxOfOrNull { side ->
            side.sumOf { labels[it].height + gap }
        } ?: 0)
        val canvas = children.last().measure(Constraints.fixed(width, height))
        val total = children[slices.size].measure(Constraints())
        val scale = minOf(1f, width * .27f / total.width, width * .19f / total.height)
        layout(width, height) {
            for (side in sides) {
                var bottom = 0
                var remaining = side.sumOf { labels[it].height + gap }
                for (i in side) {
                    val slice = slices[i]
                    val label = labels[i]
                    val ideal = height / 2 + (slice.direction.y * width * .26f).toInt() - label.height / 2
                    val top = ideal.coerceIn(bottom, height - remaining)
                    val edge = label.width + 2.dp.toPx()
                    slice.anchor = Offset(if (slice.right) width - edge else edge, top + label.height / 2f)
                    label.place(if (slice.right) width - label.width else 0, top)
                    bottom = top + label.height + gap
                    remaining -= label.height + gap
                }
            }
            canvas.place(0, 0, zIndex = -1f)
            total.placeWithLayer((width - total.width) / 2, (height - total.height) / 2) {
                scaleX = scale
                scaleY = scale
            }
        }
    }
}
