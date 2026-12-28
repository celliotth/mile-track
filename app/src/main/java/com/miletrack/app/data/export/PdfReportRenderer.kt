package com.miletrack.app.data.export

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.TextPaint
import android.text.TextUtils
import com.miletrack.app.domain.export.MileageReport
import com.miletrack.app.domain.export.ReportDetail
import com.miletrack.app.domain.export.ReportTrip
import com.miletrack.app.domain.miles.TripEdits
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.domain.model.IrsSource
import java.io.OutputStream
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Lays out a [MileageReport] as US Letter pages. The same drawing code feeds a real PDF
 * ([writePdf]) and bitmap previews ([drawPage]), so what you preview is what you get.
 */
class PdfReportRenderer(
    private val report: MileageReport,
    private val detail: ReportDetail,
    private val colorOf: (DriveCategory) -> Int = ::defaultCategoryColor,
    /** The app color the user picked (ARGB); the PDF's header bar and highlights use it. */
    accentArgb: Int = DEFAULT_ACCENT,
) {
    private val ACCENT = accentArgb
    private val ACCENT_DEEP = mix(accentArgb, 0xFF000000.toInt(), 0.25f)
    private val ACCENT_SOFT = mix(accentArgb, 0xFFFFFFFF.toInt(), 0.90f)

    private fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(shift: Int) = (((a shr shift) and 0xFF) * (1 - t) + ((b shr shift) and 0xFF) * t).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    private class Block(val height: Float, val keepWithNext: Boolean = false, val draw: Canvas.(top: Float) -> Unit)

    private val pages: List<List<Block>> by lazy { paginate(buildBlocks()) }

    val pageCount: Int get() = pages.size

    fun writePdf(out: OutputStream) {
        val doc = PdfDocument()
        try {
            pages.indices.forEach { i ->
                val page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W.toInt(), PAGE_H.toInt(), i + 1).create())
                drawPage(page.canvas, i)
                doc.finishPage(page)
            }
            doc.writeTo(out)
        } finally {
            doc.close()
        }
    }

    /** Draws page [index] at PDF point scale (612 × 792) onto [canvas]. */
    fun drawPage(canvas: Canvas, index: Int) {
        canvas.drawColor(WHITE)
        var y = if (index == 0) drawFirstHeader(canvas) else drawRunningHeader(canvas)
        pages[index].forEach { block ->
            block.draw(canvas, y)
            y += block.height
        }
        drawFooter(canvas, index)
    }

    // ---------- Layout ----------

    private fun paginate(blocks: List<Block>): List<List<Block>> {
        val result = mutableListOf<MutableList<Block>>()
        var current = mutableListOf<Block>()
        var room = CONTENT_BOTTOM - FIRST_CONTENT_TOP
        var i = 0
        while (i < blocks.size) {
            val b = blocks[i]
            // Keep section titles and table headers with the row after them.
            val needed = if (b.keepWithNext && i + 1 < blocks.size) b.height + blocks[i + 1].height else b.height
            if (needed > room && current.isNotEmpty()) {
                result += current
                current = mutableListOf()
                room = CONTENT_BOTTOM - LATER_CONTENT_TOP
                // A trip table that continues gets its column header again.
                if (b.keepWithNext.not() && lastTableHeader != null && isTableRow(b)) {
                    current += lastTableHeader!!
                    room -= lastTableHeader!!.height
                }
            }
            if (b in tableHeaders) lastTableHeader = b
            current += b
            room -= b.height
            i++
        }
        if (current.isNotEmpty() || result.isEmpty()) result += current
        return result
    }

    private var lastTableHeader: Block? = null
    private val tableHeaders = mutableSetOf<Block>()
    private val tableRows = mutableSetOf<Block>()
    private fun isTableRow(b: Block) = b in tableRows

    private fun buildBlocks(): List<Block> {
        val blocks = mutableListOf<Block>()
        if (detail == ReportDetail.FULL) {
            blocks += summaryTiles()
            blocks += spacer(22f)
            blocks += sectionTitle("Miles by category")
            blocks += categoryTable()
            blocks += note(
                "Deductions are estimates using " +
                    (if (report.irsBusinessRate) "the IRS standard mileage rate" else "your own rate") +
                    " for business and the " +
                    "charitable rate for volunteer driving. Personal miles are not deductible.",
            )
            blocks += note(IrsSource.reportNote(report.irsBusinessRate))
            blocks += spacer(18f)
            blocks += sectionTitle("Trip details")
        } else {
            blocks += note("${report.tripCount} trips  ·  ${miles(report.totalMiles)} total", size = 11f, color = INK)
            blocks += spacer(10f)
        }
        if (report.trips.isEmpty()) {
            blocks += note("No trips in this period.", size = 11f)
        } else {
            val header = tripHeader()
            tableHeaders += header
            blocks += header
            report.trips.forEachIndexed { i, t ->
                val row = tripRow(t, i % 2 == 1)
                tableRows += row
                blocks += row
            }
            blocks += tripTotalRow()
            if (report.hasEditedTrips) blocks += note(TripEdits.REPORT_NOTE)
        }
        if (detail == ReportDetail.FULL) {
            blocks += spacer(28f)
            blocks += signatureBlock()
        }
        return blocks
    }

    // ---------- Header & footer ----------

    private fun drawFirstHeader(c: Canvas): Float {
        c.drawRect(0f, 0f, PAGE_W, 8f, fill(ACCENT))
        c.drawText("LOCALMILES", MARGIN, 40f, text(9f, ACCENT, bold = true, spacing = 0.12f))
        val title = if (detail == ReportDetail.FULL) "Mileage Report" else "Trip Log"
        c.drawText(title, MARGIN, 68f, text(24f, INK, bold = true))
        c.drawText(report.periodLabel, MARGIN, 90f, text(13f, INK))
        val range = report.rangeLabel + (report.filterLabel?.let { "   ·   $it" } ?: "")
        c.drawText(range, MARGIN, 106f, text(10f, MUTED))
        val right = text(9f, MUTED).apply { textAlign = Paint.Align.RIGHT }
        c.drawText(report.generatedLabel, PAGE_W - MARGIN, 40f, right)
        c.drawLine(MARGIN, 120f, PAGE_W - MARGIN, 120f, stroke(LINE, 1f))
        return FIRST_CONTENT_TOP
    }

    private fun drawRunningHeader(c: Canvas): Float {
        c.drawRect(0f, 0f, PAGE_W, 4f, fill(ACCENT))
        val title = if (detail == ReportDetail.FULL) "Mileage Report" else "Trip Log"
        c.drawText("LocalMiles  ·  $title  ·  ${report.periodLabel}", MARGIN, 34f, text(9f, MUTED))
        c.drawLine(MARGIN, 44f, PAGE_W - MARGIN, 44f, stroke(LINE, 1f))
        return LATER_CONTENT_TOP
    }

    private fun drawFooter(c: Canvas, index: Int) {
        val y = PAGE_H - 28f
        c.drawLine(MARGIN, y - 14f, PAGE_W - MARGIN, y - 14f, stroke(LINE, 0.8f))
        c.drawText("Created with LocalMiles", MARGIN, y, text(8f, MUTED))
        val right = text(8f, MUTED).apply { textAlign = Paint.Align.RIGHT }
        c.drawText("Page ${index + 1} of $pageCount", PAGE_W - MARGIN, y, right)
    }

    // ---------- Blocks ----------

    private fun spacer(h: Float) = Block(h) {}

    private fun sectionTitle(title: String) = Block(26f, keepWithNext = true) { top ->
        drawText(title, MARGIN, top + 14f, text(13f, INK, bold = true))
    }

    private fun note(body: String, size: Float = 8.5f, color: Int = MUTED): Block {
        val paint = text(size, color)
        val lines = wrap(body, paint, CONTENT_W)
        val lh = size * 1.45f
        return Block(lines.size * lh + 6f) { top ->
            lines.forEachIndexed { i, l -> drawText(l, MARGIN, top + size + i * lh + 4f, paint) }
        }
    }

    private fun summaryTiles(): Block {
        val tiles = buildList {
            add("TOTAL DISTANCE" to miles(report.totalMiles))
            add("TRIPS" to report.tripCount.toString())
            if (DriveCategory.BUSINESS in report.includes) add("BUSINESS DEDUCTION" to money(report.businessDeduction))
            if (DriveCategory.VOLUNTEER in report.includes) add("CHARITABLE DEDUCTION" to money(report.charitableDeduction))
        }
        val gap = 10f
        val w = (CONTENT_W - gap * (tiles.size - 1)) / tiles.size
        val h = 58f
        return Block(h) { top ->
            tiles.forEachIndexed { i, (label, value) ->
                val left = MARGIN + i * (w + gap)
                val r = RectF(left, top, left + w, top + h)
                drawRoundRect(r, 8f, 8f, fill(if (i == 0) ACCENT_SOFT else STRIPE))
                drawText(label, left + 10f, top + 18f, text(7f, MUTED, bold = true, spacing = 0.08f))
                drawText(value, left + 10f, top + 42f, text(16f, if (i == 0) ACCENT_DEEP else INK, bold = true))
            }
        }
    }

    private fun categoryTable(): Block {
        val cols = floatArrayOf(170f, 60f, 80f, 112f, 110f) // Category, Trips, Miles, Rate, Deduction
        val rowH = 22f
        val rows = report.categories
        val h = rowH * (rows.size + 2) + 4f
        return Block(h) { top ->
            var y = top
            val headPaint = text(7.5f, MUTED, bold = true, spacing = 0.06f)
            val heads = listOf("CATEGORY", "TRIPS", "MILES", "RATE", "DEDUCTION")
            var x = MARGIN
            heads.forEachIndexed { i, s ->
                val p = if (i == 0) headPaint else headPaint.rightAligned()
                drawText(s, if (i == 0) x + 4f else x + cols[i] - 4f, y + 14f, p)
                x += cols[i]
            }
            y += rowH
            drawLine(MARGIN, y, PAGE_W - MARGIN, y, stroke(LINE, 1f))
            val body = text(10f, INK)
            rows.forEach { line ->
                x = MARGIN
                drawCircle(x + 8f, y + 11f, 3.5f, fill(categoryColor(line.category)))
                drawText(line.category.label, x + 18f, y + 15f, body)
                x += cols[0]
                drawText(line.trips.toString(), x + cols[1] - 4f, y + 15f, body.rightAligned())
                x += cols[1]
                drawText(miles(line.miles), x + cols[2] - 4f, y + 15f, body.rightAligned())
                x += cols[2]
                drawText(line.rateLabel, x + cols[3] - 4f, y + 15f, text(9f, MUTED).rightAligned())
                x += cols[3]
                drawText(line.deduction?.let { money(it) } ?: "—", x + cols[4] - 4f, y + 15f, body.rightAligned())
                y += rowH
                drawLine(MARGIN, y, PAGE_W - MARGIN, y, stroke(LINE_SOFT, 0.6f))
            }
            drawLine(MARGIN, y, PAGE_W - MARGIN, y, stroke(INK, 1f))
            val bold = text(10f, INK, bold = true)
            x = MARGIN
            drawText("Total", x + 18f, y + 15f, bold)
            x += cols[0]
            drawText(report.tripCount.toString(), x + cols[1] - 4f, y + 15f, bold.rightAligned())
            x += cols[1]
            drawText(miles(report.totalMiles), x + cols[2] - 4f, y + 15f, bold.rightAligned())
            x += cols[2] + cols[3]
            drawText(money(report.totalDeduction), x + cols[4] - 4f, y + 15f, bold.rightAligned())
        }
    }

    // Trip table columns. Full: Date | Time | Route | Category | Miles | Deduction.
    // Trips only: Date | Time | From | To | Category | Miles.
    private val tripCols: FloatArray
        get() = if (detail == ReportDetail.FULL) {
            floatArrayOf(70f, 104f, 204f, 70f, 40f, 44f)
        } else {
            floatArrayOf(70f, 104f, 127f, 127f, 64f, 40f)
        }

    private val tripHeads: List<String>
        get() = if (detail == ReportDetail.FULL) {
            listOf("DATE", "TIME", "FROM → TO", "CATEGORY", "MILES", "DEDUCT.")
        } else {
            listOf("DATE", "TIME", "FROM", "TO", "CATEGORY", "MILES")
        }

    private fun rightAlignedCol(i: Int) = i >= tripCols.size - (if (detail == ReportDetail.FULL) 2 else 1)

    private fun tripHeader() = Block(24f, keepWithNext = true) { top ->
        val p = text(7.5f, MUTED, bold = true, spacing = 0.06f)
        var x = MARGIN
        tripHeads.forEachIndexed { i, s ->
            if (rightAlignedCol(i)) drawText(s, x + tripCols[i] - 4f, top + 15f, p.rightAligned())
            else drawText(s, x + 4f, top + 15f, p)
            x += tripCols[i]
        }
        drawLine(MARGIN, top + 23f, PAGE_W - MARGIN, top + 23f, stroke(LINE, 1f))
    }

    private val shortDate = DateTimeFormatter.ofPattern("EEE MMM d", Locale.US)

    private fun tripRow(t: ReportTrip, striped: Boolean): Block {
        val small = text(8f, MUTED)
        val extra = mutableListOf<String>()
        if (detail == ReportDetail.FULL) {
            val addrFrom = t.fromAddress.takeIf { it.isNotBlank() && it != t.from }
            val addrTo = t.toAddress.takeIf { it.isNotBlank() && it != t.to }
            if (addrFrom != null) extra += "From: $addrFrom"
            if (addrTo != null) extra += "To: $addrTo"
            val purpose = listOf(t.organization, t.notes).filter { it.isNotBlank() }.joinToString(" · ")
            if (purpose.isNotBlank()) extra += "Purpose: $purpose"
        }
        val h = 22f + extra.size * 11f
        return Block(h) { top ->
            if (striped) drawRect(MARGIN, top, PAGE_W - MARGIN, top + h, fill(STRIPE))
            val body = text(9.5f, INK)
            val base = top + 15f
            var x = MARGIN
            val cols = tripCols
            drawText(shortDate.format(t.date), x + 4f, base, body)
            x += cols[0]
            drawText("${t.startTime} – ${t.endTime}", x + 4f, base, text(9f, INK))
            x += cols[1]
            if (detail == ReportDetail.FULL) {
                val route = "${t.from}  →  ${t.to}"
                drawText(fit(route, text(9.5f, INK, bold = true), cols[2] - 8f), x + 4f, base, text(9.5f, INK, bold = true))
                extra.forEachIndexed { i, line ->
                    drawText(fit(line, small, cols[2] + cols[3] - 8f), x + 4f, base + 12f + i * 11f, small)
                }
                x += cols[2]
            } else {
                drawText(fit(t.from, body, cols[2] - 8f), x + 4f, base, body)
                x += cols[2]
                drawText(fit(t.to, body, cols[3] - 8f), x + 4f, base, body)
                x += cols[3]
            }
            val catIndex = if (detail == ReportDetail.FULL) 3 else 4
            drawCircle(x + 7f, base - 3.5f, 3f, fill(categoryColor(t.category)))
            drawText(t.category.label, x + 14f, base, text(9f, INK))
            x += cols[catIndex]
            drawText(oneDecimal(t.miles), x + cols[catIndex + 1] - 4f, base, body.rightAligned())
            // Just right of the number, so the digits still line up with the rows around it.
            if (t.edited) drawText("*", x + cols[catIndex + 1] - 3.5f, base, text(9.5f, INK, bold = true))
            x += cols[catIndex + 1]
            if (detail == ReportDetail.FULL) {
                val d = if (t.ratePerMile != null) money(t.deduction) else "—"
                drawText(d, x + cols[catIndex + 2] - 4f, base, body.rightAligned())
            }
        }
    }

    private fun tripTotalRow() = Block(26f) { top ->
        drawLine(MARGIN, top + 2f, PAGE_W - MARGIN, top + 2f, stroke(INK, 1f))
        val bold = text(10f, INK, bold = true)
        drawText("Total  ·  ${report.tripCount} trips", MARGIN + 4f, top + 18f, bold)
        val cols = tripCols
        if (detail == ReportDetail.FULL) {
            val milesRight = MARGIN + cols.take(5).sum() - 4f
            drawText(oneDecimal(report.totalMiles), milesRight, top + 18f, bold.rightAligned())
            drawText(money(report.totalDeduction), PAGE_W - MARGIN - 4f, top + 18f, bold.rightAligned())
        } else {
            drawText(oneDecimal(report.totalMiles), PAGE_W - MARGIN - 4f, top + 18f, bold.rightAligned())
        }
    }

    private fun signatureBlock() = Block(52f) { top ->
        val p = text(8f, MUTED)
        val y = top + 30f
        val parts = listOf("Prepared by" to 200f, "Signature" to 200f, "Date" to 112f)
        var x = MARGIN
        parts.forEach { (label, w) ->
            drawLine(x, y, x + w - 16f, y, stroke(INK, 0.8f))
            drawText(label, x, y + 12f, p)
            x += w + 10f
        }
    }

    // ---------- Helpers ----------

    private fun fit(s: String, paint: TextPaint, width: Float): String =
        TextUtils.ellipsize(s, paint, width, TextUtils.TruncateAt.END).toString()

    private fun wrap(s: String, paint: TextPaint, width: Float): List<String> {
        val words = s.split(' ')
        val lines = mutableListOf<String>()
        var line = ""
        for (w in words) {
            val candidate = if (line.isEmpty()) w else "$line $w"
            if (paint.measureText(candidate) > width && line.isNotEmpty()) {
                lines += line
                line = w
            } else {
                line = candidate
            }
        }
        if (line.isNotEmpty()) lines += line
        return lines
    }

    private fun text(size: Float, color: Int, bold: Boolean = false, spacing: Float = 0f) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        textSize = size
        typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
        letterSpacing = spacing
    }

    private fun TextPaint.rightAligned() = TextPaint(this).apply { textAlign = Paint.Align.RIGHT }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.FILL
    }

    private fun stroke(color: Int, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = width
    }

    private fun miles(v: Double) = "%.1f mi".format(v)
    private fun oneDecimal(v: Double) = "%.1f".format(v)
    private fun money(v: Double) = "$%,.2f".format(v)

    private fun categoryColor(c: DriveCategory): Int = colorOf(c)

    companion object {
        const val PAGE_W = 612f
        const val PAGE_H = 792f
        private const val MARGIN = 40f
        private const val CONTENT_W = PAGE_W - MARGIN * 2
        private const val FIRST_CONTENT_TOP = 136f
        private const val LATER_CONTENT_TOP = 58f
        private const val CONTENT_BOTTOM = PAGE_H - 52f

        private const val WHITE = 0xFFFFFFFF.toInt()
        private const val INK = 0xFF1C1E24.toInt()
        private const val MUTED = 0xFF6B7280.toInt()
        private const val LINE = 0xFFD9DCE1.toInt()
        private const val LINE_SOFT = 0xFFEDEFF2.toInt()
        private const val STRIPE = 0xFFF6F7F9.toInt()
        const val DEFAULT_ACCENT = 0xFFE85D04.toInt()
    }
}

fun defaultCategoryColor(c: DriveCategory): Int = when (c) {
    DriveCategory.BUSINESS -> 0xFF2FB36B.toInt()
    DriveCategory.PERSONAL -> 0xFF9B5CF6.toInt()
    DriveCategory.VOLUNTEER -> 0xFF1EA7E0.toInt()
    DriveCategory.UNCLASSIFIED -> 0xFF9AA0A6.toInt()
}
