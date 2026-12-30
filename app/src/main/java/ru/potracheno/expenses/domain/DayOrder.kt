package ru.potracheno.expenses.domain

// Все позиции дня, включая скрытые. При восстановлении меняется только видимость.
data class DaySlot(val id: ExpenseId, val archived: Boolean)

class DayOrder(private val slots: List<DaySlot>) {
    fun positionFor(id: ExpenseId): Int {
        val current = slots.indexOfFirst { it.id == id }
        return if (current < 0) slots.size else current
    }

    fun without(id: ExpenseId) = slots.filterNot { it.id == id }.map { it.id }

    fun reorder(visible: List<ExpenseId>): List<ExpenseId> {
        val active = slots.filterNot { it.archived }.map { it.id }
        require(active.size == visible.size && active.toSet() == visible.toSet())
        val next = visible.iterator()
        return slots.map { if (it.archived) it.id else next.next() }
    }
}
