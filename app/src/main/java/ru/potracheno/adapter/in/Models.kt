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
import ru.potracheno.categories.application.*
import ru.potracheno.categories.domain.*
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

sealed interface JournalEvent {
    data class Deleted(val id: ExpenseId) : JournalEvent
    data object Failure : JournalEvent
}

data class ArchiveRequest(val query: String = "", val filters: ArchiveFilters = ArchiveFilters())
data class FilterDraft(val filters: ArchiveFilters, val error: Bound? = null)

data class ExpenseForm(
    val draft: Draft,
    val reveal: CategoryId? = null,
    val date: String = draft.date.format(dateFormat),
    val busy: Boolean = false,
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

    private val request = MutableStateFlow(ArchiveRequest())
    val archiveRequest = request.asStateFlow()
    val archive = request.flatMapLatest { current ->
        expenses.archive(current.query, current.filters).map { current to it }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(0, 0), null)
    private val filters = MutableStateFlow<FilterDraft?>(null)
    val filterDraft = filters.asStateFlow()

    fun query(text: String) { request.update { it.copy(query = text) } }
    fun draft(value: ArchiveFilters?) { filters.value = value?.let { FilterDraft(it) } }
    fun applyFilters(value: ArchiveFilters) {
        try {
            value.criteria("", ZoneOffset.UTC)
            request.update { it.copy(filters = value) }
            draft(null)
        } catch (e: InvalidBound) {
            filters.value = FilterDraft(value, e.field)
        }
    }

    private val editing = MutableStateFlow<ExpenseForm?>(null)
    val form = editing.asStateFlow()
    private val matches = MutableStateFlow<List<Expense>>(emptyList())
    val suggestions = matches.asStateFlow()
    private var search: Job? = null

    fun select(month: YearMonth) { selected.value = month }

    fun open(item: Expense? = null) {
        val draft = if (item == null) Draft(expenses.today()) else Draft(
            item.expenseDate, item.money.kopecks.toBigInteger().rubles(false), item.name, item.categories, item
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
        change(old.copy(draft = old.draft.copy(name = item.name, categories = item.categories)))
    }

    fun created(id: CategoryId) {
        val old = editing.value ?: return
        change(old.copy(draft = old.draft.copy(categories = old.draft.categories + id), reveal = id))
    }

    fun revealed() {
        editing.value = editing.value?.copy(reveal = null)
    }

    fun toggle(id: CategoryId) {
        val old = editing.value ?: return
        val ids = old.draft.categories
        change(old.copy(draft = old.draft.copy(categories = if (id in ids) ids - id else ids + id)))
    }

    private val events = kotlinx.coroutines.channels.Channel<JournalEvent>(kotlinx.coroutines.channels.Channel.BUFFERED)
    val notifications = events.receiveAsFlow()

    private fun write(onFailure: () -> Unit = {}, operation: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                operation()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                onFailure()
                reportFailure()
                events.send(JournalEvent.Failure)
            }
        }
    }

    fun delete(id: ExpenseId) = write {
        expenses.delete(id)
        events.send(JournalEvent.Deleted(id))
    }

    fun restore(id: ExpenseId) = write { expenses.restore(id) }
    fun reorder(date: LocalDate, ids: List<ExpenseId>, onFailure: () -> Unit = {}) =
        write(onFailure) { expenses.reorder(date, ids) }

    fun submit() {
        val old = editing.value ?: return
        if (old.busy) return
        val date = runCatching { LocalDate.parse(old.date, dateFormat) }.getOrNull()
        if (date == null || date.year !in Journal.years) {
            editing.value = old.copy(dateError = true)
            return
        }
        editing.value = old.copy(busy = true)
        viewModelScope.launch {
            try {
                expenses.save(old.draft.copy(date = date))
                resetSearch()
                editing.value = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: InvalidFields) {
                editing.value = old.copy(invalid = e)
            } catch (_: Exception) {
                editing.value = old.copy(error = WRITE_ERROR)
            }
        }
    }
}

enum class CategoryScreen { FORM, SYMBOLS, COLOR }

data class CategoryForm(
    val id: CategoryId? = null,
    val name: String = "",
    val color: Shade = CategoryColor.GREEN,
    val icon: IconKey? = null,
    val screen: CategoryScreen = CategoryScreen.FORM,
    val query: String = "",
    val picker: ColorDraft? = null,
    val reveal: Rgb? = null,
    val busy: Boolean = false,
    val links: Int? = null,
    val error: String? = null
)

@HiltViewModel
class CategoriesModel @Inject constructor(private val categories: Categories) : ViewModel() {
    val samples = categories.samples().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val directory = categories.all().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private val editing = MutableStateFlow<CategoryForm?>(null)
    val form = editing.asStateFlow()

    fun open(category: Category? = null) {
        editing.value = if (category == null) CategoryForm() else CategoryForm(
            category.id, category.name, category.color, category.icon, reveal = category.color as? Rgb
        )
    }

    fun change(value: CategoryForm?) {
        if (editing.value?.busy != true) editing.value = value?.copy(error = null)
    }

    fun back() {
        val old = editing.value ?: return
        change(if (old.screen == CategoryScreen.FORM) null
            else old.copy(screen = CategoryScreen.FORM, query = "", picker = null))
    }

    fun saveColor() = write {
        val rgb = checkNotNull(it.picker?.rgb)
        categories.addSample(rgb)
        it.copy(color = rgb, screen = CategoryScreen.FORM, picker = null, reveal = rgb)
    }

    fun removeSample(color: Rgb) = write {
        categories.removeSample(color)
        it.copy(error = null)
    }

    fun revealed() {
        editing.value = editing.value?.copy(reveal = null)
    }

    fun confirm() = write { it.copy(links = categories.count(checkNotNull(it.id))) }

    fun submit(onSaved: (CategoryId) -> Unit) = write {
        if (it.links != null) categories.delete(checkNotNull(it.id))
        else onSaved(categories.save(it.id, it.name, it.color, it.icon).id)
        null
    }

    private fun write(operation: suspend (CategoryForm) -> CategoryForm?) {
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
