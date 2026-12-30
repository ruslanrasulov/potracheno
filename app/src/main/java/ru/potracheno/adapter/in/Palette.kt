package ru.potracheno.adapter.`in`

import androidx.compose.foundation.background
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import ru.potracheno.categories.domain.*
import ru.potracheno.categories.domain.CategoryColor.*

data class Ink(val background: Color, val text: Color)

fun Shade.ink(dark: Boolean): Ink {
    if (this is Rgb) {
        val background = Color(value or 0xff000000.toInt())
        return Ink(background, if (background.luminance() >= 0.179f) Color.Black else Color.White)
    }
    val (light, deep) = when (this as CategoryColor) {
        RED -> 0xffffdad6 to 0xff762621
        ORANGE -> 0xffffdbc2 to 0xff723711
        YELLOW -> 0xffffedaa to 0xff594900
        GREEN -> 0xffc5f4ce to 0xff17552f
        BLUE -> 0xffcce5ff to 0xff124776
        PURPLE -> 0xffebdcff to 0xff56327e
        PINK -> 0xffffd7ea to 0xff75274e
        CYAN -> 0xffb8f4ff to 0xff005160
        BROWN -> 0xffefdbce to 0xff573c30
        GRAY -> 0xffe1e4e6 to 0xff42474b
        TEAL -> 0xffb6f3e7 to 0xff00544b
        INDIGO -> 0xffdde0ff to 0xff343e83
    }
    return if (dark) Ink(Color(deep), Color(light)) else Ink(Color(light), Color(deep))
}

@Composable
fun Label(category: Category) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val ink = category.color.ink(dark)
    Row(Modifier.background(ink.background, RoundedCornerShape(8.dp))
        .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        SymbolIcon(category.icon, ink, Modifier.size(16.dp))
        Text(category.name, color = ink.text, maxLines = 1, style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.testTag("label-${category.color.name}-$dark"))
    }
}

@Composable
internal fun SymbolIcon(key: IconKey?, ink: Ink, modifier: Modifier) {
    key?.let {
        val symbol = symbols.getValue(it)
        Icon(painterResource(symbol.drawable), symbol.title, modifier, tint = ink.text)
    }
}

@Composable
internal fun Swatch(color: Shade, icon: IconKey?, modifier: Modifier = Modifier) {
    val ink = color.ink(MaterialTheme.colorScheme.background.luminance() < 0.5f)
    Box(modifier.size(44.dp).background(ink.background, RoundedCornerShape(12.dp)).testTag("swatch-${color.name}"),
        Alignment.Center) {
        SymbolIcon(icon, ink, Modifier.fillMaxSize(0.65f))
    }
}
