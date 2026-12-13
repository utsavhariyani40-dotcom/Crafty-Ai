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
import com.example.auth.AuthScreen
import com.example.auth.CraftySession
import com.example.auth.SessionPreferences
import com.example.auth.authStateFlow
import com.example.data.CraftyRepository
import com.example.data.local.CraftyLocalDatabase
import com.example.data.local.LocalCraftyRepository
import com.example.firebase.configureAppCheck
import com.example.ui.CraftyApp
import com.example.ui.CraftyViewModel
import com.example.ui.theme.CraftyTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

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
fun AppContent(auth: FirebaseAuth = remember { Firebase.auth }) {
    val context = LocalContext.current
    val currentUser by auth.authStateFlow()
        .collectAsStateWithLifecycle(initialValue = auth.currentUser)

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
                        when (activeSession) {
                            is CraftySession.GoogleAccount -> {
                                val databaseId = app.getString(R.string.firestore_database_id)
                                val db = FirebaseFirestore.getInstance(databaseId)
                                CraftyViewModel(
                                    repository = CraftyRepository(db = db),
                                    aiEngine = CraftyAiEngine(),
                                    sessionId = activeSession.uid
                                )
                            }
                            is CraftySession.Username, CraftySession.Guest -> {
                                val dao = CraftyLocalDatabase.getInstance(app).localCraftyDao()
                                CraftyViewModel(
                                    repository = LocalCraftyRepository(
                                        dao = dao,
                                        profileKey = activeSession.profileKey
                                    ),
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
