package ru.potracheno.adapter.out

import android.database.sqlite.SQLiteConstraintException
import androidx.room.withTransaction
import kotlinx.coroutines.flow.map
import ru.potracheno.expenses.application.*
import java.time.YearMonth
import ru.potracheno.expenses.domain.*
import ru.potracheno.categories.application.*
import ru.potracheno.categories.domain.*
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject

class RoomTransfer @Inject constructor(private val db: JournalDatabase) : TransferStore {
    private val dao = db.dao()

    override suspend fun counts() = dao.activeCounts()
        .groupBy { YearMonth.from(LocalDate.ofEpochDay(it.expenseDate)) }
        .mapValues { (_, rows) -> rows.sumOf { it.purchases } }

    override suspend fun activeKeys() = dao.activeCategories().mapTo(mutableSetOf()) { it.name.nameKey() }

    override suspend fun snapshot(month: YearMonth): MonthlyFile {
        val purchases = dao.snapshot(month.atDay(1).toEpochDay(), month.plusMonths(1).atDay(1).toEpochDay())
        return MonthlyFile(month, purchases.map { purchase ->
            Item(purchase.toExpense(), purchase.categories.filter { it.deletedAt == null }
                .map { it.name }.sortedBy { it.nameKey() })
        })
    }

    override suspend fun replace(plan: Replacement, at: Instant, create: (String) -> Category) = db.withTransaction {
        val month = plan.data.month
        if (snapshot(month) != plan.previous) throw StaleMonth()
        val active = dao.activeCategories().associate { it.name.nameKey() to CategoryId(UUID.fromString(it.id)) }
        val (categories, entries) = plan.resolve(active, at, create)
        val directory = RoomCategories(db)
        categories.forEach { directory.put(it, true) }
        dao.archiveMonth(month.atDay(1).toEpochDay(), month.plusMonths(1).atDay(1).toEpochDay(), at.toEpochMilli())
        val expenses = RoomExpenses(db)
        entries.forEach { expenses.put(it, true) }
        categories.size
    }
}

private fun Purchase.toExpense() = Expense(
    ExpenseId(UUID.fromString(row.id)), row.name, Money(row.kopecks),
    LocalDate.ofEpochDay(row.expenseDate),
    categories.filter { it.deletedAt == null }.mapTo(mutableSetOf()) { CategoryId(UUID.fromString(it.id)) },
    Instant.ofEpochMilli(row.createdAt), Instant.ofEpochMilli(row.updatedAt), row.insertionOrder, row.dayPosition
)

class RoomExpenses @Inject constructor(private val db: JournalDatabase) : ExpenseStore {
    private val dao = db.dao()

    override fun archived(criteria: ArchiveCriteria) = with(criteria) {
        dao.archived(substring, exactKopecks, min, max, boughtFrom?.toEpochDay(), boughtTo?.toEpochDay(),
            deletedFrom?.toEpochMilli(), deletedBefore?.toEpochMilli(), categories.isEmpty() && !uncategorized,
            categories.map { it.value.toString() }, uncategorized).map { purchases ->
            purchases.map { ArchivedExpense(it.toExpense(), Instant.ofEpochMilli(checkNotNull(it.row.deletedAt))) }
        }
    }

    override fun between(start: LocalDate, endExclusive: LocalDate) =
        dao.month(start.toEpochDay(), endExclusive.toEpochDay()).map { it.map(Purchase::toExpense) }

    override fun matching(prefix: String) = dao.search(prefix).map { it.map(Purchase::toExpense) }

    private fun List<ExpenseRow>.order() = DayOrder(map {
        DaySlot(ExpenseId(UUID.fromString(it.id)), it.deletedAt != null)
    })

    private suspend fun place(rows: List<ExpenseRow>, ordered: List<ExpenseId>) {
        val positions = rows.associate { it.id to it.dayPosition }
        ordered.forEachIndexed { index, id ->
            val key = id.value.toString()
            if (positions[key] != index) dao.place(key, index)
        }
    }

    override suspend fun reorder(date: LocalDate, visible: List<ExpenseId>) = db.withTransaction {
        val rows = dao.day(date.toEpochDay())
        place(rows, rows.order().reorder(visible))
    }

    override suspend fun restore(id: ExpenseId, at: Instant) =
        dao.restore(id.value.toString(), at.toEpochMilli())

    override suspend fun put(expense: Expense, creating: Boolean) = db.withTransaction {
        val id = expense.id.value.toString()
        val previous = if (creating) null else checkNotNull(dao.expense(id)).also { check(it.deletedAt == null) }
        val date = expense.expenseDate.toEpochDay()
        if (previous != null && previous.expenseDate != date) {
            val source = dao.day(previous.expenseDate)
            place(source, source.order().without(expense.id))
        }
        val row = ExpenseRow(
            id, expense.name, expense.name.nameKey(), expense.money.kopecks, expense.expenseDate.toEpochDay(),
            previous?.createdAt ?: expense.createdAt.toEpochMilli(), expense.updatedAt.toEpochMilli(),
            previous?.insertionOrder ?: Math.incrementExact(dao.lastOrder()),
            dao.day(date).order().positionFor(expense.id)
        )
        if (creating) dao.insertExpense(row) else {
            dao.updateExpense(row)
            dao.clearActiveLinks(id)
        }
        expense.categories.forEach {
            val categoryId = it.value.toString()
            // Отсутствующий UUID отклонит внешний ключ, существующая категория должна быть активна.
            check(dao.category(categoryId)?.deletedAt == null)
            dao.link(Link(id, categoryId))
        }
    }

    override suspend fun remove(id: ExpenseId, at: Instant) =
        dao.deleteExpense(id.value.toString(), at.toEpochMilli())
}

class RoomCategories @Inject constructor(private val db: JournalDatabase) : CategoryStore {
    private val dao = db.dao()

    override fun samples() = dao.samples().map { it.map(::Rgb) }
    override suspend fun addSample(color: Rgb) = dao.addSample(SampleRow(color.value))
    override suspend fun removeSample(color: Rgb) = dao.removeSample(color.value)

    override fun observe() = dao.categories().map { rows ->
        rows.map {
            val color = if (it.color.startsWith("#")) Rgb(it.color.drop(1).toInt(16))
                else CategoryColor.valueOf(it.color)
            Category(CategoryId(UUID.fromString(it.id)), it.name, color, it.iconKey?.let(IconKey::valueOf))
        }
    }

    override suspend fun put(category: Category, creating: Boolean) {
        val row = CategoryRow(category.id.value.toString(), category.name, category.name.nameKey(), category.color.name,
            category.icon?.name)
        try {
            db.withTransaction {
                if (creating) dao.insertCategory(row) else {
                    check(checkNotNull(dao.category(row.id)).deletedAt == null)
                    dao.updateCategory(row)
                }
            }
        } catch (_: SQLiteConstraintException) {
            throw DuplicateName()
        }
    }

    override suspend fun count(id: CategoryId) = dao.count(id.value.toString())
    override suspend fun remove(id: CategoryId, at: Instant) =
        dao.deleteCategory(id.value.toString(), at.toEpochMilli())
}
