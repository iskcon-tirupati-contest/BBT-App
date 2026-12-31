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
    internal const val W = 595 // A4 in points
    internal const val H = 842
    internal const val M = 40f

    internal val title = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 20f; typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD); color = 0xFF14213D.toInt() }
    internal val head = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10.5f; typeface = Typeface.DEFAULT_BOLD; color = 0xFF14213D.toInt() }
    internal val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f; color = 0xFF222222.toInt() }
    internal val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8.5f; color = 0xFF666666.toInt() }
    internal val red = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f; color = 0xFFB3261E.toInt() }
    internal val rule = Paint().apply { color = 0xFFC9982F.toInt(); strokeWidth = 1.2f }
    internal val thin = Paint().apply { color = 0xFFDDDDDD.toInt(); strokeWidth = 0.6f }

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
    private fun JSONObject.s(k: String): String = optString(k).takeIf { it.isNotBlank() && it != "null" }.orEmpty()
    private fun rupees(paise: Long): String = formatRupees(paise)
    private fun pct(bps: Int): String = if (bps <= 0) "-" else (bps / 100.0).toString().removeSuffix(".0") + "%"

    /** Cuts text to fit a column width. */
    internal fun fit(text: String, paint: Paint, width: Float): String {
        if (paint.measureText(text) <= width) return text
        var t = text
        while (t.isNotEmpty() && paint.measureText("$t…") > width) t = t.dropLast(1)
        return "$t…"
    }

    internal class Pager(val doc: PdfDocument, val footer: String) {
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

    internal fun brand(c: Canvas, y0: Float, heading: String, right: String): Float {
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

    internal fun right(c: Canvas, text: String, x: Float, y: Float, p: Paint) = c.drawText(text, x - p.measureText(text), y, p)

    /** The purchase order the supplier receives. Only approved (or later) orders are allowed. */
    fun orderPdf(context: Context, detail: JSONObject): File {
        val o = detail.getJSONObject("order")
        val sup = detail.optJSONObject("supplier") ?: JSONObject()
        val lines = detail.optJSONArray("lines").objects().filter { it.optInt("quantity") > 0 }
        val label = o.s("po_label")
        val doc = PdfDocument()
        val pg = Pager(doc, "$label • BBT Tirupati")
        // #, item, their code, qty, rate, GST, amount
        val cols = floatArrayOf(M, M + 22f, M + 262f, M + 326f, M + 380f, M + 436f, W - M)
        fun tableHead() {
            val c = pg.c!!
            c.drawText("#", cols[0], pg.y, head); c.drawText("Book / item", cols[1], pg.y, head); c.drawText("Code", cols[2], pg.y, head)
            c.drawText("Qty", cols[3], pg.y, head); c.drawText("Rate", cols[4], pg.y, head); c.drawText("GST", cols[5], pg.y, head)
            right(c, "Amount", cols[6], pg.y, head)
            pg.y += 6f; c.drawLine(M, pg.y, W - M, pg.y, thin); pg.y += 14f
        }
        var c = pg.newPage()
        pg.y = brand(c, pg.y, "Purchase order", label)
        val top = pg.y
        val left = block(c, M, top, "Supplier", listOf(sup.s("name"), sup.s("address"), listOf(sup.s("phone"), sup.s("email")).filter { it.isNotBlank() }.joinToString(" • "),
            sup.s("gstin").takeIf { it.isNotBlank() }?.let { "GSTIN $it" }.orEmpty()), 250f)
        val rightY = block(c, M + 280f, top, "Deliver to", listOf("ISKCON Tirupati • " + o.s("location_name"), "Order date: " + prettyDate(o.s("created_at")),
            o.s("expected_date").takeIf { it.isNotBlank() }?.let { "Please deliver by: " + prettyDate(it) }.orEmpty(),
            "Approved by " + o.s("decided_by_name") + (o.s("decided_at").takeIf { it.isNotBlank() }?.let { " on " + prettyDate(it) }.orEmpty())), 235f)
        pg.y = maxOf(left, rightY) + 14f
        tableHead()
        var goods = 0L; var tax = 0L
        lines.forEachIndexed { i, l ->
            pg.need(16f) { tableHead() }
            c = pg.c!!
            val q = l.optInt("quantity"); val rate = l.optLong("unit_cost_paise"); val amt = q * rate
            val bps = l.optInt("tax_rate_bps")
            goods += amt; tax += Math.round(amt * bps / 10000.0)
            val name = l.s("title") + (l.s("language").takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "")
            c.drawText("${i + 1}", cols[0], pg.y, body)
            c.drawText(fit(name, body, cols[2] - cols[1] - 8f), cols[1], pg.y, body)
            c.drawText(fit(l.s("supplier_code").ifBlank { l.s("hsn").takeIf { it.isNotBlank() }?.let { "HSN $it" } ?: "" }, body, 60f), cols[2], pg.y, body)
            c.drawText("$q ${l.s("uom").takeIf { it.isNotBlank() && it != "Nos" } ?: ""}".trim(), cols[3], pg.y, body)
            c.drawText(rupees(rate), cols[4], pg.y, body)
            c.drawText(pct(bps), cols[5], pg.y, body)
            right(c, rupees(amt), cols[6], pg.y, body)
            pg.y += 15f
        }
        pg.need(80f) {}
        c = pg.c!!
        c.drawLine(M, pg.y, W - M, pg.y, thin); pg.y += 16f
        c.drawText("${lines.size} lines • ${lines.sumOf { it.optInt("quantity") }} pieces", M, pg.y, head)
        right(c, "Goods  " + rupees(goods), W - M, pg.y, body); pg.y += 14f
        if (tax > 0) { right(c, "GST  " + rupees(tax), W - M, pg.y, body); pg.y += 14f }
        right(c, "Total  " + rupees(goods + tax), W - M, pg.y, head)
        pg.y += 24f
        o.s("notes").takeIf { it.isNotBlank() }?.let { pg.need(30f) {}; pg.c!!.drawText(fit("Notes: $it", body, W - 2 * M), M, pg.y, body); pg.y += 20f }
        pg.need(70f) {}
        c = pg.c!!
        c.drawText("Please send the bill with the goods and quote $label on it. Our GSTIN: 37AAATI0017P2ZL.", M, pg.y, small); pg.y += 44f
        c.drawLine(W - M - 170f, pg.y, W - M, pg.y, thin)
        c.drawText("Authorised signature", W - M - 170f, pg.y + 12f, small)
        pg.finish()
        return save(context, doc, "$label.pdf")
    }

    /** Goods received note for one bill: three identical pages for BBT, Security and Accounts. [order] is null for a bill without an order. */
    fun grnPdf(context: Context, sup: JSONObject, order: JSONObject?, bill: JSONObject): File {
        val lines = bill.optJSONArray("lines").objects()
        val label = bill.s("grn_label")
        val poLabel = order?.s("po_label").orEmpty()
        val doc = PdfDocument()
        val pg = Pager(doc, "$label${if (poLabel.isNotBlank()) " • $poLabel" else ""} • BBT Tirupati")
        val taxed = bill.s("invoice_type") == "tax_invoice"
        // item, on bill, good, damaged, rate, GST, amount
        val cols = floatArrayOf(M, M + 205f, M + 255f, M + 300f, M + 355f, M + 415f, W - M)
        val typeName = when (bill.s("invoice_type")) { "bill_of_supply" -> "Bill of supply"; "invoice" -> "Invoice"; else -> "Tax invoice" }
        for (copy in listOf("BBT copy", "Security copy", "Accounts copy")) {
            fun tableHead() {
                val c = pg.c!!
                c.drawText("Book / item", cols[0], pg.y, head); c.drawText("On bill", cols[1], pg.y, head); c.drawText("Good", cols[2], pg.y, head)
                c.drawText("Damaged", cols[3], pg.y, head); c.drawText("Rate", cols[4], pg.y, head); c.drawText("GST", cols[5], pg.y, head)
                right(c, "Amount", cols[6], pg.y, head)
                pg.y += 6f; c.drawLine(M, pg.y, W - M, pg.y, thin); pg.y += 14f
            }
            var c = pg.newPage()
            pg.y = brand(c, pg.y, "Goods received note", "$label • $copy")
            val top = pg.y
            val left = block(c, M, top, "Supplier", listOf(sup.s("name"), sup.s("gstin").takeIf { it.isNotBlank() }?.let { "GSTIN $it" }.orEmpty(), sup.s("phone"),
                listOf(sup.s("bank_name"), sup.s("bank_account_number"), sup.s("bank_ifsc")).filter { it.isNotBlank() }.joinToString(" • ")), 250f)
            val rightY = block(c, M + 280f, top, typeName, listOf(
                "No. " + bill.s("bill_no") + " dated " + prettyDate(bill.s("bill_date")),
                (if (poLabel.isNotBlank()) "Order $poLabel" else "No order (direct bill)") + (bill.s("location_name").takeIf { it.isNotBlank() }?.let { " • $it" } ?: ""),
                listOf(bill.s("transporter"), bill.s("lr_no").takeIf { it.isNotBlank() }?.let { "LR $it" } ?: "", bill.s("lr_date").takeIf { it.isNotBlank() }?.let { "sent " + prettyDate(it) } ?: "",
                    when (bill.s("freight_terms")) { "paid" -> "freight paid"; "to_pay" -> "freight to pay"; else -> "" }).filter { it.isNotBlank() }.joinToString(" • "),
                "Checked in " + prettyDate(bill.s("received_on")) + " by " + bill.s("created_by_name"),
                bill.s("due_date").takeIf { it.isNotBlank() }?.let { "Pay by " + prettyDate(it) }.orEmpty()), 235f)
            pg.y = maxOf(left, rightY) + 14f
            tableHead()
            lines.forEach { l ->
                pg.need(16f) { tableHead() }
                c = pg.c!!
                val billed = l.optInt("billedQty"); val good = l.optInt("receivedQty"); val bad = l.optInt("damagedQty")
                val rate = l.optLong("unitCostPaise"); val amt = billed * rate
                val off = billed != good || bad > 0
                val name = l.s("title") + (l.s("language").takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "") + (l.s("supplierCode").takeIf { it.isNotBlank() }?.let { " [$it]" } ?: "")
                c.drawText(fit(name, body, cols[1] - cols[0] - 8f), cols[0], pg.y, body)
                c.drawText("$billed", cols[1], pg.y, body)
                c.drawText("$good", cols[2], pg.y, if (off) red else body)
                c.drawText(if (bad > 0) "$bad" else "-", cols[3], pg.y, if (bad > 0) red else body)
                c.drawText(rupees(rate), cols[4], pg.y, body)
                c.drawText(if (taxed) pct(l.optInt("taxRateBps")) else "-", cols[5], pg.y, body)
                right(c, rupees(amt), cols[6], pg.y, body)
                pg.y += 13f
                l.s("note").takeIf { it.isNotBlank() }?.let { c.drawText(fit("   $it", small, W - 2 * M), cols[0], pg.y, small); pg.y += 12f }
                pg.y += 2f
            }
            pg.need(170f) {}
            c = pg.c!!
            c.drawLine(M, pg.y, W - M, pg.y, thin); pg.y += 16f
            val books = lines.filter { it.s("bookId").isNotBlank() }.sumOf { it.optInt("receivedQty") }
            c.drawText(if (bill.optBoolean("add_to_stock", true)) "Good copies added to stock: $books" else "Old bill: not added to stock", M, pg.y, head)
            val rows = buildList {
                add("Goods" to bill.optLong("goods_paise"))
                if (bill.optLong("igst_paise") > 0) add("IGST" to bill.optLong("igst_paise"))
                if (bill.optLong("cgst_paise") > 0) add("CGST" to bill.optLong("cgst_paise"))
                if (bill.optLong("sgst_paise") > 0) add("SGST" to bill.optLong("sgst_paise"))
                if (bill.optLong("freight_paise") > 0) add("Freight" to bill.optLong("freight_paise"))
                if (bill.optLong("other_paise") > 0) add("Other" to bill.optLong("other_paise"))
                if (bill.optLong("round_off_paise") != 0L) add("Round off" to bill.optLong("round_off_paise"))
            }
            rows.forEach { (k, v) -> right(c, "$k  " + rupees(v), W - M, pg.y, body); pg.y += 13f }
            val counted = rows.sumOf { it.second }
            val amount = bill.optLong("amount_paise")
            right(c, "Bill amount  " + rupees(amount), W - M, pg.y, head); pg.y += 14f
            if (amount != counted) { c.drawText("Counted value " + rupees(counted) + " differs from the bill amount", M, pg.y, red); pg.y += 14f }
            bill.optJSONArray("extra").objects().forEach { x -> c.drawText(fit(x.s("label") + ": " + x.s("value"), small, W - 2 * M), M, pg.y, small); pg.y += 11f }
            bill.s("notes").takeIf { it.isNotBlank() }?.let { c.drawText(fit("Notes: $it", body, W - 2 * M), M, pg.y, body); pg.y += 14f }
            pg.y += 40f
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
