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

@Serializable
data class Library(val books: List<Book> = emptyList())

// One JSON file in the tool's private storage. [onChange] gets every saved library, so
// shelf.csv can follow it.
class ShelfStore(filesDir: File, private val onChange: (List<Book>) -> Unit = {}) {

    private val file = File(filesDir, "shelf.json")

    suspend fun books(): List<Book> = locked { read().books }

    suspend fun book(id: String): Book? = books().firstOrNull { it.id == id }

    suspend fun add(candidate: Candidate, owned: Boolean): Book {
        val book = candidate.toBook(newId(), owned, System.currentTimeMillis())
        update { it + book }
        return book
    }

    suspend fun addTitle(title: String, isbn: String = ""): Book {
        val book = Book(id = newId(), title = title.trim(), isbn = isbn, addedAt = System.currentTimeMillis())
        update { it + book }
        return book
    }

    suspend fun edit(id: String, change: (Book) -> Book): Book? {
        var edited: Book? = null
        update { books -> books.map { if (it.id == id) change(it).also { b -> edited = b } else it } }
        return edited
    }

    suspend fun remove(id: String) = update { books -> books.filterNot { it.id == id } }

    suspend fun importCsv(text: String): Csv.ImportResult {
        var result: Csv.ImportResult? = null
        update { books -> Csv.merge(books, text, ::newId, System.currentTimeMillis()).also { result = it }.books }
        return result!!
    }

    suspend fun update(change: (List<Book>) -> List<Book>): List<Book> {
        val books = locked {
            val updated = change(read().books)
            write(Library(updated))
            updated
        }
        changes.value++
        withContext(Dispatchers.IO) { onChange(books) }
        return books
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
        private val json = Json { ignoreUnknownKeys = true }

        // Bumped on every save, so open screens can reload.
        private val changes = MutableStateFlow(0)
        val changed: StateFlow<Int> = changes

        fun newId(): String = UUID.randomUUID().toString()
    }
}
