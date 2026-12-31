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
import ru.potracheno.categories.application.*
import ru.potracheno.categories.domain.*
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
    private val categories get() = ManageCategories(RoomCategories(db), clock)

    @Before fun open() {
        db = Room.databaseBuilder(context, JournalDatabase::class.java, file).addMigrations(migration2To3).build()
    }

    private fun restart() {
        db.close()
        open()
    }

    @After fun close() {
        db.close()
        context.deleteDatabase(file)
    }

    @Test fun analyticsRangeAndDeletedLinks() = runBlocking {
        val old = categories.save(null, "Кафе", CategoryColor.GREEN)
        expenses.save(draft.copy(categories = setOf(old.id)))
        expenses.save(draft.copy(date = day.minusDays(1)))
        expenses.save(draft.copy(date = day.plusDays(1)))
        val flow = ObserveSpending(store, RoomCategories(db)).observe(ExpensePeriod(Scale.RANGE, day))
        val group = flow.first().groups.single()
        assertEquals(old, group.category)
        val id = group.purchases.single().id
        expenses.delete(id)
        assertTrue(flow.first().groups.isEmpty())
        expenses.restore(id)
        assertEquals(old, flow.first().groups.single().category)
        categories.delete(old.id)
        val fresh = categories.save(null, old.name, CategoryColor.BLUE)
        assertNotEquals(old.id, fresh.id)
        val restored = flow.first().groups.single()
        assertEquals(GroupKey.Untagged, restored.key)
        assertTrue(restored.purchases.single().categories.isEmpty())
    }

    @Test fun monthlySnapshot() = runBlocking {
        val a = categories.save(null, "Дом", CategoryColor.BLUE)
        val b = categories.save(null, "Еда", CategoryColor.GREEN)
        expenses.save(draft.copy(categories = setOf(a.id, b.id)))
        expenses.save(draft.copy(name = "Сок"))
        val transfer = RoomTransfer(db)
        val before = transfer.snapshot(month).items
        assertEquals(2, before.size)
        assertEquals(listOf("Дом", "Еда"), before.first().tags)
        expenses.reorder(day, before.reversed().map { it.expense.id })
        categories.delete(a.id)
        val after = transfer.snapshot(month).items
        assertEquals(listOf("Сок", "Чай"), after.map { it.expense.name })
        assertEquals(listOf("Еда"), after.last().tags)
        assertEquals(mapOf(month to 2), transfer.counts())
        after.forEach { expenses.delete(it.expense.id) }
        assertTrue(transfer.counts().isEmpty())
    }

    @Test fun atomicReplacement() = runBlocking {
        expenses.save(draft)
        val old = RoomTransfer(db).snapshot(month).items.single().expense
        expenses.delete(old.id)
        expenses.save(draft.copy(name = "Сок"))
        val transfer = RoomTransfer(db)
        val previous = transfer.snapshot(month)
        val file = MonthlyText.read("а.txt", "Расходы/Август 2025\n##1\nКнига: 90р [Дом]".byteInputStream())
        val plan = Replacement(file, previous)
        val at = now.plusSeconds(5)
        fun create(name: String) = Category(CategoryId(), name, CategoryColor.BLUE)
        db.openHelper.writableDatabase.execSQL("""
            CREATE TRIGGER reject BEFORE INSERT ON expense BEGIN SELECT RAISE(ABORT, 'test'); END
        """)
        assertTrue(runCatching { transfer.replace(plan, at, ::create) }.isFailure)
        assertEquals(previous, transfer.snapshot(month))
        assertTrue(transfer.activeKeys().isEmpty())
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER reject")
        assertEquals(1, transfer.replace(plan, at, ::create))
        assertTrue(runCatching { transfer.replace(plan, at, ::create) }.exceptionOrNull() is StaleMonth)
        restart()
        assertEquals(3, db.openHelper.readableDatabase.version)
        assertEquals(now.toEpochMilli(), dao.expense(old.id.value.toString())!!.deletedAt)
        assertEquals(2, expenses.archive("", ArchiveFilters()).first().entries.size)
        assertEquals("Дом", RoomTransfer(db).snapshot(month).items.single().tags.single())
        assertTrue(expenses.search("со").first().isEmpty())
        assertEquals("Книга", expenses.search("кн").first().single().name)
        expenses.restore(previous.items.single().expense.id)
        expenses.restore(old.id)
        val journal = expenses.journal(month).first()
        assertEquals(listOf("Чай", "Сок", "Книга"), journal.days.single().entries.map { it.name })
        assertEquals(15000, journal.total.toInt())
    }

    @Test fun upgradeFromTwo() = runBlocking {
        db.close()
        val path = "ru.potracheno.adapter.out.JournalDatabase/2.json"
        val schema = InstrumentationRegistry.getInstrumentation().context.assets.open(path).bufferedReader().use {
            org.json.JSONObject(it.readText()).getJSONObject("database").getJSONArray("entities")
        }
        val colors = CategoryColor.entries.associateWith { UUID.randomUUID().toString() }
        val purchases = List(3) { UUID.randomUUID().toString() }
        context.openOrCreateDatabase(file, Context.MODE_PRIVATE, null).use { sql ->
            repeat(schema.length()) { i ->
                val entity = schema.getJSONObject(i)
                fun create(item: org.json.JSONObject) {
                    sql.execSQL(item.getString("createSql").replace("\${TABLE_NAME}", entity.getString("tableName")))
                }
                create(entity)
                entity.optJSONArray("indices")?.let { indices ->
                    repeat(indices.length()) { create(indices.getJSONObject(it)) }
                }
            }
            colors.forEach { (color, id) ->
                sql.execSQL("INSERT INTO category VALUES(?,?,?,?,NULL)",
                    arrayOf(id, color.name, color.name.nameKey(), color.name))
            }
            purchases.forEachIndexed { index, id ->
                sql.execSQL("INSERT INTO expense VALUES(?,?,?,?,?,?,?,?,?,?)",
                    arrayOf<Any?>(id, "Чай", "чай", 3000 + index, day.toEpochDay(), 10, 20, index + 1, index,
                        if (index == 1) 30 else null))
                colors.values.forEach { sql.execSQL("INSERT INTO expense_category VALUES(?,?)", arrayOf(id, it)) }
            }
            sql.version = 2
        }
        open()
        assertTrue(categories.samples().first().isEmpty())
        colors.forEach { (color, id) ->
            assertEquals(CategoryRow(id, color.name, color.name.nameKey(), color.name), dao.category(id))
        }
        purchases.forEachIndexed { index, id ->
            assertEquals(ExpenseRow(id, "Чай", "чай", 3000L + index, day.toEpochDay(), 10, 20,
                index + 1L, index, if (index == 1) 30L else null), dao.expense(id))
            assertEquals(colors.values.map { Link(id, it) }.toSet(), dao.links(id).toSet())
        }
        val pink = Rgb(0xffb4a2)
        val old = categories.all().first().first()
        val updated = categories.save(old.id, old.name, pink, IconKey.LOCAL_CAFE)
        listOf(pink, Rgb(1), Rgb(0), pink).forEach { categories.addSample(it) }
        restart()
        assertEquals(listOf(pink, Rgb(1), Rgb(0)), categories.samples().first())
        categories.removeSample(pink)
        restart()
        assertEquals(listOf(Rgb(1), Rgb(0)), categories.samples().first())
        assertEquals(updated, categories.all().first().first())
    }

    @Test fun colorDraftBoundaries() {
        val initial = ru.potracheno.adapter.`in`.ColorDraft.from(Rgb(0x123456))
        assertEquals(Rgb(0), initial.adjust(v = 0f).rgb)
        assertEquals(Rgb(0xffffff), initial.adjust(s = 0f, v = 1f).rgb)
        assertEquals(Rgb(0xff0000), initial.adjust(h = 360f, s = 1f, v = 1f).rgb)
        val invalid = initial.type("#12ZZ")
        assertNull(invalid.rgb)
        assertEquals(initial.hue, invalid.hue)
        assertEquals(Rgb(0xffb4a2), invalid.type("#ffB4A2").rgb)
    }

    @Test fun symbolCatalogue() {
        val groups = ru.potracheno.adapter.`in`.searchSymbols("")
        assertEquals(8, groups.size)
        groups.values.forEach { assertEquals(12, it.size) }
        val items = groups.values.flatten()
        assertEquals(IconKey.entries.toSet(), items.map { it.key }.toSet())
        assertEquals(96, items.map { it.drawable }.distinct().size)
        items.forEach { assertNotNull(context.getDrawable(it.drawable)) }
        assertEquals(IconKey.LOCAL_CAFE, ru.potracheno.adapter.`in`.searchSymbols("кОФ").values.flatten().single().key)
    }

    @Test fun freshSchemaAndReopen() = runBlocking {
        val sql = db.openHelper.writableDatabase
        assertEquals(3, sql.version)
        sql.query("SELECT name FROM sqlite_master WHERE type='table' AND name IN ('tag','expense_tag')").use {
            assertFalse(it.moveToFirst())
        }
        val old = categories.save(null, "Дом", CategoryColor.BLUE)
        expenses.save(draft.copy(categories = setOf(old.id)))
        val first = augustAfterRestart()
        expenses.delete(first.id)
        categories.delete(old.id)
        val active = categories.save(null, "Дом", CategoryColor.RED)
        expenses.save(draft.copy(name = "Лампа", categories = setOf(active.id)))
        expenses.save(draft.copy(name = "Книга"))
        expenses.save(draft.copy(date = day.plusDays(1)))
        val rows = expenses.journal(month).first().days.flatMap { it.entries }
        val key = first.id.value.toString()
        val archived = dao.expense(key)!!
        restart()
        val journal = expenses.journal(month).first()
        assertEquals(listOf("Чай", "Лампа", "Книга"), rows.map { it.name })
        assertEquals(rows, journal.days.flatMap { it.entries })
        assertEquals("9000", journal.total.toString())
        assertEquals(setOf(active.id), expenses.search("лам").first().single().categories)
        assertEquals(archived, dao.expense(key))
        assertEquals(now.toEpochMilli(), archived.deletedAt)
        assertEquals(listOf(Link(key, old.id.value.toString())), dao.links(key))
        assertEquals(listOf(active), categories.all().first())
        db.openHelper.writableDatabase.query("PRAGMA foreign_key_check").use { assertFalse(it.moveToFirst()) }
    }

    @Test fun emptyInstallAndPalette() = runBlocking {
        assertTrue(categories.all().first().isEmpty())
        assertTrue(expenses.journal(month).first().days.isEmpty())
        val palette = CategoryColor.entries.map { categories.save(null, it.name, it) }
        restart()
        assertEquals(palette.toSet(), categories.all().first().toSet())
        palette.forEach { assertEquals(it.color.name, dao.category(it.id.value.toString())!!.color) }
        assertTrue(runCatching { categories.save(null, " green ", CategoryColor.RED) }.exceptionOrNull() is DuplicateName)
        assertEquals(12, categories.all().first().size)
    }

    @Test fun atomicEditAndTransfer() = runBlocking {
        val food = categories.save(null, "Еда", CategoryColor.GREEN)
        expenses.save(draft.copy(categories = setOf(food.id)))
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
        val failure = runCatching { expenses.save(edit.copy(categories = setOf(CategoryId()))) }.exceptionOrNull()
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
        expenses.save(edit.copy(categories = setOf(food.id)))
        assertTrue(cleared.await().days.isEmpty())
        val changed = added.await().days.single().entries.single()
        assertEquals(old.copy(money = Money(4200), expenseDate = day.minusDays(1), updatedAt = clock.instant()), changed)
        restart()
        assertEquals(changed, expenses.journal(month.minusMonths(1)).first().days.single().entries.single())
    }

    private suspend fun augustAfterRestart() = expenses.journal(month).first().days.single().entries.single()

    @Test fun softDeletesAndReuse() = runBlocking {
        val home = categories.save(null, "Дом", CategoryColor.RED)
        val food = categories.save(null, "Еда", CategoryColor.GREEN)
        expenses.save(draft.copy(categories = setOf(home.id, food.id)))
        expenses.save(draft.copy(name = "Лампа", amount = "70", categories = setOf(home.id)))
        val lamp = expenses.search("Ла").first().single()
        val tea = expenses.search("Ча").first().single()
        val key = home.id.value.toString()
        val teaKey = tea.id.value.toString()
        assertEquals(2, categories.count(home.id))
        assertNull(dao.category(key)!!.deletedAt)
        assertNull(dao.expense(teaKey)!!.deletedAt)
        runCatching {
            db.withTransaction {
                categories.delete(home.id)
                expenses.delete(tea.id)
                error("откат")
            }
        }
        assertNull(dao.category(key)!!.deletedAt)
        assertNull(dao.expense(teaKey)!!.deletedAt)
        clock = Clock.offset(clock, Duration.ofSeconds(5))
        val deleted = clock.millis()
        categories.delete(home.id)
        assertEquals("10000", expenses.journal(month).first().total.toString())
        assertEquals(setOf(food.id), expenses.search("ча").first().single().categories)
        assertEquals(1, categories.count(food.id))
        expenses.delete(tea.id)
        clock = Clock.offset(clock, Duration.ofSeconds(5))
        categories.delete(home.id)
        expenses.delete(tea.id)
        restart()
        assertEquals(deleted, dao.category(key)!!.deletedAt)
        assertNull(dao.category(key)!!.activeName)
        assertEquals(deleted, dao.expense(teaKey)!!.deletedAt)
        assertEquals(deleted, dao.expense(teaKey)!!.updatedAt)
        assertEquals(2, dao.links(teaKey).size)
        assertEquals(0, categories.count(food.id))
        assertEquals(lamp.copy(categories = emptySet()), augustAfterRestart())
        assertEquals("7000", expenses.journal(month).first().total.toString())
        assertTrue(expenses.search("ч").first().isEmpty())
        assertTrue(runCatching { expenses.save(draft.copy(original = tea)) }.isFailure)
        assertTrue(runCatching { expenses.save(draft.copy(categories = setOf(home.id))) }.isFailure)
        assertTrue(runCatching { categories.save(home.id, "Старый", CategoryColor.GREEN) }.isFailure)
        val newHome = categories.save(null, "Дом", CategoryColor.BLUE)
        assertNotEquals(home.id, newHome.id)
        assertEquals(0, categories.count(newHome.id))
        assertTrue(expenses.search("ла").first().single().categories.isEmpty())
        assertEquals(listOf(Link(lamp.id.value.toString(), key)), dao.links(lamp.id.value.toString()))
    }

    @Test fun hiddenSlotsAndAtomicYearTransfer() = runBlocking {
        val end = LocalDate.of(2025, 12, 31)
        val start = end.plusDays(1)
        suspend fun entries(date: LocalDate) = expenses.journal(YearMonth.from(date)).first().days.single().entries
        val home = categories.save(null, "Дом", CategoryColor.BLUE)
        for (name in listOf("А", "Б", "В", "Г")) expenses.save(draft.copy(date = end, name = name, categories = setOf(home.id)))
        val original = entries(end)
        val (a, b, c, d) = original
        repeat(2) { pass ->
            expenses.delete(b.id)
            expenses.delete(c.id)
            restart()
            assertEquals(listOf(a, d), entries(end))
            assertTrue(runCatching { expenses.reorder(end, original.map { it.id }) }.isFailure)
            expenses.reorder(end, listOf(d.id, a.id))
            restart()
            assertEquals(listOf(0, 3), entries(end).map { it.dayPosition })
            val pair = if (pass == 0) listOf(b, c) else listOf(c, b)
            pair.forEach { expenses.restore(it.id); expenses.restore(it.id) }
            assertEquals(listOf(d.copy(dayPosition = 0), b, c, a.copy(dayPosition = 3)), entries(end))
            expenses.reorder(end, original.map { it.id })
        }
        original.forEach { expenses.delete(it.id) }
        categories.delete(home.id)
        categories.save(null, "Дом", CategoryColor.RED)
        expenses.save(draft.copy(date = end))
        assertEquals(4, entries(end).single().dayPosition)
        expenses.restore(b.id)
        assertTrue(entries(end).first().categories.isEmpty())
        expenses.save(draft.copy(date = start))
        val transfer = draft.copy(original = b, date = start, name = "Б")
        assertTrue(runCatching { expenses.save(transfer.copy(categories = setOf(CategoryId()))) }.isFailure)
        restart()
        assertEquals(listOf(1, 4), entries(end).map { it.dayPosition })
        expenses.save(transfer)
        restart()
        assertEquals(listOf("Чай", "Б"), entries(start).map { it.name })
        assertEquals(b.insertionOrder, entries(start).last().insertionOrder)
        assertEquals(3, entries(end).single().dayPosition)
        expenses.restore(c.id)
        assertEquals(listOf(1, 3), entries(end).map { it.dayPosition })
        assertEquals("6000", expenses.journal(YearMonth.from(end)).first().total.toString())
    }

    @Test fun archiveSelectionAndReturn() = runBlocking {
        val food = categories.save(null, "Еда", CategoryColor.GREEN)
        val home = categories.save(null, "Дом", CategoryColor.BLUE)
        expenses.save(draft.copy(name = "Кофе 100%", categories = setOf(food.id, home.id)))
        expenses.save(draft.copy(name = "Кофейня", amount = "30.50", categories = setOf(home.id)))
        expenses.save(draft.copy(name = "Кофе активный"))
        val first = expenses.search("кофе 1").first().single()
        val second = expenses.search("кофейн").first().single()
        expenses.delete(first.id)
        expenses.delete(second.id)
        restart()
        suspend fun find(q: String = "", filters: ArchiveFilters = ArchiveFilters()) =
            expenses.archive(q, filters).first().entries.map { it.expense.id }
        val both = ArchiveFilters(categories = setOf(food.id, home.id))
        assertEquals(listOf(second.id, first.id), find(" ОФЕ ", both))
        assertEquals(listOf(first.id), find("%"))
        assertEquals(listOf(second.id), find("30,5"))
        assertEquals(listOf(first.id), find("100"))
        categories.delete(home.id)
        assertEquals(listOf(second.id), find(filters = ArchiveFilters(uncategorized = true)))
        assertEquals(listOf(first.id), find(filters = both))
        assertEquals(listOf(second.id, first.id), find(filters = both.copy(uncategorized = true)))
        val window = both.copy(values = mapOf(Bound.MIN to "30", Bound.MAX to "30",
            Bound.BOUGHT_FROM to "01.08.2025", Bound.BOUGHT_TO to "01.08.2025",
            Bound.DELETED_FROM to "01.08.2025", Bound.DELETED_TO to "01.08.2025"))
        assertEquals(listOf(first.id), find("офе", window))
        zone = ZoneOffset.UTC
        assertTrue(find("офе", window).isEmpty())
        expenses.restore(first.id)
        restart()
        assertEquals(listOf(second.id), find())
        assertEquals(setOf(food.id), expenses.search("кофе 1").first().single().categories)
    }

    @Test fun largeArchiveSearch() = runBlocking {
        db.withTransaction {
            repeat(10000) { n ->
                val name = "Покупка $n"
                dao.insertExpense(ExpenseRow(UUID.randomUUID().toString(), name, name.nameKey(), 100,
                    day.toEpochDay(), 0, 0, n.toLong(), n, now.toEpochMilli()))
            }
        }
        val elapsed = kotlin.system.measureTimeMillis {
            val result = expenses.archive("ПКА 9999", ArchiveFilters()).first()
            assertEquals(1, result.entries.size)
        }
        android.util.Log.i("ArchiveBenchmark", "search_10000_ms=$elapsed")
        Unit
    }

    @Test fun historyOrderAndCurrentLinks() = runBlocking {
        val food = categories.save(null, "Еда", CategoryColor.GREEN)
        val high = Expense(ExpenseId(UUID(99, 99)), "Чай", Money(100), day, emptySet(), now, now)
        val low = high.copy(id = ExpenseId(UUID(0, 0)), categories = setOf(food.id), name = "ЧАЙ")
        store.put(high, true)
        store.put(low, true)
        val first = expenses.journal(month).first().days.single().entries.first()
        expenses.save(draft.copy(original = first))
        val last = expenses.search(" ча ").first().single()
        assertEquals(low.id, last.id)
        assertTrue(last.insertionOrder > first.insertionOrder)
        assertEquals(setOf(food.id), last.categories)
        categories.save(food.id, "Обед", CategoryColor.BLUE)
        assertEquals("Обед", categories.all().first().single { it.id in last.categories }.name)
        expenses.delete(last.id)
        assertEquals(first.id, expenses.search("ЧА").first().single().id)
        assertTrue(expenses.search("ЧА").first().single().categories.isEmpty())
    }
}
