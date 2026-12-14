package kz.kbtu.library.ui.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kz.kbtu.library.data.repository.LibraryRepository
import kz.kbtu.library.model.Book
import kz.kbtu.library.model.Dvd
import kz.kbtu.library.model.ItemResult
import kz.kbtu.library.model.ItemType
import kz.kbtu.library.model.LibraryItem
import kz.kbtu.library.model.Magazine
import kz.kbtu.library.ui.Messenger
import kz.kbtu.library.ui.navigation.Screen
import kz.kbtu.library.ui.util.shortMessage

// Create and edit form of an item. The same screen is used for both: the route decides.
class ItemFormViewModel(
    private val repository: LibraryRepository,
    private val messenger: Messenger,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val editedId: Int? = savedStateHandle.get<Int>(Screen.ItemForm.ARG_ITEM_ID)
        ?.takeIf { it != Screen.ItemForm.NEW }

    // A new item may come pre-filled with a book found online; editing starts empty until loaded
    private val _state = MutableStateFlow(
        if (editedId != null) ItemFormState(itemId = editedId, isLoading = true)
        else savedStateHandle.prefilledForm() ?: ItemFormState()
    )
    val uiState: StateFlow<ItemFormState> = _state.asStateFlow()

    // Tells the screen to close after saving
    private val closeChannel = Channel<Unit>(Channel.BUFFERED)
    val closeEvents: Flow<Unit> = closeChannel.receiveAsFlow()

    init {
        if (editedId != null) {
            viewModelScope.launch {
                val item = repository.getItem(editedId)
                _state.update { if (item == null) it.copy(isLoading = false, notFound = true) else item.toFormState(editedId) }
            }
        }
    }

    // Fields cannot be changed to something invalid, e.g. letters in a number field
    fun onTypeChange(type: ItemType) = _state.update { it.copy(type = type) }
    fun onTitleChange(value: String) = _state.update { it.copy(title = value.take(MAX_TEXT)) }
    fun onYearChange(value: String) = _state.update { it.copy(year = value.digits(4)) }
    fun onAuthorChange(value: String) = _state.update { it.copy(author = value.take(MAX_TEXT)) }
    fun onPagesChange(value: String) = _state.update { it.copy(pages = value.digits(4)) }
    fun onGenreChange(value: String) = _state.update { it.copy(genre = value.take(MAX_TEXT)) }
    fun onIssueChange(value: String) = _state.update { it.copy(issue = value.digits(4)) }
    fun onMinutesChange(value: String) = _state.update { it.copy(minutes = value.digits(4)) }

    fun save() {
        val current = _state.value
        if (current.isSaving) return
        val data = ItemFormValidator.toItemData(current)
        if (data == null) {
            _state.update { it.copy(showErrors = true) }
            return
        }
        _state.update { it.copy(isSaving = true, formError = null) }
        viewModelScope.launch {
            val result = if (editedId == null) repository.addItem(data) else repository.updateItem(editedId, data)
            when (result) {
                is ItemResult.Saved -> {
                    messenger.show(
                        if (editedId == null) "Added \"${data.title}\" to the catalog"
                        else "Saved changes to \"${data.title}\""
                    )
                    closeChannel.send(Unit)
                }
                // The server checks the data again. The form stays open, so nothing typed is lost.
                is ItemResult.Invalid -> _state.update {
                    it.copy(isSaving = false, formError = result.fields.values.firstOrNull() ?: "The server rejected this item")
                }
                ItemResult.NotFound -> {
                    messenger.show("This item no longer exists")
                    closeChannel.send(Unit)
                }
                is ItemResult.Failed -> _state.update { it.copy(isSaving = false, formError = result.error.shortMessage()) }
            }
        }
    }

    private fun String.digits(max: Int) = filter(Char::isDigit).take(max)

    private fun LibraryItem.toFormState(id: Int) = ItemFormState(
        itemId = id,
        type = type,
        title = title,
        year = year.toString(),
        author = (this as? Book)?.author.orEmpty(),
        pages = (this as? Book)?.pages?.toString().orEmpty(),
        genre = (this as? Book)?.genre.orEmpty(),
        issue = (this as? Magazine)?.issueNumber?.toString().orEmpty(),
        minutes = (this as? Dvd)?.minutesLong?.toString().orEmpty()
    )

    private fun SavedStateHandle.prefilledForm(): ItemFormState? {
        val title = get<String>(Screen.ItemForm.ARG_TITLE) ?: return null
        return ItemFormState(
            title = title.take(MAX_TEXT),
            author = get<String>(Screen.ItemForm.ARG_AUTHOR).orEmpty().take(MAX_TEXT),
            year = get<String>(Screen.ItemForm.ARG_YEAR).orEmpty().digits(4),
            pages = get<String>(Screen.ItemForm.ARG_PAGES).orEmpty().digits(4),
            genre = get<String>(Screen.ItemForm.ARG_GENRE).orEmpty().take(MAX_TEXT)
        )
    }

    private companion object {
        const val MAX_TEXT = 80
    }
}
