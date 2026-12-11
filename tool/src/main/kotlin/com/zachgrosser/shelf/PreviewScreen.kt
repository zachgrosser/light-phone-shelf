package com.zachgrosser.shelf

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewModelScope
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.textentry.LightTextEditResult
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightIcons
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed interface PreviewSource {
    data class Lookup(val isbn: String) : PreviewSource
    data class Picked(val candidate: Candidate) : PreviewSource
}

sealed interface PreviewState {
    data object Loading : PreviewState
    data class NotFound(val isbn: String) : PreviewState
    data class Failed(val message: String) : PreviewState
    data class Ready(val candidate: Candidate, val existingId: String? = null) : PreviewState
}

class PreviewViewModel(private val store: ShelfStore, private val source: PreviewSource) : LightViewModel<String>() {

    private val _state = MutableStateFlow<PreviewState>(PreviewState.Loading)
    val state: StateFlow<PreviewState> = _state

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            _state.value = PreviewState.Loading
            _state.value = when (source) {
                is PreviewSource.Picked -> ready(source.candidate)
                is PreviewSource.Lookup -> OpenLibraryApi().byIsbn(source.isbn).fold(
                    onSuccess = { found -> found?.let { ready(it) } ?: PreviewState.NotFound(source.isbn) },
                    onFailure = { PreviewState.Failed(errorMessage(it)) },
                )
            }
        }
    }

    private suspend fun ready(candidate: Candidate): PreviewState.Ready {
        val existing = store.books().firstOrNull { sameBook(it, candidate.title, candidate.author, candidate.isbn) }
        return PreviewState.Ready(candidate, existing?.id)
    }

    fun add(owned: Boolean, done: (String) -> Unit) {
        val ready = _state.value as? PreviewState.Ready ?: return
        viewModelScope.launch { done(store.add(ready.candidate, owned).id) }
    }

    fun addTitle(title: String, isbn: String, owned: Boolean, done: (String) -> Unit) {
        viewModelScope.launch {
            val book = store.addTitle(title, isbn)
            if (!owned) store.edit(book.id) { it.copy(owned = false) }
            done(book.id)
        }
    }
}

class PreviewScreen(
    sealedActivity: SealedLightActivity,
    private val source: PreviewSource,
    private val wishlist: Boolean,
) : LightScreen<String, PreviewViewModel>(sealedActivity) {

    override val viewModelClass: Class<PreviewViewModel>
        get() = PreviewViewModel::class.java

    override fun createViewModel() = PreviewViewModel(lightContext.shelfStore(), source)

    @Composable
    override fun Content() {
        val state by viewModel.state.collectAsState()
        ShelfTheme {
            when (val current = state) {
                PreviewState.Loading -> MessageScreen(title = "Looking up", message = "Looking it up…", onBack = { goBack() })
                is PreviewState.Failed -> PreviewMessage(current.message, onRetry = viewModel::load, onBack = { goBack() })
                is PreviewState.NotFound -> NotFoundContent(
                    isbn = current.isbn,
                    onManual = {
                        editText(title = "Title", text = "", singleLine = true, submitLabel = "NEXT") { result ->
                            if (result is LightTextEditResult.Submitted && result.text.isNotBlank()) {
                                viewModel.addTitle(result.text, current.isbn, owned = !wishlist) { goBack(it) }
                            }
                        }
                    },
                    onBack = { goBack() },
                )
                is PreviewState.Ready -> PreviewContent(
                    state = current,
                    wishlistFirst = wishlist,
                    onAdd = { owned -> viewModel.add(owned) { goBack(it) } },
                    onOpenExisting = { current.existingId?.let { goBack(it) } },
                    onBack = { goBack() },
                )
            }
        }
    }
}

@Composable
internal fun PreviewContent(
    state: PreviewState.Ready,
    wishlistFirst: Boolean,
    onAdd: (owned: Boolean) -> Unit,
    onOpenExisting: () -> Unit,
    onBack: () -> Unit,
) {
    val book = state.candidate
    ShelfPage(title = "Book", onBack = onBack) {
        BookSummary(book.title, book.subtitle, book.author)
        Field("Genre", book.genre, "Not known", onClick = null)
        if (book.year.isNotEmpty()) Field("Published", listOf(book.year, book.publisher).filter { it.isNotEmpty() }.joinToString(", "), "", onClick = null)
        if (book.pages.isNotEmpty()) Field("Pages", book.pages, "", onClick = null)
        if (book.isbn.isNotEmpty()) Field("ISBN", book.isbn, "", onClick = null)
        ListHeading(if (state.existingId != null) "Already on your shelf" else "Add it")
        if (state.existingId != null) ActionRow("Open it", onOpenExisting)
        val actions = listOf<Pair<String, () -> Unit>>(
            "Add to shelf" to { onAdd(true) },
            "Add to wishlist" to { onAdd(false) },
        )
        (if (wishlistFirst) actions.reversed() else actions).forEach { (text, action) -> ActionRow(text, action) }
    }
}

@Composable
internal fun NotFoundContent(isbn: String, onManual: () -> Unit, onBack: () -> Unit) {
    ShelfPage(title = "Not found", onBack = onBack) {
        Note("Open Library doesn't have ISBN $isbn. You can add it yourself; Shelf keeps the ISBN.")
        ActionRow("Enter it yourself", onManual)
    }
}

@Composable
internal fun PreviewMessage(message: String, onRetry: () -> Unit, onBack: () -> Unit) {
    ShelfPage(title = "Book", onBack = onBack) {
        Note(message)
        ActionRow("Try again", onRetry)
    }
}

class ResultsViewModel(query: String) : LightViewModel<String>() {

    private val _state = MutableStateFlow<ResultsState>(ResultsState.Loading(query))
    val state: StateFlow<ResultsState> = _state

    init {
        search(query)
    }

    fun search(query: String) {
        viewModelScope.launch {
            _state.value = ResultsState.Loading(query)
            _state.value = OpenLibraryApi().search(query).fold(
                onSuccess = { ResultsState.Ready(query, it) },
                onFailure = { ResultsState.Failed(query, errorMessage(it)) },
            )
        }
    }
}

sealed interface ResultsState {
    val query: String
    data class Loading(override val query: String) : ResultsState
    data class Failed(override val query: String, val message: String) : ResultsState
    data class Ready(override val query: String, val results: List<Candidate>) : ResultsState
}

class ResultsScreen(
    sealedActivity: SealedLightActivity,
    private val query: String,
    private val wishlist: Boolean,
) : LightScreen<String, ResultsViewModel>(sealedActivity) {

    override val viewModelClass: Class<ResultsViewModel>
        get() = ResultsViewModel::class.java

    override fun createViewModel() = ResultsViewModel(query)

    @Composable
    override fun Content() {
        val state by viewModel.state.collectAsState()
        ShelfTheme {
            ResultsContent(
                state = state,
                onPick = { candidate ->
                    navigateTo({ PreviewScreen(it, PreviewSource.Picked(candidate), wishlist) }) { id -> goBack(id) }
                },
                onEditQuery = {
                    editText(title = "Title or author", text = state.query, singleLine = true, submitLabel = "SEARCH") { result ->
                        if (result is LightTextEditResult.Submitted && result.text.isNotBlank()) viewModel.search(result.text.trim())
                    }
                },
                onManual = {
                    // Start from what they typed; they can fix it on the book's screen.
                    navigateTo({ PreviewScreen(it, PreviewSource.Picked(Candidate(title = state.query)), wishlist) }) { id -> goBack(id) }
                },
                onBack = { goBack() },
            )
        }
    }
}

@Composable
internal fun ResultsContent(
    state: ResultsState,
    onPick: (Candidate) -> Unit,
    onEditQuery: () -> Unit,
    onManual: () -> Unit,
    onBack: () -> Unit,
) {
    ShelfPage(
        title = "“${state.query}”",
        onBack = onBack,
        onTitleClick = onEditQuery,
        rightButton = LightBarButton.LightIcon(icon = LightIcons.SEARCH, onClick = onEditQuery, contentDescription = "Change search"),
    ) {
        when (state) {
            is ResultsState.Loading -> StatusLine("Searching Open Library…")
            is ResultsState.Failed -> Note(state.message)
            is ResultsState.Ready -> {
                if (state.results.isEmpty()) Note("No matches. Try fewer words, or just the title.")
                state.results.forEach { candidate ->
                    ListRow(
                        title = candidate.title,
                        detail = listOf(candidate.author, candidate.year).filter { it.isNotEmpty() }.joinToString(" · "),
                        onClick = { onPick(candidate) },
                    )
                }
                ListHeading("Not here?")
                ActionRow("Add “${state.query}” yourself", onManual)
            }
        }
    }
}
