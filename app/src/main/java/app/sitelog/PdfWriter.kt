package app.sitelog

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * A small PDF writer that embeds JPEGs as they are (DCTDecode), so a report of 30 photos stays a
 * few MB instead of the tens of MB Android's PdfDocument makes. Text uses the built-in Helvetica
 * fonts (WinAnsi). Pages are written as they are added, so only one page's images are in memory.
 * Plain JVM code: unit-tested without a device.
 */
class PdfWriter(out: OutputStream, title: String) {
    companion object {
        const val A4_W = 595.28f
        const val A4_H = 841.89f

        // Helvetica advance widths (1/1000 em) for codes 32..126, from the standard AFM.
        private val HELV = intArrayOf(
            278, 278, 355, 556, 556, 889, 667, 191, 333, 333, 389, 584, 278, 333, 278, 278,
            556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 278, 278, 584, 584, 584, 556,
            1015, 667, 667, 722, 722, 667, 611, 778, 722, 278, 500, 667, 556, 833, 722, 778,
            667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 278, 278, 278, 469, 556,
            333, 556, 556, 500, 556, 556, 278, 556, 556, 222, 222, 500, 222, 833, 556, 556,
            556, 556, 333, 500, 278, 556, 500, 722, 500, 500, 500, 334, 260, 334, 584,
        )
        private val HELV_BOLD = intArrayOf(
            278, 333, 474, 556, 556, 889, 722, 238, 333, 333, 389, 584, 278, 333, 278, 278,
            556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 333, 333, 584, 584, 584, 611,
            975, 722, 722, 722, 722, 667, 611, 778, 722, 278, 556, 722, 611, 833, 722, 778,
            667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 333, 278, 333, 584, 556,
            333, 556, 611, 556, 611, 556, 333, 611, 611, 278, 278, 556, 278, 889, 611, 611,
            611, 611, 389, 556, 333, 611, 556, 778, 556, 556, 500, 389, 280, 389, 584,
        )

        /** Maps a character to its WinAnsi byte; anything without one becomes '?'. */
        fun winAnsi(c: Char): Int = when (c) {
            '€' -> 0x80; '…' -> 0x85; '‘' -> 0x91; '’' -> 0x92; '“' -> 0x93; '”' -> 0x94
            '•' -> 0x95; '–' -> 0x96; '—' -> 0x97
            '\n', '\r', '\t' -> 0x20
            else -> if (c.code in 32..126 || c.code in 0xA0..0xFF) c.code else '?'.code
        }

        fun textWidth(text: String, size: Float, bold: Boolean = false): Float {
            val table = if (bold) HELV_BOLD else HELV
            var w = 0
            for (ch in text) {
                val b = winAnsi(ch)
                w += if (b in 32..126) table[b - 32] else 556
            }
            return w * size / 1000f
        }

        /** Greedy word wrap to [width] points; long words are broken. */
        fun wrap(text: String, size: Float, width: Float, bold: Boolean = false): List<String> {
            val lines = mutableListOf<String>()
            for (para in text.split('\n')) {
                var line = ""
                for (word in para.split(' ').filter { it.isNotEmpty() }) {
                    val candidate = if (line.isEmpty()) word else "$line $word"
                    if (textWidth(candidate, size, bold) <= width) { line = candidate; continue }
                    if (line.isNotEmpty()) lines += line
                    var rest = word
                    while (textWidth(rest, size, bold) > width && rest.length > 1) {
                        var n = rest.length - 1
                        while (n > 1 && textWidth(rest.take(n), size, bold) > width) n--
                        lines += rest.take(n)
                        rest = rest.drop(n)
                    }
                    line = rest
                }
                lines += line
            }
            return lines
        }

        private fun pdfString(text: String): ByteArray {
            val b = ByteArrayOutputStream()
            b.write('('.code)
            for (ch in text) {
                val v = winAnsi(ch)
                if (v == '('.code || v == ')'.code || v == '\\'.code) b.write('\\'.code)
                b.write(v)
            }
            b.write(')'.code)
            return b.toByteArray()
        }

        private fun num(v: Float): String {
            val s = String.format(Locale.US, "%.2f", v)
            return s.trimEnd('0').trimEnd('.').ifEmpty { "0" }
        }
    }

    /** A JPEG with its pixel size. */
    class Jpeg(val bytes: ByteArray, val width: Int, val height: Int)

    /** Drawing commands for one page. Coordinates are in points from the top-left corner. */
    inner class Page internal constructor() {
        internal val ops = ByteArrayOutputStream()
        internal val images = mutableListOf<Jpeg>()

        private fun op(s: String) = ops.write(s.toByteArray(Charsets.ISO_8859_1))

        fun text(x: Float, top: Float, text: String, size: Float, bold: Boolean = false, grey: Float = 0f) {
            op("BT ${num(grey)} g /${if (bold) "F2" else "F1"} ${num(size)} Tf ${num(x)} ${num(A4_H - top - size * 0.8f)} Td ")
            ops.write(pdfString(text))
            op(" Tj ET\n")
        }

        fun textRight(right: Float, top: Float, text: String, size: Float, bold: Boolean = false, grey: Float = 0f) =
            text(right - textWidth(text, size, bold), top, text, size, bold, grey)

        /** Wrapped text; returns the y below the last line. */
        fun paragraph(x: Float, top: Float, width: Float, text: String, size: Float, bold: Boolean = false, grey: Float = 0f, maxLines: Int = Int.MAX_VALUE): Float {
            var y = top
            val lines = wrap(text, size, width, bold)
            lines.take(maxLines).forEachIndexed { i, l ->
                val shown = if (i == maxLines - 1 && lines.size > maxLines) l.trimEnd() + "…" else l
                text(x, y, shown, size, bold, grey)
                y += size * 1.35f
            }
            return y
        }

        fun line(x1: Float, y1: Float, x2: Float, y2: Float, width: Float = 0.5f, grey: Float = 0.7f) =
            op("${num(grey)} G ${num(width)} w ${num(x1)} ${num(A4_H - y1)} m ${num(x2)} ${num(A4_H - y2)} l S\n")

        fun rect(x: Float, top: Float, w: Float, h: Float, fillGrey: Float) =
            op("${num(fillGrey)} g ${num(x)} ${num(A4_H - top - h)} ${num(w)} ${num(h)} re f\n")

        fun strokeRect(x: Float, top: Float, w: Float, h: Float, width: Float = 0.8f, grey: Float = 0.55f) =
            op("${num(grey)} G ${num(width)} w ${num(x)} ${num(A4_H - top - h)} ${num(w)} ${num(h)} re S\n")

        fun image(jpeg: Jpeg, x: Float, top: Float, w: Float, h: Float) {
            images += jpeg
            op("q ${num(w)} 0 0 ${num(h)} ${num(x)} ${num(A4_H - top - h)} cm /Im${images.size} Do Q\n")
        }
    }

    private val out = CountingStream(out)
    private val offsets = HashMap<Int, Long>()
    private var nextObj = 5 // 1 catalog, 2 pages, 3 Helvetica, 4 Helvetica-Bold
    private val pageObjs = mutableListOf<Int>()
    private val title = title

    init {
        raw("%PDF-1.4\n%âãÏÓ\n")
        obj(3) { raw("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>") }
        obj(4) { raw("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>") }
    }

    private fun raw(s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))

    private inline fun obj(n: Int, body: () -> Unit) {
        offsets[n] = out.count
        raw("$n 0 obj\n")
        body()
        raw("\nendobj\n")
    }

    private fun stream(n: Int, dict: String, data: ByteArray) = obj(n) {
        raw("<< $dict /Length ${data.size} >>\nstream\n")
        out.write(data)
        raw("\nendstream")
    }

    fun page(draw: Page.() -> Unit) {
        val p = Page().apply(draw)
        val imageObjs = p.images.map { img ->
            val n = nextObj++
            stream(n, "/Type /XObject /Subtype /Image /Width ${img.width} /Height ${img.height} /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode", img.bytes)
            n
        }
        val content = nextObj++
        stream(content, "", p.ops.toByteArray())
        val pageObj = nextObj++
        val xobjects = imageObjs.withIndex().joinToString(" ") { (i, n) -> "/Im${i + 1} $n 0 R" }
        obj(pageObj) {
            raw("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${num(A4_W)} ${num(A4_H)}] ")
            raw("/Resources << /Font << /F1 3 0 R /F2 4 0 R >> /XObject << $xobjects >> >> /Contents $content 0 R >>")
        }
        pageObjs += pageObj
    }

    fun finish() {
        obj(2) { raw("<< /Type /Pages /Count ${pageObjs.size} /Kids [${pageObjs.joinToString(" ") { "$it 0 R" }}] >>") }
        obj(1) { raw("<< /Type /Catalog /Pages 2 0 R >>") }
        val info = nextObj++
        val date = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())
        obj(info) {
            raw("<< /Title ")
            out.write(pdfString(title))
            raw(" /Producer (Site Log) /CreationDate (D:${date}Z) >>")
        }
        val xref = out.count
        raw("xref\n0 $nextObj\n0000000000 65535 f \n")
        for (n in 1 until nextObj) raw(String.format(Locale.US, "%010d 00000 n \n", offsets.getValue(n)))
        raw("trailer\n<< /Size $nextObj /Root 1 0 R /Info $info 0 R >>\nstartxref\n$xref\n%%EOF\n")
        out.flush()
    }

    private class CountingStream(val inner: OutputStream) : OutputStream() {
        var count = 0L
        override fun write(b: Int) { inner.write(b); count++ }
        override fun write(b: ByteArray, off: Int, len: Int) { inner.write(b, off, len); count += len }
        override fun flush() = inner.flush()
    }
}
