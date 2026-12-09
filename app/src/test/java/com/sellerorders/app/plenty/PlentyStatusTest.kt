package com.sellerorders.app.plenty

import org.junit.Assert.*
import org.junit.Test

class PlentyStatusTest {
    private fun o(s: Double?) = PlentyOrder(id = 1, statusId = s)

    @Test
    fun goodsIssueStatusIncludesSubStatuses() {
        assertTrue(o(7.0).hasStatus(7.0))
        assertTrue(o(7.1).hasStatus(7.0))
        assertFalse(o(8.0).hasStatus(7.0))
        assertFalse(o(null).hasStatus(7.0))
    }

    @Test
    fun giftCardNeedsExactSubStatus() {
        assertTrue(o(4.1).hasExactStatus(4.1))
        assertFalse(o(4.0).hasExactStatus(4.1))
        assertFalse(o(4.11).hasExactStatus(4.1))
        assertFalse(o(5.0).hasExactStatus(4.1))
    }
}
