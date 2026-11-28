package com.iskcon.bbt.domain

enum class UserRole { ADMIN, SELLER }

enum class MovementType {
    RECEIVE, TRANSFER_OUT, TRANSFER_IN, SALE, RETURN, ADJUST
}

data class Book(
    val id: String,
    val title: String,
    val language: String,
    val sku: String,
    val pricePaise: Int,
    val category: String
)

data class LocationStock(
    val locationId: String,
    val locationName: String,
    val bookId: String,
    val qty: Int
)

data class Stall(
    val id: String,
    val name: String,
    val area: String,
    val volunteer: String,
    val isOnline: Boolean
)

data class CartLine(
    val book: Book,
    val qty: Int
) {
    val lineTotalPaise: Int get() = book.pricePaise * qty
}

data class SaleRecord(
    val id: String,
    val stallId: String,
    val lines: List<CartLine>,
    val paymentMode: String,
    val createdAtEpochMs: Long,
    val synced: Boolean
) {
    val totalPaise: Int get() = lines.sumOf { it.lineTotalPaise }
}

data class TransferRequest(
    val id: String,
    val fromLocation: String,
    val toLocation: String,
    val bookTitle: String,
    val qty: Int,
    val status: String
)

data class DashboardStats(
    val godownBooks: Int,
    val stallBooks: Int,
    val todaySalesPaise: Int,
    val activeStalls: Int,
    val pendingTransfers: Int,
    val offlineSales: Int
)
