package ru.potracheno.adapter.`in`

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.potracheno.expenses.domain.*
import ru.potracheno.tags.domain.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue

@Composable
private fun Heading(title: String, enabled: Boolean, close: () -> Unit) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        IconButton(close, enabled = enabled) { Icon(Icons.Default.Close, "Закрыть") }
    }
}

@Composable
private fun Confirm(text: String, cancel: () -> Unit, delete: () -> Unit) {
    AlertDialog(
        onDismissRequest = cancel, title = { Text("Подтвердите удаление") },
        text = { Text(text) },
        confirmButton = { TextButton(delete) { Text("Удалить", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(cancel) { Text("Отмена") } }
    )
}

@Composable
private fun Actions(create: Boolean, enabled: Boolean, save: () -> Unit, remove: String, delete: () -> Unit) {
    Button(save, Modifier.fillMaxWidth(), enabled = enabled) { Text(if (create) "Добавить" else "Сохранить") }
    if (!create) TextButton(delete, Modifier.fillMaxWidth(), enabled = enabled) {
        Text(remove, color = MaterialTheme.colorScheme.error)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExpenseEditor(state: ExpenseForm, model: JournalModel, directory: List<Tag>, createTag: () -> Unit) {
    val draft = state.draft
    val enabled = !state.busy
    val create = draft.original == null
    var amount by remember {
        mutableStateOf(TextFieldValue(draft.amount, TextRange(draft.amount.length)))
    }
    fun updateAmount(value: TextFieldValue) {
        amount = value
        if (value.text != draft.amount) model.change(state.copy(draft = draft.copy(amount = value.text)))
    }
    Heading(if (create) "Новый расход" else "Изменить расход", enabled, model::dismiss)
    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    OutlinedTextField(
        amount, ::updateAmount,
        Modifier.fillMaxWidth().testTag("amount"), enabled = enabled, label = { Text("Сумма, ₽") },
        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        isError = state.invalid?.amount == true,
        trailingIcon = {
            TextButton(
                onClick = {
                    val range = amount.selection
                    val text = amount.text.replaceRange(range.min, range.max, ",")
                    updateAmount(TextFieldValue(text, TextRange(range.min + 1)))
                },
                enabled = enabled && amount.text.none { it in ".," }
            ) { Text(",") }
        }
    )
    if (state.invalid?.amount == true) Text("Введите сумму больше нуля, до двух знаков после запятой",
        color = MaterialTheme.colorScheme.error)
    OutlinedTextField(
        draft.name, model::name, Modifier.fillMaxWidth().testTag("name"), enabled = enabled,
        label = { Text("Название") }, singleLine = true, isError = state.invalid?.name == true
    )
    if (state.invalid?.name == true) Text("Введите название", color = MaterialTheme.colorScheme.error)
    val matches by model.suggestions.collectAsStateWithLifecycle()
    if (matches.isNotEmpty()) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 144.dp).testTag("suggestions")) {
            items(matches) { item ->
                Row(Modifier.fillMaxWidth().clickable(enabled) { model.choose(item) }.padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(item.name, Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
                    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        directory.filter { it.id in item.tags }.forEach { Label(it) }
                    }
                }
            }
        }
    }
    OutlinedTextField(
        state.date, { model.change(state.copy(date = it)) }, Modifier.fillMaxWidth().testTag("date"),
        enabled = enabled, singleLine = true, label = { Text("Дата · ДД.ММ.ГГГГ") }, isError = state.dateError
    )
    if (state.dateError) Text("Проверьте дату", color = MaterialTheme.colorScheme.error)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        directory.forEach { tag ->
            val selected = tag.id in draft.tags
            FilterChip(selected, { model.toggle(tag.id) }, label = { Label(tag) }, enabled = enabled,
                leadingIcon = if (selected) {{ Icon(Icons.Default.Check, "Выбрано", Modifier.size(16.dp)) }} else null)
        }
        TextButton(createTag, enabled = enabled) { Text("+ Тег") }
    }
    Actions(create, enabled, { model.submit() }, "Удалить расход") { model.change(state.copy(confirmation = true)) }
    if (state.confirmation) Confirm("Удалить расход «${draft.original?.name}»?",
        { model.change(state.copy(confirmation = false)) }, { model.submit(delete = true) })
}

private val colors = listOf("Красный", "Оранжевый", "Жёлтый", "Зелёный", "Синий", "Фиолетовый",
    "Розовый", "Голубой", "Коричневый", "Серый", "Бирюзовый", "Индиго")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagEditor(state: TagForm, model: TagsModel, onSaved: (TagId) -> Unit) {
    val enabled = !state.busy
    val create = state.id == null
    Heading(if (create) "Новый тег" else "Изменить тег", enabled) { model.change(null) }
    OutlinedTextField(
        state.name, { model.change(state.copy(name = it)) }, Modifier.fillMaxWidth().testTag("tag-name"),
        enabled = enabled, label = { Text("Название тега") }, singleLine = true, isError = state.error != null
    )
    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    FlowRow {
        TagColor.entries.forEach { color ->
            val ink = color.ink(MaterialTheme.colorScheme.background.luminance() < 0.5f)
            IconToggleButton(state.color == color, { model.change(state.copy(color = color)) },
                Modifier.semantics { contentDescription = colors[color.ordinal] }, enabled = enabled) {
                Box(Modifier.size(36.dp).background(ink.background, RoundedCornerShape(12.dp)), Alignment.Center) {
                    if (state.color == color) Icon(Icons.Default.Check, null, tint = ink.text)
                }
            }
        }
    }
    Actions(create, enabled, { model.submit(onSaved) }, "Удалить тег", model::confirm)
    state.links?.let {
        Confirm("Связанных расходов: $it. Расходы сохранятся.",
            { model.change(state.copy(links = null)) }, { model.submit(onSaved) })
    }
}
