package com.iskcon.bbt.ui.screens.live

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection

/** Live or test server, chosen by the build flavor (prod / staging). */
val LIVE_API_BASE: String = com.iskcon.bbt.BuildConfig.API_BASE
/** The website of the same server: store, staff registration and policy pages. */
val LIVE_WEB_BASE: String = LIVE_API_BASE.replace("://api.", "://")

class ApiError(val status: Int, val body: String = "") : Exception(
    when {
        status == 401 && body.contains("Invalid credentials", ignoreCase = true) ->
            "Invalid username or password"
        status == 401 -> "Session expired or unauthorized (HTTP 401)"
        status == 403 -> "Not allowed for this account (HTTP 403)"
        status == 429 -> "Too many login attempts; wait a minute and retry"
        body.isNotBlank() -> {
            val msg = runCatching { JSONObject(body).optString("message") }.getOrNull().orEmpty()
            if (msg.isNotBlank()) "$msg (HTTP $status)" else "Server rejected request (HTTP $status)"
        }
        else -> "Server rejected request (HTTP $status)"
    }
)

/** Without internet people see plain words, not the network's own message. */
private inline fun <T> online(work: () -> T): T = try { work() } catch (e: java.io.IOException) {
    throw java.io.IOException("No internet. Check the network and try again.", e)
}

suspend fun request(path: String, token: String = "", body: JSONObject? = null): String =
    withContext(Dispatchers.IO) { online {
        val c = URL(LIVE_API_BASE + path).openConnection() as HttpsURLConnection
        try {
            c.connectTimeout = 15000
            c.readTimeout = 15000
            c.instanceFollowRedirects = false
            if (token.isNotEmpty()) c.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val status = c.responseCode
            if (status !in 200..299) {
                val err = (c.errorStream ?: c.inputStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw ApiError(status, err)
            }
            c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    } }

/** GET raw bytes (attendance photos). */
suspend fun requestBytes(path: String, token: String): ByteArray =
    withContext(Dispatchers.IO) { online {
        val c = URL(LIVE_API_BASE + path).openConnection() as HttpsURLConnection
        try {
            c.connectTimeout = 15000
            c.readTimeout = 20000
            c.instanceFollowRedirects = false
            if (token.isNotEmpty()) c.setRequestProperty("Authorization", "Bearer $token")
            val status = c.responseCode
            if (status !in 200..299) throw ApiError(status, (c.errorStream ?: c.inputStream)?.bufferedReader()?.use { it.readText() }.orEmpty())
            c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    } }

fun rows(s: String): List<JSONObject> {
    val a = JSONArray(s)
    return (0 until a.length()).map { a.getJSONObject(it) }
}

fun formatRupees(paise: Long): String {
    val rupees = paise / 100.0
    return if (rupees == rupees.toLong().toDouble()) "₹%,d".format(rupees.toLong())
    else "₹%,.2f".format(rupees)
}

fun formatRupees(paise: Int): String = formatRupees(paise.toLong())

fun queryPath(path: String, params: Map<String, String?>): String {
    val parts = params.filterValues { !it.isNullOrBlank() }
        .map { (k, v) -> "$k=${URLEncoder.encode(v, Charsets.UTF_8.name())}" }
    if (parts.isEmpty()) return path
    val sep = if (path.contains("?")) "&" else "?"
    return path + sep + parts.joinToString("&")
}

fun jsonArrayIds(arr: JSONArray?): Set<String> {
    if (arr == null) return emptySet()
    return (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { id -> id.isNotBlank() } }.toSet()
}

fun effectivePricePaise(stockRow: JSONObject): Int {
    if (stockRow.has("effective_price_paise")) return stockRow.optInt("effective_price_paise")
    if (stockRow.has("effectivePricePaise")) return stockRow.optInt("effectivePricePaise")
    return stockRow.optInt("price_paise")
}

/** Maximum price of a title (stall stock or book row); 0 when it has only one price. */
fun maxPricePaise(row: JSONObject): Int = row.optInt("max_price_paise").takeIf { it > effectivePricePaise(row) } ?: 0
