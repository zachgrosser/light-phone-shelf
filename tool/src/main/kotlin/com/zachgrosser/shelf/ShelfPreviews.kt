package com.zachgrosser.shelf

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview

// Light Phone III is 1080x1240, Light Flip is 480x640 (dp size is a rough guess).

@Preview(name = "Light Phone III", widthDp = 360, heightDp = 413, showBackground = true, backgroundColor = 0xFF000000)
@Preview(name = "Light Flip", widthDp = 274, heightDp = 366, showBackground = true, backgroundColor = 0xFF000000)
annotation class LightDevicePreviews

private val SAMPLE_BOOKS = listOf(
    Book("1", "The Hobbit", author = "J.R.R. Tolkien", genre = "Fantasy", year = "2012", publisher = "Mariner Books", pages = "300", isbn = "9780547928227", read = true, notes = "Lent to Sam in March.", addedAt = 1_765_000_000_000),
    Book("2", "Project Hail Mary", author = "Andy Weir", genre = "Science fiction"),
    Book("3", "A Room of One's Own", author = "Virginia Woolf", genre = "Essays", read = true),
    Book("4", "Piranesi", author = "Susanna Clarke", genre = "Fantasy", owned = false),
)

@LightDevicePreviews
@Composable
private fun LibraryPreview() = ShelfTheme {
    LibraryContent(LibraryState(loaded = true, books = SAMPLE_BOOKS), {}, {}, {}, {}, {})
}

@LightDevicePreviews
@Composable
private fun LibraryEmptyPreview() = ShelfTheme {
    LibraryContent(LibraryState(loaded = true), {}, {}, {}, {}, {})
}

@LightDevicePreviews
@Composable
private fun LibraryImportedPreview() = ShelfTheme {
    LibraryContent(
        LibraryState(loaded = true, view = ShelfView.Wishlist, books = SAMPLE_BOOKS, messages = listOf("Imported goodreads.csv: 12 new, 3 updated.")),
        {}, {}, {}, {}, {},
    )
}

@LightDevicePreviews
@Composable
private fun ViewPickerPreview() = ShelfTheme {
    ViewPickerContent(ShelfView.Unread, {}, {})
}

@LightDevicePreviews
@Composable
private fun ShelfSearchPreview() = ShelfTheme {
    ShelfSearchContent(ShelfSearchState("tolkein", SAMPLE_BOOKS.take(1)), {}, {}, {})
}

@LightDevicePreviews
@Composable
private fun AddPreview() = ShelfTheme {
    AddContent(null, wishlist = false, {}, {}, {}, {}, {})
}

@LightDevicePreviews
@Composable
private fun ResultsPreview() = ShelfTheme {
    ResultsContent(
        ResultsState.Ready(
            "projet hail marry",
            listOf(
                Candidate("Project Hail Mary", author = "Andy Weir", year = "2021", genre = "Science fiction"),
                Candidate("Hail Marry", author = "Martha Keyes", year = "2020"),
            ),
        ),
        {}, {}, {}, {},
    )
}

@LightDevicePreviews
@Composable
private fun PreviewReadyPreview() = ShelfTheme {
    PreviewContent(
        PreviewState.Ready(Candidate("The Hobbit", author = "J.R.R. Tolkien", genre = "Fantasy", year = "2012", publisher = "Mariner Books", pages = "300", isbn = "9780547928227")),
        wishlistFirst = false, {}, {}, {},
    )
}

@LightDevicePreviews
@Composable
private fun NotFoundPreview() = ShelfTheme {
    NotFoundContent("9780000000002", {}, {})
}

@LightDevicePreviews
@Composable
private fun BookPreview() = ShelfTheme {
    BookContent(SAMPLE_BOOKS[0], SAMPLE_BOOKS, { _, _ -> }, confirmRemove = false, {}, {}, {}, {}, {})
}

@LightDevicePreviews
@Composable
private fun SettingsPreview() = ShelfTheme {
    SettingsContent(SettingsState(owned = 3, read = 2, wishlist = 1), {}, {}, {})
}

@LightDevicePreviews
@Composable
private fun FilesPreview() = ShelfTheme {
    FilesContent {}
}

@LightDevicePreviews
@Composable
private fun AboutPreview() = ShelfTheme {
    AboutContent {}
}

@LightDevicePreviews
@Composable
private fun TagPreview() = ShelfTheme {
    TagContent(TagState(TagKind.Genre, "Fantasy", booksWithTag(TagKind.Genre, "Fantasy", SAMPLE_BOOKS)), {}, {}, {})
}

@LightDevicePreviews
@Composable
private fun StatusPickerPreview() = ShelfTheme {
    StatusPickerContent("Piranesi", BookStatus.Wishlist, {}, {})
}
