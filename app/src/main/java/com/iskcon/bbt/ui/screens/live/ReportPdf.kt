package com.iskcon.bbt.ui.screens.live

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/** "9:05 am" from a server time, or a dash. */
internal fun clockText(iso: String): String = runCatching {
    java.time.Instant.parse(iso).atZone(java.time.ZoneId.of("Asia/Kolkata")).format(java.time.format.DateTimeFormatter.ofPattern("h:mm a"))
}.getOrDefault("–")

internal fun periodText(from: String, to: String): String = if (from == to) prettyDate(from) else "${prettyDate(from)} to ${prettyDate(to)}"

internal fun presence(status: String): String = when (status) {
    "present" -> "Present"
    "on_duty" -> "On duty"
    "absent_not_closed" -> "Absent, not closed"
    "absent" -> "Absent"
    else -> "Not yet"
}

/** The stall, staff and book reports on paper (A4), drawn on the phone in the look of the purchase papers. */
internal object ReportPdf {
    private const val M = PurchasePdf.M
    private const val R = PurchasePdf.W - PurchasePdf.M
    private const val MAX_PHOTOS = 80
    private val green = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f; color = 0xFF1B7A43.toInt() }
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE08A1E.toInt() }
    private val pale = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFEFE7D3.toInt() }

    /** One table column: heading, left edge, right edge, numbers to the right. */
    private class Col(val name: String, val x: Float, val end: Float, val number: Boolean = false)

    private class Paper(val doc: PdfDocument, footer: String) {
        val pg = PurchasePdf.Pager(doc, footer).also { it.newPage() }
        private val c get() = pg.c!!
        fun need(h: Float) = pg.need(h) {}
        fun gap(h: Float) { pg.y += h }
        fun brand(title: String, right: String) { pg.y = PurchasePdf.brand(c, pg.y, title, right) }
        fun heading(t: String) { need(40f); gap(8f); c.drawText(PurchasePdf.fit(t, PurchasePdf.head, R - M), M, pg.y, PurchasePdf.head); pg.y += 5f; c.drawLine(M, pg.y, R, pg.y, PurchasePdf.thin); pg.y += 13f }
        fun text(t: String, p: Paint = PurchasePdf.body) { need(14f); c.drawText(PurchasePdf.fit(t, p, R - M), M, pg.y, p); pg.y += 14f }
        /** Boxes of figures, four in a row. */
        fun figures(list: List<Pair<String, String>>) {
            list.chunked(4).forEach { four ->
                need(36f)
                four.forEachIndexed { i, (k, v) ->
                    val x = M + i * (R - M) / 4
                    c.drawText(PurchasePdf.fit(k, PurchasePdf.small, (R - M) / 4 - 6f), x, pg.y, PurchasePdf.small)
                    c.drawText(PurchasePdf.fit(v, PurchasePdf.head, (R - M) / 4 - 6f), x, pg.y + 13f, PurchasePdf.head)
                }
                pg.y += 32f
            }
        }
        fun table(cols: List<Col>, rows: List<List<String>>) {
            fun line(cells: List<String>, p: Paint) = cols.forEachIndexed { i, col ->
                val t = PurchasePdf.fit(cells.getOrElse(i) { "" }, p, col.end - col.x)
                if (col.number) PurchasePdf.right(c, t, col.end, pg.y, p) else c.drawText(t, col.x, pg.y, p)
            }
            fun head() { line(cols.map { it.name }, PurchasePdf.small); pg.y += 5f; c.drawLine(M, pg.y, R, pg.y, PurchasePdf.thin); pg.y += 12f }
            need(44f); head()
            rows.forEach { r -> pg.need(15f) { head() }; line(r, PurchasePdf.body); pg.y += 14f }
        }
        fun photo(b: Bitmap, x: Float, label: String) {
            c.drawBitmap(b, null, RectF(x, pg.y, x + 60f, pg.y + 80f), null)
            c.drawText(label, x, pg.y + 90f, PurchasePdf.small)
        }
        fun bars(days: List<JSONObject>) {
            need(90f)
            val max = days.maxOf { it.optLong("salesPaise") }.coerceAtLeast(1)
            val slot = (R - M) / days.size
            val w = (slot * 0.7f).coerceIn(1f, 40f)
            days.forEachIndexed { i, d ->
                val h = 64f * d.optLong("salesPaise") / max
                c.drawRect(M + i * slot, pg.y + 66f - h.coerceAtLeast(1.5f), M + i * slot + w, pg.y + 66f, if (d.optLong("salesPaise") > 0) bar else pale)
            }
            val y = pg.y + 78f
            c.drawText(prettyDate(days.first().optString("day")), M, y, PurchasePdf.small)
            PurchasePdf.right(c, prettyDate(days.last().optString("day")), R, y, PurchasePdf.small)
            pg.y += 92f
        }
        fun save(context: Context, name: String): File {
            pg.finish()
            val dir = File(context.cacheDir, "pdf").apply { mkdirs() }
            val f = File(dir, name.replace(Regex("[^A-Za-z0-9._-]+"), "-"))
            FileOutputStream(f).use { doc.writeTo(it) }
            doc.close()
            return f
        }
    }

    private suspend fun photos(ids: List<String>, token: String): Map<String, Bitmap> = coroutineScope {
        val out = HashMap<String, Bitmap>()
        ids.distinct().take(MAX_PHOTOS).chunked(6).forEach { part ->
            part.map { id ->
                async(Dispatchers.IO) {
                    runCatching {
                        val bytes = requestBytes("/attendance/photo/$id", token)
                        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
                        val opts = BitmapFactory.Options().apply { inSampleSize = Integer.highestOneBit((o.outWidth / 240).coerceAtLeast(1)) }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.let { id to it }
                    }.getOrNull()
                }
            }.awaitAll().filterNotNull().forEach { out[it.first] = it.second }
        }
        out
    }

    suspend fun stalls(context: Context, r: JSONObject, token: String): File {
        val days = r.optJSONArray("days").toObjectList()
        val pics = photos(days.flatMap { d -> d.optJSONArray("people").toObjectList().flatMap { listOf(it.clean("checkinPhotoId"), it.clean("checkoutPhotoId")) } }.filter { it.isNotEmpty() }, token)
        return withContext(Dispatchers.Default) {
            val period = periodText(r.optString("from"), r.optString("to"))
            val p = Paper(PdfDocument(), "Stall report • $period")
            p.brand("Stall report", period)
            val t = r.optJSONObject("totals") ?: JSONObject()
            p.figures(listOf("Sales" to formatRupees(t.optLong("netPaise")), "Books sold" to "${t.optInt("booksSold")}", "Cash" to formatRupees(t.optLong("cashPaise")), "UPI" to formatRupees(t.optLong("upiPaise")),
                "Bills" to "${t.optInt("sales")}", "Books given to stalls" to "${t.optInt("booksGiven")}", "Free books" to "${t.optInt("freeBooks")}", "Returns" to formatRupees(t.optLong("refundPaise"))))
            if (days.isEmpty()) p.text("Nothing happened at the stalls in this period.")
            days.forEach { d ->
                p.need(130f)
                p.heading("${d.optString("locationName")}  •  ${prettyDate(d.optString("day"))}")
                p.figures(listOf("Sales" to formatRupees(d.optLong("netPaise")), "Cash / UPI" to "${formatRupees(d.optLong("cashPaise"))} / ${formatRupees(d.optLong("upiPaise"))}", "Books sold" to "${d.optInt("booksSold")} in ${d.optInt("sales")} bills",
                    "Books given / left" to "${d.optInt("booksGiven")} / ${d.optInt("stockEnd")}"))
                val people = d.optJSONArray("people").toObjectList()
                if (people.isEmpty()) p.text("Nobody was allocated.", PurchasePdf.small)
                else p.table(listOf(Col("In charge", M, 185f), Col("Attendance", 190f, 275f), Col("In", 280f, 330f), Col("Out", 334f, 384f), Col("Worked", 388f, 448f), Col("Books", 450f, 485f, true), Col("Sales", 488f, R, true)),
                    people.map { w -> listOf(w.optString("name"), presence(w.optString("status")), clockText(w.clean("checkinAt")), clockText(w.clean("checkoutAt")),
                        w.optInt("workedMinutes").let { m -> if (m > 0) minutesText(m) else "–" }, "${w.optInt("books")}", formatRupees(w.optLong("salesPaise"))) })
                people.filter { it.optInt("extraMinutes") > 0 }.forEach { p.text("${it.optString("name")} worked ${minutesText(it.optInt("extraMinutes"))} extra (approved)", green) }
                val shots = people.flatMap { w -> listOf("Open: " to "checkinPhotoId", "Close: " to "checkoutPhotoId").mapNotNull { (l, k) -> pics[w.clean(k)]?.let { b -> l + w.optString("name").take(9) to b } } }
                shots.chunked(7).forEach { row -> p.need(100f); row.forEachIndexed { i, (l, b) -> p.photo(b, M + i * 72f, l) }; p.gap(104f) }
                d.optJSONArray("closings").toObjectList().filter { !it.isNull("countedCashPaise") }.forEach { x ->
                    val diff = x.optLong("countedCashPaise") - x.optLong("expectedCashPaise")
                    p.text("Closed by ${x.clean("closedBy").ifEmpty { "the system" }}: cash counted ${formatRupees(x.optLong("countedCashPaise"))}, expected ${formatRupees(x.optLong("expectedCashPaise"))}" + if (diff == 0L) " (matches)" else " (difference ${if (diff > 0) "+" else "−"}${formatRupees(kotlin.math.abs(diff))})", if (diff == 0L) PurchasePdf.body else PurchasePdf.red)
                }
            }
            val books = r.optJSONArray("books").toObjectList()
            if (books.isNotEmpty()) {
                p.heading("Books at the stall")
                p.table(listOf(Col("Book", M, 350f), Col("Given", 360f, 410f, true), Col("Sold", 415f, 465f, true), Col("Left", 480f, R, true)),
                    books.map { listOf("${it.optString("title")} (${it.optString("language")})", "${it.optInt("given")}", "${it.optInt("sold")}", "${it.optInt("left")}") })
            }
            p.save(context, "Stall-report-${r.optString("from")}-${r.optString("to")}.pdf")
        }
    }

    suspend fun staff(context: Context, r: JSONObject): File = withContext(Dispatchers.Default) {
        val s = r.optJSONObject("staff") ?: JSONObject()
        val t = r.optJSONObject("totals") ?: JSONObject()
        val period = periodText(r.optString("from"), r.optString("to"))
        val name = s.optString("name")
        val p = Paper(PdfDocument(), "$name • $period")
        p.brand(name, period)
        p.text(listOf(roleLabel(s.optString("role")), s.clean("employeeCode"), s.clean("mobile")).filter { it.isNotEmpty() }.joinToString("  •  "))
        p.gap(8f)
        p.figures(listOf("Days worked" to "${t.optInt("daysPresent")}", "Days absent" to "${t.optInt("daysAbsent")}", "Time worked" to minutesText(t.optInt("workedMinutes")), "Extra time (approved)" to minutesText(t.optInt("extraMinutes")),
            "Sales" to formatRupees(t.optLong("salesPaise")), "Books sold" to "${t.optInt("books")}", "Incentive in this period" to formatRupees(t.optLong("incentivePaise")), "Incentive till now" to formatRupees(t.optLong("incentiveTillNowPaise"))))
        val days = r.optJSONArray("days").toObjectList().sortedBy { it.optString("day") }
        if (days.size > 1) { p.heading("Sales by day"); p.bars(days) }
        val busy = days.filter { it.optJSONArray("shifts").toObjectList().isNotEmpty() || it.optLong("salesPaise") > 0 || it.optInt("books") > 0 }
        if (busy.isNotEmpty()) {
            p.heading("Day by day")
            p.table(listOf(Col("Day", M, 126f), Col("Stall", 130f, 205f), Col("Attendance", 209f, 280f), Col("In", 284f, 332f), Col("Out", 336f, 384f), Col("Books", 386f, 418f, true), Col("Sales", 420f, 485f, true), Col("Incentive", 488f, R, true)),
                busy.flatMap { d ->
                    val shifts = d.optJSONArray("shifts").toObjectList().ifEmpty { listOf(JSONObject()) }
                    shifts.mapIndexed { i, w -> listOf(if (i == 0) prettyDate(d.optString("day")) else "", w.clean("locationName"), if (w.length() == 0) "" else presence(w.optString("status")), if (w.length() == 0) "" else clockText(w.clean("checkinAt")),
                        if (w.length() == 0) "" else clockText(w.clean("checkoutAt"))) + if (i == 0) listOf("${d.optInt("books")}", formatRupees(d.optLong("salesPaise")), formatRupees(d.optLong("incentivePaise"))) else emptyList() }
                })
        }
        val books = r.optJSONArray("books").toObjectList()
        if (books.isNotEmpty()) {
            p.heading("Books sold")
            p.table(listOf(Col("Book", M, 390f), Col("Books", 395f, 450f, true), Col("Amount", 460f, R, true)), books.map { listOf("${it.optString("title")} (${it.optString("language")})", "${it.optInt("quantity")}", formatRupees(it.optLong("paise"))) })
        }
        val bills = r.optJSONArray("bills").toObjectList()
        if (bills.isNotEmpty()) {
            p.heading("Bills")
            p.table(listOf(Col("Time", M, 130f), Col("Bill", 134f, 215f), Col("Books", 219f, 435f), Col("Paid by", 440f, 480f), Col("Amount", 484f, R, true)), bills.map { b ->
                listOf(istTime(b.optString("at")), b.clean("receiptNo"), b.optJSONArray("lines").toObjectList().joinToString(", ") { "${it.optInt("quantity")} × ${it.optString("title")}" }, b.optString("method").uppercase(), formatRupees(b.optLong("paise")))
            })
        }
        p.save(context, "$name-${r.optString("from")}-${r.optString("to")}.pdf")
    }

    suspend fun books(context: Context, r: JSONObject, rows: List<JSONObject>, place: String, order: String): File = withContext(Dispatchers.Default) {
        val period = periodText(r.optString("from"), r.optString("to"))
        val p = Paper(PdfDocument(), "Book report • $period")
        p.brand("Book report", period)
        p.text("$place  •  $order")
        p.gap(8f)
        p.figures(listOf("Books sold" to "${rows.sumOf { it.optInt("sold") }}", "Sales" to formatRupees(rows.sumOf { it.optLong("salesPaise") }), "In godown" to "${rows.sumOf { it.optInt("godownQty") }}", "At stalls" to "${rows.sumOf { it.optInt("stallQty") }}"))
        p.table(listOf(Col("#", M, 62f), Col("Book", 64f, 320f), Col("Sold", 322f, 365f, true), Col("Sales", 370f, 440f, true), Col("Godown", 445f, 500f, true), Col("Stalls", 505f, R, true)),
            rows.mapIndexed { i, b -> listOf("${i + 1}", "${b.optString("title")} (${b.optString("language")})", "${b.optInt("sold")}", formatRupees(b.optLong("salesPaise")), "${b.optInt("godownQty")}", "${b.optInt("stallQty")}") })
        p.save(context, "Book-report-${r.optString("from")}-${r.optString("to")}.pdf")
    }

    /** Sends the paper to any printer the phone knows. [context] must be the activity. */
    fun print(context: Context, file: File) {
        val manager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: throw IllegalStateException("This phone cannot print")
        manager.print(file.nameWithoutExtension, object : PrintDocumentAdapter() {
            override fun onLayout(old: PrintAttributes?, new: PrintAttributes?, cancel: CancellationSignal?, callback: LayoutResultCallback, extras: Bundle?) {
                if (cancel?.isCanceled == true) callback.onLayoutCancelled()
                else callback.onLayoutFinished(PrintDocumentInfo.Builder(file.name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), old != new)
            }
            override fun onWrite(pages: Array<out PageRange>?, dest: ParcelFileDescriptor, cancel: CancellationSignal?, callback: WriteResultCallback) {
                runCatching { FileInputStream(file).use { i -> FileOutputStream(dest.fileDescriptor).use { o -> i.copyTo(o) } } }
                    .onSuccess { callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES)) }.onFailure { callback.onWriteFailed(it.message) }
            }
        }, PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build())
    }
}
