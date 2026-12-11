# Shelf

A home library catalog for the Light Phone III (and later the Light Flip).

## Using it

- **Add a book** with +: scan the ISBN barcode on the back, search by title or author, type the ISBN, or enter it yourself. Search copes with typos ("projet hail marry" finds Project Hail Mary). You see the details, genre included, before choosing **Add to shelf** or **Add to wishlist**.
- **Browse** with the title at the top (or the list icon): Shelf, Unread, Read or Wishlist.
- **Search your shelf** with the magnifying glass. It looks at titles, authors, genres, ISBNs and notes, and also copes with typos.
- **A book's screen** has Read and On wishlist switches, notes, and every detail, each editable by tapping it. Under **More like this**, the author and each genre open a list of every book that shares it, with each one's status. Tap a status there to change it without opening the book.
- **Tool Manager** (Settings → Export and import): the Library folder holds `shelf.csv`, and CSVs uploaded to the Import folder are merged in next time Shelf opens.

## Where things are

| File | What it does |
|---|---|
| `Models.kt` | `Book`, the views (Shelf, Unread, Read, Wishlist), statuses, and splitting authors and genres into tags |
| `Isbn.kt` | Checks ISBN-10 and ISBN-13, turns ISBN-10 into 13, and tells book barcodes (978, 979) from other EAN-13s |
| `Genres.kt` | Picks one or two genres out of Open Library's subjects, which mix genres with characters, places and library notes |
| `Fuzzy.kt` | Typo-tolerant matching, for searching the shelf and ranking Open Library results |
| `OpenLibraryApi.kt` | The two Open Library requests, and parsing their answers |
| `Csv.kt` | Writing `shelf.csv`, and reading and merging uploaded CSVs |
| `ShelfStore.kt` | The shelf, saved as one JSON file in the tool's private storage |
| `LibraryFiles.kt`, `ShelfEntryPoint.kt` | The Tool Manager folders |
| `*Screen.kt` | The screens. `ShelfPreviews.kt` shows each one at both screen sizes |

## Requests

Shelf only talks to Open Library (openlibrary.org, no key), with a User-Agent of `LightPhoneShelf/<version> (github.com/zachgrosser/light-phone-shelf)` as they ask.

- `GET /api/books?bibkeys=ISBN:<isbn>&jscmd=data&format=json` for a scanned or typed ISBN. If that edition has no subjects, `GET /search.json?q=isbn:<isbn>&fields=subject` gets the work's.
- `GET /search.json?q=<words>` and, at the same time, `GET /search.json?q=title:(<word>~ OR …)` for search. Open Library only matches typos with `~` on titles, so Shelf sends both, merges them and ranks the results itself.

On 429, Shelf says Open Library is busy and doesn't retry. Google Books was tried and left out: without an API key every app shares one daily quota, which was used up when tested, and an open-source tool can't ship a key.

## shelf.csv

```
id,title,subtitle,author,genre,year,publisher,pages,isbn,read,wishlist,notes,added
```

`read` and `wishlist` are `yes` or `no`, and `added` is a date (`2026-12-11`). It's rewritten after every change.

An import needs a **Title** column; the rest are optional, and common names from other apps work too (ISBN13, Exclusive Shelf, Private Notes, Date Added and so on; see `Csv.kt`). Each row updates the book with the same `id`, then the same ISBN, then the same title and author; otherwise it's a new book. Only columns that are in the file change, and an import never removes books. A file without a Title column is renamed `… (not imported).csv` and left in Import.

## Data

The shelf is `files/shelf.json` in the tool's private storage. If it can't be read, it's renamed `shelf-unreadable-<time>.json` rather than overwritten. The Tool Manager folders are `files/shared/library` (read only, and backed up if the user turns Shelf on in Settings → Backups → Sources) and `files/shared/import`.
