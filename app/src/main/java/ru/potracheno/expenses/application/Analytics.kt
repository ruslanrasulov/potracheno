package ru.potracheno.expenses.application

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import ru.potracheno.categories.application.CategoryStore
import ru.potracheno.expenses.domain.*

fun interface Analytics {
    fun observe(period: ExpensePeriod): Flow<Spending>
}

class ObserveSpending(private val expenses: ExpenseStore, private val categories: CategoryStore) : Analytics {
    override fun observe(period: ExpensePeriod) = combine(
        expenses.between(period.start, period.endExclusive), categories.observe(), ::Spending
    )
}
