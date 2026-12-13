package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.ai.CraftyAiEngine
import com.example.auth.AdminSecurityManager
import com.example.auth.AdminSignInError
import com.example.auth.AuthScreen
import com.example.auth.CraftySession
import com.example.auth.SessionPreferences
import com.example.auth.authStateFlow
import com.example.auth.onAdminGoogleSignInClicked
import com.example.auth.signOutAdminGoogle
import com.example.data.GlobalCustomRulesRepository
import com.example.data.local.CraftyLocalDatabase
import com.example.data.local.LocalCraftyRepository
import com.example.firebase.configureAppCheck
import com.example.ui.CraftyApp
import com.example.ui.CraftyViewModel
import com.example.ui.CustomRulesScreen
import com.example.ui.theme.CraftyTheme
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.flowOf

private enum class AppScreenRoute {
    WELCOME,
    CHAT,
    ADMIN_PANEL
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before any UI or Firebase operations.
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            CraftyTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AppContent()
                }
            }
        }
    }
}

@Composable
fun AppContent() {
    val context = LocalContext.current
    var currentRoute by rememberSaveable {
        val initial = if (SessionPreferences.loadLocalSession(context) != null) {
            AppScreenRoute.CHAT
        } else {
            AppScreenRoute.WELCOME
        }
        mutableStateOf(initial)
    }

    val guestSession = CraftySession.Guest
    val craftyViewModel: CraftyViewModel = viewModel(
        key = guestSession.profileKey,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val hasFirebase = FirebaseApp.getApps(app).isNotEmpty()
                val firestoreDb = if (hasFirebase) {
                    FirebaseFirestore.getInstance(app.getString(R.string.firestore_database_id))
                } else {
                    null
                }
                val firebaseAuth = if (hasFirebase) Firebase.auth else null
                val localDao = CraftyLocalDatabase.getInstance(app).localCraftyDao()
                val globalRulesRepo = GlobalCustomRulesRepository(
                    db = firestoreDb,
                    auth = firebaseAuth,
                    cacheDao = localDao
                )
                val adminSecurity = AdminSecurityManager(
                    context = app,
                    db = firestoreDb,
                    auth = firebaseAuth
                )
                CraftyViewModel(
                    repository = LocalCraftyRepository(
                        dao = localDao,
                        profileKey = guestSession.profileKey
                    ),
                    globalRulesRepository = globalRulesRepo,
                    adminSecurityManager = adminSecurity,
                    aiEngine = CraftyAiEngine(),
                    sessionId = guestSession.profileKey
                )
            }
        }
    )

    when (currentRoute) {
        AppScreenRoute.WELCOME -> {
            AuthScreen(
                onGuestContinue = {
                    SessionPreferences.saveGuestSession(context)
                    currentRoute = AppScreenRoute.CHAT
                },
                onOpenAdminPanel = {
                    craftyViewModel.refreshAdminState()
                    currentRoute = AppScreenRoute.ADMIN_PANEL
                }
            )
        }

        AppScreenRoute.CHAT -> {
            CraftyApp(
                viewModel = craftyViewModel,
                onExitGuest = {
                    SessionPreferences.clearLocalSession(context)
                    currentRoute = AppScreenRoute.WELCOME
                }
            )
        }

        AppScreenRoute.ADMIN_PANEL -> {
            AdminPanelScreen(
                viewModel = craftyViewModel,
                onBack = {
                    craftyViewModel.lockAdmin()
                    currentRoute = AppScreenRoute.WELCOME
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AdminPanelScreen(
    viewModel: CraftyViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val firebaseAuth = remember(context) {
        if (FirebaseApp.getApps(context).isNotEmpty()) Firebase.auth else null
    }
    val firebaseUser by remember(firebaseAuth) {
        firebaseAuth?.authStateFlow() ?: flowOf(null)
    }.collectAsStateWithLifecycle(initialValue = firebaseAuth?.currentUser)

    val rulesState by viewModel.customRulesState.collectAsStateWithLifecycle()
    val adminLockState by viewModel.adminLockState.collectAsStateWithLifecycle()
    val isVerifyingAdmin by viewModel.isVerifyingAdmin.collectAsStateWithLifecycle()
    val adminAuthError by viewModel.adminAuthError.collectAsStateWithLifecycle()
    val isSavingRule by viewModel.isSavingRule.collectAsStateWithLifecycle()
    val isPublishingLocalRules by viewModel.isPublishingLocalRules.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()

    var isSyncingGoogle by remember { mutableStateOf(false) }
    var googleSyncError by remember { mutableStateOf<AdminSignInError?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(firebaseUser?.uid) {
        viewModel.onAdminGoogleAuthStateChanged()
    }

    LaunchedEffect(statusMessage) {
        val msg = statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeStatusMessage()
        }
    }

    BackHandler(onBack = onBack)

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "Admin Panel",
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("admin_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back to welcome screen"
                        )
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        CustomRulesScreen(
            rulesState = rulesState,
            adminLockState = adminLockState,
            isVerifyingAdmin = isVerifyingAdmin,
            adminAuthError = adminAuthError,
            isSavingRule = isSavingRule,
            isSyncingGoogle = isSyncingGoogle,
            googleSyncError = googleSyncError,
            isPublishingLocalRules = isPublishingLocalRules,
            onUnlockWithPassword = viewModel::unlockAdmin,
            onSetupPassword = viewModel::setupAdminPassword,
            onChangePassword = viewModel::changeAdminPassword,
            onLockAdmin = viewModel::lockAdmin,
            onRetryAdminCheck = viewModel::refreshAdminState,
            onClearAdminError = viewModel::clearAdminError,
            onConnectGoogleAdmin = {
                if (!isSyncingGoogle) {
                    isSyncingGoogle = true
                    googleSyncError = null
                    onAdminGoogleSignInClicked(
                        context = context,
                        credentialManager = credentialManager,
                        onAuthSuccess = {
                            isSyncingGoogle = false
                            googleSyncError = null
                            viewModel.onAdminGoogleAuthStateChanged()
                            val email = firebaseAuth?.currentUser?.email
                            if (email.equals("hariyaniutsav213@gmail.com", ignoreCase = true)) {
                                viewModel.reportAdminStatus("Live global cloud sync active")
                            } else {
                                viewModel.reportAdminStatus("Signed in as $email — switch to hariyaniutsav213@gmail.com for cloud sync")
                            }
                        },
                        onAuthError = { error ->
                            isSyncingGoogle = false
                            googleSyncError = error
                        },
                        onAuthCancelled = {
                            isSyncingGoogle = false
                            viewModel.reportAdminStatus("Google sign-in cancelled")
                        },
                        scope = coroutineScope
                    )
                }
            },
            onDisconnectGoogleAdmin = {
                if (!isSyncingGoogle) {
                    isSyncingGoogle = true
                    googleSyncError = null
                    signOutAdminGoogle(
                        credentialManager = credentialManager,
                        scope = coroutineScope,
                        onSignOutComplete = {
                            isSyncingGoogle = false
                            viewModel.onAdminGoogleAuthStateChanged()
                            viewModel.reportAdminStatus("Google Admin disconnected")
                        }
                    )
                }
            },
            onPublishLocalRules = viewModel::publishLocalRulesToCloud,
            onDismissGoogleSyncError = { googleSyncError = null },
            onSaveRule = viewModel::saveRule,
            onToggleRule = viewModel::toggleRule,
            onDeleteRule = viewModel::deleteRule,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
        )
    }
}
