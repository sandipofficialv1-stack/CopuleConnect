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
const ALICE_CODE = "CC-4iv19xcd9v2g0hs1rrk1bwljnv534lu4";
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

function buildMinimalUserDoc(uid, code, now = pastDate()) {
  return {
    userId: uid,
    displayName: uid === ALICE_UID ? "Alice" : "Snehuu",
    email: `${uid}@gmail.com`,
    connectionCode: code,
    createdAt: now,
    updatedAt: now,
  };
}

function buildMinimalCodeDoc(uid, code, name = "Snehuu", now = pastDate()) {
  return {
    code,
    ownerUid: uid,
    ownerName: name,
    activeOwnerCount: 0,
    activeOwnerInitiatorUid: null,
    createdAt: now,
    updatedAt: now,
  };
}

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("connectionCodes").doc(BOB_CODE).get());
  await assertFails(unauthDb.collection("connections").where("memberUids", "array-contains", ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).set(buildMinimalUserDoc(ALICE_UID, ALICE_CODE)));
});

test("Users collection ONLY allows userId, displayName, email, connectionCode, createdAt, updatedAt and blocks all personal/telemetry fields", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const eveDb = testEnv.authenticatedContext(EVE_UID).firestore();

  // Minimal user document creation succeeds
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).set(buildMinimalUserDoc(ALICE_UID, ALICE_CODE)));
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).get());
  await assertFails(eveDb.collection("users").doc(ALICE_UID).get());

  // Any attempt to store device info, battery, Love Points, contacts, or admin secrets in /users/{uid} MUST fail
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set({
      ...buildMinimalUserDoc(ALICE_UID, ALICE_CODE),
      batteryPercent: 80,
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set({
      ...buildMinimalUserDoc(ALICE_UID, ALICE_CODE),
      lovePoints: 60,
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set({
      ...buildMinimalUserDoc(ALICE_UID, ALICE_CODE),
      deviceName: "Vivo V2238",
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set({
      ...buildMinimalUserDoc(ALICE_UID, ALICE_CODE),
      adminPasswordHash: "abc123",
    })
  );

  // Cannot tamper with connectionCode
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set({
      ...buildMinimalUserDoc(ALICE_UID, "CC-tamperedcode0000000000000000"),
    })
  );

  // Telemetry subcollection read and write are completely blocked
  await assertFails(aliceDb.collection("users").doc(ALICE_UID).collection("telemetry").doc("usage").get());
  await assertFails(aliceDb.collection("users").doc(ALICE_UID).collection("telemetry").get());
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("telemetry").doc("usage").set({
      userId: ALICE_UID,
      category: "usage",
      totalCount: 0,
      items: [],
      updatedAt: pastDate(),
    })
  );

  // Pre-existing legacy user doc with extra fields can be cleanly scrubbed down to minimal fields
  const legacyUid = "legacy_user_999";
  const legacyDb = testEnv.authenticatedContext(legacyUid).firestore();
  const createdTs = pastDate(20000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("users").doc(legacyUid).set({
      userId: legacyUid,
      displayName: "Sandip Biswas",
      email: "sbofficial421@gmail.com",
      signInMethod: "google.com",
      connectionCode: "CC-LEGACY01",
      lovePoints: 60,
      batteryPercent: 88,
      deviceName: "OPPO CPH2631",
      createdAt: createdTs,
    });
    await ctx.firestore().collection("users").doc(legacyUid).collection("telemetry").doc("contacts").set({
      userId: legacyUid,
      items: [{ name: "Test", phone: "123" }],
    });
  });

  // Owner can scrub user doc to minimal fields (and upgrade legacy CC-LEGACY01 to valid CC-...) and delete legacy telemetry doc
  await assertSucceeds(
    legacyDb.collection("users").doc(legacyUid).set({
      userId: legacyUid,
      displayName: "Sandip Biswas",
      email: "sbofficial421@gmail.com",
      connectionCode: BOB_CODE,
      createdAt: createdTs,
      updatedAt: pastDate(1000),
    })
  );
  await assertSucceeds(legacyDb.collection("users").doc(legacyUid).collection("telemetry").doc("contacts").delete());
});

test("Connection codes allow minimal single-doc lookup only, reject ownerDeviceName, and block listing", async () => {
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();

  await assertFails(
    bobDb.collection("connectionCodes").doc(BOB_CODE).set({
      ...buildMinimalCodeDoc(BOB_UID, BOB_CODE),
      ownerDeviceName: "OPPO CPH2631",
    })
  );

  await assertSucceeds(bobDb.collection("connectionCodes").doc(BOB_CODE).set(buildMinimalCodeDoc(BOB_UID, BOB_CODE)));
  await assertSucceeds(aliceDb.collection("connectionCodes").doc(BOB_CODE).get());
  await assertFails(aliceDb.collection("connectionCodes").get());
});

test("Active connection enables ephemeral relay, messages, events, and file transfers while /users remains strictly private", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const eveDb = testEnv.authenticatedContext(EVE_UID).firestore();

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(ALICE_UID).set(buildMinimalUserDoc(ALICE_UID, ALICE_CODE));
    await db.collection("users").doc(BOB_UID).set(buildMinimalUserDoc(BOB_UID, BOB_CODE));
    await db.collection("connectionCodes").doc(BOB_CODE).set(buildMinimalCodeDoc(BOB_UID, BOB_CODE));
  });

  // Alice creates connection & claims Bob's 1-slot lock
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

  // Strict privacy: Even when actively connected, Alice CANNOT read /users/{BOB_UID} or telemetry
  await assertFails(aliceDb.collection("users").doc(BOB_UID).get());
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("telemetry").doc("usage").get());

  // Strict 1-slot lock: 3rd user Eve cannot connect to Bob's code while Alice is active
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

  // Alice sends ephemeral REQ_TELEMETRY relay packet; Bob receives and deletes it; Bob replies with PRESENCE / RESP_TELEMETRY; Alice reads & deletes
  const reqDoc = aliceDb.collection("connections").doc(CONN_ID).collection("relay").doc(`req_${ALICE_UID}_contacts`);
  await assertSucceeds(
    reqDoc.set({
      connectionId: CONN_ID,
      senderId: ALICE_UID,
      targetUid: BOB_UID,
      memberUids: [ALICE_UID, BOB_UID],
      packetType: "REQ_TELEMETRY",
      category: "contacts",
      batchId: "req_1",
      chunkIndex: 0,
      totalChunks: 1,
      payloadJson: "{}",
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );
  // Eve cannot access relay packets
  await assertFails(eveDb.collection("connections").doc(CONN_ID).collection("relay").doc(`req_${ALICE_UID}_contacts`).get());

  // Bob deletes request & sends PRESENCE + RESP_TELEMETRY
  await assertSucceeds(bobDb.collection("connections").doc(CONN_ID).collection("relay").doc(`req_${ALICE_UID}_contacts`).delete());
  await assertSucceeds(
    bobDb.collection("connections").doc(CONN_ID).collection("relay").doc(`presence_${BOB_UID}`).set({
      connectionId: CONN_ID,
      senderId: BOB_UID,
      targetUid: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      packetType: "PRESENCE",
      category: "presence",
      batchId: `presence_${BOB_UID}`,
      chunkIndex: 0,
      totalChunks: 1,
      payloadJson: JSON.stringify({ batteryPercent: 72, screenOn: true, lovePoints: 60 }),
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );
  // Alice deletes presence packet after ingesting
  await assertSucceeds(aliceDb.collection("connections").doc(CONN_ID).collection("relay").doc(`presence_${BOB_UID}`).delete());

  // Oversized or invalid relay packet fails
  await assertFails(
    bobDb.collection("connections").doc(CONN_ID).collection("relay").doc("bad_pkt").set({
      connectionId: CONN_ID,
      senderId: BOB_UID,
      targetUid: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      packetType: "PRESENCE",
      category: "presence",
      batchId: "bad",
      chunkIndex: 99,
      totalChunks: 1,
      payloadJson: "{}",
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );

  // Ephemeral message lifecycle: Alice sends -> Bob marks read -> Alice/Bob deletes from Firestore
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
  await assertSucceeds(
    bobDb.collection("connections").doc(CONN_ID).collection("messages").doc("msg_1").update({
      deliveredAtMillis: Date.now(),
      readAtMillis: Date.now(),
      updatedAt: pastDate(1000),
    })
  );
  await assertSucceeds(
    aliceDb.collection("connections").doc(CONN_ID).collection("messages").doc("msg_1").delete()
  );

  // Ephemeral event lifecycle: Nudge & Ring -> delete on handle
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
    bobDb.collection("connections").doc(CONN_ID).collection("events").doc("evt_1").delete()
  );

  // Bob requests disconnect; Alice approves & releases 1-slot lock; relay writes blocked once disconnected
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
  await assertSucceeds(approveBatch.commit());

  // Disconnected connection cannot relay telemetry
  await assertFails(
    bobDb.collection("connections").doc(CONN_ID).collection("relay").doc(`presence_${BOB_UID}`).set({
      connectionId: CONN_ID,
      senderId: BOB_UID,
      targetUid: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      packetType: "PRESENCE",
      category: "presence",
      batchId: `presence_${BOB_UID}`,
      chunkIndex: 0,
      totalChunks: 1,
      payloadJson: "{}",
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );
});

test("Legacy connectionCodes doc repair and stale activeOwnerCount == 0 lock allow valid connectByCode", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(ALICE_UID).set(buildMinimalUserDoc(ALICE_UID, ALICE_CODE));
    await db.collection("users").doc(BOB_UID).set(buildMinimalUserDoc(BOB_UID, BOB_CODE));
    await db.collection("connectionCodes").doc(BOB_CODE).set({
      code: BOB_CODE,
      ownerUid: BOB_UID,
      ownerName: "Snehuu",
      ownerDeviceName: "OPPO CPH2631",
      activeOwnerCount: 0,
      activeOwnerInitiatorUid: "stale_removed_uid",
      updatedAt: pastDate(),
    });
  });

  // Owner scrubs legacy ownerDeviceName, repairs missing createdAt and stale lock cleanly
  await assertSucceeds(
    bobDb.collection("connectionCodes").doc(BOB_CODE).set(buildMinimalCodeDoc(BOB_UID, BOB_CODE))
  );

  // Alice connects atomically with repaired minimal doc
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
});

test("connectByCode handles pre-create get, legacy code doc missing createdAt, stale activeOwnerCount == 1 lock, and legacy DISCONNECTED reconnect", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const eveDb = testEnv.authenticatedContext(EVE_UID).firestore();
  const LEGACY_BOB_CODE = "CC-LEGACY1234";

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(ALICE_UID).set(buildMinimalUserDoc(ALICE_UID, ALICE_CODE));
    await db.collection("users").doc(BOB_UID).set(buildMinimalUserDoc(BOB_UID, LEGACY_BOB_CODE));
    // Legacy code doc missing createdAt and carrying stale 1-slot lock whose prior connection is DISCONNECTED
    await db.collection("connectionCodes").doc(LEGACY_BOB_CODE).set({
      code: LEGACY_BOB_CODE,
      ownerUid: BOB_UID,
      ownerName: "Snehuu",
      ownerDeviceName: "OPPO CPH2631",
      activeOwnerCount: 1,
      activeOwnerInitiatorUid: EVE_UID,
      updatedAt: pastDate(10000),
    });
    await db.collection("connections").doc(`${EVE_UID}_${BOB_UID}`).set({
      initiatorUid: EVE_UID,
      initiatorName: "Eve",
      ownerUid: BOB_UID,
      ownerName: "Snehuu",
      partnerNickname: "Snehuu",
      ownerCode: LEGACY_BOB_CODE,
      memberUids: [EVE_UID, BOB_UID],
      status: "DISCONNECTED",
      createdAt: pastDate(20000),
      updatedAt: pastDate(10000),
    });
    // Also a legacy DISCONNECTED connection doc for Alice with extra legacy fields
    await db.collection("connections").doc(CONN_ID).set({
      initiatorUid: ALICE_UID,
      initiatorName: "Alice",
      ownerUid: BOB_UID,
      ownerName: "Snehuu",
      partnerNickname: "OldNick",
      ownerCode: LEGACY_BOB_CODE,
      memberUids: [ALICE_UID, BOB_UID],
      status: "DISCONNECTED",
      legacyExtraField: "should_be_removed",
      createdAt: pastDate(30000),
      updatedAt: pastDate(15000),
    });
  });

  // Pre-connect get on existing legacy connection doc succeeds
  const existingSnap = await assertSucceeds(aliceDb.collection("connections").doc(CONN_ID).get());

  // Alice reconnects + canonicalizes legacy DISCONNECTED doc + heals legacy connectionCodes missing createdAt + overrides stale EVE lock
  const createdTs = existingSnap.data().createdAt;
  const connectBatch = aliceDb.batch();
  connectBatch.set(aliceDb.collection("connections").doc(CONN_ID), {
    initiatorUid: ALICE_UID,
    initiatorName: "Alice",
    ownerUid: BOB_UID,
    ownerName: "Snehuu",
    partnerNickname: "Snehuu",
    ownerPartnerNickname: "",
    ownerCode: LEGACY_BOB_CODE,
    memberUids: [ALICE_UID, BOB_UID],
    status: "ACTIVE",
    disconnectRequestStatus: "NONE",
    disconnectRequestedBy: "",
    disconnectRequestedAtMillis: 0,
    disconnectRespondedAtMillis: 0,
    createdAt: createdTs,
    updatedAt: pastDate(),
  });
  connectBatch.update(aliceDb.collection("connectionCodes").doc(LEGACY_BOB_CODE), {
    activeOwnerCount: 1,
    activeOwnerInitiatorUid: ALICE_UID,
    createdAt: pastDate(),
    updatedAt: pastDate(),
  });
  await assertSucceeds(connectBatch.commit());

  // Now that Alice is genuinely ACTIVE, Eve CANNOT steal the slot
  await assertFails(
    eveDb.collection("connections").doc(`${EVE_UID}_${BOB_UID}`).update({
      status: "ACTIVE",
      updatedAt: pastDate(),
    })
  );
});

test("User B queries and sees User A as connected, self-connection is rejected, and reconnect after disconnect works", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const assertModule = require("node:assert/strict");

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(ALICE_UID).set(buildMinimalUserDoc(ALICE_UID, ALICE_CODE));
    await db.collection("users").doc(BOB_UID).set(buildMinimalUserDoc(BOB_UID, BOB_CODE));
    await db.collection("connectionCodes").doc(BOB_CODE).set(buildMinimalCodeDoc(BOB_UID, BOB_CODE));
  });

  // Self-connection fails security rules (ownerUid != initiatorUid)
  await assertFails(
    bobDb.collection("connections").doc(`${BOB_UID}_${BOB_UID}`).set({
      initiatorUid: BOB_UID,
      initiatorName: "Snehuu",
      ownerUid: BOB_UID,
      ownerName: "Snehuu",
      partnerNickname: "Snehuu",
      ownerPartnerNickname: "",
      ownerCode: BOB_CODE,
      memberUids: [BOB_UID, BOB_UID],
      status: "ACTIVE",
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );

  // User A connects to User B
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

  // User B sees User A as connected
  const bobViewSnap = await assertSucceeds(
    bobDb.collection("connections").where("memberUids", "array-contains", BOB_UID).get()
  );
  assertModule.equal(bobViewSnap.docs.length, 1);
  assertModule.equal(bobViewSnap.docs[0].data().initiatorUid, ALICE_UID);
  assertModule.equal(bobViewSnap.docs[0].data().status, "ACTIVE");

  // User A disconnects
  const discBatch = aliceDb.batch();
  discBatch.update(aliceDb.collection("connections").doc(CONN_ID), {
    status: "DISCONNECTED",
    disconnectRequestStatus: "NONE",
    disconnectRequestedBy: "",
    disconnectRequestedAtMillis: 0,
    disconnectRespondedAtMillis: 0,
    updatedAt: pastDate(500),
  });
  discBatch.update(aliceDb.collection("connectionCodes").doc(BOB_CODE), {
    activeOwnerCount: 0,
    activeOwnerInitiatorUid: null,
    updatedAt: pastDate(500),
  });
  await assertSucceeds(discBatch.commit());

  // User A reconnects after disconnect
  const reconnBatch = aliceDb.batch();
  reconnBatch.update(aliceDb.collection("connections").doc(CONN_ID), {
    status: "ACTIVE",
    disconnectRequestStatus: "NONE",
    disconnectRequestedBy: "",
    disconnectRequestedAtMillis: 0,
    disconnectRespondedAtMillis: 0,
    updatedAt: pastDate(100),
  });
  reconnBatch.update(aliceDb.collection("connectionCodes").doc(BOB_CODE), {
    activeOwnerCount: 1,
    activeOwnerInitiatorUid: ALICE_UID,
    updatedAt: pastDate(100),
  });
  await assertSucceeds(reconnBatch.commit());
});

