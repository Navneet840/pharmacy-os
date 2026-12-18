package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.example.R
import com.example.ui.components.LegalDocumentSheet
import com.example.ui.components.LegalDocumentType
import com.example.ui.components.LegalFooterLinksRow
import com.example.ui.components.PharmacyBadgePill
import com.example.ui.components.PharmacyCard
import com.example.ui.components.PharmacyWellCard
import com.example.ui.components.pharmacyTextFieldColors
import com.example.ui.theme.*
import com.example.viewmodel.AuthUiState
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    onIdToken: suspend (String) -> Unit,
    onUnauthenticated: () -> Unit,
    scope: CoroutineScope
) {
    if (Firebase.auth.currentUser != null) return
    val activity = context.findActivity() ?: run {
        onUnauthenticated()
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onUnauthenticated()
        return
    }
    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(true)
        .build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()
    scope.launch {
        try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                onIdToken(token)
            } else {
                onUnauthenticated()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            onUnauthenticated()
        }
    }
}

fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    onIdToken: suspend (String) -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: () -> Unit = {}
) {
    val activity = context.findActivity() ?: run {
        onAuthError("Unable to launch Google Sign-In without an Activity context")
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onAuthError("Google Sign-In configuration missing: default_web_client_id not found")
        return
    }
    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()
    scope.launch {
        try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                onIdToken(token)
            } else {
                onAuthError("Unexpected credential type received from Google Sign-In")
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w("Auth", "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
            onAuthCancelled()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("Auth", "Google Sign-In failed", e)
            onAuthError(e.localizedMessage ?: "Google Sign-In failed")
        }
    }
}

@Composable
fun GoogleSignInScreen(
    uiState: AuthUiState,
    onIdToken: suspend (String) -> Unit,
    onAuthError: (String) -> Unit,
    onClearMessages: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    var isLaunchingGoogle by remember { mutableStateOf(false) }
    var activeLegalDoc by remember { mutableStateOf<LegalDocumentType?>(null) }

    LaunchedEffect(Unit) {
        attemptAutoSignIn(
            context = context,
            credentialManager = credentialManager,
            onIdToken = { token -> onIdToken(token) },
            onUnauthenticated = {},
            scope = scope
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Background)
            .safeDrawingPadding()
            .padding(24.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            color = Surface,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.25.dp, Outline),
            shadowElevation = 4.dp,
            modifier = Modifier.size(84.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.pharmacy_os_logo),
                contentDescription = "PharmacyOS Logo",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(6.dp)
                    .testTag("auth_brand_logo")
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "PharmacyOS",
            style = MaterialTheme.typography.headlineMedium,
            color = OnBackground,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "POS billing, batch expiry tracking, Khata dues, and cloud sync across your pharmacy team",
            style = MaterialTheme.typography.bodyMedium,
            color = OnSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 380.dp)
        )

        Spacer(modifier = Modifier.height(28.dp))

        PharmacyCard(
            shape = RoundedCornerShape(24.dp),
            shadowElevation = 4.dp,
            modifier = Modifier.widthIn(max = 460.dp)
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                PharmacyBadgePill(
                    text = "Secure Pharmacy Workspace",
                    containerColor = PrimaryContainer,
                    contentColor = OnPrimaryContainer,
                    leadingIcon = Icons.Outlined.VerifiedUser,
                    shape = RoundedCornerShape(999.dp)
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Welcome back",
                    style = MaterialTheme.typography.titleLarge,
                    color = OnBackground
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Sign in securely with your Google account to access your store ledger and cloud backup.",
                    style = MaterialTheme.typography.bodySmall,
                    color = OnSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                if (uiState.errorMessage != null) {
                    Spacer(modifier = Modifier.height(16.dp))
                    PharmacyWellCard(
                        containerColor = ErrorBg,
                        borderColor = Error.copy(alpha = 0.35f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = Error, modifier = Modifier.size(18.dp))
                            Text(
                                text = uiState.errorMessage,
                                color = Error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(22.dp))

                val busy = isLaunchingGoogle || uiState.isLoading
                Button(
                    onClick = {
                        onClearMessages()
                        isLaunchingGoogle = true
                        onGoogleSignInClicked(
                            context = context,
                            credentialManager = credentialManager,
                            onIdToken = { token ->
                                onIdToken(token)
                                isLaunchingGoogle = false
                            },
                            onAuthError = { msg ->
                                isLaunchingGoogle = false
                                onAuthError(msg)
                            },
                            scope = scope,
                            onAuthCancelled = {
                                isLaunchingGoogle = false
                            }
                        )
                    },
                    enabled = !busy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("google_sign_in_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Primary,
                        contentColor = OnPrimary
                    )
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            color = OnPrimary,
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.VerifiedUser,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Sign in with Google", style = MaterialTheme.typography.labelLarge)
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                PharmacyWellCard(
                    containerColor = SurfaceWell,
                    borderColor = OutlineSubtle,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CloudDone,
                            contentDescription = null,
                            tint = Primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Private Firestore cloud database with real-time device sync",
                            style = MaterialTheme.typography.bodySmall,
                            color = OnSurfaceVariant
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        LegalFooterLinksRow(
            onOpenPrivacy = { activeLegalDoc = LegalDocumentType.PRIVACY_POLICY },
            onOpenTerms = { activeLegalDoc = LegalDocumentType.TERMS_AND_CONDITIONS }
        )
    }

    activeLegalDoc?.let { docType ->
        LegalDocumentSheet(
            initialType = docType,
            onDismiss = { activeLegalDoc = null }
        )
    }
}

@Composable
fun OnboardingScreen(
    userEmail: String,
    initialOwnerName: String = "",
    uiState: AuthUiState,
    onCreatePharmacy: (
        storeName: String,
        legalName: String,
        phone: String,
        address: String,
        gstin: String,
        ownerName: String
    ) -> Unit,
    onSignOut: () -> Unit
) {
    var storeName by remember { mutableStateOf("") }
    var ownerName by remember(initialOwnerName) { mutableStateOf(initialOwnerName) }
    var phone by remember { mutableStateOf("") }
    var legalName by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var gstin by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Background)
            .safeDrawingPadding()
            .imePadding()
            .padding(24.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Pharmacy Setup", style = MaterialTheme.typography.headlineSmall, color = OnBackground)
                    Text("Signed in as $userEmail", style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                }
                Surface(
                    onClick = onSignOut,
                    color = Surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Outline),
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("onboarding_sign_out_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Logout, contentDescription = "Sign Out", tint = Error)
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            PharmacyCard(
                shape = RoundedCornerShape(22.dp),
                shadowElevation = 3.dp
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (uiState.errorMessage != null) {
                        PharmacyWellCard(
                            containerColor = ErrorBg,
                            borderColor = Error.copy(alpha = 0.35f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(
                                text = uiState.errorMessage,
                                color = Error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = storeName,
                        onValueChange = { storeName = it },
                        label = { Text("Pharmacy Name *") },
                        placeholder = { Text("e.g. Sanjeevani Medical Store") },
                        singleLine = true,
                        colors = pharmacyTextFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("onboarding_store_name_input"),
                        shape = RoundedCornerShape(14.dp)
                    )

                    OutlinedTextField(
                        value = ownerName,
                        onValueChange = { ownerName = it },
                        label = { Text("Owner Name *") },
                        singleLine = true,
                        colors = pharmacyTextFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("onboarding_owner_name_input"),
                        shape = RoundedCornerShape(14.dp)
                    )

                    OutlinedTextField(
                        value = phone,
                        onValueChange = { phone = it },
                        label = { Text("Phone Number") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                        colors = pharmacyTextFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    )

                    OutlinedTextField(
                        value = legalName,
                        onValueChange = { legalName = it },
                        label = { Text("Legal Entity Name (Optional)") },
                        singleLine = true,
                        colors = pharmacyTextFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    )

                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it },
                        label = { Text("Store Address / City") },
                        singleLine = true,
                        colors = pharmacyTextFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    )

                    OutlinedTextField(
                        value = gstin,
                        onValueChange = { gstin = it },
                        label = { Text("GSTIN / Drug License (Optional)") },
                        singleLine = true,
                        colors = pharmacyTextFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Button(
                        onClick = {
                            onCreatePharmacy(storeName, legalName, phone, address, gstin, ownerName)
                        },
                        enabled = !uiState.isLoading && storeName.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("launch_pharmacy_button"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Primary,
                            contentColor = OnPrimary
                        )
                    ) {
                        if (uiState.isLoading) {
                            CircularProgressIndicator(
                                color = OnPrimary,
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text("Launch Pharmacy", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SuspendedScreen(tenantName: String, isArchived: Boolean = false, onSignOut: () -> Unit) {
    val accent = if (isArchived) Warning else Error
    val accentBg = if (isArchived) WarningBg else ErrorBg

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Background)
            .safeDrawingPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        PharmacyCard(
            borderWidth = 1.5.dp,
            borderColor = accent.copy(alpha = 0.4f),
            shape = RoundedCornerShape(24.dp),
            shadowElevation = 4.dp,
            modifier = Modifier.widthIn(max = 460.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Surface(
                    color = accentBg,
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.28f)),
                    modifier = Modifier.size(72.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isArchived) Icons.Filled.Archive else Icons.Filled.Block,
                            contentDescription = if (isArchived) "Archived" else "Suspended",
                            tint = accent,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                PharmacyBadgePill(
                    text = if (isArchived) "Account Archived" else "Account Paused",
                    containerColor = accentBg,
                    contentColor = accent,
                    shape = RoundedCornerShape(999.dp)
                )

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = if (isArchived) "Pharmacy Archived" else "Pharmacy Paused",
                    style = MaterialTheme.typography.headlineSmall,
                    color = OnBackground,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = if (isArchived) {
                        "The account for $tenantName has been archived by administration. Contact support to restore your workspace."
                    } else {
                        "Operations for $tenantName have been paused by administration. Contact support to restore access."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = OnSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(24.dp))

                OutlinedButton(
                    onClick = onSignOut,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = SurfaceWell,
                        contentColor = OnBackground
                    ),
                    border = BorderStroke(1.25.dp, OutlineStrong),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("sign_out_button")
                ) {
                    Icon(Icons.Outlined.Logout, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Sign Out", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
fun RevokedScreen(onSignOut: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Background)
            .safeDrawingPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        PharmacyCard(
            borderWidth = 1.5.dp,
            borderColor = Warning.copy(alpha = 0.4f),
            shape = RoundedCornerShape(24.dp),
            shadowElevation = 4.dp,
            modifier = Modifier.widthIn(max = 460.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Surface(
                    color = WarningBg,
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, Warning.copy(alpha = 0.28f)),
                    modifier = Modifier.size(72.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.PersonOff,
                            contentDescription = "Revoked",
                            tint = Warning,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                PharmacyBadgePill(
                    text = "Staff Access Inactive",
                    containerColor = WarningBg,
                    contentColor = Warning,
                    shape = RoundedCornerShape(999.dp)
                )

                Spacer(modifier = Modifier.height(12.dp))

                Text("Access Revoked", style = MaterialTheme.typography.headlineSmall, color = OnBackground)
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Your account access for this pharmacy has been deactivated by the store owner.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = OnSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(24.dp))

                OutlinedButton(
                    onClick = onSignOut,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = SurfaceWell,
                        contentColor = OnBackground
                    ),
                    border = BorderStroke(1.25.dp, OutlineStrong),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("sign_out_button")
                ) {
                    Icon(Icons.Outlined.Logout, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Sign Out", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
fun AuthErrorScreen(
    message: String,
    onRetry: () -> Unit,
    onSignOut: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Background)
            .safeDrawingPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        PharmacyCard(
            borderWidth = 1.5.dp,
            borderColor = Error.copy(alpha = 0.4f),
            shape = RoundedCornerShape(24.dp),
            shadowElevation = 4.dp,
            modifier = Modifier.widthIn(max = 460.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Surface(
                    color = ErrorBg,
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, Error.copy(alpha = 0.28f)),
                    modifier = Modifier.size(72.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.CloudOff,
                            contentDescription = "Connection Error",
                            tint = Error,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                PharmacyBadgePill(
                    text = "Sync Interrupted",
                    containerColor = ErrorBg,
                    contentColor = Error,
                    shape = RoundedCornerShape(999.dp)
                )

                Spacer(modifier = Modifier.height(12.dp))

                Text("Connection Issue", style = MaterialTheme.typography.headlineSmall, color = OnBackground)
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = OnSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(24.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = onRetry,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Primary, contentColor = OnPrimary),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("auth_retry_button")
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Retry", style = MaterialTheme.typography.labelLarge)
                    }

                    OutlinedButton(
                        onClick = onSignOut,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = SurfaceWell,
                            contentColor = OnBackground
                        ),
                        border = BorderStroke(1.25.dp, OutlineStrong),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("sign_out_button")
                    ) {
                        Icon(Icons.Outlined.Logout, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Sign Out", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}
