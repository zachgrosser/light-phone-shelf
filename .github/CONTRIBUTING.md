# Contributing

Thanks for wanting to help with Shelf. Bug reports, testing with real books, records and films, and code are all welcome.

(The `CONTRIBUTING.md` and `CODE_OF_CONDUCT.md` at the root of the repo are Light's, for their SDK. This one is for Shelf.)

## Where to start

- Found a bug? [Open an issue](https://github.com/zachgrosser/light-phone-shelf/issues/new/choose). If something looks wrong, its barcode or ISBN helps.
- Want to code? Issues labelled [good first issue](https://github.com/zachgrosser/light-phone-shelf/labels/good%20first%20issue) are small. Leave a comment so we know you're on it.
- Have an idea? Open an issue first. Shelf is meant to stay small, so it's worth talking it through before building.

## Making a change

1. Fork the repo and make a branch.
2. Set up your machine with [DEVELOPING.md](../DEVELOPING.md).
3. Run the tests and check your screens in `ShelfPreviews.kt`:
   ```bash
   ./gradlew :tool:testDebugUnitTest -DlightSdk.toolOnly=true
   ```
4. Open a pull request. We'll review it and the checks will run.

## Things to keep in mind

- Only change `tool/` and our own docs. The rest is Light's SDK.
- Use `editText()` for text entry, so Shelf gets Light's system keyboard. See [DEVELOPING.md](../DEVELOPING.md#lights-rules).
- The shelf stays on the phone. Only barcodes and search words go to the catalogs (Open Library, MusicBrainz, Wikidata, UPCitemdb). No analytics.
- Keep the CSVs readable by spreadsheet apps, and imports additive: they never delete anything.

## AI tools

Fine to use, but you're responsible for what you submit. Make sure you understand your changes and can explain them, and please write issues and PR descriptions yourself.

By contributing you agree your work is MIT licensed, like the rest of Shelf.
