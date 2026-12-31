package ru.potracheno.adapter.`in`

import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Add
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.potracheno.expenses.domain.*
import ru.potracheno.categories.domain.*
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val russian = Locale.forLanguageTag("ru")
internal val monthFormat = DateTimeFormatter.ofPattern("LLLL uuuu", russian)
internal val dayFormat = DateTimeFormatter.ofPattern("d MMMM", russian)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Notebook(model: JournalModel, categories: CategoriesModel, transfer: TransferModel, analytics: AnalyticsViewModel) {
    val directory by categories.directory.collectAsStateWithLifecycle()
    val expense by model.form.collectAsStateWithLifecycle()
    val category by categories.form.collectAsStateWithLifecycle()
    var inAnalytics by rememberSaveable { mutableStateOf(false) }
    var inCategories by rememberSaveable { mutableStateOf(false) }
    val dark = isSystemInDarkTheme()
    val scheme = if (dark) darkColorScheme(primary = Color(0xff84d8be), primaryContainer = Color(0xff00513f),
        secondaryContainer = Color(0xff304c44), background = Color(0xff111816), surface = Color(0xff111816))
    else lightColorScheme(primary = Color(0xff006b52), primaryContainer = Color(0xffaff2da),
        secondaryContainer = Color(0xffd0eee3), background = Color(0xfff6f9f6), surface = Color(0xfff6f9f6))
    MaterialTheme(colorScheme = scheme) {
        val scope = rememberCoroutineScope()
        val host = remember { SnackbarHostState() }
        LaunchedEffect(model) {
            model.notifications.collectLatest { event ->
                when (event) {
                    JournalEvent.Failure -> host.showSnackbar(WRITE_ERROR)
                    is JournalEvent.Deleted -> {
                        val result = host.showSnackbar("Расход перемещён в архив", "Отменить",
                            duration = SnackbarDuration.Short)
                        if (result == SnackbarResult.ActionPerformed) model.restore(event.id)
                    }
                }
            }
        }
        var archive by rememberSaveable { mutableStateOf(false) }
        var exchange by rememberSaveable { mutableStateOf(false) }
        JournalDrawer(!exchange && !archive && !inCategories, { inCategories = true }, { archive = true }, { host.currentSnackbarData?.dismiss(); exchange = true }) { openDrawer, drawerVisible ->
            Scaffold(
                floatingActionButton = {
                    if (inCategories) FloatingActionButton({ categories.open() }, shape = CircleShape,
                        containerColor = scheme.primary, contentColor = scheme.onPrimary) {
                        Icon(Icons.Default.Add, "Добавить")
                    }
                },
                snackbarHost = { SnackbarHost(host) },
                bottomBar = {
                    if (!archive && !exchange && !inCategories) Box(Modifier.fillMaxWidth()) {
                        val surface = if (dark) Color(0xff202c28) else Color.White
                        NavigationBar(
                            Modifier.padding(top = if (inAnalytics) 0.dp else 22.dp).testTag("panel").drawBehind {
                                if (inAnalytics) return@drawBehind drawRect(surface)
                                val x = center.x
                                val r = 36.dp.toPx()
                                drawPath(Path().apply {
                                    moveTo(0f, 0f)
                                    lineTo(x - r * 1.4f, 0f)
                                    cubicTo(x - r, 0f, x - r * 1.2f, r * 1.2f, x, r * 1.2f)
                                    cubicTo(x + r * 1.2f, r * 1.2f, x + r, 0f, x + r * 1.4f, 0f)
                                    lineTo(size.width, 0f)
                                    lineTo(size.width, size.height)
                                    lineTo(0f, size.height)
                                    close()
                                }, surface)
                            }, containerColor = Color.Transparent, tonalElevation = 0.dp
                        ) {
                            NavigationBarItem(!inAnalytics, { inAnalytics = false },
                                { Icon(Icons.AutoMirrored.Filled.List, null) }, label = { Text("Расходы") })
                            if (!inAnalytics) Spacer(Modifier.width(72.dp))
                            NavigationBarItem(inAnalytics, {
                                analytics.enter(model.month.value)
                                inAnalytics = true
                            }, { RingIcon() }, label = { Text("Аналитика") })
                        }
                        if (!inAnalytics) FloatingActionButton(
                            onClick = { model.open() },
                            modifier = Modifier.align(Alignment.TopCenter).size(60.dp).testTag("add"),
                            shape = CircleShape, containerColor = scheme.primary, contentColor = scheme.onPrimary
                        ) { Icon(Icons.Default.Add, "Добавить") }
                    }
                }
            ) { padding ->
                Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
                    if (exchange) TransferScreen(transfer) { success ->
                        inAnalytics = false
                        exchange = false
                        if (success != null) scope.launch {
                            host.currentSnackbarData?.dismiss()
                            host.showSnackbar(success.message(), duration = SnackbarDuration.Short)
                        }
                    }
                    else if (archive) ArchiveScreen(model, directory) { archive = false }
                    else if (inCategories) {
                        BackHandler { inCategories = false }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton({ inCategories = false }, enabled = category == null) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, if (category == null) "Назад" else null)
                            }
                            Text("Категории", Modifier.padding(vertical = 14.dp), style = MaterialTheme.typography.headlineMedium)
                        }
                        if (directory.isEmpty()) Empty("Создайте первую категорию")
                        LazyColumn(contentPadding = PaddingValues(bottom = 90.dp)) {
                            items(directory, key = { it.id.value.toString() }) {
                                Row(Modifier.fillMaxWidth().clickable { categories.open(it) }.padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                    Swatch(it.color, it.icon)
                                    Text(it.name, Modifier.weight(1f))
                                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
                                        tint = scheme.onSurfaceVariant)
                                }
                                HorizontalDivider()
                            }
                        }
                    } else if (inAnalytics) {
                        LaunchedEffect(analytics) { analytics.enter(model.month.value) }
                        AnalyticsScreen(analytics, openDrawer, drawerVisible)
                    } else JournalScreen(model, directory.associateBy { it.id }, openDrawer)
                }
            }
        }
        if (expense != null || category != null) {
            // После смахивания форма категории скрыта. Черновику нужен собственный SheetState.
            key(category != null, category?.screen) {
                val sheet = rememberModalBottomSheetState(
                    skipPartiallyExpanded = true,
                    confirmValueChange = { target ->
                        target != SheetValue.Hidden ||
                            (model.form.value?.busy != true && categories.form.value?.busy != true)
                    }
                )
                ModalBottomSheet(
                    onDismissRequest = { if (category != null) categories.back() else model.dismiss() },
                    sheetState = sheet
                ) {
                    val scroll = rememberScrollState()
                    val focus = LocalFocusManager.current
                    val keyboard = LocalSoftwareKeyboardController.current
                    val error = if (category != null) category?.error else expense?.error
                    LaunchedEffect(error) {
                        if (error == WRITE_ERROR) {
                            reportFailure()
                            focus.clearFocus()
                            keyboard?.hide()
                            scroll.scrollTo(0)
                            sheet.expand()
                        }
                    }
                    Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 20.dp)) {
                        Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(scroll)
                            .padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            category?.let { CategoryEditor(it, categories, model::created) }
                                ?: expense?.let { ExpenseEditor(it, model, directory) { categories.open() } }
                        }
                        if (category == null) expense?.let {
                            Button(model::submit, Modifier.fillMaxWidth().padding(bottom = 8.dp), enabled = !it.busy) {
                                Text(if (it.draft.original == null) "Добавить" else "Сохранить")
                            }
                        }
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
private fun JournalScreen(model: JournalModel, categories: Map<CategoryId, Category>, openDrawer: () -> Unit) {
    val month by model.month.collectAsStateWithLifecycle()
    val snapshot by model.journal.collectAsStateWithLifecycle()
    val journal = snapshot?.takeIf { it.first == month }?.second
    var picker by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        IconButton({ model.select(month.minusMonths(1)) }, enabled = month > YearMonth.of(Journal.years.first, 1)) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Предыдущий месяц")
        }
        TextButton({ picker = true }, Modifier.weight(1f), contentPadding = PaddingValues(0.dp)) {
            Text(month.format(monthFormat).replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleMedium)
        }
        IconButton({ model.select(month.plusMonths(1)) }, enabled = month < YearMonth.of(Journal.years.last, 12)) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Следующий месяц")
        }
    }
    if (picker) MonthChoice(month, { picker = false }) { model.select(it ?: model.current()); picker = false }
    if (journal == null) return
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.secondaryContainer) {
        Row(Modifier.padding(start = 4.dp, end = 16.dp, top = 16.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton(openDrawer) { Icon(Icons.Default.Menu, "Меню расходов") }
            Column {
                Text("За месяц", style = MaterialTheme.typography.labelLarge)
                Text("${journal.total.rubles()} ₽", Modifier.testTag("month-total"),
                    style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            }
        }
    }
    if (journal.days.isEmpty()) Empty("Добавьте первый расход")
    key(month) {
        var opened by remember { mutableStateOf<ExpenseId?>(null) }
        // Соседи могут ещё двигаться, когда Room уже подтвердил перестановку.
        // До следующего захвата оставляем последнюю перенесённую строку поверх них.
        var raised by remember { mutableStateOf<ExpenseId?>(null) }
        val drag = remember(journal.days) { DayDrag { raised = it } }
        val list = rememberLazyListState()
        LazyColumn(Modifier.testTag("journal"), state = list, contentPadding = PaddingValues(bottom = 20.dp)) {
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
                val entries = drag.preview?.takeIf { it.date == day.date }?.entries ?: day.entries
                itemsIndexed(entries, key = { _, entry -> entry.id.value.toString() }) { index, entry ->
                    Entry(entry, categories, day, index, list, drag, model, raised == entry.id,
                        opened == entry.id, { opened = if (it) entry.id else null },
                        // Модификатор остаётся у строки на всём протяжении жеста.
                        // За указателем она следует напрямую, плавно сдвигаются только соседи.
                        Modifier.animateItem(
                            // snap сохраняет узел анимации, когда placementSpec отключён.
                            fadeInSpec = snap(), fadeOutSpec = null,
                            placementSpec = if (drag.id == entry.id) null else spring(stiffness = 400f)
                        ))
                }
            }
        }
    }
}

@Composable
internal fun MonthChoice(month: YearMonth, close: () -> Unit, select: (YearMonth?) -> Unit) {
    var year by remember { mutableIntStateOf(month.year) }
    AlertDialog(onDismissRequest = close, confirmButton = {
        TextButton({ select(null) }) { Text("Текущий месяц") }
    }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                IconButton({ year-- }, enabled = year > Journal.years.first) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Предыдущий год") }
                Text(year.toString(), style = MaterialTheme.typography.titleLarge)
                IconButton({ year++ }, enabled = year < Journal.years.last) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Следующий год") }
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
