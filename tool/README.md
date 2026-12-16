# Shelf

A home library catalog for the Light Phone III (and later the Light Flip): books, CDs, cassettes, vinyl, DVDs, Blu-rays and VHS.

## Using it

- **Libraries.** Shelf opens on Books, CDs, Cassettes, Vinyl, DVDs, Blu-rays and VHS, with how many of each you have. They all work the same way: books are read or unread, films watched or unwatched, and music is just in your library or on your wishlist.
- **Add** with + on the home screen: scan or type a barcode and Shelf works out which library it goes in (asking if it can't tell), or pick a library to search. A library's own + also has:
  scan the barcode, search (title or author for books, album or artist for music, title for films), type the barcode or ISBN, or enter it yourself. Search copes with typos ("rumors fleetwod mac" finds Rumours). You see the details, genre included, before choosing **Add to shelf** or **Add to wishlist**. If it's already there, Shelf says so first: in this library (with the year you got it), on the wishlist (with **Got it: move to shelf**), or the same album or film in another format. You can still add another copy. Titles you type yourself are checked too.
- **Scan a stack**, under + on the home screen, is for a pile at once. The camera reopens after each barcode (three dots while it does) and Shelf looks them up behind it, one at a time. **Done** opens the stack sorted into New, Already have, Not found and Left out; tap one to leave it out or put it back, or a not-found one to add it yourself. **Next** gives the whole stack one place and year before adding it to the shelf or wishlist. A stack you leave keeps until it's added or discarded, while Shelf stays open.
- **Browse** with the title at the top (or the list icon), which opens **Which books** (records, DVDs…): everything you own, the wishlist, **Lent out** (longest loans first), and Unread and Read for books, Unwatched and Watched for films. Each opens on top of that list, so Back returns to it.
- **Search a library** with the magnifying glass. It looks at titles, authors, artists or directors, genres, barcodes and notes, and also copes with typos.
- **An item's screen** has the wishlist switch (and Read or Watched), notes, and every detail, each editable by tapping it. **Acquired** is the year it joined your library: the year you added it, or took it off the wishlist, until you change it. Under **More like this**, the author, artist or directors and each genre open a list of everything in that library that shares it, with each one's status. Tap a status there to change it without opening the item.
- **Lending.** On an item you own, **Lent to** picks someone you've lent to before or types a new name, and Shelf notes the month. **Got it back** clears it.
- **Places.** **Where** on an item picks or types a place (a room, a shelf, a box). **Places** on the home screen lists them with what's in each, plus what has no place yet. Renaming a place moves everything in it.
- **About Shelf**, at the bottom of the home screen, explains export, import and privacy. In Light's **Tool Manager**, the Library folder has a CSV per library, and CSVs uploaded to the Import folder are merged in next time Shelf opens.

## Where things are

| File | What it does |
|---|---|
| `Models.kt` | `MediaType` and its wording, `Item`, the views, statuses, and splitting creators and genres into tags |
| `Codes.kt` | Checks ISBN-10 and ISBN-13 (turning 10 into 13), and UPC/EAN barcodes for music |
| `Genres.kt` | Picks one or two genres out of Open Library's subjects (which mix genres with characters, places and library notes) and Wikidata's long film genre lists |
| `Fuzzy.kt` | Typo-tolerant matching, for searching a library and ranking catalog results |
| `Catalog.kt` | What a catalog does, the HTTP client and error messages they share |
| `OpenLibraryApi.kt`, `MusicBrainzApi.kt`, `WikidataApi.kt` | The three catalogs, and parsing their answers |
| `UpcItemDb.kt` | A shop's name for a barcode, when the catalog doesn't know it |
| `Sorting.kt` | Which library a barcode scanned from the home screen goes in |
| `Stack.kt` | Scanning a stack: the scans, the lookup queue and the review's groups |
| `Csv.kt` | Writing each library's CSV, and reading and merging uploaded ones |
| `ShelfStore.kt` | Everything, saved as one JSON file in the tool's private storage |
| `LibraryFiles.kt`, `ShelfEntryPoint.kt` | The Tool Manager folders |
| `*Screen.kt` | The screens, starting at `HomeScreen.kt`. `ShelfPreviews.kt` shows them at both screen sizes |

Music and films reuse the book fields: the artist or director is the creator, the label or studio the publisher, tracks or minutes the length, and the barcode the code. `MediaType` says what to call each one.

## Requests

Shelf talks only to Open Library, MusicBrainz, Wikidata and UPCitemdb, none of which needs a key. The User-Agent is `LightPhoneShelf/<version> ( https://github.com/zachgrosser/light-phone-shelf )`, as they ask.

**Open Library (books)**

- `GET /api/books?bibkeys=ISBN:<isbn>&jscmd=data&format=json` for a scanned or typed ISBN. If that edition has no subjects, `GET /search.json?q=isbn:<isbn>&fields=subject` gets the work's.
- `GET /search.json?q=<words>` and, at the same time, `GET /search.json?q=title:(<word>~ OR …)` for search. Open Library only matches typos with `~` on titles, so Shelf sends both, merges them and ranks the results itself.
- On 429, Shelf says Open Library is busy and doesn't retry.

**MusicBrainz (CDs, cassettes, vinyl)**

- `GET /ws/2/release?query=barcode:(<code> OR <code with or without a leading 0>)` for a barcode, preferring the pressing in the library's format.
- MusicBrainz is missing many barcodes, records especially. Then Shelf asks UPCitemdb (below) for the shop's title ("Toadies - Rubberneck - Vinyl"), takes the artist and album out of it, and searches for those, in the library's format and then any. If that finds nothing, the shop's artist and album are kept to start from.
- `GET /ws/2/release?query=(release:<word> OR artist:<word> OR release:<word>~ OR artist:<word>~) AND … AND format:*CD` for search. Every word has to match the album or artist, with typos allowed from four letters. Results are pressings, so Shelf shows each album once.
- `GET /ws/2/release-group/<id>?inc=genres` once you pick one, for its two most voted genres.
- At most one request a second. MusicBrainz often answers 503 when it's busy, so Shelf tries up to three times, waiting 1, 3 and 5 seconds, then says it's busy.

**Wikidata (DVDs, Blu-rays, VHS)**

- `GET /w/api.php?action=query&list=search&srsearch=<words> <filter>` twice at once, plain and with `~` on words from four letters. The filter keeps things with a director (P57) or TV series, and drops video games, film series and franchises.
- `action=wbgetentities&props=labels|descriptions` for the results, shown with their Wikidata description ("1999 American science fiction action thriller film"). Full records are large, so they're only fetched for the one you pick: `wbgetentities&props=labels|claims` for director, genre, studio, release date and duration, then the names of those in one more call.
- Wikidata describes films, not discs, so a scanned barcode goes to UPCitemdb first. Its title ("Warner Brothers The Matrix (DVD)") is cleaned up and searched for, dropping up to three words from the front until Wikidata finds it.

**UPCitemdb (barcodes the catalogs don't know)**

- `GET https://api.upcitemdb.com/prod/trial/lookup?upc=<code>`, the free plan: no key, about 100 lookups a day per internet connection. Answers are kept until Shelf closes, so sorting a scan and then looking it up asks once. On 429 Shelf says the day's lookups are used up and suggests searching by title.
- Its category field isn't reliable (a record filed under "Electronics > Video"), so only the title is used.

**Sorting a barcode from the home screen** (`Sorting.kt`): ISBNs (978/979) are books. Otherwise MusicBrainz's barcode lookup gives music its format. Otherwise UPCitemdb's title usually says Vinyl, LP, CD, DVD, Blu-ray or VHS. Failing all that, Shelf asks which library.

MusicBrainz's core data is CC0, as is Wikidata's. Genres come from its community tags, which are CC BY-NC-SA 3.0, so About credits them. Google Books was tried and left out: without an API key every app shares one daily quota, which was used up when tested, and an open-source tool can't ship a key.

## The CSVs

```
books.csv     id,type,title,subtitle,author,genre,year,publisher,pages,isbn,read,wishlist,notes,acquired,location,lent to,lent since
cds.csv       id,type,title,artist,genre,year,label,tracks,barcode,wishlist,notes,acquired,location,lent to,lent since
cassettes.csv (same as cds.csv)
vinyl.csv     (same as cds.csv)
dvds.csv      id,type,title,director,genre,year,studio,minutes,barcode,watched,wishlist,notes,acquired,location,lent to,lent since
blu-rays.csv  (same as dvds.csv)
vhs.csv       (same as dvds.csv)
```

`read`, `watched` and `wishlist` are `yes` or `no`, and `acquired` is a year (empty for the wishlist). `lent since` is a date (`2026-03-14`, or just `2026-03`); leave `lent to` empty for things at home. Imports take the year from an `added` or Goodreads `Date Added` column too. A file other than books.csv only appears once that library has something in it, and every file is rewritten after each change.

An import needs a **Title** column; the rest are optional, and common names from other apps work too (Goodreads' ISBN13, Exclusive Shelf and Private Notes; Discogs' Artist, Label, Format, Released and Collection Notes; see `Csv.kt`). Each row goes to the library its Type or Format column names (CD, Cassette or Tape, Vinyl or LP, DVD, Blu-ray, VHS), or else the one the file name suggests (`cds.csv`, `My records.csv`), or else Books. It then updates the item in that library with the same `id`, the same code, or the same title and creator; otherwise it's new. Only columns that are in the file change, and an import never removes anything. A file without a Title column is renamed `… (not imported).csv` and left in Import.

## Data

Everything is in `files/shelf.json` in the tool's private storage, each item with its `type`. If the file can't be read, it's renamed `shelf-unreadable-<time>.json` rather than overwritten. The Tool Manager folders are `files/shared/library` (read only, and backed up if the user turns Shelf on in Settings → Backups → Sources) and `files/shared/import`.
