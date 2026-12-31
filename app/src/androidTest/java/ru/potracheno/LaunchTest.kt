package ru.potracheno

import android.content.pm.ActivityInfo
import android.content.res.Configuration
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
    @get:Rule val scenario = org.junit.rules.TestName()
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun plus() = ui.onNodeWithContentDescription("Добавить").performClick()
    private fun visible(text: String) = ui.onNodeWithText(text).assertIsDisplayed()
    private fun close() = ui.onNodeWithContentDescription("Закрыть").performClick()
    private fun tab(title: String) = ui.onNodeWithText(title).performClick()

    private fun step(name: String, action: () -> Unit) {
        try {
            action()
        } catch (e: Throwable) {
            throw AssertionError("Сценарий «${scenario.methodName.replace('_', ' ')}». Ожидалось $name. Получено ${e.message}", e)
        }
    }

    private fun rotate(request: Int, orientation: Int) {
        ui.activityRule.scenario.onActivity { it.requestedOrientation = request }
        ui.waitUntil(10000) {
            var rotated = false
            ui.activityRule.scenario.onActivity { rotated = it.resources.configuration.orientation == orientation }
            rotated && ui.onAllNodesWithText("Вся история").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun Поворот_сохраняет_период() {
        step("Дано открыт журнал") {
            ui.waitUntil(5000) { ui.onAllNodesWithContentDescription("Потрачено").fetchSemanticsNodes().isEmpty() }
        }
        step("Когда я выбираю всю историю и поворачиваю экран") {
            tab("Аналитика")
            tab("Всё время")
            rotate(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, Configuration.ORIENTATION_LANDSCAPE)
        }
        step("Тогда в обеих ориентациях видна вся история") {
            visible("Вся история")
            rotate(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, Configuration.ORIENTATION_PORTRAIT)
            visible("Вся история")
        }
    }

    @Test fun Два_раздела_и_кнопка_добавления() {
        step("Дано приложение открывает текущий месяц") {
            ui.waitUntil(5000) { ui.onAllNodesWithContentDescription("Потрачено").fetchSemanticsNodes().isEmpty() }
            val format = DateTimeFormatter.ofPattern("LLLL uuuu", Locale.forLanguageTag("ru"))
            visible(YearMonth.now().format(format).replaceFirstChar { it.uppercase() })
            visible("Расходы")
            visible("Аналитика")
        }
        step("Когда нажата кнопка добавления") { plus() }
        step("Тогда открыта форма расхода") {
            visible("Новый расход")
            close()
        }
        step("Когда открыта аналитика") { tab("Аналитика") }
        step("Тогда кнопки нет до возврата в расходы") {
            ui.onNodeWithContentDescription("Добавить").assertDoesNotExist()
            visible("Расходы")
            tab("Расходы")
            ui.onNodeWithContentDescription("Добавить").assertIsDisplayed()
        }
    }
}
