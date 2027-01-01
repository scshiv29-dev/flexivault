/**
 * Keeps the Kotlin vault core compatible with this implementation. Both test
 * suites read the same vectors. After a deliberate format change, regenerate:
 *   UPDATE_VECTORS=1 npx jest native-vectors
 */
import { base64ToBytes, bytesToBase64, utf8ToBytes } from "../base64";
import { decryptItem, deriveKeys, encryptItem, keyCheck } from "../crypto";
import { buildAutofillPayload, hostFromUrl, parseAndroidPackages } from "../autofill";
import { mergePendingAutofillSave, parsePendingAutofillSaves } from "../autofill-save";
import { buildConnectLink, parseConnectLink } from "../connect-link";
import { passwordStrength } from "../generator";
import { listGroups } from "../groups";
import { importPasswords } from "../importer";
import { generateTotp } from "../otp";
import { parseMigrationUrl, parseOtpAuthUrl, otpToTotpConfig } from "../otpauth";
import { mergePendingPasskey, parsePendingPasskeys, passkeySyncPayload } from "../passkeys";
import { filterItems, groupItemsAlphabetically, itemIcon, itemSubtitle, itemTypeLabel } from "../presentation";
import { analyzeSecurity } from "../security";
import type { TotpAlgorithm, VaultItem } from "../types";
import { DICEWARE_WORDS } from "../words";

// The app's tsconfig has no Node types, and this is the only file needing them.
declare const __dirname: string;
const fs: {
  readFileSync(file: string, encoding: "utf8"): string;
  writeFileSync(file: string, data: string): void;
} = jest.requireActual("node:fs");
const path: { resolve(...parts: string[]): string } = jest.requireActual("node:path");

jest.mock("expo-crypto", () => {
  const node = jest.requireActual("node:crypto");
  return {
    getRandomBytes: (size: number) => Uint8Array.from(node.randomBytes(size)),
    randomUUID: () => node.randomUUID(),
  };
});
jest.mock("@/lib/native/pbkdf2", () => ({ nativePbkdf2: async () => null }));

const FILE = path.resolve(
  __dirname,
  "../../../native-android/core/src/test/resources/vectors.json"
);
const KEY = bytesToBase64(Uint8Array.from({ length: 32 }, (_, index) => index * 7));
const SALT = "AAECAwQFBgcICQoLDA0ODw==";

const passwords = [
  { password: "correct horse battery", iterations: 1000 },
  // Compatibility characters that NFKC folds, plus an astral emoji.
  { password: "ﬁancé①Ａ🔐 pass", iterations: 1000 },
  { password: "default-rounds-password", iterations: 210_000 },
];

const items = [
  {
    id: "item-login-1",
    type: "login",
    name: "Zoë / 東京 🔐",
    username: "zoe@example.com",
    password: 'p"\\/\n\t<&>\u2028',
    urls: ["https://example.com/login?a=1"],
    androidPackages: ["com.example.app"],
    totp: { secret: "JBSWY3DPEHPK3PXP", algorithm: "SHA256", digits: 8, period: 60, issuer: "Ex", label: "zoe" },
    passkey: { credentialId: "abc_-", rpId: "example.com", signCount: 2, createdAt: 1_700_000_000_000 },
    futureField: { nested: [1, null, "x"] },
    favorite: true,
    createdAt: 1_700_000_000_000,
    updatedAt: 1_700_000_000_123,
    deletedAt: null,
  },
  {
    id: "item-card-1",
    type: "card",
    name: "Card",
    urls: [],
    notes: "",
    card: { number: "4111111111111111", expiry: "12/2029" },
    createdAt: 1,
    updatedAt: 2,
    deletedAt: 3,
  },
];

const S = "JBSWY3DPEHPK3PXP";
const otpauth = [
  `otpauth://totp/ACME%20Co:john@email.com?secret=${S}&issuer=ACME%20Co&algorithm=SHA256&digits=8&period=60`,
  "otpauth://totp/Example:alice@example.com?secret=jbswy3dpehpk3pxp====",
  `otpauth://totp/alice+tag?secret=${S}&issuer=My+Bank&digits=99&period=5`,
  `otpauth://totp/?secret=${S}`,
  `OTPAUTH://TOTP/A:B:C?secret=${S}&algorithm=sha-512&period=45abc`,
  `otpauth://hotp/x?secret=${S}`,
  "otpauth://totp/x?secret=not-base32!",
  "otpauth://totp/x",
  "https://example.com",
];

// Field 1 { secret "Hello!" name "Acme:bob" issuer "Acme" SHA1 6-digit TOTP }.
const entry = [0x0a, 6, ...utf8ToBytes("Hello!"), 0x12, 8, ...utf8ToBytes("Acme:bob"), 0x1a, 4,
  ...utf8ToBytes("Acme"), 0x20, 1, 0x28, 1, 0x30, 2];
const migration = `otpauth-migration://offline?data=${encodeURIComponent(
  bytesToBase64(Uint8Array.from([0x0a, entry.length, ...entry]))
)}`;

const imports = [
  {
    filename: "bitwarden.csv",
    text: [
      "folder,favorite,type,name,notes,fields,reprompt,login_uri,login_username,login_password,login_totp",
      `Work,1,login,"GitHub, Inc.","Line one\nLine two",,0,https://github.com,octo,"pa,ss""word",${S}`,
      'Personal,0,note,Codes,"one\ntwo",,0,,,,',
      ",,login,Bad,,,0,https://bad.example,u,p,!!!",
      ",,,,,,,,,,",
    ].join("\r\n"),
  },
  { filename: "semi.csv", text: "\ufeffsep=;\r\nTitle;URL;Username;Password;Notes;Group\r\nA;https://a.example;u;p;n;g" },
  { filename: "tabs.csv", text: "card_number\tcard_holder\texpiry\tcvv\n4111\tAda\t12/29\t123" },
  { filename: "otp.csv", text: `name,otp,digits,period,algorithm\nX,${S},9,5,sha-256\n` },
  {
    filename: "bitwarden.json",
    text: JSON.stringify({
      encrypted: false,
      folders: [{ id: "f1", name: "Work" }, { id: null, name: "No Folder" }],
      items: [
        { type: 1, name: "Login", folderId: "f1", favorite: true, notes: null,
          login: { username: "u", password: "p", uris: [{ uri: "https://a.example" }, { uri: null }], totp: S } },
        { type: 2, name: "", notes: "first\nsecond" },
        { type: 3, name: "Card", card: { cardholderName: "Ada", number: "4111", expMonth: "1", expYear: "2030", code: "9" } },
        { type: 4, name: "", identity: { title: "Ms", firstName: "Ada", lastName: "Lovelace", address1: "1 St",
          city: "London", postalCode: "N1", country: "GB", passportNumber: "P1" } },
        null,
      ],
    }),
  },
  {
    filename: "org.json",
    text: JSON.stringify({ collections: [{ id: "c", name: "Team" }], items: [{ type: 2, name: "N", collectionIds: ["c"] }] }),
  },
  {
    filename: "generic.json",
    text: JSON.stringify([
      { title: "Site", url: "https://s.example", username: "me", password: "x", favorite: true },
      { name: "Nested", login: { username: "n", password: "q", uris: [{ uri: "https://n.example" }] } },
      { unknown: 1 },
    ]),
  },
  { filename: "encrypted.json", text: JSON.stringify({ encrypted: true, items: [] }) },
  { filename: "broken.json", text: "{nope" },
];

const views: VaultItem[] = [
  ...(items as unknown as VaultItem[]),
  { id: "v1", type: "login", name: "Émile", password: "abc", folder: " Work ", urls: ["https://x.example/"], createdAt: 1, updatedAt: 1 },
  { id: "v2", type: "login", name: "B", password: "reused-Pass1", folder: "Work", createdAt: 1, updatedAt: 1 },
  { id: "v3", type: "login", name: "C", password: "reused-Pass1", folder: "alpha", username: "cc", createdAt: 1, updatedAt: 9e15 },
  { id: "v4", type: "note", name: "N", notes: "  secret line\nmore", folder: "Beta", createdAt: 1, updatedAt: 1 },
  { id: "v5", type: "totp", name: "T", totp: { secret: S, algorithm: "SHA1", digits: 6, period: 30, issuer: "Iss" }, createdAt: 1, updatedAt: 1 },
  { id: "v6", type: "identity", name: "Me", identity: { email: "me@example.com" }, createdAt: 1, updatedAt: 1 },
  { id: "v7", type: "card", name: "Visa", card: { number: "4111 1111 1111 1234", brand: "Visa" }, favorite: true, createdAt: 1, updatedAt: 1 },
];
const links = [
  "flexivault://connect?server=https%3A%2F%2Fvault.example.com%2F&email=Ada%40Example.com&invite=fv_abc",
  "FLEXIVAULT://CONNECT/?server=http://10.0.0.2:8787",
  "flexivault://other?server=https://x.example",
  "flexivault://connect?server=ftp://x",
  "https://vault.example.com/base/connect?invite=1",
  "https://vault.example.com/",
  "otpauth://totp/x",
  "",
];

const NOW = 1_800_000_000_000;
const hosts = [
  "https://www.Example.com:8443/login?x=1#y",
  "user:pass@host.example",
  "http://[::1]:3000/a",
  "localhost:8080",
  "example.com.",
  "www.",
  "has space.com",
  "android-app://com.example",
  "  ",
];
const saves = JSON.stringify({
  version: 1,
  saves: [
    { itemId: "existing-1", name: " New name ", username: "", password: " p w ", hosts: ["https://www.a.example/x", "intranet", "localhost", "a.example"], packages: ["com.app.one", "bad", "com.app.one"], createdAt: 5 },
    { itemId: "created-01", name: "Old", username: "u", password: "old", hosts: [], packages: [], createdAt: 10 },
    { itemId: "created-01", name: "Newer", username: " u2 ", password: "new", hosts: ["b.example"], packages: ["com.b.app"], createdAt: 20 },
    { itemId: "created-01", name: "Stale", password: "stale", createdAt: 15 },
    { itemId: "short", name: "x", password: "x" },
    { itemId: "no-password", name: "x", password: "" },
    { itemId: "no-name-1", name: "  ", password: "x" },
    "junk",
    null,
  ],
});
const existingLogin: VaultItem = {
  id: "existing-1", type: "login", name: "Mine", username: "keep", password: "before", notes: "keep me", folder: "Work",
  favorite: true, urls: ["https://old.example"], androidPackages: ["com.old.app"],
  totp: { secret: S, algorithm: "SHA1", digits: 6, period: 30 }, createdAt: 1, updatedAt: 2, deletedAt: 3,
};
const P = "A".repeat(43);
const passkeyRow = {
  credentialId: "cred_-1==", vaultItemId: "existing-1", rpId: " Example.COM ", userHandle: "dXNlcg", userName: "", displayName: "",
  privateKey: P, publicKeyX: P, publicKeyY: `${P}=`, createdAt: 50, lastUsedAt: 60, signCount: 3, pending: true,
};
const pendingPasskeys = JSON.stringify({
  version: 1,
  credentials: [
    passkeyRow,
    { ...passkeyRow, credentialId: "cred2", vaultItemId: "created-02", rpId: "localhost", userName: "ada", displayName: "Ada", lastUsedAt: 0, signCount: -1 },
    { ...passkeyRow, credentialId: "bad key!" },
    { ...passkeyRow, credentialId: "c4", privateKey: "short" },
    { ...passkeyRow, credentialId: "c5", rpId: "a..example" },
    { ...passkeyRow, credentialId: "c6", rpId: "nodots" },
    { ...passkeyRow, credentialId: "c7", vaultItemId: "!" },
    7,
  ],
});

function attempt<T>(run: () => T): { value: T } | { error: string } {
  try {
    return { value: run() };
  } catch (error) {
    return { error: (error as Error).message };
  }
}

/** Data exchanged with the autofill service and passkey provider. */
function queues() {
  const clock = jest.spyOn(Date, "now").mockReturnValue(NOW);
  try {
    const find = (id: string) => (id === existingLogin.id ? existingLogin : undefined);
    const withPasskeys = parsePendingPasskeys(pendingPasskeys).map((pending) =>
      mergePendingPasskey(find(pending.vaultItemId), pending, NOW)
    );
    return {
      now: NOW,
      hosts: hosts.map((url) => ({ url, host: hostFromUrl(url) })),
      packages: parseAndroidPackages("com.a.b, com.c.d;com.a.b\nnope"),
      autofill: buildAutofillPayload([...views, existingLogin, { ...existingLogin, deletedAt: null }]),
      existing: existingLogin,
      saves,
      mergedSaves: parsePendingAutofillSaves(saves).map((save) =>
        mergePendingAutofillSave(find(save.itemId), save, NOW)
      ),
      passkeys: pendingPasskeys,
      mergedPasskeys: withPasskeys,
      passkeySync: passkeySyncPayload([...withPasskeys, { ...withPasskeys[1], id: "deleted-01", deletedAt: 9 }]),
    };
  } finally {
    clock.mockRestore();
  }
}

async function build() {
  const kdf = [];
  for (const { password, iterations } of passwords) {
    const keys = await deriveKeys(password, SALT, iterations);
    kdf.push({
      password,
      salt: SALT,
      iterations,
      encryptionKey: bytesToBase64(keys.encryptionKey),
      authHash: keys.authHash,
      keyCheck: keyCheck(keys.encryptionKey),
    });
  }
  const totp = [];
  for (const algorithm of ["SHA1", "SHA256", "SHA512"] as TotpAlgorithm[]) {
    for (const [digits, period] of [[6, 30], [8, 60], [7, 45]]) {
      for (const timestamp of [0, 59_000, 1_700_000_000_000, 20_000_000_000_000]) {
        const config = { secret: S, algorithm, digits, period };
        totp.push({ ...config, timestamp, code: generateTotp(config, timestamp) });
      }
    }
  }
  return JSON.parse(
    JSON.stringify({
      kdf,
      totp,
      otpauth: otpauth.map((url) => ({ url, ...attempt(() => otpToTotpConfig(parseOtpAuthUrl(url))) })),
      migration: { url: migration, value: parseMigrationUrl(migration).map(otpToTotpConfig) },
      views: views.map((item) => ({ item, label: itemTypeLabel(item), subtitle: itemSubtitle(item) })),
      filters: ["all", "favorites", "logins", "codes", "cards", "notes"].flatMap((category) =>
        ["", " EXAMPLE ", "iss"].map((query) => ({
          category,
          query,
          ids: filterItems(views, category, query).map((item) => item.id),
        }))
      ),
      icons: views.map((item) => itemIcon(item)),
      alphabetical: groupItemsAlphabetically(views).map(({ letter, items: group }) => ({
        letter,
        ids: group.map((item) => item.id),
      })),
      queues: queues(),
      groups: listGroups(views).map((group) => ({ name: group.name, count: group.count })),
      security: (({ score, label, weak, reused, missing2fa, stale, suggestions }) => ({
        suggestions,
        score,
        label,
        weak: weak.map((item) => item.id),
        reused: reused.map((group) => group.itemIds),
        missing2fa: missing2fa.map((item) => item.id),
        stale: stale.map((item) => item.id),
      }))(analyzeSecurity(views)),
      strength: ["", "abc", "Abcdef12", "correct horse battery staple", "pässwörd"].map((password) => ({
        password,
        ...(({ score, label, fraction }) => ({ score, label, percent: Math.round(fraction * 100) }))(passwordStrength(password)),
      })),
      links: links.map((link) => ({ link, value: parseConnectLink(link) })),
      builtLink: buildConnectLink({ server: "https://v.example/", email: " A+b@Example.com ", invite: "fv_1" }),
      words: { count: DICEWARE_WORDS.length, first: DICEWARE_WORDS[0], last: DICEWARE_WORDS[DICEWARE_WORDS.length - 1] },
      imports: imports.map((input) => ({ ...input, ...attempt(() => importPasswords(input.filename, input.text)) })),
    })
  );
}

describe("vectors shared with the native Android core", () => {
  it("match this implementation", async () => {
    const built = await build();
    if (process.env.UPDATE_VECTORS) {
      const key = base64ToBytes(KEY);
      const envelopes = items.map((item) => ({ item, envelope: encryptItem(key, item) }));
      fs.writeFileSync(FILE, `${JSON.stringify({ key: KEY, envelopes, ...built }, null, 2)}\n`);
    }
    const { key, envelopes, ...stored } = JSON.parse(fs.readFileSync(FILE, "utf8"));
    expect(stored).toEqual(built);
    // Nonces are random, so envelopes are checked by decrypting them.
    expect(envelopes).toHaveLength(items.length);
    for (const { item, envelope } of envelopes) {
      expect(decryptItem(base64ToBytes(key), envelope)).toEqual(item);
    }
  }, 60_000);
});
