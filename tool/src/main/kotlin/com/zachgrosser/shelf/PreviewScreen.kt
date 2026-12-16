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
    data class NotFound(val type: MediaType, val code: String) : PreviewState
    data class Failed(val type: MediaType?, val message: String) : PreviewState
    data class ChooseType(val code: String, val product: String?) : PreviewState
    data class Ready(val type: MediaType, val candidate: Candidate, val existing: Item? = null) : PreviewState
}

// [type] is null for a barcode scanned from the home screen, until it's sorted.
class PreviewViewModel(
    private val store: ShelfStore,
    private var type: MediaType?,
    private val source: PreviewSource,
) : LightViewModel<String>() {

    private val _state = MutableStateFlow<PreviewState>(PreviewState.Loading)
    val state: StateFlow<PreviewState> = _state

    init {
        load()
    }

    fun load() {
        val known = type
        viewModelScope.launch {
            _state.value = PreviewState.Loading
            _state.value = when {
                source is PreviewSource.Picked -> ready(known!!, Catalog.of(known).complete(source.candidate))
                source !is PreviewSource.Lookup -> return@launch
                known != null -> lookUp(known, source.code)
                else -> BarcodeSorter.sort(source.code).fold(
                    onSuccess = { sorted ->
                        val sortedType = sorted.type
                        type = sortedType
                        when {
                            sortedType == null -> PreviewState.ChooseType(source.code, sorted.product)
                            sorted.candidate == null -> PreviewState.NotFound(sortedType, source.code)
                            else -> ready(sortedType, sorted.candidate)
                        }
                    },
                    onFailure = { PreviewState.Failed(null, errorMessage(it, "the catalog")) },
                )
            }
        }
    }

    fun choose(chosen: MediaType) {
        type = chosen
        load()
    }

    private suspend fun lookUp(type: MediaType, code: String): PreviewState {
        val catalog = Catalog.of(type)
        return catalog.byCode(code).fold(
            onSuccess = { found -> found?.let { ready(type, it) } ?: PreviewState.NotFound(type, code) },
            onFailure = { PreviewState.Failed(type, errorMessage(it, catalog.name)) },
        )
    }

    private suspend fun ready(type: MediaType, candidate: Candidate): PreviewState.Ready =
        PreviewState.Ready(type, candidate, findOnShelf(store.items(), type, candidate.title, candidate.creator, candidate.code))

    fun add(owned: Boolean, done: (String) -> Unit) {
        val ready = _state.value as? PreviewState.Ready ?: return
        viewModelScope.launch { done(store.add(ready.candidate, ready.type, owned).id) }
    }

    fun moveToShelf(done: (String) -> Unit) {
        val existing = (_state.value as? PreviewState.Ready)?.existing ?: return
        viewModelScope.launch { store.edit(existing.id) { it.owning(System.currentTimeMillis()) }?.let { done(it.id) } }
    }

    // Typed by hand after a barcode found nothing: stop and say so if it's already here.
    fun addTitle(type: MediaType, title: String, code: String, owned: Boolean, done: (String) -> Unit) {
        val candidate = Candidate(title.trim(), code = code)
        viewModelScope.launch {
            val ready = ready(type, candidate)
            if (ready.existing != null) _state.value = ready else done(store.add(candidate, type, owned).id)
        }
    }
}

class PreviewScreen(
    sealedActivity: SealedLightActivity,
    private val type: MediaType?,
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
                is PreviewState.Failed -> PreviewMessage(current.type, current.message, onRetry = viewModel::load, onBack = { goBack() })
                is PreviewState.ChooseType -> ChooseTypeContent(current, onPick = viewModel::choose, onBack = { goBack() })
                is PreviewState.NotFound -> NotFoundContent(
                    type = current.type,
                    code = current.code,
                    onManual = {
                        editText(title = "Title", text = "", singleLine = true, submitLabel = "NEXT") { result ->
                            if (result is LightTextEditResult.Submitted && result.text.isNotBlank()) {
                                viewModel.addTitle(current.type, result.text, current.code, owned = !wishlist) { goBack(it) }
                            }
                        }
                    },
                    onBack = { goBack() },
                )
                is PreviewState.Ready -> PreviewContent(
                    state = current,
                    wishlistFirst = wishlist,
                    onAdd = { owned -> viewModel.add(owned) { goBack(it) } },
                    onOpenExisting = { current.existing?.let { goBack(it.id) } },
                    onMoveToShelf = { viewModel.moveToShelf { goBack(it) } },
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
    onMoveToShelf: () -> Unit,
    onBack: () -> Unit,
) {
    val found = state.candidate
    val type = state.type
    val existing = state.existing
    val here = existing?.type == type
    ShelfPage(title = type.heading, onBack = onBack) {
        if (existing != null) Note(alreadyOnShelf(type, existing))
        Summary(found.title, found.subtitle, found.creator)
        Field("Genre", found.genre, "Not known", onClick = null)
        val released = listOf(found.year, found.publisher).filter { it.isNotEmpty() }.joinToString(", ")
        if (released.isNotEmpty()) Field(type.released, released, "", onClick = null)
        if (found.length.isNotEmpty()) Field(type.length, found.length, "", onClick = null)
        if (found.code.isNotEmpty()) Field(type.code, found.code, "", onClick = null)
        if (existing != null) {
            ListHeading(if (existing.owned) "On your shelf" else "On your wishlist")
            ActionRow("Open it", onOpenExisting)
            if (here && !existing.owned) ActionRow("Got it: move to shelf", onMoveToShelf)
        }
        // Moving it is the only sensible way to add a wishlist item again.
        val wished = here && existing?.owned == false
        if (!wished) {
            ListHeading(if (here) "Add another copy" else "Add it")
            val actions = listOf<Pair<String, () -> Unit>>(
                "Add to shelf" to { onAdd(true) },
                "Add to wishlist" to { onAdd(false) },
            )
            (if (wishlistFirst) actions.reversed() else actions).forEach { (text, action) -> ActionRow(text, action) }
        }
    }
}

fun alreadyOnShelf(type: MediaType, existing: Item): String = when {
    existing.type != type -> "You already have this as a ${existing.type.noun}."
    !existing.owned -> "This is already on your ${type.title} wishlist."
    existing.acquiredYear.isNotEmpty() -> "You already have this in ${type.title}, acquired ${existing.acquiredYear}."
    else -> "You already have this in ${type.title}."
}

@Composable
internal fun NotFoundContent(type: MediaType, code: String, onManual: () -> Unit, onBack: () -> Unit) {
    ShelfPage(title = "Not found", onBack = onBack) {
        val label = if (type.isBook) "ISBN" else "barcode"
        Note("${label.replaceFirstChar { it.uppercase() }} $code isn't in ${Catalog.of(type).codeSource}. Try searching instead, or add it yourself; Shelf keeps the $label.")
        ActionRow("Enter it yourself", onManual)
    }
}

// Plain choice list, for a barcode nothing could sort.
@Composable
internal fun ChooseTypeContent(state: PreviewState.ChooseType, onPick: (MediaType) -> Unit, onBack: () -> Unit) {
    ShelfPage(title = "Which library?", onBack = onBack) {
        Note(
            if (state.product != null) {
                "Shelf can't tell what “${state.product}” is."
            } else {
                "Shelf couldn't find barcode ${state.code}."
            },
        )
        MediaType.entries.filterNot { it.isBook }.forEach { type ->
            ListRow(title = type.title, onClick = { onPick(type) })
        }
    }
}

@Composable
internal fun PreviewMessage(type: MediaType?, message: String, onRetry: () -> Unit, onBack: () -> Unit) {
    ShelfPage(title = type?.heading ?: "Add", onBack = onBack) {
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
