package com.iskcon.bbt.data.local

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert

data class SaleWithLines(
    @Embedded val sale: SaleEntity,
    @Relation(parentColumn = "id", entityColumn = "saleId")
    val lines: List<SaleLineEntity>
)

@Dao
abstract class BbtDao {
    @Query("SELECT * FROM books ORDER BY title")
    abstract suspend fun getBooks(): List<BookEntity>

    @Query("SELECT * FROM stalls ORDER BY name")
    abstract suspend fun getStalls(): List<StallEntity>

    @Query("SELECT * FROM inventory_stock ORDER BY locationName, bookId")
    abstract suspend fun getStock(): List<StockEntity>

    @Transaction
    @Query("SELECT * FROM sales ORDER BY createdAtEpochMs DESC")
    abstract suspend fun getSalesWithLines(): List<SaleWithLines>

    @Query("SELECT * FROM transfers ORDER BY createdAtEpochMs DESC")
    abstract suspend fun getTransfers(): List<TransferEntity>

    @Query("SELECT * FROM inventory_movements ORDER BY createdAtEpochMs DESC")
    abstract suspend fun getMovements(): List<MovementEntity>

    @Query("SELECT * FROM inventory_stock WHERE locationId = :locationId AND bookId = :bookId LIMIT 1")
    abstract suspend fun getStockRow(locationId: String, bookId: String): StockEntity?

    @Query("SELECT * FROM transfers WHERE id = :id LIMIT 1")
    abstract suspend fun getTransfer(id: String): TransferEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertBooks(rows: List<BookEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertStalls(rows: List<StallEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertStock(rows: List<StockEntity>)

    @Insert
    abstract suspend fun insertSale(sale: SaleEntity)

    @Insert
    abstract suspend fun insertSaleLines(lines: List<SaleLineEntity>)

    @Insert
    abstract suspend fun insertMovement(movement: MovementEntity)

    @Insert
    abstract suspend fun insertTransfer(transfer: TransferEntity)

    @Update
    abstract suspend fun updateTransfer(transfer: TransferEntity)

    @Upsert
    abstract suspend fun upsertStock(stock: StockEntity)

    @Query("""
        UPDATE inventory_stock
        SET qty = qty - :quantity
        WHERE locationId = :locationId AND bookId = :bookId AND qty >= :quantity
    """)
    abstract suspend fun decrementStock(locationId: String, bookId: String, quantity: Int): Int

    @Transaction
    open suspend fun recordSale(
        sale: SaleEntity,
        lines: List<SaleLineEntity>,
        movements: List<MovementEntity>
    ) {
        require(lines.isNotEmpty()) { "A sale must contain at least one line." }
        require(lines.all { it.qty > 0 }) { "Sale quantities must be positive." }
        lines.forEach { line ->
            check(decrementStock(sale.stallId, line.bookId, line.qty) == 1) {
                "Insufficient stock for ${line.titleSnapshot}."
            }
        }
        insertSale(sale)
        insertSaleLines(lines)
        movements.forEach { insertMovement(it) }
    }

    @Transaction
    open suspend fun dispatchTransfer(
        transfer: TransferEntity,
        movement: MovementEntity
    ) {
        require(transfer.qty > 0) { "Dispatch quantity must be positive." }
        check(decrementStock(transfer.fromLocationId, transfer.bookId, transfer.qty) == 1) {
            "Insufficient godown stock for this dispatch."
        }
        insertTransfer(transfer)
        insertMovement(movement)
    }

    @Transaction
    open suspend fun receiveTransfer(
        transferId: String,
        quantity: Int,
        movement: MovementEntity
    ) {
        require(quantity > 0) { "Receipt quantity must be positive." }
        val transfer = checkNotNull(getTransfer(transferId)) { "Transfer not found." }
        check(transfer.receivedQty + quantity <= transfer.qty) { "Receipt exceeds remaining transfer quantity." }

        val updatedReceived = transfer.receivedQty + quantity
        val updatedTransfer = transfer.copy(
            receivedQty = updatedReceived,
            status = when {
                updatedReceived == 0 -> "In Transit"
                updatedReceived < transfer.qty -> "Partially Received"
                else -> "Received"
            }
        )
        updateTransfer(updatedTransfer)

        val current = getStockRow(transfer.toLocationId, transfer.bookId)
        upsertStock(
            if (current == null) {
                StockEntity(
                    transfer.toLocationId,
                    transfer.toLocation,
                    transfer.bookId,
                    quantity
                )
            } else current.copy(qty = current.qty + quantity)
        )
        insertMovement(movement)
    }

    @Transaction
    open suspend fun receiveIntoLocation(
        locationId: String,
        locationName: String,
        bookId: String,
        quantity: Int,
        movement: MovementEntity
    ) {
        require(quantity > 0) { "Receipt quantity must be positive." }
        val current = getStockRow(locationId, bookId)
        upsertStock(
            if (current == null) StockEntity(locationId, locationName, bookId, quantity)
            else current.copy(qty = current.qty + quantity)
        )
        insertMovement(movement)
    }

    @Transaction
    open suspend fun seedIfEmpty(
        books: List<BookEntity>,
        stalls: List<StallEntity>,
        stock: List<StockEntity>,
        openingMovements: List<MovementEntity>
    ) {
        if (getBooks().isEmpty()) {
            insertBooks(books)
            insertStalls(stalls)
            insertStock(stock)
            openingMovements.forEach { insertMovement(it) }
        }
    }
}
