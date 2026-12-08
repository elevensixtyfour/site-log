package app.sitelog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class RefTest {
    @Test fun validReferences() {
        assertTrue(Ref.isValid("WL/2026/01234"))
        assertTrue(Ref.isValid("WL/2019/99999"))
        assertFalse(Ref.isValid("WL/1999/01234"))
        assertFalse(Ref.isValid("WL/2026/1234"))
        assertFalse(Ref.isValid("wl/2026/01234"))
        assertFalse(Ref.isValid("WL/2026/012345"))
    }

    @Test fun formatsTypedOrPastedInput() {
        assertEquals("WL/2026/01234", Ref.format(Ref.digits("WL/2026/01234")))
        assertEquals("WL/2026/01234", Ref.format(Ref.digits("wl 2026 01234 extra 9")))
        assertEquals("WL/2026/012", Ref.format("2026012"))
        assertEquals("WL/20", Ref.format("20"))
    }

    @Test fun explainsProblems() {
        assertNull(Ref.problem("202601234"))
        assertEquals("The year must start with 20", Ref.problem("199901234"))
        assertEquals("Enter the 5-digit number (2 more)", Ref.problem("2026012"))
    }

    @Test fun safeName() = assertEquals("WL-2026-01234", Ref.safe("WL/2026/01234"))
}

class ModelTest {
    @Test fun siteRoundTripsThroughJson() {
        val s = Site(
            "WL/2026/01234", "1 High St", "Rear extension", 5L,
            listOf(Photo("a.jpg", 10L, "Front", 51.5, -0.1, 6f), Photo("b.jpg", 11L)),
            uploadedAt = 20L, uploadedTo = "OneDrive", uploadedPhotos = 2,
        )
        val back = Site.listFromJson(Site.listToJson(listOf(s)))
        assertEquals(listOf(s), back)
        assertTrue(back[0].isDone)
        assertFalse(back[0].copy(photos = back[0].photos + Photo("c.jpg", 12L)).isDone)
    }
}

class PdfWriterTest {
    @Test fun wrapsText() {
        val lines = PdfWriter.wrap("The quick brown fox jumps over the lazy dog", 10f, 80f)
        assertTrue(lines.size > 1)
        lines.forEach { assertTrue(PdfWriter.textWidth(it, 10f) <= 80f) }
        assertEquals(listOf("one", "", "two"), PdfWriter.wrap("one\n\ntwo", 10f, 500f))
    }

    @Test fun writesValidStructure() {
        val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3, 0xFF.toByte(), 0xD9.toByte())
        val bytes = ByteArrayOutputStream().also { os ->
            val pdf = PdfWriter(os, "WL/2026/01234 (test)")
            pdf.page { text(40f, 40f, "Café – £5 (a\\b)", 12f) }
            pdf.page { image(PdfWriter.Jpeg(fakeJpeg, 4, 3), 40f, 40f, 400f, 300f) }
            pdf.finish()
        }.toByteArray()
        val text = String(bytes, Charsets.ISO_8859_1)
        assertTrue(text.startsWith("%PDF-1.4"))
        assertTrue(text.trimEnd().endsWith("%%EOF"))
        assertTrue(text.contains("/Count 2"))
        assertTrue(text.contains("(Café \u0096 £5 \\(a\\\\b\\)) Tj"))
        // Every xref entry must point at "<n> 0 obj".
        val xrefAt = Regex("startxref\n(\\d+)").find(text)!!.groupValues[1].toInt()
        val xref = text.substring(xrefAt).lines()
        val count = xref[1].split(" ")[1].toInt()
        for (n in 1 until count) {
            val offset = xref[2 + n].take(10).toInt()
            assertTrue("object $n", text.startsWith("$n 0 obj", offset))
        }
        // Stream lengths match.
        Regex("/Length (\\d+) >>\nstream\n").findAll(text).forEach { m ->
            val len = m.groupValues[1].toInt()
            val start = m.range.last + 1
            assertEquals("\nendstream", text.substring(start + len, start + len + 10))
        }
    }
}

class LensesTest {
    @Test fun labels() {
        assertEquals("0.6×", Lenses.label(0.6f))
        assertEquals("1×", Lenses.label(1f))
        assertEquals("3×", Lenses.label(2.98f))
        assertEquals("2.5×", Lenses.label(2.5f))
    }

    @Test fun logicalCameraWithUltraWideAndTele() {
        // One logical camera: zoom 0.6–20×, lenses inside at 0.6×, 1× and 3×.
        val o = Lenses.options("0", 0.6f, 20f, listOf(0.6f, 1f, 3.02f), emptyList())
        assertEquals(listOf("0.6×", "1×", "3×"), o.map { it.label })
        assertTrue(o.all { it.cameraId == "0" })
        assertEquals(3.02f, o[2].zoom, 0.001f)
    }

    @Test fun separateCameras() {
        // Main camera can't zoom out; ultra-wide and tele are their own cameras.
        val o = Lenses.options("0", 1f, 8f, emptyList(), listOf("2" to 0.55f, "3" to 2.9f, "4" to 1.02f))
        assertEquals(listOf("0.6×", "1×", "2.9×"), o.map { it.label })
        assertEquals(listOf("2", "0", "3"), o.map { it.cameraId })
        assertEquals(1f, o[0].zoom, 0.001f)
    }

    @Test fun singleLensGetsDigital2x() {
        assertEquals(listOf("1×", "2×"), Lenses.options("0", 1f, 8f, emptyList(), emptyList()).map { it.label })
        assertEquals(listOf("1×"), Lenses.options("0", 1f, 1f, emptyList(), emptyList()).map { it.label })
    }

    @Test fun noDuplicateWhenBothWaysOffered() {
        val o = Lenses.options("0", 0.6f, 10f, listOf(3f), listOf("2" to 0.6f, "3" to 3.1f))
        assertEquals(listOf("0.6×", "1×", "3×"), o.map { it.label })
        assertTrue(o.all { it.cameraId == "0" })
    }
}

class PortalTest {
    @Test fun parsesRecordsAndTidiesAddress() {
        val json = """{"records":[{"id":"151553","name":"WL/2026/01073","address":"IRIS COTTAGE\nMARKET RASEN ROAD\nSNARFORD\nMARKET RASEN\nLN8 3SW","status":"Live","proposal":"Single storey rear extension.","decision":"PENDING","total":1}],"total":1}"""
        val apps = Portal.parse(json)
        assertEquals(1, apps.size)
        assertEquals("151553", apps[0].id)
        assertEquals("WL/2026/01073", apps[0].ref)
        assertEquals("Iris Cottage, Market Rasen Road, Snarford, Market Rasen, LN8 3SW", apps[0].oneLineAddress)
        assertEquals("https://westlindsey-publicportal.statmap.co.uk/horizoNext/publicportal/planningapplications/151553", Portal.pageUrl("151553"))
        assertTrue(Portal.parse("""{"records":[],"total":0}""").isEmpty())
    }
}

class VisitsTest {
    @Test fun buildsVisitsFromPhotoDays() {
        val day1 = java.util.GregorianCalendar(2026, 10, 19, 10, 0).timeInMillis
        val day2 = java.util.GregorianCalendar(2026, 10, 20, 9, 0).timeInMillis
        val sites = listOf(
            Site("WL/2026/00001", "1 High St", photos = listOf(Photo("a", day1), Photo("b", day1 + 60_000), Photo("c", day2))),
            Site("WL/2026/00002", "2 Low Rd", photos = listOf(Photo("d", day2))),
        )
        val v = Visits.fromPhotos(sites).sortedWith(compareBy({ it.day }, { it.ref }))
        assertEquals(listOf("2026-11-19" to "WL/2026/00001", "2026-11-20" to "WL/2026/00001", "2026-11-20" to "WL/2026/00002"), v.map { it.day to it.ref })
        assertEquals(2, v[0].photos)
        val text = monthText("November 2026", v)
        assertTrue(text.contains("Thu 19 Nov"))
        assertTrue(text.contains("  WL/2026/00002 – 2 Low Rd (1 photo)"))
    }

    @Test fun visitRoundTrip() {
        val v = listOf(Visit("2026-11-20", "WL/2026/00001", "x", 0, manual = true))
        assertEquals(v, Visit.listFromJson(Visit.listToJson(v)))
    }
}

class MapMathTest {
    @Test fun labelsRuns() {
        assertEquals("1–3, 6, 8, 9", MapMath.label(listOf(9, 1, 2, 3, 6, 8)))
        assertEquals("4", MapMath.label(listOf(4)))
        assertEquals("1, 2", MapMath.label(listOf(2, 1)))
    }

    @Test fun groupsNearbyPhotos() {
        val pins = MapMath.group(listOf(Triple(1, 100.0, 100.0), Triple(2, 110.0, 105.0), Triple(3, 400.0, 300.0)), 40.0)
        assertEquals(listOf(listOf(1, 2), listOf(3)), pins.map { it.numbers })
    }

    @Test fun zoomFitsPoints() {
        // Two points ~150 m apart in Lincolnshire: street-level zoom, both inside the image.
        val pts = listOf(53.3500 to -0.5000, 53.3510 to -0.4985)
        val z = MapMath.pickZoom(pts, 1200, 900, 80)
        assertTrue(z in 16..18)
        val xs = pts.map { MapMath.worldX(it.second, z) }
        assertTrue(xs.max() - xs.min() <= 1200 - 160)
        // A single point uses the closest zoom.
        assertEquals(18, MapMath.pickZoom(listOf(53.35 to -0.5), 1200, 900, 80))
    }

    @Test fun mercatorAndTiles() {
        assertEquals(128.0, MapMath.worldX(0.0, 0), 1e-6)
        assertEquals(128.0, MapMath.worldY(0.0, 0), 1e-6)
        val t = MapMath.tiles(1000.0, 500.0, 600, 300, 4)
        assertEquals(listOf(3 to 1, 4 to 1, 5 to 1, 6 to 1, 3 to 2, 4 to 2, 5 to 2, 6 to 2, 3 to 3, 4 to 3, 5 to 3, 6 to 3), t)
    }

    @Test fun scaleBarIsRound() {
        val (m, px) = MapMath.scaleBar(0.37, 240)
        assertEquals(50, m)
        assertEquals(50 / 0.37, px, 1e-6)
        assertEquals("2 km", MapMath.scaleLabel(2000))
    }
}

class ApplicationsTest {
    private val listJson = """{"records":[{"id":"151553","name":"WL/2026/01073","initialAppRef":"EC/2026/01114","address":"IRIS COTTAGE\nSNARFORD\nLN8 3SW","status":"Live","proposal":"Rear extension.","receivedDate":"2026-11-17T12:00:00","decision":"PENDING","total":1}],"total":288}"""
    private val detailJson = """{"id":151553,"validDate":"2026-11-17T12:00:00","decisionTargetDate":"2027-01-12T12:00:00","publicResponseDeadline":"2026-12-21T12:00:00","decisionDate":null,"applicationType":{"name":"Householder Application"},"caseOfficer":{"name":"Alex Example"},"ward":"DUNHOLME AND WELTON","parish":"Snarford CP","applicantFullName":"Someone","applicantEmail":"x@example.com"}"""

    @Test fun parsesListAndDetails() {
        val (total, apps) = Applications.parseList(listJson)
        assertEquals(288, total)
        val a = Applications.withDetail(apps[0], detailJson)
        assertEquals("WL/2026/01073", a.ref)
        assertEquals("2026-11-17", a.received)
        assertEquals("2027-01-12", a.target)
        assertEquals("2026-12-21", a.comments)
        assertEquals("", a.decided)
        assertEquals("Householder Application", a.type)
        assertEquals("Alex Example", a.officer)
        assertEquals("Dunholme and Welton", a.ward)
        assertEquals("Iris Cottage, Snarford, LN8 3SW", a.oneLineAddress)
        assertTrue(a.detailed)
        // Applicant details are never kept.
        assertFalse(a.toJson().toString().contains("Someone"))
        assertEquals(a, PortalApp.fromJson(a.toJson()))
    }

    @Test fun filtersAndSorts() {
        val apps = listOf(
            PortalApp("1", "WL/2026/00003", "A", "", "Live", "", "2026-11-01", target = "2026-12-20", officer = "Alex Example", parish = "Saxilby"),
            PortalApp("2", "WL/2026/00001", "B", "", "Live", "", "2026-11-05", target = "2026-12-01", officer = "Joe Bloggs", parish = "Nettleham"),
            PortalApp("3", "WL/2026/00002", "C", "", "Live", "", "2026-11-03", target = "", officer = "Alex Example", parish = "Apley"),
        )
        assertEquals(listOf("1", "3"), Applications.filter(apps, "alex example", "").map { it.id })
        assertEquals(listOf("2"), Applications.filter(apps, null, "netTLE").map { it.id })
        assertEquals(listOf("Alex Example", "Joe Bloggs"), Applications.officers(apps))
        assertEquals(listOf("2", "1", "3"), Applications.sort(apps, AppSort.Target).map { it.id })
        assertEquals(listOf("2", "3", "1"), Applications.sort(apps, AppSort.Received).map { it.id })
        assertEquals(listOf("3", "2", "1"), Applications.sort(apps, AppSort.Parish).map { it.id })
        assertEquals("12 Jan 2027", Applications.pretty("2027-01-12"))
        val names = Applications.officers(apps)
        assertEquals("Alex Example", Applications.matchOfficer(names, "  alex   example "))
        assertNull(Applications.matchOfficer(names, "Alex"))
        assertNull(Applications.matchOfficer(names, ""))
        val sites = listOf(
            Site("WL/2026/00001", photos = listOf(Photo("a", 1L)), uploadedAt = 5L, uploadedTo = "OneDrive", uploadedPhotos = 1),
            Site("WL/2026/00002", photos = listOf(Photo("b", 1L))),
            Site("WL/2026/00003"),
        )
        assertEquals(setOf("WL/2026/00001"), Applications.visitedRefs(sites))
    }
}

class SitePdfNotesTest {
    @Test fun notesBoxCapacity() {
        // A box starting high on the page holds many lines; one near the bottom holds none.
        assertTrue(SitePdf.notesPerPage(150f) > 30)
        assertEquals(0, SitePdf.notesPerPage(780f))
        // Lower start, fewer lines.
        assertTrue(SitePdf.notesPerPage(400f) < SitePdf.notesPerPage(300f))
    }
}

class PreAppRefTest {
    @Test fun preAppReferences() {
        assertTrue(Ref.isValid("PRE/2026/00264"))
        assertTrue(Ref.isPre("PRE/2026/00264"))
        assertFalse(Ref.isPre("WL/2026/00264"))
        assertFalse(Ref.isValid("PRE/2026/0026"))
        assertFalse(Ref.isValid("XX/2026/00264"))
        assertEquals("PRE/2026/00264", Ref.format("202600264", Ref.PRE))
        assertEquals("WL/2026/00264", Ref.format("202600264"))
        assertEquals(Ref.PRE, Ref.prefix("PRE/2026/00264"))
        assertEquals("PRE-2026-00264", Ref.safe("PRE/2026/00264"))
    }
}

class WorkModeTest {
    @Test fun freeTextReferences() {
        assertEquals("FP/26/00123", Ref.tidyFree("fp/26/00123"))
        assertEquals("ENF 26 045", Ref.tidyFree("  enf   26 045"))
        assertTrue(Ref.isValidFree("FP/26/00123"))
        assertTrue(Ref.isValidFree("ENF/26/045"))
        assertFalse(Ref.isValidFree(""))
        assertFalse(Ref.isValidFree("A"))
        assertFalse(Ref.isValidFree("BAD*REF"))
        assertEquals("FP-26-00123", Ref.safe("FP/26/00123"))
        assertEquals("Enter the reference", Ref.problemFree(" "))
    }

    @Test fun modeRoundTripsAndDefaults() {
        val s = Site("FP/26/00123", "1 Main St", mode = WorkMode.BUILDING_CONTROL, proposal = "Loft conversion")
        val back = Site.fromJson(s.toJson())
        assertEquals(WorkMode.BUILDING_CONTROL, back.mode)
        assertTrue(back.manual)
        // Sites saved before modes existed are Planning.
        assertEquals(WorkMode.PLANNING, Site.fromJson(org.json.JSONObject("{\"ref\":\"WL/2026/01234\"}")).mode)
        assertFalse(Site("WL/2026/01234").manual)
        assertTrue(Site("PRE/2026/00264").manual)
        assertEquals(WorkMode.ENFORCEMENT, Visit.fromJson(Visit("2026-12-02", "ENF/26/045", mode = WorkMode.ENFORCEMENT).toJson()).mode)
        assertEquals(WorkMode.PLANNING, WorkMode.of(null))
    }

    @Test fun versionsCompare() {
        assertTrue(Updater.compareVersions("0.9", "0.8") > 0)
        assertTrue(Updater.compareVersions("0.10", "0.9") > 0)
        assertEquals(0, Updater.compareVersions("0.9", "0.9.0"))
    }
}

class UpdaterParseTest {
    // Trimmed from GitHub's real /releases/latest reply for v0.9.
    private val ghLatest = """{"tag_name":"v0.9","name":"Site Log 0.9","draft":false,"prerelease":false,"body":"Notes",
        "assets":[{"name":"SiteLog-v0.9.apk","size":9175897,
        "browser_download_url":"https://github.com/elevensixtyfour/site-log/releases/download/v0.9/SiteLog-v0.9.apk",
        "digest":"sha256:a034a754d2957aa13872b2c36df0f4c4c2aade81d2095590227a9c4f52ea6a08"}]}"""

    @Test fun readsGithubLatest() {
        val r = Updater.parseReleases("GitHub", ghLatest)
        assertEquals("0.9", r.version)
        assertEquals("GitHub", r.source)
        assertEquals("a034a754d2957aa13872b2c36df0f4c4c2aade81d2095590227a9c4f52ea6a08", r.sha256)
        assertTrue(r.apkUrl.endsWith("SiteLog-v0.9.apk"))
    }

    @Test fun readsReleaseList() {
        val list = """[{"tag_name":"v0.8","assets":[{"name":"SiteLog-v0.8.apk","size":1,"browser_download_url":"u8"}]},
            {"tag_name":"v0.9","assets":[{"name":"SiteLog-v0.9.apk","size":2,"browser_download_url":"u9"}]},
            {"tag_name":"v1.0","draft":true,"assets":[{"name":"SiteLog-v1.0.apk","size":3,"browser_download_url":"u10"}]}]"""
        val r = Updater.parseReleases("GitHub", list)
        assertEquals("0.9", r.version)
        assertEquals("u9", r.apkUrl)
        assertNull(r.sha256)
    }
}

class NoteAssistTest {
    @Test fun shortLinesStayWhole() {
        assertEquals(listOf("Rear extension, 3 m deep."), NoteAssist.splitLong("Rear extension, 3 m deep.", 600))
    }

    @Test fun longLineSplitsAtSentences() {
        val line = "First sentence here. Second one is a bit longer. Third."
        val parts = NoteAssist.splitLong(line, 30)
        assertEquals(listOf("First sentence here.", "Second one is a bit longer.", "Third."), parts)
        parts.forEach { assert(it.length <= 30) }
    }

    @Test fun veryLongSentenceSplitsAtWords() {
        val line = (1..40).joinToString(" ") { "word$it" }
        val parts = NoteAssist.splitLong(line, 50)
        assert(parts.size > 1)
        parts.forEach { assert(it.length <= 50) { it } }
        assertEquals(line, parts.joinToString(" "))
    }

    @Test fun mapChunksKeepsLinesAndBlankLines() = kotlinx.coroutines.runBlocking {
        val out = NoteAssist.mapChunks("one\n\ntwo", 600) { it.uppercase() }
        assertEquals("ONE\n\nTWO", out)
    }

    @Test fun dictatedPhrasesBecomeSentences() {
        assertEquals("Hedge approx 2 m", NoteAssist.appendDictated("", "hedge approx 2 m"))
        assertEquals("Hedge. Neighbour present", NoteAssist.appendDictated("Hedge", "neighbour present"))
        assertEquals("Hedge. Neighbour present", NoteAssist.appendDictated("Hedge.", "neighbour present"))
        assertEquals("Hedge\nNeighbour", NoteAssist.appendDictated("Hedge\n", "neighbour"))
        assertEquals("Hedge", NoteAssist.appendDictated("Hedge", "  "))
    }
}
