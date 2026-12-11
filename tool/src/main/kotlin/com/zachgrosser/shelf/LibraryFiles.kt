package com.zachgrosser.shelf

import com.thelightphone.sdk.LightFileShare

// The folders Shelf shows in Light's Tool Manager.
class LibraryFiles(private val share: LightFileShare) {

    // A CSV per library that has something in it. books.csv is always there, so the folder
    // shows what the files look like.
    fun export(items: List<Item>) {
        MediaType.entries.forEach { type ->
            val path = "$LIBRARY_DIR/${type.fileName}"
            if (type == MediaType.Book || items.any { it.type == type }) {
                share.writeBytes(path, Csv.encode(items, type).toByteArray())
            } else if (share.exists(path)) {
                share.delete(path)
            }
        }
    }

    // Merges every uploaded CSV, deleting each one once it's in. Returns a line per file.
    suspend fun importUploads(store: ShelfStore): List<String> {
        val uploads = share.list(IMPORT_DIR)
            .filter { it.isFile && it.name.endsWith(".csv", ignoreCase = true) && NOT_IMPORTED !in it.name }
            .sortedBy { it.lastModified }
        return uploads.map { upload ->
            val path = "$IMPORT_DIR/${upload.name}"
            val text = share.read(path) { it.readText() } ?: return@map "Couldn't open ${upload.name}."
            try {
                val result = store.importCsv(text, typeFromName(upload.name))
                share.delete(path)
                importSummary(upload.name, result)
            } catch (e: Csv.NoTitleColumnException) {
                // Rename it so it isn't tried again on every launch.
                share.readStream(path) { it.readBytes() }?.let {
                    share.writeBytes("$IMPORT_DIR/${upload.name.dropLast(4)} $NOT_IMPORTED.csv", it)
                }
                share.delete(path)
                "Couldn't import ${upload.name}: it needs a Title column."
            }
        }
    }

    companion object {
        const val LIBRARY_DIR = "library"
        const val IMPORT_DIR = "import"
        private const val NOT_IMPORTED = "(not imported)"

        // "cds.csv", "My records.csv": rows without a Type column go to that library.
        fun typeFromName(name: String): MediaType = MediaType.parse(name.substringBeforeLast('.')) ?: MediaType.Book
    }
}

fun importSummary(name: String, result: Csv.ImportResult): String {
    val parts = listOfNotNull(
        "${result.added} new".takeIf { result.added > 0 },
        "${result.updated} updated".takeIf { result.updated > 0 },
        "${result.skipped} skipped without a title".takeIf { result.skipped > 0 },
    )
    return "Imported $name: " + parts.ifEmpty { listOf("nothing changed") }.joinToString(", ") + "."
}
