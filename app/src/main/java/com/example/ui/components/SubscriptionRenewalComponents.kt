package com.example.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.domain.models.PaymentProofRequest
import com.example.domain.models.SubscriptionConfig
import com.example.domain.models.SupportChatSendState
import com.example.domain.models.SupportMessage
import com.example.domain.models.SupportThread
import com.example.domain.models.Tenant
import com.example.ui.theme.*
import com.example.util.FeedbackEngine
import com.example.util.ImageCodec
import com.example.viewmodel.ProofSubmissionState
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun PaymentQrImage(
    qrBase64: String,
    contentDescription: String = "Admin Payment QR Code",
    modifier: Modifier = Modifier
) {
    val decodedBitmap = remember(qrBase64) {
        if (qrBase64.isNotBlank()) ImageCodec.decodeBase64ToImageBitmap(qrBase64) else null
    }
    if (decodedBitmap != null) {
        Image(
            bitmap = decodedBitmap,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = modifier
        )
    } else {
        Image(
            painter = painterResource(id = R.drawable.ic_payment_qr_default),
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = modifier
        )
    }
}

@Composable
fun Base64ImagePreview(
    base64: String,
    contentDescription: String,
    contentScale: ContentScale = ContentScale.Crop,
    modifier: Modifier = Modifier
) {
    val bitmap: ImageBitmap? = remember(base64) { ImageCodec.decodeBase64ToImageBitmap(base64) }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = modifier
        )
    } else {
        Box(
            modifier = modifier.background(SurfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.BrokenImage,
                contentDescription = contentDescription,
                tint = OnSurfaceVariant
            )
        }
    }
}

@Composable
fun FullscreenImagePreviewDialog(
    title: String,
    subtitle: String? = null,
    imageBase64: String? = null,
    useDefaultQrFallback: Boolean = false,
    onDismiss: () -> Unit
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = Color(0xFF0E1412),
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!subtitle.isNullOrBlank()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.72f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (scale > 1.05f) {
                        TextButton(
                            onClick = {
                                scale = 1f
                                offset = Offset.Zero
                            }
                        ) {
                            Text("Reset (${"%.1f".format(scale)}x)", color = PrimaryContainer)
                        }
                    }
                    IconButton(
                        onClick = {
                            FeedbackEngine.tick()
                            onDismiss()
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("fullscreen_image_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Close preview",
                            tint = Color.White
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val newScale = (scale * zoom).coerceIn(1f, 4.5f)
                                scale = newScale
                                offset = if (newScale > 1f) {
                                    Offset(offset.x + pan.x, offset.y + pan.y)
                                } else {
                                    Offset.Zero
                                }
                            }
                        }
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (scale > 1.2f) {
                                        scale = 1f
                                        offset = Offset.Zero
                                    } else {
                                        scale = 2.5f
                                    }
                                }
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    val imgModifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y
                        )

                    if (!imageBase64.isNullOrBlank()) {
                        Base64ImagePreview(
                            base64 = imageBase64,
                            contentDescription = title,
                            contentScale = ContentScale.Fit,
                            modifier = imgModifier
                        )
                    } else if (useDefaultQrFallback) {
                        PaymentQrImage(
                            qrBase64 = "",
                            contentDescription = title,
                            modifier = imgModifier
                        )
                    }
                }

                Text(
                    text = "Pinch or double-tap to zoom in and inspect details",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.65f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 14.dp)
                )
            }
        }
    }
}

@Composable
fun SubscriptionExpiredScreen(
    tenant: Tenant,
    userEmail: String,
    senderName: String,
    subscriptionConfig: SubscriptionConfig,
    paymentProofs: List<PaymentProofRequest>,
    proofSubmissionState: ProofSubmissionState,
    isPlatformAdmin: Boolean = false,
    onSubmitProof: (
        plan: String,
        amount: Double,
        periodDays: Int,
        utrReference: String,
        notes: String,
        screenshotBase64: String
    ) -> Unit,
    onClearProofMessages: () -> Unit,
    supportThread: SupportThread? = null,
    supportMessages: List<SupportMessage> = emptyList(),
    supportSendState: SupportChatSendState = SupportChatSendState(),
    onSendSupportMessage: (text: String, imageBase64: String, onSuccess: () -> Unit) -> Unit = { _, _, _ -> },
    onMarkSupportRead: () -> Unit = {},
    onClearSupportError: () -> Unit = {},
    onOpenPlatformAdmin: (() -> Unit)? = null,
    onSignOut: () -> Unit
) {
    val dateFmt = remember { SimpleDateFormat("dd MMM yyyy", Locale.getDefault()) }
    val expiredDateLabel = remember(tenant.effectiveExpiryAt) {
        dateFmt.format(Date(tenant.effectiveExpiryAt))
    }
    val wasTrial = tenant.subscriptionPlan == "TRIAL" || tenant.subscriptionStatus == "TRIAL"
    var activeLegalDoc by remember { mutableStateOf<LegalDocumentType?>(null) }
    var showSupportChat by remember { mutableStateOf(false) }
    val supportUnreadCount = supportThread?.unreadByStoreCount ?: 0

    LaunchedEffect(showSupportChat, supportUnreadCount) {
        if (showSupportChat && supportUnreadCount > 0) {
            onMarkSupportRead()
        }
    }

    Surface(
        color = Background,
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    // Header Lockout Card
                    PharmacyCard(
                        borderWidth = 1.5.dp,
                        borderColor = Error.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(22.dp),
                        shadowElevation = 3.dp
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Surface(
                                color = ErrorBg,
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(1.dp, Error.copy(alpha = 0.25f)),
                                modifier = Modifier.size(56.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.LockClock,
                                        contentDescription = "Subscription Expired",
                                        tint = Error,
                                        modifier = Modifier.size(30.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            PharmacyBadgePill(
                                text = if (wasTrial) "Free Trial Ended" else "Subscription Expired",
                                containerColor = ErrorBg,
                                contentColor = Error,
                                shape = RoundedCornerShape(999.dp)
                            )

                            Spacer(modifier = Modifier.height(10.dp))

                            Text(
                                text = tenant.name.ifBlank { "Pharmacy Workspace" },
                                style = MaterialTheme.typography.titleLarge,
                                color = OnBackground,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Access paused on $expiredDateLabel. Pay via QR below and send your payment screenshot to reactivate instantly after Admin confirmation.",
                                style = MaterialTheme.typography.bodySmall,
                                color = OnSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    SubscriptionRenewalContent(
                        tenant = tenant,
                        senderEmail = userEmail,
                        senderName = senderName,
                        config = subscriptionConfig,
                        paymentProofs = paymentProofs,
                        submissionState = proofSubmissionState,
                        onSubmitProof = onSubmitProof,
                        onClearMessages = onClearProofMessages
                    )

                    FilledTonalButton(
                        onClick = {
                            FeedbackEngine.tap()
                            showSupportChat = true
                        },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (supportUnreadCount > 0) Primary else Surface,
                            contentColor = if (supportUnreadCount > 0) OnPrimary else OnBackground
                        ),
                        border = BorderStroke(
                            1.25.dp,
                            if (supportUnreadCount > 0) HeroBorder else OutlineStrong
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("expired_support_chat_btn")
                    ) {
                        Icon(Icons.Outlined.SupportAgent, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (supportUnreadCount > 0) {
                                "Support Chat ($supportUnreadCount new reply)"
                            } else {
                                "Need Help? Message Support / Screenshot"
                            },
                            style = MaterialTheme.typography.labelLarge
                        )
                    }

                    if (isPlatformAdmin && onOpenPlatformAdmin != null) {
                        FilledTonalButton(
                            onClick = {
                                FeedbackEngine.tap()
                                onOpenPlatformAdmin()
                            },
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = PrimaryContainer,
                                contentColor = OnPrimaryContainer
                            ),
                            border = BorderStroke(1.dp, Primary.copy(alpha = 0.35f)),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("expired_open_admin_button")
                        ) {
                            Icon(Icons.Outlined.AdminPanelSettings, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Open Platform Admin", style = MaterialTheme.typography.labelLarge)
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            FeedbackEngine.tick()
                            onSignOut()
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = Surface,
                            contentColor = OnBackground
                        ),
                        border = BorderStroke(1.25.dp, OutlineStrong),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("expired_sign_out_button")
                    ) {
                        Icon(Icons.Outlined.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Sign Out ($userEmail)", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }

                    LegalFooterLinksRow(
                        onOpenPrivacy = { activeLegalDoc = LegalDocumentType.PRIVACY_POLICY },
                        onOpenTerms = { activeLegalDoc = LegalDocumentType.TERMS_AND_CONDITIONS }
                    )

                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }

    activeLegalDoc?.let { docType ->
        LegalDocumentSheet(
            initialType = docType,
            onDismiss = { activeLegalDoc = null }
        )
    }

    if (showSupportChat) {
        SupportChatDialog(
            title = "PharmacyOS Support",
            subtitle = tenant.name.ifBlank { userEmail },
            viewerRole = "STORE",
            thread = supportThread,
            messages = supportMessages,
            sendState = supportSendState,
            onDismiss = { showSupportChat = false },
            onSendMessage = onSendSupportMessage,
            onClearError = onClearSupportError
        )
    }
}

@Composable
fun EarlyRenewalBottomSheet(
    tenant: Tenant,
    userEmail: String,
    senderName: String,
    subscriptionConfig: SubscriptionConfig,
    paymentProofs: List<PaymentProofRequest>,
    proofSubmissionState: ProofSubmissionState,
    onSubmitProof: (
        plan: String,
        amount: Double,
        periodDays: Int,
        utrReference: String,
        notes: String,
        screenshotBase64: String
    ) -> Unit,
    onClearProofMessages: () -> Unit,
    onDismiss: () -> Unit
) {
    val daysLeft = remember(tenant.effectiveExpiryAt) { tenant.daysRemaining() }
    val dateFmt = remember { SimpleDateFormat("dd MMM yyyy", Locale.getDefault()) }

    MinimalBottomSheet(
        title = "Renew Subscription",
        subtitle = if (daysLeft > 0) "$daysLeft day(s) remaining • ends ${dateFmt.format(Date(tenant.effectiveExpiryAt))}" else "Extend store validity",
        onDismiss = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SubscriptionRenewalContent(
                tenant = tenant,
                senderEmail = userEmail,
                senderName = senderName,
                config = subscriptionConfig,
                paymentProofs = paymentProofs,
                submissionState = proofSubmissionState,
                onSubmitProof = onSubmitProof,
                onClearMessages = onClearProofMessages
            )
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
fun SubscriptionRenewalContent(
    tenant: Tenant,
    senderEmail: String,
    senderName: String,
    config: SubscriptionConfig,
    paymentProofs: List<PaymentProofRequest>,
    submissionState: ProofSubmissionState,
    onSubmitProof: (
        plan: String,
        amount: Double,
        periodDays: Int,
        utrReference: String,
        notes: String,
        screenshotBase64: String
    ) -> Unit,
    onClearMessages: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedPlan by remember { mutableStateOf("MONTHLY") } // MONTHLY | YEARLY
    var screenshotBase64 by remember { mutableStateOf("") }
    var isEncodingImage by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }
    var utrReference by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }

    var previewZoomState by remember { mutableStateOf<Triple<String, String?, String?>?>(null) }
    var previewQrFullscreen by remember { mutableStateOf(false) }

    val selectedAmount = if (selectedPlan == "YEARLY") config.yearlyFee else config.monthlyFee
    val selectedDays = if (selectedPlan == "YEARLY") config.yearlyDays else config.monthlyDays

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            localError = null
            onClearMessages()
            isEncodingImage = true
            scope.launch {
                val res = ImageCodec.encodeScreenshotUriToBase64(context, uri)
                isEncodingImage = false
                res.onSuccess { b64 ->
                    screenshotBase64 = b64
                    FeedbackEngine.itemAdded()
                }.onFailure { e ->
                    localError = e.localizedMessage ?: "Failed to prepare screenshot"
                    FeedbackEngine.error()
                }
            }
        }
    }

    val yearlySavings = remember(config.monthlyFee, config.yearlyFee) {
        (config.monthlyFee * 12.0 - config.yearlyFee).coerceAtLeast(0.0)
    }

    val latestProof = paymentProofs.firstOrNull()
    val timeFmt = remember { SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()) }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // 1. Live Latest Proof Status Banner (if store already sent one)
        if (latestProof != null) {
            val (bg, tint, icon, label) = when (latestProof.status) {
                "PENDING" -> Quadruple(WarningBg, Warning, Icons.Filled.HourglassTop, "Payment Proof Pending Approval")
                "APPROVED" -> Quadruple(SuccessBg, Success, Icons.Filled.CheckCircle, "Last Payment Approved")
                else -> Quadruple(ErrorBg, Error, Icons.Filled.ErrorOutline, "Last Proof Needs Attention")
            }
            PharmacyWellCard(
                containerColor = bg,
                borderColor = tint.copy(alpha = 0.4f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.testTag("latest_proof_status_card")
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(label, style = MaterialTheme.typography.titleSmall, color = OnBackground)
                        Text(
                            text = "${latestProof.plan} • ₹${"%,.0f".format(latestProof.amount)} • Sent ${timeFmt.format(Date(latestProof.submittedAt))}",
                            style = MaterialTheme.typography.bodySmall,
                            color = OnSurfaceVariant
                        )
                        if (latestProof.adminNote.isNotBlank()) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Admin note: ${latestProof.adminNote}",
                                style = MaterialTheme.typography.labelSmall,
                                color = tint
                            )
                        }
                    }
                    if (latestProof.screenshotBase64.isNotBlank()) {
                        Surface(
                            onClick = {
                                previewZoomState = Triple(
                                    "Submitted Payment Screenshot",
                                    "${latestProof.plan} • ₹${"%,.0f".format(latestProof.amount)}",
                                    latestProof.screenshotBase64
                                )
                            },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, OutlineStrong),
                            modifier = Modifier.size(48.dp)
                        ) {
                            Base64ImagePreview(
                                base64 = latestProof.screenshotBase64,
                                contentDescription = "Submitted screenshot",
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }
        }

        // 2. Plan Selector (Monthly vs Yearly customized by Admin)
        PharmacyCard {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "1. Choose Subscription Plan",
                    style = MaterialTheme.typography.titleSmall,
                    color = OnBackground
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PlanChoiceCard(
                        title = "Monthly",
                        price = "₹${"%,.0f".format(config.monthlyFee)}",
                        duration = "${config.monthlyDays} days",
                        badge = null,
                        selected = selectedPlan == "MONTHLY",
                        onClick = {
                            FeedbackEngine.tick()
                            selectedPlan = "MONTHLY"
                        },
                        testTag = "plan_card_monthly",
                        modifier = Modifier.weight(1f)
                    )
                    PlanChoiceCard(
                        title = "Yearly",
                        price = "₹${"%,.0f".format(config.yearlyFee)}",
                        duration = "${config.yearlyDays} days",
                        badge = if (yearlySavings >= 50.0) "Save ₹${"%,.0f".format(yearlySavings)}" else null,
                        selected = selectedPlan == "YEARLY",
                        onClick = {
                            FeedbackEngine.tick()
                            selectedPlan = "YEARLY"
                        },
                        testTag = "plan_card_yearly",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 3. Payment QR Code Card
        PharmacyCard {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "2. Scan & Pay ₹${"%,.0f".format(selectedAmount)}",
                        style = MaterialTheme.typography.titleSmall,
                        color = OnBackground
                    )
                    PharmacyBadgePill(
                        text = "$selectedPlan · $selectedDays days",
                        containerColor = PrimaryContainer,
                        contentColor = OnPrimaryContainer,
                        shape = RoundedCornerShape(999.dp)
                    )
                }

                Surface(
                    onClick = {
                        FeedbackEngine.tap()
                        previewQrFullscreen = true
                    },
                    shape = RoundedCornerShape(18.dp),
                    color = Color.White,
                    border = BorderStroke(1.25.dp, OutlineStrong),
                    shadowElevation = 2.dp,
                    modifier = Modifier
                        .size(210.dp)
                        .testTag("payment_qr_image_card")
                ) {
                    PaymentQrImage(
                        qrBase64 = config.qrImageBase64,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(10.dp)
                    )
                }

                Text(
                    text = "Tap QR to enlarge • ${config.paymentNote}",
                    style = MaterialTheme.typography.bodySmall,
                    color = OnSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }

        // 4. Upload Payment Screenshot Section
        PharmacyCard {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "3. Upload Payment Screenshot",
                    style = MaterialTheme.typography.titleSmall,
                    color = OnBackground
                )

                if (screenshotBase64.isBlank()) {
                    PharmacyWellCard(
                        onClick = {
                            if (!isEncodingImage) {
                                FeedbackEngine.tap()
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            }
                        },
                        containerColor = SurfaceWell,
                        borderColor = Primary.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 96.dp)
                            .testTag("pick_payment_screenshot_button")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (isEncodingImage) {
                                CircularProgressIndicator(color = Primary, strokeWidth = 2.5.dp, modifier = Modifier.size(26.dp))
                                Text("Preparing high-quality screenshot...", style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                            } else {
                                Icon(Icons.Outlined.AddPhotoAlternate, contentDescription = "Select Screenshot", tint = Primary, modifier = Modifier.size(30.dp))
                                Text("Choose Payment Screenshot", style = MaterialTheme.typography.labelLarge, color = Primary)
                                Text("From PhonePe, GPay, Paytm or UPI app", style = MaterialTheme.typography.labelSmall, color = OnSurfaceVariant)
                            }
                        }
                    }
                } else {
                    PharmacyWellCard(
                        containerColor = SurfaceWell,
                        borderColor = Success.copy(alpha = 0.4f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                onClick = {
                                    previewZoomState = Triple(
                                        "Selected Screenshot",
                                        "Tap outside or X to close",
                                        screenshotBase64
                                    )
                                },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, OutlineStrong),
                                modifier = Modifier
                                    .size(74.dp)
                                    .testTag("selected_screenshot_thumbnail")
                            ) {
                                Base64ImagePreview(
                                    base64 = screenshotBase64,
                                    contentDescription = "Selected payment screenshot",
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Screenshot Ready", style = MaterialTheme.typography.titleSmall, color = Success)
                                Text("Tap image to verify clarity", style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                                Spacer(modifier = Modifier.height(4.dp))
                                TextButton(
                                    onClick = {
                                        photoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text("Change Image", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = utrReference,
                    onValueChange = { utrReference = it },
                    label = { Text("UTR / Transaction Ref (Optional)") },
                    placeholder = { Text("e.g. 432198765432") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = pharmacyTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("proof_utr_input")
                )

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Note for Admin (Optional)") },
                    placeholder = { Text("Paid by ${senderName.ifBlank { senderEmail }}") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = pharmacyTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("proof_note_input")
                )

                val displayError = localError ?: submissionState.errorMessage
                if (!displayError.isNullOrBlank()) {
                    PharmacyWellCard(
                        containerColor = ErrorBg,
                        borderColor = Error.copy(alpha = 0.35f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = displayError,
                            style = MaterialTheme.typography.bodySmall,
                            color = Error,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                val displaySuccess = submissionState.successMessage
                if (!displaySuccess.isNullOrBlank()) {
                    PharmacyWellCard(
                        containerColor = SuccessBg,
                        borderColor = Success.copy(alpha = 0.35f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = displaySuccess,
                            style = MaterialTheme.typography.bodySmall,
                            color = Success,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                Button(
                    onClick = {
                        if (screenshotBase64.isBlank()) {
                            localError = "Please select your payment screenshot first"
                            FeedbackEngine.error()
                            return@Button
                        }
                        localError = null
                        FeedbackEngine.tap()
                        onSubmitProof(
                            selectedPlan,
                            selectedAmount,
                            selectedDays,
                            utrReference,
                            notes,
                            screenshotBase64
                        )
                    },
                    enabled = !submissionState.isSubmitting && !isEncodingImage,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Primary, contentColor = OnPrimary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("submit_payment_proof_button")
                ) {
                    if (submissionState.isSubmitting) {
                        CircularProgressIndicator(color = OnPrimary, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                    } else {
                        Icon(Icons.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Send Payment Screenshot (₹${"%,.0f".format(selectedAmount)})",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }

    if (previewQrFullscreen) {
        FullscreenImagePreviewDialog(
            title = "Payment QR Code",
            subtitle = "$selectedPlan Plan • ₹${"%,.0f".format(selectedAmount)}",
            imageBase64 = config.qrImageBase64.takeIf { it.isNotBlank() },
            useDefaultQrFallback = config.qrImageBase64.isBlank(),
            onDismiss = { previewQrFullscreen = false }
        )
    }

    previewZoomState?.let { (title, sub, b64) ->
        FullscreenImagePreviewDialog(
            title = title,
            subtitle = sub,
            imageBase64 = b64,
            onDismiss = { previewZoomState = null }
        )
    }
}

@Composable
private fun PlanChoiceCard(
    title: String,
    price: String,
    duration: String,
    badge: String?,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = if (selected) PrimaryContainer else SurfaceWell,
        border = BorderStroke(if (selected) 2.dp else 1.25.dp, if (selected) Primary else Outline),
        shadowElevation = if (selected) 2.dp else 0.dp,
        tonalElevation = 0.dp,
        modifier = modifier
            .defaultMinSize(minHeight = 96.dp)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (selected) OnPrimaryContainer else OnBackground
                )
                if (selected) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = "Selected", tint = Primary, modifier = Modifier.size(16.dp))
                }
            }
            Text(
                text = price,
                style = MaterialTheme.typography.titleLarge,
                color = if (selected) Primary else OnBackground,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = duration,
                style = MaterialTheme.typography.labelSmall,
                color = OnSurfaceVariant
            )
            if (!badge.isNullOrBlank()) {
                PharmacyBadgePill(
                    text = badge,
                    containerColor = SuccessBg,
                    contentColor = Success,
                    shape = RoundedCornerShape(999.dp)
                )
            }
        }
    }
}

private data class Quadruple<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D
)
