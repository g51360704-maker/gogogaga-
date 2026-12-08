const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";
const ADMIN_UID = "admin_999";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastDate(offsetMs = 5000) {
  return new Date(Date.now() - offsetMs);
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

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("videos").where("status", "==", "active").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    unauthDb.collection("videos").doc("vid_1").set({
      authorId: ALICE_UID,
      authorName: "Alice",
      videoUrl: "https://example.com/v.mp4",
      originalFormat: "mp4",
      transcodedFormat: "mp4",
      fileSizeBytes: 1024,
      durationMs: 5000,
      caption: "Hi",
      hashtags: ["test"],
      likesCount: 0,
      commentsCount: 0,
      savesCount: 0,
      status: "active",
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );
});

test("User registration prevents self-assigned admin role and isolates PII", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@example.com",
    email_verified: true,
  }).firestore();

  // Normal user cannot register as admin
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      email: "alice@example.com",
      displayName: "Alice",
      role: "admin",
      status: "active",
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );

  // Normal user registers as role: "user"
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      email: "alice@example.com",
      displayName: "Alice",
      bio: "Creator",
      role: "user",
      status: "active",
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );

  await assertSucceeds(
    aliceDb.collection("public_profiles").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      bio: "Creator",
      role: "user",
      status: "active",
      updatedAt: pastDate(),
    })
  );

  // Bob cannot read Alice's private PII doc or list users
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").get());

  // Bob CAN read Alice's public_profile
  await assertSucceeds(bobDb.collection("public_profiles").doc(ALICE_UID).get());

  // Alice cannot escalate her own role or unban herself
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      role: "admin",
      updatedAt: pastDate(1000),
    })
  );

  // Alice CAN update her own displayName and bio
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Alice Vlogs",
      bio: "Daily clips",
      updatedAt: pastDate(1000),
    })
  );
});

test("Bootstrapped admin email requires email_verified=true (spoof test)", async () => {
  const spoofedAdminDb = testEnv.authenticatedContext("spoof_uid", {
    email: "t23917293@gmail.com",
    email_verified: false,
  }).firestore();

  await assertFails(spoofedAdminDb.collection("users").get());

  const verifiedAdminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: "t23917293@gmail.com",
    email_verified: true,
  }).firestore();

  await assertSucceeds(verifiedAdminDb.collection("users").get());
});

test("Videos create, filtered query alignment, and atomic Likes/Saves/Comments batches", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  // Alice creates a video (no @DocumentId id key)
  await assertSucceeds(
    aliceDb.collection("videos").doc("vid_1").set({
      authorId: ALICE_UID,
      authorName: "Alice",
      videoUrl: "file:///data/user/0/app/files/videos/vid_1.mp4",
      originalFormat: "mov",
      transcodedFormat: "mp4",
      fileSizeBytes: 2048000,
      durationMs: 12000,
      caption: "Morning coffee",
      hashtags: ["#coffee", "#morning"],
      likesCount: 0,
      commentsCount: 0,
      savesCount: 0,
      status: "active",
      createdAt: pastDate(10000),
      updatedAt: pastDate(10000),
    })
  );

  // Filtered query succeeds, unfiltered fails for non-admin
  await assertSucceeds(
    bobDb.collection("videos").where("status", "==", "active").get()
  );
  await assertFails(bobDb.collection("videos").get());

  // Bob cannot tamper with likesCount directly without atomic like doc
  await assertFails(
    bobDb.collection("videos").doc("vid_1").update({
      likesCount: 99,
      updatedAt: pastDate(1000),
    })
  );

  // Bob likes vid_1 atomically in a batch
  const likeBatch = bobDb.batch();
  likeBatch.set(bobDb.collection("likes").doc(`${BOB_UID}_vid_1`), {
    userId: BOB_UID,
    videoId: "vid_1",
    createdAt: pastDate(1000),
  });
  likeBatch.update(bobDb.collection("videos").doc("vid_1"), {
    likesCount: 1,
    updatedAt: pastDate(1000),
  });
  await assertSucceeds(likeBatch.commit());

  // Bob saves vid_1 atomically in a batch
  const saveBatch = bobDb.batch();
  saveBatch.set(bobDb.collection("saves").doc(`${BOB_UID}_vid_1`), {
    userId: BOB_UID,
    videoId: "vid_1",
    createdAt: pastDate(1000),
  });
  saveBatch.update(bobDb.collection("videos").doc("vid_1"), {
    savesCount: 1,
    updatedAt: pastDate(1000),
  });
  await assertSucceeds(saveBatch.commit());

  // Bob posts a comment atomically in a batch
  const commentBatch = bobDb.batch();
  commentBatch.set(bobDb.collection("comments").doc("c_1"), {
    videoId: "vid_1",
    userId: BOB_UID,
    authorName: "Bob",
    text: "Great clip!",
    status: "active",
    createdAt: pastDate(1000),
  });
  commentBatch.update(bobDb.collection("videos").doc("vid_1"), {
    commentsCount: 1,
    updatedAt: pastDate(1000),
  });
  await assertSucceeds(commentBatch.commit());

  // Bob queries his own likes/saves and active comments
  await assertSucceeds(bobDb.collection("likes").where("userId", "==", BOB_UID).get());
  await assertSucceeds(bobDb.collection("saves").where("userId", "==", BOB_UID).get());
  await assertSucceeds(
    bobDb.collection("comments").where("status", "==", "active").where("videoId", "==", "vid_1").get()
  );
  // Unfiltered likes list fails
  await assertFails(bobDb.collection("likes").get());
});

test("Admin can ban users and delete videos; banned user is blocked from writing", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      email: "alice@example.com",
      displayName: "Alice",
      role: "user",
      status: "active",
      createdAt: pastDate(20000),
      updatedAt: pastDate(20000),
    });
    await db.collection("public_profiles").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      role: "user",
      status: "active",
      updatedAt: pastDate(20000),
    });
    await db.collection("videos").doc("vid_bad").set({
      authorId: ALICE_UID,
      authorName: "Alice",
      videoUrl: "https://example.com/bad.mp4",
      originalFormat: "mp4",
      transcodedFormat: "mp4",
      fileSizeBytes: 500,
      durationMs: 3000,
      caption: "Spam",
      hashtags: [],
      likesCount: 0,
      commentsCount: 0,
      savesCount: 0,
      status: "active",
      createdAt: pastDate(15000),
      updatedAt: pastDate(15000),
    });
  });

  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: "t23917293@gmail.com",
    email_verified: true,
  }).firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  // Regular user cannot ban Alice or delete vid_bad
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      status: "banned",
      updatedAt: pastDate(1000),
    })
  );
  await assertFails(bobDb.collection("videos").doc("vid_bad").delete());

  // Admin bans Alice and deletes vid_bad
  await assertSucceeds(
    adminDb.collection("users").doc(ALICE_UID).update({
      status: "banned",
      updatedAt: pastDate(1000),
    })
  );
  await assertSucceeds(
    adminDb.collection("public_profiles").doc(ALICE_UID).update({
      status: "banned",
      updatedAt: pastDate(1000),
    })
  );
  await assertSucceeds(adminDb.collection("videos").doc("vid_bad").delete());

  // Banned Alice cannot upload a new video
  await assertFails(
    aliceDb.collection("videos").doc("vid_2").set({
      authorId: ALICE_UID,
      authorName: "Alice",
      videoUrl: "https://example.com/2.mp4",
      originalFormat: "mp4",
      transcodedFormat: "mp4",
      fileSizeBytes: 500,
      durationMs: 3000,
      caption: "Blocked",
      hashtags: [],
      likesCount: 0,
      commentsCount: 0,
      savesCount: 0,
      status: "active",
      createdAt: pastDate(1000),
      updatedAt: pastDate(1000),
    })
  );
});
