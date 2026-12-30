package ru.potracheno

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import ru.potracheno.categories.domain.*
import ru.potracheno.expenses.application.*
import ru.potracheno.expenses.domain.*
import java.time.*

class TransferTest : TransferStore, Documents {
    private val clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC)
    private val service = TransferExpenses(this, this, clock) { CategoryColor.BLUE }
    private val jan = YearMonth.of(2025, 1)
    private val dec = jan.minusMonths(1)
    private val food = CategoryId()
    private val categories = mutableMapOf("еда" to food)
    private val stored = mutableMapOf<YearMonth, MonthlyFile>()
    private val files = mutableMapOf<String, CheckedFile>()
    private val folder = mutableMapOf<String, String>()
    private val written = mutableListOf<String>()
    private val failures = mutableMapOf<YearMonth, Exception>()

    private fun file(name: String, month: YearMonth, errors: List<String> = emptyList()) {
        val expense = Expense(ExpenseId(), "Чай", Money(100), month.atDay(1), emptySet(), Instant.EPOCH, Instant.EPOCH)
        val data = MonthlyFile(month, listOf(Item(expense, listOf(" еДА ", " Дом ", "дом"))), listOf("Итог"))
        files[name] = CheckedFile(name, month, data, errors)
    }

    override suspend fun counts() = stored.mapValues { it.value.items.size }
    override suspend fun snapshot(month: YearMonth) = stored[month] ?: MonthlyFile(month, emptyList())
    override suspend fun activeKeys() = categories.keys
    override suspend fun replace(plan: Replacement, at: Instant, create: (String) -> Category): Int {
        val month = plan.data.month
        failures[month]?.let { throw it }
        if (snapshot(month) != plan.previous) throw StaleMonth()
        val (new, entries) = plan.resolve(categories, at, create)
        new.forEach {
            assertEquals("Дом", it.name)
            assertNull(it.icon)
            assertEquals(CategoryColor.BLUE, it.color)
            categories[it.name.nameKey()] = it.id
        }
        assertEquals(setOf(food, categories["дом"]), entries.single().categories)
        stored[month] = plan.data
        return new.size
    }
    override suspend fun read(reference: String) = files.getValue(reference)
    override fun filename(month: YearMonth) = "$month.txt"
    override suspend fun contents(folder: String) = this.folder
    override suspend fun write(folder: String, data: MonthlyFile, existing: String?) {
        assertEquals(this.folder[filename(data.month)], existing)
        failures[data.month]?.let { throw it }
        written += filename(data.month)
    }

    @Test fun rejectMissingPayload() = runBlocking {
        val invalid = CheckedFile("empty", jan)
        files["empty"] = invalid
        val defaults = TransferExpenses(this@TransferTest, this@TransferTest, clock)
        assertTrue(runCatching { defaults.prepare(listOf("empty")) }.exceptionOrNull() is IllegalStateException)
        val invalidPlan = Replacement(invalid, snapshot(jan))
        assertTrue(runCatching { invalidPlan.data }.exceptionOrNull() is IllegalStateException)
    }

    @Test fun conflicts() = runBlocking {
        file("a", jan)
        file("b", jan, listOf("Строка 3"))
        files["c"] = CheckedFile("c", errors = listOf("Нет доступа"))
        files["d"] = files.getValue("c").copy(name = "d")
        val rejected = service.prepare(files.keys.toList())
        assertEquals(0, rejected.newCategories)
        assertTrue(rejected.files.take(2).all { it.errors.last().contains("a, b") })
        file("e", jan.plusYears(1))
        val plan = service.prepare(files.keys.toList())
        assertEquals(1, plan.accepted.size)
        assertEquals(1, plan.newCategories)
        assertEquals(2, plan.files[1].errors.size)
        assertEquals("Итог", plan.files[1].data!!.warnings.single())
        assertTrue(stored.isEmpty())
        val report = service.importFiles(plan, true)
        assertEquals(4, report.count { it.error != null })
        assertEquals(listOf("a", "b", "e"), report.filter { it.warnings == listOf("Итог") }.map { it.name })
    }

    @Test fun replace() = runBlocking {
        file("a", jan)
        file("b", dec)
        val plan = service.prepare(files.keys.toList())
        assertEquals(2, plan.additions)
        assertEquals(0, plan.archived)
        assertEquals(1, plan.newCategories)
        assertTrue(service.importFiles(plan, false).isEmpty())
        assertTrue(stored.isEmpty())
        failures[jan] = Exception()
        val report = service.importFiles(plan, true)
        assertNotNull(report.first().error)
        assertTrue(report.all { it.warnings == listOf("Итог") })
        assertEquals(1, report.last().created)
        failures.clear()
        assertTrue(service.importFiles(plan, true).last().error!!.contains("изменились"))
        val repeat = service.prepare(files.keys.toList())
        assertEquals(2, repeat.archived)
        assertEquals(0, repeat.newCategories)
        assertEquals(2, service.importFiles(repeat, true).sumOf { it.archived })
        failures[jan] = CancellationException()
        try { service.importFiles(repeat, true); fail() } catch (_: CancellationException) {}
    }

    @Test fun export() = runBlocking {
        assertTrue(service.periods().isEmpty())
        assertTrue(service.prepareExport("/", emptySet()).files.isEmpty())
        file("a", jan)
        file("b", dec)
        service.importFiles(service.prepare(files.keys.toList()), true)
        assertEquals(mapOf(jan to 1, dec to 1), service.periods())
        suspend fun prepare() = service.prepareExport("/", setOf(jan, dec, jan.plusMonths(1)))
        assertEquals(2, service.export(prepare(), false).size)
        written.clear()
        folder[filename(dec)] = "id"
        folder["other"] = "untouched"
        val plan = prepare()
        assertEquals(1, plan.conflicts.size)
        assertTrue(service.export(plan, false).isEmpty())
        assertTrue(written.isEmpty())
        for (error in listOf(SecurityException(), IllegalStateException(), Exception())) {
            failures[jan] = error
            assertNotNull(service.export(plan, true).last().error)
        }
        assertEquals(List(3) { filename(dec) }, written)
        failures[dec] = CancellationException()
        try { service.export(plan, true); fail() } catch (_: CancellationException) {}
    }
}
