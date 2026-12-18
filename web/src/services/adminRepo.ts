import {
  collection,
  collectionGroup,
  deleteField,
  doc,
  getCountFromServer,
  getDoc,
  getDocs,
  increment,
  limit,
  onSnapshot,
  orderBy,
  query,
  runTransaction,
  serverTimestamp,
  setDoc,
  startAfter,
  Timestamp,
  updateDoc,
  where,
  writeBatch,
  type Unsubscribe,
} from 'firebase/firestore';
import { auth, db } from '../lib/firebase';
import { clampInt, cleanMoney, sanitizeText, todayDateKey, tsToMs } from '../lib/security';
import {
  DAY_MS,
  getEffectiveExpiryAt,
  isTenantExpiringSoon,
  isTenantSubscriptionExpired,
  type AdminPharmacySummary,
  type AdminStats,
  type AdminStoreDetail,
  type MonthlyRevenueBucket,
  type PaymentProofRequest,
  type SubscriptionConfig,
  type SubscriptionPayment,
  type SupportMessage,
  type SupportThread,
} from '../types/models';
import {
  mapAuditLog,
  mapMembership,
  mapPaymentProof,
  mapSale,
  mapSubscriptionConfig,
  mapSubscriptionPayment,
  mapSupportMessage,
  mapSupportThread,
  mapTenant,
} from './mappers';

function requireAdminAuth() {
  if (!auth?.currentUser || !db) throw new Error('Authentication required.');
  return { uid: auth.currentUser.uid, email: auth.currentUser.email || auth.currentUser.uid, db };
}

export function computeAdminStats(
  pharmacies: AdminPharmacySummary[],
  payments: SubscriptionPayment[],
): AdminStats {
  const now = Date.now();
  const active = pharmacies.filter((p) => p.status === 'ACTIVE');
  const nonArchived = pharmacies.filter((p) => p.status !== 'ARCHIVED');
  const curMonth = new Date(now).toISOString().slice(0, 7);
  const monthPayments = payments.filter(
    (p) => p.timestamp > 0 && new Date(p.timestamp).toISOString().slice(0, 7) === curMonth,
  );
  const currentMonthRevenue = cleanMoney(monthPayments.reduce((s, p) => s + p.amount, 0));
  const totalSubscriptionRevenue = cleanMoney(payments.reduce((s, p) => s + p.amount, 0));
  const fallbackMonthly = cleanMoney(
    nonArchived.filter((p) => p.subscriptionStatus === 'PAID').reduce((s, p) => s + p.subscriptionFee, 0),
  );

  return {
    totalPharmacies: pharmacies.length,
    activePharmacies: active.length,
    suspendedPharmacies: pharmacies.filter((p) => p.status === 'SUSPENDED').length,
    archivedPharmacies: pharmacies.filter((p) => p.status === 'ARCHIVED').length,
    trialPharmacies: nonArchived.filter(
      (p) => p.subscriptionStatus === 'TRIAL' && !isTenantSubscriptionExpired(p, now),
    ).length,
    paidPharmacies: nonArchived.filter(
      (p) => p.subscriptionStatus === 'PAID' && !isTenantSubscriptionExpired(p, now),
    ).length,
    feeDuePharmacies: nonArchived.filter((p) => isTenantSubscriptionExpired(p, now)).length,
    totalUsers: pharmacies.reduce((s, p) => s + p.userCount, 0),
    platformTodaySales: cleanMoney(nonArchived.reduce((s, p) => s + p.todaySalesTotal, 0)),
    platformTodayBills: nonArchived.reduce((s, p) => s + p.todaySalesCount, 0),
    monthlySubscriptionRevenue: payments.length > 0 ? currentMonthRevenue : fallbackMonthly,
    currentMonthRevenue,
    currentMonthPaymentsCount: monthPayments.length,
    totalSubscriptionRevenue,
    totalPaymentsCount: payments.length,
  };
}

export function buildSixMonthBuckets(payments: SubscriptionPayment[]): MonthlyRevenueBucket[] {
  const buckets: MonthlyRevenueBucket[] = [];
  const now = new Date();
  for (let offset = 5; offset >= 0; offset--) {
    const d = new Date(now.getFullYear(), now.getMonth() - offset, 1);
    const key = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}`;
    const label = new Intl.DateTimeFormat('en-IN', { month: 'short', year: 'numeric' }).format(d);
    const shortLabel = new Intl.DateTimeFormat('en-IN', { month: 'short' }).format(d);
    const list = payments.filter((p) => {
      if (!p.timestamp) return false;
      const pd = new Date(p.timestamp);
      return `${pd.getFullYear()}-${String(pd.getMonth() + 1).padStart(2, '0')}` === key;
    });
    let monthlyPlanAmount = 0;
    let yearlyPlanAmount = 0;
    let otherPlanAmount = 0;
    for (const p of list) {
      const up = p.plan.toUpperCase();
      if (up === 'MONTHLY') monthlyPlanAmount += p.amount;
      else if (up === 'YEARLY') yearlyPlanAmount += p.amount;
      else otherPlanAmount += p.amount;
    }
    buckets.push({
      monthKey: key,
      label,
      shortLabel,
      totalAmount: cleanMoney(list.reduce((s, p) => s + p.amount, 0)),
      paymentCount: list.length,
      monthlyPlanAmount: cleanMoney(monthlyPlanAmount),
      yearlyPlanAmount: cleanMoney(yearlyPlanAmount),
      otherPlanAmount: cleanMoney(otherPlanAmount),
    });
  }
  return buckets;
}

export async function fetchAdminDashboardBundle(): Promise<{
  pharmacies: AdminPharmacySummary[];
  config: SubscriptionConfig;
  proofs: PaymentProofRequest[];
  proofCounts: { PENDING: number; APPROVED: number; REJECTED: number; ALL: number };
  payments: SubscriptionPayment[];
  stats: AdminStats;
  buckets: MonthlyRevenueBucket[];
}> {
  const { db: storeDb } = requireAdminAuth();
  const proofsCol = collection(storeDb, 'payment_proofs');
  const [tenantSnaps, memberSnaps, configSnap, pendingProofSnaps, paymentSnaps, counts] = await Promise.all([
    getDocs(collection(storeDb, 'tenants')),
    getDocs(collection(storeDb, 'memberships')),
    getDoc(doc(storeDb, 'platform_config', 'subscription')),
    getDocs(query(proofsCol, where('status', '==', 'PENDING'), orderBy('submittedAt', 'desc'))),
    getDocs(collectionGroup(storeDb, 'subscription_payments')),
    fetchPaymentProofCountsAdmin().catch(() => ({ PENDING: -1, APPROVED: -1, REJECTED: -1, ALL: -1 })),
  ]);

  const memberCountByTenant = new Map<string, number>();
  for (const m of memberSnaps.docs) {
    const tid = String(m.get('tenantId') || '');
    if (tid) memberCountByTenant.set(tid, (memberCountByTenant.get(tid) || 0) + 1);
  }

  const todayKey = todayDateKey();
  const pharmacies: AdminPharmacySummary[] = tenantSnaps.docs
    .map((docSnap) => {
      const t = mapTenant(docSnap);
      const isToday = t.todaySalesDate === todayKey;
      const trialEnd = t.trialEndsAt > 0 ? t.trialEndsAt : t.createdAt + 30 * DAY_MS;
      const expAt = t.subscriptionExpiresAt > 0 ? t.subscriptionExpiresAt : trialEnd;
      return {
        tenantId: docSnap.id,
        ownerUid: t.ownerUid,
        name: t.name || 'Pharmacy',
        ownerEmail: t.email || t.ownerUid,
        phone: t.phone,
        address: t.address,
        status: t.status,
        userCount: memberCountByTenant.get(docSnap.id) || 1,
        salesCount: t.totalSalesCount,
        purchasesCount: 0,
        productsCount: 0,
        todaySalesTotal: isToday ? cleanMoney(t.todaySalesTotal) : 0,
        todaySalesCount: isToday ? t.todaySalesCount : 0,
        todaySalesDate: isToday ? t.todaySalesDate : todayKey,
        lastSaleAt: tsToMs(docSnap.get('lastSaleAt'), 0),
        lastActivityType: t.lastActivityType || 'SETUP',
        lastActivityDetails: t.lastActivityDetails,
        lastActivityAt: t.lastActivityAt > 0 ? t.lastActivityAt : t.createdAt,
        subscriptionStatus: t.subscriptionStatus || 'TRIAL',
        subscriptionPlan: t.subscriptionPlan || 'TRIAL',
        subscriptionFee: t.subscriptionFee,
        trialEndsAt: trialEnd,
        subscriptionExpiresAt: expAt,
        lastPaymentAt: t.lastPaymentAt,
        archivedAt: t.archivedAt,
        createdAt: t.createdAt,
      };
    })
    .sort((a, b) => Math.max(b.lastActivityAt, b.createdAt) - Math.max(a.lastActivityAt, a.createdAt));

  const proofs = pendingProofSnaps.docs
    .map(mapPaymentProof)
    .sort((a, b) => b.submittedAt - a.submittedAt);

  const normalizedCounts =
    counts.PENDING >= 0
      ? counts
      : { PENDING: proofs.length, APPROVED: -1, REJECTED: -1, ALL: -1 };

  const payments = paymentSnaps.docs.map(mapSubscriptionPayment).sort((a, b) => b.timestamp - a.timestamp);
  const config = mapSubscriptionConfig(configSnap);
  const stats = computeAdminStats(pharmacies, payments);
  const buckets = buildSixMonthBuckets(payments);

  return { pharmacies, config, proofs, proofCounts: normalizedCounts, payments, stats, buckets };
}

export async function fetchPaymentProofCountsAdmin(): Promise<{
  PENDING: number;
  APPROVED: number;
  REJECTED: number;
  ALL: number;
}> {
  const { db: storeDb } = requireAdminAuth();
  const col = collection(storeDb, 'payment_proofs');
  const [p, a, r] = await Promise.all([
    getCountFromServer(query(col, where('status', '==', 'PENDING'))),
    getCountFromServer(query(col, where('status', '==', 'APPROVED'))),
    getCountFromServer(query(col, where('status', '==', 'REJECTED'))),
  ]);
  const PENDING = p.data().count;
  const APPROVED = a.data().count;
  const REJECTED = r.data().count;
  return { PENDING, APPROVED, REJECTED, ALL: PENDING + APPROVED + REJECTED };
}

export async function fetchReviewedPaymentProofsAdmin(input: {
  status: 'PENDING' | 'APPROVED' | 'REJECTED' | 'ALL';
  beforeSubmittedAtMs?: number;
  limitCount?: number;
}): Promise<PaymentProofRequest[]> {
  const { db: storeDb } = requireAdminAuth();
  const lim = clampInt(input.limitCount ?? 30, 1, 100);
  const constraints = [];
  if (input.status !== 'ALL') {
    constraints.push(where('status', '==', input.status));
  }
  constraints.push(orderBy('submittedAt', 'desc'));
  if (input.beforeSubmittedAtMs && input.beforeSubmittedAtMs > 0) {
    constraints.push(startAfter(Timestamp.fromMillis(input.beforeSubmittedAtMs)));
  }
  constraints.push(limit(lim));
  const snap = await getDocs(query(collection(storeDb, 'payment_proofs'), ...constraints));
  return snap.docs.map(mapPaymentProof).sort((a, b) => b.submittedAt - a.submittedAt);
}

export async function clearPaymentProofScreenshotAdmin(proofId: string): Promise<void> {
  const { db: storeDb } = requireAdminAuth();
  const ref = doc(storeDb, 'payment_proofs', proofId);
  const snap = await getDoc(ref);
  if (!snap.exists()) throw new Error('Payment proof not found.');
  if (String(snap.get('status') || 'PENDING') === 'PENDING') {
    throw new Error('Approve or reject this proof before deleting its screenshot.');
  }
  await updateDoc(ref, { screenshotBase64: '' });
}

export async function clearAllReviewedScreenshotsAdmin(): Promise<number> {
  const { db: storeDb } = requireAdminAuth();
  const col = collection(storeDb, 'payment_proofs');
  let cleared = 0;
  for (const st of ['APPROVED', 'REJECTED'] as const) {
    const snap = await getDocs(query(col, where('status', '==', st), orderBy('submittedAt', 'desc'), limit(100)));
    const targets = snap.docs.filter((d) => String(d.get('screenshotBase64') || '').length > 0);
    for (let i = 0; i < targets.length; i += 400) {
      const batch = writeBatch(storeDb);
      const chunk = targets.slice(i, i + 400);
      for (const d of chunk) {
        batch.update(d.ref, { screenshotBase64: '' });
      }
      await batch.commit();
      cleared += chunk.length;
    }
  }
  return cleared;
}

export async function clearSupportMessagePhotoAdmin(tenantId: string, messageId: string): Promise<void> {
  const { db: storeDb } = requireAdminAuth();
  const threadRef = doc(storeDb, 'support_threads', tenantId);
  const msgRef = doc(threadRef, 'messages', messageId);
  const snap = await getDoc(msgRef);
  if (!snap.exists()) throw new Error('Message not found.');
  const curText = String(snap.get('text') || '');
  const upd: Record<string, unknown> = { imageBase64: '' };
  if (!curText.trim()) upd.text = '[Photo deleted by admin]';
  await updateDoc(msgRef, upd);
  const tSnap = await getDoc(threadRef);
  if (tSnap.exists() && tSnap.get('lastHasImage') === true) {
    await updateDoc(threadRef, { lastHasImage: false, updatedAt: serverTimestamp() });
  }
}

export async function clearSupportThreadPhotosAdmin(tenantId: string): Promise<number> {
  const { db: storeDb } = requireAdminAuth();
  const threadRef = doc(storeDb, 'support_threads', tenantId);
  const snap = await getDocs(collection(threadRef, 'messages'));
  const targets = snap.docs.filter((d) => String(d.get('imageBase64') || '').length > 0);
  let cleared = 0;
  for (let i = 0; i < targets.length; i += 400) {
    const batch = writeBatch(storeDb);
    const chunk = targets.slice(i, i + 400);
    for (const d of chunk) {
      const curText = String(d.get('text') || '');
      const upd: Record<string, unknown> = { imageBase64: '' };
      if (!curText.trim()) upd.text = '[Photo deleted by admin]';
      batch.update(d.ref, upd);
    }
    await batch.commit();
    cleared += chunk.length;
  }
  const tSnap = await getDoc(threadRef);
  if (tSnap.exists() && tSnap.get('lastHasImage') === true) {
    await updateDoc(threadRef, { lastHasImage: false, updatedAt: serverTimestamp() });
  }
  return cleared;
}

export async function fetchAdminStoreDetail(tenantId: string): Promise<AdminStoreDetail> {
  const { db: storeDb } = requireAdminAuth();
  const tenantRef = doc(storeDb, 'tenants', tenantId);
  const [salesSnap, logsSnap, staffSnap, paySnap] = await Promise.all([
    getDocs(collection(tenantRef, 'sales')),
    getDocs(collection(tenantRef, 'audit_logs')),
    getDocs(collection(tenantRef, 'staff')),
    getDocs(collection(tenantRef, 'subscription_payments')),
  ]);
  return {
    tenantId,
    isLoading: false,
    recentSales: salesSnap.docs.map(mapSale).sort((a, b) => b.timestamp - a.timestamp).slice(0, 25),
    recentAuditLogs: logsSnap.docs.map(mapAuditLog).sort((a, b) => b.timestamp - a.timestamp).slice(0, 30),
    staffMembers: staffSnap.docs.map(mapMembership).sort((a, b) => a.joinedAt - b.joinedAt),
    subscriptionPayments: paySnap.docs.map(mapSubscriptionPayment).sort((a, b) => b.timestamp - a.timestamp),
  };
}

export async function saveSubscriptionConfigAdmin(config: SubscriptionConfig): Promise<SubscriptionConfig> {
  const { email, db: storeDb } = requireAdminAuth();
  const monthlyFee = cleanMoney(config.monthlyFee);
  const yearlyFee = cleanMoney(config.yearlyFee);
  if (monthlyFee <= 0 || monthlyFee > 1_000_000) throw new Error('Monthly fee must be between ₹1 and ₹10,00,000.');
  if (yearlyFee <= 0 || yearlyFee > 10_000_000) throw new Error('Yearly fee must be between ₹1 and ₹1,00,00,000.');
  const cleanQr = (config.qrImageBase64 || '').trim();
  if (cleanQr.length > 700_000) throw new Error('QR image is too large.');

  const payload = {
    monthlyFee,
    monthlyDays: clampInt(config.monthlyDays, 0, 3650),
    yearlyFee,
    yearlyDays: clampInt(config.yearlyDays, 0, 3650),
    defaultTrialDays: clampInt(config.defaultTrialDays, 0, 3650),
    qrImageBase64: cleanQr,
    paymentNote: sanitizeText(
      config.paymentNote,
      300,
      'Scan QR with any UPI app, pay for Monthly or Yearly plan, and upload screenshot below.',
    ),
    updatedBy: sanitizeText(email, 160),
    updatedAt: serverTimestamp(),
  };
  await setDoc(doc(storeDb, 'platform_config', 'subscription'), payload);
  return { ...config, ...payload, updatedAt: Date.now() };
}

export async function approvePaymentProofAdmin(
  proofId: string,
  adminNote: string,
  overridePeriodDays?: number,
): Promise<number> {
  const { uid, email, db: storeDb } = requireAdminAuth();
  const proofRef = doc(storeDb, 'payment_proofs', proofId);
  const cleanNote = sanitizeText(adminNote, 300);

  return runTransaction(storeDb, async (tx) => {
    const proofSnap = await tx.get(proofRef);
    if (!proofSnap.exists()) throw new Error('Payment proof not found.');
    const curStatus = String(proofSnap.get('status') || 'PENDING');
    if (curStatus !== 'PENDING') throw new Error(`Payment proof already ${curStatus}.`);

    const tenantId = String(proofSnap.get('tenantId') || '');
    const tenantRef = doc(storeDb, 'tenants', tenantId);
    const tenantSnap = await tx.get(tenantRef);
    if (!tenantSnap.exists()) throw new Error('Store not found.');

    const ownerUid = String(tenantSnap.get('ownerUid') || '');
    const storeName = sanitizeText(tenantSnap.get('name') || proofSnap.get('storeName'), 120, 'Pharmacy');
    const rawPlan = String(proofSnap.get('plan') || 'MONTHLY');
    const plan = ['MONTHLY', 'QUARTERLY', 'YEARLY'].includes(rawPlan) ? rawPlan : 'MONTHLY';
    const amount = cleanMoney(Number(proofSnap.get('amount') || 0));
    if (amount <= 0) throw new Error('Invalid payment amount.');
    const periodDays = clampInt(overridePeriodDays ?? Number(proofSnap.get('periodDays') || 30), 0, 3650);
    const utr = sanitizeText(proofSnap.get('utrReference'), 120);

    const curExpires = tsToMs(tenantSnap.get('subscriptionExpiresAt'), 0);
    const curTrialEnd = tsToMs(tenantSnap.get('trialEndsAt'), 0);
    const nowMs = Date.now();
    const newExpiresAt = Math.max(nowMs, curExpires, curTrialEnd) + periodDays * DAY_MS;

    const proofUpdate: Record<string, unknown> = {
      status: 'APPROVED',
      reviewedBy: sanitizeText(email, 160),
      reviewedAt: serverTimestamp(),
    };
    if (cleanNote) proofUpdate.adminNote = cleanNote;
    tx.update(proofRef, proofUpdate);

    const payRef = doc(collection(tenantRef, 'subscription_payments'));
    tx.set(payRef, {
      ownerUid,
      tenantId,
      storeName,
      plan,
      amount,
      paymentMethod: 'UPI QR',
      reference: utr || `PROOF-${proofId.slice(-6)}`,
      periodDays,
      newExpiresAt,
      recordedBy: sanitizeText(email, 160),
      notes: sanitizeText(cleanNote || `Approved payment proof (${plan})`, 300),
      timestamp: serverTimestamp(),
    });

    const details = `Approved ${plan} QR payment ₹${Math.round(amount)} • extended ${periodDays} days`;
    tx.update(tenantRef, {
      subscriptionStatus: 'PAID',
      subscriptionPlan: plan,
      subscriptionFee: amount,
      subscriptionExpiresAt: newExpiresAt,
      lastPaymentAt: nowMs,
      lastActivityType: 'SUBSCRIPTION',
      lastActivityDetails: sanitizeText(details, 300),
      lastActivityAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });

    tx.set(doc(collection(tenantRef, 'audit_logs')), {
      ownerUid,
      action: 'APPROVE_PAYMENT_PROOF',
      actorUid: uid,
      actorEmail: sanitizeText(email, 160),
      targetTenant: tenantId,
      referenceId: proofId,
      details: sanitizeText(details, 400),
      timestamp: serverTimestamp(),
    });

    return newExpiresAt;
  });
}

export async function rejectPaymentProofAdmin(proofId: string, reason: string): Promise<void> {
  const { email, db: storeDb } = requireAdminAuth();
  await updateDoc(doc(storeDb, 'payment_proofs', proofId), {
    status: 'REJECTED',
    adminNote: sanitizeText(reason, 300, 'Screenshot could not be verified. Please upload a clearer payment screenshot.'),
    reviewedBy: sanitizeText(email, 160),
    reviewedAt: serverTimestamp(),
  });
}

export async function recordManualSubscriptionPaymentAdmin(input: {
  tenantId: string;
  plan: string;
  amount: number;
  paymentMethod: string;
  reference: string;
  periodDays: number;
  notes: string;
}): Promise<void> {
  const { uid, email, db: storeDb } = requireAdminAuth();
  const cleanAmount = cleanMoney(input.amount);
  if (!input.tenantId || cleanAmount <= 0) throw new Error('Positive amount is required.');
  const tenantRef = doc(storeDb, 'tenants', input.tenantId);
  const tenantSnap = await getDoc(tenantRef);
  if (!tenantSnap.exists()) throw new Error('Store not found.');

  const ownerUid = String(tenantSnap.get('ownerUid') || '');
  const storeName = sanitizeText(tenantSnap.get('name'), 120, 'Pharmacy');
  const cleanPlan = ['MONTHLY', 'QUARTERLY', 'YEARLY'].includes(input.plan) ? input.plan : 'MONTHLY';
  const cleanPeriod = clampInt(input.periodDays, 0, 3650);
  const curExp = tsToMs(tenantSnap.get('subscriptionExpiresAt'), 0);
  const nowMs = Date.now();
  const newExpiresAt = Math.max(nowMs, curExp) + cleanPeriod * DAY_MS;

  const batch = writeBatch(storeDb);
  const payRef = doc(collection(tenantRef, 'subscription_payments'));
  const payPayload: Record<string, unknown> = {
    ownerUid,
    tenantId: input.tenantId,
    storeName,
    plan: cleanPlan,
    amount: cleanAmount,
    paymentMethod: sanitizeText(input.paymentMethod, 40, 'UPI'),
    reference: sanitizeText(input.reference, 120, `SUB-${String(nowMs).slice(-5)}`),
    periodDays: cleanPeriod,
    newExpiresAt,
    recordedBy: sanitizeText(email, 160),
    timestamp: serverTimestamp(),
  };
  const cleanNotes = sanitizeText(input.notes, 300);
  if (cleanNotes) payPayload.notes = cleanNotes;
  batch.set(payRef, payPayload);

  const details = `Recorded ${cleanPlan} subscription ₹${cleanAmount.toFixed(2)} (${input.paymentMethod}) • valid ${cleanPeriod} days`;
  batch.update(tenantRef, {
    subscriptionStatus: 'PAID',
    subscriptionPlan: cleanPlan,
    subscriptionFee: cleanAmount,
    subscriptionExpiresAt: newExpiresAt,
    lastPaymentAt: nowMs,
    lastActivityType: 'SUBSCRIPTION',
    lastActivityDetails: sanitizeText(details, 300),
    lastActivityAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  });
  batch.set(doc(collection(tenantRef, 'audit_logs')), {
    ownerUid,
    action: 'SUBSCRIPTION_PAYMENT',
    actorUid: uid,
    actorEmail: sanitizeText(email, 160),
    targetTenant: input.tenantId,
    referenceId: payRef.id,
    details: sanitizeText(details, 400),
    timestamp: serverTimestamp(),
  });
  await batch.commit();
}

export async function extendStoreTrialAdmin(
  tenantId: string,
  extraDays: number,
  resetFromToday = false,
): Promise<void> {
  const { uid, email, db: storeDb } = requireAdminAuth();
  const days = clampInt(extraDays, 0, 3650);
  const tenantRef = doc(storeDb, 'tenants', tenantId);
  const tenantSnap = await getDoc(tenantRef);
  if (!tenantSnap.exists()) throw new Error('Store not found.');

  const ownerUid = String(tenantSnap.get('ownerUid') || '');
  const curTrial = tsToMs(tenantSnap.get('trialEndsAt'), 0);
  const curExp = tsToMs(tenantSnap.get('subscriptionExpiresAt'), 0);
  const nowMs = Date.now();
  const effectiveReset = resetFromToday || days === 0;
  const baseMs = effectiveReset ? nowMs : Math.max(nowMs, curTrial, curExp);
  const newTrialEnd = baseMs + days * DAY_MS;
  const subStatus = newTrialEnd <= nowMs ? 'EXPIRED' : 'TRIAL';

  const details =
    days === 0
      ? 'Set store trial limit to 0 days (expired)'
      : effectiveReset
        ? `Set store trial limit to ${days} days from today`
        : `Extended free trial by ${days} days`;

  const batch = writeBatch(storeDb);
  batch.update(tenantRef, {
    subscriptionStatus: subStatus,
    subscriptionPlan: 'TRIAL',
    trialEndsAt: newTrialEnd,
    subscriptionExpiresAt: newTrialEnd,
    lastActivityType: 'SUBSCRIPTION',
    lastActivityDetails: details,
    lastActivityAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  });
  batch.set(doc(collection(tenantRef, 'audit_logs')), {
    ownerUid,
    action: 'EXTEND_TRIAL',
    actorUid: uid,
    actorEmail: sanitizeText(email, 160),
    targetTenant: tenantId,
    referenceId: tenantId,
    details,
    timestamp: serverTimestamp(),
  });
  await batch.commit();
}

export async function updateTenantStatusAdmin(
  tenantId: string,
  newStatus: 'ACTIVE' | 'SUSPENDED' | 'ARCHIVED',
): Promise<void> {
  const { uid, email, db: storeDb } = requireAdminAuth();
  const tenantRef = doc(storeDb, 'tenants', tenantId);
  const tenantSnap = await getDoc(tenantRef);
  const ownerUid = String(tenantSnap.get('ownerUid') || '');

  const actionMap = {
    ACTIVE: ['REACTIVATE_STORE', 'Store account activated by Platform Admin'],
    SUSPENDED: ['PAUSE_STORE', 'Store account paused by Platform Admin'],
    ARCHIVED: ['ARCHIVE_STORE', 'Store account moved to Archived list by Platform Admin'],
  } as const;
  const [auditAction, details] = actionMap[newStatus];

  const updates: Record<string, unknown> = {
    status: newStatus,
    lastActivityType: 'SUBSCRIPTION',
    lastActivityDetails: details,
    lastActivityAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  };
  if (newStatus === 'ARCHIVED') updates.archivedAt = serverTimestamp();
  else if (newStatus === 'ACTIVE') updates.archivedAt = deleteField();

  const batch = writeBatch(storeDb);
  batch.update(tenantRef, updates);
  if (ownerUid) {
    batch.set(doc(collection(tenantRef, 'audit_logs')), {
      ownerUid,
      action: auditAction,
      actorUid: uid,
      actorEmail: sanitizeText(email, 160),
      targetTenant: tenantId,
      referenceId: tenantId,
      details,
      timestamp: serverTimestamp(),
    });
  }
  await batch.commit();
}

export function subscribeAllSupportThreadsAdmin(
  isAdmin: boolean,
  onThreads: (threads: SupportThread[]) => void,
): Unsubscribe {
  if (!db || !isAdmin) return () => {};
  return onSnapshot(
    collection(db, 'support_threads'),
    (snap) => {
      const list = snap.docs
        .map((d) => mapSupportThread(d))
        .filter((t): t is SupportThread => t !== null)
        .sort((a, b) => {
          const ua = a.unreadByAdminCount > 0 ? 0 : 1;
          const ub = b.unreadByAdminCount > 0 ? 0 : 1;
          if (ua !== ub) return ua - ub;
          const sa = a.status === 'OPEN' ? 0 : 1;
          const sb = b.status === 'OPEN' ? 0 : 1;
          if (sa !== sb) return sa - sb;
          return Math.max(b.lastMessageAt, b.updatedAt) - Math.max(a.lastMessageAt, a.updatedAt);
        });
      onThreads(list);
    },
    () => {},
  );
}

export function subscribeAdminSupportMessages(
  tenantId: string,
  isAdmin: boolean,
  onMsgs: (msgs: SupportMessage[]) => void,
): Unsubscribe {
  if (!db || !isAdmin || !tenantId) return () => {};
  return onSnapshot(
    collection(db, 'support_threads', tenantId, 'messages'),
    (snap) => onMsgs(snap.docs.map(mapSupportMessage).sort((a, b) => a.createdAt - b.createdAt)),
    () => onMsgs([]),
  );
}

export async function sendAdminSupportReply(input: {
  tenantId: string;
  text: string;
  imageBase64: string;
}): Promise<void> {
  const { uid, email, db: storeDb } = requireAdminAuth();
  const cleanText = sanitizeText(input.text, 1500);
  const cleanImg = input.imageBase64.trim();
  const hasImg = cleanImg.length >= 100;
  if (!cleanText && !hasImg) throw new Error('Enter a reply or attach a screenshot.');
  if (cleanImg.length > 720_000) throw new Error('Image is too large.');

  const tenantSnap = await getDoc(doc(storeDb, 'tenants', input.tenantId));
  if (!tenantSnap.exists()) throw new Error('Store not found.');
  const ownerUid = String(tenantSnap.get('ownerUid') || '');
  const storeName = sanitizeText(tenantSnap.get('name'), 120, 'Pharmacy');
  const storeEmail = sanitizeText(tenantSnap.get('email'), 160);

  const threadRef = doc(storeDb, 'support_threads', input.tenantId);
  const threadSnap = await getDoc(threadRef);
  const msgRef = doc(collection(threadRef, 'messages'));
  const preview = sanitizeText(cleanText || 'Screenshot attached', 400);

  const batch = writeBatch(storeDb);
  if (!threadSnap.exists()) {
    const createPayload: Record<string, unknown> = {
      tenantId: input.tenantId,
      storeName,
      ownerUid,
      status: 'OPEN',
      lastMessageText: preview,
      lastSenderRole: 'ADMIN',
      lastHasImage: hasImg,
      lastMessageAt: serverTimestamp(),
      unreadByAdminCount: 0,
      unreadByStoreCount: 1,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    };
    if (storeEmail) createPayload.ownerEmail = storeEmail;
    batch.set(threadRef, createPayload);
  } else {
    batch.update(threadRef, {
      lastMessageText: preview,
      lastSenderRole: 'ADMIN',
      lastHasImage: hasImg,
      lastMessageAt: serverTimestamp(),
      unreadByAdminCount: 0,
      unreadByStoreCount: increment(1),
      updatedAt: serverTimestamp(),
    });
  }

  const msgPayload: Record<string, unknown> = {
    tenantId: input.tenantId,
    ownerUid,
    senderUid: uid,
    senderName: 'Support Admin',
    senderEmail: sanitizeText(email, 160),
    senderRole: 'ADMIN',
    text: cleanText,
    createdAt: serverTimestamp(),
  };
  if (hasImg) msgPayload.imageBase64 = cleanImg;
  batch.set(msgRef, msgPayload);
  await batch.commit();
}

export async function markSupportReadByAdmin(tenantId: string): Promise<void> {
  if (!db || !tenantId) return;
  const ref = doc(db, 'support_threads', tenantId);
  const snap = await getDoc(ref);
  if (snap.exists() && Number(snap.get('unreadByAdminCount') || 0) > 0) {
    await updateDoc(ref, { unreadByAdminCount: 0, updatedAt: serverTimestamp() });
  }
}

export async function toggleSupportStatusAdmin(tenantId: string, status: 'OPEN' | 'RESOLVED'): Promise<void> {
  if (!db || !tenantId) return;
  const ref = doc(db, 'support_threads', tenantId);
  const snap = await getDoc(ref);
  if (snap.exists()) {
    await updateDoc(ref, {
      status: status === 'RESOLVED' ? 'RESOLVED' : 'OPEN',
      updatedAt: serverTimestamp(),
    });
  }
}

export function getStoreDueSummary(store: AdminPharmacySummary, nowMs = Date.now()) {
  return {
    effectiveExpiryAt: getEffectiveExpiryAt(store),
    isFeeDue: isTenantSubscriptionExpired(store, nowMs),
    isDueSoon: isTenantExpiringSoon(store, nowMs),
  };
}
