# Changelog

Each release is tagged `v<version>` on GitHub, with `SiteLog-v<version>.apk` attached.

## 0.10 — 8 Dec 2026
- **Tidy** in Site notes fixes spelling and grammar, or rewrites notes clearly. Uses Gemini Nano on the phone; shown only on phones that support it.
- **Dictate** in Site notes types what you say, using the phone's own speech recognition (UK English, Android 12+).
- Settings → On-device AI shows what this phone supports, with the one-time model download.
- Notes never leave the phone: no cloud AI or cloud speech is used.

## 0.9.4 — 2 Dec 2026
- Adding a site by hand: removed the explainer text under the description box.

## 0.9.3 — 2 Dec 2026
- Updates now come only from GitHub Releases. The app no longer contacts any other server.

## 0.9.2 — 2 Dec 2026
- Fixed a crash when the shutter was tapped before the camera had finished starting.

## 0.9.1 — 2 Dec 2026
- Update checks read GitHub's latest release directly, so new releases are found straight away.

## 0.9 — 2 Dec 2026
- **Modes** (Settings → Mode): Planning, Building Control and Planning Enforcement. Each keeps its own sites and visits. Building Control and Enforcement take free-text references with the address and description typed in, never use the planning portal, and have no Applications tab. Their PDFs are headed with the mode's name.
- **Updates from GitHub.** Downloads are checked against their SHA-256 checksum. (Until 0.9.3 the app also checked the developer's own release server.)
- **About** section in Settings, with the project page and credits.
- **Security:** release builds are no longer debuggable. They're signed with a dedicated Site Log key that is rotated from the old key, so existing installs (Android 9+) update without reinstalling.

## 0.8 — 2 Dec 2026
- Pre-apps (`PRE/2026/00264`): the address and description are typed in, with no portal lookup. The PDF shows a "Pre-application reference".

## 0.7.1 — 26 Nov 2026
- References on My sites stay on one line at any text size.
- Calendar: press and hold a visit, then tap the ✕ to remove it from that day.

## 0.7 — 26 Nov 2026
- A Site notes card on each site. The notes are printed in a boxed panel on the PDF front page, and long notes carry on to the next page.

## 0.6.3
- Sites visited with their PDF uploaded drop off the Applications list. Show/Hide reveals them, marked VISITED ✓.

## 0.6.2
- Visits gets a calendar icon. Screen titles shrink to fit.

## 0.6.1
- Cog and refresh icons in the title bars. Applications sort newest first.

## 0.6
- Applications tab: live applications from the planning portal, filtered by case officer ("your name" in Settings). Sort, show or hide fields, and add to today's or tomorrow's visits.

## 0.5
- A location map page at the end of the PDF (OpenStreetMap, numbered in the order taken).

## 0.4
- Visit history and calendar. The planning portal page opens in the app, and the address and proposal are looked up when adding a site.

## 0.3
- Camera rebuilt: controls beside the picture, lens buttons, exposure, grid and focus ring.

## 0.2
- The shutter moves to a right-hand rail. "Upload to OneDrive" uses the OneDrive app's Upload screen.

## 0.1
- First version: site list, in-app camera, gallery import, captions, PDF report, save or share.
