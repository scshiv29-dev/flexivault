import assert from "node:assert/strict";
import { mkdtemp, rm } from "node:fs/promises";
import http from "node:http";
import os from "node:os";
import path from "node:path";
import { after, before, test } from "node:test";
import { createApp } from "../src/app.js";

let app;
let port;
let dataDir;
let token;

before(async () => {
  dataDir = await mkdtemp(path.join(os.tmpdir(), "flexivault-sync-"));
  app = createApp({
    dataDir,
    quiet: true,
    jwtSecret: "test-jwt-secret-that-is-long-enough",
    encryptionSecret: "test-encryption-secret-long-enough!!",
    trustProxy: true,
    registrationOpen: false,
    signupAllowLocal: true,
  });
  await new Promise((resolve) => app.server.listen(0, "127.0.0.1", resolve));
  port = app.server.address().port;
  const registered = await api("POST", "/api/accounts/register", { body: account("sync") });
  assert.equal(registered.status, 201);
  token = registered.payload.token;
});

after(async () => {
  await app?.close();
  if (dataDir) await rm(dataDir, { recursive: true, force: true });
});

function account(name) {
  return {
    email: `${name}@example.com`,
    authHash: Buffer.alloc(32, 3).toString("base64"),
    kdfSalt: Buffer.alloc(16, 7).toString("base64"),
    kdfIterations: 210000,
  };
}

async function api(method, pathname, { body, headers, auth } = {}) {
  const response = await fetch(`http://127.0.0.1:${port}${pathname}`, {
    method,
    headers: {
      "content-type": "application/json",
      ...(auth ? { authorization: `Bearer ${auth}` } : {}),
      ...headers,
    },
    ...(body ? { body: JSON.stringify(body) } : {}),
  });
  return { status: response.status, payload: await response.json() };
}

const row = (id, updatedAt) => ({ id, data: "v1.aXY=.Y2lwaGVy", updatedAt });

/** Starts a PUT and holds its body open until finish() is called. */
function slowPut(body) {
  const text = JSON.stringify(body);
  let request;
  const response = new Promise((resolve, reject) => {
    request = http.request(
      {
        port,
        host: "127.0.0.1",
        method: "PUT",
        path: "/api/sync",
        headers: {
          authorization: `Bearer ${token}`,
          "content-type": "application/json",
          "content-length": Buffer.byteLength(text),
        },
      },
      (res) => {
        let data = "";
        res.on("data", (chunk) => (data += chunk));
        res.on("end", () => resolve({ status: res.statusCode, payload: JSON.parse(data) }));
      }
    );
    request.on("error", reject);
  });
  const received = new Promise((resolve) => app.server.once("request", resolve));
  request.write(text.slice(0, 5));
  return { received, finish: () => (request.end(text.slice(5)), response) };
}

test("a push that overlaps another push conflicts instead of overwriting it", async () => {
  const slow = slowPut({ baseRevision: 0, items: [row("item-slow", 1)] });
  await slow.received;
  const fast = await api("PUT", "/api/sync", {
    auth: token,
    body: { baseRevision: 0, items: [row("item-fast", 2)] },
  });
  assert.equal(fast.status, 200);

  const late = await slow.finish();
  assert.equal(late.status, 409);
  assert.equal(late.payload.code, "revision_mismatch");
  assert.equal(late.payload.revision, fast.payload.revision);
  assert.deepEqual(late.payload.items.map((item) => item.id), ["item-fast"]);
});

test("items keep the client's updatedAt so row merges pick the newest edit", async () => {
  const before = await api("GET", "/api/sync", { auth: token });
  const startedAt = Date.now();
  const put = await api("PUT", "/api/sync", {
    auth: token,
    body: {
      baseRevision: before.payload.revision,
      items: [row("item-dated", 1_700_000_000_000), row("item-undated"), row("item-bogus", "x")],
    },
  });
  assert.equal(put.status, 200);
  const { payload } = await api("GET", "/api/sync", { auth: token });
  const times = Object.fromEntries(payload.items.map((item) => [item.id, item.updatedAt]));
  assert.equal(times["item-dated"], 1_700_000_000_000);
  // Older clients that send no usable time still get the push time.
  assert.ok(times["item-undated"] >= startedAt);
  assert.ok(times["item-bogus"] >= startedAt);
});

test("a spoofed X-Forwarded-For entry does not count as the local network", async () => {
  const spoofed = await api("POST", "/api/accounts/register", {
    body: account("spoof"),
    headers: { "x-forwarded-for": "10.0.0.1, 203.0.113.9" },
  });
  assert.equal(spoofed.status, 403);

  const local = await api("POST", "/api/accounts/register", {
    body: account("lan"),
    headers: { "x-forwarded-for": "192.168.1.20" },
  });
  assert.equal(local.status, 201);
});

test("a malformed invite path is a 404, not a server error", async () => {
  const response = await api("GET", "/api/invites/%zz");
  assert.equal(response.status, 404);
  assert.equal(response.payload.code, "invite_invalid");
});
