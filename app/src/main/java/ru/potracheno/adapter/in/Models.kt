package ru.potracheno.adapter.`in`

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import ru.potracheno.BuildConfig
import ru.potracheno.expenses.application.*
import ru.potracheno.expenses.domain.*
import ru.potracheno.tags.application.*
import ru.potracheno.tags.domain.*
import java.math.BigInteger
import java.time.*
import java.time.format.DateTimeFormatter
import javax.inject.Inject

val dateFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.uuuu")
    .withResolverStyle(java.time.format.ResolverStyle.STRICT)

fun BigInteger.rubles(group: Boolean = true): String {
    val digits = toString().padStart(3, '0')
    val whole = digits.dropLast(2)
    val part = digits.takeLast(2)
    val formatted = if (group) whole.reversed().chunked(3).joinToString(" ").reversed() else whole
    return if (part == "00") formatted else "$formatted,$part"
}

internal const val WRITE_ERROR = "Не удалось записать. Повторите попытку"

internal fun reportFailure() {
    if (BuildConfig.DEBUG) Log.w("Potracheno", "storage E_WRITE")
}

data class ExpenseForm(
    val draft: Draft,
    val date: String = draft.date.format(dateFormat),
    val busy: Boolean = false,
    val confirmation: Boolean = false,
    val invalid: InvalidFields? = null,
    val dateError: Boolean = false,
    val error: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class JournalModel @Inject constructor(private val expenses: Expenses) : ViewModel() {
    fun current(): YearMonth = YearMonth.from(expenses.today())
    private val selected = MutableStateFlow(current())
    val month = selected.asStateFlow()
    val journal = selected.flatMapLatest { month ->
        expenses.journal(month).map { month to it }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val editing = MutableStateFlow<ExpenseForm?>(null)
    val form = editing.asStateFlow()
    private val matches = MutableStateFlow<List<Expense>>(emptyList())
    val suggestions = matches.asStateFlow()
    private var search: Job? = null

    fun select(month: YearMonth) { selected.value = month }

    fun open(item: Expense? = null) {
        val draft = if (item == null) Draft(expenses.today()) else Draft(
            item.expenseDate, item.money.kopecks.toBigInteger().rubles(false), item.name, item.tags, item
        )
        editing.value = ExpenseForm(draft)
    }

    private fun resetSearch() {
        search?.cancel()
        matches.value = emptyList()
    }

    fun dismiss() {
        if (editing.value?.busy == true) return
        resetSearch()
        editing.value = null
    }

    fun change(form: ExpenseForm) {
        if (editing.value?.busy == true) return
        editing.value = form.copy(invalid = null, dateError = false, error = null)
    }

    fun name(value: String) {
        val old = editing.value ?: return
        change(old.copy(draft = old.draft.copy(name = value)))
        resetSearch()
        search = viewModelScope.launch {
            expenses.search(value).collect {
                if (isActive && editing.value?.draft?.name == value) matches.value = it
            }
        }
    }

    fun choose(item: Expense) {
        val old = editing.value ?: return
        resetSearch()
        change(old.copy(draft = old.draft.copy(name = item.name, tags = item.tags)))
    }

    fun toggle(id: TagId) {
        val old = editing.value ?: return
        val ids = old.draft.tags
        change(old.copy(draft = old.draft.copy(tags = if (id in ids) ids - id else ids + id)))
    }

    fun submit(delete: Boolean = false) {
        val old = editing.value ?: return
        if (old.busy) return
        val date = runCatching { LocalDate.parse(old.date, dateFormat) }.getOrNull()
        if (!delete && (date == null || date.year !in 1..9999)) {
            editing.value = old.copy(dateError = true)
            return
        }
        editing.value = old.copy(busy = true, confirmation = false)
        viewModelScope.launch {
            try {
                if (delete) expenses.delete(checkNotNull(old.draft.original).id)
                else expenses.save(old.draft.copy(date = checkNotNull(date)))
                resetSearch()
                editing.value = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: InvalidFields) {
                editing.value = old.copy(invalid = e)
            } catch (_: Exception) {
                editing.value = old.copy(confirmation = false, error = WRITE_ERROR)
            }
        }
    }
}

data class TagForm(
    val id: TagId? = null,
    val name: String = "",
    val color: TagColor = TagColor.GREEN,
    val busy: Boolean = false,
    val links: Int? = null,
    val error: String? = null
)

@HiltViewModel
class TagsModel @Inject constructor(private val tags: Tags) : ViewModel() {
    val directory = tags.all().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private val editing = MutableStateFlow<TagForm?>(null)
    val form = editing.asStateFlow()

    fun open(tag: Tag? = null) {
        editing.value = if (tag == null) TagForm() else TagForm(tag.id, tag.name, tag.color)
    }

    fun change(value: TagForm?) {
        if (editing.value?.busy != true) editing.value = value?.copy(error = null)
    }

    fun confirm() = write { it.copy(links = tags.count(checkNotNull(it.id))) }

    fun submit(onSaved: (TagId) -> Unit) = write {
        if (it.links != null) tags.delete(checkNotNull(it.id))
        else onSaved(tags.save(it.id, it.name, it.color).id)
        null
    }

    private fun write(operation: suspend (TagForm) -> TagForm?) {
        val old = editing.value ?: return
        if (old.busy) return
        editing.value = old.copy(busy = true)
        viewModelScope.launch {
            editing.value = try {
                operation(old)
            } catch (e: CancellationException) {
                throw e
            } catch (_: EmptyName) {
                old.copy(error = "Введите название")
            } catch (_: DuplicateName) {
                old.copy(error = "Название уже занято")
            } catch (_: Exception) {
                old.copy(links = null, error = WRITE_ERROR)
            }
        }
    }
}
