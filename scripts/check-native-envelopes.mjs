/**
 * Decrypts items sealed by the Kotlin core with the browser extension's crypto.
 * Run after `gradlew :core:test` in native-android.
 */
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";

import { base64ToBytes, decryptItem, importVaultKey } from "../extension/src/crypto.js";

const file = new URL("../native-android/core/build/kotlin-envelopes.json", import.meta.url);
const { key, envelopes } = JSON.parse(await readFile(file, "utf8"));
const vaultKey = await importVaultKey(base64ToBytes(key));
assert.ok(envelopes.length > 0);
for (const { item, envelope } of envelopes) {
  const opened = await decryptItem(vaultKey, envelope);
  for (const [field, value] of Object.entries(item)) assert.deepEqual(opened[field], value, field);
}
console.log(`Extension decrypted ${envelopes.length} Kotlin envelopes.`);
