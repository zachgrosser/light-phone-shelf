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
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class TagState(val type: MediaType, val kind: TagKind, val tag: String, val items: List<Item>? = null)

class TagViewModel(private val store: ShelfStore, type: MediaType, kind: TagKind, tag: String) : LightViewModel<Unit>() {

    private val _state = MutableStateFlow(TagState(type, kind, tag))
    val state: StateFlow<TagState> = _state

    init {
        viewModelScope.launch {
            ShelfStore.changed.collect { _ ->
                val current = _state.value
                _state.value = current.copy(items = itemsWithTag(current.type, current.kind, current.tag, store.items()))
            }
        }
    }

    fun setStatus(id: String, status: Status) {
        viewModelScope.launch { store.edit(id) { status.applyTo(it, System.currentTimeMillis()) } }
    }
}

// Everything in one library, owned or wishlist, by one author or artist, or in one genre.
class TagScreen(
    sealedActivity: SealedLightActivity,
    private val type: MediaType,
    private val kind: TagKind,
    private val tag: String,
) :
    LightScreen<Unit, TagViewModel>(sealedActivity) {

    override val viewModelClass: Class<TagViewModel>
        get() = TagViewModel::class.java

    override fun createViewModel() = TagViewModel(lightContext.shelfStore(), type, kind, tag)

    @Composable
    override fun Content() {
        val state by viewModel.state.collectAsState()
        ShelfTheme {
            TagContent(
                state = state,
                onItem = { id -> navigateTo({ ItemScreen(it, id) }) },
                onStatus = { item ->
                    navigateTo({ StatusPickerScreen(it, item.type, item.title, Status.of(item)) }) { status ->
                        viewModel.setStatus(item.id, status)
                    }
                },
                onBack = { goBack() },
            )
        }
    }
}

@Composable
internal fun TagContent(
    state: TagState,
    onItem: (String) -> Unit,
    onStatus: (Item) -> Unit,
    onBack: () -> Unit,
) {
    ShelfPage(title = state.tag, onBack = onBack) {
        val items = state.items ?: return@ShelfPage
        val type = state.type
        if (items.isEmpty()) {
            val kind = if (state.kind == TagKind.Creator) type.creator.lowercase() else "genre"
            Note("No ${type.nouns} left with this $kind.")
            return@ShelfPage
        }
        StatusLine("${type.count(items.count { it.owned })} on your shelf, ${items.count { !it.owned }} on your wishlist")
        items.forEach { item ->
            ListRow(
                title = item.title,
                // An author's list doesn't need the author on every row.
                detail = if (state.kind == TagKind.Creator) item.genre else item.creator,
                onClick = { onItem(item.id) },
                trailing = { StatusButton(type, Status.of(item)) { onStatus(item) } },
            )
        }
    }
}

@Composable
private fun StatusButton(type: MediaType, status: Status, onClick: () -> Unit) {
    LightText(
        text = status.label(type),
        variant = LightTextVariant.Detail,
        underline = true,
        modifier = Modifier
            .lightClickable(onClick = onClick)
            .padding(vertical = 0.5f.gridUnitsAsDp()),
    )
}

// Plain choice list: tap one and go back.
class StatusPickerScreen(
    sealedActivity: SealedLightActivity,
    private val type: MediaType,
    private val title: String,
    private val current: Status,
) : SimpleLightScreen<Status>(sealedActivity) {

    @Composable
    override fun Content() {
        ShelfTheme { StatusPickerContent(type, title, current, onPick = { goBack(it) }, onBack = { goBack() }) }
    }
}

@Composable
internal fun StatusPickerContent(type: MediaType, title: String, current: Status, onPick: (Status) -> Unit, onBack: () -> Unit) {
    ShelfPage(title = title, onBack = onBack) {
        Status.choices(type).forEach { status ->
            ListRow(
                title = status.label(type),
                detail = status.detail(type) + if (status == current) " · now" else "",
                onClick = { onPick(status) },
            )
        }
    }
}
