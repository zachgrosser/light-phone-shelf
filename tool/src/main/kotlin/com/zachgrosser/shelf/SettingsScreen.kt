package com.zachgrosser.shelf

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.gridUnitsAsDp

class SettingsScreen(sealedActivity: SealedLightActivity) : SimpleLightScreen<Unit>(sealedActivity) {

    @Composable
    override fun Content() {
        ShelfTheme {
            SettingsContent(
                onFiles = { navigateTo({ FilesScreen(it) }) },
                onAbout = { navigateTo({ AboutScreen(it) }) },
                onBack = { goBack() },
            )
        }
    }
}

@Composable
internal fun SettingsContent(onFiles: () -> Unit, onAbout: () -> Unit, onBack: () -> Unit) {
    ShelfPage(title = "Settings", onBack = onBack) {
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
            "A CSV for each library: books.csv, and cds.csv, dvds.csv and so on once you " +
                "have some. Each has your wishlist too, opens in any spreadsheet app and " +
                "updates whenever you change something here.\n\n" +
                "To back them up, turn on Shelf in Settings → Backups → Sources.",
        )
        Section(
            "Import",
            "Upload a CSV with a Title column. Shelf adds what's in it next time it opens. " +
                "Rows that match something you have (same id, barcode, or title and author) " +
                "update it. Nothing is removed.\n\n" +
                "Rows go to Books unless a Type or Format column says CD, Cassette, Vinyl (or LP), " +
                "DVD, Blu-ray or VHS, or the file is named like cds.csv. Shelf's own files, and lists from " +
                "Goodreads, Discogs and most spreadsheets, work.",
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
        Section(null, "A catalog of the books, music and films you own, and the ones you want.")
        Section(
            "Privacy",
            "Your shelf stays on this phone. When you scan or search, Shelf sends the barcode or " +
                "the words you typed to Open Library (books), MusicBrainz (music) or Wikidata " +
                "(films and TV) to look it up. A scanned film barcode goes to UPCitemdb first, for " +
                "the title. " +
                "Nothing else leaves the phone, and there are no ads or tracking.",
        )
        Section(
            "Book details",
            "From Open Library (openlibrary.org), a project of the Internet Archive.",
        )
        Section(
            "Music details",
            "From MusicBrainz (musicbrainz.org), the open music encyclopedia. Genres come from " +
                "its community tags, shared under CC BY-NC-SA 3.0.",
        )
        Section(
            "Film details",
            "From Wikidata (wikidata.org), the free knowledge base. Titles for film barcodes " +
                "come from UPCitemdb (upcitemdb.com).",
        )
        Section(null, "Shelf isn't affiliated with Open Library, MusicBrainz, Wikidata, UPCitemdb or Light.")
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
