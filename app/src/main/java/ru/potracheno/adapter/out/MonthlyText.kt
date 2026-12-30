package ru.potracheno.adapter.out

import ru.potracheno.categories.domain.nameKey
import ru.potracheno.expenses.application.*
import ru.potracheno.expenses.domain.*
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

object MonthlyText {
    private val months = "Январь Февраль Март Апрель Май Июнь Июль Август Сентябрь Октябрь Ноябрь Декабрь".split(" ")
    private val currency = """\s*(?:руб\.|р|₽)"""
    private val total = """(?:\s*\((\d+(?:[.,]\d{1,2})?)$currency\))?"""
    private val header = Regex("""Расходы/(${months.joinToString("|")})\s+([0-9]{4})$total""", RegexOption.IGNORE_CASE)
    private val day = Regex("""##([0-9]{1,2})$total""")
    private val price = Regex(""":\s*([+-]?\d+(?:[.,]\d+)?)$currency\s*(?=\[|$)""")
    private val tag = Regex("""\[((?:\\.|[^\[\]\\])++)]""")
    private val escape = Regex("""\\(.)""")

    private fun encode(value: String) = value.replace("\\", "\\\\").replace("\n", "\\n")
        .replace("\r", "\\r").replace("[", "\\[").replace("]", "\\]")

    private fun decode(value: String) = escape.replace(value) {
        when (val c = it.groupValues[1]) {
            "n" -> "\n"
            "r" -> "\r"
            "[", "]", "\\" -> c
            else -> it.value
        }
    }

    private fun rubles(value: BigInteger): String {
        val (whole, fraction) = value.divideAndRemainder(BigInteger.valueOf(100))
        return if (fraction.signum() == 0) "$whole" else "$whole,${fraction.toString().padStart(2, '0')}"
    }

    private fun YearMonth.label() = "${months[monthValue - 1]} ${year.toString().padStart(4, '0')}"
    fun filename(month: YearMonth) = "$month ${months[month.monthValue - 1]}.txt"

    fun format(file: MonthlyFile) = buildString {
        val journal = Journal(file.items.map { it.expense })
        val tags = file.items.associate { it.expense.id to it.tags }
        appendLine("Расходы/${file.month.label()} (${rubles(journal.total)}р)")
        for (day in journal.days.asReversed()) {
            appendLine()
            val marker = "##${day.date.dayOfMonth}"
            appendLine(marker)
            for (entry in day.entries) {
                append("${encode(entry.name)}: ${rubles(entry.money.kopecks.toBigInteger())}р")
                tags.getValue(entry.id).sortedBy { it.nameKey() }.forEach { append(" [${encode(it)}]") }
                appendLine()
            }
            appendLine("$marker (${rubles(day.total)}р)")
        }
    }

    private fun purchase(line: String, date: LocalDate, position: Int): Item {
        // После суммы и начала меток двоеточия принадлежат только меткам.
        // Скобки внутри названия при выгрузке экранируются.
        val match = requireNotNull(price.find(line))
        val money = requireNotNull(Money.parse(match.groupValues[1]))
        val name = decode(line.substring(0, match.range.first).trim()).trim()
        require(name.isNotEmpty())
        var cursor = match.range.last + 1
        val tags = mutableListOf<String>()
        while (cursor < line.length) {
            val next = requireNotNull(tag.matchAt(line, cursor))
            tags += decode(next.groupValues[1]).trim().also { require(it.isNotEmpty()) }
            cursor = next.range.last + 1
            while (cursor < line.length && line[cursor].isWhitespace()) cursor++
        }
        return Item(Expense(ExpenseId(), name, money, date, emptySet(), Instant.EPOCH, Instant.EPOCH,
            dayPosition = position), tags.distinctBy { it.nameKey() })
    }

    fun read(name: String, source: InputStream): CheckedFile {
        val items = mutableListOf<Item>()
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        var month: YearMonth? = null
        var control = ""
        var date: LocalDate? = null
        var first = true
        var number = 0
        fun error(reason: String) { errors += "Строка $number · $reason" }
        fun compare(period: String, expected: String, actual: BigInteger) {
            if (expected.isEmpty()) return
            val amount = expected.replace(',', '.').toBigDecimal().movePointRight(2).toBigIntegerExact()
            if (amount != actual) warnings += "$period · указано ${rubles(amount)} ₽, рассчитано ${rubles(actual)} ₽"
        }

        // Декодируем по физическим строкам, чтобы ошибка UTF-8 не скрыла уже прочитанный заголовок.
        val input = source.buffered()
        val bytes = ByteArrayOutputStream()
        val decoder = Charsets.UTF_8.newDecoder()
        while (true) {
            bytes.reset()
            var b = input.read()
            if (b == -1) break
            while (b != -1 && b != 10) {
                bytes.write(b)
                b = input.read()
            }
            number++
            val raw = try {
                decoder.decode(ByteBuffer.wrap(bytes.toByteArray())).toString()
            } catch (_: CharacterCodingException) {
                error("Неверная кодировка UTF-8")
                break
            }
            val line = (if (number == 1) raw.removePrefix("\uFEFF") else raw).trim()
            if (line.isEmpty()) continue
            if (first) {
                first = false
                val fields = header.matchEntire(line)?.groupValues
                if (fields == null) {
                    error("Неверный заголовок месяца")
                    break
                }
                val year = fields[2].toInt()
                if (year !in Journal.years) {
                    error("Год вне диапазона журнала (0001–9999)")
                    break
                }
                month = YearMonth.of(year, months.indexOfFirst { it.equals(fields[1], true) } + 1)
                control = fields[3]
                continue
            }
            val period = checkNotNull(month)
            val fields = day.matchEntire(line)?.groupValues
            if (fields != null) {
                val n = fields[1].toInt()
                when {
                    !period.isValidDay(n) -> error("Неверная дата")
                    fields[2].isEmpty() -> date = period.atDay(n)
                    date != period.atDay(n) -> error("Итог не соответствует открытому дню")
                    else -> {
                        val closed = period.atDay(n)
                        compare("$n · ${period.label()}", fields[2], Day(closed, items.filter {
                            it.expense.expenseDate == closed
                        }.map { it.expense }).total)
                        date = null
                    }
                }
            } else if (date == null) error("Ожидался день ##")
            else try {
                items += purchase(line, date, items.size)
            } catch (_: IllegalArgumentException) {
                error("Неверный расход, сумма или категория")
            }
        }
        if (items.isEmpty() && errors.isEmpty()) errors += "Файл не содержит расходов"
        val data = if (month != null && items.isNotEmpty()) {
            compare(month.label(), control, Journal(items.map { it.expense }).total)
            MonthlyFile(month, items, warnings)
        } else null
        return CheckedFile(name, month, data, errors)
    }
}
