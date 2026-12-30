package ru.potracheno.expenses.domain

import ru.potracheno.categories.domain.CategoryId
import ru.potracheno.categories.domain.nameKey
import java.math.BigInteger
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

data class Money(val kopecks: Long) {
    init { require(kopecks > 0) }

    companion object {
        private val amount = Regex("""([0-9]+)(?:[.,]([0-9]{1,2}))?""")

        fun parse(input: String): Money? {
            val match = amount.matchEntire(input.trim()) ?: return null
            val (whole, fraction) = match.destructured
            val value = (whole + fraction.padEnd(2, '0')).toLongOrNull() ?: return null
            return if (value > 0) Money(value) else null
        }
    }
}

data class ExpenseId(val value: UUID = UUID.randomUUID())

data class Expense(
    val id: ExpenseId,
    val name: String,
    val money: Money,
    val expenseDate: LocalDate,
    val categories: Set<CategoryId>,
    val createdAt: Instant,
    val updatedAt: Instant,
    val insertionOrder: Long = 0,
    val dayPosition: Int = 0
) {
    init { require(name.isNotBlank() && name == name.trim()) }
}

data class Day(val date: LocalDate, val entries: List<Expense>) {
    val total = entries.sumOf { it.money.kopecks.toBigInteger() }
}

class Journal(entries: List<Expense>) {
    companion object {
        val years = 1..9999
    }

    val days = entries.distinctBy { it.id }.groupBy { it.expenseDate }
        .toSortedMap(reverseOrder()).map { Day(it.key, it.value.sortedBy(Expense::dayPosition)) }
    val total: BigInteger = days.sumOf { it.total }
}

fun suggestions(matches: List<Expense>) = matches
    .sortedWith(compareByDescending<Expense> { it.expenseDate }.thenByDescending { it.insertionOrder })
    .distinctBy { it.name.nameKey() }
