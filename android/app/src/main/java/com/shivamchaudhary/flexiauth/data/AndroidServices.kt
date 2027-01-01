package com.shivamchaudhary.flexiauth.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.autofill.AutofillManager
import android.widget.Toast
import com.shivamchaudhary.flexiauth.autofill.AutofillBiometricKey
import com.shivamchaudhary.flexiauth.autofill.AutofillCache
import com.shivamchaudhary.flexiauth.autofill.AutofillPendingStore
import com.shivamchaudhary.flexiauth.autofill.AutofillSession
import com.shivamchaudhary.flexiauth.autofill.AutofillVaultReader
import com.shivamchaudhary.flexiauth.autofill.FlexiVaultAutofillService
import com.shivamchaudhary.flexiauth.passkeys.PasskeyStore
import com.shivamchaudhary.flexiauth.vault.DeviceServices

/** Connects the vault to the autofill service and passkey provider. */
class AndroidServices(private val context: Context) : DeviceServices {
    override fun lockAutofill() = AutofillSession.lock()

    override fun writeAutofill(payload: String) =
        AutofillSession.configure(AutofillSession.epoch(), AutofillVaultReader.autoLockMinutes(context)) {
            AutofillCache.write(context, payload)
        }

    override fun clearAutofill() {
        AutofillSession.lock()
        AutofillCache.clear(context)
    }

    override fun setAutofillKey(key: ByteArray?) =
        if (key == null) AutofillBiometricKey.clear(context) else AutofillBiometricKey.store(context, key)

    override fun pendingSaves(): String = AutofillPendingStore.readJson(context)

    override fun clearPendingSaves(ids: Set<String>?) {
        if (ids == null) AutofillPendingStore.clear(context) else AutofillPendingStore.clear(context, ids)
    }

    override fun pendingPasskeys(): String = if (passkeysAvailable) PasskeyStore.readPendingJson(context) else "{}"

    override fun clearPendingPasskeys(credentialIds: Set<String>) {
        if (passkeysAvailable) PasskeyStore.clearPending(context, credentialIds)
    }

    override fun syncPasskeys(payload: String) {
        if (passkeysAvailable) PasskeyStore.sync(context, payload)
    }

    override fun clearPasskeys() {
        if (passkeysAvailable) PasskeyStore.clear(context)
    }

    companion object {
        val autofillAvailable get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
        val passkeysAvailable get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE

        /** Whether the user has chosen FlexiVault as the system autofill service. */
        fun autofillSelected(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
            val selected = Settings.Secure.getString(context.contentResolver, "autofill_service")
            if (!selected.isNullOrBlank()) {
                return ComponentName.unflattenFromString(selected) ==
                    ComponentName(context, FlexiVaultAutofillService::class.java)
            }
            return context.getSystemService(AutofillManager::class.java)?.hasEnabledAutofillServices() == true
        }

        fun openAutofillSettings(context: Context) {
            val intents = buildList {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    add(Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE).setData(packageUri(context)))
                }
                add(Intent(Settings.ACTION_SETTINGS))
            }
            openFirst(context, intents)
        }

        /** Some Android 14 builds have no passkey screen, so fall back to the nearest one and explain. */
        fun openPasskeySettings(context: Context) {
            val intents = buildList {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    add(Intent(Settings.ACTION_CREDENTIAL_PROVIDER).setData(packageUri(context)))
                }
                add(Intent(Settings.ACTION_SECURITY_SETTINGS))
                add(Intent(Settings.ACTION_SETTINGS))
            }
            val opened = openFirst(context, intents)
            if (opened.action == Settings.ACTION_SECURITY_SETTINGS || opened.action == Settings.ACTION_SETTINGS) {
                Toast.makeText(context, "Open Settings > Security & privacy > Passwords, passkeys & autofill, " +
                    "then choose FlexiVault.", Toast.LENGTH_LONG).show()
            }
        }

        private fun packageUri(context: Context) = Uri.parse("package:${context.packageName}")

        private fun openFirst(context: Context, intents: List<Intent>): Intent {
            for (intent in intents) {
                try {
                    context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    return intent
                } catch (_: Exception) {
                    // Not on this device; try the next screen.
                }
            }
            error("No Android settings screen is available on this device.")
        }
    }
}
