/**
 * CoupleConnect Cloud Functions v2
 *
 * Security & Secrets:
 * - Never hardcode API keys, KeyAuth Seller Keys, GitHub tokens, or Admin credentials.
 * - Configure secrets via Firebase Secret Manager / environment variables:
 *     KEYAUTH_SELLER_KEY
 *     KEYAUTH_APP_NAME
 *     KEYAUTH_OWNER_ID
 *     KEYAUTH_APP_VERSION
 *     FIRESTORE_DATABASE_ID
 *     GITHUB_TOKEN (optional for private GitHub version sync)
 */

const crypto = require("node:crypto");
const { onCall, HttpsError } = require("firebase-functions/v2/https");
const {
  onDocumentCreated,
  onDocumentUpdated,
  onDocumentWritten,
} = require("firebase-functions/v2/firestore");
const { onSchedule } = require("firebase-functions/v2/scheduler");
const { initializeApp } = require("firebase-admin/app");
const { getFirestore, FieldValue, Timestamp } = require("firebase-admin/firestore");
const { getMessaging } = require("firebase-admin/messaging");

initializeApp();

const DATABASE_ID =
  process.env.FIRESTORE_DATABASE_ID ||
  "ai-studio-android-coupleco-ab1ceb08-40c1-4e64-8651-d1635e9aeaf6";

const db = getFirestore(DATABASE_ID);

const {
  BackendAuthError,
  createSuperAdminAuthService,
  sha256Hex,
} = require("./superAdminAuthCore");

const {
  createAdminNotificationsService,
} = require("./adminNotificationsCore");

const superAdminAuthService = createSuperAdminAuthService({
  db,
  fetchImpl: globalThis.fetch,
  env: process.env,
  nowFn: () => Date.now(),
  serverTimestampFn: () => FieldValue.serverTimestamp(),
  timestampFromMillisFn: (ms) => Timestamp.fromMillis(ms),
});

const adminNotificationsService = createAdminNotificationsService({
  db,
  messaging: getMessaging(),
  nowFn: () => Date.now(),
  serverTimestampFn: () => FieldValue.serverTimestamp(),
});

function toHttpsError(err) {
  if (err instanceof HttpsError) return err;
  if (err instanceof BackendAuthError) {
    return new HttpsError(err.code || "permission-denied", err.message);
  }
  return new HttpsError("internal", err && err.message ? err.message : "Internal backend error.");
}

function requireAuth(request) {
  if (!request.auth || !request.auth.uid) {
    throw new HttpsError("unauthenticated", "Authentication is required.");
  }
  return request.auth;
}

async function assertSuperAdmin(request) {
  const auth = requireAuth(request);
  const roleSnap = await db.collection("adminRoles").doc(auth.uid).get();
  if (!roleSnap.exists || roleSnap.data().active !== true || roleSnap.data().role !== "SUPER_ADMIN") {
    throw new HttpsError("permission-denied", "Verified Super Admin privileges are required.");
  }
  return auth;
}

async function verifyActiveAdminSession(uid, sessionId) {
  if (!sessionId || typeof sessionId !== "string") return false;
  const snap = await db.collection("adminSessions").doc(sessionId).get();
  if (!snap.exists) return false;
  const data = snap.data();
  const nowMs = Date.now();
  const expiresMs =
    data.expiresAt && typeof data.expiresAt.toMillis === "function" ? data.expiresAt.toMillis() : 0;
  return data.adminUid === uid && data.status === "ACTIVE" && expiresMs > nowMs;
}

async function requireVerifiedAdminCall(request) {
  const auth = await assertSuperAdmin(request);
  const sessionId = String(request.data?.sessionId || "").trim();
  if (!(await verifyActiveAdminSession(auth.uid, sessionId))) {
    throw new HttpsError("permission-denied", "Expired or revoked Super Admin session.");
  }
  return { auth, sessionId };
}

async function writeAuditLog(
  txOrDb,
  { adminUid, adminUsername = "", action, targetType, targetId, summary, metadata = {} }
) {
  const ref = db.collection("adminAuditLogs").doc();
  const payload = {
    adminUid,
    adminUsername,
    action,
    targetType,
    targetId: String(targetId || ""),
    summary: String(summary || "").slice(0, 500),
    metadata,
    createdAt: FieldValue.serverTimestamp(),
  };
  if (typeof txOrDb.set === "function") {
    txOrDb.set(ref, payload);
  } else {
    await ref.set(payload);
  }
  return ref.id;
}

/**
 * 1. Atomic Numeric UID Allocator (idempotent, collision-free, backfills existing users).
 */
exports.allocateNumericUid = onCall({ region: "us-central1" }, async (request) => {
  const auth = requireAuth(request);
  const targetUid =
    typeof request.data?.targetUid === "string" && request.data.targetUid
      ? request.data.targetUid
      : auth.uid;

  if (targetUid !== auth.uid) {
    await assertSuperAdmin(request);
  }

  const userRef = db.collection("users").doc(targetUid);
  const counterRef = db.collection("uidCounters").doc("users");

  return await db.runTransaction(async (tx) => {
    const userSnap = await tx.get(userRef);
    const existingData = userSnap.exists ? userSnap.data() : {};
    if (typeof existingData.uidNumber === "number" && existingData.uidNumber >= 100000) {
      return { uidNumber: existingData.uidNumber, allocatedNow: false };
    }

    const counterSnap = await tx.get(counterRef);
    const currentNext =
      counterSnap.exists && typeof counterSnap.data().nextUid === "number"
        ? counterSnap.data().nextUid
        : 100001;
    const allocatedUidNumber = currentNext;

    const registryRef = db.collection("userUidRegistry").doc(String(allocatedUidNumber));
    const regSnap = await tx.get(registryRef);
    if (regSnap.exists && regSnap.data().uid !== targetUid) {
      throw new HttpsError("aborted", "UID collision detected; retry transaction.");
    }

    tx.set(
      counterRef,
      {
        nextUid: allocatedUidNumber + 1,
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );

    tx.set(registryRef, {
      uid: targetUid,
      uidNumber: allocatedUidNumber,
      email: existingData.email || auth.token.email || null,
      createdAt: FieldValue.serverTimestamp(),
    });

    if (userSnap.exists) {
      tx.update(userRef, {
        uidNumber: allocatedUidNumber,
        updatedAt: FieldValue.serverTimestamp(),
      });
    }
    return { uidNumber: allocatedUidNumber, allocatedNow: true };
  });
});

/**
 * 2. Idempotent Wallet Sync + One-Time Local Rewards Migration
 */
exports.syncAndMigrateWallet = onCall({ region: "us-central1" }, async (request) => {
  const auth = requireAuth(request);
  const uid = auth.uid;
  const localCoins = Math.max(0, Math.min(50000, Number(request.data?.localCoins || 0)));
  const localExpiresAtMillis = Math.max(0, Number(request.data?.localExpiresAtMillis || 0));
  const localClaims = request.data?.claims || {};

  const walletRef = db.collection("wallets").doc(uid);

  return await db.runTransaction(async (tx) => {
    const walletSnap = await tx.get(walletRef);
    const now = Timestamp.now();

    if (!walletSnap.exists) {
      const initialBalance = Math.trunc(localCoins);
      const docData = {
        userId: uid,
        balance: initialBalance,
        lovePointsExpiresAtMillis: localExpiresAtMillis,
        starterClaimed: Boolean(localClaims.starterClaimed),
        welcomeBonusClaimed: Boolean(localClaims.welcomeBonusClaimed),
        newConnectionMilestoneClaimed: Boolean(localClaims.newConnectionMilestoneClaimed),
        connectPartnerMilestoneClaimed: Boolean(localClaims.connectPartnerMilestoneClaimed),
        dailyResetDay: String(localClaims.dailyResetDay || ""),
        dailyFileManagerClaimed: Boolean(localClaims.dailyFileManagerClaimed),
        dailyRingSessionsClaimed: Boolean(localClaims.dailyRingSessionsClaimed),
        dailyAdminLoginsClaimed: Boolean(localClaims.dailyAdminLoginsClaimed),
        dailyAppUseClaimed: Boolean(localClaims.dailyAppUseClaimed),
        dailyMessageClaimed: Boolean(localClaims.dailyMessageClaimed),
        accountStatus: "ACTIVE",
        migratedFromLocal: true,
        migratedAt: now,
        createdAt: now,
        updatedAt: now,
      };
      tx.set(walletRef, docData);

      if (initialBalance > 0) {
        tx.set(db.collection("walletTransactions").doc(), {
          userId: uid,
          delta: initialBalance,
          balanceBefore: 0,
          balanceAfter: initialBalance,
          source: "LOCAL_MIGRATION",
          reason: "One-time migration from local wallet store",
          idempotencyKey: `local_mig_${uid}`,
          createdAt: now,
        });
      }
      return { migrated: true, balance: initialBalance, conflictResolvedWithServer: false };
    }

    const existing = walletSnap.data();
    const serverBalance = Number(existing.balance || 0);
    const shouldMerge = !existing.migratedFromLocal && localCoins > serverBalance;
    if (shouldMerge) {
      const delta = Math.trunc(localCoins - serverBalance);
      tx.update(walletRef, {
        balance: Math.trunc(localCoins),
        lovePointsExpiresAtMillis: Math.max(
          Number(existing.lovePointsExpiresAtMillis || 0),
          localExpiresAtMillis
        ),
        starterClaimed: Boolean(existing.starterClaimed || localClaims.starterClaimed),
        welcomeBonusClaimed: Boolean(existing.welcomeBonusClaimed || localClaims.welcomeBonusClaimed),
        newConnectionMilestoneClaimed: Boolean(
          existing.newConnectionMilestoneClaimed || localClaims.newConnectionMilestoneClaimed
        ),
        connectPartnerMilestoneClaimed: Boolean(
          existing.connectPartnerMilestoneClaimed || localClaims.connectPartnerMilestoneClaimed
        ),
        migratedFromLocal: true,
        migratedAt: now,
        updatedAt: now,
      });
      tx.set(db.collection("walletTransactions").doc(), {
        userId: uid,
        delta,
        balanceBefore: serverBalance,
        balanceAfter: Math.trunc(localCoins),
        source: "LOCAL_MIGRATION_RECONCILED",
        reason: "Merged unmigrated local coins into Firestore wallet",
        idempotencyKey: `local_mig_reconcile_${uid}`,
        createdAt: now,
      });
      return { migrated: true, balance: Math.trunc(localCoins), conflictResolvedWithServer: false };
    }

    if (!existing.migratedFromLocal) {
      tx.update(walletRef, { migratedFromLocal: true, migratedAt: now, updatedAt: now });
    }
    return {
      migrated: false,
      balance: serverBalance,
      conflictResolvedWithServer: localCoins > 0 && localCoins !== serverBalance,
    };
  });
});

/**
 * 3. Claim Reward / Daily Task with Idempotency Guard + Immutable Wallet Ledger
 */
exports.claimRewardOrTask = onCall({ region: "us-central1" }, async (request) => {
  const auth = requireAuth(request);
  const uid = auth.uid;
  const rewardKey = String(request.data?.rewardKey || "").trim();
  const dayKey = String(request.data?.dayKey || "once").trim();
  const idempotencyKey = `${uid}_${rewardKey}_${dayKey}`;

  if (!rewardKey || rewardKey.length > 64) {
    throw new HttpsError("invalid-argument", "Invalid reward key.");
  }

  const fixedRewards = {
    STARTER_BUNDLE: { coins: 60, expiryDays: 2, flag: "starterClaimed" },
    WELCOME_BONUS: { coins: 20, expiryDays: 7, flag: "welcomeBonusClaimed" },
    NEW_CONNECTION_MILESTONE: { coins: 50, expiryDays: 7, flag: "newConnectionMilestoneClaimed" },
    CONNECT_PARTNER_MILESTONE: { coins: 100, expiryDays: 7, flag: "connectPartnerMilestoneClaimed" },
    FILE_MANAGER: { coins: 5, expiryDays: 2, dailyFlag: "dailyFileManagerClaimed" },
    RING_PARTNER: { coins: 10, expiryDays: 2, dailyFlag: "dailyRingSessionsClaimed" },
    ADMIN_LOGIN: { coins: 10, expiryDays: 2, dailyFlag: "dailyAdminLoginsClaimed" },
    APP_USE: { coins: 20, expiryDays: 2, dailyFlag: "dailyAppUseClaimed" },
    MESSAGE_USE: { coins: 10, expiryDays: 2, dailyFlag: "dailyMessageClaimed" },
  };

  let spec = fixedRewards[rewardKey] || null;
  if (!spec) {
    const dynamicRewardSnap = await db.collection("rewards").doc(rewardKey).get();
    if (!dynamicRewardSnap.exists || dynamicRewardSnap.data().active !== true) {
      throw new HttpsError("not-found", "Reward not available.");
    }
    const rData = dynamicRewardSnap.data();
    spec = {
      coins: Math.max(1, Math.min(5000, Number(rData.coins || 0))),
      expiryDays: Math.max(1, Number(rData.expiryDays || 2)),
      flag: null,
    };
  }

  const claimRef = db.collection("rewardClaims").doc(idempotencyKey);
  const walletRef = db.collection("wallets").doc(uid);

  return await db.runTransaction(async (tx) => {
    const [claimSnap, walletSnap] = await Promise.all([tx.get(claimRef), tx.get(walletRef)]);
    if (claimSnap.exists) {
      throw new HttpsError("already-exists", "Reward already claimed.");
    }

    const wallet = walletSnap.exists
      ? walletSnap.data()
      : { balance: 0, lovePointsExpiresAtMillis: 0 };
    if (wallet.accountStatus === "BANNED" || wallet.accountStatus === "SUSPENDED") {
      throw new HttpsError("permission-denied", "Account is currently restricted.");
    }
    if (spec.flag && wallet[spec.flag] === true) {
      throw new HttpsError("already-exists", "One-time milestone already claimed.");
    }

    const nowMs = Date.now();
    const currentBal = Number(wallet.balance || 0);
    const nextBal = currentBal + spec.coins;
    const minExpiry = nowMs + spec.expiryDays * 86400000;
    const nextExpiry = Math.max(Number(wallet.lovePointsExpiresAtMillis || 0), minExpiry);
    const now = Timestamp.now();

    const walletUpdates = {
      userId: uid,
      balance: nextBal,
      lovePointsExpiresAtMillis: nextExpiry,
      updatedAt: now,
    };
    if (!walletSnap.exists) walletUpdates.createdAt = now;
    if (spec.flag) walletUpdates[spec.flag] = true;
    if (spec.dailyFlag) {
      walletUpdates.dailyResetDay = dayKey;
      walletUpdates[spec.dailyFlag] = true;
    }

    tx.set(walletRef, walletUpdates, { merge: true });
    tx.set(claimRef, {
      userId: uid,
      rewardKey,
      dayKey,
      coinsGranted: spec.coins,
      createdAt: now,
    });
    tx.set(db.collection("walletTransactions").doc(), {
      userId: uid,
      delta: spec.coins,
      balanceBefore: currentBal,
      balanceAfter: nextBal,
      source: "REWARD_CLAIM",
      reason: `Claimed ${rewardKey}`,
      idempotencyKey,
      createdAt: now,
    });

    return { balance: nextBal, lovePointsExpiresAtMillis: nextExpiry, coinsGranted: spec.coins };
  });
});

/**
 * 4. Verify Super Admin KeyAuth + Firebase UID + adminRoles & Issue Server-Backed Session Token
 */
exports.verifySuperAdminKeyAuth = onCall({ region: "us-central1" }, async (request) => {
  try {
    return await superAdminAuthService.loginWithKeyAuthAndIssueSession({
      auth: request.auth,
      data: request.data || {},
    });
  } catch (err) {
    throw toHttpsError(err);
  }
});

/**
 * 4b. Verify Persisted Super Admin Session on App Launch / Refresh (Fail-Closed)
 */
exports.verifySuperAdminSession = onCall({ region: "us-central1" }, async (request) => {
  try {
    return await superAdminAuthService.verifySession({
      auth: request.auth,
      data: request.data || {},
    });
  } catch (err) {
    throw toHttpsError(err);
  }
});

/**
 * 4c. Explicit Super Admin Logout / Server Session Revocation
 */
exports.logoutSuperAdminSession = onCall({ region: "us-central1" }, async (request) => {
  try {
    return await superAdminAuthService.logoutSession({
      auth: request.auth,
      data: request.data || {},
    });
  } catch (err) {
    throw toHttpsError(err);
  }
});

/**
 * 4d. Register & Unregister Super Admin FCM Device Token
 */
exports.registerSuperAdminDevice = onCall({ region: "us-central1" }, async (request) => {
  const { auth } = await requireVerifiedAdminCall(request);
  const fcmToken = String(request.data?.fcmToken || "").trim();
  const hwid = String(request.data?.hwid || "").trim();
  const deviceLabel = String(request.data?.deviceLabel || "Android Device").trim().slice(0, 80);

  if (!fcmToken || !hwid) {
    throw new HttpsError("invalid-argument", "fcmToken and hwid are required.");
  }

  const deviceId = `${auth.uid}_${sha256Hex(hwid).slice(0, 24)}`;
  await db.collection("adminDevices").doc(deviceId).set(
    {
      adminUid: auth.uid,
      fcmToken,
      deviceLabel,
      hwidHash: sha256Hex(hwid),
      active: true,
      lastSeenAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp(),
      createdAt: FieldValue.serverTimestamp(),
    },
    { merge: true }
  );

  return { registered: true, deviceId };
});

exports.unregisterSuperAdminDevice = onCall({ region: "us-central1" }, async (request) => {
  const auth = requireAuth(request);
  const hwid = String(request.data?.hwid || "").trim();
  if (!hwid) throw new HttpsError("invalid-argument", "hwid is required.");
  const deviceId = `${auth.uid}_${sha256Hex(hwid).slice(0, 24)}`;
  await db.collection("adminDevices").doc(deviceId).set(
    {
      active: false,
      deactivatedReason: "MANUAL_LOGOUT",
      updatedAt: FieldValue.serverTimestamp(),
    },
    { merge: true }
  );
  return { unregistered: true, deviceId };
});

/**
 * 5. Super Admin Separate Coin Credit / Debit / Gift Adjustment
 */
exports.adminAdjustWallet = onCall({ region: "us-central1" }, async (request) => {
  const { auth } = await requireVerifiedAdminCall(request);

  const targetUid = String(request.data?.targetUid || "").trim();
  const actionType = String(request.data?.actionType || "").trim().toUpperCase();
  const rawDelta = Math.trunc(Number(request.data?.delta || 0));
  const rawAmount = Math.trunc(Number(request.data?.amount || Math.abs(rawDelta)));
  const validityDays = request.data?.validityDays != null ? Math.trunc(Number(request.data.validityDays)) : null;
  const reason = String(request.data?.reason || "Super Admin balance adjustment").trim();
  const newExpiryMillis =
    request.data?.newExpiryMillis != null ? Number(request.data.newExpiryMillis) : null;
  const accountStatus = request.data?.accountStatus ? String(request.data.accountStatus) : null;

  if (!targetUid) throw new HttpsError("invalid-argument", "targetUid is required.");
  if (accountStatus && !["ACTIVE", "SUSPENDED", "BANNED"].includes(accountStatus)) {
    throw new HttpsError("invalid-argument", "Invalid accountStatus.");
  }

  let effectiveDelta = rawDelta;
  let ledgerSource = "SUPER_ADMIN_ADJUST";
  if (actionType === "CREDIT") {
    effectiveDelta = Math.abs(rawAmount);
    ledgerSource = "SUPER_ADMIN_CREDIT";
  } else if (actionType === "DEBIT") {
    effectiveDelta = -Math.abs(rawAmount);
    ledgerSource = "SUPER_ADMIN_DEBIT";
  } else if (actionType === "GIFT") {
    effectiveDelta = Math.abs(rawAmount);
    ledgerSource = "SUPER_ADMIN_GIFT";
  }

  const walletRef = db.collection("wallets").doc(targetUid);
  return await db.runTransaction(async (tx) => {
    const snap = await tx.get(walletRef);
    const current = snap.exists
      ? snap.data()
      : { balance: 0, lovePointsExpiresAtMillis: 0, accountStatus: "ACTIVE" };
    const beforeBal = Number(current.balance || 0);
    const afterBal = Math.max(0, beforeBal + effectiveDelta);
    const nowMs = Date.now();

    let nextExpiry = Number(current.lovePointsExpiresAtMillis || 0);
    if (newExpiryMillis != null) {
      nextExpiry = Math.max(0, newExpiryMillis);
    } else if (validityDays && validityDays > 0 && effectiveDelta > 0) {
      nextExpiry = Math.max(nowMs, nextExpiry) + validityDays * 86400000;
    }

    const nextStatus = accountStatus || current.accountStatus || "ACTIVE";
    const now = Timestamp.now();

    tx.set(
      walletRef,
      {
        userId: targetUid,
        balance: afterBal,
        lovePointsExpiresAtMillis: nextExpiry,
        accountStatus: nextStatus,
        updatedAt: now,
        ...(snap.exists ? {} : { createdAt: now }),
      },
      { merge: true }
    );

    if (accountStatus) {
      tx.set(
        db.collection("users").doc(targetUid),
        {
          accountStatus: nextStatus,
          updatedAt: now,
        },
        { merge: true }
      );
    }

    const appliedDelta = afterBal - beforeBal;
    if (appliedDelta !== 0 || effectiveDelta !== 0) {
      tx.set(db.collection("walletTransactions").doc(), {
        userId: targetUid,
        delta: appliedDelta,
        balanceBefore: beforeBal,
        balanceAfter: afterBal,
        source: ledgerSource,
        reason: reason.slice(0, 240),
        idempotencyKey: `admin_adj_${nowMs}_${crypto.randomBytes(4).toString("hex")}`,
        adminId: auth.uid,
        createdAt: now,
      });
    }

    await writeAuditLog(tx, {
      adminUid: auth.uid,
      action: ledgerSource,
      targetType: "wallets",
      targetId: targetUid,
      summary: `${ledgerSource} ${beforeBal} -> ${afterBal} (${appliedDelta >= 0 ? "+" : ""}${appliedDelta}). ${reason}`,
    });

    return {
      balance: afterBal,
      lovePointsExpiresAtMillis: nextExpiry,
      accountStatus: nextStatus,
      appliedDelta,
    };
  });
});

/**
 * 5b. Super Admin Membership Management (Gift / Extend / Revoke / Activate)
 */
exports.adminManageMembership = onCall({ region: "us-central1" }, async (request) => {
  const { auth } = await requireVerifiedAdminCall(request);
  const targetUid = String(request.data?.targetUid || "").trim();
  const action = String(request.data?.action || "GIFT").trim().toUpperCase();
  const packageId = String(request.data?.packageId || "custom").trim();
  const tierName = String(request.data?.tierName || "Premium Membership").trim().slice(0, 80);
  const durationDays = Math.max(1, Math.min(3650, Math.trunc(Number(request.data?.durationDays || 30))));
  const bonusCoins = Math.max(0, Math.min(100000, Math.trunc(Number(request.data?.bonusCoins || 0))));
  const subscriptionId = String(request.data?.subscriptionId || "").trim();
  const reason = String(request.data?.reason || "Super Admin membership update").trim().slice(0, 240);

  if (!targetUid) throw new HttpsError("invalid-argument", "targetUid is required.");
  if (!["GIFT", "EXTEND", "REVOKE", "ACTIVATE"].includes(action)) {
    throw new HttpsError("invalid-argument", "Invalid membership action.");
  }

  const nowMs = Date.now();
  const now = Timestamp.now();

  if (action === "REVOKE") {
    const subsSnap = subscriptionId
      ? [await db.collection("userSubscriptions").doc(subscriptionId).get()]
      : (
          await db
            .collection("userSubscriptions")
            .where("userId", "==", targetUid)
            .where("status", "==", "ACTIVE")
            .get()
        ).docs;

    const batch = db.batch();
    let count = 0;
    for (const sDoc of subsSnap) {
      if (sDoc.exists) {
        batch.set(
          db.collection("userSubscriptions").doc(sDoc.id),
          { status: "REVOKED", revokedBy: auth.uid, updatedAt: now },
          { merge: true }
        );
        count += 1;
      }
    }
    batch.set(
      db.collection("wallets").doc(targetUid),
      { lovePointsExpiresAtMillis: 0, updatedAt: now },
      { merge: true }
    );
    batch.set(db.collection("userNotifications").doc(), {
      userId: targetUid,
      title: "Membership Updated",
      body: `An administrator revoked active membership.${reason ? ` (${reason})` : ""}`,
      type: "SUBSCRIPTION_STATUS",
      read: false,
      createdAt: now,
      updatedAt: now,
    });
    await batch.commit();
    await writeAuditLog(db, {
      adminUid: auth.uid,
      action: "MEMBERSHIP_REVOKED",
      targetType: "userSubscriptions",
      targetId: targetUid,
      summary: `Revoked ${count} subscription(s) for ${targetUid}. ${reason}`,
    });
    return { status: "REVOKED", affected: count };
  }

  const walletRef = db.collection("wallets").doc(targetUid);
  return await db.runTransaction(async (tx) => {
    const wSnap = await tx.get(walletRef);
    const wData = wSnap.exists ? wSnap.data() : { balance: 0, lovePointsExpiresAtMillis: 0 };
    const beforeBal = Number(wData.balance || 0);
    const afterBal = beforeBal + bonusCoins;
    const baseExpiry =
      action === "EXTEND"
        ? Math.max(nowMs, Number(wData.lovePointsExpiresAtMillis || 0))
        : nowMs;
    const nextExpiry = baseExpiry + durationDays * 86400000;

    tx.set(
      walletRef,
      {
        userId: targetUid,
        balance: afterBal,
        lovePointsExpiresAtMillis: nextExpiry,
        updatedAt: now,
        ...(wSnap.exists ? {} : { createdAt: now }),
      },
      { merge: true }
    );

    const subDocRef = subscriptionId
      ? db.collection("userSubscriptions").doc(subscriptionId)
      : db.collection("userSubscriptions").doc(`${targetUid}_admin_${nowMs}`);
    tx.set(
      subDocRef,
      {
        userId: targetUid,
        packageId,
        tierName,
        status: "ACTIVE",
        grantedByAdmin: auth.uid,
        startsAtMillis: nowMs,
        expiresAtMillis: nextExpiry,
        lovePointsGranted: bonusCoins,
        updatedAt: now,
        createdAt: now,
      },
      { merge: true }
    );

    if (bonusCoins > 0) {
      tx.set(db.collection("walletTransactions").doc(), {
        userId: targetUid,
        delta: bonusCoins,
        balanceBefore: beforeBal,
        balanceAfter: afterBal,
        source: `MEMBERSHIP_${action}`,
        reason: `${action} ${tierName} (+${durationDays}d): ${reason}`,
        idempotencyKey: `mem_${action}_${targetUid}_${nowMs}`,
        adminId: auth.uid,
        createdAt: now,
      });
    }

    tx.set(db.collection("userNotifications").doc(), {
      userId: targetUid,
      title: `${tierName} ${action === "EXTEND" ? "Extended" : "Activated"}`,
      body: `Membership valid for ${durationDays} day(s)${bonusCoins > 0 ? ` with +${bonusCoins} Love Points` : ""}.`,
      type: "SUBSCRIPTION_STATUS",
      read: false,
      createdAt: now,
      updatedAt: now,
    });

    await writeAuditLog(tx, {
      adminUid: auth.uid,
      action: `MEMBERSHIP_${action}`,
      targetType: "userSubscriptions",
      targetId: targetUid,
      summary: `${action} ${tierName} (${durationDays}d, +${bonusCoins} coins) for ${targetUid}.`,
    });

    return {
      status: "ACTIVE",
      subscriptionId: subDocRef.id,
      expiresAtMillis: nextExpiry,
      balance: afterBal,
    };
  });
});

/**
 * 5c. Super Admin User Moderation (Ban / Timed Suspension / Reactivate + Log)
 */
exports.adminSetUserModeration = onCall({ region: "us-central1" }, async (request) => {
  const { auth } = await requireVerifiedAdminCall(request);
  const targetUid = String(request.data?.targetUid || "").trim();
  const status = String(request.data?.status || "").trim().toUpperCase();
  const durationHours = Math.max(0, Math.min(8760, Number(request.data?.durationHours || 0)));
  const reason = String(request.data?.reason || "Moderation action by Super Admin").trim().slice(0, 300);

  if (!targetUid) throw new HttpsError("invalid-argument", "targetUid is required.");
  if (!["ACTIVE", "SUSPENDED", "BANNED"].includes(status)) {
    throw new HttpsError("invalid-argument", "Invalid moderation status.");
  }

  const nowMs = Date.now();
  const banExpiresAtMillis =
    status === "SUSPENDED" && durationHours > 0 ? nowMs + Math.round(durationHours * 3600000) : 0;
  const now = Timestamp.now();

  const batch = db.batch();
  batch.set(
    db.collection("users").doc(targetUid),
    {
      accountStatus: status,
      banReason: status === "ACTIVE" ? "" : reason,
      banExpiresAtMillis,
      updatedAt: now,
    },
    { merge: true }
  );
  batch.set(
    db.collection("wallets").doc(targetUid),
    {
      userId: targetUid,
      accountStatus: status,
      updatedAt: now,
    },
    { merge: true }
  );
  batch.set(db.collection("userModerationLogs").doc(), {
    userId: targetUid,
    adminUid: auth.uid,
    action: status,
    reason: reason || status,
    durationHours,
    banExpiresAtMillis,
    createdAt: now,
  });
  await batch.commit();

  await writeAuditLog(db, {
    adminUid: auth.uid,
    action: `USER_MODERATION_${status}`,
    targetType: "users",
    targetId: targetUid,
    summary: `Set ${targetUid} -> ${status}${durationHours > 0 ? ` (${durationHours}h)` : ""}. ${reason}`,
  });

  return { status, banExpiresAtMillis };
});

/**
 * 5d. Super Admin Numeric UID / Search Lookup
 */
exports.adminLookupByNumericUid = onCall({ region: "us-central1" }, async (request) => {
  await requireVerifiedAdminCall(request);
  const query = String(request.data?.query || "").trim();
  if (!query) throw new HttpsError("invalid-argument", "query is required.");

  let targetUid = "";
  if (/^\d{5,}$/.test(query)) {
    const regSnap = await db.collection("userUidRegistry").doc(query).get();
    if (regSnap.exists && regSnap.data().uid) {
      targetUid = regSnap.data().uid;
    } else {
      const qSnap = await db.collection("users").where("uidNumber", "==", Number(query)).limit(1).get();
      if (!qSnap.empty) targetUid = qSnap.docs[0].id;
    }
  } else if (query.includes("@")) {
    const qSnap = await db.collection("users").where("email", "==", query.toLowerCase()).limit(1).get();
    if (!qSnap.empty) targetUid = qSnap.docs[0].id;
  } else {
    const directSnap = await db.collection("users").doc(query).get();
    if (directSnap.exists) {
      targetUid = directSnap.id;
    } else {
      const codeSnap = await db.collection("users").where("connectionCode", "==", query.toUpperCase()).limit(1).get();
      if (!codeSnap.empty) targetUid = codeSnap.docs[0].id;
    }
  }

  if (!targetUid) {
    throw new HttpsError("not-found", `No user matched query '${query}'.`);
  }

  const [userSnap, walletSnap, subsSnap, txSnap, paySnap] = await Promise.all([
    db.collection("users").doc(targetUid).get(),
    db.collection("wallets").doc(targetUid).get(),
    db.collection("userSubscriptions").where("userId", "==", targetUid).limit(10).get(),
    db.collection("walletTransactions").where("userId", "==", targetUid).limit(20).get(),
    db.collection("paymentRequests").where("userId", "==", targetUid).limit(10).get(),
  ]);

  return {
    uid: targetUid,
    user: userSnap.exists ? userSnap.data() : null,
    wallet: walletSnap.exists ? walletSnap.data() : null,
    subscriptions: subsSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
    recentTransactions: txSnap.docs.map((d) => ({ id: d.id, ...d.data() })),
    paymentRequests: paySnap.docs.map((d) => ({ id: d.id, ...d.data() })),
  };
});

/**
 * 5e. Super Admin Two-Way Support Ticket Reply & Lifecycle Control (24h expiry)
 */
exports.adminReplySupportTicket = onCall({ region: "us-central1" }, async (request) => {
  const { auth } = await requireVerifiedAdminCall(request);
  const ticketId = String(request.data?.ticketId || "").trim();
  const replyText = String(request.data?.message || "").trim().slice(0, 1000);
  const nextStatus = String(request.data?.status || "IN_PROGRESS").trim().toUpperCase();

  if (!ticketId || !replyText) {
    throw new HttpsError("invalid-argument", "ticketId and message are required.");
  }
  if (!["OPEN", "IN_PROGRESS", "RESOLVED", "CLOSED"].includes(nextStatus)) {
    throw new HttpsError("invalid-argument", "Invalid ticket status.");
  }

  const ticketRef = db.collection("supportTickets").doc(ticketId);
  const snap = await ticketRef.get();
  if (!snap.exists) throw new HttpsError("not-found", "Support ticket not found.");
  const ticket = snap.data();

  const nowMs = Date.now();
  const now = Timestamp.now();
  const expiresAtMillis =
    nextStatus === "RESOLVED" || nextStatus === "CLOSED" ? nowMs + 24 * 3600000 : 0;

  const batch = db.batch();
  batch.set(ticketRef.collection("messages").doc(), {
    senderUid: auth.uid,
    senderRole: "SUPER_ADMIN",
    senderName: "CoupleConnect Support",
    text: replyText,
    createdAt: now,
  });
  batch.set(
    ticketRef,
    {
      status: nextStatus,
      adminReply: replyText,
      lastSenderRole: "SUPER_ADMIN",
      expiresAtMillis,
      closedAtMillis: nextStatus === "CLOSED" ? nowMs : 0,
      updatedAt: now,
    },
    { merge: true }
  );
  if (ticket.userId) {
    batch.set(db.collection("userNotifications").doc(), {
      userId: ticket.userId,
      title: `Support Reply: ${ticket.subject || "Ticket"}`,
      body: replyText.slice(0, 180),
      type: "SUPPORT_REPLY",
      read: false,
      createdAt: now,
      updatedAt: now,
    });
  }
  await batch.commit();

  await writeAuditLog(db, {
    adminUid: auth.uid,
    action: "SUPPORT_TICKET_REPLY",
    targetType: "supportTickets",
    targetId: ticketId,
    summary: `Replied & marked ${nextStatus} on ticket ${ticketId}.`,
  });

  return { ticketId, status: nextStatus, expiresAtMillis };
});

exports.adminUpdateTicketLifecycle = onCall({ region: "us-central1" }, async (request) => {
  const { auth } = await requireVerifiedAdminCall(request);
  const ticketId = String(request.data?.ticketId || "").trim();
  const status = String(request.data?.status || "").trim().toUpperCase();
  if (!ticketId || !["OPEN", "IN_PROGRESS", "RESOLVED", "CLOSED"].includes(status)) {
    throw new HttpsError("invalid-argument", "Valid ticketId and status are required.");
  }

  const nowMs = Date.now();
  const expiresAtMillis = status === "RESOLVED" || status === "CLOSED" ? nowMs + 24 * 3600000 : 0;
  await db.collection("supportTickets").doc(ticketId).set(
    {
      status,
      expiresAtMillis,
      closedAtMillis: status === "CLOSED" ? nowMs : 0,
      reopenedAtMillis: status === "OPEN" ? nowMs : 0,
      updatedAt: FieldValue.serverTimestamp(),
    },
    { merge: true }
  );

  await writeAuditLog(db, {
    adminUid: auth.uid,
    action: `SUPPORT_TICKET_${status}`,
    targetType: "supportTickets",
    targetId: ticketId,
    summary: `Updated ticket ${ticketId} lifecycle -> ${status}.`,
  });

  return { ticketId, status, expiresAtMillis };
});

/**
 * 5f. Super Admin Backup Metadata Snapshot & GitHub Version Sync
 */
exports.adminTriggerBackup = onCall({ region: "us-central1" }, async (request) => {
  const { auth } = await requireVerifiedAdminCall(request);
  const notes = String(request.data?.notes || "Manual full telemetry snapshot").trim().slice(0, 240);

  const [usersC, walletsC, connsC, paymentsC, packagesC, ticketsC, bannersC] = await Promise.all([
    db.collection("users").count().get(),
    db.collection("wallets").count().get(),
    db.collection("connections").count().get(),
    db.collection("paymentRequests").count().get(),
    db.collection("subscriptionPackages").count().get(),
    db.collection("supportTickets").count().get(),
    db.collection("appBanners").count().get(),
  ]);

  const counts = {
    users: usersC.data().count || 0,
    wallets: walletsC.data().count || 0,
    connections: connsC.data().count || 0,
    paymentRequests: paymentsC.data().count || 0,
    subscriptionPackages: packagesC.data().count || 0,
    supportTickets: ticketsC.data().count || 0,
    appBanners: bannersC.data().count || 0,
  };

  const docRef = await db.collection("backupRecords").add({
    triggeredBy: auth.uid,
    status: "COMPLETED",
    notes,
    counts,
    createdAtMillis: Date.now(),
    createdAt: FieldValue.serverTimestamp(),
  });

  await writeAuditLog(db, {
    adminUid: auth.uid,
    action: "BACKUP_SNAPSHOT_CREATED",
    targetType: "backupRecords",
    targetId: docRef.id,
    summary: `Snapshot created (${counts.users} users, ${counts.wallets} wallets, ${counts.paymentRequests} payments).`,
  });

  return { backupId: docRef.id, status: "COMPLETED", counts };
});

exports.adminSyncGithubUpdateConfig = onCall({ region: "us-central1" }, async (request) => {
  const { auth } = await requireVerifiedAdminCall(request);
  const headers = { "User-Agent": "CoupleConnect-Admin-Sync" };
  if (process.env.GITHUB_TOKEN) {
    headers.Authorization = `Bearer ${process.env.GITHUB_TOKEN}`;
  }

  const versionRes = await fetch(
    "https://raw.githubusercontent.com/sandipofficialv1-stack/Copule-Connect-version-Chake---/main/version.txt",
    { headers }
  );
  const downloadRes = await fetch(
    "https://raw.githubusercontent.com/sandipofficialv1-stack/Copule-Connect-version-Chake---/main/download.txt",
    { headers }
  );

  if (!versionRes.ok || !downloadRes.ok) {
    throw new HttpsError("unavailable", "Unable to fetch GitHub version.txt or download.txt.");
  }

  const latestVersion = (await versionRes.text()).trim().replace(/^v/i, "");
  const latestApkUrl = (await downloadRes.text()).trim();
  if (!latestVersion || !latestApkUrl) {
    throw new HttpsError("failed-precondition", "GitHub update files returned empty content.");
  }

  await db.collection("applicationSettings").doc("global").set(
    {
      latestVersion,
      recommendedVersion: latestVersion,
      latestApkUrl,
      githubVersionSyncEnabled: true,
      updatedBy: auth.uid,
      updatedAt: FieldValue.serverTimestamp(),
    },
    { merge: true }
  );

  await writeAuditLog(db, {
    adminUid: auth.uid,
    action: "GITHUB_VERSION_SYNC",
    targetType: "applicationSettings",
    targetId: "global",
    summary: `Synced GitHub latestVersion=${latestVersion}`,
  });

  return { latestVersion, latestApkUrl };
});

exports.adminSendTestNotification = onCall({ region: "us-central1" }, async (request) => {
  const { auth } = await requireVerifiedAdminCall(request);
  const title = String(request.data?.title || "Super Admin Push Test").trim().slice(0, 100);
  const body = String(request.data?.body || "Real-time FCM dispatch verified.").trim().slice(0, 240);
  const res = await adminNotificationsService.dispatchAdminEvent({
    eventId: `test_${auth.uid}_${Date.now()}`,
    category: "SYSTEM",
    title,
    body,
    safeBody: "System push test completed.",
    adminSection: "ADMIN_NOTIFICATIONS",
    targetId: auth.uid,
    priority: "HIGH",
  });
  return res;
});

/**
 * 6. Super Admin Payment Request Review & Transactional Subscription Activation
 */
exports.adminReviewPaymentRequest = onCall({ region: "us-central1" }, async (request) => {
  const { auth } = await requireVerifiedAdminCall(request);

  const requestId = String(request.data?.requestId || "").trim();
  const approve = Boolean(request.data?.approve);
  const adminNote = String(request.data?.adminNote || "").trim().slice(0, 300);
  if (!requestId) throw new HttpsError("invalid-argument", "requestId is required.");

  const payRef = db.collection("paymentRequests").doc(requestId);
  return await db.runTransaction(async (tx) => {
    const paySnap = await tx.get(payRef);
    if (!paySnap.exists) throw new HttpsError("not-found", "Payment request not found.");
    const pay = paySnap.data();
    if (pay.status !== "PENDING") {
      throw new HttpsError("failed-precondition", `Payment already ${pay.status}.`);
    }

    const now = Timestamp.now();
    const targetUid = pay.userId;
    const newStatus = approve ? "APPROVED" : "REJECTED";
    tx.update(payRef, {
      status: newStatus,
      reviewedBy: auth.uid,
      reviewedAt: now,
      adminNote,
      updatedAt: now,
    });

    if (approve) {
      const walletRef = db.collection("wallets").doc(targetUid);
      const walletSnap = await tx.get(walletRef);
      const wallet = walletSnap.exists
        ? walletSnap.data()
        : { balance: 0, lovePointsExpiresAtMillis: 0 };
      const grantCoins = Math.max(0, Math.trunc(Number(pay.lovePoints || 0)));
      const durationDays = Math.max(1, Math.trunc(Number(pay.durationDays || 7)));
      const beforeBal = Number(wallet.balance || 0);
      const afterBal = beforeBal + grantCoins;
      const nowMs = Date.now();
      const baseExpiry = Math.max(nowMs, Number(wallet.lovePointsExpiresAtMillis || 0));
      const nextExpiry = baseExpiry + durationDays * 86400000;

      tx.set(
        walletRef,
        {
          userId: targetUid,
          balance: afterBal,
          lovePointsExpiresAtMillis: nextExpiry,
          updatedAt: now,
          ...(walletSnap.exists ? {} : { createdAt: now }),
        },
        { merge: true }
      );

      tx.set(db.collection("userSubscriptions").doc(`${targetUid}_${requestId}`), {
        userId: targetUid,
        packageId: pay.packageId || pay.tierName || "custom",
        tierName: pay.tierName || "Premium",
        status: "ACTIVE",
        paymentRequestId: requestId,
        startsAtMillis: nowMs,
        expiresAtMillis: nextExpiry,
        lovePointsGranted: grantCoins,
        createdAt: now,
        updatedAt: now,
      });

      tx.set(db.collection("walletTransactions").doc(), {
        userId: targetUid,
        delta: grantCoins,
        balanceBefore: beforeBal,
        balanceAfter: afterBal,
        source: "SUBSCRIPTION_PAYMENT_APPROVED",
        reason: `Approved ${pay.tierName || "Package"} payment (${pay.transactionRef || requestId})`,
        idempotencyKey: `pay_approve_${requestId}`,
        adminId: auth.uid,
        createdAt: now,
      });
    }

    tx.set(db.collection("userNotifications").doc(), {
      userId: targetUid,
      title: approve ? "Subscription Approved" : "Payment Rejected",
      body: approve
        ? `${pay.tierName || "Subscription"} activated with +${pay.lovePoints || 0} Love Points.`
        : `Payment verification declined.${adminNote ? ` Note: ${adminNote}` : ""}`,
      type: "PAYMENT_STATUS",
      read: false,
      createdAt: now,
      updatedAt: now,
    });

    await writeAuditLog(tx, {
      adminUid: auth.uid,
      action: approve ? "PAYMENT_APPROVED" : "PAYMENT_REJECTED",
      targetType: "paymentRequests",
      targetId: requestId,
      summary: `${newStatus} payment for ${targetUid} (${pay.tierName || ""} ৳${pay.amountBdt || 0}).`,
    });

    return { status: newStatus, userId: targetUid };
  });
});

/**
 * 7. Notification Campaign Fan-out Trigger -> userNotifications + FCM
 */
exports.onNotificationCampaignCreated = onDocumentCreated(
  {
    document: "notificationCampaigns/{campaignId}",
    database: DATABASE_ID,
  },
  async (event) => {
    const snap = event.data;
    if (!snap) return;
    const campaign = snap.data();
    const targetMode = campaign.targetMode || "ALL_USERS";
    const targetUid = campaign.targetUid || null;

    let targetUids = [];
    if (targetMode === "SINGLE_USER" && targetUid) {
      targetUids = [targetUid];
    } else {
      const usersSnap = await db.collection("users").limit(500).get();
      targetUids = usersSnap.docs.map((d) => d.id);
    }

    const now = Timestamp.now();
    const batch = db.batch();
    for (const uid of targetUids) {
      const ref = db.collection("userNotifications").doc();
      batch.set(ref, {
        userId: uid,
        campaignId: event.params.campaignId,
        title: String(campaign.title || "CoupleConnect Notice").slice(0, 120),
        body: String(campaign.body || "").slice(0, 500),
        type: campaign.type || "BROADCAST",
        read: false,
        createdAt: now,
        updatedAt: now,
      });
    }
    await batch.commit();

    try {
      const tokens = [];
      for (const uid of targetUids.slice(0, 200)) {
        const wSnap = await db.collection("wallets").doc(uid).get();
        const token = wSnap.exists ? wSnap.data().fcmToken : null;
        if (token) tokens.push(token);
      }
      if (tokens.length > 0) {
        await getMessaging().sendEachForMulticast({
          tokens,
          notification: {
            title: String(campaign.title || "CoupleConnect"),
            body: String(campaign.body || ""),
          },
          data: {
            targetType: "USER_APP",
            destination: "NOTIFICATIONS",
            title: String(campaign.title || "CoupleConnect"),
            body: String(campaign.body || ""),
          },
          android: {
            notification: { channelId: "coupleconnect_user_updates" },
          },
        });
      }
    } catch (e) {
      console.warn("FCM campaign multicast skipped:", e.message);
    }
  }
);

/**
 * 7b. Real-Time Super Admin Activity Triggers -> FCM Notification Bar + adminNotifications
 */
exports.onPaymentRequestCreatedAlert = onDocumentCreated(
  { document: "paymentRequests/{requestId}", database: DATABASE_ID },
  async (event) => {
    const snap = event.data;
    if (!snap) return;
    const p = snap.data() || {};
    await adminNotificationsService.dispatchAdminEvent({
      eventId: `pay_create_${event.params.requestId}`,
      category: "PAYMENTS",
      title: `New ${p.paymentMethod || "Mobile"} Payment Request`,
      body: `${p.tierName || "Plan"} (৳${p.amountBdt || 0}) submitted via ${p.paymentMethod || "Mobile"} | Trx: ${p.transactionRef || "-"}`,
      safeBody: "New bKash/Nagad payment awaiting review.",
      adminSection: "PAYMENTS",
      targetId: event.params.requestId,
      priority: "HIGH",
    });
  }
);

exports.onPaymentRequestUpdatedAlert = onDocumentUpdated(
  { document: "paymentRequests/{requestId}", database: DATABASE_ID },
  async (event) => {
    const before = event.data?.before?.data() || {};
    const after = event.data?.after?.data() || {};
    if (before.status === after.status) return;
    await adminNotificationsService.dispatchAdminEvent({
      eventId: `pay_upd_${event.params.requestId}_${after.status}`,
      category: "PAYMENTS",
      title: `Payment ${after.status}`,
      body: `Request ${event.params.requestId} marked ${after.status} (${after.tierName || "Plan"} ৳${after.amountBdt || 0}).`,
      safeBody: `Payment request ${String(after.status || "").toLowerCase()}.`,
      adminSection: "PAYMENTS",
      targetId: event.params.requestId,
      priority: "NORMAL",
    });
  }
);

exports.onWalletTransactionCreatedAlert = onDocumentCreated(
  { document: "walletTransactions/{txId}", database: DATABASE_ID },
  async (event) => {
    const snap = event.data;
    if (!snap) return;
    const tx = snap.data() || {};
    const src = String(tx.source || "");
    if (!src.startsWith("SUPER_ADMIN_") && src !== "SUBSCRIPTION_PAYMENT_APPROVED") return;
    await adminNotificationsService.dispatchAdminEvent({
      eventId: `wallet_tx_${event.params.txId}`,
      category: "WALLET",
      title: `Wallet ${Number(tx.delta || 0) >= 0 ? "Credit" : "Debit"} Logged`,
      body: `Delta ${Number(tx.delta || 0) >= 0 ? "+" : ""}${tx.delta || 0} Love Points -> Balance ${tx.balanceAfter || 0} (${src})`,
      safeBody: "Wallet adjustment recorded in ledger.",
      adminSection: "COIN_WALLET",
      targetId: String(tx.userId || event.params.txId),
      priority: "NORMAL",
    });
  }
);

exports.onUserSubscriptionWrittenAlert = onDocumentWritten(
  { document: "userSubscriptions/{subId}", database: DATABASE_ID },
  async (event) => {
    const after = event.data?.after?.data();
    if (!after) return;
    await adminNotificationsService.dispatchAdminEvent({
      eventId: `sub_${event.params.subId}_${after.status || "UPDATED"}_${Date.now()}`,
      category: "SUBSCRIPTIONS",
      title: `Membership ${after.status || "Updated"}`,
      body: `${after.tierName || "Membership"} is now ${after.status || "ACTIVE"} for user ${after.userId || ""}.`,
      safeBody: "User membership state changed.",
      adminSection: "MEMBERSHIP_MANAGER",
      targetId: String(after.userId || event.params.subId),
      priority: "NORMAL",
    });
  }
);

exports.onSupportTicketCreatedAlert = onDocumentCreated(
  { document: "supportTickets/{ticketId}", database: DATABASE_ID },
  async (event) => {
    const snap = event.data;
    if (!snap) return;
    const t = snap.data() || {};
    await adminNotificationsService.dispatchAdminEvent({
      eventId: `ticket_create_${event.params.ticketId}`,
      category: "SUPPORT",
      title: "New Support Ticket",
      body: `${t.subject || "Support request"} — ${(t.message || "").slice(0, 120)}`,
      safeBody: "A user opened a new support ticket.",
      adminSection: "SUPPORT_TICKETS",
      targetId: event.params.ticketId,
      priority: "HIGH",
    });
  }
);

exports.onSupportTicketMessageCreatedAlert = onDocumentCreated(
  { document: "supportTickets/{ticketId}/messages/{messageId}", database: DATABASE_ID },
  async (event) => {
    const snap = event.data;
    if (!snap) return;
    const m = snap.data() || {};
    if (String(m.senderRole || "").toUpperCase() !== "USER") return;
    await adminNotificationsService.dispatchAdminEvent({
      eventId: `ticket_msg_${event.params.messageId}`,
      category: "SUPPORT",
      title: "User Reply on Support Ticket",
      body: `${m.senderName || "User"}: ${String(m.text || "").slice(0, 140)}`,
      safeBody: "New user reply inside support thread.",
      adminSection: "SUPPORT_TICKETS",
      targetId: event.params.ticketId,
      priority: "HIGH",
    });
  }
);

exports.onUserAccountStatusUpdatedAlert = onDocumentUpdated(
  { document: "users/{userId}", database: DATABASE_ID },
  async (event) => {
    const before = event.data?.before?.data() || {};
    const after = event.data?.after?.data() || {};
    if (before.accountStatus === after.accountStatus) return;
    await adminNotificationsService.dispatchAdminEvent({
      eventId: `user_status_${event.params.userId}_${after.accountStatus}_${Date.now()}`,
      category: "USERS",
      title: `Account Status: ${after.accountStatus || "UPDATED"}`,
      body: `${after.name || after.email || event.params.userId} changed from ${before.accountStatus || "ACTIVE"} to ${after.accountStatus}.`,
      safeBody: `User moderation changed to ${after.accountStatus}.`,
      adminSection: "BAN_SUSPENSION",
      targetId: event.params.userId,
      priority: "HIGH",
    });
  }
);

exports.onAppSettingsWrittenAlert = onDocumentWritten(
  { document: "applicationSettings/{settingId}", database: DATABASE_ID },
  async (event) => {
    const after = event.data?.after?.data();
    if (!after) return;
    await adminNotificationsService.dispatchAdminEvent({
      eventId: `sys_cfg_${event.params.settingId}_${Date.now()}`,
      category: "SYSTEM",
      title: "Global App Config Updated",
      body: `Latest v${after.latestVersion || "?"} | Maintenance=${Boolean(after.maintenanceEnabled)} | Mandatory=${Boolean(after.mandatoryUpdate)}`,
      safeBody: "Global version or maintenance config changed.",
      adminSection: "APP_VERSION_MANAGER",
      targetId: event.params.settingId,
      priority: "NORMAL",
    });
  }
);

/**
 * 8. Daily Analytics Aggregation (Runs Daily + Keeps analyticsDaily Up-to-Date)
 */
exports.aggregateDailyAnalytics = onSchedule("every 24 hours", async () => {
  const dayKey = new Date().toISOString().slice(0, 10);
  const [usersSnap, connsSnap, walletsSnap, paymentsSnap] = await Promise.all([
    db.collection("users").count().get(),
    db.collection("connections").where("status", "==", "ACTIVE").count().get(),
    db.collection("wallets").get(),
    db.collection("paymentRequests").get(),
  ]);

  let totalCoins = 0;
  walletsSnap.forEach((doc) => {
    totalCoins += Number(doc.data().balance || 0);
  });
  let pendingPayments = 0;
  let approvedRevenueBdt = 0;
  paymentsSnap.forEach((doc) => {
    const p = doc.data();
    if (p.status === "PENDING") pendingPayments += 1;
    if (p.status === "APPROVED") approvedRevenueBdt += Number(p.amountBdt || 0);
  });

  await db.collection("analyticsDaily").doc(dayKey).set(
    {
      dayKey,
      totalUsers: usersSnap.data().count || 0,
      activeConnections: connsSnap.data().count || 0,
      totalCoinsInCirculation: totalCoins,
      pendingPayments,
      approvedRevenueBdt,
      updatedAt: FieldValue.serverTimestamp(),
    },
    { merge: true }
  );
});

/**
 * 9. Hourly Lifecycle Sweeper: Un-suspend expired bans & auto-close 24h resolved tickets
 */
exports.expireSuspensionsAndTickets = onSchedule("every 60 minutes", async () => {
  const nowMs = Date.now();
  const now = Timestamp.now();

  const [suspendedUsersSnap, resolvedTicketsSnap] = await Promise.all([
    db.collection("users").where("accountStatus", "==", "SUSPENDED").get(),
    db.collection("supportTickets").where("status", "==", "RESOLVED").get(),
  ]);

  const batch = db.batch();
  let updates = 0;

  for (const doc of suspendedUsersSnap.docs) {
    const d = doc.data() || {};
    const exp = Number(d.banExpiresAtMillis || 0);
    if (exp > 0 && exp <= nowMs) {
      batch.set(
        db.collection("users").doc(doc.id),
        { accountStatus: "ACTIVE", banReason: "", banExpiresAtMillis: 0, updatedAt: now },
        { merge: true }
      );
      batch.set(
        db.collection("wallets").doc(doc.id),
        { accountStatus: "ACTIVE", updatedAt: now },
        { merge: true }
      );
      batch.set(db.collection("userModerationLogs").doc(), {
        userId: doc.id,
        adminUid: "SYSTEM_SCHEDULER",
        action: "AUTO_REACTIVATED",
        reason: "Timed suspension expired",
        durationHours: 0,
        banExpiresAtMillis: 0,
        createdAt: now,
      });
      updates += 1;
    }
  }

  for (const doc of resolvedTicketsSnap.docs) {
    const t = doc.data() || {};
    const exp = Number(t.expiresAtMillis || 0);
    if (exp > 0 && exp <= nowMs) {
      batch.set(
        db.collection("supportTickets").doc(doc.id),
        { status: "CLOSED", closedAtMillis: nowMs, updatedAt: now },
        { merge: true }
      );
      updates += 1;
    }
  }

  if (updates > 0) {
    await batch.commit();
  }
});
