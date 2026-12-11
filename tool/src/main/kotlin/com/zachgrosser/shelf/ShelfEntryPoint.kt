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
                    headerText = "shelf.csv has every book on your shelf and wishlist, and updates whenever you change something.",
                ),
                readOnly = true,
                canBeBackedUp = true,
            ),
            ClientLeafNode(
                FileBrowserSpec(
                    label = "Import",
                    path = LibraryFiles.IMPORT_DIR,
                    headerText = "Upload a CSV with a Title column. Shelf adds its books next time it opens, " +
                        "updating ones it already has, then deletes the file. Nothing is removed from your shelf.",
                ),
            ),
        ),
    )

    override suspend fun onToolManagerDataUpdate() {
        uploadsFlow.value = System.currentTimeMillis()
    }
}
