package com.example.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.models.*
import com.example.ui.components.ExportedFileActionBanner
import com.example.ui.components.PharmacyBadgePill
import com.example.ui.components.PharmacyCard
import com.example.ui.components.PharmacyEmptyStateCard
import com.example.ui.components.PharmacyHeroCard
import com.example.ui.components.PharmacySegmentedTabs
import com.example.ui.components.PharmacyWellCard
import com.example.ui.components.SavedExportArchiveCard
import com.example.ui.components.openRecordInViewer
import com.example.ui.components.shareRecord
import com.example.ui.theme.*
import com.example.util.DuesEngine
import com.example.util.FeedbackEngine
import com.example.util.GstTaxEngine
import com.example.util.LedgerExportManager
import kotlinx.coroutines.launch
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportsScreen(
    sales: List<Sale>,
    purchases: List<Purchase>,
    products: List<Product>,
    batches: List<Batch>,
    customers: List<Customer>,
    suppliers: List<Supplier>,
    storeSettings: StoreSettings,
    onNavigateBack: () -> Unit,
    customerPayments: List<CustomerPayment> = emptyList(),
    supplierPayments: List<SupplierPayment> = emptyList(),
    exportArchive: List<ExportFileRecord> = emptyList(),
    isExporting: Boolean = false,
    onExport: (ExportScope, ExportStatusFilter, ExportFormatChoice, String?, String?, (Result<List<ExportFileRecord>>) -> Unit) -> Unit = { _, _, _, _, _, _ -> },
    onDeleteExport: (ExportFileRecord) -> Unit = {},
    onOpenSaleInvoice: (Sale) -> Unit = {},
    onOpenPurchaseInvoice: (Purchase) -> Unit = {},
    onCollectSaleDue: (Sale) -> Unit = {},
    onPayPurchaseUdhar: (Purchase) -> Unit = {},
    hasMoreOlderSales: Boolean = false,
    isLoadingOlderSales: Boolean = false,
    onLoadOlderSales: () -> Unit = {},
    hasMoreOlderPurchases: Boolean = false,
    isLoadingOlderPurchases: Boolean = false,
    onLoadOlderPurchases: () -> Unit = {}
) {
    // 0: Financial Overview, 1: Exports & Files
    var mainTab by remember { mutableIntStateOf(0) }
    var selectedTimeframe by remember { mutableIntStateOf(0) } // 0: Today, 1: This Month, 2: All Time

    // Export builder state
    var exportScope by remember { mutableStateOf(ExportScope.ALL_LEDGERS) }
    var exportStatus by remember { mutableStateOf(ExportStatusFilter.ALL) }
    var exportFormat by remember { mutableStateOf(ExportFormatChoice.BOTH) }
    var selectedTargetId by remember { mutableStateOf<String?>(null) }
    var selectedTargetName by remember { mutableStateOf<String?>(null) }
    var lastCreatedExports by remember { mutableStateOf<List<ExportFileRecord>?>(null) }
    var exportErrorMsg by remember { mutableStateOf<String?>(null) }
    var pendingSaveCopyRecord by remember { mutableStateOf<ExportFileRecord?>(null) }

    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    val saveCopyLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        val record = pendingSaveCopyRecord
        pendingSaveCopyRecord = null
        if (uri != null && record != null) {
            coroutineScope.launch {
                val res = LedgerExportManager.copyExportToUri(context, record, uri)
                if (res.isSuccess) {
                    FeedbackEngine.itemAdded()
                    Toast.makeText(context, "Saved copy to chosen folder", Toast.LENGTH_SHORT).show()
                } else {
                    FeedbackEngine.error()
                    Toast.makeText(context, res.exceptionOrNull()?.message ?: "Save failed", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val now = remember { System.currentTimeMillis() }
    val startOfTimeframe = remember(selectedTimeframe) {
        val cal = Calendar.getInstance()
        when (selectedTimeframe) {
            0 -> {
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                cal.timeInMillis
            }
            1 -> {
                cal.set(Calendar.DAY_OF_MONTH, 1)
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                cal.timeInMillis
            }
            else -> 0L
        }
    }

    val filteredSales = remember(sales, startOfTimeframe) { sales.filter { it.timestamp >= startOfTimeframe } }
    val filteredPurchases = remember(purchases, startOfTimeframe) { purchases.filter { it.timestamp >= startOfTimeframe } }

    val salesHsnRows = remember(filteredSales, products, storeSettings.taxRate) {
        GstTaxEngine.buildSalesHsnSummary(filteredSales, products, storeSettings.taxRate)
    }
    val purchaseHsnRows = remember(filteredPurchases, products, storeSettings.taxRate) {
        GstTaxEngine.buildPurchasesHsnSummary(filteredPurchases, products, storeSettings.taxRate)
    }
    var gstOverviewMode by remember { mutableIntStateOf(0) } // 0: Sales Output GST, 1: Purchase Input GST

    val totalSalesRevenue = remember(filteredSales) { filteredSales.sumOf { it.totalAmount } }
    val totalPurchasesCost = remember(filteredPurchases) { filteredPurchases.sumOf { it.totalAmount } }
    val totalStockValueCost = remember(batches) { batches.sumOf { it.quantity * it.purchasePrice } }
    val totalStockValueRetail = remember(batches) { batches.sumOf { it.quantity * it.sellingPrice } }
    val totalCustomerDues = remember(customers) { customers.sumOf { if (it.balance >= 0.01) it.balance else 0.0 } }
    val totalSupplierPayables = remember(suppliers) { suppliers.sumOf { if (it.balance >= 0.01) it.balance else 0.0 } }
    val lowStockCount = remember(products, storeSettings.lowStockThreshold) {
        products.count { it.totalStock in 1..storeSettings.lowStockThreshold }
    }
    val outOfStockCount = remember(products) { products.count { it.totalStock <= 0 } }
    val expiredBatchesCount = remember(batches) {
        batches.count { it.expiryDate in 1 until now && it.quantity > 0 }
    }

    val exportPreview = remember(
        exportScope, exportStatus, selectedTargetId, selectedTargetName,
        customers, customerPayments, suppliers, supplierPayments, sales, purchases,
        products, storeSettings.taxRate
    ) {
        LedgerExportManager.buildExportSnapshot(
            scope = exportScope,
            statusFilter = exportStatus,
            customers = customers,
            customerPayments = customerPayments,
            suppliers = suppliers,
            supplierPayments = supplierPayments,
            sales = sales,
            purchases = purchases,
            targetId = selectedTargetId,
            targetName = selectedTargetName,
            products = products,
            defaultTaxRate = storeSettings.taxRate
        )
    }

    Scaffold(
        containerColor = Background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            Surface(color = Surface, shadowElevation = 2.dp, tonalElevation = 0.dp) {
                Column {
                    TopAppBar(
                        title = {
                            Column {
                                Text("Reports & Exports", style = MaterialTheme.typography.titleLarge, color = OnBackground)
                                Text(
                                    if (mainTab == 0) "Financial & stock overview"
                                    else "${exportArchive.size} saved files on phone",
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
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                            }
                        },
                        actions = {
                            if (mainTab == 0) {
                                IconButton(
                                    onClick = {
                                        FeedbackEngine.tap()
                                        mainTab = 1
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Outlined.FileDownload, contentDescription = "Open Export Center", tint = Primary)
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = Surface)
                    )
                    HorizontalDivider(color = OutlineStrong, thickness = 1.dp)
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Background)
                .padding(padding)
        ) {
            PharmacySegmentedTabs(
                options = listOf("Overview", "Exports & Files (${exportArchive.size})"),
                selectedIndex = mainTab,
                onSelect = { mainTab = it },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )

            if (mainTab == 0) {
                // Timeframe Switcher
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("Today", "This Month", "All Time").forEachIndexed { index, label ->
                        ReportFilterChip(
                            selected = selectedTimeframe == index,
                            onClick = {
                                FeedbackEngine.tick()
                                selectedTimeframe = index
                            },
                            label = label
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item {
                        PharmacyHeroCard {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Bottom
                            ) {
                                Column {
                                    Text("Sales Revenue", style = MaterialTheme.typography.labelLarge, color = OnPrimary.copy(alpha = 0.85f))
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "₹${"%,.2f".format(totalSalesRevenue)}",
                                        style = MaterialTheme.typography.headlineMedium,
                                        color = OnPrimary,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Surface(
                                    color = OnPrimary.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, OnPrimary.copy(alpha = 0.28f))
                                ) {
                                    Text(
                                        text = "${filteredSales.size} bills",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = OnPrimary,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }

                    item {
                        PharmacyCard(
                            onClick = {
                                FeedbackEngine.tap()
                                mainTab = 1
                            },
                            containerColor = PrimaryContainer,
                            borderColor = Primary.copy(alpha = 0.45f)
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Outlined.FileDownload, contentDescription = null, tint = Primary)
                                    Column {
                                        Text("Export Paid & Pending PDF / CSV", style = MaterialTheme.typography.titleSmall, color = OnPrimaryContainer)
                                        Text("Save Khata, Suppliers & Bills to phone storage", style = MaterialTheme.typography.bodySmall, color = OnPrimaryContainer.copy(alpha = 0.8f))
                                    }
                                }
                                Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = Primary)
                            }
                        }
                    }

                    item {
                        PharmacyCard {
                            Column(modifier = Modifier.padding(18.dp)) {
                                Text("Inventory Valuation", style = MaterialTheme.typography.titleMedium, color = OnBackground)
                                Spacer(modifier = Modifier.height(12.dp))
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column {
                                        Text("At Cost Price", style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                                        Text("₹${"%,.2f".format(totalStockValueCost)}", style = MaterialTheme.typography.titleMedium, color = OnBackground, fontWeight = FontWeight.Bold)
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text("At Retail MRP", style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                                        Text("₹${"%,.2f".format(totalStockValueRetail)}", style = MaterialTheme.typography.titleMedium, color = Primary, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                PharmacyWellCard(
                                    containerColor = PrimaryContainer.copy(alpha = 0.65f),
                                    borderColor = Primary.copy(alpha = 0.3f),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text(
                                        text = "Estimated Gross Margin: ₹${"%,.2f".format(totalStockValueRetail - totalStockValueCost)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = OnPrimaryContainer,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                                    )
                                }
                            }
                        }
                    }

                    item {
                        PharmacyCard {
                            Column(modifier = Modifier.padding(18.dp)) {
                                Text("Purchases & Balances", style = MaterialTheme.typography.titleMedium, color = OnBackground)
                                Spacer(modifier = Modifier.height(12.dp))
                                ReportMetricRow("Inward Purchases (${filteredPurchases.size} bills)", "₹${"%,.2f".format(totalPurchasesCost)}", OnBackground)
                                HorizontalDivider(color = OutlineSubtle, modifier = Modifier.padding(vertical = 10.dp))
                                ReportMetricRow("Customer Receivables", "₹${"%,.2f".format(totalCustomerDues)}", if (totalCustomerDues > 0) Error else Success)
                                HorizontalDivider(color = OutlineSubtle, modifier = Modifier.padding(vertical = 10.dp))
                                ReportMetricRow("Supplier Payables", "₹${"%,.2f".format(totalSupplierPayables)}", if (totalSupplierPayables > 0) Warning else Success)
                            }
                        }
                    }

                    item {
                        val activeHsnRows = if (gstOverviewMode == 0) salesHsnRows else purchaseHsnRows
                        val totalTaxable = activeHsnRows.sumOf { it.taxableAmount }
                        val totalCgst = activeHsnRows.sumOf { it.cgstAmount }
                        val totalSgst = activeHsnRows.sumOf { it.sgstAmount }
                        val totalIgst = activeHsnRows.sumOf { it.igstAmount }
                        val totalGst = activeHsnRows.sumOf { it.taxAmount }

                        PharmacyCard {
                            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("HSN & GST Summary", style = MaterialTheme.typography.titleMedium, color = OnBackground)
                                        Text("MRP-inclusive GSTR tax breakdown", style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                                    }
                                    TextButton(
                                        onClick = {
                                            FeedbackEngine.tap()
                                            exportScope = ExportScope.HSN_GST
                                            selectedTargetId = null
                                            selectedTargetName = null
                                            mainTab = 1
                                        },
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("reports_export_hsn_button")
                                    ) {
                                        Icon(Icons.Outlined.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Export HSN", style = MaterialTheme.typography.labelMedium)
                                    }
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ReportFilterChip(
                                        selected = gstOverviewMode == 0,
                                        onClick = { FeedbackEngine.tick(); gstOverviewMode = 0 },
                                        label = "Sales GST (Output)",
                                        modifier = Modifier.testTag("gst_tab_sales")
                                    )
                                    ReportFilterChip(
                                        selected = gstOverviewMode == 1,
                                        onClick = { FeedbackEngine.tick(); gstOverviewMode = 1 },
                                        label = "Purchase GST (Input)",
                                        modifier = Modifier.testTag("gst_tab_purchases")
                                    )
                                }

                                if (activeHsnRows.isEmpty()) {
                                    Text(
                                        text = if (gstOverviewMode == 0) "No sales bills recorded in this timeframe." else "No purchase bills recorded in this timeframe.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = OnSurfaceVariant
                                    )
                                } else {
                                    PharmacyWellCard {
                                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text("Taxable Value", style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                                                Text("₹${"%,.2f".format(totalTaxable)}", style = MaterialTheme.typography.labelLarge, color = OnBackground)
                                            }
                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text("CGST + SGST", style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                                                Text("₹${"%,.2f".format(totalCgst)} + ₹${"%,.2f".format(totalSgst)}", style = MaterialTheme.typography.labelMedium, color = OnBackground)
                                            }
                                            if (totalIgst > 0.01) {
                                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                    Text("IGST (Inter-State)", style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                                                    Text("₹${"%,.2f".format(totalIgst)}", style = MaterialTheme.typography.labelMedium, color = OnBackground)
                                                }
                                            }
                                            HorizontalDivider(color = OutlineSubtle, modifier = Modifier.padding(vertical = 2.dp))
                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text("Total GST", style = MaterialTheme.typography.labelLarge, color = Primary)
                                                Text("₹${"%,.2f".format(totalGst)}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = Primary)
                                            }
                                        }
                                    }

                                    activeHsnRows.forEachIndexed { idx, row ->
                                        if (idx > 0) HorizontalDivider(color = OutlineSubtle)
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                                Text(
                                                    text = "HSN ${row.hsnCode} • ${GstTaxEngine.formatRate(row.gstRate)} GST",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = OnBackground
                                                )
                                                Text(
                                                    text = "${row.description} • ${row.billCount} bills • ${row.quantity} qty",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = OnSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "Taxable ₹${"%,.2f".format(row.taxableAmount)} • Gross ₹${"%,.2f".format(row.grossAmount)}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = OnSurfaceVariant
                                                )
                                            }
                                            Column(horizontalAlignment = Alignment.End) {
                                                Text(
                                                    text = "₹${"%,.2f".format(row.taxAmount)}",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Primary
                                                )
                                                Text(
                                                    text = if (row.igstAmount > 0.01 && row.cgstAmount < 0.01) {
                                                        "IGST"
                                                    } else {
                                                        "C+S ₹${"%,.0f".format(row.cgstAmount)}+₹${"%,.0f".format(row.sgstAmount)}"
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = OnSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item {
                        PharmacyCard {
                            Column(modifier = Modifier.padding(18.dp)) {
                                Text("Stock Health", style = MaterialTheme.typography.titleMedium, color = OnBackground)
                                Spacer(modifier = Modifier.height(12.dp))
                                ReportMetricRow("Low Stock Medicines", "$lowStockCount items", if (lowStockCount > 0) Warning else Success)
                                HorizontalDivider(color = OutlineSubtle, modifier = Modifier.padding(vertical = 10.dp))
                                ReportMetricRow("Out of Stock", "$outOfStockCount items", if (outOfStockCount > 0) Error else Success)
                                HorizontalDivider(color = OutlineSubtle, modifier = Modifier.padding(vertical = 10.dp))
                                ReportMetricRow("Expired Batches", "$expiredBatchesCount batches", if (expiredBatchesCount > 0) Error else Success)
                            }
                        }
                    }

                    item {
                        var registerMode by remember { mutableIntStateOf(0) } // 0 = Sales, 1 = Purchases
                        val dateFmt = remember { java.text.SimpleDateFormat("dd MMM", java.util.Locale.getDefault()) }
                        PharmacyCard {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text("Invoices Register", style = MaterialTheme.typography.titleMedium, color = OnBackground)
                                Text(
                                    "Tap any bill to open its Tax Invoice directly",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OnSurfaceVariant
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ReportFilterChip(
                                        selected = registerMode == 0,
                                        onClick = { registerMode = 0 },
                                        label = "Sales (${filteredSales.size})",
                                        modifier = Modifier.testTag("reports_register_sales_tab")
                                    )
                                    ReportFilterChip(
                                        selected = registerMode == 1,
                                        onClick = { registerMode = 1 },
                                        label = "Purchases (${filteredPurchases.size})",
                                        modifier = Modifier.testTag("reports_register_purchases_tab")
                                    )
                                }
                                if (registerMode == 0) {
                                    if (filteredSales.isEmpty()) {
                                        Text("No sales invoices in this timeframe.", style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                                    } else {
                                        filteredSales.take(15).forEachIndexed { idx, s ->
                                            if (idx > 0) HorizontalDivider(color = OutlineSubtle)
                                            val due = DuesEngine.getSaleDueAmount(s)
                                            val isReturned = s.status == "RETURNED"
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable {
                                                        FeedbackEngine.tap()
                                                        onOpenSaleInvoice(s)
                                                    }
                                                    .padding(vertical = 6.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                                    Text(s.invoiceNumber, style = MaterialTheme.typography.titleSmall, color = OnBackground)
                                                    Text(
                                                        "${s.customerName} · ${dateFmt.format(java.util.Date(s.timestamp))}",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = OnSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Column(horizontalAlignment = Alignment.End) {
                                                        Text("₹${"%,.2f".format(s.totalAmount)}", style = MaterialTheme.typography.labelLarge, color = OnBackground)
                                                        Text(
                                                            when {
                                                                isReturned -> "Returned"
                                                                due > 0.01 -> "Due ₹${"%,.0f".format(due)}"
                                                                else -> "Paid"
                                                            },
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = if (isReturned) OnSurfaceVariant else if (due > 0.01) Error else Success
                                                        )
                                                    }
                                                    if (!isReturned && due > 0.01) {
                                                        FilledTonalButton(
                                                            onClick = {
                                                                FeedbackEngine.tap()
                                                                onCollectSaleDue(s)
                                                            },
                                                            shape = RoundedCornerShape(10.dp),
                                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                            modifier = Modifier
                                                                .defaultMinSize(minHeight = 48.dp)
                                                                .testTag("reports_sale_collect_btn_${s.id}")
                                                        ) {
                                                            Text("Collect", style = MaterialTheme.typography.labelMedium)
                                                        }
                                                    }
                                                    OutlinedButton(
                                                        onClick = {
                                                            FeedbackEngine.tap()
                                                            onOpenSaleInvoice(s)
                                                        },
                                                        shape = RoundedCornerShape(10.dp),
                                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                        modifier = Modifier
                                                            .defaultMinSize(minHeight = 48.dp)
                                                            .testTag("reports_sale_invoice_btn_${s.id}")
                                                    ) {
                                                        Text("Invoice", style = MaterialTheme.typography.labelMedium)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    if (filteredPurchases.isEmpty()) {
                                        Text("No purchase invoices in this timeframe.", style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                                    } else {
                                        filteredPurchases.take(15).forEachIndexed { idx, p ->
                                            if (idx > 0) HorizontalDivider(color = OutlineSubtle)
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable {
                                                        FeedbackEngine.tap()
                                                        onOpenPurchaseInvoice(p)
                                                    }
                                                    .padding(vertical = 6.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                                    Text(p.invoiceNumber, style = MaterialTheme.typography.titleSmall, color = OnBackground)
                                                    Text(
                                                        "${p.supplierName} · ${dateFmt.format(java.util.Date(p.purchaseDate))}",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = OnSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Column(horizontalAlignment = Alignment.End) {
                                                        Text("₹${"%,.2f".format(p.totalAmount)}", style = MaterialTheme.typography.labelLarge, color = OnBackground)
                                                        Text(
                                                            if (p.outstanding > 0.01) "Udhar ₹${"%,.0f".format(p.outstanding)}" else "PAID",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = if (p.outstanding > 0.01) Warning else Success
                                                        )
                                                    }
                                                    if (p.outstanding > 0.01) {
                                                        FilledTonalButton(
                                                            onClick = {
                                                                FeedbackEngine.tap()
                                                                onPayPurchaseUdhar(p)
                                                            },
                                                            shape = RoundedCornerShape(10.dp),
                                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                            modifier = Modifier
                                                                .defaultMinSize(minHeight = 48.dp)
                                                                .testTag("reports_purchase_pay_btn_${p.id}")
                                                        ) {
                                                            Text("Pay", style = MaterialTheme.typography.labelMedium)
                                                        }
                                                    }
                                                    OutlinedButton(
                                                        onClick = {
                                                            FeedbackEngine.tap()
                                                            onOpenPurchaseInvoice(p)
                                                        },
                                                        shape = RoundedCornerShape(10.dp),
                                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                        modifier = Modifier
                                                            .defaultMinSize(minHeight = 48.dp)
                                                            .testTag("reports_purchase_invoice_btn_${p.id}")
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
                    }

                    if (hasMoreOlderSales || hasMoreOlderPurchases || isLoadingOlderSales || isLoadingOlderPurchases) {
                        item {
                            PharmacyWellCard {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        "Loaded ${sales.size} sales & ${purchases.size} purchases (live window shows latest 300).",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = OnSurfaceVariant
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (hasMoreOlderSales || isLoadingOlderSales) {
                                            OutlinedButton(
                                                onClick = {
                                                    FeedbackEngine.tap()
                                                    onLoadOlderSales()
                                                },
                                                enabled = !isLoadingOlderSales,
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier
                                                    .defaultMinSize(minHeight = 48.dp)
                                                    .testTag("reports_load_older_sales_btn")
                                            ) {
                                                if (isLoadingOlderSales) {
                                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                                    Spacer(Modifier.width(6.dp))
                                                }
                                                Text(if (isLoadingOlderSales) "Loading..." else "Load Older Sales")
                                            }
                                        }
                                        if (hasMoreOlderPurchases || isLoadingOlderPurchases) {
                                            OutlinedButton(
                                                onClick = {
                                                    FeedbackEngine.tap()
                                                    onLoadOlderPurchases()
                                                },
                                                enabled = !isLoadingOlderPurchases,
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier
                                                    .defaultMinSize(minHeight = 48.dp)
                                                    .testTag("reports_load_older_purchases_btn")
                                            ) {
                                                if (isLoadingOlderPurchases) {
                                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                                    Spacer(Modifier.width(6.dp))
                                                }
                                                Text(if (isLoadingOlderPurchases) "Loading..." else "Load Older Purchases")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Export Builder Card
                    item {
                        PharmacyCard(shape = RoundedCornerShape(20.dp)) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text("Create Export", style = MaterialTheme.typography.titleMedium, color = OnBackground)

                                Text("Ledger Scope", style = MaterialTheme.typography.labelMedium, color = OnSurfaceVariant)
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    ExportScope.entries.forEach { scope ->
                                        ReportFilterChip(
                                            selected = exportScope == scope,
                                            onClick = {
                                                FeedbackEngine.tick()
                                                exportScope = scope
                                                selectedTargetId = null
                                                selectedTargetName = null
                                                lastCreatedExports = null
                                                exportErrorMsg = null
                                            },
                                            label = scope.shortLabel
                                        )
                                    }
                                }

                                // Optional Particular Person / Supplier / Bill Filter
                                if (exportScope != ExportScope.ALL_LEDGERS && exportScope != ExportScope.HSN_GST) {
                                    val targetOptions: List<Pair<String, String>> = remember(exportScope, customers, suppliers, sales, purchases) {
                                        when (exportScope) {
                                            ExportScope.CUSTOMERS -> customers.map { it.id to it.name }
                                            ExportScope.SUPPLIERS -> suppliers.map { it.id to it.name }
                                            ExportScope.ALL_BILLS -> sales.map { it.id to "${it.invoiceNumber} (${it.customerName})" } +
                                                purchases.map { it.id to "${it.invoiceNumber} (${it.supplierName})" }
                                            ExportScope.ALL_LEDGERS, ExportScope.HSN_GST -> emptyList()
                                        }
                                    }
                                    if (targetOptions.isNotEmpty()) {
                                        Text(
                                            text = when (exportScope) {
                                                ExportScope.CUSTOMERS -> "Particular Customer (Optional)"
                                                ExportScope.SUPPLIERS -> "Particular Supplier (Optional)"
                                                ExportScope.ALL_BILLS -> "Particular Bill (Optional)"
                                                else -> ""
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = OnSurfaceVariant
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            ReportFilterChip(
                                                selected = selectedTargetId == null,
                                                onClick = {
                                                    FeedbackEngine.tick()
                                                    selectedTargetId = null
                                                    selectedTargetName = null
                                                    lastCreatedExports = null
                                                },
                                                label = "All"
                                            )
                                            targetOptions.forEach { (id, label) ->
                                                ReportFilterChip(
                                                    selected = selectedTargetId == id,
                                                    onClick = {
                                                        FeedbackEngine.tick()
                                                        selectedTargetId = id
                                                        selectedTargetName = label
                                                        lastCreatedExports = null
                                                    },
                                                    label = label
                                                )
                                            }
                                        }
                                    }
                                }

                                Text(
                                    text = if (exportScope == ExportScope.HSN_GST) "GST Direction" else "Payment Status",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = OnSurfaceVariant
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ExportStatusFilter.entries.forEach { status ->
                                        val chipLabel = if (exportScope == ExportScope.HSN_GST) {
                                            when (status) {
                                                ExportStatusFilter.ALL -> "Out + In"
                                                ExportStatusFilter.PAID -> "Sales (Out)"
                                                ExportStatusFilter.PENDING -> "Purchases (In)"
                                            }
                                        } else {
                                            status.label
                                        }
                                        ReportFilterChip(
                                            selected = exportStatus == status,
                                            onClick = {
                                                FeedbackEngine.tick()
                                                exportStatus = status
                                                lastCreatedExports = null
                                                exportErrorMsg = null
                                            },
                                            label = chipLabel
                                        )
                                    }
                                }

                                Text("Format", style = MaterialTheme.typography.labelMedium, color = OnSurfaceVariant)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ExportFormatChoice.entries.forEach { fmt ->
                                        ReportFilterChip(
                                            selected = exportFormat == fmt,
                                            onClick = {
                                                FeedbackEngine.tick()
                                                exportFormat = fmt
                                                lastCreatedExports = null
                                                exportErrorMsg = null
                                            },
                                            label = fmt.label
                                        )
                                    }
                                }

                                PharmacyWellCard {
                                    if (exportScope == ExportScope.HSN_GST) {
                                        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text("${exportPreview.rows.size} HSN slabs", style = MaterialTheme.typography.titleSmall, color = OnBackground)
                                                Text("Taxable ₹${"%,.0f".format(exportPreview.totalTaxable)}", style = MaterialTheme.typography.labelMedium, color = Success)
                                                Text("GST ₹${"%,.0f".format(exportPreview.totalTax)}", style = MaterialTheme.typography.labelMedium, color = Primary)
                                            }
                                            Text(
                                                "CGST ₹${"%,.2f".format(exportPreview.totalCgst)} • SGST ₹${"%,.2f".format(exportPreview.totalSgst)} • IGST ₹${"%,.2f".format(exportPreview.totalIgst)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = OnSurfaceVariant
                                            )
                                        }
                                    } else {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text("${exportPreview.rows.size} rows", style = MaterialTheme.typography.titleSmall, color = OnBackground)
                                            Text("Paid ₹${"%,.0f".format(exportPreview.totalPaid)}", style = MaterialTheme.typography.labelMedium, color = Success)
                                            Text(
                                                "Pending ₹${"%,.0f".format(exportPreview.totalPending)}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (exportPreview.totalPending > 0.01) Error else OnSurfaceVariant
                                            )
                                        }
                                    }
                                }

                                if (exportErrorMsg != null) {
                                    Text(exportErrorMsg ?: "", style = MaterialTheme.typography.bodySmall, color = Error)
                                }

                                Button(
                                    onClick = {
                                        exportErrorMsg = null
                                        onExport(
                                            exportScope,
                                            exportStatus,
                                            exportFormat,
                                            selectedTargetId,
                                            selectedTargetName
                                        ) { result ->
                                            result.onSuccess { recs ->
                                                FeedbackEngine.paymentSuccess()
                                                lastCreatedExports = recs
                                            }.onFailure { err ->
                                                FeedbackEngine.error()
                                                exportErrorMsg = err.message ?: "Export failed"
                                            }
                                        }
                                    },
                                    enabled = exportPreview.rows.isNotEmpty() && !isExporting,
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Primary, contentColor = OnPrimary),
                                    modifier = Modifier.fillMaxWidth().height(50.dp)
                                ) {
                                    if (isExporting) {
                                        CircularProgressIndicator(color = OnPrimary, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(Icons.Outlined.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Export & Save to Phone", style = MaterialTheme.typography.labelLarge)
                                    }
                                }

                                AnimatedVisibility(
                                    visible = !lastCreatedExports.isNullOrEmpty(),
                                    enter = expandVertically() + fadeIn(),
                                    exit = shrinkVertically() + fadeOut()
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        lastCreatedExports?.forEach { rec ->
                                            ExportedFileActionBanner(
                                                record = rec,
                                                onOpen = { openRecordInViewer(context, rec) },
                                                onShare = { shareRecord(context, rec) },
                                                onSaveCopy = {
                                                    FeedbackEngine.tap()
                                                    pendingSaveCopyRecord = rec
                                                    saveCopyLauncher.launch(rec.fileName)
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Saved on Device Archive Header
                    item {
                        Column {
                            Text("Saved on Device (${exportArchive.size})", style = MaterialTheme.typography.titleMedium, color = OnBackground)
                            Text("Stored in app archive & Downloads/PharmacyOS", style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                        }
                    }

                    if (exportArchive.isEmpty()) {
                        item {
                            PharmacyEmptyStateCard(
                                icon = Icons.Outlined.FolderOpen,
                                title = "No exported files yet",
                                subtitle = "Your PDF and CSV reports will stay saved here for offline access.",
                                iconTint = OnSurfaceVariant,
                                iconBackground = SurfaceVariant
                            )
                        }
                    } else {
                        items(exportArchive, key = { it.id }) { record ->
                            SavedExportArchiveCard(
                                record = record,
                                onOpen = { openRecordInViewer(context, record) },
                                onShare = { shareRecord(context, record) },
                                onSaveCopy = {
                                    FeedbackEngine.tap()
                                    pendingSaveCopyRecord = record
                                    saveCopyLauncher.launch(record.fileName)
                                },
                                onDelete = {
                                    FeedbackEngine.removeItem()
                                    onDeleteExport(record)
                                },
                                modifier = Modifier.animateItem()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReportFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        shape = RoundedCornerShape(10.dp),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = Surface,
            labelColor = OnSurfaceVariant,
            selectedContainerColor = PrimaryContainer,
            selectedLabelColor = OnPrimaryContainer
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = Outline,
            selectedBorderColor = Primary,
            borderWidth = 1.dp,
            selectedBorderWidth = 1.25.dp
        ),
        modifier = modifier.defaultMinSize(minHeight = 48.dp)
    )
}

@Composable
private fun ReportMetricRow(label: String, value: String, valueColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = OnSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = valueColor)
    }
}
