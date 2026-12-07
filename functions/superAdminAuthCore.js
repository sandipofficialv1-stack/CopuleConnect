const crypto = require("node:crypto");

const KEYAUTH_API_URL = "https://keyauth.win/api/1.2/";
const KEYAUTH_SELLER_URL = "https://keyauth.win/api/seller/";
const SESSION_TTL_MS = 12 * 3600 * 1000;

class BackendAuthError extends Error {
  constructor(code, message) {
    super(message);
    this.name = "BackendAuthError";
    this.code = code;
  }
}

function sha256Hex(value) {
  return crypto.createHash("sha256").update(String(value || ""), "utf8").digest("hex");
}

function timingSafeHexEquals(expectedHex, actualHex) {
  if (
    typeof expectedHex !== "string" ||
    typeof actualHex !== "string" ||
    expectedHex.length === 0 ||
    expectedHex.length !== actualHex.length
  ) {
    return false;
  }
  try {
    const a = Buffer.from(expectedHex, "hex");
    const b = Buffer.from(actualHex, "hex");
    if (a.length === 0 || a.length !== b.length) return false;
    return crypto.timingSafeEqual(a, b);
  } catch {
    return false;
  }
}

function readMillis(tsOrNum) {
  if (!tsOrNum) return 0;
  if (typeof tsOrNum === "number") return tsOrNum;
  if (typeof tsOrNum.toMillis === "function") return tsOrNum.toMillis();
  if (tsOrNum instanceof Date) return tsOrNum.getTime();
  return 0;
}

/**
 * Pure dependency-injected Super Admin auth core used by Firebase Cloud Functions
 * and Node unit tests (fail-closed across Firebase Auth UID, Firestore adminRoles,
 * server-side KeyAuth verification, and revocable adminSessions).
 */
function createSuperAdminAuthService({
  db,
  fetchImpl = globalThis.fetch,
  env = process.env,
  nowFn = () => Date.now(),
  serverTimestampFn = () => new Date(nowFn()),
  timestampFromMillisFn = (ms) => new Date(ms),
}) {
  if (!db) throw new Error("Firestore db adapter is required.");

  async function writeAuditLog({ adminUid, adminUsername = "", action, targetType, targetId, summary }) {
    const ref = db.collection("adminAuditLogs").doc();
    await ref.set({
      adminUid: String(adminUid || ""),
      adminUsername: String(adminUsername || ""),
      action: String(action || ""),
      targetType: String(targetType || ""),
      targetId: String(targetId || ""),
      summary: String(summary || "").slice(0, 500),
      createdAt: serverTimestampFn(),
    });
    return ref.id;
  }

  async function assertVerifiedSuperAdminUid(auth) {
    if (!auth || typeof auth.uid !== "string" || !auth.uid.trim()) {
      throw new BackendAuthError("unauthenticated", "Firebase Authentication is required.");
    }
    const uid = auth.uid.trim();
    const roleSnap = await db.collection("adminRoles").doc(uid).get();
    if (!roleSnap.exists) {
      throw new BackendAuthError(
        "permission-denied",
        `Verified Super Admin role missing in adminRoles/${uid}.`
      );
    }
    const roleData = roleSnap.data() || {};
    if (roleData.active !== true || roleData.role !== "SUPER_ADMIN") {
      throw new BackendAuthError(
        "permission-denied",
        `Super Admin access denied for UID ${uid} (active=${Boolean(roleData.active)}, role=${String(roleData.role || "")}).`
      );
    }
    return { uid, roleData };
  }

  async function verifyKeyAuthServerSide({ licenseKey, hwid }) {
    if (typeof fetchImpl !== "function") {
      throw new BackendAuthError("failed-precondition", "HTTP client unavailable for KeyAuth verification.");
    }

    const appName = env.KEYAUTH_APP_NAME || "Sandipofficialv1's Application";
    const ownerId = env.KEYAUTH_OWNER_ID || "B5EWmnGeUY";
    const appVer = env.KEYAUTH_APP_VERSION || "1.0";
    const sellerKey = (env.KEYAUTH_SELLER_KEY || "").trim();
    const maskedKey = licenseKey.length > 6 ? `Key-${licenseKey.slice(0, 6)}***` : "SuperAdminKey";

    // Optional KeyAuth Seller API check when KEYAUTH_SELLER_KEY secret is configured
    if (sellerKey) {
      const sellerParams = new URLSearchParams({
        sellerkey: sellerKey,
        type: "info",
        key: licenseKey,
      });
      let sellerRes;
      try {
        const resp = await fetchImpl(`${KEYAUTH_SELLER_URL}?${sellerParams.toString()}`, {
          method: "GET",
          headers: { Accept: "application/json" },
        });
        sellerRes = await resp.json();
      } catch (err) {
        throw new BackendAuthError(
          "unavailable",
          `KeyAuth Seller verification unreachable: ${err && err.message ? err.message : "network error"}`
        );
      }
      if (!sellerRes || sellerRes.success !== true) {
        throw new BackendAuthError(
          "permission-denied",
          (sellerRes && sellerRes.message) || "KeyAuth Seller verification rejected this license key."
        );
      }
      if (String(sellerRes.status || "").toLowerCase() === "banned") {
        throw new BackendAuthError("permission-denied", "KeyAuth license key is banned.");
      }
    }

    // Standard server-side KeyAuth Client v1.2 init + license handshake
    let initRes;
    try {
      const initBody = new URLSearchParams({
        type: "init",
        ver: appVer,
        name: appName,
        ownerid: ownerId,
      });
      const resp = await fetchImpl(KEYAUTH_API_URL, {
        method: "POST",
        headers: { "Content-Type": "application/x-www-form-urlencoded", Accept: "application/json" },
        body: initBody,
      });
      initRes = await resp.json();
    } catch (err) {
      throw new BackendAuthError(
        "unavailable",
        `KeyAuth init request failed: ${err && err.message ? err.message : "network error"}`
      );
    }

    if (!initRes || initRes.success !== true || !initRes.sessionid) {
      throw new BackendAuthError(
        "failed-precondition",
        (initRes && initRes.message) || "KeyAuth server initialization failed."
      );
    }

    let loginRes;
    try {
      const licenseBody = new URLSearchParams({
        type: "license",
        key: licenseKey,
        hwid,
        sessionid: initRes.sessionid,
        name: appName,
        ownerid: ownerId,
      });
      const resp = await fetchImpl(KEYAUTH_API_URL, {
        method: "POST",
        headers: { "Content-Type": "application/x-www-form-urlencoded", Accept: "application/json" },
        body: licenseBody,
      });
      loginRes = await resp.json();
    } catch (err) {
      throw new BackendAuthError(
        "unavailable",
        `KeyAuth license check failed: ${err && err.message ? err.message : "network error"}`
      );
    }

    if (!loginRes || loginRes.success !== true) {
      throw new BackendAuthError(
        "permission-denied",
        (loginRes && loginRes.message) || "Invalid or expired KeyAuth license key."
      );
    }

    const resolvedLabel =
      loginRes.info && typeof loginRes.info.username === "string" && loginRes.info.username.trim()
        ? loginRes.info.username.trim()
        : maskedKey;

    const allowedUsernamesEnv = String(env.SUPER_ADMIN_KEYAUTH_USERNAMES || "")
      .split(",")
      .map((s) => s.trim().toLowerCase())
      .filter(Boolean);
    if (allowedUsernamesEnv.length > 0 && !allowedUsernamesEnv.includes(resolvedLabel.toLowerCase())) {
      throw new BackendAuthError(
        "permission-denied",
        "KeyAuth license owner is not in the authorized Super Admin allowlist."
      );
    }

    return { resolvedLabel, maskedKey };
  }

  async function loginWithKeyAuthAndIssueSession({ auth, data }) {
    const { uid } = await assertVerifiedSuperAdminUid(auth);
    const licenseKey = String(data?.licenseKey || "").trim();
    const hwid = String(data?.hwid || "").trim();

    if (!licenseKey) {
      throw new BackendAuthError("invalid-argument", "KeyAuth license key is required.");
    }
    if (!hwid || hwid.length < 8) {
      throw new BackendAuthError("invalid-argument", "Valid device HWID is required.");
    }

    const maskedKey = licenseKey.length > 6 ? `Key-${licenseKey.slice(0, 6)}***` : "SuperAdminKey";
    let keyAuthInfo;
    try {
      keyAuthInfo = await verifyKeyAuthServerSide({ licenseKey, hwid });
    } catch (err) {
      await writeAuditLog({
        adminUid: uid,
        adminUsername: maskedKey,
        action: "SUPER_ADMIN_LOGIN_FAILED",
        targetType: "adminSessions",
        targetId: uid,
        summary: `Server KeyAuth rejected login (${maskedKey}): ${err.message}`,
      }).catch(() => {});
      throw err;
    }

    const sessionId = `sa_${crypto.randomBytes(20).toString("hex")}`;
    const sessionToken = crypto.randomBytes(32).toString("hex");
    const tokenHash = sha256Hex(sessionToken);
    const deviceHash = sha256Hex(hwid);
    const nowMs = nowFn();
    const expiresAtMillis = nowMs + SESSION_TTL_MS;

    await db.collection("adminSessions").doc(sessionId).set({
      adminUid: uid,
      keyAuthUsername: keyAuthInfo.resolvedLabel,
      status: "ACTIVE",
      deviceHash,
      tokenHash,
      createdAt: serverTimestampFn(),
      updatedAt: serverTimestampFn(),
      lastVerifiedAt: serverTimestampFn(),
      expiresAt: timestampFromMillisFn(expiresAtMillis),
    });

    await writeAuditLog({
      adminUid: uid,
      adminUsername: keyAuthInfo.resolvedLabel,
      action: "SUPER_ADMIN_LOGIN_SUCCESS",
      targetType: "adminSessions",
      targetId: sessionId,
      summary: `Issued 12h server-verified Super Admin session for ${keyAuthInfo.resolvedLabel}`,
    });

    return {
      sessionId,
      sessionToken,
      adminUid: uid,
      username: keyAuthInfo.resolvedLabel,
      expiresAtMillis,
    };
  }

  async function verifySession({ auth, data }) {
    const { uid } = await assertVerifiedSuperAdminUid(auth);
    const sessionId = String(data?.sessionId || "").trim();
    const sessionToken = String(data?.sessionToken || "").trim();
    const hwid = String(data?.hwid || "").trim();

    if (!sessionId || !sessionToken || !hwid) {
      throw new BackendAuthError("invalid-argument", "Session ID, session token, and HWID are required.");
    }

    const sessionRef = db.collection("adminSessions").doc(sessionId);
    const snap = await sessionRef.get();
    if (!snap.exists) {
      throw new BackendAuthError("permission-denied", "Super Admin server session does not exist.");
    }

    const session = snap.data() || {};
    if (session.adminUid !== uid) {
      throw new BackendAuthError("permission-denied", "Session UID does not match authenticated Firebase user.");
    }
    if (session.status !== "ACTIVE") {
      throw new BackendAuthError("permission-denied", `Super Admin session is ${String(session.status || "INACTIVE")}.`);
    }

    const expiresAtMillis = readMillis(session.expiresAt);
    if (expiresAtMillis <= nowFn()) {
      await sessionRef.set(
        { status: "EXPIRED", updatedAt: serverTimestampFn() },
        { merge: true }
      ).catch(() => {});
      throw new BackendAuthError("permission-denied", "Super Admin server session has expired.");
    }

    const expectedTokenHash = String(session.tokenHash || "");
    if (!timingSafeHexEquals(expectedTokenHash, sha256Hex(sessionToken))) {
      throw new BackendAuthError("permission-denied", "Invalid Super Admin session token.");
    }

    const expectedDeviceHash = String(session.deviceHash || "");
    if (!timingSafeHexEquals(expectedDeviceHash, sha256Hex(hwid))) {
      throw new BackendAuthError("permission-denied", "Device mismatch for Super Admin session.");
    }

    await sessionRef.set(
      { lastVerifiedAt: serverTimestampFn(), updatedAt: serverTimestampFn() },
      { merge: true }
    ).catch(() => {});

    return {
      valid: true,
      sessionId,
      adminUid: uid,
      username: String(session.keyAuthUsername || "SuperAdmin"),
      expiresAtMillis,
    };
  }

  async function logoutSession({ auth, data }) {
    if (!auth || typeof auth.uid !== "string" || !auth.uid.trim()) {
      throw new BackendAuthError("unauthenticated", "Authentication is required.");
    }
    const uid = auth.uid.trim();
    const sessionId = String(data?.sessionId || "").trim();
    if (!sessionId) {
      throw new BackendAuthError("invalid-argument", "sessionId is required.");
    }

    const sessionRef = db.collection("adminSessions").doc(sessionId);
    const snap = await sessionRef.get();
    if (!snap.exists) {
      return { revoked: true, sessionId };
    }
    const session = snap.data() || {};
    let callerIsSuperAdmin = false;
    try {
      await assertVerifiedSuperAdminUid(auth);
      callerIsSuperAdmin = true;
    } catch {
      callerIsSuperAdmin = false;
    }

    if (session.adminUid !== uid && !callerIsSuperAdmin) {
      throw new BackendAuthError("permission-denied", "Not authorized to revoke this Super Admin session.");
    }

    await sessionRef.set(
      {
        status: "REVOKED",
        revokedBy: uid,
        updatedAt: serverTimestampFn(),
      },
      { merge: true }
    );

    const action = session.adminUid === uid ? "SUPER_ADMIN_LOGOUT" : "SESSION_REVOKE";
    await writeAuditLog({
      adminUid: uid,
      adminUsername: String(session.keyAuthUsername || uid),
      action,
      targetType: "adminSessions",
      targetId: sessionId,
      summary: `Revoked Super Admin session ${sessionId}`,
    });

    return { revoked: true, sessionId };
  }

  return {
    assertVerifiedSuperAdminUid,
    verifyKeyAuthServerSide,
    loginWithKeyAuthAndIssueSession,
    verifySession,
    logoutSession,
  };
}

module.exports = {
  BackendAuthError,
  createSuperAdminAuthService,
  sha256Hex,
  timingSafeHexEquals,
};
