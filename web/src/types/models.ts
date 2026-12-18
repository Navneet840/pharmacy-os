import type { User } from 'firebase/auth';

export interface Tenant {
  tenantId: string;
  ownerUid: string;
  name: string;
  legalName: string;
  phone: string;
  email: string;
  address: string;
  gstin: string;
  status: 'ACTIVE' | 'SUSPENDED' | 'ARCHIVED' | string;
  todaySalesTotal: number;
  todaySalesCount: number;
  todaySalesDate: string;
  totalSalesCount: number;
  lastActivityType: string;
  lastActivityDetails: string;
  lastActivityAt: number;
  subscriptionStatus: 'TRIAL' | 'PAID' | 'EXPIRED' | string;
  subscriptionPlan: 'TRIAL' | 'MONTHLY' | 'QUARTERLY' | 'YEARLY' | string;
  subscriptionFee: number;
  trialEndsAt: number;
  subscriptionExpiresAt: number;
  lastPaymentAt: number;
  archivedAt: number;
  createdAt: number;
}

export interface Membership {
  uid: string;
  email: string;
  name: string;
  role: 'OWNER' | 'MANAGER' | 'STAFF' | string;
  status: 'ACTIVE' | 'INACTIVE' | 'REVOKED' | string;
  tenantId: string;
  joinedAt: number;
}

export interface Product {
  id: string;
  name: string;
  code: string;
  genericName: string;
  category: string;
  manufacturer: string;
  unit: string;
  purchasePrice: number;
  sellingPrice: number;
  reorderLevel: number;
  taxRate: number;
  hsnCode: string;
  totalStock: number;
  createdAt: number;
}

export interface Batch {
  id: string;
  productId: string;
  batchNumber: string;
  mfgDate: number;
  expiryDate: number;
  purchasePrice: number;
  sellingPrice: number;
  quantity: number;
  updatedAt: number;
}

export interface SaleItem {
  id: string;
  batchId: string;
  batchNumber: string;
  mfgDate: number;
  expiryDate: number;
  productId: string;
  productName: string;
  hsnCode: string;
  unit: string;
  gstRate: number;
  quantity: number;
  mrp: number;
  price: number;
  discountPercent: number;
  discountAmount: number;
  taxableAmount: number;
  cgstAmount: number;
  sgstAmount: number;
  igstAmount: number;
  taxAmount: number;
  subtotal: number;
}

export interface Sale {
  id: string;
  invoiceNumber: string;
  customerId: string;
  customerName: string;
  customerContactPerson: string;
  customerPhone: string;
  customerAddress: string;
  customerGstin: string;
  customerDlNo: string;
  placeOfSupply: string;
  items: SaleItem[];
  taxType: 'INTRA_STATE' | 'INTER_STATE' | 'NO_GST' | string;
  taxableAmount: number;
  totalDiscount: number;
  cgstAmount: number;
  sgstAmount: number;
  igstAmount: number;
  totalTax: number;
  totalAmount: number;
  amountPaid: number;
  paymentMethod: string;
  status: string;
  timestamp: number;
  createdBy: string;
}

export interface PurchaseItem {
  id: string;
  productId: string;
  productName: string;
  hsnCode: string;
  unit: string;
  gstRate: number;
  batchId: string;
  batchNumber: string;
  mfgDate: number;
  expiryDate: number;
  quantity: number;
  mrp: number;
  purchasePrice: number;
  sellingPrice: number;
  discountPercent: number;
  discountAmount: number;
  taxableAmount: number;
  cgstAmount: number;
  sgstAmount: number;
  igstAmount: number;
  taxAmount: number;
  subtotal: number;
}

export interface Purchase {
  id: string;
  invoiceNumber: string;
  supplierId: string;
  supplierName: string;
  supplierContactPerson: string;
  supplierPhone: string;
  supplierAddress: string;
  supplierGstin: string;
  supplierDlNo: string;
  placeOfSupply: string;
  purchaseDate: number;
  items: PurchaseItem[];
  taxType: 'INTRA_STATE' | 'INTER_STATE' | 'NO_GST' | string;
  taxableAmount: number;
  totalDiscount: number;
  cgstAmount: number;
  sgstAmount: number;
  igstAmount: number;
  totalTax: number;
  totalAmount: number;
  amountPaid: number;
  outstanding: number;
  paymentStatus: 'UNPAID' | 'PARTIAL' | 'PAID' | string;
  paymentMethod: string;
  timestamp: number;
  createdBy: string;
}

export interface Customer {
  id: string;
  name: string;
  contactPerson: string;
  phone: string;
  email: string;
  address: string;
  gstin: string;
  drugLicenseNumber: string;
  placeOfSupply: string;
  balance: number;
  createdAt: number;
}

export interface Supplier {
  id: string;
  name: string;
  contactPerson: string;
  phone: string;
  email: string;
  address: string;
  gstin: string;
  drugLicenseNumber: string;
  placeOfSupply: string;
  balance: number;
  createdAt: number;
}

export interface CustomerPayment {
  id: string;
  customerId: string;
  customerName: string;
  saleId?: string;
  amount: number;
  paymentMethod: string;
  reference: string;
  timestamp: number;
  createdBy: string;
}

export interface SupplierPayment {
  id: string;
  supplierId: string;
  supplierName: string;
  purchaseId: string;
  amount: number;
  paymentMethod: string;
  reference: string;
  timestamp: number;
  createdBy: string;
}

export interface SalesReturn {
  id: string;
  saleId: string;
  invoiceNumber: string;
  customerId: string;
  totalRefund: number;
  reason: string;
  timestamp: number;
  createdBy: string;
}

export interface PurchaseReturn {
  id: string;
  purchaseId: string;
  supplierId: string;
  totalAmount: number;
  reason: string;
  timestamp: number;
  createdBy: string;
}

export interface AuditLog {
  id: string;
  action: string;
  actorUid: string;
  actorEmail: string;
  targetTenant: string;
  referenceId: string;
  details: string;
  timestamp: number;
}

export interface StoreSettings {
  storeName: string;
  legalName: string;
  phone: string;
  email: string;
  address: string;
  gstin: string;
  drugLicenseNumber: string;
  tagline: string;
  placeOfSupply: string;
  bankName: string;
  bankBranch: string;
  bankAccountNumber: string;
  bankIfsc: string;
  upiId: string;
  invoiceTerms: string;
  invoicePrefix: string;
  taxRate: number;
  lowStockThreshold: number;
  gstEnabled: boolean;
}

export interface SubscriptionConfig {
  monthlyFee: number;
  monthlyDays: number;
  yearlyFee: number;
  yearlyDays: number;
  defaultTrialDays: number;
  qrImageBase64: string;
  paymentNote: string;
  updatedBy: string;
  updatedAt: number;
}

export interface PaymentProofRequest {
  id: string;
  tenantId: string;
  storeName: string;
  ownerUid: string;
  submittedByUid: string;
  submittedByName: string;
  submittedByEmail: string;
  plan: 'MONTHLY' | 'YEARLY' | string;
  amount: number;
  periodDays: number;
  utrReference: string;
  notes: string;
  screenshotBase64: string;
  status: 'PENDING' | 'APPROVED' | 'REJECTED' | string;
  adminNote: string;
  reviewedBy: string;
  submittedAt: number;
  reviewedAt: number;
}

export interface SubscriptionPayment {
  id: string;
  ownerUid: string;
  tenantId: string;
  storeName: string;
  plan: string;
  amount: number;
  paymentMethod: string;
  reference: string;
  periodDays: number;
  newExpiresAt: number;
  recordedBy: string;
  notes: string;
  timestamp: number;
}

export interface SupportThread {
  tenantId: string;
  storeName: string;
  ownerUid: string;
  ownerEmail: string;
  status: 'OPEN' | 'RESOLVED' | string;
  lastMessageText: string;
  lastSenderRole: 'STORE' | 'ADMIN' | string;
  lastHasImage: boolean;
  lastMessageAt: number;
  unreadByAdminCount: number;
  unreadByStoreCount: number;
  createdAt: number;
  updatedAt: number;
}

export interface SupportMessage {
  id: string;
  tenantId: string;
  ownerUid: string;
  senderUid: string;
  senderName: string;
  senderEmail: string;
  senderRole: 'STORE' | 'ADMIN' | string;
  text: string;
  imageBase64: string;
  createdAt: number;
}

export interface AdminPharmacySummary {
  tenantId: string;
  ownerUid: string;
  name: string;
  ownerEmail: string;
  phone: string;
  address: string;
  status: 'ACTIVE' | 'SUSPENDED' | 'ARCHIVED' | string;
  userCount: number;
  salesCount: number;
  todaySalesTotal: number;
  todaySalesCount: number;
  todaySalesDate: string;
  lastSaleAt: number;
  lastActivityType: string;
  lastActivityDetails: string;
  lastActivityAt: number;
  subscriptionStatus: string;
  subscriptionPlan: string;
  subscriptionFee: number;
  trialEndsAt: number;
  subscriptionExpiresAt: number;
  lastPaymentAt: number;
  archivedAt: number;
  createdAt: number;
}

export interface AdminStats {
  totalPharmacies: number;
  activePharmacies: number;
  suspendedPharmacies: number;
  archivedPharmacies: number;
  trialPharmacies: number;
  paidPharmacies: number;
  feeDuePharmacies: number;
  totalUsers: number;
  platformTodaySales: number;
  platformTodayBills: number;
  monthlySubscriptionRevenue: number;
  currentMonthRevenue: number;
  currentMonthPaymentsCount: number;
  totalSubscriptionRevenue: number;
  totalPaymentsCount: number;
}

export interface AdminStoreDetail {
  tenantId: string;
  isLoading: boolean;
  recentSales: Sale[];
  recentAuditLogs: AuditLog[];
  staffMembers: Membership[];
  subscriptionPayments: SubscriptionPayment[];
  errorMessage?: string;
}

export interface MonthlyRevenueBucket {
  monthKey: string;
  label: string;
  shortLabel: string;
  totalAmount: number;
  paymentCount: number;
  monthlyPlanAmount: number;
  yearlyPlanAmount: number;
  otherPlanAmount: number;
}

export interface PlanRevenueBreakdown {
  monthlyTotal: number;
  monthlyCount: number;
  yearlyTotal: number;
  yearlyCount: number;
  otherTotal: number;
  otherCount: number;
}

export type AuthState =
  | { kind: 'UNCONFIGURED' }
  | { kind: 'LOADING' }
  | { kind: 'UNAUTHENTICATED' }
  | { kind: 'NO_MEMBERSHIP'; user: User; isPlatformAdmin: boolean }
  | { kind: 'AUTHENTICATED'; user: User; tenant: Tenant; membership: Membership; isPlatformAdmin: boolean }
  | { kind: 'SUBSCRIPTION_EXPIRED'; user: User; tenant: Tenant; membership: Membership; isPlatformAdmin: boolean }
  | { kind: 'REVOKED'; user: User }
  | { kind: 'SUSPENDED'; user: User; tenant: Tenant; isArchived: boolean; isPlatformAdmin: boolean }
  | { kind: 'ERROR'; message: string };

export type StoreNavTab =
  | 'dashboard'
  | 'billing'
  | 'stock'
  | 'purchases'
  | 'customers'
  | 'suppliers'
  | 'returns'
  | 'reports'
  | 'settings'
  | 'support';

export type AdminNavTab = 'overview' | 'stores' | 'proofs' | 'revenue' | 'support';

export const DEFAULT_STORE_SETTINGS: StoreSettings = {
  storeName: 'PharmacyOS Medicals',
  legalName: 'PharmacyOS Healthcare Pvt Ltd',
  phone: '+91 98765 43210',
  email: 'store@pharmacyos.com',
  address: '123 Healthcare Avenue, Medical District',
  gstin: '29ABCDE1234F1Z5',
  drugLicenseNumber: '',
  tagline: 'A single stop for all your Healthcare needs!',
  placeOfSupply: '',
  bankName: '',
  bankBranch: '',
  bankAccountNumber: '',
  bankIfsc: '',
  upiId: '',
  invoiceTerms:
    'Goods once sold will not be taken back.\nOur responsibility ceases as soon as goods leave our premises.\nAll disputes subject to local jurisdiction.',
  invoicePrefix: 'INV',
  taxRate: 12.0,
  lowStockThreshold: 10,
  gstEnabled: true,
};

export const DEFAULT_SUBSCRIPTION_CONFIG: SubscriptionConfig = {
  monthlyFee: 499,
  monthlyDays: 30,
  yearlyFee: 4999,
  yearlyDays: 365,
  defaultTrialDays: 30,
  qrImageBase64: '',
  paymentNote: 'Scan QR with any UPI app, pay for Monthly or Yearly plan, and upload screenshot below.',
  updatedBy: '',
  updatedAt: 0,
};

export const DAY_MS = 24 * 60 * 60 * 1000;

export function getEffectiveExpiryAt(t: Pick<Tenant, 'subscriptionExpiresAt' | 'trialEndsAt' | 'createdAt'>): number {
  if (t.subscriptionExpiresAt > 0) return t.subscriptionExpiresAt;
  if (t.trialEndsAt > 0) return t.trialEndsAt;
  return (t.createdAt || Date.now()) + 30 * DAY_MS;
}

export function getDaysRemaining(
  t: Pick<Tenant, 'subscriptionExpiresAt' | 'trialEndsAt' | 'createdAt'>,
  nowMs = Date.now(),
): number {
  const diff = getEffectiveExpiryAt(t) - nowMs;
  return Math.ceil(diff / DAY_MS);
}

export function isTenantSubscriptionExpired(
  t: Pick<Tenant, 'status' | 'subscriptionStatus' | 'subscriptionExpiresAt' | 'trialEndsAt' | 'createdAt'>,
  nowMs = Date.now(),
): boolean {
  if (t.status === 'ARCHIVED') return false;
  return t.subscriptionStatus === 'EXPIRED' || getEffectiveExpiryAt(t) <= nowMs;
}

export function isTenantExpiringSoon(
  t: Pick<Tenant, 'status' | 'subscriptionStatus' | 'subscriptionExpiresAt' | 'trialEndsAt' | 'createdAt'>,
  nowMs = Date.now(),
): boolean {
  if (t.status !== 'ACTIVE' || isTenantSubscriptionExpired(t, nowMs)) return false;
  const days = getDaysRemaining(t, nowMs);
  return days >= 0 && days <= 5;
}
