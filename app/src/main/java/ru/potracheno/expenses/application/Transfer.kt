package ru.potracheno.expenses.application

import ru.potracheno.expenses.domain.*
import kotlinx.coroutines.CancellationException
import ru.potracheno.categories.domain.*
import java.time.Clock
import java.time.Instant
import java.time.YearMonth

data class Item(val expense: Expense, val tags: List<String> = emptyList())

data class MonthlyFile(
    val month: YearMonth,
    val items: List<Item>,
    val warnings: List<String> = emptyList()
)

data class CheckedFile(
    val name: String,
    val month: YearMonth? = null,
    val data: MonthlyFile? = null,
    val errors: List<String> = emptyList()
)

interface Documents {
    suspend fun read(reference: String): CheckedFile
    fun filename(month: YearMonth): String
    suspend fun contents(folder: String): Map<String, String>
    suspend fun write(folder: String, data: MonthlyFile, existing: String?)
}

interface TransferStore {
    suspend fun counts(): Map<YearMonth, Int>
    suspend fun activeKeys(): Set<String>
    suspend fun snapshot(month: YearMonth): MonthlyFile

    // Проверка снимка и все изменения выполняются в одной транзакции.
    suspend fun replace(plan: Replacement, at: Instant, create: (String) -> Category): Int
}

class StaleMonth : Exception()

data class Replacement(val source: CheckedFile, val previous: MonthlyFile) {
    val data get() = checkNotNull(source.data)

    fun resolve(active: Map<String, CategoryId>, at: Instant, create: (String) -> Category): Pair<List<Category>, List<Expense>> {
        val missing = linkedMapOf<String, Category>()
        val entries = data.items.map { item ->
            val ids = item.tags.mapTo(mutableSetOf()) { tag ->
                val key = tag.nameKey()
                active[key] ?: missing.getOrPut(key) { create(tag) }.id
            }
            item.expense.copy(categories = ids, createdAt = at, updatedAt = at)
        }
        return missing.values.toList() to entries
    }
}

data class ImportPlan(val files: List<CheckedFile>, val accepted: List<Replacement>, val newCategories: Int) {
    val additions = accepted.sumOf { it.data.items.size }
    val archived = accepted.sumOf { it.previous.items.size }
}

data class Outcome(val name: String, val error: String? = null, val added: Int = 0,
    val archived: Int = 0, val created: Int = 0, val warnings: List<String> = emptyList())

data class ExportPlan(val folder: String, val files: Map<String, MonthlyFile>, val conflicts: Map<String, String>)

interface Transfer {
    suspend fun prepare(references: List<String>): ImportPlan
    suspend fun importFiles(plan: ImportPlan, confirmed: Boolean): List<Outcome>
    suspend fun periods(): Map<YearMonth, Int>
    suspend fun prepareExport(folder: String, months: Set<YearMonth>): ExportPlan
    suspend fun export(plan: ExportPlan, overwrite: Boolean): List<Outcome>
}

class TransferExpenses(
    private val store: TransferStore,
    private val documents: Documents,
    private val clock: Clock,
    private val color: () -> CategoryColor = { CategoryColor.entries.random() }
) : Transfer {
    override suspend fun prepare(references: List<String>): ImportPlan {
        val sources = references.map { documents.read(it) }
        val groups = sources.groupBy { it.month }
        val accepted = mutableListOf<Replacement>()
        val keys = mutableSetOf<String>()
        val files = sources.map { file ->
            val same = groups.getValue(file.month)
            if (file.month != null && same.size > 1) {
                val conflict = "Совпадение месяца ${file.month} · ${same.joinToString { it.name }}"
                file.copy(errors = file.errors + conflict)
            } else {
                if (file.errors.isEmpty()) {
                    val data = checkNotNull(file.data)
                    accepted += Replacement(file, store.snapshot(data.month))
                    data.items.forEach { item -> item.tags.mapTo(keys) { it.nameKey() } }
                }
                file
            }
        }
        return ImportPlan(files, accepted, (keys - store.activeKeys()).size)
    }

    override suspend fun importFiles(plan: ImportPlan, confirmed: Boolean): List<Outcome> {
        if (!confirmed) return emptyList()
        val skipped = plan.files.filter { it.errors.isNotEmpty() }.map {
            Outcome(it.name, it.errors.joinToString("\n"), warnings = it.data?.warnings.orEmpty())
        }
        return skipped + plan.accepted.map { change ->
            val name = change.source.name
            val outcome = try {
                val created = store.replace(change, clock.instant()) { Category(CategoryId(), it.trim(), color()) }
                Outcome(name, added = change.data.items.size, archived = change.previous.items.size, created = created)
            } catch (e: CancellationException) {
                throw e
            } catch (_: StaleMonth) {
                Outcome(name, "Записи изменились. Выберите файлы заново")
            } catch (_: Exception) {
                Outcome(name, "Не удалось сохранить месяц. Изменения отменены")
            }
            outcome.copy(warnings = change.data.warnings)
        }
    }

    override suspend fun periods() = store.counts()

    override suspend fun prepareExport(folder: String, months: Set<YearMonth>): ExportPlan {
        val files = months.sorted().map { store.snapshot(it) }.filter { it.items.isNotEmpty() }
            .associateBy { documents.filename(it.month) }
        val conflicts = documents.contents(folder).filterKeys { it in files }
        return ExportPlan(folder, files, conflicts)
    }

    override suspend fun export(plan: ExportPlan, overwrite: Boolean): List<Outcome> {
        if (!overwrite && plan.conflicts.isNotEmpty()) return emptyList()
        return plan.files.map { (name, data) ->
            try {
                documents.write(plan.folder, data, plan.conflicts[name])
                Outcome(name)
            } catch (e: CancellationException) {
                throw e
            } catch (_: SecurityException) {
                Outcome(name, "Нет доступа к документу")
            } catch (_: IllegalStateException) {
                Outcome(name, "Имя занято или документ изменился")
            } catch (_: Exception) {
                Outcome(name, "Ошибка записи. Файл может быть неполным")
            }
        }
    }
}
