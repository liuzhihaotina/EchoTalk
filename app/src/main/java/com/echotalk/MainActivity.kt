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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.echotalk.ui.ChatScreen
import com.echotalk.ui.ChatViewModel
import com.echotalk.ui.EchoTalkTheme
import com.echotalk.ui.SettingsScreen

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

    LaunchedEffect(Unit) {
        if (!micGranted) micLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    if (showSettings) {
        SettingsScreen(
            settings = settings,
            onUpdate = { updated -> vm.updateSettings { updated } },
            canGoBack = settings.isConfigured,
            onBack = { showSettings = false },
        )
    } else {
        ChatScreen(
            vm = vm,
            micPermissionGranted = micGranted,
            onRequestMicPermission = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
            onOpenSettings = { showSettings = true },
        )
    }
}
