const { test, describe } = require("node:test");
const assert = require("node:assert/strict");
const {
  BackendAuthError,
  createSuperAdminAuthService,
  sha256Hex,
} = require("./superAdminAuthCore");

const SUPER_ADMIN_UID = "QdWOPI7DOtR8ZHfv59Ws289MJFx1";
const NORMAL_USER_UID = "normal_user_uid_101";
const DEVICE_HWID = "device_hwid_hash_abcdef123456";

function createInMemoryFirestore() {
  const store = new Map();
  let autoId = 0;

  function docRef(colName, docId) {
    const resolvedId = docId || `auto_${++autoId}`;
    const key = `${colName}/${resolvedId}`;
    return {
      id: resolvedId,
      async get() {
        const data = store.get(key);
        return {
          id: resolvedId,
          exists: data !== undefined,
          data: () => (data ? { ...data } : undefined),
        };
      },
      async set(payload, options = {}) {
        const existing = options.merge ? (store.get(key) || {}) : {};
        store.set(key, { ...existing, ...payload });
      },
    };
  }

  return {
    store,
    collection(colName) {
      return {
        doc(docId) {
          return docRef(colName, docId);
        },
      };
    },
  };
}

function createFakeKeyAuthFetch({ validKey = "CC-SUPER-VALID-KEY", username = "SandipRoot" } = {}) {
  return async (url, init = {}) => {
    const bodyStr = init.body ? init.body.toString() : "";
    const params = new URLSearchParams(bodyStr);
    const type = params.get("type");

    if (url.includes("api/seller/")) {
      const reqUrl = new URL(url);
      const qKey = reqUrl.searchParams.get("key");
      const sellerKey = reqUrl.searchParams.get("sellerkey");
      if (sellerKey !== "expected-seller-secret" || qKey !== validKey) {
        return {
          json: async () => ({ success: false, message: "Seller verification denied." }),
        };
      }
      return {
        json: async () => ({ success: true, status: "active" }),
      };
    }

    if (type === "init") {
      return {
        json: async () => ({ success: true, sessionid: "ka_sess_init_001" }),
      };
    }

    if (type === "license") {
      if (params.get("key") === validKey && params.get("sessionid") === "ka_sess_init_001") {
        return {
          json: async () => ({
            success: true,
            info: { username },
            message: "Logged in!",
          }),
        };
      }
      return {
        json: async () => ({
          success: false,
          message: "Invalid or expired license key.",
        }),
      };
    }

    return {
      json: async () => ({ success: false, message: "Unsupported KeyAuth call." }),
    };
  };
}

describe("Super Admin Server-Side Auth Verification (Fail-Closed)", () => {
  test("Scenario 1: Valid KeyAuth + configured UID QdWOPI7DOtR8ZHfv59Ws289MJFx1 (role=SUPER_ADMIN, active=true) succeeds & hashes token", async () => {
    const db = createInMemoryFirestore();
    await db.collection("adminRoles").doc(SUPER_ADMIN_UID).set({
      role: "SUPER_ADMIN",
      active: true,
    });

    let currentMs = 1_700_000_000_000;
    const service = createSuperAdminAuthService({
      db,
      fetchImpl: createFakeKeyAuthFetch({ validKey: "LIVE-KEY-999", username: "SandipMaster" }),
      env: { KEYAUTH_APP_NAME: "App", KEYAUTH_OWNER_ID: "Owner", KEYAUTH_APP_VERSION: "1.0" },
      nowFn: () => currentMs,
    });

    const issued = await service.loginWithKeyAuthAndIssueSession({
      auth: { uid: SUPER_ADMIN_UID },
      data: { licenseKey: "LIVE-KEY-999", hwid: DEVICE_HWID },
    });

    assert.equal(issued.adminUid, SUPER_ADMIN_UID);
    assert.equal(issued.username, "SandipMaster");
    assert.ok(issued.sessionId.startsWith("sa_"));
    assert.ok(issued.sessionToken.length >= 32);
    assert.equal(issued.expiresAtMillis, currentMs + 12 * 3600 * 1000);

    // Server stores tokenHash instead of plaintext token
    const storedSession = db.store.get(`adminSessions/${issued.sessionId}`);
    assert.ok(storedSession);
    assert.equal(storedSession.tokenHash, sha256Hex(issued.sessionToken));
    assert.equal(storedSession.deviceHash, sha256Hex(DEVICE_HWID));
    assert.equal(storedSession.status, "ACTIVE");
    assert.equal(storedSession.sessionToken, undefined);

    // Audit log recorded
    const auditLogs = [...db.store.entries()].filter(([k]) => k.startsWith("adminAuditLogs/"));
    assert.equal(auditLogs.length, 1);
    assert.equal(auditLogs[0][1].action, "SUPER_ADMIN_LOGIN_SUCCESS");
  });

  test("Scenario 2: Normal user UID fails even with valid KeyAuth license key", async () => {
    const db = createInMemoryFirestore();
    await db.collection("adminRoles").doc(SUPER_ADMIN_UID).set({
      role: "SUPER_ADMIN",
      active: true,
    });

    const service = createSuperAdminAuthService({
      db,
      fetchImpl: createFakeKeyAuthFetch({ validKey: "LIVE-KEY-999" }),
    });

    await assert.rejects(
      () =>
        service.loginWithKeyAuthAndIssueSession({
          auth: { uid: NORMAL_USER_UID },
          data: { licenseKey: "LIVE-KEY-999", hwid: DEVICE_HWID },
        }),
      (err) => err instanceof BackendAuthError && err.code === "permission-denied"
    );
  });

  test("Scenario 3: Super Admin Role active=false is rejected on login and on existing session restore", async () => {
    const db = createInMemoryFirestore();
    await db.collection("adminRoles").doc(SUPER_ADMIN_UID).set({
      role: "SUPER_ADMIN",
      active: false,
    });

    const service = createSuperAdminAuthService({
      db,
      fetchImpl: createFakeKeyAuthFetch({ validKey: "LIVE-KEY-999" }),
    });

    await assert.rejects(
      () =>
        service.loginWithKeyAuthAndIssueSession({
          auth: { uid: SUPER_ADMIN_UID },
          data: { licenseKey: "LIVE-KEY-999", hwid: DEVICE_HWID },
        }),
      (err) => err instanceof BackendAuthError && err.code === "permission-denied"
    );

    // Flip active=true, login, then disable active=false and verify session check immediately denies!
    await db.collection("adminRoles").doc(SUPER_ADMIN_UID).set({ role: "SUPER_ADMIN", active: true });
    const issued = await service.loginWithKeyAuthAndIssueSession({
      auth: { uid: SUPER_ADMIN_UID },
      data: { licenseKey: "LIVE-KEY-999", hwid: DEVICE_HWID },
    });

    await db.collection("adminRoles").doc(SUPER_ADMIN_UID).set({ role: "SUPER_ADMIN", active: false });
    await assert.rejects(
      () =>
        service.verifySession({
          auth: { uid: SUPER_ADMIN_UID },
          data: { sessionId: issued.sessionId, sessionToken: issued.sessionToken, hwid: DEVICE_HWID },
        }),
      (err) => err instanceof BackendAuthError && err.code === "permission-denied"
    );
  });

  test("Scenario 4: Changing adminRoles.role away from SUPER_ADMIN immediately rejects login and restore", async () => {
    const db = createInMemoryFirestore();
    await db.collection("adminRoles").doc(SUPER_ADMIN_UID).set({
      role: "ADMIN",
      active: true,
    });

    const service = createSuperAdminAuthService({
      db,
      fetchImpl: createFakeKeyAuthFetch({ validKey: "LIVE-KEY-999" }),
    });

    await assert.rejects(
      () =>
        service.loginWithKeyAuthAndIssueSession({
          auth: { uid: SUPER_ADMIN_UID },
          data: { licenseKey: "LIVE-KEY-999", hwid: DEVICE_HWID },
        }),
      (err) => err instanceof BackendAuthError && err.code === "permission-denied"
    );
  });

  test("Scenario 5: Mismatched Firebase UID or mismatched device HWID cannot use persisted session", async () => {
    const db = createInMemoryFirestore();
    await db.collection("adminRoles").doc(SUPER_ADMIN_UID).set({ role: "SUPER_ADMIN", active: true });
    await db.collection("adminRoles").doc("another_admin_uid").set({ role: "SUPER_ADMIN", active: true });

    const service = createSuperAdminAuthService({
      db,
      fetchImpl: createFakeKeyAuthFetch({ validKey: "LIVE-KEY-999" }),
    });

    const issued = await service.loginWithKeyAuthAndIssueSession({
      auth: { uid: SUPER_ADMIN_UID },
      data: { licenseKey: "LIVE-KEY-999", hwid: DEVICE_HWID },
    });

    // Different Firebase user on same device must fail
    await assert.rejects(
      () =>
        service.verifySession({
          auth: { uid: "another_admin_uid" },
          data: { sessionId: issued.sessionId, sessionToken: issued.sessionToken, hwid: DEVICE_HWID },
        }),
      (err) => err instanceof BackendAuthError && err.code === "permission-denied"
    );

    // Same UID on different device HWID must fail
    await assert.rejects(
      () =>
        service.verifySession({
          auth: { uid: SUPER_ADMIN_UID },
          data: { sessionId: issued.sessionId, sessionToken: issued.sessionToken, hwid: "different_device_hwid_999" },
        }),
      (err) => err instanceof BackendAuthError && err.code === "permission-denied"
    );
  });

  test("Scenario 6: KeyAuth verification failure denies Super Admin access even for configured UID", async () => {
    const db = createInMemoryFirestore();
    await db.collection("adminRoles").doc(SUPER_ADMIN_UID).set({ role: "SUPER_ADMIN", active: true });

    const service = createSuperAdminAuthService({
      db,
      fetchImpl: createFakeKeyAuthFetch({ validKey: "LIVE-KEY-999" }),
    });

    await assert.rejects(
      () =>
        service.loginWithKeyAuthAndIssueSession({
          auth: { uid: SUPER_ADMIN_UID },
          data: { licenseKey: "WRONG-LICENSE-KEY", hwid: DEVICE_HWID },
        }),
      (err) => err instanceof BackendAuthError && err.code === "permission-denied"
    );

    const sessions = [...db.store.entries()].filter(([k]) => k.startsWith("adminSessions/"));
    assert.equal(sessions.length, 0);
  });

  test("Scenario 7 & 8: Valid session restores after app restart, then logout revokes session permanently", async () => {
    const db = createInMemoryFirestore();
    await db.collection("adminRoles").doc(SUPER_ADMIN_UID).set({ role: "SUPER_ADMIN", active: true });

    const service = createSuperAdminAuthService({
      db,
      fetchImpl: createFakeKeyAuthFetch({ validKey: "LIVE-KEY-999", username: "SandipMaster" }),
    });

    const issued = await service.loginWithKeyAuthAndIssueSession({
      auth: { uid: SUPER_ADMIN_UID },
      data: { licenseKey: "LIVE-KEY-999", hwid: DEVICE_HWID },
    });

    // App restart verification succeeds while valid & unrevoked
    const restored = await service.verifySession({
      auth: { uid: SUPER_ADMIN_UID },
      data: { sessionId: issued.sessionId, sessionToken: issued.sessionToken, hwid: DEVICE_HWID },
    });
    assert.equal(restored.valid, true);
    assert.equal(restored.adminUid, SUPER_ADMIN_UID);
    assert.equal(restored.username, "SandipMaster");

    // Explicit logout revokes server session
    const loggedOut = await service.logoutSession({
      auth: { uid: SUPER_ADMIN_UID },
      data: { sessionId: issued.sessionId },
    });
    assert.equal(loggedOut.revoked, true);

    // Subsequent session restore MUST fail closed
    await assert.rejects(
      () =>
        service.verifySession({
          auth: { uid: SUPER_ADMIN_UID },
          data: { sessionId: issued.sessionId, sessionToken: issued.sessionToken, hwid: DEVICE_HWID },
        }),
      (err) => err instanceof BackendAuthError && err.code === "permission-denied"
    );
  });
});

const { createAdminNotificationsService } = require("./adminNotificationsCore");

function createQueryableMemoryFirestore() {
  const base = createInMemoryFirestore();

  function listMatching(colName, filters) {
    const docs = [];
    for (const [key, val] of base.store.entries()) {
      if (!key.startsWith(`${colName}/`)) continue;
      const docId = key.slice(colName.length + 1);
      const ok = filters.every(([field, op, target]) => op === "==" && val[field] === target);
      if (ok) {
        docs.push({
          id: docId,
          exists: true,
          data: () => ({ ...val }),
        });
      }
    }
    return docs;
  }

  return {
    store: base.store,
    collection(colName) {
      const col = base.collection(colName);
      function queryBuilder(filters = []) {
        return {
          where(field, op, target) {
            return queryBuilder([...filters, [field, op, target]]);
          },
          async get() {
            const docs = listMatching(colName, filters);
            return { docs, empty: docs.length === 0 };
          },
        };
      }
      return {
        ...col,
        where(field, op, target) {
          return queryBuilder([[field, op, target]]);
        },
        async get() {
          const docs = listMatching(colName, []);
          return { docs, empty: docs.length === 0 };
        },
      };
    },
  };
}

describe("Super Admin Real-Time Notification Dispatcher & Lock-Screen Privacy", () => {
  test("Dispatches lock-screen safe push to active SUPER_ADMIN devices, stores full details in adminNotifications, and deactivates stale tokens", async () => {
    const db = createQueryableMemoryFirestore();
    await db.collection("adminRoles").doc(SUPER_ADMIN_UID).set({ role: "SUPER_ADMIN", active: true });
    await db.collection("adminRoles").doc("secondary_admin").set({ role: "SUPER_ADMIN", active: true });
    await db.collection("adminNotificationPrefs").doc(SUPER_ADMIN_UID).set({
      lockScreenSafe: true,
      payments: true,
    });
    await db.collection("adminNotificationPrefs").doc("secondary_admin").set({
      lockScreenSafe: false,
      payments: true,
    });

    await db.collection("adminDevices").doc("dev_safe").set({
      adminUid: SUPER_ADMIN_UID,
      fcmToken: "token_safe_valid",
      active: true,
    });
    await db.collection("adminDevices").doc("dev_full_stale").set({
      adminUid: "secondary_admin",
      fcmToken: "token_full_unregistered",
      active: true,
    });
    await db.collection("adminDevices").doc("dev_non_admin").set({
      adminUid: NORMAL_USER_UID,
      fcmToken: "token_should_never_receive",
      active: true,
    });

    const sentBatches = [];
    const messaging = {
      async sendEachForMulticast(payload) {
        sentBatches.push(payload);
        return {
          responses: payload.tokens.map((t) =>
            t === "token_full_unregistered"
              ? { success: false, error: { code: "messaging/registration-token-not-registered" } }
              : { success: true }
          ),
        };
      },
    };

    const svc = createAdminNotificationsService({ db, messaging, nowFn: () => 1700000000000 });
    const res = await svc.dispatchAdminEvent({
      eventId: "pay_evt_1",
      category: "PAYMENTS",
      title: "New bKash Payment",
      body: "User +8801711111111 TrxID BK99999 paid 500 BDT",
      safeBody: "New bKash/Nagad payment awaiting review.",
      adminSection: "PAYMENTS",
      targetId: "req_1",
      priority: "HIGH",
    });

    assert.equal(res.duplicateSkipped, false);
    assert.equal(res.sentCount, 1);
    assert.equal(res.deactivatedTokens, 1);
    assert.equal(sentBatches.length, 2);

    // Safe batch does NOT leak TrxID/phone on lock screen notification.body
    const safeBatch = sentBatches.find((b) => b.tokens.includes("token_safe_valid"));
    assert.ok(safeBatch);
    assert.equal(safeBatch.notification.body, "New bKash/Nagad payment awaiting review.");
    assert.equal(safeBatch.data.adminSection, "PAYMENTS");
    assert.equal(safeBatch.data.targetId, "req_1");

    // Full notification persisted in adminNotifications
    const historyDoc = db.store.get("adminNotifications/pay_evt_1");
    assert.ok(historyDoc);
    assert.ok(historyDoc.body.includes("BK99999"));
    assert.equal(historyDoc.read, false);

    // Non-admin device never got included
    const allSentTokens = sentBatches.flatMap((b) => b.tokens);
    assert.ok(!allSentTokens.includes("token_should_never_receive"));

    // Stale token deactivated automatically
    const staleDev = db.store.get("adminDevices/dev_full_stale");
    assert.equal(staleDev.active, false);
    assert.equal(staleDev.deactivatedReason, "messaging/registration-token-not-registered");

    // Duplicate eventId is skipped idempotently
    const dupRes = await svc.dispatchAdminEvent({
      eventId: "pay_evt_1",
      category: "PAYMENTS",
      title: "Duplicate",
      body: "Duplicate",
    });
    assert.equal(dupRes.duplicateSkipped, true);
  });

  test("Respects category preference opt-out per Super Admin operator", async () => {
    const db = createQueryableMemoryFirestore();
    await db.collection("adminRoles").doc(SUPER_ADMIN_UID).set({ role: "SUPER_ADMIN", active: true });
    await db.collection("adminNotificationPrefs").doc(SUPER_ADMIN_UID).set({
      support: false,
      lockScreenSafe: true,
    });
    await db.collection("adminDevices").doc("dev_1").set({
      adminUid: SUPER_ADMIN_UID,
      fcmToken: "tok_1",
      active: true,
    });

    let multicastCalled = false;
    const svc = createAdminNotificationsService({
      db,
      messaging: {
        async sendEachForMulticast() {
          multicastCalled = true;
          return { responses: [] };
        },
      },
    });

    const res = await svc.dispatchAdminEvent({
      eventId: "sup_evt_1",
      category: "SUPPORT",
      title: "New Ticket",
      body: "Help needed",
      adminSection: "SUPPORT_TICKETS",
    });

    assert.equal(res.sentCount, 0);
    assert.equal(multicastCalled, false);
    assert.ok(db.store.get("adminNotifications/sup_evt_1"));
  });
});

