package com.zachgrosser.shelf

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewModelScope
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.textentry.LightTextEditResult
import com.thelightphone.sdk.ui.LightIcon
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ItemState(
    val loaded: Boolean = false,
    val item: Item? = null,
    val all: List<Item> = emptyList(),
    // Remove needs a second tap.
    val confirmRemove: Boolean = false,
)

// The fields that open the keyboard.
enum class ItemField(val singleLine: Boolean = true) {
    Title, Subtitle, Creator, Genre, Year, Publisher, Length, Code, Notes(singleLine = false);

    fun label(type: MediaType) = when (this) {
        Creator -> type.creator
        Year -> type.released
        Publisher -> type.publisher
        Length -> type.length
        Code -> type.code
        else -> name
    }

    val placeholder: String
        get() = when (this) {
            Title -> "Untitled"
            Subtitle -> "None"
            Year -> "Year"
            Notes -> "Thoughts, tags, who has it…"
            else -> "Not set"
        }

    fun of(item: Item): String = when (this) {
        Title -> item.title
        Subtitle -> item.subtitle
        Creator -> item.creator
        Genre -> item.genre
        Year -> item.year
        Publisher -> item.publisher
        Length -> item.length
        Code -> item.code
        Notes -> item.notes
    }

    fun set(item: Item, text: String): Item {
        val value = if (singleLine) text.trim() else text.trimEnd()
        return when (this) {
            Title -> if (value.isEmpty()) item else item.copy(title = value)
            Subtitle -> item.copy(subtitle = value)
            Creator -> item.copy(creator = value)
            Genre -> item.copy(genre = value)
            Year -> item.copy(year = value)
            Publisher -> item.copy(publisher = value)
            Length -> item.copy(length = value)
            Code -> {
                val checked = if (item.type.hasRead) Isbn.normalize(value) else Barcode.normalize(value)
                item.copy(code = checked ?: value)
            }
            Notes -> item.copy(notes = value)
        }
    }

    companion object {
        // In the order they're listed under Details. Albums don't have subtitles.
        fun details(type: MediaType) =
            listOf(Creator, Genre, Year, Publisher, Length, Code) + (if (type.hasRead) listOf(Subtitle) else emptyList()) + Title
    }
}

class ItemViewModel(private val store: ShelfStore, private val id: String) : LightViewModel<Unit>() {

    private val _state = MutableStateFlow(ItemState())
    val state: StateFlow<ItemState> = _state

    init {
        viewModelScope.launch {
            ShelfStore.changed.collect { _ ->
                val all = store.items()
                _state.update { it.copy(loaded = true, item = all.firstOrNull { b -> b.id == id }, all = all) }
            }
        }
    }

    fun set(field: ItemField, text: String) = edit { field.set(it, text) }

    fun toggleRead() = edit { it.copy(read = !it.read) }

    fun toggleWishlist() = edit { it.copy(owned = !it.owned) }

    private fun edit(change: (Item) -> Item) {
        _state.update { it.copy(confirmRemove = false) }
        viewModelScope.launch { store.edit(id, change) }
    }

    fun remove(done: () -> Unit) {
        if (!_state.value.confirmRemove) {
            _state.update { it.copy(confirmRemove = true) }
            return
        }
        viewModelScope.launch {
            store.remove(id)
            done()
        }
    }
}

class ItemScreen(sealedActivity: SealedLightActivity, private val id: String) :
    LightScreen<Unit, ItemViewModel>(sealedActivity) {

    override val viewModelClass: Class<ItemViewModel>
        get() = ItemViewModel::class.java

    override fun createViewModel() = ItemViewModel(lightContext.shelfStore(), id)

    @Composable
    override fun Content() {
        val state by viewModel.state.collectAsState()
        ShelfTheme {
            val item = state.item
            when {
                !state.loaded -> MessageScreen(title = "", message = "", onBack = { goBack() })
                item == null -> MessageScreen(title = "Removed", message = "This is no longer on your shelf.", onBack = { goBack() })
                else -> ItemContent(
                    item = item,
                    all = state.all,
                    onTag = { kind, tag -> navigateTo({ TagScreen(it, item.type, kind, tag) }) },
                    confirmRemove = state.confirmRemove,
                    onEdit = { field ->
                        editText(
                            title = field.label(item.type),
                            text = field.of(item),
                            singleLine = field.singleLine,
                            autoCapitalize = field != ItemField.Code,
                            submitLabel = "SAVE",
                        ) { result ->
                            if (result is LightTextEditResult.Submitted) viewModel.set(field, result.text)
                        }
                    },
                    onToggleRead = viewModel::toggleRead,
                    onToggleWishlist = viewModel::toggleWishlist,
                    onRemove = { viewModel.remove { goBack() } },
                    onBack = { goBack() },
                )
            }
        }
    }
}

@Composable
internal fun ItemContent(
    item: Item,
    all: List<Item>,
    onTag: (TagKind, String) -> Unit,
    confirmRemove: Boolean,
    onEdit: (ItemField) -> Unit,
    onToggleRead: () -> Unit,
    onToggleWishlist: () -> Unit,
    onRemove: () -> Unit,
    onBack: () -> Unit,
) {
    val type = item.type
    ShelfPage(title = if (item.owned) type.heading else "Wishlist", onBack = onBack) {
        Summary(item.title, item.subtitle, item.creator, onClick = { onEdit(ItemField.Title) })
        if (type.hasRead) Toggle("Read", item.read, onToggleRead)
        Toggle("On wishlist", !item.owned, onToggleWishlist)
        NotesField(item.notes, onClick = { onEdit(ItemField.Notes) })
        val tags = tagsOf(item, TagKind.Creator).map { TagKind.Creator to it } + tagsOf(item, TagKind.Genre).map { TagKind.Genre to it }
        if (tags.isNotEmpty()) {
            ListHeading("More like this")
            tags.forEach { (kind, tag) ->
                ListRow(
                    title = if (kind == TagKind.Creator) "More by $tag" else tag,
                    detail = type.count(itemsWithTag(type, kind, tag, all).size),
                    onClick = { onTag(kind, tag) },
                )
            }
        }
        ListHeading("Details")
        ItemField.details(type).forEach { field ->
            Field(field.label(type), field.of(item), field.placeholder, onClick = { onEdit(field) })
        }
        if (item.addedAt > 0) Field("Added", formatDate(item.addedAt), "", onClick = null)
        ListHeading("")
        ActionRow(if (confirmRemove) "Tap again to remove it" else "Remove from Shelf", onRemove)
    }
}

@Composable
internal fun Summary(title: String, subtitle: String, creator: String, onClick: (() -> Unit)? = null) {
    val unit = 1f.gridUnitsAsDp()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.lightClickable(onClick = onClick) else Modifier)
            .padding(top = unit * 0.5f, bottom = unit * 0.5f, end = unit),
    ) {
        LightText(text = title, variant = LightTextVariant.Subheading)
        if (subtitle.isNotEmpty()) LightText(text = subtitle, variant = LightTextVariant.Copy, lighten = true)
        if (creator.isNotEmpty()) LightText(text = creator, variant = LightTextVariant.Copy)
    }
}

@Composable
private fun Toggle(title: String, on: Boolean, onClick: () -> Unit) {
    ListRow(
        title = title,
        onClick = onClick,
        trailing = {
            LightIcon(
                icon = if (on) LightIcons.TOGGLE_STATE_ON else LightIcons.TOGGLE_STATE_OFF,
                contentDescription = if (on) "On" else "Off",
            )
        },
    )
}

@Composable
private fun NotesField(notes: String, onClick: () -> Unit) {
    val unit = 1f.gridUnitsAsDp()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .lightClickable(onClick = onClick)
            .padding(top = unit * 0.5f, bottom = unit * 0.5f, end = unit),
    ) {
        LightText(text = "Notes", variant = LightTextVariant.Detail, lighten = true)
        LightText(
            text = notes.ifBlank { ItemField.Notes.placeholder },
            variant = LightTextVariant.Paragraph,
            lighten = notes.isBlank(),
        )
    }
}

private val DATE_FORMAT = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

fun formatDate(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate().format(DATE_FORMAT)
