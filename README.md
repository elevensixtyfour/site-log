<p align="center"><img src="tools/icon-preview.svg" width="96" alt="Site Log icon"></p>

# Site Log

An Android app for council officers to photograph site visits, keep notes, and produce a PDF report for each case. Built for West Lindsey District Council's planning work, with modes for Building Control and Planning Enforcement.

**Current version: 0.9.2**. See [CHANGELOG.md](CHANGELOG.md) for what changed in each release.

📖 **[User guide (PDF)](docs/Site%20Log%20User%20Guide.pdf)**: how to set up and use the app, with screenshots. It is updated with every release. Also available as a [Word document](docs/Site%20Log%20User%20Guide.docx).

## What it does

- **Sites by reference.** Planning applications (`WL/2026/01234`) and pre-apps (`PRE/2026/00264`). Building Control and Enforcement cases take any reference you type.
- **Camera built for site work.** The shutter sits on the right-hand side. There are lens buttons (ultra-wide and telephoto where the phone has them), exposure, a grid, and GPS tagging. You can also import photos from the gallery.
- **PDF report.** The front page shows the reference, address, proposal or description, visit dates, officer and a boxed **Site notes** panel. The photos follow with captions, times and positions. An optional OpenStreetMap page at the end shows where each photo was taken.
- **Upload or share.** The PDF goes to the OneDrive app's Upload screen, or to any app through Share.
- **Visit calendar.** Visits are logged from photo dates, or added by hand. Press and hold a visit to remove it. A month can be shared as text.
- **Applications tab (Planning).** Lists every live application on West Lindsey's public planning portal. You can filter by case officer, search, sort, and show or hide fields. Selected applications can be added to today's or tomorrow's visits. Sites already visited and uploaded drop off the list.
- **Modes.** Settings → Mode switches between **Planning**, **Building Control** and **Planning Enforcement**. Each mode keeps its own sites and visits. Only Planning uses the portal; the other two have the reference, address and description typed in.

## Privacy

- Sites, photos, notes and GPS positions stay in the app's private storage on the phone. They only leave it when you upload or share a PDF.
- The app reads West Lindsey's **public** planning portal. It never stores or logs the applicant or agent details the portal returns.
- The diagnostics log, in Settings, leaves out addresses and GPS positions. It is only sent if you share it.
- The app has no accounts, analytics or tracking.

## Installing and updating

Download `SiteLog-v<version>.apk` from [Releases](https://github.com/elevensixtyfour/site-log/releases) and install it. Android will ask you to allow installs from your browser or file manager.

The app checks for updates on its own, in Settings → Updates. It checks GitHub Releases, and also the developer's private release server when the phone can reach it, then offers the newest version. Downloads from GitHub are checked against the release's SHA-256 checksum. Android installs an update only if it is signed with the same Site Log key as the installed app.

Requires Android 8.0 or later.

## Building

You need JDK 17 and the Android SDK (build-tools 36).

```bash
export JAVA_HOME=/path/to/jdk-17
./gradlew :app:testDebugUnitTest   # unit tests
./gradlew assembleDebug            # a debug build signed with your own debug key
```

`./gradlew exportApk` builds the signed release APK into `releases/`. It needs the private Site Log signing key, which is not in this repository. Builds you make yourself are signed with your own key, so they can't update an installed official copy, and the reverse is also true.

### Layout

| Path | What's there |
|---|---|
| `app/src/main/java/app/sitelog/` | The app (Kotlin, Jetpack Compose). `Model.kt`: sites, references, modes and visits. `Camera.kt`, `SitePdf.kt` + `PdfWriter.kt` (the PDF), `Portal.kt` + `Applications.kt` (planning portal), `Updater.kt` |
| `app/src/test/` | JVM unit tests |
| `tools/make-icon.py` | Generates the launcher icon |
| `tools/guide/make-guide.js`, `make-pdf.sh` | Build the user guide (Word, then PDF) |
| `scripts/publish-release.sh` | Publishes a build to the developer's private release server |

## Credits

Developed by **Josh Turner** · [github.com/elevensixtyfour](https://github.com/elevensixtyfour)

Map data © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors. Fonts: Doto and Space Mono (SIL Open Font License). Planning data from West Lindsey District Council's public planning portal. This is an independent project, not an official council product.
