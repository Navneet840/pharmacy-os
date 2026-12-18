package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.models.PaymentProofRequest
import com.example.domain.models.SubscriptionConfig
import com.example.ui.components.Base64ImagePreview
import com.example.ui.components.FullscreenImagePreviewDialog
import com.example.ui.components.MinimalActionRow
import com.example.ui.components.MinimalBottomSheet
import com.example.ui.components.MinimalDialog
import com.example.ui.components.PaymentQrImage
import com.example.ui.components.PharmacyBadgePill
import com.example.ui.components.PharmacyCard
import com.example.ui.components.PharmacyWellCard
import com.example.ui.components.pharmacyTextFieldColors
import com.example.ui.theme.*
import com.example.util.FeedbackEngine
import com.example.util.ImageCodec
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun AdminBillingQrConfigSheet(
    currentConfig: SubscriptionConfig,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSave: (SubscriptionConfig) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var monthlyFeeText by remember(currentConfig) { mutableStateOf(currentConfig.monthlyFee.toInt().toString()) }
    var monthlyDaysText by remember(currentConfig) { mutableStateOf(currentConfig.monthlyDays.toString()) }
    var yearlyFeeText by remember(currentConfig) { mutableStateOf(currentConfig.yearlyFee.toInt().toString()) }
    var yearlyDaysText by remember(currentConfig) { mutableStateOf(currentConfig.yearlyDays.toString()) }
    var defaultTrialDaysText by remember(currentConfig) { mutableStateOf(currentConfig.defaultTrialDays.toString()) }
    var paymentNote by remember(currentConfig) { mutableStateOf(currentConfig.paymentNote) }
    var qrBase64 by remember(currentConfig) { mutableStateOf(currentConfig.qrImageBase64) }
    var isEncodingQr by remember { mutableStateOf(false) }
    var formError by remember { mutableStateOf<String?>(null) }

    val qrPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            formError = null
            isEncodingQr = true
            scope.launch {
                val res = ImageCodec.encodeQrUriToBase64(context, uri)
                isEncodingQr = false
                res.onSuccess { b64 ->
                    qrBase64 = b64
                    FeedbackEngine.itemAdded()
                }.onFailure { e ->
                    formError = e.localizedMessage ?: "Unable to read QR image"
                    FeedbackEngine.error()
                }
            }
        }
    }

    MinimalBottomSheet(
        title = "Plans & Payment QR",
        subtitle = "Customize trial limit, pricing, and payment QR",
        onDismiss = onDismiss,
        footer = {
            MinimalActionRow(
                primaryLabel = "Save Billing Setup",
                primaryLoading = isSaving,
                primaryEnabled = !isEncodingQr,
                onPrimary = {
                    val mFee = monthlyFeeText.toDoubleOrNull()
                    val mDays = monthlyDaysText.toIntOrNull()
                    val yFee = yearlyFeeText.toDoubleOrNull()
                    val yDays = yearlyDaysText.toIntOrNull()
                    val tDays = defaultTrialDaysText.toIntOrNull()
                    if (tDays == null || tDays < 0 || tDays > 3650) {
                        formError = "Enter valid Trial days (0 to 3650)"
                        return@MinimalActionRow
                    }
                    if (mFee == null || mFee <= 0.0 || mDays == null || mDays < 0 || mDays > 3650) {
                        formError = "Enter valid Monthly price (> 0) and days (0 to 3650)"
                        return@MinimalActionRow
                    }
                    if (yFee == null || yFee <= 0.0 || yDays == null || yDays < 0 || yDays > 3650) {
                        formError = "Enter valid Yearly price (> 0) and days (0 to 3650)"
                        return@MinimalActionRow
                    }
                    formError = null
                    FeedbackEngine.tap()
                    onSave(
                        currentConfig.copy(
                            monthlyFee = mFee,
                            monthlyDays = mDays.coerceIn(0, 3650),
                            yearlyFee = yFee,
                            yearlyDays = yDays.coerceIn(0, 3650),
                            defaultTrialDays = tDays.coerceIn(0, 3650),
                            qrImageBase64 = qrBase64,
                            paymentNote = paymentNote.trim()
                        )
                    )
                },
                onSecondary = onDismiss,
                primaryTestTag = "admin_save_billing_config_button"
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // QR Preview & Upload Row
            PharmacyWellCard(shape = RoundedCornerShape(16.dp)) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Surface(
                        color = Surface,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.25.dp, Outline),
                        modifier = Modifier.size(96.dp)
                    ) {
                        if (isEncodingQr) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                CircularProgressIndicator(color = Primary, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                            }
                        } else {
                            PaymentQrImage(
                                qrBase64 = qrBase64,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(6.dp)
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (qrBase64.isBlank()) "Default Attached QR Active" else "Custom Admin QR Active",
                            style = MaterialTheme.typography.titleSmall,
                            color = OnBackground
                        )
                        Text(
                            text = "Shown on 5-day renewal alerts and expired lockout screens.",
                            style = MaterialTheme.typography.bodySmall,
                            color = OnSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(
                                onClick = {
                                    qrPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("admin_upload_qr_button")
                            ) {
                                Icon(Icons.Outlined.QrCode2, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Change QR", style = MaterialTheme.typography.labelMedium)
                            }
                            if (qrBase64.isNotBlank()) {
                                OutlinedButton(
                                    onClick = { qrBase64 = "" },
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("admin_remove_qr_button")
                                ) {
                                    Text("Remove QR", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }

            Text("New Store Trial Time Limit", style = MaterialTheme.typography.titleSmall, color = OnBackground)
            OutlinedTextField(
                value = defaultTrialDaysText,
                onValueChange = { defaultTrialDaysText = it.filter { ch -> ch.isDigit() } },
                label = { Text("Default Trial Days (0 to 3650)") },
                supportingText = { Text("Set 0 to require immediate QR payment on signup, or 30 for 30-day free trial") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("admin_default_trial_days_input")
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0, 7, 15, 30, 60).forEach { preset ->
                    FilterChip(
                        selected = defaultTrialDaysText.toIntOrNull() == preset,
                        onClick = {
                            FeedbackEngine.tick()
                            defaultTrialDaysText = preset.toString()
                        },
                        label = { Text("${preset}d") },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("admin_trial_preset_$preset")
                    )
                }
            }

            Text("Monthly Plan", style = MaterialTheme.typography.titleSmall, color = OnBackground)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = monthlyFeeText,
                    onValueChange = { monthlyFeeText = it.filter { ch -> ch.isDigit() || ch == '.' } },
                    label = { Text("Monthly Fee (₹)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("admin_monthly_fee_input")
                )
                OutlinedTextField(
                    value = monthlyDaysText,
                    onValueChange = { monthlyDaysText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Days") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier
                        .weight(0.75f)
                        .testTag("admin_monthly_days_input")
                )
            }

            Text("Yearly Plan", style = MaterialTheme.typography.titleSmall, color = OnBackground)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = yearlyFeeText,
                    onValueChange = { yearlyFeeText = it.filter { ch -> ch.isDigit() || ch == '.' } },
                    label = { Text("Yearly Fee (₹)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("admin_yearly_fee_input")
                )
                OutlinedTextField(
                    value = yearlyDaysText,
                    onValueChange = { yearlyDaysText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Days") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier
                        .weight(0.75f)
                        .testTag("admin_yearly_days_input")
                )
            }

            OutlinedTextField(
                value = paymentNote,
                onValueChange = { paymentNote = it },
                label = { Text("Instructions shown under QR") },
                maxLines = 2,
                modifier = Modifier.fillMaxWidth()
            )

            if (!formError.isNullOrBlank()) {
                Surface(color = ErrorBg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = formError!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = Error,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun AdminPaymentProofCard(
    proof: PaymentProofRequest,
    isActionLoading: Boolean,
    onApprove: () -> Unit,
    onReject: () -> Unit,
    onDeleteScreenshot: (() -> Unit)? = null
) {
    val timeFmt = remember { SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()) }
    var showFullScreenshot by remember { mutableStateOf(false) }
    var confirmDeleteScreenshot by remember { mutableStateOf(false) }

    val (badgeBg, badgeTint, badgeText) = when (proof.status) {
        "PENDING" -> Triple(WarningBg, Warning, "Pending Approval")
        "APPROVED" -> Triple(SuccessBg, Success, "Approved")
        else -> Triple(ErrorBg, Error, "Rejected")
    }

    PharmacyCard(
        borderColor = if (proof.status == "PENDING") Warning.copy(alpha = 0.55f) else Outline,
        modifier = Modifier.testTag("admin_proof_card_${proof.id}")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = proof.storeName.ifBlank { "Pharmacy Store" },
                        style = MaterialTheme.typography.titleMedium,
                        color = OnBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            if (proof.submittedByName.isNotBlank()) {
                                append(proof.submittedByName)
                                append(" • ")
                            }
                            append(proof.submittedByEmail)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = OnSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Sent ${timeFmt.format(Date(proof.submittedAt))}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Primary
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                PharmacyBadgePill(
                    text = badgeText,
                    containerColor = badgeBg,
                    contentColor = badgeTint
                )
            }

            // Plan + Screenshot Row
            PharmacyWellCard(shape = RoundedCornerShape(14.dp)) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (proof.screenshotBase64.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .size(82.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    FeedbackEngine.tap()
                                    showFullScreenshot = true
                                }
                                .testTag("admin_view_proof_image_${proof.id}")
                        ) {
                            Base64ImagePreview(
                                base64 = proof.screenshotBase64,
                                contentDescription = "Payment screenshot from ${proof.storeName}",
                                modifier = Modifier.fillMaxSize()
                            )
                            Surface(
                                color = Color.Black.copy(alpha = 0.55f),
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ZoomIn,
                                    contentDescription = "Zoom",
                                    tint = Color.White,
                                    modifier = Modifier
                                        .padding(3.dp)
                                        .size(14.dp)
                                )
                            }
                        }
                    } else {
                        Surface(
                            color = SurfaceVariant,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, Outline),
                            modifier = Modifier.size(82.dp)
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize().padding(6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ImageNotSupported,
                                    contentDescription = "Screenshot deleted",
                                    tint = OnSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "Deleted",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OnSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "${proof.plan} Plan • ₹${"%,.0f".format(proof.amount)}",
                            style = MaterialTheme.typography.titleSmall,
                            color = OnBackground,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Extends validity by ${proof.periodDays} days",
                            style = MaterialTheme.typography.bodySmall,
                            color = OnSurfaceVariant
                        )
                        if (proof.utrReference.isNotBlank()) {
                            Text(
                                text = "UTR: ${proof.utrReference}",
                                style = MaterialTheme.typography.labelSmall,
                                color = OnBackground
                            )
                        }
                        if (proof.notes.isNotBlank()) {
                            Text(
                                text = "Note: ${proof.notes}",
                                style = MaterialTheme.typography.labelSmall,
                                color = OnSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (proof.adminNote.isNotBlank() && proof.status != "PENDING") {
                Text(
                    text = "Reviewed by ${proof.reviewedBy.ifBlank { "Admin" }} • ${proof.adminNote}",
                    style = MaterialTheme.typography.labelSmall,
                    color = OnSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (proof.screenshotBase64.isNotBlank()) {
                    OutlinedButton(
                        onClick = {
                            FeedbackEngine.tap()
                            showFullScreenshot = true
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("admin_zoom_proof_${proof.id}")
                    ) {
                        Icon(Icons.Outlined.ZoomIn, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("View HD", style = MaterialTheme.typography.labelMedium)
                    }
                } else {
                    PharmacyBadgePill(
                        text = "Screenshot deleted",
                        containerColor = SurfaceVariant,
                        contentColor = OnSurfaceVariant
                    )
                }

                if (proof.status == "PENDING") {
                    OutlinedButton(
                        onClick = {
                            FeedbackEngine.tick()
                            onReject()
                        },
                        enabled = !isActionLoading,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Error),
                        border = BorderStroke(1.dp, Error.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("admin_reject_proof_${proof.id}")
                    ) {
                        Text("Reject", style = MaterialTheme.typography.labelMedium)
                    }

                    Button(
                        onClick = {
                            FeedbackEngine.tap()
                            onApprove()
                        },
                        enabled = !isActionLoading,
                        colors = ButtonDefaults.buttonColors(containerColor = Primary, contentColor = OnPrimary),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("admin_approve_proof_${proof.id}")
                    ) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Approve (+${proof.periodDays}d)", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                } else if (proof.screenshotBase64.isNotBlank() && onDeleteScreenshot != null) {
                    OutlinedButton(
                        onClick = {
                            FeedbackEngine.tick()
                            confirmDeleteScreenshot = true
                        },
                        enabled = !isActionLoading,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Error),
                        border = BorderStroke(1.dp, Error.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("admin_delete_proof_screenshot_${proof.id}")
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Delete Screenshot", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }

    if (showFullScreenshot && proof.screenshotBase64.isNotBlank()) {
        FullscreenImagePreviewDialog(
            title = "${proof.storeName} • ₹${"%,.0f".format(proof.amount)}",
            subtitle = "${proof.submittedByEmail} • ${timeFmt.format(Date(proof.submittedAt))}",
            imageBase64 = proof.screenshotBase64,
            onDismiss = { showFullScreenshot = false }
        )
    }

    if (confirmDeleteScreenshot) {
        MinimalDialog(
            title = "Delete Payment Screenshot?",
            subtitle = "Permanently remove the image for ${proof.storeName} (₹${"%,.0f".format(proof.amount)}). Payment record and UTR stay intact.",
            icon = Icons.Outlined.DeleteOutline,
            iconTint = Error,
            iconBackground = ErrorBg,
            onDismiss = { confirmDeleteScreenshot = false },
            actions = {
                MinimalActionRow(
                    primaryLabel = "Delete",
                    primaryDestructive = true,
                    primaryLoading = isActionLoading,
                    onPrimary = {
                        onDeleteScreenshot?.invoke()
                        confirmDeleteScreenshot = false
                    },
                    onSecondary = { confirmDeleteScreenshot = false },
                    primaryTestTag = "admin_confirm_delete_proof_screenshot_btn"
                )
            }
        )
    }
}

@Composable
fun AdminApproveProofDialog(
    proof: PaymentProofRequest,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (adminNote: String, overrideDays: Int) -> Unit
) {
    var note by remember { mutableStateOf("") }
    var daysText by remember(proof.id) { mutableStateOf(proof.periodDays.coerceAtLeast(0).toString()) }
    val parsedDays = (daysText.toIntOrNull() ?: proof.periodDays).coerceIn(0, 3650)
    val timeFmt = remember { SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()) }

    MinimalDialog(
        title = "Approve & Extend Store?",
        subtitle = "${proof.storeName} • ${proof.plan} (₹${"%,.0f".format(proof.amount)}) adds $parsedDays days validity.",
        icon = Icons.Filled.Verified,
        iconTint = Success,
        iconBackground = SuccessBg,
        onDismiss = onDismiss,
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Submitted by ${proof.submittedByName.ifBlank { proof.submittedByEmail }} at ${timeFmt.format(Date(proof.submittedAt))}",
                    style = MaterialTheme.typography.bodySmall,
                    color = OnSurfaceVariant
                )
                OutlinedTextField(
                    value = daysText,
                    onValueChange = { daysText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Days to Add (0 to 3650)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_approve_proof_days_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0, 30, 90, 365).forEach { preset ->
                        FilterChip(
                            selected = daysText.toIntOrNull() == preset,
                            onClick = {
                                FeedbackEngine.tick()
                                daysText = preset.toString()
                            },
                            label = { Text("${preset}d") },
                            shape = RoundedCornerShape(10.dp)
                        )
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Approval Note (Optional)") },
                    placeholder = { Text("e.g. Verified UPI credit") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        actions = {
            MinimalActionRow(
                primaryLabel = "Approve (+${parsedDays}d)",
                primaryEnabled = daysText.toIntOrNull() != null,
                primaryLoading = isLoading,
                onPrimary = { onConfirm(note, parsedDays) },
                onSecondary = onDismiss,
                primaryTestTag = "admin_confirm_approve_proof_btn"
            )
        }
    )
}

@Composable
fun AdminExtendValidityDialog(
    storeName: String,
    defaultDays: Int = 30,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (days: Int, resetFromToday: Boolean) -> Unit
) {
    var daysText by remember { mutableStateOf(defaultDays.coerceIn(0, 3650).toString()) }
    var resetFromToday by remember { mutableStateOf(false) }
    val parsedDays = (daysText.toIntOrNull() ?: defaultDays).coerceIn(0, 3650)

    MinimalDialog(
        title = "Edit Store Time Limit",
        subtitle = storeName,
        icon = Icons.Outlined.EditCalendar,
        iconTint = Primary,
        iconBackground = PrimaryContainer,
        onDismiss = onDismiss,
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = daysText,
                    onValueChange = { raw ->
                        val digits = raw.filter { ch -> ch.isDigit() }
                        daysText = digits
                        if (digits == "0") {
                            resetFromToday = true
                        }
                    },
                    label = { Text("Validity Days (0 to 3650)") },
                    supportingText = {
                        Text(
                            if (parsedDays == 0) "0 days expires the store immediately"
                            else if (resetFromToday) "Sets expiry to $parsedDays days from today"
                            else "Adds $parsedDays days onto active expiry"
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_extend_days_input")
                )

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0, 7, 15, 30, 90).forEach { preset ->
                        FilterChip(
                            selected = daysText.toIntOrNull() == preset,
                            onClick = {
                                FeedbackEngine.tick()
                                daysText = preset.toString()
                                if (preset == 0) resetFromToday = true
                            },
                            label = { Text(if (preset == 0) "0d" else "+${preset}d") },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("admin_extend_preset_$preset")
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !resetFromToday,
                        enabled = parsedDays > 0,
                        onClick = { resetFromToday = false },
                        label = { Text("Add to Expiry") },
                        shape = RoundedCornerShape(10.dp)
                    )
                    FilterChip(
                        selected = resetFromToday,
                        onClick = { resetFromToday = true },
                        label = { Text("Set From Today") },
                        shape = RoundedCornerShape(10.dp)
                    )
                }
            }
        },
        actions = {
            MinimalActionRow(
                primaryLabel = if (parsedDays == 0) "Set 0d (Expire)" else if (resetFromToday) "Set ${parsedDays}d" else "Add +${parsedDays}d",
                primaryEnabled = daysText.toIntOrNull() != null,
                primaryLoading = isLoading,
                primaryDestructive = parsedDays == 0,
                onPrimary = { onConfirm(parsedDays, resetFromToday) },
                onSecondary = onDismiss,
                primaryTestTag = "admin_confirm_extend_days_btn"
            )
        }
    )
}

@Composable
fun AdminRejectProofDialog(
    proof: PaymentProofRequest,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (reason: String) -> Unit
) {
    var reason by remember { mutableStateOf("Screenshot unclear or payment not received yet. Please re-upload.") }

    MinimalDialog(
        title = "Reject Payment Proof?",
        subtitle = "Tell ${proof.storeName} why this screenshot could not be approved so they can upload again.",
        icon = Icons.Filled.ErrorOutline,
        iconTint = Error,
        iconBackground = ErrorBg,
        onDismiss = onDismiss,
        content = {
            OutlinedTextField(
                value = reason,
                onValueChange = { reason = it },
                label = { Text("Reason for Store Owner") },
                maxLines = 3,
                modifier = Modifier.fillMaxWidth()
            )
        },
        actions = {
            MinimalActionRow(
                primaryLabel = "Reject Proof",
                primaryDestructive = true,
                primaryLoading = isLoading,
                onPrimary = { onConfirm(reason) },
                onSecondary = onDismiss,
                primaryTestTag = "admin_confirm_reject_proof_btn"
            )
        }
    )
}
