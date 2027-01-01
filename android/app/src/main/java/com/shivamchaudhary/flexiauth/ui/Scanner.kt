package com.shivamchaudhary.flexiauth.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.shivamchaudhary.flexiauth.vault.ConnectLink

/** Opens the camera scanner. [onText] is not called when the user cancels. */
@Composable
fun rememberQrScanner(prompt: String, onText: (String) -> Unit): () -> Unit {
    val current by rememberUpdatedState(onText)
    val launcher = rememberLauncherForActivityResult(ScanContract()) { result -> result.contents?.let { current(it) } }
    return {
        launcher.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt(prompt)
            .setBeepEnabled(false).setOrientationLocked(false))
    }
}

@Composable
fun rememberConnectScanner(onError: (String) -> Unit, onLink: (ConnectLink) -> Unit): () -> Unit =
    rememberQrScanner("Scan a FlexiVault server code") { text ->
        val link = ConnectLink.parse(text)
        if (link != null) onLink(link) else onError("That QR code is not a FlexiVault server code.")
    }
