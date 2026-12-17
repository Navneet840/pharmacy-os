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
import com.example.domain.models.Customer
import com.example.domain.models.CustomerPayment
import com.example.domain.models.ExportFileRecord
import com.example.domain.models.ExportFormatChoice
import com.example.domain.models.ExportScope
import com.example.domain.models.ExportStatusFilter
import com.example.domain.models.Sale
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

private data class CustomerSettlementToast(
    val customerName: String,
    val paidAmount: Double,
    val remainingBalance: Double
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomerScreen(
    customers: List<Customer>,
    sales: List<Sale>,
    customerPayments: List<CustomerPayment>,
    mutationState: MutationState,
    onAddCustomer: (name: String, phone: String, email: String, address: String, onSuccess: () -> Unit) -> Unit,
    onRecordPayment: (customerId: String, customerName: String, amount: Double, paymentMethod: String, reference: String, onSuccess: () -> Unit) -> Unit,
    onNavigateBack: (() -> Unit)? = null,
    onClearMutationState: () -> Unit,
    isExporting: Boolean = false,
    onExport: (ExportScope, ExportStatusFilter, ExportFormatChoice, String?, String?, (Result<List<ExportFileRecord>>) -> Unit) -> Unit = { _, _, _, _, _, _ -> }
) {
    // 0: Pending Dues, 1: All Customers, 2: Receipts
    var selectedTab by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedCustomerId by remember { mutableStateOf<String?>(null) }
    var showAddCustomerDialog by remember { mutableStateOf(false) }
    var showPaymentDialogForCustomerId by remember { mutableStateOf<String?>(null) }
    var settlementToast by remember { mutableStateOf<CustomerSettlementToast?>(null) }
    var exportSheetTarget by remember { mutableStateOf<Pair<String?, String?>?>(null) }
    var showExportSheet by remember { mutableStateOf(false) }

    LaunchedEffect(settlementToast) {
        if (settlementToast != null) {
            delay(4000)
            settlementToast = null
        }
    }

    val pendingCustomers = remember(customers) {
        customers.filter { it.balance >= 0.01 }.sortedByDescending { it.balance }
    }

    val filteredCustomers = remember(customers, pendingCustomers, searchQuery, selectedTab) {
        val base = if (selectedTab == 0) pendingCustomers else customers
        if (searchQuery.isBlank()) base
        else base.filter {
            it.name.contains(searchQuery, ignoreCase = true) ||
                it.phone.contains(searchQuery, ignoreCase = true)
        }
    }

    val totalDues = remember(customers) { customers.sumOf { if (it.balance >= 0.01) it.balance else 0.0 } }
    val animatedTotalDues by animateFloatAsState(
        targetValue = totalDues.toFloat(),
        animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
        label = "customer_dues_roll"
    )
    val pendingCount = pendingCustomers.size

    val selectedCustomer = remember(customers, selectedCustomerId) {
        selectedCustomerId?.let { id -> customers.find { it.id == id } }
    }
    val paymentTargetCustomer = remember(customers, showPaymentDialogForCustomerId) {
        showPaymentDialogForCustomerId?.let { id -> customers.find { it.id == id } }
    }

    Scaffold(
        containerColor = Background,
        contentWindowInsets = if (onNavigateBack == null) {
            WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
        } else {
            WindowInsets.safeDrawing
        },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Customer Khata",
                            style = MaterialTheme.typography.titleLarge,
                            color = OnBackground
                        )
                        Text(
                            text = if (pendingCount > 0) "$pendingCount customers with pending dues" else "All customer accounts settled",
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
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = OnBackground)
                        }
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
                            contentDescription = "Export Khata PDF or CSV",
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
                    showAddCustomerDialog = true
                },
                containerColor = Primary,
                contentColor = OnPrimary,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.testTag("add_customer_fab"),
                icon = { Icon(Icons.Filled.PersonAdd, contentDescription = null) },
                text = { Text("Add Customer", style = MaterialTheme.typography.labelLarge) }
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
            // Calm 3-Tab Switcher: Pending Dues | All | Receipts
            PharmacySegmentedTabs(
                options = listOf("Pending ($pendingCount)", "All (${customers.size})", "Receipts (${customerPayments.size})"),
                selectedIndex = selectedTab,
                onSelect = { selectedTab = it },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )

            // Psychological Closure Confirmation Banner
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
                                    text = "Collected ₹${"%,.2f".format(toast.paidAmount)} from ${toast.customerName}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = OnBackground
                                )
                                Text(
                                    text = if (settled) "Account fully settled & cleared from pending"
                                    else "Remaining due: ₹${"%,.2f".format(toast.remainingBalance)}",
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
                    // Calm Total Dues Summary Card
                    item(key = "summary_card") {
                        PharmacyCard(
                            borderColor = if (totalDues >= 0.01) Error.copy(alpha = 0.45f) else Success.copy(alpha = 0.45f)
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
                                        text = "Pending Customer Dues",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = OnSurfaceVariant
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "₹${"%,.2f".format(animatedTotalDues.toDouble())}",
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = if (totalDues >= 0.01) Error else Success
                                    )
                                }
                                PharmacyBadgePill(
                                    text = if (pendingCount > 0) "$pendingCount pending" else "All clear",
                                    containerColor = if (pendingCount > 0) ErrorBg else SuccessBg,
                                    contentColor = if (pendingCount > 0) Error else Success
                                )
                            }
                        }
                    }

                    // Recessed Search Bar
                    item(key = "search_bar") {
                        PharmacySearchField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = "Search by name or phone",
                            modifier = Modifier.testTag("customer_search_bar")
                        )
                    }

                    if (filteredCustomers.isEmpty()) {
                        item(key = "empty_state") {
                            val isAllSettledInPending = customers.isNotEmpty() && selectedTab == 0 && searchQuery.isBlank()
                            PharmacyEmptyStateCard(
                                icon = if (isAllSettledInPending) Icons.Outlined.TaskAlt else Icons.Outlined.PeopleOutline,
                                title = when {
                                    customers.isEmpty() && searchQuery.isBlank() -> "No customers added yet"
                                    isAllSettledInPending -> "All customer dues settled"
                                    else -> "No matching customers"
                                },
                                subtitle = when {
                                    customers.isEmpty() && searchQuery.isBlank() -> "Tap Add Customer below to record your first customer or khata account."
                                    isAllSettledInPending -> "Every khata balance is clear right now."
                                    else -> "Try another search or add a new customer."
                                },
                                iconTint = if (isAllSettledInPending) Success else Primary,
                                iconBackground = if (isAllSettledInPending) SuccessBg else PrimaryContainer,
                                actionLabel = if (isAllSettledInPending) "View all ${customers.size} customers" else null,
                                onAction = if (isAllSettledInPending) ({ selectedTab = 1 }) else null
                            )
                        }
                    } else {
                        items(filteredCustomers, key = { it.id }) { cust ->
                            val initial = cust.name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "C"
                            val hasDue = cust.balance >= 0.01
                            PharmacyCard(
                                borderColor = if (hasDue) Error.copy(alpha = 0.35f) else Outline,
                                modifier = Modifier.animateItem(),
                                onClick = {
                                    FeedbackEngine.tap()
                                    selectedCustomerId = cust.id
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
                                        color = if (hasDue) CustomerBg else SuccessBg,
                                        shape = CircleShape,
                                        border = BorderStroke(1.dp, (if (hasDue) CustomerContent else Success).copy(alpha = 0.25f)),
                                        modifier = Modifier.size(44.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = initial,
                                                style = MaterialTheme.typography.titleMedium,
                                                color = if (hasDue) CustomerContent else Success
                                            )
                                        }
                                    }

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = cust.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = OnBackground,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = cust.phone.ifEmpty { "No phone on file" },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = OnSurfaceVariant
                                        )
                                        if (cust.address.isNotBlank()) {
                                            Text(
                                                text = cust.address,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = OnSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            text = "₹${"%,.2f".format(if (hasDue) cust.balance else 0.0)}",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = if (hasDue) Error else Success
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                        if (hasDue) {
                                            FilledTonalButton(
                                                onClick = {
                                                    FeedbackEngine.tap()
                                                    showPaymentDialogForCustomerId = cust.id
                                                },
                                                colors = ButtonDefaults.filledTonalButtonColors(
                                                    containerColor = PrimaryContainer,
                                                    contentColor = OnPrimaryContainer
                                                ),
                                                shape = RoundedCornerShape(10.dp),
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                            ) {
                                                Text("Collect", style = MaterialTheme.typography.labelMedium)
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
                // Payment Receipts Tab
                if (customerPayments.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        PharmacyEmptyStateCard(
                            icon = Icons.Outlined.Receipt,
                            title = "No payment receipts yet",
                            subtitle = "Khata collections recorded from customers will appear here."
                        )
                    }
                } else {
                    val sdf = remember { SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()) }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(customerPayments, key = { it.id }) { pay ->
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
                                        Text(
                                            text = pay.customerName,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = OnBackground
                                        )
                                        Text(
                                            text = "${pay.paymentMethod} • $dateStr",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = OnSurfaceVariant
                                        )
                                        if (pay.reference.isNotBlank()) {
                                            Text(
                                                text = "Ref: ${pay.reference}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = OnSurfaceVariant
                                            )
                                        }
                                    }
                                    PharmacyBadgePill(
                                        text = "+₹${"%,.2f".format(pay.amount)}",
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

    // Live Customer Ledger Detail Sheet
    selectedCustomer?.let { cust ->
        val hasDue = cust.balance >= 0.01
        val custSales = remember(sales, cust.id) { sales.filter { it.customerId == cust.id } }
        val custPays = remember(customerPayments, cust.id) { customerPayments.filter { it.customerId == cust.id } }

        MinimalBottomSheet(
            title = cust.name,
            subtitle = cust.phone.ifEmpty { "No phone number" },
            onDismiss = { selectedCustomerId = null },
            footer = {
                if (hasDue) {
                    MinimalActionRow(
                        primaryLabel = "Collect Due",
                        onPrimary = {
                            FeedbackEngine.tap()
                            selectedCustomerId = null
                            showPaymentDialogForCustomerId = cust.id
                        },
                        secondaryLabel = "Close",
                        onSecondary = { selectedCustomerId = null }
                    )
                } else {
                    MinimalActionRow(
                        primaryLabel = "Done",
                        onPrimary = { selectedCustomerId = null },
                        secondaryLabel = null,
                        onSecondary = null
                    )
                }
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (cust.address.isNotBlank()) {
                    Text(
                        cust.address,
                        style = MaterialTheme.typography.bodySmall,
                        color = OnSurfaceVariant
                    )
                }
                PharmacyWellCard(
                    containerColor = if (hasDue) ErrorBg else SuccessBg,
                    borderColor = (if (hasDue) Error else Success).copy(alpha = 0.35f)
                ) {
                    Text(
                        text = if (hasDue) "Pending Balance: ₹${"%,.2f".format(cust.balance)}" else "Settled (₹0.00 due)",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (hasDue) Error else Success,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
                HorizontalDivider(color = OutlineSubtle)
                Text("Recent Bills (${custSales.size})", style = MaterialTheme.typography.labelMedium, color = OnSurfaceVariant)
                if (custSales.isEmpty()) {
                    Text("No invoices yet", style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                } else {
                    custSales.take(3).forEach { s ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(s.invoiceNumber, style = MaterialTheme.typography.bodySmall)
                            Text(
                                "₹${"%,.2f".format(s.totalAmount)} (${s.paymentMethod})",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
                HorizontalDivider(color = Outline)
                Text("Recent Payments (${custPays.size})", style = MaterialTheme.typography.labelMedium, color = OnSurfaceVariant)
                if (custPays.isEmpty()) {
                    Text("No payments recorded", style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                } else {
                    custPays.take(3).forEach { p ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(p.paymentMethod, style = MaterialTheme.typography.bodySmall)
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
                        selectedCustomerId = null
                        exportSheetTarget = cust.id to cust.name
                        showExportSheet = true
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(Icons.Outlined.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Export ${cust.name} Statement", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }

    if (showExportSheet) {
        val (targetId, targetName) = exportSheetTarget ?: (null to null)
        QuickExportBottomSheet(
            initialScope = ExportScope.CUSTOMERS,
            initialTargetId = targetId,
            initialTargetName = targetName,
            availableTargets = remember(customers) {
                customers.map { SelectableExportTarget(it.id, it.name, it.phone) }
            },
            customers = customers,
            customerPayments = customerPayments,
            suppliers = emptyList(),
            supplierPayments = emptyList(),
            sales = sales,
            purchases = emptyList(),
            isExporting = isExporting,
            onExport = onExport,
            onDismiss = { showExportSheet = false }
        )
    }

    // Add Customer Sheet
    if (showAddCustomerDialog) {
        var cName by remember { mutableStateOf("") }
        var cPhone by remember { mutableStateOf("") }
        var cEmail by remember { mutableStateOf("") }
        var cAddress by remember { mutableStateOf("") }

        MinimalBottomSheet(
            title = "Add Customer",
            onDismiss = { showAddCustomerDialog = false },
            footer = {
                MinimalActionRow(
                    primaryLabel = "Save",
                    primaryEnabled = cName.isNotBlank() && !mutationState.isLoading,
                    primaryLoading = mutationState.isLoading,
                    onPrimary = {
                        if (cName.isNotBlank()) {
                            onAddCustomer(cName.trim(), cPhone.trim(), cEmail.trim(), cAddress.trim()) {
                                FeedbackEngine.itemAdded()
                                showAddCustomerDialog = false
                                selectedTab = 1
                            }
                        } else {
                            FeedbackEngine.error()
                        }
                    },
                    onSecondary = { showAddCustomerDialog = false }
                )
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = cName,
                    onValueChange = { cName = it },
                    label = { Text("Customer Name *") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = cPhone,
                    onValueChange = { cPhone = it },
                    label = { Text("Phone Number") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = cAddress,
                    onValueChange = { cAddress = it },
                    label = { Text("Address / Locality") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }

    // Record Payment Sheet
    paymentTargetCustomer?.let { cust ->
        var payAmount by remember(cust.id) { mutableStateOf("%.2f".format(Locale.US, cust.balance)) }
        var payMode by remember { mutableStateOf("Cash") }
        var payRef by remember { mutableStateOf("") }

        val enteredAmount = payAmount.toDoubleOrNull() ?: 0.0
        val projectedRemaining = (cust.balance - enteredAmount).coerceAtLeast(0.0)
        val willSettle = enteredAmount > 0 && projectedRemaining < 0.01

        MinimalBottomSheet(
            title = "Collect Payment",
            subtitle = cust.name,
            onDismiss = { showPaymentDialogForCustomerId = null },
            footer = {
                MinimalActionRow(
                    primaryLabel = if (willSettle) "Settle Due" else "Record Payment",
                    primaryEnabled = enteredAmount > 0 && !mutationState.isLoading,
                    primaryLoading = mutationState.isLoading,
                    onPrimary = {
                        val amount = payAmount.toDoubleOrNull() ?: 0.0
                        if (amount > 0) {
                            val paidName = cust.name
                            val rem = (cust.balance - amount).coerceAtLeast(0.0)
                            onRecordPayment(cust.id, cust.name, amount, payMode, payRef) {
                                FeedbackEngine.paymentSuccess()
                                showPaymentDialogForCustomerId = null
                                settlementToast = CustomerSettlementToast(
                                    customerName = paidName,
                                    paidAmount = amount,
                                    remainingBalance = if (rem < 0.01) 0.0 else rem
                                )
                            }
                        } else {
                            FeedbackEngine.error()
                        }
                    },
                    onSecondary = { showPaymentDialogForCustomerId = null }
                )
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PharmacyWellCard(
                    containerColor = ErrorBg,
                    borderColor = Error.copy(alpha = 0.35f)
                ) {
                    Text(
                        text = "Pending Due: ₹${"%,.2f".format(cust.balance)}",
                        style = MaterialTheme.typography.titleSmall,
                        color = Error,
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
                            payAmount = "%.2f".format(Locale.US, cust.balance)
                        },
                        label = { Text("Full ₹${"%,.0f".format(cust.balance)}") }
                    )
                    if (cust.balance >= 20.0) {
                        val half = kotlin.math.round((cust.balance / 2.0) * 100.0) / 100.0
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
                    label = { Text("Amount Received (₹)") },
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
                                "Account will be settled (₹0.00 remaining)"
                            } else {
                                "Remaining after payment: ₹${"%,.2f".format(projectedRemaining)}"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (willSettle) Success else OnSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Cash", "UPI", "Card").forEach { mode ->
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
                    label = { Text("Reference / UPI ID (Optional)") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
