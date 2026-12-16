# Shelf

Shelf is a home library catalog for the Light Phone, for books, CDs, cassettes, vinyl, DVDs, Blu-rays and VHS. Scan the barcode, or search by title, album or artist, and it goes on your shelf with its author, artist or director, genre and year. Mark books read and films watched, note the year you got each one, keep a wishlist of things you don't own yet, and leave notes on each one. Keep track of who you lent what to, and where everything is kept. Scan a whole stack at once and check it over before it's added.

Your shelf stays on the phone. Shelf only goes online to look things up: books on [Open Library](https://openlibrary.org), music on [MusicBrainz](https://musicbrainz.org), films and TV on [Wikidata](https://www.wikidata.org), with [UPCitemdb](https://www.upcitemdb.com) naming barcodes those don't know. No ads, no tracking. Through Light's Tool Manager you can download each library as a CSV, or upload one to import (Goodreads and Discogs exports work too).

More on how it works: [tool/README.md](../tool/README.md)

## Getting started

- [DEVELOPING.md](../DEVELOPING.md): set up Android Studio and Light's emulator, run the tests
- [CONTRIBUTING.md](CONTRIBUTING.md): how to help
- [COLLABORATING.md](../COLLABORATING.md): branches, pull requests, forks
- [SUBMITTING.md](../SUBMITTING.md): sending a release to Light

## About this repo

This is a copy of [Light's SDK](https://github.com/lightphone/light-sdk) with Shelf added in `tool/`. We only edit `tool/`, `scripts/`, `.github/` and our own guides. Everything else is Light's and gets updated from their repo, so please leave it alone.

Our other Light Phone tools live in their own repos ([Wiki](https://github.com/zachgrosser/light-phone-tools), [House](https://github.com/zachgrosser/light-phone-house)). Light builds one tool per repo.

## License

Shelf is MIT licensed ([tool/LICENSE](../tool/LICENSE)). Light's SDK is also MIT.

Book details come from Open Library, a project of the Internet Archive. Music details come from MusicBrainz; its genres are community tags under CC BY-NC-SA 3.0. Film details come from Wikidata (CC0). Shelf isn't affiliated with any of them, or with Light.
