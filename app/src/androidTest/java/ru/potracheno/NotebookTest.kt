package ru.potracheno

import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import androidx.compose.ui.semantics.SemanticsActions
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TestName
import org.junit.runner.RunWith
import ru.potracheno.adapter.`in`.*
import ru.potracheno.adapter.out.*
import ru.potracheno.expenses.application.*
import ru.potracheno.tags.application.*
import ru.potracheno.tags.domain.*
import java.time.*
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class NotebookTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val scenario = TestName()
    private val file = "ui-${UUID.randomUUID()}.db"
    private val july = LocalDate.of(2025, 7, 3)
    private var zone = ZoneOffset.UTC
    private var clock = Clock.fixed(july.atStartOfDay().toInstant(zone), zone)
    private lateinit var db: JournalDatabase
    private lateinit var expenses: Expenses
    private lateinit var tags: ManageTags
    private lateinit var model: JournalModel
    private lateinit var directory: TagsModel
    private fun clearModels() {
        if (::model.isInitialized) model.viewModelScope.cancel()
        if (::directory.isInitialized) directory.viewModelScope.cancel()
    }
    private var generation by mutableIntStateOf(0)
    private var night by mutableStateOf(false)

    @Before fun prepare() {
        db = Room.databaseBuilder(ui.activity, JournalDatabase::class.java, file).build()
        services()
    }

    private fun services() {
        expenses = ManageExpenses(RoomExpenses(db), clock) { zone }
        tags = ManageTags(RoomTags(db), clock)
    }

    @After fun finish() {
        ui.runOnIdle { clearModels() }
        db.close()
        ui.activity.deleteDatabase(file)
    }

    private fun step(name: String, expected: String, action: () -> Unit) {
        try {
            action()
        } catch (e: Throwable) {
            throw AssertionError("Сценарий «${scenario.methodName.replace('_', ' ')}». $name. Ожидалось $expected. Получено ${e.message}", e)
        }
    }

    private fun Дано(expected: String, setup: suspend () -> Unit = {}) = step("Дано", expected) {
        runBlocking { setup() }
        ui.setContent {
            key(generation) {
                model = remember { JournalModel(expenses) }
                directory = remember { TagsModel(tags) }
                val config = android.content.res.Configuration(androidx.compose.ui.platform.LocalConfiguration.current)
                config.uiMode = (config.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK.inv()) or
                    if (night) android.content.res.Configuration.UI_MODE_NIGHT_YES else android.content.res.Configuration.UI_MODE_NIGHT_NO
                CompositionLocalProvider(androidx.compose.ui.platform.LocalConfiguration provides config) {
                    Notebook(model, directory)
                }
            }
        }
        waitFor(hasTestTag("month-total"))
    }

    private fun Когда(expected: String, action: () -> Unit) = step("Когда", expected, action)
    private fun Тогда(expected: String, action: () -> Unit) = step("Тогда", expected, action)

    private fun today(date: LocalDate) {
        clock = Clock.fixed(date.atStartOfDay().toInstant(zone), zone)
        services()
    }

    private suspend fun tag(name: String, color: TagColor = TagColor.GREEN) = tags.save(null, name, color).id
    private suspend fun buy(name: String, amount: String, date: LocalDate = july, ids: Set<TagId> = emptySet()) =
        expenses.save(Draft(date, amount, name, ids))

    private fun restart() {
        ui.runOnIdle {
            clearModels()
            db.close()
            prepare()
            generation++
        }
        waitFor(hasTestTag("month-total"))
    }

    private fun waitFor(matcher: SemanticsMatcher, count: Int? = null) {
        ui.waitUntil(10000) {
            val size = ui.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().size
            if (count == null) size > 0 else size == count
        }
    }

    private fun see(text: String, count: Int = 1) = waitFor(hasText(text), count)
    private fun absent(text: String) = see(text, 0)
    private fun amount(text: String) = waitFor(hasTestTag("month-total") and hasText("$text ₽"))
    private fun day(date: String, text: String) = waitFor(hasTestTag("day-$date") and hasText("$text ₽"))
    private fun click(text: String) {
        waitFor(hasText(text))
        val node = ui.onNodeWithText(text)
        if (ui.onAllNodes(hasText(text) and hasAnyAncestor(hasScrollAction())).fetchSemanticsNodes().isNotEmpty())
            node.performScrollTo()
        node.performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun icon(text: String) {
        ui.onNodeWithContentDescription(text).performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun input(field: String, text: String) {
        waitFor(hasTestTag(field))
        ui.onNodeWithTag(field).performScrollTo().performTextReplacement(text)
    }

    private fun newExpense(name: String, sum: String) {
        icon("Добавить")
        input("amount", sum)
        input("name", name)
    }

    private fun save() {
        click("Добавить")
        waitFor(hasTestTag("amount"), 0)
    }

    private fun deleteExpense(name: String) {
        click(name)
        click("Удалить расход")
        click("Удалить")
        waitFor(hasTestTag("amount"), 0)
    }

    @Test fun Пустой_месяц() {
        Дано("в июне нет покупок") { today(july.minusMonths(1)) }
        Когда("открыт июнь") { see("Июнь 2025") }
        Тогда("нулевой итог и предложение добавить расход") {
            amount("0")
            see("Добавьте первый расход")
        }
    }

    @Test fun Стрелки_на_границе_года() {
        Дано("декабрь 2025 года") { today(LocalDate.of(2025, 12, 31)) }
        Когда("нажата стрелка вперёд") { icon("Следующий месяц") }
        Тогда("январь 2026 года, затем возврат в декабрь") {
            see("Январь 2026")
            icon("Предыдущий месяц")
            see("Декабрь 2025")
        }
    }

    @Test fun Быстрый_выбор_месяца() {
        Дано("март 2026 года") { today(LocalDate.of(2026, 3, 10)) }
        Когда("выбран июль прошлого года") {
            click("Март 2026")
            icon("Предыдущий год")
            ui.onNodeWithTag("month-7").performSemanticsAction(SemanticsActions.OnClick)
        }
        Тогда("открыт июль 2025 года, доступен возврат") {
            click("Июль 2025")
            click("Текущий месяц")
            see("Март 2026")
        }
    }

    @Test fun Итоги_с_несколькими_тегами() {
        Дано("три покупки июля и одна августа") {
            buy("Чай", "120,50", july.minusDays(1), setOf(tag("Дом"), tag("Еда")))
            buy("Вода", "80", july.minusDays(1))
            buy("Хлеб", "50", july.plusDays(1))
            buy("Сок", "10", july.plusMonths(1))
        }
        Когда("открыт июль") { see("Июль 2025") }
        Тогда("4 июля выше 2 июля, итог 250,50") {
            amount("250,50")
            day("2025-07-04", "50")
            day("2025-07-02", "200,50")
            assertTrue(position("4 июля").top < position("2 июля").top)
            absent("Сок")
        }
    }

    private fun position(text: String) = ui.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    @Test fun Прокрутка_длинного_списка_тегов() {
        Дано("длинная лента и журнал") {
            repeat(30) { buy("Товар $it", "20") }
            buy("Чай", "45", ids = (1..9).map { tag("Метка $it") }.toSet())
        }
        val sum = position("45 ₽")
        val title = position("Чай")
        Когда("горизонтальный жест по тегам") {
            val ribbon = ui.onNodeWithTag("ribbon-Чай", true)
            ribbon.performTouchInput { swipeLeft() }
            ui.waitForIdle()
            repeat(15) { ribbon.performTouchInput { swipeLeft() }; ui.waitForIdle() }
        }
        Тогда("виден последний тег, сумма и название неподвижны, журнал прокручивается") {
            ui.onNodeWithText("Метка 9", useUnmergedTree = true).assertIsDisplayed()
            assertEquals(sum, position("45 ₽"))
            assertEquals(title, position("Чай"))
            ui.onNodeWithTag("journal").performTouchInput { swipeUp() }
            ui.waitForIdle()
            ui.onNodeWithText("Чай").assertIsNotDisplayed()
        }
    }

    @Test fun Покупка_в_целых_рублях() {
        Дано("3 июля, пустой журнал")
        Когда("сохранена Книга без копеек и тегов") { newExpense("Книга", "391"); save() }
        Тогда("одна покупка на 391 рубль") {
            amount("391")
            day("2025-07-03", "391")
            see("Книга")
            see("391 ₽", 3)
        }
    }

    private fun enterAmountWithCommaButton() {
        icon("Добавить")
        waitFor(hasTestTag("amount"))
        val amount = ui.onNodeWithTag("amount")
        amount.performTextInput("4")
        amount.performTextInput("2")
        click(",")
        amount.performTextInput("5")
    }

    @Test fun Копейки_после_кнопки_запятой() {
        Дано("открыт июль")
        Когда("после 42 нажата кнопка запятой и введена цифра 5") {
            enterAmountWithCommaButton()
        }
        Тогда("в поле 42,5 и в журнале 42,50 ₽") {
            ui.onNodeWithTag("amount").assertTextContains("42,5")
            input("name", "Билет")
            save()
            amount("42,50")
            day("2025-07-03", "42,50")
        }
    }

    @Test fun Покупка_с_копейками() {
        Дано("открыт июль")
        Когда("сохранены суммы с запятой и точкой") {
            newExpense("Книга", "1250,5")
            save()
            newExpense("Атлас", "1250.50")
            save()
        }
        Тогда("две точные суммы") { amount("2 501"); see("1 250,50 ₽", 2) }
    }

    @Test fun Ошибка_ввода() {
        Дано("пустая форма")
        Когда("введены неверные суммы и пустое название") {
            newExpense(" ", "1")
            click("Добавить")
            see("Введите название")
            input("name", "Чай")
            for (sum in listOf("", "0", "-1", "1,005", "1.2.3")) {
                input("amount", sum)
                click("Добавить")
                see("Введите сумму больше нуля, до двух знаков после запятой")
                ui.onNodeWithTag("name").assertTextContains("Чай")
            }
        }
        Тогда("журнал пуст") { icon("Закрыть"); amount("0") }
    }

    @Test fun Отмена_правки() {
        Дано("Книга за 391 рубль") { buy("Книга", "391") }
        Когда("изменена сумма и закрыта форма") {
            click("Книга")
            input("amount", "500")
            icon("Закрыть")
        }
        Тогда("сохранена исходная сумма") { amount("391"); see("391 ₽", 3) }
    }

    @Test fun Перенос_между_годами() {
        val date = LocalDate.of(2025, 12, 31)
        Дано("расходы декабря и января") {
            today(date)
            buy("Чай", "100", date)
            buy("Сок", "20", date.plusDays(1))
        }
        Когда("покупка перенесена с изменением суммы") {
            click("Чай")
            input("date", "01.01.2026")
            input("amount", "90,50")
            click("Сохранить")
        }
        Тогда("декабрь пуст, в январе 110,50") {
            amount("0")
            icon("Следующий месяц")
            amount("110,50")
            day("2026-01-01", "110,50")
        }
    }

    @Test fun Пересчёт_после_удаления() {
        Дано("две покупки за день") { buy("Чай", "45"); buy("Кофе", "55") }
        Когда("удалён Чай") { deleteExpense("Чай") }
        Тогда("за день и месяц 55") { amount("55"); day("2025-07-03", "55") }
    }

    @Test fun Отмена_и_подтверждение_удаления() {
        Дано("покупка с тегом") { buy("Книга", "391", ids = setOf(tag("Дом"))) }
        Когда("удаление отменено") {
            click("Книга")
            click("Удалить расход")
            click("Отмена")
            icon("Закрыть")
        }
        Тогда("покупка остаётся до подтверждения, тег сохранён") {
            amount("391")
            deleteExpense("Книга")
            amount("0")
            click("Теги")
            see("Дом")
        }
    }

    @Test fun Смена_часового_пояса_на_границе_месяца() {
        Дано("1 августа в 00:30 по UTC+03") {
            zone = ZoneOffset.ofHours(3)
            clock = Clock.fixed(Instant.parse("2025-07-31T21:30:00Z"), zone)
            services()
        }
        Когда("сохранена покупка и выбрана зона UTC") {
            newExpense("Сок", "150")
            save()
            zone = ZoneOffset.UTC
            icon("Предыдущий месяц")
        }
        Тогда("июль пуст, 1 августа и весь август по 150") {
            amount("0")
            icon("Следующий месяц")
            day("2025-08-01", "150")
            amount("150")
        }
    }

    private fun swipeFormDown(title: String) {
        ui.onNodeWithText(title).assertIsDisplayed().performTouchInput {
            swipe(center, center + androidx.compose.ui.geometry.Offset(0f, 340.dp.toPx()), 200)
        }
        ui.waitForIdle()
    }

    private fun checkEditableDraft() {
        ui.onNodeWithText("Новый расход").assertIsDisplayed()
        ui.onNodeWithTag("amount").assertIsDisplayed().assertIsEnabled().assertTextContains("75")
        ui.onNodeWithTag("name").assertIsDisplayed().assertIsEnabled().assertTextContains("Чай")
        input("amount", "80")
        input("name", "Зелёный чай")
        save()
        see("Зелёный чай")
        amount("80")
    }

    @Test fun Смахивание_формы_тега_возвращает_видимый_черновик() {
        Дано("пустой журнал")
        Когда("из черновика Чай на 75 ₽ открыта и смахнута вниз форма тега") {
            newExpense("Чай", "75")
            click("+ Тег")
            swipeFormDown("Новый тег")
            waitFor(hasTestTag("tag-name"), 0)
        }
        Тогда("черновик виден, оба поля можно изменить и сохранить") { checkEditableDraft() }
    }

    @Test fun Смахивание_при_отказе_записи_сохраняет_доступ_к_черновику() {
        val started = CompletableDeferred<Unit>()
        val reject = CompletableDeferred<Unit>()
        Дано("первая запись ожидает ответа хранилища") {
            val real = expenses
            expenses = object : Expenses by real {
                override suspend fun save(draft: Draft) {
                    if (started.complete(Unit)) {
                        reject.await()
                        error("Отказ записи")
                    }
                    real.save(draft)
                }
            }
        }
        Когда("во время записи форму смахнули вниз, затем хранилище отказало") {
            newExpense("Чай", "75")
            click("Добавить")
            ui.waitUntil(5000) { started.isCompleted }
            ui.onNodeWithTag("amount").assertIsNotEnabled()
            swipeFormDown("Новый расход")
            reject.complete(Unit)
        }
        Тогда("видны ошибка и исходный черновик, повторная запись выполняется после правки") {
            see("Не удалось записать. Повторите попытку")
            ui.onNodeWithText("Не удалось записать. Повторите попытку").assertIsDisplayed()
            amount("0")
            checkEditableDraft()
        }
    }

    @Test fun Создание_тега_на_лету() {
        Дано("пустой справочник")
        Когда("в форме покупки создан зелёный тег") {
            newExpense("Чай", "75")
            click("+ Тег")
            input("tag-name", "Еда")
            icon("Зелёный")
            click("Добавить")
        }
        Тогда("черновик сохранён, тег выбран и остаётся после отмены") {
            waitFor(hasTestTag("amount"))
            ui.onNodeWithTag("amount").assertTextContains("75")
            ui.onNodeWithTag("name").assertTextContains("Чай")
            waitFor(hasText("Еда"))
            ui.onNodeWithText("Еда").assertIsSelected()
            icon("Закрыть")
            click("Теги")
            see("Еда")
        }
    }

    @Test fun Назначение_нескольких_тегов() {
        Дано("теги Дом и Еда") { tag("Дом"); tag("Еда") }
        Когда("оба выбраны у покупки") {
            newExpense("Хлеб", "55")
            click("Дом")
            click("Еда")
            save()
        }
        Тогда("оба видны, снятие одного сохраняет справочник") {
            see("Дом")
            see("Еда")
            click("Хлеб")
            formClick("Дом")
            click("Сохранить")
            waitFor(hasTestTag("amount"), 0)
            absent("Дом")
            see("Еда")
            click("Теги")
            see("Дом")
        }
    }

    private fun formClick(text: String) {
        waitFor(hasTestTag("amount"))
        ui.onNode(hasText(text) and isSelectable()).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
    }

    @Test fun Исправление_покупки() {
        Дано("Книга без тегов") { tag("Дом"); buy("Книга", "391") }
        Когда("изменены все поля") {
            click("Книга")
            input("name", "Атлас")
            input("amount", "390,25")
            input("date", "02.07.2025")
            formClick("Дом")
            click("Сохранить")
        }
        Тогда("только исправленная запись") {
            amount("390,25")
            day("2025-07-02", "390,25")
            absent("Книга")
            see("Атлас")
            see("Дом")
        }
    }

    @Test fun Дубликат_другого_цвета() {
        Дано("Еда и Дом") { tag("Еда"); tag("Дом") }
        Когда("создаётся красный дубликат и переименовывается Дом") {
            click("Теги")
            icon("Добавить")
            input("tag-name", " еДА ")
            icon("Красный")
            click("Добавить")
            see("Название уже занято")
            icon("Закрыть")
            click("Дом")
            input("tag-name", " еДА ")
            click("Сохранить")
            see("Название уже занято")
            icon("Закрыть")
        }
        Тогда("оба исходных тега доступны") {
            see("Еда")
            see("Дом")
            click("Расходы")
            newExpense("Хлеб", "55")
            formClick("Еда")
        }
    }

    @Test fun Пустой_тег() {
        Дано("справочник пуст")
        Когда("введены пробелы") {
            click("Теги")
            icon("Добавить")
            input("tag-name", "   ")
            click("Добавить")
        }
        Тогда("ошибка названия, справочник пуст") {
            see("Введите название")
            icon("Закрыть")
            see("Создайте первый тег")
        }
    }

    @Test fun Удаление_используемого_тега() {
        Дано("две покупки с Дом, одна с Еда") {
            val home = tag("Дом")
            buy("Чай", "30", ids = setOf(home, tag("Еда")))
            buy("Сок", "70", ids = setOf(home))
        }
        Когда("запрошено удаление") {
            click("Теги")
            click("Дом")
            click("Удалить тег")
        }
        Тогда("две связи, отмена сохраняет их, удаление сохраняет итог") {
            see("Связанных расходов: 2. Расходы сохранятся.")
            click("Отмена")
            icon("Закрыть")
            click("Расходы")
            see("Дом", 2)
            click("Теги")
            click("Дом")
            click("Удалить тег")
            click("Удалить")
            waitFor(hasTestTag("tag-name"), 0)
            click("Расходы")
            see("Еда")
            absent("Дом")
            see("Сок")
            see("Чай")
            amount("100")
        }
    }

    private fun suggestion(text: String, count: Int = 1) =
        waitFor(hasText(text) and hasAnyAncestor(hasTestTag("suggestions")), count)

    private fun choose(text: String) {
        suggestion(text)
        ui.onNode(hasText(text) and hasAnyAncestor(hasTestTag("suggestions"))).performSemanticsAction(SemanticsActions.OnClick)
    }

    @Test fun Повторяющиеся_названия() {
        Дано("Лавка в июне, две 1 июля, Лавка книг") {
            buy("Лавка", "1", july.minusMonths(1), setOf(tag("Дом")))
            buy("Лавка", "2", july.minusDays(2))
            buy("Лавка", "3", july.minusDays(2), setOf(tag("Еда")))
            buy("Лавка книг", "4")
        }
        Когда("введено лав") { newExpense("лав", "1") }
        Тогда("два названия без повторов и последний тег") {
            suggestion("Лавка")
            suggestion("Лавка книг")
            suggestion("Еда")
            suggestion("Дом", 0)
        }
    }

    @Test fun Подсказка_после_удаления() {
        Дано("две покупки Чай") {
            buy("Чай", "1", july.minusMonths(1), setOf(tag("Дом")))
            buy("Чай", "2", ids = setOf(tag("Еда")))
        }
        Когда("удалена последняя покупка и введено Ча") {
            deleteExpense("Чай")
            newExpense("Ча", "10")
        }
        Тогда("подсказка с тегом оставшейся покупки") {
            suggestion("Чай")
            suggestion("Дом")
            suggestion("Еда", 0)
        }
    }

    @Test fun Выбор_подсказки() {
        Дано("Кафе с тегом Обед") {
            today(july.minusMonths(1))
            buy("Кафе", "100", july.minusMonths(2), setOf(tag("Обед")))
        }
        Когда("выбрана подсказка для 210 рублей за 5 июня") {
            newExpense("Ка", "210")
            input("date", "05.06.2025")
            choose("Кафе")
        }
        Тогда("только имя и тег заменены, тег можно снять") {
            ui.onNodeWithTag("name").assertTextContains("Кафе")
            ui.onNodeWithTag("date").assertTextContains("05.06.2025")
            ui.onNodeWithTag("amount").assertTextContains("210")
            ui.onNodeWithText("Обед").assertIsSelected()
            formClick("Обед")
            save()
            day("2025-06-05", "210")
            absent("Обед")
        }
    }

    @Test fun Свободный_ввод() {
        Дано("Кафе с тегом Обед") { buy("Кафе", "1", july.minusMonths(1), setOf(tag("Обед"))) }
        Когда("ввод продолжен без выбора") {
            newExpense("Кафе", "120")
            suggestion("Обед")
            input("name", "Кафетерий")
            save()
        }
        Тогда("новая покупка без тега") { see("Кафетерий"); absent("Обед") }
    }

    @Test fun Изменение_цвета_и_названия() {
        Дано("синий Путь в двух покупках") {
            val ids = setOf(tag("Путь", TagColor.BLUE))
            buy("Билет", "1", ids = ids)
            buy("Билеты", "2", ids = ids)
        }
        Когда("выбран зелёный Транспорт") {
            click("Теги")
            click("Путь")
            input("tag-name", "Транспорт")
            icon("Зелёный")
            click("Сохранить")
            waitFor(hasTestTag("tag-name"), 0)
            click("Расходы")
        }
        Тогда("обе строки и подсказки обновились") {
            waitFor(hasTestTag("label-GREEN-false") and hasText("Транспорт"), 2)
            absent("Путь")
            newExpense("Бил", "3")
            suggestion("Транспорт", 2)
            suggestion("Путь", 0)
        }
    }

    @Test fun Повторное_использование_имени_тега() {
        Дано("Дом у Лампы") { buy("Лампа", "10", ids = setOf(tag("Дом"))) }
        Когда("Дом удалён и создан заново") {
            click("Теги")
            click("Дом")
            click("Удалить тег")
            click("Удалить")
            waitFor(hasTestTag("tag-name"), 0)
            icon("Добавить")
            input("tag-name", "Дом")
            click("Добавить")
            waitFor(hasTestTag("tag-name"), 0)
        }
        Тогда("один новый тег без старых связей") {
            see("Дом")
            click("Расходы")
            see("Лампа")
            absent("Дом")
            newExpense("Лам", "1")
            suggestion("Лампа")
            suggestion("Дом", 0)
        }
    }

    @Test fun Удалённый_расход_после_перезапуска() {
        Дано("в июле только Билет с Метро, в июне Бильярд") {
            buy("Билет", "90", ids = setOf(tag("Метро")))
            buy("Бильярд", "120", july.minusMonths(1))
        }
        Когда("расход удалён, БД и экран открыты заново") {
            deleteExpense("Билет")
            amount("0")
            restart()
        }
        Тогда("июль пуст, в подсказках только Бильярд, тег доступен") {
            amount("0")
            newExpense("Бил", "90")
            suggestion("Бильярд")
            suggestion("Билет", 0)
            formClick("Метро")
        }
    }

    @Test fun Смена_темы() {
        Дано("зелёная Еда в светлой теме") {
            buy("Чай", "30", ids = setOf(tag("Еда")))
        }
        Когда("включена тёмная тема") {
            waitFor(hasTestTag("label-GREEN-false"))
            ui.runOnIdle { night = true }
        }
        Тогда("обе темы сохраняют зелёный цвет и данные") {
            waitFor(hasTestTag("label-GREEN-true"))
            amount("30")
            click("Чай")
            waitFor(hasTestTag("label-GREEN-true"), 2)
            icon("Закрыть")
            ui.runOnIdle { night = false }
            waitFor(hasTestTag("label-GREEN-false"))
            amount("30")
        }
    }

    @Test fun Повторная_покупка_и_перенос_в_светлой_теме() = repeatAndMove(false)
    @Test fun Повторная_покупка_и_перенос_в_тёмной_теме() = repeatAndMove(true)

    private fun repeatAndMove(dark: Boolean) {
        Дано("пустой июль и тег Метро") {
            night = dark
            tag("Метро", TagColor.BLUE)
        }
        Когда("создан Билет и повторён по подсказке") {
            newExpense("Билет", "42,50")
            formClick("Метро")
            save()
            amount("42,50")
            newExpense("Бил", "100")
            choose("Билет")
            input("name", "Билет домой")
            save()
            amount("142,50")
        }
        Когда("повторная покупка исправлена задним числом") {
            click("Билет домой")
            input("date", "30.06.2025")
            input("amount", "80")
            click("Сохранить")
            amount("42,50")
            restart()
        }
        Тогда("в июле 42,50 и в июне 80, теги сохранены") {
            amount("42,50")
            day("2025-07-03", "42,50")
            waitFor(hasTestTag("label-BLUE-$dark"))
            icon("Предыдущий месяц")
            amount("80")
            day("2025-06-30", "80")
            see("Билет домой")
            waitFor(hasTestTag("label-BLUE-$dark"))
        }
    }

    @Test fun Перезапуск_без_сети() {
        Дано("локальная база без сетевых зависимостей") { tag("Метро", TagColor.BLUE) }
        Когда("Билет сохранён и локальная база открыта заново") {
            newExpense("Билет", "42,50")
            formClick("Метро")
            save()
            amount("42,50")
            restart()
        }
        Тогда("запись доступна для изменения") {
            amount("42,50")
            waitFor(hasTestTag("label-BLUE-false") and hasText("Метро"))
            click("Билет")
            input("amount", "45")
            click("Сохранить")
            amount("45")
        }
    }
}
