package com.iskcon.bbt.data

import com.iskcon.bbt.domain.Book
import com.iskcon.bbt.domain.CartLine
import com.iskcon.bbt.domain.DashboardStats
import com.iskcon.bbt.domain.LocationStock
import com.iskcon.bbt.domain.SaleRecord
import com.iskcon.bbt.domain.Stall
import com.iskcon.bbt.domain.TransferRequest
import com.iskcon.bbt.domain.UserRole
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

/**
 * Offline-first style repository (local source of truth).
 * Replace with Room + sync engine when backend is ready — domain API stays the same.
 */
class BbtRepository private constructor() {

    private val books = listOf(
        Book("b1", "Bhagavad-gītā As It Is", "English", "BBT-BG-EN", 29900, "Scripture"),
        Book("b2", "Śrīmad-Bhāgavatam Set", "English", "BBT-SB-EN", 450000, "Scripture"),
        Book("b3", "Kṛṣṇa Book", "English", "BBT-KB-EN", 35000, "Līlā"),
        Book("b4", "Science of Self-Realization", "English", "BBT-SSR-EN", 15000, "Philosophy"),
        Book("b5", "Nectar of Devotion", "English", "BBT-NOD-EN", 22000, "Philosophy"),
        Book("b6", "Bhagavad-gītā", "Telugu", "BBT-BG-TE", 25000, "Scripture"),
        Book("b7", "Śrīmad-Bhāgavatam", "Telugu", "BBT-SB-TE", 18000, "Scripture"),
        Book("b8", "Chant and Be Happy", "English", "BBT-CBH-EN", 9900, "Intro"),
        Book("b9", "Perfect Questions Perfect Answers", "English", "BBT-PQPA-EN", 12000, "Intro"),
        Book("b10", "Beyond Birth & Death", "English", "BBT-BBD-EN", 8000, "Intro"),
    )

    private val stalls = listOf(
        Stall("s1", "Temple Counter", "Main Complex", "Rādhā Dāsa", true),
        Stall("s2", "Railway Stall", "Tirupati Station", "Gopāl Dāsa", true),
        Stall("s3", "Alipiri Gate", "Alipiri", "Yaśodā Devī", false),
        Stall("s4", "Kapila Tīrtha", "Kapila Area", "Nanda Dāsa", true),
        Stall("s5", "SV University", "Campus", "Bhadra Devī", true),
    )

    private val _stock = MutableStateFlow(
        buildList {
            books.forEach { book ->
                add(LocationStock("godown", "Central Godown", book.id, (80..420).random()))
                stalls.forEach { stall ->
                    add(LocationStock(stall.id, stall.name, book.id, (0..45).random()))
                }
            }
        }
    )
    val stock: StateFlow<List<LocationStock>> = _stock.asStateFlow()

    private val _sales = MutableStateFlow<List<SaleRecord>>(emptyList())
    val sales: StateFlow<List<SaleRecord>> = _sales.asStateFlow()

    private val _transfers = MutableStateFlow(
        listOf(
            TransferRequest("t1", "Central Godown", "Railway Stall", "Bhagavad-gītā As It Is", 20, "Pending"),
            TransferRequest("t2", "Central Godown", "SV University", "Chant and Be Happy", 40, "In Transit"),
            TransferRequest("t3", "Temple Counter", "Central Godown", "Kṛṣṇa Book", 5, "Returned"),
        )
    )
    val transfers: StateFlow<List<TransferRequest>> = _transfers.asStateFlow()

    private val _role = MutableStateFlow<UserRole?>(null)
    val role: StateFlow<UserRole?> = _role.asStateFlow()

    private val _activeStallId = MutableStateFlow("s1")
    val activeStallId: StateFlow<String> = _activeStallId.asStateFlow()

    private val _cart = MutableStateFlow<List<CartLine>>(emptyList())
    val cart: StateFlow<List<CartLine>> = _cart.asStateFlow()

    fun catalog(): List<Book> = books
    fun stalls(): List<Stall> = stalls
    fun book(id: String): Book? = books.find { it.id == id }

    fun login(role: UserRole, stallId: String = "s1") {
        _role.value = role
        _activeStallId.value = stallId
        _cart.value = emptyList()
    }

    fun logout() {
        _role.value = null
        _cart.value = emptyList()
    }

    fun dashboardStats(): DashboardStats {
        val stockNow = _stock.value
        val godown = stockNow.filter { it.locationId == "godown" }.sumOf { it.qty }
        val stallBooks = stockNow.filter { it.locationId != "godown" }.sumOf { it.qty }
        val today = _sales.value.sumOf { it.totalPaise }
        return DashboardStats(
            godownBooks = godown,
            stallBooks = stallBooks,
            todaySalesPaise = today,
            activeStalls = stalls.count { it.isOnline },
            pendingTransfers = _transfers.value.count { it.status == "Pending" || it.status == "In Transit" },
            offlineSales = _sales.value.count { !it.synced }
        )
    }

    fun stockFor(locationId: String): List<Pair<Book, Int>> {
        return _stock.value
            .filter { it.locationId == locationId }
            .mapNotNull { row -> book(row.bookId)?.let { it to row.qty } }
            .sortedBy { it.first.title }
    }

    fun addToCart(bookId: String) {
        val book = book(bookId) ?: return
        _cart.update { current ->
            val existing = current.find { it.book.id == bookId }
            if (existing == null) current + CartLine(book, 1)
            else current.map {
                if (it.book.id == bookId) it.copy(qty = it.qty + 1) else it
            }
        }
    }

    fun changeCartQty(bookId: String, qty: Int) {
        _cart.update { current ->
            if (qty <= 0) current.filterNot { it.book.id == bookId }
            else current.map { if (it.book.id == bookId) it.copy(qty = qty) else it }
        }
    }

    fun clearCart() {
        _cart.value = emptyList()
    }

    fun checkout(paymentMode: String): SaleRecord? {
        val lines = _cart.value
        if (lines.isEmpty()) return null
        val stallId = _activeStallId.value

        // Local stock reservation (offline ledger style)
        _stock.update { rows ->
            rows.map { row ->
                if (row.locationId != stallId) return@map row
                val sold = lines.find { it.book.id == row.bookId }?.qty ?: 0
                row.copy(qty = (row.qty - sold).coerceAtLeast(0))
            }
        }

        val sale = SaleRecord(
            id = UUID.randomUUID().toString(),
            stallId = stallId,
            lines = lines,
            paymentMode = paymentMode,
            createdAtEpochMs = System.currentTimeMillis(),
            synced = false
        )
        _sales.update { listOf(sale) + it }
        _cart.value = emptyList()
        return sale
    }

    fun approveTransfer(id: String) {
        _transfers.update { list ->
            list.map { if (it.id == id) it.copy(status = "Received") else it }
        }
    }

    fun receiveToGodown(bookId: String, qty: Int) {
        _stock.update { rows ->
            rows.map {
                if (it.locationId == "godown" && it.bookId == bookId) it.copy(qty = it.qty + qty)
                else it
            }
        }
    }

    fun issueToStall(bookId: String, stallId: String, qty: Int) {
        _stock.update { rows ->
            rows.map { row ->
                when {
                    row.locationId == "godown" && row.bookId == bookId ->
                        row.copy(qty = (row.qty - qty).coerceAtLeast(0))
                    row.locationId == stallId && row.bookId == bookId ->
                        row.copy(qty = row.qty + qty)
                    else -> row
                }
            }
        }
        val bookTitle = book(bookId)?.title ?: bookId
        val stallName = stalls.find { it.id == stallId }?.name ?: stallId
        _transfers.update {
            listOf(
                TransferRequest(
                    id = UUID.randomUUID().toString().take(8),
                    fromLocation = "Central Godown",
                    toLocation = stallName,
                    bookTitle = bookTitle,
                    qty = qty,
                    status = "In Transit"
                )
            ) + it
        }
    }

    companion object {
        @Volatile private var instance: BbtRepository? = null
        fun get(): BbtRepository =
            instance ?: synchronized(this) {
                instance ?: BbtRepository().also { instance = it }
            }
    }
}
