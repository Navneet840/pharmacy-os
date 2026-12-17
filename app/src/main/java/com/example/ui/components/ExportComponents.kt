package com.example.ui.components

import android.content.Context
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.models.*
import com.example.ui.theme.*
import com.example.util.FeedbackEngine
import com.example.util.LedgerExportManager
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

data class SelectableExportTarget(
    val id: String,
    val name: String,
    val detail: String = ""
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickExportBottomSheet(
    initialScope: ExportScope,
    initialTargetId: String? = null,
    initialTargetName: String? = null,
    availableTargets: List<SelectableExportTarget> = emptyList(),
    customers: List<Customer>,
    customerPayments: List<CustomerPayment>,
    suppliers: List<Supplier>,
    supplierPayments: List<SupplierPayment>,
    sales: List<Sale>,
    purchases: List<Purchase>,
    isExporting: Boolean,
    onExport: (
        scope: ExportScope,
        statusFilter: ExportStatusFilter,
        formatChoice: ExportFormatChoice,
        targetId: String?,
        targetName: String?,
        onComplete: (Result<List<ExportFileRecord>>) -> Unit
    ) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var selectedStatus by remember(initialScope, initialTargetId) { mutableStateOf(ExportStatusFilter.ALL) }
    var selectedFormat by remember(initialScope, initialTargetId) { mutableStateOf(ExportFormatChoice.BOTH) }
    var selectedTargetId by remember(initialTargetId) { mutableStateOf(initialTargetId) }
    var selectedTargetName by remember(initialTargetName) { mutableStateOf(initialTargetName) }
    var exportedFiles by remember { mutableStateOf<List<ExportFileRecord>?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var pendingSaveCopyRecord by remember { mutableStateOf<ExportFileRecord?>(null) }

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

    val previewSnapshot = remember(
        initialScope,
        selectedStatus,
        selectedTargetId,
        selectedTargetName,
        customers,
        customerPayments,
        suppliers,
        supplierPayments,
        sales,
        purchases
    ) {
        LedgerExportManager.buildExportSnapshot(
            scope = initialScope,
            statusFilter = selectedStatus,
            customers = customers,
            customerPayments = customerPayments,
            suppliers = suppliers,
            supplierPayments = supplierPayments,
            sales = sales,
            purchases = purchases,
            targetId = selectedTargetId,
            targetName = selectedTargetName
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (selectedTargetName != null) "Export ${selectedTargetName}" else "Export ${initialScope.label}",
                        style = MaterialTheme.typography.titleLarge,
                        color = OnBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Saves inside app archive & phone Downloads",
                        style = MaterialTheme.typography.bodySmall,
                        color = OnSurfaceVariant
                    )
                }
                IconButton(
                    onClick = {
                        FeedbackEngine.tick()
                        onDismiss()
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Close", tint = OnSurfaceVariant)
                }
            }

            if (initialTargetId != null && selectedTargetName != null) {
                Surface(
                    color = PrimaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Outlined.Person, contentDescription = null, tint = Primary, modifier = Modifier.size(16.dp))
                        Text(
                            text = "Individual Statement: $selectedTargetName",
                            style = MaterialTheme.typography.labelLarge,
                            color = OnPrimaryContainer
                        )
                    }
                }
            } else if (availableTargets.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Particular Account (Optional)",
                        style = MaterialTheme.typography.labelMedium,
                        color = OnSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = selectedTargetId == null,
                            onClick = {
                                FeedbackEngine.tick()
                                selectedTargetId = null
                                selectedTargetName = null
                                exportedFiles = null
                            },
                            label = { Text("Everyone") },
                            shape = RoundedCornerShape(10.dp)
                        )
                        availableTargets.forEach { t ->
                            FilterChip(
                                selected = selectedTargetId == t.id,
                                onClick = {
                                    FeedbackEngine.tick()
                                    selectedTargetId = t.id
                                    selectedTargetName = t.name
                                    exportedFiles = null
                                },
                                label = { Text(t.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                shape = RoundedCornerShape(10.dp)
                            )
                        }
                    }
                }
            }

            // Status Filter
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Payment Status", style = MaterialTheme.typography.labelMedium, color = OnSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExportStatusFilter.entries.forEach { status ->
                        FilterChip(
                            selected = selectedStatus == status,
                            onClick = {
                                FeedbackEngine.tick()
                                selectedStatus = status
                                exportedFiles = null
                                errorMsg = null
                            },
                            label = { Text(status.label) },
                            shape = RoundedCornerShape(10.dp)
                        )
                    }
                }
            }

            // Format Choice
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("File Format", style = MaterialTheme.typography.labelMedium, color = OnSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExportFormatChoice.entries.forEach { fmt ->
                        FilterChip(
                            selected = selectedFormat == fmt,
                            onClick = {
                                FeedbackEngine.tick()
                                selectedFormat = fmt
                                exportedFiles = null
                                errorMsg = null
                            },
                            label = { Text(fmt.label) },
                            shape = RoundedCornerShape(10.dp)
                        )
                    }
                }
            }

            // Live Preview Box
            PharmacyWellCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "${previewSnapshot.rows.size} entries ready",
                            style = MaterialTheme.typography.titleSmall,
                            color = OnBackground
                        )
                        Text(
                            text = "Paid: ₹${"%,.2f".format(previewSnapshot.totalPaid)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Success
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "Pending",
                            style = MaterialTheme.typography.labelSmall,
                            color = OnSurfaceVariant
                        )
                        Text(
                            text = "₹${"%,.2f".format(previewSnapshot.totalPending)}",
                            style = MaterialTheme.typography.titleSmall,
                            color = if (previewSnapshot.totalPending > 0.01) Error else Success
                        )
                    }
                }
            }

            if (errorMsg != null) {
                Text(
                    text = errorMsg ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    color = Error
                )
            }

            // Export Button
            Button(
                onClick = {
                    errorMsg = null
                    onExport(
                        initialScope,
                        selectedStatus,
                        selectedFormat,
                        selectedTargetId,
                        selectedTargetName
                    ) { result ->
                        result.onSuccess { files ->
                            FeedbackEngine.paymentSuccess()
                            exportedFiles = files
                        }.onFailure { err ->
                            FeedbackEngine.error()
                            errorMsg = err.message ?: "Export failed"
                        }
                    }
                },
                enabled = previewSnapshot.rows.isNotEmpty() && !isExporting,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Primary, contentColor = OnPrimary),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                if (isExporting) {
                    CircularProgressIndicator(color = OnPrimary, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Outlined.FileDownload, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Export & Save to Phone", style = MaterialTheme.typography.labelLarge)
                }
            }

            // Newly Exported Files Actions
            AnimatedVisibility(
                visible = !exportedFiles.isNullOrEmpty(),
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    exportedFiles?.forEach { fileRec ->
                        ExportedFileActionBanner(
                            record = fileRec,
                            onOpen = { openRecordInViewer(context, fileRec) },
                            onShare = { shareRecord(context, fileRec) },
                            onSaveCopy = {
                                FeedbackEngine.tap()
                                pendingSaveCopyRecord = fileRec
                                saveCopyLauncher.launch(fileRec.fileName)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ExportedFileActionBanner(
    record: ExportFileRecord,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onSaveCopy: () -> Unit
) {
    Surface(
        color = SuccessBg,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, Success.copy(alpha = 0.3f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Success, modifier = Modifier.size(20.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${record.format.label} saved",
                        style = MaterialTheme.typography.titleSmall,
                        color = OnBackground
                    )
                    Text(
                        text = if (record.savedToDownloads) {
                            "Saved in app & Downloads/PharmacyOS"
                        } else {
                            "Saved in app archive • Tap Save Copy for Downloads"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Success
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = onOpen,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = Surface, contentColor = Primary)
                ) {
                    Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Open", style = MaterialTheme.typography.labelMedium)
                }
                FilledTonalButton(
                    onClick = onShare,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = Surface, contentColor = OnBackground)
                ) {
                    Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Share", style = MaterialTheme.typography.labelMedium)
                }
                if (!record.savedToDownloads) {
                    FilledTonalButton(
                        onClick = onSaveCopy,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = Surface, contentColor = OnBackground)
                    ) {
                        Icon(Icons.Outlined.SaveAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Save", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
fun SavedExportArchiveCard(
    record: ExportFileRecord,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onSaveCopy: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sdf = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()) }
    val sizeLabel = remember(record.sizeBytes) {
        if (record.sizeBytes < 1024) "${record.sizeBytes} B"
        else "${(record.sizeBytes / 1024.0).coerceAtLeast(1.0).toInt()} KB"
    }
    val isPdf = record.format == ExportFormat.PDF

    PharmacyCard(modifier = modifier) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = if (isPdf) ErrorBg else BillingBg,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, (if (isPdf) Error else BillingContent).copy(alpha = 0.25f)),
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isPdf) Icons.Outlined.PictureAsPdf else Icons.Outlined.TableChart,
                                contentDescription = record.format.label,
                                tint = if (isPdf) Error else BillingContent,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = record.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = OnBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${record.recordCount} rows • $sizeLabel • ${sdf.format(Date(record.createdAt))}",
                            style = MaterialTheme.typography.bodySmall,
                            color = OnSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        Icons.Outlined.DeleteOutline,
                        contentDescription = "Delete export",
                        tint = OnSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Status & location pills
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                PharmacyBadgePill(
                    text = if (isPdf) "PDF" else "CSV",
                    containerColor = PrimaryContainer,
                    contentColor = OnPrimaryContainer
                )
                PharmacyBadgePill(
                    text = record.statusFilter.label,
                    containerColor = when (record.statusFilter) {
                        ExportStatusFilter.PAID -> SuccessBg
                        ExportStatusFilter.PENDING -> ErrorBg
                        ExportStatusFilter.ALL -> SurfaceVariant
                    },
                    contentColor = when (record.statusFilter) {
                        ExportStatusFilter.PAID -> Success
                        ExportStatusFilter.PENDING -> Error
                        ExportStatusFilter.ALL -> OnSurfaceVariant
                    }
                )
                if (record.savedToDownloads) {
                    PharmacyBadgePill(
                        text = "Downloads ✓",
                        containerColor = SuccessBg,
                        contentColor = Success
                    )
                }
            }

            // Quick monetary summary
            PharmacyWellCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Paid: ₹${"%,.0f".format(record.paidTotal)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = Success
                    )
                    Text(
                        text = "Pending: ₹${"%,.0f".format(record.pendingTotal)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (record.pendingTotal > 0.01) Error else OnSurfaceVariant
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = onOpen,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = PrimaryContainer,
                        contentColor = OnPrimaryContainer
                    )
                ) {
                    Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Open", style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = onShare,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, OutlineStrong),
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Share", style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = onSaveCopy,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, OutlineStrong),
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp)
                ) {
                    Icon(Icons.Outlined.SaveAlt, contentDescription = "Save Copy", modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

fun openRecordInViewer(context: Context, record: ExportFileRecord) {
    FeedbackEngine.tap()
    val intent = LedgerExportManager.buildOpenIntent(context, record)
    if (intent == null) {
        FeedbackEngine.error()
        Toast.makeText(context, "File not found on device", Toast.LENGTH_SHORT).show()
        return
    }
    try {
        context.startActivity(intent)
    } catch (_: Exception) {
        // Fallback to share sheet if no dedicated PDF/CSV viewer is installed
        val share = LedgerExportManager.buildShareIntent(context, record)
        if (share != null) {
            context.startActivity(share)
        } else {
            Toast.makeText(context, "No viewer app found; try Share", Toast.LENGTH_SHORT).show()
        }
    }
}

fun shareRecord(context: Context, record: ExportFileRecord) {
    FeedbackEngine.tap()
    val intent = LedgerExportManager.buildShareIntent(context, record)
    if (intent != null) {
        context.startActivity(intent)
    } else {
        FeedbackEngine.error()
        Toast.makeText(context, "File not found on device", Toast.LENGTH_SHORT).show()
    }
}
