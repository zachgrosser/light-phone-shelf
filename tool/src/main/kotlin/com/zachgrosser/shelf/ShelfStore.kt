package com.zachgrosser.shelf

import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// [people] are names things have been lent to, newest first, so they can be picked again.
@Serializable
data class Library(val items: List<Item> = emptyList(), val people: List<String> = emptyList())

// Every library in one JSON file in the tool's private storage. [onChange] gets everything
// after each save, so the CSVs can follow.
class ShelfStore(filesDir: File, private val onChange: (List<Item>) -> Unit = {}) {

    private val file = File(filesDir, "shelf.json")

    suspend fun items(): List<Item> = locked { read().items }

    suspend fun people(): List<String> = locked { read().people }

    suspend fun lend(id: String, person: String, now: Long): Item? {
        val name = person.trim()
        val edited = edit(id) { it.copy(lentTo = name, lentSince = now) }
        locked {
            val library = read()
            val people = (listOf(name) + library.people.filterNot { it.equals(name, ignoreCase = true) }).take(MAX_PEOPLE)
            write(library.copy(people = people))
        }
        return edited
    }

    suspend fun add(candidate: Candidate, type: MediaType, owned: Boolean): Item {
        val now = System.currentTimeMillis()
        val item = candidate.toItem(newId(), type, owned, now, acquired = if (owned) yearAt(now) else "")
        update { it + item }
        return item
    }

    suspend fun edit(id: String, change: (Item) -> Item): Item? {
        var edited: Item? = null
        update { items -> items.map { if (it.id == id) change(it).also { b -> edited = b } else it } }
        return edited
    }

    suspend fun remove(id: String) = update { items -> items.filterNot { it.id == id } }

    suspend fun importCsv(text: String, defaultType: MediaType): Csv.ImportResult {
        var result: Csv.ImportResult? = null
        update { items -> Csv.merge(items, text, defaultType, ::newId, System.currentTimeMillis()).also { result = it }.items }
        return result!!
    }

    suspend fun update(change: (List<Item>) -> List<Item>): List<Item> {
        val items = locked {
            val library = read()
            val updated = change(library.items)
            write(library.copy(items = updated))
            updated
        }
        changes.value++
        withContext(Dispatchers.IO) { onChange(items) }
        return items
    }

    private fun read(): Library {
        if (!file.exists()) return Library()
        return runCatching { json.decodeFromString(Library.serializer(), file.readText()) }
            .getOrElse {
                // Keep an unreadable file instead of overwriting it on the next save.
                file.renameTo(File(file.parentFile, "shelf-unreadable-${System.currentTimeMillis()}.json"))
                Library()
            }
    }

    private fun write(library: Library) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "${file.name}.tmp")
        temp.writeText(json.encodeToString(Library.serializer(), library))
        if (!temp.renameTo(file)) {
            file.delete()
            temp.renameTo(file)
        }
    }

    private suspend fun <T> locked(block: () -> T): T =
        withContext(Dispatchers.IO) { lock.withLock { block() } }

    companion object {
        private val lock = Mutex()
        private const val MAX_PEOPLE = 30
        private val json = Json { ignoreUnknownKeys = true }

        // Bumped on every save, so open screens can reload.
        private val changes = MutableStateFlow(0)
        val changed: StateFlow<Int> = changes

        fun newId(): String = UUID.randomUUID().toString()
    }
}
