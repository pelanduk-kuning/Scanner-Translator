const { describe, it, before, after, beforeEach } = require("node:test");
const { readFileSync } = require("node:fs");
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails,
} = require("@firebase/rules-unit-testing");

let testEnv;

function validAccountPayload(uid, overrides = {}) {
  const pastTime = new Date(Date.now() - 1000);
  return {
    userId: uid,
    email: `${uid}@gmail.com`,
    fullName: "Andi Pratama",
    organization: "PT Nusantara Digital",
    preferredTargetLanguage: "Indonesian",
    registrationCompleted: true,
    photoUrl: "https://lh3.googleusercontent.com/a/example",
    createdAt: pastTime,
    updatedAt: pastTime,
    ...overrides,
  };
}

describe("Scanner Translator Firestore Security Rules", () => {
  before(async () => {
    testEnv = await initializeTestEnvironment({
      projectId: "gen-lang-client-0155261673",
      firestore: {
        rules: readFileSync("firestore.rules", "utf8"),
        host: "127.0.0.1",
        port: 8085,
      },
    });
  });

  after(async () => {
    await testEnv.cleanup();
  });

  beforeEach(async () => {
    await testEnv.clearFirestore();
  });

  it("denies unauthenticated users from reading or writing /users", async () => {
    const unauthDb = testEnv.unauthenticatedContext().firestore();
    await assertFails(unauthDb.doc("users/alice").get());
    await assertFails(unauthDb.collection("users").get());
    await assertFails(
      unauthDb.doc("users/alice").set(validAccountPayload("alice"))
    );
  });

  it("allows an authenticated owner to create, read, update, and delete their own UserAccount", async () => {
    const aliceDb = testEnv
      .authenticatedContext("alice", { email: "alice@gmail.com" })
      .firestore();

    // Create with full fields
    await assertSucceeds(
      aliceDb.doc("users/alice").set(validAccountPayload("alice"))
    );

    // Read own document
    await assertSucceeds(aliceDb.doc("users/alice").get());

    // Partial update of mutable fields only
    await assertSucceeds(
      aliceDb.doc("users/alice").update({
        fullName: "Andi Pratama Updated",
        organization: "",
        preferredTargetLanguage: "English",
        registrationCompleted: true,
        updatedAt: new Date(Date.now() - 500),
      })
    );

    // Delete own document
    await assertSucceeds(aliceDb.doc("users/alice").delete());
  });

  it("allows creating UserAccount when optional fields (organization, photoUrl) are omitted", async () => {
    const aliceDb = testEnv
      .authenticatedContext("alice", { email: "alice@gmail.com" })
      .firestore();
    const pastTime = new Date(Date.now() - 1000);

    await assertSucceeds(
      aliceDb.doc("users/alice").set({
        userId: "alice",
        email: "alice@gmail.com",
        fullName: "Alice Wijaya",
        preferredTargetLanguage: "Indonesian",
        registrationCompleted: true,
        createdAt: pastTime,
        updatedAt: pastTime,
      })
    );
  });

  it("denies cross-user access and collection listing of /users (PII protection)", async () => {
    const aliceDb = testEnv
      .authenticatedContext("alice", { email: "alice@gmail.com" })
      .firestore();
    const bobDb = testEnv
      .authenticatedContext("bob", { email: "bob@gmail.com" })
      .firestore();

    await assertSucceeds(
      aliceDb.doc("users/alice").set(validAccountPayload("alice"))
    );

    // Bob cannot read, update, create, or delete Alice's account
    await assertFails(bobDb.doc("users/alice").get());
    await assertFails(
      bobDb.doc("users/alice").update({
        fullName: "Hijacked",
        updatedAt: new Date(Date.now() - 500),
      })
    );
    await assertFails(bobDb.doc("users/alice").delete());

    // Neither Alice nor Bob can list the /users collection
    await assertFails(aliceDb.collection("users").get());
    await assertFails(bobDb.collection("users").get());
  });

  it("rejects shadow keys, invalid emails, oversized strings, and future timestamps", async () => {
    const aliceDb = testEnv
      .authenticatedContext("alice", { email: "alice@gmail.com" })
      .firestore();

    // Shadow key injection (e.g., role or id field)
    await assertFails(
      aliceDb
        .doc("users/alice")
        .set(validAccountPayload("alice", { role: "admin" }))
    );
    await assertFails(
      aliceDb
        .doc("users/alice")
        .set(validAccountPayload("alice", { id: "alice" }))
    );

    // Invalid email format
    await assertFails(
      aliceDb
        .doc("users/alice")
        .set(validAccountPayload("alice", { email: "not-an-email" }))
    );

    // Short / oversized fullName
    await assertFails(
      aliceDb
        .doc("users/alice")
        .set(validAccountPayload("alice", { fullName: "A" }))
    );
    await assertFails(
      aliceDb
        .doc("users/alice")
        .set(validAccountPayload("alice", { fullName: "A".repeat(101) }))
    );

    // Future timestamp rejection
    const futureTime = new Date(Date.now() + 60_000);
    await assertFails(
      aliceDb
        .doc("users/alice")
        .set(validAccountPayload("alice", { updatedAt: futureTime }))
    );
  });

  it("rejects tampering with immutable fields (email, userId, createdAt) on update", async () => {
    const aliceDb = testEnv
      .authenticatedContext("alice", { email: "alice@gmail.com" })
      .firestore();

    await assertSucceeds(
      aliceDb.doc("users/alice").set(validAccountPayload("alice"))
    );

    await assertFails(
      aliceDb.doc("users/alice").update({
        email: "other@gmail.com",
        updatedAt: new Date(Date.now() - 500),
      })
    );

    await assertFails(
      aliceDb.doc("users/alice").update({
        userId: "bob",
        updatedAt: new Date(Date.now() - 500),
      })
    );

    await assertFails(
      aliceDb.doc("users/alice").update({
        createdAt: new Date(Date.now() - 5000),
        updatedAt: new Date(Date.now() - 500),
      })
    );
  });
});
