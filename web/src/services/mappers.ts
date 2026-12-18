import type { DocumentSnapshot } from 'firebase/firestore';
import {
  DEFAULT_STORE_SETTINGS,
  DEFAULT_SUBSCRIPTION_CONFIG,
  type AuditLog,
  type Batch,
  type Customer,
  type CustomerPayment,
  type Membership,
  type PaymentProofRequest,
  type Product,
  type Purchase,
  type PurchaseItem,
  type PurchaseReturn,
  type Sale,
  type SaleItem,
  type SalesReturn,
  type StoreSettings,
  type SubscriptionConfig,
  type SubscriptionPayment,
  type Supplier,
  type SupplierPayment,
  type SupportMessage,
  type SupportThread,
  type Tenant,
} from '../types/models';
import { cleanMoney, tsToMs } from '../lib/security';

const num = (v: unknown, fb = 0): number => (typeof v === 'number' && Number.isFinite(v) ? v : fb);
const str = (v: unknown, fb = ''): string => (typeof v === 'string' ? v : fb);
const bool = (v: unknown, fb = false): boolean => (typeof v === 'boolean' ? v : fb);

export function mapTenant(snap: DocumentSnapshot): Tenant {
  const d = snap.data() || {};
  return {
    tenantId: snap.id,
    ownerUid: str(d.ownerUid),
    name: str(d.name),
    legalName: str(d.legalName),
    phone: str(d.phone),
    email: str(d.email),
    address: str(d.address),
    gstin: str(d.gstin),
    status: str(d.status, 'ACTIVE'),
    todaySalesTotal: cleanMoney(num(d.todaySalesTotal)),
    todaySalesCount: Math.trunc(num(d.todaySalesCount)),
    todaySalesDate: str(d.todaySalesDate),
    totalSalesCount: Math.trunc(num(d.totalSalesCount)),
    lastActivityType: str(d.lastActivityType),
    lastActivityDetails: str(d.lastActivityDetails),
    lastActivityAt: tsToMs(d.lastActivityAt, 0),
    subscriptionStatus: str(d.subscriptionStatus, 'TRIAL'),
    subscriptionPlan: str(d.subscriptionPlan, 'TRIAL'),
    subscriptionFee: cleanMoney(num(d.subscriptionFee)),
    trialEndsAt: tsToMs(d.trialEndsAt, 0),
    subscriptionExpiresAt: tsToMs(d.subscriptionExpiresAt, 0),
    lastPaymentAt: tsToMs(d.lastPaymentAt, 0),
    archivedAt: tsToMs(d.archivedAt, 0),
    createdAt: tsToMs(d.createdAt, Date.now()),
  };
}

export function mapMembership(snap: DocumentSnapshot): Membership {
  const d = snap.data() || {};
  return {
    uid: snap.id,
    email: str(d.email),
    name: str(d.name),
    role: str(d.role, 'STAFF'),
    status: str(d.status, 'ACTIVE'),
    tenantId: str(d.tenantId),
    joinedAt: tsToMs(d.joinedAt, Date.now()),
  };
}

export function mapProduct(snap: DocumentSnapshot): Product {
  const d = snap.data() || {};
  return {
    id: snap.id,
    name: str(d.name),
    code: str(d.code),
    genericName: str(d.genericName),
    category: str(d.category, 'General'),
    manufacturer: str(d.manufacturer),
    unit: str(d.unit, 'Strip'),
    purchasePrice: cleanMoney(num(d.purchasePrice)),
    sellingPrice: cleanMoney(num(d.sellingPrice)),
    reorderLevel: Math.trunc(num(d.reorderLevel, 10)),
    taxRate: num(d.taxRate, 0),
    hsnCode: str(d.hsnCode),
    totalStock: Math.trunc(num(d.totalStock)),
    createdAt: tsToMs(d.createdAt, Date.now()),
  };
}

export function mapBatch(snap: DocumentSnapshot): Batch {
  const d = snap.data() || {};
  return {
    id: snap.id,
    productId: str(d.productId),
    batchNumber: str(d.batchNumber),
    mfgDate: tsToMs(d.mfgDate, 0),
    expiryDate: tsToMs(d.expiryDate, 0),
    purchasePrice: cleanMoney(num(d.purchasePrice)),
    sellingPrice: cleanMoney(num(d.sellingPrice)),
    quantity: Math.trunc(num(d.quantity)),
    updatedAt: tsToMs(d.updatedAt, Date.now()),
  };
}

export function mapSale(snap: DocumentSnapshot): Sale {
  const d = snap.data() || {};
  const rawItems = Array.isArray(d.items) ? d.items : [];
  const items: SaleItem[] = rawItems.map((it: Record<string, unknown>, idx: number) => {
    const qty = Math.max(1, Math.trunc(num(it.quantity, 1)));
    const price = cleanMoney(num(it.price));
    return {
      id: str(it.id, `${snap.id}-${idx}`),
      batchId: str(it.batchId),
      batchNumber: str(it.batchNumber),
      mfgDate: tsToMs(it.mfgDate, 0),
      expiryDate: tsToMs(it.expiryDate, 0),
      productId: str(it.productId),
      productName: str(it.productName),
      hsnCode: str(it.hsnCode),
      unit: str(it.unit),
      gstRate: num(it.gstRate),
      quantity: qty,
      mrp: cleanMoney(num(it.mrp, price)),
      price,
      discountPercent: Math.max(0, Math.min(100, num(it.discountPercent))),
      discountAmount: cleanMoney(num(it.discountAmount)),
      taxableAmount: cleanMoney(num(it.taxableAmount)),
      cgstAmount: cleanMoney(num(it.cgstAmount)),
      sgstAmount: cleanMoney(num(it.sgstAmount)),
      igstAmount: cleanMoney(num(it.igstAmount)),
      taxAmount: cleanMoney(num(it.taxAmount)),
      subtotal: cleanMoney(num(it.subtotal)),
    };
  });
  return {
    id: snap.id,
    invoiceNumber: str(d.invoiceNumber),
    customerId: str(d.customerId),
    customerName: str(d.customerName, 'Walk-in Customer'),
    customerContactPerson: str(d.customerContactPerson),
    customerPhone: str(d.customerPhone),
    customerAddress: str(d.customerAddress),
    customerGstin: str(d.customerGstin),
    customerDlNo: str(d.customerDlNo),
    placeOfSupply: str(d.placeOfSupply),
    items,
    taxType: str(d.taxType, 'INTRA_STATE'),
    taxableAmount: cleanMoney(num(d.taxableAmount)),
    totalDiscount: cleanMoney(num(d.totalDiscount)),
    cgstAmount: cleanMoney(num(d.cgstAmount)),
    sgstAmount: cleanMoney(num(d.sgstAmount)),
    igstAmount: cleanMoney(num(d.igstAmount)),
    totalTax: cleanMoney(num(d.totalTax)),
    totalAmount: cleanMoney(num(d.totalAmount)),
    amountPaid: cleanMoney(num(d.amountPaid)),
    paymentMethod: str(d.paymentMethod, 'Cash'),
    status: str(d.status, 'COMPLETED'),
    timestamp: tsToMs(d.timestamp, Date.now()),
    createdBy: str(d.createdBy),
  };
}

export function mapPurchase(snap: DocumentSnapshot): Purchase {
  const d = snap.data() || {};
  const rawItems = Array.isArray(d.items) ? d.items : [];
  const items: PurchaseItem[] = rawItems.map((it: Record<string, unknown>, idx: number) => {
    const sellingPrice = cleanMoney(num(it.sellingPrice));
    return {
      id: str(it.id, `${snap.id}-${idx}`),
      productId: str(it.productId),
      productName: str(it.productName),
      hsnCode: str(it.hsnCode),
      unit: str(it.unit),
      gstRate: num(it.gstRate),
      batchId: str(it.batchId),
      batchNumber: str(it.batchNumber),
      mfgDate: tsToMs(it.mfgDate, 0),
      expiryDate: tsToMs(it.expiryDate, 0),
      quantity: Math.trunc(num(it.quantity, 1)),
      mrp: cleanMoney(num(it.mrp, sellingPrice)),
      purchasePrice: cleanMoney(num(it.purchasePrice)),
      sellingPrice,
      discountPercent: Math.max(0, Math.min(100, num(it.discountPercent))),
      discountAmount: cleanMoney(num(it.discountAmount)),
      taxableAmount: cleanMoney(num(it.taxableAmount)),
      cgstAmount: cleanMoney(num(it.cgstAmount)),
      sgstAmount: cleanMoney(num(it.sgstAmount)),
      igstAmount: cleanMoney(num(it.igstAmount)),
      taxAmount: cleanMoney(num(it.taxAmount)),
      subtotal: cleanMoney(num(it.subtotal)),
    };
  });
  return {
    id: snap.id,
    invoiceNumber: str(d.invoiceNumber),
    supplierId: str(d.supplierId),
    supplierName: str(d.supplierName, 'General Supplier'),
    supplierContactPerson: str(d.supplierContactPerson),
    supplierPhone: str(d.supplierPhone),
    supplierAddress: str(d.supplierAddress),
    supplierGstin: str(d.supplierGstin),
    supplierDlNo: str(d.supplierDlNo),
    placeOfSupply: str(d.placeOfSupply),
    purchaseDate: tsToMs(d.purchaseDate, Date.now()),
    items,
    taxType: str(d.taxType, 'INTRA_STATE'),
    taxableAmount: cleanMoney(num(d.taxableAmount)),
    totalDiscount: cleanMoney(num(d.totalDiscount)),
    cgstAmount: cleanMoney(num(d.cgstAmount)),
    sgstAmount: cleanMoney(num(d.sgstAmount)),
    igstAmount: cleanMoney(num(d.igstAmount)),
    totalTax: cleanMoney(num(d.totalTax)),
    totalAmount: cleanMoney(num(d.totalAmount)),
    amountPaid: cleanMoney(num(d.amountPaid)),
    outstanding: cleanMoney(num(d.outstanding)),
    paymentStatus: str(d.paymentStatus, 'UNPAID'),
    paymentMethod: str(d.paymentMethod, 'Cash'),
    timestamp: tsToMs(d.timestamp, Date.now()),
    createdBy: str(d.createdBy),
  };
}

export function mapCustomer(snap: DocumentSnapshot): Customer {
  const d = snap.data() || {};
  return {
    id: snap.id,
    name: str(d.name),
    contactPerson: str(d.contactPerson),
    phone: str(d.phone),
    email: str(d.email),
    address: str(d.address),
    gstin: str(d.gstin),
    drugLicenseNumber: str(d.drugLicenseNumber),
    placeOfSupply: str(d.placeOfSupply),
    balance: cleanMoney(num(d.balance)),
    createdAt: tsToMs(d.createdAt, Date.now()),
  };
}

export function mapSupplier(snap: DocumentSnapshot): Supplier {
  const d = snap.data() || {};
  return {
    id: snap.id,
    name: str(d.name),
    contactPerson: str(d.contactPerson),
    phone: str(d.phone),
    email: str(d.email),
    address: str(d.address),
    gstin: str(d.gstin),
    drugLicenseNumber: str(d.drugLicenseNumber),
    placeOfSupply: str(d.placeOfSupply),
    balance: cleanMoney(num(d.balance)),
    createdAt: tsToMs(d.createdAt, Date.now()),
  };
}

export function mapCustomerPayment(snap: DocumentSnapshot): CustomerPayment {
  const d = snap.data() || {};
  return {
    id: snap.id,
    customerId: str(d.customerId),
    customerName: str(d.customerName),
    saleId: str(d.saleId),
    amount: cleanMoney(num(d.amount)),
    paymentMethod: str(d.paymentMethod, 'Cash'),
    reference: str(d.reference),
    timestamp: tsToMs(d.timestamp, Date.now()),
    createdBy: str(d.createdBy),
  };
}

export function mapSupplierPayment(snap: DocumentSnapshot): SupplierPayment {
  const d = snap.data() || {};
  return {
    id: snap.id,
    supplierId: str(d.supplierId),
    supplierName: str(d.supplierName),
    purchaseId: str(d.purchaseId),
    amount: cleanMoney(num(d.amount)),
    paymentMethod: str(d.paymentMethod, 'Bank Transfer'),
    reference: str(d.reference),
    timestamp: tsToMs(d.timestamp, Date.now()),
    createdBy: str(d.createdBy),
  };
}

export function mapSalesReturn(snap: DocumentSnapshot): SalesReturn {
  const d = snap.data() || {};
  return {
    id: snap.id,
    saleId: str(d.saleId),
    invoiceNumber: str(d.invoiceNumber),
    customerId: str(d.customerId),
    totalRefund: cleanMoney(num(d.totalRefund)),
    reason: str(d.reason),
    timestamp: tsToMs(d.timestamp, Date.now()),
    createdBy: str(d.createdBy),
  };
}

export function mapPurchaseReturn(snap: DocumentSnapshot): PurchaseReturn {
  const d = snap.data() || {};
  return {
    id: snap.id,
    purchaseId: str(d.purchaseId),
    supplierId: str(d.supplierId),
    totalAmount: cleanMoney(num(d.totalAmount)),
    reason: str(d.reason),
    timestamp: tsToMs(d.timestamp, Date.now()),
    createdBy: str(d.createdBy),
  };
}

export function mapAuditLog(snap: DocumentSnapshot): AuditLog {
  const d = snap.data() || {};
  return {
    id: snap.id,
    action: str(d.action),
    actorUid: str(d.actorUid),
    actorEmail: str(d.actorEmail),
    targetTenant: str(d.targetTenant),
    referenceId: str(d.referenceId),
    details: str(d.details),
    timestamp: tsToMs(d.timestamp, Date.now()),
  };
}

export function mapStoreSettings(snap: DocumentSnapshot): StoreSettings {
  if (!snap.exists()) return { ...DEFAULT_STORE_SETTINGS };
  const d = snap.data() || {};
  return {
    storeName: str(d.storeName, DEFAULT_STORE_SETTINGS.storeName),
    legalName: str(d.legalName, DEFAULT_STORE_SETTINGS.legalName),
    phone: str(d.phone, DEFAULT_STORE_SETTINGS.phone),
    email: str(d.email, DEFAULT_STORE_SETTINGS.email),
    address: str(d.address, DEFAULT_STORE_SETTINGS.address),
    gstin: str(d.gstin, DEFAULT_STORE_SETTINGS.gstin),
    drugLicenseNumber: str(d.drugLicenseNumber, DEFAULT_STORE_SETTINGS.drugLicenseNumber),
    tagline: str(d.tagline, DEFAULT_STORE_SETTINGS.tagline),
    placeOfSupply: str(d.placeOfSupply, DEFAULT_STORE_SETTINGS.placeOfSupply),
    bankName: str(d.bankName, DEFAULT_STORE_SETTINGS.bankName),
    bankBranch: str(d.bankBranch, DEFAULT_STORE_SETTINGS.bankBranch),
    bankAccountNumber: str(d.bankAccountNumber, DEFAULT_STORE_SETTINGS.bankAccountNumber),
    bankIfsc: str(d.bankIfsc, DEFAULT_STORE_SETTINGS.bankIfsc),
    upiId: str(d.upiId, DEFAULT_STORE_SETTINGS.upiId),
    invoiceTerms: str(d.invoiceTerms, DEFAULT_STORE_SETTINGS.invoiceTerms),
    invoicePrefix: str(d.invoicePrefix, DEFAULT_STORE_SETTINGS.invoicePrefix),
    taxRate: num(d.taxRate, DEFAULT_STORE_SETTINGS.taxRate),
    lowStockThreshold: Math.trunc(num(d.lowStockThreshold, DEFAULT_STORE_SETTINGS.lowStockThreshold)),
    gstEnabled: bool(d.gstEnabled, true),
  };
}

export function mapSubscriptionConfig(snap: DocumentSnapshot): SubscriptionConfig {
  if (!snap.exists()) return { ...DEFAULT_SUBSCRIPTION_CONFIG };
  const d = snap.data() || {};
  return {
    monthlyFee: num(d.monthlyFee, DEFAULT_SUBSCRIPTION_CONFIG.monthlyFee),
    monthlyDays: Math.trunc(num(d.monthlyDays, DEFAULT_SUBSCRIPTION_CONFIG.monthlyDays)),
    yearlyFee: num(d.yearlyFee, DEFAULT_SUBSCRIPTION_CONFIG.yearlyFee),
    yearlyDays: Math.trunc(num(d.yearlyDays, DEFAULT_SUBSCRIPTION_CONFIG.yearlyDays)),
    defaultTrialDays: Math.trunc(num(d.defaultTrialDays, DEFAULT_SUBSCRIPTION_CONFIG.defaultTrialDays)),
    qrImageBase64: str(d.qrImageBase64),
    paymentNote: str(d.paymentNote, DEFAULT_SUBSCRIPTION_CONFIG.paymentNote),
    updatedBy: str(d.updatedBy),
    updatedAt: tsToMs(d.updatedAt, 0),
  };
}

export function mapPaymentProof(snap: DocumentSnapshot): PaymentProofRequest {
  const d = snap.data() || {};
  return {
    id: snap.id,
    tenantId: str(d.tenantId),
    storeName: str(d.storeName),
    ownerUid: str(d.ownerUid),
    submittedByUid: str(d.submittedByUid),
    submittedByName: str(d.submittedByName),
    submittedByEmail: str(d.submittedByEmail),
    plan: str(d.plan, 'MONTHLY'),
    amount: cleanMoney(num(d.amount)),
    periodDays: Math.trunc(num(d.periodDays, 30)),
    utrReference: str(d.utrReference),
    notes: str(d.notes),
    screenshotBase64: str(d.screenshotBase64),
    status: str(d.status, 'PENDING'),
    adminNote: str(d.adminNote),
    reviewedBy: str(d.reviewedBy),
    submittedAt: tsToMs(d.submittedAt, Date.now()),
    reviewedAt: tsToMs(d.reviewedAt, 0),
  };
}

export function mapSubscriptionPayment(snap: DocumentSnapshot): SubscriptionPayment {
  const d = snap.data() || {};
  return {
    id: snap.id,
    ownerUid: str(d.ownerUid),
    tenantId: str(d.tenantId),
    storeName: str(d.storeName),
    plan: str(d.plan, 'MONTHLY'),
    amount: cleanMoney(num(d.amount)),
    paymentMethod: str(d.paymentMethod, 'UPI'),
    reference: str(d.reference),
    periodDays: Math.trunc(num(d.periodDays, 30)),
    newExpiresAt: tsToMs(d.newExpiresAt, 0),
    recordedBy: str(d.recordedBy),
    notes: str(d.notes),
    timestamp: tsToMs(d.timestamp, Date.now()),
  };
}

export function mapSupportThread(snap: DocumentSnapshot): SupportThread | null {
  if (!snap.exists()) return null;
  const d = snap.data() || {};
  return {
    tenantId: snap.id,
    storeName: str(d.storeName),
    ownerUid: str(d.ownerUid),
    ownerEmail: str(d.ownerEmail),
    status: str(d.status, 'OPEN'),
    lastMessageText: str(d.lastMessageText),
    lastSenderRole: str(d.lastSenderRole, 'STORE'),
    lastHasImage: bool(d.lastHasImage, false),
    lastMessageAt: tsToMs(d.lastMessageAt, 0),
    unreadByAdminCount: Math.trunc(num(d.unreadByAdminCount, 0)),
    unreadByStoreCount: Math.trunc(num(d.unreadByStoreCount, 0)),
    createdAt: tsToMs(d.createdAt, Date.now()),
    updatedAt: tsToMs(d.updatedAt, Date.now()),
  };
}

export function mapSupportMessage(snap: DocumentSnapshot): SupportMessage {
  const d = snap.data() || {};
  return {
    id: snap.id,
    tenantId: str(d.tenantId),
    ownerUid: str(d.ownerUid),
    senderUid: str(d.senderUid),
    senderName: str(d.senderName),
    senderEmail: str(d.senderEmail),
    senderRole: str(d.senderRole, 'STORE'),
    text: str(d.text),
    imageBase64: str(d.imageBase64),
    createdAt: tsToMs(d.createdAt, Date.now()),
  };
}
