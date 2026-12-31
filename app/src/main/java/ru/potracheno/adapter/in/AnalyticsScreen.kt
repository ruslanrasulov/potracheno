package ru.potracheno.adapter.`in`

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.potracheno.expenses.domain.*

private const val explanation = "Один расход может относиться к нескольким категориям. " +
    "Доли рассчитаны от суммы всех категорий, а в общем итоге каждый расход учитывается один раз"

@Composable
internal fun AnalyticsScreen(model: AnalyticsViewModel, menu: () -> Unit, drawerVisible: Boolean) {
    val current by model.period.collectAsStateWithLifecycle()
    val period = current ?: return
    val snapshot by model.page.collectAsStateWithLifecycle()
    val page = snapshot?.takeIf { it.period == period }
    val list = rememberLazyListState()
    BackHandler(!drawerVisible && page?.selection != null) { model.select(null) }
    LaunchedEffect(period, page?.selection) { list.scrollToItem(0) }
    LazyColumn(Modifier.fillMaxSize().testTag("analytics"), state = list, contentPadding = PaddingValues(bottom = 20.dp)) {
        item {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                IconButton(menu, Modifier.align(Alignment.CenterStart)) { Icon(Icons.Default.Menu, "Меню аналитики") }
                Text("Аналитика", Modifier.padding(horizontal = 46.dp),
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            PeriodControls(period, model)
        }
        if (page == null) {
            item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            return@LazyColumn
        }
        item {
            SpendingRing(page) { model.select(if (it == page.highlight) null else it) }
        }
        if (page.spending.groups.isEmpty()) {
            item { Text("За выбранный период нет расходов", Modifier.padding(vertical = 16.dp)) }
            return@LazyColumn
        }
        item {
            Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Info, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(explanation, Modifier.padding(start = 10.dp).testTag("explanation"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        val other = page.selection == GroupKey.Other
        val group = page.group
        item {
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (page.selection != null) IconButton({ model.select(null) }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Все категории")
                }
                group?.let { GroupIcon(it) }
                Text(group?.name ?: if (other) "Прочее" else "По категориям", Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                val sum = if (other) page.spending.sectors.first { it.key == GroupKey.Other }.share.amount else group?.amount
                if (sum != null) Text(sum.rubles() + " ₽", Modifier.testTag("group-total").widthIn(max = 160.dp),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
        if (page.details == null) {
            val groups = if (other) page.spending.other else page.spending.groups
            itemsIndexed(groups) { index, row ->
                Surface(shape = RoundedCornerShape(
                    topStart = if (index == 0) 14.dp else 0.dp, topEnd = if (index == 0) 14.dp else 0.dp,
                    bottomStart = if (index == groups.lastIndex) 14.dp else 0.dp,
                    bottomEnd = if (index == groups.lastIndex) 14.dp else 0.dp
                ), color = MaterialTheme.colorScheme.surfaceContainerLowest) {
                    Column {
                        Row(Modifier.fillMaxWidth().testTag("group-" + row.name).clickable { model.select(row.key) }
                            .padding(horizontal = 8.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            GroupIcon(row)
                            Column(Modifier.weight(1f)) {
                                Text(row.name, fontWeight = FontWeight.Bold)
                                Text(countLabel(row.purchases.size), style = MaterialTheme.typography.bodySmall)
                            }
                            Column(Modifier.widthIn(max = 128.dp), horizontalAlignment = Alignment.End) {
                                Text(row.amount.rubles() + " ₽", fontWeight = FontWeight.Bold)
                                Text(page.spending.sector(row).share.percent, style = MaterialTheme.typography.bodySmall)
                            }
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                        }
                        if (index < groups.lastIndex) HorizontalDivider()
                    }
                }
            }
        } else {
            for (day in page.details.days) {
                item {
                    Spacer(Modifier.height(10.dp))
                    val date = if (period.start.year == period.endExclusive.minusDays(1).year)
                        day.date.format(dayFormat) else day.date.format(dateFormat)
                    DetailRow(date, day.total.rubles(), true)
                }
                items(day.entries) { DetailRow(it.name, it.money.kopecks.toBigInteger().rubles(), false) }
            }
        }
    }
}

private fun countLabel(n: Int) = "$n " + when {
    n % 100 in 11..14 -> "покупок"
    n % 10 == 1 -> "покупка"
    n % 10 in 2..4 -> "покупки"
    else -> "покупок"
}

@Composable
private fun GroupIcon(group: SpendingGroup) {
    val category = group.category
    Swatch(category?.color ?: ru.potracheno.categories.domain.CategoryColor.GRAY, category?.icon,
        Modifier.padding(end = 8.dp))
}

@Composable
private fun DetailRow(label: String, amount: String, header: Boolean) {
    val weight = if (header) FontWeight.Bold else FontWeight.Normal
    val color = if (header) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest
    Row(Modifier.fillMaxWidth().background(color).padding(10.dp)) {
        Text(label, Modifier.weight(1f), fontWeight = weight)
        Text("$amount ₽", Modifier.widthIn(max = 155.dp), fontWeight = weight)
    }
    HorizontalDivider()
}
