/**
 * CoupleConnect Super Admin Real-Time Notification Dispatcher & History Core
 *
 * Pure dependency-injected module for:
 *  - Admin event classification & idempotent history logging (`adminNotifications`)
 *  - Per-operator category & lock-screen privacy filtering (`adminNotificationPrefs`)
 *  - Active Super Admin device resolution (`adminRoles` + `adminDevices`)
 *  - FCM multicast dispatch + automatic stale/unregistered token cleanup
 */

const VALID_CATEGORIES = new Set([
  "PAYMENTS",
  "WALLET",
  "SUBSCRIPTIONS",
  "SUPPORT",
  "USERS",
  "SYSTEM",
]);

function categoryToPrefField(category) {
  switch (String(category || "").toUpperCase()) {
    case "PAYMENTS":
      return "payments";
    case "WALLET":
      return "wallet";
    case "SUBSCRIPTIONS":
      return "subscriptions";
    case "SUPPORT":
      return "support";
    case "USERS":
      return "users";
    default:
      return "system";
  }
}

function defaultPrefs() {
  return {
    lockScreenSafe: true,
    payments: true,
    wallet: true,
    subscriptions: true,
    support: true,
    users: true,
    system: true,
  };
}

function buildLockScreenSafeBody(category, safeBody) {
  if (safeBody && typeof safeBody === "string" && safeBody.trim()) {
    return safeBody.trim().slice(0, 140);
  }
  switch (String(category || "").toUpperCase()) {
    case "PAYMENTS":
      return "New payment activity awaits Super Admin review.";
    case "WALLET":
      return "Wallet transaction logged. Open Super Admin to inspect.";
    case "SUBSCRIPTIONS":
      return "Subscription or membership update recorded.";
    case "SUPPORT":
      return "Support ticket activity requires operator attention.";
    case "USERS":
      return "User account or moderation event occurred.";
    default:
      return "System event recorded in CoupleConnect Super Admin.";
  }
}

function createAdminNotificationsService({
  db,
  messaging,
  nowFn = () => Date.now(),
  serverTimestampFn = () => new Date(),
}) {
  if (!db) throw new Error("Firestore instance 'db' is required.");

  async function dispatchAdminEvent({
    eventId,
    category = "SYSTEM",
    title,
    body,
    safeBody = "",
    adminSection = "ADMIN_NOTIFICATIONS",
    targetId = "",
    priority = "HIGH",
    metadata = {},
  }) {
    const normalizedCategory = VALID_CATEGORIES.has(String(category).toUpperCase())
      ? String(category).toUpperCase()
      : "SYSTEM";
    const resolvedTitle = String(title || "CoupleConnect Super Admin").trim().slice(0, 120);
    const resolvedBody = String(body || "").trim().slice(0, 500);
    const resolvedSection = String(adminSection || "ADMIN_NOTIFICATIONS").trim();
    const resolvedTargetId = String(targetId || "").trim();
    const resolvedPriority = priority === "NORMAL" ? "NORMAL" : "HIGH";
    const safeEventId =
      eventId && String(eventId).trim()
        ? String(eventId).trim().replace(/[^a-zA-Z0-9_-]/g, "_").slice(0, 120)
        : `evt_${nowFn()}_${Math.random().toString(36).slice(2, 8)}`;

    const notifRef = db.collection("adminNotifications").doc(safeEventId);
    const existingSnap = await notifRef.get();
    if (existingSnap.exists) {
      return {
        eventId: safeEventId,
        duplicateSkipped: true,
        sentCount: 0,
        deactivatedTokens: 0,
      };
    }

    await notifRef.set({
      category: normalizedCategory,
      title: resolvedTitle,
      body: resolvedBody,
      adminSection: resolvedSection,
      targetId: resolvedTargetId,
      priority: resolvedPriority,
      read: false,
      metadata,
      createdAtMillis: nowFn(),
      createdAt: serverTimestampFn(),
      updatedAt: serverTimestampFn(),
    });

    const rolesSnap = await db
      .collection("adminRoles")
      .where("active", "==", true)
      .where("role", "==", "SUPER_ADMIN")
      .get();

    const verifiedAdminUids = new Set();
    if (rolesSnap && Array.isArray(rolesSnap.docs)) {
      for (const doc of rolesSnap.docs) {
        verifiedAdminUids.add(doc.id);
      }
    }

    if (verifiedAdminUids.size === 0) {
      return {
        eventId: safeEventId,
        duplicateSkipped: false,
        sentCount: 0,
        deactivatedTokens: 0,
      };
    }

    const devicesSnap = await db
      .collection("adminDevices")
      .where("active", "==", true)
      .get();

    const prefCache = new Map();
    async function getPrefs(adminUid) {
      if (prefCache.has(adminUid)) return prefCache.get(adminUid);
      const snap = await db.collection("adminNotificationPrefs").doc(adminUid).get();
      const merged = {
        ...defaultPrefs(),
        ...(snap.exists ? snap.data() || {} : {}),
      };
      prefCache.set(adminUid, merged);
      return merged;
    }

    const prefField = categoryToPrefField(normalizedCategory);
    const fullTokens = [];
    const safeTokens = [];
    const tokenToDeviceRef = new Map();

    if (devicesSnap && Array.isArray(devicesSnap.docs)) {
      for (const devDoc of devicesSnap.docs) {
        const d = devDoc.data() || {};
        const adminUid = String(d.adminUid || "").trim();
        const fcmToken = String(d.fcmToken || "").trim();
        if (!adminUid || !fcmToken || !verifiedAdminUids.has(adminUid)) {
          continue;
        }
        const prefs = await getPrefs(adminUid);
        if (prefs[prefField] === false) {
          continue;
        }
        tokenToDeviceRef.set(fcmToken, db.collection("adminDevices").doc(devDoc.id));
        if (prefs.lockScreenSafe !== false) {
          safeTokens.push(fcmToken);
        } else {
          fullTokens.push(fcmToken);
        }
      }
    }

    if (!messaging || (fullTokens.length === 0 && safeTokens.length === 0)) {
      return {
        eventId: safeEventId,
        duplicateSkipped: false,
        sentCount: 0,
        deactivatedTokens: 0,
      };
    }

    let sentCount = 0;
    let deactivatedTokens = 0;

    async function sendBatch(tokens, notificationBody, isLockScreenSafe) {
      if (tokens.length === 0) return;
      const response = await messaging.sendEachForMulticast({
        tokens,
        notification: {
          title: resolvedTitle,
          body: notificationBody,
        },
        data: {
          channel: "SUPER_ADMIN",
          targetType: "SUPER_ADMIN",
          eventId: safeEventId,
          category: normalizedCategory,
          adminSection: resolvedSection,
          targetId: resolvedTargetId,
          priority: resolvedPriority,
          lockScreenSafe: isLockScreenSafe ? "true" : "false",
          title: resolvedTitle,
          body: resolvedBody,
        },
        android: {
          priority: resolvedPriority === "HIGH" ? "high" : "normal",
          notification: {
            channelId: "coupleconnect_admin_alerts",
          },
        },
      });

      if (response && Array.isArray(response.responses)) {
        for (let i = 0; i < response.responses.length; i += 1) {
          const item = response.responses[i];
          if (item && item.success) {
            sentCount += 1;
          } else if (item && item.error) {
            const errCode = String(item.error.code || "");
            if (
              errCode === "messaging/registration-token-not-registered" ||
              errCode === "messaging/invalid-registration-token"
            ) {
              const badToken = tokens[i];
              const ref = tokenToDeviceRef.get(badToken);
              if (ref) {
                await ref.set(
                  {
                    active: false,
                    deactivatedReason: errCode,
                    updatedAt: serverTimestampFn(),
                  },
                  { merge: true }
                );
                deactivatedTokens += 1;
              }
            }
          }
        }
      }
    }

    await sendBatch(safeTokens, buildLockScreenSafeBody(normalizedCategory, safeBody), true);
    await sendBatch(fullTokens, resolvedBody, false);

    return {
      eventId: safeEventId,
      duplicateSkipped: false,
      sentCount,
      deactivatedTokens,
    };
  }

  return {
    dispatchAdminEvent,
    buildLockScreenSafeBody,
    categoryToPrefField,
  };
}

module.exports = {
  VALID_CATEGORIES,
  categoryToPrefField,
  defaultPrefs,
  buildLockScreenSafeBody,
  createAdminNotificationsService,
};
