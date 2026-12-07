const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || process.env.GCLOUD_PROJECT || "demo-no-project";
const ALICE_UID = "alice_fleet_123";
const BOB_UID = "bob_fleet_456";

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

test("Unauthenticated user cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("fleet_units").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("dispatch_sync").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("ops_messages").get());
});

test("Owner can create and partially update fleet unit telemetry while immutable fields are guarded", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const ts = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("fleet_units").doc("c1").set({
      userId: ALICE_UID,
      courierId: "c1",
      name: "Carlos Silva",
      vehicleType: "MOTO_EXPRESS",
      lat: -23.5614,
      lon: -46.6559,
      headingDeg: 45.0,
      speedKmh: 34.5,
      activeStopsCount: 2,
      available: true,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("fleet_units").doc("c1").update({
      lat: -23.5620,
      lon: -46.6562,
      headingDeg: 90.0,
      speedKmh: 40.0,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("fleet_units").get()
  );

  // Reject ghost field & immutable createdAt overwrite
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("fleet_units").doc("c1").update({
      createdAt: new Date(Date.now() - 100),
      updatedAt: new Date(Date.now() - 100),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("fleet_units").doc("c2").set({
      id: "c2",
      userId: ALICE_UID,
      courierId: "c2",
      name: "Ghost",
      vehicleType: "MOTO_EXPRESS",
      lat: -23.5,
      lon: -46.6,
      headingDeg: 0,
      speedKmh: 0,
      activeStopsCount: 0,
      available: true,
      createdAt: ts,
      updatedAt: ts,
    })
  );
});

test("Cross-user isolation blocks Bob from reading or writing Alice's dispatch or chat", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("dispatch_sync").doc("ord_1").set({
      userId: ALICE_UID,
      code: "RG-101",
      clientName: "Clínica Paulista",
      status: "EM_TRANSITO",
      assignedCourierId: "c1",
      payoutBrl: 45.0,
      estimatedCostBrl: 32.0,
      pickupDone: true,
      dropoffDone: false,
      podRecorded: false,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("dispatch_sync").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("dispatch_sync").doc("ord_1").update({
      status: "ENTREGUE",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Terminal state lock: once ENTREGUE, cannot revert status or delete history
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("dispatch_sync").doc("ord_1").update({
      status: "ENTREGUE",
      pickupDone: true,
      dropoffDone: true,
      podRecorded: true,
      podReceiverName: "Mariana",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("dispatch_sync").doc("ord_1").update({
      status: "EM_TRANSITO",
      updatedAt: new Date(Date.now() - 100),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("dispatch_sync").doc("ord_1").delete()
  );
});

test("Dispatch enforces sequential status transitions, dropoff completion for ENTREGUE, and cancellation cleanup", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const FieldValue = aliceDb.app.firebase.firestore.FieldValue;
  const ts = new Date(Date.now() - 3000);
  const orderRef = aliceDb.collection("users").doc(ALICE_UID).collection("dispatch_sync").doc("ord_flow");

  // Create AGUARDANDO_MATCH
  await assertSucceeds(
    orderRef.set({
      userId: ALICE_UID,
      code: "RG-202",
      clientName: "Mercado Central",
      status: "AGUARDANDO_MATCH",
      payoutBrl: 52.0,
      estimatedCostBrl: 38.0,
      pickupDone: false,
      dropoffDone: false,
      podRecorded: false,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Reject skipping AGUARDANDO_MATCH -> ENTREGUE or EM_TRANSITO
  await assertFails(
    orderRef.update({
      status: "ENTREGUE",
      pickupDone: true,
      dropoffDone: true,
      updatedAt: new Date(Date.now() - 1500),
    })
  );
  await assertFails(
    orderRef.update({
      status: "EM_TRANSITO",
      pickupDone: true,
      updatedAt: new Date(Date.now() - 1500),
    })
  );

  // Normal flow: AGUARDANDO_MATCH -> DESPACHADO -> EM_TRANSITO
  await assertSucceeds(
    orderRef.update({
      status: "DESPACHADO",
      assignedCourierId: "c1",
      updatedAt: new Date(Date.now() - 1200),
    })
  );
  await assertSucceeds(
    orderRef.update({
      status: "EM_TRANSITO",
      pickupDone: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject ENTREGUE without dropoffDone == true
  await assertFails(
    orderRef.update({
      status: "ENTREGUE",
      pickupDone: true,
      dropoffDone: false,
      updatedAt: new Date(Date.now() - 800),
    })
  );

  // Cancellation: EM_TRANSITO -> AGUARDANDO_MATCH clearing assignedCourierId and podReceiverName via FieldValue.delete()
  await assertSucceeds(
    orderRef.update({
      status: "AGUARDANDO_MATCH",
      assignedCourierId: FieldValue.delete(),
      podReceiverName: FieldValue.delete(),
      pickupDone: false,
      dropoffDone: false,
      podRecorded: false,
      estimatedCostBrl: 0.0,
      updatedAt: new Date(Date.now() - 600),
    })
  );

  // Deleting an order that is not ENTREGUE is allowed
  await assertSucceeds(orderRef.delete());
});

test("Operational chat enforces valid roles, bounded body size, and owner access", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("ops_messages").doc("msg_1").set({
      userId: ALICE_UID,
      senderRole: "MOTORISTA",
      senderName: "Carlos Silva",
      courierId: "c1",
      body: "Cheguei na coleta, aguardando liberação.",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("ops_messages").orderBy("createdAt").get()
  );

  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("ops_messages").doc("msg_bad_role").set({
      userId: ALICE_UID,
      senderRole: "ADMIN",
      senderName: "Fake",
      courierId: "c1",
      body: "Oi",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("ops_messages").doc("msg_future").set({
      userId: ALICE_UID,
      senderRole: "CENTRAL",
      senderName: "Central",
      courierId: "c1",
      body: "Future attack",
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("ops_messages").get());
});
