package com.zachgrosser.shelf

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.lifecycle.viewModelScope
import com.thelightphone.sdk.LightQrCodeScanner
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
import com.thelightphone.sdk.textentry.LightTextEditResult
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightBarcodeFormats
import com.thelightphone.sdk.ui.LightBottomBar
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.gridUnitsAsDp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// The SDK's scanner reports one barcode and then stops, so between scans it's closed and
// reopened. The pause also stops the camera reading the same barcode again straight away.
private const val REOPEN_AFTER_MS = 1200L

// Each screen of the stack goes back with what happened, for the home screen to say.
class StackScanScreen(sealedActivity: SealedLightActivity, private val session: StackSession) :
    SimpleLightScreen<String>(sealedActivity) {

    @Composable
    override fun Content() {
        val entries by session.entries.collectAsState()
        var round by remember { mutableIntStateOf(0) }
        var scanned by remember { mutableStateOf<String?>(null) }
        var notice by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(scanned) {
            val value = scanned ?: return@LaunchedEffect
            val code = Barcode.normalize(value)
            notice = when {
                code == null -> "Couldn't read that one. Try it again."
                !session.scan(code) -> "Already in this stack."
                else -> null
            }
            delay(REOPEN_AFTER_MS)
            scanned = null
            round++
        }
        ShelfTheme {
            StackScanContent(
                entries = entries,
                notice = notice,
                resting = scanned != null,
                camera = {
                    key(round) {
                        LightQrCodeScanner(
                            title = scanTitle(entries),
                            formats = listOf(LightBarcodeFormats.UPC_A, LightBarcodeFormats.EAN_13, LightBarcodeFormats.EAN_8),
                            onScanned = {},
                            onScannedBarcode = { if (scanned == null) scanned = it.value },
                            onBack = { goBack() },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                },
                onDone = {
                    if (entries.isEmpty()) goBack() else navigateTo({ StackReviewScreen(it, session) }) { done -> goBack(done) }
                },
                onBack = { goBack() },
            )
        }
    }
}

fun scanTitle(entries: List<StackEntry>) = if (entries.isEmpty()) "Scan a stack" else "${entries.size} scanned"

@Composable
internal fun StackScanContent(
    entries: List<StackEntry>,
    notice: String?,
    resting: Boolean,
    camera: @Composable () -> Unit,
    onDone: () -> Unit,
    onBack: () -> Unit,
) {
    val unit = 1f.gridUnitsAsDp()
    Column(modifier = Modifier.fillMaxSize()) {
        // The camera preview is scaled to fill and draws past its box unless clipped.
        Box(modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
            if (resting) {
                Column(modifier = Modifier.fillMaxSize()) {
                    LightTopBar(leftButton = backButton(onBack), center = LightTopBarCenter.Text(scanTitle(entries)))
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { ThreeDots() }
                }
            } else {
                camera()
            }
        }
        Column(modifier = Modifier.padding(start = unit, top = unit * 0.5f)) {
            notice?.let { StatusLine(it) }
            if (entries.isEmpty()) {
                Note("Scan each barcode in turn. Shelf looks them up while you go, and you check them all at the end.")
            }
            entries.takeLast(2).reversed().forEach { entry ->
                ListRow(title = entryTitle(entry), detail = entryDetail(entry), onClick = null)
            }
        }
        LightBottomBar(
            items = listOf(LightBarButton.Text(text = "DONE", onClick = onDone)),
            modifier = Modifier.padding(bottom = unit),
        )
    }
}

// Three dots lit in turn, while the camera reopens.
@Composable
internal fun ThreeDots() {
    val unit = 1f.gridUnitsAsDp()
    var lit by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(300)
            lit = (lit + 1) % 3
        }
    }
    val content = LightThemeTokens.colors.content
    Row(horizontalArrangement = Arrangement.spacedBy(unit * 0.6f)) {
        repeat(3) { i ->
            Box(
                modifier = Modifier
                    .size(unit * 0.6f)
                    .clip(CircleShape)
                    .background(content.copy(alpha = if (i == lit) 1f else 0.3f)),
            )
        }
    }
}

fun entryTitle(entry: StackEntry): String = when (val lookup = entry.lookup) {
    StackLookup.Looking -> "Looking up…"
    is StackLookup.Found -> lookup.candidate.title
    is StackLookup.Unsorted -> lookup.product ?: entry.code
    else -> entry.code
}

fun entryDetail(entry: StackEntry): String = when (val lookup = entry.lookup) {
    StackLookup.Looking -> entry.code
    is StackLookup.Found -> {
        val onShelf = lookup.onShelf
        when {
            entry.addedId != null -> "Added"
            onShelf != null && !entry.included ->
                if (onShelf.type != lookup.type) "You have it as a ${onShelf.type.noun}" else if (onShelf.owned) "Already in ${lookup.type.title}" else "On your wishlist"
            else -> listOf(lookup.type.heading, lookup.candidate.creator).filter { it.isNotEmpty() }.joinToString(" · ")
        }
    }
    is StackLookup.Unsorted -> "Choose its library"
    is StackLookup.NotFound -> "Not found; add it yourself"
    is StackLookup.Failed -> lookup.message
}

class StackReviewScreen(sealedActivity: SealedLightActivity, private val session: StackSession) :
    SimpleLightScreen<String>(sealedActivity) {

    @Composable
    override fun Content() {
        val entries by session.entries.collectAsState()
        ShelfTheme {
            StackReviewContent(
                groups = groupStack(entries),
                onEntry = { entry ->
                    if (entry.found != null) {
                        navigateTo({ StackEntryScreen(it, session, entry.code) })
                    } else {
                        val type = (entry.lookup as? StackLookup.NotFound)?.type
                        navigateTo({ PreviewScreen(it, type, PreviewSource.Lookup(entry.code), wishlist = false) }) { id ->
                            session.added(entry.code, id)
                        }
                    }
                },
                onNext = { navigateTo({ StackFinishScreen(it, session) }) { done -> goBack(done) } },
                onBack = { goBack() },
            )
        }
    }
}

@Composable
internal fun StackReviewContent(groups: StackGroups, onEntry: (StackEntry) -> Unit, onNext: () -> Unit, onBack: () -> Unit) {
    ShelfPage(
        title = "Your stack",
        onBack = onBack,
        rightButton = LightBarButton.Text(text = "NEXT", onClick = onNext),
    ) {
        if (groups.looking.isNotEmpty()) StatusLine("Looking up ${groups.looking.size}…")
        StackGroup("New", groups.new, onEntry)
        StackGroup("Already have", groups.have, onEntry)
        StackGroup("Not found", groups.missing, onEntry)
        StackGroup("Left out", groups.leftOut, onEntry)
        StackGroup("Added on their own", groups.added, onEntry = null)
    }
}

@Composable
private fun StackGroup(heading: String, entries: List<StackEntry>, onEntry: ((StackEntry) -> Unit)?) {
    if (entries.isEmpty()) return
    ListHeading("$heading · ${entries.size}")
    entries.forEach { entry ->
        ListRow(title = entryTitle(entry), detail = entryDetail(entry), onClick = onEntry?.let { { it(entry) } })
    }
}

// One scan: what it is, and whether it goes in with the rest.
class StackEntryScreen(sealedActivity: SealedLightActivity, private val session: StackSession, private val code: String) :
    SimpleLightScreen<Unit>(sealedActivity) {

    @Composable
    override fun Content() {
        val entries by session.entries.collectAsState()
        val entry = entries.firstOrNull { it.code == code }
        ShelfTheme {
            if (entry?.found == null) {
                MessageScreen(title = "", message = "", onBack = { goBack() })
            } else {
                StackEntryContent(entry, onChoose = { include -> session.choose(code, include); goBack() }, onBack = { goBack() })
            }
        }
    }
}

@Composable
internal fun StackEntryContent(entry: StackEntry, onChoose: (Boolean) -> Unit, onBack: () -> Unit) {
    val found = entry.found ?: return
    val type = found.type
    val candidate = found.candidate
    ShelfPage(title = type.heading, onBack = onBack) {
        found.onShelf?.let { Note(alreadyOnShelf(type, it)) }
        Summary(candidate.title, candidate.subtitle, candidate.creator)
        Field("Genre", candidate.genre, "Not known", onClick = null)
        val released = listOf(candidate.year, candidate.publisher).filter { it.isNotEmpty() }.joinToString(", ")
        if (released.isNotEmpty()) Field(type.released, released, "", onClick = null)
        if (candidate.code.isNotEmpty()) Field(type.code, candidate.code, "", onClick = null)
        ListHeading("")
        when {
            entry.included -> ActionRow("Leave it out", onClick = { onChoose(false) })
            found.onShelf != null -> ActionRow("Add it anyway", onClick = { onChoose(true) })
            else -> ActionRow("Put it back in", onClick = { onChoose(true) })
        }
    }
}

data class FinishState(
    val where: String = "",
    val acquired: String = "",
    val confirmDiscard: Boolean = false,
    val busy: Boolean = false,
)

class StackFinishViewModel(private val session: StackSession) : LightViewModel<String>() {

    private val _state = MutableStateFlow(FinishState(acquired = yearAt(System.currentTimeMillis())))
    val state: StateFlow<FinishState> = _state

    fun where(place: String) = _state.update { it.copy(where = place.trim(), confirmDiscard = false) }

    fun acquired(text: String) = _state.update { it.copy(acquired = yearOf(text).ifEmpty { it.acquired }, confirmDiscard = false) }

    fun add(owned: Boolean, done: (String) -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true) }
        val s = _state.value
        viewModelScope.launch {
            val added = session.addAll(owned, s.where, s.acquired)
            Stacks.close()
            done("Added ${countByType(added)} to your ${if (owned) "shelf" else "wishlist"}.")
        }
    }

    fun discard(done: (String) -> Unit) {
        if (!_state.value.confirmDiscard) {
            _state.update { it.copy(confirmDiscard = true) }
            return
        }
        Stacks.close()
        done("Stack discarded.")
    }
}

class StackFinishScreen(sealedActivity: SealedLightActivity, private val session: StackSession) :
    LightScreen<String, StackFinishViewModel>(sealedActivity) {

    override val viewModelClass: Class<StackFinishViewModel>
        get() = StackFinishViewModel::class.java

    override fun createViewModel() = StackFinishViewModel(session)

    @Composable
    override fun Content() {
        val state by viewModel.state.collectAsState()
        val entries by session.entries.collectAsState()
        ShelfTheme {
            StackFinishContent(
                state = state,
                groups = groupStack(entries),
                onWhere = { navigateTo({ PickScreen(it, PickKind.Place, state.where) }) { place -> viewModel.where(place) } },
                onAcquired = {
                    editText(title = "Acquired", text = state.acquired, singleLine = true, submitLabel = "SAVE") { result ->
                        if (result is LightTextEditResult.Submitted) viewModel.acquired(result.text)
                    }
                },
                onAdd = { owned -> viewModel.add(owned) { goBack(it) } },
                onDiscard = { viewModel.discard { goBack(it) } },
                onBack = { goBack() },
            )
        }
    }
}

@Composable
internal fun StackFinishContent(
    state: FinishState,
    groups: StackGroups,
    onWhere: () -> Unit,
    onAcquired: () -> Unit,
    onAdd: (owned: Boolean) -> Unit,
    onDiscard: () -> Unit,
    onBack: () -> Unit,
) {
    val n = groups.new.size
    ShelfPage(title = "Your stack", onBack = onBack) {
        val what = countByType(groups.new.mapNotNull { e -> e.found?.let { Item(id = e.code, type = it.type, title = "") } })
        Note(
            when (n) {
                0 -> "Nothing new to add yet."
                1 -> "$what. Where does it go?"
                else -> "$what. Where do they go?"
            },
        )
        if (groups.looking.isNotEmpty()) {
            Note("Still looking up ${groups.looking.size}. Wait for them, or add these now and scan the rest again later.")
        }
        if (n > 0) {
            Field("Where", state.where, "Not set", onClick = onWhere)
            Field("Acquired", state.acquired, "Year", onClick = onAcquired)
            ListHeading("")
            val them = if (n == 1) "it" else "all $n"
            ActionRow("Add $them to shelf", onClick = { onAdd(true) })
            ActionRow("Add $them to wishlist", onClick = { onAdd(false) })
        }
        ListHeading("")
        ActionRow(if (state.confirmDiscard) "Tap again to discard the stack" else "Discard the stack", onDiscard)
    }
}
