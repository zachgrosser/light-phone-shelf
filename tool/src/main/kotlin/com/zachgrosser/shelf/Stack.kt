package com.zachgrosser.shelf

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface StackLookup {
    data object Looking : StackLookup
    data class Found(val type: MediaType, val candidate: Candidate, val onShelf: Item? = null) : StackLookup
    // A barcode nothing could sort into a library.
    data class Unsorted(val product: String?) : StackLookup
    data class NotFound(val type: MediaType) : StackLookup
    data class Failed(val message: String) : StackLookup
}

// [choice] is the owner's say on whether it's added; null leaves it to whether it's new.
data class StackEntry(
    val code: String,
    val lookup: StackLookup = StackLookup.Looking,
    val choice: Boolean? = null,
    val addedId: String? = null,
) {
    val found: StackLookup.Found? get() = lookup as? StackLookup.Found

    val included: Boolean
        get() = addedId == null && found?.let { choice ?: (it.onShelf == null) } == true
}

data class StackGroups(
    val looking: List<StackEntry>,
    val new: List<StackEntry>,
    val have: List<StackEntry>,
    val missing: List<StackEntry>,
    val leftOut: List<StackEntry>,
    val added: List<StackEntry>,
)

fun groupStack(entries: List<StackEntry>): StackGroups {
    val waiting = entries.filter { it.addedId == null }
    return StackGroups(
        looking = waiting.filter { it.lookup == StackLookup.Looking },
        new = waiting.filter { it.included },
        have = waiting.filter { it.found?.onShelf != null && !it.included },
        missing = waiting.filter { it.found == null && it.lookup != StackLookup.Looking },
        leftOut = waiting.filter { it.found != null && it.found?.onShelf == null && !it.included },
        added = entries.filter { it.addedId != null },
    )
}

// What adding the stack puts on the shelf: one place and one year for all of it.
fun stackItems(entries: List<StackEntry>, owned: Boolean, where: String, acquired: String, now: Long, newId: () -> String): List<Item> =
    entries.filter { it.included }.mapNotNull { it.found }.map { found ->
        found.candidate.toItem(
            newId(), found.type, owned, now,
            acquired = if (owned) yearOf(acquired).ifEmpty { yearAt(now) } else "",
        ).copy(location = if (owned) where.trim() else "")
    }

// A pile of scans waiting to be added. Lookups run one at a time behind the camera, so a busy
// catalog never holds up scanning, and the stack outlives the screens until it's added or
// discarded.
class StackSession(private val store: ShelfStore) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val queue = Channel<String>(Channel.UNLIMITED)
    private val _entries = MutableStateFlow<List<StackEntry>>(emptyList())
    val entries: StateFlow<List<StackEntry>> = _entries

    init {
        scope.launch { for (code in queue) lookUp(code) }
    }

    // False when it's already in the stack, as the camera tends to see the same barcode twice.
    fun scan(code: String): Boolean {
        if (_entries.value.any { it.code == code }) return false
        _entries.update { it + StackEntry(code) }
        queue.trySend(code)
        return true
    }

    fun retry(code: String) {
        set(code) { it.copy(lookup = StackLookup.Looking) }
        queue.trySend(code)
    }

    fun choose(code: String, include: Boolean) = set(code) { it.copy(choice = include) }

    fun added(code: String, id: String) = set(code) { it.copy(addedId = id) }

    suspend fun addAll(owned: Boolean, where: String, acquired: String): List<Item> {
        val items = stackItems(_entries.value, owned, where, acquired, System.currentTimeMillis(), ShelfStore::newId)
        if (items.isNotEmpty()) store.update { it + items }
        return items
    }

    fun close() {
        queue.close()
        scope.cancel()
    }

    private suspend fun lookUp(code: String) {
        val lookup = BarcodeSorter.sort(code).fold(
            onSuccess = { sorted ->
                val type = sorted.type
                val candidate = sorted.candidate
                when {
                    type == null -> StackLookup.Unsorted(sorted.product)
                    candidate == null -> StackLookup.NotFound(type)
                    else -> StackLookup.Found(
                        type, candidate,
                        findOnShelf(store.items(), type, candidate.title, candidate.creator, candidate.code),
                    )
                }
            },
            onFailure = { StackLookup.Failed(errorMessage(it, "the catalog")) },
        )
        set(code) { it.copy(lookup = lookup) }
    }

    private fun set(code: String, change: (StackEntry) -> StackEntry) =
        _entries.update { entries -> entries.map { if (it.code == code) change(it) else it } }
}

// The one stack in progress, if any.
object Stacks {
    var current: StackSession? = null
        private set

    fun open(store: ShelfStore): StackSession = current ?: StackSession(store).also { current = it }

    fun close() {
        current?.close()
        current = null
    }
}
