import {
  collection,
  doc,
  getDoc,
  getDocs,
  increment,
  limit,
  onSnapshot,
  orderBy,
  query,
  serverTimestamp,
  setDoc,
  startAfter,
  Timestamp,
  updateDoc,
  where,
  writeBatch,
  type DocumentReference,
  type QueryConstraint,
  type Unsubscribe,
  type WriteBatch,
} from 'firebase/firestore';
import { auth, db } from '../lib/firebase';
import {
  doesSaleMatchCustomer,
  getSaleDueAmount,
  planCustomerPaymentAllocation,
} from '../lib/duesEngine';
import { calculateInclusiveLine, resolveTaxType, sanitizeHsn, summarizeGstLines, type GstTaxType } from '../lib/gstEngine';
import { clampInt, clampNumber, cleanMoney, sanitizeText, todayDateKey } from '../lib/security';
import {
  DAY_MS,
  type AuditLog,
  type Batch,
  type Customer,
  type CustomerPayment,
  type Membership,
  type PaymentProofRequest,
  type Product,
  type Purchase,
  type PurchaseReturn,
  type Sale,
  type SalesReturn,
  type StoreSettings,
  type SubscriptionConfig,
  type Supplier,
  type SupplierPayment,
  type SupportMessage,
  type SupportThread,
} from '../types/models';
import {
  mapAuditLog,
  mapBatch,
  mapCustomer,
  mapCustomerPayment,
  mapMembership,
  mapPaymentProof,
  mapProduct,
  mapPurchase,
  mapPurchaseReturn,
  mapSale,
  mapSalesReturn,
  mapStoreSettings,
  mapSubscriptionConfig,
  mapSupplier,
  mapSupplierPayment,
  mapSupportMessage,
  mapSupportThread,
} from './mappers';

const TRIAL_DAYS_DEFAULT = 30;

function requireAuth() {
  if (!auth?.currentUser || !db) {
    throw new Error('Please sign in with Google first.');
  }
  return { uid: auth.currentUser.uid, email: auth.currentUser.email || '', db };
}

function addAuditLogToBatch(
  batch: WriteBatch,
  tenantId: String,
  uid: string,
  actorEmail: string,
  action: string,
  referenceId: string,
  details: string,
  ownerUid = uid,
) {
  if (!db) return;
  const logRef = doc(collection(db, 'tenants', String(tenantId), 'audit_logs'));
  batch.set(logRef, {
    ownerUid,
    action: sanitizeText(action, 60, 'ACTION'),
    actorUid: uid,
    actorEmail: sanitizeText(actorEmail, 160),
    targetTenant: String(tenantId),
    referenceId: sanitizeText(referenceId, 128),
    details: sanitizeText(details, 400, 'Action recorded'),
    timestamp: serverTimestamp(),
  });
}

function appendTenantActivityToBatch(
  batch: WriteBatch,
  tenantId: string,
  activityType: string,
  details: string,
) {
  if (!db || !tenantId) return;
  const tenantRef = doc(db, 'tenants', tenantId);
  batch.update(tenantRef, {
    lastActivityType: sanitizeText(activityType, 40, 'SETUP'),
    lastActivityDetails: sanitizeText(details, 300, 'Store updated'),
    lastActivityAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  });
}

export async function upsertUserProfile(uid: string, name: string, email: string): Promise<void> {
  const { uid: currentUid, db: storeDb } = requireAuth();
  if (currentUid !== uid) throw new Error('Cross-user profile write refused.');
  const cleanName = sanitizeText(name, 100, email.split('@')[0] || 'Pharmacy User');
  const cleanEmail = sanitizeText(email, 160);
  const ref = doc(storeDb, 'users', uid);
  const snap = await getDoc(ref);
  if (snap.exists()) {
    await updateDoc(ref, { name: cleanName, email: cleanEmail, updatedAt: serverTimestamp() });
  } else {
    await setDoc(ref, {
      name: cleanName,
      email: cleanEmail,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
  }
}

export async function checkIsPlatformAdmin(uid: string, email: string | null, emailVerified: boolean): Promise<boolean> {
  if (email === 'navneetkumarsoni2@gmail.com' && emailVerified) return true;
  if (!db) return false;
  try {
    const snap = await getDoc(doc(db, 'platform_admins', uid));
    return snap.exists();
  } catch {
    return false;
  }
}

export async function createPharmacyWorkspace(input: {
  name: string;
  legalName: string;
  phone: string;
  address: string;
  gstin: string;
  ownerName: string;
}): Promise<string> {
  const { uid, email, db: storeDb } = requireAuth();
  const cleanName = sanitizeText(input.name, 120);
  if (!cleanName) throw new Error('Pharmacy name is required.');

  let trialDays = TRIAL_DAYS_DEFAULT;
  try {
    const cfgSnap = await getDoc(doc(storeDb, 'platform_config', 'subscription'));
    if (cfgSnap.exists()) {
      trialDays = clampInt(mapSubscriptionConfig(cfgSnap).defaultTrialDays, 0, 3650);
    }
  } catch {
    trialDays = TRIAL_DAYS_DEFAULT;
  }

  const nowMs = Date.now();
  const trialEndMs = nowMs + trialDays * DAY_MS;
  const tenantId = `tenant-${nowMs}`;
  const tenantRef = doc(storeDb, 'tenants', tenantId);
  const cleanLegal = sanitizeText(input.legalName, 160);
  const cleanPhone = sanitizeText(input.phone, 40);
  const cleanAddress = sanitizeText(input.address, 300);
  const cleanGstin = sanitizeText(input.gstin, 40);
  const cleanOwner = sanitizeText(input.ownerName, 100, cleanName);
  const ownerEmail = sanitizeText(email, 160, `${uid}@pharmacyos.local`);

  const memRef = doc(storeDb, 'memberships', uid);
  const existingMem = await getDoc(memRef);
  if (existingMem.exists()) {
    throw new Error('This account already belongs to a pharmacy workspace.');
  }

  // Step 1: create tenant doc first so Firestore rules exist(/tenants/tenantId) checks succeed
  await setDoc(tenantRef, {
    ownerUid: uid,
    name: cleanName,
    legalName: cleanLegal,
    phone: cleanPhone,
    email: sanitizeText(email, 160),
    address: cleanAddress,
    gstin: cleanGstin,
    status: 'ACTIVE',
    todaySalesTotal: 0,
    todaySalesCount: 0,
    todaySalesDate: todayDateKey(nowMs),
    totalSalesCount: 0,
    lastActivityType: 'SETUP',
    lastActivityDetails: sanitizeText(`Registered store ${cleanName} (${trialDays}-day free trial)`, 300),
    lastActivityAt: serverTimestamp(),
    subscriptionStatus: trialDays === 0 ? 'EXPIRED' : 'TRIAL',
    subscriptionPlan: 'TRIAL',
    subscriptionFee: 0,
    trialEndsAt: trialEndMs,
    subscriptionExpiresAt: trialEndMs,
    lastPaymentAt: 0,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  });

  // Step 2: create membership, owner staff record, store settings & audit log
  const batch = writeBatch(storeDb);
  batch.set(memRef, {
    memberUid: uid,
    email: sanitizeText(email, 160),
    name: cleanOwner,
    role: 'OWNER',
    status: 'ACTIVE',
    tenantId,
    joinedAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  });

  batch.set(doc(tenantRef, 'staff', uid), {
    ownerUid: uid,
    tenantId,
    email: ownerEmail,
    name: cleanOwner,
    role: 'OWNER',
    status: 'ACTIVE',
    joinedAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  });

  batch.set(doc(tenantRef, 'settings', 'store'), {
    ownerUid: uid,
    storeName: cleanName,
    legalName: cleanLegal,
    phone: cleanPhone,
    email: sanitizeText(email, 160),
    address: cleanAddress,
    gstin: cleanGstin,
    invoicePrefix: 'INV',
    taxRate: 12,
    lowStockThreshold: 10,
    gstEnabled: true,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  });

  addAuditLogToBatch(batch, tenantId, uid, email, 'CREATE_PHARMACY', tenantId, `Created pharmacy workspace ${cleanName}`);
  await batch.commit();
  return tenantId;
}

// -------------------------------------------------------------
// REAL-TIME STORE LISTENERS (ALL OWNER-SCOPED)
// -------------------------------------------------------------
function listenTenantCollection<T>(
  tenantId: string,
  collectionName: string,
  mapper: (snap: Parameters<typeof mapProduct>[0]) => T,
  onData: (items: T[]) => void,
  onError?: (err: Error) => void,
  options?: { orderByField?: string; descending?: boolean; limitCount?: number },
): Unsubscribe {
  if (!db || !auth?.currentUser || !tenantId) return () => {};
  const constraints: QueryConstraint[] = [where('ownerUid', '==', auth.currentUser.uid)];
  if (options?.orderByField) {
    constraints.push(orderBy(options.orderByField, options.descending === false ? 'asc' : 'desc'));
  }
  if (options?.limitCount && options.limitCount > 0) {
    constraints.push(limit(options.limitCount));
  }
  const q = query(collection(db, 'tenants', tenantId, collectionName), ...constraints);
  return onSnapshot(
    q,
    (snap) => {
      onData(snap.docs.map((d) => mapper(d)));
    },
    (err) => onError?.(err),
  );
}

export function subscribeStoreData(
  tenantId: string,
  handlers: {
    onProducts: (v: Product[]) => void;
    onBatches: (v: Batch[]) => void;
    onSales: (v: Sale[]) => void;
    onPurchases: (v: Purchase[]) => void;
    onCustomers: (v: Customer[]) => void;
    onSuppliers: (v: Supplier[]) => void;
    onStaff: (v: Membership[]) => void;
    onSettings: (v: StoreSettings) => void;
    onAuditLogs: (v: AuditLog[]) => void;
    onCustomerPayments: (v: CustomerPayment[]) => void;
    onSupplierPayments: (v: SupplierPayment[]) => void;
    onSalesReturns: (v: SalesReturn[]) => void;
    onPurchaseReturns: (v: PurchaseReturn[]) => void;
  },
  onError?: (err: Error) => void,
): () => void {
  if (!db || !tenantId) return () => {};
  const unsubs: Unsubscribe[] = [
    listenTenantCollection(
      tenantId,
      'products',
      mapProduct,
      (list) => handlers.onProducts(list.sort((a, b) => a.name.toLowerCase().localeCompare(b.name.toLowerCase()))),
      onError,
    ),
    listenTenantCollection(tenantId, 'batches', mapBatch, handlers.onBatches, onError),
    listenTenantCollection(
      tenantId,
      'sales',
      mapSale,
      (list) => handlers.onSales(list.sort((a, b) => b.timestamp - a.timestamp)),
      onError,
      { orderByField: 'timestamp', descending: true, limitCount: 300 },
    ),
    listenTenantCollection(
      tenantId,
      'purchases',
      mapPurchase,
      (list) => handlers.onPurchases(list.sort((a, b) => b.timestamp - a.timestamp)),
      onError,
      { orderByField: 'timestamp', descending: true, limitCount: 300 },
    ),
    listenTenantCollection(
      tenantId,
      'customers',
      mapCustomer,
      (list) => handlers.onCustomers(list.sort((a, b) => a.name.toLowerCase().localeCompare(b.name.toLowerCase()))),
      onError,
    ),
    listenTenantCollection(
      tenantId,
      'suppliers',
      mapSupplier,
      (list) => handlers.onSuppliers(list.sort((a, b) => a.name.toLowerCase().localeCompare(b.name.toLowerCase()))),
      onError,
    ),
    listenTenantCollection(
      tenantId,
      'staff',
      mapMembership,
      (list) => handlers.onStaff(list.sort((a, b) => a.joinedAt - b.joinedAt)),
      onError,
    ),
    // audit_logs is lazy-subscribed via subscribeAuditLogs when Settings → Audit opens.
    listenTenantCollection(
      tenantId,
      'customer_payments',
      mapCustomerPayment,
      (list) => handlers.onCustomerPayments(list.sort((a, b) => b.timestamp - a.timestamp)),
      onError,
    ),
    listenTenantCollection(
      tenantId,
      'supplier_payments',
      mapSupplierPayment,
      (list) => handlers.onSupplierPayments(list.sort((a, b) => b.timestamp - a.timestamp)),
      onError,
    ),
    listenTenantCollection(
      tenantId,
      'sales_returns',
      mapSalesReturn,
      (list) => handlers.onSalesReturns(list.sort((a, b) => b.timestamp - a.timestamp)),
      onError,
    ),
    listenTenantCollection(
      tenantId,
      'purchase_returns',
      mapPurchaseReturn,
      (list) => handlers.onPurchaseReturns(list.sort((a, b) => b.timestamp - a.timestamp)),
      onError,
    ),
    onSnapshot(
      doc(db, 'tenants', tenantId, 'settings', 'store'),
      (snap) => handlers.onSettings(mapStoreSettings(snap)),
      (err) => onError?.(err),
    ),
  ];
  return () => unsubs.forEach((u) => u());
}

export function subscribeAuditLogs(
  tenantId: string,
  onData: (logs: AuditLog[]) => void,
  onError?: (err: Error) => void,
  limitCount = 100,
): Unsubscribe {
  return listenTenantCollection(
    tenantId,
    'audit_logs',
    mapAuditLog,
    (list) => onData(list.sort((a, b) => b.timestamp - a.timestamp)),
    onError,
    { orderByField: 'timestamp', descending: true, limitCount },
  );
}

export async function fetchOlderSales(
  tenantId: string,
  beforeTimestampMs: number,
  limitCount = 300,
): Promise<Sale[]> {
  const { uid, db: storeDb } = requireAuth();
  if (!tenantId) return [];
  const constraints: QueryConstraint[] = [
    where('ownerUid', '==', uid),
    orderBy('timestamp', 'desc'),
  ];
  if (beforeTimestampMs > 0) {
    constraints.push(startAfter(Timestamp.fromMillis(beforeTimestampMs)));
  }
  constraints.push(limit(clampInt(limitCount, 1, 500)));
  const snap = await getDocs(query(collection(storeDb, 'tenants', tenantId, 'sales'), ...constraints));
  return snap.docs.map(mapSale).sort((a, b) => b.timestamp - a.timestamp);
}

export async function fetchOlderPurchases(
  tenantId: string,
  beforeTimestampMs: number,
  limitCount = 300,
): Promise<Purchase[]> {
  const { uid, db: storeDb } = requireAuth();
  if (!tenantId) return [];
  const constraints: QueryConstraint[] = [
    where('ownerUid', '==', uid),
    orderBy('timestamp', 'desc'),
  ];
  if (beforeTimestampMs > 0) {
    constraints.push(startAfter(Timestamp.fromMillis(beforeTimestampMs)));
  }
  constraints.push(limit(clampInt(limitCount, 1, 500)));
  const snap = await getDocs(query(collection(storeDb, 'tenants', tenantId, 'purchases'), ...constraints));
  return snap.docs.map(mapPurchase).sort((a, b) => b.timestamp - a.timestamp);
}

export async function fetchUnpaidSalesForCustomer(
  tenantId: string,
  customerId: string,
  limitCount = 200,
): Promise<Sale[]> {
  const { uid, db: storeDb } = requireAuth();
  if (!tenantId || !customerId) return [];
  const snap = await getDocs(
    query(
      collection(storeDb, 'tenants', tenantId, 'sales'),
      where('ownerUid', '==', uid),
      where('customerId', '==', customerId),
      orderBy('timestamp', 'desc'),
      limit(clampInt(limitCount, 1, 500)),
    ),
  );
  return snap.docs
    .map(mapSale)
    .filter((s) => s.status === 'COMPLETED' && getSaleDueAmount(s) > 0.01)
    .sort((a, b) => b.timestamp - a.timestamp);
}

export async function fetchUnpaidPurchasesForSupplier(
  tenantId: string,
  supplierId: string,
  limitCount = 200,
): Promise<Purchase[]> {
  const { uid, db: storeDb } = requireAuth();
  if (!tenantId || !supplierId) return [];
  const snap = await getDocs(
    query(
      collection(storeDb, 'tenants', tenantId, 'purchases'),
      where('ownerUid', '==', uid),
      where('supplierId', '==', supplierId),
      orderBy('timestamp', 'desc'),
      limit(clampInt(limitCount, 1, 500)),
    ),
  );
  return snap.docs
    .map(mapPurchase)
    .filter((p) => p.outstanding > 0.01 && p.paymentStatus !== 'PAID')
    .sort((a, b) => b.timestamp - a.timestamp);
}

export function subscribeSubscriptionConfig(onData: (cfg: SubscriptionConfig) => void): Unsubscribe {
  if (!db) return () => {};
  return onSnapshot(
    doc(db, 'platform_config', 'subscription'),
    (snap) => onData(mapSubscriptionConfig(snap)),
    () => {},
  );
}

export function subscribeTenantPaymentProofs(
  uid: string,
  tenantId: string,
  onData: (proofs: PaymentProofRequest[]) => void,
): Unsubscribe {
  if (!db || !uid || !tenantId) return () => {};
  const q = query(collection(db, 'payment_proofs'), where('ownerUid', '==', uid));
  return onSnapshot(
    q,
    (snap) => {
      onData(
        snap.docs
          .map(mapPaymentProof)
          .filter((p) => p.tenantId === tenantId)
          .sort((a, b) => b.submittedAt - a.submittedAt),
      );
    },
    () => {},
  );
}

export function subscribeStoreSupport(
  uid: string,
  tenantId: string,
  onThread: (t: SupportThread | null) => void,
  onMessages: (msgs: SupportMessage[]) => void,
): () => void {
  if (!db || !uid || !tenantId) return () => {};
  const u1 = onSnapshot(
    doc(db, 'support_threads', tenantId),
    (snap) => onThread(mapSupportThread(snap)),
    () => onThread(null),
  );
  const q = query(
    collection(db, 'support_threads', tenantId, 'messages'),
    where('ownerUid', '==', uid),
  );
  const u2 = onSnapshot(
    q,
    (snap) => onMessages(snap.docs.map(mapSupportMessage).sort((a, b) => a.createdAt - b.createdAt)),
    () => onMessages([]),
  );
  return () => {
    u1();
    u2();
  };
}

// -------------------------------------------------------------
// POS BILLING, INVENTORY, PURCHASES, KHATA, RETURNS
// -------------------------------------------------------------
export interface CartSaleLineInput {
  batchId: string;
  batchNumber: string;
  mfgDate?: number;
  expiryDate?: number;
  productId: string;
  productName: string;
  hsnCode: string;
  unit?: string;
  gstRate: number;
  quantity: number;
  mrp?: number;
  price: number;
  discountPercent?: number;
}

export async function createSaleBill(input: {
  tenantId: string;
  customerId?: string;
  customerName: string;
  customerContactPerson?: string;
  customerPhone?: string;
  customerAddress?: string;
  customerGstin?: string;
  customerDlNo?: string;
  placeOfSupply?: string;
  items: CartSaleLineInput[];
  paymentMethod: string;
  amountPaid: number;
  taxType: GstTaxType;
  invoicePrefix?: string;
}): Promise<{
  saleId: string;
  customerId: string;
  invoiceNumber: string;
  totalAmount: number;
  totalDiscount: number;
}> {
  const { uid, email, db: storeDb } = requireAuth();
  if (!input.tenantId || input.items.length === 0) {
    throw new Error('Add at least one medicine to generate a bill.');
  }
  const tenantRef = doc(storeDb, 'tenants', input.tenantId);
  const saleRef = doc(collection(tenantRef, 'sales'));
  const prefix = sanitizeText(input.invoicePrefix, 10, 'INV').toUpperCase();
  const invoiceNumber = `${prefix}-${String(Date.now()).slice(-6)}`;
  const taxType = resolveTaxType(input.taxType);

  const batchDeductions = new Map<string, number>();
  const productDeductions = new Map<string, number>();
  const rawItems = input.items.slice(0, 100);
  for (const it of rawItems) {
    const q = Math.max(1, Math.trunc(it.quantity));
    if (it.batchId) batchDeductions.set(it.batchId, (batchDeductions.get(it.batchId) || 0) + q);
    if (it.productId) productDeductions.set(it.productId, (productDeductions.get(it.productId) || 0) + q);
  }

  const [tenantSnap, batchSnaps, prodSnaps, custSnap] = await Promise.all([
    getDoc(tenantRef),
    Promise.all(Array.from(batchDeductions.keys()).map((bId) => getDoc(doc(tenantRef, 'batches', bId)))),
    Promise.all(Array.from(productDeductions.keys()).map((pId) => getDoc(doc(tenantRef, 'products', pId)))),
    input.customerId ? getDoc(doc(tenantRef, 'customers', input.customerId)) : Promise.resolve(null),
  ]);

  const batchMap = new Map(batchSnaps.map((s) => [s.id, s]));
  const prodMap = new Map(prodSnaps.map((s) => [s.id, s]));
  const lines: ReturnType<typeof calculateInclusiveLine>[] = [];
  let totalDiscount = 0;

  const sanitizedItems = rawItems.map((it) => {
    const prodSnap = prodMap.get(it.productId);
    const batchSnap = batchMap.get(it.batchId);
    const qty = Math.max(1, Math.trunc(it.quantity));
    const unitPrice = Math.max(0, it.price);
    const mrp = cleanMoney(it.mrp && it.mrp > 0 ? it.mrp : unitPrice);
    const discPct = clampNumber(it.discountPercent ?? 0, 0, 100);
    const rawGross = cleanMoney(qty * unitPrice);
    const discAmt = cleanMoney((rawGross * discPct) / 100);
    totalDiscount = cleanMoney(totalDiscount + discAmt);
    const lineGross = cleanMoney(Math.max(0, rawGross - discAmt));
    const hsn = sanitizeHsn(it.hsnCode || (prodSnap?.get('hsnCode') as string) || '') || '3004';
    const gstRate = clampNumber(it.gstRate ?? (prodSnap?.get('taxRate') as number) ?? 12, 0, 100);
    const bd = calculateInclusiveLine(lineGross, gstRate, qty, hsn, taxType);
    lines.push(bd);

    const mfgMs = Math.max(0, Math.trunc(it.mfgDate || Number(batchSnap?.get('mfgDate') || 0)));
    const expMs = Math.max(0, Math.trunc(it.expiryDate || Number(batchSnap?.get('expiryDate') || 0)));
    const unitStr = sanitizeText(it.unit || (prodSnap?.get('unit') as string) || '', 30);

    const out: Record<string, unknown> = {
      batchId: it.batchId,
      productId: it.productId,
      hsnCode: bd.hsnCode,
      gstRate: bd.gstRate,
      quantity: qty,
      mrp,
      price: cleanMoney(unitPrice),
      discountPercent: cleanMoney(discPct),
      discountAmount: discAmt,
      taxableAmount: bd.taxableAmount,
      cgstAmount: bd.cgstAmount,
      sgstAmount: bd.sgstAmount,
      igstAmount: bd.igstAmount,
      taxAmount: bd.taxAmount,
      subtotal: bd.grossAmount,
    };
    if (mfgMs > 0) out.mfgDate = mfgMs;
    if (expMs > 0) out.expiryDate = expMs;
    if (unitStr) out.unit = unitStr;
    if (it.batchNumber) out.batchNumber = sanitizeText(it.batchNumber, 80);
    const pName = sanitizeText(it.productName || (prodSnap?.get('name') as string), 160);
    if (pName) out.productName = pName;
    return out;
  });

  const totals = summarizeGstLines(lines, taxType);
  const totalAmount = totals.grossTotal;
  const cleanPaid = cleanMoney(Math.min(totalAmount, Math.max(0, input.amountPaid)));
  const due = cleanMoney(Math.max(0, totalAmount - cleanPaid));
  const cleanCustomerName = sanitizeText(input.customerName, 140, 'Walk-in Customer');

  const rawInputPhone = sanitizeText(input.customerPhone || '', 40);
  let resolvedCustomerSnap = custSnap && custSnap.exists() ? custSnap : null;
  let resolvedCustomerId = resolvedCustomerSnap ? resolvedCustomerSnap.id : '';
  if (!resolvedCustomerSnap && due > 0.01 && rawInputPhone) {
    const phoneSnap = await getDocs(
      query(
        collection(tenantRef, 'customers'),
        where('ownerUid', '==', uid),
        where('phone', '==', rawInputPhone),
        limit(1),
      ),
    );
    const matched = phoneSnap.docs[0];
    if (matched) {
      resolvedCustomerSnap = matched;
      resolvedCustomerId = matched.id;
    }
  }

  const cPerson = sanitizeText(input.customerContactPerson || (resolvedCustomerSnap?.get('contactPerson') as string) || '', 120);
  const cPhone = sanitizeText(rawInputPhone || (resolvedCustomerSnap?.get('phone') as string) || '', 40);
  const cAddress = sanitizeText(input.customerAddress || (resolvedCustomerSnap?.get('address') as string) || '', 300);
  const cGstin = sanitizeText(input.customerGstin || (resolvedCustomerSnap?.get('gstin') as string) || '', 40);
  const cDlNo = sanitizeText(input.customerDlNo || (resolvedCustomerSnap?.get('drugLicenseNumber') as string) || '', 80);
  const pos = sanitizeText(input.placeOfSupply || (resolvedCustomerSnap?.get('placeOfSupply') as string) || '', 80);

  const batch = writeBatch(storeDb);
  for (const snap of batchSnaps) {
    if (snap.exists()) {
      const deduct = batchDeductions.get(snap.id) || 0;
      const curQty = Number(snap.get('quantity') || 0);
      batch.update(snap.ref, {
        quantity: Math.max(0, curQty - deduct),
        updatedAt: serverTimestamp(),
      });
    }
  }
  for (const snap of prodSnaps) {
    if (snap.exists()) {
      const deduct = productDeductions.get(snap.id) || 0;
      const curStock = Number(snap.get('totalStock') || 0);
      batch.update(snap.ref, {
        totalStock: Math.max(0, curStock - deduct),
        updatedAt: serverTimestamp(),
      });
    }
  }

  if (due > 0.01) {
    if (resolvedCustomerSnap && resolvedCustomerSnap.exists()) {
      const curBal = Number(resolvedCustomerSnap.get('balance') || 0);
      batch.update(resolvedCustomerSnap.ref, {
        balance: cleanMoney(curBal + due),
        updatedAt: serverTimestamp(),
      });
    } else {
      const autoCustRef = doc(collection(tenantRef, 'customers'));
      resolvedCustomerId = autoCustRef.id;
      batch.set(autoCustRef, {
        ownerUid: uid,
        name: sanitizeText(cleanCustomerName, 120, 'Walk-in Customer'),
        contactPerson: cPerson,
        phone: cPhone,
        email: '',
        address: cAddress,
        gstin: cGstin.toUpperCase(),
        drugLicenseNumber: cDlNo.toUpperCase(),
        placeOfSupply: pos,
        balance: due,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
    }
  }

  const salePayload: Record<string, unknown> = {
    ownerUid: uid,
    invoiceNumber,
    customerName: cleanCustomerName,
    items: sanitizedItems,
    taxType: totals.taxType,
    taxableAmount: totals.taxableTotal,
    totalDiscount,
    cgstAmount: totals.cgstTotal,
    sgstAmount: totals.sgstTotal,
    igstAmount: totals.igstTotal,
    totalTax: totals.taxTotal,
    totalAmount,
    amountPaid: cleanPaid,
    paymentMethod: sanitizeText(input.paymentMethod, 40, 'Cash'),
    status: 'COMPLETED',
    timestamp: serverTimestamp(),
    updatedAt: serverTimestamp(),
  };
  if (resolvedCustomerId) salePayload.customerId = resolvedCustomerId;
  if (cPerson) salePayload.customerContactPerson = cPerson;
  if (cPhone) salePayload.customerPhone = cPhone;
  if (cAddress) salePayload.customerAddress = cAddress;
  if (cGstin) salePayload.customerGstin = cGstin;
  if (cDlNo) salePayload.customerDlNo = cDlNo;
  if (pos) salePayload.placeOfSupply = pos;
  if (email) salePayload.createdBy = sanitizeText(email, 160);
  batch.set(saleRef, salePayload);

  addAuditLogToBatch(
    batch,
    input.tenantId,
    uid,
    email,
    'CREATE_SALE',
    saleRef.id,
    `Generated invoice ${invoiceNumber} for ${cleanCustomerName} (₹${totalAmount.toFixed(2)})`,
  );

  const todayKey = todayDateKey();
  const storedDate = String(tenantSnap.get('todaySalesDate') || '');
  const prevTodayTotal = storedDate === todayKey ? Number(tenantSnap.get('todaySalesTotal') || 0) : 0;
  const prevTodayCount = storedDate === todayKey ? Number(tenantSnap.get('todaySalesCount') || 0) : 0;
  const prevTotalSalesCount = Number(tenantSnap.get('totalSalesCount') || 0);

  batch.update(tenantRef, {
    todaySalesTotal: cleanMoney(prevTodayTotal + totalAmount),
    todaySalesCount: prevTodayCount + 1,
    todaySalesDate: todayKey,
    totalSalesCount: prevTotalSalesCount + 1,
    lastSaleAt: serverTimestamp(),
    lastActivityType: 'BILLING',
    lastActivityDetails: sanitizeText(`Invoice ${invoiceNumber} • ₹${Math.round(totalAmount)} (${cleanCustomerName})`, 300),
    lastActivityAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  });

  await batch.commit();
  return { saleId: saleRef.id, customerId: resolvedCustomerId, invoiceNumber, totalAmount, totalDiscount };
}

export interface PurchaseLineInput {
  productId: string;
  productName: string;
  hsnCode: string;
  unit?: string;
  gstRate: number;
  batchNumber: string;
  mfgDate?: number;
  expiryDate: number;
  quantity: number;
  mrp?: number;
  purchasePrice: number;
  sellingPrice: number;
  discountPercent?: number;
}

export async function createPurchaseBill(input: {
  tenantId: string;
  supplierId?: string;
  supplierName: string;
  supplierContactPerson?: string;
  supplierPhone?: string;
  supplierAddress?: string;
  supplierGstin?: string;
  supplierDlNo?: string;
  placeOfSupply?: string;
  invoiceNumber: string;
  purchaseDate: number;
  items: PurchaseLineInput[];
  amountPaid: number;
  paymentMethod: string;
  taxType: GstTaxType;
}): Promise<{
  purchaseId: string;
  supplierId: string;
  invoiceNumber: string;
  totalAmount: number;
  totalDiscount: number;
}> {
  const { uid, email, db: storeDb } = requireAuth();
  if (!input.tenantId || input.items.length === 0) {
    throw new Error('Add at least one medicine line to record purchase.');
  }
  const tenantRef = doc(storeDb, 'tenants', input.tenantId);
  const purchaseRef = doc(collection(tenantRef, 'purchases'));
  const taxType = resolveTaxType(input.taxType);
  const rawItems = input.items.slice(0, 100);

  const productAdds = new Map<string, number>();
  for (const it of rawItems) {
    const q = Math.max(1, Math.trunc(it.quantity));
    if (it.productId) productAdds.set(it.productId, (productAdds.get(it.productId) || 0) + q);
  }

  const [prodSnaps, suppSnap] = await Promise.all([
    Promise.all(Array.from(productAdds.keys()).map((pId) => getDoc(doc(tenantRef, 'products', pId)))),
    input.supplierId ? getDoc(doc(tenantRef, 'suppliers', input.supplierId)) : Promise.resolve(null),
  ]);
  const prodMap = new Map(prodSnaps.map((s) => [s.id, s]));

  const lines: ReturnType<typeof calculateInclusiveLine>[] = [];
  const newBatches: Array<Record<string, unknown>> = [];
  let totalDiscount = 0;

  const sanitizedItems = rawItems.map((it) => {
    const prodSnap = prodMap.get(it.productId);
    const qty = Math.max(1, Math.trunc(it.quantity));
    const purchasePrice = Math.max(0, it.purchasePrice);
    const sellingPrice = Math.max(0, it.sellingPrice || purchasePrice * 1.25);
    const mrp = cleanMoney(it.mrp && it.mrp > 0 ? it.mrp : sellingPrice);
    const discPct = clampNumber(it.discountPercent ?? 0, 0, 100);
    const batchNo = sanitizeText(it.batchNumber, 80, `BAT-${String(Date.now()).slice(-4)}`);
    const mfg = Math.max(0, Math.trunc(it.mfgDate || 0));
    const expiry = Math.max(0, Math.trunc(it.expiryDate || Date.now() + 365 * DAY_MS));
    const rawGross = cleanMoney(qty * purchasePrice);
    const discAmt = cleanMoney((rawGross * discPct) / 100);
    totalDiscount = cleanMoney(totalDiscount + discAmt);
    const lineGross = cleanMoney(Math.max(0, rawGross - discAmt));
    const hsn = sanitizeHsn(it.hsnCode || (prodSnap?.get('hsnCode') as string) || '') || '3004';
    const gstRate = clampNumber(it.gstRate ?? (prodSnap?.get('taxRate') as number) ?? 12, 0, 100);
    const bd = calculateInclusiveLine(lineGross, gstRate, qty, hsn, taxType);
    const unitStr = sanitizeText(it.unit || (prodSnap?.get('unit') as string) || '', 30);
    lines.push(bd);

    if (it.productId) {
      const bObj: Record<string, unknown> = {
        ownerUid: uid,
        productId: it.productId,
        batchNumber: batchNo,
        expiryDate: expiry,
        purchasePrice: cleanMoney(purchasePrice),
        sellingPrice: cleanMoney(sellingPrice),
        quantity: qty,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      };
      if (mfg > 0) bObj.mfgDate = mfg;
      newBatches.push(bObj);
    }

    const row: Record<string, unknown> = {
      productId: it.productId,
      batchNumber: batchNo,
      expiryDate: expiry,
      hsnCode: bd.hsnCode,
      gstRate: bd.gstRate,
      quantity: qty,
      mrp,
      purchasePrice: cleanMoney(purchasePrice),
      sellingPrice: cleanMoney(sellingPrice),
      discountPercent: cleanMoney(discPct),
      discountAmount: discAmt,
      taxableAmount: bd.taxableAmount,
      cgstAmount: bd.cgstAmount,
      sgstAmount: bd.sgstAmount,
      igstAmount: bd.igstAmount,
      taxAmount: bd.taxAmount,
      subtotal: bd.grossAmount,
    };
    if (mfg > 0) row.mfgDate = mfg;
    if (unitStr) row.unit = unitStr;
    const pName = sanitizeText(it.productName || (prodSnap?.get('name') as string), 160);
    if (pName) row.productName = pName;
    return row;
  });

  const totals = summarizeGstLines(lines, taxType);
  const totalAmount = totals.grossTotal;
  const cleanPaid = cleanMoney(Math.min(totalAmount, input.amountPaid));
  const outstanding = cleanMoney(Math.max(0, totalAmount - cleanPaid));
  const paymentStatus = outstanding <= 0 ? 'PAID' : cleanPaid > 0 ? 'PARTIAL' : 'UNPAID';

  const cleanInvoice = sanitizeText(input.invoiceNumber, 80, `SUP-${String(Date.now()).slice(-6)}`);
  const cleanSuppName = sanitizeText(input.supplierName, 140, 'General Supplier');

  let resolvedSuppSnap = suppSnap && suppSnap.exists() ? suppSnap : null;
  let resolvedSuppId = resolvedSuppSnap ? resolvedSuppSnap.id : sanitizeText(input.supplierId, 128);
  if (!resolvedSuppId && outstanding > 0.01) {
    const existingSupps = await getDocs(query(collection(tenantRef, 'suppliers'), where('ownerUid', '==', uid)));
    const matched = existingSupps.docs.find(
      (d) => String(d.get('name') || '').trim().toLowerCase() === cleanSuppName.toLowerCase(),
    );
    if (matched) {
      resolvedSuppSnap = matched;
      resolvedSuppId = matched.id;
    }
  }

  const sPerson = sanitizeText(input.supplierContactPerson || (resolvedSuppSnap?.get('contactPerson') as string) || '', 120);
  const sPhone = sanitizeText(input.supplierPhone || (resolvedSuppSnap?.get('phone') as string) || '', 40);
  const sAddress = sanitizeText(input.supplierAddress || (resolvedSuppSnap?.get('address') as string) || '', 300);
  const sGstin = sanitizeText(input.supplierGstin || (resolvedSuppSnap?.get('gstin') as string) || '', 40);
  const sDlNo = sanitizeText(input.supplierDlNo || (resolvedSuppSnap?.get('drugLicenseNumber') as string) || '', 80);
  const pos = sanitizeText(input.placeOfSupply || (resolvedSuppSnap?.get('placeOfSupply') as string) || '', 80);

  const batch = writeBatch(storeDb);
  for (const bPayload of newBatches) {
    batch.set(doc(collection(tenantRef, 'batches')), bPayload);
  }
  for (const snap of prodSnaps) {
    if (snap.exists()) {
      const add = productAdds.get(snap.id) || 0;
      const curStock = Number(snap.get('totalStock') || 0);
      batch.update(snap.ref, {
        totalStock: curStock + add,
        updatedAt: serverTimestamp(),
      });
    }
  }

  if (outstanding > 0.01) {
    if (resolvedSuppSnap && resolvedSuppSnap.exists()) {
      const curBal = Number(resolvedSuppSnap.get('balance') || 0);
      batch.update(resolvedSuppSnap.ref, {
        balance: cleanMoney(curBal + outstanding),
        updatedAt: serverTimestamp(),
      });
    } else {
      const autoSuppRef = doc(collection(tenantRef, 'suppliers'));
      resolvedSuppId = autoSuppRef.id;
      batch.set(autoSuppRef, {
        ownerUid: uid,
        name: sanitizeText(cleanSuppName, 140, 'General Supplier'),
        contactPerson: sPerson,
        phone: sPhone,
        email: '',
        address: sAddress,
        gstin: sGstin.toUpperCase(),
        drugLicenseNumber: sDlNo.toUpperCase(),
        placeOfSupply: pos,
        balance: outstanding,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
    }
  }

  const purchasePayload: Record<string, unknown> = {
    ownerUid: uid,
    invoiceNumber: cleanInvoice,
    supplierName: cleanSuppName,
    purchaseDate: Math.max(0, input.purchaseDate || Date.now()),
    items: sanitizedItems,
    taxType: totals.taxType,
    taxableAmount: totals.taxableTotal,
    totalDiscount,
    cgstAmount: totals.cgstTotal,
    sgstAmount: totals.sgstTotal,
    igstAmount: totals.igstTotal,
    totalTax: totals.taxTotal,
    totalAmount,
    amountPaid: cleanPaid,
    outstanding,
    paymentStatus,
    paymentMethod: sanitizeText(input.paymentMethod, 40, paymentStatus === 'UNPAID' ? 'Credit (Udhar)' : 'Bank Transfer'),
    timestamp: serverTimestamp(),
    updatedAt: serverTimestamp(),
  };
  if (resolvedSuppId) purchasePayload.supplierId = resolvedSuppId;
  if (sPerson) purchasePayload.supplierContactPerson = sPerson;
  if (sPhone) purchasePayload.supplierPhone = sPhone;
  if (sAddress) purchasePayload.supplierAddress = sAddress;
  if (sGstin) purchasePayload.supplierGstin = sGstin;
  if (sDlNo) purchasePayload.supplierDlNo = sDlNo;
  if (pos) purchasePayload.placeOfSupply = pos;
  if (email) purchasePayload.createdBy = sanitizeText(email, 160);
  batch.set(purchaseRef, purchasePayload);

  const details = `Recorded inward stock bill ${cleanInvoice} from ${cleanSuppName} (₹${totalAmount.toFixed(2)}, ${paymentStatus})`;
  addAuditLogToBatch(batch, input.tenantId, uid, email, 'CREATE_PURCHASE', purchaseRef.id, details);
  appendTenantActivityToBatch(batch, input.tenantId, 'PURCHASE', details);
  await batch.commit();
  return { purchaseId: purchaseRef.id, supplierId: resolvedSuppId, invoiceNumber: cleanInvoice, totalAmount, totalDiscount };
}

export async function createProductRecord(input: {
  tenantId: string;
  name: string;
  code: string;
  hsnCode: string;
  genericName: string;
  category: string;
  manufacturer: string;
  unit: string;
  purchasePrice: number;
  sellingPrice: number;
  reorderLevel: number;
  taxRate: number;
}): Promise<string> {
  const { uid, email, db: storeDb } = requireAuth();
  const cleanName = sanitizeText(input.name, 160);
  if (!cleanName) throw new Error('Medicine name is required.');
  const cleanCode = sanitizeText(input.code, 60, `MED-${Math.floor(200 + Math.random() * 800)}`);
  const cleanHsn = sanitizeHsn(input.hsnCode) || '3004';
  const tenantRef = doc(storeDb, 'tenants', input.tenantId);
  const docRef = doc(collection(tenantRef, 'products'));

  const batch = writeBatch(storeDb);
  batch.set(docRef, {
    ownerUid: uid,
    name: cleanName,
    code: cleanCode,
    hsnCode: cleanHsn,
    genericName: sanitizeText(input.genericName, 200),
    category: sanitizeText(input.category, 80, 'Tablets'),
    manufacturer: sanitizeText(input.manufacturer, 120),
    unit: sanitizeText(input.unit, 60, 'Strip of 10'),
    purchasePrice: Math.max(0, input.purchasePrice),
    sellingPrice: Math.max(0, input.sellingPrice),
    reorderLevel: clampInt(input.reorderLevel, 0, 100000),
    taxRate: clampNumber(input.taxRate, 0, 100),
    totalStock: 0,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  });
  const details = `Added product ${cleanName} (${cleanCode} · HSN ${cleanHsn})`;
  addAuditLogToBatch(batch, input.tenantId, uid, email, 'CREATE_PRODUCT', docRef.id, details);
  appendTenantActivityToBatch(batch, input.tenantId, 'STOCK', details);
  await batch.commit();
  return docRef.id;
}

export async function updateProductRecord(input: {
  tenantId: string;
  productId: string;
  name: string;
  code: string;
  hsnCode: string;
  genericName: string;
  category: string;
  manufacturer: string;
  unit: string;
  purchasePrice: number;
  sellingPrice: number;
  reorderLevel: number;
  taxRate: number;
}): Promise<void> {
  const { db: storeDb } = requireAuth();
  const cleanName = sanitizeText(input.name, 160);
  if (!input.productId || !cleanName) throw new Error('Product ID and name required.');
  await updateDoc(doc(storeDb, 'tenants', input.tenantId, 'products', input.productId), {
    name: cleanName,
    code: sanitizeText(input.code, 60),
    hsnCode: sanitizeHsn(input.hsnCode) || '3004',
    genericName: sanitizeText(input.genericName, 200),
    category: sanitizeText(input.category, 80, 'Tablets'),
    manufacturer: sanitizeText(input.manufacturer, 120),
    unit: sanitizeText(input.unit, 60, 'Strip of 10'),
    purchasePrice: Math.max(0, input.purchasePrice),
    sellingPrice: Math.max(0, input.sellingPrice),
    reorderLevel: clampInt(input.reorderLevel, 0, 100000),
    taxRate: clampNumber(input.taxRate, 0, 100),
    updatedAt: serverTimestamp(),
  });
}

export async function createBatchRecord(input: {
  tenantId: string;
  productId: string;
  batchNumber: string;
  mfgDate?: number;
  expiryDate: number;
  purchasePrice: number;
  sellingPrice: number;
  quantity: number;
}): Promise<string> {
  const { uid, email, db: storeDb } = requireAuth();
  if (!input.productId) throw new Error('Select a medicine first.');
  const tenantRef = doc(storeDb, 'tenants', input.tenantId);
  const batchRef = doc(collection(tenantRef, 'batches'));
  const prodRef = doc(tenantRef, 'products', input.productId);
  const prodSnap = await getDoc(prodRef);

  const cleanBatchNo = sanitizeText(input.batchNumber, 80, `BAT-${String(Date.now()).slice(-4)}`);
  const cleanQty = clampInt(input.quantity, 0, 10_000_000);
  const mfgMs = Math.max(0, Math.trunc(input.mfgDate || 0));

  const batchPayload: Record<string, unknown> = {
    ownerUid: uid,
    productId: input.productId,
    batchNumber: cleanBatchNo,
    expiryDate: Math.max(0, Math.trunc(input.expiryDate)),
    purchasePrice: Math.max(0, input.purchasePrice),
    sellingPrice: Math.max(0, input.sellingPrice),
    quantity: cleanQty,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  };
  if (mfgMs > 0) batchPayload.mfgDate = mfgMs;

  const batch = writeBatch(storeDb);
  batch.set(batchRef, batchPayload);
  if (prodSnap.exists()) {
    const curStock = Number(prodSnap.get('totalStock') || 0);
    batch.update(prodRef, { totalStock: curStock + cleanQty, updatedAt: serverTimestamp() });
  }
  const details = `Added batch ${cleanBatchNo} (+${cleanQty} units)`;
  addAuditLogToBatch(batch, input.tenantId, uid, email, 'CREATE_BATCH', batchRef.id, details);
  appendTenantActivityToBatch(batch, input.tenantId, 'STOCK', details);
  await batch.commit();
  return batchRef.id;
}

export async function adjustBatchStock(input: {
  tenantId: string;
  productId: string;
  batchId: string;
  quantityChange: number;
  reason: string;
}): Promise<void> {
  const { uid, email, db: storeDb } = requireAuth();
  const tenantRef = doc(storeDb, 'tenants', input.tenantId);
  const batchDocRef: DocumentReference | null = input.batchId ? doc(tenantRef, 'batches', input.batchId) : null;
  const prodDocRef: DocumentReference | null = input.productId ? doc(tenantRef, 'products', input.productId) : null;
  const [batchSnap, prodSnap] = await Promise.all([
    batchDocRef ? getDoc(batchDocRef) : Promise.resolve(null),
    prodDocRef ? getDoc(prodDocRef) : Promise.resolve(null),
  ]);

  const batch = writeBatch(storeDb);
  if (batchDocRef && batchSnap?.exists()) {
    const cur = Number(batchSnap.get('quantity') || 0);
    batch.update(batchDocRef, {
      quantity: Math.max(0, cur + Math.trunc(input.quantityChange)),
      updatedAt: serverTimestamp(),
    });
  }
  if (prodDocRef && prodSnap?.exists()) {
    const cur = Number(prodSnap.get('totalStock') || 0);
    batch.update(prodDocRef, {
      totalStock: Math.max(0, cur + Math.trunc(input.quantityChange)),
      updatedAt: serverTimestamp(),
    });
  }
  const pName = String(prodSnap?.get('name') || input.productId);
  const details = `Adjusted ${pName} by ${input.quantityChange} (${sanitizeText(input.reason, 160, 'Manual adjustment')})`;
  addAuditLogToBatch(batch, input.tenantId, uid, email, 'STOCK_ADJUSTMENT', input.productId || input.batchId, details);
  appendTenantActivityToBatch(batch, input.tenantId, 'STOCK', details);
  await batch.commit();
}

export async function addCustomerRecord(input: {
  tenantId: string;
  name: string;
  contactPerson?: string;
  phone: string;
  email: string;
  address: string;
  gstin?: string;
  drugLicenseNumber?: string;
  placeOfSupply?: string;
}): Promise<string> {
  const { uid, email, db: storeDb } = requireAuth();
  const cleanName = sanitizeText(input.name, 120);
  if (!cleanName) throw new Error('Customer name is required.');
  const tenantRef = doc(storeDb, 'tenants', input.tenantId);
  const custRef = doc(collection(tenantRef, 'customers'));
  const batch = writeBatch(storeDb);
  batch.set(custRef, {
    ownerUid: uid,
    name: cleanName,
    contactPerson: sanitizeText(input.contactPerson, 120),
    phone: sanitizeText(input.phone, 40),
    email: sanitizeText(input.email, 160),
    address: sanitizeText(input.address, 300),
    gstin: sanitizeText(input.gstin, 40).toUpperCase(),
    drugLicenseNumber: sanitizeText(input.drugLicenseNumber, 80).toUpperCase(),
    placeOfSupply: sanitizeText(input.placeOfSupply, 80),
    balance: 0,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  });
  const details = `Registered customer ${cleanName}`;
  addAuditLogToBatch(batch, input.tenantId, uid, email, 'ADD_CUSTOMER', custRef.id, details);
  appendTenantActivityToBatch(batch, input.tenantId, 'KHATA', details);
  await batch.commit();
  return custRef.id;
}

export async function updateCustomerRecord(input: {
  tenantId: string;
  customerId: string;
  name: string;
  contactPerson?: string;
  phone: string;
  email: string;
  address: string;
  gstin?: string;
  drugLicenseNumber?: string;
  placeOfSupply?: string;
}): Promise<void> {
  const { db: storeDb } = requireAuth();
  const cleanName = sanitizeText(input.name, 120);
  if (!input.customerId || !cleanName) throw new Error('Customer name is required.');
  await updateDoc(doc(storeDb, 'tenants', input.tenantId, 'customers', input.customerId), {
    name: cleanName,
    contactPerson: sanitizeText(input.contactPerson, 120),
    phone: sanitizeText(input.phone, 40),
    email: sanitizeText(input.email, 160),
    address: sanitizeText(input.address, 300),
    gstin: sanitizeText(input.gstin, 40).toUpperCase(),
    drugLicenseNumber: sanitizeText(input.drugLicenseNumber, 80).toUpperCase(),
    placeOfSupply: sanitizeText(input.placeOfSupply, 80),
    updatedAt: serverTimestamp(),
  });
}

export async function recordCustomerPaymentTx(input: {
  tenantId: string;
  customerId?: string;
  customerName: string;
  customerPhone?: string;
  saleId?: string;
  amount: number;
  paymentMethod: string;
  reference: string;
}): Promise<void> {
  const { uid, email, db: storeDb } = requireAuth();
  const cleanAmount = cleanMoney(input.amount);
  if (cleanAmount <= 0) throw new Error('Enter a positive payment amount.');
  const tenantRef = doc(storeDb, 'tenants', input.tenantId);
  const payRef = doc(collection(tenantRef, 'customer_payments'));

  // Scoped reads: direct saleId fetch + single customer fetch + customerId-indexed sales query.
  const targetSaleDoc = input.saleId
    ? await getDoc(doc(tenantRef, 'sales', input.saleId)).then((s) => (s.exists() ? s : null))
    : null;
  const seedCustId = sanitizeText(
    input.customerId || String(targetSaleDoc?.get('customerId') || ''),
    128,
  );
  const cleanName = sanitizeText(
    input.customerName || String(targetSaleDoc?.get('customerName') || ''),
    140,
    'Walk-in Customer',
  );
  const cleanPhone = sanitizeText(
    input.customerPhone || String(targetSaleDoc?.get('customerPhone') || ''),
    40,
  );

  let custSnap = seedCustId
    ? await getDoc(doc(tenantRef, 'customers', seedCustId)).then((s) => (s.exists() ? s : null))
    : null;
  if (!custSnap && cleanPhone) {
    const phoneCustSnap = await getDocs(
      query(
        collection(tenantRef, 'customers'),
        where('ownerUid', '==', uid),
        where('phone', '==', cleanPhone),
        limit(1),
      ),
    );
    custSnap = phoneCustSnap.docs[0] || null;
  }

  const targetCustomerRef = custSnap ? custSnap.ref : doc(collection(tenantRef, 'customers'));
  const resolvedCustId = targetCustomerRef.id;
  const resolvedCustPhone = sanitizeText(
    String(custSnap?.get('phone') || '') || cleanPhone,
    40,
  );
  const knownCustomerIds = custSnap ? new Set([custSnap.id]) : new Set<string>();

  const scopedSalesMap = new Map<string, typeof targetSaleDoc extends infer _ ? NonNullable<typeof targetSaleDoc> : never>();
  if (targetSaleDoc && String(targetSaleDoc.get('status') || 'COMPLETED') === 'COMPLETED') {
    scopedSalesMap.set(targetSaleDoc.id, targetSaleDoc);
  }
  if (custSnap) {
    const linkedSnap = await getDocs(
      query(
        collection(tenantRef, 'sales'),
        where('ownerUid', '==', uid),
        where('customerId', '==', custSnap.id),
        orderBy('timestamp', 'desc'),
        limit(200),
      ),
    );
    for (const d of linkedSnap.docs) {
      if (String(d.get('status') || 'COMPLETED') === 'COMPLETED') {
        scopedSalesMap.set(d.id, d);
      }
    }
  } else if (!targetSaleDoc && cleanPhone) {
    const phoneSalesSnap = await getDocs(
      query(
        collection(tenantRef, 'sales'),
        where('ownerUid', '==', uid),
        where('customerPhone', '==', cleanPhone),
        limit(50),
      ),
    );
    for (const d of phoneSalesSnap.docs) {
      if (String(d.get('status') || 'COMPLETED') === 'COMPLETED') {
        scopedSalesMap.set(d.id, d);
      }
    }
  }

  const candidateSalesDocs = Array.from(scopedSalesMap.values()).filter((d) => {
    if (input.saleId && d.id === input.saleId) return true;
    const cid = String(d.get('customerId') || '').trim();
    if (cid && cid === resolvedCustId) return true;
    return doesSaleMatchCustomer(
      {
        customerId: cid,
        customerName: String(d.get('customerName') || ''),
        customerPhone: String(d.get('customerPhone') || ''),
      },
      { id: resolvedCustId, name: cleanName, phone: resolvedCustPhone },
      knownCustomerIds,
    );
  });

  const currentStoredBalance = custSnap ? cleanMoney(Number(custSnap.get('balance') || 0)) : 0;
  const allocation = planCustomerPaymentAllocation({
    paymentAmount: cleanAmount,
    targetSaleId: input.saleId || null,
    currentStoredBalance,
    candidateSales: candidateSalesDocs.map((d) => {
      const existingCustId = String(d.get('customerId') || '').trim();
      const rawTs = d.get('timestamp');
      const timestampMs =
        typeof rawTs?.toMillis === 'function'
          ? rawTs.toMillis()
          : typeof rawTs === 'number'
            ? rawTs
            : 0;
      return {
        id: d.id,
        totalAmount: Number(d.get('totalAmount') || 0),
        amountPaid: Number(d.get('amountPaid') || 0),
        timestampMs,
        // firestore.rules only allows setting customerId when missing or empty string
        wasUnlinked: existingCustId === '',
        linkedToTargetCustomer: Boolean(custSnap && existingCustId === custSnap.id),
      };
    }),
  });

  const saleDocMap = new Map(candidateSalesDocs.map((d) => [d.id, d]));
  const batch = writeBatch(storeDb);

  const cleanRef = sanitizeText(input.reference, 120, `RCPT-${String(Date.now()).slice(-5)}`);
  const payload: Record<string, unknown> = {
    ownerUid: uid,
    customerId: resolvedCustId,
    customerName: cleanName,
    amount: cleanAmount,
    paymentMethod: sanitizeText(input.paymentMethod, 40, 'Cash'),
    reference: cleanRef,
    timestamp: serverTimestamp(),
  };
  if (input.saleId) payload.saleId = sanitizeText(input.saleId, 128);
  if (email) payload.createdBy = sanitizeText(email, 160);
  batch.set(payRef, payload);

  for (const updItem of allocation.saleUpdates) {
    const sDoc = saleDocMap.get(updItem.saleId);
    if (!sDoc) continue;
    const upd: Record<string, unknown> = {
      amountPaid: updItem.newAmountPaid,
      updatedAt: serverTimestamp(),
    };
    if (updItem.linkCustomer && resolvedCustId) {
      upd.customerId = resolvedCustId;
    }
    batch.update(sDoc.ref, upd);
  }

  if (custSnap && custSnap.exists()) {
    batch.update(custSnap.ref, {
      balance: allocation.newCustomerBalance,
      updatedAt: serverTimestamp(),
    });
  } else {
    batch.set(targetCustomerRef, {
      ownerUid: uid,
      name: sanitizeText(cleanName, 120, 'Walk-in Customer'),
      contactPerson: '',
      phone: resolvedCustPhone,
      email: '',
      address: '',
      gstin: '',
      drugLicenseNumber: '',
      placeOfSupply: '',
      balance: allocation.newCustomerBalance,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
  }

  const details = `Collected ₹${cleanAmount.toFixed(2)} via ${input.paymentMethod} from ${cleanName}`;
  addAuditLogToBatch(batch, input.tenantId, uid, email, 'CUSTOMER_PAYMENT', payRef.id, details);
  appendTenantActivityToBatch(batch, input.tenantId, 'KHATA', details);
  await batch.commit();
}

export async function addSupplierRecord(input: {
  tenantId: string;
  name: string;
  contactPerson?: string;
  phone: string;
  email: string;
  address: string;
  gstin: string;
  drugLicenseNumber?: string;
  placeOfSupply?: string;
}): Promise<string> {
  const { uid, email, db: storeDb } = requireAuth();
  const cleanName = sanitizeText(input.name, 140);
  if (!cleanName) throw new Error('Distributor name is required.');
  const tenantRef = doc(storeDb, 'tenants', input.tenantId);
  const suppRef = doc(collection(tenantRef, 'suppliers'));
  const batch = writeBatch(storeDb);
  batch.set(suppRef, {
    ownerUid: uid,
    name: cleanName,
    contactPerson: sanitizeText(input.contactPerson, 120),
    phone: sanitizeText(input.phone, 40),
    email: sanitizeText(input.email, 160),
    address: sanitizeText(input.address, 300),
    gstin: sanitizeText(input.gstin, 40).toUpperCase(),
    drugLicenseNumber: sanitizeText(input.drugLicenseNumber, 80).toUpperCase(),
    placeOfSupply: sanitizeText(input.placeOfSupply, 80),
    balance: 0,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  });
  const details = `Added distributor ${cleanName}`;
  addAuditLogToBatch(batch, input.tenantId, uid, email, 'ADD_SUPPLIER', suppRef.id, details);
  appendTenantActivityToBatch(batch, input.tenantId, 'PURCHASE', details);
  await batch.commit();
  return suppRef.id;
}

export async function updateSupplierRecord(input: {
  tenantId: string;
  supplierId: string;
  name: string;
  contactPerson?: string;
  phone: string;
  email: string;
  address: string;
  gstin: string;
  drugLicenseNumber?: string;
  placeOfSupply?: string;
}): Promise<void> {
  const { db: storeDb } = requireAuth();
  const cleanName = sanitizeText(input.name, 140);
  if (!input.supplierId || !cleanName) throw new Error('Distributor name is required.');
  await updateDoc(doc(storeDb, 'tenants', input.tenantId, 'suppliers', input.supplierId), {
    name: cleanName,
    contactPerson: sanitizeText(input.contactPerson, 120),
    phone: sanitizeText(input.phone, 40),
    email: sanitizeText(input.email, 160),
    address: sanitizeText(input.address, 300),
    gstin: sanitizeText(input.gstin, 40).toUpperCase(),
    drugLicenseNumber: sanitizeText(input.drugLicenseNumber, 80).toUpperCase(),
    placeOfSupply: sanitizeText(input.placeOfSupply, 80),
    updatedAt: serverTimestamp(),
  });
}

export async function recordSupplierPaymentTx(input: {
  tenantId: string;
  supplierId?: string;
  supplierName: string;
  purchaseId?: string;
  amount: number;
  paymentMethod: string;
  reference: string;
}): Promise<void> {
  const { uid, email, db: storeDb } = requireAuth();
  const cleanAmount = cleanMoney(input.amount);
  if (cleanAmount <= 0) throw new Error('Enter a positive payout amount.');
  const tenantRef = doc(storeDb, 'tenants', input.tenantId);
  const payRef = doc(collection(tenantRef, 'supplier_payments'));

  const cleanName = sanitizeText(input.supplierName, 140, 'General Supplier');
  const [explicitSuppSnap, allSuppsSnap, allPurchasesSnap] = await Promise.all([
    input.supplierId ? getDoc(doc(tenantRef, 'suppliers', input.supplierId)) : Promise.resolve(null),
    !input.supplierId
      ? getDocs(query(collection(tenantRef, 'suppliers'), where('ownerUid', '==', uid)))
      : Promise.resolve(null),
    getDocs(query(collection(tenantRef, 'purchases'), where('ownerUid', '==', uid))),
  ]);

  let suppSnap = explicitSuppSnap && explicitSuppSnap.exists() ? explicitSuppSnap : null;
  if (!suppSnap && allSuppsSnap) {
    const matched = allSuppsSnap.docs.find(
      (d) => String(d.get('name') || '').trim().toLowerCase() === cleanName.toLowerCase(),
    );
    if (matched) suppSnap = matched;
  } else if (!suppSnap && !allSuppsSnap) {
    const fallbackSupps = await getDocs(query(collection(tenantRef, 'suppliers'), where('ownerUid', '==', uid)));
    const matched = fallbackSupps.docs.find(
      (d) => String(d.get('name') || '').trim().toLowerCase() === cleanName.toLowerCase(),
    );
    if (matched) suppSnap = matched;
  }

  const targetSupplierRef = suppSnap ? suppSnap.ref : doc(collection(tenantRef, 'suppliers'));
  const resolvedSuppId = targetSupplierRef.id;

  const batch = writeBatch(storeDb);

  const cleanRef = sanitizeText(input.reference, 120, `PAY-${String(Date.now()).slice(-5)}`);
  const payload: Record<string, unknown> = {
    ownerUid: uid,
    supplierId: resolvedSuppId,
    supplierName: cleanName,
    amount: cleanAmount,
    paymentMethod: sanitizeText(input.paymentMethod, 40, 'Bank Transfer'),
    reference: cleanRef,
    timestamp: serverTimestamp(),
  };
  if (input.purchaseId) payload.purchaseId = sanitizeText(input.purchaseId, 128);
  if (email) payload.createdBy = sanitizeText(email, 160);
  batch.set(payRef, payload);

  let remaining = cleanAmount;
  let unlinkedOutAdded = 0;
  const targetDocs = allPurchasesSnap.docs
    .filter((d) => {
      if (input.purchaseId) return d.id === input.purchaseId;
      const sid = String(d.get('supplierId') || '');
      const sname = String(d.get('supplierName') || '').trim().toLowerCase();
      return sid === resolvedSuppId || (!sid && sname === cleanName.toLowerCase());
    })
    .sort((a, b) => Number(a.get('purchaseDate') || 0) - Number(b.get('purchaseDate') || 0));

  for (const pDoc of targetDocs) {
    if (remaining < 0.01) break;
    if (pDoc.get('paymentStatus') === 'PAID') continue;
    const total = cleanMoney(Number(pDoc.get('totalAmount') || 0));
    const curOut = cleanMoney(Number(pDoc.get('outstanding') || 0));
    if (curOut < 0.01) continue;
    const applyAmt = cleanMoney(Math.min(remaining, curOut));
    if (applyAmt < 0.01) continue;
    const curPaid = cleanMoney(Number(pDoc.get('amountPaid') || 0));
    const newPaid = cleanMoney(Math.min(total, curPaid + applyAmt));
    const newOut = cleanMoney(Math.max(0, total - newPaid));
    const existingSuppId = String(pDoc.get('supplierId') || '').trim();
    const wasUnlinked = !existingSuppId;
    if (wasUnlinked) {
      unlinkedOutAdded = cleanMoney(unlinkedOutAdded + curOut);
    }
    const upd: Record<string, unknown> = {
      amountPaid: newPaid,
      outstanding: newOut,
      paymentStatus: newOut <= 0 ? 'PAID' : 'PARTIAL',
      updatedAt: serverTimestamp(),
    };
    if (wasUnlinked && resolvedSuppId) {
      upd.supplierId = resolvedSuppId;
    }
    batch.update(pDoc.ref, upd);
    remaining = cleanMoney(remaining - applyAmt);
  }

  if (suppSnap && suppSnap.exists()) {
    const cur = cleanMoney(Number(suppSnap.get('balance') || 0));
    batch.update(suppSnap.ref, {
      balance: cleanMoney(Math.max(0, cur + unlinkedOutAdded - cleanAmount)),
      updatedAt: serverTimestamp(),
    });
  } else {
    const totalUnlinkedOut = allPurchasesSnap.docs
      .filter((d) => {
        const sid = String(d.get('supplierId') || '').trim();
        const sname = String(d.get('supplierName') || '').trim().toLowerCase();
        return (
          (!sid && sname === cleanName.toLowerCase()) ||
          (Boolean(input.purchaseId) && d.id === input.purchaseId)
        );
      })
      .reduce((sum, d) => sum + Math.max(0, Number(d.get('outstanding') || 0)), 0);
    const initialBal = cleanMoney(Math.max(0, totalUnlinkedOut - cleanAmount));
    batch.set(targetSupplierRef, {
      ownerUid: uid,
      name: cleanName,
      contactPerson: '',
      phone: '',
      email: '',
      address: '',
      gstin: '',
      drugLicenseNumber: '',
      placeOfSupply: '',
      balance: initialBal,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
  }

  const details = `Paid ₹${cleanAmount.toFixed(2)} via ${input.paymentMethod} to ${cleanName}`;
  addAuditLogToBatch(batch, input.tenantId, uid, email, 'SUPPLIER_PAYMENT', payRef.id, details);
  appendTenantActivityToBatch(batch, input.tenantId, 'KHATA', details);
  await batch.commit();
}

export async function createSalesReturnTx(input: {
  tenantId: string;
  saleId: string;
  reason: string;
}): Promise<number> {
  const { uid, email, db: storeDb } = requireAuth();
  if (!input.saleId) throw new Error('Select a sale invoice to return.');
  const tenantRef = doc(storeDb, 'tenants', input.tenantId);
  const saleSnap = await getDoc(doc(tenantRef, 'sales', input.saleId));
  if (!saleSnap.exists()) throw new Error('Sale invoice not found.');

  const sale = mapSale(saleSnap);
  const batchRestock = new Map<string, number>();
  const productRestock = new Map<string, number>();
  let totalRefund = 0;
  for (const it of sale.items) {
    const q = Math.max(1, it.quantity);
    totalRefund += q * it.price;
    if (it.batchId) batchRestock.set(it.batchId, (batchRestock.get(it.batchId) || 0) + q);
    if (it.productId) productRestock.set(it.productId, (productRestock.get(it.productId) || 0) + q);
  }
  totalRefund = cleanMoney(totalRefund > 0 ? totalRefund : sale.totalAmount);

  const unpaidDue = getSaleDueAmount(sale);
  const [batchSnaps, prodSnaps, custSnap] = await Promise.all([
    Promise.all(Array.from(batchRestock.keys()).map((id) => getDoc(doc(tenantRef, 'batches', id)))),
    Promise.all(Array.from(productRestock.keys()).map((id) => getDoc(doc(tenantRef, 'products', id)))),
    sale.status === 'COMPLETED' && unpaidDue > 0.01 && sale.customerId
      ? getDoc(doc(tenantRef, 'customers', sale.customerId))
      : Promise.resolve(null),
  ]);

  const batch = writeBatch(storeDb);
  for (const s of batchSnaps) {
    if (s.exists()) {
      batch.update(s.ref, {
        quantity: Number(s.get('quantity') || 0) + (batchRestock.get(s.id) || 0),
        updatedAt: serverTimestamp(),
      });
    }
  }
  for (const s of prodSnaps) {
    if (s.exists()) {
      batch.update(s.ref, {
        totalStock: Number(s.get('totalStock') || 0) + (productRestock.get(s.id) || 0),
        updatedAt: serverTimestamp(),
      });
    }
  }

  if (sale.status === 'COMPLETED') {
    batch.update(saleSnap.ref, {
      status: 'RETURNED',
      updatedAt: serverTimestamp(),
    });
  }
  if (custSnap && custSnap.exists() && unpaidDue > 0.01) {
    const curBal = cleanMoney(Number(custSnap.get('balance') || 0));
    batch.update(custSnap.ref, {
      balance: cleanMoney(Math.max(0, curBal - unpaidDue)),
      updatedAt: serverTimestamp(),
    });
  }

  const retRef = doc(collection(tenantRef, 'sales_returns'));
  const retPayload: Record<string, unknown> = {
    ownerUid: uid,
    saleId: sale.id,
    items: sale.items.map((it) => ({
      batchId: it.batchId,
      productId: it.productId,
      productName: it.productName,
      quantity: it.quantity,
      price: it.price,
    })),
    totalRefund,
    reason: sanitizeText(input.reason, 300, 'Customer return'),
    timestamp: serverTimestamp(),
  };
  if (sale.invoiceNumber) retPayload.invoiceNumber = sanitizeText(sale.invoiceNumber, 60);
  if (sale.customerId) retPayload.customerId = sanitizeText(sale.customerId, 128);
  if (email) retPayload.createdBy = sanitizeText(email, 160);
  batch.set(retRef, retPayload);

  const details = `Customer return on ${sale.invoiceNumber || sale.id} (₹${totalRefund.toFixed(2)})`;
  addAuditLogToBatch(batch, input.tenantId, uid, email, 'SALES_RETURN', retRef.id, details);
  appendTenantActivityToBatch(batch, input.tenantId, 'RETURN', details);
  await batch.commit();
  return totalRefund;
}

export async function createPurchaseReturnTx(input: {
  tenantId: string;
  purchaseId: string;
  reason: string;
}): Promise<number> {
  const { uid, email, db: storeDb } = requireAuth();
  if (!input.purchaseId) throw new Error('Select a purchase bill to return.');
  const tenantRef = doc(storeDb, 'tenants', input.tenantId);
  const purSnap = await getDoc(doc(tenantRef, 'purchases', input.purchaseId));
  if (!purSnap.exists()) throw new Error('Purchase bill not found.');

  const pur = mapPurchase(purSnap);
  const productDeductions = new Map<string, number>();
  let totalReturn = 0;
  for (const it of pur.items) {
    const q = Math.max(1, it.quantity);
    totalReturn += q * it.purchasePrice;
    if (it.productId) productDeductions.set(it.productId, (productDeductions.get(it.productId) || 0) + q);
  }
  totalReturn = cleanMoney(totalReturn > 0 ? totalReturn : pur.totalAmount);

  const prodSnaps = await Promise.all(
    Array.from(productDeductions.keys()).map((id) => getDoc(doc(tenantRef, 'products', id))),
  );
  const batch = writeBatch(storeDb);
  for (const s of prodSnaps) {
    if (s.exists()) {
      const deduct = productDeductions.get(s.id) || 0;
      batch.update(s.ref, {
        totalStock: Math.max(0, Number(s.get('totalStock') || 0) - deduct),
        updatedAt: serverTimestamp(),
      });
    }
  }

  const retRef = doc(collection(tenantRef, 'purchase_returns'));
  const retPayload: Record<string, unknown> = {
    ownerUid: uid,
    purchaseId: pur.id,
    items: pur.items.map((it) => ({
      productId: it.productId,
      productName: it.productName,
      quantity: it.quantity,
      purchasePrice: it.purchasePrice,
    })),
    totalAmount: totalReturn,
    reason: sanitizeText(input.reason, 300, 'Supplier return'),
    timestamp: serverTimestamp(),
  };
  if (pur.supplierId) retPayload.supplierId = sanitizeText(pur.supplierId, 128);
  if (email) retPayload.createdBy = sanitizeText(email, 160);
  batch.set(retRef, retPayload);

  const details = `Supplier return on ${pur.invoiceNumber || pur.id} (₹${totalReturn.toFixed(2)})`;
  addAuditLogToBatch(batch, input.tenantId, uid, email, 'PURCHASE_RETURN', retRef.id, details);
  appendTenantActivityToBatch(batch, input.tenantId, 'RETURN', details);
  await batch.commit();
  return totalReturn;
}

export async function addStaffMember(input: {
  tenantId: string;
  email: string;
  name: string;
  role: 'OWNER' | 'MANAGER' | 'STAFF';
}): Promise<void> {
  const { uid, email: actorEmail, db: storeDb } = requireAuth();
  const cleanEmail = sanitizeText(input.email, 160);
  if (!cleanEmail) throw new Error('Staff email is required.');
  const cleanName = sanitizeText(input.name, 100, cleanEmail.split('@')[0]);
  const validRole = ['OWNER', 'MANAGER', 'STAFF'].includes(input.role) ? input.role : 'STAFF';

  const tenantRef = doc(storeDb, 'tenants', input.tenantId);
  const staffRef = doc(collection(tenantRef, 'staff'));
  const batch = writeBatch(storeDb);
  batch.set(staffRef, {
    ownerUid: uid,
    tenantId: input.tenantId,
    email: cleanEmail,
    name: cleanName,
    role: validRole,
    status: 'ACTIVE',
    joinedAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  });
  const details = `Added ${cleanName} (${cleanEmail}) as ${validRole}`;
  addAuditLogToBatch(batch, input.tenantId, uid, actorEmail, 'ADD_EMPLOYEE', staffRef.id, details);
  appendTenantActivityToBatch(batch, input.tenantId, 'SETUP', details);
  await batch.commit();
}

export async function updateStaffMemberStatus(
  tenantId: string,
  staffId: string,
  updates: { role?: string; status?: string },
): Promise<void> {
  const { uid, email, db: storeDb } = requireAuth();
  const batch = writeBatch(storeDb);
  batch.update(doc(storeDb, 'tenants', tenantId, 'staff', staffId), {
    ...updates,
    updatedAt: serverTimestamp(),
  });
  addAuditLogToBatch(
    batch,
    tenantId,
    uid,
    email,
    updates.role ? 'CHANGE_ROLE' : 'UPDATE_STAFF_STATUS',
    staffId,
    updates.role ? `Updated staff role to ${updates.role}` : `Updated staff status to ${updates.status}`,
  );
  await batch.commit();
}

export async function saveStoreSettings(tenantId: string, settings: StoreSettings): Promise<void> {
  const { uid, email, db: storeDb } = requireAuth();
  const docRef = doc(storeDb, 'tenants', tenantId, 'settings', 'store');
  const snap = await getDoc(docRef);
  const cleanStoreName = sanitizeText(settings.storeName, 120, 'PharmacyOS Medicals');
  const cleanPrefix = sanitizeText(settings.invoicePrefix, 20, 'INV');
  const cleanTax = clampNumber(settings.taxRate, 0, 100);
  const cleanThreshold = clampInt(settings.lowStockThreshold, 0, 100000);

  const payload: Record<string, unknown> = {
    storeName: cleanStoreName,
    legalName: sanitizeText(settings.legalName, 160),
    phone: sanitizeText(settings.phone, 40),
    email: sanitizeText(settings.email, 160),
    address: sanitizeText(settings.address, 300),
    gstin: sanitizeText(settings.gstin, 40).toUpperCase(),
    drugLicenseNumber: sanitizeText(settings.drugLicenseNumber, 80).toUpperCase(),
    tagline: sanitizeText(settings.tagline, 160),
    placeOfSupply: sanitizeText(settings.placeOfSupply, 80),
    bankName: sanitizeText(settings.bankName, 120),
    bankBranch: sanitizeText(settings.bankBranch, 120),
    bankAccountNumber: sanitizeText(settings.bankAccountNumber, 60),
    bankIfsc: sanitizeText(settings.bankIfsc, 40).toUpperCase(),
    upiId: sanitizeText(settings.upiId, 120),
    invoiceTerms: sanitizeText(settings.invoiceTerms, 800),
    invoicePrefix: cleanPrefix,
    taxRate: cleanTax,
    lowStockThreshold: cleanThreshold,
    gstEnabled: Boolean(settings.gstEnabled),
    updatedAt: serverTimestamp(),
  };

  const batch = writeBatch(storeDb);
  if (snap.exists()) {
    batch.update(docRef, payload);
  } else {
    batch.set(docRef, { ownerUid: uid, ...payload, createdAt: serverTimestamp() });
  }
  const details = `Saved store settings (DL: ${payload.drugLicenseNumber || '—'}, threshold: ${cleanThreshold}, GST: ${settings.gstEnabled ? `${cleanTax}%` : 'OFF'})`;
  addAuditLogToBatch(batch, tenantId, uid, email, 'UPDATE_SETTINGS', 'store', details);
  appendTenantActivityToBatch(batch, tenantId, 'SETUP', details);
  await batch.commit();
}

export async function submitPaymentProof(input: {
  tenantId: string;
  storeName: string;
  senderName: string;
  plan: 'MONTHLY' | 'YEARLY';
  amount: number;
  periodDays: number;
  utrReference: string;
  notes: string;
  screenshotBase64: string;
}): Promise<void> {
  const { uid, email, db: storeDb } = requireAuth();
  const cleanAmount = cleanMoney(input.amount);
  const cleanImg = input.screenshotBase64.trim();
  if (!input.tenantId) throw new Error('Store ID missing.');
  if (cleanAmount <= 0 || cleanAmount > 10_000_000) throw new Error('Plan amount must be positive.');
  if (cleanImg.length < 100 || cleanImg.length > 720_000) {
    throw new Error('Please upload a valid payment screenshot.');
  }

  const ref = doc(collection(storeDb, 'payment_proofs'));
  const cleanSender = sanitizeText(input.senderName, 100, email.split('@')[0] || 'Owner');
  const cleanUtr = sanitizeText(input.utrReference, 120);
  const cleanNotes = sanitizeText(input.notes, 300);

  const payload: Record<string, unknown> = {
    tenantId: input.tenantId,
    storeName: sanitizeText(input.storeName, 120, 'Pharmacy'),
    ownerUid: uid,
    submittedByUid: uid,
    submittedByName: cleanSender,
    submittedByEmail: sanitizeText(email, 160, `${uid}@pharmacyos.local`),
    plan: input.plan === 'YEARLY' ? 'YEARLY' : 'MONTHLY',
    amount: cleanAmount,
    periodDays: clampInt(input.periodDays, 0, 3650),
    screenshotBase64: cleanImg,
    status: 'PENDING',
    submittedAt: serverTimestamp(),
  };
  if (cleanUtr) payload.utrReference = cleanUtr;
  if (cleanNotes) payload.notes = cleanNotes;
  await setDoc(ref, payload);
}

export async function sendStoreSupportMessage(input: {
  tenantId: string;
  storeName: string;
  senderName: string;
  text: string;
  imageBase64: string;
}): Promise<void> {
  const { uid, email, db: storeDb } = requireAuth();
  if (!input.tenantId) throw new Error('Store workspace missing.');
  const cleanText = sanitizeText(input.text, 1500);
  const cleanImg = input.imageBase64.trim();
  const hasImg = cleanImg.length >= 100;
  if (!cleanText && !hasImg) throw new Error('Enter a message or attach a screenshot.');
  if (cleanImg.length > 720_000) throw new Error('Screenshot too large.');

  const threadRef = doc(storeDb, 'support_threads', input.tenantId);
  const msgRef = doc(collection(threadRef, 'messages'));
  const threadSnap = await getDoc(threadRef);
  const preview = sanitizeText(cleanText || 'Screenshot attached', 400);
  const cleanStoreName = sanitizeText(input.storeName, 120, 'Pharmacy');
  const cleanSender = sanitizeText(input.senderName, 100, email.split('@')[0] || 'Owner');
  const cleanEmail = sanitizeText(email, 160, `${uid}@pharmacyos.local`);

  const batch = writeBatch(storeDb);
  if (!threadSnap.exists()) {
    batch.set(threadRef, {
      tenantId: input.tenantId,
      storeName: cleanStoreName,
      ownerUid: uid,
      ownerEmail: cleanEmail,
      status: 'OPEN',
      lastMessageText: preview,
      lastSenderRole: 'STORE',
      lastHasImage: hasImg,
      lastMessageAt: serverTimestamp(),
      unreadByAdminCount: 1,
      unreadByStoreCount: 0,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
  } else {
    batch.update(threadRef, {
      storeName: cleanStoreName,
      ownerEmail: cleanEmail,
      status: 'OPEN',
      lastMessageText: preview,
      lastSenderRole: 'STORE',
      lastHasImage: hasImg,
      lastMessageAt: serverTimestamp(),
      unreadByAdminCount: increment(1),
      unreadByStoreCount: 0,
      updatedAt: serverTimestamp(),
    });
  }

  const msgPayload: Record<string, unknown> = {
    tenantId: input.tenantId,
    ownerUid: uid,
    senderUid: uid,
    senderName: cleanSender,
    senderEmail: cleanEmail,
    senderRole: 'STORE',
    text: cleanText,
    createdAt: serverTimestamp(),
  };
  if (hasImg) msgPayload.imageBase64 = cleanImg;
  batch.set(msgRef, msgPayload);
  await batch.commit();
}

export async function markSupportReadByStore(tenantId: string): Promise<void> {
  if (!db || !auth?.currentUser || !tenantId) return;
  const threadRef = doc(db, 'support_threads', tenantId);
  const snap = await getDoc(threadRef);
  if (snap.exists() && Number(snap.get('unreadByStoreCount') || 0) > 0) {
    await updateDoc(threadRef, { unreadByStoreCount: 0, updatedAt: serverTimestamp() });
  }
}
