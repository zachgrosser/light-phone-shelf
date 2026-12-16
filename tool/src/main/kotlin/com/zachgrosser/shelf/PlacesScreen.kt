package com.zachgrosser.shelf

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewModelScope
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.textentry.LightTextEditResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class PickKind(val title: String, val other: String, val typeIt: String, val clear: String?) {
    Person("Lent to", "Someone else", "Type a name", null),
    Place("Where", "Somewhere new", "Type a place", "Nowhere"),
}

data class PickChoice(val name: String, val detail: String)

data class PickState(val loaded: Boolean = false, val choices: List<PickChoice> = emptyList())

// Names already used come first, so lending or shelving something is usually one tap.
fun pickChoices(kind: PickKind, items: List<Item>, people: List<String>): List<PickChoice> = when (kind) {
    PickKind.Place -> placesOf(items).map { (place, inPlace) -> PickChoice(place, countByType(inPlace)) }
    PickKind.Person -> {
        val lent = items.filter { it.owned && it.isLent }
        val names = (people + lent.map { it.lentTo.trim() }).distinctBy { it.lowercase() }
        names.map { name ->
            val has = lent.filter { it.lentTo.trim().equals(name, ignoreCase = true) }
            PickChoice(name, if (has.isEmpty()) "" else "Has " + countByType(has))
        }
    }
}

class PickViewModel(private val store: ShelfStore, private val kind: PickKind) : LightViewModel<String>() {

    private val _state = MutableStateFlow(PickState())
    val state: StateFlow<PickState> = _state

    init {
        viewModelScope.launch {
            _state.value = PickState(true, pickChoices(kind, store.items(), store.people()))
        }
    }
}

// Goes back with the name picked or typed, or "" for Nowhere.
class PickScreen(sealedActivity: SealedLightActivity, private val kind: PickKind, private val current: String) :
    LightScreen<String, PickViewModel>(sealedActivity) {

    override val viewModelClass: Class<PickViewModel>
        get() = PickViewModel::class.java

    override fun createViewModel() = PickViewModel(lightContext.shelfStore(), kind)

    @Composable
    override fun Content() {
        val state by viewModel.state.collectAsState()
        ShelfTheme {
            PickContent(
                kind = kind,
                current = current,
                state = state,
                onPick = { goBack(it) },
                onType = {
                    editText(title = kind.title, text = "", singleLine = true, submitLabel = "SAVE") { result ->
                        if (result is LightTextEditResult.Submitted && result.text.isNotBlank()) {
                            viewModel.afterEdit { goBack(result.text.trim()) }
                        }
                    }
                },
                onBack = { goBack() },
            )
        }
    }
}

@Composable
internal fun PickContent(
    kind: PickKind,
    current: String,
    state: PickState,
    onPick: (String) -> Unit,
    onType: () -> Unit,
    onBack: () -> Unit,
) {
    ShelfPage(title = kind.title, onBack = onBack) {
        if (!state.loaded) return@ShelfPage
        state.choices.forEach { choice ->
            ListRow(title = choice.name, detail = choice.detail.ifEmpty { null }, onClick = { onPick(choice.name) })
        }
        ListHeading(kind.other)
        ListRow(title = kind.typeIt, detail = "Opens the keyboard", onClick = onType)
        if (kind.clear != null && current.isNotBlank()) {
            ListHeading("")
            ListRow(title = kind.clear, detail = "Clear where it's kept", onClick = { onPick("") })
        }
    }
}

data class PlacesState(val loaded: Boolean = false, val items: List<Item> = emptyList()) {
    val places: List<Pair<String, List<Item>>> get() = placesOf(items)
    val nowhere: Int get() = items.count { inPlace(it, null) }
}

class PlacesViewModel(private val store: ShelfStore) : LightViewModel<Unit>() {

    private val _state = MutableStateFlow(PlacesState())
    val state: StateFlow<PlacesState> = _state

    init {
        viewModelScope.launch {
            ShelfStore.changed.collect { _state.value = PlacesState(true, store.items()) }
        }
    }
}

class PlacesScreen(sealedActivity: SealedLightActivity) : LightScreen<Unit, PlacesViewModel>(sealedActivity) {

    override val viewModelClass: Class<PlacesViewModel>
        get() = PlacesViewModel::class.java

    override fun createViewModel() = PlacesViewModel(lightContext.shelfStore())

    @Composable
    override fun Content() {
        val state by viewModel.state.collectAsState()
        ShelfTheme {
            PlacesContent(state, onPlace = { place -> navigateTo({ PlaceScreen(it, place) }) }, onBack = { goBack() })
        }
    }
}

@Composable
internal fun PlacesContent(state: PlacesState, onPlace: (String?) -> Unit, onBack: () -> Unit) {
    ShelfPage(title = "Places", onBack = onBack) {
        if (!state.loaded) return@ShelfPage
        if (state.places.isEmpty()) {
            Note("Nothing has a place yet. Open a book, record or film and tap Where: a room, a shelf, a box.")
        }
        state.places.forEach { (place, inPlace) -> ListRow(title = place, detail = countByType(inPlace), onClick = { onPlace(place) }) }
        if (state.nowhere > 0) {
            ListHeading("")
            ListRow(title = "Nowhere yet", detail = things(state.nowhere), onClick = { onPlace(null) })
        }
    }
}

fun things(n: Int) = if (n == 1) "1 thing" else "$n things"

data class PlaceState(val place: String?, val loaded: Boolean = false, val items: List<Item> = emptyList()) {
    val here: List<Item> get() = items.filter { inPlace(it, place) }.sortedWith(byTitle)
}

class PlaceViewModel(private val store: ShelfStore, place: String?) : LightViewModel<Unit>() {

    private val _state = MutableStateFlow(PlaceState(place))
    val state: StateFlow<PlaceState> = _state

    init {
        viewModelScope.launch {
            ShelfStore.changed.collect { _ -> val items = store.items(); _state.update { it.copy(loaded = true, items = items) } }
        }
    }

    // Moving a box moves everything in it.
    fun rename(to: String) {
        val from = _state.value.place ?: return
        val name = to.trim()
        if (name.isEmpty()) return
        _state.update { it.copy(place = name) }
        viewModelScope.launch {
            store.update { items -> items.map { if (inPlace(it, from)) it.copy(location = name) else it } }
        }
    }
}

// One place, or everything that isn't anywhere yet when [place] is null, grouped by library.
class PlaceScreen(sealedActivity: SealedLightActivity, private val place: String?) :
    LightScreen<Unit, PlaceViewModel>(sealedActivity) {

    override val viewModelClass: Class<PlaceViewModel>
        get() = PlaceViewModel::class.java

    override fun createViewModel() = PlaceViewModel(lightContext.shelfStore(), place)

    @Composable
    override fun Content() {
        val state by viewModel.state.collectAsState()
        ShelfTheme {
            PlaceContent(
                state = state,
                onItem = { id -> navigateTo({ ItemScreen(it, id) }) },
                onRename = {
                    editText(title = "Rename place", text = state.place.orEmpty(), singleLine = true, submitLabel = "SAVE") { result ->
                        if (result is LightTextEditResult.Submitted) viewModel.rename(result.text)
                    }
                },
                onBack = { goBack() },
            )
        }
    }
}

@Composable
internal fun PlaceContent(state: PlaceState, onItem: (String) -> Unit, onRename: () -> Unit, onBack: () -> Unit) {
    ShelfPage(title = state.place ?: "Nowhere yet", onBack = onBack, onTitleClick = if (state.place != null) onRename else null) {
        if (!state.loaded) return@ShelfPage
        val here = state.here
        if (here.isEmpty()) Note(if (state.place == null) "Everything you own has a place." else "Nothing is kept here any more.")
        MediaType.entries.forEach { type ->
            val ofType = here.filter { it.type == type }
            if (ofType.isNotEmpty()) {
                ListHeading(type.title)
                ofType.forEach { item -> ListRow(title = item.title, detail = describe(item).ifEmpty { null }, onClick = { onItem(item.id) }) }
            }
        }
        if (state.place != null && here.isNotEmpty()) {
            ListHeading("")
            ActionRow("Rename this place", onRename)
        }
    }
}
