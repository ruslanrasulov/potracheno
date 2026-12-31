package ru.potracheno

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.*
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import ru.potracheno.categories.application.ManageCategories
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TestName
import ru.potracheno.adapter.`in`.*
import ru.potracheno.adapter.out.*
import ru.potracheno.categories.domain.*
import ru.potracheno.expenses.application.*
import ru.potracheno.expenses.domain.*
import java.time.*

class TransferScreenTest : Documents, ActivityResultRegistryOwner {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val scenario = TestName()
    private lateinit var db: JournalDatabase
    private lateinit var journalModel: JournalModel
    private lateinit var categoriesModel: CategoriesModel
    private lateinit var analytics: AnalyticsViewModel
    private lateinit var model: TransferModel
    private val store get() = RoomTransfer(db)
    private val input = linkedMapOf<String, String>()
    private val output = linkedMapOf<String, String>()
    private var reject = ""
    private val folderButton = "Выбрать папку и экспортировать"
    private val jan = YearMonth.of(2025, 1)
    private val feb = jan.plusMonths(1)
    private val mar = jan.plusMonths(2)
    private val may = jan.plusMonths(4)
    private val dec = jan.minusMonths(1)
    private val clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC)
    private val expenses get() = ManageExpenses(RoomExpenses(db), clock) { ZoneOffset.UTC }

    override val activityResultRegistry = object : ActivityResultRegistry() {
        override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I,
            options: ActivityOptionsCompat?) {
            when (contract) {
                is ActivityResultContracts.OpenMultipleDocuments ->
                    dispatchResult(requestCode, this@TransferScreenTest.input.keys.map { Uri.parse(it) })
                is ActivityResultContracts.OpenDocumentTree -> dispatchResult(requestCode, Uri.parse("folder"))
                else -> error("Неожиданный системный запрос")
            }
        }
    }

    override suspend fun read(reference: String): CheckedFile {
        reading?.await()
        return MonthlyText.read(reference, input.getValue(reference).byteInputStream())
    }
    override fun filename(month: YearMonth) = MonthlyText.filename(month)
    override suspend fun contents(folder: String) = output.keys.associateWith { it }
    override suspend fun write(folder: String, data: MonthlyFile, existing: String?) {
        writing?.await()
        val name = filename(data.month)
        if (name == reject) throw SecurityException()
        assertEquals(name in output, existing != null)
        output[name] = MonthlyText.format(data)
    }

    private var reading: CompletableDeferred<Unit>? = null
    private var importing: CompletableDeferred<Unit>? = null
    private var writing: CompletableDeferred<Unit>? = null

    @Before fun init() {
        db = Room.inMemoryDatabaseBuilder(ui.activity, JournalDatabase::class.java).build()
        analytics = AnalyticsViewModel(ObserveSpending(RoomExpenses(db), RoomCategories(db)), expenses)
        journalModel = JournalModel(expenses).apply { select(YearMonth.of(2025, 7)) }
        categoriesModel = CategoriesModel(ManageCategories(RoomCategories(db), clock))
        val service = TransferExpenses(store, this, clock)
        model = TransferModel(object : Transfer by service {
            override suspend fun importFiles(plan: ImportPlan, confirmed: Boolean): List<Outcome> {
                importing?.await()
                return service.importFiles(plan, confirmed)
            }
        })
    }

    @After fun finish() {
        journalModel.viewModelScope.cancel()
        categoriesModel.viewModelScope.cancel()
        analytics.viewModelScope.cancel()
        model.viewModelScope.cancel()
        db.close()
    }

    private fun step(title: String, expected: String, action: suspend () -> Unit) {
        try {
            runBlocking { action() }
        } catch (e: Throwable) {
            throw AssertionError("Сценарий «${scenario.methodName.replace('_', ' ')}». $title. Ожидалось $expected. Получено ${e.message}", e)
        }
    }

    private fun Дано(expected: String, setup: suspend () -> Unit) = step("Дано", expected) {
        setup()
        ui.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides this@TransferScreenTest) {
                Notebook(journalModel, categoriesModel, model, analytics)
            }
        }
        openTransfer()
    }

    private fun openTransfer() {
        ui.onNodeWithContentDescription("Меню расходов").performClick()
        click("Импорт и экспорт")
        see("Выбрать файлы")
    }

    private fun returned(message: String? = null) {
        see("Июль 2025")
        see("Расходы")
        listOf("Архив", "Импорт и экспорт", "Готово").forEach { ui.onNodeWithText(it).assertDoesNotExist() }
        if (message != null) ui.onNodeWithText(message).assertIsDisplayed()
        else listOf("Импортирован", "Экспортирован").forEach {
            ui.onNodeWithText(it, substring = true).assertDoesNotExist()
        }
        assertEquals(TransferState(), model.state.value)
    }
    private fun Когда(expected: String, action: suspend () -> Unit) = step("Когда", expected, action)
    private fun Тогда(expected: String, action: suspend () -> Unit) = step("Тогда", expected, action)
    private fun click(text: String) {
        ui.onNodeWithText(text).performClick()
        ui.waitUntil(10000) { !model.state.value.busy }
        ui.waitForIdle()
    }
    private fun see(text: String) { ui.onNodeWithText(text, substring = true).assertExists() }
    private fun choose() = click("Выбрать файлы")
    private fun confirm() = click("Импортировать 1 файл")
    private fun export() = click("Экспорт")
    private suspend fun buy(month: YearMonth, value: String = "20", name: String = "Сок",
        tags: Set<CategoryId> = emptySet()) = expenses.save(Draft(month.atDay(1), value, name, tags))
    private suspend fun total(month: YearMonth) = expenses.journal(month).first().total.toInt()
    private suspend fun archive() = expenses.archive("", ArchiveFilters()).first().entries

    private fun start(text: String) = ui.onNodeWithText(text).performClick()
    private fun blocked(label: String) {
        see(label)
        ui.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertIsDisplayed()
        ui.onNodeWithContentDescription("Назад").assertIsNotEnabled()
        listOf("Импорт", "Экспорт").forEach { ui.onNodeWithText(it).assertIsNotEnabled() }
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        see(label)
    }

    private fun release(gate: CompletableDeferred<Unit>) {
        gate.complete(Unit)
        ui.waitUntil(10000) { !model.state.value.busy }
        ui.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertDoesNotExist()
        ui.onNodeWithContentDescription("Назад").assertIsEnabled()
    }

    @Test fun Проверка_и_импорт_с_индикатором() {
        Дано("два файла, во втором неверный итог") {
            input["a.txt"] = "Расходы/Январь 2025\n##1\nА: 20р"
            input["b.txt"] = "Расходы/Февраль 2025 (10р)\n##1\nБ: 30р"
            reading = CompletableDeferred()
            importing = CompletableDeferred()
        }
        Когда("выбираю файлы") { start("Выбрать файлы") }
        Тогда("до сводки экран заблокирован") {
            blocked("Проверяем файлы…")
            release(reading!!)
            see("Файлов — 2")
        }
        Когда("подтверждаю") { start("Импортировать 2 файла") }
        Тогда("до отчёта нельзя выйти или повторить запись") {
            blocked("Импортируем расходы…")
            ui.onNodeWithText("Импортировать 2 файла").assertDoesNotExist()
            release(importing!!)
            see("Готово")
        }
    }

    @Test fun Экспорт_с_индикатором() {
        Дано("существующий файл без права записи") {
            buy(jan)
            reject = filename(jan)
            output[reject] = "старый"
            writing = CompletableDeferred()
        }
        Когда("выбираю папку") { export(); click(folderButton) }
        Тогда("диалог доступен без индикатора") {
            ui.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertDoesNotExist()
            listOf("Заменить", "Отмена").forEach { ui.onNodeWithText(it).assertIsEnabled() }
        }
        Когда("подтверждаю") { start("Заменить") }
        Тогда("блокировка до сообщения об ошибке") {
            blocked("Экспортируем расходы…")
            ui.onNodeWithText(folderButton).assertDoesNotExist()
            release(writing!!)
            see("Нет доступа")
        }
    }

    @Test fun Автоматический_возврат_после_импорта() {
        Дано("открыт обмен из июля") {
            input["a.txt"] = "Расходы/Март 2025\n##1\nА: 20р"
            input["b.txt"] = "Расходы/Апрель 2025\n##1\nБ: 30р"
        }
        Когда("импортирую два месяца") { choose(); click("Импортировать 2 файла") }
        Тогда("июль и уведомление") { returned("Импортировано 2 файла") }
        Когда("открываю обмен повторно") { openTransfer() }
        Тогда("нет старого уведомления и отчёта") {
            ui.onNodeWithText("Импортировано", substring = true).assertDoesNotExist()
            ui.onNodeWithText("Готово").assertDoesNotExist()
            ui.onNodeWithContentDescription("Назад").performClick()
            returned()
        }
    }

    @Test fun Автоматический_возврат_после_экспорта() {
        Дано("расход за январь 2024") { buy(jan.minusYears(1)) }
        Когда("выгружаю один месяц") { export(); click(folderButton) }
        Тогда("июль и уведомление") { returned("Экспортирован 1 файл") }
    }

    @Test fun Возврат_из_отчёта_с_предупреждением() {
        Дано("неверный итог мая") { input["май.txt"] = "Расходы/Май 2025 (60р)\n##1\nА: 70р" }
        Когда("подтверждаю") { choose(); confirm() }
        Тогда("отчёт с пересчётом") {
            see("✓ май.txt"); see("⚠ Итоги пересчитаны"); see("60 ₽, рассчитано 70 ₽")
        }
        Когда("закрываю отчёт") { click("Готово") }
        Тогда("июль без уведомления") { returned() }
    }

    @Test fun Возврат_из_отчёта_с_ошибками() {
        Дано("неверный файл и корректный май") {
            input["bad.txt"] = "Расходы/Июнь 2025\n##31"
            input["may.txt"] = "Расходы/Май 2025\n##1\nА: 70р"
        }
        Когда("импортирую") { choose(); confirm() }
        Тогда("отчёт о пропуске") { see("bad.txt"); see("Неверная дата"); see("✓ may.txt") }
        Когда("закрываю отчёт") { click("Готово") }
        Тогда("июль без уведомления") { returned() }
    }

    @Test fun Старый_файл_без_итогов() {
        Дано("январь с повтором") {
            input["заметки.txt"] = " Расходы/Январь 2025 \n\n##01\n Чай: 10р\nЧай: 10р\nСок: 12.5 р\n##3\nВода: 7,50₽\nХлеб: 20 руб."
        }
        Когда("выбран файл без итогов") { choose(); see("✓ Готов"); confirm() }
        Тогда("пять расходов в порядке файла на 60 рублей") {
            returned("Импортирован 1 файл")
            val journal = expenses.journal(jan).first()
            assertEquals(6000, total(jan))
            assertEquals(listOf(2750, 3250), journal.days.map { it.total.toInt() })
            assertEquals(listOf("Чай", "Чай", "Сок"), journal.days.last().entries.map { it.name })
        }
    }

    @Test fun Расхождение_дня_и_месяца() {
        Дано("два неверных итога") { input["а.txt"] = "Расходы/Май 2025 (100р)\n##5\nА: 40р\nБ: 70р\n##5 (90р)" }
        Когда("проверяю") { choose() }
        Тогда("оба итога пересчитаны") {
            see("90 ₽, рассчитано 110 ₽"); see("100 ₽, рассчитано 110 ₽")
        }
        Когда("подтверждаю") { confirm() }
        Тогда("110 рублей") { assertEquals(11000, total(may)) }
    }

    @Test fun Ошибки_и_пустой_месяц() {
        Дано("неверная дата, сумма и пустой файл") {
            input["а.txt"] = "Расходы/Февраль 2025\n##29"
            input["б.txt"] = "Расходы/Март 2025\n##1\nА: 1р [Дом]\nСок: 1,005р"
            input["в.txt"] = "Расходы/Май 2025 (0р)"
        }
        Когда("проверяю пачку") { choose() }
        Тогда("ошибки с номерами, запись невозможна") {
            see("Строка 2 · Неверная дата"); see("Строка 4")
            ui.onNode(hasScrollToIndexAction()).performScrollToIndex(3)
            see("Файл не содержит расходов")
            ui.onNodeWithText("Импортировать 0 файлов").assertIsNotEnabled()
            assertTrue(store.activeKeys().isEmpty() && archive().isEmpty())
        }
    }

    @Test fun Незакрытая_метка_с_суммой_не_заменяет_месяц() {
        val october = YearMonth.of(2026, 10)
        Дано("в октябре есть расход, в пачке c.txt с незакрытой меткой и верный январь") {
            buy(october, "45", "Хлеб")
            input["c.txt"] = "Расходы/Октябрь 2026\n##1\nКнига: 90р [Дом: 1р"
            input["a.txt"] = "Расходы/Январь 2025\n##1\nЧай: 12р"
        }
        val previous = runBlocking { store.snapshot(october) }
        Когда("выбираю оба файла") { choose() }
        Тогда("c.txt пропущен из-за ошибки в строке 3, в архив ничего не попадёт") {
            see("c.txt"); see("✕ Пропущен"); see("Строка 3"); see("Перенести в архив — 0")
        }
        Когда("подтверждаю один пригодный файл") { confirm() }
        Тогда("январь импортирован, октябрь, архив и категории не изменились") {
            see("Импортировано — 1 · пропущено — 1")
            assertEquals(1200, total(jan))
            assertEquals(previous, store.snapshot(october))
            assertTrue(archive().isEmpty())
            assertTrue(store.activeKeys().isEmpty())
        }
    }

    @Test fun Нулевой_год_не_изменяет_журнал() {
        Дано("январь с покупкой и файл за нулевой год") {
            buy(jan, "35", "Хлеб")
            input["zero.txt"] = "Расходы/Январь 0000\n##1\nСок: 10р [Зима]"
        }
        Когда("выбираю файл") { choose() }
        Тогда("ошибка заголовка, импорт недоступен, данные сохранены") {
            see("zero.txt"); see("Строка 1 · Год вне диапазона журнала")
            ui.onNodeWithText("Импортировать 0 файлов").assertIsNotEnabled()
            assertEquals(mapOf(jan to 1), store.counts())
            assertEquals(3500, total(jan))
            assertTrue(store.activeKeys().isEmpty() && archive().isEmpty())
        }
    }

    @Test fun Границы_журнала_при_обмене() {
        val first = YearMonth.of(1, 1)
        val last = YearMonth.of(9999, 12)
        Дано("первая и последняя даты журнала") {
            input["first.txt"] = "Расходы/Январь 0001\n##01\nЧай: 12р"
            input["last.txt"] = "Расходы/Декабрь 9999\n##31\nСок: 10р"
        }
        Когда("импортирую оба файла и выгружаю") {
            choose(); click("Импортировать 2 файла"); openTransfer(); export(); click(folderButton)
        }
        Тогда("сохранены оба месяца с четырёхзначным годом") {
            returned("Экспортировано 2 файла")
            assertEquals(setOf("0001-01 Январь.txt", "9999-12 Декабрь.txt"), output.keys)
        }
        Когда("повторно читаю выгрузку") {
            input.clear(); input.putAll(output)
            openTransfer(); choose(); click("Импортировать 2 файла")
        }
        Тогда("даты и суммы не изменились") {
            returned("Импортировано 2 файла")
            assertEquals(first.atDay(1), store.snapshot(first).items.single().expense.expenseDate)
            assertEquals(last.atDay(31), store.snapshot(last).items.single().expense.expenseDate)
            assertEquals(1200, total(first)); assertEquals(1000, total(last))
        }
    }

    @Test fun Конфликт_месяцев_в_пачке() {
        Дано("два января 2025 и январь 2026") {
            input["а.txt"] = "Расходы/Январь 2025\n##1\nА: 20р"
            input["б.txt"] = input.getValue("а.txt")
            input["в.txt"] = "Расходы/Январь 2026\n##1\nА: 60р"
        }
        Когда("выбираю пачку") { choose() }
        Тогда("оба дубля исключены") {
            ui.onAllNodesWithText("Совпадение месяца", substring = true).assertCountEquals(2)
        }
        Когда("импортирую один") { confirm() }
        Тогда("только 2026") { assertEquals(mapOf(jan.plusYears(1) to 1), store.counts()); assertEquals(6000, total(jan.plusYears(1))) }
    }

    @Test fun Отмена_до_замены() {
        Дано("март с соком") { buy(mar, "50"); input["а.txt"] = "Расходы/Март 2025\n##1\nКнига: 90р [Досуг]" }
        Когда("выхожу после сводки") {
            choose(); see("Файлов — 1"); see("Добавить расходов — 1\nНовых категорий — 1\nПеренести в архив — 1")
            ui.onNodeWithContentDescription("Назад").performClick()
        }
        Тогда("изменений нет") {
            assertEquals(5000, total(mar)); assertTrue(archive().isEmpty() && store.activeKeys().isEmpty())
            assertNull(model.state.value.preview)
        }
    }

    @Test fun Частичный_импорт_пачки() {
        Дано("четыре месяца и три файла") {
            listOf(jan, feb, mar).forEach { buy(it) }
            buy(mar.plusMonths(1), "30")
            input["а.txt"] = "Расходы/Январь 2025\n##1\nА: 50р"
            input["б.txt"] = "Расходы/Февраль 2025 (60р)\n##1\nБ: 70р"
            input["в.txt"] = "Расходы/Март 2025\n##1\nОшибка"
        }
        Когда("выбираю три файла") { choose() }
        Тогда("два приняты, один пропущен") {
            see("Добавить расходов — 2"); see("Перенести в архив — 2")
            see("✓ Готов"); see("⚠ Итоги пересчитаны"); see("✕ Пропущен")
        }
        Когда("импортирую") { click("Импортировать 2 файла") }
        Тогда("изменены январь и февраль") {
            see("Импортировано — 2 · пропущено — 1"); see("Строка 3"); see("60 ₽, рассчитано 70 ₽")
            assertEquals(listOf(5000, 7000, 2000, 3000), (0L..3L).map { total(jan.plusMonths(it)) })
            assertEquals(2, archive().size)
            archive().forEach { expenses.restore(it.expense.id) }
            assertEquals(7000, total(jan)); assertEquals(9000, total(feb))
        }
    }

    @Test fun Общая_категория_в_двух_файлах() {
        val food = Category(CategoryId(), "Еда", CategoryColor.GREEN, IconKey.LOCAL_CAFE)
        Дано("существует Еда") {
            RoomCategories(db).put(food, true)
            input["а.txt"] = "Расходы/Май 2025\n##1\nЧай: 30р [ еДА ] [Дом]"
            input["б.txt"] = "Расходы/Июнь 2025\n##1\nЛампа: 80р [дом]\nБилет: 10р"
        }
        Когда("одна новая категория") { choose(); see("Новых категорий — 1"); click("Импортировать 2 файла") }
        Тогда("оформление Еды сохранено, Дом общий") {
            val categories = RoomCategories(db).observe().first()
            assertTrue(food in categories)
            assertNull(categories.single { it.name == "Дом" }.icon)
            assertEquals(listOf("Дом", "Еда"), store.snapshot(may).items.single().tags)
            assertEquals(listOf(listOf("Дом"), emptyList()), store.snapshot(may.plusMonths(1)).items.map { it.tags })
            assertEquals(3000, total(may)); assertEquals(9000, total(may.plusMonths(1)))
        }
    }

    @Test fun Длинный_список_и_двойное_нажатие() {
        Дано("один верный файл и 150 ошибок") {
            repeat(150) { input["$it.txt"] = "ошибка" }
            input["а.txt"] = "Расходы/Май 2025\n##1\nЧай: 30р"
        }
        Когда("кнопка видна и подтверждение вызвано дважды") {
            choose()
            ui.onNodeWithText("Импортировать 1 файл").assertIsDisplayed()
            ui.runOnIdle { model.confirmImport(); model.confirmImport() }
            ui.waitUntil(10000) { !model.state.value.busy }
        }
        Тогда("одна замена") {
            see("Импортировано — 1 · пропущено — 150")
            assertEquals(3000, total(may)); assertTrue(archive().isEmpty())
        }
    }

    @Test fun Три_варианта_периода() {
        Дано("три активных месяца, февраль в архиве") {
            listOf(dec, jan, jan, feb, mar).forEach { buy(it) }
            expenses.delete(store.snapshot(feb).items.single().expense.id)
        }
        Когда("все расходы") { export() }
        Тогда("три файла") { see("Файлов — 3 · расходов — 4") }
        Когда("за год") { click("За год"); click("2025") }
        Тогда("три расхода") { see("Файлов — 2 · расходов — 3") }
        Когда("выборочно") {
            click("Выборочно")
            ui.onNodeWithText("Февраль").assertDoesNotExist()
            click("Март")
            ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Декабрь"))
            click("Декабрь")
            ui.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        }
        Тогда("два расхода") { see("Файлов — 2 · расходов — 2") }
    }

    @Test fun Повторное_чтение_выгрузки() {
        Дано("май с двумя покупками") {
            val tags = listOf("Еда", "Дом").map {
                val category = Category(CategoryId(), it, CategoryColor.GREEN)
                RoomCategories(db).put(category, true)
                category.id
            }
            buy(may, "15,50", tags = tags.toSet()); buy(may, "10", "Чай")
        }
        Когда("экспорт и импорт") {
            export(); click(folderButton); returned("Экспортирован 1 файл")
            input.putAll(output)
            openTransfer(); choose(); see("✓ Готов"); confirm()
        }
        Тогда("порядок, суммы, категории сохранены") {
            val items = store.snapshot(may).items
            assertEquals(listOf("Сок", "Чай"), items.map { it.expense.name })
            assertEquals(listOf("Дом", "Еда"), items.first().tags)
            assertEquals(2550, total(may))
            assertEquals("Расходы/Май 2025 (25,50р)\n\n##1\nСок: 15,50р [Дом] [Еда]\nЧай: 10р\n##1 (25,50р)\n",
                output["2025-05 Май.txt"])
        }
    }

    @Test fun Общая_замена_файлов() {
        val original = mapOf(filename(jan) to "1", filename(feb) to "2", "другой" to "3")
        Дано("два совпадения") {
            output.putAll(original)
            listOf(jan, feb, mar).forEach { buy(it) }
        }
        Когда("отменяю") { export(); click(folderButton); click("Отмена") }
        Тогда("папка без изменений") { assertEquals(original, output) }
        Когда("повторяю и подтверждаю") { click(folderButton); click("Заменить") }
        Тогда("три файла, посторонний сохранён") {
            returned("Экспортировано 3 файла")
            assertEquals("3", output["другой"])
            listOf(jan, feb, mar).forEach { assertTrue(output.getValue(filename(it)).contains("Сок: 20р")) }
        }
    }

    @Test fun Ошибка_записи_в_папку() {
        Дано("отказ второго файла") { buy(jan); buy(feb); reject = filename(feb) }
        Когда("выгружаю") { export(); click(folderButton) }
        Тогда("частичный результат с причиной") {
            see("Сохранено — 1 · ошибок — 1"); see("✓ ${filename(jan)}"); see("$reject\nНет доступа")
            assertEquals(mapOf(jan to 1, feb to 1), store.counts())
        }
        Когда("закрываю отчёт") { click("Готово") }
        Тогда("июль без уведомления") { returned() }
    }
}
