package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.local.ThemeMode
import com.example.data.online.attemptSilentGoogleSignIn
import com.example.di.RelayAppContainer
import com.example.ui.RelayApp
import com.example.ui.theme.RelayTheme
import com.example.ui.viewmodel.RelayViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val sharedText = if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            intent.getStringExtra(Intent.EXTRA_TEXT)
        } else null

        setContent {
            val viewModel: RelayViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY])
                        RelayViewModel(RelayAppContainer(app))
                    }
                }
            )
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val credentialManager = remember { CredentialManager.create(this@MainActivity) }

            LaunchedEffect(Unit) {
                if (!sharedText.isNullOrBlank()) {
                    viewModel.setSharedTextDraft(sharedText)
                }
                // Silent check only — never blocks offline Nearby usage!
                attemptSilentGoogleSignIn(
                    context = this@MainActivity,
                    credentialManager = credentialManager,
                    scope = lifecycleScope,
                    onAuthSuccess = { viewModel.onGoogleSignedIn() },
                )
            }

            val darkTheme = when (settings.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
            }

            RelayTheme(
                darkTheme = darkTheme,
                dynamicColor = settings.dynamicColor,
            ) {
                RelayApp(viewModel = viewModel)
            }
        }
    }
}
