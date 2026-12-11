package com.zachgrosser.shelf

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewModelScope
import com.thelightphone.sdk.LightQrCodeScanner
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
import com.thelightphone.sdk.textentry.LightTextEditResult
import com.thelightphone.sdk.ui.LightBarcodeFormats
import com.thelightphone.sdk.ui.LightThemeTokens
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

// Every way of adding a book ends by going back with the new book's id, all the way to the library.
class AddViewModel(private val store: ShelfStore) : LightViewModel<String>() {

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    fun say(text: String?) {
        _message.value = text
    }

    fun addTitle(title: String, owned: Boolean, done: (String) -> Unit) {
        viewModelScope.launch {
            val book = store.addTitle(title)
            if (!owned) store.edit(book.id) { it.copy(owned = false) }
            done(book.id)
        }
    }
}

class AddScreen(sealedActivity: SealedLightActivity, private val wishlist: Boolean) :
    LightScreen<String, AddViewModel>(sealedActivity) {

    override val viewModelClass: Class<AddViewModel>
        get() = AddViewModel::class.java

    override fun createViewModel() = AddViewModel(lightContext.shelfStore())

    @Composable
    override fun Content() {
        val message by viewModel.message.collectAsState()
        ShelfTheme {
            AddContent(
                message = message,
                wishlist = wishlist,
                onScan = ::scan,
                onSearch = ::search,
                onIsbn = ::typeIsbn,
                onManual = ::manual,
                onBack = { goBack() },
            )
        }
    }

    private fun finish(id: String) = goBack(id)

    private fun scan() {
        viewModel.say(null)
        navigateTo({ ScanScreen(it) }) { value ->
            val isbn = Isbn.fromBarcode(value)
            if (isbn == null) {
                viewModel.say("That barcode ($value) isn't an ISBN. Look for the one starting 978 or 979, usually on the back cover.")
            } else {
                lookUp(isbn)
            }
        }
    }

    private fun lookUp(isbn: String) =
        navigateTo({ PreviewScreen(it, PreviewSource.Lookup(isbn), wishlist) }, ::finish)

    private fun search() {
        viewModel.say(null)
        editText(title = "Title or author", text = "", singleLine = true, submitLabel = "SEARCH") { result ->
            if (result is LightTextEditResult.Submitted && result.text.isNotBlank()) {
                viewModel.afterEdit { navigateTo({ ResultsScreen(it, result.text.trim(), wishlist) }, ::finish) }
            }
        }
    }

    private fun typeIsbn() {
        viewModel.say(null)
        editText(title = "ISBN", text = "", singleLine = true, autoCapitalize = false, submitLabel = "LOOK UP") { result ->
            if (result !is LightTextEditResult.Submitted || result.text.isBlank()) return@editText
            val isbn = Isbn.normalize(result.text)
            if (isbn == null) {
                viewModel.say("“${result.text.trim()}” isn't a valid ISBN. It's 10 or 13 digits, sometimes ending in X.")
            } else {
                viewModel.afterEdit { lookUp(isbn) }
            }
        }
    }

    private fun manual() {
        viewModel.say(null)
        editText(title = "Title", text = "", singleLine = true, submitLabel = "NEXT") { result ->
            if (result is LightTextEditResult.Submitted && result.text.isNotBlank()) {
                viewModel.addTitle(result.text, owned = !wishlist, done = ::finish)
            }
        }
    }
}

@Composable
internal fun AddContent(
    message: String?,
    wishlist: Boolean,
    onScan: () -> Unit,
    onSearch: () -> Unit,
    onIsbn: () -> Unit,
    onManual: () -> Unit,
    onBack: () -> Unit,
) {
    ShelfPage(title = if (wishlist) "Add to wishlist" else "Add a book", onBack = onBack) {
        message?.let { StatusLine(it) }
        ListRow(title = "Scan barcode", detail = "The ISBN barcode on the back cover", onClick = onScan)
        ListRow(title = "Search", detail = "Find it by title or author", onClick = onSearch)
        ListRow(title = "Type the ISBN", detail = "For a barcode that won't scan", onClick = onIsbn)
        ListRow(title = "Enter it yourself", detail = "Start with the title, add the rest after", onClick = onManual)
    }
}

class ScanScreen(sealedActivity: SealedLightActivity) : SimpleLightScreen<String>(sealedActivity) {

    @Composable
    override fun Content() {
        var scanned by remember { mutableStateOf<String?>(null) }
        ShelfTheme {
            LightQrCodeScanner(
                title = "Scan ISBN",
                formats = listOf(LightBarcodeFormats.EAN_13),
                onScanned = {},
                onScannedBarcode = { scanned = it.value },
                onBack = { goBack() },
                modifier = Modifier.background(LightThemeTokens.colors.background),
            )
        }
        // The SDK asks us to navigate away outside of the scan callback.
        LaunchedEffect(scanned) {
            scanned?.let { goBack(it) }
        }
    }
}
