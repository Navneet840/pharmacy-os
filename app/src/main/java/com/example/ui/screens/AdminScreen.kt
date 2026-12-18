package com.example.ui.screens

import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.models.AdminPharmacySummary
import com.example.domain.models.ExportFormatChoice
import com.example.domain.models.PaymentProofRequest
import com.example.domain.models.SubscriptionConfig
import com.example.ui.components.MinimalActionRow
import com.example.ui.components.MinimalDialog
import com.example.ui.components.PharmacyBadgePill
import com.example.ui.components.PharmacyCard
import com.example.ui.components.PharmacyEmptyStateCard
import com.example.ui.components.PharmacyHeroCard
import com.example.ui.components.PharmacyWellCard
import com.example.ui.components.SupportChatDialog
import com.example.ui.components.pharmacyTextFieldColors
import com.example.ui.theme.*
import com.example.util.FeedbackEngine
import com.example.util.LedgerExportManager
import com.example.viewmodel.AdminFilterTab
import com.example.viewmodel.AdminStoreSort
import com.example.viewmodel.AdminTab
import com.example.viewmodel.AdminUiState
import com.example.viewmodel.ProofStatusFilter
import com.example.viewmodel.SupportThreadFilter
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminScreen(
    adminUiState: AdminUiState,
    onSuspendTenant: (String) -> Unit,
    onReactivateTenant: (String) -> Unit,
    onArchiveTenant: (String) -> Unit,
    onRestoreTenant: (String) -> Unit,
    onRecordSubscription: (
        tenantId: String,
        plan: String,
        amount: Double,
        method: String,
        reference: String,
        periodDays: Int,
        notes: String
    ) -> Unit,
    onExtendTrial: (String, Int, Boolean) -> Unit,
    onSaveSubscriptionConfig: (SubscriptionConfig, onSuccess: () -> Unit) -> Unit,
    onApproveProof: (PaymentProofRequest, adminNote: String, overrideDays: Int) -> Unit,
    onRejectProof: (PaymentProofRequest, reason: String) -> Unit,
    onLoadMoreProofs: () -> Unit = {},
    onDeleteProofScreenshot: (String) -> Unit = {},
    onClearAllReviewedScreenshots: () -> Unit = {},
    onSelectTab: (AdminTab) -> Unit,
    onSelectFilter: (AdminFilterTab) -> Unit,
    onSelectStoreSort: (AdminStoreSort) -> Unit,
    onSelectProofStatus: (ProofStatusFilter) -> Unit,
    onSelectSupportFilter: (SupportThreadFilter) -> Unit = {},
    onSelectRevenueMonth: (String) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSelectStore: (String) -> Unit,
    onDismissStoreDetail: () -> Unit,
    onOpenSupportChat: (String) -> Unit = {},
    onCloseSupportChat: () -> Unit = {},
    onSendSupportReply: (tenantId: String, text: String, imageBase64: String, onSuccess: () -> Unit) -> Unit = { _, _, _, _ -> },
    onToggleSupportStatus: (tenantId: String, newStatus: String) -> Unit = { _, _ -> },
    onDeleteSupportMessagePhoto: (tenantId: String, messageId: String) -> Unit = { _, _ -> },
    onClearSupportThreadPhotos: (tenantId: String) -> Unit = {},
    onClearSupportError: () -> Unit = {},
    onExportReport: (Context, AdminFilterTab, ExportFormatChoice) -> Unit,
    onExportRevenueReport: (Context, ExportFormatChoice) -> Unit,
    onClearExportResults: () -> Unit,
    onRefresh: (force: Boolean) -> Unit,
    onSignOut: () -> Unit,
    onBackToStore: (() -> Unit)? = null
) {
    val context = LocalContext.current
    var storePendingConfirmAction by remember { mutableStateOf<Pair<AdminPharmacySummary, String>?>(null) }
    var storeForSubscription by remember { mutableStateOf<AdminPharmacySummary?>(null) }
    var storeForExtendDays by remember { mutableStateOf<AdminPharmacySummary?>(null) }
    var showExportDialog by remember { mutableStateOf(false) }
    var exportRevenuePreferred by remember { mutableStateOf(false) }
    var showBillingConfigSheet by remember { mutableStateOf(false) }
    var proofPendingApprove by remember { mutableStateOf<PaymentProofRequest?>(null) }
    var proofPendingReject by remember { mutableStateOf<PaymentProofRequest?>(null) }
    var confirmClearReviewedScreenshots by remember { mutableStateOf(false) }

    val selectedStore = remember(adminUiState.storeDetail?.tenantId, adminUiState.pharmacies) {
        adminUiState.storeDetail?.tenantId?.let { id ->
            adminUiState.pharmacies.find { it.tenantId == id }
        }
    }

    LaunchedEffect(Unit) {
        onRefresh(false)
    }

    Scaffold(
        containerColor = Background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Platform Admin",
                            style = MaterialTheme.typography.titleLarge,
                            color = OnBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${adminUiState.stats.activePharmacies} active • ₹${"%,.0f".format(adminUiState.stats.currentMonthRevenue)} this month",
                            style = MaterialTheme.typography.bodySmall,
                            color = OnSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    if (onBackToStore != null) {
                        IconButton(
                            onClick = {
                                FeedbackEngine.tap()
                                onBackToStore()
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("admin_back_to_store_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "My Store")
                        }
                    }
                },
                actions = {
                    if (onBackToStore != null) {
                        Surface(
                            onClick = {
                                FeedbackEngine.tap()
                                onBackToStore()
                            },
                            shape = RoundedCornerShape(20.dp),
                            color = PrimaryContainer,
                            border = BorderStroke(1.dp, Primary.copy(alpha = 0.3f)),
                            modifier = Modifier
                                .padding(end = 4.dp)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("admin_my_store_chip")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "My Store",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = OnPrimaryContainer,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                    IconButton(
                        onClick = {
                            FeedbackEngine.tap()
                            showBillingConfigSheet = true
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("admin_billing_qr_button")
                    ) {
                        Icon(Icons.Outlined.QrCode2, contentDescription = "Plans & Payment QR", tint = Primary)
                    }
                    IconButton(
                        onClick = {
                            FeedbackEngine.tap()
                            onClearExportResults()
                            exportRevenuePreferred = adminUiState.selectedTab == AdminTab.REVENUE
                            showExportDialog = true
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("admin_export_button")
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = "Export Report", tint = Primary)
                    }
                    IconButton(
                        onClick = {
                            FeedbackEngine.tap()
                            onRefresh(true)
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("admin_refresh_button")
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = OnBackground)
                    }
                    IconButton(
                        onClick = {
                            FeedbackEngine.removeItem()
                            onSignOut()
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("admin_sign_out_button")
                    ) {
                        Icon(Icons.Outlined.Logout, contentDescription = "Sign Out", tint = Error)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Background)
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
            if (adminUiState.isLoading || adminUiState.isActionLoading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Primary)
            }

            // Sticky 5-Tab Navigation Strip
            AdminSegmentedTabStrip(
                selectedTab = adminUiState.selectedTab,
                pendingProofs = adminUiState.pendingProofCount,
                dueAlerts = adminUiState.dueAlertCount,
                unreadSupport = adminUiState.unreadSupportThreadsCount,
                onSelectTab = { tab ->
                    FeedbackEngine.tap()
                    onSelectTab(tab)
                }
            )

            adminUiState.errorMessage?.takeIf { it.isNotBlank() }?.let { errMsg ->
                PharmacyWellCard(
                    containerColor = ErrorBg,
                    borderColor = Error.copy(alpha = 0.4f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = Error, modifier = Modifier.size(18.dp))
                        Text(errMsg, style = MaterialTheme.typography.bodySmall, color = Error, modifier = Modifier.weight(1f))
                    }
                }
            }

            adminUiState.successMessage?.takeIf { it.isNotBlank() }?.let { okMsg ->
                PharmacyWellCard(
                    containerColor = SuccessBg,
                    borderColor = Success.copy(alpha = 0.4f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Success, modifier = Modifier.size(18.dp))
                        Text(okMsg, style = MaterialTheme.typography.bodySmall, color = Success, modifier = Modifier.weight(1f))
                    }
                }
            }

            AnimatedContent(
                targetState = adminUiState.selectedTab,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                label = "admin_tab_content",
                modifier = Modifier.weight(1f)
            ) { currentTab ->
                when (currentTab) {
                    AdminTab.OVERVIEW -> AdminOverviewTabContent(
                        adminUiState = adminUiState,
                        onOpenBillingConfig = { showBillingConfigSheet = true },
                        onJumpToProofs = {
                            onSelectProofStatus(ProofStatusFilter.PENDING)
                            onSelectTab(AdminTab.PROOFS)
                        },
                        onJumpToDueStores = {
                            onSelectFilter(AdminFilterTab.FEE_DUE)
                            onSelectStoreSort(AdminStoreSort.EXPIRING_SOON)
                            onSelectTab(AdminTab.STORES)
                        },
                        onJumpToSupport = { onSelectTab(AdminTab.SUPPORT) },
                        onOpenRevenue = { onSelectTab(AdminTab.REVENUE) },
                        onSelectStore = onSelectStore
                    )

                    AdminTab.STORES -> AdminStoresTabContent(
                        adminUiState = adminUiState,
                        onSelectFilter = onSelectFilter,
                        onSelectSort = onSelectStoreSort,
                        onSearchQueryChange = onSearchQueryChange,
                        onSelectStore = onSelectStore,
                        onRecordFee = { storeForSubscription = it },
                        onCallStore = { launchStorePhoneDialer(context, it.phone) },
                        onRemindStore = { launchStoreEmailReminder(context, it, adminUiState.subscriptionConfig) },
                        onStoreAction = { store, action -> storePendingConfirmAction = store to action }
                    )

                    AdminTab.PROOFS -> AdminProofsTabContent(
                        adminUiState = adminUiState,
                        onSelectProofStatus = onSelectProofStatus,
                        onSearchQueryChange = onSearchQueryChange,
                        onApprove = { proofPendingApprove = it },
                        onReject = { proofPendingReject = it },
                        onDeleteScreenshot = { onDeleteProofScreenshot(it.id) },
                        onClearAllReviewed = { confirmClearReviewedScreenshots = true },
                        onLoadMore = onLoadMoreProofs
                    )

                    AdminTab.REVENUE -> AdminRevenueTabContent(
                        adminUiState = adminUiState,
                        onSelectMonth = onSelectRevenueMonth,
                        onSearchQueryChange = onSearchQueryChange,
                        onExportRevenue = {
                            onClearExportResults()
                            exportRevenuePreferred = true
                            showExportDialog = true
                        }
                    )

                    AdminTab.SUPPORT -> AdminSupportTabContent(
                        adminUiState = adminUiState,
                        onSelectFilter = onSelectSupportFilter,
                        onSearchQueryChange = onSearchQueryChange,
                        onOpenThread = onOpenSupportChat,
                        onToggleStatus = onToggleSupportStatus
                    )
                }
            }
        }
    }

    // Store Detail Bottom Sheet
    if (selectedStore != null) {
        val storeThread = remember(adminUiState.supportThreads, selectedStore.tenantId) {
            adminUiState.supportThreads.find { it.tenantId == selectedStore.tenantId }
        }
        AdminStoreDetailSheet(
            store = selectedStore,
            detail = adminUiState.storeDetail,
            isActionLoading = adminUiState.isActionLoading,
            supportUnreadCount = storeThread?.unreadByAdminCount ?: 0,
            supportThreadStatus = storeThread?.status,
            onOpenSupportChat = { onOpenSupportChat(selectedStore.tenantId) },
            onDismiss = onDismissStoreDetail,
            onOpenRecordPayment = { storeForSubscription = selectedStore },
            onExtendTrial = { storeForExtendDays = selectedStore },
            onCallStore = { launchStorePhoneDialer(context, selectedStore.phone) },
            onRemindStore = { launchStoreEmailReminder(context, selectedStore, adminUiState.subscriptionConfig) },
            onPauseStore = { storePendingConfirmAction = selectedStore to "PAUSE" },
            onActivateStore = { storePendingConfirmAction = selectedStore to "ACTIVATE" },
            onArchiveStore = { storePendingConfirmAction = selectedStore to "ARCHIVE" },
            onRestoreStore = { storePendingConfirmAction = selectedStore to "RESTORE" }
        )
    }

    // Editable Store Validity / Trial Days Dialog
    storeForExtendDays?.let { targetStore ->
        AdminExtendValidityDialog(
            storeName = targetStore.name,
            defaultDays = adminUiState.subscriptionConfig.defaultTrialDays.takeIf { it >= 0 } ?: 30,
            isLoading = adminUiState.isActionLoading,
            onDismiss = { storeForExtendDays = null },
            onConfirm = { days, resetFromToday ->
                FeedbackEngine.tap()
                onExtendTrial(targetStore.tenantId, days, resetFromToday)
                storeForExtendDays = null
            }
        )
    }

    // Record Subscription Fee Dialog
    storeForSubscription?.let { targetStore ->
        RecordSubscriptionDialog(
            store = targetStore,
            isLoading = adminUiState.isActionLoading,
            onDismiss = { storeForSubscription = null },
            onConfirm = { plan, amount, method, ref, periodDays, notes ->
                onRecordSubscription(targetStore.tenantId, plan, amount, method, ref, periodDays, notes)
                storeForSubscription = null
            }
        )
    }

    // Account Action Confirmation Dialog (Pause / Activate / Archive / Restore)
    storePendingConfirmAction?.let { (store, actionType) ->
        val title: String
        val body: String
        val btnText: String
        val iconTint: Color
        val iconBg: Color
        val isDestructive: Boolean
        when (actionType) {
            "PAUSE" -> {
                title = "Pause Store?"
                body = "Members of '${store.name}' will be blocked from billing and inventory until activated again."
                btnText = "Pause"
                iconTint = Warning
                iconBg = WarningBg
                isDestructive = false
            }
            "ACTIVATE" -> {
                title = "Activate Store?"
                body = "Restore full access for '${store.name}'?"
                btnText = "Activate"
                iconTint = Success
                iconBg = SuccessBg
                isDestructive = false
            }
            "ARCHIVE" -> {
                title = "Move to Archive?"
                body = "'${store.name}' will be blocked and moved to Archived. All sales and ledger data stay safe to restore anytime."
                btnText = "Archive"
                iconTint = Error
                iconBg = ErrorBg
                isDestructive = true
            }
            else -> {
                title = "Restore Store?"
                body = "Restore '${store.name}' back to Active status?"
                btnText = "Restore"
                iconTint = Primary
                iconBg = PrimaryContainer
                isDestructive = false
            }
        }
        MinimalDialog(
            title = title,
            subtitle = body,
            icon = when (actionType) {
                "PAUSE" -> Icons.Filled.PauseCircle
                "ARCHIVE" -> Icons.Outlined.Archive
                else -> Icons.Filled.CheckCircle
            },
            iconTint = iconTint,
            iconBackground = iconBg,
            onDismiss = { storePendingConfirmAction = null },
            actions = {
                MinimalActionRow(
                    primaryLabel = btnText,
                    primaryDestructive = isDestructive,
                    onPrimary = {
                        when (actionType) {
                            "PAUSE" -> {
                                FeedbackEngine.warningAlert()
                                onSuspendTenant(store.tenantId)
                            }
                            "ACTIVATE" -> {
                                FeedbackEngine.itemAdded()
                                onReactivateTenant(store.tenantId)
                            }
                            "ARCHIVE" -> {
                                FeedbackEngine.removeItem()
                                onArchiveTenant(store.tenantId)
                            }
                            else -> {
                                FeedbackEngine.itemAdded()
                                onRestoreTenant(store.tenantId)
                            }
                        }
                        storePendingConfirmAction = null
                    },
                    onSecondary = { storePendingConfirmAction = null },
                    primaryTestTag = "admin_confirm_account_action_btn"
                )
            }
        )
    }

    // Export Report Dialog (Supports Store Directory + Revenue Ledger)
    if (showExportDialog) {
        AdminExportDialog(
            initialTab = adminUiState.selectedFilter,
            initialRevenueExport = exportRevenuePreferred,
            revenuePeriodLabel = adminUiState.selectedRevenueMonthLabel,
            revenuePaymentCount = adminUiState.selectedPeriodPayments.size,
            isExporting = adminUiState.isExporting,
            exportedFiles = adminUiState.lastExportedFiles,
            onDismiss = { showExportDialog = false },
            onExportStores = { tab, fmt -> onExportReport(context, tab, fmt) },
            onExportRevenue = { fmt -> onExportRevenueReport(context, fmt) },
            onOpenFile = { rec ->
                LedgerExportManager.buildOpenIntent(context, rec)?.let {
                    runCatching { context.startActivity(it) }.onFailure {
                        Toast.makeText(context, "No viewer app found for ${rec.format.extension}", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onShareFile = { rec ->
                LedgerExportManager.buildShareIntent(context, rec)?.let {
                    runCatching { context.startActivity(it) }
                }
            }
        )
    }

    if (showBillingConfigSheet) {
        AdminBillingQrConfigSheet(
            currentConfig = adminUiState.subscriptionConfig,
            isSaving = adminUiState.isActionLoading,
            onDismiss = { showBillingConfigSheet = false },
            onSave = { updated ->
                onSaveSubscriptionConfig(updated) {
                    showBillingConfigSheet = false
                }
            }
        )
    }

    proofPendingApprove?.let { targetProof ->
        AdminApproveProofDialog(
            proof = targetProof,
            isLoading = adminUiState.isActionLoading,
            onDismiss = { proofPendingApprove = null },
            onConfirm = { adminNote, overrideDays ->
                FeedbackEngine.paymentSuccess()
                onApproveProof(targetProof, adminNote, overrideDays)
                proofPendingApprove = null
            }
        )
    }

    proofPendingReject?.let { targetProof ->
        AdminRejectProofDialog(
            proof = targetProof,
            isLoading = adminUiState.isActionLoading,
            onDismiss = { proofPendingReject = null },
            onConfirm = { reason ->
                FeedbackEngine.warningAlert()
                onRejectProof(targetProof, reason)
                proofPendingReject = null
            }
        )
    }

    adminUiState.activeSupportTenantId?.let { activeTid ->
        val thread = adminUiState.activeSupportThread
        val storeMeta = remember(activeTid, adminUiState.pharmacies) {
            adminUiState.pharmacies.find { it.tenantId == activeTid }
        }
        val chatTitle = thread?.storeName?.takeIf { it.isNotBlank() }
            ?: storeMeta?.name?.takeIf { it.isNotBlank() }
            ?: "Pharmacy Store"
        val chatSubtitle = thread?.ownerEmail?.takeIf { it.isNotBlank() }
            ?: storeMeta?.ownerEmail?.takeIf { it.isNotBlank() }
            ?: activeTid

        SupportChatDialog(
            title = chatTitle,
            subtitle = chatSubtitle,
            viewerRole = "ADMIN",
            thread = thread,
            messages = adminUiState.activeSupportMessages,
            sendState = adminUiState.supportSendState,
            onDismiss = onCloseSupportChat,
            onSendMessage = { text, imageBase64, onSuccess ->
                onSendSupportReply(activeTid, text, imageBase64, onSuccess)
            },
            onToggleStatus = { nextStatus ->
                onToggleSupportStatus(activeTid, nextStatus)
            },
            onDeleteMessagePhoto = { msgId ->
                onDeleteSupportMessagePhoto(activeTid, msgId)
            },
            onClearAllPhotos = {
                onClearSupportThreadPhotos(activeTid)
            },
            onClearError = onClearSupportError
        )
    }

    if (confirmClearReviewedScreenshots) {
        MinimalDialog(
            title = "Clear Reviewed Screenshots?",
            subtitle = "Permanently deletes Base64 images from all Approved and Rejected payment proofs (up to 100 per status per tap). Pending proofs, amounts, and UTRs stay untouched.",
            icon = Icons.Outlined.DeleteSweep,
            iconTint = Error,
            iconBackground = ErrorBg,
            onDismiss = { confirmClearReviewedScreenshots = false },
            actions = {
                MinimalActionRow(
                    primaryLabel = "Clear Images",
                    primaryDestructive = true,
                    primaryLoading = adminUiState.isActionLoading,
                    onPrimary = {
                        FeedbackEngine.removeItem()
                        onClearAllReviewedScreenshots()
                        confirmClearReviewedScreenshots = false
                    },
                    onSecondary = { confirmClearReviewedScreenshots = false },
                    primaryTestTag = "admin_confirm_clear_reviewed_screenshots_btn"
                )
            }
        )
    }
}

@Composable
private fun AdminSegmentedTabStrip(
    selectedTab: AdminTab,
    pendingProofs: Int,
    dueAlerts: Int,
    unreadSupport: Int,
    onSelectTab: (AdminTab) -> Unit
) {
    Surface(
        color = SurfaceVariant,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, Outline),
        tonalElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            AdminTab.entries.forEach { tab ->
                val selected = selectedTab == tab
                val badgeCount = when (tab) {
                    AdminTab.PROOFS -> pendingProofs
                    AdminTab.STORES -> dueAlerts
                    AdminTab.SUPPORT -> unreadSupport
                    else -> 0
                }
                Surface(
                    onClick = { onSelectTab(tab) },
                    color = if (selected) Surface else Color.Transparent,
                    shape = RoundedCornerShape(10.dp),
                    border = if (selected) BorderStroke(1.dp, OutlineStrong) else null,
                    shadowElevation = if (selected) 2.dp else 0.dp,
                    tonalElevation = 0.dp,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("admin_tab_${tab.name.lowercase()}")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) Primary else OnSurfaceVariant,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1
                        )
                        if (badgeCount > 0) {
                            Spacer(modifier = Modifier.width(5.dp))
                            Surface(
                                color = if (tab == AdminTab.STORES) Warning else Primary,
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text(
                                    text = "$badgeCount",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OnPrimary,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminOverviewTabContent(
    adminUiState: AdminUiState,
    onOpenBillingConfig: () -> Unit,
    onJumpToProofs: () -> Unit,
    onJumpToDueStores: () -> Unit,
    onJumpToSupport: () -> Unit,
    onOpenRevenue: () -> Unit,
    onSelectStore: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Platform Hero KPI Card
        item {
            PharmacyHeroCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Platform Today's Selling",
                            style = MaterialTheme.typography.labelLarge,
                            color = OnPrimary.copy(alpha = 0.85f)
                        )
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = OnPrimary.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, OnPrimary.copy(alpha = 0.22f))
                        ) {
                            Text(
                                text = "${adminUiState.stats.platformTodayBills} bills today",
                                style = MaterialTheme.typography.labelSmall,
                                color = OnPrimary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "₹${"%,.2f".format(adminUiState.stats.platformTodaySales)}",
                        style = MaterialTheme.typography.displaySmall,
                        color = OnPrimary
                    )

                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HeroSubStat("Active", "${adminUiState.stats.activePharmacies}", Modifier.weight(1f))
                        HeroSubStat("Trial", "${adminUiState.stats.trialPharmacies}", Modifier.weight(1f))
                        HeroSubStat("Paid", "${adminUiState.stats.paidPharmacies}", Modifier.weight(1f))
                        HeroSubStat(
                            "Month Fees",
                            "₹${"%,.0f".format(adminUiState.stats.currentMonthRevenue)}",
                            Modifier.weight(1.25f)
                        )
                    }
                }
            }
        }

        // 2. Pending Payment Screenshots Alert
        if (adminUiState.pendingProofCount > 0) {
            item {
                Surface(
                    onClick = {
                        FeedbackEngine.tap()
                        onJumpToProofs()
                    },
                    color = PrimaryContainer,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, Primary.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_pending_proofs_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Filled.ReceiptLong, contentDescription = "Payment Proofs", tint = Primary)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${adminUiState.pendingProofCount} payment screenshot(s) awaiting approval",
                                style = MaterialTheme.typography.titleSmall,
                                color = OnPrimaryContainer
                            )
                            Text(
                                text = "Tap to view HD screenshot and extend validity",
                                style = MaterialTheme.typography.bodySmall,
                                color = OnPrimaryContainer.copy(alpha = 0.8f)
                            )
                        }
                        Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = Primary)
                    }
                }
            }
        }

        if (adminUiState.unreadSupportThreadsCount > 0) {
            item {
                Surface(
                    onClick = {
                        FeedbackEngine.tap()
                        onJumpToSupport()
                    },
                    color = PrimaryContainer,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, Primary.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_unread_support_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Outlined.SupportAgent, contentDescription = "Support Messages", tint = Primary)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${adminUiState.unreadSupportThreadsCount} store(s) awaiting support reply",
                                style = MaterialTheme.typography.titleSmall,
                                color = OnPrimaryContainer
                            )
                            Text(
                                text = "Tap to read messages or inspect error screenshots",
                                style = MaterialTheme.typography.bodySmall,
                                color = OnPrimaryContainer.copy(alpha = 0.8f)
                            )
                        }
                        Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = Primary)
                    }
                }
            }
        }

        // 3. Due / Expiring Soon Alert
        if (adminUiState.dueAlertCount > 0) {
            item {
                Surface(
                    onClick = {
                        FeedbackEngine.tap()
                        onJumpToDueStores()
                    },
                    color = WarningBg,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, Warning.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_due_alert_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Filled.NotificationsActive, contentDescription = "Fee Due Alert", tint = Warning)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${adminUiState.dueAlertCount} store(s) expiring within 5 days or due",
                                style = MaterialTheme.typography.titleSmall,
                                color = OnBackground
                            )
                            Text(
                                text = "Tap to open due stores and send reminders",
                                style = MaterialTheme.typography.bodySmall,
                                color = OnSurfaceVariant
                            )
                        }
                        Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = Warning)
                    }
                }
            }
        }

        // 4. Compact 6-Month Subscription Revenue Card
        item {
            AdminOverviewRevenuePreviewCard(
                stats = adminUiState.stats,
                buckets = adminUiState.monthlyRevenueBuckets,
                onOpenRevenueTab = onOpenRevenue
            )
        }

        // 5. Plans & Payment QR Setup Bar
        item {
            val cfg = adminUiState.subscriptionConfig
            PharmacyCard(
                modifier = Modifier.testTag("admin_billing_summary_card"),
                onClick = {
                    FeedbackEngine.tap()
                    onOpenBillingConfig()
                }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        color = PrimaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Primary.copy(alpha = 0.28f)),
                        modifier = Modifier.size(42.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.QrCode2, contentDescription = null, tint = Primary, modifier = Modifier.size(22.dp))
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Plans & Payment QR Setup", style = MaterialTheme.typography.titleSmall, color = OnBackground)
                        Text(
                            text = "Trial ${cfg.defaultTrialDays}d · Monthly ₹${"%,.0f".format(cfg.monthlyFee)} (${cfg.monthlyDays}d) · Yearly ₹${"%,.0f".format(cfg.yearlyFee)} (${cfg.yearlyDays}d)",
                            style = MaterialTheme.typography.bodySmall,
                            color = OnSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    PharmacyBadgePill(
                        text = "Edit",
                        containerColor = PrimaryContainer,
                        contentColor = Primary
                    )
                }
            }
        }

        // 6. Top Stores Performing Today
        val topStores = adminUiState.topStoresToday
        if (topStores.isNotEmpty()) {
            item {
                Text(
                    text = "Top Selling Stores Today",
                    style = MaterialTheme.typography.titleMedium,
                    color = OnBackground
                )
            }
            items(topStores, key = { "top_${it.tenantId}" }) { store ->
                PharmacyCard(
                    onClick = {
                        FeedbackEngine.tap()
                        onSelectStore(store.tenantId)
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = store.name,
                                style = MaterialTheme.typography.titleSmall,
                                color = OnBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${store.todaySalesCount} bills • ${store.subscriptionPlan}",
                                style = MaterialTheme.typography.bodySmall,
                                color = OnSurfaceVariant
                            )
                        }
                        PharmacyBadgePill(
                            text = "₹${"%,.0f".format(store.todaySalesTotal)}",
                            containerColor = PrimaryContainer,
                            contentColor = Primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminStoresTabContent(
    adminUiState: AdminUiState,
    onSelectFilter: (AdminFilterTab) -> Unit,
    onSelectSort: (AdminStoreSort) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSelectStore: (String) -> Unit,
    onRecordFee: (AdminPharmacySummary) -> Unit,
    onCallStore: (AdminPharmacySummary) -> Unit,
    onRemindStore: (AdminPharmacySummary) -> Unit,
    onStoreAction: (AdminPharmacySummary, String) -> Unit
) {
    val stores = adminUiState.filteredPharmacies

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = adminUiState.searchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = { Text("Search store, email, phone or activity...") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = "Search", tint = OnSurfaceVariant) },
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
                        .testTag("admin_search_input")
                )

                // Status filter chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AdminFilterTab.entries.forEach { tab ->
                        val countLabel = when (tab) {
                            AdminFilterTab.ALL -> "${adminUiState.pharmacies.count { it.status != "ARCHIVED" }}"
                            AdminFilterTab.ACTIVE -> "${adminUiState.stats.activePharmacies}"
                            AdminFilterTab.TRIAL -> "${adminUiState.stats.trialPharmacies}"
                            AdminFilterTab.FEE_DUE -> "${adminUiState.dueAlertCount}"
                            AdminFilterTab.SUSPENDED -> "${adminUiState.stats.suspendedPharmacies}"
                            AdminFilterTab.ARCHIVED -> "${adminUiState.stats.archivedPharmacies}"
                        }
                        FilterChip(
                            selected = adminUiState.selectedFilter == tab,
                            onClick = {
                                FeedbackEngine.tap()
                                onSelectFilter(tab)
                            },
                            label = { Text("${tab.label} ($countLabel)") },
                            modifier = Modifier.testTag("admin_filter_${tab.name.lowercase()}")
                        )
                    }
                }

                // Store sort chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Sort:", style = MaterialTheme.typography.labelMedium, color = OnSurfaceVariant)
                    AdminStoreSort.entries.forEach { sortOption ->
                        val selected = adminUiState.storeSort == sortOption
                        FilterChip(
                            selected = selected,
                            onClick = {
                                FeedbackEngine.tap()
                                onSelectSort(sortOption)
                            },
                            leadingIcon = if (selected) {
                                { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(14.dp)) }
                            } else null,
                            label = { Text(sortOption.label) },
                            modifier = Modifier.testTag("admin_sort_${sortOption.name.lowercase()}")
                        )
                    }
                }
            }
        }

        if (stores.isEmpty()) {
            item {
                PharmacyEmptyStateCard(
                    icon = Icons.Outlined.Storefront,
                    title = "No medical stores match this filter",
                    subtitle = "Try clearing the search query or switching status tabs."
                )
            }
        } else {
            items(stores, key = { it.tenantId }) { store ->
                AdminStoreCard(
                    store = store,
                    onOpenDetails = {
                        FeedbackEngine.tap()
                        onSelectStore(store.tenantId)
                    },
                    onRecordFee = {
                        FeedbackEngine.tap()
                        onRecordFee(store)
                    },
                    onCall = {
                        FeedbackEngine.tap()
                        onCallStore(store)
                    },
                    onRemind = {
                        FeedbackEngine.tap()
                        onRemindStore(store)
                    },
                    onPause = {
                        FeedbackEngine.tap()
                        onStoreAction(store, "PAUSE")
                    },
                    onActivate = {
                        FeedbackEngine.tap()
                        onStoreAction(store, "ACTIVATE")
                    },
                    onArchive = {
                        FeedbackEngine.tap()
                        onStoreAction(store, "ARCHIVE")
                    },
                    onRestore = {
                        FeedbackEngine.tap()
                        onStoreAction(store, "RESTORE")
                    }
                )
            }
        }
    }
}

@Composable
private fun AdminProofsTabContent(
    adminUiState: AdminUiState,
    onSelectProofStatus: (ProofStatusFilter) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onApprove: (PaymentProofRequest) -> Unit,
    onReject: (PaymentProofRequest) -> Unit,
    onDeleteScreenshot: (PaymentProofRequest) -> Unit,
    onClearAllReviewed: () -> Unit,
    onLoadMore: () -> Unit
) {
    val proofs = adminUiState.filteredProofs

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = adminUiState.searchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = { Text("Search store, sender email, UTR or plan...") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = "Search proofs", tint = OnSurfaceVariant) },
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
                        .testTag("admin_proof_search_input")
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ProofStatusFilter.entries.forEach { statusOpt ->
                        val countLabel = when (statusOpt) {
                            ProofStatusFilter.PENDING -> adminUiState.pendingProofCount.toString()
                            ProofStatusFilter.APPROVED -> adminUiState.approvedProofCount?.toString() ?: "—"
                            ProofStatusFilter.REJECTED -> adminUiState.rejectedProofCount?.toString() ?: "—"
                            ProofStatusFilter.ALL -> adminUiState.allProofCount?.toString() ?: "—"
                        }
                        FilterChip(
                            selected = adminUiState.proofStatusFilter == statusOpt,
                            onClick = {
                                FeedbackEngine.tap()
                                onSelectProofStatus(statusOpt)
                            },
                            label = { Text("${statusOpt.label} ($countLabel)") },
                            modifier = Modifier.testTag("admin_proof_filter_${statusOpt.name.lowercase()}")
                        )
                    }
                }

                if (adminUiState.proofStatusFilter != ProofStatusFilter.PENDING) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        OutlinedButton(
                            onClick = {
                                FeedbackEngine.tick()
                                onClearAllReviewed()
                            },
                            enabled = !adminUiState.isActionLoading,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Error),
                            border = BorderStroke(1.dp, Error.copy(alpha = 0.45f)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("admin_clear_reviewed_screenshots_btn")
                        ) {
                            Icon(Icons.Outlined.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Clear Reviewed Screenshots", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }

                if (adminUiState.isLoadingProofs) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Primary)
                }
            }
        }

        if (proofs.isEmpty() && !adminUiState.isLoadingProofs) {
            item {
                PharmacyEmptyStateCard(
                    icon = Icons.Outlined.ReceiptLong,
                    title = "No ${adminUiState.proofStatusFilter.label.lowercase()} payment proofs",
                    subtitle = "Uploaded UPI QR screenshots will appear here with HD zoom and approval controls."
                )
            }
        } else {
            items(proofs, key = { it.id }) { proof ->
                AdminPaymentProofCard(
                    proof = proof,
                    isActionLoading = adminUiState.isActionLoading,
                    onApprove = { onApprove(proof) },
                    onReject = { onReject(proof) },
                    onDeleteScreenshot = { onDeleteScreenshot(proof) }
                )
            }

            if (adminUiState.proofStatusFilter != ProofStatusFilter.PENDING && adminUiState.hasMoreReviewedProofs) {
                item {
                    OutlinedButton(
                        onClick = {
                            FeedbackEngine.tap()
                            onLoadMore()
                        },
                        enabled = !adminUiState.isLoadingProofs,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("admin_load_more_proofs_btn")
                    ) {
                        Text(
                            if (adminUiState.isLoadingProofs) "Loading..." else "Load Older Proofs",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroSubStat(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        color = OnPrimary.copy(alpha = 0.14f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, OnPrimary.copy(alpha = 0.2f)),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = OnPrimary.copy(alpha = 0.8f), maxLines = 1)
            Text(value, style = MaterialTheme.typography.titleSmall, color = OnPrimary, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
private fun AdminStoreCard(
    store: AdminPharmacySummary,
    onOpenDetails: () -> Unit,
    onRecordFee: () -> Unit,
    onCall: () -> Unit,
    onRemind: () -> Unit,
    onPause: () -> Unit,
    onActivate: () -> Unit,
    onArchive: () -> Unit,
    onRestore: () -> Unit
) {
    val sdf = remember { SimpleDateFormat("dd MMM yyyy", Locale.getDefault()) }
    val showDueReminder = store.status != "ARCHIVED" && (store.isFeeDue() || store.isDueSoon())

    PharmacyCard(
        borderColor = if (store.isFeeDue()) Error.copy(alpha = 0.45f) else Outline,
        onClick = onOpenDetails,
        modifier = Modifier.testTag("admin_store_card_${store.tenantId}")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = store.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = OnBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = listOfNotNull(
                            store.ownerEmail.takeIf { it.isNotBlank() },
                            store.phone.takeIf { it.isNotBlank() }
                        ).joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall,
                        color = OnSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    StoreStatusPill(status = store.status)
                    SubscriptionBadge(store = store)
                }
            }

            PharmacyWellCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Today's Selling",
                            style = MaterialTheme.typography.labelSmall,
                            color = OnSurfaceVariant
                        )
                        Text(
                            text = "₹${"%,.0f".format(store.todaySalesTotal)} · ${store.todaySalesCount} bills",
                            style = MaterialTheme.typography.titleSmall,
                            color = if (store.todaySalesTotal > 0.0) Primary else OnBackground,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Column(horizontalAlignment = Alignment.End) {
                        ActivityTypeBadge(activityType = store.lastActivityType)
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = formatRelativeTime(store.lastActivityAt),
                            style = MaterialTheme.typography.labelSmall,
                            color = OnSurfaceVariant
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = store.lastActivityDetails.ifBlank { "Joined ${sdf.format(Date(store.createdAt))}" },
                    style = MaterialTheme.typography.labelSmall,
                    color = OnSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = formatExpiryLabel(store),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (store.isFeeDue()) Error else OnSurfaceVariant
                )
            }

            // Bottom Action Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (store.status != "ARCHIVED") {
                    FilledTonalButton(
                        onClick = onRecordFee,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = PrimaryContainer,
                            contentColor = OnPrimaryContainer
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("admin_record_fee_${store.tenantId}")
                    ) {
                        Icon(Icons.Filled.Payments, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Record Fee", style = MaterialTheme.typography.labelMedium)
                    }

                    if (showDueReminder) {
                        if (store.phone.isNotBlank()) {
                            OutlinedButton(
                                onClick = onCall,
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Primary),
                                border = BorderStroke(1.dp, Primary.copy(alpha = 0.5f)),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("admin_call_${store.tenantId}")
                            ) {
                                Icon(Icons.Outlined.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(5.dp))
                                Text("Call", style = MaterialTheme.typography.labelMedium)
                            }
                        }

                        if (store.ownerEmail.contains("@")) {
                            OutlinedButton(
                                onClick = onRemind,
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Warning),
                                border = BorderStroke(1.dp, Warning.copy(alpha = 0.55f)),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("admin_remind_${store.tenantId}")
                            ) {
                                Icon(Icons.Outlined.MailOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(5.dp))
                                Text("Remind", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    if (store.status == "ACTIVE") {
                        OutlinedButton(
                            onClick = onPause,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Warning),
                            border = BorderStroke(1.dp, Warning.copy(alpha = 0.6f)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("admin_pause_${store.tenantId}")
                        ) {
                            Icon(Icons.Filled.PauseCircleOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("Pause", style = MaterialTheme.typography.labelMedium)
                        }
                    } else {
                        FilledTonalButton(
                            onClick = onActivate,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = SuccessBg,
                                contentColor = Success
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("admin_activate_${store.tenantId}")
                        ) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("Activate", style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    OutlinedButton(
                        onClick = onArchive,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Error),
                        border = BorderStroke(1.dp, Error.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("admin_archive_${store.tenantId}")
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Remove", style = MaterialTheme.typography.labelMedium)
                    }
                } else {
                    FilledTonalButton(
                        onClick = onRestore,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = SuccessBg,
                            contentColor = Success
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("admin_restore_${store.tenantId}")
                    ) {
                        Icon(Icons.Filled.RestoreFromTrash, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Restore Store", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}
