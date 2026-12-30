package ru.potracheno

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.potracheno.app.MainActivity
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class LaunchTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun plus() = ui.onNodeWithContentDescription("Добавить").performClick()
    private fun visible(text: String) = ui.onNodeWithText(text).assertIsDisplayed()
    private fun close() = ui.onNodeWithContentDescription("Закрыть").performClick()
    private fun categories() = ui.onNodeWithText("Категории").performClick()

    private fun step(name: String, action: () -> Unit) {
        try {
            action()
        } catch (e: Throwable) {
            throw AssertionError("Два раздела и кнопка добавления. Ожидалось $name. Получено ${e.message}", e)
        }
    }

    @Test fun Два_раздела_и_кнопка_добавления() {
        step("Дано приложение открывает текущий месяц") {
            ui.waitUntil(5000) { ui.onAllNodesWithContentDescription("Потрачено").fetchSemanticsNodes().isEmpty() }
            val format = DateTimeFormatter.ofPattern("LLLL uuuu", Locale.forLanguageTag("ru"))
            visible(YearMonth.now().format(format).replaceFirstChar { it.uppercase() })
            visible("Расходы")
            visible("Категории")
        }
        step("Когда нажата кнопка добавления") { plus() }
        step("Тогда открыта форма расхода") {
            visible("Новый расход")
            close()
        }
        step("Когда в Категориях нажата кнопка добавления") { categories(); plus() }
        step("Тогда открыта форма категории") { visible("Новая категория") }
    }
}
