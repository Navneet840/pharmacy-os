package com.example.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.FirebaseRepository
import com.example.domain.models.AdminPharmacySummary
import com.example.domain.models.AdminStats
import com.example.domain.models.AdminStoreDetail
import com.example.domain.models.ExportFileRecord
import com.example.domain.models.ExportFormatChoice
import com.example.domain.models.MonthlyRevenueBucket
import com.example.domain.models.PaymentProofRequest
import com.example.domain.models.PlanRevenueBreakdown
import android.util.Log
import com.example.domain.models.SubscriptionConfig
import com.example.domain.models.SubscriptionPayment
import com.example.domain.models.SupportChatSendState
import com.example.domain.models.SupportMessage
import com.example.domain.models.SupportThread
import com.example.util.LedgerExportManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class AdminTab(val label: String) {
    OVERVIEW("Overview"),
    STORES("Stores"),
    PROOFS("Proofs"),
    REVENUE("Revenue"),
    SUPPORT("Support")
}

enum class SupportThreadFilter(val label: String) {
    ALL("All"),
    OPEN("Open"),
    RESOLVED("Resolved")
}

enum class AdminFilterTab(val label: String) {
    ALL("All Stores"),
    ACTIVE("Active"),
    TRIAL("30d Trial"),
    FEE_DUE("Fee Due"),
    SUSPENDED("Paused"),
    ARCHIVED("Archived")
}

enum class AdminStoreSort(val label: String) {
    EXPIRING_SOON("Expiring Soon"),
    TOP_SALES("Top Sales"),
    RECENT("Most Recent"),
    NAME("Name A–Z")
}

enum class ProofStatusFilter(val label: String) {
    PENDING("Pending"),
    APPROVED("Approved"),
    REJECTED("Rejected"),
    ALL("All")
}

data class AdminUiState(
    val isLoading: Boolean = false,
    val isActionLoading: Boolean = false,
    val isExporting: Boolean = false,
    val hasLoadedOnce: Boolean = false,
    val lastLoadedAtMs: Long = 0L,
    val selectedTab: AdminTab = AdminTab.OVERVIEW,
    val stats: AdminStats = AdminStats(),
    val pharmacies: List<AdminPharmacySummary> = emptyList(),
    val subscriptionConfig: SubscriptionConfig = SubscriptionConfig(),
    val paymentProofs: List<PaymentProofRequest> = emptyList(),
    val proofCounts: Map<String, Int> = emptyMap(),
    val isLoadingProofs: Boolean = false,
    val hasMoreReviewedProofs: Boolean = false,
    val loadedProofTabs: Set<ProofStatusFilter> = setOf(ProofStatusFilter.PENDING),
    val allSubscriptionPayments: List<SubscriptionPayment> = emptyList(),
    val monthlyRevenueBuckets: List<MonthlyRevenueBucket> = emptyList(),
    val selectedFilter: AdminFilterTab = AdminFilterTab.ALL,
    val storeSort: AdminStoreSort = AdminStoreSort.EXPIRING_SOON,
    val proofStatusFilter: ProofStatusFilter = ProofStatusFilter.PENDING,
    val selectedRevenueMonthKey: String = AdminViewModel.MONTH_KEY_ALL,
    val searchQuery: String = "",
    val storeDetail: AdminStoreDetail? = null,
    val supportThreads: List<SupportThread> = emptyList(),
    val supportFilter: SupportThreadFilter = SupportThreadFilter.ALL,
    val activeSupportTenantId: String? = null,
    val activeSupportMessages: List<SupportMessage> = emptyList(),
    val supportSendState: SupportChatSendState = SupportChatSendState(),
    val lastExportedFiles: List<ExportFileRecord> = emptyList(),
    val errorMessage: String? = null,
    val successMessage: String? = null
) {
    val dueAlertCount: Int
        get() {
            val now = System.currentTimeMillis()
            return pharmacies.count { it.status != "ARCHIVED" && (it.isFeeDue(now) || it.isDueSoon(now)) }
        }

    val pendingProofCount: Int
        get() = proofCounts["PENDING"]?.takeIf { it >= 0 } ?: paymentProofs.count { it.status == "PENDING" }

    val approvedProofCount: Int?
        get() = proofCounts["APPROVED"]?.takeIf { it >= 0 }
            ?: if (loadedProofTabs.contains(ProofStatusFilter.APPROVED) || loadedProofTabs.contains(ProofStatusFilter.ALL)) {
                paymentProofs.count { it.status == "APPROVED" }
            } else null

    val rejectedProofCount: Int?
        get() = proofCounts["REJECTED"]?.takeIf { it >= 0 }
            ?: if (loadedProofTabs.contains(ProofStatusFilter.REJECTED) || loadedProofTabs.contains(ProofStatusFilter.ALL)) {
                paymentProofs.count { it.status == "REJECTED" }
            } else null

    val allProofCount: Int?
        get() = proofCounts["ALL"]?.takeIf { it >= 0 }
            ?: if (loadedProofTabs.contains(ProofStatusFilter.ALL)) {
                paymentProofs.size
            } else null

    val filteredProofs: List<PaymentProofRequest>
        get() {
            val byStatus = when (proofStatusFilter) {
                ProofStatusFilter.PENDING -> paymentProofs.filter { it.status == "PENDING" }
                ProofStatusFilter.APPROVED -> paymentProofs.filter { it.status == "APPROVED" }
                ProofStatusFilter.REJECTED -> paymentProofs.filter { it.status == "REJECTED" }
                ProofStatusFilter.ALL -> paymentProofs
            }
            val q = searchQuery.trim().lowercase()
            if (q.isBlank()) return byStatus
            return byStatus.filter { p ->
                p.storeName.lowercase().contains(q) ||
                    p.submittedByEmail.lowercase().contains(q) ||
                    p.submittedByName.lowercase().contains(q) ||
                    p.utrReference.lowercase().contains(q) ||
                    p.plan.lowercase().contains(q) ||
                    p.status.lowercase().contains(q)
            }
        }

    val filteredPharmacies: List<AdminPharmacySummary>
        get() {
            val now = System.currentTimeMillis()
            val q = searchQuery.trim().lowercase()
            val byTab = when (selectedFilter) {
                AdminFilterTab.ALL -> pharmacies.filter { it.status != "ARCHIVED" }
                AdminFilterTab.ACTIVE -> pharmacies.filter { it.status == "ACTIVE" }
                AdminFilterTab.TRIAL -> pharmacies.filter { it.status != "ARCHIVED" && it.subscriptionStatus == "TRIAL" }
                AdminFilterTab.FEE_DUE -> pharmacies.filter { it.status != "ARCHIVED" && (it.isFeeDue(now) || it.isDueSoon(now)) }
                AdminFilterTab.SUSPENDED -> pharmacies.filter { it.status == "SUSPENDED" }
                AdminFilterTab.ARCHIVED -> pharmacies.filter { it.status == "ARCHIVED" }
            }
            val searched = if (q.isBlank()) {
                byTab
            } else {
                byTab.filter { store ->
                    store.name.lowercase().contains(q) ||
                        store.ownerEmail.lowercase().contains(q) ||
                        store.phone.lowercase().contains(q) ||
                        store.lastActivityType.lowercase().contains(q) ||
                        store.subscriptionPlan.lowercase().contains(q)
                }
            }
            return when (storeSort) {
                AdminStoreSort.EXPIRING_SOON -> searched.sortedWith(
                    compareBy<AdminPharmacySummary> { if (it.isFeeDue(now)) 0 else if (it.isDueSoon(now)) 1 else 2 }
                        .thenBy { it.effectiveExpiryAt }
                )
                AdminStoreSort.TOP_SALES -> searched.sortedByDescending { it.todaySalesTotal }
                AdminStoreSort.RECENT -> searched.sortedByDescending { maxOf(it.lastActivityAt, it.createdAt) }
                AdminStoreSort.NAME -> searched.sortedBy { it.name.lowercase() }
            }
        }

    val selectedPeriodPayments: List<SubscriptionPayment>
        get() {
            if (selectedRevenueMonthKey == AdminViewModel.MONTH_KEY_ALL) return allSubscriptionPayments
            val fmt = SimpleDateFormat("yyyy-MM", Locale.US)
            return allSubscriptionPayments.filter { p ->
                p.timestamp > 0L && fmt.format(Date(p.timestamp)) == selectedRevenueMonthKey
            }
        }

    val filteredSubscriptionPayments: List<SubscriptionPayment>
        get() {
            val base = selectedPeriodPayments
            val q = searchQuery.trim().lowercase()
            if (q.isBlank()) return base
            return base.filter { pay ->
                pay.storeName.lowercase().contains(q) ||
                    pay.reference.lowercase().contains(q) ||
                    pay.paymentMethod.lowercase().contains(q) ||
                    pay.plan.lowercase().contains(q) ||
                    pay.recordedBy.lowercase().contains(q) ||
                    pay.notes.lowercase().contains(q)
            }
        }

    val selectedPeriodRevenue: Double
        get() = selectedPeriodPayments.sumOf { it.amount }

    val selectedPeriodBreakdown: PlanRevenueBreakdown
        get() {
            var mTotal = 0.0
            var mCount = 0
            var yTotal = 0.0
            var yCount = 0
            var oTotal = 0.0
            var oCount = 0
            for (pay in selectedPeriodPayments) {
                when (pay.plan.uppercase(Locale.US)) {
                    "MONTHLY" -> {
                        mTotal += pay.amount
                        mCount++
                    }
                    "YEARLY" -> {
                        yTotal += pay.amount
                        yCount++
                    }
                    else -> {
                        oTotal += pay.amount
                        oCount++
                    }
                }
            }
            return PlanRevenueBreakdown(
                monthlyTotal = mTotal,
                monthlyCount = mCount,
                yearlyTotal = yTotal,
                yearlyCount = yCount,
                otherTotal = oTotal,
                otherCount = oCount
            )
        }

    val selectedRevenueMonthLabel: String
        get() = if (selectedRevenueMonthKey == AdminViewModel.MONTH_KEY_ALL) {
            "All Time"
        } else {
            monthlyRevenueBuckets.find { it.monthKey == selectedRevenueMonthKey }?.label
                ?: selectedRevenueMonthKey
        }

    val topStoresToday: List<AdminPharmacySummary>
        get() = pharmacies
            .filter { it.status == "ACTIVE" && it.todaySalesTotal > 0.0 }
            .sortedByDescending { it.todaySalesTotal }
            .take(3)

    val unreadSupportThreadsCount: Int
        get() = supportThreads.count { it.unreadByAdminCount > 0 }

    val openSupportCount: Int
        get() = supportThreads.count { it.status == "OPEN" }

    val resolvedSupportCount: Int
        get() = supportThreads.count { it.status == "RESOLVED" }

    val filteredSupportThreads: List<SupportThread>
        get() {
            val byStatus = when (supportFilter) {
                SupportThreadFilter.ALL -> supportThreads
                SupportThreadFilter.OPEN -> supportThreads.filter { it.status == "OPEN" }
                SupportThreadFilter.RESOLVED -> supportThreads.filter { it.status == "RESOLVED" }
            }
            val q = searchQuery.trim().lowercase()
            if (q.isBlank()) return byStatus
            return byStatus.filter { thread ->
                thread.storeName.lowercase().contains(q) ||
                    thread.ownerEmail.lowercase().contains(q) ||
                    thread.lastMessageText.lowercase().contains(q)
            }
        }

    val activeSupportThread: SupportThread?
        get() = activeSupportTenantId?.let { tid -> supportThreads.find { it.tenantId == tid } }
}

class AdminViewModel(
    private val repo: FirebaseRepository,
    private val isPlatformAdmin: Boolean
) : ViewModel() {

    companion object {
        const val MONTH_KEY_ALL = "ALL"
        private const val CACHE_FRESH_WINDOW_MS = 45_000L
    }

    private val _uiState = MutableStateFlow(AdminUiState())
    val uiState: StateFlow<AdminUiState> = _uiState.asStateFlow()

    private var supportThreadsJob: Job? = null
    private var activeSupportMessagesJob: Job? = null

    init {
        if (isPlatformAdmin) {
            startListeningSupportThreads()
        }
    }

    private fun startListeningSupportThreads() {
        if (supportThreadsJob?.isActive == true) return
        supportThreadsJob = viewModelScope.launch {
            repo.listenAllSupportThreads(isPlatformAdmin)
                .catch { e ->
                    if (e is CancellationException) throw e
                    Log.w("AdminViewModel", "Support threads listener error: ${e.message}")
                }
                .collect { threads ->
                    _uiState.value = _uiState.value.copy(supportThreads = threads)
                    val openTid = _uiState.value.activeSupportTenantId
                    if (openTid != null) {
                        val openThread = threads.find { it.tenantId == openTid }
                        if (openThread != null && openThread.unreadByAdminCount > 0) {
                            repo.markSupportThreadReadByAdmin(openTid)
                        }
                    }
                }
        }
    }

    fun loadAdminData(forceRefresh: Boolean = false) {
        val current = _uiState.value
        val now = System.currentTimeMillis()
        if (!forceRefresh && current.hasLoadedOnce && (now - current.lastLoadedAtMs) < CACHE_FRESH_WINDOW_MS) {
            return
        }

        _uiState.value = current.copy(isLoading = true, errorMessage = null)
        viewModelScope.launch {
            val (pharmaciesResult, configResult, proofsResult, paymentsResult, countsResult) = coroutineScope {
                val p = async { repo.fetchAdminPharmacies(isPlatformAdmin) }
                val c = async { repo.fetchSubscriptionConfig() }
                val pr = async { repo.fetchPendingPaymentProofs(isPlatformAdmin) }
                val pay = async { repo.fetchAllSubscriptionPayments(isPlatformAdmin) }
                val cnt = async { repo.fetchPaymentProofCounts(isPlatformAdmin) }
                listOf(p.await(), c.await(), pr.await(), pay.await(), cnt.await())
            }

            @Suppress("UNCHECKED_CAST")
            val pRes = pharmaciesResult as Result<List<AdminPharmacySummary>>
            @Suppress("UNCHECKED_CAST")
            val cRes = configResult as Result<SubscriptionConfig>
            @Suppress("UNCHECKED_CAST")
            val prRes = proofsResult as Result<List<PaymentProofRequest>>
            @Suppress("UNCHECKED_CAST")
            val payRes = paymentsResult as Result<List<SubscriptionPayment>>
            @Suppress("UNCHECKED_CAST")
            val cntRes = countsResult as Result<Map<String, Int>>

            if (pRes.isSuccess) {
                val loadedPharmacies = pRes.getOrNull().orEmpty()
                val loadedConfig = cRes.getOrNull() ?: _uiState.value.subscriptionConfig
                val loadedPending = prRes.getOrNull()
                val mergedProofs = if (loadedPending != null) {
                    val existingReviewed = _uiState.value.paymentProofs.filter { it.status != "PENDING" }
                    (loadedPending + existingReviewed)
                        .distinctBy { it.id }
                        .sortedWith(
                            compareBy<PaymentProofRequest> { if (it.status == "PENDING") 0 else 1 }
                                .thenByDescending { it.submittedAt }
                        )
                } else {
                    _uiState.value.paymentProofs
                }
                val loadedPayments = payRes.getOrNull() ?: _uiState.value.allSubscriptionPayments
                val loadedCounts = cntRes.getOrNull() ?: _uiState.value.proofCounts
                val computedStats = repo.computeAdminStats(loadedPharmacies, loadedPayments)
                val buckets = buildSixMonthBuckets(loadedPayments)
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    hasLoadedOnce = true,
                    lastLoadedAtMs = System.currentTimeMillis(),
                    stats = computedStats,
                    pharmacies = loadedPharmacies,
                    subscriptionConfig = loadedConfig,
                    paymentProofs = mergedProofs,
                    proofCounts = loadedCounts,
                    allSubscriptionPayments = loadedPayments,
                    monthlyRevenueBuckets = buckets
                )
            } else {
                val err = pRes.exceptionOrNull()
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    errorMessage = err?.cause?.localizedMessage ?: err?.localizedMessage ?: "Failed to load admin console"
                )
            }
        }
    }

    private fun buildSixMonthBuckets(payments: List<SubscriptionPayment>): List<MonthlyRevenueBucket> {
        val keyFmt = SimpleDateFormat("yyyy-MM", Locale.US)
        val fullLabelFmt = SimpleDateFormat("MMM yyyy", Locale.getDefault())
        val shortLabelFmt = SimpleDateFormat("MMM", Locale.getDefault())

        val cal = Calendar.getInstance()
        cal.set(Calendar.DAY_OF_MONTH, 1)
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        cal.add(Calendar.MONTH, -5)

        val grouped = payments.filter { it.timestamp > 0L }
            .groupBy { keyFmt.format(Date(it.timestamp)) }

        val buckets = mutableListOf<MonthlyRevenueBucket>()
        repeat(6) {
            val d = cal.time
            val key = keyFmt.format(d)
            val list = grouped[key].orEmpty()
            var mAmt = 0.0
            var yAmt = 0.0
            var oAmt = 0.0
            for (pay in list) {
                when (pay.plan.uppercase(Locale.US)) {
                    "MONTHLY" -> mAmt += pay.amount
                    "YEARLY" -> yAmt += pay.amount
                    else -> oAmt += pay.amount
                }
            }
            buckets.add(
                MonthlyRevenueBucket(
                    monthKey = key,
                    label = fullLabelFmt.format(d),
                    shortLabel = shortLabelFmt.format(d),
                    totalAmount = list.sumOf { it.amount },
                    paymentCount = list.size,
                    monthlyPlanAmount = mAmt,
                    yearlyPlanAmount = yAmt,
                    otherPlanAmount = oAmt
                )
            )
            cal.add(Calendar.MONTH, 1)
        }
        return buckets
    }

    fun selectTab(tab: AdminTab) {
        _uiState.value = _uiState.value.copy(selectedTab = tab)
    }

    fun setFilter(tab: AdminFilterTab) {
        _uiState.value = _uiState.value.copy(selectedFilter = tab)
    }

    fun setStoreSort(sort: AdminStoreSort) {
        _uiState.value = _uiState.value.copy(storeSort = sort)
    }

    fun setProofStatusFilter(filter: ProofStatusFilter) {
        _uiState.value = _uiState.value.copy(proofStatusFilter = filter)
        if (filter != ProofStatusFilter.PENDING && !_uiState.value.loadedProofTabs.contains(filter)) {
            loadProofTab(filter, loadMore = false)
        }
    }

    fun loadProofTab(filter: ProofStatusFilter = _uiState.value.proofStatusFilter, loadMore: Boolean = false) {
        if (!isPlatformAdmin || _uiState.value.isLoadingProofs) return
        val statusArg = when (filter) {
            ProofStatusFilter.PENDING -> "PENDING"
            ProofStatusFilter.APPROVED -> "APPROVED"
            ProofStatusFilter.REJECTED -> "REJECTED"
            ProofStatusFilter.ALL -> "ALL"
        }
        val beforeMs = if (loadMore) {
            val pool = when (filter) {
                ProofStatusFilter.PENDING -> _uiState.value.paymentProofs.filter { it.status == "PENDING" }
                ProofStatusFilter.APPROVED -> _uiState.value.paymentProofs.filter { it.status == "APPROVED" }
                ProofStatusFilter.REJECTED -> _uiState.value.paymentProofs.filter { it.status == "REJECTED" }
                ProofStatusFilter.ALL -> _uiState.value.paymentProofs
            }
            pool.minOfOrNull { it.submittedAt }?.takeIf { it > 0L }
        } else null

        _uiState.value = _uiState.value.copy(isLoadingProofs = true, errorMessage = null)
        viewModelScope.launch {
            val res = repo.fetchReviewedPaymentProofs(
                isAdmin = isPlatformAdmin,
                status = statusArg,
                beforeSubmittedAtMs = beforeMs,
                limitCount = 30L
            )
            res.onSuccess { fetched ->
                val merged = (_uiState.value.paymentProofs + fetched)
                    .distinctBy { it.id }
                    .sortedWith(
                        compareBy<PaymentProofRequest> { if (it.status == "PENDING") 0 else 1 }
                            .thenByDescending { it.submittedAt }
                    )
                _uiState.value = _uiState.value.copy(
                    isLoadingProofs = false,
                    paymentProofs = merged,
                    loadedProofTabs = _uiState.value.loadedProofTabs + filter,
                    hasMoreReviewedProofs = fetched.size >= 30
                )
            }.onFailure { e ->
                _uiState.value = _uiState.value.copy(
                    isLoadingProofs = false,
                    errorMessage = e.cause?.localizedMessage ?: e.localizedMessage ?: "Failed to load payment proofs"
                )
            }
        }
    }

    fun deleteProofScreenshot(proofId: String) {
        _uiState.value = _uiState.value.copy(isActionLoading = true, errorMessage = null, successMessage = null)
        viewModelScope.launch {
            val res = repo.clearPaymentProofScreenshot(proofId)
            res.onSuccess {
                val updated = _uiState.value.paymentProofs.map { item ->
                    if (item.id == proofId) item.copy(screenshotBase64 = "") else item
                }
                _uiState.value = _uiState.value.copy(
                    isActionLoading = false,
                    paymentProofs = updated,
                    successMessage = "Payment screenshot permanently deleted"
                )
            }.onFailure { e ->
                _uiState.value = _uiState.value.copy(
                    isActionLoading = false,
                    errorMessage = e.cause?.localizedMessage ?: e.localizedMessage ?: "Failed to delete screenshot"
                )
            }
        }
    }

    fun clearAllReviewedScreenshots() {
        _uiState.value = _uiState.value.copy(isActionLoading = true, errorMessage = null, successMessage = null)
        viewModelScope.launch {
            val res = repo.clearAllReviewedPaymentProofScreenshots(isPlatformAdmin)
            res.onSuccess { count ->
                val updated = _uiState.value.paymentProofs.map { item ->
                    if (item.status != "PENDING") item.copy(screenshotBase64 = "") else item
                }
                _uiState.value = _uiState.value.copy(
                    isActionLoading = false,
                    paymentProofs = updated,
                    successMessage = if (count > 0) "Deleted $count reviewed payment screenshot(s)" else "No reviewed screenshots left to delete"
                )
            }.onFailure { e ->
                _uiState.value = _uiState.value.copy(
                    isActionLoading = false,
                    errorMessage = e.cause?.localizedMessage ?: e.localizedMessage ?: "Failed to clear reviewed screenshots"
                )
            }
        }
    }

    fun setRevenueMonthFilter(monthKey: String) {
        _uiState.value = _uiState.value.copy(selectedRevenueMonthKey = monthKey)
    }

    fun setSearchQuery(query: String) {
        _uiState.value = _uiState.value.copy(searchQuery = query)
    }

    fun saveSubscriptionConfig(config: SubscriptionConfig, onSuccess: () -> Unit = {}) {
        _uiState.value = _uiState.value.copy(isActionLoading = true, errorMessage = null, successMessage = null)
        viewModelScope.launch {
            val result = repo.saveSubscriptionConfig(config)
            result.onSuccess { saved ->
                _uiState.value = _uiState.value.copy(
                    isActionLoading = false,
                    subscriptionConfig = saved,
                    successMessage = "Saved Monthly ₹${"%.0f".format(saved.monthlyFee)} / Yearly ₹${"%.0f".format(saved.yearlyFee)} & QR settings"
                )
                onSuccess()
            }.onFailure { e ->
                _uiState.value = _uiState.value.copy(
                    isActionLoading = false,
                    errorMessage = e.cause?.localizedMessage ?: e.localizedMessage ?: "Failed to save billing settings"
                )
            }
        }
    }

    fun approvePaymentProof(
        proof: PaymentProofRequest,
        adminNote: String = "",
        overridePeriodDays: Int? = null
    ) {
        val effectiveDays = (overridePeriodDays ?: proof.periodDays).coerceIn(0, 3650)
        _uiState.value = _uiState.value.copy(isActionLoading = true, errorMessage = null, successMessage = null)
        viewModelScope.launch {
            val result = repo.approvePaymentProofAndExtend(proof.id, adminNote, effectiveDays)
            result.onSuccess { newExpiresAt ->
                val now = System.currentTimeMillis()
                val updatedProofs = _uiState.value.paymentProofs.map { item ->
                    if (item.id == proof.id) {
                        item.copy(status = "APPROVED", adminNote = adminNote, reviewedAt = now)
                    } else item
                }.sortedWith(
                    compareBy<PaymentProofRequest> { if (it.status == "PENDING") 0 else 1 }
                        .thenByDescending { it.submittedAt }
                )
                val updatedPharmacies = _uiState.value.pharmacies.map { store ->
                    if (store.tenantId == proof.tenantId) {
                        store.copy(
                            subscriptionStatus = "PAID",
                            subscriptionPlan = proof.plan,
                            subscriptionFee = proof.amount,
                            subscriptionExpiresAt = newExpiresAt,
                            lastPaymentAt = now,
                            lastActivityType = "SUBSCRIPTION",
                            lastActivityDetails = "Approved ${proof.plan} QR payment ₹${"%.0f".format(proof.amount)}",
                            lastActivityAt = now
                        )
                    } else store
                }
                val syntheticPayment = SubscriptionPayment(
                    id = "approved_${proof.id}",
                    ownerUid = proof.ownerUid,
                    tenantId = proof.tenantId,
                    storeName = proof.storeName,
                    plan = proof.plan,
                    amount = proof.amount,
                    paymentMethod = "UPI QR",
                    reference = proof.utrReference.ifBlank { "PROOF-${proof.id.takeLast(6)}" },
                    periodDays = effectiveDays,
                    newExpiresAt = newExpiresAt,
                    recordedBy = proof.reviewedBy.ifBlank { "Platform Admin" },
                    notes = adminNote.ifBlank { "Approved payment proof (${proof.plan})" },
                    timestamp = now
                )
                val updatedPayments = listOf(syntheticPayment) + _uiState.value.allSubscriptionPayments
                val nextCounts = _uiState.value.proofCounts.toMutableMap().apply {
                    if (containsKey("PENDING")) put("PENDING", ((get("PENDING") ?: 1) - 1).coerceAtLeast(0))
                    if (containsKey("APPROVED")) put("APPROVED", (get("APPROVED") ?: 0) + 1)
                }
                _uiState.value = _uiState.value.copy(
                    isActionLoading = false,
                    paymentProofs = updatedProofs,
                    proofCounts = nextCounts,
                    pharmacies = updatedPharmacies,
                    allSubscriptionPayments = updatedPayments,
                    monthlyRevenueBuckets = buildSixMonthBuckets(updatedPayments),
                    stats = repo.computeAdminStats(updatedPharmacies, updatedPayments),
                    successMessage = "Approved ${proof.storeName} (${proof.plan}) and extended by $effectiveDays days"
                )
                if (_uiState.value.storeDetail?.tenantId == proof.tenantId) {
                    loadStoreDetail(proof.tenantId)
                }
            }.onFailure { e ->
                _uiState.value = _uiState.value.copy(
                    isActionLoading = false,
                    errorMessage = e.cause?.localizedMessage ?: e.localizedMessage ?: "Failed to approve payment proof"
                )
            }
        }
    }

    fun rejectPaymentProof(proof: PaymentProofRequest, reason: String) {
        _uiState.value = _uiState.value.copy(isActionLoading = true, errorMessage = null, successMessage = null)
        viewModelScope.launch {
            val result = repo.rejectPaymentProof(proof.id, reason)
            result.onSuccess {
                val now = System.currentTimeMillis()
                val updatedProofs = _uiState.value.paymentProofs.map { item ->
                    if (item.id == proof.id) {
                        item.copy(
                            status = "REJECTED",
                            adminNote = reason.ifBlank { "Screenshot could not be verified." },
                            reviewedAt = now
                        )
                    } else item
                }.sortedWith(
                    compareBy<PaymentProofRequest> { if (it.status == "PENDING") 0 else 1 }
                        .thenByDescending { it.submittedAt }
                )
                val nextCounts = _uiState.value.proofCounts.toMutableMap().apply {
                    if (containsKey("PENDING")) put("PENDING", ((get("PENDING") ?: 1) - 1).coerceAtLeast(0))
                    if (containsKey("REJECTED")) put("REJECTED", (get("REJECTED") ?: 0) + 1)
                }
                _uiState.value = _uiState.value.copy(
                    isActionLoading = false,
                    paymentProofs = updatedProofs,
                    proofCounts = nextCounts,
                    successMessage = "Marked ${proof.storeName}'s proof as rejected"
                )
            }.onFailure { e ->
                _uiState.value = _uiState.value.copy(
                    isActionLoading = false,
                    errorMessage = e.cause?.localizedMessage ?: e.localizedMessage ?: "Failed to reject proof"
                )
            }
        }
    }

    fun loadStoreDetail(tenantId: String) {
        _uiState.value = _uiState.value.copy(
            storeDetail = AdminStoreDetail(tenantId = tenantId, isLoading = true)
        )
        viewModelScope.launch {
            val result = repo.fetchStoreDetail(tenantId, isPlatformAdmin)
            result.onSuccess { detail ->
                _uiState.value = _uiState.value.copy(storeDetail = detail)
            }.onFailure { e ->
                _uiState.value = _uiState.value.copy(
                    storeDetail = AdminStoreDetail(
                        tenantId = tenantId,
                        isLoading = false,
                        errorMessage = e.cause?.localizedMessage ?: e.localizedMessage ?: "Failed to load store details"
                    )
                )
            }
        }
    }

    fun clearStoreDetail() {
        _uiState.value = _uiState.value.copy(storeDetail = null)
    }

    fun recordSubscriptionPayment(
        tenantId: String,
        plan: String,
        amount: Double,
        paymentMethod: String,
        reference: String,
        periodDays: Int,
        notes: String
    ) {
        _uiState.value = _uiState.value.copy(isActionLoading = true, errorMessage = null, successMessage = null)
        viewModelScope.launch {
            val result = repo.recordSubscriptionPayment(
                tenantId = tenantId,
                plan = plan,
                amount = amount,
                paymentMethod = paymentMethod,
                reference = reference,
                periodDays = periodDays,
                notes = notes
            )
            result.onSuccess { payment ->
                val updatedList = _uiState.value.pharmacies.map { store ->
                    if (store.tenantId == tenantId) {
                        store.copy(
                            subscriptionStatus = "PAID",
                            subscriptionPlan = payment.plan,
                            subscriptionFee = payment.amount,
                            subscriptionExpiresAt = payment.newExpiresAt,
                            lastPaymentAt = payment.timestamp,
                            lastActivityType = "SUBSCRIPTION",
                            lastActivityDetails = "Recorded ${payment.plan} fee ₹${"%,.0f".format(payment.amount)}",
                            lastActivityAt = payment.timestamp
                        )
                    } else store
                }
                val updatedPayments = listOf(payment) + _uiState.value.allSubscriptionPayments
                _uiState.value = _uiState.value.copy(
                    isActionLoading = false,
                    pharmacies = updatedList,
                    allSubscriptionPayments = updatedPayments,
                    monthlyRevenueBuckets = buildSixMonthBuckets(updatedPayments),
                    stats = repo.computeAdminStats(updatedList, updatedPayments),
                    successMessage = "Recorded ₹${"%,.0f".format(payment.amount)} subscription for ${payment.storeName}"
                )
                if (_uiState.value.storeDetail?.tenantId == tenantId) {
                    loadStoreDetail(tenantId)
                }
            }.onFailure { e ->
                _uiState.value = _uiState.value.copy(
                    isActionLoading = false,
                    errorMessage = e.cause?.localizedMessage ?: e.localizedMessage ?: "Failed to record subscription payment"
                )
            }
        }
    }

    fun extendTrial(
        tenantId: String,
        extraDays: Int = FirebaseRepository.TRIAL_DAYS,
        resetFromToday: Boolean = false
    ) {
        val cleanDays = extraDays.coerceIn(0, 3650)
        _uiState.value = _uiState.value.copy(isActionLoading = true, errorMessage = null, successMessage = null)
        viewModelScope.launch {
            val result = repo.extendStoreTrial(tenantId, cleanDays, resetFromToday)
            result.onSuccess { newTrialEnd ->
                val now = System.currentTimeMillis()
                val newSubStatus = if (newTrialEnd <= now) "EXPIRED" else "TRIAL"
                val detailText = when {
                    cleanDays == 0 -> "Set store trial limit to 0 days (expired)"
                    resetFromToday -> "Set trial limit to $cleanDays days from today"
                    else -> "Extended free trial by $cleanDays days"
                }
                val updatedList = _uiState.value.pharmacies.map { store ->
                    if (store.tenantId == tenantId) {
                        store.copy(
                            subscriptionStatus = newSubStatus,
                            subscriptionPlan = "TRIAL",
                            trialEndsAt = newTrialEnd,
                            subscriptionExpiresAt = newTrialEnd,
                            lastActivityType = "SUBSCRIPTION",
                            lastActivityDetails = detailText,
                            lastActivityAt = now
                        )
                    } else store
                }
                _uiState.value = _uiState.value.copy(
                    isActionLoading = false,
                    pharmacies = updatedList,
                    stats = repo.computeAdminStats(updatedList, _uiState.value.allSubscriptionPayments),
                    successMessage = detailText
                )
                if (_uiState.value.storeDetail?.tenantId == tenantId) {
                    loadStoreDetail(tenantId)
                }
            }.onFailure { e ->
                _uiState.value = _uiState.value.copy(
                    isActionLoading = false,
                    errorMessage = e.cause?.localizedMessage ?: e.localizedMessage ?: "Failed to update trial days"
                )
            }
        }
    }

    fun suspendPharmacy(tenantId: String) = updateAccountStatus(
        tenantId = tenantId,
        action = { repo.suspendTenant(tenantId) },
        newStatus = "SUSPENDED",
        activityDetail = "Store paused by Platform Admin",
        successMsg = "Store account paused",
        failMsg = "Failed to pause store"
    )

    fun reactivatePharmacy(tenantId: String) = updateAccountStatus(
        tenantId = tenantId,
        action = { repo.reactivateTenant(tenantId) },
        newStatus = "ACTIVE",
        activityDetail = "Store reactivated by Platform Admin",
        successMsg = "Store account activated",
        failMsg = "Failed to activate store"
    )

    fun archivePharmacy(tenantId: String) = updateAccountStatus(
        tenantId = tenantId,
        action = { repo.archiveTenant(tenantId) },
        newStatus = "ARCHIVED",
        activityDetail = "Store removed to Archived list by Platform Admin",
        successMsg = "Store moved to Archived list",
        failMsg = "Failed to archive store",
        isArchive = true
    )

    fun restorePharmacy(tenantId: String) = updateAccountStatus(
        tenantId = tenantId,
        action = { repo.restoreTenant(tenantId) },
        newStatus = "ACTIVE",
        activityDetail = "Store restored from Archive by Platform Admin",
        successMsg = "Store restored to Active list",
        failMsg = "Failed to restore store",
        isRestore = true
    )

    private fun updateAccountStatus(
        tenantId: String,
        action: suspend () -> Result<Unit>,
        newStatus: String,
        activityDetail: String,
        successMsg: String,
        failMsg: String,
        isArchive: Boolean = false,
        isRestore: Boolean = false
    ) {
        _uiState.value = _uiState.value.copy(isActionLoading = true, errorMessage = null, successMessage = null)
        viewModelScope.launch {
            val result = action()
            result.onSuccess {
                val now = System.currentTimeMillis()
                val updatedList = _uiState.value.pharmacies.map { store ->
                    if (store.tenantId == tenantId) {
                        store.copy(
                            status = newStatus,
                            archivedAt = when {
                                isArchive -> now
                                isRestore -> 0L
                                else -> store.archivedAt
                            },
                            lastActivityType = "SUBSCRIPTION",
                            lastActivityDetails = activityDetail,
                            lastActivityAt = now
                        )
                    } else store
                }
                _uiState.value = _uiState.value.copy(
                    isActionLoading = false,
                    pharmacies = updatedList,
                    stats = repo.computeAdminStats(updatedList, _uiState.value.allSubscriptionPayments),
                    successMessage = successMsg
                )
                if (_uiState.value.storeDetail?.tenantId == tenantId) {
                    loadStoreDetail(tenantId)
                }
            }.onFailure { e ->
                _uiState.value = _uiState.value.copy(
                    isActionLoading = false,
                    errorMessage = e.cause?.localizedMessage ?: e.localizedMessage ?: failMsg
                )
            }
        }
    }

    fun exportAdminReport(
        context: Context,
        scopeFilter: AdminFilterTab,
        formatChoice: ExportFormatChoice
    ) {
        _uiState.value = _uiState.value.copy(isExporting = true, errorMessage = null, successMessage = null)
        val all = _uiState.value.pharmacies
        val now = System.currentTimeMillis()
        val subset = when (scopeFilter) {
            AdminFilterTab.ALL -> all.filter { it.status != "ARCHIVED" }
            AdminFilterTab.ACTIVE -> all.filter { it.status == "ACTIVE" }
            AdminFilterTab.TRIAL -> all.filter { it.status != "ARCHIVED" && it.subscriptionStatus == "TRIAL" }
            AdminFilterTab.FEE_DUE -> all.filter { it.status != "ARCHIVED" && (it.isFeeDue(now) || it.isDueSoon(now)) }
            AdminFilterTab.SUSPENDED -> all.filter { it.status == "SUSPENDED" }
            AdminFilterTab.ARCHIVED -> all.filter { it.status == "ARCHIVED" }
        }
        viewModelScope.launch {
            val result = LedgerExportManager.exportAdminSummaryReport(
                context = context,
                pharmacies = subset,
                stats = repo.computeAdminStats(all, _uiState.value.allSubscriptionPayments),
                filterLabel = scopeFilter.label,
                formatChoice = formatChoice
            )
            result.onSuccess { files ->
                val labels = files.joinToString(" & ") { it.format.extension.uppercase() }
                _uiState.value = _uiState.value.copy(
                    isExporting = false,
                    lastExportedFiles = files,
                    successMessage = "Exported $labels report (${subset.size} stores) to Downloads/PharmacyOS"
                )
            }.onFailure { e ->
                _uiState.value = _uiState.value.copy(
                    isExporting = false,
                    errorMessage = e.localizedMessage ?: "Export failed"
                )
            }
        }
    }

    fun exportAdminRevenueReport(
        context: Context,
        formatChoice: ExportFormatChoice
    ) {
        val state = _uiState.value
        val payments = state.selectedPeriodPayments
        val periodLabel = state.selectedRevenueMonthLabel
        val totalRev = state.selectedPeriodRevenue
        val breakdown = state.selectedPeriodBreakdown

        _uiState.value = state.copy(isExporting = true, errorMessage = null, successMessage = null)
        viewModelScope.launch {
            val result = LedgerExportManager.exportAdminRevenueReport(
                context = context,
                payments = payments,
                periodLabel = periodLabel,
                totalRevenue = totalRev,
                breakdown = breakdown,
                formatChoice = formatChoice
            )
            result.onSuccess { files ->
                val labels = files.joinToString(" & ") { it.format.extension.uppercase() }
                _uiState.value = _uiState.value.copy(
                    isExporting = false,
                    lastExportedFiles = files,
                    successMessage = "Exported $labels revenue report ($periodLabel · ${payments.size} payments)"
                )
            }.onFailure { e ->
                _uiState.value = _uiState.value.copy(
                    isExporting = false,
                    errorMessage = e.localizedMessage ?: "Revenue export failed"
                )
            }
        }
    }

    fun setSupportFilter(filter: SupportThreadFilter) {
        _uiState.value = _uiState.value.copy(supportFilter = filter)
    }

    fun openSupportChat(tenantId: String) {
        if (!isPlatformAdmin || tenantId.isBlank()) return
        if (_uiState.value.activeSupportTenantId == tenantId && activeSupportMessagesJob?.isActive == true) {
            viewModelScope.launch { repo.markSupportThreadReadByAdmin(tenantId) }
            return
        }
        activeSupportMessagesJob?.cancel()
        _uiState.value = _uiState.value.copy(
            activeSupportTenantId = tenantId,
            activeSupportMessages = emptyList(),
            supportSendState = SupportChatSendState()
        )
        activeSupportMessagesJob = viewModelScope.launch {
            repo.listenAdminSupportMessages(tenantId, isPlatformAdmin)
                .catch { e ->
                    if (e is CancellationException) throw e
                    Log.w("AdminViewModel", "Admin chat messages listener error: ${e.message}")
                }
                .collect { msgs ->
                    _uiState.value = _uiState.value.copy(activeSupportMessages = msgs)
                }
        }
        viewModelScope.launch {
            repo.markSupportThreadReadByAdmin(tenantId)
        }
    }

    fun closeSupportChat() {
        activeSupportMessagesJob?.cancel()
        activeSupportMessagesJob = null
        _uiState.value = _uiState.value.copy(
            activeSupportTenantId = null,
            activeSupportMessages = emptyList(),
            supportSendState = SupportChatSendState()
        )
    }

    fun sendAdminSupportReply(
        tenantId: String,
        text: String,
        imageBase64: String,
        onSuccess: () -> Unit = {}
    ) {
        if (_uiState.value.supportSendState.isSending) return
        _uiState.value = _uiState.value.copy(
            supportSendState = SupportChatSendState(isSending = true)
        )
        viewModelScope.launch {
            val result = repo.sendAdminSupportMessage(
                tenantId = tenantId,
                text = text,
                imageBase64 = imageBase64
            )
            result.onSuccess {
                _uiState.value = _uiState.value.copy(
                    supportSendState = SupportChatSendState(isSending = false)
                )
                onSuccess()
            }.onFailure { e ->
                _uiState.value = _uiState.value.copy(
                    supportSendState = SupportChatSendState(
                        isSending = false,
                        errorMessage = e.cause?.localizedMessage ?: e.localizedMessage ?: "Failed to send reply"
                    )
                )
            }
        }
    }

    fun toggleSupportThreadStatus(tenantId: String, newStatus: String) {
        viewModelScope.launch {
            val result = repo.updateSupportThreadStatus(tenantId, newStatus)
            result.onFailure { e ->
                _uiState.value = _uiState.value.copy(
                    errorMessage = e.cause?.localizedMessage ?: e.localizedMessage ?: "Failed to update ticket status"
                )
            }
        }
    }

    fun clearSupportError() {
        _uiState.value = _uiState.value.copy(
            supportSendState = _uiState.value.supportSendState.copy(errorMessage = null)
        )
    }

    fun deleteSupportMessagePhoto(tenantId: String, messageId: String) {
        viewModelScope.launch {
            val res = repo.clearSupportMessagePhoto(tenantId, messageId)
            res.onSuccess {
                val updatedMsgs = _uiState.value.activeSupportMessages.map { msg ->
                    if (msg.id == messageId) {
                        msg.copy(
                            imageBase64 = "",
                            text = msg.text.ifBlank { "[Photo deleted by admin]" }
                        )
                    } else msg
                }
                _uiState.value = _uiState.value.copy(
                    activeSupportMessages = updatedMsgs,
                    successMessage = "Support photo permanently deleted"
                )
            }.onFailure { e ->
                _uiState.value = _uiState.value.copy(
                    errorMessage = e.cause?.localizedMessage ?: e.localizedMessage ?: "Failed to delete support photo"
                )
            }
        }
    }

    fun clearSupportThreadPhotos(tenantId: String) {
        viewModelScope.launch {
            val res = repo.clearSupportThreadPhotos(tenantId)
            res.onSuccess { count ->
                val updatedMsgs = _uiState.value.activeSupportMessages.map { msg ->
                    if (msg.imageBase64.isNotBlank()) {
                        msg.copy(
                            imageBase64 = "",
                            text = msg.text.ifBlank { "[Photo deleted by admin]" }
                        )
                    } else msg
                }
                _uiState.value = _uiState.value.copy(
                    activeSupportMessages = updatedMsgs,
                    successMessage = if (count > 0) "Deleted $count photo(s) from this chat" else "No photos left in this chat"
                )
            }.onFailure { e ->
                _uiState.value = _uiState.value.copy(
                    errorMessage = e.cause?.localizedMessage ?: e.localizedMessage ?: "Failed to clear chat photos"
                )
            }
        }
    }

    fun clearExportResults() {
        _uiState.value = _uiState.value.copy(lastExportedFiles = emptyList())
    }

    fun clearMessages() {
        _uiState.value = _uiState.value.copy(errorMessage = null, successMessage = null)
    }
}
