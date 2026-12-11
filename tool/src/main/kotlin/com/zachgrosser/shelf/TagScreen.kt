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

data class TagState(val kind: TagKind, val tag: String, val books: List<Book>? = null)

class TagViewModel(private val store: ShelfStore, kind: TagKind, tag: String) : LightViewModel<Unit>() {

    private val _state = MutableStateFlow(TagState(kind, tag))
    val state: StateFlow<TagState> = _state

    init {
        viewModelScope.launch {
            ShelfStore.changed.collect { _ ->
                val current = _state.value
                _state.value = current.copy(books = booksWithTag(current.kind, current.tag, store.books()))
            }
        }
    }

    fun setStatus(id: String, status: BookStatus) {
        viewModelScope.launch { store.edit(id, status::applyTo) }
    }
}

// Every book, owned or wishlist, by one author or in one genre.
class TagScreen(sealedActivity: SealedLightActivity, private val kind: TagKind, private val tag: String) :
    LightScreen<Unit, TagViewModel>(sealedActivity) {

    override val viewModelClass: Class<TagViewModel>
        get() = TagViewModel::class.java

    override fun createViewModel() = TagViewModel(lightContext.shelfStore(), kind, tag)

    @Composable
    override fun Content() {
        val state by viewModel.state.collectAsState()
        ShelfTheme {
            TagContent(
                state = state,
                onBook = { id -> navigateTo({ BookScreen(it, id) }) },
                onStatus = { book ->
                    navigateTo({ StatusPickerScreen(it, book.title, BookStatus.of(book)) }) { status ->
                        viewModel.setStatus(book.id, status)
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
    onBook: (String) -> Unit,
    onStatus: (Book) -> Unit,
    onBack: () -> Unit,
) {
    ShelfPage(title = state.tag, onBack = onBack) {
        val books = state.books ?: return@ShelfPage
        if (books.isEmpty()) {
            Note("No books left with this ${if (state.kind == TagKind.Author) "author" else "genre"}.")
            return@ShelfPage
        }
        StatusLine("${countLabel(books.count { it.owned })} on your shelf, ${books.count { !it.owned }} on your wishlist")
        books.forEach { book ->
            ListRow(
                title = book.title,
                // An author's list doesn't need the author on every row.
                detail = if (state.kind == TagKind.Author) book.genre else book.author,
                onClick = { onBook(book.id) },
                trailing = { StatusButton(BookStatus.of(book)) { onStatus(book) } },
            )
        }
    }
}

@Composable
private fun StatusButton(status: BookStatus, onClick: () -> Unit) {
    LightText(
        text = status.label,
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
    private val title: String,
    private val current: BookStatus,
) : SimpleLightScreen<BookStatus>(sealedActivity) {

    @Composable
    override fun Content() {
        ShelfTheme { StatusPickerContent(title, current, onPick = { goBack(it) }, onBack = { goBack() }) }
    }
}

@Composable
internal fun StatusPickerContent(title: String, current: BookStatus, onPick: (BookStatus) -> Unit, onBack: () -> Unit) {
    ShelfPage(title = title, onBack = onBack) {
        BookStatus.entries.forEach { status ->
            ListRow(
                title = status.label,
                detail = when (status) {
                    BookStatus.Unread -> "On your shelf"
                    BookStatus.Read -> "On your shelf"
                    BookStatus.Wishlist -> "Not yours yet"
                    BookStatus.WishlistRead -> "Read it, don't own it"
                } + if (status == current) " · now" else "",
                onClick = { onPick(status) },
            )
        }
    }
}
