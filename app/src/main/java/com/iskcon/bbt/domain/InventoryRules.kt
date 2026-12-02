package com.iskcon.bbt.domain

/**
 * Pure inventory invariants shared by the app and its unit tests.
 * The backend must enforce the same rules inside database transactions.
 */
object InventoryRules {
    fun canFulfilSale(requested: Map<String, Int>, available: Map<String, Int>): Boolean {
        if (requested.isEmpty()) return false
        return requested.all { (bookId, quantity) ->
            quantity > 0 && quantity <= (available[bookId] ?: 0)
        }
    }

    fun canReceiveTransfer(dispatchedQty: Int, alreadyReceivedQty: Int, receivingNow: Int): Boolean {
        if (dispatchedQty <= 0 || alreadyReceivedQty < 0 || receivingNow <= 0) return false
        return alreadyReceivedQty + receivingNow <= dispatchedQty
    }

    fun transferStatus(dispatchedQty: Int, receivedQty: Int): String = when {
        receivedQty <= 0 -> "In Transit"
        receivedQty < dispatchedQty -> "Partially Received"
        else -> "Received"
    }
}
