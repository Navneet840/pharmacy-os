package com.example

import com.example.domain.models.Customer
import com.example.domain.models.Sale
import com.example.util.AllocatableSaleInput
import com.example.util.DuesEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DuesEngineTest {

    @Test
    fun normalizePhoneDigits_stripsCountryCodeAndPunctuation() {
        assertEquals("9876543210", DuesEngine.normalizePhoneDigits("+91 98765-43210"))
        assertEquals("9876543210", DuesEngine.normalizePhoneDigits("09876543210"))
        assertEquals("", DuesEngine.normalizePhoneDigits("   "))
    }

    @Test
    fun findMatchingCustomer_keepsDistinctWalkInsWithDifferentPhonesSeparate() {
        val walkInA = Customer(id = "c1", name = "Walk-in Customer", phone = "9876543210")
        val walkInNoPhone = Customer(id = "c2", name = "Walk-in Customer", phone = "")

        val matchSamePhone = DuesEngine.findMatchingCustomer(
            customers = listOf(walkInA, walkInNoPhone),
            customerName = "Walk-in Customer",
            customerPhone = "+91 98765 43210"
        )
        assertNotNull(matchSamePhone)
        assertEquals("c1", matchSamePhone?.id)

        val matchDifferentPhone = DuesEngine.findMatchingCustomer(
            customers = listOf(walkInA, walkInNoPhone),
            customerName = "Walk-in Customer",
            customerPhone = "9123456789"
        )
        assertNull(matchDifferentPhone)
    }

    @Test
    fun computeDuesOverview_reconcilesDriftExcludesReturnedAndGroupsUnlinked() {
        val ravi = Customer(id = "c1", name = "Ravi Medical", phone = "9999911111", balance = 100.0)
        val settled = Customer(id = "c2", name = "Clear Party", phone = "8888822222", balance = 0.0)

        val sales = listOf(
            // Linked to Ravi, due = 300 (greater than drifted balance 100)
            Sale(id = "s1", customerId = "c1", customerName = "Ravi Medical", totalAmount = 500.0, amountPaid = 200.0, status = "COMPLETED", timestamp = 1000L),
            // Legacy unlinked bill matching Ravi by phone, due = 150
            Sale(id = "s2", customerId = "", customerName = "Ravi", customerPhone = "+91 99999-11111", totalAmount = 150.0, amountPaid = 0.0, status = "COMPLETED", timestamp = 2000L),
            // Returned bill must be excluded from dues
            Sale(id = "s3", customerId = "c1", customerName = "Ravi Medical", totalAmount = 400.0, amountPaid = 0.0, status = "RETURNED", timestamp = 3000L),
            // Truly unlinked walk-in due bill = 250
            Sale(id = "s4", customerId = "", customerName = "Walk-in Customer", customerPhone = "7777733333", totalAmount = 250.0, amountPaid = 0.0, status = "COMPLETED", timestamp = 4000L)
        )

        val overview = DuesEngine.computeDuesOverview(listOf(ravi, settled), sales)
        val raviSummary = overview.accountByCustomerId["c1"]!!

        assertEquals(450.0, raviSummary.billsDueSum, 0.001)
        assertEquals(450.0, raviSummary.effectiveDue, 0.001)
        assertTrue(raviSummary.isDrifted)
        assertEquals(2, raviSummary.openBills.size)

        assertEquals(1, overview.pendingAccounts.size)
        assertEquals(1, overview.unlinkedDueBills.size)
        assertEquals("s4", overview.unlinkedDueBills.first().id)
        assertEquals(700.0, overview.totalPendingDues, 0.001)
        assertEquals(2, overview.totalPendingCount)
    }

    @Test
    fun planCustomerPaymentAllocation_targetFirstThenFifoAndReconcilesDriftedBalance() {
        val candidateSales = listOf(
            AllocatableSaleInput(id = "s_old", totalAmount = 200.0, amountPaid = 0.0, timestampMs = 100L, wasUnlinked = false, linkedToTargetCustomer = true),
            AllocatableSaleInput(id = "s_target", totalAmount = 300.0, amountPaid = 0.0, timestampMs = 300L, wasUnlinked = true, linkedToTargetCustomer = false),
            AllocatableSaleInput(id = "s_new", totalAmount = 150.0, amountPaid = 0.0, timestampMs = 500L, wasUnlinked = false, linkedToTargetCustomer = true)
        )

        // Stored balance drifted low (only 120 instead of 350 linked bills)
        // Paying 420 on target bill (300) should settle s_target completely and spill 120 into s_old (leaving 80 on s_old + 150 on s_new = 230 exact)
        val result = DuesEngine.planCustomerPaymentAllocation(
            paymentAmount = 420.0,
            targetSaleId = "s_target",
            currentStoredBalance = 120.0,
            candidateSales = candidateSales
        )

        assertEquals(2, result.saleUpdates.size)
        assertEquals("s_target", result.saleUpdates[0].saleId)
        assertEquals(300.0, result.saleUpdates[0].newAmountPaid, 0.001)
        assertTrue(result.saleUpdates[0].linkCustomer)

        assertEquals("s_old", result.saleUpdates[1].saleId)
        assertEquals(120.0, result.saleUpdates[1].newAmountPaid, 0.001)
        assertEquals(false, result.saleUpdates[1].linkCustomer)

        assertEquals(420.0, result.appliedToSales, 0.001)
        assertEquals(0.0, result.appliedToStandaloneBalance, 0.001)
        assertEquals(230.0, result.newCustomerBalance, 0.001)
    }

    @Test
    fun planCustomerPaymentAllocation_clearsStandaloneOpeningBalanceAfterBills() {
        val candidateSales = listOf(
            AllocatableSaleInput(id = "s1", totalAmount = 100.0, amountPaid = 0.0, timestampMs = 100L, wasUnlinked = false, linkedToTargetCustomer = true)
        )
        // Stored balance = 250 (100 from s1 + 150 standalone legacy opening balance)
        val result = DuesEngine.planCustomerPaymentAllocation(
            paymentAmount = 180.0,
            targetSaleId = null,
            currentStoredBalance = 250.0,
            candidateSales = candidateSales
        )

        assertEquals(100.0, result.appliedToSales, 0.001)
        assertEquals(80.0, result.appliedToStandaloneBalance, 0.001)
        assertEquals(70.0, result.newCustomerBalance, 0.001)
    }
}
