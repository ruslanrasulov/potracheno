package ru.potracheno

import androidx.compose.ui.graphics.luminance
import ru.potracheno.adapter.`in`.AnalyticsViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*
import ru.potracheno.adapter.`in`.JournalModel
import ru.potracheno.adapter.`in`.ink
import ru.potracheno.adapter.`in`.rubles
import ru.potracheno.expenses.application.*
import ru.potracheno.expenses.domain.*
import ru.potracheno.categories.domain.CategoryColor
import java.time.*

@OptIn(ExperimentalCoroutinesApi::class)
class ModelTest {
    @Test fun sceneDeadlineSurvivesRecomposition() {
        var time = 5000L
        val scene = ru.potracheno.app.SceneTimer { time }
        assertFalse(scene.showing)
        assertEquals(1500L, scene.remaining())
        assertTrue(scene.showing)
        time += 1499
        assertEquals(1L, scene.remaining())
        time++
        assertEquals(0L, scene.remaining())
        scene.close()
        scene.close()
        assertTrue(scene.closed)
        assertFalse(scene.showing)
        assertEquals(0L, scene.remaining())
    }

    @Test fun customContrast() {
        for (code in listOf(0, 0x757575, 0x767676, 0x777777, 0xFFFFFF, 0xFFB4A2)) {
            for (dark in listOf(true, false)) {
                val ink = ru.potracheno.categories.domain.Rgb(code).ink(dark)
                val a = ink.background.luminance()
                val b = ink.text.luminance()
                assertTrue((maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05) >= 4.5)
            }
        }
    }

    private val dispatcher = StandardTestDispatcher()
    private val day = LocalDate.of(2025, 7, 3)
    private var writes = 0
    private val service = object : Expenses {
        override fun archive(query: String, filters: ArchiveFilters) = flow {
            delay(if (query == "Ч") 100 else 10)
            emit(ArchivePage(ZoneOffset.UTC, emptyList()))
        }
        override fun today() = day
        override fun journal(month: YearMonth) = flowOf(Journal(emptyList()))
        override suspend fun restore(id: ExpenseId) = Unit
        override suspend fun reorder(date: LocalDate, visible: List<ExpenseId>) = Unit
        override suspend fun delete(id: ExpenseId) = Unit
        override suspend fun save(draft: Draft) {
            writes++
            delay(10)
            check(writes > 1)
        }
        override fun search(query: String) = flow {
            delay(if (query == "Ч") 100 else 10)
            emit(listOf(Expense(ExpenseId(), query, Money(1), day, emptySet(), Instant.EPOCH, Instant.EPOCH)))
        }
    }

    @Before fun setup() { Dispatchers.setMain(dispatcher) }
    @After fun reset() { Dispatchers.resetMain() }

    @Test fun failedWriteKeepsDraftAndIgnoresDoubleTap() = runTest(dispatcher) {
        val model = JournalModel(service)
        model.open()
        val state = model.form.value!!
        val draft = state.draft.copy(amount = "123", name = "Книга")
        model.change(state.copy(draft = draft))
        model.submit()
        model.submit()
        model.dismiss()
        advanceUntilIdle()
        assertEquals(1, writes)
        assertEquals(draft, model.form.value!!.draft)
        assertNotNull(model.form.value!!.error)
        model.submit()
        advanceUntilIdle()
        assertNull(model.form.value)
        assertEquals(2, writes)
    }

    @Test fun staleMatchesCannotReplaceCurrentResults() = runTest(dispatcher) {
        val model = JournalModel(service)
        model.open()
        model.name("Ч")
        runCurrent()
        model.name("Чай")
        advanceUntilIdle()
        assertEquals("Чай", model.suggestions.value.single().name)
        model.name("Ч")
        assertTrue(model.suggestions.value.isEmpty())
        model.dismiss()
        advanceUntilIdle()
        assertTrue(model.suggestions.value.isEmpty())
    }

    @Test fun latestArchiveRequestAndDraft() = runTest(dispatcher) {
        val model = JournalModel(service)
        backgroundScope.launch { model.archive.collect() }
        model.query("Ч")
        runCurrent()
        model.query("Чай")
        advanceTimeBy(20)
        assertEquals("Чай", model.archive.value!!.first.query)
        model.applyFilters(ArchiveFilters(mapOf(Bound.MIN to "1,005")))
        assertEquals(Bound.MIN, model.filterDraft.value!!.error)
        assertEquals(ArchiveFilters(), model.archiveRequest.value.filters)
        model.applyFilters(ArchiveFilters(uncategorized = true))
        advanceTimeBy(200)
        assertNull(model.filterDraft.value)
        assertEquals(model.archiveRequest.value, model.archive.value!!.first)
    }

    @Test fun sessionAndLatestPeriod() = runTest(dispatcher) {
        val expense = Expense(ExpenseId(), "Чай", Money(100), day, emptySet(), Instant.EPOCH, Instant.EPOCH)
        val rows = MutableStateFlow(listOf(expense))
        val port = Analytics { period -> rows.map {
            Spending(if (period.scale == Scale.YEAR) it else emptyList(), emptyList())
        } }
        val model = AnalyticsViewModel(port, service)
        backgroundScope.launch { model.page.collect() }
        val july = YearMonth.from(day)
        model.enter(july)
        assertEquals(day, model.period.value!!.anchor)
        model.change(ExpensePeriod(Scale.WEEK, day))
        runCurrent()
        val year = ExpensePeriod(Scale.YEAR, day)
        model.change(year)
        model.change(null)
        model.enter(july.plusMonths(1))
        assertEquals(year, model.page.filterNotNull().first { it.period == year }.period)
        model.select(GroupKey.Untagged)
        model.page.filterNotNull().first { it.details != null }
        rows.value = emptyList()
        assertNull(model.page.filterNotNull().first { it.spending.groups.isEmpty() }.selection)
        rows.value = listOf(expense)
        assertNull(model.page.filterNotNull().first { it.spending.groups.isNotEmpty() }.selection)
        val next = AnalyticsViewModel(port, service)
        next.enter(july.plusMonths(1))
        assertEquals(day.plusMonths(1).withDayOfMonth(1), next.period.value!!.start)
    }

    @Test fun paletteAndAmounts() {
        for (color in CategoryColor.entries) for (dark in listOf(false, true)) {
            val ink = color.ink(dark)
            val a = ink.background.luminance()
            val b = ink.text.luminance()
            assertTrue("$color $dark", (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f) >= 4.5f)
        }
        assertEquals("1 250,50", 125050.toBigInteger().rubles())
        assertEquals("391", 39100.toBigInteger().rubles())
        assertEquals("0", 0.toBigInteger().rubles())
    }
}
