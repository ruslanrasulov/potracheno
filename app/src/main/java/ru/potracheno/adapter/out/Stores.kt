package ru.potracheno.adapter.out

import android.database.sqlite.SQLiteConstraintException
import androidx.room.withTransaction
import kotlinx.coroutines.flow.map
import ru.potracheno.expenses.application.ExpenseStore
import ru.potracheno.expenses.domain.*
import ru.potracheno.tags.application.*
import ru.potracheno.tags.domain.*
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject

private fun Purchase.toExpense() = Expense(
    ExpenseId(UUID.fromString(row.id)), row.name, Money(row.kopecks),
    LocalDate.ofEpochDay(row.expenseDate),
    tags.filter { it.deletedAt == null }.mapTo(mutableSetOf()) { TagId(UUID.fromString(it.id)) },
    Instant.ofEpochMilli(row.createdAt), Instant.ofEpochMilli(row.updatedAt), row.insertionOrder
)

class RoomExpenses @Inject constructor(private val db: JournalDatabase) : ExpenseStore {
    private val dao = db.dao()

    override fun between(start: LocalDate, endExclusive: LocalDate) =
        dao.month(start.toEpochDay(), endExclusive.toEpochDay()).map { it.map(Purchase::toExpense) }

    override fun matching(prefix: String) = dao.search(prefix).map { it.map(Purchase::toExpense) }

    override suspend fun put(expense: Expense, creating: Boolean) = db.withTransaction {
        val id = expense.id.value.toString()
        val previous = if (creating) null else checkNotNull(dao.expense(id)).also { check(it.deletedAt == null) }
        val row = ExpenseRow(
            id, expense.name, expense.name.nameKey(), expense.money.kopecks, expense.expenseDate.toEpochDay(),
            previous?.createdAt ?: expense.createdAt.toEpochMilli(), expense.updatedAt.toEpochMilli(),
            previous?.insertionOrder ?: Math.incrementExact(dao.lastOrder())
        )
        if (creating) dao.insertExpense(row) else {
            dao.updateExpense(row)
            dao.clearActiveLinks(id)
        }
        expense.tags.forEach {
            val tagId = it.value.toString()
            // Отсутствующий UUID отклонит внешний ключ, существующий тег должен быть активен.
            check(dao.tag(tagId)?.deletedAt == null)
            dao.link(Link(id, tagId))
        }
    }

    override suspend fun remove(id: ExpenseId, at: Instant) =
        dao.deleteExpense(id.value.toString(), at.toEpochMilli())
}

class RoomTags @Inject constructor(private val db: JournalDatabase) : TagStore {
    private val dao = db.dao()

    override fun observe() = dao.tags().map { rows ->
        rows.map { Tag(TagId(UUID.fromString(it.id)), it.name, TagColor.valueOf(it.color)) }
    }

    override suspend fun put(tag: Tag, creating: Boolean) {
        val row = TagRow(tag.id.value.toString(), tag.name, tag.name.nameKey(), tag.color.name)
        try {
            db.withTransaction {
                if (creating) dao.insertTag(row) else {
                    check(checkNotNull(dao.tag(row.id)).deletedAt == null)
                    dao.updateTag(row)
                }
            }
        } catch (_: SQLiteConstraintException) {
            throw DuplicateName()
        }
    }

    override suspend fun count(id: TagId) = dao.count(id.value.toString())
    override suspend fun remove(id: TagId, at: Instant) =
        dao.deleteTag(id.value.toString(), at.toEpochMilli())
}
