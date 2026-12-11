package com.zachgrosser.shelf

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewModelScope
import com.thelightphone.sdk.InitialScreen
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
import com.thelightphone.sdk.textentry.LightTextEditResult
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightBottomBar
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.gridUnitsAsDp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LibraryState(
    val loaded: Boolean = false,
    val view: ShelfView = ShelfView.All,
    val books: List<Book> = emptyList(),
    val messages: List<String> = emptyList(),
) {
    val shown: List<Book> get() = booksIn(view, books)
}

class LibraryViewModel(private val store: ShelfStore, private val files: LibraryFiles) : LightViewModel<Unit>() {

    private val _state = MutableStateFlow(LibraryState())
    val state: StateFlow<LibraryState> = _state

    init {
        viewModelScope.launch { ShelfStore.changed.collect { reload() } }
        viewModelScope.launch { ShelfEntryPoint.uploads.collect { importUploads() } }
    }

    private suspend fun reload() {
        val books = store.books()
        _state.update { it.copy(loaded = true, books = books) }
        files.exportIfMissing(books)
    }

    private suspend fun importUploads() {
        val messages = files.importUploads(store)
        if (messages.isNotEmpty()) _state.update { it.copy(messages = messages) }
    }

    fun show(view: ShelfView) = _state.update { it.copy(view = view, messages = emptyList()) }

    fun clearMessages() = _state.update { it.copy(messages = emptyList()) }
}

@InitialScreen
class LibraryScreen(sealedActivity: SealedLightActivity) : LightScreen<Unit, LibraryViewModel>(sealedActivity) {

    override val viewModelClass: Class<LibraryViewModel>
        get() = LibraryViewModel::class.java

    override fun createViewModel() = LibraryViewModel(lightContext.shelfStore(), LibraryFiles(lightContext.fileShare))

    @Composable
    override fun Content() {
        val state by viewModel.state.collectAsState()
        ShelfTheme {
            LibraryContent(
                state = state,
                onBook = { openBook(it) },
                onPickView = { navigateTo({ ViewPickerScreen(it, state.view) }, viewModel::show) },
                onSearch = ::search,
                onAdd = {
                    viewModel.clearMessages()
                    navigateTo({ AddScreen(it, wishlist = state.view == ShelfView.Wishlist) }) { id -> openBook(id) }
                },
                onSettings = { navigateTo({ SettingsScreen(it) }) },
            )
        }
    }

    private fun openBook(id: String) = navigateTo({ BookScreen(it, id) })

    private fun search() {
        editText(title = "Search your shelf", text = "", singleLine = true, submitLabel = "SEARCH") { result ->
            if (result is LightTextEditResult.Submitted && result.text.isNotBlank()) {
                viewModel.afterEdit { navigateTo({ ShelfSearchScreen(it, result.text.trim()) }) }
            }
        }
    }
}

@Composable
internal fun LibraryContent(
    state: LibraryState,
    onBook: (String) -> Unit,
    onPickView: () -> Unit,
    onSearch: () -> Unit,
    onAdd: () -> Unit,
    onSettings: () -> Unit,
) {
    val unit = 1f.gridUnitsAsDp()
    ShelfPage(
        title = state.view.title,
        onBack = null,
        onTitleClick = onPickView,
        bottomBar = {
            LightBottomBar(
                items = listOf(
                    LightBarButton.LightIcon(icon = LightIcons.SETTINGS, onClick = onSettings, contentDescription = "Settings"),
                    LightBarButton.LightIcon(icon = LightIcons.LIST, onClick = onPickView, contentDescription = "Shelf, unread, read or wishlist"),
                    LightBarButton.LightIcon(icon = LightIcons.SEARCH, onClick = onSearch, contentDescription = "Search your shelf"),
                    LightBarButton.LightIcon(icon = LightIcons.ADD, onClick = onAdd, contentDescription = "Add a book"),
                ),
                modifier = Modifier.padding(bottom = unit),
            )
        },
    ) {
        state.messages.forEach { StatusLine(it) }
        val shown = state.shown
        when {
            !state.loaded -> Unit
            shown.isEmpty() -> Note(state.view.empty)
            else -> {
                StatusLine(countLabel(shown.size))
                shown.forEach { book ->
                    ListRow(title = book.title, detail = describe(book).takeIf { state.view != ShelfView.Wishlist } ?: book.author, onClick = { onBook(book.id) })
                }
            }
        }
    }
}

fun countLabel(count: Int) = if (count == 1) "1 book" else "$count books"

// Plain choice list: tap one and go back.
class ViewPickerScreen(sealedActivity: SealedLightActivity, private val current: ShelfView) :
    SimpleLightScreen<ShelfView>(sealedActivity) {

    @Composable
    override fun Content() {
        ShelfTheme {
            ViewPickerContent(current, onPick = { goBack(it) }, onBack = { goBack() })
        }
    }
}

@Composable
internal fun ViewPickerContent(current: ShelfView, onPick: (ShelfView) -> Unit, onBack: () -> Unit) {
    ShelfPage(title = "Show", onBack = onBack) {
        ShelfView.entries.forEach { view ->
            ListRow(
                title = view.title,
                detail = when (view) {
                    ShelfView.All -> "Every book you own"
                    ShelfView.Unread -> "Books you own and haven't read"
                    ShelfView.Read -> "Books you own and have read"
                    ShelfView.Wishlist -> "Books you'd like to get"
                } + if (view == current) " · showing" else "",
                onClick = { onPick(view) },
            )
        }
    }
}

// Results from the shelf, not Open Library.
class ShelfSearchScreen(sealedActivity: SealedLightActivity, private val initialQuery: String) :
    LightScreen<Unit, ShelfSearchViewModel>(sealedActivity) {

    override val viewModelClass: Class<ShelfSearchViewModel>
        get() = ShelfSearchViewModel::class.java

    override fun createViewModel() = ShelfSearchViewModel(lightContext.shelfStore(), initialQuery)

    @Composable
    override fun Content() {
        val state by viewModel.state.collectAsState()
        ShelfTheme {
            ShelfSearchContent(
                state = state,
                onBook = { id -> navigateTo({ BookScreen(it, id) }) },
                onEditQuery = {
                    editText(title = "Search your shelf", text = state.query, singleLine = true, submitLabel = "SEARCH") { result ->
                        if (result is LightTextEditResult.Submitted && result.text.isNotBlank()) viewModel.search(result.text.trim())
                    }
                },
                onBack = { goBack() },
            )
        }
    }
}

data class ShelfSearchState(val query: String, val results: List<Book>? = null)

class ShelfSearchViewModel(private val store: ShelfStore, query: String) : LightViewModel<Unit>() {

    private val _state = MutableStateFlow(ShelfSearchState(query))
    val state: StateFlow<ShelfSearchState> = _state

    init {
        viewModelScope.launch { ShelfStore.changed.collect { search(_state.value.query) } }
    }

    fun search(query: String) {
        viewModelScope.launch {
            _state.value = ShelfSearchState(query, Fuzzy.searchShelf(query, store.books()))
        }
    }
}

@Composable
internal fun ShelfSearchContent(
    state: ShelfSearchState,
    onBook: (String) -> Unit,
    onEditQuery: () -> Unit,
    onBack: () -> Unit,
) {
    ShelfPage(
        title = "“${state.query}”",
        onBack = onBack,
        onTitleClick = onEditQuery,
        rightButton = LightBarButton.LightIcon(icon = LightIcons.SEARCH, onClick = onEditQuery, contentDescription = "Change search"),
    ) {
        val results = state.results ?: return@ShelfPage
        if (results.isEmpty()) {
            Note("Nothing on your shelf or wishlist matches. Search looks at titles, authors, genres and notes.")
        } else {
            StatusLine(countLabel(results.size))
            results.forEach { book -> ListRow(title = book.title, detail = describe(book), onClick = { onBook(book.id) }) }
        }
    }
}
