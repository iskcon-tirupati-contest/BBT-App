package com.iskcon.bbt.data

import com.iskcon.bbt.domain.Book
import com.iskcon.bbt.domain.CartLine
import com.iskcon.bbt.domain.DashboardStats
import com.iskcon.bbt.domain.InventoryMovement
import com.iskcon.bbt.domain.InventoryRules
import com.iskcon.bbt.domain.LocationStock
import com.iskcon.bbt.domain.MovementType
import com.iskcon.bbt.domain.SaleRecord
import com.iskcon.bbt.domain.Stall
import com.iskcon.bbt.domain.TransferRequest
import com.iskcon.bbt.domain.UserRole
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/**
 * Temporary in-memory repository for the UI prototype.
 *
 * IMPORTANT: this is not production persistence. Room + an idempotent API outbox
 * will replace this implementation in the persistence/sync milestone.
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
        Book("b10", "Beyond Birth & Death", "English", "BBT-BBD-EN", 8000, "Intro")
    )

    private val stalls = listOf(
        Stall("s1", "Temple Counter", "Main Complex", "Rādhā Dāsa", true),
        Stall("s2", "Railway Stall", "Tirupati Station", "Gopāl Dāsa", true),
        Stall("s3", "Alipiri Gate", "Alipiri", "Yaśodā Devī", false),
        Stall("s4", "Kapila Tīrtha", "Kapila Area", "Nanda Dāsa", true),
        Stall("s5", "SV University", "Campus", "Bhadra Devī", true)
    )

    // Fixed, visibly-labelled prototype quantities. No random stock is generated.
    private val _stock = MutableStateFlow(
        buildList {
            books.forEachIndexed { index, book ->
                add(LocationStock("godown", "Central Godown", book.id, 100 + (index * 10)))
                stalls.forEachIndexed { stallIndex, stall ->
                    add(LocationStock(stall.id, stall.name, book.id, 20 + ((index + stallIndex) % 6) * 5))
                }
            }
        }
    )
    val stock: StateFlow<List<LocationStock>> = _stock.asStateFlow()

    private val _sales = MutableStateFlow<List<SaleRecord>>(emptyList())
    val sales: StateFlow<List<SaleRecord>> = _sales.asStateFlow()

    private val _transfers = MutableStateFlow<List<TransferRequest>>(emptyList())
    val transfers: StateFlow<List<TransferRequest>> = _transfers.asStateFlow()

    private val _movements = MutableStateFlow<List<InventoryMovement>>(emptyList())
    val movements: StateFlow<List<InventoryMovement>> = _movements.asStateFlow()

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
        _activeStallId.value = if (stalls.any { it.id == stallId }) stallId else "s1"
        _cart.value = emptyList()
    }

    fun logout() {
        _role.value = null
        _cart.value = emptyList()
    }

    fun dashboardStats(): DashboardStats {
        val stockNow = _stock.value
        val today = LocalDate.now()
        val zone = ZoneId.systemDefault()
        val todaySales = _sales.value.filter {
            Instant.ofEpochMilli(it.createdAtEpochMs).atZone(zone).toLocalDate() == today
        }
        return DashboardStats(
            godownBooks = stockNow.filter { it.locationId == "godown" }.sumOf { it.qty },
            stallBooks = stockNow.filter { it.locationId != "godown" }.sumOf { it.qty },
            todaySalesPaise = todaySales.sumOf { it.totalPaise },
            activeStalls = stalls.count { it.isOnline },
            pendingTransfers = _transfers.value.count { it.status != "Received" },
            offlineSales = _sales.value.count { !it.synced }
        )
    }

    fun stockFor(locationId: String): List<Pair<Book, Int>> =
        _stock.value.filter { it.locationId == locationId }
            .mapNotNull { row -> book(row.bookId)?.let { it to row.qty } }
            .sortedBy { it.first.title }

    fun availableQty(locationId: String, bookId: String): Int =
        _stock.value.firstOrNull { it.locationId == locationId && it.bookId == bookId }?.qty ?: 0

    @Synchronized
    fun addToCart(bookId: String): Boolean {
        val selectedBook = book(bookId) ?: return false
        val currentQty = _cart.value.firstOrNull { it.book.id == bookId }?.qty ?: 0
        if (currentQty + 1 > availableQty(_activeStallId.value, bookId)) return false
        _cart.update { current ->
            val existing = current.find { it.book.id == bookId }
            if (existing == null) current + CartLine(selectedBook, 1)
            else current.map { if (it.book.id == bookId) it.copy(qty = it.qty + 1) else it }
        }
        return true
    }

    @Synchronized
    fun changeCartQty(bookId: String, qty: Int): Boolean {
        if (qty > availableQty(_activeStallId.value, bookId)) return false
        _cart.update { current ->
            if (qty <= 0) current.filterNot { it.book.id == bookId }
            else current.map { if (it.book.id == bookId) it.copy(qty = qty) else it }
        }
        return true
    }

    fun clearCart() {
        _cart.value = emptyList()
    }

    @Synchronized
    fun checkout(paymentMode: String): SaleRecord? {
        val lines = _cart.value
        if (lines.isEmpty() || paymentMode !in setOf("CASH", "UPI")) return null

        val stallId = _activeStallId.value
        val requested = lines.associate { it.book.id to it.qty }
        val available = _stock.value.filter { it.locationId == stallId }.associate { it.bookId to it.qty }
        if (!InventoryRules.canFulfilSale(requested, available)) return null

        _stock.update { rows ->
            rows.map { row ->
                val sold = if (row.locationId == stallId) requested[row.bookId] ?: 0 else 0
                if (sold == 0) row else row.copy(qty = row.qty - sold)
            }
        }

        val now = System.currentTimeMillis()
        val sale = SaleRecord(UUID.randomUUID().toString(), stallId, lines, paymentMode, now, false)
        _sales.update { listOf(sale) + it }
        lines.forEach { line ->
            recordMovement(
                bookId = line.book.id,
                type = MovementType.SALE,
                quantity = line.qty,
                fromLocationId = stallId,
                toLocationId = null,
                referenceId = sale.id,
                at = now
            )
        }
        _cart.value = emptyList()
        return sale
    }

    @Synchronized
    fun receiveToGodown(bookId: String, qty: Int): Boolean {
        if (book(bookId) == null || qty <= 0) return false
        updateStock("godown", bookId, qty)
        recordMovement(bookId, MovementType.RECEIVE, qty, null, "godown", null)
        return true
    }

    /** Dispatches stock out of the godown. The stall receives it only on confirmation. */
    @Synchronized
    fun issueToStall(bookId: String, stallId: String, qty: Int): Boolean {
        if (book(bookId) == null || stalls.none { it.id == stallId } || qty <= 0) return false
        if (availableQty("godown", bookId) < qty) return false

        val transferId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        _stock.update { rows ->
            rows.map { row ->
                if (row.locationId == "godown" && row.bookId == bookId) row.copy(qty = row.qty - qty)
                else row
            }
        }
        val stall = stalls.first { it.id == stallId }
        val selectedBook = book(bookId)!!
        _transfers.update {
            listOf(
                TransferRequest(
                    id = transferId,
                    fromLocation = "Central Godown",
                    toLocation = stall.name,
                    bookTitle = selectedBook.title,
                    qty = qty,
                    status = "In Transit",
                    bookId = bookId,
                    fromLocationId = "godown",
                    toLocationId = stallId
                )
            ) + it
        }
        recordMovement(bookId, MovementType.TRANSFER_OUT, qty, "godown", "transit:$transferId", transferId, now)
        return true
    }

    /** Records a physical receipt; receiving fewer books leaves the balance in transit. */
    @Synchronized
    fun approveTransfer(id: String, receivedNow: Int? = null): Boolean {
        val transfer = _transfers.value.firstOrNull { it.id == id } ?: return false
        val quantity = receivedNow ?: transfer.remainingQty
        if (!InventoryRules.canReceiveTransfer(transfer.qty, transfer.receivedQty, quantity)) return false

        val cumulativeReceived = transfer.receivedQty + quantity
        updateStock(transfer.toLocationId, transfer.bookId, quantity)
        _transfers.update { list ->
            list.map {
                if (it.id == id) it.copy(
                    receivedQty = cumulativeReceived,
                    status = InventoryRules.transferStatus(it.qty, cumulativeReceived)
                ) else it
            }
        }
        recordMovement(
            transfer.bookId,
            MovementType.TRANSFER_IN,
            quantity,
            "transit:$id",
            transfer.toLocationId,
            id
        )
        return true
    }

    private fun updateStock(locationId: String, bookId: String, delta: Int) {
        _stock.update { rows ->
            var found = false
            val updated = rows.map { row ->
                if (row.locationId == locationId && row.bookId == bookId) {
                    found = true
                    row.copy(qty = row.qty + delta)
                } else row
            }
            if (found) updated else updated + LocationStock(
                locationId,
                stalls.firstOrNull { it.id == locationId }?.name ?: "Central Godown",
                bookId,
                delta
            )
        }
    }

    private fun recordMovement(
        bookId: String,
        type: MovementType,
        quantity: Int,
        fromLocationId: String?,
        toLocationId: String?,
        referenceId: String?,
        at: Long = System.currentTimeMillis()
    ) {
        _movements.update {
            listOf(
                InventoryMovement(
                    UUID.randomUUID().toString(),
                    bookId,
                    type,
                    quantity,
                    fromLocationId,
                    toLocationId,
                    referenceId,
                    at
                )
            ) + it
        }
    }

    companion object {
        const val DATA_MODE_LABEL = "DEMO DATA · device-only · not synced"
        @Volatile private var instance: BbtRepository? = null

        fun get(): BbtRepository =
            instance ?: synchronized(this) {
                instance ?: BbtRepository().also { instance = it }
            }
    }
}
