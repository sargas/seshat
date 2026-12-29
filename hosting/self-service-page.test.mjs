import assert from "node:assert/strict";
import { readdirSync, readFileSync } from "node:fs";
import test from "node:test";
import { createSelfServicePage } from "./public/self-service-page.js";

function createFakeElement(id, initial = {}) {
  const listeners = new Map();
  return {
    id,
    hidden: false,
    disabled: false,
    checked: false,
    textContent: "",
    ...initial,
    addEventListener(event, handler) {
      const list = listeners.get(event) ?? [];
      list.push(handler);
      listeners.set(event, list);
    },
    async dispatch(event) {
      const list = listeners.get(event) ?? [];
      for (const handler of list) {
        await handler();
      }
    },
    click() {
      return this.dispatch("click");
    },
  };
}

function createFakeDom(extraElements = {}) {
  const elements = new Map([
    ["state-loading", createFakeElement("state-loading", { hidden: false })],
    ["state-signed-out", createFakeElement("state-signed-out", { hidden: true })],
    ["state-signed-in", createFakeElement("state-signed-in", { hidden: true })],
    ["signed-in-email", createFakeElement("signed-in-email")],
    ["btn-sign-in", createFakeElement("btn-sign-in")],
    ["btn-export", createFakeElement("btn-export")],
    ["btn-sign-out", createFakeElement("btn-sign-out")],
    ["status-banner", createFakeElement("status-banner", { hidden: true })],
    ["error-banner", createFakeElement("error-banner", { hidden: true })],
    ["success-banner", createFakeElement("success-banner", { hidden: true })],
  ]);

  for (const [id, initial] of Object.entries(extraElements)) {
    elements.set(id, createFakeElement(id, initial));
  }

  return {
    doc: {
      getElementById(id) {
        const element = elements.get(id);
        if (!element) {
          throw new Error(`Missing fake element #${id}`);
        }
        return element;
      },
    },
    el(id) {
      return elements.get(id);
    },
  };
}

function createDeferred() {
  let resolve;
  let reject;
  const promise = new Promise((res, rej) => {
    resolve = res;
    reject = rej;
  });
  return { promise, resolve, reject };
}

function createDeps(dom, overrides = {}) {
  const auth = { currentUser: null };
  const db = { name: "fake-db" };
  return {
    auth,
    db,
    deps: {
      doc: dom.doc,
      initFirebase: async () => ({ auth, db }),
      signIn: async (targetAuth) => {
        const user = { uid: "alice_uid_123", email: "example@example.com", displayName: "Example User" };
        targetAuth.currentUser = user;
        return { user };
      },
      signOut: async (targetAuth) => {
        targetAuth.currentUser = null;
      },
      exportJournal: async () => ({ filename: "seshat-journal-2026-12-29.json" }),
      describeError: (error, fallbackMessage) => {
        if (error?.code === "auth/popup-closed-by-user") return null;
        return fallbackMessage;
      },
      ...overrides,
    },
  };
}

test("bootstraps to signed-out view and invokes onReady before onSignedOut", async () => {
  const dom = createFakeDom();
  const { deps } = createDeps(dom);
  const order = [];

  await createSelfServicePage(
    {
      signInFallbackError: "Sign-in failed",
      unavailableError: "Unavailable",
      onReady: () => order.push("ready"),
      onSignedOut: () => order.push("signed-out"),
    },
    deps
  );

  assert.deepEqual(order, ["ready", "signed-out"]);
  assert.equal(dom.el("state-loading").hidden, true);
  assert.equal(dom.el("state-signed-out").hidden, false);
  assert.equal(dom.el("state-signed-in").hidden, true);
  assert.equal(dom.el("btn-sign-in").disabled, false);
});

test("shows unavailableError and hides loading when initFirebase rejects", async () => {
  const dom = createFakeDom();
  const { deps } = createDeps(dom, {
    initFirebase: async () => {
      throw new Error("init failed");
    },
  });

  await createSelfServicePage(
    { signInFallbackError: "Err", unavailableError: "Temporarily unavailable" },
    deps
  );

  assert.equal(dom.el("state-loading").hidden, true);
  assert.equal(dom.el("state-signed-out").hidden, true);
  assert.equal(dom.el("state-signed-in").hidden, true);
  assert.equal(dom.el("error-banner").hidden, false);
  assert.equal(dom.el("error-banner").textContent, "Temporarily unavailable");
});

test("sign-in resolves identity fallbacks, stays silent on null describeError, and shows mapped errors", async () => {
  const dom = createFakeDom();
  const signInOutcomes = [
    async (auth) => {
      const user = { uid: "alice_uid_123", email: "example@example.com", displayName: "Example User" };
      auth.currentUser = user;
      return { user };
    },
    async (auth) => {
      const user = { uid: "alice_uid_123", displayName: "Example User" };
      auth.currentUser = user;
      return { user };
    },
    async (auth) => {
      const user = { uid: "alice_uid_123" };
      auth.currentUser = user;
      return { user };
    },
    async () => {
      const error = new Error("closed");
      error.code = "auth/popup-closed-by-user";
      throw error;
    },
    async () => {
      throw new Error("boom");
    },
  ];
  let attempt = 0;

  const { deps } = createDeps(dom, {
    signIn: (auth) => signInOutcomes[attempt++](auth),
  });

  await createSelfServicePage(
    { signInFallbackError: "Sign-in failed", unavailableError: "Unavailable" },
    deps
  );

  await dom.el("btn-sign-in").click();
  assert.equal(dom.el("signed-in-email").textContent, "example@example.com");
  await dom.el("btn-sign-out").click();

  await dom.el("btn-sign-in").click();
  assert.equal(dom.el("signed-in-email").textContent, "Example User");
  await dom.el("btn-sign-out").click();

  await dom.el("btn-sign-in").click();
  assert.equal(dom.el("signed-in-email").textContent, "Signed-in Google account");
  await dom.el("btn-sign-out").click();

  await dom.el("btn-sign-in").click();
  assert.equal(dom.el("error-banner").hidden, true);
  assert.equal(dom.el("btn-sign-in").disabled, false);

  await dom.el("btn-sign-in").click();
  assert.equal(dom.el("error-banner").hidden, false);
  assert.equal(dom.el("error-banner").textContent, "Sign-in failed");
  assert.equal(dom.el("btn-sign-in").disabled, false);
});

test("export forwards status updates, renders dynamic success banner, and falls back to signed-out when currentUser is null", async () => {
  const dom = createFakeDom();
  const exportDeferred = createDeferred();
  let exportCallCount = 0;

  const { auth, deps } = createDeps(dom, {
    exportJournal: async (_db, _user, onStatus) => {
      exportCallCount += 1;
      onStatus("Loading journal metadata…");
      return exportDeferred.promise;
    },
  });

  await createSelfServicePage(
    {
      signInFallbackError: "Export failed",
      unavailableError: "Unavailable",
      formatExportSuccess: (filename) =>
        `Your journal export (${filename}) has started downloading.`,
    },
    deps
  );

  await dom.el("btn-sign-in").click();

  const exportPromise = dom.el("btn-export").click();
  await Promise.resolve();

  assert.equal(dom.el("status-banner").hidden, false);
  assert.equal(dom.el("status-banner").textContent, "Loading journal metadata…");
  assert.equal(dom.el("btn-export").disabled, true);
  assert.equal(dom.el("btn-sign-out").disabled, true);

  // Concurrent click while in flight is ignored.
  await dom.el("btn-export").click();
  assert.equal(exportCallCount, 1);

  exportDeferred.resolve({ filename: "seshat-journal-2026-12-29.json" });
  await exportPromise;

  assert.equal(dom.el("status-banner").hidden, true);
  assert.equal(dom.el("success-banner").hidden, false);
  assert.equal(
    dom.el("success-banner").textContent,
    "Your journal export (seshat-journal-2026-12-29.json) has started downloading."
  );
  assert.equal(dom.el("btn-export").disabled, false);
  assert.equal(dom.el("btn-sign-out").disabled, false);

  auth.currentUser = null;
  await dom.el("btn-export").click();
  assert.equal(dom.el("state-signed-out").hidden, false);
  assert.equal(dom.el("state-signed-in").hidden, true);
  assert.equal(exportCallCount, 1);
});

test("sign-out restores signed-out view and clears isBusy even when deps.signOut rejects", async () => {
  const dom = createFakeDom();
  let signInCallCount = 0;

  const { deps } = createDeps(dom, {
    signIn: async (auth) => {
      signInCallCount += 1;
      const user = { uid: "alice_uid_123", email: "example@example.com" };
      auth.currentUser = user;
      return { user };
    },
    signOut: async () => {
      throw new Error("network hiccup");
    },
  });

  await createSelfServicePage(
    {
      signInFallbackError: "Sign-in failed",
      unavailableError: "Unavailable",
      formatExportSuccess: (filename) => `Downloaded ${filename}`,
    },
    deps
  );

  await dom.el("btn-sign-in").click();
  await dom.el("btn-export").click();
  assert.equal(dom.el("success-banner").hidden, false);

  await dom.el("btn-sign-out").click();
  assert.equal(dom.el("state-signed-out").hidden, false);
  assert.equal(dom.el("success-banner").hidden, true);
  assert.equal(dom.el("success-banner").textContent, "");

  await dom.el("btn-sign-in").click();
  assert.equal(signInCallCount, 2);
});

test("preserveStaticSuccessBanner keeps static HTML intact, gates delete button on checkbox, and serializes busy actions", async () => {
  const dom = createFakeDom({
    "btn-cancel": {},
    "confirm-checkbox": { checked: false },
    "btn-delete": { disabled: true },
    "export-success-note": { hidden: true, textContent: "" },
    "success-banner": { hidden: true, textContent: "Account permanently deleted." },
  });

  let exportCalls = 0;
  let signOutCalls = 0;
  let capturedCtx = null;
  const deleteDeferred = createDeferred();

  const { deps } = createDeps(dom, {
    exportJournal: async () => {
      exportCalls += 1;
      return { filename: "seshat-journal-2026-12-29.json" };
    },
    signOut: async (auth) => {
      signOutCalls += 1;
      auth.currentUser = null;
    },
  });

  await createSelfServicePage(
    {
      signOutButtonId: "btn-cancel",
      signInFallbackError: "Delete failed",
      exportFallbackError: "Export failed",
      unavailableError: "Unavailable",
      preserveStaticSuccessBanner: true,
      onSignedOut: () => {
        dom.el("confirm-checkbox").checked = false;
        dom.el("btn-delete").disabled = true;
        dom.el("export-success-note").textContent = "";
        dom.el("export-success-note").hidden = true;
      },
      onSignedIn: () => {
        dom.el("confirm-checkbox").checked = false;
        dom.el("confirm-checkbox").disabled = false;
        dom.el("btn-delete").disabled = true;
        dom.el("export-success-note").textContent = "";
        dom.el("export-success-note").hidden = true;
      },
      onControlsDisabledChange: (disabled) => {
        dom.el("confirm-checkbox").disabled = disabled;
        dom.el("btn-delete").disabled = disabled || !dom.el("confirm-checkbox").checked;
      },
      onExportStart: () => {
        dom.el("export-success-note").textContent = "";
        dom.el("export-success-note").hidden = true;
      },
      onExportSuccess: (filename) => {
        dom.el("export-success-note").textContent = `Download started (${filename}).`;
        dom.el("export-success-note").hidden = false;
      },
      onReady: (ctx) => {
        capturedCtx = ctx;
      },
    },
    deps
  );

  await dom.el("btn-sign-in").click();
  assert.equal(dom.el("success-banner").hidden, true);
  assert.equal(dom.el("success-banner").textContent, "Account permanently deleted.");

  await dom.el("btn-export").click();
  assert.equal(exportCalls, 1);
  assert.equal(dom.el("export-success-note").hidden, false);
  assert.equal(dom.el("btn-delete").disabled, true);
  assert.equal(dom.el("success-banner").hidden, true);
  assert.equal(dom.el("success-banner").textContent, "Account permanently deleted.");

  dom.el("confirm-checkbox").checked = true;
  capturedCtx.setSignedInControlsDisabled(false);
  assert.equal(dom.el("btn-delete").disabled, false);

  const deletePromise = capturedCtx.runSignedInAction(async () => {
    await deleteDeferred.promise;
    capturedCtx.showTerminalSuccess();
  });
  await Promise.resolve();

  // While deletion is in flight, concurrent export and cancel clicks are ignored.
  await dom.el("btn-export").click();
  await dom.el("btn-cancel").click();
  assert.equal(exportCalls, 1);
  assert.equal(signOutCalls, 0);

  deleteDeferred.resolve();
  await deletePromise;

  assert.equal(dom.el("state-signed-in").hidden, true);
  assert.equal(dom.el("state-signed-out").hidden, true);
  assert.equal(dom.el("success-banner").hidden, false);
  assert.equal(dom.el("success-banner").textContent, "Account permanently deleted.");
});

test("ctx.signOutSilently swallows sign-out failures and recovers to signed-out view", async () => {
  const dom = createFakeDom();
  let capturedCtx = null;
  let signedOutCalls = 0;

  const { deps } = createDeps(dom, {
    signOut: async () => {
      throw new Error("cleanup sign-out failed");
    },
  });

  await createSelfServicePage(
    {
      signInFallbackError: "Delete failed",
      unavailableError: "Unavailable",
      onSignedOut: () => {
        signedOutCalls += 1;
      },
      onReady: (ctx) => {
        capturedCtx = ctx;
      },
    },
    deps
  );

  await dom.el("btn-sign-in").click();
  const initialSignedOutCalls = signedOutCalls;

  await capturedCtx.runSignedInAction(async () => {
    await capturedCtx.signOutSilently();
    capturedCtx.setSignedOutView();
  });

  assert.equal(dom.el("state-signed-out").hidden, false);
  assert.equal(dom.el("state-signed-in").hidden, true);
  assert.equal(signedOutCalls, initialSignedOutCalls + 1);
  assert.equal(capturedCtx.isBusy(), false);
});

test("export failure clears status banner, shows exportFallbackError, and preserves checkbox gating", async () => {
  const dom = createFakeDom({
    "btn-cancel": {},
    "confirm-checkbox": { checked: false },
    "btn-delete": { disabled: true },
    "export-success-note": { hidden: true, textContent: "" },
    "success-banner": { hidden: true, textContent: "Account permanently deleted." },
  });

  const { deps } = createDeps(dom, {
    exportJournal: async (_db, _user, onStatus) => {
      onStatus("Loading journal tasks and archives…");
      throw new Error("export failed");
    },
  });

  await createSelfServicePage(
    {
      signOutButtonId: "btn-cancel",
      signInFallbackError: "Delete fallback error",
      exportFallbackError: "Export fallback error",
      unavailableError: "Unavailable",
      preserveStaticSuccessBanner: true,
      onControlsDisabledChange: (disabled) => {
        dom.el("confirm-checkbox").disabled = disabled;
        dom.el("btn-delete").disabled = disabled || !dom.el("confirm-checkbox").checked;
      },
      onExportStart: () => {
        dom.el("export-success-note").textContent = "";
        dom.el("export-success-note").hidden = true;
      },
    },
    deps
  );

  await dom.el("btn-sign-in").click();
  await dom.el("btn-export").click();

  assert.equal(dom.el("status-banner").hidden, true);
  assert.equal(dom.el("status-banner").textContent, "");
  assert.equal(dom.el("error-banner").hidden, false);
  assert.equal(dom.el("error-banner").textContent, "Export fallback error");
  assert.equal(dom.el("btn-export").disabled, false);
  assert.equal(dom.el("btn-cancel").disabled, false);
  assert.equal(dom.el("confirm-checkbox").disabled, false);
  assert.equal(dom.el("btn-delete").disabled, true);
  assert.equal(dom.el("success-banner").hidden, true);
  assert.equal(dom.el("success-banner").textContent, "Account permanently deleted.");
});

test("Firebase CDN imports are pinned to 13.4.0 exclusively in firebase-web.js", () => {
  const publicDir = new URL("./public/", import.meta.url);
  const jsFiles = readdirSync(publicDir).filter((name) => name.endsWith(".js"));
  for (const file of jsFiles) {
    const source = readFileSync(new URL(`./public/${file}`, import.meta.url), "utf8");
    const cdnMatches = [...source.matchAll(/https:\/\/www\.gstatic\.com\/firebasejs\/([^/]+)\//g)];
    if (file === "firebase-web.js") {
      assert.ok(cdnMatches.length >= 3);
      assert.ok(cdnMatches.every((match) => match[1] === "13.4.0"));
    } else {
      assert.equal(cdnMatches.length, 0, `${file} must not import Firebase CDN directly`);
    }
  }
  const exportNonEmptyLines = readFileSync(new URL("./public/export.js", import.meta.url), "utf8")
    .split("\n")
    .filter((line) => line.trim().length > 0);
  assert.ok(exportNonEmptyLines.length <= 25);
});

test("firebase-web.js preserves inMemoryPersistence, aligned database ID, single user-path helper, and metaRef-first deletion order", () => {
  const source = readFileSync(new URL("./public/firebase-web.js", import.meta.url), "utf8");
  const firebaseConfig = JSON.parse(readFileSync(new URL("../firebase.json", import.meta.url), "utf8"));
  const expectedDbId = firebaseConfig.firestore[0].database;

  assert.match(source, /persistence:\s*inMemoryPersistence/);
  assert.ok(source.includes(`export const FIRESTORE_DATABASE_ID = "${expectedDbId}";`));
  assert.equal((source.match(/"journal_meta"/g) || []).length, 1);
  assert.equal((source.match(/"archived_months"/g) || []).length, 1);
  assert.equal((source.match(/"tasks"/g) || []).length, 1);

  const deleteFnStart = source.indexOf("export async function deleteAllFirestoreUserData");
  assert.notEqual(deleteFnStart, -1);
  const deleteFnSource = source.slice(deleteFnStart);
  const metaDeleteIdx = deleteFnSource.search(/await\s+deleteDoc\(\s*metaRef\s*\)/);
  const archivedDeleteIdx = deleteFnSource.search(/deleteCollectionInBatches\(\s*db\s*,\s*archivedMonthsCol\b/);
  const tasksDeleteIdx = deleteFnSource.search(/deleteCollectionInBatches\(\s*db\s*,\s*tasksCol\b/);
  assert.ok(metaDeleteIdx > 0 && metaDeleteIdx < archivedDeleteIdx && archivedDeleteIdx < tasksDeleteIdx);
});

test("export.html, delete-account.html, and firebase.json preserve DOM IDs, ARIA live regions, and strict CSP", () => {
  const exportHtml = readFileSync(new URL("./public/export.html", import.meta.url), "utf8");
  const deleteHtml = readFileSync(new URL("./public/delete-account.html", import.meta.url), "utf8");
  const firebaseConfig = JSON.parse(readFileSync(new URL("../firebase.json", import.meta.url), "utf8"));

  for (const id of [
    "state-loading",
    "state-signed-out",
    "state-signed-in",
    "signed-in-email",
    "btn-sign-in",
    "btn-export",
    "status-banner",
    "error-banner",
    "success-banner",
  ]) {
    assert.ok(exportHtml.includes(`id="${id}"`), `export.html missing #${id}`);
    assert.ok(deleteHtml.includes(`id="${id}"`), `delete-account.html missing #${id}`);
  }
  assert.ok(exportHtml.includes('id="btn-sign-out"'));
  assert.ok(exportHtml.includes('src="/export.js"'));
  for (const id of ["btn-cancel", "confirm-checkbox", "btn-delete", "export-success-note"]) {
    assert.ok(deleteHtml.includes(`id="${id}"`), `delete-account.html missing #${id}`);
  }
  assert.ok(deleteHtml.includes('src="/delete-account.js"'));
  assert.ok(deleteHtml.includes("Account permanently deleted."));
  for (const html of [exportHtml, deleteHtml]) {
    assert.ok(html.includes('role="status" aria-live="polite"'));
    assert.ok(html.includes('role="alert"'));
  }
  const cspHeader = firebaseConfig.hosting.headers[0].headers.find(
    (header) => header.key === "Content-Security-Policy"
  );
  assert.ok(cspHeader.value.includes("script-src 'self' https://www.gstatic.com https://apis.google.com"));
  assert.ok(!cspHeader.value.includes("unsafe-inline"));
});
