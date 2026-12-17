package com.example.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.models.AdminPharmacySummary
import com.example.domain.models.MonthlyRevenueBucket
import com.example.domain.models.PlanRevenueBreakdown
import com.example.domain.models.SubscriptionConfig
import com.example.domain.models.SubscriptionPayment
import com.example.ui.components.PharmacyBadgePill
import com.example.ui.components.PharmacyCard
import com.example.ui.components.PharmacyEmptyStateCard
import com.example.ui.components.PharmacyHeroCard
import com.example.ui.components.PharmacyWellCard
import com.example.ui.components.pharmacyTextFieldColors
import com.example.ui.theme.*
import com.example.util.FeedbackEngine
import com.example.viewmodel.AdminUiState
import com.example.viewmodel.AdminViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

fun launchStorePhoneDialer(context: Context, rawPhone: String) {
    val cleaned = rawPhone.trim()
    if (cleaned.isBlank()) {
        Toast.makeText(context, "Phone number not added by store", Toast.LENGTH_SHORT).show()
        return
    }
    val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$cleaned"))
    runCatching { context.startActivity(intent) }.onFailure {
        Toast.makeText(context, "Unable to open phone dialer", Toast.LENGTH_SHORT).show()
    }
}

fun launchStoreEmailReminder(
    context: Context,
    store: AdminPharmacySummary,
    config: SubscriptionConfig
) {
    val email = store.ownerEmail.trim()
    if (email.isBlank() || !email.contains("@")) {
        Toast.makeText(context, "Store email address not available", Toast.LENGTH_SHORT).show()
        return
    }
    val sdf = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
    val expiryStr = sdf.format(Date(store.effectiveExpiryAt))
    val days = store.daysRemaining()
    val statusLine = when {
        store.isFeeDue() -> "your PharmacyOS subscription/trial expired on $expiryStr."
        days <= 1 -> "your PharmacyOS subscription ends today ($expiryStr)."
        else -> "your PharmacyOS subscription ends in $days days ($expiryStr)."
    }
    val subject = "PharmacyOS Renewal Reminder — ${store.name}"
    val body = buildString {
        appendLine("Hello ${store.name},")
        appendLine()
        appendLine("Friendly reminder that $statusLine")
        appendLine()
        appendLine("Available Renewal Plans:")
        appendLine("• Monthly (${config.monthlyDays} days): ₹${"%,.0f".format(config.monthlyFee)}")
        appendLine("• Yearly (${config.yearlyDays} days): ₹${"%,.0f".format(config.yearlyFee)}")
        appendLine()
        appendLine("Open PharmacyOS -> Settings -> Subscription Plan (or the renewal prompt) to scan the UPI QR code and upload your payment screenshot for quick activation.")
        appendLine()
        append("Thank you,\nPharmacyOS Platform Support")
    }
    val uri = Uri.parse(
        "mailto:${Uri.encode(email)}?subject=${Uri.encode(subject)}&body=${Uri.encode(body)}"
    )
    val intent = Intent(Intent.ACTION_SENDTO, uri)
    runCatching { context.startActivity(intent) }.onFailure {
        Toast.makeText(context, "No email app found on device", Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun AdminOverviewRevenuePreviewCard(
    stats: com.example.domain.models.AdminStats,
    buckets: List<MonthlyRevenueBucket>,
    onOpenRevenueTab: () -> Unit
) {
    PharmacyCard(
        onClick = {
            FeedbackEngine.tap()
            onOpenRevenueTab()
        },
        modifier = Modifier.testTag("admin_overview_revenue_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Subscription Revenue",
                        style = MaterialTheme.typography.titleSmall,
                        color = OnBackground
                    )
                    Text(
                        text = "This month ₹${"%,.0f".format(stats.currentMonthRevenue)} (${stats.currentMonthPaymentsCount} paid) • Total ₹${"%,.0f".format(stats.totalSubscriptionRevenue)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = OnSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                PharmacyBadgePill(
                    text = "View Ledger",
                    containerColor = PrimaryContainer,
                    contentColor = Primary
                )
            }

            if (buckets.isNotEmpty()) {
                SixMonthMiniBars(
                    buckets = buckets,
                    selectedMonthKey = AdminViewModel.MONTH_KEY_ALL,
                    chartHeightDp = 56
                )
            }
        }
    }
}

@Composable
fun AdminRevenueTabContent(
    adminUiState: AdminUiState,
    onSelectMonth: (String) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onExportRevenue: () -> Unit
) {
    val buckets = adminUiState.monthlyRevenueBuckets
    val filteredPayments = adminUiState.filteredSubscriptionPayments
    val breakdown = adminUiState.selectedPeriodBreakdown

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Month Filter Strip
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = adminUiState.selectedRevenueMonthKey == AdminViewModel.MONTH_KEY_ALL,
                    onClick = {
                        FeedbackEngine.tap()
                        onSelectMonth(AdminViewModel.MONTH_KEY_ALL)
                    },
                    label = { Text("All Time (${adminUiState.allSubscriptionPayments.size})") },
                    modifier = Modifier.testTag("admin_revenue_month_all")
                )
                buckets.reversed().forEach { bucket ->
                    FilterChip(
                        selected = adminUiState.selectedRevenueMonthKey == bucket.monthKey,
                        onClick = {
                            FeedbackEngine.tap()
                            onSelectMonth(bucket.monthKey)
                        },
                        label = {
                            Text(
                                if (bucket.paymentCount > 0) "${bucket.label} (${bucket.paymentCount})" else bucket.label
                            )
                        },
                        modifier = Modifier.testTag("admin_revenue_month_${bucket.monthKey}")
                    )
                }
            }
        }

        // 2. Dual KPI Cards: Period Revenue + All-Time Revenue
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PharmacyHeroCard(
                    shape = RoundedCornerShape(18.dp),
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("admin_revenue_period_card")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = adminUiState.selectedRevenueMonthLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = OnPrimary.copy(alpha = 0.85f)
                        )
                        Text(
                            text = "₹${"%,.0f".format(adminUiState.selectedPeriodRevenue)}",
                            style = MaterialTheme.typography.headlineMedium,
                            color = OnPrimary,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${adminUiState.selectedPeriodPayments.size} payment(s) received",
                            style = MaterialTheme.typography.labelSmall,
                            color = OnPrimary.copy(alpha = 0.8f)
                        )
                    }
                }

                PharmacyCard(
                    modifier = Modifier
                        .weight(1f)
                        .testTag("admin_revenue_all_time_card")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "All-Time Collected",
                            style = MaterialTheme.typography.labelMedium,
                            color = OnSurfaceVariant
                        )
                        Text(
                            text = "₹${"%,.0f".format(adminUiState.stats.totalSubscriptionRevenue)}",
                            style = MaterialTheme.typography.headlineMedium,
                            color = OnBackground,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "This month: ₹${"%,.0f".format(adminUiState.stats.currentMonthRevenue)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // 3. 6-Month Bar Chart Card
        if (buckets.isNotEmpty()) {
            item {
                PharmacyCard(
                    modifier = Modifier.testTag("admin_revenue_chart_card")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "6-Month Revenue Trend",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = OnBackground
                                )
                                Text(
                                    text = "Tap any month bar to filter received payments",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OnSurfaceVariant
                                )
                            }
                            if (adminUiState.selectedRevenueMonthKey != AdminViewModel.MONTH_KEY_ALL) {
                                TextButton(
                                    onClick = { onSelectMonth(AdminViewModel.MONTH_KEY_ALL) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text("Show All")
                                }
                            }
                        }

                        SixMonthInteractiveChart(
                            buckets = buckets,
                            selectedMonthKey = adminUiState.selectedRevenueMonthKey,
                            onSelectMonth = { clickedKey ->
                                FeedbackEngine.tap()
                                val next = if (adminUiState.selectedRevenueMonthKey == clickedKey) {
                                    AdminViewModel.MONTH_KEY_ALL
                                } else clickedKey
                                onSelectMonth(next)
                            }
                        )
                    }
                }
            }
        }

        // 4. Plan-Wise Breakdown (Monthly vs Yearly)
        item {
            PlanRevenueBreakdownCard(
                periodLabel = adminUiState.selectedRevenueMonthLabel,
                breakdown = breakdown
            )
        }

        // 5. Ledger Header + Search + Export Action
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Received Payments (${filteredPayments.size})",
                            style = MaterialTheme.typography.titleMedium,
                            color = OnBackground
                        )
                        Text(
                            text = "Verified QR & manual subscription receipts",
                            style = MaterialTheme.typography.bodySmall,
                            color = OnSurfaceVariant
                        )
                    }
                    FilledTonalButton(
                        onClick = {
                            FeedbackEngine.tap()
                            onExportRevenue()
                        },
                        enabled = !adminUiState.isExporting && adminUiState.selectedPeriodPayments.isNotEmpty(),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = PrimaryContainer,
                            contentColor = OnPrimaryContainer
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("admin_export_revenue_btn")
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("CSV / PDF", style = MaterialTheme.typography.labelMedium)
                    }
                }

                OutlinedTextField(
                    value = adminUiState.searchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = { Text("Search store, UTR, method or plan...") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = "Search payments", tint = OnSurfaceVariant) },
                    trailingIcon = {
                        if (adminUiState.searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { onSearchQueryChange("") },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear search", tint = OnSurfaceVariant)
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = pharmacyTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_revenue_search_input")
                )
            }
        }

        // 6. Payment Ledger Rows
        if (filteredPayments.isEmpty()) {
            item {
                PharmacyEmptyStateCard(
                    icon = Icons.Outlined.AccountBalanceWallet,
                    title = "No payments recorded in ${adminUiState.selectedRevenueMonthLabel}",
                    subtitle = "Approved QR screenshots and manual subscription fees will appear here."
                )
            }
        } else {
            items(filteredPayments, key = { "${it.tenantId}_${it.id}" }) { payment ->
                SubscriptionPaymentLedgerCard(payment = payment)
            }
        }
    }
}

@Composable
private fun SixMonthMiniBars(
    buckets: List<MonthlyRevenueBucket>,
    selectedMonthKey: String,
    chartHeightDp: Int
) {
    val maxAmt = remember(buckets) { (buckets.maxOfOrNull { it.totalAmount } ?: 0.0).coerceAtLeast(1.0) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(chartHeightDp.dp)
        ) {
            val count = buckets.size.coerceAtLeast(1)
            val gapPx = 10.dp.toPx()
            val barWidth = ((size.width - gapPx * (count - 1)) / count).coerceAtLeast(8f)
            val baseY = size.height - 2.dp.toPx()
            drawLine(
                color = Outline,
                start = Offset(0f, baseY),
                end = Offset(size.width, baseY),
                strokeWidth = 1.dp.toPx()
            )
            buckets.forEachIndexed { idx, bucket ->
                val x = idx * (barWidth + gapPx)
                val ratio = (bucket.totalAmount / maxAmt).toFloat().coerceIn(0f, 1f)
                val barHeight = if (bucket.totalAmount > 0.0) {
                    (ratio * (baseY - 4.dp.toPx())).coerceAtLeast(6.dp.toPx())
                } else {
                    4.dp.toPx()
                }
                val isSelected = selectedMonthKey == AdminViewModel.MONTH_KEY_ALL || selectedMonthKey == bucket.monthKey
                val barColor = when {
                    bucket.totalAmount <= 0.0 -> SurfaceVariant
                    isSelected -> Primary
                    else -> Primary.copy(alpha = 0.28f)
                }
                drawRoundRect(
                    color = barColor,
                    topLeft = Offset(x, baseY - barHeight),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            buckets.forEach { bucket ->
                Text(
                    text = bucket.shortLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = OnSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SixMonthInteractiveChart(
    buckets: List<MonthlyRevenueBucket>,
    selectedMonthKey: String,
    onSelectMonth: (String) -> Unit
) {
    val maxAmt = remember(buckets) { (buckets.maxOfOrNull { it.totalAmount } ?: 0.0).coerceAtLeast(1.0) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(148.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            buckets.forEach { bucket ->
                val isActive = selectedMonthKey == AdminViewModel.MONTH_KEY_ALL || selectedMonthKey == bucket.monthKey
                val ratio = (bucket.totalAmount / maxAmt).toFloat().coerceIn(0f, 1f)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSelectMonth(bucket.monthKey) }
                        .padding(horizontal = 2.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom
                ) {
                    Text(
                        text = formatCompactRupee(bucket.totalAmount),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (bucket.totalAmount > 0.0 && isActive) Primary else OnSurfaceVariant,
                        fontWeight = if (isActive && bucket.totalAmount > 0.0) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.68f)
                            .weight(1f),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        val barFraction = if (bucket.totalAmount > 0.0) ratio.coerceAtLeast(0.08f) else 0.04f
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillMaxHeight(barFraction)
                                .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp, bottomStart = 3.dp, bottomEnd = 3.dp))
                                .background(
                                    when {
                                        bucket.totalAmount <= 0.0 -> SurfaceVariant
                                        isActive -> Primary
                                        else -> Primary.copy(alpha = 0.25f)
                                    }
                                )
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = bucket.shortLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selectedMonthKey == bucket.monthKey) Primary else OnSurfaceVariant,
                        fontWeight = if (selectedMonthKey == bucket.monthKey) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun PlanRevenueBreakdownCard(
    periodLabel: String,
    breakdown: PlanRevenueBreakdown
) {
    val grand = breakdown.grandTotal.coerceAtLeast(1.0)
    val monthlyShare = ((breakdown.monthlyTotal / grand) * 100.0).roundToInt()
    val yearlyShare = ((breakdown.yearlyTotal / grand) * 100.0).roundToInt()
    val otherShare = (100 - monthlyShare - yearlyShare).coerceAtLeast(0)

    PharmacyCard(
        modifier = Modifier.testTag("admin_plan_breakdown_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Plan-Wise Revenue ($periodLabel)",
                    style = MaterialTheme.typography.titleSmall,
                    color = OnBackground
                )
                Text(
                    text = "₹${"%,.0f".format(breakdown.grandTotal)}",
                    style = MaterialTheme.typography.titleSmall,
                    color = Primary,
                    fontWeight = FontWeight.Bold
                )
            }

            if (breakdown.grandTotal > 0.0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(SurfaceVariant),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (breakdown.monthlyTotal > 0.0) {
                        Box(
                            modifier = Modifier
                                .weight((breakdown.monthlyTotal / grand).toFloat().coerceAtLeast(0.02f))
                                .fillMaxHeight()
                                .background(Primary)
                        )
                    }
                    if (breakdown.yearlyTotal > 0.0) {
                        Box(
                            modifier = Modifier
                                .weight((breakdown.yearlyTotal / grand).toFloat().coerceAtLeast(0.02f))
                                .fillMaxHeight()
                                .background(Success)
                        )
                    }
                    if (breakdown.otherTotal > 0.0) {
                        Box(
                            modifier = Modifier
                                .weight((breakdown.otherTotal / grand).toFloat().coerceAtLeast(0.02f))
                                .fillMaxHeight()
                                .background(BillingContent)
                        )
                    }
                }
            }

            PlanBreakdownRow(
                dotColor = Primary,
                label = "Monthly Plan",
                count = breakdown.monthlyCount,
                sharePct = if (breakdown.grandTotal > 0.0) monthlyShare else 0,
                amount = breakdown.monthlyTotal
            )
            PlanBreakdownRow(
                dotColor = Success,
                label = "Yearly Plan",
                count = breakdown.yearlyCount,
                sharePct = if (breakdown.grandTotal > 0.0) yearlyShare else 0,
                amount = breakdown.yearlyTotal
            )
            if (breakdown.otherCount > 0) {
                PlanBreakdownRow(
                    dotColor = BillingContent,
                    label = "Quarterly / Other",
                    count = breakdown.otherCount,
                    sharePct = if (breakdown.grandTotal > 0.0) otherShare else 0,
                    amount = breakdown.otherTotal
                )
            }
        }
    }
}

@Composable
private fun PlanBreakdownRow(
    dotColor: Color,
    label: String,
    count: Int,
    sharePct: Int,
    amount: Double
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(dotColor)
            )
            Text(label, style = MaterialTheme.typography.bodyMedium, color = OnBackground)
            Surface(color = SurfaceVariant, shape = RoundedCornerShape(6.dp)) {
                Text(
                    text = "$count • $sharePct%",
                    style = MaterialTheme.typography.labelSmall,
                    color = OnSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        Text(
            text = "₹${"%,.0f".format(amount)}",
            style = MaterialTheme.typography.titleSmall,
            color = OnBackground,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun SubscriptionPaymentLedgerCard(payment: SubscriptionPayment) {
    val timeFmt = remember { SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()) }
    val expFmt = remember { SimpleDateFormat("dd MMM yyyy", Locale.getDefault()) }

    val (planBg, planFg) = when (payment.plan.uppercase(Locale.US)) {
        "YEARLY" -> SuccessBg to Success
        "MONTHLY" -> PrimaryContainer to Primary
        else -> BillingBg to BillingContent
    }

    PharmacyCard(
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.testTag("admin_payment_row_${payment.id}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = payment.storeName.ifBlank { payment.tenantId },
                        style = MaterialTheme.typography.titleSmall,
                        color = OnBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (payment.timestamp > 0L) timeFmt.format(Date(payment.timestamp)) else "Recorded",
                        style = MaterialTheme.typography.labelSmall,
                        color = OnSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "+₹${"%,.0f".format(payment.amount)}",
                        style = MaterialTheme.typography.titleMedium,
                        color = Success,
                        fontWeight = FontWeight.Bold
                    )
                    PharmacyBadgePill(
                        text = "${payment.plan} • ${payment.periodDays}d",
                        containerColor = planBg,
                        contentColor = planFg
                    )
                }
            }

            PharmacyWellCard(shape = RoundedCornerShape(10.dp)) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Method: ${payment.paymentMethod}",
                            style = MaterialTheme.typography.labelSmall,
                            color = OnBackground
                        )
                        if (payment.reference.isNotBlank()) {
                            Text(
                                text = "Ref: ${payment.reference}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "By ${payment.recordedBy.ifBlank { "Admin" }}",
                            style = MaterialTheme.typography.labelSmall,
                            color = OnSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (payment.newExpiresAt > 0L) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Valid till ${expFmt.format(Date(payment.newExpiresAt))}",
                                style = MaterialTheme.typography.labelSmall,
                                color = OnSurfaceVariant
                            )
                        }
                    }
                    if (payment.notes.isNotBlank()) {
                        Text(
                            text = payment.notes,
                            style = MaterialTheme.typography.labelSmall,
                            color = OnSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

private fun formatCompactRupee(amount: Double): String = when {
    amount <= 0.0 -> "₹0"
    amount >= 100_000.0 -> "₹${"%.1f".format(amount / 100_000.0)}L"
    amount >= 1_000.0 -> "₹${"%.1f".format(amount / 1_000.0)}k"
    else -> "₹${amount.roundToInt()}"
}
