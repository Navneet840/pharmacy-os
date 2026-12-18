package com.example.data

import android.content.Context
import android.util.Log
import com.example.R
import com.example.domain.models.*
import com.example.util.AllocatableSaleInput
import com.example.util.DuesEngine
import com.example.util.GstLineBreakdown
import com.example.util.GstTaxEngine
import com.example.util.GstTaxType
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.AggregateSource
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.WriteBatch
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min
import kotlin.math.round

class FirebaseRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    @Volatile
    var currentTenantId: String = ""

    private fun requireUid(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    private fun requireEmail(): String = auth.currentUser?.email ?: ""

    companion object {
        const val TRIAL_DAYS = 30
        const val TRIAL_DAYS_MS = 30L * 24L * 60L * 60L * 1000L
        const val DAY_MS = 24L * 60L * 60L * 1000L
        const val PRIMARY_TEST_OWNER_EMAIL = "navneetkumarsoni2@gmail.com"
    }

    private fun todayDateKey(nowMs: Long = System.currentTimeMillis()): String {
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        return sdf.format(Date(nowMs))
    }

    private fun dateKeyFor(timestampMs: Long): String {
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        return sdf.format(Date(timestampMs))
    }

    private fun cleanMoney(value: Double): Double {
        val clamped = value.coerceAtLeast(0.0)
        return if (clamped < 0.01) 0.0 else round(clamped * 100.0) / 100.0
    }

    private fun sanitizeAuditDetails(details: String): String {
        return details.trim().ifBlank { "Action recorded" }.take(400)
    }

    private fun addAuditLogToBatch(
        batch: WriteBatch,
        tenantId: String,
        uid: String,
        actorEmail: String,
        action: String,
        referenceId: String,
        details: String,
        tenantOwnerUid: String = uid
    ) {
        val logRef = db.collection("tenants").document(tenantId).collection("audit_logs").document()
        val payload = mapOf(
            "ownerUid" to tenantOwnerUid,
            "action" to action.trim().ifBlank { "ACTION" }.take(60),
            "actorUid" to uid,
            "actorEmail" to actorEmail.take(160),
            "targetTenant" to tenantId,
            "referenceId" to referenceId.take(128),
            "details" to sanitizeAuditDetails(details),
            "timestamp" to FieldValue.serverTimestamp()
        )
        batch.set(logRef, payload)
    }

    private fun appendTenantActivityToBatch(
        batch: WriteBatch,
        tenantId: String,
        activityType: String,
        details: String
    ) {
        if (tenantId.isBlank()) return
        val tenantRef = db.collection("tenants").document(tenantId)
        batch.update(
            tenantRef,
            mapOf(
                "lastActivityType" to activityType.trim().ifBlank { "SETUP" }.take(40),
                "lastActivityDetails" to details.trim().ifBlank { "Store updated" }.take(300),
                "lastActivityAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        )
    }

    // -------------------------------------------------------------
    // USER PROFILE & ONBOARDING
    // -------------------------------------------------------------
    suspend fun upsertUserProfile(uid: String, name: String, email: String): Result<Unit> {
        val path = "users/$uid"
        return try {
            val currentUid = requireUid()
            check(currentUid == uid) { "Refusing cross-user profile write." }
            val cleanName = name.trim().ifBlank { email.substringBefore("@").ifBlank { "Pharmacy User" } }.take(100)
            val cleanEmail = email.trim().take(160)
            val userRef = db.collection("users").document(uid)
            val snap = userRef.get().await()
            if (snap.exists()) {
                userRef.update(
                    mapOf(
                        "name" to cleanName,
                        "email" to cleanEmail,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                userRef.set(
                    mapOf(
                        "name" to cleanName,
                        "email" to cleanEmail,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun createPharmacy(
        name: String,
        legalName: String,
        phone: String,
        address: String,
        gstin: String,
        ownerName: String,
        loadSampleData: Boolean = false
    ): Result<String> {
        var currentPath = "tenants"
        return try {
            val uid = requireUid()
            val email = requireEmail()
            val cleanName = name.trim().take(120)
            require(cleanName.isNotBlank()) { "Pharmacy name cannot be empty" }

            val cleanLegal = legalName.trim().take(160)
            val cleanPhone = phone.trim().take(40)
            val cleanAddress = address.trim().take(300)
            val cleanGstin = gstin.trim().take(40)
            val cleanOwner = ownerName.trim().ifBlank { cleanName }.take(100)
            val ownerStaffEmail = email.trim().ifBlank { "$uid@pharmacyos.local" }.take(160)

            val tenantId = "tenant-${System.currentTimeMillis()}"
            val tenantRef = db.collection("tenants").document(tenantId)
            currentPath = tenantRef.path

            val membershipRef = db.collection("memberships").document(uid)
            val memSnap = membershipRef.get().await()
            if (memSnap.exists()) {
                return Result.failure(IllegalStateException("This account already belongs to a pharmacy workspace."))
            }

            // Commit tenant first so exists(/tenants/{tenantId}) succeeds for membership & subcollections.
            val configuredTrialDays = runCatching {
                db.collection("platform_config").document("subscription").get().await()
                    .toSubscriptionConfigSafe().defaultTrialDays
            }.getOrDefault(TRIAL_DAYS).coerceIn(0, 3650)
            val nowMs = System.currentTimeMillis()
            val trialEndMs = nowMs + configuredTrialDays * DAY_MS
            val initialSubStatus = if (configuredTrialDays == 0) "EXPIRED" else "TRIAL"
            val tenantPayload = mapOf(
                "ownerUid" to uid,
                "name" to cleanName,
                "legalName" to cleanLegal,
                "phone" to cleanPhone,
                "email" to email.take(160),
                "address" to cleanAddress,
                "gstin" to cleanGstin,
                "status" to "ACTIVE",
                "todaySalesTotal" to 0.0,
                "todaySalesCount" to 0,
                "todaySalesDate" to todayDateKey(nowMs),
                "totalSalesCount" to 0,
                "lastActivityType" to "SETUP",
                "lastActivityDetails" to "Registered store $cleanName (${configuredTrialDays}-day free trial)",
                "lastActivityAt" to FieldValue.serverTimestamp(),
                "subscriptionStatus" to initialSubStatus,
                "subscriptionPlan" to "TRIAL",
                "subscriptionFee" to 0.0,
                "trialEndsAt" to trialEndMs,
                "subscriptionExpiresAt" to trialEndMs,
                "lastPaymentAt" to 0L,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            tenantRef.set(tenantPayload).await()

            val batch = db.batch()
            batch.set(
                membershipRef,
                mapOf(
                    "memberUid" to uid,
                    "email" to email.take(160),
                    "name" to cleanOwner,
                    "role" to "OWNER",
                    "status" to "ACTIVE",
                    "tenantId" to tenantId,
                    "joinedAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )

            // Ensure Owner staff profile is always initialized even for clean blank stores.
            val ownerStaffRef = tenantRef.collection("staff").document(uid)
            batch.set(
                ownerStaffRef,
                mapOf(
                    "ownerUid" to uid,
                    "tenantId" to tenantId,
                    "email" to ownerStaffEmail,
                    "name" to cleanOwner,
                    "role" to "OWNER",
                    "status" to "ACTIVE",
                    "joinedAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )

            val settingsRef = tenantRef.collection("settings").document("store")
            batch.set(
                settingsRef,
                mapOf(
                    "ownerUid" to uid,
                    "storeName" to cleanName,
                    "legalName" to cleanLegal,
                    "phone" to cleanPhone,
                    "email" to email.take(160),
                    "address" to cleanAddress,
                    "gstin" to cleanGstin,
                    "invoicePrefix" to "INV",
                    "taxRate" to 12.0,
                    "lowStockThreshold" to 10,
                    "gstEnabled" to true,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )

            addAuditLogToBatch(
                batch = batch,
                tenantId = tenantId,
                uid = uid,
                actorEmail = email,
                action = "CREATE_PHARMACY",
                referenceId = tenantId,
                details = "Created pharmacy workspace $cleanName"
            )

            batch.commit().await()
            currentTenantId = tenantId

            if (loadSampleData && email.equals(PRIMARY_TEST_OWNER_EMAIL, ignoreCase = true)) {
                val bundle = TestDataSeeder.createSeedBundle(tenantId)
                seedAllTestData(
                    tenantId = tenantId,
                    bundle = bundle,
                    preserveStoreName = cleanName,
                    ownerName = cleanOwner,
                    ownerEmail = email
                )
            }

            Result.success(tenantId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, currentPath)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------
    // BILLING, PURCHASES & RETURNS
    // -------------------------------------------------------------
    suspend fun createSale(
        tenantId: String = currentTenantId,
        customerId: String?,
        customerName: String,
        customerPhone: String = "",
        items: List<Map<String, Any>>,
        paymentMethod: String,
        amountPaid: Double,
        taxType: String = GstTaxType.INTRA_STATE.code,
        placeOfSupply: String = ""
    ): Result<Map<String, Any>> {
        val saleRef = db.collection("tenants").document(tenantId).collection("sales").document()
        return try {
            val uid = requireUid()
            val email = requireEmail()
            require(tenantId.isNotBlank()) { "Active pharmacy tenant is required" }

            val saleId = saleRef.id
            val invoiceNumber = "INV-${System.currentTimeMillis().toString().takeLast(6)}"
            val resolvedTaxType = GstTaxType.fromCode(taxType)

            val batchDeductions = mutableMapOf<String, Int>()
            val productDeductions = mutableMapOf<String, Int>()

            val rawItems = items.take(100)
            for (item in rawItems) {
                val batchId = item["batchId"] as? String ?: ""
                val productId = item["productId"] as? String ?: ""
                val qty = ((item["quantity"] as? Number)?.toInt() ?: 1).coerceAtLeast(1)
                if (batchId.isNotBlank()) batchDeductions[batchId] = (batchDeductions[batchId] ?: 0) + qty
                if (productId.isNotBlank()) productDeductions[productId] = (productDeductions[productId] ?: 0) + qty
            }

            val tenantRef = db.collection("tenants").document(tenantId)
            val tenantSnap = tenantRef.get().await()

            val batchSnaps = coroutineScope {
                batchDeductions.keys.map { bId ->
                    async { bId to tenantRef.collection("batches").document(bId).get().await() }
                }.awaitAll()
            }
            val batchSnapMap = batchSnaps.toMap()
            val prodSnaps = coroutineScope {
                productDeductions.keys.map { pId ->
                    async { pId to tenantRef.collection("products").document(pId).get().await() }
                }.awaitAll()
            }
            val prodSnapMap = prodSnaps.toMap()
            val explicitCustSnap = if (!customerId.isNullOrBlank()) {
                tenantRef.collection("customers").document(customerId).get().await()
            } else null

            val lineBreakdowns = mutableListOf<GstLineBreakdown>()
            var totalDiscount = 0.0
            val sanitizedItems = rawItems.map { item ->
                val batchId = item["batchId"] as? String ?: ""
                val bSnap = batchSnapMap[batchId]
                val batchNumber = (item["batchNumber"] as? String)?.takeIf { it.isNotBlank() }
                    ?: bSnap?.getString("batchNumber")
                    ?: ""
                val productId = item["productId"] as? String ?: ""
                val prodSnap = prodSnapMap[productId]
                val productName = (item["productName"] as? String)?.takeIf { it.isNotBlank() }
                    ?: prodSnap?.getString("name")
                    ?: ""
                val unit = (item["unit"] as? String)?.takeIf { it.isNotBlank() }
                    ?: prodSnap?.getString("unit")?.takeIf { it.isNotBlank() }
                    ?: "PCS"
                val mfgDate = ((item["mfgDate"] as? Number)?.toLong()
                    ?: (bSnap?.get("mfgDate") as? Number)?.toLong()
                    ?: 0L).coerceAtLeast(0L)
                val expiryDate = ((item["expiryDate"] as? Number)?.toLong()
                    ?: (bSnap?.get("expiryDate") as? Number)?.toLong()
                    ?: 0L).coerceAtLeast(0L)
                val qty = ((item["quantity"] as? Number)?.toInt() ?: 1).coerceAtLeast(1)
                val unitPrice = ((item["price"] as? Number)?.toDouble()
                    ?: (item["unitPrice"] as? Number)?.toDouble()
                    ?: 0.0).coerceAtLeast(0.0)
                val mrp = ((item["mrp"] as? Number)?.toDouble()
                    ?: (bSnap?.get("sellingPrice") as? Number)?.toDouble()
                    ?: (prodSnap?.get("sellingPrice") as? Number)?.toDouble()
                    ?: unitPrice).coerceAtLeast(0.0)
                val discountPercent = ((item["discountPercent"] as? Number)?.toDouble() ?: 0.0).coerceIn(0.0, 100.0)
                val rawGross = qty * unitPrice
                val discountAmount = GstTaxEngine.cleanMoney(
                    ((item["discountAmount"] as? Number)?.toDouble() ?: (rawGross * discountPercent / 100.0))
                        .coerceIn(0.0, rawGross)
                )
                totalDiscount += discountAmount
                val lineGross = GstTaxEngine.cleanMoney((rawGross - discountAmount).coerceAtLeast(0.0))
                val resolvedHsn = GstTaxEngine.sanitizeHsn(
                    (item["hsnCode"] as? String)?.takeIf { it.isNotBlank() }
                        ?: prodSnap?.getString("hsnCode")?.takeIf { it.isNotBlank() }
                        ?: "3004"
                ).ifBlank { "3004" }
                val resolvedGstRate = ((item["gstRate"] as? Number)?.toDouble()
                    ?: (prodSnap?.get("taxRate") as? Number)?.toDouble()
                    ?: 12.0).coerceIn(0.0, 100.0)
                val breakdown = GstTaxEngine.calculateInclusiveLine(
                    grossAmount = lineGross,
                    gstRate = resolvedGstRate,
                    quantity = qty,
                    hsnCode = resolvedHsn,
                    taxType = resolvedTaxType
                )
                lineBreakdowns.add(breakdown)

                buildMap<String, Any> {
                    put("batchId", batchId)
                    if (batchNumber.isNotBlank()) put("batchNumber", batchNumber.take(80))
                    put("productId", productId)
                    if (productName.isNotBlank()) put("productName", productName.take(160))
                    put("unit", unit.take(40))
                    if (mfgDate > 0L) put("mfgDate", mfgDate)
                    if (expiryDate > 0L) put("expiryDate", expiryDate)
                    put("hsnCode", breakdown.hsnCode)
                    put("gstRate", breakdown.gstRate)
                    put("quantity", qty)
                    put("mrp", GstTaxEngine.cleanMoney(mrp))
                    put("price", GstTaxEngine.cleanMoney(unitPrice))
                    put("discountPercent", GstTaxEngine.cleanMoney(discountPercent))
                    put("discountAmount", discountAmount)
                    put("taxableAmount", breakdown.taxableAmount)
                    put("cgstAmount", breakdown.cgstAmount)
                    put("sgstAmount", breakdown.sgstAmount)
                    put("igstAmount", breakdown.igstAmount)
                    put("taxAmount", breakdown.taxAmount)
                    put("subtotal", breakdown.grossAmount)
                }
            }

            val gstTotals = GstTaxEngine.summarizeLines(lineBreakdowns, resolvedTaxType)
            val totalAmount = gstTotals.grossTotal
            val cleanPaid = cleanMoney(amountPaid.coerceIn(0.0, totalAmount))
            val cleanDiscountTotal = GstTaxEngine.cleanMoney(totalDiscount)
            val due = cleanMoney((totalAmount - cleanPaid).coerceAtLeast(0.0))
            val cleanCustomerName = customerName.trim().ifBlank { "Walk-in Customer" }.take(140)
            val cleanInputPhone = customerPhone.trim().take(40)

            val matchedCustSnap = if ((explicitCustSnap == null || !explicitCustSnap.exists()) && due > 0.0 && cleanInputPhone.isNotBlank()) {
                tenantRef.collection("customers")
                    .whereEqualTo("ownerUid", uid)
                    .whereEqualTo("phone", cleanInputPhone)
                    .limit(1)
                    .get()
                    .await()
                    .documents
                    .firstOrNull()
            } else null
            val custSnap = explicitCustSnap?.takeIf { it.exists() } ?: matchedCustSnap

            val batch = db.batch()
            for ((bId, snap) in batchSnaps) {
                if (snap.exists()) {
                    val deduct = batchDeductions[bId] ?: 0
                    val currentQty = (snap.get("quantity") as? Number)?.toInt() ?: 0
                    batch.update(
                        snap.reference,
                        mapOf(
                            "quantity" to (currentQty - deduct).coerceAtLeast(0),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }

            for ((pId, snap) in prodSnaps) {
                if (snap.exists()) {
                    val deduct = productDeductions[pId] ?: 0
                    val currentStock = (snap.get("totalStock") as? Number)?.toInt() ?: 0
                    batch.update(
                        snap.reference,
                        mapOf(
                            "totalStock" to (currentStock - deduct).coerceAtLeast(0),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }

            val resolvedPlaceOfSupply = placeOfSupply.trim()
                .ifBlank { custSnap?.getString("placeOfSupply").orEmpty().trim() }
                .take(80)

            var resolvedCustomerId = custSnap?.takeIf { it.exists() }?.id ?: ""
            val custPhone = cleanInputPhone.ifBlank { custSnap?.getString("phone").orEmpty().trim() }.take(40)
            if (custSnap != null && custSnap.exists()) {
                if (due > 0.0) {
                    val currentBal = (custSnap.get("balance") as? Number)?.toDouble() ?: 0.0
                    batch.update(
                        custSnap.reference,
                        mapOf(
                            "balance" to cleanMoney(currentBal + due),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            } else if (due > 0.0) {
                val newCustRef = tenantRef.collection("customers").document()
                resolvedCustomerId = newCustRef.id
                batch.set(
                    newCustRef,
                    mapOf(
                        "ownerUid" to uid,
                        "name" to cleanCustomerName.take(120),
                        "contactPerson" to "",
                        "phone" to custPhone,
                        "email" to "",
                        "address" to "",
                        "gstin" to "",
                        "drugLicenseNumber" to "",
                        "placeOfSupply" to resolvedPlaceOfSupply,
                        "balance" to due,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }

            val custContactPerson = custSnap?.getString("contactPerson").orEmpty().trim().take(120)
            val custAddress = custSnap?.getString("address").orEmpty().trim().take(300)
            val custGstin = custSnap?.getString("gstin").orEmpty().trim().take(40)
            val custDlNo = custSnap?.getString("drugLicenseNumber").orEmpty().trim().take(80)

            val salePayload = buildMap<String, Any> {
                put("ownerUid", uid)
                put("invoiceNumber", invoiceNumber)
                if (resolvedCustomerId.isNotBlank()) put("customerId", resolvedCustomerId)
                put("customerName", cleanCustomerName)
                if (custContactPerson.isNotBlank()) put("customerContactPerson", custContactPerson)
                if (custPhone.isNotBlank()) put("customerPhone", custPhone)
                if (custAddress.isNotBlank()) put("customerAddress", custAddress)
                if (custGstin.isNotBlank()) put("customerGstin", custGstin)
                if (custDlNo.isNotBlank()) put("customerDlNo", custDlNo)
                if (resolvedPlaceOfSupply.isNotBlank()) put("placeOfSupply", resolvedPlaceOfSupply)
                put("items", sanitizedItems)
                put("taxType", resolvedTaxType.code)
                put("taxableAmount", gstTotals.taxableTotal)
                put("totalDiscount", cleanDiscountTotal)
                put("cgstAmount", gstTotals.cgstTotal)
                put("sgstAmount", gstTotals.sgstTotal)
                put("igstAmount", gstTotals.igstTotal)
                put("totalTax", gstTotals.taxTotal)
                put("totalAmount", totalAmount)
                put("amountPaid", cleanPaid)
                put("paymentMethod", paymentMethod.trim().ifBlank { "Cash" }.take(40))
                put("status", "COMPLETED")
                if (email.isNotBlank()) put("createdBy", email.take(160))
                put("timestamp", FieldValue.serverTimestamp())
                put("updatedAt", FieldValue.serverTimestamp())
            }
            batch.set(saleRef, salePayload)

            val saleDetails = "Generated invoice $invoiceNumber for $cleanCustomerName (₹${"%.2f".format(totalAmount)})"
            addAuditLogToBatch(
                batch = batch,
                tenantId = tenantId,
                uid = uid,
                actorEmail = email,
                action = "CREATE_SALE",
                referenceId = saleId,
                details = saleDetails
            )

            val todayKey = todayDateKey()
            val storedDate = tenantSnap.getString("todaySalesDate") ?: ""
            val prevTodayTotal = if (storedDate == todayKey) {
                (tenantSnap.get("todaySalesTotal") as? Number)?.toDouble() ?: 0.0
            } else 0.0
            val prevTodayCount = if (storedDate == todayKey) {
                (tenantSnap.get("todaySalesCount") as? Number)?.toInt() ?: 0
            } else 0
            val prevTotalSalesCount = (tenantSnap.get("totalSalesCount") as? Number)?.toInt() ?: 0

            batch.update(
                tenantRef,
                mapOf(
                    "todaySalesTotal" to cleanMoney(prevTodayTotal + totalAmount),
                    "todaySalesCount" to (prevTodayCount + 1),
                    "todaySalesDate" to todayKey,
                    "totalSalesCount" to (prevTotalSalesCount + 1),
                    "lastSaleAt" to FieldValue.serverTimestamp(),
                    "lastActivityType" to "BILLING",
                    "lastActivityDetails" to "Invoice $invoiceNumber • ₹${"%,.0f".format(totalAmount)} ($cleanCustomerName)".take(300),
                    "lastActivityAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )

            batch.commit().await()
            Result.success(
                mapOf(
                    "saleId" to saleId,
                    "customerId" to resolvedCustomerId,
                    "invoiceNumber" to invoiceNumber,
                    "totalAmount" to totalAmount,
                    "taxType" to resolvedTaxType.code,
                    "taxableAmount" to gstTotals.taxableTotal,
                    "cgstAmount" to gstTotals.cgstTotal,
                    "sgstAmount" to gstTotals.sgstTotal,
                    "igstAmount" to gstTotals.igstTotal,
                    "totalTax" to gstTotals.taxTotal
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, saleRef.path)
            Result.failure(e)
        }
    }

    suspend fun createSalesReturn(
        tenantId: String = currentTenantId,
        saleId: String,
        items: List<Map<String, Any>>,
        reason: String
    ): Result<Map<String, Any>> {
        val retRef = db.collection("tenants").document(tenantId).collection("sales_returns").document()
        return try {
            val uid = requireUid()
            val email = requireEmail()
            require(tenantId.isNotBlank() && saleId.isNotBlank()) { "Sale ID is required for return" }

            val tenantRef = db.collection("tenants").document(tenantId)
            val saleSnap = tenantRef.collection("sales").document(saleId).get().await()
            val invoiceNumber = saleSnap.getString("invoiceNumber") ?: ""
            val customerId = saleSnap.getString("customerId") ?: ""

            var totalRefund = 0.0
            val batchRestock = mutableMapOf<String, Int>()
            val productRestock = mutableMapOf<String, Int>()

            val sanitizedItems = items.take(100).map { item ->
                val batchId = item["batchId"] as? String ?: ""
                val productId = item["productId"] as? String ?: ""
                val qty = ((item["quantity"] as? Number)?.toInt() ?: 1).coerceAtLeast(1)
                val price = (item["price"] as? Number)?.toDouble()
                    ?: (item["unitPrice"] as? Number)?.toDouble()
                    ?: 0.0
                totalRefund += qty * price
                if (batchId.isNotBlank()) batchRestock[batchId] = (batchRestock[batchId] ?: 0) + qty
                if (productId.isNotBlank()) productRestock[productId] = (productRestock[productId] ?: 0) + qty
                item
            }
            totalRefund = cleanMoney(totalRefund)

            val batchSnaps = coroutineScope {
                batchRestock.keys.map { bId ->
                    async { bId to tenantRef.collection("batches").document(bId).get().await() }
                }.awaitAll()
            }
            val prodSnaps = coroutineScope {
                productRestock.keys.map { pId ->
                    async { pId to tenantRef.collection("products").document(pId).get().await() }
                }.awaitAll()
            }

            val saleStatus = saleSnap.getString("status") ?: "COMPLETED"
            val saleTotal = (saleSnap.get("totalAmount") as? Number)?.toDouble() ?: 0.0
            val salePaid = (saleSnap.get("amountPaid") as? Number)?.toDouble() ?: 0.0
            val unpaidDue = if (saleStatus == "COMPLETED") {
                cleanMoney((saleTotal - salePaid).coerceAtLeast(0.0))
            } else 0.0
            val custSnap = if (unpaidDue >= 0.01 && customerId.isNotBlank()) {
                tenantRef.collection("customers").document(customerId).get().await()
            } else null

            val batch = db.batch()
            for ((bId, snap) in batchSnaps) {
                if (snap.exists()) {
                    val add = batchRestock[bId] ?: 0
                    val currentQty = (snap.get("quantity") as? Number)?.toInt() ?: 0
                    batch.update(
                        snap.reference,
                        mapOf(
                            "quantity" to currentQty + add,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }
            for ((pId, snap) in prodSnaps) {
                if (snap.exists()) {
                    val add = productRestock[pId] ?: 0
                    val currentStock = (snap.get("totalStock") as? Number)?.toInt() ?: 0
                    batch.update(
                        snap.reference,
                        mapOf(
                            "totalStock" to currentStock + add,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }
            if (saleSnap.exists() && saleStatus == "COMPLETED") {
                batch.update(
                    saleSnap.reference,
                    mapOf(
                        "status" to "RETURNED",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            if (custSnap != null && custSnap.exists() && unpaidDue >= 0.01) {
                val curBal = cleanMoney((custSnap.get("balance") as? Number)?.toDouble() ?: 0.0)
                batch.update(
                    custSnap.reference,
                    mapOf(
                        "balance" to cleanMoney((curBal - unpaidDue).coerceAtLeast(0.0)),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }

            val cleanReason = reason.trim().ifBlank { "Customer return" }.take(300)
            val returnPayload = buildMap<String, Any> {
                put("ownerUid", uid)
                put("saleId", saleId)
                if (invoiceNumber.isNotBlank()) put("invoiceNumber", invoiceNumber.take(60))
                if (customerId.isNotBlank()) put("customerId", customerId.take(128))
                put("items", sanitizedItems)
                put("totalRefund", totalRefund)
                put("reason", cleanReason)
                if (email.isNotBlank()) put("createdBy", email.take(160))
                put("timestamp", FieldValue.serverTimestamp())
            }
            batch.set(retRef, returnPayload)

            val retDetails = "Customer return on ${invoiceNumber.ifBlank { saleId }} (₹${"%.2f".format(totalRefund)})"
            addAuditLogToBatch(
                batch = batch,
                tenantId = tenantId,
                uid = uid,
                actorEmail = email,
                action = "SALES_RETURN",
                referenceId = retRef.id,
                details = retDetails
            )
            appendTenantActivityToBatch(batch, tenantId, "RETURN", retDetails)

            batch.commit().await()
            Result.success(mapOf("returnId" to retRef.id, "totalRefund" to totalRefund))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, retRef.path)
            Result.failure(e)
        }
    }

    suspend fun createPurchase(
        tenantId: String = currentTenantId,
        supplierId: String?,
        supplierName: String,
        invoiceNumber: String,
        purchaseDate: Long,
        items: List<Map<String, Any>>,
        amountPaid: Double,
        paymentMethod: String,
        taxType: String = GstTaxType.INTRA_STATE.code,
        placeOfSupply: String = ""
    ): Result<Map<String, Any>> {
        val purchaseRef = db.collection("tenants").document(tenantId).collection("purchases").document()
        return try {
            val uid = requireUid()
            val email = requireEmail()
            require(tenantId.isNotBlank()) { "Active pharmacy tenant is required" }

            val tenantRef = db.collection("tenants").document(tenantId)
            val purchaseId = purchaseRef.id
            val resolvedTaxType = GstTaxType.fromCode(taxType)
            val productAdds = mutableMapOf<String, Int>()
            val newBatchDocs = mutableListOf<Map<String, Any>>()
            val rawItems = items.take(100)

            for (item in rawItems) {
                val productId = item["productId"] as? String ?: ""
                val qty = ((item["quantity"] as? Number)?.toInt() ?: 1).coerceAtLeast(1)
                if (productId.isNotBlank()) {
                    productAdds[productId] = (productAdds[productId] ?: 0) + qty
                }
            }

            val prodSnaps = coroutineScope {
                productAdds.keys.map { pId ->
                    async { pId to tenantRef.collection("products").document(pId).get().await() }
                }.awaitAll()
            }
            val prodSnapMap = prodSnaps.toMap()
            val explicitSuppSnap = if (!supplierId.isNullOrBlank()) {
                tenantRef.collection("suppliers").document(supplierId).get().await()
            } else null

            val lineBreakdowns = mutableListOf<GstLineBreakdown>()
            var totalDiscount = 0.0
            val sanitizedItems = rawItems.map { item ->
                val productId = item["productId"] as? String ?: ""
                val prodSnap = prodSnapMap[productId]
                val productName = (item["productName"] as? String)?.takeIf { it.isNotBlank() }
                    ?: prodSnap?.getString("name")
                    ?: ""
                val unit = (item["unit"] as? String)?.takeIf { it.isNotBlank() }
                    ?: prodSnap?.getString("unit")?.takeIf { it.isNotBlank() }
                    ?: "PCS"
                val batchNo = (item["batchNumber"] as? String ?: "").trim()
                    .ifBlank { "BAT-${System.currentTimeMillis().toString().takeLast(4)}" }
                    .take(80)
                val mfgDate = ((item["mfgDate"] as? Number)?.toLong() ?: 0L).coerceAtLeast(0L)
                val expiry = ((item["expiryDate"] as? Number)?.toLong()
                    ?: (System.currentTimeMillis() + 365L * 24 * 3600 * 1000)).coerceAtLeast(0L)
                val purchasePrice = ((item["purchasePrice"] as? Number)?.toDouble() ?: 0.0).coerceAtLeast(0.0)
                val sellingPrice = ((item["sellingPrice"] as? Number)?.toDouble() ?: purchasePrice * 1.25).coerceAtLeast(0.0)
                val mrp = ((item["mrp"] as? Number)?.toDouble() ?: sellingPrice).coerceAtLeast(0.0)
                val qty = ((item["quantity"] as? Number)?.toInt() ?: 1).coerceAtLeast(1)
                val discountPercent = ((item["discountPercent"] as? Number)?.toDouble() ?: 0.0).coerceIn(0.0, 100.0)
                val rawGross = qty * purchasePrice
                val discountAmount = GstTaxEngine.cleanMoney(
                    ((item["discountAmount"] as? Number)?.toDouble() ?: (rawGross * discountPercent / 100.0))
                        .coerceIn(0.0, rawGross)
                )
                totalDiscount += discountAmount
                val lineGross = GstTaxEngine.cleanMoney((rawGross - discountAmount).coerceAtLeast(0.0))
                val resolvedHsn = GstTaxEngine.sanitizeHsn(
                    (item["hsnCode"] as? String)?.takeIf { it.isNotBlank() }
                        ?: prodSnap?.getString("hsnCode")?.takeIf { it.isNotBlank() }
                        ?: "3004"
                ).ifBlank { "3004" }
                val resolvedGstRate = ((item["gstRate"] as? Number)?.toDouble()
                    ?: (prodSnap?.get("taxRate") as? Number)?.toDouble()
                    ?: 12.0).coerceIn(0.0, 100.0)

                val breakdown = GstTaxEngine.calculateInclusiveLine(
                    grossAmount = lineGross,
                    gstRate = resolvedGstRate,
                    quantity = qty,
                    hsnCode = resolvedHsn,
                    taxType = resolvedTaxType
                )
                lineBreakdowns.add(breakdown)

                if (productId.isNotBlank()) {
                    newBatchDocs.add(
                        buildMap {
                            put("ownerUid", uid)
                            put("productId", productId)
                            put("batchNumber", batchNo)
                            if (mfgDate > 0L) put("mfgDate", mfgDate)
                            put("expiryDate", expiry)
                            put("purchasePrice", purchasePrice)
                            put("sellingPrice", sellingPrice)
                            put("quantity", qty)
                            put("createdAt", FieldValue.serverTimestamp())
                            put("updatedAt", FieldValue.serverTimestamp())
                        }
                    )
                }

                buildMap<String, Any> {
                    put("productId", productId)
                    if (productName.isNotBlank()) put("productName", productName.take(160))
                    put("unit", unit.take(40))
                    put("batchNumber", batchNo)
                    if (mfgDate > 0L) put("mfgDate", mfgDate)
                    put("expiryDate", expiry)
                    put("hsnCode", breakdown.hsnCode)
                    put("gstRate", breakdown.gstRate)
                    put("quantity", qty)
                    put("mrp", GstTaxEngine.cleanMoney(mrp))
                    put("purchasePrice", GstTaxEngine.cleanMoney(purchasePrice))
                    put("sellingPrice", GstTaxEngine.cleanMoney(sellingPrice))
                    put("discountPercent", GstTaxEngine.cleanMoney(discountPercent))
                    put("discountAmount", discountAmount)
                    put("taxableAmount", breakdown.taxableAmount)
                    put("cgstAmount", breakdown.cgstAmount)
                    put("sgstAmount", breakdown.sgstAmount)
                    put("igstAmount", breakdown.igstAmount)
                    put("taxAmount", breakdown.taxAmount)
                    put("subtotal", breakdown.grossAmount)
                }
            }

            val gstTotals = GstTaxEngine.summarizeLines(lineBreakdowns, resolvedTaxType)
            val totalAmount = gstTotals.grossTotal
            val cleanPaid = cleanMoney(amountPaid.coerceIn(0.0, totalAmount))
            val cleanDiscountTotal = GstTaxEngine.cleanMoney(totalDiscount)
            val outstanding = cleanMoney((totalAmount - cleanPaid).coerceAtLeast(0.0))
            val paymentStatus = when {
                outstanding <= 0.0 -> "PAID"
                cleanPaid > 0.0 -> "PARTIAL"
                else -> "UNPAID"
            }

            val cleanInvoice = invoiceNumber.trim().ifBlank { "SUP-${System.currentTimeMillis().toString().takeLast(6)}" }.take(80)
            val cleanSuppName = supplierName.trim().ifBlank { "General Supplier" }.take(140)
            val matchedSuppSnap = if (explicitSuppSnap == null && outstanding > 0.0) {
                tenantRef.collection("suppliers")
                    .whereEqualTo("ownerUid", uid)
                    .get()
                    .await()
                    .documents
                    .firstOrNull {
                        (it.getString("name") ?: "").trim().equals(cleanSuppName, ignoreCase = true)
                    }
            } else null
            val suppSnap = explicitSuppSnap ?: matchedSuppSnap

            val batch = db.batch()
            for (batchPayload in newBatchDocs) {
                val batchDoc = tenantRef.collection("batches").document()
                batch.set(batchDoc, batchPayload)
            }
            for ((pId, snap) in prodSnaps) {
                if (snap.exists()) {
                    val add = productAdds[pId] ?: 0
                    val currentStock = (snap.get("totalStock") as? Number)?.toInt() ?: 0
                    batch.update(
                        snap.reference,
                        mapOf(
                            "totalStock" to currentStock + add,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }

            val resolvedPlaceOfSupply = placeOfSupply.trim()
                .ifBlank { suppSnap?.getString("placeOfSupply").orEmpty().trim() }
                .take(80)

            var resolvedSupplierId = suppSnap?.id ?: (supplierId?.trim()?.take(128) ?: "")
            if (suppSnap != null && suppSnap.exists()) {
                if (outstanding > 0.0) {
                    val currentBal = (suppSnap.get("balance") as? Number)?.toDouble() ?: 0.0
                    batch.update(
                        suppSnap.reference,
                        mapOf(
                            "balance" to cleanMoney(currentBal + outstanding),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            } else if (outstanding > 0.0) {
                val newSuppRef = tenantRef.collection("suppliers").document()
                resolvedSupplierId = newSuppRef.id
                batch.set(
                    newSuppRef,
                    mapOf(
                        "ownerUid" to uid,
                        "name" to cleanSuppName,
                        "contactPerson" to "",
                        "phone" to "",
                        "email" to "",
                        "address" to "",
                        "gstin" to "",
                        "drugLicenseNumber" to "",
                        "placeOfSupply" to resolvedPlaceOfSupply,
                        "balance" to outstanding,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }

            val suppContactPerson = suppSnap?.getString("contactPerson").orEmpty().trim().take(120)
            val suppPhone = suppSnap?.getString("phone").orEmpty().trim().take(40)
            val suppAddress = suppSnap?.getString("address").orEmpty().trim().take(300)
            val suppGstin = suppSnap?.getString("gstin").orEmpty().trim().take(40)
            val suppDlNo = suppSnap?.getString("drugLicenseNumber").orEmpty().trim().take(80)

            val purchasePayload = buildMap<String, Any> {
                put("ownerUid", uid)
                put("invoiceNumber", cleanInvoice)
                if (resolvedSupplierId.isNotBlank()) put("supplierId", resolvedSupplierId)
                put("supplierName", cleanSuppName)
                if (suppContactPerson.isNotBlank()) put("supplierContactPerson", suppContactPerson)
                if (suppPhone.isNotBlank()) put("supplierPhone", suppPhone)
                if (suppAddress.isNotBlank()) put("supplierAddress", suppAddress)
                if (suppGstin.isNotBlank()) put("supplierGstin", suppGstin)
                if (suppDlNo.isNotBlank()) put("supplierDlNo", suppDlNo)
                if (resolvedPlaceOfSupply.isNotBlank()) put("placeOfSupply", resolvedPlaceOfSupply)
                put("purchaseDate", purchaseDate.coerceAtLeast(0L))
                put("items", sanitizedItems)
                put("taxType", resolvedTaxType.code)
                put("taxableAmount", gstTotals.taxableTotal)
                put("totalDiscount", cleanDiscountTotal)
                put("cgstAmount", gstTotals.cgstTotal)
                put("sgstAmount", gstTotals.sgstTotal)
                put("igstAmount", gstTotals.igstTotal)
                put("totalTax", gstTotals.taxTotal)
                put("totalAmount", totalAmount)
                put("amountPaid", cleanPaid)
                put("outstanding", outstanding)
                put("paymentStatus", paymentStatus)
                put("paymentMethod", paymentMethod.trim().ifBlank { if (cleanPaid <= 0.0 && totalAmount > 0.0) "Credit (Udhar)" else "Cash" }.take(40))
                if (email.isNotBlank()) put("createdBy", email.take(160))
                put("timestamp", FieldValue.serverTimestamp())
                put("updatedAt", FieldValue.serverTimestamp())
            }
            batch.set(purchaseRef, purchasePayload)

            val purDetails = "Recorded inward stock bill $cleanInvoice from $cleanSuppName (₹${"%.2f".format(totalAmount)})"
            addAuditLogToBatch(
                batch = batch,
                tenantId = tenantId,
                uid = uid,
                actorEmail = email,
                action = "CREATE_PURCHASE",
                referenceId = purchaseId,
                details = purDetails
            )
            appendTenantActivityToBatch(batch, tenantId, "PURCHASE", purDetails)

            batch.commit().await()
            Result.success(mapOf("purchaseId" to purchaseId, "supplierId" to resolvedSupplierId, "invoiceNumber" to cleanInvoice))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, purchaseRef.path)
            Result.failure(e)
        }
    }

    suspend fun createPurchaseReturn(
        tenantId: String = currentTenantId,
        purchaseId: String,
        supplierId: String?,
        items: List<Map<String, Any>>,
        reason: String
    ): Result<Map<String, Any>> {
        val retRef = db.collection("tenants").document(tenantId).collection("purchase_returns").document()
        return try {
            val uid = requireUid()
            val email = requireEmail()
            require(tenantId.isNotBlank() && purchaseId.isNotBlank()) { "Purchase ID is required for return" }

            val tenantRef = db.collection("tenants").document(tenantId)
            var totalReturnAmount = 0.0
            val batchDeductions = mutableMapOf<String, Int>()
            val productDeductions = mutableMapOf<String, Int>()

            val sanitizedItems = items.take(100).map { item ->
                val batchId = item["batchId"] as? String ?: ""
                val productId = item["productId"] as? String ?: ""
                val qty = ((item["quantity"] as? Number)?.toInt() ?: 1).coerceAtLeast(1)
                val cost = (item["price"] as? Number)?.toDouble()
                    ?: (item["purchasePrice"] as? Number)?.toDouble()
                    ?: 0.0
                totalReturnAmount += qty * cost
                if (batchId.isNotBlank()) batchDeductions[batchId] = (batchDeductions[batchId] ?: 0) + qty
                if (productId.isNotBlank()) productDeductions[productId] = (productDeductions[productId] ?: 0) + qty
                item
            }
            totalReturnAmount = cleanMoney(totalReturnAmount)

            val batchSnaps = coroutineScope {
                batchDeductions.keys.map { bId ->
                    async { bId to tenantRef.collection("batches").document(bId).get().await() }
                }.awaitAll()
            }
            val prodSnaps = coroutineScope {
                productDeductions.keys.map { pId ->
                    async { pId to tenantRef.collection("products").document(pId).get().await() }
                }.awaitAll()
            }

            val batch = db.batch()
            for ((bId, snap) in batchSnaps) {
                if (snap.exists()) {
                    val deduct = batchDeductions[bId] ?: 0
                    val currentQty = (snap.get("quantity") as? Number)?.toInt() ?: 0
                    batch.update(
                        snap.reference,
                        mapOf(
                            "quantity" to (currentQty - deduct).coerceAtLeast(0),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }
            for ((pId, snap) in prodSnaps) {
                if (snap.exists()) {
                    val deduct = productDeductions[pId] ?: 0
                    val currentStock = (snap.get("totalStock") as? Number)?.toInt() ?: 0
                    batch.update(
                        snap.reference,
                        mapOf(
                            "totalStock" to (currentStock - deduct).coerceAtLeast(0),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }

            val cleanReason = reason.trim().ifBlank { "Supplier return" }.take(300)
            val returnPayload = buildMap<String, Any> {
                put("ownerUid", uid)
                put("purchaseId", purchaseId)
                if (!supplierId.isNullOrBlank()) put("supplierId", supplierId.take(128))
                put("items", sanitizedItems)
                put("totalAmount", totalReturnAmount)
                put("reason", cleanReason)
                if (email.isNotBlank()) put("createdBy", email.take(160))
                put("timestamp", FieldValue.serverTimestamp())
            }
            batch.set(retRef, returnPayload)

            val purRetDetails = "Supplier return on $purchaseId (₹${"%.2f".format(totalReturnAmount)})"
            addAuditLogToBatch(
                batch = batch,
                tenantId = tenantId,
                uid = uid,
                actorEmail = email,
                action = "PURCHASE_RETURN",
                referenceId = retRef.id,
                details = purRetDetails
            )
            appendTenantActivityToBatch(batch, tenantId, "RETURN", purRetDetails)

            batch.commit().await()
            Result.success(mapOf("returnId" to retRef.id, "totalAmount" to totalReturnAmount))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, retRef.path)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------
    // KHATA & SUPPLIER SETTLEMENTS
    // -------------------------------------------------------------
    suspend fun recordCustomerPayment(
        tenantId: String = currentTenantId,
        customerId: String,
        customerName: String,
        amount: Double,
        paymentMethod: String,
        reference: String,
        saleId: String? = null,
        customerPhone: String = ""
    ): Result<String> {
        val paymentDoc = db.collection("tenants").document(tenantId).collection("customer_payments").document()
        return try {
            val uid = requireUid()
            val email = requireEmail()
            val cleanPayAmount = cleanMoney(amount)
            require(
                tenantId.isNotBlank() &&
                    (customerId.isNotBlank() || customerName.isNotBlank() || !saleId.isNullOrBlank()) &&
                    cleanPayAmount > 0.0
            ) {
                "Valid customer and positive payment amount are required"
            }

            val tenantRef = db.collection("tenants").document(tenantId)
            val customersCol = tenantRef.collection("customers")
            val salesCol = tenantRef.collection("sales")

            // Scoped reads: direct saleId fetch + single customer fetch + customerId-indexed sales query.
            val targetSaleSnap = if (!saleId.isNullOrBlank()) {
                salesCol.document(saleId).get().await().takeIf { it.exists() }
            } else null

            val seedCustomerId = customerId.trim()
                .ifBlank { targetSaleSnap?.getString("customerId")?.trim() ?: "" }
            val cleanName = customerName.trim()
                .ifBlank { targetSaleSnap?.getString("customerName")?.trim() ?: "Walk-in Customer" }
                .take(120)
            val cleanPhone = customerPhone.trim()
                .ifBlank { targetSaleSnap?.getString("customerPhone")?.trim() ?: "" }
                .take(40)

            val custSnapById = if (seedCustomerId.isNotBlank()) {
                customersCol.document(seedCustomerId).get().await().takeIf { it.exists() }
            } else null
            val existingCustSnap = custSnapById ?: if (cleanPhone.isNotBlank()) {
                customersCol
                    .whereEqualTo("ownerUid", uid)
                    .whereEqualTo("phone", cleanPhone)
                    .limit(1)
                    .get()
                    .await()
                    .documents
                    .firstOrNull()
            } else null

            val resolvedCustomerRef = existingCustSnap?.reference ?: customersCol.document()
            val resolvedCustomerId = resolvedCustomerRef.id
            val resolvedCustomerPhone = existingCustSnap?.getString("phone").orEmpty().trim()
                .ifBlank { cleanPhone }
                .take(40)
            val knownCustomerIds = if (existingCustSnap != null) setOf(existingCustSnap.id) else emptySet()
            val targetCustomerModel = Customer(
                id = resolvedCustomerId,
                name = cleanName,
                phone = resolvedCustomerPhone
            )

            val scopedSalesMap = LinkedHashMap<String, DocumentSnapshot>()
            if (targetSaleSnap != null && (targetSaleSnap.getString("status") ?: "COMPLETED") == "COMPLETED") {
                scopedSalesMap[targetSaleSnap.id] = targetSaleSnap
            }
            if (existingCustSnap != null) {
                val linkedSales = salesCol
                    .whereEqualTo("ownerUid", uid)
                    .whereEqualTo("customerId", existingCustSnap.id)
                    .orderBy("timestamp", Query.Direction.DESCENDING)
                    .limit(200)
                    .get()
                    .await()
                    .documents
                for (doc in linkedSales) {
                    if ((doc.getString("status") ?: "COMPLETED") == "COMPLETED") {
                        scopedSalesMap[doc.id] = doc
                    }
                }
            } else if (targetSaleSnap == null && cleanPhone.isNotBlank()) {
                // Narrow fallback only when unlinked walk-in phone collection has no explicit saleId or customer doc.
                val phoneSales = salesCol
                    .whereEqualTo("ownerUid", uid)
                    .whereEqualTo("customerPhone", cleanPhone)
                    .limit(50)
                    .get()
                    .await()
                    .documents
                for (doc in phoneSales) {
                    if ((doc.getString("status") ?: "COMPLETED") == "COMPLETED") {
                        scopedSalesMap[doc.id] = doc
                    }
                }
            }

            val candidateSalesDocs = scopedSalesMap.values.filter { doc ->
                if (!saleId.isNullOrBlank() && doc.id == saleId) return@filter true
                val cid = doc.getString("customerId")?.trim().orEmpty()
                if (cid.isNotBlank() && cid == resolvedCustomerId) return@filter true
                DuesEngine.doesSaleMatchCustomer(
                    sale = Sale(
                        id = doc.id,
                        customerId = cid,
                        customerName = doc.getString("customerName").orEmpty(),
                        customerPhone = doc.getString("customerPhone").orEmpty()
                    ),
                    customer = targetCustomerModel,
                    knownCustomerIds = knownCustomerIds
                )
            }

            val currentStoredBalance = existingCustSnap?.let {
                cleanMoney((it.get("balance") as? Number)?.toDouble() ?: 0.0)
            } ?: 0.0

            val allocation = DuesEngine.planCustomerPaymentAllocation(
                paymentAmount = cleanPayAmount,
                targetSaleId = saleId,
                currentStoredBalance = currentStoredBalance,
                candidateSales = candidateSalesDocs.map { doc ->
                    val existingCid = doc.getString("customerId")?.trim().orEmpty()
                    val tsMs = doc.getTimestamp("timestamp")?.toDate()?.time
                        ?: (doc.get("timestamp") as? Number)?.toLong()
                        ?: 0L
                    AllocatableSaleInput(
                        id = doc.id,
                        totalAmount = (doc.get("totalAmount") as? Number)?.toDouble() ?: 0.0,
                        amountPaid = (doc.get("amountPaid") as? Number)?.toDouble() ?: 0.0,
                        timestampMs = tsMs,
                        // firestore.rules only allows setting customerId when missing or empty string
                        wasUnlinked = existingCid.isEmpty(),
                        linkedToTargetCustomer = existingCustSnap != null && existingCid == existingCustSnap.id
                    )
                }
            )

            val saleDocMap = candidateSalesDocs.associateBy { it.id }
            val batch = db.batch()
            val cleanRef = reference.trim().ifBlank { "RCPT-${System.currentTimeMillis().toString().takeLast(5)}" }.take(120)

            val payPayload = buildMap<String, Any> {
                put("ownerUid", uid)
                put("customerId", resolvedCustomerId)
                put("customerName", cleanName)
                if (!saleId.isNullOrBlank()) put("saleId", saleId.take(128))
                put("amount", cleanPayAmount)
                put("paymentMethod", paymentMethod.trim().ifBlank { "Cash" }.take(40))
                put("reference", cleanRef)
                if (email.isNotBlank()) put("createdBy", email.take(160))
                put("timestamp", FieldValue.serverTimestamp())
            }
            batch.set(paymentDoc, payPayload)

            for (updItem in allocation.saleUpdates) {
                val sDoc = saleDocMap[updItem.saleId] ?: continue
                val saleUpdates = buildMap<String, Any> {
                    if (updItem.linkCustomer && resolvedCustomerId.isNotBlank()) {
                        put("customerId", resolvedCustomerId)
                    }
                    put("amountPaid", updItem.newAmountPaid)
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                batch.update(sDoc.reference, saleUpdates)
            }

            if (existingCustSnap != null && existingCustSnap.exists()) {
                batch.update(
                    resolvedCustomerRef,
                    mapOf(
                        "balance" to allocation.newCustomerBalance,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            } else {
                batch.set(
                    resolvedCustomerRef,
                    mapOf(
                        "ownerUid" to uid,
                        "name" to cleanName,
                        "contactPerson" to "",
                        "phone" to resolvedCustomerPhone,
                        "email" to "",
                        "address" to "",
                        "gstin" to "",
                        "drugLicenseNumber" to "",
                        "placeOfSupply" to "",
                        "balance" to allocation.newCustomerBalance,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }

            val custPayDetails = "Collected ₹${"%.2f".format(cleanPayAmount)} via $paymentMethod from $cleanName"
            addAuditLogToBatch(
                batch = batch,
                tenantId = tenantId,
                uid = uid,
                actorEmail = email,
                action = "CUSTOMER_PAYMENT",
                referenceId = paymentDoc.id,
                details = custPayDetails
            )
            appendTenantActivityToBatch(batch, tenantId, "KHATA", custPayDetails)

            batch.commit().await()
            Result.success(paymentDoc.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, paymentDoc.path)
            Result.failure(e)
        }
    }

    suspend fun recordSupplierPayment(
        tenantId: String = currentTenantId,
        supplierId: String,
        supplierName: String,
        purchaseId: String?,
        amount: Double,
        paymentMethod: String,
        reference: String
    ): Result<String> {
        val paymentDoc = db.collection("tenants").document(tenantId).collection("supplier_payments").document()
        return try {
            val uid = requireUid()
            val email = requireEmail()
            val cleanPayAmount = cleanMoney(amount)
            require(
                tenantId.isNotBlank() &&
                    (supplierId.isNotBlank() || supplierName.isNotBlank() || !purchaseId.isNullOrBlank()) &&
                    cleanPayAmount > 0.0
            ) {
                "Valid supplier and positive payment amount are required"
            }

            val tenantRef = db.collection("tenants").document(tenantId)
            val suppliersCol = tenantRef.collection("suppliers")
            val purchasesCol = tenantRef.collection("purchases")

            val targetPurchaseSnap = if (!purchaseId.isNullOrBlank()) {
                purchasesCol.document(purchaseId).get().await()
            } else null

            val seedSupplierId = supplierId.trim()
                .ifBlank { targetPurchaseSnap?.getString("supplierId")?.trim() ?: "" }
            val cleanName = supplierName.trim()
                .ifBlank { targetPurchaseSnap?.getString("supplierName")?.trim() ?: "General Supplier" }
                .take(140)

            val suppSnapById = if (seedSupplierId.isNotBlank()) {
                suppliersCol.document(seedSupplierId).get().await()
            } else null
            val matchedSupp = if (suppSnapById == null || !suppSnapById.exists()) {
                suppliersCol.whereEqualTo("ownerUid", uid)
                    .get()
                    .await()
                    .documents
                    .firstOrNull { (it.getString("name") ?: "").trim().equals(cleanName, ignoreCase = true) }
            } else null
            val existingSuppSnap = if (suppSnapById != null && suppSnapById.exists()) suppSnapById else matchedSupp

            val resolvedSupplierRef = existingSuppSnap?.reference ?: suppliersCol.document()
            val resolvedSupplierId = resolvedSupplierRef.id

            val allOwnerPurchasesSnap = if (
                purchaseId.isNullOrBlank() ||
                existingSuppSnap == null ||
                targetPurchaseSnap?.getString("supplierId").isNullOrBlank()
            ) {
                purchasesCol.whereEqualTo("ownerUid", uid).get().await()
            } else null

            val batch = db.batch()
            val cleanRef = reference.trim().ifBlank { "PAY-${System.currentTimeMillis().toString().takeLast(5)}" }.take(120)

            val payPayload = buildMap<String, Any> {
                put("ownerUid", uid)
                put("supplierId", resolvedSupplierId)
                put("supplierName", cleanName)
                if (!purchaseId.isNullOrBlank()) put("purchaseId", purchaseId.take(128))
                put("amount", cleanPayAmount)
                put("paymentMethod", paymentMethod.trim().ifBlank { "Bank Transfer" }.take(40))
                put("reference", cleanRef)
                if (email.isNotBlank()) put("createdBy", email.take(160))
                put("timestamp", FieldValue.serverTimestamp())
            }
            batch.set(paymentDoc, payPayload)

            var unlinkedOutAdded = 0.0

            if (targetPurchaseSnap != null && targetPurchaseSnap.exists() && targetPurchaseSnap.getString("paymentStatus") != "PAID") {
                val totalAmt = cleanMoney((targetPurchaseSnap.get("totalAmount") as? Number)?.toDouble() ?: 0.0)
                val curOut = cleanMoney((targetPurchaseSnap.get("outstanding") as? Number)?.toDouble() ?: 0.0)
                if (curOut >= 0.01) {
                    val curPaid = cleanMoney((targetPurchaseSnap.get("amountPaid") as? Number)?.toDouble() ?: 0.0)
                    val applyAmt = min(cleanPayAmount, curOut)
                    val newPaid = min(totalAmt, cleanMoney(curPaid + applyAmt))
                    val newOut = cleanMoney((totalAmt - newPaid).coerceAtLeast(0.0))
                    val status = if (newOut <= 0.0) "PAID" else "PARTIAL"
                    val existingTargetSuppId = targetPurchaseSnap.getString("supplierId")?.trim().orEmpty()
                    val wasUnlinked = existingTargetSuppId.isBlank()
                    val targetLinkedToResolvedSupp = existingSuppSnap != null && existingTargetSuppId == existingSuppSnap.id
                    if (wasUnlinked || !targetLinkedToResolvedSupp) {
                        unlinkedOutAdded = cleanMoney(unlinkedOutAdded + curOut)
                    }
                    val purUpdates = buildMap<String, Any> {
                        if (wasUnlinked) put("supplierId", resolvedSupplierId)
                        put("amountPaid", newPaid)
                        put("outstanding", newOut)
                        put("paymentStatus", status)
                        put("updatedAt", FieldValue.serverTimestamp())
                    }
                    batch.update(targetPurchaseSnap.reference, purUpdates)
                }
            } else if (allOwnerPurchasesSnap != null) {
                var remaining = cleanPayAmount
                val sortedDocs = allOwnerPurchasesSnap.documents
                    .filter { doc ->
                        doc.getString("paymentStatus") != "PAID" &&
                            ((doc.getString("supplierId") ?: "") == resolvedSupplierId ||
                                (doc.getString("supplierId").isNullOrBlank() &&
                                    (doc.getString("supplierName") ?: "").trim().equals(cleanName, ignoreCase = true)))
                    }
                    .sortedBy { (it.get("purchaseDate") as? Number)?.toLong() ?: 0L }
                for (pDoc in sortedDocs) {
                    if (remaining < 0.01) break
                    val totalAmt = cleanMoney((pDoc.get("totalAmount") as? Number)?.toDouble() ?: 0.0)
                    val curOut = cleanMoney((pDoc.get("outstanding") as? Number)?.toDouble() ?: 0.0)
                    if (curOut < 0.01) continue
                    val applyAmt = min(remaining, curOut)
                    val curPaid = cleanMoney((pDoc.get("amountPaid") as? Number)?.toDouble() ?: 0.0)
                    val newPaid = min(totalAmt, cleanMoney(curPaid + applyAmt))
                    val newOut = cleanMoney((totalAmt - newPaid).coerceAtLeast(0.0))
                    val status = if (newOut <= 0.0) "PAID" else "PARTIAL"
                    val wasUnlinked = pDoc.getString("supplierId").isNullOrBlank()
                    if (wasUnlinked) unlinkedOutAdded = cleanMoney(unlinkedOutAdded + curOut)
                    val purUpdates = buildMap<String, Any> {
                        if (wasUnlinked) put("supplierId", resolvedSupplierId)
                        put("amountPaid", newPaid)
                        put("outstanding", newOut)
                        put("paymentStatus", status)
                        put("updatedAt", FieldValue.serverTimestamp())
                    }
                    batch.update(pDoc.reference, purUpdates)
                    remaining = cleanMoney(remaining - applyAmt)
                }
            }

            if (existingSuppSnap != null && existingSuppSnap.exists()) {
                val currentBal = (existingSuppSnap.get("balance") as? Number)?.toDouble() ?: 0.0
                val cleanBal = cleanMoney((currentBal + unlinkedOutAdded - cleanPayAmount).coerceAtLeast(0.0))
                batch.update(
                    resolvedSupplierRef,
                    mapOf(
                        "balance" to cleanBal,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            } else {
                val totalUnlinkedOut = if (allOwnerPurchasesSnap != null) {
                    allOwnerPurchasesSnap.documents
                        .filter { doc ->
                            (doc.getString("supplierId").isNullOrBlank() &&
                                (doc.getString("supplierName") ?: "").trim().equals(cleanName, ignoreCase = true)) ||
                                (!purchaseId.isNullOrBlank() && doc.id == purchaseId)
                        }
                        .sumOf { doc ->
                            ((doc.get("outstanding") as? Number)?.toDouble() ?: 0.0).coerceAtLeast(0.0)
                        }
                } else {
                    unlinkedOutAdded
                }
                val initialBal = cleanMoney((totalUnlinkedOut - cleanPayAmount).coerceAtLeast(0.0))
                batch.set(
                    resolvedSupplierRef,
                    mapOf(
                        "ownerUid" to uid,
                        "name" to cleanName,
                        "contactPerson" to "",
                        "phone" to "",
                        "email" to "",
                        "address" to "",
                        "gstin" to "",
                        "drugLicenseNumber" to "",
                        "placeOfSupply" to "",
                        "balance" to initialBal,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }

            val suppPayDetails = "Paid ₹${"%.2f".format(cleanPayAmount)} via $paymentMethod to $cleanName"
            addAuditLogToBatch(
                batch = batch,
                tenantId = tenantId,
                uid = uid,
                actorEmail = email,
                action = "SUPPLIER_PAYMENT",
                referenceId = paymentDoc.id,
                details = suppPayDetails
            )
            appendTenantActivityToBatch(batch, tenantId, "KHATA", suppPayDetails)

            batch.commit().await()
            Result.success(paymentDoc.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, paymentDoc.path)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------
    // INVENTORY & DIRECTORY
    // -------------------------------------------------------------
    suspend fun createProduct(
        tenantId: String = currentTenantId,
        name: String,
        code: String,
        hsnCode: String = "",
        genericName: String,
        category: String,
        manufacturer: String,
        unit: String,
        purchasePrice: Double,
        sellingPrice: Double,
        reorderLevel: Int,
        taxRate: Double
    ): Result<String> {
        val doc = db.collection("tenants").document(tenantId).collection("products").document()
        return try {
            val uid = requireUid()
            val email = requireEmail()
            val cleanName = name.trim().take(160)
            require(cleanName.isNotBlank()) { "Product name is required" }
            val cleanCode = code.trim().ifBlank { "MED-${(200..999).random()}" }.take(60)
            val cleanHsn = GstTaxEngine.sanitizeHsn(hsnCode).ifBlank { "3004" }

            val batch = db.batch()
            batch.set(
                doc,
                mapOf(
                    "ownerUid" to uid,
                    "name" to cleanName,
                    "code" to cleanCode,
                    "hsnCode" to cleanHsn,
                    "genericName" to genericName.trim().take(200),
                    "category" to category.trim().ifBlank { "Tablets" }.take(80),
                    "manufacturer" to manufacturer.trim().take(120),
                    "unit" to unit.trim().ifBlank { "Strip of 10" }.take(60),
                    "purchasePrice" to purchasePrice.coerceAtLeast(0.0),
                    "sellingPrice" to sellingPrice.coerceAtLeast(0.0),
                    "reorderLevel" to reorderLevel.coerceIn(0, 100000),
                    "taxRate" to taxRate.coerceIn(0.0, 100.0),
                    "totalStock" to 0,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            val prodDetails = "Added product $cleanName ($cleanCode · HSN $cleanHsn)"
            addAuditLogToBatch(
                batch = batch,
                tenantId = tenantId,
                uid = uid,
                actorEmail = email,
                action = "CREATE_PRODUCT",
                referenceId = doc.id,
                details = prodDetails
            )
            appendTenantActivityToBatch(batch, tenantId, "STOCK", prodDetails)
            batch.commit().await()
            Result.success(doc.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, doc.path)
            Result.failure(e)
        }
    }

    suspend fun updateProduct(
        tenantId: String = currentTenantId,
        productId: String,
        name: String,
        code: String,
        hsnCode: String = "",
        genericName: String,
        category: String,
        manufacturer: String,
        unit: String,
        purchasePrice: Double,
        sellingPrice: Double,
        reorderLevel: Int,
        taxRate: Double
    ): Result<Unit> {
        val doc = db.collection("tenants").document(tenantId).collection("products").document(productId)
        return try {
            requireUid()
            require(productId.isNotBlank() && name.isNotBlank()) { "Valid product ID and name are required" }
            val cleanHsn = GstTaxEngine.sanitizeHsn(hsnCode).ifBlank { "3004" }
            doc.update(
                mapOf(
                    "name" to name.trim().take(160),
                    "code" to code.trim().take(60),
                    "hsnCode" to cleanHsn,
                    "genericName" to genericName.trim().take(200),
                    "category" to category.trim().ifBlank { "Tablets" }.take(80),
                    "manufacturer" to manufacturer.trim().take(120),
                    "unit" to unit.trim().ifBlank { "Strip of 10" }.take(60),
                    "purchasePrice" to purchasePrice.coerceAtLeast(0.0),
                    "sellingPrice" to sellingPrice.coerceAtLeast(0.0),
                    "reorderLevel" to reorderLevel.coerceIn(0, 100000),
                    "taxRate" to taxRate.coerceIn(0.0, 100.0),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, doc.path)
            Result.failure(e)
        }
    }

    suspend fun createBatch(
        tenantId: String = currentTenantId,
        productId: String,
        batchNumber: String,
        expiryDate: Long,
        purchasePrice: Double,
        sellingPrice: Double,
        quantity: Int,
        mfgDate: Long = 0L
    ): Result<String> {
        val doc = db.collection("tenants").document(tenantId).collection("batches").document()
        return try {
            val uid = requireUid()
            val email = requireEmail()
            require(productId.isNotBlank()) { "Product ID is required for batch" }
            val cleanBatchNo = batchNumber.trim().ifBlank { "BAT-${System.currentTimeMillis().toString().takeLast(4)}" }.take(80)
            val cleanQty = quantity.coerceIn(0, 10_000_000)

            val prodDoc = db.collection("tenants").document(tenantId).collection("products").document(productId)
            val prodSnap = prodDoc.get().await()

            val batch = db.batch()
            batch.set(
                doc,
                buildMap {
                    put("ownerUid", uid)
                    put("productId", productId)
                    put("batchNumber", cleanBatchNo)
                    if (mfgDate > 0L) put("mfgDate", mfgDate)
                    put("expiryDate", expiryDate.coerceAtLeast(0L))
                    put("purchasePrice", purchasePrice.coerceAtLeast(0.0))
                    put("sellingPrice", sellingPrice.coerceAtLeast(0.0))
                    put("quantity", cleanQty)
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }
            )
            if (prodSnap.exists()) {
                val currentStock = (prodSnap.get("totalStock") as? Number)?.toInt() ?: 0
                batch.update(
                    prodDoc,
                    mapOf(
                        "totalStock" to currentStock + cleanQty,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            val batchDetails = "Added batch $cleanBatchNo (+$cleanQty units)"
            addAuditLogToBatch(
                batch = batch,
                tenantId = tenantId,
                uid = uid,
                actorEmail = email,
                action = "CREATE_BATCH",
                referenceId = doc.id,
                details = batchDetails
            )
            appendTenantActivityToBatch(batch, tenantId, "STOCK", batchDetails)
            batch.commit().await()
            Result.success(doc.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, doc.path)
            Result.failure(e)
        }
    }

    suspend fun stockAdjustment(
        tenantId: String = currentTenantId,
        productId: String,
        batchId: String,
        quantityChange: Int,
        reason: String
    ): Result<Unit> {
        val prodDoc = db.collection("tenants").document(tenantId).collection("products").document(productId)
        return try {
            val uid = requireUid()
            val email = requireEmail()
            val tenantRef = db.collection("tenants").document(tenantId)

            val batchDoc = if (batchId.isNotBlank()) tenantRef.collection("batches").document(batchId) else null
            val batchSnap = batchDoc?.get()?.await()
            val prodSnap = if (productId.isNotBlank()) prodDoc.get().await() else null

            val batch = db.batch()
            if (batchDoc != null && batchSnap != null && batchSnap.exists()) {
                val currentQty = (batchSnap.get("quantity") as? Number)?.toInt() ?: 0
                batch.update(
                    batchDoc,
                    mapOf(
                        "quantity" to (currentQty + quantityChange).coerceAtLeast(0),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            if (prodSnap != null && prodSnap.exists()) {
                val currentStock = (prodSnap.get("totalStock") as? Number)?.toInt() ?: 0
                batch.update(
                    prodDoc,
                    mapOf(
                        "totalStock" to (currentStock + quantityChange).coerceAtLeast(0),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            val prodName = prodSnap?.getString("name") ?: productId
            val adjDetails = "Adjusted $prodName by $quantityChange ($reason)"
            addAuditLogToBatch(
                batch = batch,
                tenantId = tenantId,
                uid = uid,
                actorEmail = email,
                action = "STOCK_ADJUSTMENT",
                referenceId = productId.ifBlank { batchId },
                details = adjDetails
            )
            appendTenantActivityToBatch(batch, tenantId, "STOCK", adjDetails)
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, prodDoc.path)
            Result.failure(e)
        }
    }

    suspend fun addCustomer(
        tenantId: String = currentTenantId,
        name: String,
        phone: String,
        email: String,
        address: String,
        contactPerson: String = "",
        gstin: String = "",
        drugLicenseNumber: String = "",
        placeOfSupply: String = ""
    ): Result<String> {
        val doc = db.collection("tenants").document(tenantId).collection("customers").document()
        return try {
            val uid = requireUid()
            val actorEmail = requireEmail()
            val cleanName = name.trim().take(120)
            require(cleanName.isNotBlank()) { "Customer name is required" }

            val batch = db.batch()
            batch.set(
                doc,
                mapOf(
                    "ownerUid" to uid,
                    "name" to cleanName,
                    "contactPerson" to contactPerson.trim().take(120),
                    "phone" to phone.trim().take(40),
                    "email" to email.trim().take(160),
                    "address" to address.trim().take(300),
                    "gstin" to gstin.trim().uppercase().take(40),
                    "drugLicenseNumber" to drugLicenseNumber.trim().take(80),
                    "placeOfSupply" to placeOfSupply.trim().take(80),
                    "balance" to 0.0,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            val custDetails = "Registered customer $cleanName"
            addAuditLogToBatch(
                batch = batch,
                tenantId = tenantId,
                uid = uid,
                actorEmail = actorEmail,
                action = "ADD_CUSTOMER",
                referenceId = doc.id,
                details = custDetails
            )
            appendTenantActivityToBatch(batch, tenantId, "KHATA", custDetails)
            batch.commit().await()
            Result.success(doc.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, doc.path)
            Result.failure(e)
        }
    }

    suspend fun updateCustomer(
        tenantId: String = currentTenantId,
        customerId: String,
        name: String,
        phone: String,
        email: String,
        address: String,
        contactPerson: String = "",
        gstin: String = "",
        drugLicenseNumber: String = "",
        placeOfSupply: String = ""
    ): Result<Unit> {
        val doc = db.collection("tenants").document(tenantId).collection("customers").document(customerId)
        return try {
            requireUid()
            val cleanName = name.trim().take(120)
            require(customerId.isNotBlank() && cleanName.isNotBlank()) { "Customer ID and name are required" }
            doc.update(
                mapOf(
                    "name" to cleanName,
                    "contactPerson" to contactPerson.trim().take(120),
                    "phone" to phone.trim().take(40),
                    "email" to email.trim().take(160),
                    "address" to address.trim().take(300),
                    "gstin" to gstin.trim().uppercase().take(40),
                    "drugLicenseNumber" to drugLicenseNumber.trim().take(80),
                    "placeOfSupply" to placeOfSupply.trim().take(80),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, doc.path)
            Result.failure(e)
        }
    }

    suspend fun addSupplier(
        tenantId: String = currentTenantId,
        name: String,
        phone: String,
        email: String,
        address: String,
        gstin: String,
        contactPerson: String = "",
        drugLicenseNumber: String = "",
        placeOfSupply: String = ""
    ): Result<String> {
        val doc = db.collection("tenants").document(tenantId).collection("suppliers").document()
        return try {
            val uid = requireUid()
            val actorEmail = requireEmail()
            val cleanName = name.trim().take(140)
            require(cleanName.isNotBlank()) { "Supplier name is required" }

            val batch = db.batch()
            batch.set(
                doc,
                mapOf(
                    "ownerUid" to uid,
                    "name" to cleanName,
                    "contactPerson" to contactPerson.trim().take(120),
                    "phone" to phone.trim().take(40),
                    "email" to email.trim().take(160),
                    "address" to address.trim().take(300),
                    "gstin" to gstin.trim().uppercase().take(40),
                    "drugLicenseNumber" to drugLicenseNumber.trim().take(80),
                    "placeOfSupply" to placeOfSupply.trim().take(80),
                    "balance" to 0.0,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            val suppDetails = "Added distributor $cleanName"
            addAuditLogToBatch(
                batch = batch,
                tenantId = tenantId,
                uid = uid,
                actorEmail = actorEmail,
                action = "ADD_SUPPLIER",
                referenceId = doc.id,
                details = suppDetails
            )
            appendTenantActivityToBatch(batch, tenantId, "PURCHASE", suppDetails)
            batch.commit().await()
            Result.success(doc.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, doc.path)
            Result.failure(e)
        }
    }

    suspend fun updateSupplier(
        tenantId: String = currentTenantId,
        supplierId: String,
        name: String,
        phone: String,
        email: String,
        address: String,
        gstin: String,
        contactPerson: String = "",
        drugLicenseNumber: String = "",
        placeOfSupply: String = ""
    ): Result<Unit> {
        val doc = db.collection("tenants").document(tenantId).collection("suppliers").document(supplierId)
        return try {
            requireUid()
            val cleanName = name.trim().take(140)
            require(supplierId.isNotBlank() && cleanName.isNotBlank()) { "Supplier ID and name are required" }
            doc.update(
                mapOf(
                    "name" to cleanName,
                    "contactPerson" to contactPerson.trim().take(120),
                    "phone" to phone.trim().take(40),
                    "email" to email.trim().take(160),
                    "address" to address.trim().take(300),
                    "gstin" to gstin.trim().uppercase().take(40),
                    "drugLicenseNumber" to drugLicenseNumber.trim().take(80),
                    "placeOfSupply" to placeOfSupply.trim().take(80),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, doc.path)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------
    // TEAM / STAFF ROSTER & STORE SETTINGS
    // -------------------------------------------------------------
    suspend fun addEmployee(
        tenantId: String = currentTenantId,
        targetEmail: String,
        name: String,
        newRole: String
    ): Result<String> {
        val doc = db.collection("tenants").document(tenantId).collection("staff").document()
        return try {
            val uid = requireUid()
            val actorEmail = requireEmail()
            val cleanEmail = targetEmail.trim().take(160)
            require(cleanEmail.isNotBlank()) { "Staff email is required" }
            val cleanName = name.trim().ifBlank { cleanEmail.substringBefore("@") }.take(100)
            val validRole = if (newRole in listOf("OWNER", "MANAGER", "STAFF")) newRole else "STAFF"

            val batch = db.batch()
            batch.set(
                doc,
                mapOf(
                    "ownerUid" to uid,
                    "tenantId" to tenantId,
                    "email" to cleanEmail,
                    "name" to cleanName,
                    "role" to validRole,
                    "status" to "ACTIVE",
                    "joinedAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            val empDetails = "Added $cleanName ($cleanEmail) as $validRole"
            addAuditLogToBatch(
                batch = batch,
                tenantId = tenantId,
                uid = uid,
                actorEmail = actorEmail,
                action = "ADD_EMPLOYEE",
                referenceId = doc.id,
                details = empDetails
            )
            appendTenantActivityToBatch(batch, tenantId, "SETUP", empDetails)
            batch.commit().await()
            Result.success(doc.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, doc.path)
            Result.failure(e)
        }
    }

    private suspend fun updateStaffMemberField(
        tenantId: String,
        targetMemberId: String,
        updates: Map<String, Any>,
        auditAction: String,
        auditDetails: String
    ): Result<Unit> {
        val docRef = db.collection("tenants").document(tenantId).collection("staff").document(targetMemberId)
        return try {
            val uid = requireUid()
            val actorEmail = requireEmail()
            val batch = db.batch()
            batch.update(docRef, updates + ("updatedAt" to FieldValue.serverTimestamp()))
            addAuditLogToBatch(
                batch = batch,
                tenantId = tenantId,
                uid = uid,
                actorEmail = actorEmail,
                action = auditAction,
                referenceId = targetMemberId,
                details = auditDetails
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun changeUserRole(tenantId: String = currentTenantId, targetUid: String, newRole: String): Result<Unit> {
        val validRole = if (newRole in listOf("OWNER", "MANAGER", "STAFF")) newRole else "STAFF"
        return updateStaffMemberField(
            tenantId = tenantId,
            targetMemberId = targetUid,
            updates = mapOf("role" to validRole),
            auditAction = "CHANGE_ROLE",
            auditDetails = "Updated staff role to $validRole"
        )
    }

    suspend fun deactivateEmployee(tenantId: String = currentTenantId, targetUid: String): Result<Unit> {
        return updateStaffMemberField(
            tenantId = tenantId,
            targetMemberId = targetUid,
            updates = mapOf("status" to "INACTIVE"),
            auditAction = "DEACTIVATE_EMPLOYEE",
            auditDetails = "Paused staff member access"
        )
    }

    suspend fun activateEmployee(tenantId: String = currentTenantId, targetUid: String): Result<Unit> {
        return updateStaffMemberField(
            tenantId = tenantId,
            targetMemberId = targetUid,
            updates = mapOf("status" to "ACTIVE"),
            auditAction = "ACTIVATE_EMPLOYEE",
            auditDetails = "Reactivated staff member access"
        )
    }

    suspend fun revokeEmployee(tenantId: String = currentTenantId, targetUid: String): Result<Unit> {
        return updateStaffMemberField(
            tenantId = tenantId,
            targetMemberId = targetUid,
            updates = mapOf("status" to "REVOKED"),
            auditAction = "REVOKE_EMPLOYEE",
            auditDetails = "Revoked staff member access"
        )
    }

    suspend fun updateStoreSettings(tenantId: String = currentTenantId, settings: StoreSettings): Result<Unit> {
        val doc = db.collection("tenants").document(tenantId).collection("settings").document("store")
        return try {
            val uid = requireUid()
            val actorEmail = requireEmail()
            val cleanStoreName = settings.storeName.trim().ifBlank { "PharmacyOS Medicals" }.take(120)
            val cleanPrefix = settings.invoicePrefix.trim().ifBlank { "INV" }.take(20)
            val cleanTax = settings.taxRate.coerceIn(0.0, 100.0)
            val cleanThreshold = settings.lowStockThreshold.coerceIn(0, 100_000)

            val snap = doc.get().await()
            val batch = db.batch()
            val sharedSettings = mapOf(
                "storeName" to cleanStoreName,
                "legalName" to settings.legalName.trim().take(160),
                "phone" to settings.phone.trim().take(40),
                "email" to settings.email.trim().take(160),
                "address" to settings.address.trim().take(300),
                "gstin" to settings.gstin.trim().uppercase().take(40),
                "drugLicenseNumber" to settings.drugLicenseNumber.trim().take(80),
                "tagline" to settings.tagline.trim().take(160),
                "placeOfSupply" to settings.placeOfSupply.trim().take(80),
                "bankName" to settings.bankName.trim().take(120),
                "bankBranch" to settings.bankBranch.trim().take(120),
                "bankAccountNumber" to settings.bankAccountNumber.trim().take(60),
                "bankIfsc" to settings.bankIfsc.trim().uppercase().take(40),
                "upiId" to settings.upiId.trim().take(120),
                "invoiceTerms" to settings.invoiceTerms.trim().take(800),
                "invoicePrefix" to cleanPrefix,
                "taxRate" to cleanTax,
                "lowStockThreshold" to cleanThreshold,
                "gstEnabled" to settings.gstEnabled,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (snap.exists()) {
                batch.update(doc, sharedSettings)
            } else {
                batch.set(
                    doc,
                    sharedSettings + mapOf(
                        "ownerUid" to uid,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            val settingsDetails = "Saved store settings (threshold: $cleanThreshold, GST: ${if (settings.gstEnabled) "$cleanTax%" else "OFF"})"
            addAuditLogToBatch(
                batch = batch,
                tenantId = tenantId,
                uid = uid,
                actorEmail = actorEmail,
                action = "UPDATE_SETTINGS",
                referenceId = "store",
                details = settingsDetails
            )
            appendTenantActivityToBatch(batch, tenantId, "SETUP", settingsDetails)
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, doc.path)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------
    // PLATFORM ADMIN
    // -------------------------------------------------------------
    suspend fun fetchAdminStats(isAdmin: Boolean): Result<AdminStats> {
        return fetchAdminPharmacies(isAdmin).map { pharmacies ->
            computeAdminStats(pharmacies)
        }
    }

    fun computeAdminStats(
        pharmacies: List<AdminPharmacySummary>,
        payments: List<SubscriptionPayment> = emptyList()
    ): AdminStats {
        val now = System.currentTimeMillis()
        val activeList = pharmacies.filter { it.status == "ACTIVE" }
        val nonArchived = pharmacies.filter { it.status != "ARCHIVED" }
        val currentMonthKey = SimpleDateFormat("yyyy-MM", Locale.US).format(Date(now))
        val monthFormat = SimpleDateFormat("yyyy-MM", Locale.US)
        val monthPayments = payments.filter { p ->
            p.timestamp > 0L && monthFormat.format(Date(p.timestamp)) == currentMonthKey
        }
        val currentMonthTotal = cleanMoney(monthPayments.sumOf { it.amount })
        val totalCollected = cleanMoney(payments.sumOf { it.amount })
        val fallbackMonthly = cleanMoney(
            nonArchived.filter { it.subscriptionStatus == "PAID" }.sumOf { it.subscriptionFee }
        )
        return AdminStats(
            totalPharmacies = pharmacies.size,
            activePharmacies = activeList.size,
            suspendedPharmacies = pharmacies.count { it.status == "SUSPENDED" },
            archivedPharmacies = pharmacies.count { it.status == "ARCHIVED" },
            trialPharmacies = nonArchived.count { it.subscriptionStatus == "TRIAL" && !it.isFeeDue(now) },
            paidPharmacies = nonArchived.count { it.subscriptionStatus == "PAID" && !it.isFeeDue(now) },
            feeDuePharmacies = nonArchived.count { it.isFeeDue(now) },
            totalUsers = pharmacies.sumOf { it.userCount },
            platformTodaySales = cleanMoney(nonArchived.sumOf { it.todaySalesTotal }),
            platformTodayBills = nonArchived.sumOf { it.todaySalesCount },
            monthlySubscriptionRevenue = if (payments.isNotEmpty()) currentMonthTotal else fallbackMonthly,
            currentMonthRevenue = currentMonthTotal,
            currentMonthPaymentsCount = monthPayments.size,
            totalSubscriptionRevenue = totalCollected,
            totalPaymentsCount = payments.size
        )
    }

    suspend fun fetchAdminPharmacies(isAdmin: Boolean): Result<List<AdminPharmacySummary>> {
        return try {
            requireUid()
            if (!isAdmin) return Result.failure(SecurityException("Platform Admin privileges required"))

            val (tenantSnaps, membershipSnaps) = coroutineScope {
                val t = async { db.collection("tenants").get().await() }
                val m = async { db.collection("memberships").get().await() }
                t.await() to m.await()
            }
            val memberCountByTenant = membershipSnaps.documents.groupingBy {
                it.getString("tenantId") ?: ""
            }.eachCount()

            val todayKey = todayDateKey()
            val summaries = tenantSnaps.documents.map { doc ->
                val tenant = doc.toTenantSafe()
                val isToday = tenant.todaySalesDate == todayKey
                val effectiveTodaySales = if (isToday) cleanMoney(tenant.todaySalesTotal) else 0.0
                val effectiveTodayCount = if (isToday) tenant.todaySalesCount else 0
                val lastSaleTs = doc.get("lastSaleAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                val lastSaleAtMs = when (lastSaleTs) {
                    is Timestamp -> lastSaleTs.toDate().time
                    is Number -> lastSaleTs.toLong()
                    else -> 0L
                }
                val resolvedTrialEndsAt = if (tenant.trialEndsAt > 0L) {
                    tenant.trialEndsAt
                } else {
                    tenant.createdAt + TRIAL_DAYS_MS
                }
                val resolvedExpiresAt = if (tenant.subscriptionExpiresAt > 0L) {
                    tenant.subscriptionExpiresAt
                } else {
                    resolvedTrialEndsAt
                }

                AdminPharmacySummary(
                    tenantId = doc.id,
                    ownerUid = tenant.ownerUid,
                    name = tenant.name.ifBlank { "Pharmacy" },
                    ownerEmail = tenant.email.ifBlank { tenant.ownerUid },
                    phone = tenant.phone,
                    address = tenant.address,
                    status = tenant.status,
                    userCount = memberCountByTenant[doc.id] ?: 1,
                    salesCount = tenant.totalSalesCount,
                    todaySalesTotal = effectiveTodaySales,
                    todaySalesCount = effectiveTodayCount,
                    todaySalesDate = if (isToday) tenant.todaySalesDate else todayKey,
                    lastSaleAt = lastSaleAtMs,
                    lastActivityType = tenant.lastActivityType.ifBlank { "SETUP" },
                    lastActivityDetails = tenant.lastActivityDetails,
                    lastActivityAt = if (tenant.lastActivityAt > 0L) tenant.lastActivityAt else tenant.createdAt,
                    subscriptionStatus = tenant.subscriptionStatus.ifBlank { "TRIAL" },
                    subscriptionPlan = tenant.subscriptionPlan.ifBlank { "TRIAL" },
                    subscriptionFee = tenant.subscriptionFee,
                    trialEndsAt = resolvedTrialEndsAt,
                    subscriptionExpiresAt = resolvedExpiresAt,
                    lastPaymentAt = tenant.lastPaymentAt,
                    archivedAt = tenant.archivedAt,
                    createdAt = tenant.createdAt
                )
            }.sortedByDescending { maxOf(it.lastActivityAt, it.createdAt) }

            Result.success(summaries)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "tenants")
            Result.failure(e)
        }
    }

    suspend fun fetchStoreDetail(tenantId: String, isAdmin: Boolean): Result<AdminStoreDetail> {
        return try {
            requireUid()
            if (!isAdmin) return Result.failure(SecurityException("Platform Admin privileges required"))
            require(tenantId.isNotBlank()) { "Store ID required" }

            val tenantRef = db.collection("tenants").document(tenantId)
            val (salesSnap, logsSnap, staffSnap, paymentsSnap) = coroutineScope {
                val s = async { tenantRef.collection("sales").get().await() }
                val l = async { tenantRef.collection("audit_logs").get().await() }
                val st = async { tenantRef.collection("staff").get().await() }
                val p = async { tenantRef.collection("subscription_payments").get().await() }
                listOf(s.await(), l.await(), st.await(), p.await())
            }

            val recentSales = salesSnap.documents
                .mapNotNull { runCatching { it.toSaleSafe() }.getOrNull() }
                .sortedByDescending { it.timestamp }
                .take(25)

            val recentAuditLogs = logsSnap.documents
                .mapNotNull { runCatching { it.toAuditLogSafe() }.getOrNull() }
                .sortedByDescending { it.timestamp }
                .take(30)

            val staffMembers = staffSnap.documents
                .mapNotNull { runCatching { it.toMembershipSafe() }.getOrNull() }
                .sortedBy { it.joinedAt }

            val subscriptionPayments = paymentsSnap.documents
                .mapNotNull { runCatching { it.toSubscriptionPaymentSafe() }.getOrNull() }
                .sortedByDescending { it.timestamp }

            Result.success(
                AdminStoreDetail(
                    tenantId = tenantId,
                    isLoading = false,
                    recentSales = recentSales,
                    recentAuditLogs = recentAuditLogs,
                    staffMembers = staffMembers,
                    subscriptionPayments = subscriptionPayments
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, "tenants/$tenantId")
            Result.failure(e)
        }
    }

    suspend fun recordSubscriptionPayment(
        tenantId: String,
        plan: String,
        amount: Double,
        paymentMethod: String,
        reference: String,
        periodDays: Int,
        notes: String
    ): Result<SubscriptionPayment> {
        val tenantRef = db.collection("tenants").document(tenantId)
        val payRef = tenantRef.collection("subscription_payments").document()
        return try {
            val adminUid = requireUid()
            val adminEmail = requireEmail().ifBlank { adminUid }.take(160)
            val cleanAmount = cleanMoney(amount)
            require(tenantId.isNotBlank() && cleanAmount > 0.0) { "Positive subscription fee amount is required" }
            val cleanPlan = if (plan in listOf("MONTHLY", "QUARTERLY", "YEARLY")) plan else "MONTHLY"
            val cleanPeriod = periodDays.coerceIn(0, 3650)
            val cleanMethod = paymentMethod.trim().ifBlank { "UPI" }.take(40)
            val cleanRef = reference.trim().ifBlank { "SUB-${System.currentTimeMillis().toString().takeLast(5)}" }.take(120)
            val cleanNotes = notes.trim().take(300)

            val tenantSnap = tenantRef.get().await()
            require(tenantSnap.exists()) { "Store not found" }
            val ownerUid = tenantSnap.getString("ownerUid")?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Store owner UID missing")
            val storeName = tenantSnap.getString("name")?.ifBlank { "Pharmacy" }?.take(120) ?: "Pharmacy"
            val currentExpires = (tenantSnap.get("subscriptionExpiresAt") as? Number)?.toLong() ?: 0L
            val nowMs = System.currentTimeMillis()
            val baseMs = maxOf(nowMs, currentExpires)
            val newExpiresAt = baseMs + cleanPeriod * DAY_MS

            val batch = db.batch()
            val paymentPayload = buildMap<String, Any> {
                put("ownerUid", ownerUid)
                put("tenantId", tenantId)
                put("storeName", storeName)
                put("plan", cleanPlan)
                put("amount", cleanAmount)
                put("paymentMethod", cleanMethod)
                put("reference", cleanRef)
                put("periodDays", cleanPeriod)
                put("newExpiresAt", newExpiresAt)
                put("recordedBy", adminEmail)
                if (cleanNotes.isNotBlank()) put("notes", cleanNotes)
                put("timestamp", FieldValue.serverTimestamp())
            }
            batch.set(payRef, paymentPayload)

            val details = "Recorded $cleanPlan subscription ₹${"%.2f".format(cleanAmount)} ($cleanMethod) • valid $cleanPeriod days"
            batch.update(
                tenantRef,
                mapOf(
                    "subscriptionStatus" to "PAID",
                    "subscriptionPlan" to cleanPlan,
                    "subscriptionFee" to cleanAmount,
                    "subscriptionExpiresAt" to newExpiresAt,
                    "lastPaymentAt" to nowMs,
                    "lastActivityType" to "SUBSCRIPTION",
                    "lastActivityDetails" to details.take(300),
                    "lastActivityAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )

            addAuditLogToBatch(
                batch = batch,
                tenantId = tenantId,
                uid = adminUid,
                actorEmail = adminEmail,
                action = "SUBSCRIPTION_PAYMENT",
                referenceId = payRef.id,
                details = details,
                tenantOwnerUid = ownerUid
            )

            batch.commit().await()
            Result.success(
                SubscriptionPayment(
                    id = payRef.id,
                    ownerUid = ownerUid,
                    tenantId = tenantId,
                    storeName = storeName,
                    plan = cleanPlan,
                    amount = cleanAmount,
                    paymentMethod = cleanMethod,
                    reference = cleanRef,
                    periodDays = cleanPeriod,
                    newExpiresAt = newExpiresAt,
                    recordedBy = adminEmail,
                    notes = cleanNotes,
                    timestamp = nowMs
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, payRef.path)
            Result.failure(e)
        }
    }

    suspend fun extendStoreTrial(
        tenantId: String,
        extraDays: Int = TRIAL_DAYS,
        resetFromToday: Boolean = false
    ): Result<Long> {
        val tenantRef = db.collection("tenants").document(tenantId)
        return try {
            val adminUid = requireUid()
            val adminEmail = requireEmail().ifBlank { adminUid }.take(160)
            val days = extraDays.coerceIn(0, 3650)

            val tenantSnap = tenantRef.get().await()
            require(tenantSnap.exists()) { "Store not found" }
            val ownerUid = tenantSnap.getString("ownerUid")?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Store owner UID missing")
            val currentTrialEnd = (tenantSnap.get("trialEndsAt") as? Number)?.toLong() ?: 0L
            val currentExp = (tenantSnap.get("subscriptionExpiresAt") as? Number)?.toLong() ?: 0L
            val nowMs = System.currentTimeMillis()
            val effectiveReset = resetFromToday || days == 0
            val baseMs = if (effectiveReset) nowMs else maxOf(nowMs, currentTrialEnd, currentExp)
            val newTrialEnd = baseMs + days * DAY_MS
            val newSubStatus = if (newTrialEnd <= nowMs) "EXPIRED" else "TRIAL"

            val details = when {
                days == 0 -> "Set store trial limit to 0 days (expired)"
                effectiveReset -> "Set store trial limit to $days days from today"
                else -> "Extended free trial by $days days"
            }
            val batch = db.batch()
            batch.update(
                tenantRef,
                mapOf(
                    "subscriptionStatus" to newSubStatus,
                    "subscriptionPlan" to "TRIAL",
                    "trialEndsAt" to newTrialEnd,
                    "subscriptionExpiresAt" to newTrialEnd,
                    "lastActivityType" to "SUBSCRIPTION",
                    "lastActivityDetails" to details,
                    "lastActivityAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            addAuditLogToBatch(
                batch = batch,
                tenantId = tenantId,
                uid = adminUid,
                actorEmail = adminEmail,
                action = "EXTEND_TRIAL",
                referenceId = tenantId,
                details = details,
                tenantOwnerUid = ownerUid
            )
            batch.commit().await()
            Result.success(newTrialEnd)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, tenantRef.path)
            Result.failure(e)
        }
    }

    private suspend fun updateTenantAccountStatus(
        tenantId: String,
        newStatus: String,
        auditAction: String,
        activityDetails: String,
        setArchivedTimestamp: Boolean = false,
        clearArchivedTimestamp: Boolean = false
    ): Result<Unit> {
        val docRef = db.collection("tenants").document(tenantId)
        return try {
            val adminUid = requireUid()
            val adminEmail = requireEmail().ifBlank { adminUid }.take(160)
            val tenantSnap = docRef.get().await()
            val ownerUid = tenantSnap.getString("ownerUid") ?: ""

            val updates = mutableMapOf<String, Any>(
                "status" to newStatus,
                "lastActivityType" to "SUBSCRIPTION",
                "lastActivityDetails" to activityDetails.take(300),
                "lastActivityAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (setArchivedTimestamp) {
                updates["archivedAt"] = FieldValue.serverTimestamp()
            } else if (clearArchivedTimestamp) {
                updates["archivedAt"] = FieldValue.delete()
            }

            val batch = db.batch()
            batch.update(docRef, updates)
            if (ownerUid.isNotBlank()) {
                addAuditLogToBatch(
                    batch = batch,
                    tenantId = tenantId,
                    uid = adminUid,
                    actorEmail = adminEmail,
                    action = auditAction,
                    referenceId = tenantId,
                    details = activityDetails,
                    tenantOwnerUid = ownerUid
                )
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun suspendTenant(tenantId: String): Result<Unit> =
        updateTenantAccountStatus(
            tenantId = tenantId,
            newStatus = "SUSPENDED",
            auditAction = "PAUSE_STORE",
            activityDetails = "Store account paused by Platform Admin"
        )

    suspend fun reactivateTenant(tenantId: String): Result<Unit> =
        updateTenantAccountStatus(
            tenantId = tenantId,
            newStatus = "ACTIVE",
            auditAction = "REACTIVATE_STORE",
            activityDetails = "Store account activated by Platform Admin"
        )

    suspend fun archiveTenant(tenantId: String): Result<Unit> =
        updateTenantAccountStatus(
            tenantId = tenantId,
            newStatus = "ARCHIVED",
            auditAction = "ARCHIVE_STORE",
            activityDetails = "Store account removed to Archived list by Platform Admin",
            setArchivedTimestamp = true
        )

    suspend fun restoreTenant(tenantId: String): Result<Unit> =
        updateTenantAccountStatus(
            tenantId = tenantId,
            newStatus = "ACTIVE",
            auditAction = "RESTORE_STORE",
            activityDetails = "Store account restored from Archive by Platform Admin",
            clearArchivedTimestamp = true
        )

    // -------------------------------------------------------------
    // SUBSCRIPTION CONFIG (GLOBAL QR + PLANS) & PAYMENT PROOFS
    // -------------------------------------------------------------
    fun listenSubscriptionConfig(): Flow<SubscriptionConfig> = flow {
        val uid = requireUid()
        val docRef = db.collection("platform_config").document("subscription")
        emitAll(
            docRef.snapshots()
                .map { snap ->
                    try {
                        snap.toSubscriptionConfigSafe()
                    } catch (e: Exception) {
                        Log.w("FirebaseRepository", "SubscriptionConfig parse fallback: ${e.message}")
                        SubscriptionConfig()
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        Log.w("FirebaseRepository", "SubscriptionConfig listener error: ${error.message}")
                    }
                    emit(SubscriptionConfig())
                }
        )
    }

    suspend fun fetchSubscriptionConfig(): Result<SubscriptionConfig> {
        val docRef = db.collection("platform_config").document("subscription")
        return try {
            requireUid()
            val snap = docRef.get().await()
            Result.success(snap.toSubscriptionConfigSafe())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun saveSubscriptionConfig(config: SubscriptionConfig): Result<SubscriptionConfig> {
        val docRef = db.collection("platform_config").document("subscription")
        return try {
            val adminUid = requireUid()
            val adminEmail = requireEmail().ifBlank { adminUid }.take(160)
            val cleanMonthlyFee = cleanMoney(config.monthlyFee).also {
                require(it > 0.0 && it <= 1_000_000.0) { "Monthly fee must be between ₹1 and ₹10,00,000" }
            }
            val cleanMonthlyDays = config.monthlyDays.coerceIn(0, 3650)
            val cleanYearlyFee = cleanMoney(config.yearlyFee).also {
                require(it > 0.0 && it <= 10_000_000.0) { "Yearly fee must be between ₹1 and ₹1,00,00,000" }
            }
            val cleanYearlyDays = config.yearlyDays.coerceIn(0, 3650)
            val cleanDefaultTrialDays = config.defaultTrialDays.coerceIn(0, 3650)
            val cleanQr = config.qrImageBase64.trim()
            require(cleanQr.length <= 700_000) { "QR image is too large" }
            val cleanNote = config.paymentNote.trim()
                .ifBlank { "Scan QR with any UPI app, pay for Monthly or Yearly plan, and upload screenshot below." }
                .take(300)

            val payload = buildMap<String, Any> {
                put("monthlyFee", cleanMonthlyFee)
                put("monthlyDays", cleanMonthlyDays)
                put("yearlyFee", cleanYearlyFee)
                put("yearlyDays", cleanYearlyDays)
                put("defaultTrialDays", cleanDefaultTrialDays)
                put("qrImageBase64", cleanQr)
                put("paymentNote", cleanNote)
                put("updatedBy", adminEmail)
                put("updatedAt", FieldValue.serverTimestamp())
            }
            docRef.set(payload).await()
            Result.success(
                config.copy(
                    monthlyFee = cleanMonthlyFee,
                    monthlyDays = cleanMonthlyDays,
                    yearlyFee = cleanYearlyFee,
                    yearlyDays = cleanYearlyDays,
                    defaultTrialDays = cleanDefaultTrialDays,
                    qrImageBase64 = cleanQr,
                    paymentNote = cleanNote,
                    updatedBy = adminEmail,
                    updatedAt = System.currentTimeMillis()
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            Result.failure(e)
        }
    }

    fun listenTenantPaymentProofs(tenantId: String): Flow<List<PaymentProofRequest>> = flow {
        val uid = requireUid()
        if (tenantId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val query = db.collection("payment_proofs").whereEqualTo("ownerUid", uid)
        emitAll(
            query.snapshots()
                .map { snap ->
                    snap.documents
                        .mapNotNull { runCatching { it.toPaymentProofSafe() }.getOrNull() }
                        .filter { it.tenantId == tenantId }
                        .sortedByDescending { it.submittedAt }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(firestoreError ?: (error as Exception), OperationType.LIST, "payment_proofs")
                    }
                    emit(emptyList())
                }
        )
    }

    suspend fun submitPaymentProof(
        tenantId: String,
        storeName: String,
        senderName: String,
        plan: String,
        amount: Double,
        periodDays: Int,
        utrReference: String,
        notes: String,
        screenshotBase64: String
    ): Result<PaymentProofRequest> {
        val docRef = db.collection("payment_proofs").document()
        return try {
            val uid = requireUid()
            val email = requireEmail().ifBlank { "$uid@pharmacyos.local" }.take(160)
            require(tenantId.isNotBlank()) { "Store ID missing" }
            val cleanStoreName = storeName.trim().ifBlank { "Pharmacy" }.take(120)
            val cleanSenderName = senderName.trim().ifBlank { email.substringBefore("@") }.take(100)
            val cleanPlan = if (plan == "YEARLY") "YEARLY" else "MONTHLY"
            val cleanAmount = cleanMoney(amount)
            require(cleanAmount > 0.0 && cleanAmount <= 10_000_000.0) { "Plan amount must be positive" }
            val cleanPeriod = periodDays.coerceIn(0, 3650)
            val cleanUtr = utrReference.trim().take(120)
            val cleanNotes = notes.trim().take(300)
            val cleanScreenshot = screenshotBase64.trim()
            require(cleanScreenshot.length in 100..720_000) { "Please select a valid payment screenshot" }

            val payload = buildMap<String, Any> {
                put("tenantId", tenantId)
                put("storeName", cleanStoreName)
                put("ownerUid", uid)
                put("submittedByUid", uid)
                if (cleanSenderName.isNotBlank()) put("submittedByName", cleanSenderName)
                put("submittedByEmail", email)
                put("plan", cleanPlan)
                put("amount", cleanAmount)
                put("periodDays", cleanPeriod)
                if (cleanUtr.isNotBlank()) put("utrReference", cleanUtr)
                if (cleanNotes.isNotBlank()) put("notes", cleanNotes)
                put("screenshotBase64", cleanScreenshot)
                put("status", "PENDING")
                put("submittedAt", FieldValue.serverTimestamp())
            }
            docRef.set(payload).await()
            Result.success(
                PaymentProofRequest(
                    id = docRef.id,
                    tenantId = tenantId,
                    storeName = cleanStoreName,
                    ownerUid = uid,
                    submittedByUid = uid,
                    submittedByName = cleanSenderName,
                    submittedByEmail = email,
                    plan = cleanPlan,
                    amount = cleanAmount,
                    periodDays = cleanPeriod,
                    utrReference = cleanUtr,
                    notes = cleanNotes,
                    screenshotBase64 = cleanScreenshot,
                    status = "PENDING",
                    submittedAt = System.currentTimeMillis()
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun fetchPendingPaymentProofs(isAdmin: Boolean): Result<List<PaymentProofRequest>> {
        return try {
            requireUid()
            if (!isAdmin) return Result.failure(SecurityException("Platform Admin privileges required"))
            val snap = db.collection("payment_proofs")
                .whereEqualTo("status", "PENDING")
                .orderBy("submittedAt", Query.Direction.DESCENDING)
                .get()
                .await()
            val list = snap.documents
                .mapNotNull { runCatching { it.toPaymentProofSafe() }.getOrNull() }
                .sortedByDescending { it.submittedAt }
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "payment_proofs/PENDING")
            Result.failure(e)
        }
    }

    suspend fun fetchReviewedPaymentProofs(
        isAdmin: Boolean,
        status: String,
        beforeSubmittedAtMs: Long? = null,
        limitCount: Long = 30L
    ): Result<List<PaymentProofRequest>> {
        return try {
            requireUid()
            if (!isAdmin) return Result.failure(SecurityException("Platform Admin privileges required"))
            var q: Query = db.collection("payment_proofs")
            if (status == "APPROVED" || status == "REJECTED" || status == "PENDING") {
                q = q.whereEqualTo("status", status)
            }
            q = q.orderBy("submittedAt", Query.Direction.DESCENDING)
            if (beforeSubmittedAtMs != null && beforeSubmittedAtMs > 0L) {
                q = q.startAfter(Timestamp(Date(beforeSubmittedAtMs)))
            }
            val snap = q.limit(limitCount.coerceIn(1L, 100L)).get().await()
            val list = snap.documents
                .mapNotNull { runCatching { it.toPaymentProofSafe() }.getOrNull() }
                .sortedByDescending { it.submittedAt }
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "payment_proofs/$status")
            Result.failure(e)
        }
    }

    suspend fun fetchPaymentProofCounts(isAdmin: Boolean): Result<Map<String, Int>> {
        return try {
            requireUid()
            if (!isAdmin) return Result.failure(SecurityException("Platform Admin privileges required"))
            val col = db.collection("payment_proofs")
            val (pending, approved, rejected) = coroutineScope {
                val p = async { col.whereEqualTo("status", "PENDING").count().get(AggregateSource.SERVER).await().count.toInt() }
                val a = async { col.whereEqualTo("status", "APPROVED").count().get(AggregateSource.SERVER).await().count.toInt() }
                val r = async { col.whereEqualTo("status", "REJECTED").count().get(AggregateSource.SERVER).await().count.toInt() }
                Triple(p.await(), a.await(), r.await())
            }
            Result.success(
                mapOf(
                    "PENDING" to pending,
                    "APPROVED" to approved,
                    "REJECTED" to rejected,
                    "ALL" to (pending + approved + rejected)
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("FirebaseRepository", "Proof count aggregation failed: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun clearPaymentProofScreenshot(proofId: String): Result<Unit> {
        val proofRef = db.collection("payment_proofs").document(proofId)
        return try {
            requireUid()
            val snap = proofRef.get().await()
            require(snap.exists()) { "Payment proof not found" }
            val status = snap.getString("status") ?: "PENDING"
            require(status != "PENDING") { "Approve or reject this proof before deleting its screenshot" }
            proofRef.update("screenshotBase64", "").await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, proofRef.path)
            Result.failure(e)
        }
    }

    suspend fun clearAllReviewedPaymentProofScreenshots(isAdmin: Boolean): Result<Int> {
        return try {
            requireUid()
            if (!isAdmin) return Result.failure(SecurityException("Platform Admin privileges required"))
            val col = db.collection("payment_proofs")
            var cleared = 0
            for (st in listOf("APPROVED", "REJECTED")) {
                val docs = col.whereEqualTo("status", st)
                    .orderBy("submittedAt", Query.Direction.DESCENDING)
                    .limit(100)
                    .get()
                    .await()
                    .documents
                val withImages = docs.filter { !it.getString("screenshotBase64").isNullOrEmpty() }
                withImages.chunked(400).forEach { chunk ->
                    val batch = db.batch()
                    for (doc in chunk) {
                        batch.update(doc.reference, "screenshotBase64", "")
                    }
                    batch.commit().await()
                    cleared += chunk.size
                }
            }
            Result.success(cleared)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "payment_proofs/clearReviewed")
            Result.failure(e)
        }
    }

    suspend fun fetchAllPaymentProofs(isAdmin: Boolean): Result<List<PaymentProofRequest>> =
        fetchPendingPaymentProofs(isAdmin)

    suspend fun fetchAllSubscriptionPayments(isAdmin: Boolean): Result<List<SubscriptionPayment>> {
        return try {
            requireUid()
            if (!isAdmin) return Result.failure(SecurityException("Platform Admin privileges required"))
            val snap = db.collectionGroup("subscription_payments").get().await()
            val list = snap.documents
                .mapNotNull { runCatching { it.toSubscriptionPaymentSafe() }.getOrNull() }
                .sortedByDescending { it.timestamp }
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "collectionGroup/subscription_payments")
            Result.failure(e)
        }
    }

    suspend fun approvePaymentProofAndExtend(
        proofId: String,
        adminNote: String = "",
        overridePeriodDays: Int? = null
    ): Result<Long> {
        val proofRef = db.collection("payment_proofs").document(proofId)
        return try {
            val adminUid = requireUid()
            val adminEmail = requireEmail().ifBlank { adminUid }.take(160)
            val cleanAdminNote = adminNote.trim().take(300)

            val newExpiresAt = db.runTransaction { tx ->
                val proofSnap = tx.get(proofRef)
                require(proofSnap.exists()) { "Payment proof not found" }
                val currentStatus = proofSnap.getString("status") ?: "PENDING"
                require(currentStatus == "PENDING") { "Payment proof already $currentStatus" }

                val tenantId = proofSnap.getString("tenantId")?.takeIf { it.isNotBlank() }
                    ?: throw IllegalStateException("Store ID missing on proof")
                val tenantRef = db.collection("tenants").document(tenantId)
                val tenantSnap = tx.get(tenantRef)
                require(tenantSnap.exists()) { "Store not found" }

                val ownerUid = tenantSnap.getString("ownerUid")?.takeIf { it.isNotBlank() }
                    ?: throw IllegalStateException("Store owner UID missing")
                val storeName = (tenantSnap.getString("name") ?: proofSnap.getString("storeName") ?: "Pharmacy")
                    .ifBlank { "Pharmacy" }.take(120)
                val plan = (proofSnap.getString("plan") ?: "MONTHLY").let {
                    if (it in listOf("MONTHLY", "QUARTERLY", "YEARLY")) it else "MONTHLY"
                }
                val amount = (proofSnap.get("amount") as? Number)?.toDouble()?.let { cleanMoney(it) } ?: 0.0
                require(amount > 0.0) { "Invalid payment amount" }
                val rawDays = overridePeriodDays ?: ((proofSnap.get("periodDays") as? Number)?.toInt() ?: 30)
                val periodDays = rawDays.coerceIn(0, 3650)
                val utr = (proofSnap.getString("utrReference") ?: "").trim().take(120)

                val currentExpires = (tenantSnap.get("subscriptionExpiresAt") as? Number)?.toLong() ?: 0L
                val currentTrialEnd = (tenantSnap.get("trialEndsAt") as? Number)?.toLong() ?: 0L
                val nowMs = System.currentTimeMillis()
                val baseMs = maxOf(nowMs, currentExpires, currentTrialEnd)
                val calculatedExpiresAt = baseMs + periodDays * DAY_MS

                val proofUpdate = buildMap<String, Any> {
                    put("status", "APPROVED")
                    put("reviewedBy", adminEmail)
                    put("reviewedAt", FieldValue.serverTimestamp())
                    if (cleanAdminNote.isNotBlank()) put("adminNote", cleanAdminNote)
                }
                tx.update(proofRef, proofUpdate)

                val payRef = tenantRef.collection("subscription_payments").document()
                val paymentPayload = buildMap<String, Any> {
                    put("ownerUid", ownerUid)
                    put("tenantId", tenantId)
                    put("storeName", storeName)
                    put("plan", plan)
                    put("amount", amount)
                    put("paymentMethod", "UPI QR")
                    put("reference", utr.ifBlank { "PROOF-${proofId.takeLast(6)}" })
                    put("periodDays", periodDays)
                    put("newExpiresAt", calculatedExpiresAt)
                    put("recordedBy", adminEmail)
                    val noteText = cleanAdminNote.ifBlank { "Approved payment proof ($plan)" }.take(300)
                    put("notes", noteText)
                    put("timestamp", FieldValue.serverTimestamp())
                }
                tx.set(payRef, paymentPayload)

                val details = "Approved $plan QR payment ₹${"%.0f".format(amount)} • extended $periodDays days"
                tx.update(
                    tenantRef,
                    mapOf(
                        "subscriptionStatus" to "PAID",
                        "subscriptionPlan" to plan,
                        "subscriptionFee" to amount,
                        "subscriptionExpiresAt" to calculatedExpiresAt,
                        "lastPaymentAt" to nowMs,
                        "lastActivityType" to "SUBSCRIPTION",
                        "lastActivityDetails" to details.take(300),
                        "lastActivityAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )

                val auditRef = tenantRef.collection("audit_logs").document()
                tx.set(
                    auditRef,
                    mapOf(
                        "ownerUid" to ownerUid,
                        "action" to "APPROVE_PAYMENT_PROOF",
                        "actorUid" to adminUid,
                        "actorEmail" to adminEmail,
                        "targetTenant" to tenantId,
                        "referenceId" to proofId,
                        "details" to sanitizeAuditDetails(details),
                        "timestamp" to FieldValue.serverTimestamp()
                    )
                )
                calculatedExpiresAt
            }.await()

            Result.success(newExpiresAt)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, proofRef.path)
            Result.failure(e)
        }
    }

    suspend fun rejectPaymentProof(
        proofId: String,
        reason: String
    ): Result<Unit> {
        val proofRef = db.collection("payment_proofs").document(proofId)
        return try {
            val adminUid = requireUid()
            val adminEmail = requireEmail().ifBlank { adminUid }.take(160)
            val cleanReason = reason.trim()
                .ifBlank { "Screenshot could not be verified. Please upload a clearer payment screenshot." }
                .take(300)
            proofRef.update(
                mapOf(
                    "status" to "REJECTED",
                    "adminNote" to cleanReason,
                    "reviewedBy" to adminEmail,
                    "reviewedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, proofRef.path)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------
    // SUPPORT CHAT (REAL-TIME THREADS, SCREENSHOTS, STATUS & UNREADS)
    // -------------------------------------------------------------
    fun listenStoreSupportThread(tenantId: String): Flow<SupportThread?> = flow {
        val uid = requireUid()
        if (tenantId.isBlank()) {
            emit(null)
            return@flow
        }
        val docRef = db.collection("support_threads").document(tenantId)
        emitAll(
            docRef.snapshots()
                .map { snap ->
                    runCatching { snap.toSupportThreadSafe() }.getOrNull()
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        Log.w("FirebaseRepository", "Store support thread listener error: ${error.message}")
                    }
                    emit(null)
                }
        )
    }

    fun listenStoreSupportMessages(tenantId: String): Flow<List<SupportMessage>> = flow {
        val uid = requireUid()
        if (tenantId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val query = db.collection("support_threads")
            .document(tenantId)
            .collection("messages")
            .whereEqualTo("ownerUid", uid)
        emitAll(
            query.snapshots()
                .map { snap ->
                    snap.documents
                        .mapNotNull { runCatching { it.toSupportMessageSafe() }.getOrNull() }
                        .sortedBy { it.createdAt }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(firestoreError ?: (error as Exception), OperationType.LIST, "support_threads/$tenantId/messages")
                    }
                    emit(emptyList())
                }
        )
    }

    fun listenAllSupportThreads(isAdmin: Boolean): Flow<List<SupportThread>> = flow {
        val uid = requireUid()
        if (!isAdmin) {
            emit(emptyList())
            return@flow
        }
        val colRef = db.collection("support_threads")
        emitAll(
            colRef.snapshots()
                .map { snap ->
                    snap.documents
                        .mapNotNull { runCatching { it.toSupportThreadSafe() }.getOrNull() }
                        .sortedWith(
                            compareByDescending<SupportThread> { it.unreadByAdminCount > 0 }
                                .thenBy { if (it.status == "OPEN") 0 else 1 }
                                .thenByDescending { maxOf(it.lastMessageAt, it.updatedAt) }
                        )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(firestoreError ?: (error as Exception), OperationType.LIST, "support_threads")
                    }
                    emit(emptyList())
                }
        )
    }

    fun listenAdminSupportMessages(tenantId: String, isAdmin: Boolean): Flow<List<SupportMessage>> = flow {
        val uid = requireUid()
        if (!isAdmin || tenantId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val colRef = db.collection("support_threads")
            .document(tenantId)
            .collection("messages")
        emitAll(
            colRef.snapshots()
                .map { snap ->
                    snap.documents
                        .mapNotNull { runCatching { it.toSupportMessageSafe() }.getOrNull() }
                        .sortedBy { it.createdAt }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(firestoreError ?: (error as Exception), OperationType.LIST, "support_threads/$tenantId/messages")
                    }
                    emit(emptyList())
                }
        )
    }

    suspend fun sendStoreSupportMessage(
        tenantId: String,
        storeName: String,
        senderName: String,
        text: String,
        imageBase64: String
    ): Result<Unit> {
        val threadRef = db.collection("support_threads").document(tenantId)
        val msgRef = threadRef.collection("messages").document()
        return try {
            val uid = requireUid()
            val email = requireEmail().ifBlank { "$uid@pharmacyos.local" }.take(160)
            require(tenantId.isNotBlank()) { "Store workspace missing" }
            val cleanText = text.trim().take(1500)
            val cleanImg = imageBase64.trim()
            require(cleanText.isNotEmpty() || cleanImg.length >= 100) {
                "Please enter a message or attach a screenshot."
            }
            require(cleanImg.length <= 720_000) {
                "Selected screenshot is too large. Please choose a smaller image."
            }

            val cleanStoreName = storeName.trim().ifBlank { "Pharmacy" }.take(120)
            val cleanSenderName = senderName.trim().ifBlank { email.substringBefore("@") }.take(100)
            val hasImg = cleanImg.length >= 100
            val previewText = cleanText.ifBlank { "Screenshot attached" }.take(400)

            val threadSnap = threadRef.get().await()
            val batch = db.batch()
            if (!threadSnap.exists()) {
                val createThreadPayload = buildMap<String, Any> {
                    put("tenantId", tenantId)
                    put("storeName", cleanStoreName)
                    put("ownerUid", uid)
                    put("ownerEmail", email)
                    put("status", "OPEN")
                    put("lastMessageText", previewText)
                    put("lastSenderRole", "STORE")
                    put("lastHasImage", hasImg)
                    put("lastMessageAt", FieldValue.serverTimestamp())
                    put("unreadByAdminCount", 1)
                    put("unreadByStoreCount", 0)
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                batch.set(threadRef, createThreadPayload)
            } else {
                val updateThreadPayload = buildMap<String, Any> {
                    put("storeName", cleanStoreName)
                    put("ownerEmail", email)
                    put("status", "OPEN")
                    put("lastMessageText", previewText)
                    put("lastSenderRole", "STORE")
                    put("lastHasImage", hasImg)
                    put("lastMessageAt", FieldValue.serverTimestamp())
                    put("unreadByAdminCount", FieldValue.increment(1L))
                    put("unreadByStoreCount", 0)
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                batch.update(threadRef, updateThreadPayload)
            }

            val msgPayload = buildMap<String, Any> {
                put("tenantId", tenantId)
                put("ownerUid", uid)
                put("senderUid", uid)
                if (cleanSenderName.isNotBlank()) put("senderName", cleanSenderName)
                put("senderEmail", email)
                put("senderRole", "STORE")
                put("text", cleanText)
                if (hasImg) put("imageBase64", cleanImg)
                put("createdAt", FieldValue.serverTimestamp())
            }
            batch.set(msgRef, msgPayload)
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, msgRef.path)
            Result.failure(e)
        }
    }

    suspend fun sendAdminSupportMessage(
        tenantId: String,
        text: String,
        imageBase64: String
    ): Result<Unit> {
        val threadRef = db.collection("support_threads").document(tenantId)
        val msgRef = threadRef.collection("messages").document()
        return try {
            val adminUid = requireUid()
            val adminEmail = requireEmail().ifBlank { adminUid }.take(160)
            require(tenantId.isNotBlank()) { "Store workspace missing" }
            val cleanText = text.trim().take(1500)
            val cleanImg = imageBase64.trim()
            require(cleanText.isNotEmpty() || cleanImg.length >= 100) {
                "Please enter a reply or attach a screenshot."
            }
            require(cleanImg.length <= 720_000) {
                "Selected image is too large. Please choose a smaller image."
            }

            val tenantSnap = db.collection("tenants").document(tenantId).get().await()
            require(tenantSnap.exists()) { "Store not found" }
            val ownerUid = tenantSnap.getString("ownerUid")?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Store owner UID missing")
            val storeName = tenantSnap.getString("name")?.ifBlank { "Pharmacy" }?.take(120) ?: "Pharmacy"
            val storeEmail = tenantSnap.getString("email")?.take(160) ?: ""

            val threadSnap = threadRef.get().await()
            val hasImg = cleanImg.length >= 100
            val previewText = cleanText.ifBlank { "Screenshot attached" }.take(400)

            val batch = db.batch()
            if (!threadSnap.exists()) {
                val createPayload = buildMap<String, Any> {
                    put("tenantId", tenantId)
                    put("storeName", storeName)
                    put("ownerUid", ownerUid)
                    if (storeEmail.isNotBlank()) put("ownerEmail", storeEmail)
                    put("status", "OPEN")
                    put("lastMessageText", previewText)
                    put("lastSenderRole", "ADMIN")
                    put("lastHasImage", hasImg)
                    put("lastMessageAt", FieldValue.serverTimestamp())
                    put("unreadByAdminCount", 0)
                    put("unreadByStoreCount", 1)
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                batch.set(threadRef, createPayload)
            } else {
                val updatePayload = buildMap<String, Any> {
                    put("lastMessageText", previewText)
                    put("lastSenderRole", "ADMIN")
                    put("lastHasImage", hasImg)
                    put("lastMessageAt", FieldValue.serverTimestamp())
                    put("unreadByAdminCount", 0)
                    put("unreadByStoreCount", FieldValue.increment(1L))
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                batch.update(threadRef, updatePayload)
            }

            val msgPayload = buildMap<String, Any> {
                put("tenantId", tenantId)
                put("ownerUid", ownerUid)
                put("senderUid", adminUid)
                put("senderName", "Support Admin")
                put("senderEmail", adminEmail)
                put("senderRole", "ADMIN")
                put("text", cleanText)
                if (hasImg) put("imageBase64", cleanImg)
                put("createdAt", FieldValue.serverTimestamp())
            }
            batch.set(msgRef, msgPayload)
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, msgRef.path)
            Result.failure(e)
        }
    }

    suspend fun markSupportThreadReadByStore(tenantId: String): Result<Unit> {
        if (tenantId.isBlank()) return Result.success(Unit)
        val threadRef = db.collection("support_threads").document(tenantId)
        return try {
            requireUid()
            val snap = threadRef.get().await()
            if (snap.exists()) {
                val unread = (snap.get("unreadByStoreCount") as? Number)?.toInt() ?: 0
                if (unread > 0) {
                    threadRef.update(
                        mapOf(
                            "unreadByStoreCount" to 0,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, threadRef.path)
            Result.failure(e)
        }
    }

    suspend fun markSupportThreadReadByAdmin(tenantId: String): Result<Unit> {
        if (tenantId.isBlank()) return Result.success(Unit)
        val threadRef = db.collection("support_threads").document(tenantId)
        return try {
            requireUid()
            val snap = threadRef.get().await()
            if (snap.exists()) {
                val unread = (snap.get("unreadByAdminCount") as? Number)?.toInt() ?: 0
                if (unread > 0) {
                    threadRef.update(
                        mapOf(
                            "unreadByAdminCount" to 0,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, threadRef.path)
            Result.failure(e)
        }
    }

    suspend fun updateSupportThreadStatus(tenantId: String, newStatus: String): Result<Unit> {
        if (tenantId.isBlank()) return Result.failure(IllegalArgumentException("Store ID missing"))
        val cleanStatus = if (newStatus == "RESOLVED") "RESOLVED" else "OPEN"
        val threadRef = db.collection("support_threads").document(tenantId)
        return try {
            requireUid()
            val snap = threadRef.get().await()
            if (snap.exists()) {
                threadRef.update(
                    mapOf(
                        "status" to cleanStatus,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, threadRef.path)
            Result.failure(e)
        }
    }

    suspend fun clearSupportMessagePhoto(tenantId: String, messageId: String): Result<Unit> {
        if (tenantId.isBlank() || messageId.isBlank()) {
            return Result.failure(IllegalArgumentException("Message ID missing"))
        }
        val threadRef = db.collection("support_threads").document(tenantId)
        val msgRef = threadRef.collection("messages").document(messageId)
        return try {
            requireUid()
            val snap = msgRef.get().await()
            require(snap.exists()) { "Message not found" }
            val currentText = snap.getString("text").orEmpty()
            val updates = buildMap<String, Any> {
                put("imageBase64", "")
                if (currentText.isBlank()) put("text", "[Photo deleted by admin]")
            }
            msgRef.update(updates).await()
            val threadSnap = threadRef.get().await()
            if (threadSnap.exists() && threadSnap.getBoolean("lastHasImage") == true) {
                threadRef.update(
                    mapOf(
                        "lastHasImage" to false,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, msgRef.path)
            Result.failure(e)
        }
    }

    suspend fun clearSupportThreadPhotos(tenantId: String): Result<Int> {
        if (tenantId.isBlank()) return Result.failure(IllegalArgumentException("Store ID missing"))
        val threadRef = db.collection("support_threads").document(tenantId)
        return try {
            requireUid()
            val docs = threadRef.collection("messages").get().await().documents
            val withImages = docs.filter { !it.getString("imageBase64").isNullOrEmpty() }
            var cleared = 0
            withImages.chunked(400).forEach { chunk ->
                val batch = db.batch()
                for (doc in chunk) {
                    val currentText = doc.getString("text").orEmpty()
                    val upd = buildMap<String, Any> {
                        put("imageBase64", "")
                        if (currentText.isBlank()) put("text", "[Photo deleted by admin]")
                    }
                    batch.update(doc.reference, upd)
                }
                batch.commit().await()
                cleared += chunk.size
            }
            val threadSnap = threadRef.get().await()
            if (threadSnap.exists() && threadSnap.getBoolean("lastHasImage") == true) {
                threadRef.update(
                    mapOf(
                        "lastHasImage" to false,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(cleared)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, threadRef.path)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------
    // REAL-TIME FIRESTORE FLOWS (OWNER-SCOPED + BOUNDED WHERE SAFE)
    // -------------------------------------------------------------
    private fun <T> observeTenantCollection(
        tenantId: String,
        collectionName: String,
        orderByField: String? = null,
        descending: Boolean = true,
        limitCount: Long? = null,
        transform: (List<DocumentSnapshot>) -> List<T>
    ): Flow<List<T>> = flow {
        val uid = requireUid()
        if (tenantId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "tenants/$tenantId/$collectionName"
        var query: Query = db.collection("tenants").document(tenantId)
            .collection(collectionName)
            .whereEqualTo("ownerUid", uid)
        if (!orderByField.isNullOrBlank()) {
            query = query.orderBy(
                orderByField,
                if (descending) Query.Direction.DESCENDING else Query.Direction.ASCENDING
            )
        }
        if (limitCount != null && limitCount > 0L) {
            query = query.limit(limitCount)
        }
        emitAll(
            query
                .snapshots()
                .map { snapshot -> transform(snapshot.documents) }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun listenProducts(tenantId: String): Flow<List<Product>> =
        observeTenantCollection(tenantId, "products") { docs ->
            docs.mapNotNull { runCatching { it.toProductSafe() }.getOrNull() }
                .sortedBy { it.name.lowercase() }
        }

    fun listenBatches(tenantId: String): Flow<List<Batch>> =
        observeTenantCollection(tenantId, "batches") { docs ->
            docs.mapNotNull { runCatching { it.toBatchSafe() }.getOrNull() }
        }

    fun listenSales(tenantId: String, limitCount: Long = 300L): Flow<List<Sale>> =
        observeTenantCollection(
            tenantId = tenantId,
            collectionName = "sales",
            orderByField = "timestamp",
            descending = true,
            limitCount = limitCount
        ) { docs ->
            docs.mapNotNull { runCatching { it.toSaleSafe() }.getOrNull() }
                .sortedByDescending { it.timestamp }
        }

    fun listenPurchases(tenantId: String, limitCount: Long = 300L): Flow<List<Purchase>> =
        observeTenantCollection(
            tenantId = tenantId,
            collectionName = "purchases",
            orderByField = "timestamp",
            descending = true,
            limitCount = limitCount
        ) { docs ->
            docs.mapNotNull { runCatching { it.toPurchaseSafe() }.getOrNull() }
                .sortedByDescending { it.timestamp }
        }

    suspend fun fetchOlderSales(
        tenantId: String,
        beforeTimestampMs: Long,
        limitCount: Long = 300L
    ): Result<List<Sale>> {
        return try {
            val uid = requireUid()
            if (tenantId.isBlank()) return Result.success(emptyList())
            var query: Query = db.collection("tenants").document(tenantId)
                .collection("sales")
                .whereEqualTo("ownerUid", uid)
                .orderBy("timestamp", Query.Direction.DESCENDING)
            if (beforeTimestampMs > 0L) {
                query = query.startAfter(Timestamp(Date(beforeTimestampMs)))
            }
            val docs = query.limit(limitCount.coerceIn(1L, 500L)).get().await().documents
            Result.success(
                docs.mapNotNull { runCatching { it.toSaleSafe() }.getOrNull() }
                    .sortedByDescending { it.timestamp }
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "tenants/$tenantId/sales/older")
            Result.failure(e)
        }
    }

    suspend fun fetchOlderPurchases(
        tenantId: String,
        beforeTimestampMs: Long,
        limitCount: Long = 300L
    ): Result<List<Purchase>> {
        return try {
            val uid = requireUid()
            if (tenantId.isBlank()) return Result.success(emptyList())
            var query: Query = db.collection("tenants").document(tenantId)
                .collection("purchases")
                .whereEqualTo("ownerUid", uid)
                .orderBy("timestamp", Query.Direction.DESCENDING)
            if (beforeTimestampMs > 0L) {
                query = query.startAfter(Timestamp(Date(beforeTimestampMs)))
            }
            val docs = query.limit(limitCount.coerceIn(1L, 500L)).get().await().documents
            Result.success(
                docs.mapNotNull { runCatching { it.toPurchaseSafe() }.getOrNull() }
                    .sortedByDescending { it.timestamp }
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "tenants/$tenantId/purchases/older")
            Result.failure(e)
        }
    }

    suspend fun fetchUnpaidSalesForCustomer(
        tenantId: String,
        customerId: String,
        limitCount: Long = 200L
    ): Result<List<Sale>> {
        return try {
            val uid = requireUid()
            if (tenantId.isBlank() || customerId.isBlank()) return Result.success(emptyList())
            val docs = db.collection("tenants").document(tenantId)
                .collection("sales")
                .whereEqualTo("ownerUid", uid)
                .whereEqualTo("customerId", customerId)
                .orderBy("timestamp", Query.Direction.DESCENDING)
                .limit(limitCount.coerceIn(1L, 500L))
                .get()
                .await()
                .documents
            val list = docs.mapNotNull { runCatching { it.toSaleSafe() }.getOrNull() }
                .filter { it.status == "COMPLETED" && (it.totalAmount - it.amountPaid) > 0.01 }
                .sortedByDescending { it.timestamp }
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "tenants/$tenantId/sales/customer/$customerId")
            Result.failure(e)
        }
    }

    suspend fun fetchUnpaidPurchasesForSupplier(
        tenantId: String,
        supplierId: String,
        limitCount: Long = 200L
    ): Result<List<Purchase>> {
        return try {
            val uid = requireUid()
            if (tenantId.isBlank() || supplierId.isBlank()) return Result.success(emptyList())
            val docs = db.collection("tenants").document(tenantId)
                .collection("purchases")
                .whereEqualTo("ownerUid", uid)
                .whereEqualTo("supplierId", supplierId)
                .orderBy("timestamp", Query.Direction.DESCENDING)
                .limit(limitCount.coerceIn(1L, 500L))
                .get()
                .await()
                .documents
            val list = docs.mapNotNull { runCatching { it.toPurchaseSafe() }.getOrNull() }
                .filter { it.outstanding > 0.01 && it.paymentStatus != "PAID" }
                .sortedByDescending { it.timestamp }
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "tenants/$tenantId/purchases/supplier/$supplierId")
            Result.failure(e)
        }
    }

    fun listenCustomers(tenantId: String): Flow<List<Customer>> =
        observeTenantCollection(tenantId, "customers") { docs ->
            docs.mapNotNull { runCatching { it.toCustomerSafe() }.getOrNull() }
                .sortedBy { it.name.lowercase() }
        }

    fun listenSuppliers(tenantId: String): Flow<List<Supplier>> =
        observeTenantCollection(tenantId, "suppliers") { docs ->
            docs.mapNotNull { runCatching { it.toSupplierSafe() }.getOrNull() }
                .sortedBy { it.name.lowercase() }
        }

    fun listenMemberships(tenantId: String): Flow<List<Membership>> =
        observeTenantCollection(tenantId, "staff") { docs ->
            docs.mapNotNull { runCatching { it.toMembershipSafe() }.getOrNull() }
                .sortedBy { it.joinedAt }
        }

    fun listenStoreSettings(tenantId: String): Flow<StoreSettings> = flow {
        val uid = requireUid()
        if (tenantId.isBlank()) {
            emit(StoreSettings())
            return@flow
        }
        val docRef = db.collection("tenants").document(tenantId).collection("settings").document("store")
        emitAll(
            docRef.snapshots()
                .map { snapshot ->
                    try {
                        snapshot.toStoreSettingsSafe()
                    } catch (e: Exception) {
                        Log.w("FirebaseRepository", "Settings parse fallback: ${e.message}")
                        StoreSettings()
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, docRef.path)
                    }
                    throw error
                }
        )
    }

    fun listenAuditLogs(tenantId: String, limitCount: Long = 100L): Flow<List<AuditLog>> =
        observeTenantCollection(
            tenantId = tenantId,
            collectionName = "audit_logs",
            orderByField = "timestamp",
            descending = true,
            limitCount = limitCount
        ) { docs ->
            docs.mapNotNull { runCatching { it.toAuditLogSafe() }.getOrNull() }
                .sortedByDescending { it.timestamp }
        }

    fun listenCustomerPayments(tenantId: String): Flow<List<CustomerPayment>> =
        observeTenantCollection(tenantId, "customer_payments") { docs ->
            docs.mapNotNull { runCatching { it.toCustomerPaymentSafe() }.getOrNull() }
                .sortedByDescending { it.timestamp }
        }

    fun listenSupplierPayments(tenantId: String): Flow<List<SupplierPayment>> =
        observeTenantCollection(tenantId, "supplier_payments") { docs ->
            docs.mapNotNull { runCatching { it.toSupplierPaymentSafe() }.getOrNull() }
                .sortedByDescending { it.timestamp }
        }

    fun listenSalesReturns(tenantId: String): Flow<List<SalesReturn>> =
        observeTenantCollection(tenantId, "sales_returns") { docs ->
            docs.mapNotNull { runCatching { it.toSalesReturnSafe() }.getOrNull() }
                .sortedByDescending { it.timestamp }
        }

    fun listenPurchaseReturns(tenantId: String): Flow<List<PurchaseReturn>> =
        observeTenantCollection(tenantId, "purchase_returns") { docs ->
            docs.mapNotNull { runCatching { it.toPurchaseReturnSafe() }.getOrNull() }
                .sortedByDescending { it.timestamp }
        }

    // -------------------------------------------------------------
    // SEED SAMPLE DATA TO FIRESTORE (IDEMPOTENT & RULE-ALIGNED)
    // -------------------------------------------------------------
    suspend fun seedAllTestData(
        tenantId: String,
        bundle: TestDataSeeder.SeedBundle,
        preserveStoreName: String? = null,
        ownerName: String? = null,
        ownerEmail: String? = null
    ): Result<Unit> {
        val tenantRef = db.collection("tenants").document(tenantId)
        return try {
            val uid = requireUid()
            val resolvedEmail = ownerEmail?.takeIf { it.isNotBlank() } ?: requireEmail()
            if (!resolvedEmail.trim().equals(PRIMARY_TEST_OWNER_EMAIL, ignoreCase = true)) {
                return Result.failure(
                    SecurityException("Sample data reload is restricted to $PRIMARY_TEST_OWNER_EMAIL")
                )
            }
            val resolvedOwner = ownerName?.takeIf { it.isNotBlank() }
                ?: auth.currentUser?.displayName?.takeIf { it.isNotBlank() }
                ?: "Store Owner"

            val settingsRef = tenantRef.collection("settings").document("store")
            val existingSettingsSnap = settingsRef.get().await()

            val seededCollectionNames = listOf(
                "products", "batches", "customers", "suppliers", "sales",
                "purchases", "customer_payments", "supplier_payments",
                "sales_returns", "purchase_returns", "staff", "audit_logs"
            )
            val existingRefsToDelete = coroutineScope {
                seededCollectionNames.map { col ->
                    async {
                        tenantRef.collection(col)
                            .whereEqualTo("ownerUid", uid)
                            .get()
                            .await()
                            .documents
                    }
                }.awaitAll().flatten()
            }

            // Delete existing docs first so immutable logs/payments & createdAt timestamps reset cleanly
            if (existingRefsToDelete.isNotEmpty()) {
                existingRefsToDelete.chunked(400).forEach { chunk ->
                    val deleteBatch = db.batch()
                    chunk.forEach { deleteBatch.delete(it.reference) }
                    deleteBatch.commit().await()
                }
            }

            val batch = db.batch()
            val s = bundle.storeSettings
            val finalStoreName = (preserveStoreName?.takeIf { it.isNotBlank() } ?: s.storeName).take(120)
            if (existingSettingsSnap.exists()) {
                batch.update(
                    settingsRef,
                    mapOf(
                        "storeName" to finalStoreName,
                        "legalName" to s.legalName.take(160),
                        "phone" to s.phone.take(40),
                        "email" to s.email.take(160),
                        "address" to s.address.take(300),
                        "gstin" to s.gstin.take(40),
                        "invoicePrefix" to s.invoicePrefix.take(20),
                        "taxRate" to s.taxRate,
                        "lowStockThreshold" to s.lowStockThreshold,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            } else {
                batch.set(
                    settingsRef,
                    mapOf(
                        "ownerUid" to uid,
                        "storeName" to finalStoreName,
                        "legalName" to s.legalName.take(160),
                        "phone" to s.phone.take(40),
                        "email" to s.email.take(160),
                        "address" to s.address.take(300),
                        "gstin" to s.gstin.take(40),
                        "invoicePrefix" to s.invoicePrefix.take(20),
                        "taxRate" to s.taxRate,
                        "lowStockThreshold" to s.lowStockThreshold,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }

            bundle.products.forEach { p ->
                batch.set(
                    tenantRef.collection("products").document(p.id),
                    mapOf(
                        "ownerUid" to uid,
                        "name" to p.name.take(160),
                        "code" to p.code.take(60),
                        "hsnCode" to GstTaxEngine.sanitizeHsn(p.hsnCode).ifBlank { "3004" },
                        "genericName" to p.genericName.take(200),
                        "category" to p.category.take(80),
                        "manufacturer" to p.manufacturer.take(120),
                        "unit" to p.unit.take(60),
                        "purchasePrice" to p.purchasePrice.coerceAtLeast(0.0),
                        "sellingPrice" to p.sellingPrice.coerceAtLeast(0.0),
                        "reorderLevel" to p.reorderLevel.coerceIn(0, 100000),
                        "taxRate" to p.taxRate.coerceIn(0.0, 100.0),
                        "totalStock" to p.totalStock.coerceAtLeast(0),
                        "createdAt" to Timestamp(Date(p.createdAt)),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }

            bundle.batches.forEach { b ->
                batch.set(
                    tenantRef.collection("batches").document(b.id),
                    mapOf(
                        "ownerUid" to uid,
                        "productId" to b.productId,
                        "batchNumber" to b.batchNumber.take(80),
                        "expiryDate" to b.expiryDate.coerceAtLeast(0L),
                        "purchasePrice" to b.purchasePrice.coerceAtLeast(0.0),
                        "sellingPrice" to b.sellingPrice.coerceAtLeast(0.0),
                        "quantity" to b.quantity.coerceAtLeast(0),
                        "createdAt" to Timestamp(Date(b.updatedAt)),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }

            bundle.customers.forEach { c ->
                batch.set(
                    tenantRef.collection("customers").document(c.id),
                    mapOf(
                        "ownerUid" to uid,
                        "name" to c.name.take(120),
                        "phone" to c.phone.take(40),
                        "email" to c.email.take(160),
                        "address" to c.address.take(300),
                        "balance" to c.balance.coerceAtLeast(0.0),
                        "createdAt" to Timestamp(Date(c.createdAt)),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }

            bundle.suppliers.forEach { supp ->
                batch.set(
                    tenantRef.collection("suppliers").document(supp.id),
                    mapOf(
                        "ownerUid" to uid,
                        "name" to supp.name.take(140),
                        "phone" to supp.phone.take(40),
                        "email" to supp.email.take(160),
                        "address" to supp.address.take(300),
                        "gstin" to supp.gstin.take(40),
                        "balance" to supp.balance.coerceAtLeast(0.0),
                        "createdAt" to Timestamp(Date(supp.createdAt)),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }

            bundle.sales.forEach { sale ->
                val gstBreakdown = GstTaxEngine.calculateInclusiveLine(
                    grossAmount = sale.totalAmount.coerceAtLeast(0.0),
                    gstRate = s.taxRate,
                    quantity = 1,
                    hsnCode = "3004",
                    taxType = GstTaxType.fromCode(sale.taxType)
                )
                val payload = buildMap<String, Any> {
                    put("ownerUid", uid)
                    put("invoiceNumber", sale.invoiceNumber.take(60))
                    if (sale.customerId.isNotBlank()) put("customerId", sale.customerId.take(128))
                    put("customerName", sale.customerName.take(140))
                    put("taxType", GstTaxType.fromCode(sale.taxType).code)
                    put("taxableAmount", gstBreakdown.taxableAmount)
                    put("cgstAmount", gstBreakdown.cgstAmount)
                    put("sgstAmount", gstBreakdown.sgstAmount)
                    put("igstAmount", gstBreakdown.igstAmount)
                    put("totalTax", gstBreakdown.taxAmount)
                    put("totalAmount", sale.totalAmount.coerceAtLeast(0.0))
                    put("amountPaid", sale.amountPaid.coerceAtLeast(0.0))
                    put("paymentMethod", sale.paymentMethod.take(40))
                    put("status", sale.status)
                    if (sale.createdBy.isNotBlank()) put("createdBy", sale.createdBy.take(160))
                    put("timestamp", Timestamp(Date(sale.timestamp)))
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                batch.set(tenantRef.collection("sales").document(sale.id), payload)
            }

            bundle.purchases.forEach { pur ->
                val gstBreakdown = GstTaxEngine.calculateInclusiveLine(
                    grossAmount = pur.totalAmount.coerceAtLeast(0.0),
                    gstRate = s.taxRate,
                    quantity = 1,
                    hsnCode = "3004",
                    taxType = GstTaxType.fromCode(pur.taxType)
                )
                val payload = buildMap<String, Any> {
                    put("ownerUid", uid)
                    put("invoiceNumber", pur.invoiceNumber.take(80))
                    if (pur.supplierId.isNotBlank()) put("supplierId", pur.supplierId.take(128))
                    put("supplierName", pur.supplierName.take(140))
                    put("purchaseDate", pur.purchaseDate.coerceAtLeast(0L))
                    put("taxType", GstTaxType.fromCode(pur.taxType).code)
                    put("taxableAmount", gstBreakdown.taxableAmount)
                    put("cgstAmount", gstBreakdown.cgstAmount)
                    put("sgstAmount", gstBreakdown.sgstAmount)
                    put("igstAmount", gstBreakdown.igstAmount)
                    put("totalTax", gstBreakdown.taxAmount)
                    put("totalAmount", pur.totalAmount.coerceAtLeast(0.0))
                    put("amountPaid", pur.amountPaid.coerceAtLeast(0.0))
                    put("outstanding", pur.outstanding.coerceAtLeast(0.0))
                    put("paymentStatus", pur.paymentStatus)
                    put("paymentMethod", pur.paymentMethod.take(40))
                    if (pur.createdBy.isNotBlank()) put("createdBy", pur.createdBy.take(160))
                    put("timestamp", Timestamp(Date(pur.timestamp)))
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                batch.set(tenantRef.collection("purchases").document(pur.id), payload)
            }

            bundle.customerPayments.forEach { cp ->
                val payload = buildMap<String, Any> {
                    put("ownerUid", uid)
                    put("customerId", cp.customerId)
                    put("customerName", cp.customerName.take(140))
                    put("amount", cp.amount.coerceAtLeast(0.01))
                    put("paymentMethod", cp.paymentMethod.take(40))
                    if (cp.reference.isNotBlank()) put("reference", cp.reference.take(120))
                    if (cp.createdBy.isNotBlank()) put("createdBy", cp.createdBy.take(160))
                    put("timestamp", Timestamp(Date(cp.timestamp)))
                }
                batch.set(tenantRef.collection("customer_payments").document(cp.id), payload)
            }

            bundle.supplierPayments.forEach { sp ->
                val payload = buildMap<String, Any> {
                    put("ownerUid", uid)
                    put("supplierId", sp.supplierId)
                    put("supplierName", sp.supplierName.take(140))
                    if (sp.purchaseId.isNotBlank()) put("purchaseId", sp.purchaseId.take(128))
                    put("amount", sp.amount.coerceAtLeast(0.01))
                    put("paymentMethod", sp.paymentMethod.take(40))
                    if (sp.reference.isNotBlank()) put("reference", sp.reference.take(120))
                    if (sp.createdBy.isNotBlank()) put("createdBy", sp.createdBy.take(160))
                    put("timestamp", Timestamp(Date(sp.timestamp)))
                }
                batch.set(tenantRef.collection("supplier_payments").document(sp.id), payload)
            }

            bundle.salesReturns.forEach { sr ->
                val payload = buildMap<String, Any> {
                    put("ownerUid", uid)
                    put("saleId", sr.saleId)
                    if (sr.invoiceNumber.isNotBlank()) put("invoiceNumber", sr.invoiceNumber.take(60))
                    if (sr.customerId.isNotBlank()) put("customerId", sr.customerId.take(128))
                    put("totalRefund", sr.totalRefund.coerceAtLeast(0.0))
                    put("reason", sr.reason.ifBlank { "Return" }.take(300))
                    if (sr.createdBy.isNotBlank()) put("createdBy", sr.createdBy.take(160))
                    put("timestamp", Timestamp(Date(sr.timestamp)))
                }
                batch.set(tenantRef.collection("sales_returns").document(sr.id), payload)
            }

            bundle.purchaseReturns.forEach { pr ->
                val payload = buildMap<String, Any> {
                    put("ownerUid", uid)
                    put("purchaseId", pr.purchaseId)
                    if (pr.supplierId.isNotBlank()) put("supplierId", pr.supplierId.take(128))
                    put("totalAmount", pr.totalAmount.coerceAtLeast(0.0))
                    put("reason", pr.reason.ifBlank { "Supplier return" }.take(300))
                    if (pr.createdBy.isNotBlank()) put("createdBy", pr.createdBy.take(160))
                    put("timestamp", Timestamp(Date(pr.timestamp)))
                }
                batch.set(tenantRef.collection("purchase_returns").document(pr.id), payload)
            }

            bundle.memberships.forEach { member ->
                val isOwnerEntry = member.role == "OWNER"
                batch.set(
                    tenantRef.collection("staff").document(member.uid),
                    mapOf(
                        "ownerUid" to uid,
                        "tenantId" to tenantId,
                        "email" to (if (isOwnerEntry && resolvedEmail.isNotBlank()) resolvedEmail else member.email).take(160),
                        "name" to (if (isOwnerEntry) resolvedOwner else member.name).take(100),
                        "role" to member.role,
                        "status" to member.status,
                        "joinedAt" to Timestamp(Date(member.joinedAt)),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }

            bundle.auditLogs.forEach { log ->
                val payload = buildMap<String, Any> {
                    put("ownerUid", uid)
                    put("action", log.action.take(60))
                    put("actorUid", log.actorUid.ifBlank { uid }.take(128))
                    if (log.actorEmail.isNotBlank()) put("actorEmail", log.actorEmail.take(160))
                    put("targetTenant", tenantId)
                    if (log.referenceId.isNotBlank()) put("referenceId", log.referenceId.take(128))
                    put("details", sanitizeAuditDetails(log.details))
                    put("timestamp", Timestamp(Date(log.timestamp)))
                }
                batch.set(tenantRef.collection("audit_logs").document(log.id), payload)
            }

            val todayKey = todayDateKey()
            val todaySales = bundle.sales.filter { dateKeyFor(it.timestamp) == todayKey }
            val latestSale = bundle.sales.maxByOrNull { it.timestamp }
            batch.update(
                tenantRef,
                buildMap<String, Any> {
                    put("todaySalesTotal", cleanMoney(todaySales.sumOf { it.totalAmount }))
                    put("todaySalesCount", todaySales.size)
                    put("todaySalesDate", todayKey)
                    put("totalSalesCount", bundle.sales.size)
                    if (latestSale != null) {
                        put("lastSaleAt", Timestamp(Date(latestSale.timestamp)))
                    }
                    put("lastActivityType", if (todaySales.isNotEmpty()) "BILLING" else "SETUP")
                    put(
                        "lastActivityDetails",
                        if (latestSale != null) {
                            "Invoice ${latestSale.invoiceNumber} • ₹${"%,.0f".format(latestSale.totalAmount)}"
                        } else {
                            "Loaded sample pharmacy workspace"
                        }.take(300)
                    )
                    put("lastActivityAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }
            )

            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, tenantRef.path)
            Result.failure(e)
        }
    }
}
