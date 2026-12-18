package com.example.viewmodel

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.FirebaseRepository
import com.example.data.TestDataSeeder
import com.example.domain.models.*
import com.example.util.DuesEngine
import com.example.util.GstTaxType
import com.example.util.LedgerExportManager
import com.example.util.NotificationHelper
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.util.Calendar

data class MutationState(
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val successMessage: String? = null,
    val lastSaleInvoice: String? = null,
    val lastPurchaseInvoice: String? = null
)

class PharmacyViewModel(
    private val repo: FirebaseRepository
) : ViewModel() {

    private var appContext: Context? = null

    private val _products = MutableStateFlow<List<Product>>(emptyList())
    val products: StateFlow<List<Product>> = _products.asStateFlow()

    private val _batches = MutableStateFlow<List<Batch>>(emptyList())
    val batches: StateFlow<List<Batch>> = _batches.asStateFlow()

    private val _activeAlerts = MutableStateFlow<List<StockAlertItem>>(emptyList())
    val activeAlerts: StateFlow<List<StockAlertItem>> = _activeAlerts.asStateFlow()

    private val _latestWarningBanner = MutableStateFlow<StockAlertItem?>(null)
    val latestWarningBanner: StateFlow<StockAlertItem?> = _latestWarningBanner.asStateFlow()

    private val previousStockLevels = mutableMapOf<String, Int>()
    private val lastNotifiedStockLevels = mutableMapOf<String, Int>()

    private val _sales = MutableStateFlow<List<Sale>>(emptyList())
    val sales: StateFlow<List<Sale>> = _sales.asStateFlow()

    private val _purchases = MutableStateFlow<List<Purchase>>(emptyList())
    val purchases: StateFlow<List<Purchase>> = _purchases.asStateFlow()

    private val _customers = MutableStateFlow<List<Customer>>(emptyList())
    val customers: StateFlow<List<Customer>> = _customers.asStateFlow()

    private val _suppliers = MutableStateFlow<List<Supplier>>(emptyList())
    val suppliers: StateFlow<List<Supplier>> = _suppliers.asStateFlow()

    private val _memberships = MutableStateFlow<List<Membership>>(emptyList())
    val memberships: StateFlow<List<Membership>> = _memberships.asStateFlow()

    private val _storeSettings = MutableStateFlow(StoreSettings())
    val storeSettings: StateFlow<StoreSettings> = _storeSettings.asStateFlow()

    private val _auditLogs = MutableStateFlow<List<AuditLog>>(emptyList())
    val auditLogs: StateFlow<List<AuditLog>> = _auditLogs.asStateFlow()

    private val _customerPayments = MutableStateFlow<List<CustomerPayment>>(emptyList())
    val customerPayments: StateFlow<List<CustomerPayment>> = _customerPayments.asStateFlow()

    private val _supplierPayments = MutableStateFlow<List<SupplierPayment>>(emptyList())
    val supplierPayments: StateFlow<List<SupplierPayment>> = _supplierPayments.asStateFlow()

    private val _salesReturns = MutableStateFlow<List<SalesReturn>>(emptyList())
    val salesReturns: StateFlow<List<SalesReturn>> = _salesReturns.asStateFlow()

    private val _purchaseReturns = MutableStateFlow<List<PurchaseReturn>>(emptyList())
    val purchaseReturns: StateFlow<List<PurchaseReturn>> = _purchaseReturns.asStateFlow()

    private val _mutationState = MutableStateFlow(MutationState())
    val mutationState: StateFlow<MutationState> = _mutationState.asStateFlow()

    private val _exportArchive = MutableStateFlow<List<ExportFileRecord>>(emptyList())
    val exportArchive: StateFlow<List<ExportFileRecord>> = _exportArchive.asStateFlow()

    private val _isExporting = MutableStateFlow(false)
    val isExporting: StateFlow<Boolean> = _isExporting.asStateFlow()

    private val _isLoadingOlderSales = MutableStateFlow(false)
    val isLoadingOlderSales: StateFlow<Boolean> = _isLoadingOlderSales.asStateFlow()

    private val _hasMoreOlderSales = MutableStateFlow(true)
    val hasMoreOlderSales: StateFlow<Boolean> = _hasMoreOlderSales.asStateFlow()

    private val _isLoadingOlderPurchases = MutableStateFlow(false)
    val isLoadingOlderPurchases: StateFlow<Boolean> = _isLoadingOlderPurchases.asStateFlow()

    private val _hasMoreOlderPurchases = MutableStateFlow(true)
    val hasMoreOlderPurchases: StateFlow<Boolean> = _hasMoreOlderPurchases.asStateFlow()

    private val _isLoadingAuditLogs = MutableStateFlow(false)
    val isLoadingAuditLogs: StateFlow<Boolean> = _isLoadingAuditLogs.asStateFlow()

    private var liveSales: List<Sale> = emptyList()
    private val olderSalesById = LinkedHashMap<String, Sale>()
    private var livePurchases: List<Purchase> = emptyList()
    private val olderPurchasesById = LinkedHashMap<String, Purchase>()
    private var auditLogsJob: Job? = null

    private var activeTenantId: String? = null
    private val listeningJobs = mutableListOf<Job>()

    fun attachContext(context: Context) {
        if (this.appContext == null) {
            val ctx = context.applicationContext
            this.appContext = ctx
            NotificationHelper.createNotificationChannel(ctx)
            viewModelScope.launch {
                _exportArchive.value = LedgerExportManager.loadArchive(ctx)
            }
        }
    }

    fun dismissWarningBanner() {
        _latestWarningBanner.value = null
    }

    fun triggerSimulatedAlert(
        productName: String = "Augmentin 625 Duo",
        currentStock: Int = 3,
        threshold: Int = 10
    ) {
        val alert = StockAlertItem(
            productId = "simulated-${System.currentTimeMillis()}",
            productName = productName,
            productCode = "TEST-SKU",
            currentStock = currentStock,
            threshold = threshold,
            alertLevel = if (currentStock <= 0) StockAlertLevel.CRITICAL else StockAlertLevel.WARNING,
            timestamp = System.currentTimeMillis()
        )
        _latestWarningBanner.value = alert
        val updated = _activeAlerts.value.toMutableList()
        updated.add(0, alert)
        _activeAlerts.value = updated

        appContext?.let { ctx ->
            NotificationHelper.sendLowStockNotification(ctx, alert)
        }
    }

    private fun evaluateStockAlerts(productsList: List<Product>, notifySystem: Boolean = true) {
        val currentAlerts = mutableListOf<StockAlertItem>()
        var newAlertToNotify: StockAlertItem? = null
        val defaultThreshold = _storeSettings.value.lowStockThreshold

        for (product in productsList) {
            val effThreshold = if (product.reorderLevel > 0) product.reorderLevel else defaultThreshold
            val currentStock = product.totalStock
            val prevStock = previousStockLevels[product.id]
            previousStockLevels[product.id] = currentStock

            if (currentStock <= effThreshold) {
                val isCritical = currentStock <= 0
                val alertItem = StockAlertItem(
                    productId = product.id,
                    productName = product.name,
                    productCode = product.code,
                    currentStock = currentStock,
                    threshold = effThreshold,
                    previousStock = prevStock,
                    alertLevel = if (isCritical) StockAlertLevel.CRITICAL else StockAlertLevel.WARNING,
                    timestamp = System.currentTimeMillis()
                )
                currentAlerts.add(alertItem)

                val lastNotified = lastNotifiedStockLevels[product.id]
                val shouldNotify = lastNotified == null || currentStock < lastNotified
                if (shouldNotify) {
                    lastNotifiedStockLevels[product.id] = currentStock
                    if (notifySystem) {
                        newAlertToNotify = alertItem
                        appContext?.let { ctx ->
                            NotificationHelper.sendLowStockNotification(ctx, alertItem)
                        }
                    }
                }
            } else {
                lastNotifiedStockLevels.remove(product.id)
            }
        }

        _activeAlerts.value = currentAlerts
        if (newAlertToNotify != null) {
            _latestWarningBanner.value = newAlertToNotify
        } else if (currentAlerts.isEmpty()) {
            _latestWarningBanner.value = null
        }
    }

    fun resetAndSeedTestData(onComplete: () -> Unit = {}) {
        val callerEmail = Firebase.auth.currentUser?.email.orEmpty()
        if (!callerEmail.equals(FirebaseRepository.PRIMARY_TEST_OWNER_EMAIL, ignoreCase = true)) {
            _mutationState.value = MutationState(
                isLoading = false,
                errorMessage = "Sample data tools are restricted to the primary testing account."
            )
            return
        }
        val tenantId = activeTenantId?.takeIf { it.isNotBlank() } ?: return
        if (_mutationState.value.isLoading) return
        _mutationState.value = MutationState(isLoading = true)

        viewModelScope.launch {
            val bundle = TestDataSeeder.createSeedBundle(tenantId)
            val result = repo.seedAllTestData(
                tenantId = tenantId,
                bundle = bundle,
                preserveStoreName = _storeSettings.value.storeName.takeIf { it.isNotBlank() }
            )
            result.onSuccess {
                _mutationState.value = MutationState(
                    isLoading = false,
                    successMessage = "Sample data loaded into Firestore!"
                )
                onComplete()
            }.onFailure { e ->
                _mutationState.value = MutationState(
                    isLoading = false,
                    errorMessage = friendlyError(e, "Failed to reload sample data")
                )
            }
        }
    }

    private fun <T> collectFirestoreFlow(
        flow: Flow<T>,
        label: String,
        onEmit: (T) -> Unit
    ) {
        listeningJobs.add(
            viewModelScope.launch {
                flow
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val rootError = firestoreError ?: error
                        Log.w("PharmacyViewModel", "$label listener error: ${rootError.message}", rootError)
                    }
                    .collect { value -> onEmit(value) }
            }
        )
    }

    fun startListening(tenantId: String) {
        if (tenantId.isBlank()) return
        repo.currentTenantId = tenantId
        if (activeTenantId == tenantId && listeningJobs.isNotEmpty()) return
        activeTenantId = tenantId
        stopListening()
        olderSalesById.clear()
        olderPurchasesById.clear()
        liveSales = emptyList()
        livePurchases = emptyList()
        _hasMoreOlderSales.value = true
        _hasMoreOlderPurchases.value = true

        collectFirestoreFlow(repo.listenProducts(tenantId), "Products") { list ->
            _products.value = list
            evaluateStockAlerts(list)
        }
        collectFirestoreFlow(repo.listenBatches(tenantId), "Batches") { _batches.value = it }
        collectFirestoreFlow(repo.listenSales(tenantId, 300L), "Sales") { list ->
            liveSales = list
            if (olderSalesById.isEmpty()) _hasMoreOlderSales.value = list.size >= 300
            emitMergedSales()
        }
        collectFirestoreFlow(repo.listenPurchases(tenantId, 300L), "Purchases") { list ->
            livePurchases = list
            if (olderPurchasesById.isEmpty()) _hasMoreOlderPurchases.value = list.size >= 300
            emitMergedPurchases()
        }
        collectFirestoreFlow(repo.listenCustomers(tenantId), "Customers") { _customers.value = it }
        collectFirestoreFlow(repo.listenSuppliers(tenantId), "Suppliers") { _suppliers.value = it }
        collectFirestoreFlow(repo.listenMemberships(tenantId), "Memberships") { _memberships.value = it }
        collectFirestoreFlow(repo.listenStoreSettings(tenantId), "Settings") { settings ->
            _storeSettings.value = settings
            evaluateStockAlerts(_products.value, notifySystem = false)
        }
        // Audit logs are lazy-loaded only when Settings → Audit tab opens.
        collectFirestoreFlow(repo.listenCustomerPayments(tenantId), "CustomerPayments") { _customerPayments.value = it }
        collectFirestoreFlow(repo.listenSupplierPayments(tenantId), "SupplierPayments") { _supplierPayments.value = it }
        collectFirestoreFlow(repo.listenSalesReturns(tenantId), "SalesReturns") { _salesReturns.value = it }
        collectFirestoreFlow(repo.listenPurchaseReturns(tenantId), "PurchaseReturns") { _purchaseReturns.value = it }
    }

    private fun emitMergedSales() {
        val merged = LinkedHashMap<String, Sale>()
        liveSales.forEach { merged[it.id] = it }
        olderSalesById.forEach { (id, s) -> if (!merged.containsKey(id)) merged[id] = s }
        _sales.value = merged.values.sortedByDescending { it.timestamp }
    }

    private fun emitMergedPurchases() {
        val merged = LinkedHashMap<String, Purchase>()
        livePurchases.forEach { merged[it.id] = it }
        olderPurchasesById.forEach { (id, p) -> if (!merged.containsKey(id)) merged[id] = p }
        _purchases.value = merged.values.sortedByDescending { it.timestamp }
    }

    fun startAuditLogsListening() {
        val tenantId = activeTenantId?.takeIf { it.isNotBlank() } ?: return
        if (auditLogsJob?.isActive == true) return
        _isLoadingAuditLogs.value = true
        auditLogsJob = viewModelScope.launch {
            repo.listenAuditLogs(tenantId, 100L)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    _isLoadingAuditLogs.value = false
                    Log.w("PharmacyViewModel", "AuditLogs listener error: ${error.message}", error)
                }
                .collect { logs ->
                    _auditLogs.value = logs
                    _isLoadingAuditLogs.value = false
                }
        }
    }

    fun stopAuditLogsListening() {
        auditLogsJob?.cancel()
        auditLogsJob = null
    }

    fun loadOlderSales(limitCount: Long = 300L) {
        val tenantId = activeTenantId?.takeIf { it.isNotBlank() } ?: return
        if (_isLoadingOlderSales.value || !_hasMoreOlderSales.value) return
        val oldestTs = _sales.value.minOfOrNull { it.timestamp } ?: 0L
        _isLoadingOlderSales.value = true
        viewModelScope.launch {
            val result = repo.fetchOlderSales(tenantId, oldestTs, limitCount)
            result.onSuccess { fetched ->
                var added = 0
                for (sale in fetched) {
                    if (!olderSalesById.containsKey(sale.id) && liveSales.none { it.id == sale.id }) {
                        olderSalesById[sale.id] = sale
                        added++
                    }
                }
                _hasMoreOlderSales.value = fetched.size >= limitCount.toInt() && added > 0
                emitMergedSales()
            }.onFailure { e ->
                _mutationState.value = MutationState(errorMessage = friendlyError(e, "Failed to load older sales"))
            }
            _isLoadingOlderSales.value = false
        }
    }

    fun loadOlderPurchases(limitCount: Long = 300L) {
        val tenantId = activeTenantId?.takeIf { it.isNotBlank() } ?: return
        if (_isLoadingOlderPurchases.value || !_hasMoreOlderPurchases.value) return
        val oldestTs = _purchases.value.minOfOrNull { it.timestamp } ?: 0L
        _isLoadingOlderPurchases.value = true
        viewModelScope.launch {
            val result = repo.fetchOlderPurchases(tenantId, oldestTs, limitCount)
            result.onSuccess { fetched ->
                var added = 0
                for (p in fetched) {
                    if (!olderPurchasesById.containsKey(p.id) && livePurchases.none { it.id == p.id }) {
                        olderPurchasesById[p.id] = p
                        added++
                    }
                }
                _hasMoreOlderPurchases.value = fetched.size >= limitCount.toInt() && added > 0
                emitMergedPurchases()
            }.onFailure { e ->
                _mutationState.value = MutationState(errorMessage = friendlyError(e, "Failed to load older purchases"))
            }
            _isLoadingOlderPurchases.value = false
        }
    }

    fun loadUnpaidSalesForCustomer(customerId: String, onDone: (Int) -> Unit = {}) {
        val tenantId = activeTenantId?.takeIf { it.isNotBlank() } ?: return
        if (customerId.isBlank()) return
        viewModelScope.launch {
            repo.fetchUnpaidSalesForCustomer(tenantId, customerId)
                .onSuccess { list ->
                    for (sale in list) {
                        olderSalesById[sale.id] = sale
                    }
                    emitMergedSales()
                    onDone(list.size)
                }
                .onFailure { e ->
                    _mutationState.value = MutationState(errorMessage = friendlyError(e, "Failed to fetch older unpaid bills"))
                    onDone(0)
                }
        }
    }

    fun loadUnpaidPurchasesForSupplier(supplierId: String, onDone: (Int) -> Unit = {}) {
        val tenantId = activeTenantId?.takeIf { it.isNotBlank() } ?: return
        if (supplierId.isBlank()) return
        viewModelScope.launch {
            repo.fetchUnpaidPurchasesForSupplier(tenantId, supplierId)
                .onSuccess { list ->
                    for (p in list) {
                        olderPurchasesById[p.id] = p
                    }
                    emitMergedPurchases()
                    onDone(list.size)
                }
                .onFailure { e ->
                    _mutationState.value = MutationState(errorMessage = friendlyError(e, "Failed to fetch older unpaid purchases"))
                    onDone(0)
                }
        }
    }

    private fun stopListening() {
        listeningJobs.forEach { it.cancel() }
        listeningJobs.clear()
        stopAuditLogsListening()
    }

    // -------------------------------------------------------------
    // DERIVED STATS
    // -------------------------------------------------------------
    val todaySalesTotal: StateFlow<Double> = _sales.map { list ->
        val startOfDay = getStartOfDay()
        list.filter { it.timestamp >= startOfDay }.sumOf { it.totalAmount }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0.0)

    val todayPaymentsTotal: StateFlow<Double> = _customerPayments.map { list ->
        val startOfDay = getStartOfDay()
        list.filter { it.timestamp >= startOfDay }.sumOf { it.amount }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0.0)

    val lowStockCount: StateFlow<Int> = combine(_products, _storeSettings) { prods, settings ->
        val threshold = settings.lowStockThreshold
        prods.count { it.totalStock in 1..threshold }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val outOfStockCount: StateFlow<Int> = _products.map { prods ->
        prods.count { it.totalStock <= 0 }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val nearExpiryCount: StateFlow<Int> = _batches.map { batches ->
        val now = System.currentTimeMillis()
        val thirtyDaysFromNow = now + (30L * 24 * 60 * 60 * 1000)
        batches.count { it.expiryDate in (now + 1)..thirtyDaysFromNow && it.quantity > 0 }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val expiredBatchesCount: StateFlow<Int> = _batches.map { batches ->
        val now = System.currentTimeMillis()
        batches.count { it.expiryDate in 1 until now && it.quantity > 0 }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val totalPendingDues: StateFlow<Double> = _customers.map { list ->
        list.sumOf { it.balance }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0.0)

    val totalSupplierPayables: StateFlow<Double> = _suppliers.map { list ->
        list.sumOf { it.balance }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0.0)

    private fun getStartOfDay(): Long {
        val calendar = Calendar.getInstance()
        calendar.set(Calendar.HOUR_OF_DAY, 0)
        calendar.set(Calendar.MINUTE, 0)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        return calendar.timeInMillis
    }

    private fun friendlyError(e: Throwable, fallback: String): String {
        val causeMsg = e.cause?.localizedMessage ?: e.localizedMessage
        return causeMsg?.takeIf { it.isNotBlank() && !it.startsWith("Firestore Error:") } ?: fallback
    }

    // -------------------------------------------------------------
    // MUTATIONS BACKED DIRECTLY BY FIRESTORE
    // -------------------------------------------------------------
    fun clearMutationState() {
        _mutationState.value = MutationState()
    }

    fun submitSale(
        customerId: String?,
        customerName: String,
        customerPhone: String = "",
        items: List<Map<String, Any>>,
        paymentMethod: String,
        amountPaid: Double,
        taxType: String = GstTaxType.INTRA_STATE.code,
        placeOfSupply: String = "",
        onSuccessDetails: ((saleId: String, customerId: String, invoiceNumber: String) -> Unit)? = null,
        onSuccess: (String) -> Unit
    ) {
        val tenantId = activeTenantId?.takeIf { it.isNotBlank() } ?: return
        if (_mutationState.value.isLoading) return
        _mutationState.value = MutationState(isLoading = true)

        // RAM-first matching avoids scanning the full customers collection in Firestore.
        val resolvedCustomerId = if (customerId.isNullOrBlank()) {
            DuesEngine.findMatchingCustomer(
                customers = _customers.value,
                customerName = customerName,
                customerPhone = customerPhone
            )?.id
        } else {
            customerId
        }

        viewModelScope.launch {
            val result = repo.createSale(
                tenantId = tenantId,
                customerId = resolvedCustomerId,
                customerName = customerName,
                customerPhone = customerPhone,
                items = items,
                paymentMethod = paymentMethod,
                amountPaid = amountPaid,
                taxType = taxType,
                placeOfSupply = placeOfSupply
            )
            result.onSuccess { data ->
                val saleId = data["saleId"] as? String ?: ""
                val resolvedCustomerId = data["customerId"] as? String ?: ""
                val invoiceNumber = data["invoiceNumber"] as? String ?: "INV"
                _mutationState.value = MutationState(
                    isLoading = false,
                    successMessage = "Sale completed successfully!",
                    lastSaleInvoice = invoiceNumber
                )
                onSuccessDetails?.invoke(saleId, resolvedCustomerId, invoiceNumber)
                onSuccess(invoiceNumber)
            }.onFailure { e ->
                _mutationState.value = MutationState(
                    isLoading = false,
                    errorMessage = friendlyError(e, "Failed to save sale bill")
                )
            }
        }
    }

    fun submitSalesReturn(
        saleId: String,
        items: List<Map<String, Any>>,
        reason: String,
        onSuccess: () -> Unit
    ) {
        val tenantId = activeTenantId?.takeIf { it.isNotBlank() } ?: return
        if (_mutationState.value.isLoading) return
        _mutationState.value = MutationState(isLoading = true)

        viewModelScope.launch {
            val result = repo.createSalesReturn(tenantId, saleId, items, reason)
            result.onSuccess {
                _mutationState.value = MutationState(isLoading = false, successMessage = "Return processed successfully!")
                onSuccess()
            }.onFailure { e ->
                _mutationState.value = MutationState(
                    isLoading = false,
                    errorMessage = friendlyError(e, "Failed to process sales return")
                )
            }
        }
    }

    fun submitPurchase(
        supplierId: String?,
        supplierName: String,
        invoiceNumber: String,
        purchaseDate: Long,
        items: List<Map<String, Any>>,
        amountPaid: Double,
        paymentMethod: String,
        taxType: String = GstTaxType.INTRA_STATE.code,
        placeOfSupply: String = "",
        onSuccess: (String) -> Unit
    ) {
        val tenantId = activeTenantId?.takeIf { it.isNotBlank() } ?: return
        if (_mutationState.value.isLoading) return
        _mutationState.value = MutationState(isLoading = true)

        viewModelScope.launch {
            val result = repo.createPurchase(
                tenantId = tenantId,
                supplierId = supplierId,
                supplierName = supplierName,
                invoiceNumber = invoiceNumber,
                purchaseDate = purchaseDate,
                items = items,
                amountPaid = amountPaid,
                paymentMethod = paymentMethod,
                taxType = taxType,
                placeOfSupply = placeOfSupply
            )
            result.onSuccess { data ->
                val purchaseId = data["purchaseId"] as? String ?: ""
                _mutationState.value = MutationState(
                    isLoading = false,
                    successMessage = "Purchase recorded successfully!",
                    lastPurchaseInvoice = invoiceNumber
                )
                onSuccess(purchaseId)
            }.onFailure { e ->
                _mutationState.value = MutationState(
                    isLoading = false,
                    errorMessage = friendlyError(e, "Failed to record purchase")
                )
            }
        }
    }

    fun submitPurchaseReturn(
        purchaseId: String,
        supplierId: String?,
        items: List<Map<String, Any>>,
        reason: String,
        onSuccess: () -> Unit
    ) {
        val tenantId = activeTenantId?.takeIf { it.isNotBlank() } ?: return
        if (_mutationState.value.isLoading) return
        _mutationState.value = MutationState(isLoading = true)

        viewModelScope.launch {
            val result = repo.createPurchaseReturn(tenantId, purchaseId, supplierId, items, reason)
            result.onSuccess {
                _mutationState.value = MutationState(isLoading = false, successMessage = "Purchase return processed!")
                onSuccess()
            }.onFailure { e ->
                _mutationState.value = MutationState(
                    isLoading = false,
                    errorMessage = friendlyError(e, "Failed to process purchase return")
                )
            }
        }
    }

    fun submitCustomerPayment(
        customerId: String,
        customerName: String,
        amount: Double,
        paymentMethod: String,
        reference: String,
        saleId: String? = null,
        customerPhone: String = "",
        onSuccess: () -> Unit
    ) {
        val tenantId = activeTenantId?.takeIf { it.isNotBlank() } ?: return
        if (_mutationState.value.isLoading || amount <= 0.0) return
        _mutationState.value = MutationState(isLoading = true)

        viewModelScope.launch {
            val result = repo.recordCustomerPayment(
                tenantId = tenantId,
                customerId = customerId,
                customerName = customerName,
                amount = amount,
                paymentMethod = paymentMethod,
                reference = reference,
                saleId = saleId,
                customerPhone = customerPhone
            )
            result.onSuccess {
                _mutationState.value = MutationState(isLoading = false, successMessage = "Payment recorded successfully!")
                onSuccess()
            }.onFailure { e ->
                _mutationState.value = MutationState(
                    isLoading = false,
                    errorMessage = friendlyError(e, "Failed to record customer payment")
                )
            }
        }
    }

    fun submitSupplierPayment(
        supplierId: String,
        supplierName: String,
        purchaseId: String?,
        amount: Double,
        paymentMethod: String,
        reference: String,
        onSuccess: () -> Unit
    ) {
        val tenantId = activeTenantId?.takeIf { it.isNotBlank() } ?: return
        if (_mutationState.value.isLoading || amount <= 0.0) return
        _mutationState.value = MutationState(isLoading = true)

        viewModelScope.launch {
            val result = repo.recordSupplierPayment(tenantId, supplierId, supplierName, purchaseId, amount, paymentMethod, reference)
            result.onSuccess {
                _mutationState.value = MutationState(isLoading = false, successMessage = "Supplier payment recorded!")
                onSuccess()
            }.onFailure { e ->
                _mutationState.value = MutationState(
                    isLoading = false,
                    errorMessage = friendlyError(e, "Failed to record supplier payment")
                )
            }
        }
    }

    fun submitCreateProduct(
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
        taxRate: Double,
        onSuccess: () -> Unit
    ) {
        val tenantId = activeTenantId?.takeIf { it.isNotBlank() } ?: return
        if (_mutationState.value.isLoading) return
        _mutationState.value = MutationState(isLoading = true)

        viewModelScope.launch {
            val result = repo.createProduct(
                tenantId = tenantId,
                name = name,
                code = code,
                hsnCode = hsnCode,
                genericName = genericName,
                category = category,
                manufacturer = manufacturer,
                unit = unit,
                purchasePrice = purchasePrice,
                sellingPrice = sellingPrice,
                reorderLevel = reorderLevel,
                taxRate = taxRate
            )
            result.onSuccess {
                _mutationState.value = MutationState(isLoading = false, successMessage = "Product added successfully!")
                onSuccess()
            }.onFailure { e ->
                _mutationState.value = MutationState(
                    isLoading = false,
                    errorMessage = friendlyError(e, "Failed to add product")
                )
            }
        }
    }

    fun submitCreateProductReturning(
        name: String,
        code: String,
        hsnCode: String = "3004",
        genericName: String,
        category: String,
        manufacturer: String,
        unit: String,
        purchasePrice: Double,
        sellingPrice: Double,
        reorderLevel: Int = 10,
        taxRate: Double = 12.0,
        onSuccess: (Product) -> Unit
    ) {
        val tenantId = activeTenantId?.takeIf { it.isNotBlank() } ?: return
        if (_mutationState.value.isLoading) return
        _mutationState.value = MutationState(isLoading = true)

        viewModelScope.launch {
            val cleanCode = code.trim().ifBlank { "MED-${System.currentTimeMillis().toString().takeLast(4)}" }
            val result = repo.createProduct(
                tenantId = tenantId,
                name = name,
                code = cleanCode,
                hsnCode = hsnCode,
                genericName = genericName,
                category = category,
                manufacturer = manufacturer,
                unit = unit,
                purchasePrice = purchasePrice,
                sellingPrice = sellingPrice,
                reorderLevel = reorderLevel,
                taxRate = taxRate
            )
            result.onSuccess { newId ->
                val created = Product(
                    id = newId,
                    name = name.trim(),
                    code = cleanCode,
                    hsnCode = hsnCode.ifBlank { "3004" },
                    genericName = genericName.trim(),
                    category = category.trim().ifBlank { "Tablets" },
                    manufacturer = manufacturer.trim(),
                    unit = unit.trim().ifBlank { "Strip of 10" },
                    purchasePrice = purchasePrice.coerceAtLeast(0.0),
                    sellingPrice = sellingPrice.coerceAtLeast(0.0),
                    reorderLevel = reorderLevel,
                    taxRate = taxRate,
                    totalStock = 0
                )
                _mutationState.value = MutationState(isLoading = false, successMessage = "Added ${created.name} from dictionary!")
                onSuccess(created)
            }.onFailure { e ->
                _mutationState.value = MutationState(
                    isLoading = false,
                    errorMessage = friendlyError(e, "Failed to add product")
                )
            }
        }
    }

    fun submitQuickStockFromDictionary(
        name: String,
        code: String,
        hsnCode: String,
        genericName: String,
        category: String,
        manufacturer: String,
        unit: String,
        batchNumber: String,
        expiryDate: Long,
        purchasePrice: Double,
        sellingPrice: Double,
        quantity: Int,
        taxRate: Double,
        onSuccess: (Product, Batch) -> Unit
    ) {
        val tenantId = activeTenantId?.takeIf { it.isNotBlank() } ?: return
        if (_mutationState.value.isLoading) return
        _mutationState.value = MutationState(isLoading = true)

        viewModelScope.launch {
            val cleanCode = code.trim().ifBlank { "MED-${System.currentTimeMillis().toString().takeLast(4)}" }
            val prodRes = repo.createProduct(
                tenantId = tenantId,
                name = name,
                code = cleanCode,
                hsnCode = hsnCode,
                genericName = genericName,
                category = category,
                manufacturer = manufacturer,
                unit = unit,
                purchasePrice = purchasePrice,
                sellingPrice = sellingPrice,
                reorderLevel = 10,
                taxRate = taxRate
            )
            prodRes.onSuccess { prodId ->
                val batchRes = repo.createBatch(
                    tenantId = tenantId,
                    productId = prodId,
                    batchNumber = batchNumber,
                    expiryDate = expiryDate,
                    purchasePrice = purchasePrice,
                    sellingPrice = sellingPrice,
                    quantity = quantity
                )
                batchRes.onSuccess { batchId ->
                    val createdProduct = Product(
                        id = prodId,
                        name = name.trim(),
                        code = cleanCode,
                        hsnCode = hsnCode.ifBlank { "3004" },
                        genericName = genericName.trim(),
                        category = category.trim().ifBlank { "Tablets" },
                        manufacturer = manufacturer.trim(),
                        unit = unit.trim().ifBlank { "Strip of 10" },
                        purchasePrice = purchasePrice.coerceAtLeast(0.0),
                        sellingPrice = sellingPrice.coerceAtLeast(0.0),
                        reorderLevel = 10,
                        taxRate = taxRate,
                        totalStock = quantity
                    )
                    val createdBatch = Batch(
                        id = batchId,
                        productId = prodId,
                        batchNumber = batchNumber.trim(),
                        expiryDate = expiryDate,
                        purchasePrice = purchasePrice.coerceAtLeast(0.0),
                        sellingPrice = sellingPrice.coerceAtLeast(0.0),
                        quantity = quantity
                    )
                    _mutationState.value = MutationState(isLoading = false, successMessage = "Added ${createdProduct.name} ($quantity in stock)")
                    onSuccess(createdProduct, createdBatch)
                }.onFailure { e ->
                    _mutationState.value = MutationState(
                        isLoading = false,
                        errorMessage = friendlyError(e, "Medicine added, but failed to add opening batch")
                    )
                }
            }.onFailure { e ->
                _mutationState.value = MutationState(
                    isLoading = false,
                    errorMessage = friendlyError(e, "Failed to add medicine")
                )
            }
        }
    }

    fun submitUpdateProduct(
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
        taxRate: Double,
        onSuccess: () -> Unit
    ) {
        val tenantId = activeTenantId?.takeIf { it.isNotBlank() } ?: return
        if (_mutationState.value.isLoading) return
        _mutationState.value = MutationState(isLoading = true)

        viewModelScope.launch {
            val result = repo.updateProduct(
                tenantId = tenantId,
                productId = productId,
                name = name,
                code = code,
                hsnCode = hsnCode,
                genericName = genericName,
                category = category,
                manufacturer = manufacturer,
                unit = unit,
                purchasePrice = purchasePrice,
                sellingPrice = sellingPrice,
                reorderLevel = reorderLevel,
                taxRate = taxRate
            )
            result.onSuccess {
                _mutationState.value = MutationState(isLoading = false, successMessage = "Product updated successfully!")
                onSuccess()
            }.onFailure { e ->
                _mutationState.value = MutationState(
                    isLoading = false,
                    errorMessage = friendlyError(e, "Failed to update product")
                )
            }
        }
    }

    fun submitCreateBatch(
        productId: String,
        batchNumber: String,
        expiryDate: Long,
        purchasePrice: Double,
        sellingPrice: Double,
        quantity: Int,
        mfgDate: Long = 0L,
        onSuccess: () -> Unit
    ) {
        val tenantId = activeTenantId?.takeIf { it.isNotBlank() } ?: return
        if (_mutationState.value.isLoading) return
        _mutationState.value = MutationState(isLoading = true)

        viewModelScope.launch {
            val result = repo.createBatch(
                tenantId = tenantId,
                productId = productId,
                batchNumber = batchNumber,
                expiryDate = expiryDate,
                purchasePrice = purchasePrice,
                sellingPrice = sellingPrice,
                quantity = quantity,
                mfgDate = mfgDate
            )
            result.onSuccess {
                _mutationState.value = MutationState(isLoading = false, successMessage = "Batch added successfully!")
                onSuccess()
            }.onFailure { e ->
                _mutationState.value = MutationState(
                    isLoading = false,
                    errorMessage = friendlyError(e, "Failed to add batch")
                )
            }
        }
    }

    fun submitStockAdjustment(
        productId: String,
        batchId: String,
        quantityChange: Int,
        reason: String,
        onSuccess: () -> Unit
    ) {
        val tenantId = activeTenantId?.takeIf { it.isNotBlank() } ?: return
        if (_mutationState.value.isLoading) return
        _mutationState.value = MutationState(isLoading = true)

        viewModelScope.launch {
            val result = repo.stockAdjustment(tenantId, productId, batchId, quantityChange, reason)
            result.onSuccess {
                _mutationState.value = MutationState(isLoading = false, successMessage = "Stock adjusted successfully!")
                onSuccess()
            }.onFailure { e ->
                _mutationState.value = MutationState(
                    isLoading = false,
                    errorMessage = friendlyError(e, "Failed to adjust stock")
                )
            }
        }
    }

    fun submitAddCustomer(
        name: String,
        phone: String,
        email: String,
        address: String,
        contactPerson: String = "",
        gstin: String = "",
        drugLicenseNumber: String = "",
        placeOfSupply: String = "",
        onSuccess: () -> Unit
    ) {
        val tenantId = activeTenantId?.takeIf { it.isNotBlank() } ?: return
        if (_mutationState.value.isLoading) return
        _mutationState.value = MutationState(isLoading = true)

        viewModelScope.launch {
            val result = repo.addCustomer(
                tenantId = tenantId,
                name = name,
                phone = phone,
                email = email,
                address = address,
                contactPerson = contactPerson,
                gstin = gstin,
                drugLicenseNumber = drugLicenseNumber,
                placeOfSupply = placeOfSupply
            )
            result.onSuccess {
                _mutationState.value = MutationState(isLoading = false, successMessage = "Customer added successfully!")
                onSuccess()
            }.onFailure { e ->
                _mutationState.value = MutationState(
                    isLoading = false,
                    errorMessage = friendlyError(e, "Failed to add customer")
                )
            }
        }
    }

    fun submitUpdateCustomer(
        customerId: String,
        name: String,
        phone: String,
        email: String,
        address: String,
        contactPerson: String = "",
        gstin: String = "",
        drugLicenseNumber: String = "",
        placeOfSupply: String = "",
        onSuccess: () -> Unit
    ) {
        val tenantId = activeTenantId?.takeIf { it.isNotBlank() } ?: return
        if (_mutationState.value.isLoading) return
        _mutationState.value = MutationState(isLoading = true)

        viewModelScope.launch {
            val result = repo.updateCustomer(
                tenantId = tenantId,
                customerId = customerId,
                name = name,
                phone = phone,
                email = email,
                address = address,
                contactPerson = contactPerson,
                gstin = gstin,
                drugLicenseNumber = drugLicenseNumber,
                placeOfSupply = placeOfSupply
            )
            result.onSuccess {
                _mutationState.value = MutationState(isLoading = false, successMessage = "Customer updated successfully!")
                onSuccess()
            }.onFailure { e ->
                _mutationState.value = MutationState(
                    isLoading = false,
                    errorMessage = friendlyError(e, "Failed to update customer")
                )
            }
        }
    }

    fun submitAddSupplier(
        name: String,
        phone: String,
        email: String,
        address: String,
        gstin: String,
        contactPerson: String = "",
        drugLicenseNumber: String = "",
        placeOfSupply: String = "",
        onSuccess: () -> Unit
    ) {
        val tenantId = activeTenantId?.takeIf { it.isNotBlank() } ?: return
        if (_mutationState.value.isLoading) return
        _mutationState.value = MutationState(isLoading = true)

        viewModelScope.launch {
            val result = repo.addSupplier(
                tenantId = tenantId,
                name = name,
                phone = phone,
                email = email,
                address = address,
                gstin = gstin,
                contactPerson = contactPerson,
                drugLicenseNumber = drugLicenseNumber,
                placeOfSupply = placeOfSupply
            )
            result.onSuccess {
                _mutationState.value = MutationState(isLoading = false, successMessage = "Supplier added successfully!")
                onSuccess()
            }.onFailure { e ->
                _mutationState.value = MutationState(
                    isLoading = false,
                    errorMessage = friendlyError(e, "Failed to add supplier")
                )
            }
        }
    }

    fun submitUpdateSupplier(
        supplierId: String,
        name: String,
        phone: String,
        email: String,
        address: String,
        gstin: String,
        contactPerson: String = "",
        drugLicenseNumber: String = "",
        placeOfSupply: String = "",
        onSuccess: () -> Unit
    ) {
        val tenantId = activeTenantId?.takeIf { it.isNotBlank() } ?: return
        if (_mutationState.value.isLoading) return
        _mutationState.value = MutationState(isLoading = true)

        viewModelScope.launch {
            val result = repo.updateSupplier(
                tenantId = tenantId,
                supplierId = supplierId,
                name = name,
                phone = phone,
                email = email,
                address = address,
                gstin = gstin,
                contactPerson = contactPerson,
                drugLicenseNumber = drugLicenseNumber,
                placeOfSupply = placeOfSupply
            )
            result.onSuccess {
                _mutationState.value = MutationState(isLoading = false, successMessage = "Supplier updated successfully!")
                onSuccess()
            }.onFailure { e ->
                _mutationState.value = MutationState(
                    isLoading = false,
                    errorMessage = friendlyError(e, "Failed to update supplier")
                )
            }
        }
    }

    fun submitAddEmployee(email: String, name: String, role: String, onSuccess: () -> Unit) {
        val tenantId = activeTenantId?.takeIf { it.isNotBlank() } ?: return
        if (_mutationState.value.isLoading) return
        _mutationState.value = MutationState(isLoading = true)

        viewModelScope.launch {
            val result = repo.addEmployee(tenantId, email, name, role)
            result.onSuccess {
                _mutationState.value = MutationState(isLoading = false, successMessage = "Staff member added successfully!")
                onSuccess()
            }.onFailure { e ->
                _mutationState.value = MutationState(
                    isLoading = false,
                    errorMessage = friendlyError(e, "Failed to add staff member")
                )
            }
        }
    }

    fun submitChangeUserRole(targetUid: String, newRole: String, onSuccess: () -> Unit) {
        val tenantId = activeTenantId?.takeIf { it.isNotBlank() } ?: return
        if (_mutationState.value.isLoading) return
        _mutationState.value = MutationState(isLoading = true)

        viewModelScope.launch {
            val result = repo.changeUserRole(tenantId, targetUid, newRole)
            result.onSuccess {
                _mutationState.value = MutationState(isLoading = false, successMessage = "Role updated successfully!")
                onSuccess()
            }.onFailure { e ->
                _mutationState.value = MutationState(
                    isLoading = false,
                    errorMessage = friendlyError(e, "Failed to update role")
                )
            }
        }
    }

    fun submitDeactivateEmployee(targetUid: String, onSuccess: () -> Unit) {
        val tenantId = activeTenantId?.takeIf { it.isNotBlank() } ?: return
        if (_mutationState.value.isLoading) return
        _mutationState.value = MutationState(isLoading = true)

        viewModelScope.launch {
            val result = repo.deactivateEmployee(tenantId, targetUid)
            result.onSuccess {
                _mutationState.value = MutationState(isLoading = false, successMessage = "Staff member paused")
                onSuccess()
            }.onFailure { e ->
                _mutationState.value = MutationState(
                    isLoading = false,
                    errorMessage = friendlyError(e, "Failed to pause staff member")
                )
            }
        }
    }

    fun submitActivateEmployee(targetUid: String, onSuccess: () -> Unit) {
        val tenantId = activeTenantId?.takeIf { it.isNotBlank() } ?: return
        if (_mutationState.value.isLoading) return
        _mutationState.value = MutationState(isLoading = true)

        viewModelScope.launch {
            val result = repo.activateEmployee(tenantId, targetUid)
            result.onSuccess {
                _mutationState.value = MutationState(isLoading = false, successMessage = "Staff member activated")
                onSuccess()
            }.onFailure { e ->
                _mutationState.value = MutationState(
                    isLoading = false,
                    errorMessage = friendlyError(e, "Failed to activate staff member")
                )
            }
        }
    }

    fun submitRevokeEmployee(targetUid: String, onSuccess: () -> Unit) {
        val tenantId = activeTenantId?.takeIf { it.isNotBlank() } ?: return
        if (_mutationState.value.isLoading) return
        _mutationState.value = MutationState(isLoading = true)

        viewModelScope.launch {
            val result = repo.revokeEmployee(tenantId, targetUid)
            result.onSuccess {
                _mutationState.value = MutationState(isLoading = false, successMessage = "Staff access revoked")
                onSuccess()
            }.onFailure { e ->
                _mutationState.value = MutationState(
                    isLoading = false,
                    errorMessage = friendlyError(e, "Failed to revoke staff access")
                )
            }
        }
    }

    fun submitUpdateStoreSettings(settings: StoreSettings, onSuccess: () -> Unit) {
        val tenantId = activeTenantId?.takeIf { it.isNotBlank() } ?: return
        if (_mutationState.value.isLoading) return
        _mutationState.value = MutationState(isLoading = true)

        viewModelScope.launch {
            val result = repo.updateStoreSettings(tenantId, settings)
            result.onSuccess {
                _mutationState.value = MutationState(isLoading = false, successMessage = "Settings saved successfully!")
                onSuccess()
            }.onFailure { e ->
                _mutationState.value = MutationState(
                    isLoading = false,
                    errorMessage = friendlyError(e, "Failed to save store settings")
                )
            }
        }
    }

    fun exportLedgers(
        scope: ExportScope,
        statusFilter: ExportStatusFilter,
        formatChoice: ExportFormatChoice,
        targetId: String? = null,
        targetName: String? = null,
        onComplete: (Result<List<ExportFileRecord>>) -> Unit
    ) {
        val ctx = appContext
        if (ctx == null) {
            onComplete(Result.failure(IllegalStateException("Storage context unavailable")))
            return
        }
        if (_isExporting.value) return
        _isExporting.value = true

        viewModelScope.launch {
            val snapshot = LedgerExportManager.buildExportSnapshot(
                scope = scope,
                statusFilter = statusFilter,
                customers = _customers.value,
                customerPayments = _customerPayments.value,
                suppliers = _suppliers.value,
                supplierPayments = _supplierPayments.value,
                sales = _sales.value,
                purchases = _purchases.value,
                products = _products.value,
                defaultTaxRate = _storeSettings.value.taxRate,
                targetId = targetId,
                targetName = targetName
            )
            val result = LedgerExportManager.exportSnapshot(
                context = ctx,
                snapshot = snapshot,
                formatChoice = formatChoice,
                storeSettings = _storeSettings.value
            )
            if (result.isSuccess) {
                _exportArchive.value = LedgerExportManager.loadArchive(ctx)
            }
            _isExporting.value = false
            onComplete(result)
        }
    }

    fun deleteExportRecord(record: ExportFileRecord, onDone: () -> Unit = {}) {
        val ctx = appContext ?: return
        viewModelScope.launch {
            _exportArchive.value = LedgerExportManager.deleteExportRecord(ctx, record)
            onDone()
        }
    }

    override fun onCleared() {
        super.onCleared()
        stopListening()
    }
}
