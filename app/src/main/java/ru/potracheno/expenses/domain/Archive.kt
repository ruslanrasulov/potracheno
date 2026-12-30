package ru.potracheno.expenses.domain

import ru.potracheno.categories.domain.CategoryId
import ru.potracheno.categories.domain.nameKey
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

data class ArchivedExpense(val expense: Expense, val deletedAt: Instant)

enum class Bound { MIN, MAX, BOUGHT_FROM, BOUGHT_TO, DELETED_FROM, DELETED_TO }

class InvalidBound(val field: Bound) : Exception()

private val calendar = DateTimeFormatter.ofPattern("dd.MM.uuuu").withResolverStyle(ResolverStyle.STRICT)

data class ArchiveFilters(
    val values: Map<Bound, String> = emptyMap(),
    val categories: Set<CategoryId> = emptySet(),
    val uncategorized: Boolean = false
) {
    private fun text(field: Bound) = values[field].orEmpty().trim().ifEmpty { null }

    private fun amount(field: Bound) = text(field)?.let {
        Money.parse(it)?.kopecks ?: throw InvalidBound(field)
    }

    private fun date(field: Bound) = text(field)?.let {
        val date = try { LocalDate.parse(it, calendar) } catch (_: DateTimeException) { throw InvalidBound(field) }
        if (date.year !in Journal.years) throw InvalidBound(field)
        date
    }

    fun criteria(query: String, zone: ZoneId): ArchiveCriteria {
        val min = amount(Bound.MIN)
        val max = amount(Bound.MAX)
        if (min != null && max != null && min > max) throw InvalidBound(Bound.MAX)
        val from = date(Bound.BOUGHT_FROM)
        val to = date(Bound.BOUGHT_TO)
        if (from != null && to != null && from > to) throw InvalidBound(Bound.BOUGHT_TO)
        val first = date(Bound.DELETED_FROM)
        val last = date(Bound.DELETED_TO)
        if (first != null && last != null && first > last) throw InvalidBound(Bound.DELETED_TO)
        return ArchiveCriteria(query.nameKey(), Money.parse(query)?.kopecks, min, max, from, to,
            first?.atStartOfDay(zone)?.toInstant(), last?.plusDays(1)?.atStartOfDay(zone)?.toInstant(),
            categories, uncategorized)
    }
}

data class ArchiveCriteria(
    val substring: String,
    val exactKopecks: Long?,
    val min: Long?,
    val max: Long?,
    val boughtFrom: LocalDate?,
    val boughtTo: LocalDate?,
    val deletedFrom: Instant?,
    val deletedBefore: Instant?,
    val categories: Set<CategoryId>,
    val uncategorized: Boolean
)
