# FlexiVault

A self-hosted, end-to-end encrypted password manager: a native Android app,
a zero-dependency sync server, and a Manifest V3 browser extension. FlexiVault
started life as a TOTP authenticator; it now stores logins, secure notes,
cards, identities and authenticator codes in one vault, with the old
authenticators migrated automatically.

- **Android app** — the writer. Create, edit, organize, audit and back up the vault.
- **Server** — optional sync. Stores only opaque ciphertext, never keys.
- **Extension** — the reader. Unlock, copy, generate TOTP and autofill.

The app works entirely offline. A server only adds multi-device sync.

## Layout

```
.
├── android/
│   ├── app/              Kotlin + Jetpack Compose app, autofill, passkeys
│   └── core/             Vault logic: crypto, sync, import, codes (plain JVM)
├── server/               Node 22 sync server (no npm dependencies)
├── extension/            MV3 popup, full vault page, background suggester
├── .github/workflows/    CI, signed APK releases, server image publishing
├── docs/                 publishing/releasing, Coolify, import, autofill guides
├── docker-compose.yml    One-command server deployment
├── docker-compose.coolify.yml  Coolify deployment (internal port)
├── scripts/              Cross-component tests and the manual test launcher
└── .env.example          Compose configuration
```

## Features

### Android app

- Five item types: login, secure note, payment card, identity, authenticator.
- TOTP with live progress rings, native Android QR scanning and gallery/screenshot
  image import (ZXing), `otpauth://` paste/import, manual secrets, and automatic
  migration of the legacy `flexiauth` authenticator DB.
- Password and passphrase generator, entropy estimate and strength meter.
- CSV and Bitwarden JSON import from common password managers, with a preview,
  folder preservation and invalid-TOTP warnings.
- Groups (encrypted folders): filter from the vault, rename/delete without
  deleting items, and assign from the item editor.
- Security report: weak, reused, missing-2FA and stale passwords.
- Groups, favorites, search and type filters.
- Biometric unlock (face or fingerprint) with the derived key in the Android
  Keystore, background auto-lock (5/15/30 minutes or never), and lock-now.
- Android system autofill for browser and native-app login forms: hostname
  matching, explicit package matching plus app-label/token inference, a
  login-only encrypted cache, and a biometric/PIN check that appears over the
  app being filled. When locked, the picker offers **Unlock FlexiVault**; the
  user can enter the master password, pass device authentication and choose a
  login without bringing the main app forward. Save/update prompts appear over
  the app being filled and queue locked-vault saves in a Keystore-encrypted
  store.
- Android 14+ passkeys: FlexiVault can create and assert synced P-256 passkeys
  through Android's Credential Manager, with every signature gated by a
  biometric/PIN check. Passkeys sync as encrypted vault items and are mirrored
  into a Keystore-encrypted native store. Browser-extension passkeys are not
  implemented.
- Encrypted backup export (ciphertext + KDF parameters) and device reset.
- Optional self-hosted sync with revision conflict detection.
- Optional server-side TOTP as a second factor for sign-in.

### Browser extension

- Encrypted vault browser with search and filters, as a compact popup or a
  dedicated responsive full-page tab.
- Inline suggestions on matching login fields. Choosing one fills the form
  without opening the toolbar popup.
- A locked form shows **Unlock FlexiVault**. It opens a small browser-owned,
  extension-origin unlock window, then returns to the same form and shows its
  matching logins; the website never receives the master password.
- Inline live TOTP suggestions on `autocomplete="one-time-code"` and other
  recognisable code fields.
- Reveal/copy passwords, card data, identities and notes.
- Live TOTP codes and copy.
- Autofill of username/password, refused when the active hostname does not
  match the saved site. Inline suggestions use the saved hostname or one of its
  subdomains, never a look-alike.
- Save/update prompt on a trusted form submit. The encrypted row is written to
  the local cache first, marked dirty, then pushed with the same revision
  conflict merge as the mobile app.
- 15-minute idle auto-lock; the session token survives a lock for silent
  re-authentication. Disconnect clears everything.
- No remote code, no analytics, no build step.

### Server

- Node 22 `node:http`, `node:sqlite`, `node:crypto` only. No `npm install`.
- Email + `authHash` accounts, scrypt verifier, HS256 bearer tokens.
- Revision-based full-vault snapshots with `409 revision_mismatch` conflict
  responses and client-side merge.
- Optional TOTP setup/enable/disable for sign-in.
- Per-IP/per-account rate limits, request caps, CORS allowlist.
- Dockerfile and Compose file with a persistent volume and health check.
- Coolify-ready Compose file that uses the internal proxy instead of a public
  host port.

## How the encryption works

```
master password
      │
      │ PBKDF2-SHA256, 210,000 rounds, per-account salt
      ▼
 64 bytes
      ├──────── 32 bytes ──► AES-256-GCM vault key (never leaves the device)
      └──────── 32 bytes ──► SHA-256(… + "flexivault:auth:v1") = authHash
                                              │
                                              │ TLS
                                              ▼
                                   scrypt(authHash, authSalt) = verifier
```

Every vault item is encrypted independently:

```
v1.<base64 12-byte IV>.<base64 ciphertext + 16-byte GCM tag>
```

The server stores item IDs, envelopes, timestamps and a revision. It never
stores plaintext, the vault key, the master password, or the raw `authHash`;
only an scrypt verifier is persisted.

The extension derives the same keys in WebCrypto. It caches envelopes in
`chrome.storage.local`, keeps the derived key only in memory-backed
`chrome.storage.session`, and verifies the password offline against a stored
`keyCheck`.

### Sync

`GET /api/sync` returns `{ revision, items }`. `PUT /api/sync` replaces the
snapshot with `{ baseRevision, items }`:

1. The client pulls first and merges by item `updatedAt`, keeping deletion
   tombstones.
2. If the server revision moved, it returns `409 revision_mismatch` with the
   current snapshot. The client merges and retries (up to 4 times).
3. `force: true` is reserved for the explicit "replace this device" flow.
4. The extension normally pulls. After a save/update it writes the encrypted
   row to its local cache and pushes with the same revision-merge loop. The
   mobile app remains the primary editor.

## Getting started

### Prerequisites

- Node.js **22.5+** for the server.
- JDK 17+ and the Android SDK (platform 36) for the app. Android Studio has both.
- Optional: Docker for the server.

### Android app

Install the APK from the latest release, or build a debug app:

```bash
cd android
./gradlew :app:installDebug    # gradlew.bat on Windows
```

The debug app is called **FlexiVault Debug**. It installs beside the released app
with its own empty vault, and it may use `http://` test servers.

On first launch:

1. **Create a new vault** with a master password (minimum 10 characters).
   There is no recovery; the password is the only way to decrypt the vault.
2. If the legacy 2FA database is present, its entries are imported into the new
   encrypted vault.
3. To sync, open **Settings → Server**, enter your server URL, email and master
   password. If that email has no account yet, the app registers it and uploads
   the encrypted vault. On a second device, use **Connect** on the welcome
   screen instead.

The local database is `flexivault.db` (SQLite). The package name remains
`com.shivamchaudhary.flexiauth`, and version 2 opens vaults made by version 1.

### Server

Docker (recommended):

```bash
cp .env.example .env
docker compose up -d --build
curl http://localhost:8787/api/health
```

Or directly:

```bash
cd server
npm start                # http://localhost:8787, data in server/data
```

Put TLS in front before exposing the port. See [`server/README.md`](server/README.md)
for environment variables, reverse-proxy examples, backups and the API.

For a managed deployment with automatic HTTPS, see
[`docs/COOLIFY.md`](docs/COOLIFY.md). It pulls the published
`ghcr.io/scshiv29-dev/flexivault-server` image through
[`docker-compose.coolify.yml`](docker-compose.coolify.yml) and explains the
persistent volume, environment variables and backups.

### Browser extension

1. Open `chrome://extensions`, enable **Developer mode**.
2. **Load unpacked** → select `extension/`.
3. Connect with the same server URL, email and master password. Create the
   server account in the mobile app first if it does not exist.

Firefox (140+): install `FlexiVault-Firefox-<version>.xpi` from the latest
release. It is signed by Mozilla and updates itself from GitHub Releases. See
[Firefox: self-hosted updates](docs/PUBLISHING.md#firefox-self-hosted-updates-unlisted-xpi).

See [`extension/README.md`](extension/README.md) for the permission model and
security notes, and [`extension/STORE.md`](extension/STORE.md) for the Chrome
Web Store / Edge Add-ons package and review checklist. The store listing is
separate from GitHub Releases and is submitted manually.

## Releases and self-hosting

Distribution is through **GitHub Releases** and **GitHub Container Registry**;
there is no Play Store or F-Droid listing.

- Push a `v*` tag (for example `v1.0.0`) to build signed APKs, verify them, and
  publish `FlexiVault-1.0.0.apk` with its SHA-256 checksum on GitHub Releases.
- The same tag publishes the extension package
  `FlexiVault-Extension-<version>.zip` for the browser stores or unpacked use.
- The same tag publishes
  `ghcr.io/scshiv29-dev/flexivault-server:v1.0.0` and `:latest` for Coolify or
  plain Docker.
- Every push to `main` publishes the server image as `:edge` and uploads a
  debug APK as a CI artifact.

To install the Android app and get updates automatically, add it to
[Obtainium](https://github.com/ImranR98/Obtainium) with
[this link](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/scshiv29-dev/flexivault),
or paste `https://github.com/scshiv29-dev/flexivault` into **Add App**.

The release workflow needs four repository secrets for the signing key; without
them a tagged release stops instead of publishing an unsigned APK. See
[`docs/PUBLISHING.md`](docs/PUBLISHING.md) for keystore creation, secrets,
version bumps and the tag workflow.

## Tests and checks

```bash
# Android: vault core against a real server, then the app (screenshots in app/build/screens)
node scripts/test-android-core.mjs && node scripts/check-envelopes.mjs
cd android && ./gradlew :app:testDebugUnitTest :app:lintDebug

# Server: end-to-end HTTP tests on an ephemeral port
cd server && npm test

# Extension: static checks + content/background + popup E2E (real server)
cd extension && npm ci && npm run check && npm test
```

The Android tests cover RFC 4226/6238 codes, compatibility with vaults and secrets
saved by version 1, importers, sync and locking, and they draw every screen. The extension tests cover the autofill content script, background
host matching and password-free suggestions, connect, PBKDF2/AES compatibility,
vault decryption, the full-page vault, search/filters, TOTP, copy, autofill,
sync, lock, wrong-password rejection, session restore, stale-session lock and
disconnect.

### Manual full-stack test

One command starts an isolated server, a seeded encrypted vault and the
extension in Chrome:

```bash
npm run test:everything
```

The launcher picks the first free server port from 8787 (so it can coexist with
Docker Compose), seeds the demo account below, opens Chrome with
the unpacked extension on a full vault page, and serves a local login + 2FA page
for autofill:

```text
Email:             demo@flexivault.test
Master password:   flexivault-demo-2026
Demo login pass:   demo-login-password-42!
```

The demo vault contains a login with live TOTP, a secure note, a test card and
an identity. In the debug app choose **Sign in to a server** and enter the phone URL
printed by the launcher. In the browser, connect the full vault page, open the
demo login, focus the email field and choose the inline FlexiVault suggestion;
after submitting, choose the live TOTP suggestion on the code field. The local
demo server verifies both the password and a current TOTP code (one step of
clock skew). Test data lives in `.manual-test/` (gitignored) and never touches
`server/data/`.

```bash
node scripts/test-everything.mjs --check       # start, verify, then shut down
node scripts/test-everything.mjs --fresh       # wipe test data and browser profile
node scripts/test-everything.mjs --no-browser  # server only, for a phone
```

`npm run test:everything` is the same as the no-argument run. Pass options
directly to `node`; some npm versions consume flags such as `--check` before
they reach the script.

## Threat model

**Protected against**

- A compromised or curious sync server: it only sees ciphertext, account email,
  KDF parameters, item IDs, sizes, and timestamps.
- Theft of the server database or backups without the master password.
- Offline brute force of the server verifier beyond scrypt cost; the vault key
  additionally requires PBKDF2 over the master password.
- Silent use of a stolen extension session after 15 idle minutes: the key is
  dropped, though the token remains for re-authentication.
- Autofill on a look-alike domain: host matching blocks unrelated hosts.

**Not protected against**

- A weak or reused master password. Use a long, unique passphrase.
- A compromised phone, browser profile, OS keychain, or malicious extension
  with access to the same storage.
- Phishing that convinces you to type the master password into a fake app.
- Traffic analysis and metadata leakage (account email, item count/sizes).
- Loss of the master password. There is no reset or recovery key.
- A malicious server serving manipulated ciphertext (GCM detects tampering, but
  rollback/replay of old snapshots is not prevented).

## Known limitations

- Android system autofill must be verified on a device. It fills only login username/password
  pairs and only the first detected pair in a form. Cards and identities can be
  stored, viewed and copied, but they are not offered by system autofill.
  Save/update prompts and Android 14+ passkeys are implemented and need
  on-device verification. Existing passkeys are software keys with `fmt:"none"`
  attestation, so RPs that require hardware attestation will reject them.
  Browser passkeys depend on the bundled privileged-app allowlist and currently
  target Chrome and Edge. See
  [`docs/AUTOFILL.md`](docs/AUTOFILL.md).
- No sharing, organizations, collections, browser-extension passkeys, or file
  attachments.
- Single-node server only; in-memory rate limits do not span replicas.
- No account deletion or password-change endpoint; manage the data directory
  manually. Rotating the master password would require re-encrypting the vault.
- The extension can save and update login credentials from a trusted form
  submit; it cannot create or edit other item types. It never stores plaintext
  item fields remotely.
- Inline suggestions require an unlocked vault and a login field. Fields inside
  open shadow roots and email-only first-step logins are supported; closed shadow
  roots, iframes, split one-character OTP boxes, and card/identity/CVC fields are
  not suggested.
- Card/identity autofill is not implemented; only login credentials are filled.
- Android only. The iOS and web builds of version 1 ended with version 2.
- The UI is portrait-first and the extension is Chromium-only (MV3, Chrome 116+).
- Import copies items; it does not deduplicate repeated imports or connect to
  another password manager's API.
- No Play Store or F-Droid listing. GitHub Releases hosts signed APKs, and GHCR
  hosts the server image. See [`docs/PUBLISHING.md`](docs/PUBLISHING.md).
- This is a learning-focused project, not an audited password manager.

## Documentation

- [`docs/PUBLISHING.md`](docs/PUBLISHING.md) — signed APK releases, signing
  secrets, version bumps and GHCR server images.
- [`docs/COOLIFY.md`](docs/COOLIFY.md) — deploy the sync server on Coolify with
  Docker Compose, HTTPS, a persistent volume and backups.
- [`docs/IMPORTING.md`](docs/IMPORTING.md) — supported CSV/JSON formats, field
  mapping, groups and safety notes.
- [`docs/AUTOFILL.md`](docs/AUTOFILL.md) — Android autofill implementation,
  security model and testing steps.
- [`docs/NATIVE-ANDROID-MIGRATION.md`](docs/NATIVE-ANDROID-MIGRATION.md) — why and
  how version 2 replaced React Native, and the upgrade checks still to run.
- [`server/README.md`](server/README.md) — deployment, configuration, API,
  backup, security notes.
- [`extension/README.md`](extension/README.md) — install, permissions, layout,
  threat model, limitations.
- [`extension/STORE.md`](extension/STORE.md) — package, Chrome Web Store and Edge
  Add-ons submission, listing copy, permissions and review notes.
- [`docs/EXTENSION-PRIVACY.md`](docs/EXTENSION-PRIVACY.md) — public privacy-policy
  draft for the extension listing.

## License

FlexiVault is licensed under the **GNU Affero General Public License v3.0 only**
(`AGPL-3.0-only`). See [`LICENSE`](LICENSE). If you run a modified version as a
network service, the AGPL requires you to offer the corresponding source to
users of that service.
