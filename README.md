# CTT EPUB Reader


<!-- payhip-funnel -->
> **▶ Get CTT EPUB Reader ready to use:** [Buy on Payhip — instant download](https://payhip.com/b/8Cu23?utm_source=github&utm_medium=readme&utm_campaign=ctt-epub-reader) · Support: amexsimoes@gmail.com
> Prefer building from source? This repo has you covered — see the install/build docs below.
<!-- /payhip-funnel -->

A fast, offline EPUB reader for Android by SimoesCTT. Built because finding a
decent EPUB reader should not be hard.

## Features

- EPUB 2 and EPUB 3, opened straight from the file — chapters are read from
  the zip on demand, so very large books (10 million words / 25 MB+) open
  without unpacking
- Library with covers, chapter counts and reading progress
- Table of contents (EPUB 3 nav document or EPUB 2 NCX), internal links and
  fragment navigation
- Remembers your chapter and scroll position per book
- Bookmarks, search within the current chapter
- Font size, line spacing, serif/sans, light / sepia / dark themes
- Pinch and double-tap zoom (kept across chapters), even in books whose
  markup tries to forbid scaling
- Superscript verse numbers rendered in gold — Bible-style books read as intended
- Bundled sample book, works the moment you install it
- **No INTERNET permission.** No account, no ads, no tracking. Remote
  subresources inside a book are blocked and book scripts never run.

DRM-protected books (Adobe etc.) cannot be opened; the library flags them.

## Install

Download the signed APK from the GitHub releases page, or buy it on the
SimoesCTT stores (Payhip / Stripe / itch.io) to support development.

## Build

```
gradle testDebugUnitTest assembleRelease
```

Requires JDK 17 and the Android SDK (compileSdk 34, minSdk 26).

## Licence

CTT EPUB Reader Source-Available Licence 1.0 — see `LICENSE`. Individual use,
modification and redistribution are allowed with the licence included; Linux
distributions may not package or redistribute it without prior written
permission of the copyright holder.
