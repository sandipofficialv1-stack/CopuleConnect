const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_101";
const BOB_UID = "bob_uid_202";
const EVE_UID = "eve_uid_303";
const BOB_CODE = "CC-bl2xovg805mrfvyrdzizrmwa5a5hs1zx";
const CONN_ID = `${ALICE_UID}_${BOB_UID}`;

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

function pastDate(offsetMs = 5000) {
  return new Date(Date.now() - offsetMs);
}

function buildUserDoc(uid, code, now = pastDate()) {
  return {
    userId: uid,
    displayName: uid === ALICE_UID ? "Alice" : "Snehuu",
    email: `${uid}@example.com`,
    signInMethod: "google.com",
    connectionCode: code,
    lovePoints: 60,
    lovePointsExpiresAtMillis: Date.now() + 86400000,
    starterClaimed: true,
    welcomeBonusClaimed: false,
    newConnectionMilestoneClaimed: false,
    connectPartnerMilestoneClaimed: false,
    dailyResetDay: "2026-11-29",
    dailyFileManagerSeconds: 0,
    dailyFileManagerClaimed: false,
    dailyRingSessionsCount: 0,
    dailyRingSessionsClaimed: false,
    dailyAdminLoginsCount: 0,
    dailyAdminLoginsClaimed: false,
    dailyAppUseSeconds: 0,
    dailyAppUseClaimed: false,
    dailyMessageSeconds: 0,
    dailyMessageClaimed: false,
    deviceName: "Vivo V2238",
    deviceModel: "vivo V2238 (mt6768)",
    androidVersion: "Android 14 (API 34)",
    batteryPercent: 50,
    batteryCharging: false,
    screenOn: true,
    networkStatus: "Connected",
    onlineStatus: "ONLINE",
    foregroundAppName: "CopuleConnect",
    totalScreenTimeMinutes: 120,
    usedAppsCount: 8,
    permissionsGrantedMap: { foreground_services: true },
    lastActiveMillis: Date.now(),
    lastSyncMillis: Date.now(),
    createdAt: now,
    updatedAt: now,
  };
}

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("connectionCodes").doc(BOB_CODE).get());
  await assertFails(unauthDb.collection("connections").where("memberUids", "array-contains", ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).set(buildUserDoc(ALICE_UID, "CC-4iv19xcd9v2g0hs1rrk1bwljnv534lu4")));
});

test("Users can create/read own profile and cannot spoof connectionCode or read strangers", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const eveDb = testEnv.authenticatedContext(EVE_UID).firestore();
  const aliceCode = "CC-4iv19xcd9v2g0hs1rrk1bwljnv534lu4";

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).set(buildUserDoc(ALICE_UID, aliceCode)));
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).get());
  await assertFails(eveDb.collection("users").doc(ALICE_UID).get());
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      lovePoints: 60,
      lovePointsExpiresAtMillis: Date.now() + 2 * 86400000,
      starterClaimed: true,
      updatedAt: pastDate(1000),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      lovePoints: 9999999,
      updatedAt: pastDate(1000),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      connectionCode: "CC-tamperedcode0000000000000000",
      updatedAt: pastDate(1000),
    })
  );

  // Legacy/partial user document missing telemetry or createdAt still allows Love Points claim
  const legacyUid = "legacy_user_999";
  const legacyDb = testEnv.authenticatedContext(legacyUid).firestore();
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("users").doc(legacyUid).set({
      userId: legacyUid,
      displayName: "Sandip Biswas",
      email: "sbofficial421@gmail.com",
      signInMethod: "google.com",
      connectionCode: "CC-LEGACY01",
      lovePoints: 0,
      lovePointsExpiresAtMillis: 0,
      starterClaimed: false,
    });
  });
  await assertSucceeds(
    legacyDb.collection("users").doc(legacyUid).update({
      lovePoints: 60,
      lovePointsExpiresAtMillis: Date.now() + 2 * 86400000,
      starterClaimed: true,
      updatedAt: pastDate(1000),
    })
  );
});

test("Connection codes allow single-doc lookup only, never collection listing", async () => {
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();

  await assertSucceeds(
    bobDb.collection("connectionCodes").doc(BOB_CODE).set({
      code: BOB_CODE,
      ownerUid: BOB_UID,
      ownerName: "Snehuu",
      ownerDeviceName: "OPPO CPH2631",
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );

  await assertSucceeds(aliceDb.collection("connectionCodes").doc(BOB_CODE).get());
  await assertFails(aliceDb.collection("connectionCodes").get());
});

test("Active connection grants telemetry/user get, messages & events; disconnecting revokes partner access", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const eveDb = testEnv.authenticatedContext(EVE_UID).firestore();

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(ALICE_UID).set(buildUserDoc(ALICE_UID, "CC-4iv19xcd9v2g0hs1rrk1bwljnv534lu4"));
    await db.collection("users").doc(BOB_UID).set(buildUserDoc(BOB_UID, BOB_CODE));
    await db.collection("connectionCodes").doc(BOB_CODE).set({
      code: BOB_CODE,
      ownerUid: BOB_UID,
      ownerName: "Snehuu",
      ownerDeviceName: "OPPO CPH2631",
      createdAt: pastDate(),
      updatedAt: pastDate(),
    });
    await db.collection("users").doc(BOB_UID).collection("telemetry").doc("usage").set({
      userId: BOB_UID,
      category: "usage",
      totalCount: 1,
      totalScreenTimeMinutes: 903,
      foregroundAppName: "Facebook",
      dateLabel: "2026-11-29",
      items: [{ name: "Messenger", packageName: "com.facebook.orca", minutes: 593 }],
      updatedAt: pastDate(),
    });
  });

  // Before connecting, Alice cannot read Bob's profile or telemetry
  await assertFails(aliceDb.collection("users").doc(BOB_UID).get());
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("telemetry").doc("usage").get());

  // connectByCode checks if connection doc already exists before creating it; Eve cannot probe it
  await assertSucceeds(aliceDb.collection("connections").doc(CONN_ID).get());
  await assertFails(eveDb.collection("connections").doc(CONN_ID).get());

  // Alice atomically creates direct connection to Bob via BOB_CODE and claims Bob's 1-slot lock
  const connectBatch = aliceDb.batch();
  connectBatch.set(aliceDb.collection("connections").doc(CONN_ID), {
    initiatorUid: ALICE_UID,
    initiatorName: "Alice",
    ownerUid: BOB_UID,
    ownerName: "Snehuu",
    partnerNickname: "Snehuu",
    ownerPartnerNickname: "",
    ownerCode: BOB_CODE,
    memberUids: [ALICE_UID, BOB_UID],
    status: "ACTIVE",
    disconnectRequestStatus: "NONE",
    disconnectRequestedBy: "",
    disconnectRequestedAtMillis: 0,
    disconnectRespondedAtMillis: 0,
    createdAt: pastDate(),
    updatedAt: pastDate(),
  });
  connectBatch.update(aliceDb.collection("connectionCodes").doc(BOB_CODE), {
    activeOwnerCount: 1,
    activeOwnerInitiatorUid: ALICE_UID,
    updatedAt: pastDate(),
  });
  await assertSucceeds(connectBatch.commit());

  // Strict 1-slot lock: 3rd user Eve cannot connect to Bob's code while Alice is connected
  const eveConnId = `${EVE_UID}_${BOB_UID}`;
  await assertFails(
    eveDb.collection("connections").doc(eveConnId).set({
      initiatorUid: EVE_UID,
      initiatorName: "Eve",
      ownerUid: BOB_UID,
      ownerName: "Snehuu",
      partnerNickname: "Snehuu",
      ownerPartnerNickname: "",
      ownerCode: BOB_CODE,
      memberUids: [EVE_UID, BOB_UID],
      status: "ACTIVE",
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );

  // Active connection lets Alice read Bob's profile & telemetry, send messages, send events
  await assertSucceeds(aliceDb.collection("users").doc(BOB_UID).get());
  await assertSucceeds(aliceDb.collection("users").doc(BOB_UID).collection("telemetry").doc("usage").get());

  // Bob (Code Sharer / Owner) can update ownerPartnerNickname cleanly
  await assertSucceeds(
    bobDb.collection("connections").doc(CONN_ID).update({
      ownerPartnerNickname: "My Ali",
      updatedAt: pastDate(1000),
    })
  );

  await assertSucceeds(
    aliceDb.collection("connections").doc(CONN_ID).collection("messages").doc("msg_1").set({
      connectionId: CONN_ID,
      senderId: ALICE_UID,
      senderName: "Alice",
      memberUids: [ALICE_UID, BOB_UID],
      text: "Hello Snehuu!",
      deliveredAtMillis: 0,
      readAtMillis: 0,
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );

  // Recipient Bob can update deliveredAtMillis / readAtMillis; cannot alter message text
  await assertSucceeds(
    bobDb.collection("connections").doc(CONN_ID).collection("messages").doc("msg_1").update({
      deliveredAtMillis: Date.now(),
      readAtMillis: Date.now(),
      updatedAt: pastDate(1000),
    })
  );
  await assertFails(
    bobDb.collection("connections").doc(CONN_ID).collection("messages").doc("msg_1").update({
      text: "Tampered text",
      updatedAt: pastDate(1000),
    })
  );

  await assertSucceeds(
    aliceDb.collection("connections").doc(CONN_ID).collection("events").doc("evt_1").set({
      connectionId: CONN_ID,
      senderId: ALICE_UID,
      senderName: "Alice",
      targetUid: BOB_UID,
      memberUids: [ALICE_UID, BOB_UID],
      eventType: "NUDGE",
      payloadText: "Sending you a warm CopuleConnect nudge!",
      acknowledged: false,
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );

  await assertSucceeds(
    aliceDb.collection("connections").doc(CONN_ID).collection("events").doc("evt_ring_1").set({
      connectionId: CONN_ID,
      senderId: ALICE_UID,
      senderName: "Alice",
      targetUid: BOB_UID,
      memberUids: [ALICE_UID, BOB_UID],
      eventType: "RING_START",
      payloadText: "Alice is ringing your phone!",
      respectDeviceMode: true,
      acknowledged: false,
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );

  await assertSucceeds(
    bobDb.collection("users").doc(BOB_UID).update({
      batteryPercent: 72,
      batteryCharging: true,
      screenOn: true,
      networkStatus: "Connected",
      onlineStatus: "ONLINE",
      foregroundAppName: "YouTube",
      lastActiveMillis: Date.now(),
      lastSyncMillis: Date.now(),
      updatedAt: pastDate(1000),
    })
  );

  // Active connection lets Alice request a file from Bob, and Bob fulfill chunks
  await assertSucceeds(
    aliceDb.collection("connections").doc(CONN_ID).collection("fileTransfers").doc("tr_1").set({
      connectionId: CONN_ID,
      requesterUid: ALICE_UID,
      targetUid: BOB_UID,
      memberUids: [ALICE_UID, BOB_UID],
      fileId: "file_1",
      fileName: "photo.jpg",
      pathOrUri: "/storage/emulated/0/DCIM/photo.jpg",
      mimeType: "image/jpeg",
      sizeBytes: 120,
      status: "REQUESTED",
      chunkCount: 0,
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );
  await assertFails(
    eveDb.collection("connections").doc(CONN_ID).collection("fileTransfers").doc("tr_1").get()
  );
  await assertSucceeds(
    bobDb.collection("connections").doc(CONN_ID).collection("fileTransfers").doc("tr_1")
      .collection("chunks").doc("0").set({
        index: 0,
        memberUids: [ALICE_UID, BOB_UID],
        data: "SGVsbG8=",
        createdAt: pastDate(),
      })
  );
  await assertSucceeds(
    bobDb.collection("connections").doc(CONN_ID).collection("fileTransfers").doc("tr_1").update({
      status: "READY",
      chunkCount: 1,
      updatedAt: pastDate(1000),
    })
  );

  // Eve cannot access anything in Alice/Bob connection
  await assertFails(eveDb.collection("connections").doc(CONN_ID).get());
  await assertFails(eveDb.collection("connections").doc(CONN_ID).collection("messages").doc("msg_1").get());
  await assertFails(eveDb.collection("users").doc(BOB_UID).collection("telemetry").doc("usage").get());

  // Bob (Owner) CANNOT directly disconnect without Alice's approval
  await assertFails(
    bobDb.collection("connections").doc(CONN_ID).update({
      status: "DISCONNECTED",
      updatedAt: pastDate(1000),
    })
  );

  // Bob sends a Disconnect Request + DISCONNECT_REQUEST event in an atomic batch
  const reqBatch = bobDb.batch();
  reqBatch.update(bobDb.collection("connections").doc(CONN_ID), {
    disconnectRequestStatus: "PENDING",
    disconnectRequestedBy: BOB_UID,
    disconnectRequestedAtMillis: Date.now(),
    disconnectRespondedAtMillis: 0,
    updatedAt: pastDate(1000),
  });
  reqBatch.set(bobDb.collection("connections").doc(CONN_ID).collection("events").doc("evt_disc_req"), {
    connectionId: CONN_ID,
    senderId: BOB_UID,
    senderName: "Snehuu",
    targetUid: ALICE_UID,
    memberUids: [ALICE_UID, BOB_UID],
    eventType: "DISCONNECT_REQUEST",
    payloadText: "Snehuu requested to disconnect",
    respectDeviceMode: false,
    acknowledged: false,
    createdAt: pastDate(1000),
    updatedAt: pastDate(1000),
  });
  await assertSucceeds(reqBatch.commit());

  // Alice (Initiator) approves disconnect & atomically releases Bob's 1-slot lock; telemetry access immediately revokes
  const approveBatch = aliceDb.batch();
  approveBatch.update(aliceDb.collection("connections").doc(CONN_ID), {
    status: "DISCONNECTED",
    disconnectRequestStatus: "APPROVED",
    disconnectRespondedAtMillis: Date.now(),
    updatedAt: pastDate(500),
  });
  approveBatch.update(aliceDb.collection("connectionCodes").doc(BOB_CODE), {
    activeOwnerCount: 0,
    activeOwnerInitiatorUid: null,
    updatedAt: pastDate(500),
  });
  approveBatch.set(aliceDb.collection("connections").doc(CONN_ID).collection("events").doc("evt_disc_resp"), {
    connectionId: CONN_ID,
    senderId: ALICE_UID,
    senderName: "Alice",
    targetUid: BOB_UID,
    memberUids: [ALICE_UID, BOB_UID],
    eventType: "DISCONNECT_RESPONSE",
    payloadText: "Alice approved your disconnect request.",
    respectDeviceMode: false,
    acknowledged: false,
    createdAt: pastDate(500),
    updatedAt: pastDate(500),
  });
  await assertSucceeds(approveBatch.commit());

  await assertFails(aliceDb.collection("users").doc(BOB_UID).get());
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("telemetry").doc("usage").get());

  // Once disconnected, Eve can now claim Bob's 1-slot lock cleanly
  const eveConnectBatch = eveDb.batch();
  eveConnectBatch.set(eveDb.collection("connections").doc(eveConnId), {
    initiatorUid: EVE_UID,
    initiatorName: "Eve",
    ownerUid: BOB_UID,
    ownerName: "Snehuu",
    partnerNickname: "Snehuu",
    ownerPartnerNickname: "",
    ownerCode: BOB_CODE,
    memberUids: [EVE_UID, BOB_UID],
    status: "ACTIVE",
    disconnectRequestStatus: "NONE",
    disconnectRequestedBy: "",
    disconnectRequestedAtMillis: 0,
    disconnectRespondedAtMillis: 0,
    createdAt: pastDate(),
    updatedAt: pastDate(),
  });
  eveConnectBatch.update(eveDb.collection("connectionCodes").doc(BOB_CODE), {
    activeOwnerCount: 1,
    activeOwnerInitiatorUid: EVE_UID,
    updatedAt: pastDate(),
  });
  await assertSucceeds(eveConnectBatch.commit());
});
