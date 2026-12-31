package ru.potracheno.adapter.`in`

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.launch
import ru.potracheno.R

@Composable
internal fun JournalDrawer(enabled: Boolean, categories: () -> Unit, archive: () -> Unit, transfer: () -> Unit,
    content: @Composable (() -> Unit, Boolean) -> Unit) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val open: () -> Unit = { scope.launch { drawer.open() } }
    val visible = drawer.isOpen || drawer.isAnimationRunning


    ModalNavigationDrawer(
        drawerState = drawer,
        // Стандартный жест Material охватывает всю ширину. Для открытия
        // оставляем только левый край, а закрытие поручаем самой панели.
        gesturesEnabled = drawer.isOpen,
        drawerContent = {
            ModalDrawerSheet(Modifier.fillMaxWidth(0.75f)) {
                if (visible) {
                    val context = LocalContext.current
                    val icon = remember(context) {
                        context.packageManager.getApplicationIcon(context.packageName)
                            .toBitmap(144, 144).asImageBitmap()
                    }
                    Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(12.dp),
                        Alignment.CenterVertically) {
                        Image(icon, "Значок приложения", Modifier.size(44.dp))
                        Text("Потрачено", style = MaterialTheme.typography.titleLarge)
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    NavigationDrawerItem(
                        label = { Text("Категории") },
                        icon = { Text("☷", style = MaterialTheme.typography.titleLarge) },
                        selected = false,
                        onClick = { scope.launch { drawer.close(); categories() } }
                    )
                    NavigationDrawerItem(
                        label = { Text("Импорт и экспорт") },
                        icon = { Text("⇅", style = MaterialTheme.typography.titleLarge) },
                        selected = false,
                        onClick = { scope.launch { drawer.close(); transfer() } }
                    )
                    NavigationDrawerItem(
                        label = { Text("Архив") },
                        icon = { Icon(painterResource(R.drawable.ic_archive), null) },
                        selected = false,
                        onClick = { scope.launch { drawer.close(); archive() } }
                    )
                }
            }
        }
    ) {
        Box(Modifier.fillMaxSize().testTag("notebook").pointerInput(enabled, visible) {
            if (!enabled || visible) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (down.position.x > 16.dp.toPx()) return@awaitEachGesture
                val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, distance ->
                    if (distance > 0) change.consume()
                } ?: return@awaitEachGesture
                var x = start.position.x
                val finished = horizontalDrag(start.id) {
                    x = it.position.x
                    it.consume()
                }
                if (finished && x - down.position.x >= 40.dp.toPx()) open()
            }
        }) { content(open, visible) }
        BackHandler(visible) { scope.launch { drawer.close() } }
    }
}
