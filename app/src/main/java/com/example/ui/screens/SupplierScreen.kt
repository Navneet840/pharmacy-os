package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.BorderStroke
import com.example.domain.models.ExportFileRecord
import com.example.domain.models.ExportFormatChoice
import com.example.domain.models.ExportScope
import com.example.domain.models.ExportStatusFilter
import com.example.domain.models.Purchase
import com.example.domain.models.Supplier
import com.example.domain.models.SupplierPayment
import com.example.ui.components.MinimalActionRow
import com.example.ui.components.MinimalBottomSheet
import com.example.ui.components.PharmacyBadgePill
import com.example.ui.components.PharmacyCard
import com.example.ui.components.PharmacyEmptyStateCard
import com.example.ui.components.PharmacySearchField
import com.example.ui.components.PharmacySegmentedTabs
import com.example.ui.components.PharmacyWellCard
import com.example.ui.components.QuickExportBottomSheet
import com.example.ui.components.SelectableExportTarget
import com.example.ui.theme.*
import com.example.util.FeedbackEngine
import com.example.viewmodel.MutationState
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.*

private data class SupplierSettlementToast(
    val supplierName: String,
    val paidAmount: Double,
    val remainingBalance: Double
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SupplierScreen(
    suppliers: List<Supplier>,
    supplierPayments: List<SupplierPayment>,
    purchases: List<Purchase> = emptyList(),
    mutationState: MutationState,
    onAddSupplier: (name: String, phone: String, email: String, address: String, gstin: String, contactPerson: String, drugLicenseNumber: String, placeOfSupply: String, onSuccess: () -> Unit) -> Unit,
    onUpdateSupplier: (supplierId: String, name: String, phone: String, email: String, address: String, gstin: String, contactPerson: String, drugLicenseNumber: String, placeOfSupply: String, onSuccess: () -> Unit) -> Unit = { _, _, _, _, _, _, _, _, _, _ -> },
    onRecordSupplierPayment: (supplierId: String, supplierName: String, purchaseId: String?, amount: Double, paymentMethod: String, reference: String, onSuccess: () -> Unit) -> Unit,
    onNavigateBack: () -> Unit,
    onClearMutationState: () -> Unit,
    isExporting: Boolean = false,
    onExport: (ExportScope, ExportStatusFilter, ExportFormatChoice, String?, String?, (Result<List<ExportFileRecord>>) -> Unit) -> Unit = { _, _, _, _, _, _ -> },
    onOpenPurchaseInvoice: (Purchase) -> Unit = {},
    onPayUnlinkedPurchase: (Purchase) -> Unit = {},
    onLoadOlderUnpaidBills: (supplierId: String, onDone: (Int) -> Unit) -> Unit = { _, cb -> cb(0) }
) {
    // 0: Pending Payables, 1: All Distributors, 2: Payments
    var selectedTab by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedSupplierId by remember { mutableStateOf<String?>(null) }
    var showAddSupplierDialog by remember { mutableStateOf(false) }
    var editingSupplier by remember { mutableStateOf<Supplier?>(null) }
    var showPaymentDialogForSupplierId by remember { mutableStateOf<String?>(null) }
    var paymentTargetPurchase by remember { mutableStateOf<Purchase?>(null) }
    var settlementToast by remember { mutableStateOf<SupplierSettlementToast?>(null) }
    var exportSheetTarget by remember { mutableStateOf<Pair<String?, String?>?>(null) }
    var showExportSheet by remember { mutableStateOf(false) }

    LaunchedEffect(settlementToast) {
        if (settlementToast != null) {
            delay(4000)
            settlementToast = null
        }
    }

    val pendingSuppliers = remember(suppliers) {
        suppliers.filter { it.balance >= 0.01 }.sortedByDescending { it.balance }
    }

    val filteredSuppliers = remember(suppliers, pendingSuppliers, searchQuery, selectedTab) {
        val base = if (selectedTab == 0) pendingSuppliers else suppliers
        if (searchQuery.isBlank()) base
        else base.filter {
            it.name.contains(searchQuery, ignoreCase = true) ||
                it.phone.contains(searchQuery, ignoreCase = true)
        }
    }

    val totalPayables = remember(suppliers) { suppliers.sumOf { if (it.balance >= 0.01) it.balance else 0.0 } }
    val unlinkedDuePurchases = remember(purchases, suppliers) {
        val knownSuppIds = suppliers.map { it.id }.toSet()
        purchases.filter { p ->
            val hasLinkedSupp = p.supplierId.isNotBlank() && p.supplierId in knownSuppIds
            !hasLinkedSupp && p.outstanding >= 0.01
        }.sortedByDescending { it.purchaseDate }
    }
    val animatedTotalPayables by animateFloatAsState(
        targetValue = totalPayables.toFloat(),
        animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
        label = "supplier_payables_roll"
    )
    val pendingCount = pendingSuppliers.size

    val selectedSupplier = remember(suppliers, selectedSupplierId) {
        selectedSupplierId?.let { id -> suppliers.find { it.id == id } }
    }
    val paymentTargetSupplier = remember(suppliers, showPaymentDialogForSupplierId) {
        showPaymentDialogForSupplierId?.let { id -> suppliers.find { it.id == id } }
    }

    Scaffold(
        containerColor = Background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Suppliers", style = MaterialTheme.typography.titleLarge, color = OnBackground)
                        Text(
                            text = if (pendingCount > 0) "$pendingCount distributors with open dues" else "All supplier balances settled",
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
                actions = {
                    IconButton(
                        onClick = {
                            FeedbackEngine.tap()
                            exportSheetTarget = null to null
                            showExportSheet = true
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            Icons.Outlined.FileDownload,
                            contentDescription = "Export Suppliers PDF or CSV",
                            tint = Primary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Background)
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    FeedbackEngine.tap()
                    showAddSupplierDialog = true
                },
                containerColor = Primary,
                contentColor = OnPrimary,
                shape = RoundedCornerShape(16.dp),
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Add Supplier", style = MaterialTheme.typography.labelLarge) }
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
                options = listOf("Pending ($pendingCount)", "All (${suppliers.size})", "Payments (${supplierPayments.size})"),
                selectedIndex = selectedTab,
                onSelect = { selectedTab = it },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )

            // Psychological Closure Banner on Payout
            AnimatedVisibility(
                visible = settlementToast != null,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                settlementToast?.let { toast ->
                    val settled = toast.remainingBalance < 0.01
                    PharmacyWellCard(
                        containerColor = SuccessBg,
                        borderColor = Success.copy(alpha = 0.4f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(Success.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = Success,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Paid ₹${"%,.2f".format(toast.paidAmount)} to ${toast.supplierName}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = OnBackground
                                )
                                Text(
                                    text = if (settled) "Payable cleared & removed from pending"
                                    else "Remaining payable: ₹${"%,.2f".format(toast.remainingBalance)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Success
                                )
                            }
                            IconButton(
                                onClick = {
                                    FeedbackEngine.tick()
                                    settlementToast = null
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = "Dismiss", tint = OnSurfaceVariant, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }

            if (selectedTab == 0 || selectedTab == 1) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item(key = "summary_card") {
                        PharmacyCard(
                            borderColor = if (totalPayables >= 0.01) Warning.copy(alpha = 0.5f) else Success.copy(alpha = 0.45f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        "Outstanding Payables",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = OnSurfaceVariant
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "₹${"%,.2f".format(animatedTotalPayables.toDouble())}",
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = if (totalPayables >= 0.01) Warning else Success
                                    )
                                }
                                PharmacyBadgePill(
                                    text = if (pendingCount > 0) "$pendingCount pending" else "All paid",
                                    containerColor = if (pendingCount > 0) PurchaseBg else SuccessBg,
                                    contentColor = if (pendingCount > 0) PurchaseContent else Success
                                )
                            }
                        }
                    }

                    item(key = "search_bar") {
                        PharmacySearchField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = "Search supplier by name or phone"
                        )
                    }

                    if (selectedTab == 0 && unlinkedDuePurchases.isNotEmpty() && searchQuery.isBlank()) {
                        item(key = "unlinked_due_purchases") {
                            val dateFmtUnlinked = remember { SimpleDateFormat("dd MMM", Locale.getDefault()) }
                            PharmacyWellCard(
                                containerColor = WarningBg,
                                borderColor = Warning.copy(alpha = 0.4f)
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Unlinked Udhar Bills (${unlinkedDuePurchases.size})",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = Warning
                                    )
                                    unlinkedDuePurchases.take(5).forEach { p ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                                Text(
                                                    text = "${p.invoiceNumber} · ${p.supplierName.ifBlank { "General Supplier" }}",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = OnBackground,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "${dateFmtUnlinked.format(Date(p.purchaseDate))} · Udhar ₹${"%,.2f".format(p.outstanding)}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = Error
                                                )
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                FilledTonalButton(
                                                    onClick = {
                                                        FeedbackEngine.tap()
                                                        onPayUnlinkedPurchase(p)
                                                    },
                                                    shape = RoundedCornerShape(10.dp),
                                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                    modifier = Modifier
                                                        .defaultMinSize(minHeight = 48.dp)
                                                        .testTag("supplier_unlinked_pay_btn_${p.id}")
                                                ) {
                                                    Text("Pay", style = MaterialTheme.typography.labelMedium)
                                                }
                                                OutlinedButton(
                                                    onClick = {
                                                        FeedbackEngine.tap()
                                                        onOpenPurchaseInvoice(p)
                                                    },
                                                    shape = RoundedCornerShape(10.dp),
                                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                                ) {
                                                    Text("Invoice", style = MaterialTheme.typography.labelMedium)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (filteredSuppliers.isEmpty()) {
                        item(key = "empty_state") {
                            val isAllSettledInPending = suppliers.isNotEmpty() && selectedTab == 0 && searchQuery.isBlank()
                            PharmacyEmptyStateCard(
                                icon = if (isAllSettledInPending) Icons.Outlined.TaskAlt else Icons.Outlined.LocalShipping,
                                title = when {
                                    suppliers.isEmpty() && searchQuery.isBlank() -> "No suppliers added yet"
                                    isAllSettledInPending -> "All supplier dues paid"
                                    else -> "No matching suppliers"
                                },
                                subtitle = when {
                                    suppliers.isEmpty() && searchQuery.isBlank() -> "Tap Add Supplier below to add your first medicine distributor."
                                    isAllSettledInPending -> "No pending distributor invoices remain."
                                    else -> "Try another search or add a new supplier."
                                },
                                iconTint = if (isAllSettledInPending) Success else Primary,
                                iconBackground = if (isAllSettledInPending) SuccessBg else PrimaryContainer,
                                actionLabel = if (isAllSettledInPending) "View all ${suppliers.size} suppliers" else null,
                                onAction = if (isAllSettledInPending) ({ selectedTab = 1 }) else null
                            )
                        }
                    } else {
                        items(filteredSuppliers, key = { it.id }) { supp ->
                            val initial = supp.name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "S"
                            val hasDue = supp.balance >= 0.01
                            PharmacyCard(
                                borderColor = if (hasDue) Warning.copy(alpha = 0.45f) else Outline,
                                modifier = Modifier.animateItem(),
                                onClick = {
                                    FeedbackEngine.tap()
                                    selectedSupplierId = supp.id
                                }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        color = if (hasDue) PurchaseBg else SuccessBg,
                                        shape = CircleShape,
                                        border = BorderStroke(1.dp, (if (hasDue) PurchaseContent else Success).copy(alpha = 0.25f)),
                                        modifier = Modifier.size(44.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                initial,
                                                style = MaterialTheme.typography.titleMedium,
                                                color = if (hasDue) PurchaseContent else Success
                                            )
                                        }
                                    }

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = supp.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = OnBackground,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = supp.phone.ifEmpty { "No phone listed" },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = OnSurfaceVariant
                                        )
                                        val metaLine = listOfNotNull(
                                            supp.drugLicenseNumber.takeIf { it.isNotBlank() }?.let { "DL: $it" },
                                            supp.gstin.takeIf { it.isNotBlank() }?.let { "GSTIN: $it" }
                                        ).joinToString(" · ")
                                        if (metaLine.isNotBlank()) {
                                            Text(
                                                text = metaLine,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Primary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            text = "₹${"%,.2f".format(if (hasDue) supp.balance else 0.0)}",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = if (hasDue) Warning else Success
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                        if (hasDue) {
                                            FilledTonalButton(
                                                onClick = {
                                                    FeedbackEngine.tap()
                                                    showPaymentDialogForSupplierId = supp.id
                                                },
                                                colors = ButtonDefaults.filledTonalButtonColors(
                                                    containerColor = PrimaryContainer,
                                                    contentColor = OnPrimaryContainer
                                                ),
                                                shape = RoundedCornerShape(10.dp),
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                            ) {
                                                Text("Pay Dues", style = MaterialTheme.typography.labelMedium)
                                            }
                                        } else {
                                            PharmacyBadgePill(
                                                text = "Settled",
                                                containerColor = SuccessBg,
                                                contentColor = Success
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                if (supplierPayments.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        PharmacyEmptyStateCard(
                            icon = Icons.Outlined.Payments,
                            title = "No supplier payments yet",
                            subtitle = "Payouts made to medicine distributors will appear in this log."
                        )
                    }
                } else {
                    val sdf = remember { SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()) }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(supplierPayments, key = { it.id }) { pay ->
                            val dateStr = sdf.format(Date(pay.timestamp))
                            PharmacyCard(modifier = Modifier.animateItem()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(pay.supplierName, style = MaterialTheme.typography.titleMedium, color = OnBackground)
                                        Text("${pay.paymentMethod} • $dateStr", style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                                        if (pay.reference.isNotBlank()) {
                                            Text("Ref: ${pay.reference}", style = MaterialTheme.typography.labelSmall, color = OnSurfaceVariant)
                                        }
                                    }
                                    PharmacyBadgePill(
                                        text = "₹${"%,.2f".format(pay.amount)}",
                                        containerColor = SuccessBg,
                                        contentColor = Success
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Live Supplier Detail Sheet
    selectedSupplier?.let { supp ->
        val hasDue = supp.balance >= 0.01
        val suppPurchases = remember(purchases, supp.id, supp.name) {
            purchases.filter {
                it.supplierId == supp.id ||
                    (it.supplierId.isBlank() && it.supplierName.equals(supp.name, ignoreCase = true))
            }.sortedByDescending { it.purchaseDate }
        }
        val suppPays = remember(supplierPayments, supp.id, supp.name) {
            supplierPayments.filter {
                it.supplierId == supp.id ||
                    (it.supplierId.isBlank() && it.supplierName.equals(supp.name, ignoreCase = true))
            }.sortedByDescending { it.timestamp }
        }
        val dateFmt = remember { SimpleDateFormat("dd MMM yyyy", Locale.getDefault()) }

        MinimalBottomSheet(
            title = supp.name,
            subtitle = supp.phone.ifEmpty { "No phone number" },
            onDismiss = { selectedSupplierId = null },
            headerTrailing = {
                TextButton(
                    onClick = {
                        FeedbackEngine.tap()
                        selectedSupplierId = null
                        editingSupplier = supp
                    },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("edit_supplier_btn")
                ) {
                    Text("Edit", style = MaterialTheme.typography.labelLarge, color = Primary)
                }
            },
            footer = {
                if (hasDue) {
                    MinimalActionRow(
                        primaryLabel = "Pay Dues",
                        onPrimary = {
                            FeedbackEngine.tap()
                            selectedSupplierId = null
                            paymentTargetPurchase = null
                            showPaymentDialogForSupplierId = supp.id
                        },
                        secondaryLabel = "Close",
                        onSecondary = { selectedSupplierId = null }
                    )
                } else {
                    MinimalActionRow(
                        primaryLabel = "Done",
                        onPrimary = { selectedSupplierId = null },
                        secondaryLabel = null,
                        onSecondary = null
                    )
                }
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (supp.contactPerson.isNotBlank()) {
                    Text("Contact: ${supp.contactPerson}", style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                }
                if (supp.address.isNotBlank()) {
                    Text(supp.address, style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                }
                if (supp.drugLicenseNumber.isNotBlank() || supp.gstin.isNotBlank() || supp.placeOfSupply.isNotBlank()) {
                    val badges = listOfNotNull(
                        supp.drugLicenseNumber.takeIf { it.isNotBlank() }?.let { "DL No: $it" },
                        supp.gstin.takeIf { it.isNotBlank() }?.let { "GSTIN: $it" },
                        supp.placeOfSupply.takeIf { it.isNotBlank() }?.let { "Place: $it" }
                    ).joinToString(" · ")
                    Text(badges, style = MaterialTheme.typography.labelSmall, color = Primary)
                }
                PharmacyWellCard(
                    containerColor = if (hasDue) WarningBg else SuccessBg,
                    borderColor = (if (hasDue) Warning else Success).copy(alpha = 0.35f)
                ) {
                    Text(
                        text = if (hasDue) "Outstanding Udhar / Payable: ₹${"%,.2f".format(supp.balance)}" else "Settled (₹0.00 payable)",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (hasDue) Warning else Success,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
                HorizontalDivider(color = OutlineSubtle)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Purchase Bills (${suppPurchases.size})", style = MaterialTheme.typography.labelMedium, color = OnSurfaceVariant)
                    if (hasDue) {
                        var loadingOlder by remember(supp.id) { mutableStateOf(false) }
                        var olderLoadedNote by remember(supp.id) { mutableStateOf<String?>(null) }
                        TextButton(
                            onClick = {
                                if (!loadingOlder) {
                                    loadingOlder = true
                                    olderLoadedNote = null
                                    onLoadOlderUnpaidBills(supp.id) { count ->
                                        loadingOlder = false
                                        olderLoadedNote = if (count > 0) "Synced $count unpaid" else "All synced"
                                    }
                                }
                            },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("supplier_load_older_unpaid_btn")
                        ) {
                            Text(
                                olderLoadedNote ?: if (loadingOlder) "Loading..." else "Load Older Unpaid",
                                style = MaterialTheme.typography.labelSmall,
                                color = Primary
                            )
                        }
                    }
                }
                if (suppPurchases.isEmpty()) {
                    Text("No bills yet", style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                } else {
                    suppPurchases.forEach { p ->
                        Surface(
                            onClick = {
                                FeedbackEngine.tap()
                                selectedSupplierId = null
                                onOpenPurchaseInvoice(p)
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = SurfaceWell,
                            border = BorderStroke(1.dp, OutlineSubtle),
                            modifier = Modifier.fillMaxWidth().testTag("supplier_purchase_row_${p.id}")
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(p.invoiceNumber, style = MaterialTheme.typography.titleSmall, color = OnBackground)
                                    Text(
                                        "${dateFmt.format(Date(p.purchaseDate))} · ${p.paymentMethod}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = OnSurfaceVariant
                                    )
                                    Text(
                                        if (p.outstanding > 0.01) "₹${"%,.2f".format(p.totalAmount)} · Udhar ₹${"%,.2f".format(p.outstanding)}"
                                        else "₹${"%,.2f".format(p.totalAmount)} · PAID",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (p.outstanding > 0.01) Warning else Success,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (p.outstanding > 0.01) {
                                        FilledTonalButton(
                                            onClick = {
                                                FeedbackEngine.tap()
                                                selectedSupplierId = null
                                                paymentTargetPurchase = p
                                                showPaymentDialogForSupplierId = supp.id
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            modifier = Modifier
                                                .defaultMinSize(minHeight = 48.dp)
                                                .testTag("supplier_bill_pay_btn_${p.id}")
                                        ) {
                                            Text("Pay", style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            FeedbackEngine.tap()
                                            selectedSupplierId = null
                                            onOpenPurchaseInvoice(p)
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("supplier_bill_invoice_btn_${p.id}")
                                    ) {
                                        Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Invoice", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(color = Outline)
                Text("Recent Payouts (${suppPays.size})", style = MaterialTheme.typography.labelMedium, color = OnSurfaceVariant)
                if (suppPays.isEmpty()) {
                    Text("No payouts recorded", style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                } else {
                    suppPays.take(5).forEach { p ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${p.paymentMethod} · ${dateFmt.format(Date(p.timestamp))}", style = MaterialTheme.typography.bodySmall)
                            Text(
                                "₹${"%,.2f".format(p.amount)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Success,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                HorizontalDivider(color = Outline)
                OutlinedButton(
                    onClick = {
                        FeedbackEngine.tap()
                        selectedSupplierId = null
                        exportSheetTarget = supp.id to supp.name
                        showExportSheet = true
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(Icons.Outlined.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Export ${supp.name} Statement", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }

    if (showExportSheet) {
        val (targetId, targetName) = exportSheetTarget ?: (null to null)
        QuickExportBottomSheet(
            initialScope = ExportScope.SUPPLIERS,
            initialTargetId = targetId,
            initialTargetName = targetName,
            availableTargets = remember(suppliers) {
                suppliers.map { SelectableExportTarget(it.id, it.name, it.phone) }
            },
            customers = emptyList(),
            customerPayments = emptyList(),
            suppliers = suppliers,
            supplierPayments = supplierPayments,
            sales = emptyList(),
            purchases = purchases,
            isExporting = isExporting,
            onExport = onExport,
            onDismiss = { showExportSheet = false }
        )
    }

    if (showAddSupplierDialog || editingSupplier != null) {
        val editing = editingSupplier
        var sName by remember(editing?.id, showAddSupplierDialog) { mutableStateOf(editing?.name ?: "") }
        var sContact by remember(editing?.id, showAddSupplierDialog) { mutableStateOf(editing?.contactPerson ?: "") }
        var sPhone by remember(editing?.id, showAddSupplierDialog) { mutableStateOf(editing?.phone ?: "") }
        var sEmail by remember(editing?.id, showAddSupplierDialog) { mutableStateOf(editing?.email ?: "") }
        var sAddress by remember(editing?.id, showAddSupplierDialog) { mutableStateOf(editing?.address ?: "") }
        var sGstin by remember(editing?.id, showAddSupplierDialog) { mutableStateOf(editing?.gstin ?: "") }
        var sDlNo by remember(editing?.id, showAddSupplierDialog) { mutableStateOf(editing?.drugLicenseNumber ?: "") }
        var sPlace by remember(editing?.id, showAddSupplierDialog) { mutableStateOf(editing?.placeOfSupply ?: "") }

        val dismissForm = {
            showAddSupplierDialog = false
            editingSupplier = null
        }

        MinimalBottomSheet(
            title = if (editing == null) "Add Supplier" else "Edit Supplier",
            onDismiss = dismissForm,
            footer = {
                MinimalActionRow(
                    primaryLabel = if (editing == null) "Save" else "Update",
                    primaryEnabled = sName.isNotBlank() && !mutationState.isLoading,
                    primaryLoading = mutationState.isLoading,
                    onPrimary = {
                        if (sName.isNotBlank()) {
                            if (editing == null) {
                                onAddSupplier(
                                    sName.trim(), sPhone.trim(), sEmail.trim(), sAddress.trim(),
                                    sGstin.trim(), sContact.trim(), sDlNo.trim(), sPlace.trim()
                                ) {
                                    FeedbackEngine.itemAdded()
                                    showAddSupplierDialog = false
                                    selectedTab = 1
                                }
                            } else {
                                onUpdateSupplier(
                                    editing.id, sName.trim(), sPhone.trim(), sEmail.trim(), sAddress.trim(),
                                    sGstin.trim(), sContact.trim(), sDlNo.trim(), sPlace.trim()
                                ) {
                                    FeedbackEngine.itemAdded()
                                    editingSupplier = null
                                }
                            }
                        } else {
                            FeedbackEngine.error()
                        }
                    },
                    onSecondary = dismissForm
                )
            }
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(value = sName, onValueChange = { sName = it }, label = { Text("Agency / Supplier Name *") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = sContact, onValueChange = { sContact = it }, label = { Text("Contact Person") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f))
                    OutlinedTextField(value = sPhone, onValueChange = { sPhone = it }, label = { Text("Phone Number") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = sAddress, onValueChange = { sAddress = it }, label = { Text("City / Address") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = sGstin, onValueChange = { sGstin = it }, label = { Text("GSTIN (Optional)") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f))
                    OutlinedTextField(value = sDlNo, onValueChange = { sDlNo = it }, label = { Text("Drug Licence No.") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f).testTag("supplier_dl_no_input"))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = sPlace, onValueChange = { sPlace = it }, label = { Text("Place of Supply") }, placeholder = { Text("Maharashtra (27)") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f))
                    OutlinedTextField(value = sEmail, onValueChange = { sEmail = it }, label = { Text("Email (Optional)") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f))
                }
            }
        }
    }

    paymentTargetSupplier?.let { supp ->
        val targetPurchase = paymentTargetPurchase
        val targetDue = targetPurchase?.outstanding ?: supp.balance
        var payAmount by remember(supp.id, targetPurchase?.id) { mutableStateOf("%.2f".format(Locale.US, targetDue)) }
        var payMode by remember { mutableStateOf("Bank Transfer") }
        var payRef by remember { mutableStateOf("") }

        val enteredAmount = payAmount.toDoubleOrNull() ?: 0.0
        val projectedRemaining = (supp.balance - enteredAmount).coerceAtLeast(0.0)
        val willSettle = enteredAmount > 0 && projectedRemaining < 0.01

        MinimalBottomSheet(
            title = "Pay Supplier",
            subtitle = if (targetPurchase != null) "${supp.name} · ${targetPurchase.invoiceNumber}" else supp.name,
            onDismiss = {
                showPaymentDialogForSupplierId = null
                paymentTargetPurchase = null
            },
            footer = {
                MinimalActionRow(
                    primaryLabel = if (willSettle) "Settle Payable" else "Record Payment",
                    primaryEnabled = enteredAmount > 0 && !mutationState.isLoading,
                    primaryLoading = mutationState.isLoading,
                    onPrimary = {
                        val amount = payAmount.toDoubleOrNull() ?: 0.0
                        if (amount > 0) {
                            val paidName = supp.name
                            val rem = (supp.balance - amount).coerceAtLeast(0.0)
                            onRecordSupplierPayment(supp.id, supp.name, targetPurchase?.id, amount, payMode, payRef) {
                                FeedbackEngine.paymentSuccess()
                                showPaymentDialogForSupplierId = null
                                paymentTargetPurchase = null
                                settlementToast = SupplierSettlementToast(
                                    supplierName = paidName,
                                    paidAmount = amount,
                                    remainingBalance = if (rem < 0.01) 0.0 else rem
                                )
                            }
                        } else {
                            FeedbackEngine.error()
                        }
                    },
                    onSecondary = {
                        showPaymentDialogForSupplierId = null
                        paymentTargetPurchase = null
                    }
                )
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PharmacyWellCard(
                    containerColor = WarningBg,
                    borderColor = Warning.copy(alpha = 0.35f)
                ) {
                    Text(
                        text = if (targetPurchase != null) {
                            "Bill Udhar: ₹${"%,.2f".format(targetDue)} (Supplier Total: ₹${"%,.2f".format(supp.balance)})"
                        } else {
                            "Outstanding: ₹${"%,.2f".format(supp.balance)}"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = Warning,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SuggestionChip(
                        onClick = {
                            FeedbackEngine.tick()
                            payAmount = "%.2f".format(Locale.US, targetDue)
                        },
                        label = { Text(if (targetPurchase != null) "Bill ₹${"%,.0f".format(targetDue)}" else "Full ₹${"%,.0f".format(supp.balance)}") }
                    )
                    if (targetPurchase != null && supp.balance > targetDue + 0.01) {
                        SuggestionChip(
                            onClick = {
                                FeedbackEngine.tick()
                                payAmount = "%.2f".format(Locale.US, supp.balance)
                            },
                            label = { Text("All Udhar ₹${"%,.0f".format(supp.balance)}") }
                        )
                    }
                    if (targetDue >= 20.0) {
                        val half = kotlin.math.round((targetDue / 2.0) * 100.0) / 100.0
                        SuggestionChip(
                            onClick = {
                                FeedbackEngine.tick()
                                payAmount = "%.2f".format(Locale.US, half)
                            },
                            label = { Text("Half ₹${"%,.0f".format(half)}") }
                        )
                    }
                }

                OutlinedTextField(
                    value = payAmount,
                    onValueChange = { payAmount = it },
                    label = { Text("Amount Paid (₹)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                if (enteredAmount > 0) {
                    PharmacyWellCard(
                        containerColor = if (willSettle) SuccessBg else SurfaceWell,
                        borderColor = if (willSettle) Success.copy(alpha = 0.35f) else OutlineSubtle
                    ) {
                        Text(
                            text = if (willSettle) {
                                "Payable will be fully cleared (₹0.00)"
                            } else {
                                "Remaining payable after payout: ₹${"%,.2f".format(projectedRemaining)}"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (willSettle) Success else OnSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Bank Transfer", "UPI", "Cash").forEach { mode ->
                        FilterChip(
                            selected = payMode == mode,
                            onClick = {
                                FeedbackEngine.tick()
                                payMode = mode
                            },
                            label = { Text(mode) },
                            shape = RoundedCornerShape(10.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = payRef,
                    onValueChange = { payRef = it },
                    label = { Text("Reference / UTR (Optional)") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
