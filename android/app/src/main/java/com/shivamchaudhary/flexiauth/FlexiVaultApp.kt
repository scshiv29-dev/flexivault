package com.shivamchaudhary.flexiauth

import android.app.Application
import android.os.SystemClock
import com.shivamchaudhary.flexiauth.data.AndroidServices
import com.shivamchaudhary.flexiauth.data.KeystoreSecrets
import com.shivamchaudhary.flexiauth.data.SqliteVaultStore
import com.shivamchaudhary.flexiauth.vault.SecretStore
import com.shivamchaudhary.flexiauth.vault.VaultRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

open class FlexiVaultApp : Application() {
    /** Replaced in tests, which have no Android Keystore. */
    protected open fun secrets(): SecretStore = KeystoreSecrets(this)

    /** Created on first use, so the autofill service can start without it. */
    val vault by lazy {
        VaultRepository(
            store = SqliteVaultStore(this),
            secrets = secrets(),
            device = AndroidServices(this),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            io = Dispatchers.IO,
            uptime = SystemClock::elapsedRealtime,
        )
    }
}
