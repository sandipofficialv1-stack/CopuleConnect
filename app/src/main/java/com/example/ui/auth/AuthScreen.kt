package com.example.ui.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import android.util.Patterns
import androidx.activity.compose.BackHandler
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MarkEmailRead
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.example.BuildConfig
import com.example.R
import com.example.device.AppForegroundTracker
import com.example.ui.components.GradientPinkButton
import com.example.ui.components.OutlinedRoseButton
import com.example.ui.components.PillTone
import com.example.ui.components.StatusPill
import com.example.ui.components.extractEmailOobCode
import com.example.ui.theme.BgDeep
import com.example.ui.theme.BgInput
import com.example.ui.theme.BgSurface
import com.example.ui.theme.BgSurfaceElevated
import com.example.ui.theme.BorderBright
import com.example.ui.theme.BorderRose
import com.example.ui.theme.DividerWine
import com.example.ui.theme.GreenActive
import com.example.ui.theme.PinkMutedFill
import com.example.ui.theme.PinkPrimary
import com.example.ui.theme.PinkSecondary
import com.example.ui.theme.PinkSoft
import com.example.ui.theme.RoseLabel
import com.example.ui.theme.RoseMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.facebook.CallbackManager
import com.facebook.FacebookCallback
import com.facebook.FacebookException
import com.facebook.FacebookSdk
import com.facebook.login.LoginManager
import com.facebook.login.LoginResult
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.FacebookAuthProvider
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import com.google.firebase.auth.userProfileChangeRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

private const val AUTH_PREFS_NAME = "copule_auth_prefs"
private const val KEY_KEEP_SIGNED_IN = "keep_me_signed_in"

private enum class AuthStage {
    WELCOME,
    LOGIN,
    CREATE_ACCOUNT,
    EMAIL_VERIFY
}

fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
    scope: CoroutineScope
) {
    val prefs = context.getSharedPreferences(AUTH_PREFS_NAME, Context.MODE_PRIVATE)
    val keepSignedIn = prefs.getBoolean(KEY_KEEP_SIGNED_IN, true)
    if (!keepSignedIn) {
        if (Firebase.auth.currentUser != null) {
            Firebase.auth.signOut()
        }
        onUnauthenticated()
        return
    }

    if (Firebase.auth.currentUser != null) {
        onAuthSuccess()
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
            val cred = credentialManager.getCredential(context, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                onUnauthenticated()
            }
        } catch (_: NoCredentialException) {
            onUnauthenticated()
        } catch (_: Exception) {
            onUnauthenticated()
        }
    }
}

private tailrec fun Context.findActivityOrNull(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivityOrNull()
    else -> null
}

fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: () -> Unit = {}
) {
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
            val activity = context.findActivityOrNull()
                ?: run {
                    onAuthError("Unable to launch sign-in from current context.")
                    return@launch
                }
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                onAuthError("Unexpected credential type received.")
            }
        } catch (e: NoCredentialException) {
            Log.w("Auth", "No Google account available on device: ${e.message}", e)
            onAuthError("No Google account found on this device. Please sign in to a Google account in Settings first.")
        } catch (e: GetCredentialCancellationException) {
            Log.w("Auth", "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
            onAuthCancelled()
        } catch (e: Exception) {
            Log.e("Auth", "Google Sign-In failed", e)
            onAuthError(e.localizedMessage ?: "Sign in failed. Please try again.")
        }
    }
}

fun onFacebookSignInClicked(
    context: Context,
    callbackManager: CallbackManager,
    onAuthError: (String) -> Unit
) {
    val secretToken = BuildConfig.FACEBOOK_CLIENT_TOKEN.trim()
        .takeIf { it.isNotEmpty() && it != "YOUR_FACEBOOK_CLIENT_TOKEN" }
    val resToken = runCatching { context.getString(R.string.facebook_client_token).trim() }
        .getOrDefault("")
    val clientToken = secretToken ?: resToken
    if (clientToken.isEmpty() || clientToken == "YOUR_FACEBOOK_CLIENT_TOKEN") {
        onAuthError("Facebook Client Token missing. Please configure facebook_client_token or FACEBOOK_CLIENT_TOKEN.")
        return
    }
    val activity = context.findActivityOrNull()
        ?: run {
            onAuthError("Unable to open Facebook Sign-In from current screen.")
            return
        }
    try {
        FacebookSdk.setApplicationId(context.getString(R.string.facebook_app_id))
        FacebookSdk.setClientToken(clientToken)
        @Suppress("DEPRECATION")
        if (!FacebookSdk.isInitialized()) {
            FacebookSdk.sdkInitialize(context.applicationContext)
        }
        val permissions = listOf("email", "public_profile")
        val registryOwner = activity as? ActivityResultRegistryOwner
        if (registryOwner != null) {
            LoginManager.getInstance().logInWithReadPermissions(
                registryOwner,
                callbackManager,
                permissions
            )
        } else {
            LoginManager.getInstance().logInWithReadPermissions(activity, permissions)
        }
    } catch (e: Exception) {
        Log.e("Auth", "Unable to launch Facebook Login SDK", e)
        onAuthError(e.localizedMessage ?: "Facebook Sign-In failed to launch.")
    }
}

fun signOut(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onSignOutComplete: () -> Unit = {}
) {
    scope.launch {
        withContext(NonCancellable) {
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w("Auth", "Failed to clear credential state: ${e.message}")
            } finally {
                try {
                    LoginManager.getInstance().logOut()
                } catch (_: Exception) {
                }
                Firebase.auth.signOut()
                onSignOutComplete()
            }
        }
    }
}

@Composable
fun SplashSessionScreen(statusText: String = "Restoring authenticated session...") {
    val infinite = rememberInfiniteTransition(label = "splash_progress")
    val progress by infinite.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.94f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "splash_bar"
    )
    val coupleBreathScale by infinite.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.03f,
        animationSpec = infiniteRepeatable(
            animation = tween(1700, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "splash_couple_scale"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDeep)
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_auth_plexus_bg),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
            alpha = 0.58f
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            BgDeep.copy(alpha = 0.45f),
                            Color(0xFF1D0714).copy(alpha = 0.36f),
                            BgDeep.copy(alpha = 0.88f)
                        )
                    )
                )
        )

        FloatingLoveEffectsBackground(intensity = 1.0f)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 28.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.weight(0.85f))

            Box(
                modifier = Modifier
                    .size(width = 250.dp, height = 192.dp)
                    .scale(coupleBreathScale),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(190.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    PinkPrimary.copy(alpha = 0.28f),
                                    PinkSecondary.copy(alpha = 0.12f),
                                    Color.Transparent
                                )
                            )
                        )
                )
                SittingCoupleIllustration(modifier = Modifier.fillMaxSize())
            }

            Spacer(Modifier.height(14.dp))

            Text(
                text = "CopuleConnect",
                style = MaterialTheme.typography.displaySmall.copy(
                    fontSize = 36.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = TextPrimary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "CONNECTED COMPANION",
                style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 2.6.sp),
                color = RoseLabel,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Love grows here",
                    style = MaterialTheme.typography.labelMedium,
                    color = PinkSoft
                )
                Icon(
                    imageVector = Icons.Rounded.Favorite,
                    contentDescription = null,
                    tint = PinkPrimary,
                    modifier = Modifier.size(14.dp)
                )
            }

            Spacer(Modifier.weight(1.1f))

            Text(
                text = statusText,
                style = MaterialTheme.typography.bodyMedium,
                color = RoseMuted,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(14.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(PinkMutedFill)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(50))
                        .background(Brush.horizontalGradient(listOf(PinkPrimary, PinkSecondary)))
                )
            }
        }
    }
}

@Composable
fun AuthScreen(
    forceVerifyCurrentUser: Boolean = false,
    onAuthSuccess: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val prefs = remember(context) { context.getSharedPreferences(AUTH_PREFS_NAME, Context.MODE_PRIVATE) }

    var isLoading by remember { mutableStateOf(false) }
    var isAutoChecking by remember { mutableStateOf(!forceVerifyCurrentUser) }
    var stage by rememberSaveable {
        mutableStateOf(if (forceVerifyCurrentUser) AuthStage.EMAIL_VERIFY else AuthStage.WELCOME)
    }
    var fullName by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var confirmPassword by rememberSaveable { mutableStateOf("") }
    var keepSignedIn by rememberSaveable {
        mutableStateOf(prefs.getBoolean(KEY_KEEP_SIGNED_IN, true))
    }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    var showConfirmPassword by rememberSaveable { mutableStateOf(false) }
    var verificationInput by rememberSaveable { mutableStateOf("") }
    var resendCooldownSec by remember { mutableStateOf(0) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var infoMessage by remember { mutableStateOf<String?>(null) }
    val fbCallbackManager = remember { CallbackManager.Factory.create() }

    LaunchedEffect(resendCooldownSec) {
        if (resendCooldownSec > 0) {
            delay(1000L)
            resendCooldownSec -= 1
        }
    }

    DisposableEffect(fbCallbackManager) {
        val loginManager = LoginManager.getInstance()
        loginManager.registerCallback(
            fbCallbackManager,
            object : FacebookCallback<LoginResult> {
                override fun onSuccess(result: LoginResult) {
                    val tokenString = result.accessToken.token
                    scope.launch {
                        try {
                            val credential = FacebookAuthProvider.getCredential(tokenString)
                            Firebase.auth.signInWithCredential(credential).await()
                            isLoading = false
                            onAuthSuccess()
                        } catch (e: Exception) {
                            Log.e("Auth", "Firebase Facebook credential sign-in failed", e)
                            isLoading = false
                            errorMessage = e.localizedMessage
                                ?: "Facebook login failed while linking with Firebase."
                        }
                    }
                }

                override fun onCancel() {
                    isLoading = false
                }

                override fun onError(error: FacebookException) {
                    Log.e("Auth", "Facebook SDK login error", error)
                    isLoading = false
                    errorMessage = error.localizedMessage
                        ?: "Facebook login failed. Check Key Hash & Meta App settings."
                }
            }
        )
        onDispose {
            loginManager.unregisterCallback(fbCallbackManager)
        }
    }

    LaunchedEffect(forceVerifyCurrentUser) {
        if (forceVerifyCurrentUser) {
            isAutoChecking = false
            isLoading = false
            val curEmail = Firebase.auth.currentUser?.email
            if (!curEmail.isNullOrBlank() && email.isBlank()) {
                email = curEmail
            }
            if (stage != AuthStage.EMAIL_VERIFY) {
                stage = AuthStage.EMAIL_VERIFY
            }
            if (infoMessage == null && errorMessage == null) {
                infoMessage = "One-time email verification required for ${curEmail ?: "your account"}. Click your inbox link or paste the code/link below, or tap Verify Later in Account."
            }
        }
    }

    LaunchedEffect(Unit) {
        if (forceVerifyCurrentUser) {
            isAutoChecking = false
            return@LaunchedEffect
        }
        delay(450L)
        attemptAutoSignIn(
            context = context,
            credentialManager = credentialManager,
            onAuthSuccess = {
                isAutoChecking = false
                val user = Firebase.auth.currentUser
                val isPasswordUser = user?.providerData?.any { it.providerId == "password" } == true
                if (user != null && isPasswordUser && !user.isEmailVerified) {
                    email = user.email.orEmpty()
                    infoMessage = "One-time email verification required for ${user.email ?: "your account"}. Click your inbox link or paste the code/link below."
                    stage = AuthStage.EMAIL_VERIFY
                } else {
                    onAuthSuccess()
                }
            },
            onUnauthenticated = {
                isAutoChecking = false
            },
            scope = scope
        )
    }

    if (isAutoChecking) {
        SplashSessionScreen()
        return
    }

    BackHandler(enabled = stage != AuthStage.WELCOME) {
        stage = if (stage == AuthStage.EMAIL_VERIFY) AuthStage.LOGIN else AuthStage.WELCOME
        errorMessage = null
        infoMessage = null
    }

    fun saveKeepSignedInPref(enabled: Boolean) {
        keepSignedIn = enabled
        prefs.edit().putBoolean(KEY_KEEP_SIGNED_IN, enabled).apply()
    }

    fun switchToStage(next: AuthStage) {
        stage = next
        errorMessage = null
        infoMessage = null
    }

    fun submitEmailPassword() {
        errorMessage = null
        infoMessage = null
        val isCreateAccount = stage == AuthStage.CREATE_ACCOUNT
        val cleanEmail = email.trim()
        val cleanPass = password
        val cleanName = fullName.trim()

        if (isCreateAccount && cleanName.length < 2) {
            errorMessage = "Please enter your name (at least 2 characters)."
            return
        }
        if (cleanEmail.isEmpty() || !Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
            errorMessage = "Please enter a valid email address."
            return
        }
        if (cleanPass.length < 6) {
            errorMessage = "Password must be at least 6 characters."
            return
        }
        if (isCreateAccount && cleanPass != confirmPassword) {
            errorMessage = "Passwords do not match. Please confirm your password."
            return
        }

        saveKeepSignedInPref(if (isCreateAccount) true else keepSignedIn)
        isLoading = true
        scope.launch {
            try {
                if (isCreateAccount) {
                    val safeSignUpName = cleanName.take(80)
                    AppForegroundTracker.pendingSignUpDisplayName = safeSignUpName
                    val res = Firebase.auth.createUserWithEmailAndPassword(cleanEmail, cleanPass).await()
                    val createdUser = res.user
                    if (createdUser != null) {
                        try {
                            createdUser.updateProfile(
                                userProfileChangeRequest { displayName = safeSignUpName }
                            ).await()
                            createdUser.reload().await()
                        } catch (_: Exception) {
                        }
                    }
                } else {
                    AppForegroundTracker.pendingSignUpDisplayName = null
                    Firebase.auth.signInWithEmailAndPassword(cleanEmail, cleanPass).await()
                }
                val currentUser = Firebase.auth.currentUser
                if (currentUser != null) {
                    try {
                        currentUser.reload().await()
                    } catch (_: Exception) {
                    }
                }
                if (currentUser != null && !currentUser.isEmailVerified) {
                    var linkDispatched = false
                    try {
                        currentUser.sendEmailVerification().await()
                        linkDispatched = true
                        resendCooldownSec = 30
                    } catch (_: Exception) {
                    }
                    isLoading = false
                    verificationInput = ""
                    infoMessage = if (linkDispatched) {
                        "Verification link sent to ${currentUser.email ?: cleanEmail}. Click the link in your inbox or paste the code/link below (one-time setup)."
                    } else {
                        "One-time email verification required for ${currentUser.email ?: cleanEmail}. Tap Verify after clicking your email link, or verify later in Account."
                    }
                    stage = AuthStage.EMAIL_VERIFY
                } else {
                    isLoading = false
                    onAuthSuccess()
                }
            } catch (e: Exception) {
                Log.e("Auth", "Email/Password auth failed", e)
                isLoading = false
                errorMessage = e.localizedMessage ?: "Authentication failed. Please check your email and password."
            }
        }
    }

    fun applyEmailVerificationCode() {
        errorMessage = null
        infoMessage = null
        val user = Firebase.auth.currentUser
        if (user == null) {
            errorMessage = "Session expired. Please sign in again."
            stage = AuthStage.LOGIN
            return
        }
        isLoading = true
        scope.launch {
            try {
                val oobCode = extractEmailOobCode(verificationInput)
                if (oobCode.isNotEmpty()) {
                    Firebase.auth.applyActionCode(oobCode).await()
                }
                user.reload().await()
                val verified = Firebase.auth.currentUser?.isEmailVerified == true
                isLoading = false
                if (verified) {
                    verificationInput = ""
                    onAuthSuccess()
                } else {
                    errorMessage = "Email is still unverified. Click the verification link sent to ${user.email ?: email} or paste the full verification URL / oobCode."
                }
            } catch (e: Exception) {
                isLoading = false
                errorMessage = e.localizedMessage ?: "Invalid or expired verification code."
            }
        }
    }

    fun resendVerificationLink() {
        errorMessage = null
        infoMessage = null
        val user = Firebase.auth.currentUser
        if (user == null) {
            errorMessage = "Session expired. Please log in again."
            stage = AuthStage.LOGIN
            return
        }
        if (resendCooldownSec > 0) return
        isLoading = true
        scope.launch {
            try {
                user.sendEmailVerification().await()
                resendCooldownSec = 30
                isLoading = false
                infoMessage = "New verification link sent to ${user.email ?: email}."
            } catch (e: Exception) {
                isLoading = false
                errorMessage = e.localizedMessage ?: "Unable to resend verification email right now."
            }
        }
    }

    fun sendResetEmail() {
        errorMessage = null
        infoMessage = null
        val cleanEmail = email.trim()
        if (cleanEmail.isEmpty() || !Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
            errorMessage = "Enter your account email above to receive a password reset link."
            return
        }
        isLoading = true
        scope.launch {
            try {
                Firebase.auth.sendPasswordResetEmail(cleanEmail).await()
                isLoading = false
                infoMessage = "Password reset link sent to $cleanEmail."
            } catch (e: Exception) {
                isLoading = false
                errorMessage = e.localizedMessage ?: "Unable to send password reset email."
            }
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = PinkPrimary,
        unfocusedBorderColor = BorderRose,
        focusedLabelColor = PinkPrimary,
        unfocusedLabelColor = RoseLabel,
        cursorColor = PinkPrimary,
        focusedContainerColor = BgInput.copy(alpha = 0.92f),
        unfocusedContainerColor = BgInput.copy(alpha = 0.84f),
        focusedTextColor = TextPrimary,
        unfocusedTextColor = TextPrimary
    )

    val stageTransition = updateTransition(targetState = stage, label = "auth_stage_transition")
    val isWelcome = stage == AuthStage.WELCOME

    val coupleWidth by stageTransition.animateDp(
        transitionSpec = { spring(dampingRatio = 0.80f, stiffness = Spring.StiffnessLow) },
        label = "couple_width"
    ) { target -> if (target == AuthStage.WELCOME) 330.dp else 136.dp }

    val coupleHeight by stageTransition.animateDp(
        transitionSpec = { spring(dampingRatio = 0.80f, stiffness = Spring.StiffnessLow) },
        label = "couple_height"
    ) { target -> if (target == AuthStage.WELCOME) 252.dp else 104.dp }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDeep)
    ) {
        // App dark plexus wallpaper backdrop
        Image(
            painter = painterResource(id = R.drawable.img_auth_plexus_bg),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
            alpha = 0.56f
        )

        // Subtle dark crimson-rose vignette for depth & crisp text readability
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            BgDeep.copy(alpha = 0.52f),
                            Color(0xFF1A0812).copy(alpha = 0.42f),
                            BgDeep.copy(alpha = 0.88f)
                        )
                    )
                )
        )

        // Moving background love hearts & ambient breathing glow
        FloatingLoveEffectsBackground(
            intensity = if (isWelcome) 1.0f else 0.72f
        )

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .imePadding()
        ) {
            val minContentHeight = if (isWelcome) (maxHeight - 28.dp).coerceAtLeast(0.dp) else 0.dp
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 460.dp)
                        .heightIn(min = minContentHeight),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                // Top Back Row when on Login / Create Account (slides cleanly from top-left)
                AnimatedVisibility(
                    visible = !isWelcome,
                    enter = fadeIn(tween(260)) + slideInHorizontally(tween(300)) { -it / 2 },
                    exit = fadeOut(tween(180)) + slideOutHorizontally(tween(240)) { -it / 2 }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            onClick = { switchToStage(AuthStage.WELCOME) },
                            shape = CircleShape,
                            color = BgSurfaceElevated.copy(alpha = 0.90f),
                            border = BorderStroke(1.dp, BorderRose),
                            modifier = Modifier
                                .size(48.dp)
                                .minimumInteractiveComponentSize()
                                .testTag("auth_back_btn")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "Back to Welcome",
                                    tint = TextPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        StatusPill(text = "CopuleConnect", tone = PillTone.ROSE)
                    }
                }

                // Welcome Title Block ("Better Together") — lifts UP & away when entering Login / Sign Up
                AnimatedVisibility(
                    visible = isWelcome,
                    enter = fadeIn(tween(340)) + expandVertically(tween(360)) + slideInVertically(tween(360)) { -it / 2 },
                    exit = fadeOut(tween(220)) + shrinkVertically(tween(360, easing = FastOutSlowInEasing)) + slideOutVertically(tween(340)) { -it }
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp, bottom = 10.dp)
                    ) {
                        StatusPill(text = "COPULECONNECT", tone = PillTone.ROSE)
                        Spacer(Modifier.height(10.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = "Better\nTogether",
                                style = MaterialTheme.typography.displaySmall.copy(
                                    fontSize = 36.sp,
                                    lineHeight = 40.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = TextPrimary,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.width(8.dp))
                            Icon(
                                imageVector = Icons.Rounded.Favorite,
                                contentDescription = null,
                                tint = PinkPrimary,
                                modifier = Modifier
                                    .padding(top = 32.dp)
                                    .size(26.dp)
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "A cozy space for you and your\nspecial someone.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                // SHARED ANIMATED COUPLE ILLUSTRATION
                // Stays mounted across stages: smoothly shrinks & glides to top on Login / Create Account!
                Box(
                    modifier = Modifier
                        .size(width = coupleWidth, height = coupleHeight)
                        .testTag("auth_couple_illustration"),
                    contentAlignment = Alignment.Center
                ) {
                    SittingCoupleIllustration(modifier = Modifier.fillMaxSize())
                }

                // WELCOME 3 FEATURE TILES (Slide OUT to Left, Bottom, Right when opening Login / Create Account)
                AnimatedVisibility(
                    visible = isWelcome,
                    enter = fadeIn(tween(340, delayMillis = 60)) + expandVertically(tween(340)),
                    exit = fadeOut(tween(220)) + shrinkVertically(tween(340))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AnimatedVisibility(
                            visible = isWelcome,
                            enter = slideInHorizontally(tween(380)) { -it },
                            exit = slideOutHorizontally(tween(320)) { -it * 2 } + fadeOut(tween(220)),
                            modifier = Modifier.weight(1f)
                        ) {
                            WelcomeFeatureBadge(
                                icon = Icons.Rounded.Favorite,
                                label = "Share\nMoments"
                            )
                        }
                        AnimatedVisibility(
                            visible = isWelcome,
                            enter = slideInVertically(tween(380)) { it / 2 },
                            exit = slideOutVertically(tween(320)) { it * 2 } + fadeOut(tween(220)),
                            modifier = Modifier.weight(1f)
                        ) {
                            WelcomeFeatureBadge(
                                icon = Icons.Rounded.CalendarMonth,
                                label = "Plan\nTogether"
                            )
                        }
                        AnimatedVisibility(
                            visible = isWelcome,
                            enter = slideInHorizontally(tween(380)) { it },
                            exit = slideOutHorizontally(tween(320)) { it * 2 } + fadeOut(tween(220)),
                            modifier = Modifier.weight(1f)
                        ) {
                            WelcomeFeatureBadge(
                                icon = Icons.Rounded.ChatBubble,
                                label = "Stay\nConnected"
                            )
                        }
                    }
                }

                if (isWelcome) {
                    Spacer(Modifier.weight(1f))
                }

                // WELCOME ACTION BUTTONS anchored cleanly toward the bottom!
                AnimatedVisibility(
                    visible = isWelcome,
                    enter = fadeIn(tween(360, delayMillis = 80)) + slideInVertically(tween(360)) { it / 2 } + expandVertically(),
                    exit = fadeOut(tween(220)) + slideOutVertically(tween(320)) { it } + shrinkVertically(tween(320))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp, bottom = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        GradientPinkButton(
                            text = "Log In",
                            onClick = { switchToStage(AuthStage.LOGIN) },
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "auth_landing_login_btn"
                        )

                        OutlinedButton(
                            onClick = { switchToStage(AuthStage.CREATE_ACCOUNT) },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.4.dp, PinkPrimary.copy(alpha = 0.65f)),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = BgSurfaceElevated.copy(alpha = 0.72f),
                                contentColor = PinkSoft
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .minimumInteractiveComponentSize()
                                .testTag("auth_landing_create_btn")
                        ) {
                            Text(
                                text = "Create Account",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            )
                        }

                        Spacer(Modifier.height(4.dp))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Love grows here",
                                style = MaterialTheme.typography.labelMedium,
                                color = RoseMuted
                            )
                            Icon(
                                imageVector = Icons.Rounded.Favorite,
                                contentDescription = null,
                                tint = PinkPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }

                // LOGIN, CREATE ACCOUNT & ONE-TIME EMAIL VERIFICATION CARD
                AnimatedVisibility(
                    visible = !isWelcome,
                    enter = fadeIn(tween(320, delayMillis = 100)) +
                        slideInVertically(tween(380, delayMillis = 90)) { it / 2 } +
                        expandVertically(tween(360)),
                    exit = fadeOut(tween(180)) +
                        slideOutVertically(tween(260)) { it / 2 } +
                        shrinkVertically(tween(260))
                ) {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = BgSurface.copy(alpha = 0.92f),
                        border = BorderStroke(1.dp, BorderBright.copy(alpha = 0.65f)),
                        shadowElevation = 12.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp, bottom = 12.dp)
                    ) {
                        AnimatedContent(
                            targetState = stage,
                            transitionSpec = {
                                (fadeIn(tween(240)) + slideInHorizontally(tween(260)) {
                                    if (targetState == AuthStage.CREATE_ACCOUNT) it / 4 else -it / 4
                                }) togetherWith (fadeOut(tween(180)) + slideOutHorizontally(tween(200)) {
                                    if (targetState == AuthStage.CREATE_ACCOUNT) -it / 4 else it / 4
                                })
                            },
                            label = "auth_form_mode_switch"
                        ) { formStage ->
                            if (formStage == AuthStage.EMAIL_VERIFY) {
                                Column(
                                    modifier = Modifier.padding(20.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = "Verify Email",
                                                style = MaterialTheme.typography.headlineMedium.copy(
                                                    fontWeight = FontWeight.Bold
                                                ),
                                                color = TextPrimary
                                            )
                                            Text(
                                                text = "One-time verification for ${Firebase.auth.currentUser?.email ?: email}",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = TextSecondary
                                            )
                                        }
                                        StatusPill(text = "One-Time OTP", tone = PillTone.ROSE)
                                    }

                                    AnimatedVisibility(visible = errorMessage != null) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.errorContainer,
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("auth_verify_error_banner")
                                        ) {
                                            Text(
                                                text = errorMessage.orEmpty(),
                                                color = MaterialTheme.colorScheme.onErrorContainer,
                                                style = MaterialTheme.typography.bodyMedium,
                                                modifier = Modifier.padding(12.dp)
                                            )
                                        }
                                    }

                                    AnimatedVisibility(visible = infoMessage != null) {
                                        Surface(
                                            color = PinkMutedFill,
                                            shape = RoundedCornerShape(12.dp),
                                            border = BorderStroke(1.dp, GreenActive.copy(alpha = 0.6f)),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = infoMessage.orEmpty(),
                                                color = GreenActive,
                                                style = MaterialTheme.typography.bodyMedium,
                                                modifier = Modifier.padding(12.dp)
                                            )
                                        }
                                    }

                                    OutlinedTextField(
                                        value = verificationInput,
                                        onValueChange = { verificationInput = it },
                                        label = { Text("Paste verification code (oobCode) or link") },
                                        placeholder = { Text("Optional if clicked in email inbox") },
                                        leadingIcon = {
                                            Icon(Icons.Rounded.MarkEmailRead, contentDescription = null, tint = PinkPrimary)
                                        },
                                        singleLine = true,
                                        enabled = !isLoading,
                                        shape = RoundedCornerShape(16.dp),
                                        colors = fieldColors,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("auth_verify_code_input")
                                    )

                                    GradientPinkButton(
                                        text = if (isLoading) "Checking Verification..." else "Verify & Continue",
                                        icon = Icons.Rounded.VerifiedUser,
                                        enabled = !isLoading,
                                        onClick = { applyEmailVerificationCode() },
                                        testTag = "auth_verify_continue_btn"
                                    )

                                    OutlinedRoseButton(
                                        text = if (resendCooldownSec > 0) {
                                            "Resend Link (${resendCooldownSec}s)"
                                        } else {
                                            "Resend Verification Link"
                                        },
                                        icon = Icons.Rounded.Refresh,
                                        onClick = { resendVerificationLink() },
                                        modifier = Modifier.fillMaxWidth(),
                                        testTag = "auth_verify_resend_btn"
                                    )

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        TextButton(
                                            onClick = { onAuthSuccess() },
                                            enabled = !isLoading,
                                            modifier = Modifier.testTag("auth_verify_later_btn")
                                        ) {
                                            Text(
                                                text = "Verify Later in Account",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = PinkSoft
                                            )
                                        }
                                        TextButton(
                                            onClick = {
                                                signOut(credentialManager, scope) {
                                                    verificationInput = ""
                                                    switchToStage(AuthStage.LOGIN)
                                                }
                                            },
                                            enabled = !isLoading,
                                            modifier = Modifier.testTag("auth_verify_signout_btn")
                                        ) {
                                            Text(
                                                text = "Use Another Account",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = RoseMuted
                                            )
                                        }
                                    }
                                }
                            } else {
                                val isCreate = formStage == AuthStage.CREATE_ACCOUNT
                                Column(
                                    modifier = Modifier.padding(20.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                // Heading & Subtitle matching Reference Screenshots 1 & 2 in Dark Rose Theme
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = if (isCreate) "Create Account" else "Welcome Back",
                                            style = MaterialTheme.typography.headlineMedium.copy(
                                                fontWeight = FontWeight.Bold
                                            ),
                                            color = TextPrimary
                                        )
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = if (isCreate) "Start your journey together" else "Good to see you again",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = TextSecondary
                                            )
                                            Icon(
                                                imageVector = Icons.Rounded.Favorite,
                                                contentDescription = null,
                                                tint = PinkPrimary,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    }
                                    StatusPill(
                                        text = if (isCreate) "New Couple" else "Encrypted",
                                        tone = if (isCreate) PillTone.ROSE else PillTone.GREEN
                                    )
                                }

                                AnimatedVisibility(visible = errorMessage != null) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.errorContainer,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("auth_error_banner")
                                    ) {
                                        Text(
                                            text = errorMessage.orEmpty(),
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.padding(12.dp)
                                        )
                                    }
                                }

                                AnimatedVisibility(visible = infoMessage != null) {
                                    Surface(
                                        color = PinkMutedFill,
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, GreenActive.copy(alpha = 0.6f)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = infoMessage.orEmpty(),
                                            color = GreenActive,
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.padding(12.dp)
                                        )
                                    }
                                }

                                if (isCreate) {
                                    OutlinedTextField(
                                        value = fullName,
                                        onValueChange = { fullName = it },
                                        label = { Text("Your name") },
                                        leadingIcon = {
                                            Icon(Icons.Rounded.Person, contentDescription = null, tint = PinkPrimary)
                                        },
                                        singleLine = true,
                                        enabled = !isLoading,
                                        shape = RoundedCornerShape(16.dp),
                                        colors = fieldColors,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("auth_name_input")
                                    )
                                }

                                OutlinedTextField(
                                    value = email,
                                    onValueChange = { email = it },
                                    label = { Text(if (isCreate) "Email address" else "Email") },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.Email, contentDescription = null, tint = PinkPrimary)
                                    },
                                    singleLine = true,
                                    enabled = !isLoading,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                    shape = RoundedCornerShape(16.dp),
                                    colors = fieldColors,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("auth_email_input")
                                )

                                OutlinedTextField(
                                    value = password,
                                    onValueChange = { password = it },
                                    label = { Text("Password") },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.Lock, contentDescription = null, tint = PinkPrimary)
                                    },
                                    trailingIcon = {
                                        IconButton(onClick = { showPassword = !showPassword }) {
                                            Icon(
                                                imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                contentDescription = if (showPassword) "Hide password" else "Show password",
                                                tint = RoseMuted
                                            )
                                        }
                                    },
                                    singleLine = true,
                                    enabled = !isLoading,
                                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                    shape = RoundedCornerShape(16.dp),
                                    colors = fieldColors,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("auth_password_input")
                                )

                                if (isCreate) {
                                    OutlinedTextField(
                                        value = confirmPassword,
                                        onValueChange = { confirmPassword = it },
                                        label = { Text("Confirm password") },
                                        leadingIcon = {
                                            Icon(Icons.Rounded.Lock, contentDescription = null, tint = PinkPrimary)
                                        },
                                        trailingIcon = {
                                            IconButton(onClick = { showConfirmPassword = !showConfirmPassword }) {
                                                Icon(
                                                    imageVector = if (showConfirmPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                    contentDescription = if (showConfirmPassword) "Hide confirm password" else "Show confirm password",
                                                    tint = RoseMuted
                                                )
                                            }
                                        },
                                        singleLine = true,
                                        enabled = !isLoading,
                                        visualTransformation = if (showConfirmPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                        shape = RoundedCornerShape(16.dp),
                                        colors = fieldColors,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("auth_confirm_password_input")
                                    )
                                } else {
                                    // Keep me signed in + Forgot password? row
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable(enabled = !isLoading) {
                                                    saveKeepSignedInPref(!keepSignedIn)
                                                }
                                                .padding(end = 6.dp)
                                        ) {
                                            Checkbox(
                                                checked = keepSignedIn,
                                                onCheckedChange = { saveKeepSignedInPref(it) },
                                                enabled = !isLoading,
                                                colors = CheckboxDefaults.colors(
                                                    checkedColor = PinkPrimary,
                                                    uncheckedColor = RoseMuted,
                                                    checkmarkColor = Color.White
                                                ),
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .testTag("auth_keep_signed_in_checkbox")
                                            )
                                            Text(
                                                text = "Keep me signed in",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = TextSecondary
                                            )
                                        }

                                        TextButton(
                                            onClick = { sendResetEmail() },
                                            enabled = !isLoading,
                                            modifier = Modifier.testTag("auth_forgot_password_btn")
                                        ) {
                                            Text(
                                                text = "Forgot password?",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = PinkPrimary
                                            )
                                        }
                                    }
                                }

                                GradientPinkButton(
                                    text = when {
                                        isLoading -> if (isCreate) "Creating Account..." else "Signing In..."
                                        isCreate -> "Create Account"
                                        else -> "Log In"
                                    },
                                    enabled = !isLoading,
                                    onClick = { submitEmailPassword() },
                                    testTag = "auth_email_submit_btn"
                                )

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    HorizontalDivider(color = DividerWine, modifier = Modifier.weight(1f))
                                    Text(
                                        text = "or continue with",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = RoseMuted
                                    )
                                    HorizontalDivider(color = DividerWine, modifier = Modifier.weight(1f))
                                }

                                // Google + Facebook (NO Apple Login!)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    // Google Sign-In Button
                                    Button(
                                        onClick = {
                                            errorMessage = null
                                            infoMessage = null
                                            saveKeepSignedInPref(true)
                                            isLoading = true
                                            onGoogleSignInClicked(
                                                context = context,
                                                credentialManager = credentialManager,
                                                onAuthSuccess = {
                                                    isLoading = false
                                                    onAuthSuccess()
                                                },
                                                onAuthError = { msg ->
                                                    isLoading = false
                                                    errorMessage = msg
                                                },
                                                scope = scope,
                                                onAuthCancelled = {
                                                    isLoading = false
                                                }
                                            )
                                        },
                                        enabled = !isLoading,
                                        shape = RoundedCornerShape(16.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = BgSurfaceElevated,
                                            contentColor = TextPrimary
                                        ),
                                        border = BorderStroke(1.dp, BorderRose),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(52.dp)
                                            .minimumInteractiveComponentSize()
                                            .testTag("google_sign_in_button")
                                    ) {
                                        if (isLoading) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                color = PinkPrimary,
                                                strokeWidth = 2.2.dp
                                            )
                                        } else {
                                            GoogleMarkCanvas(modifier = Modifier.size(20.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                text = "Google",
                                                style = MaterialTheme.typography.labelLarge.copy(
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            )
                                        }
                                    }

                                    // Facebook Sign-In Button
                                    Button(
                                        onClick = {
                                            errorMessage = null
                                            infoMessage = null
                                            saveKeepSignedInPref(true)
                                            isLoading = true
                                            onFacebookSignInClicked(
                                                context = context,
                                                callbackManager = fbCallbackManager,
                                                onAuthError = { msg ->
                                                    isLoading = false
                                                    errorMessage = msg
                                                }
                                            )
                                        },
                                        enabled = !isLoading,
                                        shape = RoundedCornerShape(16.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = BgSurfaceElevated,
                                            contentColor = TextPrimary
                                        ),
                                        border = BorderStroke(1.dp, BorderRose),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(52.dp)
                                            .minimumInteractiveComponentSize()
                                            .testTag("facebook_sign_in_button")
                                    ) {
                                        if (isLoading) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                color = Color(0xFF1877F2),
                                                strokeWidth = 2.2.dp
                                            )
                                        } else {
                                            FacebookMarkCanvas(modifier = Modifier.size(20.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                text = "Facebook",
                                                style = MaterialTheme.typography.labelLarge.copy(
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            )
                                        }
                                    }
                                }

                                // Bottom switcher link ("Don't have an account? Create one" / "Already have an account? Log In")
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 2.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                        TextButton(
                                            onClick = {
                                                switchToStage(
                                                    if (isCreate) AuthStage.LOGIN else AuthStage.CREATE_ACCOUNT
                                                )
                                            },
                                            enabled = !isLoading,
                                            modifier = Modifier.testTag(
                                                if (isCreate) "auth_switch_to_login" else "auth_switch_to_signup"
                                            )
                                        ) {
                                            Text(
                                                text = buildAnnotatedString {
                                                    withStyle(SpanStyle(color = TextSecondary)) {
                                                        append(
                                                            if (isCreate) "Already have an account? " else "Don't have an account? "
                                                        )
                                                    }
                                                    withStyle(
                                                        SpanStyle(
                                                            color = PinkPrimary,
                                                            fontWeight = FontWeight.SemiBold
                                                        )
                                                    ) {
                                                        append(if (isCreate) "Log In" else "Create one")
                                                    }
                                                },
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
}

@Composable
private fun WelcomeFeatureBadge(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = PinkMutedFill.copy(alpha = 0.78f),
            border = BorderStroke(1.dp, BorderBright.copy(alpha = 0.65f)),
            modifier = Modifier.size(48.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label.replace("\n", " "),
                    tint = PinkPrimary,
                    modifier = Modifier.size(21.dp)
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(lineHeight = 14.sp),
            color = TextSecondary,
            textAlign = TextAlign.Center
        )
    }
}
