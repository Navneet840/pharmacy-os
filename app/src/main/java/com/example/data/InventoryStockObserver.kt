package com.example.data

import android.content.Context
import android.util.Log
import com.example.R
import com.example.domain.models.Product
import com.example.domain.models.StockAlertItem
import com.example.domain.models.StockAlertLevel
import com.example.util.NotificationHelper
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class InventoryStockObserver(
    private val context: Context,
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance(
        context.applicationContext.getString(R.string.firestore_database_id)
    )
) {
    private val TAG = "InventoryStockObserver"

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var firestoreListener: ListenerRegistration? = null

    // Previous stock cache to detect downward transitions
    private val previousStockLevels = mutableMapOf<String, Int>()
    // Tracks stock count for which a notification was already sent to avoid redundant notifications
    private val lastNotifiedStockLevels = mutableMapOf<String, Int>()

    // Exposed StateFlows for Compose UI
    private val _activeAlerts = MutableStateFlow<List<StockAlertItem>>(emptyList())
    val activeAlerts: StateFlow<List<StockAlertItem>> = _activeAlerts.asStateFlow()

    private val _latestWarningBanner = MutableStateFlow<StockAlertItem?>(null)
    val latestWarningBanner: StateFlow<StockAlertItem?> = _latestWarningBanner.asStateFlow()

    private var activeTenantId: String? = null
    private var defaultLowStockThreshold: Int = 10

    fun updateThreshold(threshold: Int) {
        defaultLowStockThreshold = threshold
    }

    /**
     * Starts monitoring inventory levels for the given tenant in Firestore.
     */
    fun startObserving(tenantId: String, lowStockThreshold: Int = 10) {
        val uid = Firebase.auth.currentUser?.uid
        if (uid.isNullOrBlank() || tenantId.isBlank()) {
            stopObserving()
            return
        }
        if (activeTenantId == tenantId && firestoreListener != null) return
        stopObserving()

        activeTenantId = tenantId
        defaultLowStockThreshold = lowStockThreshold

        Log.d(TAG, "Starting Firestore background inventory monitor for tenant: $tenantId")

        val productsQuery = db.collection("tenants").document(tenantId)
            .collection("products")
            .whereEqualTo("ownerUid", uid)
        firestoreListener = productsQuery
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.LIST, "tenants/$tenantId/products")
                    return@addSnapshotListener
                }

                if (snapshot != null) {
                    val products = snapshot.mapDocsSafe { it.toProductSafe() }
                    scope.launch {
                        processInventoryUpdate(products)
                    }
                }
            }
    }

    /**
     * Stop observing Firestore.
     */
    fun stopObserving() {
        firestoreListener?.remove()
        firestoreListener = null
        activeTenantId = null
    }

    /**
     * Evaluates products from Firestore, detects stock falling below threshold,
     * triggers system local notification, and updates in-app UI warnings.
     */
    suspend fun processInventoryUpdate(products: List<Product>) {
        val currentAlerts = mutableListOf<StockAlertItem>()
        var newWarningToDisplay: StockAlertItem? = null

        for (product in products) {
            val effectiveThreshold = if (product.reorderLevel > 0) product.reorderLevel else defaultLowStockThreshold
            val currentStock = product.totalStock
            val prevStock = previousStockLevels[product.id]

            // Update cache
            previousStockLevels[product.id] = currentStock

            // Check if item is below or at safe threshold
            if (currentStock <= effectiveThreshold) {
                val alertLevel = if (currentStock <= 0) StockAlertLevel.CRITICAL else StockAlertLevel.WARNING
                val alertItem = StockAlertItem(
                    productId = product.id,
                    productName = product.name,
                    productCode = product.code,
                    currentStock = currentStock,
                    threshold = effectiveThreshold,
                    previousStock = prevStock,
                    alertLevel = alertLevel,
                    timestamp = System.currentTimeMillis()
                )
                currentAlerts.add(alertItem)

                // Trigger notification if:
                // 1) First time seeing this item below threshold, or
                // 2) Stock has dropped further since the last notification
                val lastNotified = lastNotifiedStockLevels[product.id]
                val shouldNotify = lastNotified == null || currentStock < lastNotified

                if (shouldNotify) {
                    lastNotifiedStockLevels[product.id] = currentStock
                    newWarningToDisplay = alertItem

                    // Trigger local notification
                    withContext(Dispatchers.Main) {
                        NotificationHelper.sendLowStockNotification(context, alertItem)
                    }
                }
            } else {
                // Stock is replenished above threshold; reset notification latch
                lastNotifiedStockLevels.remove(product.id)
            }
        }

        _activeAlerts.value = currentAlerts

        // If a new warning was triggered, display in banner
        if (newWarningToDisplay != null) {
            _latestWarningBanner.value = newWarningToDisplay
        } else if (currentAlerts.isEmpty()) {
            _latestWarningBanner.value = null
        }
    }

    /**
     * Dismiss the current in-app warning banner.
     */
    fun dismissWarningBanner() {
        _latestWarningBanner.value = null
    }

    /**
     * Simulates or tests a low stock condition for immediate UI and Notification verification.
     */
    fun triggerSimulatedAlert(
        productName: String = "Augmentin 625 Duo",
        currentStock: Int = 3,
        threshold: Int = 10
    ) {
        val alert = StockAlertItem(
            productId = "simulated-test-${System.currentTimeMillis()}",
            productName = productName,
            productCode = "TEST-SKU-1",
            currentStock = currentStock,
            threshold = threshold,
            alertLevel = if (currentStock <= 0) StockAlertLevel.CRITICAL else StockAlertLevel.WARNING,
            timestamp = System.currentTimeMillis()
        )

        _latestWarningBanner.value = alert
        val updated = _activeAlerts.value.toMutableList()
        updated.add(0, alert)
        _activeAlerts.value = updated

        // Send local notification
        NotificationHelper.sendLowStockNotification(context, alert)
    }
}
