package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.outlined.AssignmentReturn
import com.example.domain.models.*
import com.example.ui.components.MinimalActionRow
import com.example.ui.components.MinimalBottomSheet
import com.example.ui.components.PharmacyBadgePill
import com.example.ui.components.PharmacyCard
import com.example.ui.components.PharmacyEmptyStateCard
import com.example.ui.components.PharmacySegmentedTabs
import com.example.ui.components.pharmacyTextFieldColors
import com.example.ui.theme.*
import com.example.util.FeedbackEngine
import com.example.viewmodel.MutationState
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReturnsScreen(
    salesReturns: List<SalesReturn>,
    purchaseReturns: List<PurchaseReturn>,
    sales: List<Sale>,
    purchases: List<Purchase>,
    batches: List<Batch>,
    products: List<Product>,
    mutationState: MutationState,
    onSubmitSalesReturn: (saleId: String, items: List<Map<String, Any>>, reason: String, onSuccess: () -> Unit) -> Unit,
    onSubmitPurchaseReturn: (purchaseId: String, supplierId: String?, items: List<Map<String, Any>>, reason: String, onSuccess: () -> Unit) -> Unit,
    onNavigateBack: () -> Unit,
    onClearMutationState: () -> Unit
) {
    var selectedTab by remember { mutableStateOf(0) } // 0: Sales Returns, 1: Purchase Returns
    var showNewSalesReturnDialog by remember { mutableStateOf(false) }
    var showNewPurchaseReturnDialog by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = Background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Returns & Refunds", style = MaterialTheme.typography.titleLarge, color = OnBackground)
                        Text(
                            if (selectedTab == 0) "${salesReturns.size} customer refunds" else "${purchaseReturns.size} supplier returns",
                            style = MaterialTheme.typography.bodySmall,
                            color = OnSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            FeedbackEngine.tap()
                            onNavigateBack()
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = OnBackground)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Background)
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    FeedbackEngine.tap()
                    if (selectedTab == 0) showNewSalesReturnDialog = true
                    else showNewPurchaseReturnDialog = true
                },
                containerColor = Primary,
                contentColor = OnPrimary,
                shape = RoundedCornerShape(16.dp),
                icon = { Icon(Icons.Filled.AssignmentReturn, contentDescription = null) },
                text = {
                    Text(
                        if (selectedTab == 0) "Sales Return" else "Purchase Return",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Background)
                .padding(padding)
        ) {
            HorizontalDivider(color = OutlineSubtle, thickness = 1.dp)
            PharmacySegmentedTabs(
                options = listOf("Sales (${salesReturns.size})", "Purchases (${purchaseReturns.size})"),
                selectedIndex = selectedTab,
                onSelect = { selectedTab = it },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )

            val sdf = remember { SimpleDateFormat("dd MMM yyyy", Locale.getDefault()) }

            if (selectedTab == 0) {
                if (salesReturns.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        PharmacyEmptyStateCard(
                            icon = Icons.Outlined.AssignmentReturn,
                            title = "No customer returns yet",
                            subtitle = "Refunds and restocked items from customer bills will appear here.",
                            iconTint = Error,
                            iconBackground = ErrorBg,
                            actionLabel = if (sales.isNotEmpty()) "Record Sales Return" else null,
                            onAction = if (sales.isNotEmpty()) ({ showNewSalesReturnDialog = true }) else null
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(salesReturns, key = { it.id }) { ret ->
                            val dateStr = sdf.format(Date(ret.timestamp))
                            PharmacyCard(borderColor = Error.copy(alpha = 0.35f)) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(ret.invoiceNumber, style = MaterialTheme.typography.titleMedium, color = OnBackground)
                                            Text(dateStr, style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                                        }
                                        PharmacyBadgePill(
                                            text = "Refund ₹${"%,.2f".format(ret.totalRefund)}",
                                            containerColor = ErrorBg,
                                            contentColor = Error
                                        )
                                    }
                                    if (ret.reason.isNotBlank()) {
                                        Spacer(modifier = Modifier.height(8.dp))
                                        HorizontalDivider(color = OutlineSubtle)
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(ret.reason, style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                if (purchaseReturns.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        PharmacyEmptyStateCard(
                            icon = Icons.Outlined.AssignmentReturn,
                            title = "No supplier returns yet",
                            subtitle = "Damaged or near-expiry stock returned to distributors will appear here.",
                            iconTint = Warning,
                            iconBackground = WarningBg,
                            actionLabel = if (purchases.isNotEmpty()) "Record Purchase Return" else null,
                            onAction = if (purchases.isNotEmpty()) ({ showNewPurchaseReturnDialog = true }) else null
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(purchaseReturns, key = { it.id }) { ret ->
                            val dateStr = sdf.format(Date(ret.timestamp))
                            PharmacyCard(borderColor = Warning.copy(alpha = 0.35f)) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Bill #${ret.purchaseId.take(8)}", style = MaterialTheme.typography.titleMedium, color = OnBackground)
                                            Text(dateStr, style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                                        }
                                        PharmacyBadgePill(
                                            text = "₹${"%,.2f".format(ret.totalAmount)}",
                                            containerColor = WarningBg,
                                            contentColor = Warning
                                        )
                                    }
                                    if (ret.reason.isNotBlank()) {
                                        Spacer(modifier = Modifier.height(8.dp))
                                        HorizontalDivider(color = OutlineSubtle)
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(ret.reason, style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewSalesReturnDialog) {
        var selectedSale by remember { mutableStateOf<Sale?>(null) }
        var returnReason by remember { mutableStateOf("Damaged packaging / Customer return") }
        var selectedBatchToReturn by remember { mutableStateOf<Batch?>(null) }
        var returnQuantity by remember { mutableStateOf("1") }

        MinimalBottomSheet(
            title = "Sales Return",
            subtitle = "Refund & restock returned items",
            onDismiss = { showNewSalesReturnDialog = false },
            footer = {
                MinimalActionRow(
                    primaryLabel = "Process Refund",
                    primaryEnabled = selectedSale != null && selectedBatchToReturn != null && !mutationState.isLoading,
                    primaryLoading = mutationState.isLoading,
                    onPrimary = {
                        val sale = selectedSale
                        val batch = selectedBatchToReturn
                        val qty = returnQuantity.toIntOrNull() ?: 1
                        if (sale != null && batch != null && qty > 0) {
                            val itemsPayload = listOf(
                                mapOf(
                                    "batchId" to batch.id,
                                    "productId" to batch.productId,
                                    "quantity" to qty,
                                    "price" to batch.sellingPrice
                                )
                            )
                            onSubmitSalesReturn(sale.id, itemsPayload, returnReason) {
                                FeedbackEngine.paymentSuccess()
                                showNewSalesReturnDialog = false
                            }
                        } else {
                            FeedbackEngine.error()
                        }
                    },
                    onSecondary = { showNewSalesReturnDialog = false }
                )
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Select Invoice", style = MaterialTheme.typography.labelMedium, color = OnSurfaceVariant)
                if (sales.isEmpty()) {
                    Text("No invoices available", color = Error, style = MaterialTheme.typography.bodySmall)
                } else {
                    sales.take(4).forEach { sale ->
                        FilterChip(
                            selected = selectedSale?.id == sale.id,
                            onClick = {
                                FeedbackEngine.tick()
                                selectedSale = sale
                            },
                            label = { Text("${sale.invoiceNumber} (₹${"%,.2f".format(sale.totalAmount)})") },
                            shape = RoundedCornerShape(10.dp)
                        )
                    }
                }

                if (selectedSale != null) {
                    Text("Batch to Restock", style = MaterialTheme.typography.labelMedium, color = OnSurfaceVariant)
                    batches.take(3).forEach { b ->
                        FilterChip(
                            selected = selectedBatchToReturn?.id == b.id,
                            onClick = {
                                FeedbackEngine.tick()
                                selectedBatchToReturn = b
                            },
                            label = { Text("Batch ${b.batchNumber}") },
                            shape = RoundedCornerShape(10.dp)
                        )
                    }

                    OutlinedTextField(
                        value = returnQuantity,
                        onValueChange = { returnQuantity = it },
                        label = { Text("Quantity") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = returnReason,
                        onValueChange = { returnReason = it },
                        label = { Text("Reason") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

    if (showNewPurchaseReturnDialog) {
        var selectedPurchase by remember { mutableStateOf<Purchase?>(purchases.firstOrNull()) }
        var selectedBatchToReturn by remember { mutableStateOf<Batch?>(batches.firstOrNull { it.quantity > 0 }) }
        var returnQuantity by remember { mutableStateOf("2") }
        var returnReason by remember { mutableStateOf("Near-expiry / Transit damage") }

        MinimalBottomSheet(
            title = "Purchase Return",
            subtitle = "Return stock back to supplier",
            onDismiss = { showNewPurchaseReturnDialog = false },
            footer = {
                MinimalActionRow(
                    primaryLabel = "Submit Return",
                    primaryEnabled = selectedPurchase != null && selectedBatchToReturn != null && !mutationState.isLoading,
                    primaryLoading = mutationState.isLoading,
                    onPrimary = {
                        val pur = selectedPurchase
                        val batch = selectedBatchToReturn
                        val qty = returnQuantity.toIntOrNull() ?: 1
                        if (pur != null && batch != null && qty > 0) {
                            val itemsPayload = listOf(
                                mapOf(
                                    "batchId" to batch.id,
                                    "productId" to batch.productId,
                                    "quantity" to qty,
                                    "purchasePrice" to batch.purchasePrice
                                )
                            )
                            onSubmitPurchaseReturn(pur.id, pur.supplierId, itemsPayload, returnReason) {
                                FeedbackEngine.paymentSuccess()
                                showNewPurchaseReturnDialog = false
                            }
                        } else {
                            FeedbackEngine.error()
                        }
                    },
                    onSecondary = { showNewPurchaseReturnDialog = false }
                )
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Select Purchase Bill", style = MaterialTheme.typography.labelMedium, color = OnSurfaceVariant)
                if (purchases.isEmpty()) {
                    Text("No purchase bills available", color = Error, style = MaterialTheme.typography.bodySmall)
                } else {
                    purchases.take(4).forEach { pur ->
                        FilterChip(
                            selected = selectedPurchase?.id == pur.id,
                            onClick = {
                                FeedbackEngine.tick()
                                selectedPurchase = pur
                            },
                            label = { Text("${pur.invoiceNumber} (${pur.supplierName.take(16)})") },
                            shape = RoundedCornerShape(10.dp)
                        )
                    }
                }

                if (selectedPurchase != null) {
                    Text("Batch to Return", style = MaterialTheme.typography.labelMedium, color = OnSurfaceVariant)
                    batches.filter { it.quantity > 0 }.take(3).forEach { b ->
                        FilterChip(
                            selected = selectedBatchToReturn?.id == b.id,
                            onClick = {
                                FeedbackEngine.tick()
                                selectedBatchToReturn = b
                            },
                            label = { Text("Batch ${b.batchNumber} (Qty ${b.quantity})") },
                            shape = RoundedCornerShape(10.dp)
                        )
                    }

                    OutlinedTextField(
                        value = returnQuantity,
                        onValueChange = { returnQuantity = it },
                        label = { Text("Quantity") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = returnReason,
                        onValueChange = { returnReason = it },
                        label = { Text("Reason") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}
