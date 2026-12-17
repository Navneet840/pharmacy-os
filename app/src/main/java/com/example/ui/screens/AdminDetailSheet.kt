package com.example.ui.screens

import android.text.format.DateUtils
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import com.example.domain.models.AdminPharmacySummary
import com.example.domain.models.AdminStoreDetail
import com.example.domain.models.ExportFileRecord
import com.example.domain.models.ExportFormatChoice
import com.example.ui.components.MinimalActionRow
import com.example.ui.components.MinimalBottomSheet
import com.example.ui.components.PharmacyBadgePill
import com.example.ui.components.PharmacyCard
import com.example.ui.components.PharmacySegmentedTabs
import com.example.ui.components.PharmacyWellCard
import com.example.ui.components.SupportStatusPill
import com.example.ui.components.pharmacyTextFieldColors
import com.example.ui.theme.*
import com.example.util.FeedbackEngine
import com.example.viewmodel.AdminFilterTab
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminStoreDetailSheet(
    store: AdminPharmacySummary,
    detail: AdminStoreDetail?,
    isActionLoading: Boolean,
    supportUnreadCount: Int = 0,
    supportThreadStatus: String? = null,
    onOpenSupportChat: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    onOpenRecordPayment: () -> Unit,
    onExtendTrial: () -> Unit,
    onCallStore: () -> Unit,
    onRemindStore: () -> Unit,
    onPauseStore: () -> Unit,
    onActivateStore: () -> Unit,
    onArchiveStore: () -> Unit,
    onRestoreStore: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by remember { mutableIntStateOf(0) }
    val sdfDate = remember { SimpleDateFormat("dd MMM yyyy", Locale.getDefault()) }
    val sdfDateTime = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Background
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            // Store header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = store.name,
                        style = MaterialTheme.typography.titleLarge,
                        color = OnBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = listOfNotNull(
                            store.ownerEmail.takeIf { it.isNotBlank() },
                            store.phone.takeIf { it.isNotBlank() }
                        ).joinToString(" • ").ifBlank { store.tenantId },
                        style = MaterialTheme.typography.bodySmall,
                        color = OnSurfaceVariant
                    )
                }
                StoreStatusPill(status = store.status)
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Quick summary strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DetailKpiTile(
                    label = "Today's Selling",
                    value = "₹${"%,.0f".format(store.todaySalesTotal)}",
                    sub = "${store.todaySalesCount} bills",
                    accent = Primary,
                    modifier = Modifier.weight(1f)
                )
                DetailKpiTile(
                    label = "Plan & Expiry",
                    value = if (store.subscriptionStatus == "TRIAL") "Trial" else store.subscriptionPlan,
                    sub = formatExpiryLabel(store),
                    accent = if (store.isFeeDue()) Error else if (store.isDueSoon()) Warning else Success,
                    modifier = Modifier.weight(1f)
                )
            }

            if (onOpenSupportChat != null) {
                Spacer(modifier = Modifier.height(10.dp))
                FilledTonalButton(
                    onClick = {
                        FeedbackEngine.tap()
                        onOpenSupportChat()
                    },
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (supportUnreadCount > 0) Primary else PrimaryContainer,
                        contentColor = if (supportUnreadCount > 0) OnPrimary else Primary
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("admin_detail_support_chat_btn")
                ) {
                    Icon(Icons.Outlined.SupportAgent, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (supportUnreadCount > 0) {
                            "Support Chat ($supportUnreadCount unread)"
                        } else {
                            "Support Chat with Store"
                        },
                        style = MaterialTheme.typography.labelLarge
                    )
                    if (!supportThreadStatus.isNullOrBlank() && supportUnreadCount == 0) {
                        Spacer(modifier = Modifier.width(8.dp))
                        SupportStatusPill(status = supportThreadStatus)
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Section Tabs
            PharmacySegmentedTabs(
                options = listOf("Activity & Sales", "Subscription", "Account"),
                selectedIndex = selectedTab,
                onSelect = { selectedTab = it }
            )

            Spacer(modifier = Modifier.height(14.dp))

            if (detail?.isLoading == true) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp),
                    color = Primary
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 240.dp, max = 380.dp)
            ) {
                when (selectedTab) {
                    0 -> {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            item {
                                PharmacyWellCard {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        ActivityTypeBadge(activityType = store.lastActivityType)
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = store.lastActivityDetails.ifBlank { "No recent details" },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = OnBackground
                                            )
                                            Text(
                                                text = "Last active ${formatRelativeTime(store.lastActivityAt)} • ${store.userCount} staff",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = OnSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }

                            val recentSales = detail?.recentSales.orEmpty()
                            item {
                                Text(
                                    text = "Recent Bills (${recentSales.size})",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = OnBackground
                                )
                            }
                            if (recentSales.isEmpty()) {
                                item {
                                    PharmacyWellCard {
                                        Text(
                                            text = if (detail?.isLoading == true) "Loading recent bills..." else "No sales invoices recorded yet.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = OnSurfaceVariant,
                                            modifier = Modifier.padding(12.dp)
                                        )
                                    }
                                }
                            } else {
                                items(recentSales.take(8), key = { it.id }) { sale ->
                                    PharmacyCard(
                                        shape = RoundedCornerShape(14.dp),
                                        shadowElevation = 1.dp
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "${sale.invoiceNumber} • ${sale.customerName}",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = OnBackground,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "${sale.paymentMethod} • ${sdfDateTime.format(Date(sale.timestamp))}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = OnSurfaceVariant
                                                )
                                            }
                                            Text(
                                                text = "₹${"%,.2f".format(sale.totalAmount)}",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = Primary,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }

                            val logs = detail?.recentAuditLogs.orEmpty()
                            if (logs.isNotEmpty()) {
                                item {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "Activity Log (${logs.size})",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = OnBackground
                                    )
                                }
                                items(logs.take(10), key = { it.id }) { log ->
                                    PharmacyCard(
                                        shape = RoundedCornerShape(14.dp),
                                        shadowElevation = 1.dp
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    text = log.action.replace('_', ' '),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = Primary,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                Text(
                                                    text = sdfDateTime.format(Date(log.timestamp)),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = OnSurfaceVariant
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = log.details,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = OnBackground
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            item {
                                PharmacyCard(shape = RoundedCornerShape(16.dp)) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column {
                                                Text(
                                                    text = if (store.subscriptionStatus == "TRIAL") "Free Trial" else "${store.subscriptionPlan} Plan",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    color = OnBackground
                                                )
                                                Text(
                                                    text = "Valid until ${sdfDate.format(Date(store.effectiveExpiryAt))}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = OnSurfaceVariant
                                                )
                                            }
                                            SubscriptionBadge(store = store)
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Button(
                                                onClick = {
                                                    FeedbackEngine.tap()
                                                    onOpenRecordPayment()
                                                },
                                                enabled = !isActionLoading,
                                                colors = ButtonDefaults.buttonColors(containerColor = Primary, contentColor = OnPrimary),
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier
                                                    .weight(1.3f)
                                                    .height(48.dp)
                                                    .testTag("admin_detail_record_fee_btn")
                                            ) {
                                                Icon(Icons.Filled.Payments, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Record Fee")
                                            }

                                            OutlinedButton(
                                                onClick = {
                                                    FeedbackEngine.tap()
                                                    onExtendTrial()
                                                },
                                                enabled = !isActionLoading,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(48.dp)
                                                    .testTag("admin_detail_extend_trial_btn")
                                            ) {
                                                Text("Edit / +30d")
                                            }
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            OutlinedButton(
                                                onClick = {
                                                    FeedbackEngine.tap()
                                                    onCallStore()
                                                },
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(48.dp)
                                                    .testTag("admin_detail_call_btn")
                                            ) {
                                                Icon(Icons.Outlined.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Call Store", style = MaterialTheme.typography.labelMedium)
                                            }

                                            OutlinedButton(
                                                onClick = {
                                                    FeedbackEngine.tap()
                                                    onRemindStore()
                                                },
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(48.dp)
                                                    .testTag("admin_detail_remind_btn")
                                            ) {
                                                Icon(Icons.Outlined.MailOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Email Reminder", style = MaterialTheme.typography.labelMedium)
                                            }
                                        }
                                    }
                                }
                            }

                            val feeHistory = detail?.subscriptionPayments.orEmpty()
                            item {
                                Text(
                                    text = "Fee Payment History (${feeHistory.size})",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = OnBackground
                                )
                            }
                            if (feeHistory.isEmpty()) {
                                item {
                                    PharmacyWellCard {
                                        Text(
                                            text = if (detail?.isLoading == true) "Loading fee receipts..." else "No subscription fee payments recorded yet.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = OnSurfaceVariant,
                                            modifier = Modifier.padding(12.dp)
                                        )
                                    }
                                }
                            } else {
                                items(feeHistory, key = { it.id }) { pay ->
                                    PharmacyCard(
                                        shape = RoundedCornerShape(14.dp),
                                        shadowElevation = 1.dp
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(14.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "${pay.plan} (${pay.periodDays}d) • ${pay.paymentMethod}",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = OnBackground
                                                )
                                                Text(
                                                    text = "${sdfDateTime.format(Date(pay.timestamp))} • Ref ${pay.reference}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = OnSurfaceVariant
                                                )
                                                if (pay.notes.isNotBlank()) {
                                                    Text(
                                                        text = pay.notes,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = OnSurfaceVariant
                                                    )
                                                }
                                            }
                                            PharmacyBadgePill(
                                                text = "₹${"%,.0f".format(pay.amount)}",
                                                containerColor = SuccessBg,
                                                contentColor = Success
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            PharmacyCard(shape = RoundedCornerShape(16.dp)) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text("Store Profile", style = MaterialTheme.typography.titleSmall, color = OnBackground)
                                    Text("Tenant ID: ${store.tenantId}", style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                                    if (store.address.isNotBlank()) {
                                        Text("Address: ${store.address}", style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                                    }
                                    Text(
                                        "Joined ${sdfDate.format(Date(store.createdAt))} • ${detail?.staffMembers?.size ?: store.userCount} team members",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = OnSurfaceVariant
                                    )
                                }
                            }

                            if (store.status == "ACTIVE") {
                                OutlinedButton(
                                    onClick = onPauseStore,
                                    enabled = !isActionLoading,
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Warning),
                                    border = BorderStroke(1.dp, Warning),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("admin_detail_pause_btn")
                                ) {
                                    Icon(Icons.Filled.PauseCircleOutline, contentDescription = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Pause Store Operations")
                                }
                            } else if (store.status == "SUSPENDED") {
                                Button(
                                    onClick = onActivateStore,
                                    enabled = !isActionLoading,
                                    colors = ButtonDefaults.buttonColors(containerColor = Success, contentColor = Color.White),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("admin_detail_activate_btn")
                                ) {
                                    Icon(Icons.Filled.CheckCircle, contentDescription = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Activate Store")
                                }
                            }

                            if (store.status != "ARCHIVED") {
                                OutlinedButton(
                                    onClick = onArchiveStore,
                                    enabled = !isActionLoading,
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Error),
                                    border = BorderStroke(1.dp, Error),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("admin_detail_archive_btn")
                                ) {
                                    Icon(Icons.Outlined.Archive, contentDescription = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Remove Account (Move to Archived)")
                                }
                            } else {
                                Button(
                                    onClick = onRestoreStore,
                                    enabled = !isActionLoading,
                                    colors = ButtonDefaults.buttonColors(containerColor = Primary, contentColor = OnPrimary),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("admin_detail_restore_btn")
                                ) {
                                    Icon(Icons.Filled.RestoreFromTrash, contentDescription = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Restore Store Account")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RecordSubscriptionDialog(
    store: AdminPharmacySummary,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (plan: String, amount: Double, method: String, reference: String, periodDays: Int, notes: String) -> Unit
) {
    var selectedPlan by remember { mutableStateOf("MONTHLY") }
    var amountText by remember { mutableStateOf("499") }
    var periodDaysText by remember { mutableStateOf("30") }
    var method by remember { mutableStateOf("UPI") }
    var reference by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }

    val parsedAmount = amountText.toDoubleOrNull() ?: 0.0
    val parsedDays = periodDaysText.toIntOrNull()

    MinimalBottomSheet(
        title = "Record Subscription Fee",
        subtitle = store.name,
        onDismiss = onDismiss,
        footer = {
            MinimalActionRow(
                primaryLabel = "Save Payment",
                primaryEnabled = !isLoading && parsedAmount > 0.0 && parsedDays != null && parsedDays >= 0,
                primaryLoading = isLoading,
                onPrimary = {
                    FeedbackEngine.paymentSuccess()
                    onConfirm(selectedPlan, parsedAmount, method, reference, (parsedDays ?: 30).coerceIn(0, 3650), notes)
                },
                onSecondary = onDismiss,
                primaryTestTag = "confirm_subscription_payment_btn"
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 440.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Plan", style = MaterialTheme.typography.labelMedium, color = OnSurfaceVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    Triple("MONTHLY", "Monthly", "499" to "30"),
                    Triple("QUARTERLY", "Quarterly", "1399" to "90"),
                    Triple("YEARLY", "Yearly", "4999" to "365")
                ).forEach { (code, label, defaults) ->
                    FilterChip(
                        selected = selectedPlan == code,
                        onClick = {
                            selectedPlan = code
                            amountText = defaults.first
                            periodDaysText = defaults.second
                        },
                        label = { Text(label) },
                        shape = RoundedCornerShape(10.dp)
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Fee (₹)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                )
                OutlinedTextField(
                    value = periodDaysText,
                    onValueChange = { periodDaysText = it },
                    label = { Text("Valid Days") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(0.9f),
                    shape = RoundedCornerShape(12.dp)
                )
            }

            Text("Payment Mode", style = MaterialTheme.typography.labelMedium, color = OnSurfaceVariant)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("UPI", "Cash", "Bank Transfer", "Card").forEach { mode ->
                    FilterChip(
                        selected = method == mode,
                        onClick = { method = mode },
                        label = { Text(mode) },
                        shape = RoundedCornerShape(10.dp)
                    )
                }
            }

            OutlinedTextField(
                value = reference,
                onValueChange = { reference = it },
                label = { Text("UTR / Receipt Ref (Optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )

            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("Notes (Optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )
        }
    }
}

@Composable
fun AdminExportDialog(
    initialTab: AdminFilterTab,
    initialRevenueExport: Boolean = false,
    revenuePeriodLabel: String = "All Time",
    revenuePaymentCount: Int = 0,
    isExporting: Boolean,
    exportedFiles: List<ExportFileRecord>,
    onDismiss: () -> Unit,
    onExportStores: (AdminFilterTab, ExportFormatChoice) -> Unit,
    onExportRevenue: (ExportFormatChoice) -> Unit,
    onOpenFile: (ExportFileRecord) -> Unit,
    onShareFile: (ExportFileRecord) -> Unit
) {
    var exportRevenueMode by remember(initialRevenueExport) { mutableStateOf(initialRevenueExport) }
    var chosenFilter by remember { mutableStateOf(initialTab) }
    var chosenFormat by remember { mutableStateOf(ExportFormatChoice.BOTH) }

    MinimalBottomSheet(
        title = "Export Admin Report",
        subtitle = if (exportRevenueMode) "Revenue ledger ($revenuePeriodLabel)" else "Store directory summary",
        onDismiss = onDismiss,
        footer = {
            MinimalActionRow(
                primaryLabel = "Export",
                primaryEnabled = !isExporting && (!exportRevenueMode || revenuePaymentCount > 0),
                primaryLoading = isExporting,
                onPrimary = {
                    FeedbackEngine.tap()
                    if (exportRevenueMode) {
                        onExportRevenue(chosenFormat)
                    } else {
                        onExportStores(chosenFilter, chosenFormat)
                    }
                },
                secondaryLabel = "Close",
                onSecondary = onDismiss,
                primaryTestTag = "admin_confirm_export_btn"
            )
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Report Type", style = MaterialTheme.typography.labelMedium, color = OnSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !exportRevenueMode,
                    onClick = { exportRevenueMode = false },
                    label = { Text("Stores Report") },
                    shape = RoundedCornerShape(10.dp)
                )
                FilterChip(
                    selected = exportRevenueMode,
                    onClick = { exportRevenueMode = true },
                    label = { Text("Revenue ($revenuePeriodLabel)") },
                    shape = RoundedCornerShape(10.dp)
                )
            }

            if (exportRevenueMode) {
                Surface(
                    color = SurfaceVariant.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (revenuePaymentCount > 0) {
                            "Includes $revenuePaymentCount received subscription payment(s) for $revenuePeriodLabel with Monthly vs Yearly totals and UTR references."
                        } else {
                            "No received payments available for $revenuePeriodLabel. Switch period in the Revenue tab or export Stores Report."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = OnSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            } else {
                Text("Include Stores", style = MaterialTheme.typography.labelMedium, color = OnSurfaceVariant)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        AdminFilterTab.ALL,
                        AdminFilterTab.ACTIVE,
                        AdminFilterTab.FEE_DUE,
                        AdminFilterTab.TRIAL,
                        AdminFilterTab.ARCHIVED
                    ).forEach { tab ->
                        FilterChip(
                            selected = chosenFilter == tab,
                            onClick = { chosenFilter = tab },
                            label = { Text(tab.label) },
                            shape = RoundedCornerShape(10.dp)
                        )
                    }
                }
            }

            Text("File Format", style = MaterialTheme.typography.labelMedium, color = OnSurfaceVariant)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ExportFormatChoice.entries.forEach { choice ->
                    FilterChip(
                        selected = chosenFormat == choice,
                        onClick = { chosenFormat = choice },
                        label = { Text(choice.label) },
                        shape = RoundedCornerShape(10.dp)
                    )
                }
            }

            if (exportedFiles.isNotEmpty()) {
                HorizontalDivider(color = Outline)
                Text("Ready to Open or Share", style = MaterialTheme.typography.labelMedium, color = Success)
                exportedFiles.forEach { file ->
                    Surface(
                        color = Background,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(file.format.label, style = MaterialTheme.typography.labelMedium, color = OnBackground)
                                Text(file.fileName, style = MaterialTheme.typography.labelSmall, color = OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            TextButton(onClick = { onOpenFile(file) }) { Text("Open") }
                            TextButton(onClick = { onShareFile(file) }) { Text("Share") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun StoreStatusPill(status: String) {
    val (bg, fg, label) = when (status) {
        "SUSPENDED" -> Triple(WarningBg, Warning, "Paused")
        "ARCHIVED" -> Triple(ErrorBg, Error, "Archived")
        else -> Triple(SuccessBg, Success, "Active")
    }
    PharmacyBadgePill(text = label, containerColor = bg, contentColor = fg)
}

@Composable
fun SubscriptionBadge(store: AdminPharmacySummary) {
    val now = System.currentTimeMillis()
    val days = store.daysRemaining(now)
    val (bg, fg, label) = when {
        store.status == "ARCHIVED" -> Triple(SurfaceVariant, OnSurfaceVariant, "Archived")
        store.isFeeDue(now) -> Triple(ErrorBg, Error, "Fee Due")
        store.isDueSoon(now) -> Triple(WarningBg, Warning, "Due in ${days.coerceAtLeast(0)}d")
        store.subscriptionStatus == "TRIAL" -> Triple(PrimaryContainer, Primary, "Trial · ${days.coerceAtLeast(0)}d left")
        else -> Triple(SuccessBg, Success, "${store.subscriptionPlan} · ${days.coerceAtLeast(0)}d")
    }
    PharmacyBadgePill(text = label, containerColor = bg, contentColor = fg)
}

@Composable
fun ActivityTypeBadge(activityType: String) {
    val (bg, fg, label) = when (activityType.uppercase(Locale.US)) {
        "BILLING" -> Triple(BillingBg, BillingContent, "Billing")
        "PURCHASE" -> Triple(PurchaseBg, PurchaseContent, "Purchase")
        "STOCK" -> Triple(PrimaryContainer, Primary, "Stock")
        "KHATA" -> Triple(CustomerBg, CustomerContent, "Khata")
        "RETURN" -> Triple(WarningBg, Warning, "Return")
        "SUBSCRIPTION" -> Triple(SuccessBg, Success, "Plan")
        else -> Triple(SurfaceVariant, OnSurfaceVariant, "Setup")
    }
    PharmacyBadgePill(text = label, containerColor = bg, contentColor = fg)
}

@Composable
private fun DetailKpiTile(
    label: String,
    value: String,
    sub: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    PharmacyCard(
        shape = RoundedCornerShape(14.dp),
        shadowElevation = 1.dp,
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = OnSurfaceVariant)
            Spacer(modifier = Modifier.height(3.dp))
            Text(value, style = MaterialTheme.typography.titleMedium, color = accent, fontWeight = FontWeight.Bold)
            Text(sub, style = MaterialTheme.typography.labelSmall, color = OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

fun formatExpiryLabel(store: AdminPharmacySummary): String {
    val sdf = SimpleDateFormat("dd MMM", Locale.getDefault())
    val days = store.daysRemaining()
    return when {
        store.isFeeDue() -> "Expired ${sdf.format(Date(store.effectiveExpiryAt))}"
        else -> "Ends ${sdf.format(Date(store.effectiveExpiryAt))} (${days.coerceAtLeast(0)}d)"
    }
}

fun formatRelativeTime(timestampMs: Long): String {
    if (timestampMs <= 0L) return "just now"
    return DateUtils.getRelativeTimeSpanString(
        timestampMs,
        System.currentTimeMillis(),
        DateUtils.MINUTE_IN_MILLIS,
        DateUtils.FORMAT_ABBREV_RELATIVE
    ).toString()
}
