package ru.potracheno.adapter.`in`

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.potracheno.expenses.domain.*
import ru.potracheno.categories.domain.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue

@Composable
internal fun Heading(title: String, enabled: Boolean, close: () -> Unit) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        IconButton(close, enabled = enabled) { Icon(Icons.Default.Close, "Закрыть") }
    }
}

@Composable
internal fun Confirm(text: String, cancel: () -> Unit, delete: () -> Unit) {
    AlertDialog(
        onDismissRequest = cancel, title = { Text("Подтвердите удаление") },
        text = { Text(text) },
        confirmButton = { TextButton(delete) { Text("Удалить", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(cancel) { Text("Отмена") } }
    )
}

@Composable
internal fun Actions(create: Boolean, enabled: Boolean, save: () -> Unit, remove: String, delete: () -> Unit) {
    Button(save, Modifier.fillMaxWidth(), enabled = enabled) { Text(if (create) "Добавить" else "Сохранить") }
    if (!create) TextButton(delete, Modifier.fillMaxWidth(), enabled = enabled) {
        Text(remove, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
fun ExpenseEditor(state: ExpenseForm, model: JournalModel, directory: List<Category>, createCategory: () -> Unit) {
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
                        directory.filter { it.id in item.categories }.forEach { Label(it) }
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
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text("Категории", fontWeight = FontWeight.Bold)
        TextButton(createCategory, enabled = enabled) { Text("+ Категория") }
    }
    if (directory.isNotEmpty()) {
        val pages = (directory.size + 5) / 6
        val pager = rememberPagerState { pages }
        val keyboard = LocalSoftwareKeyboardController.current
        val focus = LocalFocusManager.current
        val target = directory.indexOfFirst { it.id == state.reveal }
        LaunchedEffect(target, state.reveal) {
            if (target >= 0) {
                pager.scrollToPage(target / 6)
                withFrameNanos { }
                focus.clearFocus(force = true)
                keyboard?.hide()
                model.revealed()
            }
        }
        HorizontalPager(pager, Modifier.fillMaxWidth().testTag("pages"), pageSpacing = 8.dp) { page ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(2) { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        repeat(3) { column ->
                            val item = directory.getOrNull(page * 6 + row * 3 + column)
                            val tile = Modifier.weight(1f).height(64.dp)
                            if (item == null) Spacer(tile)
                            else CategoryTile(item, item.id in draft.categories, enabled, tile) { model.toggle(item.id) }
                        }
                    }
                }
            }
        }
        if (pages > 1) Row(Modifier.fillMaxWidth().testTag("page-${pager.currentPage + 1}-$pages")
            .semantics { contentDescription = "Страница ${pager.currentPage + 1} из $pages" },
            horizontalArrangement = Arrangement.Center) {
            repeat(pages) { page ->
                val color = if (pager.currentPage == page) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                Box(Modifier.padding(2.dp).size(7.dp).background(color, CircleShape))
            }
        }
    }
}

@Composable
private fun CategoryTile(category: Category, selected: Boolean, enabled: Boolean, modifier: Modifier, toggle: () -> Unit) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val ink = category.color.ink(dark)
    val shape = RoundedCornerShape(12.dp)
    Box(modifier.clip(shape).background(ink.background)
        .then(if (selected) Modifier.border(2.dp, ink.text, shape) else Modifier)
        .selectable(selected, enabled = enabled, onClick = toggle), Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            SymbolIcon(category.icon, ink, Modifier.size(22.dp))
            Text(category.name, Modifier.padding(horizontal = 5.dp).testTag("label-${category.color.name}-$dark"),
                color = ink.text, style = MaterialTheme.typography.labelMedium, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
        }
        if (selected) Icon(Icons.Default.Check, "Выбрано",
            Modifier.align(Alignment.TopEnd).padding(3.dp).size(16.dp), tint = ink.text)
    }
}
