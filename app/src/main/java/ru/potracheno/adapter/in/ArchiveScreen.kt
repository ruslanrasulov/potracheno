package ru.potracheno.adapter.`in`

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.potracheno.categories.domain.Category
import ru.potracheno.expenses.domain.*
import java.time.format.DateTimeFormatter
import java.util.Locale

private val deletionDate = DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.forLanguageTag("ru"))

@Composable
internal fun ArchiveScreen(model: JournalModel, directory: List<Category>, back: () -> Unit) {
    BackHandler(onBack = back)
    val request by model.archiveRequest.collectAsStateWithLifecycle()
    val result by model.archive.collectAsStateWithLifecycle()
    val draft by model.filterDraft.collectAsStateWithLifecycle()
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
        Text("Архив", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
        TextButton({ model.draft(request.filters) }) { Text("Фильтры") }
    }
    OutlinedTextField(request.query, model::query, Modifier.fillMaxWidth().testTag("archive-search"),
        label = { Text("Название или сумма") }, singleLine = true,
        trailingIcon = if (request.query.isEmpty()) null else {{
            IconButton({ model.query("") }) { Icon(Icons.Default.Close, "Очистить поиск") }
        }})
    ActiveFilters(request.filters, directory, model::applyFilters)
    draft?.let { FilterPanel(it, model, directory) }
    LaunchedEffect(directory, request.filters.categories) {
        val ids = request.filters.categories
        if (ids.isNotEmpty()) {
            val active = ids.intersect(directory.map { it.id }.toSet())
            if (ids != active) model.applyFilters(request.filters.copy(categories = active))
        }
    }
    val page = result?.takeIf { it.first == request }?.second ?: return
    Text("Найдено: ${page.entries.size}", Modifier.padding(vertical = 8.dp),
        style = MaterialTheme.typography.labelLarge)
    if (page.entries.isEmpty()) {
        Text(if (request.filters == ArchiveFilters() && request.query.isBlank()) "Архив пуст" else "Нет совпадений")
    }
    val groups = remember(page) { page.entries.groupBy { it.deletedAt.atZone(page.zone).toLocalDate() } }
    key(request) {
        LazyColumn(Modifier.fillMaxWidth().imePadding().testTag("archive-list")) {
            groups.forEach { (date, purchases) ->
                item(key = date.toString()) {
                    Text(date.format(deletionDate), Modifier.padding(vertical = 10.dp),
                        style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                }
                items(purchases, key = { it.expense.id.value.toString() }) { purchase ->
                    val expense = purchase.expense
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(expense.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Text("${expense.money.kopecks.toBigInteger().rubles()} ₽")
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        directory.filter { it.id in expense.categories }.forEach { Label(it) }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(expense.expenseDate.format(dateFormat), style = MaterialTheme.typography.bodySmall)
                        TextButton({ model.restore(expense.id) }, Modifier.testTag("restore-${expense.name}")) {
                            Text("Восстановить")
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

private val ranges = listOf(
    Triple("Сумма, ₽", Bound.MIN, Bound.MAX),
    Triple("Дата расхода", Bound.BOUGHT_FROM, Bound.BOUGHT_TO),
    Triple("Дата удаления", Bound.DELETED_FROM, Bound.DELETED_TO)
)

@Composable
private fun ActiveFilters(filters: ArchiveFilters, directory: List<Category>, apply: (ArchiveFilters) -> Unit) {
    if (filters == ArchiveFilters()) return
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TextButton({ apply(ArchiveFilters()) }) { Text("Сбросить") }
        for ((title, from, to) in ranges) {
            val low = filters.values[from]
            val high = filters.values[to]
            if (low != null || high != null) {
                val range = listOfNotNull(low?.let { "от $it" }, high?.let { "до $it" }).joinToString(" ")
                RemoveFilter("$title $range", title) { apply(filters.copy(values = filters.values - from - to)) }
            }
        }
        directory.filter { it.id in filters.categories }.forEach { category ->
            RemoveFilter(category.name) { apply(filters.copy(categories = filters.categories - category.id)) }
        }
        if (filters.uncategorized) RemoveFilter("Без категории") { apply(filters.copy(uncategorized = false)) }
    }
}

@Composable
private fun RemoveFilter(text: String, title: String = text, remove: () -> Unit) {
    InputChip(true, remove, label = { Text(text) },
        trailingIcon = { Icon(Icons.Default.Close, "Снять фильтр $title", Modifier.size(16.dp)) })
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FilterPanel(draft: FilterDraft, model: JournalModel, directory: List<Category>) {
    val filters = draft.filters
    ModalBottomSheet(onDismissRequest = { model.draft(null) },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((title, from, to) in ranges) {
                val money = from == Bound.MIN
                Text(if (money) title else "$title · ДД.ММ.ГГГГ", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (field in listOf(from, to)) {
                        OutlinedTextField(filters.values[field].orEmpty(), {
                            val values = if (it.isBlank()) filters.values - field else filters.values + (field to it)
                            model.draft(filters.copy(values = values))
                        }, Modifier.weight(1f).testTag("filter-$field"),
                            label = { Text(if (field == from) "От" else "До") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = if (money) KeyboardType.Decimal else KeyboardType.Text),
                            isError = draft.error == field)
                    }
                }
                if (draft.error == from || draft.error == to) {
                    Text(if (money) "Проверьте границы суммы" else "Проверьте период",
                        color = MaterialTheme.colorScheme.error)
                }
            }
            Text("Категории", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(filters.uncategorized, { model.draft(filters.copy(uncategorized = !filters.uncategorized)) },
                    label = { Text("Без категории") })
                directory.forEach { category ->
                    val ids = filters.categories
                    val selected = category.id in ids
                    FilterChip(selected, {
                        model.draft(filters.copy(categories = if (selected) ids - category.id else ids + category.id))
                    }, label = { Label(category) })
                }
            }
            Button({ model.applyFilters(filters) }, Modifier.fillMaxWidth()) { Text("Применить") }
        }
    }
}
