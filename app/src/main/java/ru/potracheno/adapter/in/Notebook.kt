package ru.potracheno.adapter.`in`

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.potracheno.expenses.domain.*
import ru.potracheno.tags.domain.*
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val russian = Locale.forLanguageTag("ru")
private val monthFormat = DateTimeFormatter.ofPattern("LLLL uuuu", russian)
private val dayFormat = DateTimeFormatter.ofPattern("d MMMM", russian)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Notebook(model: JournalModel, tags: TagsModel) {
    val directory by tags.directory.collectAsStateWithLifecycle()
    val expense by model.form.collectAsStateWithLifecycle()
    val tag by tags.form.collectAsStateWithLifecycle()
    var inTags by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val dark = isSystemInDarkTheme()
    val scheme = if (dark) darkColorScheme(primary = Color(0xff84d8be), primaryContainer = Color(0xff00513f),
        secondaryContainer = Color(0xff304c44), background = Color(0xff111816), surface = Color(0xff111816))
    else lightColorScheme(primary = Color(0xff006b52), primaryContainer = Color(0xffaff2da),
        secondaryContainer = Color(0xffd0eee3), background = Color(0xfff6f9f6), surface = Color(0xfff6f9f6))
    MaterialTheme(colorScheme = scheme) {
        Scaffold(
            bottomBar = {
                NavigationBar(containerColor = scheme.surface) {
                    NavigationBarItem(!inTags, { inTags = false }, { Icon(Icons.AutoMirrored.Filled.List, null) },
                        label = { Text("Расходы") })
                    NavigationBarItem(inTags, { inTags = true }, { Icon(Icons.Default.Star, null) },
                        label = { Text("Теги") })
                }
            },
            floatingActionButton = {
                FloatingActionButton(
                    onClick = { if (inTags) tags.open() else model.open() },
                    containerColor = scheme.primary, contentColor = scheme.onPrimary
                ) { Icon(Icons.Default.Add, "Добавить") }
            }
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
                if (inTags) {
                    Text("Теги", Modifier.padding(vertical = 20.dp), style = MaterialTheme.typography.headlineMedium)
                    if (directory.isEmpty()) Empty("Создайте первый тег")
                    LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                        items(directory, key = { it.id.value.toString() }) {
                            Row(Modifier.fillMaxWidth().clickable { tags.open(it) }.padding(vertical = 14.dp)) {
                                Label(it)
                            }
                            HorizontalDivider()
                        }
                    }
                } else JournalScreen(model, directory.associateBy { it.id })
            }
        }
        if (expense != null || tag != null) {
            // После смахивания форма тега скрыта. Черновику нужен собственный SheetState.
            key(tag != null) {
                val sheet = rememberModalBottomSheetState(
                    skipPartiallyExpanded = true,
                    confirmValueChange = { target ->
                        target != SheetValue.Hidden ||
                            (model.form.value?.busy != true && tags.form.value?.busy != true)
                    }
                )
                ModalBottomSheet(
                    onDismissRequest = { if (tag != null) tags.change(null) else model.dismiss() },
                    sheetState = sheet
                ) {
                    val scroll = rememberScrollState()
                    val focus = LocalFocusManager.current
                    val keyboard = LocalSoftwareKeyboardController.current
                    val error = if (tag != null) tag?.error else expense?.error
                    LaunchedEffect(error) {
                        if (error == WRITE_ERROR) {
                            reportFailure()
                            focus.clearFocus()
                            keyboard?.hide()
                            scroll.scrollTo(0)
                            sheet.expand()
                        }
                    }
                    Column(Modifier.fillMaxWidth().imePadding().verticalScroll(scroll)
                        .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        tag?.let { TagEditor(it, tags, model::toggle) }
                            ?: expense?.let { ExpenseEditor(it, model, directory) { tags.open() } }
                    }
                }
            }
        }
    }
}

@Composable
private fun Empty(message: String) {
    Box(Modifier.fillMaxWidth().padding(top = 64.dp), contentAlignment = Alignment.Center) {
        Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun JournalScreen(model: JournalModel, tags: Map<TagId, Tag>) {
    val month by model.month.collectAsStateWithLifecycle()
    val snapshot by model.journal.collectAsStateWithLifecycle()
    val journal = snapshot?.takeIf { it.first == month }?.second
    var picker by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        IconButton({ model.select(month.minusMonths(1)) }, enabled = month > YearMonth.of(1, 1)) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Предыдущий месяц")
        }
        TextButton({ picker = true }) {
            Text(month.format(monthFormat).replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleLarge)
        }
        IconButton({ model.select(month.plusMonths(1)) }, enabled = month < YearMonth.of(9999, 12)) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Следующий месяц")
        }
    }
    if (picker) MonthChoice(month, { picker = false }) { model.select(it ?: model.current()); picker = false }
    if (journal == null) return
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.secondaryContainer) {
        Column(Modifier.padding(20.dp)) {
            Text("За месяц", style = MaterialTheme.typography.labelLarge)
            Text("${journal.total.rubles()} ₽", Modifier.testTag("month-total"),
                style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        }
    }
    if (journal.days.isEmpty()) Empty("Добавьте первый расход")
    key(month) {
        LazyColumn(Modifier.testTag("journal"), contentPadding = PaddingValues(bottom = 96.dp)) {
            journal.days.forEach { day ->
                item {
                    Row(Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(day.date.format(dayFormat), fontWeight = FontWeight.Bold)
                        Text("${day.total.rubles()} ₽", Modifier.testTag("day-${day.date}"),
                            color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                    }
                    HorizontalDivider()
                }
                items(day.entries, key = { it.id.value.toString() }) { entry ->
                    Entry(entry, tags) { model.open(entry) }
                }
            }
        }
    }
}

@Composable
private fun Entry(entry: Expense, tags: Map<TagId, Tag>, edit: () -> Unit) {
    val amount = "${entry.money.kopecks.toBigInteger().rubles()} ₽"
    val stacked = amount.length > 12 || androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f
    Column(Modifier.fillMaxWidth().clickable(onClick = edit).padding(vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(entry.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (entry.tags.isNotEmpty()) {
                Row(Modifier.weight(1f).testTag("ribbon-${entry.name}").horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    entry.tags.mapNotNull(tags::get).sortedBy { it.name }.forEach { Label(it) }
                }
            }
            if (!stacked) Text(amount, fontWeight = FontWeight.Medium)
        }
        if (stacked) Text(amount, Modifier.align(Alignment.End), fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun MonthChoice(month: YearMonth, close: () -> Unit, select: (YearMonth?) -> Unit) {
    var year by remember { mutableIntStateOf(month.year) }
    AlertDialog(onDismissRequest = close, confirmButton = {
        TextButton({ select(null) }) { Text("Текущий месяц") }
    }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                IconButton({ year-- }, enabled = year > 1) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Предыдущий год") }
                Text(year.toString(), style = MaterialTheme.typography.titleLarge)
                IconButton({ year++ }, enabled = year < 9999) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Следующий год") }
            }
            (1..12).chunked(3).forEach { months ->
                Row {
                    months.forEach { number ->
                        val choice = YearMonth.of(year, number)
                        TextButton({ select(choice) }, Modifier.weight(1f).testTag("month-$number")) {
                            Text(choice.format(DateTimeFormatter.ofPattern("LLL", russian)).replaceFirstChar { it.uppercase() })
                        }
                    }
                }
            }
        }
    })
}
