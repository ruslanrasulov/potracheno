package ru.potracheno.adapter.`in`

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import ru.potracheno.expenses.application.*
import java.time.YearMonth
import javax.inject.Inject

enum class PeriodChoice(val title: String) {
    ALL("Все расходы"), YEAR("За год"), CUSTOM("Выборочно")
}

enum class TransferPhase(val label: String) {
    CHECK("Проверяем файлы…"), IMPORT("Импортируем расходы…"),
    PERIODS("Загружаем месяцы…"), EXPORT("Экспортируем расходы…")
}

data class TransferState(
    val exporting: Boolean = false,
    val phase: TransferPhase? = null,
    val error: String? = null,
    val preview: ImportPlan? = null,
    val confirmation: ExportPlan? = null,
    val report: List<Outcome>? = null,
    val periods: Map<YearMonth, Int> = emptyMap(),
    val choice: PeriodChoice = PeriodChoice.ALL,
    val selected: Set<YearMonth> = emptySet()
) {
    val busy get() = phase != null
    val success = report?.takeIf { files ->
        files.isNotEmpty() && files.all { it.error == null && it.warnings.isEmpty() }
    }?.let { TransferSuccess(exporting, it.size) }
}

data class TransferSuccess(val exporting: Boolean, val count: Int) {
    fun message(): String {
        val verb = if (exporting) "Экспортирован" else "Импортирован"
        val noun = fileNoun(count)
        return verb + (if (noun == "файл") "" else "о") + " $count $noun"
    }
}

internal fun fileNoun(count: Int) = when {
    count % 100 in 11..14 -> "файлов"
    count % 10 == 1 -> "файл"
    count % 10 in 2..4 -> "файла"
    else -> "файлов"
}

@HiltViewModel
class TransferModel @Inject constructor(private val transfer: Transfer) : ViewModel() {
    private val current = MutableStateFlow(TransferState())
    val state = current.asStateFlow()

    private fun execute(phase: TransferPhase, operation: suspend (TransferState) -> TransferState) {
        val start = current.value
        if (start.busy) return
        current.value = start.copy(phase = phase, error = null)
        viewModelScope.launch {
            current.value = try {
                withContext(Dispatchers.IO) { operation(start.copy(error = null)) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                start.copy(confirmation = null, error = if (start.exporting)
                    "Не удалось получить данные. Проверьте доступ к папке" else "Не удалось проверить файлы")
            }
        }
    }

    fun reset() { if (!current.value.busy) current.value = TransferState() }

    fun exportTab() = execute(TransferPhase.PERIODS) {
        val periods = transfer.periods().toSortedMap(reverseOrder())
        TransferState(exporting = true, periods = periods, selected = periods.keys)
    }

    fun select(choice: PeriodChoice, months: Set<YearMonth>) {
        if (!current.value.busy) current.update {
            it.copy(choice = choice, selected = months, report = null, error = null)
        }
    }

    fun checkFiles(references: List<String>) {
        if (references.isNotEmpty()) execute(TransferPhase.CHECK) { TransferState(preview = transfer.prepare(references)) }
    }

    fun confirmImport() {
        val plan = current.value.preview ?: return
        if (plan.accepted.isNotEmpty()) execute(TransferPhase.IMPORT) { TransferState(report = transfer.importFiles(plan, true)) }
    }

    fun folder(reference: String) {
        if (current.value.selected.isEmpty()) return
        execute(TransferPhase.EXPORT) {
            val plan = transfer.prepareExport(reference, it.selected)
            if (plan.conflicts.isEmpty()) it.copy(report = transfer.export(plan, false))
            else it.copy(confirmation = plan, report = null)
        }
    }

    fun overwrite(confirmed: Boolean) {
        if (current.value.busy) return
        val plan = current.value.confirmation ?: return
        if (!confirmed) current.update { it.copy(confirmation = null) }
        else execute(TransferPhase.EXPORT) { it.copy(confirmation = null, report = transfer.export(plan, true)) }
    }
}
