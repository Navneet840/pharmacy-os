const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_123";
const BOB_UID = "bob_uid_456";
const TENANT_ID = "tenant-alice-01";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastTime(offsetMs = 2000) {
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

async function seedTenantForAlice() {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();
  const created = pastTime(5000);
  await assertSucceeds(
    aliceDb.collection("tenants").doc(TENANT_ID).set({
      ownerUid: ALICE_UID,
      name: "Alice Pharmacy",
      legalName: "Alice Pharmacy Pvt Ltd",
      phone: "+91 9876543210",
      email: "alice@example.com",
      address: "Bengaluru",
      gstin: "29ABCDE1234F1Z5",
      status: "ACTIVE",
      createdAt: created,
      updatedAt: created,
    })
  );
  return { aliceDb, created };
}

test("Unauthenticated user: cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("tenants").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("memberships").doc(ALICE_UID).get());
  await assertFails(
    unauthDb.collection("tenants").doc(TENANT_ID).set({
      ownerUid: ALICE_UID,
      name: "Hack Store",
      status: "ACTIVE",
      createdAt: pastTime(),
      updatedAt: pastTime(),
    })
  );
  await assertFails(
    unauthDb.collection("tenants").doc(TENANT_ID).collection("products").get()
  );
});

test("User profile & membership: strict owner isolation and validation", async () => {
  const { aliceDb, created } = await seedTenantForAlice();

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      name: "Alice",
      email: "alice@example.com",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("memberships").doc(ALICE_UID).set({
      memberUid: ALICE_UID,
      email: "alice@example.com",
      name: "Alice",
      role: "OWNER",
      status: "ACTIVE",
      tenantId: TENANT_ID,
      joinedAt: created,
      updatedAt: created,
    })
  );

  // Reject ghost field or role self-escalation on update
  await assertFails(
    aliceDb.collection("memberships").doc(ALICE_UID).update({
      role: "MANAGER",
      updatedAt: pastTime(500),
    })
  );

  // Bob cannot read or write Alice's profile or membership
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@example.com",
    email_verified: true,
  }).firestore();
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("memberships").doc(ALICE_UID).get());
});

test("Tenants & subcollections: Kotlin-aligned CRUD, partial updates, and query enforcement", async () => {
  const { aliceDb, created } = await seedTenantForAlice();

  // Store settings (get when missing is allowed for tenant owner, then create & update)
  const storeRef = aliceDb.collection("tenants").doc(TENANT_ID).collection("settings").doc("store");
  await assertSucceeds(storeRef.get());
  await assertSucceeds(
    storeRef.set({
      ownerUid: ALICE_UID,
      storeName: "Alice Pharmacy",
      legalName: "Alice Pharmacy Pvt Ltd",
      phone: "+91 9876543210",
      email: "alice@example.com",
      address: "Bengaluru",
      gstin: "29ABCDE1234F1Z5",
      invoicePrefix: "INV",
      taxRate: 12.0,
      lowStockThreshold: 10,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Create Product (no `id` field)
  const prodRef = aliceDb.collection("tenants").doc(TENANT_ID).collection("products").doc("prod-01");
  await assertSucceeds(
    prodRef.set({
      ownerUid: ALICE_UID,
      name: "Dolo 650mg",
      code: "MED-101",
      genericName: "Paracetamol",
      category: "Pain Relief",
      manufacturer: "Micro Labs",
      unit: "Strip of 15",
      purchasePrice: 22.5,
      sellingPrice: 34.0,
      reorderLevel: 20,
      taxRate: 12.0,
      totalStock: 100,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject `@DocumentId` 'id' field or ghost field or future timestamp
  await assertFails(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("products").doc("prod-bad").set({
      id: "prod-bad",
      ownerUid: ALICE_UID,
      name: "Bad",
      purchasePrice: 10.0,
      sellingPrice: 15.0,
      reorderLevel: 5,
      taxRate: 12.0,
      totalStock: 10,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertFails(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("products").doc("prod-future").set({
      ownerUid: ALICE_UID,
      name: "Future",
      purchasePrice: 10.0,
      sellingPrice: 15.0,
      reorderLevel: 5,
      taxRate: 12.0,
      totalStock: 10,
      createdAt: new Date(Date.now() + 120000),
      updatedAt: created,
    })
  );

  // Partial update on product stock & metadata
  await assertSucceeds(
    prodRef.update({
      totalStock: 95,
      updatedAt: pastTime(500),
    })
  );
  // Reject mutating immutable createdAt
  await assertFails(
    prodRef.update({
      createdAt: pastTime(100),
      updatedAt: pastTime(100),
    })
  );

  // Batch, Customer, Supplier, Sale, Purchase, Payments, Returns, Staff, AuditLog
  await assertSucceeds(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("batches").doc("bat-01").set({
      ownerUid: ALICE_UID,
      productId: "prod-01",
      batchNumber: "DL2601A",
      expiryDate: Date.now() + 86400000 * 180,
      purchasePrice: 22.5,
      sellingPrice: 34.0,
      quantity: 100,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("customers").doc("cust-01").set({
      ownerUid: ALICE_UID,
      name: "Rajesh Sharma",
      phone: "9845011223",
      email: "",
      address: "Bengaluru",
      balance: 500.0,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("suppliers").doc("supp-01").set({
      ownerUid: ALICE_UID,
      name: "MedPlus Distributors",
      phone: "8041129001",
      email: "",
      address: "Bengaluru",
      gstin: "",
      balance: 2000.0,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("sales").doc("sale-01").set({
      ownerUid: ALICE_UID,
      invoiceNumber: "INV-1001",
      customerId: "cust-01",
      customerName: "Rajesh Sharma",
      items: [{ batchId: "bat-01", productId: "prod-01", quantity: 2, price: 34.0 }],
      totalAmount: 68.0,
      amountPaid: 68.0,
      paymentMethod: "Cash",
      status: "COMPLETED",
      createdBy: "alice@example.com",
      timestamp: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("purchases").doc("pur-01").set({
      ownerUid: ALICE_UID,
      invoiceNumber: "SUP-101",
      supplierId: "supp-01",
      supplierName: "MedPlus Distributors",
      purchaseDate: Date.now() - 10000,
      items: [],
      totalAmount: 2000.0,
      amountPaid: 500.0,
      outstanding: 1500.0,
      paymentStatus: "PARTIAL",
      paymentMethod: "Bank Transfer",
      createdBy: "alice@example.com",
      timestamp: created,
      updatedAt: created,
    })
  );

  // Settle purchase
  await assertSucceeds(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("purchases").doc("pur-01").update({
      amountPaid: 2000.0,
      outstanding: 0.0,
      paymentStatus: "PAID",
      updatedAt: pastTime(400),
    })
  );
  // Terminal state locking: PAID purchase cannot be updated again by non-admin
  await assertFails(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("purchases").doc("pur-01").update({
      amountPaid: 1000.0,
      outstanding: 1000.0,
      paymentStatus: "PARTIAL",
      updatedAt: pastTime(200),
    })
  );

  await assertSucceeds(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("customer_payments").doc("cpay-01").set({
      ownerUid: ALICE_UID,
      customerId: "cust-01",
      customerName: "Rajesh Sharma",
      amount: 200.0,
      paymentMethod: "UPI",
      reference: "UPI-123",
      createdBy: "alice@example.com",
      timestamp: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("supplier_payments").doc("spay-01").set({
      ownerUid: ALICE_UID,
      supplierId: "supp-01",
      supplierName: "MedPlus Distributors",
      purchaseId: "pur-01",
      amount: 1500.0,
      paymentMethod: "Bank Transfer",
      reference: "NEFT-456",
      createdBy: "alice@example.com",
      timestamp: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("sales_returns").doc("sret-01").set({
      ownerUid: ALICE_UID,
      saleId: "sale-01",
      invoiceNumber: "INV-1001",
      customerId: "cust-01",
      items: [],
      totalRefund: 34.0,
      reason: "Wrong strength",
      createdBy: "alice@example.com",
      timestamp: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("purchase_returns").doc("pret-01").set({
      ownerUid: ALICE_UID,
      purchaseId: "pur-01",
      supplierId: "supp-01",
      items: [],
      totalAmount: 100.0,
      reason: "Damaged box",
      createdBy: "alice@example.com",
      timestamp: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("staff").doc("emp-01").set({
      ownerUid: ALICE_UID,
      tenantId: TENANT_ID,
      email: "staff@example.com",
      name: "Sneha",
      role: "STAFF",
      status: "ACTIVE",
      joinedAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("audit_logs").doc("log-01").set({
      ownerUid: ALICE_UID,
      action: "CREATE_SALE",
      actorUid: ALICE_UID,
      actorEmail: "alice@example.com",
      targetTenant: TENANT_ID,
      referenceId: "sale-01",
      details: "Generated INV-1001",
      timestamp: created,
    })
  );

  // Scoped queries matching Kotlin repositories succeed
  await assertSucceeds(
    aliceDb.collection("tenants").where("ownerUid", "==", ALICE_UID).get()
  );
  await assertSucceeds(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("products").where("ownerUid", "==", ALICE_UID).get()
  );
  await assertSucceeds(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("sales").where("ownerUid", "==", ALICE_UID).get()
  );

  // Unfiltered list queries fail for non-admin
  await assertFails(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("products").get()
  );
  await assertFails(aliceDb.collection("tenants").get());
});

test("Cross-user isolation & Email spoofing guard", async () => {
  await seedTenantForAlice();

  // Bob cannot access Alice's tenant or write into it
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@example.com",
    email_verified: true,
  }).firestore();
  await assertFails(bobDb.collection("tenants").doc(TENANT_ID).get());
  await assertFails(
    bobDb.collection("tenants").doc(TENANT_ID).collection("products").where("ownerUid", "==", ALICE_UID).get()
  );
  await assertFails(
    bobDb.collection("tenants").doc(TENANT_ID).collection("products").doc("hijack").set({
      ownerUid: BOB_UID,
      name: "Hijack",
      purchasePrice: 1.0,
      sellingPrice: 2.0,
      reorderLevel: 1,
      taxRate: 0.0,
      totalStock: 1,
      createdAt: pastTime(),
      updatedAt: pastTime(),
    })
  );

  // Unverified admin email spoof must fail
  const spoofDb = testEnv.authenticatedContext("spoof_uid", {
    email: "navneetkumarsoni2@gmail.com",
    email_verified: false,
  }).firestore();
  await assertFails(spoofDb.collection("tenants").get());
  await assertFails(spoofDb.collection("tenants").doc(TENANT_ID).get());

  // Verified admin email succeeds for admin operations
  const adminDb = testEnv.authenticatedContext("admin_uid", {
    email: "navneetkumarsoni2@gmail.com",
    email_verified: true,
  }).firestore();
  await assertSucceeds(adminDb.collection("tenants").get());
  await assertSucceeds(
    adminDb.collection("tenants").doc(TENANT_ID).update({
      status: "SUSPENDED",
      updatedAt: pastTime(200),
    })
  );
  // Admin can archive and restore tenant
  await assertSucceeds(
    adminDb.collection("tenants").doc(TENANT_ID).update({
      status: "ARCHIVED",
      archivedAt: pastTime(150),
      updatedAt: pastTime(150),
    })
  );
  await assertSucceeds(
    adminDb.collection("tenants").doc(TENANT_ID).update({
      status: "ACTIVE",
      updatedAt: pastTime(100),
    })
  );
});

test("Admin Dashboard: 30-day trial, daily sales telemetry, subscription payments, and non-admin guards", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();
  const created = pastTime(5000);
  const thirtyDaysLater = Date.now() + 30 * 24 * 60 * 60 * 1000;

  // Non-admin cannot self-create with PAID status
  await assertFails(
    aliceDb.collection("tenants").doc("tenant-cheat").set({
      ownerUid: ALICE_UID,
      name: "Cheat Store",
      status: "ACTIVE",
      subscriptionStatus: "PAID",
      subscriptionPlan: "YEARLY",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Valid 30-day TRIAL onboarding succeeds
  await assertSucceeds(
    aliceDb.collection("tenants").doc(TENANT_ID).set({
      ownerUid: ALICE_UID,
      name: "Alice Pharmacy",
      status: "ACTIVE",
      subscriptionStatus: "TRIAL",
      subscriptionPlan: "TRIAL",
      subscriptionFee: 0.0,
      trialEndsAt: thirtyDaysLater,
      subscriptionExpiresAt: thirtyDaysLater,
      todaySalesTotal: 0.0,
      todaySalesCount: 0,
      todaySalesDate: "2026-12-11",
      totalSalesCount: 0,
      lastActivityType: "SETUP",
      lastActivityDetails: "Created pharmacy workspace",
      lastActivityAt: created,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Owner can update own daily sales telemetry and activity type
  await assertSucceeds(
    aliceDb.collection("tenants").doc(TENANT_ID).update({
      todaySalesTotal: 1250.5,
      todaySalesCount: 3,
      todaySalesDate: "2026-12-11",
      totalSalesCount: 3,
      lastSaleAt: pastTime(1000),
      lastActivityType: "BILLING",
      lastActivityDetails: "Invoice INV-1003 (₹1,250.50)",
      lastActivityAt: pastTime(1000),
      updatedAt: pastTime(1000),
    })
  );

  // Owner CANNOT self-upgrade subscriptionStatus or status
  await assertFails(
    aliceDb.collection("tenants").doc(TENANT_ID).update({
      subscriptionStatus: "PAID",
      subscriptionPlan: "YEARLY",
      updatedAt: pastTime(500),
    })
  );
  await assertFails(
    aliceDb.collection("tenants").doc(TENANT_ID).update({
      status: "ARCHIVED",
      updatedAt: pastTime(500),
    })
  );

  // Owner CANNOT create fake subscription_payments receipts
  await assertFails(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("subscription_payments").doc("sub-cheat").set({
      ownerUid: ALICE_UID,
      tenantId: TENANT_ID,
      storeName: "Alice Pharmacy",
      plan: "YEARLY",
      amount: 4999.0,
      paymentMethod: "UPI",
      periodDays: 365,
      recordedBy: "alice@example.com",
      timestamp: pastTime(500),
    })
  );

  // Seed a sale and audit log for admin drill-down check
  await assertSucceeds(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("sales").doc("sale-10").set({
      ownerUid: ALICE_UID,
      invoiceNumber: "INV-1010",
      customerName: "Walk-in Customer",
      totalAmount: 500.0,
      amountPaid: 500.0,
      paymentMethod: "UPI",
      status: "COMPLETED",
      timestamp: pastTime(800),
      updatedAt: pastTime(800),
    })
  );

  // Platform Admin records subscription fee payment & reads store sales + receipts
  const adminDb = testEnv.authenticatedContext("admin_uid", {
    email: "navneetkumarsoni2@gmail.com",
    email_verified: true,
  }).firestore();

  const newExpiry = Date.now() + 365 * 24 * 60 * 60 * 1000;
  await assertSucceeds(
    adminDb.collection("tenants").doc(TENANT_ID).collection("subscription_payments").doc("sub-01").set({
      ownerUid: ALICE_UID,
      tenantId: TENANT_ID,
      storeName: "Alice Pharmacy",
      plan: "YEARLY",
      amount: 4999.0,
      paymentMethod: "UPI",
      reference: "UPI-998877",
      periodDays: 365,
      newExpiresAt: newExpiry,
      recordedBy: "navneetkumarsoni2@gmail.com",
      notes: "Annual renewal",
      timestamp: pastTime(300),
    })
  );
  await assertSucceeds(
    adminDb.collection("tenants").doc(TENANT_ID).update({
      subscriptionStatus: "PAID",
      subscriptionPlan: "YEARLY",
      subscriptionFee: 4999.0,
      subscriptionExpiresAt: newExpiry,
      lastPaymentAt: Date.now() - 300,
      lastActivityType: "SUBSCRIPTION",
      lastActivityDetails: "Subscription paid (YEARLY ₹4999.00)",
      lastActivityAt: pastTime(300),
      updatedAt: pastTime(300),
    })
  );
  await assertSucceeds(
    adminDb.collection("tenants").doc(TENANT_ID).collection("sales").get()
  );
  await assertSucceeds(
    adminDb.collection("tenants").doc(TENANT_ID).collection("subscription_payments").get()
  );
  // Platform Admin can query collectionGroup('subscription_payments') across all stores in one query
  await assertSucceeds(
    adminDb.collectionGroup("subscription_payments").get()
  );
  // Owner can also read their own subscription payment receipts
  await assertSucceeds(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("subscription_payments").where("ownerUid", "==", ALICE_UID).get()
  );
  // Non-admin cannot run collectionGroup('subscription_payments')
  await assertFails(
    aliceDb.collectionGroup("subscription_payments").get()
  );
  // Bob cannot read Alice's subscription payments or sales
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@example.com",
    email_verified: true,
  }).firestore();
  await assertFails(
    bobDb.collection("tenants").doc(TENANT_ID).collection("subscription_payments").where("ownerUid", "==", ALICE_UID).get()
  );
  await assertFails(
    bobDb.collection("payment_proofs").doc("proof-01").get()
  );
  await assertFails(
    bobDb.collection("tenants").doc(TENANT_ID).collection("sales").get()
  );
});

test("HSN code & GST tax breakdown: product hsnCode, CGST+SGST & IGST sales/purchases, and invalid field rejection", async () => {
  const { aliceDb, created } = await seedTenantForAlice();

  const prodRef = aliceDb.collection("tenants").doc(TENANT_ID).collection("products").doc("prod-hsn-01");
  await assertSucceeds(
    prodRef.set({
      ownerUid: ALICE_UID,
      name: "Insulin Glargine Pen",
      code: "MED-201",
      hsnCode: "3004",
      genericName: "Insulin Glargine 100 IU/ml",
      category: "Injections",
      manufacturer: "Sanofi",
      unit: "Pen 3ml",
      purchasePrice: 460.0,
      sellingPrice: 625.0,
      reorderLevel: 8,
      taxRate: 5.0,
      totalStock: 20,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Update HSN code & GST slab
  await assertSucceeds(
    prodRef.update({
      hsnCode: "3002",
      taxRate: 12.0,
      updatedAt: pastTime(400),
    })
  );

  // Reject oversized HSN code
  await assertFails(
    prodRef.update({
      hsnCode: "12345678901234567890",
      updatedAt: pastTime(300),
    })
  );

  // Intra-state sale with CGST + SGST split
  await assertSucceeds(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("sales").doc("sale-gst-01").set({
      ownerUid: ALICE_UID,
      invoiceNumber: "INV-GST-01",
      customerName: "Walk-in Customer",
      items: [
        {
          batchId: "bat-01",
          productId: "prod-hsn-01",
          productName: "Insulin Glargine Pen",
          hsnCode: "3004",
          gstRate: 5.0,
          quantity: 1,
          price: 625.0,
          taxableAmount: 595.24,
          cgstAmount: 14.88,
          sgstAmount: 14.88,
          igstAmount: 0.0,
          taxAmount: 29.76,
          subtotal: 625.0,
        },
      ],
      taxType: "INTRA_STATE",
      taxableAmount: 595.24,
      cgstAmount: 14.88,
      sgstAmount: 14.88,
      igstAmount: 0.0,
      totalTax: 29.76,
      totalAmount: 625.0,
      amountPaid: 625.0,
      paymentMethod: "UPI",
      status: "COMPLETED",
      timestamp: created,
      updatedAt: created,
    })
  );

  // Inter-state purchase with IGST
  await assertSucceeds(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("purchases").doc("pur-gst-01").set({
      ownerUid: ALICE_UID,
      invoiceNumber: "SUP-IGST-01",
      supplierName: "Apollo Wholesale",
      purchaseDate: Date.now() - 5000,
      items: [
        {
          productId: "prod-hsn-01",
          hsnCode: "3004",
          gstRate: 5.0,
          quantity: 10,
          purchasePrice: 460.0,
          taxableAmount: 4380.95,
          cgstAmount: 0.0,
          sgstAmount: 0.0,
          igstAmount: 219.05,
          taxAmount: 219.05,
          subtotal: 4600.0,
        },
      ],
      taxType: "INTER_STATE",
      taxableAmount: 4380.95,
      cgstAmount: 0.0,
      sgstAmount: 0.0,
      igstAmount: 219.05,
      totalTax: 219.05,
      totalAmount: 4600.0,
      amountPaid: 4600.0,
      outstanding: 0.0,
      paymentStatus: "PAID",
      paymentMethod: "Bank Transfer",
      timestamp: created,
      updatedAt: created,
    })
  );

  // Non-GST sale & purchase with NO_GST mode
  await assertSucceeds(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("sales").doc("sale-nogst-01").set({
      ownerUid: ALICE_UID,
      invoiceNumber: "INV-NOGST-01",
      customerName: "Walk-in Customer",
      taxType: "NO_GST",
      taxableAmount: 250.0,
      cgstAmount: 0.0,
      sgstAmount: 0.0,
      igstAmount: 0.0,
      totalTax: 0.0,
      totalAmount: 250.0,
      amountPaid: 250.0,
      paymentMethod: "Cash",
      status: "COMPLETED",
      timestamp: created,
      updatedAt: created,
    })
  );

  // Store settings with gstEnabled = false
  await assertSucceeds(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("settings").doc("store").set({
      ownerUid: ALICE_UID,
      storeName: "Alice Pharmacy",
      invoicePrefix: "INV",
      taxRate: 12.0,
      lowStockThreshold: 10,
      gstEnabled: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject invalid taxType
  await assertFails(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("sales").doc("sale-bad-tax").set({
      ownerUid: ALICE_UID,
      invoiceNumber: "INV-BAD",
      customerName: "Test",
      taxType: "INVALID_GST",
      totalAmount: 100.0,
      amountPaid: 100.0,
      paymentMethod: "Cash",
      status: "COMPLETED",
      timestamp: created,
      updatedAt: created,
    })
  );
});

test("Subscription config & QR payment proofs: admin customization, owner proof upload, and admin approval", async () => {
  const { aliceDb } = await seedTenantForAlice();
  const adminDb = testEnv.authenticatedContext("admin_uid_999", {
    email: "navneetkumarsoni2@gmail.com",
    email_verified: true,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@example.com",
    email_verified: true,
  }).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();

  // Unauthenticated cannot read or write platform_config
  await assertFails(unauthDb.collection("platform_config").doc("subscription").get());

  // Non-admin cannot write platform_config
  await assertFails(
    aliceDb.collection("platform_config").doc("subscription").set({
      monthlyFee: 1.0,
      monthlyDays: 30,
      yearlyFee: 10.0,
      yearlyDays: 365,
      updatedAt: pastTime(1000),
    })
  );

  // Admin can create/update platform_config/subscription including custom defaultTrialDays (0..3650)
  await assertSucceeds(
    adminDb.collection("platform_config").doc("subscription").set({
      monthlyFee: 599.0,
      monthlyDays: 30,
      yearlyFee: 5499.0,
      yearlyDays: 365,
      defaultTrialDays: 0,
      qrImageBase64: "A".repeat(200),
      paymentNote: "Pay via UPI and upload screenshot",
      updatedBy: "navneetkumarsoni2@gmail.com",
      updatedAt: pastTime(1000),
    })
  );
  await assertSucceeds(
    adminDb.collection("platform_config").doc("subscription").update({
      defaultTrialDays: 30,
      updatedAt: pastTime(900),
    })
  );
  await assertFails(
    adminDb.collection("platform_config").doc("subscription").update({
      defaultTrialDays: -1,
      updatedAt: pastTime(850),
    })
  );
  await assertSucceeds(aliceDb.collection("platform_config").doc("subscription").get());

  // Store owner submits payment proof for own tenant
  const validScreenshot = "B".repeat(150);
  const proofRef = aliceDb.collection("payment_proofs").doc("proof-01");
  await assertSucceeds(
    proofRef.set({
      tenantId: TENANT_ID,
      storeName: "Alice Pharmacy",
      ownerUid: ALICE_UID,
      submittedByUid: ALICE_UID,
      submittedByName: "Alice",
      submittedByEmail: "alice@example.com",
      plan: "YEARLY",
      amount: 5499.0,
      periodDays: 365,
      utrReference: "UTR41234567890",
      notes: "Paid via GPay",
      screenshotBase64: validScreenshot,
      status: "PENDING",
      submittedAt: pastTime(800),
    })
  );

  // Store owner cannot self-approve or create APPROVED proof directly
  await assertFails(
    aliceDb.collection("payment_proofs").doc("proof-self-approve").set({
      tenantId: TENANT_ID,
      storeName: "Alice Pharmacy",
      ownerUid: ALICE_UID,
      submittedByUid: ALICE_UID,
      submittedByEmail: "alice@example.com",
      plan: "MONTHLY",
      amount: 599.0,
      periodDays: 30,
      screenshotBase64: validScreenshot,
      status: "APPROVED",
      submittedAt: pastTime(800),
    })
  );
  await assertFails(
    proofRef.update({
      status: "APPROVED",
      reviewedAt: pastTime(300),
    })
  );

  // Owner can query their own proofs using ownerUid filter; Bob cannot read Alice's proofs
  await assertSucceeds(
    aliceDb.collection("payment_proofs").where("ownerUid", "==", ALICE_UID).get()
  );
  await assertFails(bobDb.collection("payment_proofs").doc("proof-01").get());
  await assertFails(
    bobDb.collection("payment_proofs").where("ownerUid", "==", ALICE_UID).get()
  );

  // Admin can list all proofs and approve proof-01
  await assertSucceeds(adminDb.collection("payment_proofs").get());
  await assertSucceeds(
    adminDb.collection("payment_proofs").doc("proof-01").update({
      status: "APPROVED",
      adminNote: "Verified UPI receipt",
      reviewedBy: "navneetkumarsoni2@gmail.com",
      reviewedAt: pastTime(200),
    })
  );
});

test("Support chat: two-way messaging, screenshot attachment, unread resets, status toggle, and cross-user isolation", async () => {
  const { aliceDb, created } = await seedTenantForAlice();
  const adminDb = testEnv.authenticatedContext("admin_uid_sup", {
    email: "navneetkumarsoni2@gmail.com",
    email_verified: true,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@example.com",
    email_verified: true,
  }).firestore();

  const threadRef = aliceDb.collection("support_threads").doc(TENANT_ID);

  // Store owner can read non-existent thread doc for initial empty state
  await assertSucceeds(threadRef.get());

  // Other user cannot read or write Alice's support thread or messages
  await assertFails(bobDb.collection("support_threads").doc(TENANT_ID).get());
  await assertFails(
    bobDb.collection("support_threads").doc(TENANT_ID).collection("messages").where("ownerUid", "==", ALICE_UID).get()
  );

  // Store owner cannot impersonate ADMIN senderRole or create already-RESOLVED ticket
  await assertFails(
    threadRef.set({
      tenantId: TENANT_ID,
      storeName: "Alice Pharmacy",
      ownerUid: ALICE_UID,
      ownerEmail: "alice@example.com",
      status: "RESOLVED",
      lastMessageText: "Self resolved",
      lastSenderRole: "STORE",
      lastHasImage: false,
      lastMessageAt: created,
      unreadByAdminCount: 1,
      unreadByStoreCount: 0,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Store owner creates support thread + first screenshot message via batch
  const validScreenshot = "C".repeat(200);
  const firstBatch = aliceDb.batch();
  firstBatch.set(threadRef, {
    tenantId: TENANT_ID,
    storeName: "Alice Pharmacy",
    ownerUid: ALICE_UID,
    ownerEmail: "alice@example.com",
    status: "OPEN",
    lastMessageText: "Billing screen error attached",
    lastSenderRole: "STORE",
    lastHasImage: true,
    lastMessageAt: created,
    unreadByAdminCount: 1,
    unreadByStoreCount: 0,
    createdAt: created,
    updatedAt: created,
  });
  firstBatch.set(threadRef.collection("messages").doc("msg-01"), {
    tenantId: TENANT_ID,
    ownerUid: ALICE_UID,
    senderUid: ALICE_UID,
    senderName: "Alice",
    senderEmail: "alice@example.com",
    senderRole: "STORE",
    text: "Billing screen error attached",
    imageBase64: validScreenshot,
    createdAt: created,
  });
  await assertSucceeds(firstBatch.commit());

  // Store owner queries own messages cleanly
  await assertSucceeds(
    threadRef.collection("messages").where("ownerUid", "==", ALICE_UID).get()
  );

  // Reject empty message with no text and no image
  await assertFails(
    threadRef.collection("messages").doc("msg-empty").set({
      tenantId: TENANT_ID,
      ownerUid: ALICE_UID,
      senderUid: ALICE_UID,
      senderEmail: "alice@example.com",
      senderRole: "STORE",
      text: "",
      createdAt: pastTime(500),
    })
  );

  // Admin lists all support threads, sends reply + marks unreadByAdminCount = 0
  await assertSucceeds(adminDb.collection("support_threads").get());
  const adminThreadRef = adminDb.collection("support_threads").doc(TENANT_ID);
  const adminBatch = adminDb.batch();
  adminBatch.set(adminThreadRef.collection("messages").doc("msg-02"), {
    tenantId: TENANT_ID,
    ownerUid: ALICE_UID,
    senderUid: "admin_uid_sup",
    senderName: "Support Admin",
    senderEmail: "navneetkumarsoni2@gmail.com",
    senderRole: "ADMIN",
    text: "Fixed your GST settings, please retry now.",
    createdAt: pastTime(300),
  });
  adminBatch.update(adminThreadRef, {
    lastMessageText: "Fixed your GST settings, please retry now.",
    lastSenderRole: "ADMIN",
    lastHasImage: false,
    lastMessageAt: pastTime(300),
    unreadByAdminCount: 0,
    unreadByStoreCount: 1,
    updatedAt: pastTime(300),
  });
  await assertSucceeds(adminBatch.commit());

  // Store owner marks Admin replies as read
  await assertSucceeds(
    threadRef.update({
      unreadByStoreCount: 0,
      updatedAt: pastTime(200),
    })
  );

  // Admin marks ticket RESOLVED
  await assertSucceeds(
    adminThreadRef.update({
      status: "RESOLVED",
      updatedAt: pastTime(100),
    })
  );

  // Store owner sends follow-up screenshot, automatically reopening status to OPEN
  await assertSucceeds(
    threadRef.update({
      status: "OPEN",
      lastMessageText: "Attached another screenshot",
      lastSenderRole: "STORE",
      lastHasImage: true,
      lastMessageAt: pastTime(50),
      unreadByAdminCount: 1,
      unreadByStoreCount: 0,
      updatedAt: pastTime(50),
    })
  );

  // Store owner CANNOT toggle ticket to RESOLVED or modify message documents
  await assertFails(
    threadRef.update({
      status: "RESOLVED",
      updatedAt: pastTime(25),
    })
  );
  await assertFails(
    threadRef.collection("messages").doc("msg-01").update({
      text: "Tampered",
    })
  );
});

test("Zero-Trust Anti-Tampering: trial expiry inflation, cross-tenant membership hijack, suspended store lock, and audit log protection", async () => {
  const { aliceDb, created } = await seedTenantForAlice();
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@example.com",
    email_verified: true,
  }).firestore();
  const anonDb = testEnv.authenticatedContext("anon_uid", {
    firebase: { sign_in_provider: "anonymous" },
  }).firestore();
  const adminDb = testEnv.authenticatedContext("admin_uid_zt", {
    email: "navneetkumarsoni2@gmail.com",
    email_verified: true,
  }).firestore();

  // 1. Anonymous auth cannot create tenants or read platform_config
  await assertFails(anonDb.collection("platform_config").doc("subscription").get());
  await assertFails(
    anonDb.collection("tenants").doc("tenant-anon").set({
      ownerUid: "anon_uid",
      name: "Anon Pharmacy",
      status: "ACTIVE",
      createdAt: created,
      updatedAt: created,
    })
  );

  // 2. Trial expiry inflation attack (trying to set 10 years free trial in DevTools) MUST fail
  const tenYearsMs = Date.now() + 3650 * 24 * 60 * 60 * 1000;
  await assertFails(
    bobDb.collection("tenants").doc("tenant-bob-cheat").set({
      ownerUid: BOB_UID,
      name: "Bob Cheat Store",
      status: "ACTIVE",
      subscriptionStatus: "TRIAL",
      subscriptionPlan: "TRIAL",
      subscriptionFee: 0.0,
      trialEndsAt: tenYearsMs,
      subscriptionExpiresAt: tenYearsMs,
      lastPaymentAt: 0,
      createdAt: created,
      updatedAt: created,
    })
  );

  // 3. Cross-tenant membership hijack: Bob cannot link his membership to Alice's tenantId
  await assertFails(
    bobDb.collection("memberships").doc(BOB_UID).set({
      memberUid: BOB_UID,
      email: "bob@example.com",
      name: "Bob",
      role: "OWNER",
      status: "ACTIVE",
      tenantId: TENANT_ID,
      joinedAt: created,
      updatedAt: created,
    })
  );

  // Bob creates his own legitimate store, then tries to switch his membership.tenantId to Alice's tenantId -> MUST FAIL
  const bobTrialEnd = Date.now() + 30 * 24 * 60 * 60 * 1000;
  await assertSucceeds(
    bobDb.collection("tenants").doc("tenant-bob-01").set({
      ownerUid: BOB_UID,
      name: "Bob Pharmacy",
      status: "ACTIVE",
      subscriptionStatus: "TRIAL",
      subscriptionPlan: "TRIAL",
      subscriptionFee: 0.0,
      trialEndsAt: bobTrialEnd,
      subscriptionExpiresAt: bobTrialEnd,
      lastPaymentAt: 0,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(
    bobDb.collection("memberships").doc(BOB_UID).set({
      memberUid: BOB_UID,
      email: "bob@example.com",
      name: "Bob",
      role: "OWNER",
      status: "ACTIVE",
      tenantId: "tenant-bob-01",
      joinedAt: created,
      updatedAt: created,
    })
  );
  await assertFails(
    bobDb.collection("memberships").doc(BOB_UID).update({
      tenantId: TENANT_ID,
      updatedAt: pastTime(100),
    })
  );

  // 4. Orphaned support message without thread creation MUST fail
  await assertFails(
    aliceDb.collection("support_threads").doc(TENANT_ID).collection("messages").doc("orphan-msg").set({
      tenantId: TENANT_ID,
      ownerUid: ALICE_UID,
      senderUid: ALICE_UID,
      senderEmail: "alice@example.com",
      senderRole: "STORE",
      text: "Orphan message",
      createdAt: pastTime(200),
    })
  );

  // 5. Store owner cannot delete audit logs (only Platform Admin can)
  await assertSucceeds(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("audit_logs").doc("log-zt-01").set({
      ownerUid: ALICE_UID,
      action: "CREATE_PRODUCT",
      actorUid: ALICE_UID,
      actorEmail: "alice@example.com",
      targetTenant: TENANT_ID,
      details: "Added medicine",
      timestamp: created,
    })
  );
  await assertFails(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("audit_logs").doc("log-zt-01").delete()
  );

  // 6. Suspended store owner CANNOT add products or tamper with sales via DevTools,
  //    but CAN still message Support Chat (while Archived store cannot).
  await assertSucceeds(
    adminDb.collection("tenants").doc(TENANT_ID).update({
      status: "SUSPENDED",
      updatedAt: pastTime(150),
    })
  );
  await assertFails(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("products").doc("prod-blocked").set({
      ownerUid: ALICE_UID,
      name: "Blocked Med",
      purchasePrice: 10.0,
      sellingPrice: 15.0,
      reorderLevel: 5,
      taxRate: 12.0,
      totalStock: 10,
      createdAt: pastTime(100),
      updatedAt: pastTime(100),
    })
  );
  await assertFails(
    aliceDb.collection("tenants").doc(TENANT_ID).update({
      name: "Renamed While Suspended",
      updatedAt: pastTime(100),
    })
  );

  const suspendedSupportBatch = aliceDb.batch();
  const sThreadRef = aliceDb.collection("support_threads").doc(TENANT_ID);
  suspendedSupportBatch.set(sThreadRef, {
    tenantId: TENANT_ID,
    storeName: "Alice Pharmacy",
    ownerUid: ALICE_UID,
    ownerEmail: "alice@example.com",
    status: "OPEN",
    lastMessageText: "Please reactivate after renewal",
    lastSenderRole: "STORE",
    lastHasImage: false,
    lastMessageAt: pastTime(90),
    unreadByAdminCount: 1,
    unreadByStoreCount: 0,
    createdAt: pastTime(90),
    updatedAt: pastTime(90),
  });
  suspendedSupportBatch.set(sThreadRef.collection("messages").doc("msg-susp-01"), {
    tenantId: TENANT_ID,
    ownerUid: ALICE_UID,
    senderUid: ALICE_UID,
    senderEmail: "alice@example.com",
    senderRole: "STORE",
    text: "Please reactivate after renewal",
    createdAt: pastTime(90),
  });
  await assertSucceeds(suspendedSupportBatch.commit());
});

test("Invoice compliance fields (DL No., Bank/UPI, Batch MFG, Party & Udhar Purchase)", async () => {
  const { aliceDb, created } = await seedTenantForAlice();
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@example.com",
    email_verified: true,
  }).firestore();

  // 1. StoreSettings with Drug Licence No., Bank/UPI, Terms, Place of Supply
  const settingsRef = aliceDb.collection("tenants").doc(TENANT_ID).collection("settings").doc("store");
  await assertSucceeds(
    settingsRef.set({
      ownerUid: ALICE_UID,
      storeName: "MediCare Wholesale Pharmacy",
      legalName: "MediCare Healthcare Pvt Ltd",
      phone: "9345678991",
      email: "care@medicare.in",
      address: "13 Health Street, Mumbai",
      gstin: "26CORPP3939N1ZA",
      drugLicenseNumber: "MH-MUM-20B/21B-10293",
      tagline: "A single stop for all your Healthcare needs!",
      placeOfSupply: "Maharashtra (27)",
      bankName: "ICICI",
      bankBranch: "Surat",
      bankAccountNumber: "2715500356",
      bankIfsc: "ICIC045F",
      upiId: "ifox@icici",
      invoiceTerms: "Goods once sold will not be taken back.",
      invoicePrefix: "INV",
      taxRate: 12.0,
      lowStockThreshold: 10,
      gstEnabled: true,
      createdAt: created,
      updatedAt: pastTime(500),
    })
  );

  // Oversized DL No. fails validation
  await assertFails(
    settingsRef.update({
      drugLicenseNumber: "DL-".repeat(40),
      updatedAt: pastTime(300),
    })
  );

  // Cross-user read/write on settings blocked
  await assertFails(
    bobDb.collection("tenants").doc(TENANT_ID).collection("settings").doc("store").get()
  );

  // 2. Supplier & Customer with Contact Person, DL No., GSTIN, Place of Supply
  await assertSucceeds(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("suppliers").doc("sup-dl-01").set({
      ownerUid: ALICE_UID,
      name: "MediCare Distributors",
      contactPerson: "Ramesh Mehta",
      phone: "9876543210",
      address: "Pune, Maharashtra",
      gstin: "27ABCDE1234F1Z2",
      drugLicenseNumber: "MH-PUN-20B-9981",
      placeOfSupply: "Maharashtra (27)",
      balance: 2469.6,
      createdAt: created,
      updatedAt: pastTime(400),
    })
  );

  await assertSucceeds(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("customers").doc("cust-dl-01").set({
      ownerUid: ALICE_UID,
      name: "HealthPro Pharmacy",
      contactPerson: "Gaurav Sharma",
      phone: "09345678811",
      address: "456 Pharmacy Lane, Pune",
      gstin: "27ABCDE1234F1Z2",
      drugLicenseNumber: "MH-PUN-21-5521",
      placeOfSupply: "Maharashtra (27)",
      balance: 0.0,
      createdAt: created,
      updatedAt: pastTime(400),
    })
  );

  // 3. Batch with MFG date & Full Udhar Purchase + Sale with party invoice metadata
  await assertSucceeds(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("batches").doc("bat-mfg-01").set({
      ownerUid: ALICE_UID,
      productId: "prod-1",
      batchNumber: "A1",
      mfgDate: Date.now() - 86400000 * 30,
      expiryDate: Date.now() + 86400000 * 365,
      purchasePrice: 40.0,
      sellingPrice: 50.0,
      quantity: 10,
      createdAt: created,
      updatedAt: pastTime(300),
    })
  );

  await assertSucceeds(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("purchases").doc("pur-udhar-01").set({
      ownerUid: ALICE_UID,
      invoiceNumber: "SUP-0027",
      supplierId: "sup-dl-01",
      supplierName: "MediCare Distributors",
      supplierContactPerson: "Ramesh Mehta",
      supplierPhone: "9876543210",
      supplierAddress: "Pune, Maharashtra",
      supplierGstin: "27ABCDE1234F1Z2",
      supplierDlNo: "MH-PUN-20B-9981",
      placeOfSupply: "Maharashtra (27)",
      purchaseDate: Date.now() - 5000,
      items: [{ productName: "Paracetamol 500 mg", batchNumber: "A1", mrp: 50.0, discountPercent: 10.0, quantity: 10, purchasePrice: 40.0, subtotal: 400.0 }],
      taxType: "INTER_STATE",
      taxableAmount: 2205.0,
      totalDiscount: 245.0,
      cgstAmount: 0.0,
      sgstAmount: 0.0,
      igstAmount: 264.6,
      totalTax: 264.6,
      totalAmount: 2469.6,
      amountPaid: 0.0,
      outstanding: 2469.6,
      paymentStatus: "UNPAID",
      paymentMethod: "Udhar (Credit)",
      timestamp: pastTime(200),
      updatedAt: pastTime(200),
    })
  );

  await assertSucceeds(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("sales").doc("sale-dl-01").set({
      ownerUid: ALICE_UID,
      invoiceNumber: "INV-0027",
      customerId: "cust-dl-01",
      customerName: "HealthPro Pharmacy",
      customerContactPerson: "Gaurav Sharma",
      customerPhone: "09345678811",
      customerAddress: "456 Pharmacy Lane, Pune",
      customerGstin: "27ABCDE1234F1Z2",
      customerDlNo: "MH-PUN-21-5521",
      placeOfSupply: "Maharashtra (27)",
      items: [{ productName: "Paracetamol 500 mg", batchNumber: "A1", mrp: 50.0, discountPercent: 10.0, quantity: 10, price: 40.0, subtotal: 400.0 }],
      taxType: "INTER_STATE",
      taxableAmount: 360.0,
      totalDiscount: 40.0,
      cgstAmount: 0.0,
      sgstAmount: 0.0,
      igstAmount: 43.2,
      totalTax: 43.2,
      totalAmount: 403.2,
      amountPaid: 403.2,
      paymentMethod: "UPI",
      status: "COMPLETED",
      timestamp: pastTime(100),
      updatedAt: pastTime(100),
    })
  );
});

test("Dues settlement & legacy Walk-in/General party linking rules", async () => {
  const { aliceDb, created } = await seedTenantForAlice();
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@example.com",
    email_verified: true,
  }).firestore();

  const walkInSaleRef = aliceDb.collection("tenants").doc(TENANT_ID).collection("sales").doc("sale-walkin-due");
  await assertSucceeds(
    walkInSaleRef.set({
      ownerUid: ALICE_UID,
      invoiceNumber: "INV-DUES-01",
      customerName: "Walk-in Customer",
      items: [{ productName: "Paracetamol 500", quantity: 1, price: 500.0, subtotal: 500.0 }],
      totalAmount: 500.0,
      amountPaid: 0.0,
      paymentMethod: "Dues",
      status: "COMPLETED",
      timestamp: created,
      updatedAt: pastTime(500),
    })
  );

  // Auto-create Walk-in Customer doc & collect partial ₹200 with saleId + link customerId
  await assertSucceeds(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("customers").doc("cust-walkin-01").set({
      ownerUid: ALICE_UID,
      name: "Walk-in Customer",
      balance: 300.0,
      createdAt: created,
      updatedAt: pastTime(450),
    })
  );
  await assertSucceeds(
    walkInSaleRef.update({
      customerId: "cust-walkin-01",
      amountPaid: 200.0,
      updatedAt: pastTime(400),
    })
  );
  await assertSucceeds(
    aliceDb.collection("tenants").doc(TENANT_ID).collection("customer_payments").doc("cpay-01").set({
      ownerUid: ALICE_UID,
      customerId: "cust-walkin-01",
      customerName: "Walk-in Customer",
      saleId: "sale-walkin-due",
      amount: 200.0,
      paymentMethod: "Cash",
      reference: "RCPT-001",
      timestamp: pastTime(400),
    })
  );

  // Complete remaining ₹300 settlement
  await assertSucceeds(
    walkInSaleRef.update({
      amountPaid: 500.0,
      updatedAt: pastTime(300),
    })
  );

  // Overpaying past totalAmount MUST FAIL
  await assertFails(
    walkInSaleRef.update({
      amountPaid: 550.0,
      updatedAt: pastTime(200),
    })
  );

  // Reducing amountPaid or tampering with totalAmount MUST FAIL
  await assertFails(
    walkInSaleRef.update({
      amountPaid: 100.0,
      updatedAt: pastTime(200),
    })
  );
  await assertFails(
    walkInSaleRef.update({
      totalAmount: 1000.0,
      updatedAt: pastTime(200),
    })
  );

  // Bob (another tenant) CANNOT settle Alice's sale
  await assertFails(
    bobDb.collection("tenants").doc(TENANT_ID).collection("sales").doc("sale-walkin-due").update({
      amountPaid: 500.0,
      updatedAt: pastTime(200),
    })
  );

  // Legacy unlinked General Supplier Udhar purchase can be linked & settled
  const genPurRef = aliceDb.collection("tenants").doc(TENANT_ID).collection("purchases").doc("pur-gen-due");
  await assertSucceeds(
    genPurRef.set({
      ownerUid: ALICE_UID,
      invoiceNumber: "SUP-GEN-01",
      supplierName: "General Supplier",
      purchaseDate: Date.now() - 5000,
      items: [{ productName: "Cough Syrup", quantity: 5, purchasePrice: 80.0, subtotal: 400.0 }],
      totalAmount: 400.0,
      amountPaid: 0.0,
      outstanding: 400.0,
      paymentStatus: "UNPAID",
      paymentMethod: "Credit (Udhar)",
      timestamp: created,
      updatedAt: pastTime(400),
    })
  );
  await assertSucceeds(
    genPurRef.update({
      supplierId: "sup-general-01",
      amountPaid: 400.0,
      outstanding: 0.0,
      paymentStatus: "PAID",
      updatedAt: pastTime(300),
    })
  );
});



