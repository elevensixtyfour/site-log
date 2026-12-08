const fs = require('fs');
// Builds docs/Site Log User Guide.docx. Run from SiteLog/: node tools/guide/make-guide.js
// Update this alongside every new feature. Screenshots go in tools/guide/screenshots/.
const { Document, Packer, Paragraph, TextRun, HeadingLevel, AlignmentType, LevelFormat, Footer, PageNumber, Table, TableRow, TableCell, WidthType, ShadingType, BorderStyle, ImageRun } = require('docx');
const path = require('path');
// The app version, read from the build file so the guide always names the current release.
const VERSION = /versionName = "([^"]+)"/.exec(fs.readFileSync(path.join(__dirname, '../../app/build.gradle.kts'), 'utf8'))[1];
const F = "Arial";
const p = (t, o = {}) => new Paragraph({ spacing: { after: 120 }, ...o, children: runs(t) });
function runs(t) { // **bold** support
  return t.split(/(\*\*[^*]+\*\*)/).filter(Boolean).map(s => s.startsWith('**') ? new TextRun({ text: s.slice(2, -2), bold: true, font: F }) : new TextRun({ text: s, font: F }));
}
const h1 = t => new Paragraph({ heading: HeadingLevel.HEADING_1, children: [new TextRun(t)] });
const h2 = t => new Paragraph({ heading: HeadingLevel.HEADING_2, children: [new TextRun(t)] });
const b = t => new Paragraph({ numbering: { reference: "bul", level: 0 }, spacing: { after: 60 }, children: runs(t) });
const n = (t, ref) => new Paragraph({ numbering: { reference: ref, level: 0 }, spacing: { after: 60 }, children: runs(t) });
const tip = t => new Paragraph({ spacing: { before: 120, after: 160 }, shading: { type: ShadingType.CLEAR, fill: "F2F2F2" },
  border: { left: { style: BorderStyle.SINGLE, size: 18, color: "D71921", space: 8 } }, indent: { left: 200 }, children: runs("**Tip:** " + t) });
const cell = (t, w, head) => new TableCell({ width: { size: w, type: WidthType.DXA }, margins: { top: 80, bottom: 80, left: 120, right: 120 },
  shading: head ? { type: ShadingType.CLEAR, fill: "1A1A1A" } : undefined,
  children: [new Paragraph({ children: head ? [new TextRun({ text: t, bold: true, color: "FFFFFF", font: F })] : runs(t) })] });
const table = (rows, widths) => new Table({ width: { size: widths.reduce((a, c) => a + c), type: WidthType.DXA }, columnWidths: widths,
  rows: rows.map((r, i) => new TableRow({ tableHeader: i === 0, children: r.map((t, j) => cell(t, widths[j], i === 0)) })) });
const NONE = { style: BorderStyle.NONE, size: 0, color: "FFFFFF" };
function img(name, w) {
  const buf = fs.readFileSync(path.join(__dirname, 'screenshots', name + '.png'));
  const pw = buf.readUInt32BE(16), ph = buf.readUInt32BE(20); // PNG header size
  return new ImageRun({ type: 'png', data: buf, transformation: { width: w, height: Math.round(w * ph / pw) } });
}
// A row of screenshots with captions: [[file, caption, width px]].
function figs(items) {
  const colW = Math.floor(9306 / items.length);
  return new Table({
    width: { size: colW * items.length, type: WidthType.DXA }, columnWidths: items.map(() => colW),
    borders: { top: NONE, bottom: NONE, left: NONE, right: NONE, insideHorizontal: NONE, insideVertical: NONE },
    rows: [new TableRow({ cantSplit: true, children: items.map(([n, c, w]) => new TableCell({
      width: { size: colW, type: WidthType.DXA }, borders: { top: NONE, bottom: NONE, left: NONE, right: NONE },
      children: [
        new Paragraph({ alignment: AlignmentType.CENTER, spacing: { before: 120 }, children: [img(n, w || 170)] }),
        new Paragraph({ alignment: AlignmentType.CENTER, spacing: { before: 60, after: 160 }, children: [new TextRun({ text: c, size: 18, color: "666666", font: F })] }),
      ] })) })],
  });
}
const numRefs = ["n1", "n2", "n3", "n4", "n5"];

const doc = new Document({
  creator: "Site Log", title: "Site Log user guide",
  styles: {
    default: { document: { run: { font: F, size: 22 } } },
    paragraphStyles: [
      { id: "Title", name: "Title", basedOn: "Normal", run: { font: F, size: 48, bold: true }, paragraph: { spacing: { before: 0, after: 80 }, keepNext: true } },
      { id: "Heading1", name: "Heading 1", basedOn: "Normal", next: "Normal", quickFormat: true, run: { font: F, size: 30, bold: true, color: "D71921" }, paragraph: { spacing: { before: 320, after: 120 }, keepNext: true, outlineLevel: 0 } },
      { id: "Heading2", name: "Heading 2", basedOn: "Normal", next: "Normal", quickFormat: true, run: { font: F, size: 24, bold: true }, paragraph: { spacing: { before: 200, after: 80 }, keepNext: true, outlineLevel: 1 } },
    ],
  },
  numbering: { config: [
    { reference: "bul", levels: [{ level: 0, format: LevelFormat.BULLET, text: "•", alignment: AlignmentType.LEFT, style: { paragraph: { indent: { left: 720, hanging: 360 } } } }] },
    ...numRefs.map(r => ({ reference: r, levels: [{ level: 0, format: LevelFormat.DECIMAL, text: "%1.", alignment: AlignmentType.LEFT, style: { paragraph: { indent: { left: 720, hanging: 360 } } } }] })),
  ] },
  sections: [{
    properties: { page: { size: { width: 11906, height: 16838 }, margin: { top: 1300, bottom: 1300, left: 1300, right: 1300 } } },
    footers: { default: new Footer({ children: [new Paragraph({ alignment: AlignmentType.CENTER, children: [new TextRun({ text: `Site Log user guide · version ${VERSION} · page `, size: 18, color: "777777" }), new TextRun({ children: [PageNumber.CURRENT], size: 18, color: "777777" })] })] }) },
    children: [
      new Paragraph({ style: "Title", children: [new TextRun("Site Log")] }),
      new Paragraph({ spacing: { after: 240 }, border: { bottom: { style: BorderStyle.SINGLE, size: 6, color: "D71921", space: 6 } }, children: [new TextRun({ text: `User guide for planning site visits · app version ${VERSION}`, size: 24, color: "555555", font: F })] }),
      p("Site Log keeps site-visit photos together by application reference (WL/20XX/XXXXX), turns them into a PDF report and hands that report to OneDrive. It also shows the live applications on the West Lindsey planning portal, so you can plan which sites to visit."),

      h1("1. First-time setup"),
      p("Open the cog in the top-right corner of the My sites screen and fill in:"),
      b("**Officer name (on the cover page):** printed on the front of every PDF report."),
      b("**Your name on the planning portal:** pick your name from the list. The Applications tab then always opens on your own live cases. The list fills once the Applications tab has loaded at least once, so open that tab first if it is empty."),
      b("**PDF report:** choose how many photos go on each page, and whether to add a location map page at the end."),
      b("**Record location:** tags each photo with its GPS position, which is printed under the photo in the PDF. Allow location access when Android asks."),
      p("Settings also has dark mode, update checks and a Diagnostics log. Nothing in the log is sent anywhere unless you share it."),
      figs([["settings", "Settings", 190]]),

      h1("2. Modes: Planning, Building Control, Enforcement"),
      p("At the top of Settings, **Mode** sets what the app is used for. Each mode keeps its **own list of sites and its own calendar**, so switching mode never mixes cases up."),
      table([["Mode", "How it works"],
        ["**Planning**", "WL applications and pre-apps. Applications are looked up on the planning portal, and the **Applications** tab is shown."],
        ["**Building Control**", "Type any reference (for example FP/26/00123), plus the site address and a description. Nothing comes from the portal, and there is no Applications tab."],
        ["**Planning Enforcement**", "The same as Building Control, for enforcement cases (for example ENF/26/045)."]], [2600, 6706]),
      p("", { spacing: { after: 0 } }),
      p("In Building Control and Enforcement mode the home screen shows the mode name in blue under the title. **+ Add site** asks for the reference, the **site address** (required) and a **description**. The PDF front page is headed with the mode, for example **BUILDING CONTROL · SITE VISIT PHOTOGRAPHS**."),
      figs([["settings-mode", "Choosing a mode"], ["bc-add", "Adding a Building Control case"]]),

      h1("3. The two tabs (Planning mode)"),
      table([["Tab", "What it is for"],
        ["**My sites**", "The sites you are visiting or have visited, with their photos. This is where you take photos and make reports."],
        ["**Applications**", "Every live application on the planning portal. Search, sort and pick the sites to add to a day's visits."]], [2400, 6906]),
      p("", { spacing: { after: 0 } }),
      p("Both screens have the same buttons in the title bar: the **calendar** icon opens your visit calendar and the **cog** opens Settings. A red dot on the cog means an app update is ready."),
      figs([["my-sites", "My sites"], ["applications", "Applications, with one selected"]]),

      h1("4. Planning visits from the Applications tab"),
      p("The first time you open the tab it downloads every live application and its details. This takes about 15 seconds and needs a connection. The list is kept on the phone and refreshed when it is more than 12 hours old, or when you tap the **refresh** icon."),
      h2("Finding applications"),
      b("If you have set your portal name, the list opens on **My cases**. Tap the ✕ to see everyone's, or **Back to my cases** to return."),
      b("Type in the search box to search by officer, reference, address, proposal, parish or type. Tapping an officer's name filters to their cases, and **Set as me** saves it as your name."),
      b("Open **Sort & show** to change the order (newest first is the default; you can also sort by decision due date, reference, parish or officer), and to turn fields on or off on each card: address, proposal, officer, type, received, valid, decision due, comments by, status, decision, ward and parish."),
      b("A decision due date in the past is marked **overdue**."),
      h2("Adding sites to a day's visits"),
      n("Tick the applications you want to visit (or use **Select all**).", "n1"),
      n("Tap **Today** or **Tomorrow** in the bar at the bottom.", "n1"),
      n("Each one is added to **My sites**, with its address, proposal and portal link, and appears in the calendar on that day.", "n1"),
      p("Cards carry badges showing where an application already stands: **TODAY**, **TOMORROW**, **ON MY SITES** or **VISITED ✓**."),
      h2("Opening the portal page"),
      p("Tap the reference (for example **WL/2026/01234 ›**) on any card to open that application's page on the planning portal inside the app, with plans and documents."),
      h2("Visited sites drop off the list"),
      p("Once a site has photos and its PDF has been uploaded or shared, it is hidden from the Applications list. A line under the count shows how many are hidden; tap **Show** to see them (marked **VISITED ✓**) and **Hide** to put them away again."),
      tip("A site only counts as visited after its PDF has gone. If you took photos but never uploaded the report, it stays on the list as a reminder."),

      h1("5. Adding a site by hand"),
      n("On **My sites**, tap **+ Add site**.", "n2"),
      n("Type the reference digits after WL/, for example 2026/01234.", "n2"),
      n("The app looks the reference up on the planning portal and fills in the address and proposal. If the portal can't be reached, type the address yourself.", "n2"),
      n("Tap **SAVE**, or **SAVE + NEXT** to add several in a row.", "n2"),

      h2("Pre-apps"),
      p("Pre-application advice requests (for example PRE/2026/00264) are internal, so they are not on the planning portal. To add one:"),
      b("Tap **+ Add site**, then **Pre-app** at the top of the dialog. The reference then starts PRE/."),
      b("Type the reference digits, then the **site address** (required) and a **description of the proposal**."),
      b("Tap **SAVE**."),
      p("A pre-app works like any other site: photos, notes, calendar and PDF. Its card is marked **PRE-APP**, it has no planning portal button, and the PDF front page shows it as a **Pre-application reference** with your description. Use **Edit** on the site screen to change the address or description later."),
      figs([["pre-app", "Adding a pre-app", 190]]),

      h1("6. Taking photos on site"),
      n("Open the site from **My sites** and tap **Take photos**.", "n3"),
      n("Use the shutter on the right-hand side. Tap the screen to focus and pinch to zoom, or use the lens buttons (for example 0.6×, 1×, 3×).", "n3"),
      n("The top bar has flash, grid and location status. Wait for a location reading if you want positions in the report.", "n3"),
      n("Go back when finished. Photos are saved straight away.", "n3"),
      p("On the site screen you can open any photo to add a **caption** (printed in the PDF) or delete it. **Import** adds photos already in your gallery."),
      figs([["camera", "The camera (shutter on the right)"]]),

      h1("7. Site notes"),
      p("Each site has a **Site notes** card under the portal button. Use it for anything you want on record from the visit: measurements, boundary treatment, neighbour concerns and so on."),
      n("Tap the **Site notes** card (it says **ADD**, or **EDIT** once there are notes).", "n5"),
      n("Type your notes. New lines are kept.", "n5"),
      n("Tap **SAVE**.", "n5"),
      p("The notes are printed in a box headed **SITE NOTES** on the front page of the PDF, under the application details, whether you upload it to OneDrive or share it. Long notes carry on to the next page, so nothing is cut off. You can change them at any time; the next PDF picks up the change."),
      figs([["notes-editor", "Writing notes"], ["site-notes", "Notes on the site screen"], ["pdf-cover", "The PDF front page", 200]]),
      h2("Dictate and Tidy"),
      p("On phones that support them, two buttons appear under the notes box. Both run on the phone itself, so your notes are never sent anywhere. On other phones the buttons don't appear and the notes box works as before. **Settings → On-device AI** shows what your phone supports."),
      b("**DICTATE** types what you say (UK English, Android 12 or later). The first time, allow Site Log to use the microphone. Speak your notes; each phrase is added as a sentence. Tap **STOP** when you're done."),
      b("**TIDY** fixes spelling and grammar, or rewrites the notes in clear, formal English. It uses Gemini Nano, Google's on-device AI. Pick a style, check the result, then tap **USE THIS** or **KEEP MINE**. The first run may take a few minutes while Android downloads the model."),
      p("Always read tidied notes before saving: the wording may change, and they are your record of the visit."),

      h1("8. Making and uploading the PDF"),
      n("On the site screen, tap **Upload to OneDrive**.", "n4"),
      n("The app builds the report: a cover page, the photos with captions, dates and positions, and an optional map showing where each photo was taken.", "n4"),
      n("OneDrive's upload screen opens. Choose the folder and upload.", "n4"),
      n("Back in Site Log, answer **YES, UPLOADED** when asked whether the upload worked. The site is then marked as done.", "n4"),
      p("Use **Share** instead to send the PDF by email, Teams or any other app. If OneDrive isn't installed, Android's save screen opens instead."),
      tip("If OneDrive says it can't take the file, your organisation may be blocking it. Use Share instead."),

      h1("9. The visit calendar"),
      p("Tap the calendar icon to see your visits month by month. Pick a day to see which sites were visited, tap **Add visit** to log one by hand, or **press and hold** a visit until a red ✕ appears, then tap the ✕ to take it off that day (the site and its photos are kept; tap anywhere else to cancel). **Share** sends a text list of that month's visits, which is handy for timesheets."),
      figs([["calendar", "Press and hold a visit to show the ✕", 190]]),

      h1("10. Removing a site"),
      p("Open the site and choose **Delete**. This removes the site and its photos from the phone only. PDFs already uploaded to OneDrive are not affected."),

      h1("11. Updates, About and problems"),
      b("The app checks for updates on **GitHub**, where every new version is published. Use **Check now** under Updates in Settings, then **Install**."),
      b("**About**, at the bottom of Settings, shows the version, a link to the project page on GitHub, and the credits."),
      b("If something goes wrong, open **Diagnostics** in Settings and use **Share log** to send it. The log leaves out site addresses and GPS positions."),
      figs([["about", "Updates and About in Settings", 190]]),
      b("The Applications tab and portal lookups need a connection. Photos and PDFs work offline, but the map page needs a connection when the PDF is made."),
    ],
  }],
});
Packer.toBuffer(doc).then(buf => fs.writeFileSync(process.argv[2] || require("path").join(__dirname, "../../docs/Site Log User Guide.docx"), buf));
