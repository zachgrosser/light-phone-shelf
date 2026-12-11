package com.zachgrosser.shelf

import com.thelightphone.sdk.EntryPoint
import com.thelightphone.sdk.LightEntryPoint
import com.thelightphone.toolmanager.ClientLeafNode
import com.thelightphone.toolmanager.ClientToolManifest
import com.thelightphone.toolmanager.FileBrowserSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

@EntryPoint
object ShelfEntryPoint : LightEntryPoint {

    private val uploadsFlow = MutableStateFlow(0L)

    // Changes when files arrive through the Tool Manager, so an open library imports them.
    val uploads: StateFlow<Long> = uploadsFlow

    override fun getToolManagerManifest() = ClientToolManifest(
        title = "Shelf",
        roots = listOf(
            ClientLeafNode(
                FileBrowserSpec(
                    label = "Library",
                    path = LibraryFiles.LIBRARY_DIR,
                    headerText = "A CSV for each library, wishlist included. They update whenever you change something.",
                ),
                readOnly = true,
                canBeBackedUp = true,
            ),
            ClientLeafNode(
                FileBrowserSpec(
                    label = "Import",
                    path = LibraryFiles.IMPORT_DIR,
                    headerText = "Upload a CSV with a Title column. Shelf adds what's in it next time it opens, " +
                        "updating what it already has, then deletes the file. Rows go to Books unless a " +
                        "Type or Format column, or the file's name, says CD, Cassette, Vinyl, DVD, Blu-ray or VHS.",
                ),
            ),
        ),
    )

    override suspend fun onToolManagerDataUpdate() {
        uploadsFlow.value = System.currentTimeMillis()
    }
}
