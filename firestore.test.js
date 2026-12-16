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

test("Numeric UID allocator and immutable registry work strictly per user without tampering", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const assertModule = require("node:assert/strict");

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set(buildMinimalUserDoc(ALICE_UID, ALICE_CODE))
  );

  // Alice atomically allocates numeric UID 100001
  await assertSucceeds(
    aliceDb.runTransaction(async (tx) => {
      const userSnap = await tx.get(aliceDb.collection("users").doc(ALICE_UID));
      tx.set(aliceDb.collection("uidCounters").doc("users"), {
        nextUid: 100001,
        updatedAt: pastDate(500),
      });
      tx.set(aliceDb.collection("userUidRegistry").doc("100001"), {
        uid: ALICE_UID,
        uidNumber: 100001,
        email: "alice@example.com",
        createdAt: pastDate(500),
      });
      tx.update(aliceDb.collection("users").doc(ALICE_UID), {
        userId: ALICE_UID,
        displayName: "Alice",
        email: "alice_uid_101@gmail.com",
        connectionCode: ALICE_CODE,
        uidNumber: 100001,
        createdAt: userSnap.data().createdAt,
        updatedAt: pastDate(400),
      });
    })
  );

  const aliceUserSnap = await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).get());
  assertModule.equal(aliceUserSnap.data().uidNumber, 100001);

  // Alice CANNOT change her uidNumber once assigned
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      uidNumber: 999999,
      updatedAt: pastDate(100),
    })
  );

  // Bob CANNOT overwrite registry 100001 or read Alice's user doc
  await assertFails(
    bobDb.collection("userUidRegistry").doc("100001").set({
      uid: BOB_UID,
      uidNumber: 100001,
      createdAt: pastDate(),
    })
  );
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
});

test("Wallets, reward claims, immutable transactions, and payment requests enforce zero-trust isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  // Alice creates her wallet & reward claim
  await assertSucceeds(
    aliceDb.collection("wallets").doc(ALICE_UID).set({
      userId: ALICE_UID,
      balance: 60,
      lovePointsExpiresAtMillis: Date.now() + 86400000,
      starterClaimed: true,
      accountStatus: "ACTIVE",
      migratedFromLocal: true,
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );

  await assertSucceeds(
    aliceDb.collection("rewardClaims").doc(`${ALICE_UID}_STARTER_once`).set({
      userId: ALICE_UID,
      rewardKey: "STARTER",
      dayKey: "once",
      coinsGranted: 60,
      createdAt: pastDate(),
    })
  );

  // Double-claim update or recreate on rewardClaims is blocked
  await assertFails(
    aliceDb.collection("rewardClaims").doc(`${ALICE_UID}_STARTER_once`).update({
      coinsGranted: 120,
    })
  );

  // Arbitrary huge wallet minting by normal user (> 500 delta) is blocked
  await assertFails(
    aliceDb.collection("wallets").doc(ALICE_UID).update({
      balance: 99999,
      updatedAt: pastDate(100),
    })
  );

  // Normal user CANNOT suspend/modify own accountStatus
  await assertFails(
    aliceDb.collection("wallets").doc(ALICE_UID).update({
      accountStatus: "BANNED",
      updatedAt: pastDate(100),
    })
  );

  // Bob cannot read or mutate Alice's wallet or submit payments for Alice
  await assertFails(bobDb.collection("wallets").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("paymentRequests").doc("pay_spoof").set({
      userId: ALICE_UID,
      tierName: "Gold",
      amountBdt: 119,
      status: "PENDING",
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );

  // Alice submits payment request -> succeeds only as PENDING, cannot self-approve
  await assertSucceeds(
    aliceDb.collection("paymentRequests").doc("pay_alice_1").set({
      userId: ALICE_UID,
      tierName: "Gold",
      amountBdt: 119,
      lovePoints: 150,
      durationDays: 5,
      paymentMethod: "bKash",
      transactionRef: "TX12345",
      status: "PENDING",
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );
  await assertFails(
    aliceDb.collection("paymentRequests").doc("pay_alice_1").update({
      status: "APPROVED",
      updatedAt: pastDate(100),
    })
  );

  // Immutable wallet transaction creation succeeds; update/delete fails
  await assertSucceeds(
    aliceDb.collection("walletTransactions").doc("tx_alice_1").set({
      userId: ALICE_UID,
      delta: 60,
      balanceBefore: 0,
      balanceAfter: 60,
      source: "STARTER_BUNDLE",
      reason: "Starter reward",
      idempotencyKey: "starter_alice",
      createdAt: pastDate(),
    })
  );
  await assertFails(
    aliceDb.collection("walletTransactions").doc("tx_alice_1").update({ delta: 6000 })
  );
  await assertFails(aliceDb.collection("walletTransactions").doc("tx_alice_1").delete());
});

test("Super Admin controls require verified adminRoles (QdWOPI7DOtR8ZHfv59Ws289MJFx1), block client session forgery, and enforce active/role checks", async () => {
  const configuredSuperAdminUid = "QdWOPI7DOtR8ZHfv59Ws289MJFx1";
  const inactiveAdminUid = "inactive_admin_901";
  const wrongRoleAdminUid = "wrong_role_admin_902";

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const spoofClaimAliceDb = testEnv.authenticatedContext(ALICE_UID, { superAdmin: true }).firestore();
  const superAdminDb = testEnv.authenticatedContext(configuredSuperAdminUid).firestore();
  const inactiveAdminDb = testEnv.authenticatedContext(inactiveAdminUid).firestore();
  const wrongRoleAdminDb = testEnv.authenticatedContext(wrongRoleAdminUid).firestore();

  // Normal user CANNOT self-promote via adminRoles, cannot forge adminSessions, and cannot edit applicationSettings
  await assertFails(
    aliceDb.collection("adminRoles").doc(ALICE_UID).set({
      role: "SUPER_ADMIN",
      active: true,
    })
  );
  await assertFails(aliceDb.collection("adminRoles").get());
  await assertFails(
    aliceDb.collection("adminSessions").doc("sess_fake_alice").set({
      adminUid: ALICE_UID,
      keyAuthUsername: "alice",
      status: "ACTIVE",
      deviceHash: "12345678abcd",
      createdAt: pastDate(),
      updatedAt: pastDate(),
      expiresAt: new Date(Date.now() + 3600000),
    })
  );
  await assertFails(
    aliceDb.collection("applicationSettings").doc("global").set({
      maintenanceMode: true,
    })
  );

  // Even a custom claim without an active SUPER_ADMIN Firestore adminRoles document MUST fail closed
  await assertFails(
    spoofClaimAliceDb.collection("applicationSettings").doc("global").set({
      maintenanceMode: true,
    })
  );

  // Provision verified Super Admin + inactive/wrong-role edge cases + sample server session
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("adminRoles").doc(configuredSuperAdminUid).set({
      role: "SUPER_ADMIN",
      active: true,
      createdAt: pastDate(),
    });
    await db.collection("adminRoles").doc(inactiveAdminUid).set({
      role: "SUPER_ADMIN",
      active: false,
      createdAt: pastDate(),
    });
    await db.collection("adminRoles").doc(wrongRoleAdminUid).set({
      role: "MODERATOR",
      active: true,
      createdAt: pastDate(),
    });
    await db.collection("adminSessions").doc("sess_server_issued_1").set({
      adminUid: configuredSuperAdminUid,
      keyAuthUsername: "sandip_super",
      status: "ACTIVE",
      deviceHash: "devicehash123456",
      tokenHash: "abc123tokenhash",
      createdAt: pastDate(),
      updatedAt: pastDate(),
      expiresAt: new Date(Date.now() + 3600000),
    });
    await db.collection("users").doc(ALICE_UID).set(buildMinimalUserDoc(ALICE_UID, ALICE_CODE));
    await db.collection("wallets").doc(ALICE_UID).set({
      userId: ALICE_UID,
      balance: 60,
      lovePointsExpiresAtMillis: Date.now() + 86400000,
      accountStatus: "ACTIVE",
      createdAt: pastDate(),
      updatedAt: pastDate(),
    });
    await db.collection("paymentRequests").doc("pay_req_99").set({
      userId: ALICE_UID,
      tierName: "Platinum",
      amountBdt: 149,
      lovePoints: 210,
      durationDays: 7,
      status: "PENDING",
      createdAt: pastDate(),
      updatedAt: pastDate(),
    });
  });

  // Inactive (active=false) or changed role (!= SUPER_ADMIN) MUST be rejected from Super Admin actions
  await assertFails(
    inactiveAdminDb.collection("applicationSettings").doc("global").set({
      maintenanceMode: true,
      updatedBy: inactiveAdminUid,
      updatedAt: pastDate(500),
    })
  );
  await assertFails(
    wrongRoleAdminDb.collection("paymentRequests").doc("pay_req_99").update({
      status: "APPROVED",
      updatedAt: pastDate(500),
    })
  );

  // Verified Super Admin can grant/revoke another user's SUPER_ADMIN role, but cannot tamper with own role or delete adminRoles
  await assertSucceeds(
    superAdminDb.collection("adminRoles").doc(ALICE_UID).set({
      role: "SUPER_ADMIN",
      active: true,
    })
  );
  await assertFails(
    superAdminDb.collection("adminRoles").doc(configuredSuperAdminUid).update({
      active: false,
    })
  );
  await assertFails(
    superAdminDb.collection("adminRoles").doc(ALICE_UID).delete()
  );
  // Revoke ALICE_UID SUPER_ADMIN role and verify access is revoked
  await assertSucceeds(
    superAdminDb.collection("adminRoles").doc(ALICE_UID).update({
      role: "SUPER_ADMIN",
      active: false,
    })
  );
  await assertSucceeds(
    superAdminDb.collection("adminSessions").doc("sess_client_issued").set({
      adminUid: configuredSuperAdminUid,
      keyAuthUsername: "sandip_super",
      status: "ACTIVE",
      deviceHash: "devicehash123456",
      createdAt: pastDate(),
      updatedAt: pastDate(),
      expiresAt: new Date(Date.now() + 3600000),
    })
  );
  await assertSucceeds(
    superAdminDb.collection("adminSessions").doc("sess_server_issued_1").update({
      status: "REVOKED",
      updatedAt: pastDate(100),
    })
  );

  // Verified Super Admin (QdWOPI7DOtR8ZHfv59Ws289MJFx1) can read own adminRoles doc and adminSessions; revoked Alice cannot
  await assertSucceeds(superAdminDb.collection("adminRoles").doc(configuredSuperAdminUid).get());
  await assertSucceeds(superAdminDb.collection("adminSessions").doc("sess_server_issued_1").get());
  await assertFails(aliceDb.collection("adminSessions").doc("sess_server_issued_1").get());

  // Verified Super Admin can approve payment, credit/debit coins, update app settings, and write audit log
  await assertSucceeds(
    superAdminDb.collection("paymentRequests").doc("pay_req_99").update({
      status: "APPROVED",
      adminNote: "Verified bKash TRX",
      updatedAt: pastDate(500),
    })
  );

  await assertSucceeds(
    superAdminDb.collection("wallets").doc(ALICE_UID).update({
      balance: 1500,
      accountStatus: "ACTIVE",
      updatedAt: pastDate(400),
    })
  );

  // Super Admin coin debit ledger (negative delta) succeeds while normal user negative delta fails
  await assertSucceeds(
    superAdminDb.collection("walletTransactions").doc("tx_admin_debit_1").set({
      userId: ALICE_UID,
      delta: -250,
      balanceBefore: 1500,
      balanceAfter: 1250,
      source: "SUPER_ADMIN_DEBIT",
      reason: "Manual coin debit correction",
      idempotencyKey: "admin_debit_alice_1",
      adminId: configuredSuperAdminUid,
      createdAt: pastDate(350),
    })
  );
  await assertFails(
    aliceDb.collection("walletTransactions").doc("tx_alice_negative").set({
      userId: ALICE_UID,
      delta: -50,
      balanceBefore: 1250,
      balanceAfter: 1200,
      source: "CLIENT_FORGED",
      reason: "Spoof",
      idempotencyKey: "spoof_neg",
      createdAt: pastDate(340),
    })
  );

  await assertSucceeds(
    superAdminDb.collection("applicationSettings").doc("global").set({
      maintenanceMode: false,
      minSupportedVersion: "1.4.0",
      latestVersion: "1.5.0",
      latestApkUrl: "https://example.com/CoupleConnect-1.5.0.apk",
      mandatoryUpdate: false,
      updatedBy: configuredSuperAdminUid,
      updatedAt: pastDate(300),
    })
  );

  // Unauthenticated pre-login update check can GET applicationSettings/global, but CANNOT list or read other docs or write
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertSucceeds(unauthDb.collection("applicationSettings").doc("global").get());
  await assertFails(unauthDb.collection("applicationSettings").get());
  await assertFails(unauthDb.collection("applicationSettings").doc("other").get());
  await assertFails(unauthDb.collection("applicationSettings").doc("global").set({ maintenanceMode: true }));

  // App Banners, Subscription Packages, Rewards, Upcoming Features: Full CRUD for Super Admin; read-only for normal users
  await assertSucceeds(
    superAdminDb.collection("appBanners").doc("banner_home_1").set({
      placement: "HOME_ANNOUNCEMENT",
      title: "Eid Special",
      message: "Double Love Points active!",
      badgeText: "NEW",
      ctaText: "",
      ctaUrl: "",
      accentTone: "ROSE",
      active: true,
      sortOrder: 1,
      createdAt: pastDate(250),
      updatedAt: pastDate(250),
    })
  );
  await assertSucceeds(aliceDb.collection("appBanners").doc("banner_home_1").get());
  await assertFails(
    aliceDb.collection("appBanners").doc("banner_alice_fake").set({
      placement: "HOME_ANNOUNCEMENT",
      title: "Fake",
      message: "Fake",
      active: true,
      sortOrder: 1,
      updatedAt: pastDate(240),
    })
  );
  await assertSucceeds(
    superAdminDb.collection("appBanners").doc("banner_home_1").update({
      title: "Eid Special Updated",
      updatedAt: pastDate(230),
    })
  );
  await assertSucceeds(superAdminDb.collection("appBanners").doc("banner_home_1").delete());

  await assertSucceeds(
    superAdminDb.collection("subscriptionPackages").doc("pkg_custom_1").set({
      name: "Diamond Couple",
      durationLabel: "60 Days",
      durationDays: 60,
      lovePoints: 1800,
      priceBdt: 499,
      priceText: "৳499",
      active: true,
      sortOrder: 10,
      updatedAt: pastDate(220),
    })
  );
  await assertFails(aliceDb.collection("subscriptionPackages").doc("pkg_custom_1").delete());
  await assertSucceeds(superAdminDb.collection("subscriptionPackages").doc("pkg_custom_1").delete());

  await assertSucceeds(
    superAdminDb.collection("adminAuditLogs").doc("audit_1").set({
      adminUid: configuredSuperAdminUid,
      adminUsername: "sandip_super",
      action: "PAYMENT_APPROVED",
      targetType: "paymentRequests",
      targetId: "pay_req_99",
      summary: "Approved Platinum subscription for Alice",
      createdAt: pastDate(200),
    })
  );

  // Audit logs are immutable even for Super Admin
  await assertFails(
    superAdminDb.collection("adminAuditLogs").doc("audit_1").delete()
  );
});

test("Payments enforce bKash/Nagad only; 2-way support messages, adminDevices, adminNotifications, and backups are protected", async () => {
  const configuredSuperAdminUid = "QdWOPI7DOtR8ZHfv59Ws289MJFx1";
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const superAdminDb = testEnv.authenticatedContext(configuredSuperAdminUid).firestore();

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("adminRoles").doc(configuredSuperAdminUid).set({
      role: "SUPER_ADMIN",
      active: true,
      createdAt: pastDate(),
    });
  });

  // Payment method strictly allows bKash / Nagad only
  await assertSucceeds(
    aliceDb.collection("paymentRequests").doc("pay_bkash_1").set({
      userId: ALICE_UID,
      tierName: "Basic",
      amountBdt: 49,
      lovePoints: 60,
      durationDays: 2,
      paymentMethod: "bKash",
      transactionRef: "BKH12345",
      senderPhone: "01700000000",
      status: "PENDING",
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );
  await assertFails(
    aliceDb.collection("paymentRequests").doc("pay_crypto_1").set({
      userId: ALICE_UID,
      tierName: "Basic",
      amountBdt: 49,
      paymentMethod: "Binance",
      transactionRef: "BIN123",
      status: "PENDING",
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );

  // Two-way support ticket messages: owner + Super Admin allowed; unrelated user denied
  await assertSucceeds(
    aliceDb.collection("supportTickets").doc("tkt_1").set({
      userId: ALICE_UID,
      subject: "Need coin check",
      message: "Coins pending",
      status: "OPEN",
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );
  await assertSucceeds(
    aliceDb.collection("supportTickets").doc("tkt_1").collection("messages").doc("msg_1").set({
      senderUid: ALICE_UID,
      senderRole: "USER",
      text: "Here is my TrxID",
      createdAt: pastDate(50),
    })
  );
  await assertSucceeds(
    superAdminDb.collection("supportTickets").doc("tkt_1").collection("messages").doc("msg_2").set({
      senderUid: configuredSuperAdminUid,
      senderRole: "ADMIN",
      text: "Checking now",
      createdAt: pastDate(20),
    })
  );
  await assertFails(
    bobDb.collection("supportTickets").doc("tkt_1").collection("messages").doc("msg_3").set({
      senderUid: BOB_UID,
      senderRole: "USER",
      text: "Hijack",
      createdAt: pastDate(10),
    })
  );

  // Super Admin devices, notifications, prefs, and backups
  await assertSucceeds(
    superAdminDb.collection("adminDevices").doc("dev_admin_1").set({
      adminUid: configuredSuperAdminUid,
      fcmToken: "fcm_tok_123",
      active: true,
      updatedAt: pastDate(10),
    })
  );
  await assertFails(
    aliceDb.collection("adminDevices").doc("dev_alice_1").set({
      adminUid: ALICE_UID,
      fcmToken: "spoof",
      active: true,
      updatedAt: pastDate(10),
    })
  );
  await assertSucceeds(
    superAdminDb.collection("adminNotificationPrefs").doc(configuredSuperAdminUid).set({
      lockScreenSafe: true,
      payments: true,
      updatedAt: pastDate(10),
    })
  );
  await assertSucceeds(
    superAdminDb.collection("backupRecords").doc("bkp_1").set({
      status: "COMPLETED",
      totalUsers: 1,
      createdAt: pastDate(10),
    })
  );
  await assertFails(superAdminDb.collection("backupRecords").doc("bkp_1").delete());
});

test("v2.4.7: Support ticket single-batch create, owner wallet debits, user version tracking, and Bug Finder / Bug Fixer rules", async () => {
  const configuredSuperAdminUid = "QdWOPI7DOtR8ZHfv59Ws289MJFx1";
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const superAdminDb = testEnv.authenticatedContext(configuredSuperAdminUid).firestore();

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("adminRoles").doc(configuredSuperAdminUid).set({
      role: "SUPER_ADMIN",
      active: true,
      createdAt: pastDate(),
    });
    await db.collection("users").doc(ALICE_UID).set({
      ...buildMinimalUserDoc(ALICE_UID, ALICE_CODE),
      accountStatus: "ACTIVE",
      appVersion: "2.4.6",
      versionCode: 9,
    });
    await db.collection("wallets").doc(ALICE_UID).set({
      userId: ALICE_UID,
      balance: 200,
      lovePointsExpiresAtMillis: Date.now() + 86400000,
      accountStatus: "ACTIVE",
      createdAt: pastDate(),
      updatedAt: pastDate(),
    });
  });

  // 1. Single-batch Support Ticket + initial message creation succeeds (existsAfter/getAfter fix)
  const tktBatch = aliceDb.batch();
  const tktRef = aliceDb.collection("supportTickets").doc("tkt_batch_v247");
  tktBatch.set(tktRef, {
    userId: ALICE_UID,
    userEmail: "alice_uid_101@gmail.com",
    uidNumber: null,
    category: "GENERAL",
    subject: "Sync question",
    message: "How does hourly cost work?",
    status: "OPEN",
    adminReply: "",
    lastSenderRole: "USER",
    closedAtMillis: 0,
    expiresAtMillis: 0,
    reopenedAtMillis: 0,
    createdAt: pastDate(500),
    updatedAt: pastDate(500),
  });
  tktBatch.set(tktRef.collection("messages").doc("msg_init_1"), {
    senderUid: ALICE_UID,
    senderRole: "USER",
    senderName: "alice_uid_101",
    text: "How does hourly cost work?",
    createdAt: pastDate(500),
  });
  await assertSucceeds(tktBatch.commit());

  // Unrelated Bob cannot batch-inject a USER message onto Alice's new ticket
  const badTktBatch = bobDb.batch();
  badTktBatch.set(bobDb.collection("supportTickets").doc("tkt_bob_hijack"), {
    userId: ALICE_UID,
    subject: "Spoof",
    message: "Spoof",
    status: "OPEN",
    createdAt: pastDate(400),
    updatedAt: pastDate(400),
  });
  badTktBatch.set(bobDb.collection("supportTickets").doc("tkt_bob_hijack").collection("messages").doc("msg_1"), {
    senderUid: BOB_UID,
    senderRole: "USER",
    text: "Hijack",
    createdAt: pastDate(400),
  });
  await assertFails(badTktBatch.commit());

  // 2. Owner can update appVersion and versionCode on /users/{uid}, but cannot tamper with ban/status
  const userSnap = await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).get());
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      email: "alice_uid_101@gmail.com",
      connectionCode: ALICE_CODE,
      appVersion: "2.4.7",
      versionCode: 10,
      accountStatus: "ACTIVE",
      createdAt: userSnap.data().createdAt,
      updatedAt: pastDate(300),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      userId: ALICE_UID,
      displayName: "Alice",
      connectionCode: ALICE_CODE,
      accountStatus: "SUSPENDED",
      createdAt: userSnap.data().createdAt,
      updatedAt: pastDate(250),
    })
  );

  // 3. Owner bounded wallet debit for MESSAGE_COST (-5 LP) and HOURLY_PARTNER_USAGE (-1/-2 LP)
  await assertSucceeds(
    aliceDb.collection("wallets").doc(ALICE_UID).update({
      userId: ALICE_UID,
      balance: 195,
      updatedAt: pastDate(200),
    })
  );
  await assertSucceeds(
    aliceDb.collection("walletTransactions").doc("tx_msg_cost_1").set({
      userId: ALICE_UID,
      delta: -5,
      balanceBefore: 200,
      balanceAfter: 195,
      source: "MESSAGE_COST",
      reason: "Sent message to partner",
      idempotencyKey: "msg_1",
      createdAt: pastDate(200),
    })
  );
  await assertSucceeds(
    aliceDb.collection("walletTransactions").doc("tx_hourly_1").set({
      userId: ALICE_UID,
      delta: -1,
      balanceBefore: 195,
      balanceAfter: 194,
      source: "HOURLY_PARTNER_USAGE",
      reason: "Hourly active partner fee (30 LP/day)",
      idempotencyKey: "hourly_1",
      createdAt: pastDate(180),
    })
  );
  // Over-debit (> 100) or non-allowlisted source fails
  await assertFails(
    aliceDb.collection("wallets").doc(ALICE_UID).update({
      userId: ALICE_UID,
      balance: 90,
      updatedAt: pastDate(150),
    })
  );
  await assertFails(
    aliceDb.collection("walletTransactions").doc("tx_bad_debit_1").set({
      userId: ALICE_UID,
      delta: -5,
      balanceBefore: 54,
      balanceAfter: 49,
      source: "CLIENT_FORGED_DEBIT",
      reason: "Spoof",
      idempotencyKey: "bad_1",
      createdAt: pastDate(150),
    })
  );

  // 4. Bug Reports: owner submits OPEN with 0 coins; cannot spoof status/reward; Super Admin updates & lists
  await assertSucceeds(
    aliceDb.collection("bugReports").doc("bug_alice_1").set({
      userId: ALICE_UID,
      userEmail: "alice_uid_101@gmail.com",
      uidNumber: null,
      appVersion: "2.4.7",
      title: "Ring icon overlap on small screen",
      description: "On compact display, the label wraps slightly.",
      status: "OPEN",
      adminNote: "",
      rewardCoinsGranted: 0,
      createdAt: pastDate(120),
      updatedAt: pastDate(120),
    })
  );
  await assertFails(
    aliceDb.collection("bugReports").doc("bug_spoof_reward").set({
      userId: ALICE_UID,
      appVersion: "2.4.7",
      title: "Fake bug",
      description: "Give me coins",
      status: "FIXED",
      rewardCoinsGranted: 500,
      createdAt: pastDate(100),
      updatedAt: pastDate(100),
    })
  );
  await assertFails(bobDb.collection("bugReports").where("userId", "==", ALICE_UID).get());
  await assertSucceeds(aliceDb.collection("bugReports").where("userId", "==", ALICE_UID).get());
  await assertSucceeds(
    superAdminDb.collection("bugReports").doc("bug_alice_1").update({
      status: "FIXED",
      adminNote: "Fixed in v2.4.8",
      rewardCoinsGranted: 25,
      updatedAt: pastDate(50),
    })
  );
});

test("v3.2.1: Call Detection events (CALL_DETECTED / CALL_ENDED) allow active members only and reject unauthorized or invalid payloads", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const eveDb = testEnv.authenticatedContext(EVE_UID).firestore();

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("connections").doc(CONN_ID).set({
      initiatorUid: ALICE_UID,
      initiatorName: "Alice",
      ownerUid: BOB_UID,
      ownerName: "Snehuu",
      partnerNickname: "Snehuu",
      ownerPartnerNickname: "",
      ownerCode: BOB_CODE,
      memberUids: [ALICE_UID, BOB_UID],
      status: "ACTIVE",
      createdAt: pastDate(),
      updatedAt: pastDate(),
    });
  });

  const callPayload = JSON.stringify({
    id: "notif_whatsapp_1",
    name: "Best Friend",
    num: "+8801711000000",
    plat: "WhatsApp",
    st: "RINGING",
    ts: Date.now(),
  });

  // Code Sharer (Bob) sends CALL_DETECTED to Code Connector (Alice)
  await assertSucceeds(
    bobDb.collection("connections").doc(CONN_ID).collection("events").doc("evt_call_1").set({
      connectionId: CONN_ID,
      senderId: BOB_UID,
      senderName: "Snehuu",
      targetUid: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      eventType: "CALL_DETECTED",
      payloadText: callPayload,
      respectDeviceMode: true,
      acknowledged: false,
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );

  // Code Sharer (Bob) sends CALL_ENDED
  await assertSucceeds(
    bobDb.collection("connections").doc(CONN_ID).collection("events").doc("evt_call_end_1").set({
      connectionId: CONN_ID,
      senderId: BOB_UID,
      senderName: "Snehuu",
      targetUid: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      eventType: "CALL_ENDED",
      payloadText: JSON.stringify({
        id: "notif_whatsapp_1",
        name: "Best Friend",
        num: "+8801711000000",
        plat: "WhatsApp",
        st: "ENDED",
        ts: Date.now(),
      }),
      respectDeviceMode: true,
      acknowledged: false,
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );

  // Code Connector (Alice) acknowledges event
  await assertSucceeds(
    aliceDb.collection("connections").doc(CONN_ID).collection("events").doc("evt_call_1").update({
      acknowledged: true,
      updatedAt: pastDate(500),
    })
  );

  // Non-member (Eve) cannot read or send call events
  await assertFails(
    eveDb.collection("connections").doc(CONN_ID).collection("events").doc("evt_call_1").get()
  );
  await assertFails(
    eveDb.collection("connections").doc(CONN_ID).collection("events").doc("evt_call_spoof").set({
      connectionId: CONN_ID,
      senderId: EVE_UID,
      senderName: "Eve",
      targetUid: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      eventType: "CALL_DETECTED",
      payloadText: callPayload,
      acknowledged: false,
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );

  // Oversized payload (> 500 chars) or unknown eventType fails
  await assertFails(
    bobDb.collection("connections").doc(CONN_ID).collection("events").doc("evt_call_too_big").set({
      connectionId: CONN_ID,
      senderId: BOB_UID,
      senderName: "Snehuu",
      targetUid: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      eventType: "CALL_DETECTED",
      payloadText: "x".repeat(501),
      acknowledged: false,
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );
  await assertFails(
    bobDb.collection("connections").doc(CONN_ID).collection("events").doc("evt_bad_type").set({
      connectionId: CONN_ID,
      senderId: BOB_UID,
      senderName: "Snehuu",
      targetUid: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      eventType: "UNKNOWN_TYPE",
      payloadText: callPayload,
      acknowledged: false,
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );
});

test("v3.5.3: Legacy wallets without accountStatus or balance allow reward claims, avatar merge, and active connection re-pairing", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const createdTs = pastDate(10000);

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("wallets").doc(ALICE_UID).set({
      userId: ALICE_UID,
      balance: 20,
      createdAt: createdTs,
      updatedAt: createdTs,
    });
    await db.collection("connectionCodes").doc(BOB_CODE).set({
      code: BOB_CODE,
      ownerUid: BOB_UID,
      ownerName: "Snehuu",
      activeOwnerCount: 1,
      activeOwnerInitiatorUid: ALICE_UID,
      createdAt: createdTs,
      updatedAt: createdTs,
    });
    await db.collection("connections").doc(CONN_ID).set({
      initiatorUid: ALICE_UID,
      initiatorName: "Alice",
      ownerUid: BOB_UID,
      ownerName: "Snehuu",
      partnerNickname: "Snehuu",
      ownerPartnerNickname: "",
      ownerCode: BOB_CODE,
      memberUids: [ALICE_UID, BOB_UID],
      status: "ACTIVE",
      createdAt: createdTs,
      updatedAt: createdTs,
    });
  });

  // Legacy wallet without accountStatus allows owner to set accountStatus='ACTIVE' during reward claim
  await assertSucceeds(
    aliceDb.collection("wallets").doc(ALICE_UID).set(
      {
        userId: ALICE_UID,
        balance: 30,
        accountStatus: "ACTIVE",
        migratedFromLocal: true,
        updatedAt: pastDate(),
      },
      { merge: true }
    )
  );

  // Avatar merge update succeeds on wallet
  await assertSucceeds(
    aliceDb.collection("wallets").doc(ALICE_UID).set(
      {
        userId: ALICE_UID,
        balance: 30,
        avatarBase64: "ZHVtbXlfaW1hZ2VfZGF0YQ==",
        avatarUpdatedAtMillis: Date.now(),
        updatedAt: pastDate(),
      },
      { merge: true }
    )
  );

  // Re-pairing an already ACTIVE connection with the same initiator succeeds cleanly
  const batch = aliceDb.batch();
  batch.set(aliceDb.collection("connections").doc(CONN_ID), {
    initiatorUid: ALICE_UID,
    initiatorName: "Alice",
    ownerUid: BOB_UID,
    ownerName: "Snehuu",
    partnerNickname: "Maaaa ❤️",
    ownerPartnerNickname: "",
    ownerCode: BOB_CODE,
    memberUids: [ALICE_UID, BOB_UID],
    status: "ACTIVE",
    disconnectRequestStatus: "NONE",
    disconnectRequestedBy: "",
    disconnectRequestedAtMillis: 0,
    disconnectRespondedAtMillis: 0,
    createdAt: createdTs,
    updatedAt: pastDate(),
  });
  batch.update(aliceDb.collection("connectionCodes").doc(BOB_CODE), {
    activeOwnerCount: 1,
    activeOwnerInitiatorUid: ALICE_UID,
    updatedAt: pastDate(),
  });
  await assertSucceeds(batch.commit());
});
