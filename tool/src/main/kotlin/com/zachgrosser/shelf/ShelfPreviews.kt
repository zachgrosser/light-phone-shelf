package com.zachgrosser.shelf

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview

// Light Phone III is 1080x1240, Light Flip is 480x640 (dp size is a rough guess).

@Preview(name = "Light Phone III", widthDp = 360, heightDp = 413, showBackground = true, backgroundColor = 0xFF000000)
@Preview(name = "Light Flip", widthDp = 274, heightDp = 366, showBackground = true, backgroundColor = 0xFF000000)
annotation class LightDevicePreviews

private val SAMPLE_BOOKS = listOf(
    Item("1", title = "The Hobbit", creator = "J.R.R. Tolkien", genre = "Fantasy", year = "2012", publisher = "Mariner Books", length = "300", code = "9780547928227", read = true, notes = "First edition was my grandmother's.", acquired = "2019", location = "Hallway", lentTo = "Sam", lentSince = 1773446400000),
    Item("2", title = "Project Hail Mary", creator = "Andy Weir", genre = "Science fiction"),
    Item("3", title = "A Room of One's Own", creator = "Virginia Woolf", genre = "Essays", read = true, location = "Hallway"),
    Item("4", title = "Piranesi", creator = "Susanna Clarke", genre = "Fantasy", owned = false),
)

private val SAMPLE_RECORDS = listOf(
    Item("5", MediaType.Vinyl, "Rumours", creator = "Fleetwood Mac", genre = "Soft rock, Pop rock", year = "1977", publisher = "Warner Bros. Records", length = "11", code = "075992731310", notes = "Gatefold, a bit worn.", location = "Living room"),
    Item("6", MediaType.Vinyl, "Kind of Blue", creator = "Miles Davis", genre = "Modal jazz, Cool jazz", year = "1959"),
    Item("7", MediaType.Vinyl, "Tusk", creator = "Fleetwood Mac", genre = "Soft rock", owned = false),
)

private val SAMPLE_ALL = SAMPLE_BOOKS + SAMPLE_RECORDS + Item("8", MediaType.CD, "OK Computer", creator = "Radiohead") +
    Item("9", MediaType.DVD, "The Matrix", creator = "Lana Wachowski, Lilly Wachowski")

@LightDevicePreviews
@Composable
private fun HomePreview() = ShelfTheme {
    HomeContent(HomeState(loaded = true, items = SAMPLE_ALL), {}, {}, {}, {})
}

@LightDevicePreviews
@Composable
private fun HomeImportedPreview() = ShelfTheme {
    HomeContent(HomeState(loaded = true, items = SAMPLE_ALL, messages = listOf("Imported discogs.csv: 12 new, 3 updated.")), {}, {}, {}, {})
}

@LightDevicePreviews
@Composable
private fun LibraryPreview() = ShelfTheme {
    LibraryContent(LibraryState(MediaType.Book, loaded = true, items = SAMPLE_BOOKS), {}, {}, {}, {}, {})
}

@LightDevicePreviews
@Composable
private fun VinylPreview() = ShelfTheme {
    LibraryContent(LibraryState(MediaType.Vinyl, loaded = true, items = SAMPLE_RECORDS), {}, {}, {}, {}, {})
}

@LightDevicePreviews
@Composable
private fun LibraryEmptyPreview() = ShelfTheme {
    LibraryContent(LibraryState(MediaType.Cassette, loaded = true), {}, {}, {}, {}, {})
}

@LightDevicePreviews
@Composable
private fun ViewPickerPreview() = ShelfTheme {
    ViewPickerContent(MediaType.Book, {}, {})
}

@LightDevicePreviews
@Composable
private fun ShelfSearchPreview() = ShelfTheme {
    ShelfSearchContent(ShelfSearchState(MediaType.Book, "tolkein", SAMPLE_BOOKS.take(1)), {}, {}, {})
}

@LightDevicePreviews
@Composable
private fun AddPreview() = ShelfTheme {
    AddContent(MediaType.Book, null, wishlist = false, {}, {}, {}, {}, {})
}

@LightDevicePreviews
@Composable
private fun AddRecordPreview() = ShelfTheme {
    AddContent(MediaType.Vinyl, null, wishlist = false, {}, {}, {}, {}, {})
}

@LightDevicePreviews
@Composable
private fun ResultsPreview() = ShelfTheme {
    ResultsContent(
        "Open Library",
        ResultsState.Ready(
            "projet hail marry",
            listOf(
                Candidate("Project Hail Mary", creator = "Andy Weir", year = "2021", genre = "Science fiction"),
                Candidate("Hail Marry", creator = "Martha Keyes", year = "2020"),
            ),
        ),
        {}, {}, {}, {},
    )
}

@LightDevicePreviews
@Composable
private fun PreviewReadyPreview() = ShelfTheme {
    PreviewContent(
        PreviewState.Ready(MediaType.Book, Candidate("The Hobbit", creator = "J.R.R. Tolkien", genre = "Fantasy", year = "2012", publisher = "Mariner Books", length = "300", code = "9780547928227")),
        wishlistFirst = false, {}, {}, {}, {},
    )
}

@LightDevicePreviews
@Composable
private fun PreviewCdPreview() = ShelfTheme {
    PreviewContent(
        PreviewState.Ready(MediaType.CD, Candidate("OK Computer", creator = "Radiohead", genre = "Alternative rock, Art rock", year = "1997", publisher = "Parlophone", length = "12", code = "724385522925")),
        wishlistFirst = false, {}, {}, {}, {},
    )
}

@LightDevicePreviews
@Composable
private fun PreviewFilmPreview() = ShelfTheme {
    PreviewContent(
        PreviewState.Ready(MediaType.DVD, Candidate("The Matrix", creator = "Lana Wachowski, Lilly Wachowski", genre = "Science fiction, Thriller", year = "1999", publisher = "Village Roadshow Pictures", length = "136", code = "883929780594")),
        wishlistFirst = false, {}, {}, {}, {},
    )
}

@LightDevicePreviews
@Composable
private fun PreviewOnShelfPreview() = ShelfTheme {
    PreviewContent(
        PreviewState.Ready(
            MediaType.BluRay,
            Candidate("The Matrix", creator = "Lana Wachowski, Lilly Wachowski", year = "1999", code = "883929780594"),
            existing = Item("1", MediaType.DVD, "The Matrix", creator = "Lana Wachowski, Lilly Wachowski"),
        ),
        wishlistFirst = false, {}, {}, {}, {},
    )
}

@LightDevicePreviews
@Composable
private fun NotFoundPreview() = ShelfTheme {
    NotFoundContent(MediaType.CD, "724385522925", {}, {})
}

@LightDevicePreviews
@Composable
private fun ItemPreview() = ShelfTheme {
    ItemContent(SAMPLE_BOOKS[0], SAMPLE_BOOKS, { _, _ -> }, confirmRemove = false, {}, {}, {}, {}, {}, {}, {}, {})
}

@LightDevicePreviews
@Composable
private fun RecordPreview() = ShelfTheme {
    ItemContent(SAMPLE_RECORDS[0], SAMPLE_RECORDS, { _, _ -> }, confirmRemove = false, {}, {}, {}, {}, {}, {}, {}, {})
}

@LightDevicePreviews
@Composable
private fun AddAnyPreview() = ShelfTheme {
    AddAnyContent(null, 0, {}, {}, {}, {}, {})
}

@LightDevicePreviews
@Composable
private fun ChooseTypePreview() = ShelfTheme {
    ChooseTypeContent(PreviewState.ChooseType("0012345678905", "Collector's Box Set Volume 2"), {}, {})
}

@LightDevicePreviews
@Composable
private fun FilmPreview() = ShelfTheme {
    ItemContent(SAMPLE_ALL.last(), SAMPLE_ALL, { _, _ -> }, confirmRemove = false, {}, {}, {}, {}, {}, {}, {}, {})
}

@LightDevicePreviews
@Composable
private fun AboutPreview() = ShelfTheme {
    AboutContent {}
}

@LightDevicePreviews
@Composable
private fun TagPreview() = ShelfTheme {
    TagContent(TagState(MediaType.Book, TagKind.Genre, "Fantasy", itemsWithTag(MediaType.Book, TagKind.Genre, "Fantasy", SAMPLE_BOOKS)), {}, {}, {})
}

@LightDevicePreviews
@Composable
private fun ArtistPreview() = ShelfTheme {
    TagContent(
        TagState(MediaType.Vinyl, TagKind.Creator, "Fleetwood Mac", itemsWithTag(MediaType.Vinyl, TagKind.Creator, "Fleetwood Mac", SAMPLE_RECORDS)),
        {}, {}, {},
    )
}

@LightDevicePreviews
@Composable
private fun StatusPickerPreview() = ShelfTheme {
    StatusPickerContent(MediaType.Book, "Piranesi", Status.Wishlist, {}, {})
}

private val SAMPLE_STACK = listOf(
    StackEntry("9780593135204", StackLookup.Found(MediaType.Book, Candidate("Project Hail Mary", creator = "Andy Weir"))),
    StackEntry("9780525559474", StackLookup.Found(MediaType.Book, Candidate("The Midnight Library", creator = "Matt Haig"))),
    StackEntry("9780547928227", StackLookup.Found(MediaType.Book, Candidate("The Hobbit"), onShelf = SAMPLE_BOOKS[0])),
    StackEntry("0602547288936"),
    StackEntry("0000000000000", StackLookup.NotFound(MediaType.CD)),
)

@LightDevicePreviews
@Composable
private fun PickPersonPreview() = ShelfTheme {
    PickContent(PickKind.Person, "", PickState(true, pickChoices(PickKind.Person, SAMPLE_ALL, listOf("Sam", "Priya"))), {}, {}, {})
}

@LightDevicePreviews
@Composable
private fun PlacesPreview() = ShelfTheme {
    PlacesContent(PlacesState(true, SAMPLE_ALL), {}, {})
}

@LightDevicePreviews
@Composable
private fun PlacePreview() = ShelfTheme {
    PlaceContent(PlaceState("Hallway", true, SAMPLE_ALL), {}, {}, {})
}

@LightDevicePreviews
@Composable
private fun StackScanPreview() = ShelfTheme {
    StackScanContent(SAMPLE_STACK, notice = null, resting = true, camera = {}, onDone = {}, onBack = {})
}

@LightDevicePreviews
@Composable
private fun StackReviewPreview() = ShelfTheme {
    StackReviewContent(groupStack(SAMPLE_STACK), {}, {}, {})
}

@LightDevicePreviews
@Composable
private fun StackFinishPreview() = ShelfTheme {
    StackFinishContent(FinishState(where = "Hallway", acquired = "2026"), groupStack(SAMPLE_STACK), {}, {}, {}, {}, {})
}
