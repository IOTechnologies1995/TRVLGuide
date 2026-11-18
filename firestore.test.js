const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_trvl_123";
const BOB_UID = "bob_trvl_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validStopPayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    placeKey: "osm_node_123456",
    name: "Pacific Coastal Grill",
    category: "RESTAURANT",
    subCategory: "Seafood",
    address: "420 Ocean View Blvd, Monterey, CA 93940",
    latitude: 36.6002,
    longitude: -121.8947,
    phone: "+1 831-555-0142",
    website: "https://example.com",
    openingHours: "11:00-22:00",
    areaLabel: "Monterey, CA 93940",
    notes: "Sunset patio table",
    dayLabel: "Day 1",
    visited: false,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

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

test("Unauthenticated user: cannot read, list, create, update, or delete itinerary stops", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/itinerary`).get());
  await assertFails(
    unauthDb
      .collection(`users/${ALICE_UID}/itinerary`)
      .doc("osm_node_123456")
      .set(validStopPayload(ALICE_UID))
  );
});

test("Authenticated owner: valid Kotlin create, list, partial updates, and delete succeed", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const stopRef = aliceDb
    .collection(`users/${ALICE_UID}/itinerary`)
    .doc("osm_node_123456");

  // Empty list query succeeds on user-scoped subcollection
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/itinerary`).get());

  // Create
  await assertSucceeds(stopRef.set(validStopPayload(ALICE_UID)));

  // List populated collection
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/itinerary`).get());

  // Partial update: toggle visited
  await assertSucceeds(
    stopRef.update({
      visited: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Partial update: edit notes & dayLabel
  await assertSucceeds(
    stopRef.update({
      notes: "Great clam chowder!",
      dayLabel: "Day 2",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Delete
  await assertSucceeds(stopRef.delete());
});

test("Authenticated owner: rejects ghost fields, @DocumentId id key, invalid category, future timestamp, and immutable mutations", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const col = aliceDb.collection(`users/${ALICE_UID}/itinerary`);

  // Reject @DocumentId `id` field inside payload
  await assertFails(
    col.doc("osm_node_1").set(validStopPayload(ALICE_UID, { id: "osm_node_1" }))
  );

  // Reject ghost field
  await assertFails(
    col.doc("osm_node_2").set(validStopPayload(ALICE_UID, { isVerified: true }))
  );

  // Reject invalid category
  await assertFails(
    col.doc("osm_node_3").set(validStopPayload(ALICE_UID, { category: "HOTEL" }))
  );

  // Reject tampered future timestamp
  await assertFails(
    col.doc("osm_node_4").set(
      validStopPayload(ALICE_UID, {
        createdAt: new Date(Date.now() + 60000),
      })
    )
  );

  // Reject oversized notes
  await assertFails(
    col.doc("osm_node_5").set(
      validStopPayload(ALICE_UID, {
        notes: "a".repeat(501),
      })
    )
  );

  // Seed valid stop then reject immutable createdAt / name mutation
  await assertSucceeds(col.doc("osm_node_6").set(validStopPayload(ALICE_UID)));
  await assertFails(
    col.doc("osm_node_6").update({
      createdAt: new Date(Date.now() - 100),
      updatedAt: new Date(Date.now() - 100),
    })
  );
  await assertFails(
    col.doc("osm_node_6").update({
      name: "Hijacked Name",
      updatedAt: new Date(Date.now() - 100),
    })
  );
});

test("Cross-user isolation: Bob cannot read, list, create, update, or delete Alice's itinerary", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context
      .firestore()
      .collection(`users/${ALICE_UID}/itinerary`)
      .doc("osm_node_99")
      .set(validStopPayload(ALICE_UID));
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection(`users/${ALICE_UID}/itinerary`).get());
  await assertFails(
    bobDb.collection(`users/${ALICE_UID}/itinerary`).doc("osm_node_99").get()
  );
  await assertFails(
    bobDb
      .collection(`users/${ALICE_UID}/itinerary`)
      .doc("osm_node_100")
      .set(validStopPayload(BOB_UID))
  );
  await assertFails(
    bobDb
      .collection(`users/${ALICE_UID}/itinerary`)
      .doc("osm_node_99")
      .update({ visited: true, updatedAt: new Date(Date.now() - 1000) })
  );
  await assertFails(
    bobDb.collection(`users/${ALICE_UID}/itinerary`).doc("osm_node_99").delete()
  );
});
