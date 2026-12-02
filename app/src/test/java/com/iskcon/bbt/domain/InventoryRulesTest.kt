package com.iskcon.bbt.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InventoryRulesTest {

    @Test
    fun saleIsRejectedWhenAnyBookExceedsAvailableStock() {
        val requested = mapOf("gita" to 2, "krsna" to 4)
        val available = mapOf("gita" to 10, "krsna" to 3)

        assertFalse(InventoryRules.canFulfilSale(requested, available))
    }

    @Test
    fun saleIsAcceptedWhenAllRequestedQuantitiesAreAvailable() {
        assertTrue(
            InventoryRules.canFulfilSale(
                mapOf("gita" to 2, "krsna" to 3),
                mapOf("gita" to 2, "krsna" to 8)
            )
        )
    }

    @Test
    fun emptyOrNonPositiveSaleIsRejected() {
        assertFalse(InventoryRules.canFulfilSale(emptyMap(), emptyMap()))
        assertFalse(InventoryRules.canFulfilSale(mapOf("gita" to 0), mapOf("gita" to 5)))
        assertFalse(InventoryRules.canFulfilSale(mapOf("gita" to -1), mapOf("gita" to 5)))
    }

    @Test
    fun partialTransferReceiptCannotExceedDispatchQuantity() {
        assertTrue(InventoryRules.canReceiveTransfer(100, 0, 98))
        assertTrue(InventoryRules.canReceiveTransfer(100, 98, 2))
        assertFalse(InventoryRules.canReceiveTransfer(100, 98, 3))
    }

    @Test
    fun transferStatusReflectsPartialReceipt() {
        assertEquals("In Transit", InventoryRules.transferStatus(100, 0))
        assertEquals("Partially Received", InventoryRules.transferStatus(100, 98))
        assertEquals("Received", InventoryRules.transferStatus(100, 100))
    }
}
