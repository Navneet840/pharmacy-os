package com.example.data

import android.util.Log
import com.example.domain.models.*
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.QuerySnapshot

@PublishedApi
internal const val MAPPER_TAG = "FirestoreMappers"

inline fun <T> QuerySnapshot?.mapDocsSafe(mapper: (DocumentSnapshot) -> T?): List<T> {
    if (this == null) return emptyList()
    return documents.mapNotNull { doc ->
        try {
            mapper(doc)
        } catch (e: Exception) {
            Log.w(MAPPER_TAG, "Skipping malformed doc ${doc.reference.path}: ${e.message}")
            null
        }
    }
}

private fun DocumentSnapshot.safeString(field: String, default: String = ""): String {
    return (get(field) as? String) ?: default
}

private fun DocumentSnapshot.safeDouble(field: String, default: Double = 0.0): Double {
    return (get(field) as? Number)?.toDouble() ?: default
}

private fun DocumentSnapshot.safeInt(field: String, default: Int = 0): Int {
    return (get(field) as? Number)?.toInt() ?: default
}

private fun DocumentSnapshot.safeBoolean(field: String, default: Boolean = false): Boolean {
    return (get(field) as? Boolean) ?: default
}

private fun DocumentSnapshot.safeTimestampMillis(field: String, default: Long = System.currentTimeMillis()): Long {
    return when (val raw = get(field, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)) {
        is Timestamp -> raw.toDate().time
        is Number -> raw.toLong()
        else -> default
    }
}

fun DocumentSnapshot.toProductSafe(): Product = Product(
    id = id,
    name = safeString("name"),
    code = safeString("code"),
    genericName = safeString("genericName"),
    category = safeString("category", "General"),
    manufacturer = safeString("manufacturer"),
    unit = safeString("unit", "Strip"),
    purchasePrice = safeDouble("purchasePrice"),
    sellingPrice = safeDouble("sellingPrice"),
    reorderLevel = safeInt("reorderLevel", 10),
    taxRate = safeDouble("taxRate"),
    hsnCode = safeString("hsnCode"),
    totalStock = safeInt("totalStock"),
    createdAt = safeTimestampMillis("createdAt")
)

fun DocumentSnapshot.toBatchSafe(): Batch = Batch(
    id = id,
    productId = safeString("productId"),
    batchNumber = safeString("batchNumber"),
    mfgDate = safeTimestampMillis("mfgDate", 0L),
    expiryDate = safeTimestampMillis("expiryDate", 0L),
    purchasePrice = safeDouble("purchasePrice"),
    sellingPrice = safeDouble("sellingPrice"),
    quantity = safeInt("quantity"),
    updatedAt = safeTimestampMillis("updatedAt", safeTimestampMillis("createdAt"))
)

private fun Map<*, *>.str(key: String, default: String = ""): String =
    (this[key] as? String) ?: default

private fun Map<*, *>.dbl(key: String, default: Double = 0.0): Double =
    (this[key] as? Number)?.toDouble() ?: default

private fun Map<*, *>.intVal(key: String, default: Int = 0): Int =
    (this[key] as? Number)?.toInt() ?: default

private fun Map<*, *>.longVal(key: String, default: Long = 0L): Long =
    (this[key] as? Number)?.toLong() ?: default

private fun DocumentSnapshot.safeSaleItems(): List<SaleItem> {
    val rawList = get("items") as? List<*> ?: return emptyList()
    return rawList.mapIndexedNotNull { idx, entry ->
        val map = entry as? Map<*, *> ?: return@mapIndexedNotNull null
        val qty = map.intVal("quantity", 1)
        val price = map.dbl("price", map.dbl("unitPrice", 0.0))
        val subtotal = map.dbl("subtotal", qty * price)
        SaleItem(
            id = map.str("id", "$id-$idx"),
            batchId = map.str("batchId"),
            batchNumber = map.str("batchNumber"),
            productId = map.str("productId"),
            productName = map.str("productName"),
            hsnCode = map.str("hsnCode"),
            unit = map.str("unit"),
            mfgDate = map.longVal("mfgDate", 0L),
            expiryDate = map.longVal("expiryDate", 0L),
            mrp = map.dbl("mrp", 0.0),
            discountPercent = map.dbl("discountPercent", 0.0),
            discountAmount = map.dbl("discountAmount", 0.0),
            gstRate = map.dbl("gstRate", map.dbl("taxRate", 0.0)),
            quantity = qty,
            price = price,
            taxableAmount = map.dbl("taxableAmount"),
            cgstAmount = map.dbl("cgstAmount"),
            sgstAmount = map.dbl("sgstAmount"),
            igstAmount = map.dbl("igstAmount"),
            taxAmount = map.dbl("taxAmount"),
            subtotal = subtotal
        )
    }
}

private fun DocumentSnapshot.safePurchaseItems(): List<PurchaseItem> {
    val rawList = get("items") as? List<*> ?: return emptyList()
    return rawList.mapIndexedNotNull { idx, entry ->
        val map = entry as? Map<*, *> ?: return@mapIndexedNotNull null
        val qty = map.intVal("quantity", 1)
        val purchasePrice = map.dbl("purchasePrice")
        val subtotal = map.dbl("subtotal", qty * purchasePrice)
        PurchaseItem(
            id = map.str("id", "$id-$idx"),
            productId = map.str("productId"),
            productName = map.str("productName"),
            hsnCode = map.str("hsnCode"),
            unit = map.str("unit"),
            gstRate = map.dbl("gstRate", map.dbl("taxRate", 0.0)),
            batchId = map.str("batchId"),
            batchNumber = map.str("batchNumber"),
            mfgDate = map.longVal("mfgDate", 0L),
            expiryDate = map.longVal("expiryDate", 0L),
            quantity = qty,
            mrp = map.dbl("mrp", 0.0),
            discountPercent = map.dbl("discountPercent", 0.0),
            discountAmount = map.dbl("discountAmount", 0.0),
            purchasePrice = purchasePrice,
            sellingPrice = map.dbl("sellingPrice"),
            taxableAmount = map.dbl("taxableAmount"),
            cgstAmount = map.dbl("cgstAmount"),
            sgstAmount = map.dbl("sgstAmount"),
            igstAmount = map.dbl("igstAmount"),
            taxAmount = map.dbl("taxAmount"),
            subtotal = subtotal
        )
    }
}

fun DocumentSnapshot.toSaleSafe(): Sale = Sale(
    id = id,
    invoiceNumber = safeString("invoiceNumber"),
    customerId = safeString("customerId"),
    customerName = safeString("customerName", "Walk-in Customer"),
    customerContactPerson = safeString("customerContactPerson"),
    customerPhone = safeString("customerPhone"),
    customerAddress = safeString("customerAddress"),
    customerGstin = safeString("customerGstin"),
    customerDlNo = safeString("customerDlNo"),
    placeOfSupply = safeString("placeOfSupply"),
    items = safeSaleItems(),
    taxType = safeString("taxType", "INTRA_STATE"),
    taxableAmount = safeDouble("taxableAmount"),
    totalDiscount = safeDouble("totalDiscount"),
    cgstAmount = safeDouble("cgstAmount"),
    sgstAmount = safeDouble("sgstAmount"),
    igstAmount = safeDouble("igstAmount"),
    totalTax = safeDouble("totalTax"),
    totalAmount = safeDouble("totalAmount"),
    amountPaid = safeDouble("amountPaid"),
    paymentMethod = safeString("paymentMethod", "Cash"),
    status = safeString("status", "COMPLETED"),
    timestamp = safeTimestampMillis("timestamp"),
    createdBy = safeString("createdBy")
)

fun DocumentSnapshot.toPurchaseSafe(): Purchase = Purchase(
    id = id,
    invoiceNumber = safeString("invoiceNumber"),
    supplierId = safeString("supplierId"),
    supplierName = safeString("supplierName", "General Supplier"),
    supplierContactPerson = safeString("supplierContactPerson"),
    supplierPhone = safeString("supplierPhone"),
    supplierAddress = safeString("supplierAddress"),
    supplierGstin = safeString("supplierGstin"),
    supplierDlNo = safeString("supplierDlNo"),
    placeOfSupply = safeString("placeOfSupply"),
    purchaseDate = safeTimestampMillis("purchaseDate"),
    items = safePurchaseItems(),
    taxType = safeString("taxType", "INTRA_STATE"),
    taxableAmount = safeDouble("taxableAmount"),
    totalDiscount = safeDouble("totalDiscount"),
    cgstAmount = safeDouble("cgstAmount"),
    sgstAmount = safeDouble("sgstAmount"),
    igstAmount = safeDouble("igstAmount"),
    totalTax = safeDouble("totalTax"),
    totalAmount = safeDouble("totalAmount"),
    amountPaid = safeDouble("amountPaid"),
    outstanding = safeDouble("outstanding"),
    paymentStatus = safeString("paymentStatus", "UNPAID"),
    paymentMethod = safeString("paymentMethod", "Cash"),
    timestamp = safeTimestampMillis("timestamp"),
    createdBy = safeString("createdBy")
)

fun DocumentSnapshot.toCustomerSafe(): Customer = Customer(
    id = id,
    name = safeString("name"),
    contactPerson = safeString("contactPerson"),
    phone = safeString("phone"),
    email = safeString("email"),
    address = safeString("address"),
    gstin = safeString("gstin"),
    drugLicenseNumber = safeString("drugLicenseNumber"),
    placeOfSupply = safeString("placeOfSupply"),
    balance = safeDouble("balance"),
    createdAt = safeTimestampMillis("createdAt")
)

fun DocumentSnapshot.toSupplierSafe(): Supplier = Supplier(
    id = id,
    name = safeString("name"),
    contactPerson = safeString("contactPerson"),
    phone = safeString("phone"),
    email = safeString("email"),
    address = safeString("address"),
    gstin = safeString("gstin"),
    drugLicenseNumber = safeString("drugLicenseNumber"),
    placeOfSupply = safeString("placeOfSupply"),
    balance = safeDouble("balance"),
    createdAt = safeTimestampMillis("createdAt")
)

fun DocumentSnapshot.toMembershipSafe(): Membership = Membership(
    uid = safeString("memberUid", id).ifBlank { safeString("uid", id).ifBlank { id } },
    email = safeString("email"),
    name = safeString("name"),
    role = safeString("role", "STAFF"),
    status = safeString("status", "ACTIVE"),
    tenantId = safeString("tenantId"),
    joinedAt = safeTimestampMillis("joinedAt", safeTimestampMillis("createdAt"))
)

fun DocumentSnapshot.toTenantSafe(): Tenant = Tenant(
    tenantId = id,
    ownerUid = safeString("ownerUid"),
    name = safeString("name"),
    legalName = safeString("legalName"),
    phone = safeString("phone"),
    email = safeString("email"),
    address = safeString("address"),
    gstin = safeString("gstin"),
    status = safeString("status", "ACTIVE"),
    todaySalesTotal = safeDouble("todaySalesTotal"),
    todaySalesCount = safeInt("todaySalesCount"),
    todaySalesDate = safeString("todaySalesDate"),
    totalSalesCount = safeInt("totalSalesCount"),
    lastActivityType = safeString("lastActivityType"),
    lastActivityDetails = safeString("lastActivityDetails"),
    lastActivityAt = safeTimestampMillis("lastActivityAt", 0L),
    subscriptionStatus = safeString("subscriptionStatus", "TRIAL"),
    subscriptionPlan = safeString("subscriptionPlan", "TRIAL"),
    subscriptionFee = safeDouble("subscriptionFee"),
    trialEndsAt = safeTimestampMillis("trialEndsAt", 0L),
    subscriptionExpiresAt = safeTimestampMillis("subscriptionExpiresAt", 0L),
    lastPaymentAt = safeTimestampMillis("lastPaymentAt", 0L),
    archivedAt = safeTimestampMillis("archivedAt", 0L),
    createdAt = safeTimestampMillis("createdAt")
)

fun DocumentSnapshot.toSubscriptionPaymentSafe(): SubscriptionPayment = SubscriptionPayment(
    id = id,
    ownerUid = safeString("ownerUid"),
    tenantId = safeString("tenantId"),
    storeName = safeString("storeName"),
    plan = safeString("plan", "MONTHLY"),
    amount = safeDouble("amount"),
    paymentMethod = safeString("paymentMethod", "UPI"),
    reference = safeString("reference"),
    periodDays = safeInt("periodDays", 30),
    newExpiresAt = safeTimestampMillis("newExpiresAt", 0L),
    recordedBy = safeString("recordedBy"),
    notes = safeString("notes"),
    timestamp = safeTimestampMillis("timestamp")
)

fun DocumentSnapshot.toStoreSettingsSafe(): StoreSettings {
    if (!exists()) return StoreSettings()
    val defaults = StoreSettings()
    return StoreSettings(
        storeName = safeString("storeName", defaults.storeName),
        legalName = safeString("legalName", defaults.legalName),
        phone = safeString("phone", defaults.phone),
        email = safeString("email", defaults.email),
        address = safeString("address", defaults.address),
        gstin = safeString("gstin", defaults.gstin),
        drugLicenseNumber = safeString("drugLicenseNumber"),
        tagline = safeString("tagline", defaults.tagline).ifBlank { defaults.tagline },
        placeOfSupply = safeString("placeOfSupply"),
        bankName = safeString("bankName"),
        bankBranch = safeString("bankBranch"),
        bankAccountNumber = safeString("bankAccountNumber"),
        bankIfsc = safeString("bankIfsc"),
        upiId = safeString("upiId"),
        invoiceTerms = safeString("invoiceTerms", defaults.invoiceTerms).ifBlank { defaults.invoiceTerms },
        invoicePrefix = safeString("invoicePrefix", defaults.invoicePrefix),
        taxRate = safeDouble("taxRate", defaults.taxRate),
        lowStockThreshold = safeInt("lowStockThreshold", defaults.lowStockThreshold),
        gstEnabled = safeBoolean("gstEnabled", defaults.gstEnabled)
    )
}

fun DocumentSnapshot.toAuditLogSafe(): AuditLog = AuditLog(
    id = id,
    action = safeString("action"),
    actorUid = safeString("actorUid"),
    actorEmail = safeString("actorEmail"),
    targetTenant = safeString("targetTenant"),
    referenceId = safeString("referenceId"),
    details = safeString("details"),
    timestamp = safeTimestampMillis("timestamp")
)

fun DocumentSnapshot.toCustomerPaymentSafe(): CustomerPayment = CustomerPayment(
    id = id,
    customerId = safeString("customerId"),
    customerName = safeString("customerName"),
    saleId = safeString("saleId"),
    amount = safeDouble("amount"),
    paymentMethod = safeString("paymentMethod", "Cash"),
    reference = safeString("reference"),
    timestamp = safeTimestampMillis("timestamp"),
    createdBy = safeString("createdBy")
)

fun DocumentSnapshot.toSupplierPaymentSafe(): SupplierPayment = SupplierPayment(
    id = id,
    supplierId = safeString("supplierId"),
    supplierName = safeString("supplierName"),
    purchaseId = safeString("purchaseId"),
    amount = safeDouble("amount"),
    paymentMethod = safeString("paymentMethod", "Bank Transfer"),
    reference = safeString("reference"),
    timestamp = safeTimestampMillis("timestamp"),
    createdBy = safeString("createdBy")
)

fun DocumentSnapshot.toSalesReturnSafe(): SalesReturn = SalesReturn(
    id = id,
    saleId = safeString("saleId"),
    invoiceNumber = safeString("invoiceNumber"),
    customerId = safeString("customerId"),
    totalRefund = safeDouble("totalRefund"),
    reason = safeString("reason"),
    timestamp = safeTimestampMillis("timestamp"),
    createdBy = safeString("createdBy")
)

fun DocumentSnapshot.toPurchaseReturnSafe(): PurchaseReturn = PurchaseReturn(
    id = id,
    purchaseId = safeString("purchaseId"),
    supplierId = safeString("supplierId"),
    totalAmount = safeDouble("totalAmount"),
    reason = safeString("reason"),
    timestamp = safeTimestampMillis("timestamp"),
    createdBy = safeString("createdBy")
)

fun DocumentSnapshot.toSubscriptionConfigSafe(): SubscriptionConfig {
    if (!exists()) return SubscriptionConfig()
    val defaults = SubscriptionConfig()
    return SubscriptionConfig(
        monthlyFee = safeDouble("monthlyFee", defaults.monthlyFee).let { if (it > 0) it else defaults.monthlyFee },
        monthlyDays = safeInt("monthlyDays", defaults.monthlyDays).let { if (it >= 0) it else defaults.monthlyDays },
        yearlyFee = safeDouble("yearlyFee", defaults.yearlyFee).let { if (it > 0) it else defaults.yearlyFee },
        yearlyDays = safeInt("yearlyDays", defaults.yearlyDays).let { if (it >= 0) it else defaults.yearlyDays },
        defaultTrialDays = safeInt("defaultTrialDays", defaults.defaultTrialDays).let { if (it >= 0) it else defaults.defaultTrialDays },
        qrImageBase64 = safeString("qrImageBase64"),
        paymentNote = safeString("paymentNote", defaults.paymentNote).ifBlank { defaults.paymentNote },
        updatedBy = safeString("updatedBy"),
        updatedAt = safeTimestampMillis("updatedAt", 0L)
    )
}

fun DocumentSnapshot.toPaymentProofSafe(): PaymentProofRequest = PaymentProofRequest(
    id = id,
    tenantId = safeString("tenantId"),
    storeName = safeString("storeName"),
    ownerUid = safeString("ownerUid"),
    submittedByUid = safeString("submittedByUid"),
    submittedByName = safeString("submittedByName"),
    submittedByEmail = safeString("submittedByEmail"),
    plan = safeString("plan", "MONTHLY"),
    amount = safeDouble("amount"),
    periodDays = safeInt("periodDays", 30),
    utrReference = safeString("utrReference"),
    notes = safeString("notes"),
    screenshotBase64 = safeString("screenshotBase64"),
    status = safeString("status", "PENDING"),
    adminNote = safeString("adminNote"),
    reviewedBy = safeString("reviewedBy"),
    submittedAt = safeTimestampMillis("submittedAt"),
    reviewedAt = safeTimestampMillis("reviewedAt", 0L)
)

fun DocumentSnapshot.toSupportThreadSafe(): SupportThread? {
    if (!exists()) return null
    return SupportThread(
        tenantId = safeString("tenantId", id).ifBlank { id },
        storeName = safeString("storeName", "Pharmacy").ifBlank { "Pharmacy" },
        ownerUid = safeString("ownerUid"),
        ownerEmail = safeString("ownerEmail"),
        status = safeString("status", "OPEN").let { if (it == "RESOLVED") "RESOLVED" else "OPEN" },
        lastMessageText = safeString("lastMessageText"),
        lastSenderRole = safeString("lastSenderRole", "STORE").let { if (it == "ADMIN") "ADMIN" else "STORE" },
        lastHasImage = safeBoolean("lastHasImage", false),
        lastMessageAt = safeTimestampMillis("lastMessageAt", 0L),
        unreadByAdminCount = safeInt("unreadByAdminCount", 0).coerceAtLeast(0),
        unreadByStoreCount = safeInt("unreadByStoreCount", 0).coerceAtLeast(0),
        createdAt = safeTimestampMillis("createdAt"),
        updatedAt = safeTimestampMillis("updatedAt", safeTimestampMillis("lastMessageAt"))
    )
}

fun DocumentSnapshot.toSupportMessageSafe(): SupportMessage = SupportMessage(
    id = id,
    tenantId = safeString("tenantId"),
    ownerUid = safeString("ownerUid"),
    senderUid = safeString("senderUid"),
    senderName = safeString("senderName"),
    senderEmail = safeString("senderEmail"),
    senderRole = safeString("senderRole", "STORE").let { if (it == "ADMIN") "ADMIN" else "STORE" },
    text = safeString("text"),
    imageBase64 = safeString("imageBase64"),
    createdAt = safeTimestampMillis("createdAt")
)

