package ru.potracheno.adapter.`in`

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.potracheno.expenses.application.*
import java.time.format.DateTimeFormatter
import java.util.Locale

private val monthName = DateTimeFormatter.ofPattern("LLLL", Locale.forLanguageTag("ru"))

@Composable
internal fun ColumnScope.TransferScreen(model: TransferModel, back: (TransferSuccess?) -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val open = rememberLauncherForActivityResult(OpenMultipleDocuments()) { files ->
        model.checkFiles(files.map { it.toString() })
    }
    val folder = rememberLauncherForActivityResult(OpenDocumentTree()) { uri ->
        if (uri != null) model.folder(uri.toString())
    }
    fun close() {
        if (!model.state.value.busy) {
            model.reset()
            back(null)
        }
    }
    BackHandler { close() }
    state.success?.let { success ->
        LaunchedEffect(success) {
            model.reset()
            back(success)
        }
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(::close, enabled = !state.busy) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
        Text("Импорт и экспорт", style = MaterialTheme.typography.titleLarge)
    }
    TabRow(if (state.exporting) 1 else 0) {
        Tab(!state.exporting, model::reset, enabled = state.exporting && !state.busy && state.report == null, text = { Text("Импорт") })
        Tab(state.exporting, model::exportTab, enabled = !state.exporting && !state.busy && state.report == null, text = { Text("Экспорт") })
    }
    state.phase?.let { phase ->
        Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Text(phase.label, Modifier.padding(top = 16.dp))
        }
        return
    }
    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    val choose = { open.launch(arrayOf("*/*")) }
    val plan = state.preview
    val report = state.report
    val count = plan?.accepted?.size ?: 0
    if (state.exporting && report == null) {
        Text("Файлов — ${state.selected.size} · расходов — ${state.selected.sumOf { state.periods.getValue(it) }}",
            Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
    }
    key(state.exporting, plan, report) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 16.dp)) {
            when {
                report != null -> outcomes(report, state.exporting)
                state.exporting -> periods(state, model)
                plan != null -> {
                    item {
                        Text("Файлов — ${plan.files.size} · принято — $count", style = MaterialTheme.typography.titleMedium)
                        Text("Добавить расходов — ${plan.additions}\nНовых категорий — ${plan.newCategories}\nПеренести в архив — ${plan.archived}")
                        if (count > 0) Text("Принятые месяцы будут заменены целиком.")
                        TextButton(choose) { Text("Выбрать файлы заново") }
                    }
                    items(plan.files) { file -> FileStatus(file) }
                }
                else -> item {
                    Text("Один TXT на каждый месяц", style = MaterialTheme.typography.titleMedium)
                    Text("Выберите один или несколько файлов в UTF-8. До подтверждения вы увидите результаты проверки и число записей для замены.",
                        Modifier.padding(vertical = 8.dp))
                }
            }
        }
    }
    val button = Modifier.fillMaxWidth().padding(vertical = 8.dp)
    when {
        report != null -> Button(::close, button) { Text("Готово") }
        state.exporting -> Button({ folder.launch(null) }, button, enabled = state.selected.isNotEmpty()) {
            Text("Выбрать папку и экспортировать")
        }
        plan == null -> Button(choose, button) { Text("Выбрать файлы") }
        else -> Button(model::confirmImport, button, enabled = count > 0) {
            Text("Импортировать $count ${fileNoun(count)}")
        }
    }
    state.confirmation?.let { pending ->
        AlertDialog(onDismissRequest = { model.overwrite(false) }, title = { Text("Заменить файлы?") },
            text = { Text(pending.conflicts.keys.joinToString("\n"), Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton({ model.overwrite(true) }) { Text("Заменить") } },
            dismissButton = { TextButton({ model.overwrite(false) }) { Text("Отмена") } })
    }
}

@Composable
private fun FileStatus(file: CheckedFile) {
    val warnings = file.data?.warnings.orEmpty()
    val status = when {
        file.errors.isNotEmpty() -> "✕ Пропущен"
        warnings.isNotEmpty() -> "⚠ Итоги пересчитаны"
        else -> "✓ Готов"
    }
    HorizontalDivider()
    Text(file.name, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
    Text(status, color = if (file.errors.isEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
    file.errors.forEach { Text(it) }
    warnings.forEach { Text(it) }
}

private fun LazyListScope.outcomes(report: List<Outcome>, exporting: Boolean) {
    item {
        val ok = report.count { it.error == null }
        val summary = if (exporting) "Сохранено — $ok · ошибок — ${report.size - ok}"
            else "Импортировано — $ok · пропущено — ${report.size - ok}"
        Text(summary, style = MaterialTheme.typography.titleMedium)
        if (!exporting) Text("Добавлено расходов — ${report.sumOf { it.added }}\nВ архиве дополнительно — ${report.sumOf { it.archived }}\nСоздано категорий — ${report.sumOf { it.created }}")
    }
    items(report) {
        HorizontalDivider()
        Text(if (it.error == null) "✓ ${it.name}" else "✕ ${it.name}\n${it.error}",
            Modifier.padding(vertical = 8.dp))
        if (it.warnings.isNotEmpty()) {
            Text("⚠ Итоги пересчитаны")
            it.warnings.forEach { warning -> Text(warning) }
        }
    }
}

private fun LazyListScope.periods(state: TransferState, model: TransferModel) {
    val all = state.periods.keys
    val selected = state.selected
    val years = all.groupBy { it.year }
    item {
        Text("TXT содержит суммы и названия в открытом виде.")
        if (all.isEmpty()) Text("Нет расходов для выгрузки")
        PeriodChoice.entries.forEach { choice ->
            Row(Modifier.fillMaxWidth().selectable(state.choice == choice, role = Role.RadioButton) {
                model.select(choice, when (choice) {
                    PeriodChoice.ALL -> all
                    PeriodChoice.YEAR -> years.values.firstOrNull().orEmpty().toSet()
                    PeriodChoice.CUSTOM -> emptySet()
                })
            }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(state.choice == choice, null)
                Text(choice.title, Modifier.padding(start = 12.dp))
            }
        }
    }
    if (state.choice != PeriodChoice.ALL) years.forEach { (year, months) ->
        item {
            if (state.choice == PeriodChoice.YEAR) {
                FilterChip(selected.containsAll(months), { model.select(state.choice, months.toSet()) }, { Text("$year") })
            } else Text("$year", style = MaterialTheme.typography.titleMedium)
        }
        if (state.choice == PeriodChoice.CUSTOM) items(months) { month ->
            val checked = month in selected
            Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox) {
                model.select(state.choice, if (checked) selected - month else selected + month)
            }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked, null)
                Text(month.format(monthName).replaceFirstChar { it.uppercase() }, Modifier.padding(start = 12.dp))
            }
        }
    }
}
