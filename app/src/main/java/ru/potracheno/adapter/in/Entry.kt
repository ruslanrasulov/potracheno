package ru.potracheno.adapter.`in`

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import ru.potracheno.expenses.domain.*
import ru.potracheno.categories.domain.*

private fun List<Expense>.moving(from: Int, to: Int) = toMutableList().apply { add(to, removeAt(from)) }

internal class DayDrag(private val raise: (ExpenseId) -> Unit) {
    var preview by mutableStateOf<Day?>(null)
        private set
    var id by mutableStateOf<ExpenseId?>(null)
        private set

    // Верх строки в координатах списка следует за указателем. slotTop задаёт
    // место в новом порядке, пока LazyColumn ещё может показывать прежнюю раскладку.
    private var top by mutableFloatStateOf(0f)
    private var slotTop = 0f

    fun translation(list: LazyListState, entry: Expense): Float {
        val key = entry.id.value.toString()
        val actual = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return 0f
        return top - actual.offset
    }

    // До публикации нового порядка Room оставляем строки на местах отпускания.
    // При изменении данных дня Notebook заменит это состояние актуальным.
    fun finish(day: Day, model: JournalModel) {
        if (id == null) return
        val result = preview
        id = null
        if (result == null || result == day) {
            clear()
        } else {
            model.reorder(day.date, result.entries.map { it.id }, onFailure = ::clear)
        }
    }

    fun start(day: Day, entry: Expense, list: LazyListState) {
        val key = entry.id.value.toString()
        slotTop = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }?.offset?.toFloat() ?: return
        top = slotTop
        preview = day
        id = entry.id
        raise(entry.id)
    }

    fun move(delta: Float, list: LazyListState) {
        if (id == null) return
        val day = preview ?: return
        val rows = list.layoutInfo.visibleItemsInfo.associateBy { it.key }
        var entries = day.entries
        var index = entries.indexOfFirst { it.id == id }
        top += delta
        while (true) {
            val offset = top - slotTop
            val direction = if (offset > 0) 1 else -1
            val next = entries.getOrNull(index + direction)
            if (next == null) {
                top = slotTop
                break
            }
            val height = rows[next.id.value.toString()]?.size ?: break
            if (offset * direction <= height / 2f) break
            entries = entries.moving(index, index + direction)
            index += direction
            slotTop += direction * height
        }
        if (entries !== day.entries) preview = Day(day.date, entries)
    }

    // При удержании у края подводим к пальцу следующие строки исходного дня.
    suspend fun scrollAtEdge(list: LazyListState, step: Float) {
        while (id != null) {
            withFrameNanos { }
            val key = id?.value?.toString() ?: break
            val entries = preview?.entries ?: break
            val index = entries.indexOfFirst { it.id == id }
            val layout = list.layoutInfo
            val row = layout.visibleItemsInfo.firstOrNull { it.key == key } ?: continue
            val delta = when {
                index > 0 && top < layout.viewportStartOffset -> -step
                index < entries.lastIndex && top + row.size > layout.viewportEndOffset -> step
                else -> continue
            }
            slotTop -= list.scrollBy(delta)
            move(0f, list)
        }
    }

    fun clear() {
        preview = null
        id = null
    }
}

@Composable
internal fun Entry(
    entry: Expense, categories: Map<CategoryId, Category>, day: Day, index: Int,
    list: LazyListState, drag: DayDrag, model: JournalModel, raised: Boolean, opened: Boolean,
    reveal: (Boolean) -> Unit, modifier: Modifier
) {
    val haptic = LocalHapticFeedback.current
    val moving = drag.id == entry.id
    if (moving) {
        val step = with(LocalDensity.current) { 5.dp.toPx() }
        LaunchedEffect(drag) { drag.scrollAtEdge(list, step) }
    }
    val ribbon = rememberScrollState()
    var strip by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var row by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val width = with(LocalDensity.current) { 56.dp.toPx() }
    var swipe by remember(width, entry.categories) { mutableStateOf<Float?>(null) }
    val resting = remember { Animatable(0f) }
    var released by remember { mutableStateOf<Float?>(null) }
    // Между отпусканием и запуском эффекта рисуем последнее смещение жеста.
    val displacement = { swipe ?: released ?: resting.value }
    LaunchedEffect(opened, width, released) {
        released?.let { resting.snapTo(it); released = null }
        resting.animateTo(if (opened) -width else 0f, tween(150))
    }
    val actions = buildList {
        add(CustomAccessibilityAction(if (opened) "Закрыть" else "Показать удаление") { reveal(!opened); true })
        fun shift(to: Int, label: String) {
            add(CustomAccessibilityAction(label) {
                model.reorder(day.date, day.entries.moving(index, to).map { it.id })
                true
            })
        }
        if (index > 0) shift(index - 1, "Переместить вверх")
        if (index < day.entries.lastIndex) shift(index + 1, "Переместить вниз")
    }
    Box(modifier.fillMaxWidth().zIndex(if (raised) 1f else 0f)
        .graphicsLayer {
            translationY = if (moving) drag.translation(list, entry) else 0f
            shadowElevation = if (moving) 8.dp.toPx() else 0f
        }.clipToBounds()) {
        if (opened || displacement() < 0f) {
            Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
                Box(Modifier.width(56.dp).fillMaxHeight()
                    .graphicsLayer { translationX = width + displacement() }
                    .background(Color(0xffba1a1a)).testTag("delete-button")
                    .clickable(enabled = opened && swipe == null) {
                        reveal(false)
                        model.delete(entry.id)
                    }, Alignment.Center) {
                    Icon(Icons.Default.Delete, if (opened) "Удалить расход" else null,
                        Modifier.testTag("delete-icon"), tint = Color.White)
                }
            }
        }
        Column(Modifier.fillMaxWidth().graphicsLayer { translationX = displacement() }
            .background(if (moving) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.background)
            .onGloballyPositioned { row = it }
            .pointerInput(drag, entry.id) {
                detectDragGesturesAfterLongPress(
                    onDragStart = {
                        if (drag.preview != null) return@detectDragGesturesAfterLongPress
                        reveal(false)
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        drag.start(day, entry, list)
                    },
                    onDragCancel = { if (drag.id == entry.id) drag.clear() },
                    onDragEnd = { drag.finish(day, model) }
                ) { change, amount ->
                    change.consume()
                    drag.move(amount.y, list)
                }
            }
            .pointerInput(opened, width, entry.categories) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val area = strip
                    if (area != null && area.isAttached && ribbon.maxValue > 0) {
                        val point = area.localPositionOf(checkNotNull(row), down.position)
                        if (point.x in 0f..area.size.width.toFloat() && point.y in 0f..area.size.height.toFloat())
                            return@awaitEachGesture
                    }
                    val initial = displacement()
                    val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, extra ->
                        change.consume()
                        swipe = (initial + extra).coerceIn(-width, 0f)
                    } ?: return@awaitEachGesture
                    val finished = horizontalDrag(start.id) {
                        swipe = ((swipe ?: initial) + it.positionChange().x).coerceIn(-width, 0f)
                        it.consume()
                    }
                    released = swipe
                    if (finished) reveal((swipe ?: initial) < -width / 2)
                    swipe = null
                }
            }
            .semantics { customActions = actions }
            .clickable { if (opened) reveal(false) else model.open(entry) }
            .heightIn(min = 48.dp).padding(vertical = 12.dp), verticalArrangement = Arrangement.Center) {
            val amount = "${entry.money.kopecks.toBigInteger().rubles()} ₽"
            val style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium)
            val measured = rememberTextMeasurer().measure(amount, style, maxLines = 1).size.width
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val column = maxWidth * 0.38f
                val amountWidth = with(LocalDensity.current) { measured.toDp() }
                val stacked = amountWidth + 80.dp > maxWidth - column || LocalDensity.current.fontScale > 1.3f
                Column {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                        Text(entry.name, Modifier.width(column).padding(end = 6.dp))
                        Row(Modifier.weight(1f).testTag("ribbon-${entry.name}").onGloballyPositioned { strip = it }
                            .horizontalScroll(ribbon, enabled = ribbon.maxValue > 0),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            entry.categories.mapNotNull(categories::get).sortedBy { it.name }.forEach { Label(it) }
                        }
                        if (!stacked) Text(amount, Modifier.padding(start = 8.dp), style = style)
                    }
                    if (stacked) Text(amount, Modifier.align(Alignment.End), style = style)
                }
            }
        }
    }
}
