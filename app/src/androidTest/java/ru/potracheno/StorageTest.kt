package ru.potracheno

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import ru.potracheno.adapter.out.*
import ru.potracheno.expenses.application.*
import ru.potracheno.expenses.domain.*
import ru.potracheno.tags.application.*
import ru.potracheno.tags.domain.*
import java.time.*
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class StorageTest {
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = "test-${UUID.randomUUID()}.db"
    private val now = Instant.parse("2025-07-31T21:30:00.123Z")
    private val day = LocalDate.of(2025, 8, 1)
    private val month = YearMonth.from(day)
    private val draft = Draft(day, "30", "Чай")
    private var zone = ZoneOffset.ofHours(3)
    private var clock = Clock.fixed(now, ZoneOffset.UTC)
    private lateinit var db: JournalDatabase
    private val dao get() = db.dao()
    private val store get() = RoomExpenses(db)
    private val expenses get() = ManageExpenses(store, clock) { zone }
    private val tags get() = ManageTags(RoomTags(db), clock)

    @Before fun open() {
        db = Room.databaseBuilder(context, JournalDatabase::class.java, file).build()
    }

    private fun restart() {
        db.close()
        open()
    }

    @After fun close() {
        db.close()
        context.deleteDatabase(file)
    }

    @Test fun emptyInstallAndPalette() = runBlocking {
        assertTrue(tags.all().first().isEmpty())
        assertTrue(expenses.journal(month).first().days.isEmpty())
        val palette = TagColor.entries.map { tags.save(null, it.name, it) }
        restart()
        assertEquals(palette.toSet(), tags.all().first().toSet())
        palette.forEach { assertEquals(it.color.name, dao.tag(it.id.value.toString())!!.color) }
        assertTrue(runCatching { tags.save(null, " green ", TagColor.RED) }.exceptionOrNull() is DuplicateName)
        assertEquals(12, tags.all().first().size)
    }

    @Test fun atomicEditAndTransfer() = runBlocking {
        val food = tags.save(null, "Еда", TagColor.GREEN)
        expenses.save(draft.copy(tags = setOf(food.id)))
        val august = expenses.journal(month)
        val old = august.first().days.single().entries.single()
        val key = old.id.value.toString()
        assertEquals(listOf(Link(key, food.id.value.toString())), dao.links(key))
        assertEquals(now.toEpochMilli(), dao.expense(key)!!.createdAt)
        assertEquals(day.toEpochDay(), dao.expense(key)!!.expenseDate)
        assertEquals(now, old.updatedAt)
        zone = ZoneOffset.UTC
        clock = Clock.offset(clock, Duration.ofSeconds(1))
        val edit = draft.copy(original = old, date = day.minusDays(1), amount = "42")
        val failure = runCatching { expenses.save(edit.copy(tags = setOf(TagId()))) }.exceptionOrNull()
        assertTrue(failure.toString(), failure is SQLiteConstraintException)
        restart()
        assertEquals(old, augustAfterRestart())
        assertTrue(expenses.journal(month.minusMonths(1)).first().days.isEmpty())
        val before = expenses.journal(month)
        val after = expenses.journal(month.minusMonths(1))
        assertEquals(old, before.first().days.single().entries.single())
        assertTrue(after.first().days.isEmpty())
        val cleared = async { withTimeout(10000) { before.first { it.days.isEmpty() } } }
        val added = async { withTimeout(10000) { after.first { it.days.isNotEmpty() } } }
        expenses.save(edit.copy(tags = setOf(food.id)))
        assertTrue(cleared.await().days.isEmpty())
        val changed = added.await().days.single().entries.single()
        assertEquals(old.copy(money = Money(4200), expenseDate = day.minusDays(1), updatedAt = clock.instant()), changed)
        restart()
        assertEquals(changed, expenses.journal(month.minusMonths(1)).first().days.single().entries.single())
    }

    private suspend fun augustAfterRestart() = expenses.journal(month).first().days.single().entries.single()

    @Test fun softDeletesAndReuse() = runBlocking {
        val home = tags.save(null, "Дом", TagColor.RED)
        val food = tags.save(null, "Еда", TagColor.GREEN)
        expenses.save(draft.copy(tags = setOf(home.id, food.id)))
        expenses.save(draft.copy(name = "Лампа", amount = "70", tags = setOf(home.id)))
        val lamp = expenses.search("Ла").first().single()
        val tea = expenses.search("Ча").first().single()
        val key = home.id.value.toString()
        val teaKey = tea.id.value.toString()
        assertEquals(2, tags.count(home.id))
        assertNull(dao.tag(key)!!.deletedAt)
        assertNull(dao.expense(teaKey)!!.deletedAt)
        runCatching {
            db.withTransaction {
                tags.delete(home.id)
                expenses.delete(tea.id)
                error("откат")
            }
        }
        assertNull(dao.tag(key)!!.deletedAt)
        assertNull(dao.expense(teaKey)!!.deletedAt)
        clock = Clock.offset(clock, Duration.ofSeconds(5))
        val deleted = clock.millis()
        tags.delete(home.id)
        assertEquals("10000", expenses.journal(month).first().total.toString())
        assertEquals(setOf(food.id), expenses.search("ча").first().single().tags)
        assertEquals(1, tags.count(food.id))
        expenses.delete(tea.id)
        clock = Clock.offset(clock, Duration.ofSeconds(5))
        tags.delete(home.id)
        expenses.delete(tea.id)
        restart()
        assertEquals(deleted, dao.tag(key)!!.deletedAt)
        assertNull(dao.tag(key)!!.activeName)
        assertEquals(deleted, dao.expense(teaKey)!!.deletedAt)
        assertEquals(deleted, dao.expense(teaKey)!!.updatedAt)
        assertEquals(2, dao.links(teaKey).size)
        assertEquals(0, tags.count(food.id))
        assertEquals(lamp.copy(tags = emptySet()), augustAfterRestart())
        assertEquals("7000", expenses.journal(month).first().total.toString())
        assertTrue(expenses.search("ч").first().isEmpty())
        assertTrue(runCatching { expenses.save(draft.copy(original = tea)) }.isFailure)
        assertTrue(runCatching { expenses.save(draft.copy(tags = setOf(home.id))) }.isFailure)
        assertTrue(runCatching { tags.save(home.id, "Старый", TagColor.GREEN) }.isFailure)
        val newHome = tags.save(null, "Дом", TagColor.BLUE)
        assertNotEquals(home.id, newHome.id)
        assertEquals(0, tags.count(newHome.id))
        assertTrue(expenses.search("ла").first().single().tags.isEmpty())
        assertEquals(listOf(Link(lamp.id.value.toString(), key)), dao.links(lamp.id.value.toString()))
    }

    @Test fun historyOrderAndCurrentLinks() = runBlocking {
        val food = tags.save(null, "Еда", TagColor.GREEN)
        val high = Expense(ExpenseId(UUID(99, 99)), "Чай", Money(100), day, emptySet(), now, now)
        val low = high.copy(id = ExpenseId(UUID(0, 0)), tags = setOf(food.id), name = "ЧАЙ")
        store.put(high, true)
        store.put(low, true)
        val first = expenses.journal(month).first().days.single().entries.last()
        expenses.save(draft.copy(original = first))
        val last = expenses.search(" ча ").first().single()
        assertEquals(low.id, last.id)
        assertTrue(last.insertionOrder > first.insertionOrder)
        assertEquals(setOf(food.id), last.tags)
        tags.save(food.id, "Обед", TagColor.BLUE)
        assertEquals("Обед", tags.all().first().single { it.id in last.tags }.name)
        expenses.delete(last.id)
        assertEquals(first.id, expenses.search("ЧА").first().single().id)
        assertTrue(expenses.search("ЧА").first().single().tags.isEmpty())
    }
}

