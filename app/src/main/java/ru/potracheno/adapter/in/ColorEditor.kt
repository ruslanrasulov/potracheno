package ru.potracheno.adapter.`in`

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import ru.potracheno.categories.domain.Rgb

data class ColorDraft(val hue: Float, val saturation: Float, val brightness: Float, val hex: String) {
    val rgb = if (hex.matches(Regex("#[0-9a-fA-F]{6}"))) Rgb(hex.drop(1).toInt(16)) else null

    fun type(text: String): ColorDraft {
        val edited = copy(hex = text)
        return edited.rgb?.let { from(it).copy(hex = text) } ?: edited
    }

    fun adjust(h: Float = hue, s: Float = saturation, v: Float = brightness): ColorDraft {
        val color = Rgb(AndroidColor.HSVToColor(floatArrayOf(h, s, v)) and 0xffffff)
        return ColorDraft(h, s, v, color.name)
    }

    companion object {
        fun from(color: Rgb): ColorDraft {
            val hsv = FloatArray(3)
            AndroidColor.colorToHSV(color.value or 0xff000000.toInt(), hsv)
            return ColorDraft(hsv[0], hsv[1], hsv[2], color.name)
        }
    }
}

@Composable
internal fun ColorEditor(state: CategoryForm, model: CategoriesModel) {
    val picker = checkNotNull(state.picker)
    fun update(value: ColorDraft) = model.change(state.copy(picker = value))
    val current by rememberUpdatedState(picker)
    Preview(state, picker.rgb ?: state.color)
    Canvas(Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(14.dp)).testTag("gradient")
        .semantics { contentDescription = "Насыщенность и яркость" }
        .pointerInput(Unit) {
            awaitEachGesture {
                var point = awaitFirstDown()
                do {
                    point.consume()
                    update(current.adjust(s = (point.position.x / size.width).coerceIn(0f, 1f),
                        v = (1 - point.position.y / size.height).coerceIn(0f, 1f)))
                    point = awaitPointerEvent().changes.first()
                } while (point.pressed)
            }
        }) {
        drawRect(Brush.horizontalGradient(listOf(Color.White, Color.hsv(picker.hue, 1f, 1f))))
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
        val point = Offset(size.width * picker.saturation, size.height * (1 - picker.brightness))
        drawCircle(Color.Black, 9.dp.toPx(), point, style = Stroke(3.dp.toPx()))
        drawCircle(Color.White, 9.dp.toPx(), point, style = Stroke(2.dp.toPx()))
    }
    Box(contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp).height(14.dp)
            .background(Brush.horizontalGradient((0..6).map { Color.hsv(it * 60f, 1f, 1f) }), RoundedCornerShape(8.dp)))
        Slider(picker.hue, { update(picker.adjust(h = it)) },
            Modifier.testTag("hue").semantics { contentDescription = "Оттенок" },
            enabled = !state.busy, valueRange = 0f..360f,
            colors = SliderDefaults.colors(activeTrackColor = Color.Transparent, inactiveTrackColor = Color.Transparent))
    }
    OutlinedTextField(picker.hex, { update(picker.type(it)) }, Modifier.fillMaxWidth().testTag("hex"),
        enabled = !state.busy, singleLine = true, label = { Text("HEX") }, isError = picker.rgb == null)
    if (picker.rgb == null) Text("Введите цвет в формате #RRGGBB", color = MaterialTheme.colorScheme.error)
    Button(model::saveColor, Modifier.fillMaxWidth(), enabled = !state.busy && picker.rgb != null) {
        Text("Сохранить цвет")
    }
}
