# Submitting to Light

Light builds tools from a public GitHub repo and reviews them before they go in the Tool Library. Their steps are in [README.md](README.md#submitting-your-tool). This is our checklist.

## Before submitting

- [ ] Everything is merged into `main` and the Tool check is green
- [ ] Light's latest SDK is merged in ([DEVELOPING.md](DEVELOPING.md#updating-lights-sdk))
- [ ] It builds against the SDK version Light's server uses ([DEVELOPING.md](DEVELOPING.md#lights-rules))
- [ ] Tried the release APK on a phone: scanning a few real books, CDs, cassettes, records, DVDs, Blu-rays and VHS tapes, a book's ISBN in a music library and the other way round, search with a typo, typing a code, one the catalog doesn't know, adding by hand, read and wishlist, notes, author, artist, director and genre lists, remove, offline
- [ ] Tool Manager: each library's CSV downloads, and an uploaded CSV (ours, Goodreads, Discogs) imports into the right library
- [ ] Checked both screen sizes
- [ ] Raised `versionCode` in `tool/lighttool.toml` and updated `versionName`
- [ ] `id` is `com.zachgrosser.shelf` and `serverPackage` is `com.lightos`
- [ ] About still describes what Shelf sends and stores
- [ ] Fits Light's [Tool Guidelines](TOOL_GUIDELINES.md)

## On Light's dashboard

1. At [dashboard.thelightphone.com](https://dashboard.thelightphone.com), turn on developer mode under Settings → Account → Developer Account.
2. Manage Custom Tools → Submit New Tool, with `https://github.com/zachgrosser/light-phone-shelf`.
3. Add a screenshot or two from the emulator.
4. Submit a build with a tag made on `main`:
   ```bash
   git tag shelf-v0.1.0 && git push origin shelf-v0.1.0
   ```
5. If the build fails, the dashboard shows why. Once it works, Light reviews it and emails feedback. Questions go to tools@thelightphone.com.

## Listing text

> Shelf: a catalog of the books, CDs, cassettes, vinyl, DVDs, Blu-rays and VHS you own, and the ones you want. Scan a barcode or search by title or artist, and Shelf fills in the details and genre from Open Library, MusicBrainz and Wikidata. Mark books read, keep a wishlist, and note who borrowed what. Download or import each library as a CSV through the Tool Manager. Your shelf stays on your phone. No ads or tracking.
