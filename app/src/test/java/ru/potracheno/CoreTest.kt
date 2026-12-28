package ru.potracheno

import kotlinx.coroutines.flow.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import ru.potracheno.expenses.application.*
import ru.potracheno.expenses.domain.*
import ru.potracheno.tags.application.*
import ru.potracheno.tags.domain.*
import java.time.*
import java.util.UUID

class CoreTest {
    private val now = Instant.parse("2025-07-31T21:30:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val day = LocalDate.of(2024, 2, 29)
    private var zone = ZoneOffset.ofHours(3)
    private val records = mutableMapOf<ExpenseId, Expense>()
    private val directory = mutableMapOf<TagId, Tag>()
    private var fail = false

    private val store = object : ExpenseStore {
        override fun between(start: LocalDate, endExclusive: LocalDate) =
            flowOf(records.values.filter { it.expenseDate >= start && it.expenseDate < endExclusive })

        override fun matching(prefix: String) = flowOf(records.values.filter { it.name.nameKey().startsWith(prefix) })
        override suspend fun put(expense: Expense, creating: Boolean) {
            check(!fail)
            assertEquals(creating, expense.id !in records)
            records[expense.id] = if (creating) expense.copy(insertionOrder = records.size + 1L) else expense
        }
        override suspend fun remove(id: ExpenseId, at: Instant) {
            assertEquals(now, at)
            records.remove(id)
        }
    }
    private val expenses = ManageExpenses(store, clock) { zone }
    private val tags = ManageTags(object : TagStore {
        override fun observe() = flowOf(directory.values.toList())
        override suspend fun count(id: TagId) = records.values.count { id in it.tags }
        override suspend fun put(tag: Tag, creating: Boolean) {
            assertEquals(creating, tag.id !in directory)
            if (directory.values.any { it.id != tag.id && it.name.nameKey() == tag.name.nameKey() })
                throw DuplicateName()
            directory[tag.id] = tag
        }
        override suspend fun remove(id: TagId, at: Instant) {
            assertEquals(now, at)
            directory.remove(id)
        }
    }, clock)

    @Test fun amounts() {
        mapOf("391" to 39100L, "1250,5" to 125050L, "1250.50" to 125050L,
            "0,01" to 1L, " 0001.2 " to 120L, "92233720368547758,07" to Long.MAX_VALUE
        ).forEach { (text, value) -> assertEquals(Money(value), Money.parse(text)) }
        listOf("", " ", "0", "0.00", "-1", "1,", ".5", "1.2.3", "1,005", "1e2",
            "92233720368547758.08", "9".repeat(80)).forEach { assertNull(it, Money.parse(it)) }
        assertThrows(IllegalArgumentException::class.java) { Money(0) }
    }

    @Test fun namesAndTags() = runBlocking {
        val food = tags.save(null, " Еда ", TagColor.GREEN)
        assertEquals(4, food.id.value.version())
        assertEquals("Еда", food.name)
        assertEquals("еда", " еДА ".nameKey())
        val home = tags.save(null, "Дом", TagColor.RED)
        assertNotEquals(food.id, home.id)
        assertTrue(runCatching { tags.save(null, " ", TagColor.BLUE) }.exceptionOrNull() is EmptyName)
        assertTrue(runCatching { tags.save(null, " еДА ", TagColor.RED) }.exceptionOrNull() is DuplicateName)
        assertTrue(runCatching { tags.save(home.id, "еда", TagColor.RED) }.exceptionOrNull() is DuplicateName)
        assertEquals(home, directory[home.id])
        assertEquals(food.id, tags.save(food.id, "ЕДА", TagColor.BLUE).id)
        assertEquals(2, tags.all().first().size)
        assertThrows(IllegalArgumentException::class.java) { food.copy(name = " ") }
        assertThrows(IllegalArgumentException::class.java) { food.copy(name = " Еда") }
        val selection = setOf(home.id, food.id, home.id)
        expenses.save(Draft(day, "10", " Чай ", selection))
        assertEquals(2, records.values.single().tags.size)
        assertEquals(1, tags.count(home.id))
        tags.delete(home.id)
        assertEquals(food.id, tags.all().first().single().id)
    }

    @Test fun exactTotalsAndDates() = runBlocking {
        val draft = Draft(day, "92233720368547758,07", "Чай", setOf(TagId(), TagId()))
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
        val edit = draft.copy(original = old, tags = setOf(TagId()), amount = "1")
        assertEquals(old, records.values.single())
        fail = true
        assertTrue(runCatching { later.save(edit) }.isFailure)
        assertEquals(old, records.values.single())
        fail = false
        later.save(edit)
        assertEquals(old.copy(money = Money(100), tags = edit.tags, updatedAt = now.plusSeconds(2)), records.values.single())
        for ((amount, name) in listOf("" to " ", "0" to "Чай", "1" to " ")) {
            val error = runCatching { expenses.save(Draft(day, amount, name)) }.exceptionOrNull() as InvalidFields
            assertEquals(amount != "1", error.amount)
            assertEquals(name.isBlank(), error.name)
        }
        assertEquals(1, records.size)
    }

    @Test fun latestMatch() = runBlocking {
        val first = Draft(day, "1", "Лавка", setOf(TagId()))
        expenses.save(first)
        val old = records.values.single()
        expenses.save(first.copy(name = "ЛАВКА", tags = emptySet()))
        val latest = records.values.last()
        expenses.save(first.copy(date = day.minusDays(1)))
        expenses.save(first.copy(name = "Лавка книг"))
        expenses.save(first.copy(original = old, amount = "2"))
        val results = expenses.search(" лав ").first()
        assertEquals(2, results.size)
        assertEquals(latest, results.last())
        assertEquals(0L, Expense(old.id, old.name, old.money, day, old.tags, now, now).insertionOrder)
        val high = old.copy(id = ExpenseId(UUID(99, 99)))
        val low = latest.copy(id = ExpenseId(UUID(0, 0)))
        assertEquals(low, suggestions(listOf(high, low)).single())
        expenses.delete(latest.id)
        assertEquals(first.tags, expenses.search("ЛАВ").first().last().tags)
        assertTrue(expenses.search(" ").first().isEmpty())
        assertTrue(expenses.search("ав").first().isEmpty())
    }
}

