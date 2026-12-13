package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.QuestionAnswer
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.QuestionAnswer
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.auth.CraftySession
import com.example.auth.onGoogleSignInClicked
import com.example.auth.signOut
import com.example.data.UiState
import kotlinx.coroutines.launch

enum class CraftyTab {
    CHAT,
    RULES
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CraftyApp(
    viewModel: CraftyViewModel,
    session: CraftySession,
    onSwitchLocalProfile: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager by remember(context) { lazy { CredentialManager.create(context) } }

    val rulesState by viewModel.customRulesState.collectAsStateWithLifecycle()
    val messagesState by viewModel.messagesState.collectAsStateWithLifecycle()
    val adminLockState by viewModel.adminLockState.collectAsStateWithLifecycle()
    val isVerifyingAdmin by viewModel.isVerifyingAdmin.collectAsStateWithLifecycle()
    val adminAuthError by viewModel.adminAuthError.collectAsStateWithLifecycle()
    val streamingReply by viewModel.streamingReply.collectAsStateWithLifecycle()
    val isGenerating by viewModel.isGenerating.collectAsStateWithLifecycle()
    val aiError by viewModel.aiError.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val isSavingRule by viewModel.isSavingRule.collectAsStateWithLifecycle()

    var selectedTab by rememberSaveable { mutableStateOf(CraftyTab.CHAT) }
    var showClearChatDialog by remember { mutableStateOf(false) }
    var showAccountMenu by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(selectedTab, session.profileKey) {
        if (selectedTab == CraftyTab.RULES) {
            viewModel.refreshAdminState()
        }
    }

    LaunchedEffect(statusMessage) {
        val msg = statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeStatusMessage()
        }
    }

    BackHandler(enabled = selectedTab != CraftyTab.CHAT) {
        selectedTab = CraftyTab.CHAT
    }

    val customRules = (rulesState as? UiState.Success)?.data ?: emptyList()
    val activeRulesCount = customRules.count { it.enabled }
    val hasMessages = (messagesState as? UiState.Success)?.data?.isNotEmpty() == true
    val density = LocalDensity.current
    var useNavigationRail by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { size ->
                val isWide = with(density) { size.width.toDp() >= 600.dp }
                if (useNavigationRail != isWide) {
                    useNavigationRail = isWide
                }
            }
    ) {

        Scaffold(
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.img_crafty_emblem_1797169007130),
                                contentDescription = "Crafty icon",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                            )
                            Text(
                                text = stringResource(id = R.string.app_name),
                                style = MaterialTheme.typography.titleLarge
                            )
                        }
                    },
                    actions = {
                        if (selectedTab == CraftyTab.CHAT && hasMessages) {
                            IconButton(
                                onClick = { showClearChatDialog = true },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("clear_chat_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteSweep,
                                    contentDescription = "Clear chat history"
                                )
                            }
                        }
                        IconButton(
                            onClick = { showAccountMenu = true },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("account_menu_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AccountCircle,
                                contentDescription = "Profile menu"
                            )
                        }
                        DropdownMenu(
                            expanded = showAccountMenu,
                            onDismissRequest = { showAccountMenu = false }
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = session.displayLabel,
                                    style = MaterialTheme.typography.titleSmall
                                )
                                val subtitle = when (session) {
                                    is CraftySession.GoogleAccount -> session.email
                                    is CraftySession.Username -> "Local profile on this device"
                                    CraftySession.Guest -> "Guest mode (saved on device)"
                                }
                                if (subtitle.isNotBlank()) {
                                    Text(
                                        text = subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            HorizontalDivider()
                            if (session is CraftySession.GoogleAccount) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(id = R.string.sign_out)) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.ExitToApp,
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        showAccountMenu = false
                                        signOut(credentialManager = credentialManager, scope = scope)
                                    }
                                )
                            } else {
                                DropdownMenuItem(
                                    text = { Text(stringResource(id = R.string.sign_in_with_google)) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.AccountCircle,
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        showAccountMenu = false
                                        onGoogleSignInClicked(
                                            context = context,
                                            credentialManager = credentialManager,
                                            onAuthSuccess = {
                                                scope.launch {
                                                    snackbarHostState.showSnackbar("Signed in with Google")
                                                }
                                            },
                                            onAuthError = { msg ->
                                                scope.launch {
                                                    snackbarHostState.showSnackbar(msg)
                                                }
                                            },
                                            scope = scope,
                                            onAuthCancelled = {
                                                scope.launch {
                                                    snackbarHostState.showSnackbar(
                                                        "Google Sign-In did not complete. Username, Guest, and Password Admin still work!"
                                                    )
                                                }
                                            }
                                        )
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(id = R.string.switch_profile)) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.SwapHoriz,
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        showAccountMenu = false
                                        onSwitchLocalProfile()
                                    }
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
            },
            bottomBar = {
                if (!useNavigationRail) {
                    NavigationBar(
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        NavigationBarItem(
                            selected = selectedTab == CraftyTab.CHAT,
                            onClick = { selectedTab = CraftyTab.CHAT },
                            icon = {
                                Icon(
                                    imageVector = if (selectedTab == CraftyTab.CHAT) {
                                        Icons.Rounded.AutoAwesome
                                    } else {
                                        Icons.Outlined.AutoAwesome
                                    },
                                    contentDescription = stringResource(id = R.string.tab_chat)
                                )
                            },
                            label = { Text(stringResource(id = R.string.tab_chat)) },
                            modifier = Modifier.testTag("nav_chat_tab")
                        )
                        NavigationBarItem(
                            selected = selectedTab == CraftyTab.RULES,
                            onClick = { selectedTab = CraftyTab.RULES },
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (activeRulesCount > 0) {
                                            Badge { Text("$activeRulesCount") }
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (selectedTab == CraftyTab.RULES) {
                                            Icons.Rounded.QuestionAnswer
                                        } else {
                                            Icons.Outlined.QuestionAnswer
                                        },
                                        contentDescription = stringResource(id = R.string.tab_custom_qa)
                                    )
                                }
                            },
                            label = { Text(stringResource(id = R.string.tab_custom_qa)) },
                            modifier = Modifier.testTag("nav_rules_tab")
                        )
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
            ) {
                if (useNavigationRail) {
                    NavigationRail(
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        Spacer(modifier = Modifier.size(12.dp))
                        NavigationRailItem(
                            selected = selectedTab == CraftyTab.CHAT,
                            onClick = { selectedTab = CraftyTab.CHAT },
                            icon = {
                                Icon(
                                    imageVector = if (selectedTab == CraftyTab.CHAT) {
                                        Icons.Rounded.AutoAwesome
                                    } else {
                                        Icons.Outlined.AutoAwesome
                                    },
                                    contentDescription = stringResource(id = R.string.tab_chat)
                                )
                            },
                            label = { Text(stringResource(id = R.string.tab_chat)) }
                        )
                        NavigationRailItem(
                            selected = selectedTab == CraftyTab.RULES,
                            onClick = { selectedTab = CraftyTab.RULES },
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (activeRulesCount > 0) {
                                            Badge { Text("$activeRulesCount") }
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (selectedTab == CraftyTab.RULES) {
                                            Icons.Rounded.QuestionAnswer
                                        } else {
                                            Icons.Outlined.QuestionAnswer
                                        },
                                        contentDescription = stringResource(id = R.string.tab_custom_qa)
                                    )
                                }
                            },
                            label = { Text(stringResource(id = R.string.tab_custom_qa)) }
                        )
                    }
                }

                when (selectedTab) {
                    CraftyTab.CHAT -> {
                        ChatScreen(
                            messagesState = messagesState,
                            customRules = customRules,
                            streamingReply = streamingReply,
                            isGenerating = isGenerating,
                            aiError = aiError,
                            onSendMessage = viewModel::sendMessage,
                            onRetry = viewModel::retryLastFailedPrompt,
                            onDismissError = viewModel::dismissAiError,
                            onOpenCustomRules = { selectedTab = CraftyTab.RULES },
                            onCopyText = {
                                scope.launch {
                                    snackbarHostState.showSnackbar("Copied to clipboard")
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    CraftyTab.RULES -> {
                        CustomRulesScreen(
                            rulesState = rulesState,
                            adminLockState = adminLockState,
                            isVerifyingAdmin = isVerifyingAdmin,
                            adminAuthError = adminAuthError,
                            isSavingRule = isSavingRule,
                            onUnlockWithPassword = viewModel::unlockAdmin,
                            onSetupPassword = viewModel::setupAdminPassword,
                            onChangePassword = viewModel::changeAdminPassword,
                            onLockAdmin = viewModel::lockAdmin,
                            onAdminSignInClick = {
                                onGoogleSignInClicked(
                                    context = context,
                                    credentialManager = credentialManager,
                                    onAuthSuccess = {
                                        viewModel.refreshAdminState()
                                    },
                                    onAuthError = { msg ->
                                        scope.launch {
                                            snackbarHostState.showSnackbar(msg)
                                        }
                                    },
                                    scope = scope,
                                    onAuthCancelled = {
                                        scope.launch {
                                            snackbarHostState.showSnackbar(
                                                "Google Sign-In did not complete. Password-only Admin works without Google ID."
                                            )
                                        }
                                    }
                                )
                            },
                            onSwitchAdminAccountClick = {
                                signOut(
                                    credentialManager = credentialManager,
                                    scope = scope,
                                    onSignOutComplete = {
                                        viewModel.refreshAdminState()
                                    }
                                )
                            },
                            onRetryAdminCheck = viewModel::refreshAdminState,
                            onClearAdminError = viewModel::clearAdminError,
                            onSaveRule = viewModel::saveRule,
                            onToggleRule = viewModel::toggleRule,
                            onDeleteRule = viewModel::deleteRule,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }

    if (showClearChatDialog) {
        AlertDialog(
            onDismissRequest = { showClearChatDialog = false },
            title = { Text(stringResource(id = R.string.clear_chat_title)) },
            text = { Text(stringResource(id = R.string.clear_chat_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        showClearChatDialog = false
                        viewModel.clearChatHistory()
                    }
                ) {
                    Text("Clear")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearChatDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
