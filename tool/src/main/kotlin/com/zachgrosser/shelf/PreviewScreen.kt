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
    data class Lookup(val code: String) : PreviewSource
    data class Picked(val candidate: Candidate) : PreviewSource
}

sealed interface PreviewState {
    data object Loading : PreviewState
    data class NotFound(val code: String) : PreviewState
    data class Failed(val message: String) : PreviewState
    data class Ready(val candidate: Candidate, val existingId: String? = null) : PreviewState
}

class PreviewViewModel(
    private val store: ShelfStore,
    private val type: MediaType,
    private val source: PreviewSource,
) : LightViewModel<String>() {

    private val catalog = Catalog.of(type)

    private val _state = MutableStateFlow<PreviewState>(PreviewState.Loading)
    val state: StateFlow<PreviewState> = _state

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            _state.value = PreviewState.Loading
            _state.value = when (source) {
                is PreviewSource.Picked -> ready(catalog.complete(source.candidate))
                is PreviewSource.Lookup -> catalog.byCode(source.code).fold(
                    onSuccess = { found -> found?.let { ready(it) } ?: PreviewState.NotFound(source.code) },
                    onFailure = { PreviewState.Failed(errorMessage(it, catalog.name)) },
                )
            }
        }
    }

    private suspend fun ready(candidate: Candidate): PreviewState.Ready {
        val existing = store.items().firstOrNull { sameItem(it, type, candidate.title, candidate.creator, candidate.code) }
        return PreviewState.Ready(candidate, existing?.id)
    }

    fun add(owned: Boolean, done: (String) -> Unit) {
        val ready = _state.value as? PreviewState.Ready ?: return
        viewModelScope.launch { done(store.add(ready.candidate, type, owned).id) }
    }

    fun addTitle(title: String, code: String, owned: Boolean, done: (String) -> Unit) {
        viewModelScope.launch { done(store.add(Candidate(title.trim(), code = code), type, owned).id) }
    }
}

class PreviewScreen(
    sealedActivity: SealedLightActivity,
    private val type: MediaType,
    private val source: PreviewSource,
    private val wishlist: Boolean,
) : LightScreen<String, PreviewViewModel>(sealedActivity) {

    override val viewModelClass: Class<PreviewViewModel>
        get() = PreviewViewModel::class.java

    override fun createViewModel() = PreviewViewModel(lightContext.shelfStore(), type, source)

    @Composable
    override fun Content() {
        val state by viewModel.state.collectAsState()
        ShelfTheme {
            when (val current = state) {
                PreviewState.Loading -> MessageScreen(title = "Looking up", message = "Looking it up…", onBack = { goBack() })
                is PreviewState.Failed -> PreviewMessage(type, current.message, onRetry = viewModel::load, onBack = { goBack() })
                is PreviewState.NotFound -> NotFoundContent(
                    type = type,
                    code = current.code,
                    onManual = {
                        editText(title = "Title", text = "", singleLine = true, submitLabel = "NEXT") { result ->
                            if (result is LightTextEditResult.Submitted && result.text.isNotBlank()) {
                                viewModel.addTitle(result.text, current.code, owned = !wishlist) { goBack(it) }
                            }
                        }
                    },
                    onBack = { goBack() },
                )
                is PreviewState.Ready -> PreviewContent(
                    type = type,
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
    type: MediaType,
    state: PreviewState.Ready,
    wishlistFirst: Boolean,
    onAdd: (owned: Boolean) -> Unit,
    onOpenExisting: () -> Unit,
    onBack: () -> Unit,
) {
    val found = state.candidate
    ShelfPage(title = type.heading, onBack = onBack) {
        Summary(found.title, found.subtitle, found.creator)
        Field("Genre", found.genre, "Not known", onClick = null)
        val released = listOf(found.year, found.publisher).filter { it.isNotEmpty() }.joinToString(", ")
        if (released.isNotEmpty()) Field(type.released, released, "", onClick = null)
        if (found.length.isNotEmpty()) Field(type.length, found.length, "", onClick = null)
        if (found.code.isNotEmpty()) Field(type.code, found.code, "", onClick = null)
        ListHeading(if (state.existingId != null) "Already in your ${type.nouns}" else "Add it")
        if (state.existingId != null) ActionRow("Open it", onOpenExisting)
        val actions = listOf<Pair<String, () -> Unit>>(
            "Add to shelf" to { onAdd(true) },
            "Add to wishlist" to { onAdd(false) },
        )
        (if (wishlistFirst) actions.reversed() else actions).forEach { (text, action) -> ActionRow(text, action) }
    }
}

@Composable
internal fun NotFoundContent(type: MediaType, code: String, onManual: () -> Unit, onBack: () -> Unit) {
    ShelfPage(title = "Not found", onBack = onBack) {
        val label = if (type.hasRead) "ISBN" else "barcode"
        Note("${Catalog.of(type).codeSource} doesn't have $label $code. Try searching instead, or add it yourself; Shelf keeps the $label.")
        ActionRow("Enter it yourself", onManual)
    }
}

@Composable
internal fun PreviewMessage(type: MediaType, message: String, onRetry: () -> Unit, onBack: () -> Unit) {
    ShelfPage(title = type.heading, onBack = onBack) {
        Note(message)
        ActionRow("Try again", onRetry)
    }
}

class ResultsViewModel(type: MediaType, query: String) : LightViewModel<String>() {

    private val catalog = Catalog.of(type)

    private val _state = MutableStateFlow<ResultsState>(ResultsState.Loading(query))
    val state: StateFlow<ResultsState> = _state

    init {
        search(query)
    }

    fun search(query: String) {
        viewModelScope.launch {
            _state.value = ResultsState.Loading(query)
            _state.value = catalog.search(query).fold(
                onSuccess = { ResultsState.Ready(query, it) },
                onFailure = { ResultsState.Failed(query, errorMessage(it, catalog.name)) },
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
    private val type: MediaType,
    private val query: String,
    private val wishlist: Boolean,
) : LightScreen<String, ResultsViewModel>(sealedActivity) {

    override val viewModelClass: Class<ResultsViewModel>
        get() = ResultsViewModel::class.java

    override fun createViewModel() = ResultsViewModel(type, query)

    @Composable
    override fun Content() {
        val state by viewModel.state.collectAsState()
        ShelfTheme {
            ResultsContent(
                catalog = Catalog.of(type).name,
                state = state,
                onPick = { candidate ->
                    navigateTo({ PreviewScreen(it, type, PreviewSource.Picked(candidate), wishlist) }) { id -> goBack(id) }
                },
                onEditQuery = {
                    editText(title = type.searchPrompt, text = state.query, singleLine = true, submitLabel = "SEARCH") { result ->
                        if (result is LightTextEditResult.Submitted && result.text.isNotBlank()) viewModel.search(result.text.trim())
                    }
                },
                onManual = {
                    // Start from what they typed; they can fix it on its own screen.
                    navigateTo({ PreviewScreen(it, type, PreviewSource.Picked(Candidate(title = state.query)), wishlist) }) { id -> goBack(id) }
                },
                onBack = { goBack() },
            )
        }
    }
}

@Composable
internal fun ResultsContent(
    catalog: String,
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
            is ResultsState.Loading -> StatusLine("Searching $catalog…")
            is ResultsState.Failed -> Note(state.message)
            is ResultsState.Ready -> {
                if (state.results.isEmpty()) Note("No matches. Try fewer words, or just the title.")
                state.results.forEach { candidate ->
                    ListRow(
                        title = candidate.title,
                        detail = candidate.about.ifEmpty { listOf(candidate.creator, candidate.year).filter { it.isNotEmpty() }.joinToString(" · ") },
                        onClick = { onPick(candidate) },
                    )
                }
                ListHeading("Not here?")
                ActionRow("Add “${state.query}” yourself", onManual)
            }
        }
    }
}
