package com.ancher.vision.ui.screen.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ancher.vision.domain.model.VideoSourceType
import com.ancher.vision.settings.model.AnimationEngine

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.saveSuccess) {
        if (uiState.saveSuccess) snackbarHostState.showSnackbar("Settings saved")
    }
    LaunchedEffect(uiState.error) {
        uiState.error?.let { snackbarHostState.showSnackbar("Error: $it") }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = viewModel::resetToDefaults) { Text("Reset") }
                    TextButton(
                        onClick = viewModel::saveSettings,
                        enabled = !uiState.isSaving
                    ) {
                        Text(if (uiState.isSaving) "Saving…" else "Save")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // ── Connection ────────────────────────────────────────────────────
            SectionHeader("Connection")
            OutlinedTextField(
                value = uiState.config.serverAddress,
                onValueChange = viewModel::updateServerAddress,
                label = { Text("Server Address (IP)") },
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                singleLine = true
            )
            OutlinedTextField(
                value = uiState.config.signalingPort.toString(),
                onValueChange = { it.toIntOrNull()?.let(viewModel::updateSignalingPort) },
                label = { Text("Signaling Port") },
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true
            )
            ToggleRow(
                label = "Use HTTPS /offer signaling",
                checked = uiState.config.signalingUseHttps,
                onCheckedChange = viewModel::toggleHttpsSignaling
            )
            OutlinedTextField(
                value = uiState.config.signalingOfferPath,
                onValueChange = viewModel::updateOfferPath,
                label = { Text("Offer path") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            OutlinedTextField(
                value = uiState.config.maxConnections.toString(),
                onValueChange = { it.toIntOrNull()?.let(viewModel::updateMaxConnections) },
                label = { Text("Max Simultaneous Connections") },
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            // ── Video ─────────────────────────────────────────────────────────
            SectionHeader("Video")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = uiState.config.videoWidth.toString(),
                    onValueChange = { it.toIntOrNull()?.let(viewModel::updateVideoWidth) },
                    label = { Text("Width") },
                    modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true
                )
                OutlinedTextField(
                    value = uiState.config.videoHeight.toString(),
                    onValueChange = { it.toIntOrNull()?.let(viewModel::updateVideoHeight) },
                    label = { Text("Height") },
                    modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = uiState.config.videoFps.toString(),
                    onValueChange = { it.toIntOrNull()?.let(viewModel::updateVideoFps) },
                    label = { Text("FPS") },
                    modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true
                )
                OutlinedTextField(
                    value = uiState.config.videoBitrateKbps.toString(),
                    onValueChange = { it.toIntOrNull()?.let(viewModel::updateVideoBitrate) },
                    label = { Text("Bitrate (kbps)") },
                    modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true
                )
            }
            ToggleRow(
                label = "Use video file source (instead of camera)",
                checked = uiState.config.videoSourceType == VideoSourceType.VIDEO_FILE,
                onCheckedChange = viewModel::toggleVideoFileSource
            )
            if (uiState.config.videoSourceType == VideoSourceType.VIDEO_FILE) {
                OutlinedTextField(
                    value = uiState.config.videoFilePath,
                    onValueChange = viewModel::updateVideoFilePath,
                    label = { Text("Video file path") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }
            ToggleRow(
                label = "Prefer hardware H.264",
                checked = uiState.config.preferHardwareH264,
                onCheckedChange = viewModel::toggleHardwareH264
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            // ── MediaPipe ─────────────────────────────────────────────────────
            SectionHeader("MediaPipe Processing")
            ToggleRow(
                label = "Enable MediaPipe",
                checked = uiState.config.enableMediaPipe,
                onCheckedChange = viewModel::toggleMediaPipe
            )
            ToggleRow(
                label = "Use Rive animations (instead of Lottie)",
                checked = uiState.config.animationEngine == AnimationEngine.RIVE,
                onCheckedChange = { enabled ->
                    viewModel.updateAnimationEngine(
                        if (enabled) AnimationEngine.RIVE else AnimationEngine.LOTTIE
                    )
                }
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            // ── Network (Advanced) ────────────────────────────────────────────
            SectionHeader("Network — Advanced (internet mode)")
            ToggleRow(
                label = "Use STUN",
                checked = uiState.config.useStun,
                onCheckedChange = viewModel::toggleStun
            )
            if (uiState.config.useStun) {
                OutlinedTextField(
                    value = uiState.config.stunUrl,
                    onValueChange = viewModel::updateStunUrl,
                    label = { Text("STUN URL") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }
            ToggleRow(
                label = "Use TURN (relay)",
                checked = uiState.config.useTurn,
                onCheckedChange = viewModel::toggleTurn
            )
            if (uiState.config.useTurn) {
                OutlinedTextField(
                    value = uiState.config.turnUrl,
                    onValueChange = viewModel::updateTurnUrl,
                    label = { Text("TURN URL") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = uiState.config.turnUsername,
                    onValueChange = viewModel::updateTurnUsername,
                    label = { Text("TURN Username") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = uiState.config.turnCredential,
                    onValueChange = viewModel::updateTurnCredential,
                    label = { Text("TURN Credential") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation()
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            // ── Auth (future) ─────────────────────────────────────────────────
            SectionHeader("Authentication (future)")
            OutlinedTextField(
                value = uiState.config.authToken,
                onValueChange = viewModel::updateAuthToken,
                label = { Text("Bearer Token") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                visualTransformation = PasswordVisualTransformation()
            )

            Spacer(modifier = Modifier.height(80.dp))
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
    )
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
