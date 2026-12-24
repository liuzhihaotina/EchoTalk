package com.echotalk

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.echotalk.ui.ChatScreen
import com.echotalk.ui.ChatViewModel
import com.echotalk.ui.EchoTalkTheme
import com.echotalk.ui.SettingsScreen
import com.echotalk.ui.UpdateDialogHost
import com.echotalk.ui.rememberUpdateUiState

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            EchoTalkTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    MainScreen()
                }
            }
        }
    }
}

@Composable
private fun MainScreen() {
    val vm: ChatViewModel = viewModel()
    val settings by vm.settings.collectAsState()
    val context = LocalContext.current

    var micGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> micGranted = granted }

    // Land on settings until there is an endpoint to talk to.
    var showSettings by remember { mutableStateOf(!settings.isConfigured) }

    val updateState = rememberUpdateUiState()
    val lifecycleOwner = LocalLifecycleOwner.current

    // Resume a paused install after the user returns from granting the
    // "install unknown apps" permission.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) updateState.onResume()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        if (!micGranted) micLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    // Silent update check on startup (throttled to once per day by the state).
    LaunchedEffect(Unit) {
        updateState.autoCheckIfDue(settings.autoCheckUpdates)
    }

    if (showSettings) {
        SettingsScreen(
            settings = settings,
            onUpdate = { updated -> vm.updateSettings { updated } },
            canGoBack = settings.isConfigured,
            onBack = { showSettings = false },
            updateState = updateState,
        )
    } else {
        ChatScreen(
            vm = vm,
            micPermissionGranted = micGranted,
            onRequestMicPermission = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
            onOpenSettings = { showSettings = true },
        )
    }

    UpdateDialogHost(updateState)
}
