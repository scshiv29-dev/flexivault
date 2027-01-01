package com.shivamchaudhary.flexiauth

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.shivamchaudhary.flexiauth.ui.AppUi
import com.shivamchaudhary.flexiauth.ui.FlexiVaultUi
import com.shivamchaudhary.flexiauth.ui.Host
import com.shivamchaudhary.flexiauth.vault.ConnectLink
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

class MainActivity : FragmentActivity(), Host {
    private val vault get() = (application as FlexiVaultApp).vault
    internal lateinit var ui: AppUi
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // The master password must not be offered to, or saved by, an autofill service.
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            window.decorView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
        ui = AppUi(vault, this, lifecycleScope)
        if (savedInstanceState == null) openLink(intent)
        setContent {
            val state by vault.state.collectAsState()
            val theme = state.settings.theme
            val dark = if (theme == "system") isSystemInDarkTheme() else theme == "dark"
            LaunchedEffect(dark) {
                val bars = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(bars, bars)
            }
            FlexiVaultUi(ui)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openLink(intent)
    }

    private fun openLink(intent: Intent) {
        val data = intent.takeIf { it.action == Intent.ACTION_VIEW }?.dataString ?: return
        ConnectLink.parse(data)?.let { ui.link = it }
    }

    override fun onStart() {
        super.onStart()
        vault.onForeground()
    }

    override fun onStop() {
        vault.onBackground()
        super.onStop()
    }

    override fun biometricsAvailable() =
        BiometricManager.from(this).canAuthenticate(BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS

    override suspend fun authenticate(title: String): Boolean = suspendCancellableCoroutine { result ->
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(success: BiometricPrompt.AuthenticationResult) {
                if (result.isActive) result.resume(true)
            }
            override fun onAuthenticationError(code: Int, message: CharSequence) {
                if (result.isActive) result.resume(false)
            }
        })
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(title)
            .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL).build())
        result.invokeOnCancellation { prompt.cancelAuthentication() }
    }
}
