package com.examos.feature.onboarding

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.examos.core.common.ExamOsResult
import com.examos.core.design.DestructiveConfirmDialog
import com.examos.core.design.ExamOsColors
import com.examos.core.design.StatusPill
import com.examos.core.model.UserProfile
import com.examos.data.repository.ExamProfileRepository
import com.examos.data.repository.ProfileRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ProfilesUiState(
    val profiles: List<UserProfile> = emptyList(),
    val activeProfileId: String? = null,
    val errorMessage: String? = null
)

@HiltViewModel
class ProfilesViewModel @Inject constructor(
    private val profileRepository: ProfileRepository,
    private val examProfileRepository: ExamProfileRepository
) : ViewModel() {

    private val errorFlow = MutableStateFlow<String?>(null)

    val uiState: StateFlow<ProfilesUiState> = combine(
        profileRepository.profilesFlow,
        profileRepository.activeProfileIdFlow,
        errorFlow
    ) { profiles, activeId, err ->
        ProfilesUiState(profiles = profiles, activeProfileId = activeId, errorMessage = err)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ProfilesUiState())

    fun clearError() {
        errorFlow.value = null
    }

    fun createProfile(name: String, avatar: String, pin: String?, biometric: Boolean, onSuccess: (Boolean) -> Unit) {
        viewModelScope.launch {
            when (val res = profileRepository.createProfile(name, avatar, pin, biometric)) {
                is ExamOsResult.Success -> {
                    errorFlow.value = null
                    val hasTarget = !examProfileRepository.observeTargetExamId(res.data.id).first().isNullOrBlank()
                    onSuccess(hasTarget)
                }
                is ExamOsResult.Error -> errorFlow.value = res.message
            }
        }
    }

    fun switchToUnlockedProfile(profile: UserProfile, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            profileRepository.switchProfile(profile.id)
            profileRepository.markOnboardingDone()
            val hasTarget = !examProfileRepository.observeTargetExamId(profile.id).first().isNullOrBlank()
            onDone(hasTarget)
        }
    }

    fun verifyPinAndSwitch(profile: UserProfile, pin: String, onDone: (Boolean) -> Unit): Boolean {
        val valid = profileRepository.verifyPin(profile, pin)
        if (valid) {
            switchToUnlockedProfile(profile, onDone)
        } else {
            errorFlow.value = "Incorrect PIN for ${profile.displayName}."
        }
        return valid
    }

    fun continueAsGuest(onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            val guest = profileRepository.ensureDefaultGuestProfile()
            profileRepository.switchProfile(guest.id)
            profileRepository.markOnboardingDone()
            val hasTarget = !examProfileRepository.observeTargetExamId(guest.id).first().isNullOrBlank()
            onDone(hasTarget)
        }
    }

    fun deleteProfile(profileId: String) {
        viewModelScope.launch {
            val res = profileRepository.deleteProfile(profileId)
            if (res is ExamOsResult.Error) {
                errorFlow.value = res.message
            }
        }
    }
}

@Composable
fun OnboardingAndProfilesScreen(
    onProfileUnlocked: (hasTargetExam: Boolean) -> Unit,
    viewModel: ProfilesViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var showCreateDialog by remember { mutableStateOf(false) }
    var pendingUnlockProfile by remember { mutableStateOf<UserProfile?>(null) }
    var pendingDeleteProfile by remember { mutableStateOf<UserProfile?>(null) }

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(20.dp)
        ) {
            Text(
                text = "ExamOS",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = "One question bank. Every examination.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "100% offline-first. Up to ${ProfileRepository.MAX_LOCAL_PROFILES} isolated local profiles per device.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            state.errorMessage?.let { msg ->
                Spacer(modifier = Modifier.height(10.dp))
                StatusPill(
                    text = msg,
                    containerColor = ExamOsColors.ErrorRedBg,
                    contentColor = ExamOsColors.ErrorRed
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Local Profiles (${state.profiles.size}/${ProfileRepository.MAX_LOCAL_PROFILES})",
                    style = MaterialTheme.typography.titleMedium
                )
                if (state.profiles.size < ProfileRepository.MAX_LOCAL_PROFILES) {
                    OutlinedButton(onClick = { showCreateDialog = true }) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("New Profile")
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(state.profiles, key = { it.id }) { profile ->
                    val isActive = profile.id == state.activeProfileId
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (profile.hasPin) {
                                    pendingUnlockProfile = profile
                                } else {
                                    viewModel.switchToUnlockedProfile(profile, onProfileUnlocked)
                                }
                            },
                        border = BorderStroke(
                            width = if (isActive) 2.dp else 1.dp,
                            color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                        ),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.AccountCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(40.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = profile.displayName,
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    if (profile.isGuest) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        StatusPill(
                                            text = "Default",
                                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                    if (isActive) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        StatusPill(
                                            text = "Active",
                                            containerColor = ExamOsColors.VerifiedGreenBg,
                                            contentColor = ExamOsColors.VerifiedGreen
                                        )
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = if (profile.hasPin) Icons.Default.Lock else Icons.Default.LockOpen,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = buildString {
                                            append(if (profile.hasPin) "PIN Protected" else "No PIN Lock")
                                            if (profile.biometricEnabled) append(" • Biometric")
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (state.profiles.size > 1) {
                                IconButton(onClick = { pendingDeleteProfile = profile }) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "Delete profile",
                                        tint = ExamOsColors.ErrorRed
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = { viewModel.continueAsGuest(onProfileUnlocked) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Continue with Active / Default Profile")
            }
        }
    }

    if (showCreateDialog) {
        CreateProfileDialog(
            onDismiss = { showCreateDialog = false },
            onCreate = { name, avatar, pin, bio ->
                viewModel.createProfile(name, avatar, pin, bio) { hasTarget ->
                    showCreateDialog = false
                    onProfileUnlocked(hasTarget)
                }
            }
        )
    }

    pendingUnlockProfile?.let { target ->
        UnlockProfileDialog(
            profile = target,
            onDismiss = {
                viewModel.clearError()
                pendingUnlockProfile = null
            },
            onPinSubmit = { pin ->
                if (viewModel.verifyPinAndSwitch(target, pin, onProfileUnlocked)) {
                    pendingUnlockProfile = null
                }
            },
            onBiometricClick = {
                val activity = context as? FragmentActivity
                if (activity != null) {
                    launchBiometricPrompt(
                        activity = activity,
                        title = "Unlock ${target.displayName}",
                        onSuccess = {
                            viewModel.switchToUnlockedProfile(target, onProfileUnlocked)
                            pendingUnlockProfile = null
                        },
                        onError = { /* Fallback to PIN remains visible */ }
                    )
                }
            }
        )
    }

    pendingDeleteProfile?.let { target ->
        DestructiveConfirmDialog(
            title = "Delete Profile '${target.displayName}'?",
            message = "This will permanently delete ALL question banks, imported documents/diagrams, exam attempts, analytics, and generated PDF reports belonging to '${target.displayName}'. This action cannot be undone.",
            confirmText = "Delete Permanently",
            onConfirm = {
                viewModel.deleteProfile(target.id)
                pendingDeleteProfile = null
            },
            onDismiss = { pendingDeleteProfile = null }
        )
    }
}

@Composable
private fun CreateProfileDialog(
    onDismiss: () -> Unit,
    onCreate: (name: String, avatar: String, pin: String?, biometric: Boolean) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var biometric by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Local Profile") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Display Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) pin = it },
                    label = { Text("Optional App PIN (4-6 digits)") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (pin.length >= 4) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = biometric, onCheckedChange = { biometric = it })
                        Text("Enable Biometric Unlock")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name, "avatar_scholar", pin.takeIf { it.length >= 4 }, biometric) },
                enabled = name.isNotBlank() && (pin.isEmpty() || pin.length >= 4)
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun UnlockProfileDialog(
    profile: UserProfile,
    onDismiss: () -> Unit,
    onPinSubmit: (String) -> Unit,
    onBiometricClick: () -> Unit
) {
    var pin by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Unlock ${profile.displayName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = pin,
                    onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) pin = it },
                    label = { Text("Enter Profile PIN") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (profile.biometricEnabled) {
                    OutlinedButton(
                        onClick = onBiometricClick,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Fingerprint, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Use Biometric Unlock")
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onPinSubmit(pin) }, enabled = pin.length >= 4) {
                Text("Unlock")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

private fun launchBiometricPrompt(
    activity: FragmentActivity,
    title: String,
    onSuccess: () -> Unit,
    onError: (String) -> Unit
) {
    val manager = BiometricManager.from(activity)
    if (manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK) != BiometricManager.BIOMETRIC_SUCCESS) {
        onError("Biometric hardware unavailable")
        return
    }
    val executor = ContextCompat.getMainExecutor(activity)
    val prompt = BiometricPrompt(
        activity,
        executor,
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                onError(errString.toString())
            }
        }
    )
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle(title)
        .setSubtitle("Authenticate to open your isolated ExamOS profile")
        .setNegativeButtonText("Use PIN")
        .build()
    prompt.authenticate(info)
}
