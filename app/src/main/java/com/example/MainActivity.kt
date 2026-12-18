package com.example

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.PeopleAlt
import androidx.compose.material.icons.filled.PointOfSale
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.PeopleAlt
import androidx.compose.material.icons.outlined.PointOfSale
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.FirebaseRepository
import com.example.domain.models.PaymentProofRequest
import com.example.domain.models.SubscriptionConfig
import com.example.domain.models.SupportChatSendState
import com.example.domain.models.SupportMessage
import com.example.domain.models.SupportThread
import com.example.domain.models.Tenant
import com.example.ui.components.EarlyRenewalBottomSheet
import com.example.ui.components.MinimalActionRow
import com.example.ui.components.MinimalBottomSheet
import com.example.ui.components.MinimalFloatingPill
import com.example.ui.components.MinimalPillTone
import com.example.ui.components.MinimalSnackbarHost
import com.example.ui.components.PharmacyCard
import com.example.ui.components.PharmacyWellCard
import com.example.ui.components.StockAlertBanner
import com.example.ui.components.SubscriptionExpiredScreen
import com.example.ui.components.SupportChatDialog
import com.example.ui.components.TaxInvoiceSheet
import com.example.ui.screens.*
import com.example.ui.theme.*
import com.example.util.DuesEngine
import com.example.util.FeedbackEngine
import com.example.util.InvoiceDocumentManager
import com.example.util.InvoiceKind
import com.example.util.NormalizedInvoice
import com.example.util.NotificationHelper
import com.example.viewmodel.AdminViewModel
import com.example.viewmodel.AuthState
import com.example.viewmodel.AuthViewModel
import com.example.viewmodel.PharmacyViewModel
import com.example.viewmodel.ProofSubmissionState
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

private data class InvoiceSettleTarget(
    val kind: InvoiceKind,
    val docId: String,
    val invoiceNumber: String,
    val partyId: String,
    val partyName: String,
    val partyPhone: String = "",
    val outstanding: Double,
    val accountTotalDue: Double = outstanding
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        com.example.util.AppCheckInitializer.installIfEnabled(applicationContext)
        val openRenewalInitially = intent?.getBooleanExtra("OPEN_RENEWAL_SHEET", false) == true
        setContent {
            AppTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Background
                ) {
                    PharmacyAppRoot(initialOpenRenewal = openRenewalInitially)
                }
            }
        }
    }
}

@Composable
private fun PharmacyAppRoot(initialOpenRenewal: Boolean = false) {
    val context = LocalContext.current
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val authViewModel: AuthViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                AuthViewModel(db = db, repo = FirebaseRepository(db))
            }
        }
    )

    val authState by authViewModel.authState.collectAsStateWithLifecycle()
    val authUiState by authViewModel.uiState.collectAsStateWithLifecycle()
    val subscriptionConfig by authViewModel.subscriptionConfig.collectAsStateWithLifecycle()
    val tenantPaymentProofs by authViewModel.tenantPaymentProofs.collectAsStateWithLifecycle()
    val proofSubmissionState by authViewModel.proofSubmissionState.collectAsStateWithLifecycle()
    val storeSupportThread by authViewModel.storeSupportThread.collectAsStateWithLifecycle()
    val storeSupportMessages by authViewModel.storeSupportMessages.collectAsStateWithLifecycle()
    val supportSendState by authViewModel.supportSendState.collectAsStateWithLifecycle()

    when (val state = authState) {
        is AuthState.Loading -> LoadingScreen()

        is AuthState.Unauthenticated -> {
            GoogleSignInScreen(
                uiState = authUiState,
                onIdToken = { idToken -> authViewModel.authenticateWithGoogleIdToken(idToken) },
                onAuthError = { msg -> authViewModel.setAuthError(msg) },
                onClearMessages = { authViewModel.clearMessages() }
            )
        }

        is AuthState.NoMembership -> {
            OnboardingScreen(
                userEmail = state.user.email ?: state.user.uid,
                initialOwnerName = state.user.displayName ?: "",
                uiState = authUiState,
                onCreatePharmacy = { storeName, legalName, phone, address, gstin, ownerName ->
                    authViewModel.createPharmacyOnboarding(
                        storeName = storeName,
                        legalName = legalName,
                        phone = phone,
                        address = address,
                        gstin = gstin,
                        ownerName = ownerName
                    )
                },
                onSignOut = { authViewModel.signOut(credentialManager) }
            )
        }

        is AuthState.PlatformAdminOnly -> {
            key("admin-only:${state.user.uid}") {
                val adminViewModel: AdminViewModel = viewModel(
                    key = "admin-only:${state.user.uid}",
                    factory = viewModelFactory {
                        initializer {
                            val app = checkNotNull(this[APPLICATION_KEY]) {
                                "APPLICATION_KEY missing from CreationExtras"
                            }
                            val databaseId = app.getString(R.string.firestore_database_id)
                            val db = FirebaseFirestore.getInstance(databaseId)
                            AdminViewModel(repo = FirebaseRepository(db), isPlatformAdmin = true)
                        }
                    }
                )
                val adminUiState by adminViewModel.uiState.collectAsStateWithLifecycle()
                AdminScreen(
                    adminUiState = adminUiState,
                    onSuspendTenant = { adminViewModel.suspendPharmacy(it) },
                    onReactivateTenant = { adminViewModel.reactivatePharmacy(it) },
                    onArchiveTenant = { adminViewModel.archivePharmacy(it) },
                    onRestoreTenant = { adminViewModel.restorePharmacy(it) },
                    onRecordSubscription = { tid, plan, amt, method, ref, days, notes ->
                        adminViewModel.recordSubscriptionPayment(tid, plan, amt, method, ref, days, notes)
                    },
                    onExtendTrial = { tid, days, reset -> adminViewModel.extendTrial(tid, days, reset) },
                    onSaveSubscriptionConfig = { cfg, onSuccess ->
                        adminViewModel.saveSubscriptionConfig(cfg, onSuccess)
                    },
                    onApproveProof = { proof, note, overrideDays ->
                        adminViewModel.approvePaymentProof(proof, note, overrideDays)
                    },
                    onRejectProof = { proof, reason ->
                        adminViewModel.rejectPaymentProof(proof, reason)
                    },
                    onSelectTab = { adminViewModel.selectTab(it) },
                    onSelectFilter = { adminViewModel.setFilter(it) },
                    onSelectStoreSort = { adminViewModel.setStoreSort(it) },
                    onSelectProofStatus = { adminViewModel.setProofStatusFilter(it) },
                    onSelectSupportFilter = { adminViewModel.setSupportFilter(it) },
                    onSelectRevenueMonth = { adminViewModel.setRevenueMonthFilter(it) },
                    onSearchQueryChange = { adminViewModel.setSearchQuery(it) },
                    onSelectStore = { adminViewModel.loadStoreDetail(it) },
                    onDismissStoreDetail = { adminViewModel.clearStoreDetail() },
                    onOpenSupportChat = { adminViewModel.openSupportChat(it) },
                    onCloseSupportChat = { adminViewModel.closeSupportChat() },
                    onSendSupportReply = { tid, text, b64, onSuccess ->
                        adminViewModel.sendAdminSupportReply(tid, text, b64, onSuccess)
                    },
                    onToggleSupportStatus = { tid, newStatus ->
                        adminViewModel.toggleSupportThreadStatus(tid, newStatus)
                    },
                    onClearSupportError = { adminViewModel.clearSupportError() },
                    onExportReport = { ctx, tab, fmt -> adminViewModel.exportAdminReport(ctx, tab, fmt) },
                    onExportRevenueReport = { ctx, fmt -> adminViewModel.exportAdminRevenueReport(ctx, fmt) },
                    onClearExportResults = { adminViewModel.clearExportResults() },
                    onRefresh = { force -> adminViewModel.loadAdminData(force) },
                    onSignOut = { authViewModel.signOut(credentialManager) },
                    onBackToStore = null
                )
            }
        }

        is AuthState.SubscriptionExpired -> {
            var showAdminFromExpired by remember(state.tenant.tenantId) { mutableStateOf(false) }
            if (showAdminFromExpired && state.isPlatformAdmin) {
                BackHandler { showAdminFromExpired = false }
                key("admin-expired:${state.user.uid}") {
                    val adminViewModel: AdminViewModel = viewModel(
                        key = "admin-expired:${state.user.uid}",
                        factory = viewModelFactory {
                            initializer {
                                val app = checkNotNull(this[APPLICATION_KEY]) {
                                    "APPLICATION_KEY missing from CreationExtras"
                                }
                                val databaseId = app.getString(R.string.firestore_database_id)
                                val db = FirebaseFirestore.getInstance(databaseId)
                                AdminViewModel(repo = FirebaseRepository(db), isPlatformAdmin = true)
                            }
                        }
                    )
                    val adminUiState by adminViewModel.uiState.collectAsStateWithLifecycle()
                    AdminScreen(
                        adminUiState = adminUiState,
                        onSuspendTenant = { adminViewModel.suspendPharmacy(it) },
                        onReactivateTenant = { adminViewModel.reactivatePharmacy(it) },
                        onArchiveTenant = { adminViewModel.archivePharmacy(it) },
                        onRestoreTenant = { adminViewModel.restorePharmacy(it) },
                        onRecordSubscription = { tid, plan, amt, method, ref, days, notes ->
                            adminViewModel.recordSubscriptionPayment(tid, plan, amt, method, ref, days, notes)
                        },
                        onExtendTrial = { tid, days, reset -> adminViewModel.extendTrial(tid, days, reset) },
                        onSaveSubscriptionConfig = { cfg, onSuccess ->
                            adminViewModel.saveSubscriptionConfig(cfg, onSuccess)
                        },
                        onApproveProof = { proof, note, overrideDays ->
                            adminViewModel.approvePaymentProof(proof, note, overrideDays)
                        },
                        onRejectProof = { proof, reason ->
                            adminViewModel.rejectPaymentProof(proof, reason)
                        },
                        onSelectTab = { adminViewModel.selectTab(it) },
                        onSelectFilter = { adminViewModel.setFilter(it) },
                        onSelectStoreSort = { adminViewModel.setStoreSort(it) },
                        onSelectProofStatus = { adminViewModel.setProofStatusFilter(it) },
                        onSelectSupportFilter = { adminViewModel.setSupportFilter(it) },
                        onSelectRevenueMonth = { adminViewModel.setRevenueMonthFilter(it) },
                        onSearchQueryChange = { adminViewModel.setSearchQuery(it) },
                        onSelectStore = { adminViewModel.loadStoreDetail(it) },
                        onDismissStoreDetail = { adminViewModel.clearStoreDetail() },
                        onOpenSupportChat = { adminViewModel.openSupportChat(it) },
                        onCloseSupportChat = { adminViewModel.closeSupportChat() },
                        onSendSupportReply = { tid, text, b64, onSuccess ->
                            adminViewModel.sendAdminSupportReply(tid, text, b64, onSuccess)
                        },
                        onToggleSupportStatus = { tid, newStatus ->
                            adminViewModel.toggleSupportThreadStatus(tid, newStatus)
                        },
                        onClearSupportError = { adminViewModel.clearSupportError() },
                        onExportReport = { ctx, tab, fmt -> adminViewModel.exportAdminReport(ctx, tab, fmt) },
                        onExportRevenueReport = { ctx, fmt -> adminViewModel.exportAdminRevenueReport(ctx, fmt) },
                        onClearExportResults = { adminViewModel.clearExportResults() },
                        onRefresh = { force -> adminViewModel.loadAdminData(force) },
                        onSignOut = { authViewModel.signOut(credentialManager) },
                        onBackToStore = { showAdminFromExpired = false }
                    )
                }
            } else {
                SubscriptionExpiredScreen(
                    tenant = state.tenant,
                    userEmail = state.user.email ?: state.membership.email,
                    senderName = state.membership.name.ifBlank { state.user.displayName ?: "" },
                    subscriptionConfig = subscriptionConfig,
                    paymentProofs = tenantPaymentProofs,
                    proofSubmissionState = proofSubmissionState,
                    isPlatformAdmin = state.isPlatformAdmin,
                    onSubmitProof = { plan, amt, days, utr, notes, b64 ->
                        authViewModel.submitPaymentProof(
                            tenantId = state.tenant.tenantId,
                            storeName = state.tenant.name,
                            senderName = state.membership.name.ifBlank { state.user.displayName ?: "" },
                            plan = plan,
                            amount = amt,
                            periodDays = days,
                            utrReference = utr,
                            notes = notes,
                            screenshotBase64 = b64
                        )
                    },
                    onClearProofMessages = { authViewModel.clearProofMessages() },
                    supportThread = storeSupportThread,
                    supportMessages = storeSupportMessages,
                    supportSendState = supportSendState,
                    onSendSupportMessage = { text, b64, onSuccess ->
                        authViewModel.sendSupportMessage(
                            tenantId = state.tenant.tenantId,
                            storeName = state.tenant.name,
                            senderName = state.membership.name.ifBlank { state.user.displayName ?: "" },
                            text = text,
                            imageBase64 = b64,
                            onSuccess = onSuccess
                        )
                    },
                    onMarkSupportRead = { authViewModel.markSupportChatRead(state.tenant.tenantId) },
                    onClearSupportError = { authViewModel.clearSupportError() },
                    onOpenPlatformAdmin = if (state.isPlatformAdmin) ({ showAdminFromExpired = true }) else null,
                    onSignOut = { authViewModel.signOut(credentialManager) }
                )
            }
        }

        is AuthState.Suspended -> {
            SuspendedScreen(
                tenantName = state.tenantName,
                isArchived = state.isArchived,
                onSignOut = { authViewModel.signOut(credentialManager) }
            )
        }

        is AuthState.Revoked -> {
            RevokedScreen(
                onSignOut = { authViewModel.signOut(credentialManager) }
            )
        }

        is AuthState.Error -> {
            AuthErrorScreen(
                message = state.message,
                onRetry = { authViewModel.retrySession() },
                onSignOut = { authViewModel.signOut(credentialManager) }
            )
        }

        is AuthState.Authenticated -> {
            val sessionKey = "${state.user.uid}:${state.tenant.tenantId}"
            key(sessionKey) {
                MainAppContent(
                    sessionKey = sessionKey,
                    tenant = state.tenant,
                    role = state.membership.role,
                    senderName = state.membership.name.ifBlank { state.user.displayName ?: "" },
                    userEmail = state.user.email ?: state.membership.email,
                    isPlatformAdmin = state.isPlatformAdmin,
                    subscriptionConfig = subscriptionConfig,
                    tenantPaymentProofs = tenantPaymentProofs,
                    proofSubmissionState = proofSubmissionState,
                    initialOpenRenewal = initialOpenRenewal,
                    onSubmitPaymentProof = { plan, amt, days, utr, notes, b64, onSuccess ->
                        authViewModel.submitPaymentProof(
                            tenantId = state.tenant.tenantId,
                            storeName = state.tenant.name,
                            senderName = state.membership.name.ifBlank { state.user.displayName ?: "" },
                            plan = plan,
                            amount = amt,
                            periodDays = days,
                            utrReference = utr,
                            notes = notes,
                            screenshotBase64 = b64,
                            onSuccess = onSuccess
                        )
                    },
                    onClearProofMessages = { authViewModel.clearProofMessages() },
                    supportThread = storeSupportThread,
                    supportMessages = storeSupportMessages,
                    supportSendState = supportSendState,
                    onSendSupportMessage = { text, b64, onSuccess ->
                        authViewModel.sendSupportMessage(
                            tenantId = state.tenant.tenantId,
                            storeName = state.tenant.name,
                            senderName = state.membership.name.ifBlank { state.user.displayName ?: "" },
                            text = text,
                            imageBase64 = b64,
                            onSuccess = onSuccess
                        )
                    },
                    onMarkSupportRead = { authViewModel.markSupportChatRead(state.tenant.tenantId) },
                    onClearSupportError = { authViewModel.clearSupportError() },
                    onCheckExpiry = { authViewModel.checkSubscriptionExpiryNow() },
                    onSignOut = { authViewModel.signOut(credentialManager) }
                )
            }
        }
    }
}

private data class PrimaryNavTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

@Composable
fun LoadingScreen() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Background)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        PharmacyCard(
            modifier = Modifier.widthIn(max = 280.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CircularProgressIndicator(color = Primary, strokeWidth = 3.dp)
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Loading PharmacyOS...",
                    style = MaterialTheme.typography.titleSmall,
                    color = OnBackground
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Syncing store ledger & inventory",
                    style = MaterialTheme.typography.bodySmall,
                    color = OnSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun MainAppContent(
    sessionKey: String,
    tenant: Tenant,
    role: String,
    senderName: String,
    userEmail: String,
    isPlatformAdmin: Boolean = false,
    subscriptionConfig: SubscriptionConfig = SubscriptionConfig(),
    tenantPaymentProofs: List<PaymentProofRequest> = emptyList(),
    proofSubmissionState: ProofSubmissionState = ProofSubmissionState(),
    initialOpenRenewal: Boolean = false,
    onSubmitPaymentProof: (
        plan: String,
        amount: Double,
        periodDays: Int,
        utrReference: String,
        notes: String,
        screenshotBase64: String,
        onSuccess: () -> Unit
    ) -> Unit = { _, _, _, _, _, _, _ -> },
    onClearProofMessages: () -> Unit = {},
    supportThread: SupportThread? = null,
    supportMessages: List<SupportMessage> = emptyList(),
    supportSendState: SupportChatSendState = SupportChatSendState(),
    onSendSupportMessage: (text: String, imageBase64: String, onSuccess: () -> Unit) -> Unit = { _, _, _ -> },
    onMarkSupportRead: () -> Unit = {},
    onClearSupportError: () -> Unit = {},
    onCheckExpiry: () -> Unit = {},
    onSignOut: () -> Unit
) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    var showRenewalSheet by remember(sessionKey) { mutableStateOf(initialOpenRenewal) }
    var showStoreSupportChat by remember(sessionKey) { mutableStateOf(false) }
    var expiryPillDismissed by remember(tenant.tenantId, tenant.effectiveExpiryAt) { mutableStateOf(false) }
    val supportUnreadCount = supportThread?.unreadByStoreCount ?: 0

    LaunchedEffect(showStoreSupportChat, supportUnreadCount) {
        if (showStoreSupportChat && supportUnreadCount > 0) {
            onMarkSupportRead()
        }
    }

    val pharmacyViewModel: PharmacyViewModel = viewModel(
        key = "pharmacy:$sessionKey",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                PharmacyViewModel(repo = FirebaseRepository(db))
            }
        }
    )

    val adminViewModel: AdminViewModel = viewModel(
        key = "admin:$sessionKey:$isPlatformAdmin",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                AdminViewModel(repo = FirebaseRepository(db), isPlatformAdmin = isPlatformAdmin)
            }
        }
    )

    val mutationState by pharmacyViewModel.mutationState.collectAsStateWithLifecycle()
    val products by pharmacyViewModel.products.collectAsStateWithLifecycle()
    val batches by pharmacyViewModel.batches.collectAsStateWithLifecycle()
    val sales by pharmacyViewModel.sales.collectAsStateWithLifecycle()
    val purchases by pharmacyViewModel.purchases.collectAsStateWithLifecycle()
    val customers by pharmacyViewModel.customers.collectAsStateWithLifecycle()
    val suppliers by pharmacyViewModel.suppliers.collectAsStateWithLifecycle()
    val salesReturns by pharmacyViewModel.salesReturns.collectAsStateWithLifecycle()
    val purchaseReturns by pharmacyViewModel.purchaseReturns.collectAsStateWithLifecycle()
    val storeSettings by pharmacyViewModel.storeSettings.collectAsStateWithLifecycle()
    val memberships by pharmacyViewModel.memberships.collectAsStateWithLifecycle()
    val auditLogs by pharmacyViewModel.auditLogs.collectAsStateWithLifecycle()
    val customerPayments by pharmacyViewModel.customerPayments.collectAsStateWithLifecycle()
    val supplierPayments by pharmacyViewModel.supplierPayments.collectAsStateWithLifecycle()
    val exportArchive by pharmacyViewModel.exportArchive.collectAsStateWithLifecycle()
    val isExporting by pharmacyViewModel.isExporting.collectAsStateWithLifecycle()
    val isLoadingOlderSales by pharmacyViewModel.isLoadingOlderSales.collectAsStateWithLifecycle()
    val hasMoreOlderSales by pharmacyViewModel.hasMoreOlderSales.collectAsStateWithLifecycle()
    val isLoadingOlderPurchases by pharmacyViewModel.isLoadingOlderPurchases.collectAsStateWithLifecycle()
    val hasMoreOlderPurchases by pharmacyViewModel.hasMoreOlderPurchases.collectAsStateWithLifecycle()
    val isLoadingAuditLogs by pharmacyViewModel.isLoadingAuditLogs.collectAsStateWithLifecycle()
    val adminUiState by adminViewModel.uiState.collectAsStateWithLifecycle()

    val activeAlerts by pharmacyViewModel.activeAlerts.collectAsStateWithLifecycle()
    val latestWarningBanner by pharmacyViewModel.latestWarningBanner.collectAsStateWithLifecycle()
    var activeInvoice by remember { mutableStateOf<NormalizedInvoice?>(null) }
    var suspendedInvoice by remember { mutableStateOf<NormalizedInvoice?>(null) }
    var invoiceSettleTarget by remember { mutableStateOf<InvoiceSettleTarget?>(null) }
    val uiScope = rememberCoroutineScope()

    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            NotificationHelper.createNotificationChannel(context)
        }
    }

    LaunchedEffect(Unit) {
        FeedbackEngine.init(context)
        pharmacyViewModel.attachContext(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(latestWarningBanner?.id) {
        if (latestWarningBanner != null) {
            FeedbackEngine.warningAlert()
        }
    }

    LaunchedEffect(mutationState.errorMessage) {
        val err = mutationState.errorMessage
        if (!err.isNullOrBlank()) {
            FeedbackEngine.error()
            snackbarHostState.showSnackbar(err)
            pharmacyViewModel.clearMutationState()
        }
    }

    LaunchedEffect(tenant.tenantId) {
        pharmacyViewModel.startListening(tenant.tenantId)
    }

    val daysRemaining = remember(tenant.effectiveExpiryAt) { tenant.daysRemaining() }
    val isExpiringSoon = remember(tenant.effectiveExpiryAt, tenant.status) { tenant.isExpiringSoon() }

    LaunchedEffect(tenant.tenantId, tenant.effectiveExpiryAt, storeSettings.storeName) {
        if (isExpiringSoon) {
            val prefs = context.getSharedPreferences("pharmacy_sub_notifs", Context.MODE_PRIVATE)
            val warnKey = "warn_${tenant.tenantId}_${tenant.effectiveExpiryAt}"
            if (!prefs.getBoolean(warnKey, false)) {
                NotificationHelper.sendSubscriptionExpiryWarningNotification(
                    context = context,
                    storeName = storeSettings.storeName.ifBlank { tenant.name.ifBlank { "PharmacyOS" } },
                    daysRemaining = daysRemaining,
                    tenantId = tenant.tenantId
                )
                prefs.edit().putBoolean(warnKey, true).apply()
            }
        }
    }

    LaunchedEffect(tenant.tenantId, tenant.effectiveExpiryAt) {
        while (true) {
            delay(30_000L)
            onCheckExpiry()
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    val primaryTabs = remember {
        listOf(
            PrimaryNavTab("dashboard", "Home", Icons.Filled.Home, Icons.Outlined.Home),
            PrimaryNavTab("billing", "POS", Icons.Filled.PointOfSale, Icons.Outlined.PointOfSale),
            PrimaryNavTab("inventory", "Stock", Icons.Filled.Inventory2, Icons.Outlined.Inventory2),
            PrimaryNavTab("customers", "Khata", Icons.Filled.PeopleAlt, Icons.Outlined.PeopleAlt)
        )
    }
    val showBottomBar = currentRoute in setOf("dashboard", "billing", "inventory", "customers")

    val navigateToPrimaryTab: (String) -> Unit = { route ->
        if (currentRoute != route) {
            FeedbackEngine.tap()
        }
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        containerColor = Background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = Outline, thickness = 1.dp)
                    NavigationBar(
                        containerColor = Surface,
                        tonalElevation = 0.dp,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        primaryTabs.forEach { tab ->
                            val isSelected = currentRoute == tab.route
                            NavigationBarItem(
                                selected = isSelected,
                                onClick = { navigateToPrimaryTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (isSelected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = {
                                    Text(
                                        text = tab.label,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = Primary,
                                    selectedTextColor = Primary,
                                    indicatorColor = PrimaryContainer,
                                    unselectedIconColor = OnSurfaceVariant,
                                    unselectedTextColor = OnSurfaceVariant
                                )
                            )
                        }
                    }
                }
            }
        }
    ) { scaffoldPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(scaffoldPadding)
        ) {
            NavHost(navController = navController, startDestination = "dashboard") {
                    composable("dashboard") {
                        DashboardScreen(
                            tenant = tenant,
                            role = role,
                            userEmail = userEmail,
                            products = products,
                            batches = batches,
                            sales = sales,
                            customers = customers,
                            suppliers = suppliers,
                            storeSettings = storeSettings,
                            activeAlerts = activeAlerts,
                            onTriggerTestAlert = {
                                pharmacyViewModel.triggerSimulatedAlert()
                            },
                            onNavigateToBilling = { navigateToPrimaryTab("billing") },
                            onNavigateToPurchases = { navController.navigate("purchases") },
                            onNavigateToStock = { navigateToPrimaryTab("inventory") },
                            onNavigateToCustomers = { navigateToPrimaryTab("customers") },
                            onNavigateToSuppliers = { navController.navigate("suppliers") },
                            onNavigateToReturns = { navController.navigate("returns") },
                            onNavigateToReports = { navController.navigate("reports") },
                            onNavigateToSettings = { navController.navigate("settings") },
                            onNavigateToAdmin = if (isPlatformAdmin) ({ navController.navigate("admin") }) else null,
                            onOpenSaleInvoice = { sale ->
                                activeInvoice = InvoiceDocumentManager.normalizeSaleToInvoice(
                                    sale = sale,
                                    settings = storeSettings,
                                    customers = customers,
                                    products = products,
                                    batches = batches
                                )
                            },
                            onCollectSaleDue = { s ->
                                val due = DuesEngine.getSaleDueAmount(s)
                                if (due >= 0.01) {
                                    val acctDue = DuesEngine.computeDuesOverview(customers, sales)
                                        .accountByCustomerId[s.customerId]?.effectiveDue ?: due
                                    invoiceSettleTarget = InvoiceSettleTarget(
                                        kind = InvoiceKind.SALE,
                                        docId = s.id,
                                        invoiceNumber = s.invoiceNumber,
                                        partyId = s.customerId,
                                        partyName = s.customerName.ifBlank { "Walk-in Customer" },
                                        partyPhone = s.customerPhone,
                                        outstanding = due,
                                        accountTotalDue = maxOf(due, acctDue)
                                    )
                                }
                            },
                            onCollectCustomerDue = { cust, effDue ->
                                if (effDue >= 0.01) {
                                    invoiceSettleTarget = InvoiceSettleTarget(
                                        kind = InvoiceKind.SALE,
                                        docId = "",
                                        invoiceNumber = "All Open Dues",
                                        partyId = cust.id,
                                        partyName = cust.name.ifBlank { "Walk-in Customer" },
                                        partyPhone = cust.phone,
                                        outstanding = effDue,
                                        accountTotalDue = effDue
                                    )
                                }
                            }
                        )
                    }

                    composable("billing") {
                        BillingScreen(
                            products = products,
                            batches = batches,
                            customers = customers,
                            storeSettings = storeSettings,
                            mutationState = mutationState,
                            onSubmitSale = { custId, custName, custPhone, items, payMethod, amtPaid, taxType, placeOfSupply, onSuccess ->
                                pharmacyViewModel.submitSale(
                                    customerId = custId,
                                    customerName = custName,
                                    customerPhone = custPhone,
                                    items = items,
                                    paymentMethod = payMethod,
                                    amountPaid = amtPaid,
                                    taxType = taxType,
                                    placeOfSupply = placeOfSupply,
                                    onSuccessDetails = onSuccess,
                                    onSuccess = {}
                                )
                            },
                            onOpenSaleInvoice = { sale ->
                                val liveSale = if (sale.id.isBlank()) {
                                    sales.firstOrNull { it.invoiceNumber == sale.invoiceNumber } ?: sale
                                } else {
                                    sales.firstOrNull { it.id == sale.id } ?: sale
                                }
                                activeInvoice = InvoiceDocumentManager.normalizeSaleToInvoice(
                                    sale = liveSale,
                                    settings = storeSettings,
                                    customers = customers,
                                    products = products,
                                    batches = batches
                                )
                            },
                            onQuickStockDictionaryMedicine = { name, generic, category, mfg, unit, hsn, gst, batchNum, expMs, cost, mrp, qty, onDone ->
                                pharmacyViewModel.submitQuickStockFromDictionary(
                                    name = name,
                                    code = "MED-${System.currentTimeMillis().toString().takeLast(4)}",
                                    hsnCode = hsn,
                                    genericName = generic,
                                    category = category,
                                    manufacturer = mfg,
                                    unit = unit,
                                    batchNumber = batchNum,
                                    expiryDate = expMs,
                                    purchasePrice = cost,
                                    sellingPrice = mrp,
                                    quantity = qty,
                                    taxRate = gst,
                                    onSuccess = onDone
                                )
                            },
                            onNavigateBack = null,
                            onClearMutationState = { pharmacyViewModel.clearMutationState() }
                        )
                    }

                    composable("purchases") {
                        PurchaseScreen(
                            purchases = purchases,
                            products = products,
                            suppliers = suppliers,
                            storeSettings = storeSettings,
                            mutationState = mutationState,
                            onSubmitPurchase = { suppId, suppName, invNum, purDate, items, amtPaid, payMethod, taxType, placeOfSupply, onSuccess ->
                                pharmacyViewModel.submitPurchase(suppId, suppName, invNum, purDate, items, amtPaid, payMethod, taxType, placeOfSupply, onSuccess)
                            },
                            onAddSupplier = { name, phone, email, address, gstin, contactPerson, dlNo, placeOfSupply, onSuccess ->
                                pharmacyViewModel.submitAddSupplier(name, phone, email, address, gstin, contactPerson, dlNo, placeOfSupply, onSuccess)
                            },
                            onQuickCreateDictionaryProduct = { name, generic, category, mfg, unit, hsn, gst, cost, mrp, onDone ->
                                pharmacyViewModel.submitCreateProductReturning(
                                    name = name,
                                    code = "MED-${System.currentTimeMillis().toString().takeLast(4)}",
                                    hsnCode = hsn,
                                    genericName = generic,
                                    category = category,
                                    manufacturer = mfg,
                                    unit = unit,
                                    purchasePrice = cost,
                                    sellingPrice = mrp,
                                    reorderLevel = 10,
                                    taxRate = gst,
                                    onSuccess = onDone
                                )
                            },
                            onNavigateBack = { navController.popBackStack() },
                            onClearMutationState = { pharmacyViewModel.clearMutationState() },
                            onOpenPurchaseInvoice = { purchase ->
                                activeInvoice = InvoiceDocumentManager.normalizePurchaseToInvoice(
                                    purchase = purchase,
                                    settings = storeSettings,
                                    suppliers = suppliers,
                                    products = products,
                                    batches = batches
                                )
                            },
                            onPayPurchase = { pur ->
                                invoiceSettleTarget = InvoiceSettleTarget(
                                    kind = InvoiceKind.PURCHASE,
                                    docId = pur.id,
                                    invoiceNumber = pur.invoiceNumber,
                                    partyId = pur.supplierId,
                                    partyName = pur.supplierName.ifBlank { "General Supplier" },
                                    outstanding = pur.outstanding
                                )
                            }
                        )
                    }

                    composable("inventory") {
                        InventoryScreen(
                            tenantId = tenant.tenantId,
                            products = products,
                            batches = batches,
                            storeSettings = storeSettings,
                            activeAlerts = activeAlerts,
                            onTriggerTestAlert = {
                                pharmacyViewModel.triggerSimulatedAlert()
                            },
                            onNavigateBack = null,
                            onAddProduct = { name, code, hsn, gen, cat, mfg, unit, cost, mrp, reorder, tax, onSuccess ->
                                pharmacyViewModel.submitCreateProduct(name, code, hsn, gen, cat, mfg, unit, cost, mrp, reorder, tax, onSuccess)
                            },
                            onUpdateProduct = { prodId, name, code, hsn, gen, cat, mfg, unit, cost, mrp, reorder, tax, onSuccess ->
                                pharmacyViewModel.submitUpdateProduct(prodId, name, code, hsn, gen, cat, mfg, unit, cost, mrp, reorder, tax, onSuccess)
                            },
                            onAddBatch = { prodId, bNum, expDate, cost, mrp, qty, mfgDate, onSuccess ->
                                pharmacyViewModel.submitCreateBatch(prodId, bNum, expDate, cost, mrp, qty, mfgDate, onSuccess)
                            },
                            onStockAdjustment = { prodId, bId, delta, reason, onSuccess ->
                                pharmacyViewModel.submitStockAdjustment(prodId, bId, delta, reason, onSuccess)
                            }
                        )
                    }

                    composable("stock") {
                        InventoryScreen(
                            tenantId = tenant.tenantId,
                            products = products,
                            batches = batches,
                            storeSettings = storeSettings,
                            activeAlerts = activeAlerts,
                            onTriggerTestAlert = {
                                pharmacyViewModel.triggerSimulatedAlert()
                            },
                            onNavigateBack = { navController.popBackStack() },
                            onAddProduct = { name, code, hsn, gen, cat, mfg, unit, cost, mrp, reorder, tax, onSuccess ->
                                pharmacyViewModel.submitCreateProduct(name, code, hsn, gen, cat, mfg, unit, cost, mrp, reorder, tax, onSuccess)
                            },
                            onUpdateProduct = { prodId, name, code, hsn, gen, cat, mfg, unit, cost, mrp, reorder, tax, onSuccess ->
                                pharmacyViewModel.submitUpdateProduct(prodId, name, code, hsn, gen, cat, mfg, unit, cost, mrp, reorder, tax, onSuccess)
                            },
                            onAddBatch = { prodId, bNum, expDate, cost, mrp, qty, mfgDate, onSuccess ->
                                pharmacyViewModel.submitCreateBatch(prodId, bNum, expDate, cost, mrp, qty, mfgDate, onSuccess)
                            },
                            onStockAdjustment = { prodId, bId, delta, reason, onSuccess ->
                                pharmacyViewModel.submitStockAdjustment(prodId, bId, delta, reason, onSuccess)
                            }
                        )
                    }

                    composable("customers") {
                        CustomerScreen(
                            customers = customers,
                            sales = sales,
                            customerPayments = customerPayments,
                            mutationState = mutationState,
                            onAddCustomer = { name, phone, email, addr, contactPerson, gstin, dlNo, placeOfSupply, onSuccess ->
                                pharmacyViewModel.submitAddCustomer(name, phone, email, addr, contactPerson, gstin, dlNo, placeOfSupply, onSuccess)
                            },
                            onUpdateCustomer = { custId, name, phone, email, addr, contactPerson, gstin, dlNo, placeOfSupply, onSuccess ->
                                pharmacyViewModel.submitUpdateCustomer(custId, name, phone, email, addr, contactPerson, gstin, dlNo, placeOfSupply, onSuccess)
                            },
                            onRecordPayment = { custId, custName, custPhone, saleId, amt, mode, ref, onSuccess ->
                                pharmacyViewModel.submitCustomerPayment(
                                    customerId = custId,
                                    customerName = custName,
                                    amount = amt,
                                    paymentMethod = mode,
                                    reference = ref,
                                    saleId = saleId,
                                    customerPhone = custPhone,
                                    onSuccess = onSuccess
                                )
                            },
                            onNavigateBack = null,
                            onClearMutationState = { pharmacyViewModel.clearMutationState() },
                            isExporting = isExporting,
                            onExport = { scope, status, fmt, targetId, targetName, onComplete ->
                                pharmacyViewModel.exportLedgers(scope, status, fmt, targetId, targetName, onComplete)
                            },
                            onOpenSaleInvoice = { sale ->
                                activeInvoice = InvoiceDocumentManager.normalizeSaleToInvoice(
                                    sale = sale,
                                    settings = storeSettings,
                                    customers = customers,
                                    products = products,
                                    batches = batches
                                )
                            },
                            onCollectUnlinkedSale = { s ->
                                val due = DuesEngine.getSaleDueAmount(s)
                                if (due >= 0.01) {
                                    invoiceSettleTarget = InvoiceSettleTarget(
                                        kind = InvoiceKind.SALE,
                                        docId = s.id,
                                        invoiceNumber = s.invoiceNumber,
                                        partyId = s.customerId,
                                        partyName = s.customerName.ifBlank { "Walk-in Customer" },
                                        partyPhone = s.customerPhone,
                                        outstanding = due,
                                        accountTotalDue = due
                                    )
                                }
                            },
                            onLoadOlderUnpaidBills = { custId, onDone ->
                                pharmacyViewModel.loadUnpaidSalesForCustomer(custId, onDone)
                            }
                        )
                    }

                    composable("suppliers") {
                        SupplierScreen(
                            suppliers = suppliers,
                            supplierPayments = supplierPayments,
                            purchases = purchases,
                            mutationState = mutationState,
                            onAddSupplier = { name, phone, email, addr, gstin, contactPerson, dlNo, placeOfSupply, onSuccess ->
                                pharmacyViewModel.submitAddSupplier(name, phone, email, addr, gstin, contactPerson, dlNo, placeOfSupply, onSuccess)
                            },
                            onUpdateSupplier = { suppId, name, phone, email, addr, gstin, contactPerson, dlNo, placeOfSupply, onSuccess ->
                                pharmacyViewModel.submitUpdateSupplier(suppId, name, phone, email, addr, gstin, contactPerson, dlNo, placeOfSupply, onSuccess)
                            },
                            onRecordSupplierPayment = { suppId, suppName, purId, amt, mode, ref, onSuccess ->
                                pharmacyViewModel.submitSupplierPayment(suppId, suppName, purId, amt, mode, ref, onSuccess)
                            },
                            onNavigateBack = { navController.popBackStack() },
                            onClearMutationState = { pharmacyViewModel.clearMutationState() },
                            isExporting = isExporting,
                            onExport = { scope, status, fmt, targetId, targetName, onComplete ->
                                pharmacyViewModel.exportLedgers(scope, status, fmt, targetId, targetName, onComplete)
                            },
                            onOpenPurchaseInvoice = { purchase ->
                                activeInvoice = InvoiceDocumentManager.normalizePurchaseToInvoice(
                                    purchase = purchase,
                                    settings = storeSettings,
                                    suppliers = suppliers,
                                    products = products,
                                    batches = batches
                                )
                            },
                            onPayUnlinkedPurchase = { p ->
                                invoiceSettleTarget = InvoiceSettleTarget(
                                    kind = InvoiceKind.PURCHASE,
                                    docId = p.id,
                                    invoiceNumber = p.invoiceNumber,
                                    partyId = p.supplierId,
                                    partyName = p.supplierName.ifBlank { "General Supplier" },
                                    outstanding = p.outstanding
                                )
                            },
                            onLoadOlderUnpaidBills = { suppId, onDone ->
                                pharmacyViewModel.loadUnpaidPurchasesForSupplier(suppId, onDone)
                            }
                        )
                    }

                    composable("returns") {
                        ReturnsScreen(
                            salesReturns = salesReturns,
                            purchaseReturns = purchaseReturns,
                            sales = sales,
                            purchases = purchases,
                            batches = batches,
                            products = products,
                            mutationState = mutationState,
                            onSubmitSalesReturn = { saleId, items, reason, onSuccess ->
                                pharmacyViewModel.submitSalesReturn(saleId, items, reason, onSuccess)
                            },
                            onSubmitPurchaseReturn = { purId, suppId, items, reason, onSuccess ->
                                pharmacyViewModel.submitPurchaseReturn(purId, suppId, items, reason, onSuccess)
                            },
                            onNavigateBack = { navController.popBackStack() },
                            onClearMutationState = { pharmacyViewModel.clearMutationState() }
                        )
                    }

                    composable("reports") {
                        ReportsScreen(
                            sales = sales,
                            purchases = purchases,
                            products = products,
                            batches = batches,
                            customers = customers,
                            suppliers = suppliers,
                            storeSettings = storeSettings,
                            onNavigateBack = { navController.popBackStack() },
                            customerPayments = customerPayments,
                            supplierPayments = supplierPayments,
                            exportArchive = exportArchive,
                            isExporting = isExporting,
                            onExport = { scope, status, fmt, targetId, targetName, onComplete ->
                                pharmacyViewModel.exportLedgers(scope, status, fmt, targetId, targetName, onComplete)
                            },
                            onDeleteExport = { record ->
                                pharmacyViewModel.deleteExportRecord(record)
                            },
                            onOpenSaleInvoice = { sale ->
                                activeInvoice = InvoiceDocumentManager.normalizeSaleToInvoice(
                                    sale = sale,
                                    settings = storeSettings,
                                    customers = customers,
                                    products = products,
                                    batches = batches
                                )
                            },
                            onOpenPurchaseInvoice = { purchase ->
                                activeInvoice = InvoiceDocumentManager.normalizePurchaseToInvoice(
                                    purchase = purchase,
                                    settings = storeSettings,
                                    suppliers = suppliers,
                                    products = products,
                                    batches = batches
                                )
                            },
                            onCollectSaleDue = { s ->
                                val due = DuesEngine.getSaleDueAmount(s)
                                if (due >= 0.01) {
                                    val acctDue = DuesEngine.computeDuesOverview(customers, sales)
                                        .accountByCustomerId[s.customerId]?.effectiveDue ?: due
                                    invoiceSettleTarget = InvoiceSettleTarget(
                                        kind = InvoiceKind.SALE,
                                        docId = s.id,
                                        invoiceNumber = s.invoiceNumber,
                                        partyId = s.customerId,
                                        partyName = s.customerName.ifBlank { "Walk-in Customer" },
                                        partyPhone = s.customerPhone,
                                        outstanding = due,
                                        accountTotalDue = maxOf(due, acctDue)
                                    )
                                }
                            },
                            onPayPurchaseUdhar = { p ->
                                invoiceSettleTarget = InvoiceSettleTarget(
                                    kind = InvoiceKind.PURCHASE,
                                    docId = p.id,
                                    invoiceNumber = p.invoiceNumber,
                                    partyId = p.supplierId,
                                    partyName = p.supplierName.ifBlank { "General Supplier" },
                                    outstanding = p.outstanding
                                )
                            },
                            hasMoreOlderSales = hasMoreOlderSales,
                            isLoadingOlderSales = isLoadingOlderSales,
                            onLoadOlderSales = { pharmacyViewModel.loadOlderSales() },
                            hasMoreOlderPurchases = hasMoreOlderPurchases,
                            isLoadingOlderPurchases = isLoadingOlderPurchases,
                            onLoadOlderPurchases = { pharmacyViewModel.loadOlderPurchases() }
                        )
                    }

                    composable("settings") {
                        SettingsScreen(
                            currentRole = role,
                            currentUserEmail = userEmail,
                            currentTenant = tenant,
                            storeSettings = storeSettings,
                            memberships = memberships,
                            auditLogs = auditLogs,
                            mutationState = mutationState,
                            onUpdateStoreSettings = { settings, onSuccess ->
                                pharmacyViewModel.submitUpdateStoreSettings(settings, onSuccess)
                            },
                            onAddEmployee = { empEmail, empName, empRole, onSuccess ->
                                pharmacyViewModel.submitAddEmployee(empEmail, empName, empRole, onSuccess)
                            },
                            onChangeUserRole = { targetUid, newRole, onSuccess ->
                                pharmacyViewModel.submitChangeUserRole(targetUid, newRole, onSuccess)
                            },
                            onDeactivateEmployee = { targetUid, onSuccess ->
                                pharmacyViewModel.submitDeactivateEmployee(targetUid, onSuccess)
                            },
                            onActivateEmployee = { targetUid, onSuccess ->
                                pharmacyViewModel.submitActivateEmployee(targetUid, onSuccess)
                            },
                            onRevokeEmployee = { targetUid, onSuccess ->
                                pharmacyViewModel.submitRevokeEmployee(targetUid, onSuccess)
                            },
                            onResetTestData = if (userEmail.equals(FirebaseRepository.PRIMARY_TEST_OWNER_EMAIL, ignoreCase = true)) {
                                { onSuccess ->
                                    pharmacyViewModel.resetAndSeedTestData(onSuccess)
                                }
                            } else null,
                            onOpenPlatformAdmin = if (isPlatformAdmin) ({ navController.navigate("admin") }) else null,
                            onOpenRenewalSheet = { showRenewalSheet = true },
                            supportUnreadCount = supportUnreadCount,
                            supportThreadStatus = supportThread?.status,
                            onOpenSupportChat = { showStoreSupportChat = true },
                            onSignOut = onSignOut,
                            onNavigateBack = { navController.popBackStack() },
                            onClearMutationState = { pharmacyViewModel.clearMutationState() },
                            isLoadingAuditLogs = isLoadingAuditLogs,
                            onAuditTabOpened = { pharmacyViewModel.startAuditLogsListening() },
                            onAuditTabClosed = { pharmacyViewModel.stopAuditLogsListening() }
                        )
                    }

                    composable("admin") {
                        AdminScreen(
                            adminUiState = adminUiState,
                            onSuspendTenant = { adminViewModel.suspendPharmacy(it) },
                            onReactivateTenant = { adminViewModel.reactivatePharmacy(it) },
                            onArchiveTenant = { adminViewModel.archivePharmacy(it) },
                            onRestoreTenant = { adminViewModel.restorePharmacy(it) },
                            onRecordSubscription = { tid, plan, amt, method, ref, days, notes ->
                                adminViewModel.recordSubscriptionPayment(tid, plan, amt, method, ref, days, notes)
                            },
                            onExtendTrial = { tid, days, reset -> adminViewModel.extendTrial(tid, days, reset) },
                            onSaveSubscriptionConfig = { cfg, onSuccess ->
                                adminViewModel.saveSubscriptionConfig(cfg, onSuccess)
                            },
                            onApproveProof = { proof, note, overrideDays ->
                                adminViewModel.approvePaymentProof(proof, note, overrideDays)
                            },
                            onRejectProof = { proof, reason ->
                                adminViewModel.rejectPaymentProof(proof, reason)
                            },
                            onLoadMoreProofs = {
                                adminViewModel.loadProofTab(adminUiState.proofStatusFilter, loadMore = true)
                            },
                            onDeleteProofScreenshot = { proofId ->
                                adminViewModel.deleteProofScreenshot(proofId)
                            },
                            onClearAllReviewedScreenshots = {
                                adminViewModel.clearAllReviewedScreenshots()
                            },
                            onSelectTab = { adminViewModel.selectTab(it) },
                            onSelectFilter = { adminViewModel.setFilter(it) },
                            onSelectStoreSort = { adminViewModel.setStoreSort(it) },
                            onSelectProofStatus = { adminViewModel.setProofStatusFilter(it) },
                            onSelectSupportFilter = { adminViewModel.setSupportFilter(it) },
                            onSelectRevenueMonth = { adminViewModel.setRevenueMonthFilter(it) },
                            onSearchQueryChange = { adminViewModel.setSearchQuery(it) },
                            onSelectStore = { adminViewModel.loadStoreDetail(it) },
                            onDismissStoreDetail = { adminViewModel.clearStoreDetail() },
                            onOpenSupportChat = { adminViewModel.openSupportChat(it) },
                            onCloseSupportChat = { adminViewModel.closeSupportChat() },
                            onSendSupportReply = { tid, text, b64, onSuccess ->
                                adminViewModel.sendAdminSupportReply(tid, text, b64, onSuccess)
                            },
                            onToggleSupportStatus = { tid, newStatus ->
                                adminViewModel.toggleSupportThreadStatus(tid, newStatus)
                            },
                            onDeleteSupportMessagePhoto = { tid, msgId ->
                                adminViewModel.deleteSupportMessagePhoto(tid, msgId)
                            },
                            onClearSupportThreadPhotos = { tid ->
                                adminViewModel.clearSupportThreadPhotos(tid)
                            },
                            onClearSupportError = { adminViewModel.clearSupportError() },
                            onExportReport = { ctx, tab, fmt -> adminViewModel.exportAdminReport(ctx, tab, fmt) },
                            onExportRevenueReport = { ctx, fmt -> adminViewModel.exportAdminRevenueReport(ctx, fmt) },
                            onClearExportResults = { adminViewModel.clearExportResults() },
                            onRefresh = { force -> adminViewModel.loadAdminData(force) },
                            onSignOut = onSignOut,
                            onBackToStore = { navController.popBackStack() }
                        )
                    }
                }

            MinimalFloatingPill(
                visible = isExpiringSoon && !expiryPillDismissed && latestWarningBanner == null && currentRoute != "admin",
                message = if (daysRemaining <= 1) "Plan ends today — renew now" else "Subscription ends in $daysRemaining days",
                tone = MinimalPillTone.WARNING,
                actionLabel = "Renew",
                onAction = {
                    expiryPillDismissed = true
                    showRenewalSheet = true
                },
                onDismiss = { expiryPillDismissed = true },
                autoDismissKey = "${tenant.tenantId}:${tenant.effectiveExpiryAt}",
                autoDismissMs = 10_000L,
                testTag = "expiry_warning_floating_pill",
                modifier = Modifier.align(Alignment.TopCenter)
            )

            StockAlertBanner(
                alert = latestWarningBanner,
                onDismiss = { pharmacyViewModel.dismissWarningBanner() },
                onViewInventory = {
                    pharmacyViewModel.dismissWarningBanner()
                    navigateToPrimaryTab("inventory")
                },
                modifier = Modifier.align(Alignment.TopCenter)
            )

            MinimalSnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.align(Alignment.TopCenter)
            )

            if (showRenewalSheet) {
                EarlyRenewalBottomSheet(
                    tenant = tenant,
                    userEmail = userEmail,
                    senderName = senderName,
                    subscriptionConfig = subscriptionConfig,
                    paymentProofs = tenantPaymentProofs,
                    proofSubmissionState = proofSubmissionState,
                    onSubmitProof = { plan, amt, days, utr, notes, b64 ->
                        onSubmitPaymentProof(plan, amt, days, utr, notes, b64) {}
                    },
                    onClearProofMessages = onClearProofMessages,
                    onDismiss = { showRenewalSheet = false }
                )
            }

            if (showStoreSupportChat) {
                SupportChatDialog(
                    title = "PharmacyOS Support",
                    subtitle = storeSettings.storeName.ifBlank { tenant.name.ifBlank { userEmail } },
                    viewerRole = "STORE",
                    thread = supportThread,
                    messages = supportMessages,
                    sendState = supportSendState,
                    onDismiss = { showStoreSupportChat = false },
                    onSendMessage = onSendSupportMessage,
                    onClearError = onClearSupportError
                )
            }

            activeInvoice?.let { inv ->
                TaxInvoiceSheet(
                    invoice = inv,
                    onDismiss = { activeInvoice = null },
                    onSettleInvoice = { settleInv ->
                        suspendedInvoice = settleInv
                        activeInvoice = null
                        val acctDue = if (settleInv.kind == InvoiceKind.SALE && settleInv.partyId.isNotBlank()) {
                            DuesEngine.computeDuesOverview(customers, sales)
                                .accountByCustomerId[settleInv.partyId]?.effectiveDue ?: settleInv.outstanding
                        } else settleInv.outstanding
                        invoiceSettleTarget = InvoiceSettleTarget(
                            kind = settleInv.kind,
                            docId = settleInv.docId,
                            invoiceNumber = settleInv.invoiceNumber,
                            partyId = settleInv.partyId,
                            partyName = settleInv.partyName,
                            partyPhone = settleInv.partyPhone,
                            outstanding = settleInv.outstanding,
                            accountTotalDue = maxOf(settleInv.outstanding, acctDue)
                        )
                    }
                )
            }

            invoiceSettleTarget?.let { target ->
                val isSales = target.kind == InvoiceKind.SALE
                var payAmount by remember(target.docId, target.invoiceNumber) {
                    mutableStateOf("%.2f".format(Locale.US, target.outstanding))
                }
                var payMode by remember(target.kind) {
                    mutableStateOf(if (isSales) "Cash" else "Bank Transfer")
                }
                var payRef by remember(target.docId, target.invoiceNumber) { mutableStateOf("") }

                val enteredAmount = payAmount.toDoubleOrNull() ?: 0.0
                val maxPay = target.outstanding.coerceAtLeast(0.0)
                val projectedRemaining = (maxPay - enteredAmount).coerceAtLeast(0.0)
                val willSettle = enteredAmount > 0 && projectedRemaining < 0.01

                val dismissSettle: (Boolean) -> Unit = { reopenSuspended ->
                    invoiceSettleTarget = null
                    val prev = suspendedInvoice
                    suspendedInvoice = null
                    if (reopenSuspended && prev != null) {
                        activeInvoice = prev
                    }
                }

                MinimalBottomSheet(
                    title = if (isSales) "Collect Customer Due" else "Pay Supplier Udhar",
                    subtitle = buildString {
                        append(target.partyName)
                        if (target.partyPhone.isNotBlank()) append(" (${target.partyPhone})")
                        append(" · ${target.invoiceNumber}")
                    },
                    onDismiss = { dismissSettle(true) },
                    footer = {
                        MinimalActionRow(
                            primaryLabel = if (willSettle) "Settle Full Due" else "Record Payment",
                            primaryEnabled = enteredAmount > 0 && !mutationState.isLoading,
                            primaryLoading = mutationState.isLoading,
                            onPrimary = {
                                val amount = payAmount.toDoubleOrNull() ?: 0.0
                                if (amount <= 0.0) {
                                    FeedbackEngine.error()
                                } else {
                                    val onComplete: () -> Unit = {
                                        FeedbackEngine.paymentSuccess()
                                        val prev = suspendedInvoice
                                        invoiceSettleTarget = null
                                        suspendedInvoice = null
                                        if (prev != null) {
                                            val newPaid = prev.amountPaid + amount
                                            val newOut = (prev.totalAmount - newPaid).coerceAtLeast(0.0)
                                            val newStatus = when {
                                                newOut <= 0.01 -> "PAID"
                                                newPaid > 0.01 -> "PARTIAL"
                                                else -> "UNPAID"
                                            }
                                            activeInvoice = prev.copy(
                                                amountPaid = newPaid.coerceAtMost(prev.totalAmount),
                                                outstanding = newOut,
                                                paymentStatus = newStatus
                                            )
                                        }
                                        uiScope.launch {
                                            snackbarHostState.showSnackbar(
                                                if (isSales) "Collected ₹${"%,.2f".format(amount)} from ${target.partyName}"
                                                else "Paid ₹${"%,.2f".format(amount)} to ${target.partyName}"
                                            )
                                        }
                                    }
                                    if (isSales) {
                                        val resolvedSaleId = if (target.docId.isBlank()) null else target.docId
                                        pharmacyViewModel.submitCustomerPayment(
                                            customerId = target.partyId,
                                            customerName = target.partyName,
                                            amount = amount,
                                            paymentMethod = payMode,
                                            reference = payRef,
                                            saleId = resolvedSaleId,
                                            customerPhone = target.partyPhone,
                                            onSuccess = onComplete
                                        )
                                    } else {
                                        val resolvedPurchaseId = target.docId.ifBlank {
                                            purchases.firstOrNull { it.invoiceNumber == target.invoiceNumber }?.id.orEmpty()
                                        }.ifBlank { null }
                                        pharmacyViewModel.submitSupplierPayment(
                                            supplierId = target.partyId,
                                            supplierName = target.partyName,
                                            purchaseId = resolvedPurchaseId,
                                            amount = amount,
                                            paymentMethod = payMode,
                                            reference = payRef,
                                            onSuccess = onComplete
                                        )
                                    }
                                }
                            },
                            onSecondary = { dismissSettle(true) }
                        )
                    }
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        PharmacyWellCard(
                            containerColor = if (isSales) ErrorBg else WarningBg,
                            borderColor = (if (isSales) Error else Warning).copy(alpha = 0.35f)
                        ) {
                            Text(
                                text = when {
                                    isSales && target.docId.isNotBlank() && target.accountTotalDue > target.outstanding + 0.01 ->
                                        "Bill Due: ₹${"%,.2f".format(target.outstanding)} (Total Khata: ₹${"%,.2f".format(target.accountTotalDue)})"
                                    isSales -> "Pending Due: ₹${"%,.2f".format(target.outstanding)}"
                                    else -> "Bill Udhar: ₹${"%,.2f".format(target.outstanding)}"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                color = if (isSales) Error else Warning,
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
                                    payAmount = "%.2f".format(Locale.US, target.outstanding)
                                },
                                label = {
                                    Text(
                                        if (isSales && target.docId.isNotBlank() && target.accountTotalDue > target.outstanding + 0.01) {
                                            "Bill ₹${"%,.0f".format(target.outstanding)}"
                                        } else {
                                            "Full ₹${"%,.0f".format(target.outstanding)}"
                                        }
                                    )
                                }
                            )
                            if (isSales && target.docId.isNotBlank() && target.accountTotalDue > target.outstanding + 0.01) {
                                SuggestionChip(
                                    onClick = {
                                        FeedbackEngine.tick()
                                        payAmount = "%.2f".format(Locale.US, target.accountTotalDue)
                                    },
                                    label = { Text("All Dues ₹${"%,.0f".format(target.accountTotalDue)}") }
                                )
                            }
                            if (target.outstanding >= 20.0) {
                                val half = kotlin.math.round((target.outstanding / 2.0) * 100.0) / 100.0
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
                            label = { Text(if (isSales) "Amount Received (₹)" else "Amount Paid (₹)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().testTag("invoice_settle_amount_input")
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val modes = if (isSales) listOf("Cash", "UPI", "Card") else listOf("Bank Transfer", "UPI", "Cash")
                            modes.forEach { mode ->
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
                            label = { Text(if (isSales) "Reference / UPI ID (Optional)" else "Reference / UTR (Optional)") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}
