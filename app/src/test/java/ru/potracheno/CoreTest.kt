package ru.potracheno

import kotlinx.coroutines.flow.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import ru.potracheno.expenses.application.*
import ru.potracheno.expenses.domain.*
import ru.potracheno.categories.application.*
import ru.potracheno.categories.domain.*
import java.time.*
import java.util.UUID

class CoreTest {
    private val now = Instant.parse("2025-07-31T21:30:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val day = LocalDate.of(2024, 2, 29)
    private var zone = ZoneOffset.ofHours(3)
    private val records = mutableMapOf<ExpenseId, Expense>()
    private val directory = mutableMapOf<CategoryId, Category>()
    private var fail = false

    private val hidden = mutableSetOf<ExpenseId>()
    private fun order(date: LocalDate) = DayOrder(records.values.filter { it.expenseDate == date }
        .sortedBy { it.dayPosition }.map { DaySlot(it.id, it.id in hidden) })

    private fun place(ids: List<ExpenseId>) = ids.forEachIndexed { index, id ->
        records[id] = records.getValue(id).copy(dayPosition = index)
    }

    private val store = object : ExpenseStore {
        override fun archived(criteria: ArchiveCriteria) = flowOf(hidden.map { ArchivedExpense(records.getValue(it), now) })
        override fun between(start: LocalDate, endExclusive: LocalDate) =
            flowOf(records.values.filter { it.id !in hidden && it.expenseDate >= start && it.expenseDate < endExclusive })

        override fun matching(prefix: String) = flowOf(records.values.filter { it.id !in hidden && it.name.nameKey().startsWith(prefix) })
        override suspend fun put(expense: Expense, creating: Boolean) {
            check(!fail)
            assertEquals(creating, expense.id !in records)
            val previous = records[expense.id]
            if (previous != null && previous.expenseDate != expense.expenseDate)
                place(order(previous.expenseDate).without(expense.id))
            records[expense.id] = expense.copy(insertionOrder = previous?.insertionOrder ?: records.size + 1L,
                dayPosition = order(expense.expenseDate).positionFor(expense.id))
        }
        override suspend fun reorder(date: LocalDate, visible: List<ExpenseId>) = place(order(date).reorder(visible))
        override suspend fun restore(id: ExpenseId, at: Instant) {
            assertEquals(now, at)
            hidden.remove(id)
        }
        override suspend fun remove(id: ExpenseId, at: Instant) {
            assertEquals(now, at)
            hidden.add(id)
        }
    }
    private val expenses = ManageExpenses(store, clock) { zone }
    private val palette = linkedSetOf<Rgb>()
    private val categoryStore = object : CategoryStore {
        override fun samples() = flowOf(palette.toList())
        override suspend fun addSample(color: Rgb) { check(!fail); palette.add(color) }
        override suspend fun removeSample(color: Rgb) { check(!fail); palette.remove(color) }
        override fun observe() = flowOf(directory.values.toList())
        override suspend fun count(id: CategoryId) = records.values.count { id in it.categories }
        override suspend fun put(category: Category, creating: Boolean) {
            check(!fail)
            assertEquals(creating, category.id !in directory)
            if (directory.values.any { it.id != category.id && it.name.nameKey() == category.name.nameKey() })
                throw DuplicateName()
            directory[category.id] = category
        }
        override suspend fun remove(id: CategoryId, at: Instant) {
            assertEquals(now, at)
            directory.remove(id)
        }
    }

    private val categories = ManageCategories(categoryStore, clock)

    @Test fun periods() {
        val first = LocalDate.of(1, 1, 1)
        val last = LocalDate.of(9999, 12, 31)
        for (scale in Scale.entries) {
            val a = ExpensePeriod(scale, first)
            val b = ExpensePeriod(scale, last)
            assertEquals(first, a.start)
            assertEquals(last.plusDays(1), b.endExclusive)
            assertNull(a.shift(false))
            assertNull(b.shift(true))
        }
        assertThrows(IllegalArgumentException::class.java) { ExpensePeriod(Scale.ALL, last.plusDays(1)) }
        assertThrows(IllegalArgumentException::class.java) { ExpensePeriod(Scale.RANGE, last, last.plusDays(1)) }
        val week = ExpensePeriod(Scale.WEEK, LocalDate.of(2026, 1, 1))
        val monday = LocalDate.of(2025, 12, 29)
        assertEquals(monday, week.start)
        assertEquals(monday.plusDays(7), week.endExclusive)
        assertEquals(monday, ExpensePeriod(Scale.WEEK, monday.plusDays(6)).start)
        assertEquals(monday, ExpensePeriod(Scale.WEEK, monday).start)
        assertEquals(week, week.shift(true)!!.shift(false))
        val month = YearMonth.from(day)
        assertEquals(day, ExpensePeriod.initial(month, day).anchor)
        assertEquals(month.atDay(1), ExpensePeriod.initial(month, first).anchor)
        assertEquals(day.plusDays(1), ExpensePeriod.initial(month, day).endExclusive)
        assertEquals(day.plusMonths(1), ExpensePeriod(Scale.MONTH, day).shift(true)!!.anchor)
        assertEquals(day.minusYears(1), ExpensePeriod(Scale.YEAR, day).shift(false)!!.anchor)
        assertEquals(day.plusDays(1), ExpensePeriod(Scale.RANGE, day).endExclusive)
        assertNull(ExpensePeriod(Scale.RANGE, day).shift(true))
        assertThrows(IllegalArgumentException::class.java) { ExpensePeriod(Scale.RANGE, day, first) }
        assertThrows(IllegalArgumentException::class.java) { ExpensePeriod(Scale.ALL, first.minusDays(1)) }
    }

    @Test fun sharesAndSectors() {
        val tags = (1..8).map { Category(CategoryId(), when (it) {
            1 -> "Без категории"
            2 -> "Прочее"
            else -> "Тема $it"
        }, CategoryColor.BLUE) }
        fun purchase(amount: Long, vararg labels: Category) = Expense(ExpenseId(), "Чай", Money(amount), day,
            labels.map { it.id }.toSet(), now, now)
        val plain = purchase(1)
        val one = purchase(1, tags.first())
        val many = purchase(Long.MAX_VALUE, *tags.toTypedArray()).copy(dayPosition = 1)
        val page = Spending(listOf(many, many, one, plain), tags)
        val max = Long.MAX_VALUE.toBigInteger()
        assertEquals(max + 2.toBigInteger(), page.total)
        assertEquals(max * 8.toBigInteger() + 2.toBigInteger(), page.denominator)
        assertEquals(listOf(one, many), page.groups.first().details().days.single().entries)
        assertEquals(8, page.sectors.map { it.key }.distinct().size)
        assertEquals(listOf("Тема 7", "Тема 8"), page.other.map { it.name })
        assertEquals("25%", page.sectors.single { it.key == GroupKey.Other }.share.percent)
        assertEquals("12,5%", page.sector(page.other.first()).share.percent)
        assertEquals(2, page.sectors.count { it.name == "Прочее" })
        val equal = Spending(listOf(plain, one), tags)
        assertEquals(GroupKey.Untagged, equal.groups.first().key)
        assertEquals(GroupKey.Untagged, Spending(listOf(one, plain), tags).groups.first().key)
        for (count in 6..7) {
            val summary = Spending(listOf(many, plain), tags.take(count))
            assertEquals(count + 1, summary.sectors.size)
            assertEquals(count - 6, summary.other.size)
        }
        assertTrue(Spending(emptyList(), tags).sectors.isEmpty())
        assertEquals("33,3%", Share(1.toBigInteger(), 3.toBigInteger()).percent)
        assertEquals("6,3%", Share(1.toBigInteger(), 16.toBigInteger()).percent)
    }

    @Test fun analyticsUpdates() = runBlocking {
        val tag = Category(CategoryId(), "Еда", Rgb(1))
        val labels = MutableStateFlow(listOf(tag))
        val tea = Expense(ExpenseId(), "Чай", Money(101), day, setOf(tag.id), now, now)
        val data = MutableStateFlow(listOf(tea))
        val scenario = ObserveSpending(object : ExpenseStore by store {
            override fun between(start: LocalDate, endExclusive: LocalDate): Flow<List<Expense>> {
                assertEquals(day, start)
                assertEquals(day.plusDays(1), endExclusive)
                return data
            }
        }, object : CategoryStore by categoryStore {
            override fun observe() = labels
        })
        scenario.observe(ExpensePeriod(Scale.RANGE, day)).take(4).withIndex().collect { (step, page) ->
            val group = page.groups.single()
            when (step) {
                0 -> { assertEquals(tag, group.category); labels.value = listOf(tag.copy(color = Rgb(2))) }
                1 -> { assertEquals(Rgb(2), group.category!!.color); data.value = listOf(tea.copy(categories = emptySet())) }
                2 -> { assertNull(group.category); data.value = listOf(tea.copy(id = ExpenseId(), money = Money(50))) }
                3 -> assertEquals(50.toBigInteger(), page.total)
            }
        }
    }

    @Test fun categoryAppearance() = runBlocking {
        assertEquals(12, CategoryColor.entries.size)
        assertEquals(96, IconKey.entries.size)
        assertThrows(IllegalArgumentException::class.java) { IconKey.valueOf("other") }
        assertThrows(IllegalArgumentException::class.java) { Rgb(-1) }
        assertThrows(IllegalArgumentException::class.java) { Rgb(0x1000000) }
        assertEquals("#000000", Rgb(0).name)
        assertEquals("#FFFFFF", Rgb(0xffffff).name)
        val pink = Rgb(0xffb4a2)
        val first = categories.save(null, "Кафе", pink, IconKey.LOCAL_CAFE)
        val second = categories.save(null, "Кофе", pink)
        assertNull(second.icon)
        categories.addSample(pink)
        categories.addSample(Rgb(42))
        categories.addSample(pink)
        assertEquals(listOf(pink, Rgb(42)), categories.samples().first())
        categories.removeSample(pink)
        assertEquals(listOf(Rgb(42)), categories.samples().first())
        assertEquals(listOf(first, second), categories.all().first())
        assertEquals(first.copy(icon = null), categories.save(first.id, first.name, pink))
        fail = true
        assertTrue(runCatching { categories.addSample(pink) }.isFailure)
        assertTrue(runCatching { categories.removeSample(Rgb(42)) }.isFailure)
        assertTrue(runCatching { categories.save(first.id, "Чай", Rgb(0)) }.isFailure)
        assertEquals(second, categories.all().first().last())
    }

    @Test fun positionsAndRestoration() = runBlocking {
        suspend fun entries() = expenses.journal(YearMonth.from(day)).first().days.single().entries
        val draft = Draft(day, "1", "Чай")
        repeat(4) { expenses.save(draft) }
        val ids = entries().map { it.id }
        for (pair in listOf(ids.slice(1..2), ids.slice(1..2).reversed())) {
            expenses.delete(ids[1])
            expenses.delete(ids[2])
            assertEquals("200", Day(day, entries()).total.toString())
            assertTrue(runCatching { expenses.reorder(day, ids) }.isFailure)
            pair.forEach { expenses.restore(it); expenses.restore(it) }
            assertEquals(ids, entries().map { it.id })
        }
        assertTrue(runCatching { expenses.reorder(day.plusDays(1), ids) }.isFailure)
        assertTrue(runCatching { expenses.reorder(day, ids.dropLast(1) + ids.first()) }.isFailure)
        expenses.delete(ids[1])
        repeat(2) { expenses.reorder(day, listOf(ids[3], ids[2], ids[0])) }
        expenses.restore(ids[1])
        assertEquals(listOf(ids[3], ids[1], ids[2], ids[0]), entries().map { it.id })
        assertEquals(ids[3], expenses.search("ч").first().single().id)
        assertEquals("400", Day(day, entries()).total.toString())
        ids.forEach { expenses.delete(it) }
        expenses.save(draft)
        assertEquals(4, entries().single().dayPosition)
        expenses.restore(ids[0])
        assertEquals(listOf(3, 4), entries().map { it.dayPosition })
    }

    @Test fun archiveBounds() = runBlocking {
        fun criteria(vararg fields: Pair<Bound, String>) = ArchiveFilters(fields.toMap()).criteria(" 250,5 ", zone)
        val empty = criteria()
        assertNull(empty.min)
        assertNull(empty.boughtTo)
        assertNull(empty.deletedBefore)
        assertEquals(25050L, empty.exactKopecks)
        assertEquals("офе", ArchiveFilters().criteria(" ОФЕ ", zone).substring)
        for (invalid in listOf("1,005", "92233720368547758.08", "-1", "0")) {
            assertThrows(InvalidBound::class.java) { criteria(Bound.MIN to invalid) }
        }
        for (invalid in listOf("31.02.2025", "01.01.0000", "01.01.+10000", "вчера")) {
            assertThrows(InvalidBound::class.java) { criteria(Bound.BOUGHT_FROM to invalid) }
        }
        val lower = mapOf(Bound.MIN to "100", Bound.BOUGHT_FROM to "31.12.2025", Bound.DELETED_FROM to "31.12.2025")
        val upper = mapOf(Bound.MAX to "100", Bound.BOUGHT_TO to "31.12.2025", Bound.DELETED_TO to "31.12.2025")
        assertNull(ArchiveFilters(lower).criteria("", zone).max)
        assertNull(ArchiveFilters(upper).criteria("", zone).min)
        assertEquals(Instant.parse("2025-12-31T21:00:00Z"), ArchiveFilters(lower + upper).criteria("", zone).deletedBefore)
        for (bound in upper.keys) {
            val invalid = upper + (bound to if (bound == Bound.MAX) "99" else "30.12.2025")
            val error = assertThrows(InvalidBound::class.java) { ArchiveFilters(lower + invalid).criteria("", zone) }
            assertEquals(bound, error.field)
        }
        val summer = ArchiveFilters(mapOf(Bound.DELETED_FROM to "30.03.2025", Bound.DELETED_TO to "30.03.2025"))
            .criteria("", ZoneId.of("Europe/Berlin"))
        assertEquals(23, Duration.between(summer.deletedFrom, summer.deletedBefore).toHours())
        expenses.save(Draft(day, "1", "Чай"))
        expenses.delete(records.keys.single())
        assertEquals(now, expenses.archive("", ArchiveFilters()).first().entries.single().deletedAt)
        zone = ZoneOffset.UTC
        assertEquals(zone, expenses.archive("", ArchiveFilters()).first().zone)
    }

    @Test fun amounts() {
        mapOf("391" to 39100L, "1250,5" to 125050L, "1250.50" to 125050L,
            "0,01" to 1L, " 0001.2 " to 120L, "92233720368547758,07" to Long.MAX_VALUE
        ).forEach { (text, value) -> assertEquals(Money(value), Money.parse(text)) }
        listOf("", " ", "0", "0.00", "-1", "1,", ".5", "1.2.3", "1,005", "1e2",
            "92233720368547758.08", "9".repeat(80)).forEach { assertNull(it, Money.parse(it)) }
        assertThrows(IllegalArgumentException::class.java) { Money(0) }
    }

    @Test fun namesAndCategories() = runBlocking {
        val food = categories.save(null, " Еда ", CategoryColor.GREEN)
        assertEquals(4, food.id.value.version())
        assertEquals("Еда", food.name)
        assertEquals("еда", " еДА ".nameKey())
        val home = categories.save(null, "Дом", CategoryColor.RED)
        assertNotEquals(food.id, home.id)
        assertTrue(runCatching { categories.save(null, " ", CategoryColor.BLUE) }.exceptionOrNull() is EmptyName)
        assertTrue(runCatching { categories.save(null, " еДА ", CategoryColor.RED) }.exceptionOrNull() is DuplicateName)
        assertTrue(runCatching { categories.save(home.id, "еда", CategoryColor.RED) }.exceptionOrNull() is DuplicateName)
        assertEquals(home, directory[home.id])
        assertEquals(food.id, categories.save(food.id, "ЕДА", CategoryColor.BLUE).id)
        assertEquals(2, categories.all().first().size)
        assertThrows(IllegalArgumentException::class.java) { food.copy(name = " ") }
        assertThrows(IllegalArgumentException::class.java) { food.copy(name = " Еда") }
        val selection = setOf(home.id, food.id, home.id)
        expenses.save(Draft(day, "10", " Чай ", selection))
        assertEquals(2, records.values.single().categories.size)
        assertEquals(1, categories.count(home.id))
        categories.delete(home.id)
        assertEquals(food.id, categories.all().first().single().id)
    }

    @Test fun exactTotalsAndDates() = runBlocking {
        val draft = Draft(day, "92233720368547758,07", "Чай", setOf(CategoryId(), CategoryId()))
        repeat(2) { expenses.save(draft) }
        val entries = records.values.toList()
        assertNotEquals(entries[0].id, entries[1].id)
        assertEquals("18446744073709551614", Journal(entries + entries).total.toString())
        expenses.save(draft.copy(date = day.minusDays(1), amount = "1"))
        expenses.save(draft.copy(date = day.plusDays(1)))
        val feb = expenses.journal(YearMonth.from(day)).first()
        assertEquals(listOf(day, day.minusDays(1)), feb.days.map { it.date })
        assertEquals("18446744073709551614", feb.days.first().total.toString())
        val december = YearMonth.of(2025, 12)
        expenses.save(draft.copy(date = december.atEndOfMonth(), amount = "100"))
        expenses.save(draft.copy(date = december.plusMonths(1).atDay(1), amount = "20"))
        val old = records.values.first { it.expenseDate == december.atEndOfMonth() }
        expenses.save(draft.copy(original = old, amount = "90,5", date = old.expenseDate.plusDays(1)))
        assertEquals("0", expenses.journal(december).first().total.toString())
        assertEquals("11050", expenses.journal(december.plusMonths(1)).first().total.toString())
        expenses.delete(old.id)
        assertEquals("2000", expenses.journal(december.plusMonths(1)).first().total.toString())
    }

    @Test fun timestampsAndRollback() = runBlocking {
        assertEquals("2025-08-01", expenses.today().toString())
        zone = ZoneOffset.UTC
        assertEquals("2025-07-31", expenses.today().toString())
        val draft = Draft(day, "12", " Чай ")
        expenses.save(draft)
        val old = records.values.single()
        assertEquals(4, old.id.value.version())
        assertEquals("Чай", old.name)
        assertEquals(day, old.expenseDate)
        assertEquals(now, old.createdAt)
        assertEquals(now, old.updatedAt)
        assertThrows(IllegalArgumentException::class.java) { old.copy(name = "") }
        assertThrows(IllegalArgumentException::class.java) { old.copy(name = " Чай") }
        val later = ManageExpenses(store, Clock.offset(clock, Duration.ofSeconds(2))) { zone }
        val edit = draft.copy(original = old, categories = setOf(CategoryId()), amount = "1")
        assertEquals(old, records.values.single())
        fail = true
        assertTrue(runCatching { later.save(edit) }.isFailure)
        assertEquals(old, records.values.single())
        fail = false
        later.save(edit)
        assertEquals(old.copy(money = Money(100), categories = edit.categories, updatedAt = now.plusSeconds(2)), records.values.single())
        for ((amount, name) in listOf("" to " ", "0" to "Чай", "1" to " ")) {
            val error = runCatching { expenses.save(Draft(day, amount, name)) }.exceptionOrNull() as InvalidFields
            assertEquals(amount != "1", error.amount)
            assertEquals(name.isBlank(), error.name)
        }
        assertEquals(1, records.size)
    }

    @Test fun latestMatch() = runBlocking {
        val first = Draft(day, "1", "Лавка", setOf(CategoryId()))
        expenses.save(first)
        val old = records.values.single()
        expenses.save(first.copy(name = "ЛАВКА", categories = emptySet()))
        val latest = records.values.last()
        expenses.save(first.copy(date = day.minusDays(1)))
        expenses.save(first.copy(name = "Лавка книг"))
        expenses.save(first.copy(original = old, amount = "2"))
        val results = expenses.search(" лав ").first()
        assertEquals(2, results.size)
        assertEquals(latest, results.last())
        assertEquals(0L, Expense(old.id, old.name, old.money, day, old.categories, now, now).insertionOrder)
        val high = old.copy(id = ExpenseId(UUID(99, 99)))
        val low = latest.copy(id = ExpenseId(UUID(0, 0)))
        assertEquals(low, suggestions(listOf(high, low)).single())
        expenses.delete(latest.id)
        assertEquals(first.categories, expenses.search("ЛАВ").first().last().categories)
        assertTrue(expenses.search(" ").first().isEmpty())
        assertTrue(expenses.search("ав").first().isEmpty())
    }
}
