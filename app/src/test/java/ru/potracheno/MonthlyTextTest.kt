package ru.potracheno

import org.junit.Assert.*
import org.junit.Test
import ru.potracheno.adapter.out.MonthlyText
import ru.potracheno.expenses.domain.Journal

class MonthlyTextTest {
    private fun read(text: String) = MonthlyText.read("а.txt", text.byteInputStream())
    private val header = "Расходы/Май 2025"
    private val example = """
        Расходы/Май 2025 (25,50р)

        ##1
        Сок: 15,50р [Дом] [Еда]
        Чай: 10р
        ##1 (25,50р)
    """.trimIndent() + "\n"

    @Test fun legacy() {
        val result = read("\uFEFF\r\n  Расходы/Январь 2025  \r\n ##01 \r\n Чай: 10р \r\nЧай: 10р\nСок: 12.5 р\n##3\nВода: 7,50₽\nХлеб: 20 руб.")
        assertEquals(emptyList<String>(), result.errors)
        val file = result.data!!
        assertTrue(file.warnings.isEmpty())
        val journal = Journal(file.items.map { it.expense })
        assertEquals(listOf(2750, 3250), journal.days.map { it.total.toInt() })
        assertEquals(6000, journal.total.toInt())
        assertEquals(listOf("Чай", "Чай", "Сок"), journal.days.last().entries.map { it.name })
    }

    @Test fun invalid() {
        val leap = "Расходы/Февраль 2024\n\n##29\nЧай: 1р"
        assertTrue(read(leap).errors.isEmpty())
        assertTrue(read(leap.replace("2024", "2025")).errors.first().startsWith("Строка 3"))
        for (bad in listOf("0р", "1,005р", "92233720368547758,08р", "2р [", "1р []", "-1р", "1р xyz")) {
            assertTrue(read("$header\n##1\n\nСок: $bad").errors.single().startsWith("Строка 4"))
        }
        for (bad in listOf("", " ", header, "Ошибка", "$header\nЧай: 1р", "$header\n##1\n$header",
            "$header\n##1\nЧай: 1р\n##2 (1р)", "$header\n##0")) assertTrue(read(bad).errors.isNotEmpty())
        assertTrue(MonthlyText.read("x", (example.toByteArray() + 0xff.toByte()).inputStream()).errors.single().contains("UTF-8"))
    }

    @Test fun categoryCannotRedefinePrice() {
        for (line in listOf(
            "Книга: 90р [Дом: 1р",
            "Книга: 90р [Дом: 1р [Еда]",
            "Книга: 90 руб. [Еда] [Дом: 1₽",
            "Книга: 90₽[Дом: 1р [Мир: 2р",
            "Книга: 90р [Дом\\]: 1р",
            "Книга: 90р [Дом]: 1р",
            "Книга: 1,005р [Дом: 1р",
            "Книга: 0р [Дом: 1р"
        )) {
            val result = read("Расходы/Октябрь 2026\n##1\n$line")
            assertTrue(line, result.errors.singleOrNull()?.startsWith("Строка 3") == true)
            assertNull(result.data)
        }
    }

    @Test fun ambiguousNamesRoundTrip() {
        val file = read("$header\n##1\nСерия [2]: цена: 10р за штуку: 90р [Дом: 1р]").data!!
        val item = file.items.single()
        assertEquals("Серия [2]: цена: 10р за штуку", item.expense.name)
        assertEquals(9000L, item.expense.money.kopecks)
        assertEquals(listOf("Дом: 1р"), item.tags)
        for (name in listOf("Книга: 90р [Дом", "Книга: 90р [Дом: 1р]", "Цена: 10р", "А: 1р \\[б]")) {
            val data = file.copy(items = listOf(item.copy(expense = item.expense.copy(name = name))))
            val checked = read(MonthlyText.format(data))
            assertTrue(checked.errors.isEmpty())
            val restored = checked.data!!.items.single()
            assertEquals(name, restored.expense.name)
            assertEquals(item.expense.money, restored.expense.money)
            assertEquals(item.tags, restored.tags)
        }
    }

    @Test fun calendarLimits() {
        for (year in listOf("0000", "10000", "-001", "+001", "001", "202A")) {
            val result = read("Расходы/Январь $year\n##1\nСок: 10р [Зима]")
            assertTrue(year, result.errors.singleOrNull()?.startsWith("Строка 1") == true)
            assertNull(result.month)
            assertNull(result.data)
        }
        for (bad in listOf("Февраль 0001\n##29", "Февраль 1900\n##29", "Апрель 9999\n##31",
            "Декабрь 9999\n##32", "Январь 0001\n##00")) {
            assertTrue(read("Расходы/$bad\nСок: 10р").errors.first().startsWith("Строка 2"))
        }
        assertTrue(read("\uFEFF\n\nРасходы/Январь 0000").errors.single().startsWith("Строка 3"))
    }

    @Test fun calendarRoundTrip() {
        for ((month, date) in listOf("Январь 0001" to "0001-01-01", "Февраль 2000" to "2000-02-29",
            "Декабрь 9999" to "9999-12-31")) {
            val day = date.takeLast(2).toInt()
            val text = "Расходы/$month (10р)\n\n##$day\nСок: 10р [Зима]\n##$day (10р)\n"
            val file = read(text).data!!
            assertEquals(date.take(7) + " " + month.substringBefore(' ') + ".txt", MonthlyText.filename(file.month))
            val encoded = MonthlyText.format(file)
            assertEquals(text, encoded)
            val checked = read(encoded)
            assertTrue(checked.errors.isEmpty())
            assertEquals(date, checked.data!!.items.single().expense.expenseDate.toString())
            assertTrue(checked.data!!.warnings.isEmpty())
        }
    }

    @Test fun totals() {
        val huge = "$header (184467440737095516,14р)\n##1\n" + "А: 92233720368547758,07р\n".repeat(2) +
            "##1 (184467440737095516,14р)\n"
        assertTrue(read(huge).data!!.warnings.isEmpty())
        assertTrue(MonthlyText.format(read(huge).data!!).contains("184467440737095516,14р"))
        val warnings = read("$header (100р)\n##5\nА: 40р\nБ: 70р\n##5 (90р)").data!!.warnings
        assertEquals(2, warnings.size)
        assertTrue(warnings.first().contains("90 ₽") && warnings.last().contains("100 ₽"))
        assertTrue(warnings.all { it.contains("110 ₽") })
        assertEquals(1, read(example.replaceFirst("25,50", "0")).data!!.warnings.size)
    }

    @Test fun roundTrip() {
        val file = read(example).data!!
        assertEquals("2025-05 Май.txt", MonthlyText.filename(file.month))
        assertEquals(example, MonthlyText.format(file))
        val special = "К: 1р [сок]\\n\\q\n\r: тест"
        val first = file.items.first()
        val modified = file.copy(items = listOf(first.copy(expense = first.expense.copy(name = special, dayPosition = 3),
            tags = listOf(special)), file.items.last()))
        val restored = read(MonthlyText.format(modified)).data!!
        assertEquals(listOf("Чай", special), restored.items.map { it.expense.name })
        assertEquals(listOf(special), restored.items.last().tags)
        assertTrue(restored.warnings.isEmpty())
    }
}
