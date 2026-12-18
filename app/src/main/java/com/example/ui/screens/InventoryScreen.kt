package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.FirebaseRepository
import com.example.data.OperationType
import com.example.data.handleFirestoreError
import com.example.data.mapDocsSafe
import com.example.data.toBatchSafe
import com.example.data.toProductSafe
import com.example.domain.models.Batch
import com.example.domain.models.Product
import com.example.domain.models.StockAlertItem
import com.example.domain.models.StockAlertLevel
import com.example.domain.models.StoreSettings
import com.example.ui.components.MedicineDictionaryPopup
import com.example.ui.components.MinimalActionRow
import com.example.ui.components.MinimalBottomSheet
import com.example.ui.components.MinimalSnackbarHost
import com.example.ui.components.PharmacyBadgePill
import com.example.ui.components.PharmacyCard
import com.example.ui.components.PharmacyEmptyStateCard
import com.example.ui.components.PharmacyWellCard
import com.example.ui.components.StockAlertCenterDialog
import com.example.ui.components.pharmacyTextFieldColors
import com.example.ui.theme.*
import com.example.util.DictionaryMedicine
import com.example.util.FeedbackEngine
import com.example.util.GstTaxEngine
import com.example.util.InvoiceDocumentManager
import com.example.util.MedicineDictionary
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.abs

enum class StockFilterStatus(val label: String) {
    ALL("All"),
    IN_STOCK("In Stock"),
    LOW_STOCK("Low Stock"),
    OUT_OF_STOCK("Out"),
    EXPIRING_SOON("Expiring")
}

enum class InventorySortOrder(val label: String) {
    NAME_ASC("Name (A–Z)"),
    STOCK_LOW_FIRST("Stock: Low to High"),
    STOCK_HIGH_FIRST("Stock: High to Low"),
    PRICE_LOW_FIRST("Price: Low to High"),
    PRICE_HIGH_FIRST("Price: High to Low")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InventoryScreen(
    tenantId: String = "demo-tenant",
    products: List<Product> = emptyList(),
    batches: List<Batch> = emptyList(),
    storeSettings: StoreSettings = StoreSettings(),
    activeAlerts: List<StockAlertItem> = emptyList(),
    onTriggerTestAlert: (() -> Unit)? = null,
    onNavigateBack: (() -> Unit)? = null,
    onAddProduct: ((name: String, code: String, hsnCode: String, genericName: String, category: String, manufacturer: String, unit: String, purchasePrice: Double, sellingPrice: Double, reorderLevel: Int, taxRate: Double, onSuccess: () -> Unit) -> Unit)? = null,
    onUpdateProduct: ((productId: String, name: String, code: String, hsnCode: String, genericName: String, category: String, manufacturer: String, unit: String, purchasePrice: Double, sellingPrice: Double, reorderLevel: Int, taxRate: Double, onSuccess: () -> Unit) -> Unit)? = null,
    onAddBatch: ((productId: String, batchNumber: String, expiryDate: Long, purchasePrice: Double, sellingPrice: Double, quantity: Int, mfgDate: Long, onSuccess: () -> Unit) -> Unit)? = null,
    onStockAdjustment: ((productId: String, batchId: String, quantityChange: Int, reason: String, onSuccess: () -> Unit) -> Unit)? = null
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var showStockAlertCenter by remember { mutableStateOf(false) }

    var firestoreProducts by remember { mutableStateOf<List<Product>>(emptyList()) }
    var firestoreBatches by remember { mutableStateOf<List<Batch>>(emptyList()) }

    val activeProducts = if (onAddProduct != null) products else firestoreProducts
    val activeBatches = if (onAddBatch != null) batches else firestoreBatches
    val canLoadSampleData = remember {
        Firebase.auth.currentUser?.email.orEmpty()
            .equals(FirebaseRepository.PRIMARY_TEST_OWNER_EMAIL, ignoreCase = true)
    }

    DisposableEffect(tenantId, onAddProduct) {
        val uid = Firebase.auth.currentUser?.uid
        if (onAddProduct != null || tenantId.isBlank() || uid.isNullOrBlank()) {
            onDispose { }
        } else {
            val db = FirebaseFirestore.getInstance(context.applicationContext.getString(R.string.firestore_database_id))
            val productsListener = db.collection("tenants").document(tenantId)
                .collection("products")
                .whereEqualTo("ownerUid", uid)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        handleFirestoreError(error, OperationType.LIST, "tenants/$tenantId/products")
                    } else if (snapshot != null) {
                        firestoreProducts = snapshot.mapDocsSafe { it.toProductSafe() }
                            .sortedBy { it.name.lowercase() }
                    }
                }

            val batchesListener = db.collection("tenants").document(tenantId)
                .collection("batches")
                .whereEqualTo("ownerUid", uid)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        handleFirestoreError(error, OperationType.LIST, "tenants/$tenantId/batches")
                    } else if (snapshot != null) {
                        firestoreBatches = snapshot.mapDocsSafe { it.toBatchSafe() }
                    }
                }

            onDispose {
                productsListener.remove()
                batchesListener.remove()
            }
        }
    }

    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }
    var selectedStatusFilter by remember { mutableStateOf(StockFilterStatus.ALL) }
    var selectedSortOrder by remember { mutableStateOf(InventorySortOrder.NAME_ASC) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showCategoryMenu by remember { mutableStateOf(false) }

    val dictionaryEntries = remember(context) { MedicineDictionary.ensureLoaded(context) }

    var showAddMedicineDialog by remember { mutableStateOf(false) }
    var prefillDictionaryEntry by remember { mutableStateOf<DictionaryMedicine?>(null) }
    var showEditMedicineDialogForProduct by remember { mutableStateOf<Product?>(null) }
    var showAddBatchDialogForProduct by remember { mutableStateOf<Product?>(null) }
    var showStockAdjustmentDialog by remember { mutableStateOf<Pair<Product, Batch?>?>(null) }
    var selectedMedicineDetails by remember { mutableStateOf<Product?>(null) }

    val now = remember { System.currentTimeMillis() }
    val sixtyDaysMillis = 60L * 24 * 60 * 60 * 1000

    val dynamicCategories = remember(activeProducts) {
        val set = sortedSetOf("All")
        activeProducts.forEach {
            if (it.category.isNotBlank()) set.add(it.category.trim())
        }
        set.toList()
    }

    val filteredProducts = remember(
        activeProducts,
        activeBatches,
        searchQuery,
        selectedCategory,
        selectedStatusFilter,
        selectedSortOrder,
        storeSettings.lowStockThreshold
    ) {
        val query = searchQuery.trim().lowercase()

        var result = activeProducts.filter { product ->
            val threshold = if (product.reorderLevel > 0) product.reorderLevel else storeSettings.lowStockThreshold

            val matchesCategory = selectedCategory == "All" ||
                product.category.equals(selectedCategory, ignoreCase = true)

            val matchesStatus = when (selectedStatusFilter) {
                StockFilterStatus.ALL -> true
                StockFilterStatus.IN_STOCK -> product.totalStock > threshold
                StockFilterStatus.LOW_STOCK -> product.totalStock in 1..threshold
                StockFilterStatus.OUT_OF_STOCK -> product.totalStock <= 0
                StockFilterStatus.EXPIRING_SOON -> {
                    val nearExpiryProductIds = activeBatches.filter {
                        it.expiryDate in 1..(now + sixtyDaysMillis) && it.quantity > 0
                    }.map { it.productId }.toSet()
                    nearExpiryProductIds.contains(product.id)
                }
            }

            matchesCategory && matchesStatus
        }

        if (query.isNotEmpty()) {
            result = MedicineDictionary.filterAndRankStoreProducts(result, activeBatches, searchQuery)
        }

        result = when (selectedSortOrder) {
            InventorySortOrder.NAME_ASC -> {
                if (query.isNotEmpty()) result else result.sortedBy { it.name.lowercase() }
            }
            InventorySortOrder.STOCK_LOW_FIRST -> result.sortedBy { it.totalStock }
            InventorySortOrder.STOCK_HIGH_FIRST -> result.sortedByDescending { it.totalStock }
            InventorySortOrder.PRICE_LOW_FIRST -> result.sortedBy { it.sellingPrice }
            InventorySortOrder.PRICE_HIGH_FIRST -> result.sortedByDescending { it.sellingPrice }
        }
        result
    }

    val inventoryDictionarySuggestions = remember(searchQuery, activeProducts, dictionaryEntries) {
        if (searchQuery.trim().isEmpty()) emptyList()
        else MedicineDictionary.searchCatalogForForm(
            entries = dictionaryEntries,
            storeProducts = activeProducts,
            query = searchQuery,
            excludeAlreadyStocked = true,
            maxResults = 6
        )
    }

    val lowStockCount = remember(activeProducts, storeSettings.lowStockThreshold) {
        activeProducts.count {
            val t = if (it.reorderLevel > 0) it.reorderLevel else storeSettings.lowStockThreshold
            it.totalStock in 1..t
        }
    }
    val outOfStockCount = remember(activeProducts) {
        activeProducts.count { it.totalStock <= 0 }
    }
    val expiringBatchesCount = remember(activeBatches) {
        activeBatches.count { it.expiryDate in 1..(now + sixtyDaysMillis) && it.quantity > 0 }
    }

    fun seedSampleInventory() {
        if (!canLoadSampleData) return
        coroutineScope.launch {
            try {
                val uid = Firebase.auth.currentUser?.uid
                    ?: throw IllegalStateException("Please sign in first")
                val db = FirebaseFirestore.getInstance(context.applicationContext.getString(R.string.firestore_database_id))
                val samples = listOf(
                    Triple("Paracetamol 650mg", "Acetaminophen", "Tablets") to Triple("Apex Pharma", 15.0, 30.0),
                    Triple("Augmentin 625 Duo", "Amoxicillin & Clavulanate", "Antibiotics") to Triple("GSK", 145.0, 204.0),
                    Triple("Pantocid 40mg", "Pantoprazole", "Tablets") to Triple("Sun Pharma", 90.0, 155.0),
                    Triple("Azithral 500mg", "Azithromycin", "Antibiotics") to Triple("Alembic", 78.0, 132.0)
                )

                for ((idx, sample) in samples.withIndex()) {
                    val (medInfo, priceInfo) = sample
                    val (name, generic, cat) = medInfo
                    val (mfg, cost, mrp) = priceInfo

                    val prodRef = db.collection("tenants").document(tenantId).collection("products").document()
                    val stockQty = if (idx == 0) 120 else if (idx == 1) 4 else 45

                    prodRef.set(
                        hashMapOf(
                            "ownerUid" to uid,
                            "name" to name,
                            "code" to "MED-${100 + idx}",
                            "hsnCode" to "3004",
                            "genericName" to generic,
                            "category" to cat,
                            "manufacturer" to mfg,
                            "unit" to "Strip of 10",
                            "purchasePrice" to cost,
                            "sellingPrice" to mrp,
                            "reorderLevel" to 10,
                            "taxRate" to 12.0,
                            "totalStock" to stockQty,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
                FeedbackEngine.itemAdded()
                snackbarHostState.showSnackbar("Sample medicines added")
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.CREATE, "tenants/$tenantId/products")
                FeedbackEngine.error()
                snackbarHostState.showSnackbar("Could not load sample items")
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = Background,
            contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Stock & Medicines",
                            style = MaterialTheme.typography.titleLarge,
                            color = OnBackground
                        )
                        Text(
                            text = "${filteredProducts.size} items · ${lowStockCount + outOfStockCount} alerts",
                            style = MaterialTheme.typography.bodySmall,
                            color = OnSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    if (onNavigateBack != null) {
                        IconButton(
                            onClick = {
                                FeedbackEngine.tap()
                                onNavigateBack()
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("inventory_back_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = OnBackground)
                        }
                    }
                },
                actions = {
                    Box {
                        IconButton(
                            onClick = {
                                FeedbackEngine.tap()
                                showSortMenu = true
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("inventory_sort_button")
                        ) {
                            Icon(Icons.Outlined.Sort, contentDescription = "Sort", tint = OnBackground)
                        }
                        DropdownMenu(
                            expanded = showSortMenu,
                            onDismissRequest = { showSortMenu = false },
                            containerColor = Surface
                        ) {
                            InventorySortOrder.entries.forEach { order ->
                                DropdownMenuItem(
                                    text = { Text(order.label, style = MaterialTheme.typography.bodyMedium) },
                                    trailingIcon = if (selectedSortOrder == order) {
                                        { Icon(Icons.Filled.Check, contentDescription = null, tint = Primary) }
                                    } else null,
                                    onClick = {
                                        FeedbackEngine.tick()
                                        selectedSortOrder = order
                                        showSortMenu = false
                                    }
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = {
                            FeedbackEngine.tap()
                            showStockAlertCenter = true
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("inventory_stock_alerts_bell")
                    ) {
                        BadgedBox(
                            badge = {
                                val count = if (activeAlerts.isNotEmpty()) activeAlerts.size else (lowStockCount + outOfStockCount)
                                if (count > 0) {
                                    Badge(
                                        containerColor = if (outOfStockCount > 0) Error else Warning,
                                        contentColor = Color.White
                                    ) {
                                        Text("$count")
                                    }
                                }
                            }
                        ) {
                            Icon(
                                if (activeAlerts.isNotEmpty() || lowStockCount > 0) Icons.Filled.NotificationsActive else Icons.Outlined.Notifications,
                                contentDescription = "Stock Alerts",
                                tint = if (activeAlerts.isNotEmpty() || lowStockCount > 0) Warning else OnBackground
                            )
                        }
                    }

                    IconButton(
                        onClick = {
                            FeedbackEngine.tap()
                            prefillDictionaryEntry = null
                            showAddMedicineDialog = true
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("inventory_add_medicine_top_action")
                    ) {
                        Icon(Icons.Filled.AddCircle, contentDescription = "Add Medicine", tint = Primary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Background)
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            HorizontalDivider(color = OutlineSubtle, thickness = 1.dp)
            // Search & Single Calm Filter Strip
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("inventory_search_bar"),
                    placeholder = {
                        Text(
                            "Type any medicine, salt, or batch (dictionary)...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = OnSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(Icons.Filled.Search, contentDescription = "Search", tint = OnSurfaceVariant)
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { searchQuery = "" },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("clear_search_button")
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear", tint = OnSurfaceVariant)
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = pharmacyTextFieldColors()
                )

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StockFilterStatus.entries.forEach { status ->
                        val isSelected = selectedStatusFilter == status
                        val count = when (status) {
                            StockFilterStatus.ALL -> activeProducts.size
                            StockFilterStatus.IN_STOCK -> (activeProducts.size - lowStockCount - outOfStockCount).coerceAtLeast(0)
                            StockFilterStatus.LOW_STOCK -> lowStockCount
                            StockFilterStatus.OUT_OF_STOCK -> outOfStockCount
                            StockFilterStatus.EXPIRING_SOON -> expiringBatchesCount
                        }

                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                FeedbackEngine.tick()
                                selectedStatusFilter = status
                            },
                            label = {
                                Text(
                                    text = if (status == StockFilterStatus.ALL) "All ($count)" else "${status.label} ($count)",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = PrimaryContainer,
                                selectedLabelColor = OnPrimaryContainer,
                                containerColor = Surface,
                                labelColor = OnSurfaceVariant
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = isSelected,
                                borderColor = Outline,
                                selectedBorderColor = PrimaryContainer
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("filter_status_${status.name.lowercase()}")
                        )
                    }

                    // Compact Category Dropdown Chip
                    Box {
                        FilterChip(
                            selected = selectedCategory != "All",
                            onClick = {
                                FeedbackEngine.tick()
                                showCategoryMenu = true
                            },
                            label = {
                                Text(
                                    text = if (selectedCategory == "All") "Category" else selectedCategory,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            },
                            trailingIcon = {
                                Icon(Icons.Filled.ArrowDropDown, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = PrimaryContainer,
                                selectedLabelColor = OnPrimaryContainer,
                                containerColor = Surface,
                                labelColor = OnSurfaceVariant
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selectedCategory != "All",
                                borderColor = Outline,
                                selectedBorderColor = PrimaryContainer
                            ),
                            shape = RoundedCornerShape(12.dp)
                        )
                        DropdownMenu(
                            expanded = showCategoryMenu,
                            onDismissRequest = { showCategoryMenu = false },
                            containerColor = Surface
                        ) {
                            dynamicCategories.forEach { cat ->
                                DropdownMenuItem(
                                    text = { Text(cat, style = MaterialTheme.typography.bodyMedium) },
                                    trailingIcon = if (selectedCategory == cat) {
                                        { Icon(Icons.Filled.Check, contentDescription = null, tint = Primary) }
                                    } else null,
                                    onClick = {
                                        FeedbackEngine.tick()
                                        selectedCategory = cat
                                        showCategoryMenu = false
                                    }
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            if (searchQuery.trim().isNotEmpty() && inventoryDictionarySuggestions.isNotEmpty()) {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    MedicineDictionaryPopup(
                        visible = true,
                        query = searchQuery,
                        hits = inventoryDictionarySuggestions,
                        dictionaryActionLabel = "Add to Store",
                        maxHeight = if (filteredProducts.isEmpty()) 300.dp else 190.dp,
                        onSelectStoreProduct = {},
                        onSelectDictionaryEntry = { entry ->
                            prefillDictionaryEntry = entry
                            showAddMedicineDialog = true
                        }
                    )
                }
            }

            if (activeProducts.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 24.dp),
                    contentAlignment = Alignment.TopCenter
                ) {
                    PharmacyCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Surface(
                                color = PrimaryContainer,
                                shape = androidx.compose.foundation.shape.CircleShape,
                                border = BorderStroke(1.dp, Primary.copy(alpha = 0.25f)),
                                modifier = Modifier.size(56.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Outlined.Inventory2,
                                        contentDescription = null,
                                        modifier = Modifier.size(26.dp),
                                        tint = Primary
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(14.dp))
                            Text("No medicines in stock yet", style = MaterialTheme.typography.titleMedium, color = OnBackground)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (canLoadSampleData) {
                                    "Add your first medicine, search dictionary above, or load sample items."
                                } else {
                                    "Search any medicine above or tap Add Medicine to start tracking stock."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = OnSurfaceVariant,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(18.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Button(
                                    onClick = {
                                        prefillDictionaryEntry = null
                                        showAddMedicineDialog = true
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text("Add Medicine")
                                }
                                if (canLoadSampleData) {
                                    OutlinedButton(
                                        onClick = { seedSampleInventory() },
                                        border = BorderStroke(1.dp, OutlineStrong),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    ) {
                                        Text("Load Sample")
                                    }
                                }
                            }
                        }
                    }
                }
            } else if (filteredProducts.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 24.dp),
                    contentAlignment = Alignment.TopCenter
                ) {
                    PharmacyEmptyStateCard(
                        icon = Icons.Outlined.SearchOff,
                        title = if (inventoryDictionarySuggestions.isNotEmpty()) {
                            "Not in store yet — tap a dictionary result above to add"
                        } else {
                            "No matching medicines in store"
                        },
                        subtitle = "Adjust filters or reset your search query to view all items.",
                        actionLabel = "Reset filters",
                        onAction = {
                            searchQuery = ""
                            selectedCategory = "All"
                            selectedStatusFilter = StockFilterStatus.ALL
                        }
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp)
                        .testTag("medication_list"),
                    contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(filteredProducts, key = { it.id }) { product ->
                        val productBatches = remember(activeBatches, product.id) {
                            activeBatches.filter { it.productId == product.id }
                        }

                        MedicationInventoryCard(
                            product = product,
                            batches = productBatches,
                            lowStockThreshold = storeSettings.lowStockThreshold,
                            onClickDetails = {
                                FeedbackEngine.tap()
                                selectedMedicineDetails = product
                            }
                        )
                    }
                }
            }
        }
        }

        MinimalSnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.TopCenter)
        )
    }

    if (showStockAlertCenter) {
        StockAlertCenterDialog(
            alerts = if (activeAlerts.isNotEmpty()) activeAlerts else {
                activeProducts.filter {
                    val t = if (it.reorderLevel > 0) it.reorderLevel else storeSettings.lowStockThreshold
                    it.totalStock <= t
                }.map {
                    StockAlertItem(
                        productId = it.id,
                        productName = it.name,
                        productCode = it.code,
                        currentStock = it.totalStock,
                        threshold = if (it.reorderLevel > 0) it.reorderLevel else storeSettings.lowStockThreshold,
                        alertLevel = if (it.totalStock <= 0) StockAlertLevel.CRITICAL else StockAlertLevel.WARNING
                    )
                }
            },
            onDismiss = { showStockAlertCenter = false },
            onViewAllInInventory = {
                showStockAlertCenter = false
                selectedStatusFilter = StockFilterStatus.LOW_STOCK
            },
            onSimulateTestAlert = {
                FeedbackEngine.warningAlert()
                onTriggerTestAlert?.invoke()
            }
        )
    }

    if (showAddMedicineDialog) {
        MedicineFormDialog(
            initialProduct = null,
            prefillDictionary = prefillDictionaryEntry,
            existingStoreProducts = activeProducts,
            defaultGstRate = storeSettings.taxRate,
            onDismiss = {
                showAddMedicineDialog = false
                prefillDictionaryEntry = null
            },
            onSubmit = { name, code, hsnCode, genericName, category, manufacturer, unit, cost, mrp, reorder, gstRate, onDone ->
                if (onAddProduct != null) {
                    onAddProduct(
                        name, code, hsnCode, genericName, category, manufacturer, unit, cost, mrp, reorder, gstRate
                    ) {
                        FeedbackEngine.actionComplete()
                        showAddMedicineDialog = false
                        prefillDictionaryEntry = null
                        onDone(true, null)
                        coroutineScope.launch {
                            snackbarHostState.showSnackbar("Added $name to inventory")
                        }
                    }
                } else {
                    onDone(false, "Store session unavailable; unable to save medicine")
                }
            }
        )
    }

    showEditMedicineDialogForProduct?.let { editing ->
        MedicineFormDialog(
            initialProduct = editing,
            prefillDictionary = null,
            existingStoreProducts = activeProducts,
            defaultGstRate = editing.taxRate,
            onDismiss = { showEditMedicineDialogForProduct = null },
            onSubmit = { name, code, hsnCode, genericName, category, manufacturer, unit, cost, mrp, reorder, gstRate, onDone ->
                if (onUpdateProduct != null) {
                    onUpdateProduct(
                        editing.id, name, code, hsnCode, genericName, category, manufacturer, unit, cost, mrp, reorder, gstRate
                    ) {
                        FeedbackEngine.itemAdded()
                        showEditMedicineDialogForProduct = null
                        onDone(true, null)
                        coroutineScope.launch {
                            snackbarHostState.showSnackbar("Updated $name (HSN $hsnCode · ${GstTaxEngine.formatRate(gstRate)})")
                        }
                    }
                } else {
                    onDone(false, "Store session unavailable; unable to update medicine")
                }
            }
        )
    }

    showAddBatchDialogForProduct?.let { product ->
        AddBatchDialog(
            tenantId = tenantId,
            product = product,
            onDismiss = { showAddBatchDialogForProduct = null },
            onSuccess = { batchNum ->
                FeedbackEngine.actionComplete()
                showAddBatchDialogForProduct = null
                coroutineScope.launch {
                    snackbarHostState.showSnackbar("Batch $batchNum added for ${product.name}")
                }
            },
            onAddBatchExternal = onAddBatch
        )
    }

    showStockAdjustmentDialog?.let { (product, batch) ->
        StockAdjustmentDialog(
            tenantId = tenantId,
            product = product,
            batch = batch,
            onDismiss = { showStockAdjustmentDialog = null },
            onSuccess = {
                FeedbackEngine.actionComplete()
                showStockAdjustmentDialog = null
                coroutineScope.launch {
                    snackbarHostState.showSnackbar("Stock updated for ${product.name}")
                }
            },
            onStockAdjustmentExternal = onStockAdjustment
        )
    }

    selectedMedicineDetails?.let { product ->
        val productBatches = remember(activeBatches, product.id) {
            activeBatches.filter { it.productId == product.id }
        }
        MedicineDetailsDialog(
            product = product,
            batches = productBatches,
            onDismiss = { selectedMedicineDetails = null },
            onEditProduct = if (onUpdateProduct != null) {
                {
                    selectedMedicineDetails = null
                    showEditMedicineDialogForProduct = product
                }
            } else null,
            onAddBatch = {
                selectedMedicineDetails = null
                showAddBatchDialogForProduct = product
            },
            onAdjustBatch = { batch ->
                selectedMedicineDetails = null
                showStockAdjustmentDialog = Pair(product, batch)
            }
        )
    }
}

@Composable
fun MedicationInventoryCard(
    product: Product,
    batches: List<Batch>,
    lowStockThreshold: Int,
    onClickDetails: () -> Unit
) {
    val effectiveThreshold = if (product.reorderLevel > 0) product.reorderLevel else lowStockThreshold
    val isOutOfStock = product.totalStock <= 0
    val isLowStock = !isOutOfStock && product.totalStock <= effectiveThreshold

    val stockBgColor = when {
        isOutOfStock -> ErrorBg
        isLowStock -> WarningBg
        else -> SuccessBg
    }
    val stockTextColor = when {
        isOutOfStock -> Error
        isLowStock -> Warning
        else -> Success
    }
    val stockLabel = when {
        isOutOfStock -> "Out of stock"
        isLowStock -> "${product.totalStock} low"
        else -> "${product.totalStock} in stock"
    }

    val borderTint = when {
        isOutOfStock -> Error.copy(alpha = 0.35f)
        isLowStock -> Warning.copy(alpha = 0.4f)
        else -> Outline
    }

    PharmacyCard(
        onClick = onClickDetails,
        borderColor = borderTint
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = product.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = OnBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (product.genericName.isNotBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = product.genericName,
                            style = MaterialTheme.typography.bodySmall,
                            color = OnSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "₹${"%,.2f".format(product.sellingPrice)}",
                        style = MaterialTheme.typography.titleMedium,
                        color = OnBackground
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    PharmacyBadgePill(
                        text = stockLabel,
                        containerColor = stockBgColor,
                        contentColor = stockTextColor
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = OutlineSubtle)
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val hsnDisplay = product.hsnCode.ifBlank { "3004" }
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PharmacyBadgePill(
                        text = "HSN $hsnDisplay · ${GstTaxEngine.formatRate(product.taxRate)}",
                        containerColor = PrimaryContainer.copy(alpha = 0.75f),
                        contentColor = OnPrimaryContainer,
                        shape = RoundedCornerShape(6.dp)
                    )
                    Text(
                        text = listOfNotNull(
                            product.category.takeIf { it.isNotBlank() },
                            product.unit.takeIf { it.isNotBlank() }
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = OnSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Text(
                    text = "${batches.size} ${if (batches.size == 1) "batch" else "batches"} ›",
                    style = MaterialTheme.typography.labelMedium,
                    color = Primary
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MedicineFormDialog(
    initialProduct: Product?,
    prefillDictionary: DictionaryMedicine? = null,
    existingStoreProducts: List<Product> = emptyList(),
    defaultGstRate: Double,
    onDismiss: () -> Unit,
    onSubmit: (
        name: String,
        code: String,
        hsnCode: String,
        genericName: String,
        category: String,
        manufacturer: String,
        unit: String,
        purchasePrice: Double,
        sellingPrice: Double,
        reorderLevel: Int,
        taxRate: Double,
        onDone: (Boolean, String?) -> Unit
    ) -> Unit
) {
    val context = LocalContext.current
    val dictionaryEntries = remember(context) { MedicineDictionary.ensureLoaded(context) }

    val isEditMode = initialProduct != null
    var name by remember(initialProduct, prefillDictionary) {
        mutableStateOf(initialProduct?.name ?: prefillDictionary?.brandName ?: "")
    }
    var genericName by remember(initialProduct, prefillDictionary) {
        mutableStateOf(initialProduct?.genericName ?: prefillDictionary?.genericSalt ?: "")
    }
    var code by remember(initialProduct) {
        mutableStateOf(initialProduct?.code ?: "MED-${System.currentTimeMillis().toString().takeLast(4)}")
    }
    var hsnCode by remember(initialProduct, prefillDictionary) {
        mutableStateOf(
            initialProduct?.hsnCode?.ifBlank { "3004" }
                ?: prefillDictionary?.hsnCode?.ifBlank { "3004" }
                ?: "3004"
        )
    }
    var gstRate by remember(initialProduct, prefillDictionary, defaultGstRate) {
        mutableDoubleStateOf(
            (initialProduct?.taxRate ?: prefillDictionary?.gstRate ?: defaultGstRate).coerceIn(0.0, 100.0)
        )
    }
    var category by remember(initialProduct, prefillDictionary) {
        mutableStateOf(initialProduct?.category ?: prefillDictionary?.category ?: "Tablets")
    }
    var manufacturer by remember(initialProduct, prefillDictionary) {
        mutableStateOf(initialProduct?.manufacturer ?: prefillDictionary?.manufacturer ?: "")
    }
    var unit by remember(initialProduct, prefillDictionary) {
        mutableStateOf(initialProduct?.unit ?: prefillDictionary?.packUnit ?: "Strip of 10")
    }
    var purchasePrice by remember(initialProduct, prefillDictionary) {
        mutableStateOf(
            when {
                initialProduct != null -> initialProduct.purchasePrice.toString()
                prefillDictionary != null && prefillDictionary.indicativeMrp > 0 ->
                    "%.2f".format(Locale.US, prefillDictionary.indicativeMrp * 0.75)
                else -> ""
            }
        )
    }
    var sellingPrice by remember(initialProduct, prefillDictionary) {
        mutableStateOf(
            when {
                initialProduct != null -> initialProduct.sellingPrice.toString()
                prefillDictionary != null && prefillDictionary.indicativeMrp > 0 ->
                    prefillDictionary.indicativeMrp.toString()
                else -> ""
            }
        )
    }
    var reorderLevel by remember(initialProduct) {
        mutableStateOf((initialProduct?.reorderLevel ?: 10).toString())
    }

    var showNameDictionaryPopup by remember { mutableStateOf(false) }
    var showSaltDictionaryPopup by remember { mutableStateOf(false) }
    var autoFilledBrand by remember(prefillDictionary) {
        mutableStateOf(prefillDictionary?.brandName)
    }

    val nameDictionaryHits = remember(name, existingStoreProducts, dictionaryEntries, showNameDictionaryPopup) {
        if (!showNameDictionaryPopup || name.trim().isEmpty()) emptyList()
        else MedicineDictionary.searchCatalogForForm(
            entries = dictionaryEntries,
            storeProducts = existingStoreProducts,
            query = name,
            maxResults = 8
        )
    }

    val saltDictionaryHits = remember(genericName, existingStoreProducts, dictionaryEntries, showSaltDictionaryPopup) {
        if (!showSaltDictionaryPopup || genericName.trim().length < 2) emptyList()
        else MedicineDictionary.searchCatalogForForm(
            entries = dictionaryEntries,
            storeProducts = existingStoreProducts,
            query = genericName,
            maxResults = 8
        )
    }

    fun applyDictionaryEntry(entry: DictionaryMedicine) {
        FeedbackEngine.itemAdded()
        name = entry.brandName
        genericName = entry.genericSalt
        category = entry.category
        manufacturer = entry.manufacturer
        unit = entry.packUnit
        hsnCode = entry.hsnCode
        gstRate = entry.gstRate
        if (entry.indicativeMrp > 0.0) {
            sellingPrice = entry.indicativeMrp.toString()
            if (purchasePrice.isBlank()) {
                purchasePrice = "%.2f".format(Locale.US, entry.indicativeMrp * 0.75)
            }
        }
        autoFilledBrand = entry.brandName
        showNameDictionaryPopup = false
        showSaltDictionaryPopup = false
    }

    var isSubmitting by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val previewMrp = sellingPrice.toDoubleOrNull() ?: 0.0
    val previewGst = remember(previewMrp, gstRate, hsnCode) {
        if (previewMrp > 0.0) {
            GstTaxEngine.calculateInclusiveLine(
                grossAmount = previewMrp,
                gstRate = gstRate,
                quantity = 1,
                hsnCode = hsnCode
            )
        } else null
    }

    MinimalBottomSheet(
        title = if (isEditMode) "Edit Medicine & GST" else "Add Medicine",
        subtitle = "Instant dictionary auto-fill • HSN & GST ready",
        onDismiss = onDismiss,
        footer = {
            MinimalActionRow(
                primaryLabel = if (isEditMode) "Save Changes" else "Save Medicine",
                primaryEnabled = !isSubmitting,
                primaryLoading = isSubmitting,
                onPrimary = {
                    if (name.isBlank()) {
                        FeedbackEngine.error()
                        errorMessage = "Please enter medicine name"
                        return@MinimalActionRow
                    }
                    val mrp = sellingPrice.toDoubleOrNull() ?: 0.0
                    val cost = purchasePrice.toDoubleOrNull() ?: (mrp * 0.75)
                    val reorder = reorderLevel.toIntOrNull() ?: 10
                    val cleanHsn = GstTaxEngine.sanitizeHsn(hsnCode).ifBlank { "3004" }

                    isSubmitting = true
                    errorMessage = null
                    onSubmit(
                        name.trim(),
                        code.trim(),
                        cleanHsn,
                        genericName.trim(),
                        category.trim(),
                        manufacturer.trim(),
                        unit.trim(),
                        cost,
                        mrp,
                        reorder,
                        gstRate
                    ) { success, err ->
                        isSubmitting = false
                        if (!success) {
                            errorMessage = err ?: "Failed to save medicine"
                        }
                    }
                },
                onSecondary = onDismiss,
                primaryTestTag = "submit_add_medicine_button"
            )
        }
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 480.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (errorMessage != null) {
                item {
                    Text(errorMessage ?: "", color = Error, style = MaterialTheme.typography.bodySmall)
                }
            }

            if (!autoFilledBrand.isNullOrBlank()) {
                item {
                    PharmacyWellCard(
                        containerColor = SuccessBg,
                        borderColor = Success.copy(alpha = 0.35f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = Success, modifier = Modifier.size(16.dp))
                            Text(
                                text = "Auto-filled \"$autoFilledBrand\" from Dictionary — verify MRP & Cost.",
                                style = MaterialTheme.typography.labelMedium,
                                color = Success
                            )
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = {
                            name = it
                            autoFilledBrand = null
                            showNameDictionaryPopup = it.trim().isNotEmpty()
                        },
                        label = { Text("Brand Name *") },
                        placeholder = { Text("Type e.g. Dolo, Augmentin, Pan-D...") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("input_medicine_name")
                    )
                    MedicineDictionaryPopup(
                        visible = showNameDictionaryPopup && nameDictionaryHits.isNotEmpty(),
                        query = name,
                        hits = nameDictionaryHits,
                        dictionaryActionLabel = "Auto-Fill",
                        maxHeight = 220.dp,
                        onSelectStoreProduct = {},
                        onSelectDictionaryEntry = { entry -> applyDictionaryEntry(entry) }
                    )
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = genericName,
                        onValueChange = {
                            genericName = it
                            showSaltDictionaryPopup = name.isBlank() && it.trim().length >= 2
                        },
                        label = { Text("Generic / Salt") },
                        placeholder = { Text("e.g. Paracetamol, Amoxicillin...") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("input_generic_name")
                    )
                    MedicineDictionaryPopup(
                        visible = showSaltDictionaryPopup && saltDictionaryHits.isNotEmpty(),
                        query = genericName,
                        hits = saltDictionaryHits,
                        dictionaryActionLabel = "Auto-Fill",
                        maxHeight = 200.dp,
                        onSelectStoreProduct = {},
                        onSelectDictionaryEntry = { entry -> applyDictionaryEntry(entry) }
                    )
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Pharma HSN & GST Presets",
                        style = MaterialTheme.typography.labelMedium,
                        color = OnSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        GstTaxEngine.PHARMA_HSN_PRESETS.forEach { preset ->
                            val selected = GstTaxEngine.sanitizeHsn(hsnCode) == preset.hsnCode &&
                                abs(gstRate - preset.gstRate) < 0.01
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    FeedbackEngine.tick()
                                    hsnCode = preset.hsnCode
                                    gstRate = preset.gstRate
                                },
                                label = { Text("${preset.label} (${preset.hsnCode})") },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.testTag("hsn_preset_${preset.hsnCode}_${preset.gstRate.toInt()}")
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = hsnCode,
                            onValueChange = { raw ->
                                hsnCode = GstTaxEngine.sanitizeHsn(raw)
                            },
                            label = { Text("HSN Code") },
                            placeholder = { Text("3004") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).testTag("input_hsn_code")
                        )
                        OutlinedTextField(
                            value = GstTaxEngine.formatRate(gstRate),
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("GST Slab") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(0.85f)
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        GstTaxEngine.GST_SLABS.forEach { slab ->
                            val selected = abs(gstRate - slab) < 0.01
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    FeedbackEngine.tick()
                                    gstRate = slab
                                },
                                label = { Text(GstTaxEngine.formatRate(slab)) },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.testTag("gst_slab_${slab.toInt()}")
                            )
                        }
                    }
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = category,
                        onValueChange = { category = it },
                        label = { Text("Category") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = unit,
                        onValueChange = { unit = it },
                        label = { Text("Pack / Unit") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = manufacturer,
                        onValueChange = { manufacturer = it },
                        label = { Text("Manufacturer") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = code,
                        onValueChange = { code = it },
                        label = { Text("SKU") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = purchasePrice,
                        onValueChange = { purchasePrice = it },
                        label = { Text("Cost (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).testTag("input_purchase_price")
                    )
                    OutlinedTextField(
                        value = sellingPrice,
                        onValueChange = { sellingPrice = it },
                        label = { Text("MRP (₹) *") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).testTag("input_selling_price")
                    )
                }
            }

            if (previewGst != null) {
                item {
                    PharmacyWellCard(
                        containerColor = PrimaryContainer.copy(alpha = 0.55f),
                        borderColor = Primary.copy(alpha = 0.3f)
                    ) {
                        Text(
                            text = "Incl. in MRP: Taxable ₹${"%,.2f".format(previewGst.taxableAmount)} + GST ₹${"%,.2f".format(previewGst.taxAmount)} (CGST ₹${"%,.2f".format(previewGst.cgstAmount)} + SGST ₹${"%,.2f".format(previewGst.sgstAmount)})",
                            style = MaterialTheme.typography.bodySmall,
                            color = OnPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                        )
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = reorderLevel,
                    onValueChange = { reorderLevel = it },
                    label = { Text("Low Stock Alert Level") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
fun AddBatchDialog(
    tenantId: String,
    product: Product,
    onDismiss: () -> Unit,
    onSuccess: (String) -> Unit,
    onAddBatchExternal: ((productId: String, batchNumber: String, expiryDate: Long, purchasePrice: Double, sellingPrice: Double, quantity: Int, mfgDate: Long, onSuccess: () -> Unit) -> Unit)?
) {
    val coroutineScope = rememberCoroutineScope()
    var batchNumber by remember { mutableStateOf("BAT-${System.currentTimeMillis().toString().takeLast(4)}") }
    var quantity by remember { mutableStateOf("50") }
    var purchasePrice by remember { mutableStateOf(product.purchasePrice.toString()) }
    var sellingPrice by remember { mutableStateOf(product.sellingPrice.toString()) }
    var mfgDateText by remember { mutableStateOf("") }
    var monthsToExpiry by remember { mutableStateOf("12") }
    var isSubmitting by remember { mutableStateOf(false) }

    MinimalBottomSheet(
        title = "Add Batch",
        subtitle = product.name,
        onDismiss = onDismiss,
        footer = {
            MinimalActionRow(
                primaryLabel = "Add Batch",
                primaryEnabled = !isSubmitting && batchNumber.isNotBlank(),
                primaryLoading = isSubmitting,
                onPrimary = {
                    val qty = quantity.toIntOrNull() ?: 1
                    val cost = purchasePrice.toDoubleOrNull() ?: product.purchasePrice
                    val mrp = sellingPrice.toDoubleOrNull() ?: product.sellingPrice
                    val months = monthsToExpiry.toLongOrNull() ?: 12L
                    val expiryDate = System.currentTimeMillis() + (months * 30L * 24 * 3600 * 1000)
                    val mfgMs = InvoiceDocumentManager.parseMonthYearToMillis(mfgDateText)

                    isSubmitting = true
                    coroutineScope.launch {
                        try {
                            if (onAddBatchExternal != null) {
                                onAddBatchExternal(product.id, batchNumber.trim(), expiryDate, cost, mrp, qty, mfgMs) {
                                    onSuccess(batchNumber)
                                }
                            } else {
                                isSubmitting = false
                            }
                        } catch (e: Exception) {
                            isSubmitting = false
                        }
                    }
                },
                onSecondary = onDismiss
            )
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = batchNumber,
                    onValueChange = { batchNumber = it },
                    label = { Text("Batch Number *") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1.2f)
                )
                OutlinedTextField(
                    value = mfgDateText,
                    onValueChange = { mfgDateText = it },
                    label = { Text("MFG (MM/yyyy)") },
                    placeholder = { Text("e.g. 07/2024") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = quantity,
                    onValueChange = { quantity = it },
                    label = { Text("Quantity") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = monthsToExpiry,
                    onValueChange = { monthsToExpiry = it },
                    label = { Text("Months to Exp") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = purchasePrice,
                    onValueChange = { purchasePrice = it },
                    label = { Text("Cost (₹)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = sellingPrice,
                    onValueChange = { sellingPrice = it },
                    label = { Text("MRP (₹)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
fun StockAdjustmentDialog(
    tenantId: String,
    product: Product,
    batch: Batch?,
    onDismiss: () -> Unit,
    onSuccess: () -> Unit,
    onStockAdjustmentExternal: ((productId: String, batchId: String, quantityChange: Int, reason: String, onSuccess: () -> Unit) -> Unit)?
) {
    val coroutineScope = rememberCoroutineScope()
    var adjustmentDelta by remember { mutableStateOf("+10") }
    var reason by remember { mutableStateOf("Physical count check") }
    var isSubmitting by remember { mutableStateOf(false) }

    MinimalBottomSheet(
        title = "Adjust Stock",
        subtitle = product.name,
        onDismiss = onDismiss,
        footer = {
            MinimalActionRow(
                primaryLabel = "Update Stock",
                primaryEnabled = !isSubmitting,
                primaryLoading = isSubmitting,
                onPrimary = {
                    val delta = adjustmentDelta.toIntOrNull() ?: 0
                    if (delta == 0) {
                        FeedbackEngine.error()
                        return@MinimalActionRow
                    }

                    isSubmitting = true
                    coroutineScope.launch {
                        try {
                            if (onStockAdjustmentExternal != null) {
                                onStockAdjustmentExternal(product.id, batch?.id ?: "", delta, reason) {
                                    onSuccess()
                                }
                            } else {
                                onSuccess()
                            }
                        } catch (e: Exception) {
                            isSubmitting = false
                        }
                    }
                },
                onSecondary = onDismiss
            )
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PharmacyWellCard {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("Current total: ${product.totalStock} units", style = MaterialTheme.typography.titleSmall, color = OnBackground)
                    if (batch != null) {
                        Text(
                            "Batch ${batch.batchNumber}: ${batch.quantity} units",
                            style = MaterialTheme.typography.bodySmall,
                            color = OnSurfaceVariant
                        )
                    }
                }
            }

            OutlinedTextField(
                value = adjustmentDelta,
                onValueChange = { adjustmentDelta = it },
                label = { Text("Change (e.g. +10 or -5)") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = reason,
                onValueChange = { reason = it },
                label = { Text("Reason") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
fun MedicineDetailsDialog(
    product: Product,
    batches: List<Batch>,
    onDismiss: () -> Unit,
    onEditProduct: (() -> Unit)? = null,
    onAddBatch: () -> Unit,
    onAdjustBatch: (Batch?) -> Unit
) {
    val sdf = remember { SimpleDateFormat("dd MMM yyyy", Locale.getDefault()) }
    val now = remember { System.currentTimeMillis() }
    val thirtyDaysMillis = 30L * 24 * 60 * 60 * 1000

    MinimalBottomSheet(
        title = product.name,
        subtitle = product.genericName.ifBlank { "${product.category} · ${product.unit}" },
        onDismiss = onDismiss,
        headerTrailing = if (onEditProduct != null) {
            {
                TextButton(
                    onClick = {
                        FeedbackEngine.tap()
                        onEditProduct()
                    },
                    modifier = Modifier.testTag("edit_medicine_button")
                ) {
                    Text("Edit", style = MaterialTheme.typography.labelLarge, color = Primary)
                }
            }
        } else null,
        footer = {
            MinimalActionRow(
                primaryLabel = "Add Batch",
                onPrimary = onAddBatch,
                secondaryLabel = "Close",
                onSecondary = onDismiss
            )
        }
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 400.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                PharmacyWellCard {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DetailRow("HSN Code", product.hsnCode.ifBlank { "3004" })
                        DetailRow("GST Slab (Incl. MRP)", GstTaxEngine.formatRate(product.taxRate))
                        DetailRow("Category", "${product.category} · ${product.unit}")
                        DetailRow("Manufacturer", product.manufacturer.ifBlank { "Standard" })
                        DetailRow("Selling MRP", "₹${"%,.2f".format(product.sellingPrice)}")
                        DetailRow("Purchase Cost", "₹${"%,.2f".format(product.purchasePrice)}")
                        DetailRow("Total Stock", "${product.totalStock} units")
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Batches (${batches.size})", style = MaterialTheme.typography.titleSmall)
                    TextButton(
                        onClick = { onAdjustBatch(batches.firstOrNull()) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("Quick Adjust")
                    }
                }
            }

            if (batches.isEmpty()) {
                item {
                    Text("No batches added yet.", style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                }
            } else {
                items(batches) { b ->
                    val isExpired = b.expiryDate in 1 until now
                    val isNearExpiry = b.expiryDate in now..(now + thirtyDaysMillis)
                    val expStr = if (b.expiryDate > 0) sdf.format(Date(b.expiryDate)) else "No Expiry"

                    PharmacyWellCard(
                        borderColor = when {
                            isExpired -> Error.copy(alpha = 0.35f)
                            isNearExpiry -> Warning.copy(alpha = 0.4f)
                            else -> Outline
                        },
                        onClick = { onAdjustBatch(b) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(b.batchNumber, style = MaterialTheme.typography.titleSmall)
                                val mfgPrefix = if (b.mfgDate > 0L) "Mfg: ${InvoiceDocumentManager.formatMonthYear(b.mfgDate)} · " else ""
                                Text(
                                    text = when {
                                        isExpired -> "${mfgPrefix}Expired · $expStr"
                                        isNearExpiry -> "${mfgPrefix}Expiring soon · $expStr"
                                        else -> "${mfgPrefix}Exp: $expStr"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = when {
                                        isExpired -> Error
                                        isNearExpiry -> Warning
                                        else -> OnSurfaceVariant
                                    }
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("${b.quantity} units", style = MaterialTheme.typography.titleSmall)
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    Icons.Outlined.Edit,
                                    contentDescription = "Adjust batch",
                                    tint = Primary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelMedium, color = OnBackground)
    }
}
