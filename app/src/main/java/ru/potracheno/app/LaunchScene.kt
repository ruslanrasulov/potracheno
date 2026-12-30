package ru.potracheno.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import kotlinx.coroutines.delay
import ru.potracheno.R

internal class SceneTimer(private val now: () -> Long) {
    private var deadline by mutableStateOf<Long?>(null)
    val showing get() = deadline != null && !closed
    var closed by mutableStateOf(false)
        private set

    fun remaining(): Long {
        if (closed) return 0
        val time = now()
        val end = deadline ?: (time + 1500).also { deadline = it }
        return (end - time).coerceAtLeast(0)
    }

    fun close() { closed = true }
}

// Для 22:9 сохраняем запас по бокам надписи. Crop на более широких
// экранах сам отсекает отражённые края, не меняя масштаб основной сцены.
private class ExtendedScene(private val image: Painter) : Painter() {
    private val edge = 0.04f
    override val intrinsicSize = Size(image.intrinsicSize.width, image.intrinsicSize.height * (1 + 2 * edge))

    override fun DrawScope.onDraw() {
        val original = Size(size.width, size.height / (1 + 2 * edge))
        translate(top = original.height * edge) {
            scale(1f, -1f, Offset.Zero) { with(image) { draw(original) } }
            scale(1f, -1f, Offset(0f, original.height)) { with(image) { draw(original) } }
            with(image) { draw(original) }
        }
    }
}

@Composable
internal fun LaunchScene(timer: SceneTimer, enabled: Boolean) {
    if (!enabled || timer.closed) return
    val source = painterResource(R.drawable.start_scene)
    Image(
        remember(source) { ExtendedScene(source) }, "Потрачено",
        Modifier.fillMaxSize().background(Color.Black).clickable(onClickLabel = "Пропустить", onClick = timer::close),
        contentScale = ContentScale.Crop
    )
    LaunchedEffect(timer) {
        // Продолжение выполняется после первого кадра. Только здесь запускаем
        // отсчёт и разрешаем отрисовку журнала под уже видимой сценой.
        withFrameNanos { }
        delay(timer.remaining())
        timer.close()
    }
}
