package com.iskcon.bbt.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "books")
data class BookEntity(
    @PrimaryKey val id: String,
    val title: String,
    val language: String,
    val sku: String,
    val pricePaise: Int,
    val category: String,
    val barcode: String? = null
)

@Entity(tableName = "stalls")
data class StallEntity(
    @PrimaryKey val id: String,
    val name: String,
    val area: String,
    val volunteer: String,
    val isOnline: Boolean
)

@Entity(
    tableName = "inventory_stock",
    primaryKeys = ["locationId", "bookId"]
)
data class StockEntity(
    val locationId: String,
    val locationName: String,
    val bookId: String,
    val qty: Int
)

@Entity(tableName = "sales")
data class SaleEntity(
    @PrimaryKey val id: String,
    val stallId: String,
    val paymentMode: String,
    val createdAtEpochMs: Long,
    val synced: Boolean
)

@Entity(
    tableName = "sale_lines",
    primaryKeys = ["saleId", "bookId"],
    indices = [Index("saleId")]
)
data class SaleLineEntity(
    val saleId: String,
    val bookId: String,
    val titleSnapshot: String,
    val languageSnapshot: String,
    val skuSnapshot: String,
    val barcodeSnapshot: String?,
    val categorySnapshot: String,
    val unitPricePaise: Int,
    val qty: Int
)

@Entity(tableName = "transfers")
data class TransferEntity(
    @PrimaryKey val id: String,
    val fromLocation: String,
    val toLocation: String,
    val bookTitle: String,
    val qty: Int,
    val status: String,
    val bookId: String,
    val fromLocationId: String,
    val toLocationId: String,
    val receivedQty: Int,
    val createdAtEpochMs: Long
)

@Entity(tableName = "inventory_movements")
data class MovementEntity(
    @PrimaryKey val id: String,
    val bookId: String,
    val type: String,
    val quantity: Int,
    val fromLocationId: String?,
    val toLocationId: String?,
    val referenceId: String?,
    val createdAtEpochMs: Long
)
