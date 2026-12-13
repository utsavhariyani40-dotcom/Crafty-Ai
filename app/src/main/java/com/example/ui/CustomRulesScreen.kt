package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.QuestionAnswer
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ai.BUILTIN_CREATOR_AUTHOR
import com.example.ai.BUILTIN_CREATOR_RULE
import com.example.auth.AdminSignInError
import com.example.data.AdminLockState
import com.example.data.AdminSyncStatus
import com.example.data.CustomRule
import com.example.data.LOCAL_ADMIN_AUTHOR
import com.example.data.RuleMatchMode
import com.example.data.UiState

@Composable
fun CustomRulesScreen(
    rulesState: UiState<List<CustomRule>>,
    adminLockState: AdminLockState,
    isVerifyingAdmin: Boolean,
    adminAuthError: String?,
    isSavingRule: Boolean,
    isSyncingGoogle: Boolean,
    googleSyncError: AdminSignInError?,
    isPublishingLocalRules: Boolean,
    onUnlockWithPassword: (String) -> Unit,
    onSetupPassword: (String, String) -> Unit,
    onChangePassword: (current: String, newPass: String, confirm: String, onComplete: (Boolean) -> Unit) -> Unit,
    onLockAdmin: () -> Unit,
    onRetryAdminCheck: () -> Unit,
    onClearAdminError: () -> Unit,
    onConnectGoogleAdmin: () -> Unit,
    onDisconnectGoogleAdmin: () -> Unit,
    onPublishLocalRules: () -> Unit,
    onDismissGoogleSyncError: () -> Unit,
    onSaveRule: (
        editingId: String?,
        question: String,
        answer: String,
        matchMode: RuleMatchMode,
        enabled: Boolean,
        onComplete: (Boolean) -> Unit
    ) -> Unit,
    onToggleRule: (String, Boolean) -> Unit,
    onDeleteRule: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (adminLockState !is AdminLockState.Unlocked) {
        AdminLockGate(
            lockState = adminLockState,
            isVerifying = isVerifyingAdmin,
            errorMessage = adminAuthError,
            onUnlockWithPassword = onUnlockWithPassword,
            onSetupPassword = onSetupPassword,
            onRetryAdminCheck = onRetryAdminCheck,
            onClearError = onClearAdminError,
            modifier = modifier.fillMaxSize()
        )
        return
    }

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showEditor by rememberSaveable { mutableStateOf(false) }
    var editingRuleId by rememberSaveable { mutableStateOf<String?>(null) }
    var draftQuestion by rememberSaveable { mutableStateOf("") }
    var draftAnswer by rememberSaveable { mutableStateOf("") }
    var draftMatchMode by rememberSaveable { mutableStateOf(RuleMatchMode.SMART) }
    var draftEnabled by rememberSaveable { mutableStateOf(true) }
    var pendingDeleteRule by remember { mutableStateOf<CustomRule?>(null) }
    var showChangePasswordDialog by remember { mutableStateOf(false) }

    fun openAddDialog(prefillQuestion: String = "", prefillAnswer: String = "") {
        editingRuleId = null
        draftQuestion = prefillQuestion
        draftAnswer = prefillAnswer
        draftMatchMode = RuleMatchMode.SMART
        draftEnabled = true
        showEditor = true
    }

    fun openEditDialog(rule: CustomRule) {
        editingRuleId = rule.id
        draftQuestion = rule.question
        draftAnswer = rule.answer
        draftMatchMode = rule.parsedMatchMode()
        draftEnabled = rule.enabled
        showEditor = true
    }

    Box(modifier = modifier.fillMaxSize()) {
        when (rulesState) {
            is UiState.Loading -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }

            is UiState.Error -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        )
                    ) {
                        Column(modifier = Modifier.padding(20.dp)) {
                            Text(
                                text = "Couldn't load Global Custom Q&As",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = rulesState.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }

            is UiState.Success -> {
                val allRules = rulesState.data
                val localRulesCount = remember(allRules) {
                    allRules.count { it.authorUid == LOCAL_ADMIN_AUTHOR }
                }
                val combinedRules = remember(allRules) {
                    allRules + BUILTIN_CREATOR_RULE
                }
                val filteredRules = remember(combinedRules, searchQuery) {
                    val q = searchQuery.trim()
                    if (q.isEmpty()) {
                        combinedRules
                    } else {
                        combinedRules.filter {
                            it.question.contains(q, ignoreCase = true) ||
                                it.answer.contains(q, ignoreCase = true)
                        }
                    }
                }

                LazyColumn(
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 12.dp,
                        bottom = 96.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item(key = "admin_unlocked_banner") {
                        AdminUnlockedBanner(
                            syncStatus = adminLockState.syncStatus,
                            onLock = onLockAdmin,
                            onChangePassword = {
                                onClearAdminError()
                                showChangePasswordDialog = true
                            }
                        )
                    }

                    item(key = "cloud_sync_card") {
                        CloudSyncCard(
                            syncStatus = adminLockState.syncStatus,
                            localRulesCount = localRulesCount,
                            isSyncingGoogle = isSyncingGoogle,
                            googleSyncError = googleSyncError,
                            isPublishingLocalRules = isPublishingLocalRules,
                            onConnectGoogleAdmin = onConnectGoogleAdmin,
                            onDisconnectGoogleAdmin = onDisconnectGoogleAdmin,
                            onPublishLocalRules = onPublishLocalRules,
                            onDismissError = onDismissGoogleSyncError
                        )
                    }

                    item(key = "summary_header") {
                        RulesSummaryBanner(
                            totalCount = allRules.size,
                            activeCount = allRules.count { it.enabled },
                            isCloudSynced = adminLockState.isCloudSynced
                        )
                    }

                    if (allRules.isNotEmpty()) {
                        item(key = "search_bar") {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("Search questions or answers…") },
                                leadingIcon = {
                                    Icon(Icons.Rounded.Search, contentDescription = null)
                                },
                                trailingIcon = {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { searchQuery = "" }) {
                                            Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("rules_search_input")
                            )
                        }
                    }

                    if (filteredRules.isEmpty()) {
                        item(key = "no_search_matches") {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "No custom Q&As match \"$searchQuery\".",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(20.dp)
                                )
                            }
                        }
                    } else {
                        items(
                            items = filteredRules,
                            key = { it.id.ifEmpty { it.hashCode().toString() } }
                        ) { rule ->
                            CustomRuleCard(
                                rule = rule,
                                onToggle = { enabled -> onToggleRule(rule.id, enabled) },
                                onEdit = { openEditDialog(rule) },
                                onDelete = { pendingDeleteRule = rule }
                            )
                        }
                    }

                    if (allRules.isEmpty()) {
                        item(key = "empty_custom_rules_helper") {
                            EmptyRulesHelperCard(
                                onAddCustomRule = { openAddDialog() },
                                onUseExampleTemplate = {
                                    openAddDialog(
                                        prefillQuestion = "What is this app used for?",
                                        prefillAnswer = ""
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }

        ExtendedFloatingActionButton(
            onClick = { openAddDialog() },
            icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
            text = { Text(stringResource(id = R.string.add_custom_qa)) },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("add_rule_fab")
        )
    }

    if (showEditor) {
        AddEditRuleDialog(
            isEditing = !editingRuleId.isNullOrBlank(),
            question = draftQuestion,
            answer = draftAnswer,
            matchMode = draftMatchMode,
            enabled = draftEnabled,
            isSaving = isSavingRule,
            onQuestionChange = { draftQuestion = it.take(300) },
            onAnswerChange = { draftAnswer = it.take(2000) },
            onMatchModeChange = { draftMatchMode = it },
            onDismiss = { if (!isSavingRule) showEditor = false },
            onSave = {
                onSaveRule(
                    editingRuleId,
                    draftQuestion,
                    draftAnswer,
                    draftMatchMode,
                    draftEnabled
                ) { success ->
                    if (success) {
                        showEditor = false
                    }
                }
            }
        )
    }

    if (showChangePasswordDialog) {
        ChangeAdminPasswordDialog(
            isSaving = isVerifyingAdmin,
            errorMessage = adminAuthError,
            onDismiss = {
                if (!isVerifyingAdmin) {
                    onClearAdminError()
                    showChangePasswordDialog = false
                }
            },
            onConfirm = { current, newPass, confirm ->
                onChangePassword(current, newPass, confirm) { success ->
                    if (success) {
                        showChangePasswordDialog = false
                    }
                }
            }
        )
    }

    val toDelete = pendingDeleteRule
    if (toDelete != null) {
        AlertDialog(
            onDismissRequest = { pendingDeleteRule = null },
            title = { Text("Delete Global Q&A?") },
            text = {
                Text("This will remove \"${toDelete.question}\" for all users.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteRule(toDelete.id)
                        pendingDeleteRule = null
                    }
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteRule = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun AdminLockGate(
    lockState: AdminLockState,
    isVerifying: Boolean,
    errorMessage: String?,
    onUnlockWithPassword: (String) -> Unit,
    onSetupPassword: (String, String) -> Unit,
    onRetryAdminCheck: () -> Unit,
    onClearError: () -> Unit,
    modifier: Modifier = Modifier
) {
    var password by rememberSaveable { mutableStateOf("") }
    var confirmPassword by rememberSaveable { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer
            ),
            shape = MaterialTheme.shapes.large,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .widthIn(max = 440.dp)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.size(64.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = when (lockState) {
                                is AdminLockState.NeedsInitialSetup -> Icons.Rounded.AdminPanelSettings
                                else -> Icons.Rounded.Lock
                            },
                            contentDescription = "Admin lock",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }

                Text(
                    text = when (lockState) {
                        is AdminLockState.NeedsInitialSetup -> "Set Admin Password"
                        else -> "Admin Only — Custom Q&A"
                    },
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = "Only the admin can add, edit, or delete Custom Q&A rules with the admin password. No Google account is required.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                if (!errorMessage.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = errorMessage,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                when (lockState) {
                    is AdminLockState.Checking,
                    is AdminLockState.RequiresAdminSignIn,
                    is AdminLockState.WrongAccount -> {
                        CircularProgressIndicator(modifier = Modifier.padding(vertical = 8.dp))
                        Text(
                            text = "Checking admin access…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    is AdminLockState.NeedsInitialSetup -> {
                        OutlinedTextField(
                            value = password,
                            onValueChange = {
                                password = it
                                onClearError()
                            },
                            label = { Text("Admin Password") },
                            singleLine = true,
                            visualTransformation = if (passwordVisible) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            trailingIcon = {
                                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                    Icon(
                                        imageVector = if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = if (passwordVisible) "Hide password" else "Show password"
                                    )
                                }
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Next
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("admin_setup_password_input")
                        )
                        OutlinedTextField(
                            value = confirmPassword,
                            onValueChange = {
                                confirmPassword = it
                                onClearError()
                            },
                            label = { Text("Confirm Password") },
                            singleLine = true,
                            visualTransformation = if (passwordVisible) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    if (!isVerifying) onSetupPassword(password, confirmPassword)
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("admin_setup_confirm_input")
                        )
                        Button(
                            onClick = { onSetupPassword(password, confirmPassword) },
                            enabled = password.isNotEmpty() && confirmPassword.isNotEmpty() && !isVerifying,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("admin_setup_submit_button")
                        ) {
                            if (isVerifying) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Text("Set Password & Unlock")
                            }
                        }
                    }

                    is AdminLockState.Locked -> {
                        OutlinedTextField(
                            value = password,
                            onValueChange = {
                                password = it
                                onClearError()
                            },
                            label = { Text("Enter Admin Password") },
                            singleLine = true,
                            visualTransformation = if (passwordVisible) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            trailingIcon = {
                                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                    Icon(
                                        imageVector = if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = if (passwordVisible) "Hide password" else "Show password"
                                    )
                                }
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    if (!isVerifying && password.isNotEmpty()) {
                                        onUnlockWithPassword(password)
                                    }
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("admin_password_input")
                        )
                        Button(
                            onClick = { onUnlockWithPassword(password) },
                            enabled = password.isNotEmpty() && !isVerifying,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("admin_unlock_button")
                        ) {
                            if (isVerifying) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(Icons.Rounded.LockOpen, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Unlock Admin")
                            }
                        }
                    }

                    is AdminLockState.Error -> {
                        Text(
                            text = lockState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center
                        )
                        OutlinedButton(
                            onClick = onRetryAdminCheck,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Retry")
                        }
                    }

                    is AdminLockState.Unlocked -> Unit
                }
            }
        }
    }
}

@Composable
private fun AdminUnlockedBanner(
    syncStatus: AdminSyncStatus,
    onLock: () -> Unit,
    onChangePassword: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AdminPanelSettings,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Column {
                    Text(
                        text = "Admin Unlocked",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = when (syncStatus) {
                            is AdminSyncStatus.Synced -> "Live Global Sync • ${syncStatus.email}"
                            is AdminSyncStatus.WrongAccount -> "Device mode • Wrong Google account"
                            is AdminSyncStatus.NotSignedIn -> "Password protected • Saved on this device"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onChangePassword,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Key,
                        contentDescription = "Change admin password",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(
                    onClick = onLock,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("lock_admin_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "Lock admin mode",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun CloudSyncCard(
    syncStatus: AdminSyncStatus,
    localRulesCount: Int,
    isSyncingGoogle: Boolean,
    googleSyncError: AdminSignInError?,
    isPublishingLocalRules: Boolean,
    onConnectGoogleAdmin: () -> Unit,
    onDisconnectGoogleAdmin: () -> Unit,
    onPublishLocalRules: () -> Unit,
    onDismissError: () -> Unit
) {
    val clipboardManager = LocalClipboardManager.current
    var copiedSha1 by remember(googleSyncError?.sha1Hint) { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = when (syncStatus) {
                is AdminSyncStatus.Synced -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                is AdminSyncStatus.WrongAccount -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                is AdminSyncStatus.NotSignedIn -> MaterialTheme.colorScheme.surfaceContainer
            }
        ),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(
            1.dp,
            when (syncStatus) {
                is AdminSyncStatus.Synced -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
                is AdminSyncStatus.WrongAccount -> MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
                is AdminSyncStatus.NotSignedIn -> MaterialTheme.colorScheme.outlineVariant
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("cloud_sync_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = when (syncStatus) {
                        is AdminSyncStatus.Synced -> Icons.Rounded.CloudDone
                        is AdminSyncStatus.WrongAccount -> Icons.Rounded.WarningAmber
                        is AdminSyncStatus.NotSignedIn -> Icons.Rounded.CloudOff
                    },
                    contentDescription = null,
                    tint = when (syncStatus) {
                        is AdminSyncStatus.Synced -> MaterialTheme.colorScheme.secondary
                        is AdminSyncStatus.WrongAccount -> MaterialTheme.colorScheme.error
                        is AdminSyncStatus.NotSignedIn -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when (syncStatus) {
                            is AdminSyncStatus.Synced -> "Live Global Cloud Sync Active"
                            is AdminSyncStatus.WrongAccount -> "Wrong Google Account Connected"
                            is AdminSyncStatus.NotSignedIn -> "Live Global Cloud Sync"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = when (syncStatus) {
                            is AdminSyncStatus.Synced ->
                                "Signed in as ${syncStatus.email}. Any rule added here syncs to every user's phone."
                            is AdminSyncStatus.WrongAccount ->
                                "Signed in as ${syncStatus.email}. Only hariyaniutsav213@gmail.com can publish live rules to all phones."
                            is AdminSyncStatus.NotSignedIn ->
                                "Connect hariyaniutsav213@gmail.com to push new Q&A rules live to every phone automatically."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (googleSyncError != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = googleSyncError.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = onDismissError,
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Dismiss error",
                                    tint = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                        val sha1 = googleSyncError.sha1Hint
                        if (!sha1.isNullOrBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    SelectionContainer(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "SHA-1: $sha1",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = FontFamily.Monospace
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    TextButton(
                                        onClick = {
                                            clipboardManager.setText(AnnotatedString(sha1))
                                            copiedSha1 = true
                                        },
                                        modifier = Modifier.testTag("copy_sha1_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ContentCopy,
                                            contentDescription = "Copy SHA-1",
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(if (copiedSha1) "Copied" else "Copy")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            when (syncStatus) {
                is AdminSyncStatus.NotSignedIn -> {
                    Button(
                        onClick = onConnectGoogleAdmin,
                        enabled = !isSyncingGoogle,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("connect_google_admin_button")
                    ) {
                        if (isSyncingGoogle) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Connecting…")
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.VerifiedUser,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Connect Google Admin")
                        }
                    }
                }

                is AdminSyncStatus.WrongAccount -> {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = onConnectGoogleAdmin,
                            enabled = !isSyncingGoogle,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("switch_google_admin_button")
                        ) {
                            if (isSyncingGoogle) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Text("Switch Account")
                            }
                        }
                        OutlinedButton(
                            onClick = onDisconnectGoogleAdmin,
                            enabled = !isSyncingGoogle,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("disconnect_google_admin_button")
                        ) {
                            Text("Disconnect")
                        }
                    }
                }

                is AdminSyncStatus.Synced -> {
                    if (localRulesCount > 0) {
                        Button(
                            onClick = onPublishLocalRules,
                            enabled = !isPublishingLocalRules,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("publish_device_rules_button")
                        ) {
                            if (isPublishingLocalRules) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Publishing…")
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.CloudUpload,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    "Publish $localRulesCount Device Rule${if (localRulesCount == 1) "" else "s"} to All Phones"
                                )
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = onDisconnectGoogleAdmin,
                        enabled = !isSyncingGoogle && !isPublishingLocalRules,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("disconnect_google_admin_button")
                    ) {
                        Text("Disconnect Google Admin")
                    }
                }
            }
        }
    }
}

@Composable
private fun ChangeAdminPasswordDialog(
    isSaving: Boolean,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onConfirm: (current: String, newPass: String, confirm: String) -> Unit
) {
    var current by remember { mutableStateOf("") }
    var newPass by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Change Admin Password") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                OutlinedTextField(
                    value = current,
                    onValueChange = { current = it },
                    label = { Text("Current Password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = newPass,
                    onValueChange = { newPass = it },
                    label = { Text("New Password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = confirm,
                    onValueChange = { confirm = it },
                    label = { Text("Confirm New Password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(current, newPass, confirm) },
                enabled = current.isNotEmpty() && newPass.isNotEmpty() && confirm.isNotEmpty() && !isSaving
            ) {
                if (isSaving) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Text("Update")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSaving) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun RulesSummaryBanner(
    totalCount: Int,
    activeCount: Int,
    isCloudSynced: Boolean
) {
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.tertiary,
                contentColor = MaterialTheme.colorScheme.onTertiary,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Bolt, contentDescription = null)
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "$activeCount of $totalCount custom rules + 1 built-in rule active",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = if (isCloudSynced) {
                        "Every phone receives Cloud + Built-in answers automatically."
                    } else {
                        "Built-in rule works on all phones; Device rules apply on this phone until published."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun CustomRuleCard(
    rule: CustomRule,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val mode = rule.parsedMatchMode()
    val isBuiltIn = rule.authorUid == BUILTIN_CREATOR_AUTHOR
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (rule.enabled) {
                MaterialTheme.colorScheme.surfaceContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.7f)
            }
        ),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(
            1.dp,
            if (isBuiltIn) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            } else if (rule.enabled) {
                MaterialTheme.colorScheme.outlineVariant
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(if (isBuiltIn) "builtin_rule_card" else "custom_rule_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        color = if (rule.enabled) {
                            MaterialTheme.colorScheme.tertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = mode.title,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (rule.enabled) {
                                MaterialTheme.colorScheme.onTertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    Surface(
                        color = if (isBuiltIn) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = when (rule.authorUid) {
                                BUILTIN_CREATOR_AUTHOR -> "Built-in • All Phones"
                                LOCAL_ADMIN_AUTHOR -> "Device Only"
                                else -> "Cloud • All Phones"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isBuiltIn) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                if (!isBuiltIn) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onEdit,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "Edit custom Q&A",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete custom Q&A",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                        Switch(
                            checked = rule.enabled,
                            onCheckedChange = onToggle
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Q",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = rule.question,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "A",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                    Text(
                        text = rule.answer,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyRulesHelperCard(
    onAddCustomRule: () -> Unit,
    onUseExampleTemplate: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.QuestionAnswer,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp)
            )
            Text(
                text = "Add More Custom Q&As",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "The built-in rule above already answers Admin / Producer / Maker / Finder / Leader questions on every phone. Tap below to add more custom answers.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = onUseExampleTemplate,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("add_admin_example_button")
                ) {
                    Text("Use Example")
                }
                Button(
                    onClick = onAddCustomRule,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Add Q&A")
                }
            }
        }
    }
}

@Composable
private fun AddEditRuleDialog(
    isEditing: Boolean,
    question: String,
    answer: String,
    matchMode: RuleMatchMode,
    enabled: Boolean,
    isSaving: Boolean,
    onQuestionChange: (String) -> Unit,
    onAnswerChange: (String) -> Unit,
    onMatchModeChange: (RuleMatchMode) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit
) {
    val canSave = question.trim().isNotEmpty() && answer.trim().isNotEmpty() && !isSaving

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(
                    id = if (isEditing) R.string.edit_custom_qa else R.string.add_custom_qa
                ),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                OutlinedTextField(
                    value = question,
                    onValueChange = onQuestionChange,
                    label = { Text(stringResource(id = R.string.question_label)) },
                    placeholder = { Text(stringResource(id = R.string.question_placeholder)) },
                    supportingText = { Text("${question.length}/300") },
                    maxLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rule_question_input")
                )

                OutlinedTextField(
                    value = answer,
                    onValueChange = onAnswerChange,
                    label = { Text(stringResource(id = R.string.answer_label)) },
                    placeholder = { Text(stringResource(id = R.string.answer_placeholder)) },
                    supportingText = { Text("${answer.length}/2000") },
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rule_answer_input")
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(id = R.string.match_mode_label),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        RuleMatchMode.entries.forEach { mode ->
                            FilterChip(
                                selected = matchMode == mode,
                                onClick = { onMatchModeChange(mode) },
                                label = { Text(mode.title) }
                            )
                        }
                    }
                    Text(
                        text = matchMode.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (!enabled) {
                    Text(
                        text = "This rule is currently paused. Toggle the switch on the card to activate it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onSave,
                enabled = canSave,
                modifier = Modifier.testTag("save_rule_button")
            ) {
                if (isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Text("Save")
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isSaving
            ) {
                Text("Cancel")
            }
        }
    )
}
