const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const DATABASE_ID = "ai-studio-android-familygu-9a817db3-48fe-4fb1-8343-1247c5e853dc";

const SUPER_UID = "super_admin_001";
const SUPER_EMAIL = "maruf60463000@gmail.com";
const ADMIN_UID = "admin_002";
const ALICE_UID = "alice_user_003";
const BOB_UID = "bob_user_004";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastDate(offsetMs = 5000) {
  return new Date(Date.now() - offsetMs);
}

function getDb(context) {
  return context.firestore();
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

// 1. Unauthenticated denial
test("Unauthenticated users are denied across all collections", async () => {
  const unauthDb = getDb(testEnv.unauthenticatedContext());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("devices").get());
  await assertFails(unauthDb.collection("pairingRequests").doc("PAIR_123456").get());
  await assertFails(unauthDb.collection("auditLogs").get());
  await assertFails(unauthDb.collection("appSettings").doc("global").get());
});

// 2. User profiles, PII isolation, anti-self-escalation, and shadow update test
test("User profiles: owner create/update works; cross-user PII read & role escalation fail", async () => {
  const aliceDb = getDb(testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true }));
  const bobDb = getDb(testEnv.authenticatedContext(BOB_UID, { email: "bob@example.com", email_verified: true }));
  const now = pastDate(10000);

  // Valid create mirroring Kotlin UserProfile
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "Alice Guardian",
      email: "alice@example.com",
      themeMode: "dark",
      dashboardAtmosphere: "cobalt",
      languageCode: "en",
      notificationsEnabled: true,
      assignedAdminUids: [],
      accountActive: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Valid partial update
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Alice M.",
      themeMode: "light",
      phoneNumber: "+15551234567",
      updatedAt: pastDate(1000),
    })
  );

  // Shadow update test: injecting unexpected ghost field fails
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: pastDate(500),
    })
  );

  // User cannot mutate assignedAdminUids or createdAt
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      assignedAdminUids: [ADMIN_UID],
      updatedAt: pastDate(500),
    })
  );

  // Cross-user PII read denied
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").get());
});

// 3. Super Admin email spoofing defense & RBAC management
test("Admin roles: unverified email spoof fails; verified bootstrapped Super Admin succeeds", async () => {
  const spoofDb = getDb(testEnv.authenticatedContext("spoof_999", { email: SUPER_EMAIL, email_verified: false }));
  const superDb = getDb(testEnv.authenticatedContext(SUPER_UID, { email: SUPER_EMAIL, email_verified: true }));
  const aliceDb = getDb(testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true }));
  const now = pastDate(5000);

  const adminPayload = {
    uid: ADMIN_UID,
    email: "admin@familyguard.app",
    displayName: "Ops Admin",
    role: "admin",
    active: true,
    permissions: ["view_devices", "send_commands", "manage_limits"],
    assignedUserUids: [ALICE_UID],
    createdAt: now,
    updatedAt: now,
  };

  // Spoofed unverified email MUST fail
  await assertFails(spoofDb.collection("adminRoles").doc(ADMIN_UID).set(adminPayload));

  // Normal user cannot self-create admin role
  await assertFails(aliceDb.collection("adminRoles").doc(ALICE_UID).set({ ...adminPayload, uid: ALICE_UID }));

  // Verified Super Admin succeeds
  await assertSucceeds(superDb.collection("adminRoles").doc(ADMIN_UID).set(adminPayload));
  await assertSucceeds(superDb.collection("adminRoles").get());

  // Super Admin can manage global settings
  await assertSucceeds(
    superDb.collection("appSettings").doc("global").set({
      pairingTtlMinutes: 10,
      defaultQualityMode: "adaptive_60fps",
      stunServerUrl: "stun:stun.l.google.com:19302",
      turnServerUrl: "",
      requireExplicitApproval: true,
      updatedAt: now,
    })
  );
  // Normal user can read global settings but never overwrite them
  await assertSucceeds(aliceDb.collection("appSettings").doc("global").get());
  await assertFails(
    aliceDb.collection("appSettings").doc("global").update({
      pairingTtlMinutes: 60,
      updatedAt: pastDate(500),
    })
  );
});

// 4. Devices, UsageSnapshots, Policies, and Client Query Alignment
test("Devices, usage snapshots, and policies enforce ownership, assignedAdminUids, and query alignment", async () => {
  const aliceDb = getDb(testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true }));
  const adminDb = getDb(testEnv.authenticatedContext(ADMIN_UID, { email: "admin@familyguard.app", email_verified: true }));
  const bobDb = getDb(testEnv.authenticatedContext(BOB_UID, { email: "bob@example.com", email_verified: true }));
  const superDb = getDb(testEnv.authenticatedContext(SUPER_UID, { email: SUPER_EMAIL, email_verified: true }));
  const now = pastDate(8000);

  // Alice registers her Android device
  await assertSucceeds(
    aliceDb.collection("devices").doc("dev_pixel_01").set({
      deviceId: "dev_pixel_01",
      ownerUid: ALICE_UID,
      ownerName: "Alice",
      assignedAdminUids: [ADMIN_UID],
      deviceName: "Alice Pixel 9",
      model: "Pixel 9",
      androidVersion: "15",
      appVersion: "1.0",
      pairingStatus: "paired",
      online: true,
      batteryPercent: 86,
      charging: false,
      networkType: "Wi-Fi",
      syncHealth: "healthy",
      foregroundSyncEnabled: true,
      usageAccessGranted: true,
      dailyScreenTimeMinutes: 112,
      lastActiveAt: now,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Filtered queries matching Kotlin repositories succeed
  await assertSucceeds(aliceDb.collection("devices").where("ownerUid", "==", ALICE_UID).get());
  await assertSucceeds(adminDb.collection("devices").where("assignedAdminUids", "array-contains", ADMIN_UID).get());
  await assertSucceeds(superDb.collection("devices").get());

  // Unfiltered query by non-super-admin fails
  await assertFails(aliceDb.collection("devices").get());
  await assertFails(bobDb.collection("devices").doc("dev_pixel_01").get());

  // Future timestamp rejected
  await assertFails(
    aliceDb.collection("devices").doc("dev_pixel_01").update({
      batteryPercent: 80,
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Usage snapshot subcollection
  await assertSucceeds(
    aliceDb.collection("devices").doc("dev_pixel_01").collection("usageSnapshots").doc("2026-12-14").set({
      dayKey: "2026-12-14",
      deviceId: "dev_pixel_01",
      ownerUid: ALICE_UID,
      assignedAdminUids: [ADMIN_UID],
      totalMinutes: 112,
      appEntries: ["com.youtube|YouTube|48", "com.chrome|Chrome|34"],
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    adminDb.collection("devices").doc("dev_pixel_01").collection("usageSnapshots")
      .where("assignedAdminUids", "array-contains", ADMIN_UID).get()
  );

  // Assigned admin can create a time-limit policy on assigned device; Bob cannot
  const policyPayload = {
    deviceId: "dev_pixel_01",
    ownerUid: ALICE_UID,
    assignedAdminUids: [ADMIN_UID],
    packageName: "com.google.android.youtube",
    appName: "YouTube",
    dailyLimitMinutes: 60,
    allowedStartHour: 8,
    allowedEndHour: 20,
    warningThresholdPercent: 85,
    enabled: true,
    createdAt: now,
    updatedAt: now,
  };
  await assertSucceeds(
    adminDb.collection("devices").doc("dev_pixel_01").collection("policies").doc("pol_yt").set(policyPayload)
  );
  await assertFails(
    bobDb.collection("devices").doc("dev_pixel_01").collection("policies").doc("pol_bad").set(policyPayload)
  );
});

// 5. Pairing Requests (QR/Manual) & Terminal State Locking
test("Pairing requests enforce explicit owner approval and terminal state locking", async () => {
  const adminDb = getDb(testEnv.authenticatedContext(ADMIN_UID, { email: "admin@familyguard.app", email_verified: true }));
  const aliceDb = getDb(testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true }));
  const bobDb = getDb(testEnv.authenticatedContext(BOB_UID, { email: "bob@example.com", email_verified: true }));
  const now = pastDate(6000);

  await assertSucceeds(
    adminDb.collection("pairingRequests").doc("PAIR_7K9M2X").set({
      code: "7K9M2X",
      requesterUid: ADMIN_UID,
      requesterName: "Ops Admin",
      requesterRole: "admin",
      targetDeviceId: "",
      targetDeviceName: "",
      targetOwnerUid: "",
      method: "qr",
      status: "pending",
      expiresAtMillis: Date.now() + 600000,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Alice knows the exact QR token ID -> single-doc get allowed to inspect request
  await assertSucceeds(aliceDb.collection("pairingRequests").doc("PAIR_7K9M2X").get());

  // Alice explicitly approves pairing with her device
  await assertSucceeds(
    aliceDb.collection("pairingRequests").doc("PAIR_7K9M2X").update({
      targetOwnerUid: ALICE_UID,
      targetDeviceId: "dev_pixel_01",
      targetDeviceName: "Alice Pixel 9",
      status: "approved",
      updatedAt: pastDate(1000),
    })
  );

  // Terminal state lock: Bob or Alice cannot replay or overwrite an already-approved pairing request
  await assertFails(
    bobDb.collection("pairingRequests").doc("PAIR_7K9M2X").update({
      targetOwnerUid: BOB_UID,
      targetDeviceId: "dev_bob_99",
      targetDeviceName: "Bob Phone",
      status: "approved",
      updatedAt: pastDate(500),
    })
  );
});

// 6. Consent-First Live Screen / Camera / Mic Sessions (Requester CANNOT self-approve!)
test("Live sessions: requester cannot self-approve; owner approves and stops session", async () => {
  const aliceDb = getDb(testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true }));
  const adminDb = getDb(testEnv.authenticatedContext(ADMIN_UID, { email: "admin@familyguard.app", email_verified: true }));
  const now = pastDate(8000);

  // Seed device owned by Alice with Admin assigned
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("devices").doc("dev_pixel_01").set({
      deviceId: "dev_pixel_01",
      ownerUid: ALICE_UID,
      ownerName: "Alice",
      assignedAdminUids: [ADMIN_UID],
      deviceName: "Alice Pixel 9",
      model: "Pixel 9",
      androidVersion: "15",
      appVersion: "1.0",
      pairingStatus: "paired",
      online: true,
      batteryPercent: 80,
      charging: false,
      networkType: "Wi-Fi",
      syncHealth: "healthy",
      foregroundSyncEnabled: true,
      usageAccessGranted: true,
      dailyScreenTimeMinutes: 60,
      lastActiveAt: now,
      createdAt: now,
      updatedAt: now,
    });
  });

  // Admin requests a screen-sharing session
  await assertSucceeds(
    adminDb.collection("liveSessions").doc("sess_001").set({
      deviceId: "dev_pixel_01",
      deviceName: "Alice Pixel 9",
      ownerUid: ALICE_UID,
      requesterUid: ADMIN_UID,
      requesterName: "Ops Admin",
      sessionType: "screen",
      qualityMode: "low_5fps",
      targetFps: 5,
      status: "requested",
      sdpOffer: "v=0\r\no=- 12345 2 IN IP4 127.0.0.1",
      sdpAnswer: "",
      iceCandidates: [],
      stunServerUrl: "stun:stun.l.google.com:19302",
      turnServerUrl: "",
      createdAt: now,
      updatedAt: now,
    })
  );

  // SECURITY CRITICAL: Admin MUST NOT be able to self-approve or force status = active!
  await assertFails(
    adminDb.collection("liveSessions").doc("sess_001").update({
      status: "active",
      updatedAt: pastDate(1000),
    })
  );

  // Device owner (Alice) approves and activates with SDP answer
  await assertSucceeds(
    aliceDb.collection("liveSessions").doc("sess_001").update({
      status: "active",
      qualityMode: "adaptive_60fps",
      targetFps: 60,
      sdpAnswer: "v=0\r\no=- 67890 2 IN IP4 127.0.0.1",
      iceCandidates: ["candidate:1 1 UDP 2122252543 192.168.1.5 54321 typ host"],
      updatedAt: pastDate(800),
    })
  );

  // Owner stops session -> terminal locked
  await assertSucceeds(
    aliceDb.collection("liveSessions").doc("sess_001").update({
      status: "ended",
      updatedAt: pastDate(400),
    })
  );
  await assertFails(
    aliceDb.collection("liveSessions").doc("sess_001").update({
      status: "active",
      updatedAt: pastDate(200),
    })
  );
});

// 7. Immutable Audit Logs & Notifications
test("Audit logs are strictly append-only; notifications enforce recipient ownership", async () => {
  const aliceDb = getDb(testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true }));
  const superDb = getDb(testEnv.authenticatedContext(SUPER_UID, { email: SUPER_EMAIL, email_verified: true }));
  const now = pastDate(5000);

  await assertSucceeds(
    aliceDb.collection("auditLogs").doc("log_001").set({
      actorUid: ALICE_UID,
      actorEmail: "alice@example.com",
      action: "PAIRING_APPROVED",
      targetType: "device",
      targetId: "dev_pixel_01",
      summary: "Approved device pairing via QR code",
      createdAt: now,
    })
  );

  // Nobody — not even Super Admin — can tamper with or delete an audit log
  await assertFails(aliceDb.collection("auditLogs").doc("log_001").update({ summary: "Tampered" }));
  await assertFails(superDb.collection("auditLogs").doc("log_001").delete());
  await assertSucceeds(superDb.collection("auditLogs").get());

  // Notifications
  await assertSucceeds(
    superDb.collection("notifications").doc("notif_001").set({
      recipientUid: ALICE_UID,
      senderUid: SUPER_UID,
      title: "Screen Time Warning",
      body: "YouTube reached 85% of the daily limit.",
      category: "time_limit",
      read: false,
      createdAt: now,
    })
  );
  await assertSucceeds(aliceDb.collection("notifications").doc("notif_001").update({ read: true }));
});

// 8. Auto-Connect Admin Binding & Live Screen Control (Frames + Interactive Controls + Screen Pause)
test("Auto-connect links new accounts to configured admins; live screen frames and remote controls enforce consent", async () => {
  const superDb = getDb(testEnv.authenticatedContext(SUPER_UID, { email: SUPER_EMAIL, email_verified: true }));
  const adminDb = getDb(testEnv.authenticatedContext(ADMIN_UID, { email: "admin@familyguard.app", email_verified: true }));
  const aliceDb = getDb(testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true }));
  const bobDb = getDb(testEnv.authenticatedContext(BOB_UID, { email: "bob@example.com", email_verified: true }));
  const now = pastDate(8000);

  // Super Admin enables auto-connect for Super Admin & Ops Admin
  await assertSucceeds(
    superDb.collection("appSettings").doc("global").set({
      pairingTtlMinutes: 10,
      defaultQualityMode: "adaptive_60fps",
      stunServerUrl: "stun:stun.l.google.com:19302",
      turnServerUrl: "",
      requireExplicitApproval: true,
      autoConnectAllDevices: true,
      autoConnectAdminUids: [SUPER_UID, ADMIN_UID],
      updatedAt: now,
    })
  );

  // Alice creates her profile auto-linked to configured admins (succeeds); linking random Bob fails
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "Alice",
      email: "alice@example.com",
      themeMode: "system",
      dashboardAtmosphere: "cobalt",
      languageCode: "en",
      notificationsEnabled: true,
      assignedAdminUids: [BOB_UID],
      accountActive: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "Alice",
      email: "alice@example.com",
      themeMode: "system",
      dashboardAtmosphere: "cobalt",
      languageCode: "en",
      notificationsEnabled: true,
      assignedAdminUids: [SUPER_UID, ADMIN_UID],
      accountActive: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Alice's device auto-connects with assignedAdminUids
  await assertSucceeds(
    aliceDb.collection("devices").doc("dev_auto_01").set({
      deviceId: "dev_auto_01",
      ownerUid: ALICE_UID,
      ownerName: "Alice",
      assignedAdminUids: [SUPER_UID, ADMIN_UID],
      deviceName: "Alice Auto Phone",
      model: "Pixel 9",
      androidVersion: "15",
      appVersion: "1.0",
      pairingStatus: "paired",
      online: true,
      batteryPercent: 92,
      charging: false,
      networkType: "Wi-Fi",
      syncHealth: "healthy",
      foregroundSyncEnabled: true,
      usageAccessGranted: true,
      dailyScreenTimeMinutes: 30,
      screenLocked: false,
      screenLockMessage: "",
      lastActiveAt: now,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Assigned Admin can pause/resume Alice's device screen; unauthorized Bob cannot
  await assertSucceeds(
    adminDb.collection("devices").doc("dev_auto_01").update({
      screenLocked: true,
      screenLockMessage: "Study time pause",
      updatedAt: pastDate(3000),
    })
  );
  await assertFails(
    bobDb.collection("devices").doc("dev_auto_01").update({
      screenLocked: false,
      updatedAt: pastDate(2000),
    })
  );

  // Live screen session requested -> approved -> frame pushed -> control tap sent & executed
  await assertSucceeds(
    adminDb.collection("liveSessions").doc("sess_ctrl_01").set({
      deviceId: "dev_auto_01",
      deviceName: "Alice Auto Phone",
      ownerUid: ALICE_UID,
      requesterUid: ADMIN_UID,
      requesterName: "Ops Admin",
      sessionType: "screen",
      qualityMode: "adaptive_60fps",
      targetFps: 60,
      status: "requested",
      sdpOffer: "v=0",
      sdpAnswer: "",
      iceCandidates: [],
      stunServerUrl: "stun:stun.l.google.com:19302",
      turnServerUrl: "",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Frame push BEFORE approval MUST fail
  await assertFails(
    aliceDb.collection("liveSessions").doc("sess_ctrl_01").collection("frames").doc("latest").set({
      sessionId: "sess_ctrl_01",
      ownerUid: ALICE_UID,
      requesterUid: ADMIN_UID,
      frameBase64: "AAAA",
      width: 360,
      height: 640,
      frameSeq: 1,
      fps: 5,
      updatedAt: pastDate(2000),
    })
  );

  // Alice approves session
  await assertSucceeds(
    aliceDb.collection("liveSessions").doc("sess_ctrl_01").update({
      status: "active",
      sdpAnswer: "v=0",
      updatedAt: pastDate(1500),
    })
  );

  // CRITICAL: Reading frames/latest BEFORE frame #1 exists MUST succeed for Admin & Owner (and fail for unauthorized Bob)
  await assertSucceeds(
    adminDb.collection("liveSessions").doc("sess_ctrl_01").collection("frames").doc("latest").get()
  );
  await assertSucceeds(
    aliceDb.collection("liveSessions").doc("sess_ctrl_01").collection("frames").doc("latest").get()
  );
  await assertFails(
    bobDb.collection("liveSessions").doc("sess_ctrl_01").collection("frames").doc("latest").get()
  );

  // Alice pushes live screen frame; Admin reads it; Admin cannot forge frames
  await assertSucceeds(
    aliceDb.collection("liveSessions").doc("sess_ctrl_01").collection("frames").doc("latest").set({
      sessionId: "sess_ctrl_01",
      ownerUid: ALICE_UID,
      requesterUid: ADMIN_UID,
      frameBase64: "AAAA",
      width: 360,
      height: 640,
      frameSeq: 1,
      fps: 5,
      updatedAt: pastDate(1000),
    })
  );
  await assertSucceeds(
    adminDb.collection("liveSessions").doc("sess_ctrl_01").collection("frames").doc("latest").get()
  );
  await assertFails(
    adminDb.collection("liveSessions").doc("sess_ctrl_01").collection("frames").doc("latest").set({
      sessionId: "sess_ctrl_01",
      ownerUid: ALICE_UID,
      requesterUid: ADMIN_UID,
      frameBase64: "FORGED",
      width: 360,
      height: 640,
      frameSeq: 2,
      fps: 5,
      updatedAt: pastDate(900),
    })
  );

  // Admin sends interactive tap pointer control; Alice marks it executed
  await assertSucceeds(
    adminDb.collection("liveSessions").doc("sess_ctrl_01").collection("controls").doc("ctrl_1").set({
      sessionId: "sess_ctrl_01",
      deviceId: "dev_auto_01",
      ownerUid: ALICE_UID,
      senderUid: ADMIN_UID,
      senderName: "Ops Admin",
      actionType: "tap_pointer",
      normX: 0.45,
      normY: 0.62,
      label: "Tap Settings here",
      status: "sent",
      createdAt: pastDate(800),
      updatedAt: pastDate(800),
    })
  );
  await assertSucceeds(
    aliceDb.collection("liveSessions").doc("sess_ctrl_01").collection("controls").doc("ctrl_1").update({
      status: "executed",
      updatedAt: pastDate(500),
    })
  );
});

// 9. GPS Location Telemetry, refresh_location Command & Global Control Toggles
test("GPS location bounds, refresh_location command, and GlobalSettings control toggles enforce schema rules", async () => {
  const superDb = getDb(testEnv.authenticatedContext(SUPER_UID, { email: SUPER_EMAIL, email_verified: true }));
  const aliceDb = getDb(testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true }));
  const now = pastDate(5000);

  await assertSucceeds(
    superDb.collection("appSettings").doc("global").set({
      pairingTtlMinutes: 10,
      defaultQualityMode: "low_5fps",
      stunServerUrl: "stun:stun.l.google.com:19302",
      turnServerUrl: "",
      requireExplicitApproval: true,
      autoConnectAllDevices: true,
      autoConnectAdminUids: [SUPER_UID],
      screenControlEnabled: true,
      cameraAccessEnabled: true,
      micAccessEnabled: true,
      autoLogoutMinutes: 30,
      updatedAt: now,
    })
  );

  // Valid GPS location update by device owner succeeds
  await assertSucceeds(
    aliceDb.collection("devices").doc("dev_gps_01").set({
      deviceId: "dev_gps_01",
      ownerUid: ALICE_UID,
      ownerName: "Alice",
      assignedAdminUids: [SUPER_UID],
      deviceName: "Alice Phone",
      model: "Galaxy A15",
      androidVersion: "Android 14",
      appVersion: "1.0",
      pairingStatus: "paired",
      online: true,
      batteryPercent: 87,
      charging: false,
      networkType: "Wi-Fi",
      syncHealth: "healthy",
      foregroundSyncEnabled: true,
      usageAccessGranted: true,
      dailyScreenTimeMinutes: 72,
      latitude: 23.8103,
      longitude: 90.4125,
      locationLabel: "Dhaka, Bangladesh",
      locationUpdatedAtMillis: Date.now() - 1000,
      lastActiveAt: now,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Out-of-bounds latitude rejected
  await assertFails(
    aliceDb.collection("devices").doc("dev_gps_01").update({
      latitude: 120.5,
      updatedAt: pastDate(1000),
    })
  );

  // Super Admin sends refresh_location command
  await assertSucceeds(
    superDb.collection("deviceCommands").doc("cmd_gps_01").set({
      deviceId: "dev_gps_01",
      deviceName: "Alice Phone",
      ownerUid: ALICE_UID,
      issuedByUid: SUPER_UID,
      issuedByName: "Super Admin",
      commandType: "refresh_location",
      payload: "Refresh foreground GPS coordinates",
      status: "pending",
      resultMessage: "Pending",
      createdAt: pastDate(1500),
      updatedAt: pastDate(1500),
    })
  );
});

// 10. Active Admin 1-Click Connect Across All Devices vs Inactive Admin / Regular User Denial
test("Active Admin can list and 1-click connect to any device; inactive admin and non-admin remain denied", async () => {
  const INACTIVE_ADMIN_UID = "admin_disabled_005";
  const superDb = getDb(testEnv.authenticatedContext(SUPER_UID, { email: SUPER_EMAIL, email_verified: true }));
  const adminDb = getDb(testEnv.authenticatedContext(ADMIN_UID, { email: "admin@familyguard.app", email_verified: true }));
  const inactiveAdminDb = getDb(testEnv.authenticatedContext(INACTIVE_ADMIN_UID, { email: "oldadmin@familyguard.app", email_verified: true }));
  const aliceDb = getDb(testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true }));
  const bobDb = getDb(testEnv.authenticatedContext(BOB_UID, { email: "bob@example.com", email_verified: true }));
  const now = pastDate(8000);

  // Super Admin creates one active admin and one disabled admin
  await assertSucceeds(
    superDb.collection("adminRoles").doc(ADMIN_UID).set({
      uid: ADMIN_UID,
      email: "admin@familyguard.app",
      displayName: "Active Admin",
      role: "admin",
      active: true,
      permissions: ["view_devices", "send_commands", "manage_limits"],
      assignedUserUids: [],
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    superDb.collection("adminRoles").doc(INACTIVE_ADMIN_UID).set({
      uid: INACTIVE_ADMIN_UID,
      email: "oldadmin@familyguard.app",
      displayName: "Disabled Admin",
      role: "admin",
      active: false,
      permissions: ["view_devices"],
      assignedUserUids: [],
      createdAt: now,
      updatedAt: now,
    })
  );

  // Alice signs in with NO assignedAdminUids yet
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "Alice Unassigned",
      email: "alice@example.com",
      themeMode: "dark",
      dashboardAtmosphere: "cobalt",
      languageCode: "en",
      notificationsEnabled: true,
      assignedAdminUids: [],
      accountActive: true,
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    aliceDb.collection("devices").doc("dev_unassigned_01").set({
      deviceId: "dev_unassigned_01",
      ownerUid: ALICE_UID,
      ownerName: "Alice Unassigned",
      assignedAdminUids: [],
      deviceName: "Alice New Phone",
      model: "Pixel 9",
      androidVersion: "15",
      appVersion: "1.0",
      pairingStatus: "pending",
      online: true,
      batteryPercent: 95,
      charging: false,
      networkType: "Wi-Fi",
      syncHealth: "healthy",
      foregroundSyncEnabled: true,
      usageAccessGranted: true,
      dailyScreenTimeMinutes: 15,
      lastActiveAt: now,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Active Admin can list ALL users and ALL devices immediately (even unassigned ones!)
  await assertSucceeds(adminDb.collection("users").get());
  await assertSucceeds(adminDb.collection("devices").get());

  // Inactive Admin and regular user Bob are strictly DENIED
  await assertFails(inactiveAdminDb.collection("users").get());
  await assertFails(inactiveAdminDb.collection("devices").get());
  await assertFails(bobDb.collection("devices").get());

  // Active Admin 1-click links & pairs the device
  await assertSucceeds(
    adminDb.collection("devices").doc("dev_unassigned_01").update({
      assignedAdminUids: [ADMIN_UID],
      pairingStatus: "paired",
      updatedAt: pastDate(3000),
    })
  );

  // Active Admin requests Live Screen session in 1 click (and still CANNOT self-approve!)
  await assertSucceeds(
    adminDb.collection("liveSessions").doc("sess_admin_1click").set({
      deviceId: "dev_unassigned_01",
      deviceName: "Alice New Phone",
      ownerUid: ALICE_UID,
      requesterUid: ADMIN_UID,
      requesterName: "Active Admin",
      sessionType: "screen",
      qualityMode: "low_5fps",
      targetFps: 5,
      status: "requested",
      sdpOffer: "v=0",
      sdpAnswer: "",
      iceCandidates: [],
      stunServerUrl: "stun:stun.l.google.com:19302",
      turnServerUrl: "",
      createdAt: pastDate(2500),
      updatedAt: pastDate(2500),
    })
  );
  await assertFails(
    adminDb.collection("liveSessions").doc("sess_admin_1click").update({
      status: "active",
      updatedAt: pastDate(2000),
    })
  );

  // Alice's phone activates session & pushes frame -> Active Admin reads frame & sends touch control
  await assertSucceeds(
    aliceDb.collection("liveSessions").doc("sess_admin_1click").update({
      status: "active",
      sdpAnswer: "v=0",
      updatedAt: pastDate(1800),
    })
  );
  await assertSucceeds(
    aliceDb.collection("liveSessions").doc("sess_admin_1click").collection("frames").doc("latest").set({
      sessionId: "sess_admin_1click",
      ownerUid: ALICE_UID,
      requesterUid: ADMIN_UID,
      frameBase64: "AAAA",
      width: 360,
      height: 640,
      frameSeq: 1,
      fps: 5,
      updatedAt: pastDate(1200),
    })
  );
  await assertSucceeds(
    adminDb.collection("liveSessions").doc("sess_admin_1click").collection("frames").doc("latest").get()
  );
  await assertSucceeds(
    adminDb.collection("liveSessions").doc("sess_admin_1click").collection("controls").doc("ctl_1click").set({
      sessionId: "sess_admin_1click",
      deviceId: "dev_unassigned_01",
      ownerUid: ALICE_UID,
      senderUid: ADMIN_UID,
      senderName: "Active Admin",
      actionType: "tap_pointer",
      normX: 0.5,
      normY: 0.5,
      label: "1-click remote tap",
      status: "sent",
      createdAt: pastDate(900),
      updatedAt: pastDate(900),
    })
  );

  // Active Admin still CANNOT escalate privileges or edit global appSettings
  await assertFails(
    adminDb.collection("adminRoles").doc(ADMIN_UID).update({
      role: "super_admin",
      updatedAt: pastDate(500),
    })
  );
  await assertFails(
    adminDb.collection("appSettings").doc("global").set({
      pairingTtlMinutes: 10,
      defaultQualityMode: "low_5fps",
      stunServerUrl: "stun:stun.l.google.com:19302",
      turnServerUrl: "",
      requireExplicitApproval: false,
      updatedAt: pastDate(500),
    })
  );
});


