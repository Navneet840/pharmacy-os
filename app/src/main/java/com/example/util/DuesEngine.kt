package com.example.util

import com.example.domain.models.Customer
import com.example.domain.models.Sale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

data class CustomerDueSummary(
    val customer: Customer,
    val openBills: List<Sale>,
    val billsDueSum: Double,
    val effectiveDue: Double,
    val isDrifted: Boolean
)

data class DuesOverview(
    val accounts: List<CustomerDueSummary>,
    val pendingAccounts: List<CustomerDueSummary>,
    val unlinkedDueBills: List<Sale>,
    val totalPendingDues: Double,
    val totalPendingCount: Int,
    val accountByCustomerId: Map<String, CustomerDueSummary>
)

data class AllocatableSaleInput(
    val id: String,
    val totalAmount: Double,
    val amountPaid: Double,
    val timestampMs: Long,
    val wasUnlinked: Boolean,
    val linkedToTargetCustomer: Boolean
)

data class SaleAllocationUpdate(
    val saleId: String,
    val newAmountPaid: Double,
    val appliedAmount: Double,
    val linkCustomer: Boolean
)

data class PaymentAllocationResult(
    val saleUpdates: List<SaleAllocationUpdate>,
    val newCustomerBalance: Double,
    val appliedToSales: Double,
    val appliedToStandaloneBalance: Double
)

object DuesEngine {

    fun cleanMoney(value: Double): Double {
        val clamped = value.coerceAtLeast(0.0)
        return if (clamped < 0.01) 0.0 else round(clamped * 100.0) / 100.0
    }

    fun normalizePhoneDigits(raw: String?): String {
        val digits = raw.orEmpty().filter { it.isDigit() }
        if (digits.isEmpty()) return ""
        return if (digits.length > 10) digits.takeLast(10) else digits
    }

    fun isGenericWalkInName(raw: String?): Boolean {
        val n = raw.orEmpty().trim().lowercase()
        return n.isEmpty() ||
            n == "walk-in customer" ||
            n == "walk in customer" ||
            n == "walk-in" ||
            n == "walkin"
    }

    fun getSaleDueAmount(sale: Sale): Double {
        if (sale.status.isNotBlank() && sale.status != "COMPLETED") return 0.0
        return cleanMoney((sale.totalAmount - sale.amountPaid).coerceAtLeast(0.0))
    }

    fun findMatchingCustomer(
        customers: List<Customer>,
        customerName: String,
        customerPhone: String = ""
    ): Customer? {
        val cleanName = customerName.trim().lowercase()
        val normPhone = normalizePhoneDigits(customerPhone)

        if (normPhone.isNotEmpty()) {
            customers.firstOrNull { normalizePhoneDigits(it.phone) == normPhone }?.let { return it }
        }

        if (cleanName.isEmpty()) return null

        return customers.firstOrNull { c ->
            val cName = c.name.trim().lowercase()
            if (cName != cleanName) return@firstOrNull false
            val cPhone = normalizePhoneDigits(c.phone)
            if (normPhone.isNotEmpty() && cPhone.isNotEmpty() && cPhone != normPhone) return@firstOrNull false
            if (normPhone.isNotEmpty() && cPhone.isEmpty() && isGenericWalkInName(cleanName)) return@firstOrNull false
            if (normPhone.isEmpty() && cPhone.isNotEmpty() && isGenericWalkInName(cleanName)) return@firstOrNull false
            true
        }
    }

    fun doesSaleMatchCustomer(
        sale: Sale,
        customer: Customer,
        knownCustomerIds: Set<String>
    ): Boolean {
        if (sale.customerId.isNotBlank() && sale.customerId == customer.id) return true
        val isUnlinked = sale.customerId.isBlank() || sale.customerId !in knownCustomerIds
        if (!isUnlinked) return false

        val salePhone = normalizePhoneDigits(sale.customerPhone)
        val custPhone = normalizePhoneDigits(customer.phone)
        if (salePhone.isNotEmpty() && custPhone.isNotEmpty()) return salePhone == custPhone

        val saleName = sale.customerName.trim().lowercase()
        val custName = customer.name.trim().lowercase()
        if (saleName.isEmpty() || saleName != custName) return false

        if (salePhone.isNotEmpty() && custPhone.isEmpty() && isGenericWalkInName(saleName)) return false
        if (salePhone.isEmpty() && custPhone.isNotEmpty() && isGenericWalkInName(custName)) return false
        return true
    }

    fun computeDuesOverview(
        customers: List<Customer>,
        sales: List<Sale>
    ): DuesOverview {
        val knownCustomerIds = customers.map { it.id }.toSet()
        val openBillsByCustId = mutableMapOf<String, MutableList<Sale>>()
        val unlinkedDueBills = mutableListOf<Sale>()

        for (s in sales) {
            val due = getSaleDueAmount(s)
            if (due < 0.01) continue

            if (s.customerId.isNotBlank() && s.customerId in knownCustomerIds) {
                openBillsByCustId.getOrPut(s.customerId) { mutableListOf() }.add(s)
                continue
            }

            val matched = customers.firstOrNull { doesSaleMatchCustomer(s, it, knownCustomerIds) }
            if (matched != null) {
                openBillsByCustId.getOrPut(matched.id) { mutableListOf() }.add(s)
            } else {
                unlinkedDueBills.add(s)
            }
        }

        unlinkedDueBills.sortByDescending { it.timestamp }

        val accountByCustomerId = mutableMapOf<String, CustomerDueSummary>()
        val accounts = customers.map { customer ->
            val openBills = openBillsByCustId[customer.id].orEmpty().sortedByDescending { it.timestamp }
            val billsDueSum = cleanMoney(openBills.sumOf { getSaleDueAmount(it) })
            val storedBal = cleanMoney(customer.balance.coerceAtLeast(0.0))
            val effectiveDue = cleanMoney(max(storedBal, billsDueSum))
            CustomerDueSummary(
                customer = customer,
                openBills = openBills,
                billsDueSum = billsDueSum,
                effectiveDue = effectiveDue,
                isDrifted = abs(storedBal - billsDueSum) >= 0.01
            ).also { accountByCustomerId[customer.id] = it }
        }

        val pendingAccounts = accounts
            .filter { it.effectiveDue >= 0.01 }
            .sortedByDescending { it.effectiveDue }

        val totalPendingDues = cleanMoney(
            pendingAccounts.sumOf { it.effectiveDue } + unlinkedDueBills.sumOf { getSaleDueAmount(it) }
        )

        return DuesOverview(
            accounts = accounts,
            pendingAccounts = pendingAccounts,
            unlinkedDueBills = unlinkedDueBills,
            totalPendingDues = totalPendingDues,
            totalPendingCount = pendingAccounts.size + unlinkedDueBills.size,
            accountByCustomerId = accountByCustomerId
        )
    }

    fun planCustomerPaymentAllocation(
        paymentAmount: Double,
        targetSaleId: String?,
        currentStoredBalance: Double,
        candidateSales: List<AllocatableSaleInput>
    ): PaymentAllocationResult {
        val cleanPay = cleanMoney(paymentAmount.coerceAtLeast(0.0))
        val sorted = candidateSales.sortedWith(compareBy<AllocatableSaleInput> { it.timestampMs }.thenBy { it.id })

        val orderedQueue = mutableListOf<AllocatableSaleInput>()
        if (!targetSaleId.isNullOrBlank()) {
            sorted.firstOrNull { it.id == targetSaleId }?.let { orderedQueue.add(it) }
        }
        sorted.forEach { s ->
            if (targetSaleId.isNullOrBlank() || s.id != targetSaleId) {
                orderedQueue.add(s)
            }
        }

        var preLinkedBillsDue = 0.0
        for (s in sorted) {
            val due = cleanMoney((s.totalAmount - s.amountPaid).coerceAtLeast(0.0))
            if (s.linkedToTargetCustomer && due >= 0.01) {
                preLinkedBillsDue = cleanMoney(preLinkedBillsDue + due)
            }
        }

        val standaloneOpening = cleanMoney((cleanMoney(currentStoredBalance) - preLinkedBillsDue).coerceAtLeast(0.0))
        var remaining = cleanPay
        var appliedToSales = 0.0
        val newPaidMap = mutableMapOf<String, Double>()
        val saleUpdates = mutableListOf<SaleAllocationUpdate>()

        for (s in orderedQueue) {
            val total = cleanMoney(s.totalAmount.coerceAtLeast(0.0))
            val curPaid = cleanMoney(s.amountPaid.coerceIn(0.0, total))
            val due = cleanMoney((total - curPaid).coerceAtLeast(0.0))
            newPaidMap[s.id] = curPaid

            if (due < 0.01 || remaining < 0.01) continue
            val applyAmt = cleanMoney(min(remaining, due))
            if (applyAmt < 0.01) continue

            val newPaid = cleanMoney(min(total, curPaid + applyAmt))
            if (newPaid <= curPaid) continue

            newPaidMap[s.id] = newPaid
            remaining = cleanMoney((remaining - applyAmt).coerceAtLeast(0.0))
            appliedToSales = cleanMoney(appliedToSales + applyAmt)
            saleUpdates.add(
                SaleAllocationUpdate(
                    saleId = s.id,
                    newAmountPaid = newPaid,
                    appliedAmount = applyAmt,
                    linkCustomer = s.wasUnlinked
                )
            )
        }

        var postBillsDueSum = 0.0
        for (s in sorted) {
            val total = cleanMoney(s.totalAmount.coerceAtLeast(0.0))
            val postPaid = newPaidMap[s.id] ?: cleanMoney(s.amountPaid.coerceIn(0.0, total))
            val postDue = cleanMoney((total - postPaid).coerceAtLeast(0.0))
            if (postDue >= 0.01) {
                postBillsDueSum = cleanMoney(postBillsDueSum + postDue)
            }
        }

        val appliedToStandaloneBalance = cleanMoney(min(standaloneOpening, remaining))
        val postStandalone = cleanMoney((standaloneOpening - appliedToStandaloneBalance).coerceAtLeast(0.0))

        return PaymentAllocationResult(
            saleUpdates = saleUpdates,
            newCustomerBalance = cleanMoney(postBillsDueSum + postStandalone),
            appliedToSales = appliedToSales,
            appliedToStandaloneBalance = appliedToStandaloneBalance
        )
    }
}
