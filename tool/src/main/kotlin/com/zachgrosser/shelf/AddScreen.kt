package com.zachgrosser.shelf

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

val MediaType.searchPrompt: String
    get() = when {
        isBook -> "Title or author"
        isMusic -> "Album or artist"
        else -> "Title"
    }

private val MediaType.barcodeHint: String
    get() = when (this) {
        MediaType.Book -> "The ISBN barcode on the back cover"
        MediaType.Vinyl -> "The barcode on the back of the sleeve"
        else -> "The barcode on the back of the case"
    }

// Every way of adding something ends by going back with the new item's id, all the way to the library.
class AddViewModel(private val store: ShelfStore, private val type: MediaType) : LightViewModel<String>() {

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    fun say(text: String?) {
        _message.value = text
    }

    // [onShelf] gets it instead when it's already on the shelf, to show before adding another.
    fun addTitle(title: String, owned: Boolean, onShelf: (Candidate) -> Unit, done: (String) -> Unit) {
        val candidate = Candidate(title.trim())
        viewModelScope.launch {
            if (findOnShelf(store.items(), type, candidate.title, "", "") != null) {
                onShelf(candidate)
            } else {
                done(store.add(candidate, type, owned).id)
            }
        }
    }
}

class AddScreen(sealedActivity: SealedLightActivity, private val type: MediaType, private val wishlist: Boolean) :
    LightScreen<String, AddViewModel>(sealedActivity) {

    override val viewModelClass: Class<AddViewModel>
        get() = AddViewModel::class.java

    override fun createViewModel() = AddViewModel(lightContext.shelfStore(), type)

    @Composable
    override fun Content() {
        val message by viewModel.message.collectAsState()
        ShelfTheme {
            AddContent(
                type = type,
                message = message,
                wishlist = wishlist,
                onScan = ::scan,
                onSearch = ::search,
                onCode = ::typeCode,
                onManual = ::manual,
                onBack = { goBack() },
            )
        }
    }

    private fun finish(id: String) = goBack(id)

    private fun scan() {
        viewModel.say(null)
        navigateTo({ ScanScreen(it, type) }) { value ->
            if (type.isBook) {
                val isbn = Isbn.fromBarcode(value)
                if (isbn == null) {
                    viewModel.say("That barcode ($value) isn't an ISBN. Look for the one starting 978 or 979, usually on the back cover.")
                } else {
                    lookUp(isbn)
                }
            } else {
                val code = Barcode.normalize(value)
                when {
                    code == null -> viewModel.say("Couldn't read that barcode ($value). Try again, or type it.")
                    Barcode.isIsbn(code) -> viewModel.say("That's a book's ISBN. Add it under Books.")
                    else -> lookUp(code)
                }
            }
        }
    }

    private fun lookUp(code: String) =
        navigateTo({ PreviewScreen(it, type, PreviewSource.Lookup(code), wishlist) }, ::finish)

    private fun search() {
        viewModel.say(null)
        editText(title = type.searchPrompt, text = "", singleLine = true, submitLabel = "SEARCH") { result ->
            if (result is LightTextEditResult.Submitted && result.text.isNotBlank()) {
                viewModel.afterEdit { navigateTo({ ResultsScreen(it, type, result.text.trim(), wishlist) }, ::finish) }
            }
        }
    }

    private fun typeCode() {
        viewModel.say(null)
        editText(title = type.code, text = "", singleLine = true, autoCapitalize = false, submitLabel = "LOOK UP") { result ->
            if (result !is LightTextEditResult.Submitted || result.text.isBlank()) return@editText
            val typed = result.text.trim()
            val code = if (type.isBook) Isbn.normalize(typed) else Barcode.normalize(typed)
            when {
                code == null && type.isBook ->
                    viewModel.say("“$typed” isn't a valid ISBN. It's 10 or 13 digits, sometimes ending in X.")
                code == null ->
                    viewModel.say("“$typed” isn't a valid barcode. It's the 12 or 13 digits under the bars.")
                else -> viewModel.afterEdit { lookUp(code) }
            }
        }
    }

    private fun manual() {
        viewModel.say(null)
        editText(title = "Title", text = "", singleLine = true, submitLabel = "NEXT") { result ->
            if (result is LightTextEditResult.Submitted && result.text.isNotBlank()) {
                viewModel.addTitle(
                    result.text,
                    owned = !wishlist,
                    onShelf = { candidate ->
                        navigateTo({ PreviewScreen(it, type, PreviewSource.Picked(candidate), wishlist) }, ::finish)
                    },
                    done = ::finish,
                )
            }
        }
    }
}

sealed interface AddResult {
    data class Added(val id: String) : AddResult
    // A stack was added or discarded; [message] says which.
    data class Stack(val message: String) : AddResult
}

// Adding from the home screen: a barcode finds its own library, otherwise pick one.
class AddAnyViewModel : LightViewModel<AddResult>() {

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    fun say(text: String?) {
        _message.value = text
    }
}

class AddAnyScreen(sealedActivity: SealedLightActivity) : LightScreen<AddResult, AddAnyViewModel>(sealedActivity) {

    override val viewModelClass: Class<AddAnyViewModel>
        get() = AddAnyViewModel::class.java

    override fun createViewModel() = AddAnyViewModel()

    @Composable
    override fun Content() {
        val message by viewModel.message.collectAsState()
        val stack = Stacks.current?.entries?.collectAsState()?.value.orEmpty()
        ShelfTheme {
            AddAnyContent(
                message = message,
                stacked = stack.size,
                onScan = ::scan,
                onStack = {
                    viewModel.say(null)
                    val session = Stacks.open(lightContext.shelfStore())
                    navigateTo({ StackScanScreen(it, session) }) { done -> goBack(AddResult.Stack(done)) }
                },
                onCode = ::typeCode,
                onLibrary = { type -> navigateTo({ AddScreen(it, type, wishlist = false) }) { id -> goBack(AddResult.Added(id)) } },
                onBack = { goBack() },
            )
        }
    }

    private fun scan() {
        viewModel.say(null)
        navigateTo({ ScanScreen(it, null) }) { value ->
            val code = Barcode.normalize(value)
            if (code == null) viewModel.say("Couldn't read that barcode ($value). Try again, or type it.") else lookUp(code)
        }
    }

    private fun lookUp(code: String) =
        navigateTo({ PreviewScreen(it, null, PreviewSource.Lookup(code), wishlist = false) }) { id -> goBack(AddResult.Added(id)) }

    private fun typeCode() {
        viewModel.say(null)
        editText(title = "Barcode or ISBN", text = "", singleLine = true, autoCapitalize = false, submitLabel = "LOOK UP") { result ->
            if (result !is LightTextEditResult.Submitted || result.text.isBlank()) return@editText
            val typed = result.text.trim()
            val code = Barcode.normalize(typed) ?: Isbn.normalize(typed)
            if (code == null) {
                viewModel.say("“$typed” isn't a valid barcode. It's the 12 or 13 digits under the bars.")
            } else {
                viewModel.afterEdit { lookUp(code) }
            }
        }
    }
}

@Composable
internal fun AddAnyContent(
    message: String?,
    stacked: Int,
    onScan: () -> Unit,
    onStack: () -> Unit,
    onCode: () -> Unit,
    onLibrary: (MediaType) -> Unit,
    onBack: () -> Unit,
) {
    ShelfPage(title = "Add", onBack = onBack) {
        message?.let { StatusLine(it) }
        ListRow(title = "Scan barcode", detail = "Shelf works out which library it goes in", onClick = onScan)
        ListRow(
            title = "Scan a stack",
            detail = if (stacked > 0) "$stacked scanned, not added yet" else "Keep scanning, check them all after",
            onClick = onStack,
        )
        ListRow(title = "Type the barcode", detail = "For a barcode that won't scan", onClick = onCode)
        ListHeading("Or search a library")
        MediaType.entries.forEach { type -> ListRow(title = type.title, onClick = { onLibrary(type) }) }
    }
}

@Composable
internal fun AddContent(
    type: MediaType,
    message: String?,
    wishlist: Boolean,
    onScan: () -> Unit,
    onSearch: () -> Unit,
    onCode: () -> Unit,
    onManual: () -> Unit,
    onBack: () -> Unit,
) {
    ShelfPage(title = if (wishlist) "Add to wishlist" else "Add a ${type.noun}", onBack = onBack) {
        message?.let { StatusLine(it) }
        ListRow(title = "Scan barcode", detail = type.barcodeHint, onClick = onScan)
        ListRow(title = "Search", detail = "Find it by ${type.searchPrompt.lowercase()}", onClick = onSearch)
        ListRow(title = "Type the ${if (type.isBook) "ISBN" else "barcode"}", detail = "For a barcode that won't scan", onClick = onCode)
        ListRow(title = "Enter it yourself", detail = "Start with the title, add the rest after", onClick = onManual)
    }
}

// [type] is null when scanning from the home screen, so anything goes.
class ScanScreen(sealedActivity: SealedLightActivity, private val type: MediaType?) : SimpleLightScreen<String>(sealedActivity) {

    @Composable
    override fun Content() {
        var scanned by remember { mutableStateOf<String?>(null) }
        ShelfTheme {
            LightQrCodeScanner(
                title = if (type?.isBook == true) "Scan ISBN" else "Scan barcode",
                formats = if (type?.isBook == true) {
                    listOf(LightBarcodeFormats.EAN_13)
                } else {
                    listOf(LightBarcodeFormats.UPC_A, LightBarcodeFormats.EAN_13, LightBarcodeFormats.EAN_8)
                },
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
