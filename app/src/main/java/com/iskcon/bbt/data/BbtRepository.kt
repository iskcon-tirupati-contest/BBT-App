package com.iskcon.bbt.data

import android.content.Context
import com.iskcon.bbt.data.local.BbtDatabase
import com.iskcon.bbt.data.local.BookEntity
import com.iskcon.bbt.data.local.MovementEntity
import com.iskcon.bbt.data.local.SaleEntity
import com.iskcon.bbt.data.local.SaleLineEntity
import com.iskcon.bbt.data.local.StallEntity
import com.iskcon.bbt.data.local.StockEntity
import com.iskcon.bbt.data.local.TransferEntity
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/**
 * Local-first repository. Room is the durable source for device-local prototype
 * records. The server API and outbox will be introduced in the next milestone.
 */
class BbtRepository private constructor(context: Context) {
    private val dao = BbtDatabase.get(context).bbtDao()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val saleMutex = Mutex()

    private val seedBooks = listOf(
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
    private val seedStalls = listOf(
        Stall("s1", "Temple Counter", "Main Complex", "Rādhā Dāsa", true),
        Stall("s2", "Railway Stall", "Tirupati Station", "Gopāl Dāsa", true),
        Stall("s3", "Alipiri Gate", "Alipiri", "Yaśodā Devī", false),
        Stall("s4", "Kapila Tīrtha", "Kapila Area", "Nanda Dāsa", true),
        Stall("s5", "SV University", "Campus", "Bhadra Devī", true)
    )

    private val _books = MutableStateFlow<List<Book>>(emptyList())
    private val _stalls = MutableStateFlow<List<Stall>>(emptyList())
    private val _stock = MutableStateFlow<List<LocationStock>>(emptyList())
    private val _sales = MutableStateFlow<List<SaleRecord>>(emptyList())
    private val _transfers = MutableStateFlow<List<TransferRequest>>(emptyList())
    private val _movements = MutableStateFlow<List<InventoryMovement>>(emptyList())
    private val _ready = MutableStateFlow(false)

    val stock: StateFlow<List<LocationStock>> = _stock.asStateFlow()
    val sales: StateFlow<List<SaleRecord>> = _sales.asStateFlow()
    val transfers: StateFlow<List<TransferRequest>> = _transfers.asStateFlow()
    val movements: StateFlow<List<InventoryMovement>> = _movements.asStateFlow()
    val ready: StateFlow<Boolean> = _ready.asStateFlow()
    val catalogState: StateFlow<List<Book>> = _books.asStateFlow()
    val stallsState: StateFlow<List<Stall>> = _stalls.asStateFlow()

    private val _role = MutableStateFlow<UserRole?>(null)
    val role: StateFlow<UserRole?> = _role.asStateFlow()
    private val _activeStallId = MutableStateFlow("s1")
    val activeStallId: StateFlow<String> = _activeStallId.asStateFlow()
    private val _cart = MutableStateFlow<List<CartLine>>(emptyList())
    val cart: StateFlow<List<CartLine>> = _cart.asStateFlow()

    init {
        scope.launch {
            val initialStock = buildList {
                seedBooks.forEachIndexed { index, book ->
                    add(StockEntity("godown", "Central Godown", book.id, 100 + index * 10))
                    seedStalls.forEachIndexed { stallIndex, stall ->
                        add(StockEntity(stall.id, stall.name, book.id, 20 + ((index + stallIndex) % 6) * 5))
                    }
                }
            }
            val seedTime = System.currentTimeMillis()
            dao.seedIfEmpty(
                seedBooks.map { it.toEntity() },
                seedStalls.map { it.toEntity() },
                initialStock,
                initialStock.map { row ->
                    MovementEntity(
                        "opening:${row.locationId}:${row.bookId}",
                        row.bookId,
                        MovementType.OPENING_BALANCE.name,
                        row.qty,
                        null,
                        row.locationId,
                        "sample-opening-balance",
                        seedTime
                    )
                }
            )
            refreshFromDatabase()
            _ready.value = true
        }
    }

    fun catalog(): List<Book> = _books.value
    fun stalls(): List<Stall> = _stalls.value
    fun book(id: String): Book? = _books.value.find { it.id == id }

    fun login(role: UserRole, stallId: String = "s1") {
        _role.value = role
        _activeStallId.value = if (_stalls.value.any { it.id == stallId }) stallId else "s1"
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
            activeStalls = _stalls.value.count { it.isOnline },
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
        if (!_ready.value) return false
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

    suspend fun checkout(paymentMode: String): SaleRecord? = saleMutex.withLock {
        val lines = _cart.value
        if (!_ready.value || lines.isEmpty() || paymentMode !in setOf("CASH", "UPI")) return@withLock null
        val stallId = _activeStallId.value
        val now = System.currentTimeMillis()
        val saleId = UUID.randomUUID().toString()
        val sale = SaleRecord(saleId, stallId, lines, paymentMode, now, false)

        try {
            dao.recordSale(
                SaleEntity(saleId, stallId, paymentMode, now, false),
                lines.map { line ->
                    SaleLineEntity(
                        saleId,
                        line.book.id,
                        line.book.title,
                        line.book.language,
                        line.book.sku,
                        line.book.barcode,
                        line.book.category,
                        line.book.pricePaise,
                        line.qty
                    )
                },
                lines.map { line ->
                    MovementEntity(
                        UUID.randomUUID().toString(),
                        line.book.id,
                        MovementType.SALE.name,
                        line.qty,
                        stallId,
                        null,
                        saleId,
                        now
                    )
                }
            )
            _cart.value = emptyList()
            refreshFromDatabase()
            sale
        } catch (_: Exception) {
            null
        }
    }

    suspend fun receiveToGodown(bookId: String, qty: Int): Boolean {
        if (!_ready.value || book(bookId) == null || qty <= 0) return false
        return try {
            dao.receiveIntoLocation(
                "godown",
                "Central Godown",
                bookId,
                qty,
                MovementEntity(
                    UUID.randomUUID().toString(),
                    bookId,
                    MovementType.RECEIVE.name,
                    qty,
                    null,
                    "godown",
                    null,
                    System.currentTimeMillis()
                )
            )
            refreshFromDatabase()
            true
        } catch (_: Exception) {
            false
        }
    }

    suspend fun issueToStall(bookId: String, stallId: String, qty: Int): Boolean {
        if (!_ready.value || book(bookId) == null) return false
        val stall = _stalls.value.firstOrNull { it.id == stallId } ?: return false
        if (qty <= 0) return false
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        return try {
            dao.dispatchTransfer(
                TransferEntity(
                    id,
                    "Central Godown",
                    stall.name,
                    book(bookId)!!.title,
                    qty,
                    "In Transit",
                    bookId,
                    "godown",
                    stallId,
                    0,
                    now
                ),
                MovementEntity(
                    UUID.randomUUID().toString(),
                    bookId,
                    MovementType.TRANSFER_OUT.name,
                    qty,
                    "godown",
                    "transit:$id",
                    id,
                    now
                )
            )
            refreshFromDatabase()
            true
        } catch (_: Exception) {
            false
        }
    }

    suspend fun approveTransfer(id: String, receivedNow: Int? = null): Boolean {
        if (!_ready.value) return false
        val transfer = _transfers.value.firstOrNull { it.id == id } ?: return false
        val quantity = receivedNow ?: transfer.remainingQty
        if (!InventoryRules.canReceiveTransfer(transfer.qty, transfer.receivedQty, quantity)) return false
        return try {
            dao.receiveTransfer(
                id,
                quantity,
                MovementEntity(
                    UUID.randomUUID().toString(),
                    transfer.bookId,
                    MovementType.TRANSFER_IN.name,
                    quantity,
                    "transit:$id",
                    transfer.toLocationId,
                    id,
                    System.currentTimeMillis()
                )
            )
            refreshFromDatabase()
            true
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun refreshFromDatabase() {
        _books.value = dao.getBooks().map { it.toDomain() }
        _stalls.value = dao.getStalls().map { it.toDomain() }
        _stock.value = dao.getStock().map { it.toDomain() }
        _sales.value = dao.getSalesWithLines().map { row ->
            SaleRecord(
                row.sale.id,
                row.sale.stallId,
                row.lines.map { line ->
                    val book = Book(
                        line.bookId,
                        line.titleSnapshot,
                        line.languageSnapshot,
                        line.skuSnapshot,
                        line.unitPricePaise,
                        line.categorySnapshot,
                        line.barcodeSnapshot
                    )
                    CartLine(book, line.qty)
                },
                row.sale.paymentMode,
                row.sale.createdAtEpochMs,
                row.sale.synced
            )
        }
        _transfers.value = dao.getTransfers().map { it.toDomain() }
        _movements.value = dao.getMovements().map { it.toDomain() }
    }

    companion object {
        const val DATA_MODE_LABEL = "LOCAL DATABASE · device-only · not synced"
        @Volatile private var instance: BbtRepository? = null

        fun initialize(context: Context) {
            if (instance == null) {
                synchronized(this) {
                    if (instance == null) instance = BbtRepository(context.applicationContext)
                }
            }
        }

        fun get(): BbtRepository = checkNotNull(instance) {
            "BbtRepository must be initialized from BbtApp before the UI starts."
        }
    }
}

private fun Book.toEntity() = BookEntity(id, title, language, sku, pricePaise, category, barcode)
private fun BookEntity.toDomain() = Book(id, title, language, sku, pricePaise, category, barcode)
private fun Stall.toEntity() = StallEntity(id, name, area, volunteer, isOnline)
private fun StallEntity.toDomain() = Stall(id, name, area, volunteer, isOnline)
private fun StockEntity.toDomain() = LocationStock(locationId, locationName, bookId, qty)
private fun TransferEntity.toDomain() = TransferRequest(
    id, fromLocation, toLocation, bookTitle, qty, status,
    bookId, fromLocationId, toLocationId, receivedQty
)
private fun MovementEntity.toDomain() = InventoryMovement(
    id, bookId, MovementType.valueOf(type), quantity,
    fromLocationId, toLocationId, referenceId, createdAtEpochMs
)
