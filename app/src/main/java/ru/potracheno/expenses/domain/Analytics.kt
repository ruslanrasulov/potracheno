package ru.potracheno.expenses.domain

import ru.potracheno.categories.domain.*
import java.math.BigInteger
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth

private val earliest = LocalDate.of(Journal.years.first, 1, 1)
private val latest = LocalDate.of(Journal.years.last, 12, 31)

enum class Scale { WEEK, MONTH, YEAR, ALL, RANGE }

data class ExpensePeriod(val scale: Scale, val anchor: LocalDate, val through: LocalDate = anchor) {
    init {
        require(anchor in earliest..latest)
        require(through in anchor..latest)
    }

    val start = when (scale) {
        Scale.WEEK -> anchor.minusDays(anchor.dayOfWeek.value - 1L).coerceAtLeast(earliest)
        Scale.MONTH -> anchor.withDayOfMonth(1)
        Scale.YEAR -> anchor.withDayOfYear(1)
        Scale.ALL -> earliest
        Scale.RANGE -> anchor
    }
    val endExclusive = when (scale) {
        Scale.WEEK -> start.plusWeeks(1).coerceAtMost(latest.plusDays(1))
        Scale.MONTH -> start.plusMonths(1)
        Scale.YEAR -> start.plusYears(1)
        Scale.ALL -> latest.plusDays(1)
        Scale.RANGE -> through.plusDays(1)
    }

    fun shift(forward: Boolean): ExpensePeriod? {
        val step = if (forward) 1L else -1L
        if (if (forward) endExclusive > latest else start == earliest) return null
        val next = when (scale) {
            Scale.WEEK -> anchor.plusWeeks(step)
            Scale.MONTH -> anchor.plusMonths(step)
            Scale.YEAR -> anchor.plusYears(step)
            Scale.ALL, Scale.RANGE -> return null
        }
        return ExpensePeriod(scale, next.coerceIn(earliest, latest))
    }

    companion object {
        fun initial(month: YearMonth, today: LocalDate) =
            ExpensePeriod(Scale.MONTH, if (YearMonth.from(today) == month) today else month.atDay(1))
    }
}

sealed interface GroupKey {
    data class Tagged(val id: CategoryId) : GroupKey
    data object Untagged : GroupKey
    data object Other : GroupKey
}

data class Share(val amount: BigInteger, val denominator: BigInteger) {
    val percent: String get() = amount.toBigDecimal().movePointRight(2)
        .divide(denominator.toBigDecimal(), 1, RoundingMode.HALF_UP)
        .stripTrailingZeros().toPlainString().replace('.', ',') + "%"
}

class SpendingGroup(val category: Category?, val purchases: List<Expense>) {
    val key = if (category == null) GroupKey.Untagged else GroupKey.Tagged(category.id)
    val name = if (category == null) "Без категории" else category.name
    val amount = purchases.sumOf { it.money.kopecks.toBigInteger() }
    fun details() = Journal(purchases)
}

data class Sector(val key: GroupKey, val name: String, val category: Category?, val share: Share)

class Spending(entries: List<Expense>, categories: List<Category>) {
    val total: BigInteger
    val groups: List<SpendingGroup>
    val denominator: BigInteger
    val other: List<SpendingGroup>
    val sectors: List<Sector>

    init {
        val journal = Journal(entries)
        total = journal.total
        val directory = categories.associateBy { it.id }
        val grouped = mutableMapOf<Category?, MutableList<Expense>>()
        for (day in journal.days) for (entry in day.entries) {
            val tags = entry.categories.mapNotNull(directory::get)
            if (tags.isEmpty()) grouped.getOrPut(null) { mutableListOf() }.add(entry)
            for (tag in tags) grouped.getOrPut(tag) { mutableListOf() }.add(entry)
        }
        groups = grouped.map { SpendingGroup(it.key, it.value) }
            .sortedWith(compareByDescending<SpendingGroup> { it.amount }.thenBy { it.name }
                .thenBy { it.category?.id?.value })
        denominator = groups.sumOf { it.amount }
        val tagged = groups.filter { it.category != null }
        other = tagged.drop(6)
        sectors = buildList {
            for (group in tagged.take(6)) add(sector(group))
            if (other.isNotEmpty()) add(Sector(GroupKey.Other, "Прочее", null,
                Share(other.sumOf { it.amount }, denominator)))
            for (group in groups) if (group.category == null) add(sector(group))
        }
    }

    fun sector(group: SpendingGroup) = Sector(group.key, group.name, group.category, Share(group.amount, denominator))
}
