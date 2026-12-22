package com.iskcon.bbt.ui.screens.live

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Printable papers for purchasing, drawn on the phone (no server needed):
 *  - the approved purchase order to send to the supplier,
 *  - the goods received note (GRN) in three copies: BBT, Security and Accounts.
 * Files go to the app cache and are shared with any app (WhatsApp, Gmail, print).
 */
internal object PurchasePdf {
    private const val W = 595 // A4 in points
    private const val H = 842
    private const val M = 40f

    private val title = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 20f; typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD); color = 0xFF14213D.toInt() }
    private val head = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10.5f; typeface = Typeface.DEFAULT_BOLD; color = 0xFF14213D.toInt() }
    private val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f; color = 0xFF222222.toInt() }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8.5f; color = 0xFF666666.toInt() }
    private val red = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f; color = 0xFFB3261E.toInt() }
    private val rule = Paint().apply { color = 0xFFC9982F.toInt(); strokeWidth = 1.2f }
    private val thin = Paint().apply { color = 0xFFDDDDDD.toInt(); strokeWidth = 0.6f }

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
    private fun JSONObject.s(k: String): String = optString(k).takeIf { it.isNotBlank() && it != "null" }.orEmpty()
    private fun rupees(paise: Long): String = formatRupees(paise)

    /** Cuts text to fit a column width. */
    private fun fit(text: String, paint: Paint, width: Float): String {
        if (paint.measureText(text) <= width) return text
        var t = text
        while (t.isNotEmpty() && paint.measureText("$t…") > width) t = t.dropLast(1)
        return "$t…"
    }

    private class Pager(val doc: PdfDocument, val footer: String) {
        var page: PdfDocument.Page? = null
        var c: Canvas? = null
        var y = 0f
        var n = 0
        fun newPage(): Canvas {
            finish()
            n++
            val p = doc.startPage(PdfDocument.PageInfo.Builder(W, H, n).create())
            page = p; c = p.canvas; y = M
            return p.canvas
        }
        fun finish() {
            val p = page ?: return
            p.canvas.drawText("$footer  •  page $n", M, H - 22f, small)
            doc.finishPage(p)
            page = null
        }
        fun need(h: Float, onNewPage: () -> Unit) { if (y + h > H - 60f) { newPage(); onNewPage() } }
    }

    private fun brand(c: Canvas, y0: Float, heading: String, right: String): Float {
        var y = y0
        c.drawText("BBT Tirupati", M, y + 14f, small)
        c.drawText(heading, M, y + 36f, title)
        c.drawText(right, W - M - head.measureText(right), y + 36f, head)
        y += 46f
        c.drawLine(M, y, W - M, y, rule)
        return y + 16f
    }

    private fun block(c: Canvas, x: Float, y0: Float, label: String, lines: List<String>, width: Float): Float {
        var y = y0
        c.drawText(label.uppercase(), x, y, small); y += 13f
        lines.filter { it.isNotBlank() }.forEach { c.drawText(fit(it, body, width), x, y, body); y += 13f }
        return y
    }

    /** The purchase order the supplier receives. Only approved (or later) orders are allowed. */
    fun orderPdf(context: Context, detail: JSONObject): File {
        val o = detail.getJSONObject("order")
        val sup = detail.optJSONObject("supplier") ?: JSONObject()
        val lines = detail.optJSONArray("lines").objects().filter { it.optInt("quantity") > 0 }
        val label = o.s("po_label")
        val doc = PdfDocument()
        val pg = Pager(doc, "$label • BBT Tirupati")
        val cols = floatArrayOf(M, M + 24f, M + 300f, M + 370f, M + 420f, W - M)
        fun tableHead() {
            val c = pg.c!!
            c.drawText("#", cols[0], pg.y, head); c.drawText("Book", cols[1], pg.y, head); c.drawText("SKU", cols[2], pg.y, head)
            c.drawText("Qty", cols[3], pg.y, head); c.drawText("Rate", cols[4], pg.y, head)
            c.drawText("Amount", cols[5] - head.measureText("Amount"), pg.y, head)
            pg.y += 6f; c.drawLine(M, pg.y, W - M, pg.y, thin); pg.y += 14f
        }
        var c = pg.newPage()
        pg.y = brand(c, pg.y, "Purchase order", label)
        val top = pg.y
        val left = block(c, M, top, "Supplier", listOf(sup.s("name"), sup.s("address"), listOf(sup.s("phone"), sup.s("email")).filter { it.isNotBlank() }.joinToString(" • "),
            sup.s("gstin").takeIf { it.isNotBlank() }?.let { "GSTIN $it" }.orEmpty()), 250f)
        val right = block(c, M + 280f, top, "Deliver to", listOf(o.s("location_name"), "Order date: " + prettyDate(o.s("created_at")),
            o.s("expected_date").takeIf { it.isNotBlank() }?.let { "Please deliver by: " + prettyDate(it) }.orEmpty(),
            "Approved by " + o.s("decided_by_name") + (o.s("decided_at").takeIf { it.isNotBlank() }?.let { " on " + prettyDate(it) }.orEmpty())), 235f)
        pg.y = maxOf(left, right) + 14f
        tableHead()
        var total = 0L
        lines.forEachIndexed { i, l ->
            pg.need(16f) { tableHead() }
            c = pg.c!!
            val q = l.optInt("quantity"); val rate = l.optLong("unit_cost_paise"); val amt = q * rate; total += amt
            c.drawText("${i + 1}", cols[0], pg.y, body)
            c.drawText(fit(l.s("title") + " (" + l.s("language") + ")", body, cols[2] - cols[1] - 8f), cols[1], pg.y, body)
            c.drawText(fit(l.s("sku"), body, 64f), cols[2], pg.y, body)
            c.drawText("$q", cols[3], pg.y, body)
            c.drawText(rupees(rate), cols[4], pg.y, body)
            val a = rupees(amt); c.drawText(a, cols[5] - body.measureText(a), pg.y, body)
            pg.y += 15f
        }
        pg.need(60f) {}
        c = pg.c!!
        c.drawLine(M, pg.y, W - M, pg.y, thin); pg.y += 16f
        val units = lines.sumOf { it.optInt("quantity") }
        c.drawText("${lines.size} titles • $units copies", M, pg.y, head)
        val t = "Total  " + rupees(total); c.drawText(t, W - M - head.measureText(t), pg.y, head)
        pg.y += 26f
        o.s("notes").takeIf { it.isNotBlank() }?.let { pg.need(30f) {}; pg.c!!.drawText(fit("Notes: $it", body, W - 2 * M), M, pg.y, body); pg.y += 20f }
        pg.need(70f) {}
        c = pg.c!!
        c.drawText("Please send the bill with the books and quote $label on it.", M, pg.y, small); pg.y += 44f
        c.drawLine(W - M - 170f, pg.y, W - M, pg.y, thin)
        c.drawText("Authorised signature", W - M - 170f, pg.y + 12f, small)
        pg.finish()
        return save(context, doc, "$label.pdf")
    }

    /** Goods received note for one delivery: three identical pages for BBT, Security and Accounts. */
    fun grnPdf(context: Context, detail: JSONObject, bill: JSONObject): File {
        val o = detail.getJSONObject("order")
        val sup = detail.optJSONObject("supplier") ?: JSONObject()
        val lines = bill.optJSONArray("lines").objects()
        val label = bill.s("grn_label")
        val doc = PdfDocument()
        val pg = Pager(doc, "$label • ${o.s("po_label")} • BBT Tirupati")
        val cols = floatArrayOf(M, M + 230f, M + 290f, M + 350f, M + 410f, W - M)
        for (copy in listOf("BBT copy", "Security copy", "Accounts copy")) {
            fun tableHead() {
                val c = pg.c!!
                c.drawText("Book", cols[0], pg.y, head); c.drawText("On bill", cols[1], pg.y, head); c.drawText("Good", cols[2], pg.y, head)
                c.drawText("Damaged", cols[3], pg.y, head); c.drawText("Rate", cols[4], pg.y, head)
                c.drawText("Amount", cols[5] - head.measureText("Amount"), pg.y, head)
                pg.y += 6f; c.drawLine(M, pg.y, W - M, pg.y, thin); pg.y += 14f
            }
            var c = pg.newPage()
            pg.y = brand(c, pg.y, "Goods received note", "$label • $copy")
            val top = pg.y
            val left = block(c, M, top, "Supplier", listOf(sup.s("name"), sup.s("phone"),
                listOf(sup.s("bank_name"), sup.s("bank_account_number"), sup.s("bank_ifsc")).filter { it.isNotBlank() }.joinToString(" • ")), 250f)
            val right = block(c, M + 280f, top, "Bill", listOf("Bill no. " + bill.s("bill_no") + " dated " + prettyDate(bill.s("bill_date")),
                "Order " + o.s("po_label") + " • received at " + o.s("location_name"), "Entered by " + bill.s("created_by_name") + " on " + prettyDate(bill.s("created_at"))), 235f)
            pg.y = maxOf(left, right) + 14f
            tableHead()
            var computed = 0L
            lines.forEach { l ->
                pg.need(16f) { tableHead() }
                c = pg.c!!
                val billed = l.optInt("billedQty"); val good = l.optInt("receivedQty"); val bad = l.optInt("damagedQty")
                val rate = l.optLong("unitCostPaise"); val amt = billed * rate; computed += amt
                val off = billed != good || bad > 0
                c.drawText(fit(l.s("title"), body, cols[1] - cols[0] - 8f), cols[0], pg.y, body)
                c.drawText("$billed", cols[1], pg.y, body)
                c.drawText("$good", cols[2], pg.y, if (off) red else body)
                c.drawText(if (bad > 0) "$bad" else "-", cols[3], pg.y, if (bad > 0) red else body)
                c.drawText(rupees(rate), cols[4], pg.y, body)
                val a = rupees(amt); c.drawText(a, cols[5] - body.measureText(a), pg.y, body)
                pg.y += 13f
                l.s("note").takeIf { it.isNotBlank() }?.let { c.drawText(fit("   $it", small, W - 2 * M), cols[0], pg.y, small); pg.y += 12f }
                pg.y += 2f
            }
            pg.need(120f) {}
            c = pg.c!!
            c.drawLine(M, pg.y, W - M, pg.y, thin); pg.y += 16f
            val amount = bill.optLong("amount_paise")
            c.drawText("Good copies added to stock: ${lines.sumOf { it.optInt("receivedQty") }}", M, pg.y, head)
            val t = "Bill amount  " + rupees(amount); c.drawText(t, W - M - head.measureText(t), pg.y, head)
            pg.y += 14f
            if (amount != computed) { c.drawText("Counted value " + rupees(computed) + " differs from the bill amount", M, pg.y, red); pg.y += 14f }
            bill.s("notes").takeIf { it.isNotBlank() }?.let { c.drawText(fit("Notes: $it", body, W - 2 * M), M, pg.y, body); pg.y += 14f }
            pg.y += 44f
            val w = (W - 2 * M - 40f) / 3f
            listOf("Received by (BBT)", "Checked by (Security)", "Accounts").forEachIndexed { i, s ->
                val x = M + i * (w + 20f)
                c.drawLine(x, pg.y, x + w, pg.y, thin)
                c.drawText(s, x, pg.y + 12f, small)
            }
            pg.y += 20f
        }
        pg.finish()
        return save(context, doc, "$label.pdf")
    }

    private fun save(context: Context, doc: PdfDocument, name: String): File {
        val dir = File(context.cacheDir, "pdf").apply { mkdirs() }
        val f = File(dir, name.replace(Regex("[^A-Za-z0-9._-]"), "_"))
        f.outputStream().use { doc.writeTo(it) }
        doc.close()
        return f
    }

    /** Opens the share sheet (WhatsApp, Gmail, Drive, print…) for a PDF from [orderPdf] / [grnPdf]. */
    fun share(context: Context, file: File, subject: String) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        val send = Intent(Intent.ACTION_SEND).setType("application/pdf")
            .putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_SUBJECT, subject)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, subject).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
