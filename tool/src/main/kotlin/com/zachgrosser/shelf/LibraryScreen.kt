package com.zachgrosser.shelf

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewModelScope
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
    val type: MediaType,
    val loaded: Boolean = false,
    val view: ShelfView = ShelfView.All,
    val items: List<Item> = emptyList(),
) {
    val shown: List<Item> get() = itemsIn(view, items)
}

class LibraryViewModel(private val store: ShelfStore, type: MediaType, view: ShelfView) : LightViewModel<Unit>() {

    private val _state = MutableStateFlow(LibraryState(type, view = view))
    val state: StateFlow<LibraryState> = _state

    init {
        viewModelScope.launch {
            ShelfStore.changed.collect {
                val items = store.items().filter { it.type == type }
                _state.update { it.copy(loaded = true, items = items) }
            }
        }
    }
}

// The whole library, or one view of it opened from the picker, so Back returns there.
class LibraryScreen(
    sealedActivity: SealedLightActivity,
    private val type: MediaType,
    private val view: ShelfView = ShelfView.All,
) : LightScreen<Unit, LibraryViewModel>(sealedActivity) {

    override val viewModelClass: Class<LibraryViewModel>
        get() = LibraryViewModel::class.java

    override fun createViewModel() = LibraryViewModel(lightContext.shelfStore(), type, view)

    @Composable
    override fun Content() {
        val state by viewModel.state.collectAsState()
        ShelfTheme {
            LibraryContent(
                state = state,
                onItem = { openItem(it) },
                onPickView = {
                    if (view == ShelfView.All) navigateTo({ ViewPickerScreen(it, type) }) else goBack()
                },
                onSearch = ::search,
                onAdd = {
                    navigateTo({ AddScreen(it, type, wishlist = state.view == ShelfView.Wishlist) }) { id -> openItem(id) }
                },
                onBack = { goBack() },
            )
        }
    }

    private fun openItem(id: String) = navigateTo({ ItemScreen(it, id) })

    private fun search() {
        editText(title = "Search your ${type.nouns}", text = "", singleLine = true, submitLabel = "SEARCH") { result ->
            if (result is LightTextEditResult.Submitted && result.text.isNotBlank()) {
                viewModel.afterEdit { navigateTo({ ShelfSearchScreen(it, type, result.text.trim()) }) }
            }
        }
    }
}

@Composable
internal fun LibraryContent(
    state: LibraryState,
    onItem: (String) -> Unit,
    onPickView: () -> Unit,
    onSearch: () -> Unit,
    onAdd: () -> Unit,
    onBack: () -> Unit,
) {
    val unit = 1f.gridUnitsAsDp()
    val type = state.type
    ShelfPage(
        title = state.view.title(type),
        onBack = onBack,
        onTitleClick = onPickView,
        bottomBar = {
            LightBottomBar(
                items = listOf(
                    LightBarButton.LightIcon(icon = LightIcons.LIST, onClick = onPickView, contentDescription = "Choose what to show"),
                    LightBarButton.LightIcon(icon = LightIcons.SEARCH, onClick = onSearch, contentDescription = "Search your ${type.nouns}"),
                    LightBarButton.LightIcon(icon = LightIcons.ADD, onClick = onAdd, contentDescription = "Add a ${type.noun}"),
                ),
                modifier = Modifier.padding(bottom = unit),
            )
        },
    ) {
        val shown = state.shown
        when {
            !state.loaded -> Unit
            shown.isEmpty() -> Note(state.view.empty(type))
            else -> {
                StatusLine(type.count(shown.size))
                shown.forEach { item ->
                    ListRow(
                        title = item.title,
                        detail = when (state.view) {
                            ShelfView.Wishlist -> item.creator
                            ShelfView.LentOut -> loanDetail(item, System.currentTimeMillis())
                            else -> describe(item)
                        },
                        onClick = { onItem(item.id) },
                    )
                }
            }
        }
    }
}

// Choosing the whole library goes back to it; the others open on top of this list.
class ViewPickerScreen(sealedActivity: SealedLightActivity, private val type: MediaType) :
    SimpleLightScreen<Unit>(sealedActivity) {

    @Composable
    override fun Content() {
        ShelfTheme {
            ViewPickerContent(
                type,
                onPick = { view ->
                    if (view == ShelfView.All) goBack() else navigateTo({ LibraryScreen(it, type, view) })
                },
                onBack = { goBack() },
            )
        }
    }
}

@Composable
internal fun ViewPickerContent(type: MediaType, onPick: (ShelfView) -> Unit, onBack: () -> Unit) {
    ShelfPage(title = "Which ${type.nouns}", onBack = onBack) {
        ShelfView.of(type).forEach { view ->
            ListRow(title = view.title(type), detail = view.detail(type), onClick = { onPick(view) })
        }
    }
}

// Results from one library, not the catalog.
class ShelfSearchScreen(sealedActivity: SealedLightActivity, private val type: MediaType, private val initialQuery: String) :
    LightScreen<Unit, ShelfSearchViewModel>(sealedActivity) {

    override val viewModelClass: Class<ShelfSearchViewModel>
        get() = ShelfSearchViewModel::class.java

    override fun createViewModel() = ShelfSearchViewModel(lightContext.shelfStore(), type, initialQuery)

    @Composable
    override fun Content() {
        val state by viewModel.state.collectAsState()
        ShelfTheme {
            ShelfSearchContent(
                state = state,
                onItem = { id -> navigateTo({ ItemScreen(it, id) }) },
                onEditQuery = {
                    editText(title = "Search your ${type.nouns}", text = state.query, singleLine = true, submitLabel = "SEARCH") { result ->
                        if (result is LightTextEditResult.Submitted && result.text.isNotBlank()) viewModel.search(result.text.trim())
                    }
                },
                onBack = { goBack() },
            )
        }
    }
}

data class ShelfSearchState(val type: MediaType, val query: String, val results: List<Item>? = null)

class ShelfSearchViewModel(private val store: ShelfStore, private val type: MediaType, query: String) : LightViewModel<Unit>() {

    private val _state = MutableStateFlow(ShelfSearchState(type, query))
    val state: StateFlow<ShelfSearchState> = _state

    init {
        viewModelScope.launch { ShelfStore.changed.collect { search(_state.value.query) } }
    }

    fun search(query: String) {
        viewModelScope.launch {
            val items = store.items().filter { it.type == type }
            _state.value = ShelfSearchState(type, query, Fuzzy.searchShelf(query, items))
        }
    }
}

@Composable
internal fun ShelfSearchContent(
    state: ShelfSearchState,
    onItem: (String) -> Unit,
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
        val type = state.type
        if (results.isEmpty()) {
            Note("None of your ${type.nouns} match, wishlist included. Search looks at titles, ${type.creator.lowercase()}s, genres and notes.")
        } else {
            StatusLine(type.count(results.size))
            results.forEach { item -> ListRow(title = item.title, detail = describe(item), onClick = { onItem(item.id) }) }
        }
    }
}
