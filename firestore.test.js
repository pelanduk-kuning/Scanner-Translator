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
    freeTokens: 10,
    dailyQuotaLimit: 5,
    lastQuotaResetDate: "2026-12-17",
    createdAt: pastTime,
    updatedAt: pastTime,
    ...overrides,
  };
}

function validTranslationPayload(uid, overrides = {}) {
  const pastTime = new Date(Date.now() - 1000);
  return {
    userId: uid,
    fileName: "Laporan_Tahunan_2026.pdf",
    sourceLanguage: "English",
    targetLanguage: "Indonesian",
    pageCount: 3,
    translatedPageRange: "Hal 1-3",
    translatedText: "Ringkasan eksekutif laporan tahunan PT Nusantara Tech.",
    preservedNouns: ["PT Nusantara Tech", "ISO-9001"],
    favorite: false,
    createdAt: pastTime,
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

    await assertSucceeds(
      aliceDb.doc("users/alice").set(validAccountPayload("alice"))
    );
    await assertSucceeds(aliceDb.doc("users/alice").get());
    await assertSucceeds(
      aliceDb.doc("users/alice").update({
        fullName: "Andi Pratama Updated",
        organization: "",
        preferredTargetLanguage: "English",
        registrationCompleted: true,
        updatedAt: new Date(Date.now() - 500),
      })
    );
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

    await assertFails(bobDb.doc("users/alice").get());
    await assertFails(
      bobDb.doc("users/alice").update({
        fullName: "Hijacked",
        updatedAt: new Date(Date.now() - 500),
      })
    );
    await assertFails(bobDb.doc("users/alice").delete());

    await assertFails(aliceDb.collection("users").get());
    await assertFails(bobDb.collection("users").get());
  });

  it("rejects shadow keys, invalid emails, oversized strings, and future timestamps on UserAccount", async () => {
    const aliceDb = testEnv
      .authenticatedContext("alice", { email: "alice@gmail.com" })
      .firestore();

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
    await assertFails(
      aliceDb
        .doc("users/alice")
        .set(validAccountPayload("alice", { email: "not-an-email" }))
    );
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

    const futureTime = new Date(Date.now() + 60_000);
    await assertFails(
      aliceDb
        .doc("users/alice")
        .set(validAccountPayload("alice", { updatedAt: futureTime }))
    );
  });

  it("rejects tampering with immutable fields (email, userId, createdAt) on UserAccount update", async () => {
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

  // ===========================================================================
  // Translation History Subcollection Tests
  // ===========================================================================

  it("allows an authenticated owner to create, list, get, and delete their own translation history", async () => {
    const aliceDb = testEnv
      .authenticatedContext("alice", { email: "alice@gmail.com" })
      .firestore();

    const ref = aliceDb.doc("users/alice/translations/rec_001");
    await assertSucceeds(ref.set(validTranslationPayload("alice")));
    await assertSucceeds(ref.get());
    await assertSucceeds(
      aliceDb
        .collection("users/alice/translations")
        .orderBy("createdAt", "desc")
        .limit(50)
        .get()
    );
    // Owner can toggle favorite
    await assertSucceeds(ref.update({ favorite: true }));
    await assertSucceeds(ref.update({ favorite: false }));
    // Tampering with non-favorite fields is denied
    await assertFails(ref.update({ fileName: "Tampered.pdf" }));
    await assertFails(ref.update({ favorite: "yes" }));
    // Owner can delete
    await assertSucceeds(ref.delete());
  });

  it("allows owner to update savedGlossary within bounds and denies cross-user favorite toggle", async () => {
    const aliceDb = testEnv
      .authenticatedContext("alice", { email: "alice@gmail.com" })
      .firestore();
    const bobDb = testEnv
      .authenticatedContext("bob", { email: "bob@gmail.com" })
      .firestore();

    await assertSucceeds(
      aliceDb.doc("users/alice").set(validAccountPayload("alice"))
    );
    await assertSucceeds(
      aliceDb.doc("users/alice").update({
        savedGlossary: "PT Nusantara Tech, ISO-9001, Quantum Core",
        updatedAt: new Date(Date.now() - 500),
      })
    );
    await assertFails(
      aliceDb.doc("users/alice").update({
        savedGlossary: "X".repeat(2001),
        updatedAt: new Date(Date.now() - 500),
      })
    );

    const recRef = aliceDb.doc("users/alice/translations/rec_fav");
    await assertSucceeds(recRef.set(validTranslationPayload("alice")));
    await assertFails(
      bobDb.doc("users/alice/translations/rec_fav").update({ favorite: true })
    );
  });

  it("denies unauthenticated and cross-user access to translation history", async () => {
    const unauthDb = testEnv.unauthenticatedContext().firestore();
    const aliceDb = testEnv
      .authenticatedContext("alice", { email: "alice@gmail.com" })
      .firestore();
    const bobDb = testEnv
      .authenticatedContext("bob", { email: "bob@gmail.com" })
      .firestore();

    await assertSucceeds(
      aliceDb
        .doc("users/alice/translations/rec_001")
        .set(validTranslationPayload("alice"))
    );

    // Unauthenticated denied
    await assertFails(unauthDb.doc("users/alice/translations/rec_001").get());
    await assertFails(unauthDb.collection("users/alice/translations").get());
    await assertFails(
      unauthDb
        .doc("users/alice/translations/rec_002")
        .set(validTranslationPayload("alice"))
    );

    // Cross-user denied
    await assertFails(bobDb.doc("users/alice/translations/rec_001").get());
    await assertFails(bobDb.collection("users/alice/translations").get());
    await assertFails(
      bobDb
        .doc("users/alice/translations/rec_002")
        .set(validTranslationPayload("bob"))
    );
    await assertFails(bobDb.doc("users/alice/translations/rec_001").delete());
  });

  it("validates translation history schema, bounds, shadow keys, and timestamps", async () => {
    const aliceDb = testEnv
      .authenticatedContext("alice", { email: "alice@gmail.com" })
      .firestore();

    // Missing optional preservedNouns is allowed
    const payloadWithoutNouns = validTranslationPayload("alice");
    delete payloadWithoutNouns.preservedNouns;
    await assertSucceeds(
      aliceDb.doc("users/alice/translations/rec_no_nouns").set(payloadWithoutNouns)
    );

    // Shadow key rejected
    await assertFails(
      aliceDb
        .doc("users/alice/translations/rec_shadow")
        .set(validTranslationPayload("alice", { extraField: "hack" }))
    );

    // Zero or excessive pageCount rejected
    await assertFails(
      aliceDb
        .doc("users/alice/translations/rec_bad_pages")
        .set(validTranslationPayload("alice", { pageCount: 0 }))
    );

    // Empty translatedText rejected
    await assertFails(
      aliceDb
        .doc("users/alice/translations/rec_empty_text")
        .set(validTranslationPayload("alice", { translatedText: "" }))
    );

    // Future createdAt rejected
    const futureTime = new Date(Date.now() + 60_000);
    await assertFails(
      aliceDb
        .doc("users/alice/translations/rec_future")
        .set(validTranslationPayload("alice", { createdAt: futureTime }))
    );
  });
});
