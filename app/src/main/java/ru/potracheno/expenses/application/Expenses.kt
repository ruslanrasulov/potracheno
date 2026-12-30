package ru.potracheno.expenses.application

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import ru.potracheno.expenses.domain.*
import ru.potracheno.categories.domain.CategoryId
import ru.potracheno.categories.domain.nameKey
import java.time.*

interface ExpenseStore {
    fun archived(criteria: ArchiveCriteria): Flow<List<ArchivedExpense>>
    fun between(start: LocalDate, endExclusive: LocalDate): Flow<List<Expense>>
    fun matching(prefix: String): Flow<List<Expense>>
    suspend fun put(expense: Expense, creating: Boolean)
    suspend fun remove(id: ExpenseId, at: Instant)
    suspend fun reorder(date: LocalDate, visible: List<ExpenseId>)
    suspend fun restore(id: ExpenseId, at: Instant)
}

data class Draft(
    val date: LocalDate,
    val amount: String = "",
    val name: String = "",
    val categories: Set<CategoryId> = emptySet(),
    val original: Expense? = null
)

class InvalidFields(val amount: Boolean, val name: Boolean) : Exception()

data class ArchivePage(val zone: ZoneId, val entries: List<ArchivedExpense>)

interface Expenses {
    fun archive(query: String, filters: ArchiveFilters): Flow<ArchivePage>
    fun today(): LocalDate
    fun journal(month: YearMonth): Flow<Journal>
    fun search(query: String): Flow<List<Expense>>
    suspend fun save(draft: Draft)
    suspend fun delete(id: ExpenseId)
    suspend fun reorder(date: LocalDate, visible: List<ExpenseId>)
    suspend fun restore(id: ExpenseId)
}

class ManageExpenses(
    private val store: ExpenseStore,
    private val clock: Clock,
    private val zone: () -> ZoneId
) : Expenses {
    override fun archive(query: String, filters: ArchiveFilters): Flow<ArchivePage> {
        val local = zone()
        return store.archived(filters.criteria(query, local)).map { ArchivePage(local, it) }
    }

    override fun today(): LocalDate = clock.instant().atZone(zone()).toLocalDate()

    override fun journal(month: YearMonth) =
        store.between(month.atDay(1), month.plusMonths(1).atDay(1)).map(::Journal)

    override fun search(query: String): Flow<List<Expense>> {
        val key = query.nameKey()
        return if (key.isEmpty()) flowOf(emptyList()) else store.matching(key).map(::suggestions)
    }

    override suspend fun save(draft: Draft) {
        val money = Money.parse(draft.amount)
        if (money == null || draft.name.isBlank()) throw InvalidFields(money == null, draft.name.isBlank())
        val old = draft.original
        val now = Instant.ofEpochMilli(clock.millis())
        val expense = Expense(
            if (old == null) ExpenseId() else old.id, draft.name.trim(), money, draft.date, draft.categories.toSet(),
            if (old == null) now else old.createdAt, now, old?.insertionOrder ?: 0
        )
        store.put(expense, old == null)
    }

    override suspend fun reorder(date: LocalDate, visible: List<ExpenseId>) = store.reorder(date, visible)
    override suspend fun restore(id: ExpenseId) = store.restore(id, clock.instant())
    override suspend fun delete(id: ExpenseId) = store.remove(id, clock.instant())
}

