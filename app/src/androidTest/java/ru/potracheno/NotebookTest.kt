package ru.potracheno

import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.Box
import ru.potracheno.app.LaunchScene
import ru.potracheno.app.SceneTimer
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.flow.first
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import androidx.room.withTransaction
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
import ru.potracheno.expenses.domain.ExpenseId
import ru.potracheno.categories.application.*
import ru.potracheno.categories.domain.*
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
    private lateinit var categories: ManageCategories
    private lateinit var analytics: AnalyticsViewModel
    private lateinit var model: JournalModel
    private lateinit var transfer: TransferModel
    private lateinit var directory: CategoriesModel
    private fun clearModels() {
        if (::analytics.isInitialized) analytics.viewModelScope.cancel()
        if (::transfer.isInitialized) transfer.viewModelScope.cancel()
        if (::model.isInitialized) model.viewModelScope.cancel()
        if (::directory.isInitialized) directory.viewModelScope.cancel()
    }
    private var generation by mutableIntStateOf(0)
    private var haptics = 0
    private var inset by mutableIntStateOf(0)
    private var wide by mutableStateOf(false)
    private var showScene = false
    private var rotation by mutableIntStateOf(0)
    private var large by mutableStateOf(false)
    private val timer = SceneTimer { ui.mainClock.currentTime }
    private var night by mutableStateOf(false)

    @Before fun prepare() {
        db = Room.databaseBuilder(ui.activity, JournalDatabase::class.java, file).build()
        services()
    }

    private fun services() {
        expenses = ManageExpenses(RoomExpenses(db), clock) { zone }
        categories = ManageCategories(RoomCategories(db), clock)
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
                directory = remember { CategoriesModel(categories) }
                val config = android.content.res.Configuration(androidx.compose.ui.platform.LocalConfiguration.current)
                config.uiMode = (config.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK.inv()) or
                    if (night) android.content.res.Configuration.UI_MODE_NIGHT_YES else android.content.res.Configuration.UI_MODE_NIGHT_NO
                val platform = LocalHapticFeedback.current
                val feedback = remember(platform) {
                    object : HapticFeedback {
                        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                            if (hapticFeedbackType == HapticFeedbackType.LongPress) haptics++
                            platform.performHapticFeedback(hapticFeedbackType)
                        }
                    }
                }
                CompositionLocalProvider(androidx.compose.ui.platform.LocalConfiguration provides config,
                    LocalHapticFeedback provides feedback,
                    LocalDensity provides if (wide) Density(0.65f) else if (large) Density(LocalDensity.current.density, 1.4f) else LocalDensity.current) {
                    Box(Modifier.layout { measurable, constraints ->
                        val width = constraints.maxWidth - inset
                        val child = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                        layout(constraints.maxWidth, child.height) { child.place(0, 0) }
                    }) {
                        transfer = remember { TransferModel(TransferExpenses(RoomTransfer(db),
                            AndroidDocuments(ui.activity.contentResolver), clock)) }
                        analytics = remember { AnalyticsViewModel(ObserveSpending(RoomExpenses(db), RoomCategories(db)), expenses) }
                        Notebook(model, directory, transfer, analytics)
                        key(rotation) { LaunchScene(timer, showScene) }
                    }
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

    private suspend fun category(name: String, color: CategoryColor = CategoryColor.GREEN) = categories.save(null, name, color).id
    private suspend fun buy(name: String, amount: String, date: LocalDate = july, ids: Set<CategoryId> = emptySet()) =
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

    private val trash = hasContentDescription("Удалить расход")

    private fun swipe(name: String) {
        ui.onNodeWithText(name).performTouchInput { swipeLeft() }
        waitFor(trash, 1)
    }

    private fun deleteExpense(name: String) {
        swipe(name)
        icon("Удалить расход")
        absent(name)
    }

    private fun order(vararg names: String) {
        names.forEach { see(it) }
        ui.waitForIdle()
        // Дожидаемся публикации транзакции Room и окончания сдвига соседних строк.
        ui.waitUntil(5000) {
            names.map { position(it).top }.zipWithNext().all { (a, b) -> a < b }
        }
    }

    private fun drag(from: String, to: String, abort: Boolean = false) {
        val delta = position(to).center.y - position(from).center.y
        ui.onNodeWithText(from, useUnmergedTree = true).performTouchInput {
            down(center)
            advanceEventTime(700)
            repeat(10) { moveBy(Offset(0f, delta / 10), 30) }
            if (abort) cancel() else up()
        }
        ui.waitForIdle()
    }

    private fun scene() = ui.onNodeWithContentDescription("Потрачено")
    private fun startScene() {
        Дано("12 июля, локальная сцена и холодный запуск") {
            today(july.withDayOfMonth(12))
            showScene = true
        }
        ui.mainClock.autoAdvance = false
        scene().assertIsDisplayed()
    }

    @Test fun Автоматическое_открытие_журнала() {
        startScene()
        Когда("прошла часть времени и пересоздан слой при повороте") {
            ui.mainClock.advanceTimeBy(300)
            ui.runOnUiThread { rotation++ }
            ui.mainClock.advanceTimeBy(300)
        }
        Тогда("заставка заканчивается по исходному таймеру, виден июль") {
            scene().assertIsDisplayed()
            val remaining = timer.remaining()
            assertTrue(remaining in 1..900)
            ui.mainClock.advanceTimeBy(remaining + 48)
            ui.mainClock.autoAdvance = true
            scene().assertDoesNotExist()
            see("Июль 2025")
        }
    }

    @Test fun Пропуск_без_сквозного_нажатия() {
        startScene()
        Когда("через 300 мс касаюсь места кнопки добавления") {
            ui.mainClock.advanceTimeBy(300)
            val point = bounds("add").center
            scene().performTouchInput { click(point) }
            ui.mainClock.advanceTimeBy(48)
        }
        Тогда("сразу и через две секунды журнал без открытой формы") {
            scene().assertDoesNotExist()
            ui.onNodeWithTag("amount").assertDoesNotExist()
            ui.mainClock.advanceTimeBy(2000)
            ui.mainClock.autoAdvance = true
            scene().assertDoesNotExist()
            ui.onNodeWithTag("amount").assertDoesNotExist()
        }
    }

    @Test fun Возврат_в_приложение() {
        startScene()
        Когда("после пропуска открыт июнь, приложение свёрнуто и возвращено") {
            scene().performClick()
            ui.mainClock.autoAdvance = true
            icon("Предыдущий месяц")
            see("Июнь 2025")
            ui.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
            ui.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
            ui.runOnIdle { rotation++ }
        }
        Тогда("июнь доступен без заставки") {
            scene().assertDoesNotExist()
            see("Июнь 2025")
        }
    }

    private fun bounds(tag: String) = ui.onNodeWithTag(tag, true).fetchSemanticsNode().boundsInRoot

    private fun checkPanel() {
        val add = bounds("add")
        val bar = bounds("panel")
        assertEquals(bar.center.x, add.center.x, 1f)
        assertTrue(add.top < bar.top)
        assertTrue(position("Расходы").right < add.left)
        assertTrue(ui.onAllNodesWithText("Аналитика", true).fetchSemanticsNodes().last().boundsInRoot.left > add.right)
    }

    @Test fun Панель_в_двух_темах() {
        Дано("длинный журнал в светлой теме") { repeat(20) { buy("Товар $it", "10") } }
        Когда("прокручиваю журнал до конца") {
            ui.onNodeWithTag("journal").performScrollToIndex(20)
        }
        Тогда("последний расход выше плюса") {
            checkPanel()
            assertTrue(position("Товар 19").bottom <= bounds("add").top)
        }
        Когда("включена тёмная тема") { ui.runOnIdle { night = true } }
        Тогда("кнопка по центру и выше панели") { checkPanel() }
        Когда("открываю аналитику") { openAnalytics() }
        Тогда("обе вкладки без кнопки, в архиве панель скрыта") {
            ui.onNodeWithTag("add").assertDoesNotExist()
            ui.onNodeWithText("Расходы").assertIsDisplayed()
            click("Расходы")
            archive()
            ui.onNodeWithTag("panel").assertDoesNotExist()
            ui.onNodeWithTag("add").assertDoesNotExist()
        }
    }

    @Test fun Общая_граница_меток() {
        val lamp = "Настольная лампа для работы"
        Дано("чай и лампа с разными суммами") {
            buy("Чай", "50", july.withDayOfMonth(12), setOf(category("Еда")))
            buy(lamp, "12500", july.withDayOfMonth(11), setOf(category("Дом")))
            buy("Сейф", "123456789012", july.withDayOfMonth(11), setOf(category("Охрана")))
        }
        fun checkRows() {
            val first = bounds("ribbon-Чай")
            val second = bounds("ribbon-$lamp")
            assertEquals(first.left, second.left, 1f)
            assertEquals(first.top, position("Чай").top, 1f)
            assertEquals(second.top, position(lamp).top, 1f)
            assertTrue(position(lamp).height > position("Чай").height)
        }
        Когда("открыт июль") { see(lamp) }
        Тогда("метки по верху у общей границы, широкая сумма ниже") {
            checkRows()
            assertTrue(position("123 456 789 012 ₽").top >= position("Сейф").bottom)
        }
        Когда("окно уже и шрифт крупнее") { ui.runOnIdle { inset = 24; large = true } }
        Тогда("граница сохраняется") { checkRows() }
    }

    @Test fun Перестановка_строк_разной_высоты() {
        val name = "Продукты на выходные"
        Дано("Чай и длинное название") { buy("Чай", "50"); buy(name, "950") }
        Когда("вторая строка перенесена наверх и журнал открыт заново") {
            drag(name, "Чай")
            order(name, "Чай")
            restart()
        }
        Тогда("строки не перекрываются, итог прежний") {
            order(name, "Чай")
            assertTrue(position(name).bottom <= position("Чай").top)
            day("2025-07-03", "1 000")
        }
    }

    @Test fun Перестановка_и_перезапуск() {
        Дано("Чай и Хлеб за 2 июля") {
            today(july.minusDays(1))
            buy("Чай", "30", july.minusDays(1))
            buy("Хлеб", "50", july.minusDays(1))
        }
        Когда("добавлен Сок") { newExpense("Сок", "70"); save() }
        Тогда("Сок в конце дня, всего 150") { order("Чай", "Хлеб", "Сок"); day("2025-07-02", "150") }
        Когда("перетаскивание отменено") { drag("Сок", "Чай", true) }
        Тогда("порядок сохранён") { order("Чай", "Хлеб", "Сок") }
        Когда("Сок перемещён в начало, журнал открыт заново") {
            drag("Сок", "Чай")
            order("Сок", "Чай", "Хлеб")
            assertTrue(haptics >= 2)
            restart()
        }
        Тогда("Сок первый, итог прежний") { order("Сок", "Чай", "Хлеб"); day("2025-07-02", "150") }
    }

    private fun accessible(name: String, action: String) {
        val actions = ui.onNodeWithText(name).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        ui.runOnIdle { assertTrue(actions.single { it.label == action }.action()) }
        ui.waitForIdle()
    }

    @Test fun Действия_экранного_диктора() {
        Дано("две покупки") { buy("Чай", "30"); buy("Кофе", "80") }
        Когда("команда вверх") { accessible("Кофе", "Переместить вверх") }
        Тогда("Кофе первый") { order("Кофе", "Чай") }
        Когда("команда вниз") { accessible("Кофе", "Переместить вниз") }
        Тогда("Чай первый") { order("Чай", "Кофе") }
        Когда("открытие кнопок по очереди") {
            accessible("Чай", "Показать удаление")
            accessible("Кофе", "Показать удаление")
        }
        Тогда("одна кнопка удаляет только Кофе") {
            waitFor(trash, 1)
            icon("Удалить расход")
            amount("30")
            see("Чай")
        }
    }

    private enum class Pointer { MOUSE, TOUCH }

    @OptIn(ExperimentalTestApi::class)
    private fun Pointer.move(name: String, delta: Offset, hold: Boolean) {
        val row = ui.onNodeWithText(name)
        when (this) {
            Pointer.MOUSE -> row.performMouseInput {
                moveTo(center)
                press()
                if (hold) advanceEventTime(700)
                repeat(8) { moveBy(delta / 8f, 20) }
            }
            Pointer.TOUCH -> row.performTouchInput {
                down(center)
                if (hold) advanceEventTime(700)
                repeat(8) { moveBy(delta / 8f, 20) }
            }
        }
        ui.mainClock.advanceTimeBy(300)
    }

    @OptIn(ExperimentalTestApi::class)
    private fun Pointer.lift() {
        val list = ui.onNodeWithTag("journal")
        when (this) {
            Pointer.MOUSE -> list.performMouseInput { release() }
            Pointer.TOUCH -> list.performTouchInput { up() }
        }
    }

    private fun frames(count: Int, coordinate: () -> Float) = List(count) {
        ui.mainClock.advanceTimeByFrame()
        coordinate()
    }

    @Test fun Пересечение_строк_мышью() = crossingFrames(Pointer.MOUSE)
    @Test fun Пересечение_строк_касанием() = crossingFrames(Pointer.TOUCH)

    @OptIn(ExperimentalTestApi::class)
    private fun Pointer.cross(start: Offset, distance: Float): List<Float> {
        val list = ui.onNodeWithTag("journal")
        when (this) {
            Pointer.MOUSE -> list.performMouseInput { moveTo(start); press(); advanceEventTime(700) }
            Pointer.TOUCH -> list.performTouchInput { down(start); advanceEventTime(700) }
        }
        ui.mainClock.advanceTimeBy(700)
        val step = Offset(0f, distance / 12)
        val samples = mutableListOf<Float>()
        repeat(12) {
            when (this) {
                Pointer.MOUSE -> list.performMouseInput { moveBy(step, 20) }
                Pointer.TOUCH -> list.performTouchInput { moveBy(step, 20) }
            }
            samples.add(position("Билет").top)
            samples.addAll(frames(2) { position("Билет").top })
        }
        lift()
        return samples
    }

    private fun crossingFrames(pointer: Pointer) {
        Дано("Чай, Кофе и Билет в одном дне") {
            buy("Чай", "30"); buy("Кофе", "40")
            buy("Билет", "42,50", ids = setOf(category("Метро", CategoryColor.BLUE)))
        }
        val top = position("Чай").top
        val bottom = position("Билет").top
        repeat(6) { attempt ->
            val target = if (attempt % 2 == 0) top else bottom
            val start = position("Билет")
            val delta = target - start.top
            val origin = ui.onNodeWithTag("journal").fetchSemanticsNode().boundsInRoot.topLeft
            var ys = emptyList<Float>()
            Когда("медленно пересекаю две строки за 12 шагов, проход ${attempt + 1}") {
                ui.mainClock.autoAdvance = false
                try { ys = pointer.cross(start.center - origin, delta) }
                finally { ui.mainClock.autoAdvance = true }
            }
            Тогда("Билет следует за указателем без обратных скачков") {
                val direction = if (delta > 0) 1 else -1
                val path = listOf(start.top) + ys
                assertTrue("Координаты Y по кадрам $path", path.zipWithNext().all { (a, b) ->
                    (b - a) * direction in -1f..(kotlin.math.abs(delta) / 12 + 1f)
                })
                assertEquals(target, ys.last(), 1f)
                if (target == top) order("Билет", "Чай", "Кофе") else order("Чай", "Кофе", "Билет")
                ui.waitUntil(5000) {
                    val entries = model.journal.value?.second?.days?.single()?.entries.orEmpty()
                    entries.indexOfFirst { it.name == "Билет" } == if (target == top) 0 else 2
                }
            }
        }
    }

    @Test fun Свайп_мышью_без_мерцания() = swipeFrames(Pointer.MOUSE)
    @Test fun Свайп_касанием_без_мерцания() = swipeFrames(Pointer.TOUCH)

    private fun swipeFrames(pointer: Pointer) {
        Дано("две покупки в закрытых строках") { buy("Чай", "30"); buy("Кофе", "40") }
        val start = position("30 ₽").left
        ui.mainClock.autoAdvance = false
        try {
            repeat(3) {
                for (open in listOf(true, false)) {
                    val dx = with(ui.density) { 110.dp.toPx() } * if (open) -1 else 1
                    Когда("сдвигаю строку на $dx и отпускаю") {
                        pointer.move("Чай", Offset(dx, 0f), false)
                    }
                    val end = position("30 ₽").left
                    Тогда("строка остаётся на достигнутой границе при отпускании") {
                        if (open) assertTrue(end < start - 20f) else assertEquals(start, end, 1f)
                        pointer.lift()
                        val xs = listOf(position("30 ₽").left) + frames(14) { position("30 ₽").left }
                        assertTrue("Ожидался X=$end, кадры $xs", xs.all { kotlin.math.abs(it - end) <= 1f })
                    }
                }
            }
        } finally { ui.mainClock.autoAdvance = true }
    }

    @Test fun Перестановки_мышью_без_скачков() = reorderFrames(Pointer.MOUSE)
    @Test fun Перестановки_касанием_без_скачков() = reorderFrames(Pointer.TOUCH)

    private fun reorderFrames(pointer: Pointer) {
        var gate = CompletableDeferred<Unit>()
        var written = CompletableDeferred<Unit>()
        Дано("три покупки и управляемая задержка записи Room") {
            buy("Чай", "30"); buy("Кофе", "40"); buy("Хлеб", "50")
            val real = expenses
            expenses = object : Expenses by real {
                override suspend fun reorder(date: LocalDate, visible: List<ExpenseId>) {
                    gate.await()
                    real.reorder(date, visible)
                    written.complete(Unit)
                }
            }
        }
        val top = position("Чай").top
        val bottom = position("Хлеб").top
        ui.mainClock.autoAdvance = false
        try {
            repeat(6) { attempt ->
                gate = CompletableDeferred()
                written = CompletableDeferred()
                val target = if (attempt % 2 == 0) top else bottom
                Когда("переношу Хлеб на Y=$target и отпускаю") {
                    pointer.move("Хлеб", Offset(0f, target - position("Хлеб").top), true)
                    assertEquals(target, position("Хлеб").top, 1f)
                    pointer.lift()
                }
                Тогда("до и после публикации Room строка остаётся на Y=$target") {
                    val waiting = listOf(position("Хлеб").top) + frames(16) { position("Хлеб").top }
                    gate.complete(Unit)
                    ui.waitUntil(5000) { written.isCompleted }
                    ui.waitUntil(5000) {
                        val entries = model.journal.value?.second?.days?.single()?.entries.orEmpty()
                        entries.indexOfFirst { it.name == "Хлеб" } == if (target == top) 0 else 2
                    }
                    val published = frames(20) { position("Хлеб").top }
                    assertTrue("До обновления $waiting, после $published",
                        (waiting + published).all { kotlin.math.abs(it - target) <= 1f })
                }
            }
        } finally {
            gate.complete(Unit)
            ui.mainClock.autoAdvance = true
        }
    }

    @Test fun Отказ_записи_после_перестановки() {
        val gate = CompletableDeferred<Unit>()
        Дано("ошибка при записи порядка") {
            buy("Чай", "30"); buy("Хлеб", "50")
            expenses = object : Expenses by expenses {
                override suspend fun reorder(date: LocalDate, visible: List<ExpenseId>) {
                    gate.await()
                    error("отказ записи")
                }
            }
        }
        Когда("переношу Хлеб вверх") {
            val delta = position("Чай").top - position("Хлеб").top
            ui.mainClock.autoAdvance = false
            try {
                Pointer.MOUSE.move("Хлеб", Offset(0f, delta), true)
                Pointer.MOUSE.lift()
            } finally { ui.mainClock.autoAdvance = true }
        }
        Тогда("до ответа виден новый порядок") { order("Хлеб", "Чай") }
        Когда("запись отклонена") { gate.complete(Unit) }
        Тогда("показана ошибка и возвращён исходный порядок") {
            see("Не удалось записать. Повторите попытку")
            order("Чай", "Хлеб")
        }
    }

    private fun animatedShift() {
        val first = position("Чай").top
        val last = position("Хлеб").top
        val target = ui.onNodeWithText("Хлеб", true)
        ui.mainClock.autoAdvance = false
        try {
            target.performTouchInput {
                down(center)
                advanceEventTime(700)
                moveBy(Offset(0f, first - last))
            }
            val frames = List(12) {
                ui.mainClock.advanceTimeByFrame()
                position("Чай").top
            }
            assertTrue("Позиции соседней строки по кадрам: $frames", frames.any { it > first && it < last })
        } finally {
            ui.onNodeWithTag("journal").performTouchInput { cancel() }
            ui.mainClock.autoAdvance = true
        }
    }

    @Test fun Плавный_сдвиг_при_удержании() {
        Дано("Чай перед Хлебом") { buy("Чай", "30"); buy("Хлеб", "50") }
        Когда("удерживаю Хлеб и переношу наверх, Чай плавно движется вниз") { animatedShift() }
        Тогда("после отмены порядок прежний") { order("Чай", "Хлеб") }
    }

    @Test fun Граница_дня_при_перетаскивании() {
        Дано("1 мая Сок, 2 мая Чай") {
            val may = july.withMonth(5).withDayOfMonth(1)
            today(may)
            buy("Сок", "70", may)
            buy("Чай", "30", may.plusDays(1))
        }
        Когда("тяну Сок к Чаю") { drag("Сок", "Чай") }
        Тогда("даты и итоги прежние") {
            order("Чай", "Сок")
            day("2025-05-01", "70")
            day("2025-05-02", "30")
        }
    }

    @Test fun Позиция_после_правок() {
        Дано("три покупки в декабре и одна в январе") {
            val end = LocalDate.of(2025, 12, 31)
            today(end)
            category("Дом")
            for (name in listOf("Сок", "Чай", "Хлеб")) buy(name, "10", end)
            buy("Кофе", "20", end.plusDays(1))
        }
        Когда("изменены поля кроме даты") {
            click("Чай"); input("name", "Вода"); input("amount", "40"); formClick("Дом"); click("Сохранить")
        }
        Тогда("запись в середине") { amount("60"); order("Сок", "Вода", "Хлеб"); see("Дом") }
        Когда("перенос на 1 января") { click("Вода"); input("date", "01.01.2026"); click("Сохранить") }
        Тогда("в январе запись последняя") {
            amount("20"); order("Сок", "Хлеб"); icon("Следующий месяц"); order("Кофе", "Вода")
        }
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

    @Test fun Итоги_с_несколькими_категориями() {
        Дано("три покупки июля и одна августа") {
            buy("Чай", "120,50", july.minusDays(1), setOf(category("Дом"), category("Еда")))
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

    @Test fun Прокрутка_длинного_списка_категорий() {
        Дано("длинная лента и журнал") {
            buy("Чай", "45", ids = (1..9).map { category("Метка $it") }.toSet())
            repeat(30) { buy("Товар $it", "20") }
        }
        val sum = position("45 ₽")
        val title = position("Чай")
        Когда("горизонтальный жест по категориям") {
            val ribbon = ui.onNodeWithTag("ribbon-Чай", true)
            ribbon.performTouchInput { swipeLeft() }
            ui.waitForIdle()
            repeat(15) { ribbon.performTouchInput { swipeLeft() }; ui.waitForIdle() }
        }
        Тогда("видна последняя категория, сумма и название неподвижны, журнал прокручивается") {
            ui.onNodeWithText("Метка 9", useUnmergedTree = true).assertIsDisplayed()
            waitFor(trash, 0)
            assertEquals(sum, position("45 ₽"))
            assertEquals(title, position("Чай"))
            ui.onNodeWithTag("journal").performTouchInput { swipeUp() }
            ui.waitForIdle()
            ui.onNodeWithText("Чай").assertIsNotDisplayed()
        }
    }

    @Test fun Покупка_в_целых_рублях() {
        Дано("3 июля, пустой журнал")
        Когда("сохранена Книга без копеек и категорий") { newExpense("Книга", "391"); save() }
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

    @Test fun Корзина_следует_за_пальцем() {
        Дано("Чай за 50 рублей") { buy("Чай", "50") }
        val row = ui.onNodeWithText("Чай")
        val button = ui.onNodeWithTag("delete-button", true)
        val bin = ui.onNodeWithTag("delete-icon", true)
        fun movement(dx: Int) {
            row.performTouchInput { moveBy(Offset(dx.dp.toPx(), 0f), 50) }
            ui.waitForIdle()
        }
        fun checkPosition(): Float {
            val red = button.getUnclippedBoundsInRoot()
            val icon = bin.getUnclippedBoundsInRoot()
            assertEquals(56f, (red.right - red.left).value, 1f)
            assertEquals(red.left.value + 28f, icon.left.value + (icon.right - icon.left).value / 2f, 1f)
            assertEquals(red.left.value, row.getUnclippedBoundsInRoot().right.value, 1f)
            return red.left.value
        }
        Когда("держу строку при частично открытой кнопке") {
            row.performTouchInput { down(center) }
            movement(-36)
        }
        Тогда("корзина видна и движется вместе с красной кнопкой до отпускания") {
            val start = checkPosition()
            val visibleWidth = bounds("delete-button").width
            assertTrue(bounds("delete-icon").width > 0f)
            movement(-18)
            assertEquals(start - 18, checkPosition(), 1f)
            assertTrue(bounds("delete-button").width > visibleWidth)
            movement(28)
            assertEquals(start + 10, checkPosition(), 1f)
            row.performTouchInput { up() }
            waitFor(hasTestTag("delete-button"), 0)
            amount("50")
            see("Чай")
        }
        Когда("полностью выдвигаю кнопку и отпускаю") {
            row.performTouchInput { down(center) }
            movement(-85)
            val before = checkPosition()
            row.performTouchInput { up() }
            waitFor(trash, 1)
            assertEquals(before, checkPosition(), 1f)
        }
        Тогда("только отдельное нажатие удаляет запись") {
            amount("50"); see("Чай")
            button.performTouchInput { click() }
            absent("Чай"); amount("0")
        }
    }

    @Test fun Отмена_и_подтверждение_удаления() {
        Дано("редактор Чая закрыт без удаления") { buy("Чай", "30") }
        Когда("короткое нажатие") { click("Чай") }
        Тогда("удаления в форме нет") {
            see("Изменить расход"); absent("Удалить расход"); icon("Закрыть"); waitFor(hasTestTag("amount"), 0)
        }
        Когда("полный свайп") { swipe("Чай") }
        Тогда("видна кнопка, обратный свайп закрывает её") {
            amount("30")
            ui.onNodeWithText("Чай").performTouchInput { swipeRight() }
            waitFor(trash, 0)
            see("Чай")
        }
    }

    @Test fun Одна_короткая_категория() {
        Дано("Чай с Едой") { buy("Чай", "30", ids = setOf(category("Еда"))) }
        Когда("свайп по Еде") { ui.onNodeWithTag("ribbon-Чай", true).performTouchInput { swipeLeft() } }
        Тогда("видна корзина") { waitFor(trash, 1); amount("30") }
    }

    @Test fun Точное_совпадение_ширины_ленты() {
        Дано("широкая лента и две категории") {
            wide = true
            buy("Обед", "200", ids = setOf(category("Еда"), category("Доставка")))
        }
        val ribbon = ui.onNodeWithTag("ribbon-Обед", true)
        fun overflow() = ribbon.fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange].maxValue()
        Когда("выставляю ширину ленты ровно по содержимому") {
            var min = 0
            var max = ui.onRoot().fetchSemanticsNode().size.width - 130
            ui.runOnIdle { inset = max }
            assertTrue(overflow() > 0f)
            while (max - min > 1) {
                val mid = (max + min) / 2
                ui.runOnIdle { inset = mid }
                if (overflow() > 0f) max = mid else min = mid
            }
            ui.runOnIdle { inset = min }
            assertEquals(0f, overflow())
            ribbon.performTouchInput { swipeLeft() }
        }
        Тогда("корзина доступна при нулевом переполнении") { waitFor(trash, 1); amount("200") }
    }

    @Test fun Смена_доступной_ширины() {
        Дано("широкая лента Обеда") {
            wide = true
            buy("Обед", "200", ids = setOf(category("Еда"), category("Доставка")))
        }
        val ribbon = ui.onNodeWithTag("ribbon-Обед", true)
        Когда("свайп по широкой ленте") { ribbon.performTouchInput { swipeLeft() } }
        Тогда("кнопка открылась") { waitFor(trash, 1) }
        Когда("закрываю кнопку и сужаю область") {
            ui.onNodeWithText("Обед").performTouchInput { swipeRight() }
            waitFor(trash, 0)
            ui.runOnIdle { wide = false }
            repeat(3) { ribbon.performTouchInput { swipeLeft() }; ui.waitForIdle() }
        }
        Тогда("корзина доступна только за пределами ленты") {
            waitFor(trash, 0)
            repeat(3) { ribbon.performTouchInput { swipeRight() }; ui.waitForIdle() }
            waitFor(trash, 0)
            ui.onNode(hasText("200 ₽") and hasAnyAncestor(hasTestTag("journal")) and
                !hasTestTag("day-2025-07-03"), true).performTouchInput { swipe(center, center - Offset(100f, 0f)) }
            waitFor(trash, 1)
        }
    }

    @Test fun Быстрая_отмена() {
        Дано("Чай и Хлеб за 5 мая") {
            val may = july.withMonth(5).withDayOfMonth(5)
            today(may); buy("Чай", "30", may); buy("Хлеб", "50", may)
        }
        Когда("удалён Чай") { deleteExpense("Чай") }
        Тогда("видно уведомление, осталось 50") {
            see("Расход перемещён в архив"); day("2025-05-05", "50"); amount("50")
        }
        Когда("нажата отмена") { click("Отменить") }
        Тогда("Чай первый и итоги 80") {
            order("Чай", "Хлеб"); day("2025-05-05", "80"); amount("80")
            archive(); see("Архив пуст")
        }
    }

    @Test fun Последовательные_удаления() {
        Дано("две покупки") { buy("Чай", "30"); buy("Кофе", "80") }
        Когда("удалены обе и отменено последнее удаление") {
            deleteExpense("Чай"); deleteExpense("Кофе"); amount("0"); click("Отменить")
        }
        Тогда("вернулся только Кофе") { amount("80"); absent("Чай"); see("Кофе") }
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

    @Test fun Смахивание_формы_категории_возвращает_видимый_черновик() {
        Дано("пустой журнал")
        Когда("из черновика Чай на 75 ₽ открыта и смахнута вниз форма категории") {
            newExpense("Чай", "75")
            click("+ Категория")
            swipeFormDown("Новая категория")
            waitFor(hasTestTag("category-name"), 0)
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

    private fun openAnalytics() {
        click("Аналитика")
        waitFor(hasTestTag("analytics-total"))
    }

    private fun total(value: String) = waitFor(hasTestTag("analytics-total") and hasText("$value ₽"))
    private fun period(value: String) = waitFor(hasTestTag("period") and hasText(value))
    private fun show(tag: String) {
        ui.onNodeWithTag("analytics").performScrollToNode(hasTestTag(tag))
        ui.onNodeWithTag(tag).performScrollTo()
    }
    private fun top() { ui.onNodeWithTag("analytics").performScrollToIndex(0) }
    private fun row(name: String, sum: String, percent: String, count: String = "1 покупка") {
        show("group-$name")
        ui.onNodeWithTag("group-$name").assertHasClickAction().assert(hasText("$sum ₽") and hasText(percent) and hasText(count))
    }
    private fun seePurchase(label: String) {
        ui.onNodeWithTag("analytics").performScrollToNode(hasText(label))
        ui.onNodeWithText(label).assertIsDisplayed()
    }
    private fun chooseGroup(name: String) {
        show("group-$name")
        ui.onNodeWithTag("group-$name").performClick()
        waitFor(hasTestTag("group-total"))
    }
    private fun systemBack() { ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() } }
    private fun range(from: String, through: String, apply: Boolean = true) {
        icon("Выбрать диапазон")
        input("from", from)
        input("through", through)
        if (apply) click("Применить") else {
            ui.onNodeWithText("Применить").assertIsNotEnabled()
            click("Отмена")
        }
        waitFor(hasTestTag("from"), 0)
    }
    private fun noArrows() {
        ui.onNodeWithContentDescription("Следующий период").assertDoesNotExist()
        ui.onNodeWithContentDescription("Предыдущий период").assertDoesNotExist()
    }

    @Test fun Категории_из_обеих_вкладок() {
        Дано("июль 2025")
        Когда("создаю Кофе из меню") {
            newCategory("Кофе")
            ui.onNodeWithTag("panel").assertDoesNotExist()
            click("Добавить")
            waitFor(hasTestTag("category-name"), 0)
            back()
        }
        Тогда("виден июль с закрытым меню") { see("Июль 2025"); absent("Архив") }
        Когда("из аналитики открываю справочник") {
            openAnalytics(); click("Год"); icon("Меню аналитики"); click("Категории")
        }
        Тогда("есть Кофе, при возврате виден год") { see("Кофе"); systemBack(); period("2025") }
    }

    @Test fun Архив_из_аналитики() {
        Дано("июль 2025")
        Когда("открываю архив из аналитики за год") {
            openAnalytics(); click("Год"); icon("Меню аналитики"); click("Архив"); see("Архив пуст")
        }
        Тогда("возврат к году без панели") { icon("Назад"); period("2025"); absent("Архив") }
    }

    @Test fun Независимый_выбор_периода() {
        Дано("июль 2025")
        Когда("открываю аналитику") { openAnalytics() }
        Тогда("июль") { period("Июль 2025") }
        Когда("выбираю год и меняю месяц журнала") {
            click("Год"); click("Расходы"); icon("Следующий месяц"); see("Август 2025"); openAnalytics()
        }
        Тогда("выбор независим") { period("2025"); click("Расходы"); see("Август 2025") }
        Когда("перезапускаю в марте 2026") { today(LocalDate.of(2026, 3, 1)); restart(); openAnalytics() }
        Тогда("март") { period("Март 2026") }
    }

    @Test fun Неделя_на_стыке_лет() {
        Дано("четыре дня на границах недели") {
            listOf(0L, 1L, 7L, 8L).forEachIndexed { i, offset ->
                buy("Чай", ((i + 1) * 10).toString(), LocalDate.of(2025, 12, 28).plusDays(offset))
            }
        }
        Когда("выбираю 1 января") {
            openAnalytics(); click("Неделя")
            ui.onNodeWithTag("period", true).performClick()
            input("from", "01.01.2026"); click("Применить")
        }
        Тогда("с понедельника по воскресенье, листание меняет итог") {
            period("29.12.2025 – 04.01.2026"); total("50")
            icon("Следующий период"); total("40"); icon("Предыдущий период"); total("50")
        }
    }

    @Test fun Месяц_и_год() {
        Дано("декабрь и январь") {
            buy("Книга", "90", LocalDate.of(2025, 12, 1), setOf(category("Книги")))
            buy("Чай", "30", LocalDate.of(2026, 1, 1))
        }
        Когда("выбираю декабрь и открываю книги") {
            openAnalytics(); click("Июль 2025"); ui.onNodeWithTag("month-12").performClick()
            total("90"); chooseGroup("Книги"); top(); icon("Следующий период")
        }
        Тогда("полный список в январе") { total("30"); period("Январь 2026"); see("По категориям") }
        Когда("выбираю 2025") { click("Год"); click("2026"); input("from", "2025"); click("Применить") }
        Тогда("год меняется стрелкой") { total("90"); icon("Следующий период"); total("30") }
    }

    @Test fun Произвольные_даты_и_вся_история() {
        Дано("високосный февраль и март") {
            val leap = LocalDate.of(2024, 2, 29)
            buy("Чай", "10", leap.minusDays(1)); buy("Сок", "20,50", leap); buy("Кофе", "30", leap.plusDays(1))
        }
        Когда("выбираю два дня") { openAnalytics(); range("29.02.2024", "01.03.2024") }
        Тогда("обе границы входят") { total("50,50"); noArrows() }
        Когда("выбираю один день") { range("29.02.2024", "29.02.2024") }
        Тогда("обратные даты не применяются") {
            total("20,50"); range("01.03.2024", "29.02.2024", false); total("20,50")
        }
        Когда("вся история") { click("Всё время") }
        Тогда("все покупки") { total("60,50"); noArrows() }
    }

    @Test fun Пицца_в_двух_категориях() {
        lateinit var food: CategoryId
        Дано("пицца в двух категориях") {
            food = category("Еда")
            buy("Пицца", "1000", ids = setOf(food, category("Фастфуд")))
        }
        Когда("открываю июль") { openAnalytics() }
        Тогда("тысяча, доли поровну") { total("1 000"); row("Еда", "1 000", "50%"); row("Фастфуд", "1 000", "50%") }
        Когда("добавляю продукты и бензин в журнал") {
            click("Расходы")
            runBlocking {
                buy("Продукты", "2000", ids = setOf(food))
                buy("Бензин", "1000", ids = setOf(category("Транспорт")))
            }
            amount("4 000"); openAnalytics()
        }
        Тогда("четыре тысячи, доли от пяти тысяч") {
            total("4 000")
            ui.onNodeWithTag("explanation").assert(hasText("каждый расход учитывается один раз", substring = true))
            row("Еда", "3 000", "60%", "2 покупки"); row("Транспорт", "1 000", "20%"); row("Фастфуд", "1 000", "20%")
        }
    }

    @Test fun Изменения_в_журнале_и_справочнике() {
        Дано("чай и архивная вода в мае") {
            val may = july.minusMonths(2)
            today(may)
            buy("Чай", "70", may, setOf(category("Кафе"))); buy("Вода", "30", may); hide("Вода")
        }
        Когда("удаляю категорию") { runBlocking { categories.delete(categories.all().first().single().id) }; openAnalytics() }
        Тогда("остался чай") { total("70"); row("Без категории", "70", "100%") }
        Когда("восстанавливаю воду и меняю чай") {
            click("Расходы"); archive(); restore("Вода"); back()
            click("Чай"); input("amount", "70,50"); click("Сохранить"); amount("100,50"); openAnalytics()
        }
        Тогда("две покупки") { total("100,50"); row("Без категории", "100,50", "100%", "2 покупки") }
        Когда("удаляю чай") { click("Расходы"); runBlocking { hide("Чай") }; openAnalytics() }
        Тогда("осталась вода") { total("30") }
    }

    @Test fun Пустой_месяц_аналитики() {
        Дано("июнь с архивом и июль") { buy("Чай", "80", july.minusMonths(1)); hide("Чай"); buy("Книга", "40") }
        Когда("открываю июнь") { icon("Предыдущий месяц"); see("Июнь 2025"); openAnalytics() }
        Тогда("ноль без пояснения") {
            total("0"); see("За выбранный период нет расходов"); absent("По категориям")
            ui.onNodeWithTag("explanation").assertDoesNotExist()
        }
        Когда("листаю вперёд") { icon("Следующий период") }
        Тогда("полный экран") { total("40"); waitFor(hasTestTag("explanation")); see("По категориям") }
    }

    @Test fun Прочее_и_покупки_без_меток() {
        val names = listOf("Дом", "Еда", "Авто", "Книги", "Спорт", "Кино", "Кофе", "Связь", "Без категории")
        val amounts = listOf(250, 200, 150, 120, 100, 80, 50, 30, 20)
        Дано("восемь категорий и покупка без меток") {
            names.forEachIndexed { i, name ->
                buy("Покупка $i", amounts[i].toString(), ids = if (i == 8) emptySet() else setOf(category(name)))
            }
        }
        Когда("открываю июль") { openAnalytics() }
        Тогда("восемь секторов, девять строк") {
            total("1 000")
            see("Прочее\n8%"); see("Без категории\n2%")
            names.forEachIndexed { i, name -> row(name, amounts[i].toString(), "${amounts[i] / 10}%") }
            ui.onNodeWithTag("group-Прочее").assertDoesNotExist()
            chooseGroup("Кофе"); seePurchase("Покупка 6"); systemBack()
        }
        Когда("нажимаю Прочее") { top(); ui.onNodeWithTag("slice-Прочее").performClick() }
        Тогда("две строки с долями от всей суммы") {
            waitFor(hasTestTag("group-total"))
            row("Кофе", "50", "5%"); row("Связь", "30", "3%")
            ui.onNodeWithTag("group-Дом").assertDoesNotExist()
        }
        Когда("выбираю связь") { chooseGroup("Связь") }
        Тогда("одна покупка и возврат ко всем") {
            seePurchase("Покупка 7"); systemBack(); see("По категориям")
            names.forEach { show("group-$it") }
        }
        Когда("выбираю без меток") { chooseGroup("Без категории") }
        Тогда("покупка на двадцать") { seePurchase("Покупка 8"); absent("Покупка 7") }
    }

    private fun tapRing() {
        top()
        ui.onNodeWithTag("chart").performTouchInput { click(center + Offset(width * 0.2f, 0f)) }
    }

    @Test fun Детализация_без_редактирования() {
        Дано("досуг за два дня и чай") {
            val tag = setOf(category("Досуг"))
            val date = july.withDayOfMonth(24)
            buy("Театр", "3000", date, tag); buy("Мороженое", "500", date, tag)
            buy("Кино", "1500", july.withDayOfMonth(12), tag); buy("Чай", "50", date, setOf(category("Еда")))
        }
        Когда("нажимаю сектор досуга") { openAnalytics(); tapRing() }
        Тогда("только покупки досуга") {
            total("5 050")
            waitFor(hasTestTag("group-total") and hasText("5 000 ₽"))
            see("24 июля"); see("3 500 ₽"); absent("Чай")
            ui.onNodeWithTag("analytics").performScrollToNode(hasText("Кино"))
            see("12 июля"); see("1 500 ₽", 2)
        }
        Когда("нажимаю, удерживаю и смахиваю") {
            ui.onNodeWithTag("analytics").performScrollToNode(hasText("Театр"))
            ui.onNodeWithText("Театр").performTouchInput { click(); longClick(); swipeLeft() }
        }
        Тогда("нет изменения данных, повторное нажатие и Назад закрывают детализацию") {
            ui.onNodeWithTag("amount").assertDoesNotExist(); waitFor(trash, 0)
            tapRing(); see("По категориям"); chooseGroup("Досуг"); see("Театр")
            icon("Меню аналитики"); see("Архив")
            systemBack(); absent("Архив"); see("Театр")
            systemBack(); see("По категориям")
        }
    }

    @Test fun Восемь_подписей_в_двух_темах() {
        Дано("длинные названия, узкий экран, крупный шрифт") {
            repeat(8) { buy("Товар $it", "10", ids = setOf(category("Очень длинное название $it"))) }
            buy("Сок", "10")
        }
        Когда("сужаю экран") {
            ui.runOnIdle { inset = 90; large = true }
            openAnalytics()
        }
        Тогда("восемь подписей без пересечений") {
            for (dark in listOf(false, true)) {
                ui.runOnIdle { night = dark }
                val labels = ui.onAllNodes(hasAnyAncestor(hasTestTag("chart")) and hasClickAction())
                    .fetchSemanticsNodes()
                assertEquals(8, labels.size)
                val rectangles = labels.map {
                    androidx.compose.ui.geometry.Rect(it.positionInRoot,
                        androidx.compose.ui.geometry.Size(it.size.width.toFloat(), it.size.height.toFloat()))
                }
                for ((i, a) in rectangles.withIndex()) for (b in rectangles.take(i)) {
                    assertFalse(a.overlaps(b))
                }
            }
        }
    }

    @Test fun Округление_долей() {
        Дано("три равные суммы") {
            for (name in listOf("Овощи", "Фрукты", "Хлеб")) buy(name, "0,01", ids = setOf(category(name)))
        }
        Когда("открываю июль") { openAnalytics() }
        Тогда("три копейки и три равные доли без коррекции последней строки") {
            total("0,03")
            for (name in listOf("Овощи", "Фрукты", "Хлеб")) row(name, "0,01", "33,3%")
        }
    }

    @Test fun Большая_история() {
        Дано("пять тысяч дней по рублю") {
            db.withTransaction {
                repeat(5000) { i ->
                    db.dao().insertExpense(ExpenseRow(UUID.randomUUID().toString(), "Чай", "чай", 100,
                        july.minusDays(i.toLong()).toEpochDay(), 0, 0, i + 1L, 0))
                }
            }
        }
        Когда("открываю всю историю") { openAnalytics(); click("Всё время") }
        Тогда("полный итог, затем только июль, затем снова всё") {
            total("5 000"); click("Месяц"); total("3"); click("Всё время"); total("5 000")
        }
    }

    private fun openCategories() {
        openDrawer()
        click("Категории")
        absent("Архив")
    }

    private fun newCategory(name: String) {
        openCategories()
        icon("Добавить")
        input("category-name", name)
    }

    private fun pickCup() {
        click("Выбрать иконку")
        input("icon-query", "кофе")
        icon("Чашка")
        waitFor(hasTestTag("category-name"))
    }

    private fun saveColor(hex: String) {
        input("hex", hex)
        click("Сохранить цвет")
        waitFor(hasTestTag("category-name"))
        waitFor(hasContentDescription(hex))
    }

    private fun preview(color: String, cup: Boolean = false) {
        waitFor(hasTestTag("swatch-$color") and hasAnyAncestor(hasTestTag("preview")))
        waitFor(hasContentDescription("Чашка") and hasAnyAncestor(hasTestTag("preview")), if (cup) 1 else 0)
    }

    @Test fun Открытие_категории_после_обновления() {
        Дано("зелёная Еда без значка") { category("Еда") }
        Когда("открыта строка справочника") { openCategories(); click("Еда") }
        Тогда("исходный вид, изменение только в черновике") {
            preview("GREEN")
            ui.onNodeWithTag("category-name").assertTextContains("Еда")
            icon("Синий")
            preview("BLUE")
            icon("Закрыть")
            waitFor(hasTestTag("category-name"), 0)
            waitFor(hasTestTag("swatch-GREEN"))
        }
    }

    @Test fun Поиск_и_выбор_чашки() {
        Дано("пустой справочник")
        Когда("для Кофе выбрана чашка по запросу кофе") { newCategory("Кофе"); pickCup() }
        Тогда("зелёный предпросмотр без записи в базу") {
            preview("GREEN", true)
            assertTrue(runBlocking { categories.all().first().isEmpty() })
        }
        Когда("подтверждено добавление") { click("Добавить"); waitFor(hasTestTag("category-name"), 0) }
        Тогда("в справочнике одна строка с чашкой") {
            see("Кофе")
            waitFor(hasContentDescription("Чашка"), 1)
            waitFor(hasTestTag("swatch-GREEN"))
        }
    }

    @Test fun Просмотр_библиотеки_и_возврат() {
        Дано("справочник пуст")
        Когда("после выбора чашки листаю библиотеку и ищу яяяя") {
            newCategory("Кофе")
            pickCup()
            click("Выбрать иконку")
            ui.onNodeWithText("Услуги и прочее").performScrollTo().assertIsDisplayed()
            input("icon-query", "яяяя")
        }
        Тогда("пустой результат, очистка восстанавливает группы, возврат сохраняет чашку") {
            see("Ничего не найдено")
            icon("Очистить поиск")
            groups.keys.forEach { see(it) }
            icon("Назад")
            preview("GREEN", true)
            ui.onNodeWithTag("category-name").assertTextContains("Кофе")
        }
    }

    @Test fun Смена_иконки_без_потери_связей() {
        Дано("две покупки Латте") {
            val ids = setOf(category("Кофе"))
            repeat(2) { buy("Латте", "100", ids = ids) }
        }
        Когда("выбраны чашка и розовый цвет") {
            openCategories(); click("Кофе"); pickCup()
            icon("Добавить цвет"); saveColor("#FFB4A2")
            click("Сохранить"); waitFor(hasTestTag("category-name"), 0); back()
        }
        Тогда("суммы и связи сохранены, метки и подсказка обновлены") {
            amount("200")
            waitFor(hasTestTag("label-#FFB4A2-false"), 2)
            waitFor(hasContentDescription("Чашка"), 2)
            newExpense("Ла", "200")
            suggestion("Кофе")
            waitFor(hasContentDescription("Чашка") and hasAnyAncestor(hasTestTag("suggestions")))
            icon("Закрыть")
        }
        Когда("снята иконка") {
            openCategories(); click("Кофе"); click("Без иконки")
            click("Сохранить"); waitFor(hasTestTag("category-name"), 0); back()
        }
        Тогда("остался цвет и имя") {
            waitFor(hasTestTag("label-#FFB4A2-false") and hasText("Кофе"), 2)
            waitFor(hasContentDescription("Чашка"), 0)
        }
    }

    @Test fun Сохранение_и_повторное_использование_оттенка() {
        Дано("чистая палитра")
        Когда("в черновике с чашкой меняю оттенок и яркость") {
            newCategory("Кофе"); pickCup(); icon("Добавить цвет")
            waitFor(hasTestTag("hex"))
            fun hex() = ui.onNodeWithTag("hex").fetchSemanticsNode().config[SemanticsProperties.EditableText].text
            val start = hex()
            ui.onNodeWithTag("hue").performTouchInput { click(centerRight - Offset(30f, 0f)) }
            val changed = hex()
            assertNotEquals(start, changed)
            ui.onNodeWithTag("gradient").performTouchInput { swipe(topLeft + Offset(5f, 5f), center) }
            assertNotEquals(changed, hex())
            preview(hex(), true)
            saveColor("#FFB4A2")
        }
        Тогда("оттенок выбран для чашки") {
            preview("#FFB4A2", true)
            ui.onNodeWithContentDescription("#FFB4A2").assertIsSelected()
        }
        Когда("закрываю без добавления, перезапускаю и создаю Кафе") {
            icon("Закрыть")
            restart()
            newCategory("Кафе")
            waitFor(hasContentDescription("#FFB4A2"))
            icon("#FFB4A2")
            click("Добавить")
            waitFor(hasTestTag("category-name"), 0)
        }
        Тогда("цвет использован повторно, Кофе не появилась") {
            see("Кафе"); absent("Кофе"); waitFor(hasTestTag("swatch-#FFB4A2"))
        }
    }

    @Test fun Ошибка_и_отмена_выбора_цвета() {
        Дано("синий Дом") { category("Дом", CategoryColor.BLUE) }
        Когда("введён неверный код") {
            openCategories(); click("Дом"); icon("Добавить цвет"); input("hex", "#12ZZ")
        }
        Тогда("ошибка блокирует сохранение, назад оставляет синий") {
            see("Введите цвет в формате #RRGGBB")
            ui.onNodeWithText("Сохранить цвет").assertIsNotEnabled()
            icon("Назад"); preview("BLUE")
            assertTrue(runBlocking { categories.samples().first().isEmpty() })
        }
    }

    @Test fun Контраст_в_обеих_темах() {
        Дано("Ночь и Снег с иконками") {
            categories.save(null, "Ночь", Rgb(0), IconKey.HOME)
            categories.save(null, "Снег", Rgb(0xffffff), IconKey.HOME)
        }
        Когда("выбраны оба цвета") { newExpense("Покупка", "1"); formClick("Ночь"); formClick("Снег") }
        Тогда("коды, отметки и значки сохранены в обеих темах") {
            for (dark in listOf(false, true)) {
                ui.runOnIdle { night = dark }
                waitFor(hasTestTag("label-#000000-$dark"))
                waitFor(hasTestTag("label-#FFFFFF-$dark"))
                waitFor(hasContentDescription("Выбрано"), 2)
                waitFor(hasContentDescription("Дом"), 2)
            }
        }
    }

    @Test fun Горизонтальная_прокрутка_Моих_цветов() {
        Дано("20 образцов") { repeat(20) { categories.addSample(Rgb(it)) } }
        Когда("открыта лента") { newCategory("Дом"); waitFor(hasContentDescription("#000000")) }
        val plus = ui.onNodeWithContentDescription("Добавить цвет")
        val list = ui.onNodeWithTag("samples")
        list.performScrollTo()
        val origin = plus.fetchSemanticsNode().boundsInRoot
        val height = bounds("samples").height
        Тогда("прокрутка туда и обратно не меняет положение плюса") {
            list.performTouchInput { swipeLeft() }
            list.performScrollToIndex(19)
            ui.onNodeWithContentDescription("#000013").assertIsDisplayed()
            assertEquals(origin, plus.fetchSemanticsNode().boundsInRoot)
            list.performTouchInput { swipeRight() }
            list.performScrollToIndex(0)
            ui.onNodeWithContentDescription("#000000").assertIsDisplayed()
        }
        Когда("из начала добавлен новый цвет") { icon("Добавить цвет"); saveColor("#A7B8C9") }
        Тогда("новый цвет виден с галочкой без прокрутки, высота сохранена") {
            val added = ui.onNodeWithContentDescription("#A7B8C9")
            ui.waitUntil(5000) { added.isDisplayed() }
            added.assertIsSelected()
            cross("#A7B8C9").assertIsDisplayed()
            assertEquals(height, bounds("samples").height, 1f)
            assertEquals(origin.left, plus.fetchSemanticsNode().boundsInRoot.left, 1f)
        }
    }

    private fun cross(hex: String) = ui.onNodeWithTag("remove-$hex", true)

    @Test fun Выбор_и_прокрутка_рядом_с_крестиком() {
        Дано("двадцать образцов, выбран первый") {
            repeat(20) { categories.addSample(Rgb(it)) }
            categories.save(null, "Кофе", Rgb(0))
        }
        Когда("провожу по ленте от крестика, затем касаюсь центра другого образца") {
            openCategories(); click("Кофе")
            waitFor(hasTestTag("remove-#000002"))
            val list = ui.onNodeWithTag("samples")
            list.performScrollTo()
            ui.onNodeWithContentDescription("#000000").assertIsSelected()
            cross("#000002").performTouchInput { swipe(center, center - Offset(110.dp.toPx(), 0f)) }
            ui.waitForIdle()
            ui.onNodeWithContentDescription("#000000").assertIsNotDisplayed()
            list.performScrollToIndex(2)
            ui.onNodeWithContentDescription("#000003").performTouchInput { click(center) }
        }
        Тогда("выбран другой образец, все цвета на месте, крестики только в ленте") {
            preview("#000003")
            ui.onNodeWithContentDescription("#000003").assertIsSelected()
            assertEquals(20, runBlocking { categories.samples().first().size })
            val remove = hasContentDescription("Удалить образец #", substring = true)
            ui.onAllNodes(remove and !hasAnyAncestor(hasTestTag("samples")), true).assertCountEquals(0)
            val check = ui.onNode(hasContentDescription("Выбрано") and hasAnyAncestor(hasTestTag("samples")), true)
            val mark = check.fetchSemanticsNode().boundsInRoot
            val tile = ui.onNodeWithContentDescription("#000003").fetchSemanticsNode().boundsInRoot
            assertEquals(tile.center, mark.center)
            assertTrue(mark.center.y > bounds("remove-#000003").bottom)
        }
        Когда("нажимаю крестик соседнего образца") {
            cross("#000002").performTouchInput { click() }
            waitFor(hasTestTag("remove-#000002"), 0)
        }
        Тогда("только соседний образец исчез, выбор остался") {
            preview("#000003")
            ui.onNodeWithContentDescription("#000003").assertIsSelected()
            assertEquals((0..19).filter { it != 2 }.map(::Rgb), runBlocking { categories.samples().first() })
        }
    }

    @Test fun Удаление_образца() {
        val pink = Rgb(0xffb4a2)
        Дано("две категории с общим образцом") {
            categories.addSample(pink)
            for (name in listOf("Кофе", "Кафе")) categories.save(null, name, pink)
        }
        Когда("после повторного открытия нажимаю крестик доступного диктору образца") {
            openCategories(); click("Кофе"); icon("Закрыть")
            waitFor(hasTestTag("category-name"), 0)
            click("Кофе")
            waitFor(hasContentDescription(pink.name))
            val node = ui.onNodeWithContentDescription(pink.name)
            assertTrue(node.fetchSemanticsNode().config[SemanticsActions.CustomActions].any { it.label == "Удалить образец" })
            ui.waitUntil(5000) {
                ui.onNodeWithTag("samples").performScrollTo()
                node.isDisplayed()
            }
            cross(pink.name).assertContentDescriptionEquals("Удалить образец ${pink.name}")
                .performTouchInput { click() }
            waitFor(hasContentDescription(pink.name), 0)
            preview(pink.name)
            absent("Подтвердите удаление")
            absent("Отменить")
            restart()
        }
        Тогда("образца нет, цвета обеих категорий сохранены") {
            openCategories()
            waitFor(hasTestTag("swatch-#FFB4A2"), 2)
            click("Кафе"); preview(pink.name)
            waitFor(hasContentDescription(pink.name), 0)
        }
    }

    private fun page(number: Int, count: Int) {
        val pages = ui.onNodeWithTag("pages")
        pages.performScrollTo()
        pages.performTouchInput { swipeLeft() }
        waitFor(hasTestTag("page-$number-$count"))
        ui.waitForIdle()
    }

    @Test fun Граница_первой_страницы() {
        Дано("шесть категорий") { repeat(6) { category("Раздел $it") } }
        Когда("из Тетради добавлена седьмая категория с книгой") {
            newExpense("Тетрадь", "80")
            ui.onNodeWithTag("page-1-1").assertDoesNotExist()
            click("+ Категория")
            input("category-name", "Учёба")
            click("Выбрать иконку")
            input("icon-query", "книга")
            icon("Книга")
            click("Добавить")
        }
        Тогда("видна отмеченная Учёба на второй странице и прежний ввод") {
            waitFor(hasTestTag("page-2-2"))
            ui.waitUntil(5000) { ui.onNodeWithText("Учёба").isDisplayed() }
            ui.onNodeWithText("Учёба").assertIsSelected()
            ui.onNodeWithTag("amount").assertTextContains("80")
            ui.onNodeWithTag("name").assertTextContains("Тетрадь")
        }
    }

    @Test fun Выбор_на_разных_страницах_с_клавиатурой() {
        Дано("40 категорий, включая Еду и Отдых") {
            category("Еда")
            repeat(38) { category("Метка $it") }
            category("Отдых")
        }
        Когда("ввожу Пиццу, отмечаю первую категорию и листаю до седьмой страницы") {
            newExpense("Пицца", "450")
            ui.onNodeWithTag("name").performClick()
            formClick("Еда")
            for (p in 2..7) page(p, 7)
        }
        Тогда("на последней странице четыре плитки, фокус и кнопка сохранения доступны") {
            ui.onAllNodes(isSelectable() and hasAnyAncestor(hasTestTag("pages"))).assertCountEquals(4)
            ui.onNodeWithTag("name").assertIsFocused()
            ui.onNodeWithText("Добавить").assertIsDisplayed()
            formClick("Отдых")
            ui.onNodeWithTag("pages").performScrollToIndex(0)
            waitFor(hasTestTag("page-1-7"))
            ui.onNodeWithText("Еда").assertIsSelected()
            save()
            see("Отдых")
            see("Еда")
        }
        Когда("при правке снимаю только Отдых") {
            click("Пицца")
            ui.onNodeWithTag("pages").performScrollToIndex(6)
            waitFor(hasTestTag("page-7-7"))
            formClick("Отдых")
            click("Сохранить")
            waitFor(hasTestTag("amount"), 0)
        }
        Тогда("Еда и сумма сохранены") { amount("450"); see("Еда"); absent("Отдых") }
    }

    @Test fun Подсказка_на_разных_страницах() {
        Дано("покупка с категориями на двух страницах") {
            repeat(6) { category("Метка $it") }
            buy("Книга", "40", july.minusMonths(1), setOf(category("Дом"), category("Учёба")))
        }
        Когда("выбрана подсказка") { newExpense("Кни", "70"); choose("Книга") }
        Тогда("отмечены обе категории") {
            ui.onNodeWithText("Дом").assertIsSelected()
            page(2, 2)
            ui.onNodeWithText("Учёба").assertIsSelected()
        }
    }

    @Test fun Создание_категории_на_лету() {
        Дано("пустой справочник")
        Когда("в форме покупки создана зелёная категория") {
            newExpense("Чай", "75")
            click("+ Категория")
            input("category-name", "Еда")
            icon("Зелёный")
            click("Добавить")
        }
        Тогда("черновик сохранён, категория выбрана и остаётся после отмены") {
            waitFor(hasTestTag("amount"))
            ui.onNodeWithTag("amount").assertTextContains("75")
            ui.onNodeWithTag("name").assertTextContains("Чай")
            waitFor(hasText("Еда"))
            ui.onNodeWithText("Еда").assertIsSelected()
            icon("Закрыть")
            openCategories()
            see("Еда")
        }
    }

    @Test fun Назначение_нескольких_категорий() {
        Дано("категории Дом и Еда") { category("Дом"); category("Еда") }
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
            openCategories()
            see("Дом")
        }
    }

    private fun formClick(text: String) {
        waitFor(hasTestTag("amount"))
        ui.onNode(hasText(text) and isSelectable()).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
    }

    @Test fun Исправление_покупки() {
        Дано("Книга без категорий") { category("Дом"); buy("Книга", "391") }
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
        Дано("Еда и Дом") { category("Еда"); category("Дом") }
        Когда("создаётся красный дубликат и переименовывается Дом") {
            openCategories()
            icon("Добавить")
            input("category-name", " еДА ")
            icon("Красный")
            click("Добавить")
            see("Название уже занято")
            icon("Закрыть")
            click("Дом")
            input("category-name", " еДА ")
            click("Сохранить")
            see("Название уже занято")
            icon("Закрыть")
        }
        Тогда("обе исходные категории доступны") {
            see("Еда")
            see("Дом")
            back()
            newExpense("Хлеб", "55")
            formClick("Еда")
        }
    }

    @Test fun Пустая_категория() {
        Дано("справочник пуст")
        Когда("введены пробелы") {
            openCategories()
            icon("Добавить")
            input("category-name", "   ")
            click("Добавить")
        }
        Тогда("ошибка названия, справочник пуст") {
            see("Введите название")
            icon("Закрыть")
            see("Создайте первую категорию")
        }
    }

    @Test fun Удаление_используемой_категории() {
        Дано("две покупки с Дом, одна с Еда") {
            val home = category("Дом")
            buy("Чай", "30", ids = setOf(home, category("Еда")))
            buy("Сок", "70", ids = setOf(home))
        }
        Когда("запрошено удаление") {
            openCategories()
            click("Дом")
            click("Удалить категорию")
        }
        Тогда("две связи, отмена сохраняет их, удаление сохраняет итог") {
            see("Связанных расходов: 2. Расходы сохранятся.")
            click("Отмена")
            icon("Закрыть")
            back()
            see("Дом", 2)
            openCategories()
            click("Дом")
            click("Удалить категорию")
            click("Удалить")
            waitFor(hasTestTag("category-name"), 0)
            back()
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
            buy("Лавка", "1", july.minusMonths(1), setOf(category("Дом")))
            buy("Лавка", "2", july.minusDays(2))
            buy("Лавка", "3", july.minusDays(2), setOf(category("Еда")))
            buy("Лавка книг", "4")
        }
        Когда("последняя Лавка перемещена выше и введено лав") {
            drag("3 ₽", "2 ₽")
            order("3 ₽", "2 ₽")
            newExpense("лав", "1")
        }
        Тогда("два названия без повторов и последняя категория") {
            suggestion("Лавка")
            suggestion("Лавка книг")
            suggestion("Еда")
            suggestion("Дом", 0)
        }
    }

    @Test fun Подсказка_после_удаления() {
        Дано("две покупки Чай") {
            buy("Чай", "1", july.minusMonths(1), setOf(category("Дом")))
            buy("Чай", "2", ids = setOf(category("Еда")))
        }
        Когда("удалена последняя покупка и введено Ча") {
            deleteExpense("Чай")
            newExpense("Ча", "10")
        }
        Тогда("подсказка с категорией оставшейся покупки") {
            suggestion("Чай")
            suggestion("Дом")
            suggestion("Еда", 0)
        }
    }

    @Test fun Выбор_подсказки() {
        Дано("Кафе с категорией Обед") {
            today(july.minusMonths(1))
            buy("Кафе", "100", july.minusMonths(2), setOf(category("Обед")))
        }
        Когда("выбрана подсказка для 210 рублей за 5 июня") {
            newExpense("Ка", "210")
            input("date", "05.06.2025")
            choose("Кафе")
        }
        Тогда("только имя и категория заменены, категорию можно снять") {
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
        Дано("Кафе с категорией Обед") { buy("Кафе", "1", july.minusMonths(1), setOf(category("Обед"))) }
        Когда("ввод продолжен без выбора") {
            newExpense("Кафе", "120")
            suggestion("Обед")
            input("name", "Кафетерий")
            save()
        }
        Тогда("новая покупка без категории") { see("Кафетерий"); absent("Обед") }
    }

    @Test fun Изменение_цвета_и_названия() {
        Дано("синий Путь в двух покупках") {
            val ids = setOf(category("Путь", CategoryColor.BLUE))
            buy("Билет", "1", ids = ids)
            buy("Билеты", "2", ids = ids)
        }
        Когда("выбран зелёный Транспорт") {
            openCategories()
            click("Путь")
            input("category-name", "Транспорт")
            icon("Зелёный")
            click("Сохранить")
            waitFor(hasTestTag("category-name"), 0)
            back()
        }
        Тогда("обе строки и подсказки обновились") {
            waitFor(hasTestTag("label-GREEN-false") and hasText("Транспорт"), 2)
            absent("Путь")
            newExpense("Бил", "3")
            suggestion("Транспорт", 2)
            suggestion("Путь", 0)
        }
    }

    @Test fun Повторное_использование_имени_категории() {
        Дано("Дом у Лампы") { buy("Лампа", "10", ids = setOf(category("Дом"))) }
        Когда("Дом удалён и создан заново") {
            openCategories()
            click("Дом")
            click("Удалить категорию")
            click("Удалить")
            waitFor(hasTestTag("category-name"), 0)
            icon("Добавить")
            input("category-name", "Дом")
            click("Добавить")
            waitFor(hasTestTag("category-name"), 0)
        }
        Тогда("одна новая категория без старых связей") {
            see("Дом")
            back()
            see("Лампа")
            absent("Дом")
            newExpense("Лам", "1")
            suggestion("Лампа")
            suggestion("Дом", 0)
        }
    }

    @Test fun Удалённый_расход_после_перезапуска() {
        Дано("в июле только Билет с Метро, в июне Бильярд") {
            buy("Билет", "90", ids = setOf(category("Метро")))
            buy("Бильярд", "120", july.minusMonths(1))
        }
        Когда("расход удалён, БД и экран открыты заново") {
            deleteExpense("Билет")
            see("Отменить")
            ui.mainClock.advanceTimeBy(5000)
            absent("Отменить")
            amount("0")
            restart()
        }
        Тогда("июль пуст, в подсказках только Бильярд, категория доступна") {
            amount("0")
            newExpense("Бил", "90")
            suggestion("Бильярд")
            suggestion("Билет", 0)
            formClick("Метро")
        }
    }

    @Test fun Смена_темы() {
        Дано("зелёная Еда в светлой теме") {
            buy("Чай", "30", ids = setOf(category("Еда")))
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
        Дано("пустой июль и категория Метро") {
            night = dark
            category("Метро", CategoryColor.BLUE)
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
        Тогда("в июле 42,50 и в июне 80, категории сохранены") {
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
        Дано("локальная база без сетевых зависимостей") { category("Метро", CategoryColor.BLUE) }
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
    private suspend fun hide(name: String) {
        expenses.delete(expenses.search(name).first().single { it.name == name }.id)
    }

    private fun archive() {
        icon("Меню расходов")
        click("Архив")
        waitFor(hasTestTag("archive-search"))
    }

    private fun back() {
        icon("Назад")
        waitFor(hasTestTag("month-total"))
    }

    private fun restore(name: String) {
        val button = hasTestTag("restore-$name")
        waitFor(button)
        ui.onNode(button).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        waitFor(button, 0)
    }

    private fun query(value: String) {
        ui.onNodeWithTag("archive-search").performTextReplacement(value)
    }

    private fun filter(name: String) {
        ui.onNode(hasText(name) and isSelectable()).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun openDrawer() {
        icon("Меню расходов")
        ui.onNodeWithText("Архив").assertIsDisplayed()
    }

    private fun closedDrawer() {
        absent("Архив")
        ui.onNodeWithTag("amount").assertDoesNotExist()
        waitFor(trash, 0)
        see("Июль 2025")
        see("Книга")
        amount("350")
    }

    @Test fun Симметрия_навигации_и_значок_сборки() {
        Дано("пустой декабрь 2026 года") { today(LocalDate.of(2026, 12, 1)) }
        Когда("листаю в январь и обратно") {
            icon("Следующий месяц")
            see("Январь 2027")
            icon("Предыдущий месяц")
            see("Декабрь 2026")
        }
        Тогда("заголовок в центре между симметричными стрелками, меню у итога") {
            val center = bounds("notebook").center.x
            fun rect(title: String) = ui.onNodeWithContentDescription(title).fetchSemanticsNode().boundsInRoot
            val left = rect("Предыдущий месяц").center.x
            val right = rect("Следующий месяц").center.x
            assertEquals(center, (left + right) / 2, 1f)
            assertEquals(center, position("Декабрь 2026").center.x, 1f)
            assertTrue(rect("Меню расходов").right <= position("За месяц").left)
            assertTrue(rect("Меню расходов").top > position("Декабрь 2026").bottom)
        }
        Когда("нажимаю меню") { openDrawer() }
        Тогда("слева заголовок со значком, Архив и Импорт и экспорт") {
            val icon = ui.onNodeWithContentDescription("Значок приложения").assertIsDisplayed()
            assertTrue(icon.fetchSemanticsNode().boundsInRoot.right < position("Потрачено").left)
            see("Архив")
            see("Импорт и экспорт")
            assertTrue(position("Категории").bottom <= position("Импорт и экспорт").top)
            assertTrue(position("Импорт и экспорт").bottom <= position("Архив").top)
        }
    }

    @Test fun Симметрия_в_тёмной_теме() {
        night = true
        Симметрия_навигации_и_значок_сборки()
    }

    @Test fun Архив_в_тёмной_теме() {
        night = true
        Архив_из_журнала()
    }

    @Test fun Закрытие_панели_в_тёмной_теме() {
        night = true
        Закрытие_боковой_панели()
    }

    @Test fun Переход_к_обмену_и_обратно() {
        Дано("журнал за май") { today(LocalDate.of(2025, 6, 1)) }
        Когда("выбран май") { icon("Предыдущий месяц"); see("Май 2025") }
        for (dark in listOf(false, true)) {
            Когда("открываю обмен, тёмная тема — $dark") {
                ui.runOnIdle { night = dark }
                openDrawer()
                click("Импорт и экспорт")
            }
            Тогда("виден импорт без нижнего меню") {
                see("Выбрать файлы")
                ui.onNodeWithTag("panel").assertDoesNotExist()
                ui.onNodeWithTag("add").assertDoesNotExist()
            }
            Когда("экспорт и возврат") { click("Экспорт"); see("Все расходы"); back() }
            Тогда("журнал за май с нижним меню") {
                see("Май 2025"); see("Расходы"); see("Аналитика"); absent("Архив")
            }
        }
    }

    @Test fun Закрытие_боковой_панели() {
        Дано("Книга за 350 рублей") { buy("Книга", "350") }
        val screen = ui.onRoot()
        Когда("свайп вправо из середины журнала") {
            screen.performTouchInput { swipe(center, centerRight) }
        }
        Тогда("панель не открывается") { closedDrawer() }
        Когда("свайп от левого края и обратный свайп") {
            screen.performTouchInput { swipe(Offset(1f, centerY), center) }
            ui.onNodeWithText("Архив").assertIsDisplayed()
            screen.performTouchInput { swipe(center, Offset(1f, centerY)) }
        }
        Тогда("панель закрыта, запись на месте") { closedDrawer() }
        Когда("касание затемнения") {
            openDrawer()
            screen.performTouchInput { click(Offset(width * 0.9f, centerY)) }
        }
        Тогда("касание не передалось журналу") { closedDrawer() }
        Когда("системный возврат") {
            openDrawer()
            ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        }
        Тогда("виден тот же журнал") { closedDrawer() }
    }

    @Test fun Архив_из_журнала() {
        Дано("август 2025") { today(july.plusMonths(1)) }
        Когда("выбран июль и открыт архив") { icon("Предыдущий месяц"); archive() }
        Тогда("архив пуст, возврат к июлю") {
            see("Архив пуст"); back(); see("Июль 2025"); see("Расходы"); see("Аналитика"); absent("Архив")
        }
    }

    @Test fun История_после_перезапуска() {
        Дано("Чай и Кофе удалены в разные дни, Дом удалена") {
            val home = category("Дом")
            buy("Чай", "30", LocalDate.of(2025, 5, 1), setOf(home))
            buy("Кофе", "40", LocalDate.of(2025, 5, 3))
            today(LocalDate.of(2025, 6, 2)); hide("Чай")
            today(LocalDate.of(2025, 6, 5)); hide("Кофе")
            categories.delete(home)
            today(july.plusYears(1))
        }
        Когда("в следующем году архив открыт заново") { restart(); archive() }
        Тогда("группы удаления от новых к старым, даты покупок сохранены") {
            see("Найдено: 2")
            order("5 июня 2025", "Кофе", "03.05.2025", "2 июня 2025", "Чай", "01.05.2025")
            absent("Дом"); absent("Удалить"); see("Восстановить", 2)
        }
    }

    @Test fun Восстановление_из_результатов() {
        Дано("удалено Такси, Дом создана заново") {
            val old = category("Дом")
            buy("Чай", "30")
            buy("Такси", "90", ids = setOf(old, category("Путь")))
            buy("Обед", "80")
            hide("Такси"); categories.delete(old); category("Дом")
        }
        Когда("возвращаю Такси из поиска") {
            amount("110"); archive(); query("так"); see("Найдено: 1"); restore("Такси")
        }
        Тогда("вернулись позиция, действующая категория, сумма и подсказка") {
            see("Нет совпадений"); back(); amount("200"); day("2025-07-03", "200")
            order("Чай", "Такси", "Обед"); see("Путь"); absent("Дом")
            newExpense("Так", "1"); suggestion("Такси"); suggestion("Путь"); suggestion("Дом", 0)
        }
    }

    @Test fun День_стал_короче() {
        Дано("из А, Б, В удалены В и А") {
            for (name in listOf("А", "Б", "В")) buy(name, "10")
            hide("В"); hide("А")
        }
        Когда("возвращена В") { archive(); restore("В") }
        Тогда("А в архиве, в журнале Б и В") { see("А"); see("Найдено: 1"); back(); order("Б", "В") }
    }

    @Test fun Независимость_от_порядка_восстановления() {
        Дано("четыре покупки, средние две удалены") {
            buy("Завтрак", "250"); buy("Такси", "450"); buy("Кофе", "200"); buy("Обед", "600")
            hide("Такси"); hide("Кофе")
        }
        for (pair in listOf(listOf("Такси", "Кофе"), listOf("Кофе", "Такси"))) {
            Когда("журнал открыт повторно") { restart() }
            Тогда("осталось 850") { amount("850"); day("2025-07-03", "850"); order("Завтрак", "Обед") }
            Когда("восстановлены $pair") {
                archive(); pair.forEach(::restore); see("Архив пуст"); back()
            }
            Тогда("порядок прежний и итог 1 500") {
                amount("1 500"); day("2025-07-03", "1 500"); order("Завтрак", "Такси", "Кофе", "Обед")
            }
            if (pair.first() == "Такси") Когда("повторены удаления") {
                deleteExpense("Такси"); deleteExpense("Кофе"); amount("850")
            }
        }
    }

    @Test fun Название_и_точная_сумма() {
        Дано("удалены Кофе, Кофейня и Чай") {
            buy("Кофе", "250"); buy("Кофейня", "250,50"); buy("Чай", "2500")
            hide("Кофе"); hide("Кофейня"); hide("Чай")
        }
        Когда("поиск по части названия") { archive(); query("ОФЕ") }
        Тогда("два совпадения") { see("Найдено: 2"); see("Кофе"); see("Кофейня") }
        Когда("поиск 250") { query("250") }
        Тогда("только Кофе") { see("Найдено: 1"); see("Кофе"); absent("Чай") }
        for (value in listOf("250,5", "250.50")) {
            Когда("введено $value") { query(value) }
            Тогда("только Кофейня") { see("Найдено: 1"); see("Кофейня"); absent("Кофе") }
        }
        Когда("очистка") { icon("Очистить поиск") }
        Тогда("все записи") { see("Найдено: 3") }
    }

    @Test fun Отбор_по_двум_датам_и_категориям() {
        Дано("четыре покупки на границе года") {
            val end = LocalDate.of(2025, 12, 31)
            val food = category("Еда")
            val delivery = category("Доставка")
            buy("Чай", "50", end, setOf(food))
            buy("Обед", "150", end, setOf(food, delivery))
            buy("Посылка", "100", end, setOf(delivery))
            buy("Лампа", "90", end, setOf(category("Дом")))
            today(end.plusDays(1)); hide("Чай"); hide("Обед"); hide("Лампа")
            today(end.plusDays(2)); hide("Посылка")
        }
        Когда("применены диапазоны и две категории") {
            archive(); click("Фильтры")
            input("filter-MIN", "50"); input("filter-MAX", "150")
            for (suffix in listOf("FROM", "TO")) {
                input("filter-BOUGHT_$suffix", "31.12.2025")
                input("filter-DELETED_$suffix", "01.01.2026")
            }
            filter("Еда"); filter("Доставка"); click("Применить")
        }
        Тогда("Чай и Обед без дублей") { see("Найдено: 2"); see("Чай"); see("Обед") }
        Когда("снята дата удаления") { icon("Снять фильтр Дата удаления") }
        Тогда("добавлена Посылка") { see("Найдено: 3"); see("Посылка") }
        Когда("поиск об") { query("об") }
        Тогда("только Обед, сброс сохраняет поиск") {
            see("Найдено: 1"); see("Обед"); click("Сбросить"); see("Найдено: 1"); see("Обед")
        }
    }

    private suspend fun breadAndWater() {
        buy("Вода", "20"); buy("Хлеб", "40", ids = setOf(category("Еда")))
        hide("Вода"); hide("Хлеб")
    }

    @Test fun Без_категории_и_сброс() {
        Дано("Вода без категории и Хлеб с Едой") { breadAndWater() }
        Когда("выбрано Без категории") { archive(); click("Фильтры"); filter("Без категории"); click("Применить") }
        Тогда("только Вода и активный фильтр") { see("Найдено: 1"); see("Вода"); see("Без категории") }
        Когда("добавлена нижняя граница") { click("Фильтры"); input("filter-MIN", "100"); click("Применить") }
        Тогда("нет совпадений, сброс вернёт обе покупки") {
            see("Найдено: 0"); see("Нет совпадений"); click("Сбросить"); see("Найдено: 2"); see("Вода"); see("Хлеб")
        }
    }

    @Test fun Ошибочные_границы() {
        Дано("два результата") { breadAndWater() }
        Когда("обратный диапазон сумм") {
            archive(); see("Найдено: 2"); click("Фильтры")
            input("filter-MIN", "100"); input("filter-MAX", "50"); click("Применить")
        }
        Тогда("ошибка суммы") { see("Проверьте границы суммы"); see("Найдено: 2") }
        Когда("доли копейки") { input("filter-MIN", "1,005"); click("Применить") }
        Тогда("ошибка точности") { see("Проверьте границы суммы"); see("Найдено: 2") }
        Когда("обратный период") {
            input("filter-MIN", ""); input("filter-BOUGHT_FROM", "02.07.2025")
            input("filter-BOUGHT_TO", "01.07.2025"); click("Применить")
        }
        Тогда("ошибка периода, результаты сохранены") { see("Проверьте период"); see("Найдено: 2") }
    }
}
