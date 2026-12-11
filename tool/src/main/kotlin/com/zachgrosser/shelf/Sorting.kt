package com.zachgrosser.shelf

// A barcode scanned from the home screen, and the library it goes in. [type] is null when
// nothing says; [product] is then the shop's name for it, if there is one.
data class Sorted(val type: MediaType?, val candidate: Candidate?, val product: String? = null)

object BarcodeSorter {

    // ISBNs are books. MusicBrainz knows most music barcodes and their format. Otherwise a
    // shop's title usually says "DVD", "Vinyl", "Blu-ray" and so on.
    suspend fun sort(code: String): Result<Sorted> = catalogCall {
        if (Barcode.isIsbn(code)) {
            return@catalogCall Sorted(MediaType.Book, OpenLibraryApi().byCode(code).getOrThrow())
        }
        val release = MusicBrainzApi(MediaType.CD).release(code)
        release?.second?.let { type ->
            return@catalogCall Sorted(type, MusicBrainzApi(type).complete(release.first.copy(code = code)))
        }
        val product = UpcItemDb.title(code) ?: return@catalogCall Sorted(null, null)
        when (val type = MediaType.parse(product)) {
            null, MediaType.Book -> Sorted(null, null, product)
            MediaType.CD, MediaType.Cassette, MediaType.Vinyl -> Sorted(type, MusicBrainzApi(type).fromProduct(code, product))
            else -> Sorted(type, Catalog.of(type).byCode(code).getOrThrow())
        }
    }
}
