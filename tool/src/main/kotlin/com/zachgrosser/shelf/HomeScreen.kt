package com.zachgrosser.shelf

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewModelScope
import com.thelightphone.sdk.InitialScreen
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightIcons
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeState(
    val loaded: Boolean = false,
    val items: List<Item> = emptyList(),
    val messages: List<String> = emptyList(),
)

// The first screen stays open underneath the others, so it's the one that imports uploads.
class HomeViewModel(private val store: ShelfStore, private val files: LibraryFiles) : LightViewModel<Unit>() {

    private val _state = MutableStateFlow(HomeState())
    val state: StateFlow<HomeState> = _state

    init {
        viewModelScope.launch {
            var exported = false
            ShelfStore.changed.collect {
                val items = store.items()
                _state.update { it.copy(loaded = true, items = items) }
                // Once a launch, in case the files were deleted or came from an older version.
                if (!exported) {
                    files.export(items)
                    exported = true
                }
            }
        }
        viewModelScope.launch { ShelfEntryPoint.uploads.collect { importUploads() } }
    }

    private suspend fun importUploads() {
        val messages = files.importUploads(store)
        if (messages.isNotEmpty()) _state.update { it.copy(messages = messages) }
    }

    fun clearMessages() = _state.update { it.copy(messages = emptyList()) }

    fun say(message: String) = _state.update { it.copy(messages = listOf(message)) }
}

@InitialScreen
class HomeScreen(sealedActivity: SealedLightActivity) : LightScreen<Unit, HomeViewModel>(sealedActivity) {

    override val viewModelClass: Class<HomeViewModel>
        get() = HomeViewModel::class.java

    override fun createViewModel() = HomeViewModel(lightContext.shelfStore(), LibraryFiles(lightContext.fileShare))

    @Composable
    override fun Content() {
        val state by viewModel.state.collectAsState()
        ShelfTheme {
            HomeContent(
                state = state,
                onLibrary = { type ->
                    viewModel.clearMessages()
                    navigateTo({ LibraryScreen(it, type) })
                },
                onAdd = {
                    viewModel.clearMessages()
                    navigateTo({ AddAnyScreen(it) }) { result ->
                        when (result) {
                            is AddResult.Added -> navigateTo({ ItemScreen(it, result.id) })
                            is AddResult.Stack -> viewModel.say(result.message)
                        }
                    }
                },
                onPlaces = {
                    viewModel.clearMessages()
                    navigateTo({ PlacesScreen(it) })
                },
                onAbout = {
                    viewModel.clearMessages()
                    navigateTo({ AboutScreen(it) })
                },
            )
        }
    }
}

@Composable
internal fun HomeContent(
    state: HomeState,
    onLibrary: (MediaType) -> Unit,
    onAdd: () -> Unit,
    onPlaces: () -> Unit,
    onAbout: () -> Unit,
) {
    ShelfPage(
        title = "Shelf",
        onBack = null,
        rightButton = LightBarButton.LightIcon(icon = LightIcons.ADD, onClick = onAdd, contentDescription = "Add something"),
    ) {
        state.messages.forEach { StatusLine(it) }
        if (!state.loaded) return@ShelfPage
        MediaType.entries.forEach { type ->
            ListRow(title = type.title, detail = libraryDetail(type, state.items), onClick = { onLibrary(type) })
        }
        ListHeading("")
        val places = placesOf(state.items).size
        ListRow(title = "Places", detail = if (places == 0) "Where things are kept" else placeCount(places), onClick = onPlaces)
        ListRow(title = "About Shelf", detail = "Export, import and privacy", onClick = onAbout)
    }
}

// "12 books, 2 lent out, 3 on wishlist"
fun libraryDetail(type: MediaType, items: List<Item>): String {
    val ofType = items.filter { it.type == type }
    val wishlist = ofType.count { !it.owned }
    val lent = ofType.count { it.owned && it.isLent }
    return type.count(ofType.size - wishlist) +
        (if (lent > 0) ", $lent lent out" else "") +
        (if (wishlist > 0) ", $wishlist on wishlist" else "")
}

fun placeCount(n: Int) = if (n == 1) "1 place" else "$n places"
