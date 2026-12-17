package com.example.viewmodel

import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.FirebaseRepository
import com.example.data.OperationType
import com.example.data.handleFirestoreError
import com.example.data.toMembershipSafe
import com.example.data.toPaymentProofSafe
import com.example.data.toSubscriptionConfigSafe
import com.example.data.toTenantSafe
import com.example.domain.models.Membership
import com.example.domain.models.PaymentProofRequest
import com.example.domain.models.SubscriptionConfig
import com.example.domain.models.SupportChatSendState
import com.example.domain.models.SupportMessage
import com.example.domain.models.SupportThread
import com.example.domain.models.Tenant
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

sealed class AuthState {
    object Loading : AuthState()
    object Unauthenticated : AuthState()
    data class NoMembership(val user: FirebaseUser, val isPlatformAdmin: Boolean = false) : AuthState()
    data class Authenticated(
        val user: FirebaseUser,
        val tenant: Tenant,
        val membership: Membership,
        val isPlatformAdmin: Boolean = false
    ) : AuthState()
    data class SubscriptionExpired(
        val user: FirebaseUser,
        val tenant: Tenant,
        val membership: Membership,
        val isPlatformAdmin: Boolean = false
    ) : AuthState()
    object Revoked : AuthState()
    data class Suspended(val tenantName: String, val isArchived: Boolean = false) : AuthState()
    data class PlatformAdminOnly(val user: FirebaseUser) : AuthState()
    data class Error(val message: String) : AuthState()
}

data class AuthUiState(
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val successMessage: String? = null
)

data class ProofSubmissionState(
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null,
    val successMessage: String? = null
)

class AuthViewModel(
    private val db: FirebaseFirestore,
    private val repo: FirebaseRepository,
    private val auth: FirebaseAuth = Firebase.auth
) : ViewModel() {

    private val _authState = MutableStateFlow<AuthState>(AuthState.Loading)
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    private val _uiState = MutableStateFlow(AuthUiState())
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    private val _subscriptionConfig = MutableStateFlow(SubscriptionConfig())
    val subscriptionConfig: StateFlow<SubscriptionConfig> = _subscriptionConfig.asStateFlow()

    private val _tenantPaymentProofs = MutableStateFlow<List<PaymentProofRequest>>(emptyList())
    val tenantPaymentProofs: StateFlow<List<PaymentProofRequest>> = _tenantPaymentProofs.asStateFlow()

    private val _proofSubmissionState = MutableStateFlow(ProofSubmissionState())
    val proofSubmissionState: StateFlow<ProofSubmissionState> = _proofSubmissionState.asStateFlow()

    private val _storeSupportThread = MutableStateFlow<SupportThread?>(null)
    val storeSupportThread: StateFlow<SupportThread?> = _storeSupportThread.asStateFlow()

    private val _storeSupportMessages = MutableStateFlow<List<SupportMessage>>(emptyList())
    val storeSupportMessages: StateFlow<List<SupportMessage>> = _storeSupportMessages.asStateFlow()

    private val _supportSendState = MutableStateFlow(SupportChatSendState())
    val supportSendState: StateFlow<SupportChatSendState> = _supportSendState.asStateFlow()

    private var membershipListener: ListenerRegistration? = null
    private var tenantListener: ListenerRegistration? = null
    private var subscriptionConfigListener: ListenerRegistration? = null
    private var tenantProofsListener: ListenerRegistration? = null
    private var supportThreadJob: Job? = null
    private var supportMessagesJob: Job? = null
    private var supportListeningTenantId: String? = null
    private var activeUserId: String? = null

    private val authStateListener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        val user = firebaseAuth.currentUser
        Log.d("AUTH_DEBUG", "firebase_auth_state_changed user_uid=${user?.uid}")
        if (user == null) {
            cleanupListeners()
            _authState.value = AuthState.Unauthenticated
            _uiState.value = AuthUiState(isLoading = false)
            _subscriptionConfig.value = SubscriptionConfig()
            _tenantPaymentProofs.value = emptyList()
            _proofSubmissionState.value = ProofSubmissionState()
            _storeSupportThread.value = null
            _storeSupportMessages.value = emptyList()
            _supportSendState.value = SupportChatSendState()
        } else {
            viewModelScope.launch {
                repo.upsertUserProfile(
                    uid = user.uid,
                    name = user.displayName ?: "",
                    email = user.email ?: ""
                )
            }
            attachUserSession(user)
        }
    }

    init {
        auth.addAuthStateListener(authStateListener)
    }

    private fun cleanupListeners() {
        membershipListener?.remove()
        membershipListener = null
        tenantListener?.remove()
        tenantListener = null
        subscriptionConfigListener?.remove()
        subscriptionConfigListener = null
        tenantProofsListener?.remove()
        tenantProofsListener = null
        supportThreadJob?.cancel()
        supportThreadJob = null
        supportMessagesJob?.cancel()
        supportMessagesJob = null
        supportListeningTenantId = null
        activeUserId = null
    }

    private fun attachSubscriptionConfigListener() {
        if (subscriptionConfigListener != null) return
        val configRef = db.collection("platform_config").document("subscription")
        subscriptionConfigListener = configRef.addSnapshotListener { snap, error ->
            if (error != null) {
                Log.w("AuthViewModel", "SubscriptionConfig listener warning: ${error.message}")
                return@addSnapshotListener
            }
            if (snap != null) {
                _subscriptionConfig.value = runCatching { snap.toSubscriptionConfigSafe() }
                    .getOrDefault(SubscriptionConfig())
            }
        }
    }

    private fun attachTenantProofsListener(uid: String, tenantId: String) {
        tenantProofsListener?.remove()
        if (tenantId.isBlank()) {
            _tenantPaymentProofs.value = emptyList()
            return
        }
        tenantProofsListener = db.collection("payment_proofs")
            .whereEqualTo("ownerUid", uid)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    if (auth.currentUser?.uid == uid) {
                        Log.w("AuthViewModel", "Tenant proofs listener error: ${error.message}")
                    }
                    return@addSnapshotListener
                }
                val list = snap?.documents
                    ?.mapNotNull { runCatching { it.toPaymentProofSafe() }.getOrNull() }
                    ?.filter { it.tenantId == tenantId }
                    ?.sortedByDescending { it.submittedAt }
                    .orEmpty()
                _tenantPaymentProofs.value = list
            }
    }

    fun attachUserSession(user: FirebaseUser) {
        if (activeUserId == user.uid && membershipListener != null) return
        cleanupListeners()
        activeUserId = user.uid
        _authState.value = AuthState.Loading
        attachSubscriptionConfigListener()

        val memRef = db.collection("memberships").document(user.uid)
        membershipListener = memRef.addSnapshotListener { memSnap, error ->
            if (error != null) {
                if (auth.currentUser?.uid == user.uid) {
                    handleFirestoreError(error, OperationType.GET, memRef.path)
                    _authState.value = AuthState.Error(
                        "Failed to load workspace membership: ${error.localizedMessage ?: error.message ?: "Network error"}"
                    )
                    _uiState.value = AuthUiState(isLoading = false)
                }
                return@addSnapshotListener
            }

            try {
                if (memSnap == null || !memSnap.exists()) {
                    setNoMembershipState(user)
                    return@addSnapshotListener
                }

                val membership = memSnap.toMembershipSafe()
                if (membership.status == "REVOKED" || membership.status == "INACTIVE") {
                    _authState.value = AuthState.Revoked
                    _uiState.value = AuthUiState(isLoading = false)
                    return@addSnapshotListener
                }

                val tenantId = membership.tenantId
                if (tenantId.isBlank()) {
                    setNoMembershipState(user)
                    return@addSnapshotListener
                }

                attachTenantProofsListener(user.uid, tenantId)
                attachTenantSupportListeners(tenantId)
                tenantListener?.remove()
                val tenantRef = db.collection("tenants").document(tenantId)
                tenantListener = tenantRef.addSnapshotListener { tenantSnap, tErr ->
                    if (tErr != null) {
                        if (auth.currentUser?.uid == user.uid) {
                            handleFirestoreError(tErr, OperationType.GET, tenantRef.path)
                            _authState.value = AuthState.Error(
                                "Failed to load pharmacy workspace: ${tErr.localizedMessage ?: tErr.message ?: "Network error"}"
                            )
                            _uiState.value = AuthUiState(isLoading = false)
                        }
                        return@addSnapshotListener
                    }

                    try {
                        if (tenantSnap == null || !tenantSnap.exists()) {
                            setNoMembershipState(user)
                            return@addSnapshotListener
                        }

                        val tenant = tenantSnap.toTenantSafe()
                        applyTenantToAuthState(user, tenant, membership)
                    } catch (e: Exception) {
                        _authState.value = AuthState.Error("Data processing error: ${e.localizedMessage ?: e.message}")
                        _uiState.value = AuthUiState(isLoading = false)
                    }
                }
            } catch (e: Exception) {
                _authState.value = AuthState.Error("Membership processing error: ${e.localizedMessage ?: e.message}")
                _uiState.value = AuthUiState(isLoading = false)
            }
        }
    }

    private fun applyTenantToAuthState(user: FirebaseUser, tenant: Tenant, membership: Membership) {
        if (tenant.status == "SUSPENDED" || tenant.status == "ARCHIVED") {
            _authState.value = AuthState.Suspended(
                tenantName = tenant.name.ifEmpty { "This pharmacy" },
                isArchived = tenant.status == "ARCHIVED"
            )
            _uiState.value = AuthUiState(isLoading = false)
            return
        }

        repo.currentTenantId = tenant.tenantId
        val wasAdmin = when (val prev = _authState.value) {
            is AuthState.Authenticated -> prev.isPlatformAdmin
            is AuthState.SubscriptionExpired -> prev.isPlatformAdmin
            else -> false
        }

        val nowMs = System.currentTimeMillis()
        if (tenant.isSubscriptionExpired(nowMs)) {
            _authState.value = AuthState.SubscriptionExpired(
                user = user,
                tenant = tenant,
                membership = membership,
                isPlatformAdmin = wasAdmin
            )
        } else {
            _authState.value = AuthState.Authenticated(
                user = user,
                tenant = tenant,
                membership = membership,
                isPlatformAdmin = wasAdmin
            )
        }
        _uiState.value = AuthUiState(isLoading = false)

        if (!wasAdmin) {
            checkPlatformAdminAsync(user) { isAdmin ->
                if (isAdmin) {
                    val latest = _authState.value
                    when {
                        latest is AuthState.Authenticated && latest.user.uid == user.uid ->
                            _authState.value = latest.copy(isPlatformAdmin = true)
                        latest is AuthState.SubscriptionExpired && latest.user.uid == user.uid ->
                            _authState.value = latest.copy(isPlatformAdmin = true)
                    }
                }
            }
        }
    }

    /**
     * Re-evaluates whether an open session has crossed its expiry timestamp.
     */
    fun checkSubscriptionExpiryNow() {
        val current = _authState.value
        val nowMs = System.currentTimeMillis()
        if (current is AuthState.Authenticated && current.tenant.isSubscriptionExpired(nowMs)) {
            _authState.value = AuthState.SubscriptionExpired(
                user = current.user,
                tenant = current.tenant,
                membership = current.membership,
                isPlatformAdmin = current.isPlatformAdmin
            )
        } else if (current is AuthState.SubscriptionExpired && !current.tenant.isSubscriptionExpired(nowMs)) {
            _authState.value = AuthState.Authenticated(
                user = current.user,
                tenant = current.tenant,
                membership = current.membership,
                isPlatformAdmin = current.isPlatformAdmin
            )
        }
    }

    fun submitPaymentProof(
        tenantId: String,
        storeName: String,
        senderName: String,
        plan: String,
        amount: Double,
        periodDays: Int,
        utrReference: String,
        notes: String,
        screenshotBase64: String,
        onSuccess: () -> Unit = {}
    ) {
        if (_proofSubmissionState.value.isSubmitting) return
        _proofSubmissionState.value = ProofSubmissionState(isSubmitting = true)
        viewModelScope.launch {
            val result = repo.submitPaymentProof(
                tenantId = tenantId,
                storeName = storeName,
                senderName = senderName,
                plan = plan,
                amount = amount,
                periodDays = periodDays,
                utrReference = utrReference,
                notes = notes,
                screenshotBase64 = screenshotBase64
            )
            result.onSuccess {
                _proofSubmissionState.value = ProofSubmissionState(
                    isSubmitting = false,
                    successMessage = "Payment screenshot sent! Admin will review and extend your validity."
                )
                onSuccess()
            }.onFailure { e ->
                _proofSubmissionState.value = ProofSubmissionState(
                    isSubmitting = false,
                    errorMessage = e.cause?.localizedMessage ?: e.localizedMessage ?: "Failed to submit payment proof"
                )
            }
        }
    }

    fun clearProofMessages() {
        _proofSubmissionState.value = _proofSubmissionState.value.copy(
            errorMessage = null,
            successMessage = null
        )
    }

    private fun attachTenantSupportListeners(tenantId: String) {
        if (tenantId.isBlank()) {
            supportThreadJob?.cancel()
            supportMessagesJob?.cancel()
            supportListeningTenantId = null
            _storeSupportThread.value = null
            _storeSupportMessages.value = emptyList()
            return
        }
        if (supportListeningTenantId == tenantId && supportThreadJob?.isActive == true) return
        supportListeningTenantId = tenantId
        supportThreadJob?.cancel()
        supportMessagesJob?.cancel()

        supportThreadJob = viewModelScope.launch {
            repo.listenStoreSupportThread(tenantId)
                .catch { e ->
                    if (e is CancellationException) throw e
                    Log.w("AuthViewModel", "Support thread listener error: ${e.message}")
                }
                .collect { thread -> _storeSupportThread.value = thread }
        }
        supportMessagesJob = viewModelScope.launch {
            repo.listenStoreSupportMessages(tenantId)
                .catch { e ->
                    if (e is CancellationException) throw e
                    Log.w("AuthViewModel", "Support messages listener error: ${e.message}")
                }
                .collect { msgs -> _storeSupportMessages.value = msgs }
        }
    }

    fun sendSupportMessage(
        tenantId: String,
        storeName: String,
        senderName: String,
        text: String,
        imageBase64: String,
        onSuccess: () -> Unit = {}
    ) {
        if (_supportSendState.value.isSending) return
        _supportSendState.value = SupportChatSendState(isSending = true)
        viewModelScope.launch {
            val result = repo.sendStoreSupportMessage(
                tenantId = tenantId,
                storeName = storeName,
                senderName = senderName,
                text = text,
                imageBase64 = imageBase64
            )
            result.onSuccess {
                _supportSendState.value = SupportChatSendState(isSending = false)
                onSuccess()
            }.onFailure { e ->
                _supportSendState.value = SupportChatSendState(
                    isSending = false,
                    errorMessage = e.cause?.localizedMessage ?: e.localizedMessage ?: "Failed to send message"
                )
            }
        }
    }

    fun markSupportChatRead(tenantId: String) {
        val thread = _storeSupportThread.value ?: return
        if (thread.unreadByStoreCount <= 0) return
        viewModelScope.launch {
            repo.markSupportThreadReadByStore(tenantId)
        }
    }

    fun clearSupportError() {
        _supportSendState.value = _supportSendState.value.copy(errorMessage = null)
    }

    private fun setNoMembershipState(user: FirebaseUser) {
        _authState.value = AuthState.NoMembership(user, isPlatformAdmin = false)
        _uiState.value = AuthUiState(isLoading = false)

        checkPlatformAdminAsync(user) { isAdmin ->
            if (isAdmin) {
                val latest = _authState.value
                if (latest is AuthState.NoMembership && latest.user.uid == user.uid) {
                    _authState.value = latest.copy(isPlatformAdmin = true)
                }
            }
        }
    }

    private fun checkPlatformAdminAsync(user: FirebaseUser, onResult: (Boolean) -> Unit) {
        val isBootstrappedAdmin = user.email == "navneetkumarsoni2@gmail.com" && user.isEmailVerified
        if (isBootstrappedAdmin) {
            onResult(true)
            return
        }
        viewModelScope.launch {
            val adminRef = db.collection("platform_admins").document(user.uid)
            try {
                val adminDoc = adminRef.get().await()
                if (adminDoc.exists()) {
                    onResult(true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (auth.currentUser?.uid == user.uid) {
                    handleFirestoreError(e, OperationType.GET, adminRef.path)
                }
            }
        }
    }

    suspend fun authenticateWithGoogleIdToken(idToken: String): Result<Unit> {
        return try {
            val credential = GoogleAuthProvider.getCredential(idToken, null)
            auth.signInWithCredential(credential).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("AuthViewModel", "Firebase Google Sign-In failed", e)
            _uiState.value = AuthUiState(
                isLoading = false,
                errorMessage = e.localizedMessage ?: "Google Sign-In failed"
            )
            Result.failure(e)
        }
    }

    fun setAuthError(message: String) {
        _uiState.value = AuthUiState(isLoading = false, errorMessage = message)
    }

    fun clearMessages() {
        _uiState.value = _uiState.value.copy(errorMessage = null, successMessage = null)
    }

    fun retrySession() {
        val user = auth.currentUser
        if (user != null) {
            cleanupListeners()
            attachUserSession(user)
        } else {
            signOut()
        }
    }

    fun createPharmacyOnboarding(
        storeName: String,
        legalName: String,
        phone: String,
        address: String,
        gstin: String,
        ownerName: String
    ) {
        if (_uiState.value.isLoading) return
        if (storeName.isBlank()) {
            _uiState.value = AuthUiState(errorMessage = "Pharmacy name cannot be empty")
            return
        }
        _uiState.value = AuthUiState(isLoading = true)

        viewModelScope.launch {
            val result = repo.createPharmacy(
                name = storeName,
                legalName = legalName,
                phone = phone,
                address = address,
                gstin = gstin,
                ownerName = ownerName,
                loadSampleData = false
            )
            result.onSuccess {
                _uiState.value = AuthUiState(isLoading = false, successMessage = "Pharmacy created successfully!")
                val user = auth.currentUser
                if (user != null) {
                    cleanupListeners()
                    attachUserSession(user)
                }
            }.onFailure { e ->
                _uiState.value = AuthUiState(
                    isLoading = false,
                    errorMessage = e.localizedMessage ?: "Failed to create pharmacy"
                )
            }
        }
    }

    fun signOut(credentialManager: CredentialManager? = null) {
        cleanupListeners()
        viewModelScope.launch {
            withContext(NonCancellable) {
                try {
                    credentialManager?.clearCredentialState(ClearCredentialStateRequest())
                } catch (e: Exception) {
                    Log.w("AuthViewModel", "Failed to clear credential state: ${e.message}")
                } finally {
                    auth.signOut()
                    _authState.value = AuthState.Unauthenticated
                    _uiState.value = AuthUiState(isLoading = false)
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        auth.removeAuthStateListener(authStateListener)
        cleanupListeners()
    }
}
