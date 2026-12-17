package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.models.Batch
import com.example.domain.models.Product
import com.example.domain.models.StoreSettings
import com.example.ui.components.MinimalActionRow
import com.example.ui.components.MinimalBottomSheet
import com.example.ui.theme.*
import com.example.viewmodel.MutationState
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StockScreen(
    products: List<Product>,
    batches: List<Batch>,
    storeSettings: StoreSettings,
    mutationState: MutationState,
    onAddProduct: (name: String, code: String, genericName: String, category: String, manufacturer: String, unit: String, purchasePrice: Double, sellingPrice: Double, reorderLevel: Int, taxRate: Double, onSuccess: () -> Unit) -> Unit,
    onAddBatch: (productId: String, batchNumber: String, expiryDate: Long, purchasePrice: Double, sellingPrice: Double, quantity: Int, onSuccess: () -> Unit) -> Unit,
    onStockAdjustment: (productId: String, batchId: String, quantityChange: Int, reason: String, onSuccess: () -> Unit) -> Unit,
    onNavigateBack: () -> Unit,
    onClearMutationState: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilterTab by remember { mutableStateOf(0) } // 0: All, 1: Low Stock, 2: Expiry Alerts

    var showAddProductDialog by remember { mutableStateOf(false) }
    var showAddBatchDialogForProduct by remember { mutableStateOf<Product?>(null) }
    var showAdjustmentDialogForBatch by remember { mutableStateOf<Pair<Product, Batch>?>(null) }

    val now = System.currentTimeMillis()
    val thirtyDays = 30L * 24 * 60 * 60 * 1000

    val filteredProducts = remember(products, batches, searchQuery, selectedFilterTab, storeSettings.lowStockThreshold) {
        var list = products.filter {
            it.name.contains(searchQuery, ignoreCase = true) ||
            it.code.contains(searchQuery, ignoreCase = true) ||
            it.genericName.contains(searchQuery, ignoreCase = true)
        }

        when (selectedFilterTab) {
            1 -> list = list.filter { it.totalStock <= storeSettings.lowStockThreshold }
            2 -> {
                // Products that have at least one expired or near-expiry batch
                val alertProductIds = batches.filter { it.expiryDate in 1..(now + thirtyDays) && it.quantity > 0 }.map { it.productId }.toSet()
                list = list.filter { alertProductIds.contains(it.id) }
            }
        }
        list
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Inventory & Medicines", fontWeight = FontWeight.SemiBold, fontSize = 18.sp) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { showAddProductDialog = true }) {
                        Icon(Icons.Filled.AddCircle, contentDescription = "Add Product", tint = OnBackground)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Surface)
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showAddProductDialog = true },
                containerColor = Primary,
                contentColor = OnPrimary,
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Add Medicine", fontWeight = FontWeight.Bold) },
                modifier = Modifier.testTag("add_product_fab")
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Background)
                .padding(padding)
        ) {
            // Search Bar
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search by medicine name, salt/generic, code...") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                shape = RoundedCornerShape(12.dp)
            )

            // Tabs
            TabRow(selectedTabIndex = selectedFilterTab, containerColor = Surface) {
                Tab(
                    selected = selectedFilterTab == 0,
                    onClick = { selectedFilterTab = 0 },
                    text = { Text("All (${products.size})", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                )
                Tab(
                    selected = selectedFilterTab == 1,
                    onClick = { selectedFilterTab = 1 },
                    text = { Text("Low Stock", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (selectedFilterTab == 1) Error else OnSurfaceVariant) }
                )
                Tab(
                    selected = selectedFilterTab == 2,
                    onClick = { selectedFilterTab = 2 },
                    text = { Text("Expiry Alerts", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (selectedFilterTab == 2) Warning else OnSurfaceVariant) }
                )
            }

            if (filteredProducts.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Outlined.Inventory2, contentDescription = null, modifier = Modifier.size(48.dp), tint = OnSurfaceVariant.copy(alpha = 0.5f))
                        Spacer(modifier = Modifier.height(12.dp))
                        Text("No medicines found matching criteria", color = OnSurfaceVariant)
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(filteredProducts) { product ->
                        val productBatchesList = batches.filter { it.productId == product.id }
                        var isExpanded by remember { mutableStateOf(false) }

                        Card(
                            colors = CardDefaults.cardColors(containerColor = Surface),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, Outline, RoundedCornerShape(16.dp))
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(product.name, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                        if (product.genericName.isNotBlank()) {
                                            Text("Salt: ${product.genericName}", fontSize = 12.sp, color = OnSurfaceVariant)
                                        }
                                        Text("Unit: ${product.unit} • Category: ${product.category}", fontSize = 11.sp, color = OnSurfaceVariant.copy(alpha = 0.7f))
                                    }

                                    Column(horizontalAlignment = Alignment.End) {
                                        Text("₹${product.sellingPrice}", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(
                                                    if (product.totalStock <= 0) Error.copy(alpha = 0.15f)
                                                    else if (product.totalStock <= storeSettings.lowStockThreshold) Warning.copy(alpha = 0.15f)
                                                    else Primary
                                                )
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = "Stock: ${product.totalStock}",
                                                color = if (product.totalStock <= 0) Error else if (product.totalStock <= storeSettings.lowStockThreshold) Warning else OnPrimary,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TextButton(onClick = { isExpanded = !isExpanded }) {
                                        Text(if (isExpanded) "Hide Batches ▲" else "View ${productBatchesList.size} Batches ▼", fontSize = 12.sp)
                                    }

                                    OutlinedButton(
                                        onClick = { showAddBatchDialogForProduct = product },
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                        modifier = Modifier.height(32.dp)
                                    ) {
                                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Add Batch", fontSize = 11.sp)
                                    }
                                }

                                // Expanded Batches Breakdown
                                if (isExpanded) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Card(colors = CardDefaults.cardColors(containerColor = SurfaceVariant)) {
                                        Column(modifier = Modifier.padding(8.dp)) {
                                            if (productBatchesList.isEmpty()) {
                                                Text("No batches registered for this medicine.", fontSize = 12.sp, color = OnSurfaceVariant)
                                            } else {
                                                productBatchesList.forEach { b ->
                                                    val sdf = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())
                                                    val isExpired = b.expiryDate in 1 until now
                                                    val isNearExpiry = b.expiryDate in now..(now + thirtyDays)

                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .padding(vertical = 4.dp),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Column {
                                                            Text("Batch: ${b.batchNumber}", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                                            Text(
                                                                text = "Exp: ${if (b.expiryDate > 0) sdf.format(Date(b.expiryDate)) else "N/A"}",
                                                                fontSize = 11.sp,
                                                                color = if (isExpired) Error else if (isNearExpiry) Warning else OnSurfaceVariant
                                                            )
                                                        }
                                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                                            Text("Qty: ${b.quantity}", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                                            Spacer(modifier = Modifier.width(8.dp))
                                                            IconButton(
                                                                onClick = { showAdjustmentDialogForBatch = Pair(product, b) },
                                                                modifier = Modifier.size(28.dp)
                                                            ) {
                                                                Icon(Icons.Outlined.Edit, contentDescription = "Adjust Stock", tint = OnBackground, modifier = Modifier.size(16.dp))
                                                            }
                                                        }
                                                    }
                                                    HorizontalDivider(color = Outline.copy(alpha = 0.5f))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Add Product Sheet
    if (showAddProductDialog) {
        var pName by remember { mutableStateOf("") }
        var pCode by remember { mutableStateOf("") }
        var pGeneric by remember { mutableStateOf("") }
        var pCategory by remember { mutableStateOf("Tablet") }
        var pManufacturer by remember { mutableStateOf("") }
        var pUnit by remember { mutableStateOf("Strip") }
        var pCostPrice by remember { mutableStateOf("") }
        var pSellPrice by remember { mutableStateOf("") }
        var pReorder by remember { mutableStateOf("10") }
        var pTax by remember { mutableStateOf("12") }

        MinimalBottomSheet(
            title = "Add Medicine",
            onDismiss = { showAddProductDialog = false },
            footer = {
                MinimalActionRow(
                    primaryLabel = "Save Medicine",
                    primaryEnabled = pName.isNotBlank(),
                    onPrimary = {
                        if (pName.isNotBlank()) {
                            onAddProduct(
                                pName, pCode, pGeneric, pCategory, pManufacturer, pUnit,
                                pCostPrice.toDoubleOrNull() ?: 0.0,
                                pSellPrice.toDoubleOrNull() ?: 0.0,
                                pReorder.toIntOrNull() ?: 10,
                                pTax.toDoubleOrNull() ?: 12.0
                            ) {
                                showAddProductDialog = false
                            }
                        }
                    },
                    onSecondary = { showAddProductDialog = false }
                )
            }
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(value = pName, onValueChange = { pName = it }, label = { Text("Medicine Name *") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = pCode, onValueChange = { pCode = it }, label = { Text("Product / Barcode") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = pGeneric, onValueChange = { pGeneric = it }, label = { Text("Generic Name / Salt") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = pUnit, onValueChange = { pUnit = it }, label = { Text("Unit") }, modifier = Modifier.weight(1f), singleLine = true, shape = RoundedCornerShape(12.dp))
                    OutlinedTextField(value = pCategory, onValueChange = { pCategory = it }, label = { Text("Category") }, modifier = Modifier.weight(1f), singleLine = true, shape = RoundedCornerShape(12.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = pCostPrice, onValueChange = { pCostPrice = it }, label = { Text("Purchase (₹)") }, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, shape = RoundedCornerShape(12.dp))
                    OutlinedTextField(value = pSellPrice, onValueChange = { pSellPrice = it }, label = { Text("MRP (₹) *") }, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, shape = RoundedCornerShape(12.dp))
                }
            }
        }
    }

    // Add Batch Sheet
    if (showAddBatchDialogForProduct != null) {
        val prod = showAddBatchDialogForProduct!!
        var bNum by remember { mutableStateOf("") }
        var bExpMonths by remember { mutableStateOf("12") }
        var bCost by remember { mutableStateOf(prod.purchasePrice.toString()) }
        var bMrp by remember { mutableStateOf(prod.sellingPrice.toString()) }
        var bQty by remember { mutableStateOf("10") }

        MinimalBottomSheet(
            title = "Add Batch",
            subtitle = prod.name,
            onDismiss = { showAddBatchDialogForProduct = null },
            footer = {
                MinimalActionRow(
                    primaryLabel = "Add Batch",
                    primaryEnabled = bNum.isNotBlank(),
                    onPrimary = {
                        val months = bExpMonths.toIntOrNull() ?: 12
                        val expDate = System.currentTimeMillis() + (months.toLong() * 30 * 24 * 60 * 60 * 1000)
                        if (bNum.isNotBlank()) {
                            onAddBatch(
                                prod.id,
                                bNum.trim(),
                                expDate,
                                bCost.toDoubleOrNull() ?: 0.0,
                                bMrp.toDoubleOrNull() ?: prod.sellingPrice,
                                bQty.toIntOrNull() ?: 0
                            ) {
                                showAddBatchDialogForProduct = null
                            }
                        }
                    },
                    onSecondary = { showAddBatchDialogForProduct = null }
                )
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = bNum, onValueChange = { bNum = it }, label = { Text("Batch Number *") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = bExpMonths, onValueChange = { bExpMonths = it }, label = { Text("Expiry (Months from now)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = bQty, onValueChange = { bQty = it }, label = { Text("Initial Qty") }, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, shape = RoundedCornerShape(12.dp))
                    OutlinedTextField(value = bMrp, onValueChange = { bMrp = it }, label = { Text("MRP (₹)") }, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, shape = RoundedCornerShape(12.dp))
                }
            }
        }
    }

    // Stock Adjustment Sheet
    if (showAdjustmentDialogForBatch != null) {
        val (prod, batch) = showAdjustmentDialogForBatch!!
        var adjustmentQty by remember { mutableStateOf("") }
        var isAddition by remember { mutableStateOf(true) }
        var reason by remember { mutableStateOf("Physical inventory check count") }

        MinimalBottomSheet(
            title = "Adjust Stock",
            subtitle = "${prod.name} · Batch ${batch.batchNumber}",
            onDismiss = { showAdjustmentDialogForBatch = null },
            footer = {
                MinimalActionRow(
                    primaryLabel = "Apply Adjustment",
                    primaryEnabled = (adjustmentQty.toIntOrNull() ?: 0) > 0,
                    onPrimary = {
                        val qty = adjustmentQty.toIntOrNull() ?: 0
                        val delta = if (isAddition) qty else -qty
                        if (delta != 0) {
                            onStockAdjustment(prod.id, batch.id, delta, reason) {
                                showAdjustmentDialogForBatch = null
                            }
                        }
                    },
                    onSecondary = { showAdjustmentDialogForBatch = null }
                )
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Current batch quantity: ${batch.quantity}", style = MaterialTheme.typography.titleSmall, color = OnSurface)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = isAddition,
                        onClick = { isAddition = true },
                        label = { Text("+ Increase") },
                        shape = RoundedCornerShape(10.dp)
                    )
                    FilterChip(
                        selected = !isAddition,
                        onClick = { isAddition = false },
                        label = { Text("- Decrease") },
                        shape = RoundedCornerShape(10.dp)
                    )
                }

                OutlinedTextField(
                    value = adjustmentQty,
                    onValueChange = { adjustmentQty = it },
                    label = { Text("Quantity Units") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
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
}
