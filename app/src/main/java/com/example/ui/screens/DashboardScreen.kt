package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.models.*
import com.example.ui.components.PharmacyBadgePill
import com.example.ui.components.PharmacyCard
import com.example.ui.components.PharmacyEmptyStateCard
import com.example.ui.components.PharmacyHeroCard
import com.example.ui.components.PharmacySectionHeader
import com.example.ui.components.StockAlertCenterDialog
import com.example.ui.theme.*
import com.example.util.DuesEngine
import com.example.util.FeedbackEngine
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    tenant: Tenant,
    role: String,
    userEmail: String,
    products: List<Product>,
    batches: List<Batch>,
    sales: List<Sale>,
    customers: List<Customer>,
    suppliers: List<Supplier>,
    storeSettings: StoreSettings,
    activeAlerts: List<StockAlertItem> = emptyList(),
    onTriggerTestAlert: (() -> Unit)? = null,
    onNavigateToBilling: () -> Unit,
    onNavigateToPurchases: () -> Unit,
    onNavigateToStock: () -> Unit,
    onNavigateToCustomers: () -> Unit,
    onNavigateToSuppliers: () -> Unit,
    onNavigateToReturns: () -> Unit,
    onNavigateToReports: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToAdmin: (() -> Unit)? = null,
    onOpenSaleInvoice: (Sale) -> Unit = {},
    onCollectSaleDue: (Sale) -> Unit = {},
    onCollectCustomerDue: (Customer, Double) -> Unit = { _, _ -> }
) {
    var showStockAlertCenter by remember { mutableStateOf(false) }
    val now = remember { System.currentTimeMillis() }
    val thirtyDays = 30L * 24 * 60 * 60 * 1000

    val startOfToday = remember {
        Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    val todaySales = remember(sales) { sales.filter { it.timestamp >= startOfToday } }
    val todayRevenue = remember(todaySales) { todaySales.sumOf { it.totalAmount } }
    val duesOverview = remember(customers, sales) {
        DuesEngine.computeDuesOverview(customers, sales)
    }
    val totalCustomerDues = duesOverview.totalPendingDues
    val customersWithDuesCount = duesOverview.totalPendingCount

    val lowStockCount = remember(products, storeSettings.lowStockThreshold) {
        products.count { it.totalStock in 1..storeSettings.lowStockThreshold }
    }
    val outOfStockCount = remember(products) {
        products.count { it.totalStock <= 0 }
    }
    val nearExpiryCount = remember(batches) {
        batches.count { it.expiryDate in 1..(now + thirtyDays) && it.quantity > 0 }
    }
    val attentionCount = lowStockCount + outOfStockCount

    Scaffold(
        containerColor = Background,
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
        topBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = storeSettings.storeName.ifEmpty { tenant.name.ifEmpty { "PharmacyOS" } },
                                style = MaterialTheme.typography.titleLarge,
                                color = OnBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${products.size} medicines · ${customers.size} customers",
                                style = MaterialTheme.typography.bodySmall,
                                color = OnSurfaceVariant
                            )
                        }
                    },
                    actions = {
                        if (onNavigateToAdmin != null) {
                            Surface(
                                onClick = {
                                    FeedbackEngine.tap()
                                    onNavigateToAdmin()
                                },
                                shape = RoundedCornerShape(20.dp),
                                color = PrimaryContainer,
                                border = BorderStroke(1.dp, Primary.copy(alpha = 0.28f)),
                                modifier = Modifier
                                    .padding(end = 4.dp)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .minimumInteractiveComponentSize()
                                    .testTag("home_admin_toggle_chip")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.AdminPanelSettings,
                                        contentDescription = "Platform Admin",
                                        tint = Primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Admin",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Primary,
                                        fontWeight = FontWeight.Bold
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
                                .size(48.dp)
                                .testTag("dashboard_stock_alerts_bell")
                        ) {
                            BadgedBox(
                                badge = {
                                    if (activeAlerts.isNotEmpty() || attentionCount > 0) {
                                        val count = if (activeAlerts.isNotEmpty()) activeAlerts.size else attentionCount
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
                                    imageVector = if (activeAlerts.isNotEmpty() || attentionCount > 0) {
                                        Icons.Filled.NotificationsActive
                                    } else {
                                        Icons.Outlined.Notifications
                                    },
                                    contentDescription = "Stock Alerts",
                                    tint = if (activeAlerts.isNotEmpty() || attentionCount > 0) Warning else OnBackground
                                )
                            }
                        }

                        IconButton(
                            onClick = {
                                FeedbackEngine.tap()
                                onNavigateToSettings()
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                Icons.Outlined.Settings,
                                contentDescription = "Settings",
                                tint = OnBackground
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Background)
                )
                HorizontalDivider(color = OutlineSubtle, thickness = 1.dp)
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // 1. Focal Hero Card — Today's Revenue + Primary Counter Actions
            item {
                PharmacyHeroCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Today's Sales",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White.copy(alpha = 0.88f)
                            )
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = Color.White.copy(alpha = 0.16f),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f))
                            ) {
                                Text(
                                    text = "${todaySales.size} bills today",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = "₹${"%,.2f".format(todayRevenue)}",
                            style = MaterialTheme.typography.displaySmall,
                            color = Color.White
                        )

                        Spacer(modifier = Modifier.height(18.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    FeedbackEngine.tap()
                                    onNavigateToBilling()
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color.White,
                                    contentColor = Primary
                                ),
                                elevation = ButtonDefaults.buttonElevation(defaultElevation = 2.dp),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1.4f)
                                    .height(48.dp)
                                    .testTag("dashboard_pos_fab")
                            ) {
                                Icon(
                                    Icons.Filled.PointOfSale,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("New Bill", fontWeight = FontWeight.Bold)
                            }

                            OutlinedButton(
                                onClick = {
                                    FeedbackEngine.tap()
                                    onNavigateToPurchases()
                                },
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.42f)),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = Color.White.copy(alpha = 0.12f),
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            ) {
                                Text("Add Stock", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            // 2. Scannable Bordered KPI Tiles
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val duesAccent = if (totalCustomerDues > 0) Error else Success
                    PharmacyCard(
                        borderColor = if (totalCustomerDues > 0) Error.copy(alpha = 0.35f) else Outline,
                        onClick = {
                            FeedbackEngine.tap()
                            onNavigateToCustomers()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Customer Dues",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = OnSurfaceVariant
                                )
                                Surface(
                                    color = if (totalCustomerDues > 0) ErrorBg else SuccessBg,
                                    shape = CircleShape,
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Outlined.AccountBalanceWallet,
                                            contentDescription = null,
                                            tint = duesAccent,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "₹${"%,.0f".format(totalCustomerDues)}",
                                style = MaterialTheme.typography.titleLarge,
                                color = if (totalCustomerDues > 0) Error else OnBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            PharmacyBadgePill(
                                text = if (customersWithDuesCount > 0) "$customersWithDuesCount accounts due" else "All settled",
                                containerColor = if (customersWithDuesCount > 0) ErrorBg else SuccessBg,
                                contentColor = if (customersWithDuesCount > 0) Error else Success
                            )
                        }
                    }

                    val stockAccent = when {
                        outOfStockCount > 0 -> Error
                        lowStockCount > 0 -> Warning
                        else -> Success
                    }
                    val stockBg = when {
                        outOfStockCount > 0 -> ErrorBg
                        lowStockCount > 0 -> WarningBg
                        else -> SuccessBg
                    }
                    PharmacyCard(
                        borderColor = if (attentionCount > 0) stockAccent.copy(alpha = 0.4f) else Outline,
                        onClick = {
                            FeedbackEngine.tap()
                            onNavigateToStock()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("dashboard_search_inventory_btn")
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Stock Alerts",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = OnSurfaceVariant
                                )
                                Surface(
                                    color = stockBg,
                                    shape = CircleShape,
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Outlined.Inventory2,
                                            contentDescription = null,
                                            tint = stockAccent,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "$attentionCount items",
                                style = MaterialTheme.typography.titleLarge,
                                color = stockAccent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            PharmacyBadgePill(
                                text = if (nearExpiryCount > 0) "$nearExpiryCount expiring" else if (attentionCount == 0) "Healthy stock" else "Check stock",
                                containerColor = if (nearExpiryCount > 0) WarningBg else stockBg,
                                contentColor = if (nearExpiryCount > 0) Warning else stockAccent
                            )
                        }
                    }
                }
            }

            // 3. Compact 4-Shortcut Bar
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PharmacySectionHeader(title = "Quick Tools")
                    PharmacyCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 14.dp, horizontal = 8.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            QuickToolAction(
                                label = "Purchases",
                                icon = Icons.Outlined.LocalShipping,
                                tint = PurchaseContent,
                                containerColor = PurchaseBg,
                                onClick = onNavigateToPurchases
                            )
                            QuickToolAction(
                                label = "Suppliers",
                                icon = Icons.Outlined.Storefront,
                                tint = BillingContent,
                                containerColor = BillingBg,
                                onClick = onNavigateToSuppliers
                            )
                            QuickToolAction(
                                label = "Returns",
                                icon = Icons.Outlined.AssignmentReturn,
                                tint = CustomerContent,
                                containerColor = CustomerBg,
                                onClick = onNavigateToReturns
                            )
                            QuickToolAction(
                                label = "Reports",
                                icon = Icons.Outlined.BarChart,
                                tint = OnPrimaryContainer,
                                containerColor = PrimaryContainer,
                                onClick = onNavigateToReports
                            )
                        }
                    }
                }
            }

            // 4. Dedicated Pending Customer & Walk-in Dues Section
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PharmacySectionHeader(
                        title = "Pending Dues",
                        countText = if (duesOverview.totalPendingCount > 0) "${duesOverview.totalPendingCount}" else null,
                        trailing = {
                            TextButton(
                                onClick = {
                                    FeedbackEngine.tap()
                                    onNavigateToCustomers()
                                },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text(
                                    text = "Open Khata ›",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Primary
                                )
                            }
                        }
                    )

                    if (duesOverview.totalPendingCount == 0) {
                        PharmacyCard(
                            borderColor = Success.copy(alpha = 0.28f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.TaskAlt,
                                    contentDescription = "All dues settled",
                                    tint = Success,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "All customer & walk-in dues are settled",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = OnSurfaceVariant
                                )
                            }
                        }
                    } else {
                        PharmacyCard(
                            borderColor = Error.copy(alpha = 0.35f)
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                val shownAccounts = duesOverview.pendingAccounts.take(6)
                                val shownUnlinked = duesOverview.unlinkedDueBills.take(4)

                                shownAccounts.forEachIndexed { idx, summary ->
                                    if (idx > 0) HorizontalDivider(color = OutlineSubtle)
                                    val cust = summary.customer
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                FeedbackEngine.tap()
                                                onNavigateToCustomers()
                                            }
                                            .testTag("dashboard_pending_customer_${cust.id}")
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                            Text(
                                                text = cust.name,
                                                style = MaterialTheme.typography.titleSmall,
                                                color = OnBackground,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            val meta = buildString {
                                                if (cust.phone.isNotBlank()) append("${cust.phone} · ")
                                                append(
                                                    if (summary.openBills.isNotEmpty()) {
                                                        "${summary.openBills.size} open bill${if (summary.openBills.size > 1) "s" else ""}"
                                                    } else {
                                                        "Khata balance"
                                                    }
                                                )
                                            }
                                            Text(
                                                text = meta,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = OnSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "Due ₹${"%,.2f".format(summary.effectiveDue)}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = Error,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        FilledTonalButton(
                                            onClick = {
                                                FeedbackEngine.tap()
                                                onCollectCustomerDue(cust, summary.effectiveDue)
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                            modifier = Modifier
                                                .defaultMinSize(minHeight = 48.dp)
                                                .testTag("dashboard_pending_collect_customer_${cust.id}")
                                        ) {
                                            Text("Collect", style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }

                                shownUnlinked.forEachIndexed { idx, bill ->
                                    if (shownAccounts.isNotEmpty() || idx > 0) HorizontalDivider(color = OutlineSubtle)
                                    val due = DuesEngine.getSaleDueAmount(bill)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                FeedbackEngine.tap()
                                                onOpenSaleInvoice(bill)
                                            }
                                            .testTag("dashboard_pending_unlinked_${bill.id}")
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                            Text(
                                                text = bill.customerName.ifBlank { "Walk-in Customer" },
                                                style = MaterialTheme.typography.titleSmall,
                                                color = OnBackground,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            val meta = buildString {
                                                append(bill.invoiceNumber)
                                                if (bill.customerPhone.isNotBlank()) append(" · ${bill.customerPhone}")
                                            }
                                            Text(
                                                text = meta,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = OnSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "Due ₹${"%,.2f".format(due)}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = Error,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        FilledTonalButton(
                                            onClick = {
                                                FeedbackEngine.tap()
                                                onCollectSaleDue(bill)
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                            modifier = Modifier
                                                .defaultMinSize(minHeight = 48.dp)
                                                .testTag("dashboard_pending_collect_sale_${bill.id}")
                                        ) {
                                            Text("Collect", style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 5. Clean Unified Recent Bills List
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PharmacySectionHeader(
                        title = "Recent Bills",
                        countText = if (sales.isNotEmpty()) "${sales.size}" else null,
                        trailing = {
                            TextButton(
                                onClick = {
                                    FeedbackEngine.tap()
                                    onNavigateToReports()
                                },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text(
                                    text = "See reports ›",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Primary
                                )
                            }
                        }
                    )

                    if (sales.isEmpty()) {
                        PharmacyEmptyStateCard(
                            icon = Icons.Outlined.ReceiptLong,
                            title = "No bills recorded yet",
                            subtitle = "Tap New Bill above to create your first invoice",
                            actionLabel = "Create First Bill",
                            onAction = onNavigateToBilling
                        )
                    } else {
                        val recentSales = remember(sales) { sales.take(5) }
                        val sdf = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()) }

                        PharmacyCard {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                recentSales.forEachIndexed { index, sale ->
                                    val balanceDue = DuesEngine.getSaleDueAmount(sale)
                                    val isReturned = sale.status == "RETURNED"
                                    val isPaid = isReturned || balanceDue < 0.01

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                FeedbackEngine.tap()
                                                onOpenSaleInvoice(sale)
                                            }
                                            .testTag("dashboard_recent_bill_${sale.id}")
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Surface(
                                                color = if (isPaid) PrimaryContainer else ErrorBg,
                                                shape = RoundedCornerShape(10.dp),
                                                border = BorderStroke(
                                                    1.dp,
                                                    (if (isPaid) Primary else Error).copy(alpha = 0.25f)
                                                ),
                                                modifier = Modifier.size(38.dp)
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.ReceiptLong,
                                                        contentDescription = null,
                                                        tint = if (isPaid) Primary else Error,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = sale.customerName,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = OnBackground,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Text(
                                                    text = "${sale.invoiceNumber} · ${sale.paymentMethod} · ${sdf.format(Date(sale.timestamp))}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = OnSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }

                                        Spacer(modifier = Modifier.width(8.dp))

                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Column(horizontalAlignment = Alignment.End) {
                                                Text(
                                                    text = "₹${"%,.2f".format(sale.totalAmount)}",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = OnBackground
                                                )
                                                Spacer(modifier = Modifier.height(4.dp))
                                                PharmacyBadgePill(
                                                    text = if (isReturned) "Returned" else if (isPaid) "Paid" else "Due ₹${"%,.0f".format(balanceDue)}",
                                                    containerColor = if (isReturned) SurfaceWell else if (isPaid) SuccessBg else ErrorBg,
                                                    contentColor = if (isReturned) OnSurfaceVariant else if (isPaid) Success else Error,
                                                    shape = RoundedCornerShape(6.dp)
                                                )
                                            }
                                            if (!isPaid && !isReturned) {
                                                FilledTonalButton(
                                                    onClick = {
                                                        FeedbackEngine.tap()
                                                        onCollectSaleDue(sale)
                                                    },
                                                    shape = RoundedCornerShape(10.dp),
                                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                    modifier = Modifier
                                                        .defaultMinSize(minHeight = 48.dp)
                                                        .testTag("dashboard_bill_collect_btn_${sale.id}")
                                                ) {
                                                    Text("Collect", style = MaterialTheme.typography.labelMedium)
                                                }
                                            }
                                            IconButton(
                                                onClick = {
                                                    FeedbackEngine.tap()
                                                    onOpenSaleInvoice(sale)
                                                },
                                                modifier = Modifier
                                                    .size(48.dp)
                                                    .testTag("dashboard_bill_invoice_btn_${sale.id}")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Description,
                                                    contentDescription = "Open Tax Invoice",
                                                    tint = Primary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }
                                    }

                                    if (index < recentSales.lastIndex) {
                                        HorizontalDivider(
                                            color = OutlineSubtle,
                                            modifier = Modifier.padding(horizontal = 16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showStockAlertCenter) {
        StockAlertCenterDialog(
            alerts = activeAlerts,
            onDismiss = { showStockAlertCenter = false },
            onViewAllInInventory = {
                showStockAlertCenter = false
                onNavigateToStock()
            },
            onSimulateTestAlert = {
                FeedbackEngine.warningAlert()
                onTriggerTestAlert?.invoke()
            }
        )
    }
}

@Composable
private fun QuickToolAction(
    label: String,
    icon: ImageVector,
    tint: Color,
    containerColor: Color,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable {
                FeedbackEngine.tap()
                onClick()
            }
            .minimumInteractiveComponentSize()
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Surface(
            color = containerColor,
            shape = CircleShape,
            border = BorderStroke(1.dp, tint.copy(alpha = 0.25f)),
            modifier = Modifier.size(48.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = tint,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = OnBackground
        )
    }
}
