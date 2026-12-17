package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.models.StockAlertItem
import com.example.domain.models.StockAlertLevel
import com.example.ui.theme.*
import com.example.util.FeedbackEngine
import java.text.SimpleDateFormat
import java.util.*

/**
 * Slim floating top pill notification for low-stock / out-of-stock warnings.
 * Floats cleanly above screen content without causing layout jumps and auto-dismisses.
 */
@Composable
fun StockAlertBanner(
    alert: StockAlertItem?,
    onDismiss: () -> Unit,
    onViewInventory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isCritical = alert != null && (alert.alertLevel == StockAlertLevel.CRITICAL || alert.currentStock <= 0)
    val summary = remember(alert) {
        if (alert == null) ""
        else if (isCritical) "${alert.productName} · Out of stock"
        else "${alert.productName} · ${alert.currentStock} left"
    }

    MinimalFloatingPill(
        visible = alert != null,
        message = summary,
        tone = if (isCritical) MinimalPillTone.ERROR else MinimalPillTone.WARNING,
        actionLabel = "View",
        onAction = onViewInventory,
        onDismiss = onDismiss,
        autoDismissKey = alert?.id,
        autoDismissMs = 4200L,
        testTag = "stock_alert_banner",
        modifier = modifier
    )
}

/**
 * Clean bottom sheet listing items below their reorder threshold.
 */
@Composable
fun StockAlertCenterDialog(
    alerts: List<StockAlertItem>,
    onDismiss: () -> Unit,
    onViewAllInInventory: () -> Unit,
    onSimulateTestAlert: () -> Unit
) {
    val sdf = remember { SimpleDateFormat("hh:mm a", Locale.getDefault()) }

    MinimalBottomSheet(
        title = "Stock Alerts",
        subtitle = if (alerts.isEmpty()) "All stock levels healthy" else "${alerts.size} item${if (alerts.size == 1) "" else "s"} below reorder level",
        onDismiss = onDismiss,
        headerTrailing = {
            TextButton(
                onClick = {
                    FeedbackEngine.tick()
                    onSimulateTestAlert()
                },
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("simulate_stock_alert_btn")
            ) {
                Text("Test", style = MaterialTheme.typography.labelMedium, color = OnSurfaceVariant)
            }
        },
        footer = {
            MinimalActionRow(
                primaryLabel = "Open Inventory",
                onPrimary = {
                    FeedbackEngine.tap()
                    onDismiss()
                    onViewAllInInventory()
                },
                secondaryLabel = "Close",
                onSecondary = onDismiss,
                primaryTestTag = "dialog_view_inventory_btn"
            )
        }
    ) {
        if (alerts.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(SuccessBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = Success,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Everything is stocked",
                    style = MaterialTheme.typography.titleSmall,
                    color = OnSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "No medicines are below reorder level right now.",
                    style = MaterialTheme.typography.bodySmall,
                    color = OnSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
            ) {
                itemsIndexed(alerts, key = { _, item -> item.id }) { index, item ->
                    val isCritical = item.alertLevel == StockAlertLevel.CRITICAL || item.currentStock <= 0
                    val statusColor = if (isCritical) Error else Warning
                    val statusBg = if (isCritical) ErrorBg else WarningBg

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(statusColor)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.productName,
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                color = OnSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Min ${item.threshold} · ${sdf.format(Date(item.timestamp))}",
                                style = MaterialTheme.typography.bodySmall,
                                color = OnSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        PharmacyBadgePill(
                            text = if (isCritical) "Out" else "${item.currentStock} left",
                            containerColor = statusBg,
                            contentColor = statusColor,
                            shape = RoundedCornerShape(999.dp)
                        )
                    }

                    if (index < alerts.lastIndex) {
                        HorizontalDivider(color = OutlineSubtle, thickness = 1.dp)
                    }
                }
            }
        }
    }
}
