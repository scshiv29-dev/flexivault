/** Runs the Kotlin core tests, including sync against a real temporary server. */
import { spawnSync, spawn } from "node:child_process";
import { mkdtempSync, rmSync } from "node:fs";
import { createServer } from "node:net";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const dataDir = mkdtempSync(path.join(os.tmpdir(), "flexivault-native-"));
const port = await new Promise((resolve) => {
  const probe = createServer().listen(0, "127.0.0.1", () => {
    const free = probe.address().port;
    probe.close(() => resolve(free));
  });
});
const url = `http://127.0.0.1:${port}`;
const server = spawn(process.execPath, ["--experimental-sqlite", "src/index.js"], {
  cwd: path.join(root, "server"),
  env: { ...process.env, DATA_DIR: dataDir, PORT: String(port), HOST: "127.0.0.1", QUIET: "1", REGISTRATION_OPEN: "true" },
  stdio: ["ignore", "ignore", "inherit"],
});
let status = 1;
try {
  for (let attempt = 0; ; attempt += 1) {
    const ready = await fetch(`${url}/api/health`).then((r) => r.ok, () => false);
    if (ready) break;
    if (attempt > 50) throw new Error("The test server did not start.");
    await new Promise((resolve) => setTimeout(resolve, 100));
  }
  const windows = process.platform === "win32";
  status = spawnSync(windows ? ".\\gradlew.bat" : "./gradlew", [":core:cleanTest", ":core:test", "--console=plain"], {
    cwd: path.join(root, "native-android"),
    env: { ...process.env, FLEXIVAULT_TEST_SERVER: url },
    stdio: "inherit",
    shell: windows,
  }).status ?? 1;
} finally {
  const closed = new Promise((resolve) => server.once("exit", resolve));
  server.kill();
  await closed;
  rmSync(dataDir, { recursive: true, force: true });
}
process.exit(status);
