package com.example.domain.models

import androidx.annotation.Keep
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val uid: String = "",
    val name: String = "",
    val email: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Keep
@IgnoreExtraProperties
data class Tenant(
    @DocumentId val tenantId: String = "",
    val ownerUid: String = "",
    val name: String = "",
    val legalName: String = "",
    val phone: String = "",
    val email: String = "",
    val address: String = "",
    val gstin: String = "",
    val status: String = "ACTIVE", // ACTIVE, SUSPENDED, ARCHIVED
    val todaySalesTotal: Double = 0.0,
    val todaySalesCount: Int = 0,
    val todaySalesDate: String = "",
    val totalSalesCount: Int = 0,
    val lastActivityType: String = "",
    val lastActivityDetails: String = "",
    val lastActivityAt: Long = 0L,
    val subscriptionStatus: String = "TRIAL", // TRIAL, PAID, EXPIRED
    val subscriptionPlan: String = "TRIAL", // TRIAL, MONTHLY, QUARTERLY, YEARLY
    val subscriptionFee: Double = 0.0,
    val trialEndsAt: Long = 0L,
    val subscriptionExpiresAt: Long = 0L,
    val lastPaymentAt: Long = 0L,
    val archivedAt: Long = 0L,
    val createdAt: Long = System.currentTimeMillis()
) {
    val effectiveExpiryAt: Long
        get() = when {
            subscriptionExpiresAt > 0L -> subscriptionExpiresAt
            trialEndsAt > 0L -> trialEndsAt
            else -> createdAt + 30L * 24L * 60L * 60L * 1000L
        }

    fun daysRemaining(nowMs: Long = System.currentTimeMillis()): Int {
        val diff = effectiveExpiryAt - nowMs
        return kotlin.math.ceil(diff / (24.0 * 60.0 * 60.0 * 1000.0)).toInt()
    }

    fun isSubscriptionExpired(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (status == "ARCHIVED") return false
        return subscriptionStatus == "EXPIRED" || effectiveExpiryAt <= nowMs
    }

    fun isExpiringSoon(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (status != "ACTIVE" || isSubscriptionExpired(nowMs)) return false
        return daysRemaining(nowMs) in 1..5
    }
}

@Keep
@IgnoreExtraProperties
data class Membership(
    @DocumentId val uid: String = "",
    val email: String = "",
    val name: String = "",
    val role: String = "STAFF", // OWNER, MANAGER, STAFF
    val status: String = "ACTIVE", // ACTIVE, INACTIVE, REVOKED
    val tenantId: String = "",
    val joinedAt: Long = System.currentTimeMillis()
)

@Keep
@IgnoreExtraProperties
data class Product(
    @DocumentId val id: String = "",
    val name: String = "",
    val code: String = "",
    val genericName: String = "",
    val category: String = "General",
    val manufacturer: String = "",
    val unit: String = "Strip",
    val purchasePrice: Double = 0.0,
    val sellingPrice: Double = 0.0,
    val reorderLevel: Int = 10,
    val taxRate: Double = 0.0,
    val hsnCode: String = "",
    val totalStock: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

@Keep
@IgnoreExtraProperties
data class Batch(
    @DocumentId val id: String = "",
    val productId: String = "",
    val batchNumber: String = "",
    val mfgDate: Long = 0L,
    val expiryDate: Long = 0L,
    val purchasePrice: Double = 0.0,
    val sellingPrice: Double = 0.0,
    val quantity: Int = 0,
    val updatedAt: Long = System.currentTimeMillis()
)

@Keep
@IgnoreExtraProperties
data class StockMovement(
    @DocumentId val id: String = "",
    val productId: String = "",
    val batchId: String = "",
    val quantity: Int = 0,
    val direction: String = "IN", // IN, OUT
    val movementType: String = "SALE", // SALE, PURCHASE, SALES_RETURN, PURCHASE_RETURN, ADJUSTMENT
    val referenceId: String = "",
    val reason: String = "",
    val timestamp: Long = System.currentTimeMillis(),
    val userId: String = ""
)

@Keep
@IgnoreExtraProperties
data class Sale(
    @DocumentId val id: String = "",
    val invoiceNumber: String = "",
    val customerId: String = "",
    val customerName: String = "Walk-in Customer",
    val customerContactPerson: String = "",
    val customerPhone: String = "",
    val customerAddress: String = "",
    val customerGstin: String = "",
    val customerDlNo: String = "",
    val placeOfSupply: String = "",
    val items: List<SaleItem> = emptyList(),
    val taxType: String = "INTRA_STATE", // INTRA_STATE (CGST+SGST), INTER_STATE (IGST)
    val taxableAmount: Double = 0.0,
    val totalDiscount: Double = 0.0,
    val cgstAmount: Double = 0.0,
    val sgstAmount: Double = 0.0,
    val igstAmount: Double = 0.0,
    val totalTax: Double = 0.0,
    val totalAmount: Double = 0.0,
    val amountPaid: Double = 0.0,
    val paymentMethod: String = "Cash", // Cash, UPI, Card, Dues
    val status: String = "COMPLETED",
    val timestamp: Long = System.currentTimeMillis(),
    val createdBy: String = ""
)

@Keep
@IgnoreExtraProperties
data class SaleItem(
    @DocumentId val id: String = "",
    val batchId: String = "",
    val batchNumber: String = "",
    val productId: String = "",
    val productName: String = "",
    val hsnCode: String = "",
    val unit: String = "",
    val mfgDate: Long = 0L,
    val expiryDate: Long = 0L,
    val mrp: Double = 0.0,
    val discountPercent: Double = 0.0,
    val discountAmount: Double = 0.0,
    val gstRate: Double = 0.0,
    val quantity: Int = 0,
    val price: Double = 0.0,
    val taxableAmount: Double = 0.0,
    val cgstAmount: Double = 0.0,
    val sgstAmount: Double = 0.0,
    val igstAmount: Double = 0.0,
    val taxAmount: Double = 0.0,
    val subtotal: Double = 0.0
)

@Keep
@IgnoreExtraProperties
data class Purchase(
    @DocumentId val id: String = "",
    val invoiceNumber: String = "",
    val supplierId: String = "",
    val supplierName: String = "General Supplier",
    val supplierContactPerson: String = "",
    val supplierPhone: String = "",
    val supplierAddress: String = "",
    val supplierGstin: String = "",
    val supplierDlNo: String = "",
    val placeOfSupply: String = "",
    val purchaseDate: Long = System.currentTimeMillis(),
    val items: List<PurchaseItem> = emptyList(),
    val taxType: String = "INTRA_STATE",
    val taxableAmount: Double = 0.0,
    val totalDiscount: Double = 0.0,
    val cgstAmount: Double = 0.0,
    val sgstAmount: Double = 0.0,
    val igstAmount: Double = 0.0,
    val totalTax: Double = 0.0,
    val totalAmount: Double = 0.0,
    val amountPaid: Double = 0.0,
    val outstanding: Double = 0.0,
    val paymentStatus: String = "UNPAID", // UNPAID, PARTIAL, PAID
    val paymentMethod: String = "Cash",
    val timestamp: Long = System.currentTimeMillis(),
    val createdBy: String = ""
)

@Keep
@IgnoreExtraProperties
data class PurchaseItem(
    @DocumentId val id: String = "",
    val productId: String = "",
    val productName: String = "",
    val hsnCode: String = "",
    val unit: String = "",
    val gstRate: Double = 0.0,
    val batchId: String = "",
    val batchNumber: String = "",
    val mfgDate: Long = 0L,
    val expiryDate: Long = 0L,
    val quantity: Int = 0,
    val mrp: Double = 0.0,
    val discountPercent: Double = 0.0,
    val discountAmount: Double = 0.0,
    val purchasePrice: Double = 0.0,
    val sellingPrice: Double = 0.0,
    val taxableAmount: Double = 0.0,
    val cgstAmount: Double = 0.0,
    val sgstAmount: Double = 0.0,
    val igstAmount: Double = 0.0,
    val taxAmount: Double = 0.0,
    val subtotal: Double = 0.0
)

@Keep
@IgnoreExtraProperties
data class Customer(
    @DocumentId val id: String = "",
    val name: String = "",
    val contactPerson: String = "",
    val phone: String = "",
    val email: String = "",
    val address: String = "",
    val gstin: String = "",
    val drugLicenseNumber: String = "",
    val placeOfSupply: String = "",
    val balance: Double = 0.0, // Pending Dues
    val createdAt: Long = System.currentTimeMillis()
)

@Keep
@IgnoreExtraProperties
data class Supplier(
    @DocumentId val id: String = "",
    val name: String = "",
    val contactPerson: String = "",
    val phone: String = "",
    val email: String = "",
    val address: String = "",
    val gstin: String = "",
    val drugLicenseNumber: String = "",
    val placeOfSupply: String = "",
    val balance: Double = 0.0, // Outstanding payable
    val createdAt: Long = System.currentTimeMillis()
)

@Keep
@IgnoreExtraProperties
data class CustomerPayment(
    @DocumentId val id: String = "",
    val customerId: String = "",
    val customerName: String = "",
    val saleId: String = "",
    val amount: Double = 0.0,
    val paymentMethod: String = "Cash",
    val reference: String = "",
    val timestamp: Long = System.currentTimeMillis(),
    val createdBy: String = ""
)

@Keep
@IgnoreExtraProperties
data class SupplierPayment(
    @DocumentId val id: String = "",
    val supplierId: String = "",
    val supplierName: String = "",
    val purchaseId: String = "",
    val amount: Double = 0.0,
    val paymentMethod: String = "Bank Transfer",
    val reference: String = "",
    val timestamp: Long = System.currentTimeMillis(),
    val createdBy: String = ""
)

@Keep
@IgnoreExtraProperties
data class SalesReturn(
    @DocumentId val id: String = "",
    val saleId: String = "",
    val invoiceNumber: String = "",
    val customerId: String = "",
    val totalRefund: Double = 0.0,
    val reason: String = "",
    val timestamp: Long = System.currentTimeMillis(),
    val createdBy: String = ""
)

@Keep
@IgnoreExtraProperties
data class PurchaseReturn(
    @DocumentId val id: String = "",
    val purchaseId: String = "",
    val supplierId: String = "",
    val totalAmount: Double = 0.0,
    val reason: String = "",
    val timestamp: Long = System.currentTimeMillis(),
    val createdBy: String = ""
)

@Keep
@IgnoreExtraProperties
data class AuditLog(
    @DocumentId val id: String = "",
    val action: String = "",
    val actorUid: String = "",
    val actorEmail: String = "",
    val targetTenant: String = "",
    val referenceId: String = "",
    val details: String = "",
    val timestamp: Long = System.currentTimeMillis()
)

@Keep
@IgnoreExtraProperties
data class StoreSettings(
    val storeName: String = "PharmacyOS Medicals",
    val legalName: String = "PharmacyOS Healthcare Pvt Ltd",
    val phone: String = "+91 98765 43210",
    val email: String = "store@pharmacyos.com",
    val address: String = "123 Healthcare Avenue, Medical District",
    val gstin: String = "29ABCDE1234F1Z5",
    val drugLicenseNumber: String = "",
    val tagline: String = "A single stop for all your Healthcare needs!",
    val placeOfSupply: String = "",
    val bankName: String = "",
    val bankBranch: String = "",
    val bankAccountNumber: String = "",
    val bankIfsc: String = "",
    val upiId: String = "",
    val invoiceTerms: String = "Goods once sold will not be taken back.\nOur responsibility ceases as soon as goods leave our premises.",
    val invoicePrefix: String = "INV",
    val taxRate: Double = 12.0,
    val lowStockThreshold: Int = 10,
    val gstEnabled: Boolean = true
)

@Keep
@IgnoreExtraProperties
data class SubscriptionPayment(
    @DocumentId val id: String = "",
    val ownerUid: String = "",
    val tenantId: String = "",
    val storeName: String = "",
    val plan: String = "MONTHLY", // TRIAL, MONTHLY, QUARTERLY, YEARLY
    val amount: Double = 0.0,
    val paymentMethod: String = "UPI",
    val reference: String = "",
    val periodDays: Int = 30,
    val newExpiresAt: Long = 0L,
    val recordedBy: String = "",
    val notes: String = "",
    val timestamp: Long = System.currentTimeMillis()
)

data class AdminStats(
    val totalPharmacies: Int = 0,
    val activePharmacies: Int = 0,
    val suspendedPharmacies: Int = 0,
    val archivedPharmacies: Int = 0,
    val trialPharmacies: Int = 0,
    val paidPharmacies: Int = 0,
    val feeDuePharmacies: Int = 0,
    val totalUsers: Int = 0,
    val platformTodaySales: Double = 0.0,
    val platformTodayBills: Int = 0,
    val monthlySubscriptionRevenue: Double = 0.0,
    val currentMonthRevenue: Double = 0.0,
    val currentMonthPaymentsCount: Int = 0,
    val totalSubscriptionRevenue: Double = 0.0,
    val totalPaymentsCount: Int = 0
)

data class MonthlyRevenueBucket(
    val monthKey: String,
    val label: String,
    val shortLabel: String,
    val totalAmount: Double = 0.0,
    val paymentCount: Int = 0,
    val monthlyPlanAmount: Double = 0.0,
    val yearlyPlanAmount: Double = 0.0,
    val otherPlanAmount: Double = 0.0
)

data class PlanRevenueBreakdown(
    val monthlyTotal: Double = 0.0,
    val monthlyCount: Int = 0,
    val yearlyTotal: Double = 0.0,
    val yearlyCount: Int = 0,
    val otherTotal: Double = 0.0,
    val otherCount: Int = 0
) {
    val grandTotal: Double
        get() = monthlyTotal + yearlyTotal + otherTotal
}

data class AdminPharmacySummary(
    val tenantId: String = "",
    val ownerUid: String = "",
    val name: String = "",
    val ownerEmail: String = "",
    val phone: String = "",
    val address: String = "",
    val status: String = "ACTIVE", // ACTIVE, SUSPENDED, ARCHIVED
    val userCount: Int = 0,
    val salesCount: Int = 0,
    val purchasesCount: Int = 0,
    val productsCount: Int = 0,
    val todaySalesTotal: Double = 0.0,
    val todaySalesCount: Int = 0,
    val todaySalesDate: String = "",
    val lastSaleAt: Long = 0L,
    val lastActivityType: String = "SETUP",
    val lastActivityDetails: String = "",
    val lastActivityAt: Long = 0L,
    val subscriptionStatus: String = "TRIAL", // TRIAL, PAID, EXPIRED
    val subscriptionPlan: String = "TRIAL", // TRIAL, MONTHLY, QUARTERLY, YEARLY
    val subscriptionFee: Double = 0.0,
    val trialEndsAt: Long = 0L,
    val subscriptionExpiresAt: Long = 0L,
    val lastPaymentAt: Long = 0L,
    val archivedAt: Long = 0L,
    val createdAt: Long = System.currentTimeMillis()
) {
    val effectiveExpiryAt: Long
        get() = when {
            subscriptionExpiresAt > 0L -> subscriptionExpiresAt
            trialEndsAt > 0L -> trialEndsAt
            else -> createdAt + 30L * 24L * 60L * 60L * 1000L
        }

    fun daysRemaining(nowMs: Long = System.currentTimeMillis()): Int {
        val diff = effectiveExpiryAt - nowMs
        return kotlin.math.ceil(diff / (24.0 * 60.0 * 60.0 * 1000.0)).toInt()
    }

    fun isFeeDue(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (status == "ARCHIVED") return false
        return subscriptionStatus == "EXPIRED" || effectiveExpiryAt <= nowMs
    }

    fun isDueSoon(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (status == "ARCHIVED" || isFeeDue(nowMs)) return false
        return daysRemaining(nowMs) in 0..5
    }
}

data class AdminStoreDetail(
    val tenantId: String = "",
    val isLoading: Boolean = false,
    val recentSales: List<Sale> = emptyList(),
    val recentAuditLogs: List<AuditLog> = emptyList(),
    val staffMembers: List<Membership> = emptyList(),
    val subscriptionPayments: List<SubscriptionPayment> = emptyList(),
    val errorMessage: String? = null
)

enum class StockAlertLevel {
    WARNING,
    CRITICAL
}

data class StockAlertItem(
    val id: String = java.util.UUID.randomUUID().toString(),
    val productId: String,
    val productName: String,
    val productCode: String = "",
    val currentStock: Int,
    val threshold: Int,
    val previousStock: Int? = null,
    val alertLevel: StockAlertLevel = if (currentStock <= 0) StockAlertLevel.CRITICAL else StockAlertLevel.WARNING,
    val timestamp: Long = System.currentTimeMillis(),
    val dismissed: Boolean = false
)

@Keep
@IgnoreExtraProperties
data class SubscriptionConfig(
    val monthlyFee: Double = 499.0,
    val monthlyDays: Int = 30,
    val yearlyFee: Double = 4999.0,
    val yearlyDays: Int = 365,
    val defaultTrialDays: Int = 30,
    val qrImageBase64: String = "", // Empty = use bundled ic_payment_qr_default
    val paymentNote: String = "Scan QR with any UPI app, pay for Monthly or Yearly plan, and upload screenshot below.",
    val updatedBy: String = "",
    val updatedAt: Long = 0L
)

@Keep
@IgnoreExtraProperties
data class PaymentProofRequest(
    @DocumentId val id: String = "",
    val tenantId: String = "",
    val storeName: String = "",
    val ownerUid: String = "",
    val submittedByUid: String = "",
    val submittedByName: String = "",
    val submittedByEmail: String = "",
    val plan: String = "MONTHLY", // MONTHLY, YEARLY
    val amount: Double = 0.0,
    val periodDays: Int = 30,
    val utrReference: String = "",
    val notes: String = "",
    val screenshotBase64: String = "",
    val status: String = "PENDING", // PENDING, APPROVED, REJECTED
    val adminNote: String = "",
    val reviewedBy: String = "",
    val submittedAt: Long = System.currentTimeMillis(),
    val reviewedAt: Long = 0L
)

@Keep
@IgnoreExtraProperties
data class SupportThread(
    @DocumentId val tenantId: String = "",
    val storeName: String = "",
    val ownerUid: String = "",
    val ownerEmail: String = "",
    val status: String = "OPEN", // OPEN, RESOLVED
    val lastMessageText: String = "",
    val lastSenderRole: String = "STORE", // STORE, ADMIN
    val lastHasImage: Boolean = false,
    val lastMessageAt: Long = 0L,
    val unreadByAdminCount: Int = 0,
    val unreadByStoreCount: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Keep
@IgnoreExtraProperties
data class SupportMessage(
    @DocumentId val id: String = "",
    val tenantId: String = "",
    val ownerUid: String = "",
    val senderUid: String = "",
    val senderName: String = "",
    val senderEmail: String = "",
    val senderRole: String = "STORE", // STORE, ADMIN
    val text: String = "",
    val imageBase64: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

data class SupportChatSendState(
    val isSending: Boolean = false,
    val errorMessage: String? = null
)

