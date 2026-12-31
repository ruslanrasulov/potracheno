package ru.potracheno.adapter.`in`

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.potracheno.expenses.domain.*
import java.time.LocalDate
import java.time.YearMonth

private val modes = mapOf(Scale.WEEK to "Неделя", Scale.MONTH to "Месяц", Scale.YEAR to "Год", Scale.ALL to "Всё время")

private fun ExpensePeriod.title() = when (scale) {
    Scale.WEEK, Scale.RANGE -> start.format(dateFormat) + " – " + endExclusive.minusDays(1).format(dateFormat)
    Scale.MONTH -> start.format(monthFormat).replaceFirstChar { it.uppercase() }
    Scale.YEAR -> start.year.toString()
    Scale.ALL -> "Вся история"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PeriodControls(period: ExpensePeriod, model: AnalyticsViewModel) {
    var picker by rememberSaveable { mutableStateOf<Scale?>(null) }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        for ((scale, label) in modes) {
            PeriodButton(label, period.scale == scale) { model.change(ExpensePeriod(scale, period.anchor)) }
        }
        IconButton({ picker = Scale.RANGE }, colors = IconButtonDefaults.iconButtonColors(
            containerColor = if (period.scale == Scale.RANGE) MaterialTheme.colorScheme.primaryContainer
                else androidx.compose.ui.graphics.Color.Transparent
        )) { Icon(Icons.Default.DateRange, "Выбрать диапазон") }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val arrows = period.scale != Scale.ALL && period.scale != Scale.RANGE
        val prev = period.shift(false)
        val next = period.shift(true)
        if (arrows) IconButton({ model.change(prev) }, enabled = prev != null) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Предыдущий период")
        }
        Box(Modifier.weight(1f).heightIn(min = 48.dp)
            .clickable(enabled = period.scale != Scale.ALL) { picker = period.scale },
            contentAlignment = Alignment.Center) {
            Text(period.title(), Modifier.testTag("period"), style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold)
        }
        if (arrows) IconButton({ model.change(next) }, enabled = next != null) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Следующий период")
        }
    }
    val choice = picker ?: return
    val close = { picker = null }
    if (choice == Scale.MONTH) MonthChoice(YearMonth.from(period.anchor), close) {
        model.change(ExpensePeriod.initial(it ?: YearMonth.from(model.today()), model.today()))
        close()
    } else DateChoice(choice, period, close) {
        model.change(it)
        close()
    }
}

@Composable
private fun PeriodButton(label: String, active: Boolean, action: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp).clickable(onClick = action), contentAlignment = Alignment.Center) {
        val color = if (active) MaterialTheme.colorScheme.primaryContainer else androidx.compose.ui.graphics.Color.Transparent
        Text(label, Modifier.background(color, androidx.compose.foundation.shape.CircleShape)
            .padding(horizontal = 6.dp, vertical = 7.dp), style = MaterialTheme.typography.labelLarge)
    }
}

private fun parseDay(text: String) = runCatching { LocalDate.parse(text, dateFormat) }
    .getOrNull()?.takeIf { it.year in Journal.years }

@Composable
private fun DateChoice(scale: Scale, period: ExpensePeriod, close: () -> Unit, apply: (ExpensePeriod) -> Unit) {
    val year = scale == Scale.YEAR
    val range = scale == Scale.RANGE
    var first by rememberSaveable { mutableStateOf(if (year) period.anchor.year.toString() else period.anchor.format(dateFormat)) }
    var last by rememberSaveable { mutableStateOf(period.through.format(dateFormat)) }
    var ending by rememberSaveable { mutableStateOf(false) }
    val from = if (year) first.toIntOrNull()?.takeIf { it in Journal.years }?.let { LocalDate.of(it, 1, 1) }
        else parseDay(first)
    val to = if (range) parseDay(last) else from
    val valid = from != null && to != null && from <= to
    AlertDialog(onDismissRequest = close, confirmButton = {
        TextButton({ apply(ExpensePeriod(scale, from!!, to!!)) }, enabled = valid) { Text("Применить") }
    }, dismissButton = { TextButton(close) { Text("Отмена") } }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            OutlinedTextField(first, { first = it }, Modifier.testTag("from"), singleLine = true,
                label = { Text(if (year) "Год" else if (range) "С (ДД.ММ.ГГГГ)" else "Дата недели") })
            if (range) OutlinedTextField(last, { last = it }, Modifier.testTag("through"), singleLine = true,
                label = { Text("По (ДД.ММ.ГГГГ)") })
            if (!valid) Text(if (from != null && to != null) "Конец раньше начала" else "Проверьте ввод",
                color = MaterialTheme.colorScheme.error)
            if (!year) {
                if (range) Row {
                    PeriodButton("Начало", !ending) { ending = false }
                    PeriodButton("Конец", ending) { ending = true }
                }
                CalendarGrid((if (ending) to else from) ?: period.anchor) {
                    if (ending) last = it.format(dateFormat) else first = it.format(dateFormat)
                    ending = range && !ending
                }
            }
        }
    })
}

@Composable
private fun CalendarGrid(day: LocalDate, choose: (LocalDate) -> Unit) {
    var month by remember(day) { mutableStateOf(YearMonth.from(day)) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton({ month = month.minusMonths(1) }, enabled = month > YearMonth.of(1, 1)) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Предыдущий месяц")
        }
        Text(month.format(monthFormat), Modifier.weight(1f))
        IconButton({ month = month.plusMonths(1) }, enabled = month < YearMonth.of(9999, 12)) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Следующий месяц")
        }
    }
    Row { for (label in listOf("Пн","Вт","Ср","Чт","Пт","Сб","Вс"))
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Text(label) }
    }
    val offset = month.atDay(1).dayOfWeek.value - 1
    repeat((month.lengthOfMonth() + offset + 6) / 7) { week ->
        Row {
            repeat(7) { column ->
                val number = week * 7 + column - offset + 1
                val date = if (month.isValidDay(number)) month.atDay(number) else null
                Box(Modifier.weight(1f).heightIn(min = 36.dp)
                    .then(if (day == date) Modifier.background(MaterialTheme.colorScheme.primaryContainer) else Modifier)
                    .clickable(enabled = date != null) { choose(date!!) }, contentAlignment = Alignment.Center) {
                    if (date != null) Text(number.toString())
                }
            }
        }
    }
}
