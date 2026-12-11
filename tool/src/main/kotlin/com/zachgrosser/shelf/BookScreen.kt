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

data class BookState(
    val loaded: Boolean = false,
    val book: Book? = null,
    val all: List<Book> = emptyList(),
    // Remove needs a second tap.
    val confirmRemove: Boolean = false,
)

// The fields that open the keyboard.
enum class BookField(val label: String, val placeholder: String, val singleLine: Boolean = true) {
    Title("Title", "Untitled"),
    Subtitle("Subtitle", "None"),
    Author("Author", "Not set"),
    Genre("Genre", "Not set"),
    Year("Published", "Year"),
    Publisher("Publisher", "Not set"),
    Pages("Pages", "Not set"),
    Isbn("ISBN", "Not set"),
    Notes("Notes", "Thoughts, tags, who has it…", singleLine = false);

    fun of(book: Book): String = when (this) {
        Title -> book.title
        Subtitle -> book.subtitle
        Author -> book.author
        Genre -> book.genre
        Year -> book.year
        Publisher -> book.publisher
        Pages -> book.pages
        Isbn -> book.isbn
        Notes -> book.notes
    }

    fun set(book: Book, text: String): Book {
        val value = if (singleLine) text.trim() else text.trimEnd()
        return when (this) {
            Title -> if (value.isEmpty()) book else book.copy(title = value)
            Subtitle -> book.copy(subtitle = value)
            Author -> book.copy(author = value)
            Genre -> book.copy(genre = value)
            Year -> book.copy(year = value)
            Publisher -> book.copy(publisher = value)
            Pages -> book.copy(pages = value)
            Isbn -> book.copy(isbn = if (value.isEmpty()) "" else com.zachgrosser.shelf.Isbn.normalize(value) ?: value)
            Notes -> book.copy(notes = value)
        }
    }
}

class BookViewModel(private val store: ShelfStore, private val id: String) : LightViewModel<Unit>() {

    private val _state = MutableStateFlow(BookState())
    val state: StateFlow<BookState> = _state

    init {
        viewModelScope.launch {
            ShelfStore.changed.collect { _ ->
                val all = store.books()
                _state.update { it.copy(loaded = true, book = all.firstOrNull { b -> b.id == id }, all = all) }
            }
        }
    }

    fun set(field: BookField, text: String) = edit { field.set(it, text) }

    fun toggleRead() = edit { it.copy(read = !it.read) }

    fun toggleWishlist() = edit { it.copy(owned = !it.owned) }

    private fun edit(change: (Book) -> Book) {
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

class BookScreen(sealedActivity: SealedLightActivity, private val id: String) :
    LightScreen<Unit, BookViewModel>(sealedActivity) {

    override val viewModelClass: Class<BookViewModel>
        get() = BookViewModel::class.java

    override fun createViewModel() = BookViewModel(lightContext.shelfStore(), id)

    @Composable
    override fun Content() {
        val state by viewModel.state.collectAsState()
        ShelfTheme {
            val book = state.book
            when {
                !state.loaded -> MessageScreen(title = "Book", message = "", onBack = { goBack() })
                book == null -> MessageScreen(title = "Book", message = "This book is no longer on your shelf.", onBack = { goBack() })
                else -> BookContent(
                    book = book,
                    all = state.all,
                    onTag = { kind, tag -> navigateTo({ TagScreen(it, kind, tag) }) },
                    confirmRemove = state.confirmRemove,
                    onEdit = { field ->
                        editText(
                            title = field.label,
                            text = field.of(book),
                            singleLine = field.singleLine,
                            autoCapitalize = field != BookField.Isbn,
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
internal fun BookContent(
    book: Book,
    all: List<Book>,
    onTag: (TagKind, String) -> Unit,
    confirmRemove: Boolean,
    onEdit: (BookField) -> Unit,
    onToggleRead: () -> Unit,
    onToggleWishlist: () -> Unit,
    onRemove: () -> Unit,
    onBack: () -> Unit,
) {
    ShelfPage(title = if (book.owned) "Book" else "Wishlist", onBack = onBack) {
        BookSummary(book.title, book.subtitle, book.author, onClick = { onEdit(BookField.Title) })
        Toggle("Read", book.read, onToggleRead)
        Toggle("On wishlist", !book.owned, onToggleWishlist)
        NotesField(book.notes, onClick = { onEdit(BookField.Notes) })
        val tags = tagsOf(book, TagKind.Author).map { TagKind.Author to it } + tagsOf(book, TagKind.Genre).map { TagKind.Genre to it }
        if (tags.isNotEmpty()) {
            ListHeading("More like this")
            tags.forEach { (kind, tag) ->
                ListRow(
                    title = if (kind == TagKind.Author) "More by $tag" else tag,
                    detail = countLabel(booksWithTag(kind, tag, all).size),
                    onClick = { onTag(kind, tag) },
                )
            }
        }
        ListHeading("Details")
        listOf(
            BookField.Author, BookField.Genre, BookField.Year, BookField.Publisher,
            BookField.Pages, BookField.Isbn, BookField.Subtitle, BookField.Title,
        ).forEach { field -> Field(field.label, field.of(book), field.placeholder, onClick = { onEdit(field) }) }
        if (book.addedAt > 0) Field("Added", formatDate(book.addedAt), "", onClick = null)
        ListHeading("")
        ActionRow(if (confirmRemove) "Tap again to remove it" else "Remove from Shelf", onRemove)
    }
}

@Composable
internal fun BookSummary(title: String, subtitle: String, author: String, onClick: (() -> Unit)? = null) {
    val unit = 1f.gridUnitsAsDp()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.lightClickable(onClick = onClick) else Modifier)
            .padding(top = unit * 0.5f, bottom = unit * 0.5f, end = unit),
    ) {
        LightText(text = title, variant = LightTextVariant.Subheading)
        if (subtitle.isNotEmpty()) LightText(text = subtitle, variant = LightTextVariant.Copy, lighten = true)
        if (author.isNotEmpty()) LightText(text = author, variant = LightTextVariant.Copy)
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
        LightText(text = BookField.Notes.label, variant = LightTextVariant.Detail, lighten = true)
        LightText(
            text = notes.ifBlank { BookField.Notes.placeholder },
            variant = LightTextVariant.Paragraph,
            lighten = notes.isBlank(),
        )
    }
}

private val DATE_FORMAT = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

fun formatDate(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate().format(DATE_FORMAT)
