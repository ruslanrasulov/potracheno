package ru.potracheno.adapter.`in`

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import ru.potracheno.expenses.application.Analytics
import ru.potracheno.expenses.application.Expenses
import ru.potracheno.expenses.domain.*
import java.time.YearMonth
import javax.inject.Inject

data class AnalyticsPage(
    val period: ExpensePeriod,
    val spending: Spending,
    val selection: GroupKey?,
    val group: SpendingGroup?,
    val details: Journal?
) {
    val highlight = if (spending.other.contains(group)) GroupKey.Other else selection
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AnalyticsViewModel @Inject constructor(
    private val analytics: Analytics,
    private val expenses: Expenses
) : ViewModel() {
    private val current = MutableStateFlow<ExpensePeriod?>(null)
    val period = current.asStateFlow()
    private val selected = MutableStateFlow<GroupKey?>(null)
    fun today() = expenses.today()

    fun enter(month: YearMonth) {
        if (current.value == null) current.value = ExpensePeriod.initial(month, today())
    }

    fun change(value: ExpensePeriod?) {
        if (value == null || value == current.value) return
        selected.value = null
        current.value = value
    }

    fun select(key: GroupKey?) { selected.value = key }

    val page = current.filterNotNull().flatMapLatest { period ->
        analytics.observe(period).combine(selected) { spending, key ->
            val group = spending.groups.find { it.key == key }
            val valid = group != null || (key == GroupKey.Other && spending.other.isNotEmpty())
            if (!valid && current.value == period) selected.compareAndSet(key, null)
            AnalyticsPage(period, spending, key.takeIf { valid }, group, group?.details())
        }.flowOn(Dispatchers.Default)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(0, 0), null)
}
