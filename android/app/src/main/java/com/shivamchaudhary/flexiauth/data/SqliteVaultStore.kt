package com.shivamchaudhary.flexiauth.data

import android.content.ContentValues
import android.content.Context
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import com.shivamchaudhary.flexiauth.vault.LegacyEntry
import com.shivamchaudhary.flexiauth.vault.StoredItem
import com.shivamchaudhary.flexiauth.vault.VaultStore
import java.io.File

/** The database created by version 1 (React Native), in the same place and format. */
class SqliteVaultStore(context: Context) : VaultStore {
    private val directory = File(context.filesDir, "SQLite")

    // Android's default handler deletes a database it thinks is corrupt.
    private val keepDamagedFile = DatabaseErrorHandler { }

    private val database: SQLiteDatabase by lazy {
        directory.mkdirs()
        SQLiteDatabase.openDatabase(File(directory, "flexivault.db").path, null,
            SQLiteDatabase.CREATE_IF_NECESSARY or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING or
                SQLiteDatabase.NO_LOCALIZED_COLLATORS, keepDamagedFile).apply {
            execSQL("CREATE TABLE IF NOT EXISTS vault_meta (key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL)")
            execSQL("CREATE TABLE IF NOT EXISTS vault_items (id TEXT PRIMARY KEY NOT NULL, data TEXT NOT NULL, " +
                "updated_at INTEGER NOT NULL)")
            execSQL("CREATE INDEX IF NOT EXISTS idx_vault_items_updated ON vault_items(updated_at DESC)")
        }
    }

    override fun meta(): Map<String, String> = buildMap {
        database.rawQuery("SELECT key, value FROM vault_meta", null).use {
            while (it.moveToNext()) put(it.getString(0), it.getString(1))
        }
    }

    override fun items(): List<StoredItem> = buildList {
        // Android cannot return a row over about 2 MB, and a long note can be larger.
        database.rawQuery("SELECT id, updated_at, length(data), CASE WHEN length(data) <= $CHUNK THEN data END " +
            "FROM vault_items ORDER BY updated_at DESC", null).use {
            while (it.moveToNext()) {
                val id = it.getString(0)
                add(StoredItem(id, it.getString(3) ?: readLarge(id, it.getInt(2)), it.getLong(1)))
            }
        }
    }

    private fun readLarge(id: String, length: Int) = buildString(length) {
        for (start in 1..length step CHUNK) {
            database.rawQuery("SELECT substr(data, $start, $CHUNK) FROM vault_items WHERE id = ?", arrayOf(id)).use {
                check(it.moveToFirst()) { "The vault changed while it was being read." }
                append(it.getString(0))
            }
        }
    }

    override fun save(items: List<StoredItem>, meta: Map<String, String>) = transaction { write(items, meta) }

    override fun replaceAll(items: List<StoredItem>, meta: Map<String, String>) = transaction {
        delete("vault_items", null, null)
        write(items, meta)
    }

    override fun wipe() = transaction {
        delete("vault_items", null, null)
        delete("vault_meta", null, null)
    }

    private fun transaction(block: SQLiteDatabase.() -> Unit) {
        database.beginTransaction()
        try {
            database.block()
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
    }

    private fun SQLiteDatabase.write(items: List<StoredItem>, meta: Map<String, String>) {
        for (item in items) {
            replaceOrThrow("vault_items", null, ContentValues().apply {
                put("id", item.id); put("data", item.data); put("updated_at", item.updatedAt)
            })
        }
        for ((key, value) in meta) {
            replaceOrThrow("vault_meta", null, ContentValues().apply { put("key", key); put("value", value) })
        }
    }

    override fun legacyEntries(): List<LegacyEntry> {
        val file = File(directory, "flexiauth")
        if (!file.isFile) return emptyList()
        return try {
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY, keepDamagedFile).use { old ->
                old.rawQuery("SELECT digits, issuer, label, period, secret FROM verifydb", null).use {
                    buildList {
                        while (it.moveToNext()) {
                            add(LegacyEntry(it.getString(4).orEmpty(), it.getString(1).orEmpty(), it.getString(2).orEmpty(),
                                it.getInt(0), it.getInt(3)))
                        }
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private companion object { const val CHUNK = 250_000 }
}
