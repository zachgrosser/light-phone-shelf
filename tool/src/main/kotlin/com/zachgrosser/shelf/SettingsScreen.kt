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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class SettingsState(val owned: Int = 0, val read: Int = 0, val wishlist: Int = 0)

class SettingsViewModel(private val store: ShelfStore) : LightViewModel<Unit>() {

    private val _state = MutableStateFlow(SettingsState())
    val state: StateFlow<SettingsState> = _state

    init {
        viewModelScope.launch {
            val books = store.books()
            _state.value = SettingsState(
                owned = books.count { it.owned },
                read = books.count { it.owned && it.read },
                wishlist = books.count { !it.owned },
            )
        }
    }
}

class SettingsScreen(sealedActivity: SealedLightActivity) : LightScreen<Unit, SettingsViewModel>(sealedActivity) {

    override val viewModelClass: Class<SettingsViewModel>
        get() = SettingsViewModel::class.java

    override fun createViewModel() = SettingsViewModel(lightContext.shelfStore())

    @Composable
    override fun Content() {
        val state by viewModel.state.collectAsState()
        ShelfTheme {
            SettingsContent(
                state = state,
                onFiles = { navigateTo({ FilesScreen(it) }) },
                onAbout = { navigateTo({ AboutScreen(it) }) },
                onBack = { goBack() },
            )
        }
    }
}

@Composable
internal fun SettingsContent(state: SettingsState, onFiles: () -> Unit, onAbout: () -> Unit, onBack: () -> Unit) {
    ShelfPage(title = "Settings", onBack = onBack) {
        Field("Shelf", "${countLabel(state.owned)}, ${state.read} read", "", onClick = null)
        Field("Wishlist", countLabel(state.wishlist), "", onClick = null)
        ListHeading("")
        ActionRow("Export and import", onFiles)
        ActionRow("About Shelf", onAbout)
    }
}

class FilesScreen(sealedActivity: SealedLightActivity) : SimpleLightScreen<Unit>(sealedActivity) {
    @Composable
    override fun Content() {
        ShelfTheme { FilesContent(onBack = { goBack() }) }
    }
}

@Composable
internal fun FilesContent(onBack: () -> Unit) {
    ShelfPage(title = "Export and import", onBack = onBack) {
        Section(
            null,
            "Open Light's Tool Manager on a computer on the same Wi-Fi, then choose Shelf.",
        )
        Section(
            "Library",
            "shelf.csv has every book on your shelf and wishlist. It opens in any spreadsheet app " +
                "and updates whenever you change something here.\n\n" +
                "To back it up, turn on Shelf in Settings → Backups → Sources.",
        )
        Section(
            "Import",
            "Upload a CSV with a Title column. Shelf adds its books next time it opens. " +
                "Rows that match a book you have (same id, ISBN, or title and author) update it. " +
                "Nothing is removed.\n\n" +
                "It reads shelf.csv's columns, and Author, ISBN, Genre, Year, Publisher, Pages, " +
                "Read, Wishlist and Notes under most usual names, so lists from other apps work too.",
        )
    }
}

class AboutScreen(sealedActivity: SealedLightActivity) : SimpleLightScreen<Unit>(sealedActivity) {
    @Composable
    override fun Content() {
        ShelfTheme { AboutContent(onBack = { goBack() }) }
    }
}

@Composable
internal fun AboutContent(onBack: () -> Unit) {
    ShelfPage(title = "About", onBack = onBack) {
        Section(null, "A catalog of the books you own and the ones you want.")
        Section(
            "Privacy",
            "Your shelf stays on this phone. When you scan or search, Shelf sends the ISBN or the " +
                "words you typed to Open Library to find the book. Nothing else leaves the phone, " +
                "and there are no ads or tracking.",
        )
        Section(
            "Book details",
            "From Open Library (openlibrary.org), a project of the Internet Archive. Shelf isn't " +
                "affiliated with Open Library or Light.",
        )
        Section(
            "Open source",
            "MIT licensed: $SOURCE_CODE_URL\n\nVersion ${BuildConfig.VERSION_NAME}",
        )
    }
}

@Composable
private fun Section(title: String?, body: String) {
    val unit = 1f.gridUnitsAsDp()
    title?.let {
        LightText(
            text = it,
            variant = LightTextVariant.Subheading,
            modifier = Modifier.padding(top = unit, bottom = unit * 0.25f),
        )
    }
    LightText(
        text = body,
        variant = LightTextVariant.Paragraph,
        modifier = Modifier.padding(end = unit, bottom = unit * 0.5f),
    )
}
