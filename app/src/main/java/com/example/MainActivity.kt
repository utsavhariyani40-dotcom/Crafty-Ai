package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.ai.CraftyAiEngine
import com.example.auth.AdminSecurityManager
import com.example.auth.AuthScreen
import com.example.auth.CraftySession
import com.example.auth.SessionPreferences
import com.example.auth.authStateFlow
import com.example.data.CraftyRepository
import com.example.data.GlobalCustomRulesRepository
import com.example.data.local.CraftyLocalDatabase
import com.example.data.local.LocalCraftyRepository
import com.example.firebase.configureAppCheck
import com.example.ui.CraftyApp
import com.example.ui.CraftyViewModel
import com.example.ui.theme.CraftyTheme
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.flowOf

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
    val auth: FirebaseAuth? = remember(context) {
        if (FirebaseApp.getApps(context).isNotEmpty()) Firebase.auth else null
    }
    val currentUser by (auth?.authStateFlow() ?: flowOf(null))
        .collectAsStateWithLifecycle(initialValue = auth?.currentUser)

    var localSession by remember {
        mutableStateOf(SessionPreferences.loadLocalSession(context))
    }

    val firebaseUser = currentUser
    val activeSession: CraftySession? = if (firebaseUser != null) {
        CraftySession.GoogleAccount(
            uid = firebaseUser.uid,
            displayName = firebaseUser.displayName.orEmpty(),
            email = firebaseUser.email.orEmpty()
        )
    } else {
        localSession
    }

    if (activeSession == null) {
        AuthScreen(
            onUsernameContinue = { enteredName ->
                localSession = SessionPreferences.saveUsernameSession(context, enteredName)
            },
            onGuestContinue = {
                localSession = SessionPreferences.saveGuestSession(context)
            },
            onGoogleAuthSuccess = { /* AuthStateListener drives transition automatically */ }
        )
    } else {
        key(activeSession.profileKey) {
            val craftyViewModel: CraftyViewModel = viewModel(
                key = activeSession.profileKey,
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
                        when (activeSession) {
                            is CraftySession.GoogleAccount -> {
                                val db = checkNotNull(firestoreDb)
                                CraftyViewModel(
                                    repository = CraftyRepository(db = db),
                                    globalRulesRepository = globalRulesRepo,
                                    adminSecurityManager = adminSecurity,
                                    aiEngine = CraftyAiEngine(),
                                    sessionId = activeSession.uid
                                )
                            }
                            is CraftySession.Username, CraftySession.Guest -> {
                                CraftyViewModel(
                                    repository = LocalCraftyRepository(
                                        dao = localDao,
                                        profileKey = activeSession.profileKey
                                    ),
                                    globalRulesRepository = globalRulesRepo,
                                    adminSecurityManager = adminSecurity,
                                    aiEngine = CraftyAiEngine(),
                                    sessionId = activeSession.profileKey
                                )
                            }
                        }
                    }
                }
            )
            CraftyApp(
                viewModel = craftyViewModel,
                session = activeSession,
                onSwitchLocalProfile = {
                    SessionPreferences.clearLocalSession(context)
                    localSession = null
                }
            )
        }
    }
}
