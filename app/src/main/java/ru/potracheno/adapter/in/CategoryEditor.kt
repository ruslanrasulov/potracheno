package ru.potracheno.adapter.`in`

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.DpSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.potracheno.categories.domain.*

private val colors = listOf("Красный", "Оранжевый", "Жёлтый", "Зелёный", "Синий", "Фиолетовый",
    "Розовый", "Голубой", "Коричневый", "Серый", "Бирюзовый", "Индиго")

@Composable
internal fun CategoryEditor(state: CategoryForm, model: CategoriesModel, onSaved: (CategoryId) -> Unit) {
    val enabled = !state.busy
    val create = state.id == null
    if (state.screen != CategoryScreen.FORM) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(model::back, enabled = enabled) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
            Text(if (state.screen == CategoryScreen.COLOR) "Свой цвет" else "Выбор иконки",
                style = MaterialTheme.typography.titleLarge)
        }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (state.screen == CategoryScreen.SYMBOLS) Library(state, model) else ColorEditor(state, model)
        return
    }

    Heading(if (create) "Новая категория" else "Изменить категорию", enabled, model::back)
    Preview(state, state.color)
    OutlinedTextField(
        state.name, { model.change(state.copy(name = it)) }, Modifier.fillMaxWidth().testTag("category-name"),
        enabled = enabled, label = { Text("Название категории") }, singleLine = true, isError = state.error != null
    )
    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Text("Цвет", style = MaterialTheme.typography.titleMedium)
    CategoryColor.entries.chunked(6).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            row.forEach { color ->
                Sample(color, colors[color.ordinal], state, model, Modifier.weight(1f))
            }
        }
    }
    Text("Мои цвета", style = MaterialTheme.typography.titleMedium)
    Samples(state, model)
    OutlinedButton({ model.change(state.copy(screen = CategoryScreen.SYMBOLS)) },
        Modifier.fillMaxWidth(), enabled = enabled, shape = RoundedCornerShape(12.dp)) {
        Swatch(state.color, state.icon, Modifier.size(32.dp))
        Text("Выбрать иконку", Modifier.weight(1f).padding(start = 12.dp))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
    }
    if (state.icon != null) TextButton({ model.change(state.copy(icon = null)) }, Modifier.fillMaxWidth(),
        enabled = enabled) { Text("Без иконки") }
    Actions(create, enabled, { model.submit(onSaved) }, "Удалить категорию", model::confirm)
    state.links?.let {
        Confirm("Связанных расходов: $it. Расходы сохранятся.",
            { model.change(state.copy(links = null)) }, { model.submit(onSaved) })
    }
}

@Composable
internal fun Preview(state: CategoryForm, color: Shade) {
    Column(Modifier.fillMaxWidth().testTag("preview"), horizontalAlignment = Alignment.CenterHorizontally) {
        Swatch(color, state.icon, Modifier.size(60.dp))
        if (state.name.isNotBlank()) Text(state.name, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun Library(state: CategoryForm, model: CategoriesModel) {
    OutlinedTextField(state.query, { model.change(state.copy(query = it)) },
        Modifier.fillMaxWidth().testTag("icon-query"), label = { Text("Поиск иконки") },
        singleLine = true, leadingIcon = { Icon(Icons.Default.Search, null) },
        trailingIcon = {
            if (state.query.isNotEmpty()) IconButton({ model.change(state.copy(query = "")) }) {
                Icon(Icons.Default.Close, "Очистить поиск")
            }
        })
    val results = searchSymbols(state.query)
    if (results.isEmpty()) Text("Ничего не найдено")
    results.forEach { (title, items) ->
        Text(title, style = MaterialTheme.typography.titleMedium)
        items.chunked(6).forEach { row ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
                repeat(6) { i ->
                    val symbol = row.getOrNull(i)
                    if (symbol == null) Spacer(Modifier.weight(1f))
                    else IconToggleButton(symbol.key == state.icon, {
                        model.change(state.copy(icon = symbol.key, query = "", screen = CategoryScreen.FORM))
                    }, Modifier.weight(1f).height(48.dp), colors = IconButtonDefaults.filledTonalIconToggleButtonColors()) {
                        Icon(painterResource(symbol.drawable), symbol.title)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Samples(state: CategoryForm, model: CategoriesModel) {
    val samples by model.samples.collectAsStateWithLifecycle()
    val list = rememberLazyListState()
    val requester = remember { BringIntoViewRequester() }
    val add = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    LaunchedEffect(samples, state.reveal) {
        val index = samples.indexOf(state.reveal)
        if (index >= 0) {
            list.scrollToItem(index)
            withFrameNanos { }
            add.requestFocus()
            keyboard?.hide()
            requester.bringIntoView()
            model.revealed()
        }
    }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
        LazyRow(Modifier.weight(1f).bringIntoViewRequester(requester).height(48.dp).testTag("samples"), list,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(samples, key = { it.value }) { Sample(it, it.name, state, model, Modifier.width(48.dp)) }
        }
        OutlinedIconButton({
            val initial = state.color.ink(dark).background.toArgb() and 0xffffff
            model.change(state.copy(screen = CategoryScreen.COLOR, picker = ColorDraft.from(Rgb(initial))))
        }, Modifier.size(48.dp).focusRequester(add), enabled = !state.busy, shape = RoundedCornerShape(12.dp)) {
            Icon(Icons.Default.Add, "Добавить цвет", tint = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun Sample(color: Shade, title: String, state: CategoryForm, model: CategoriesModel, modifier: Modifier) {
    val ink = color.ink(MaterialTheme.colorScheme.background.luminance() < 0.5f)
    val selected = state.color == color
    val remove = if (color is Rgb) ({ model.removeSample(color) }) else null
    val shape = RoundedCornerShape(12.dp)
    Box(modifier.height(48.dp).clip(shape).background(ink.background)
        .border(1.dp, ink.text.copy(alpha = 0.16f), shape)
        .clickable(enabled = !state.busy) { model.change(state.copy(color = color)) }
        .semantics {
            contentDescription = title
            this.selected = selected
            if (remove != null && !state.busy) customActions = listOf(
                CustomAccessibilityAction("Удалить образец") { remove(); true }
            )
        }, Alignment.Center) {
        if (selected) Icon(Icons.Default.Check, "Выбрано", Modifier.size(20.dp), tint = ink.text)
        if (remove != null) {
            // Расширенная зона касания Material иначе захватывает центр образца.
            val platform = LocalViewConfiguration.current
            val touch = remember(platform) {
                object : ViewConfiguration by platform {
                    override val minimumTouchTargetSize = DpSize(20.dp, 20.dp)
                }
            }
            CompositionLocalProvider(LocalViewConfiguration provides touch) {
                Box(Modifier.align(Alignment.TopEnd).size(20.dp).testTag("remove-$title")
                    .semantics { contentDescription = "Удалить образец $title" }
                    .clickable(enabled = !state.busy, role = Role.Button, onClick = remove),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Close, null,
                        Modifier.size(16.dp).background(Color.White, CircleShape).padding(2.dp),
                        tint = Color(0xff202222))
                }
            }
        }
    }
}
