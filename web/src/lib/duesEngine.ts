import { cleanMoney } from './security';
import type { Customer, Sale } from '../types/models';

export interface CustomerDueSummary {
  customer: Customer;
  openBills: Sale[];
  billsDueSum: number;
  effectiveDue: number;
  isDrifted: boolean;
}

export interface DuesOverview {
  accounts: CustomerDueSummary[];
  pendingAccounts: CustomerDueSummary[];
  unlinkedDueBills: Sale[];
  totalPendingDues: number;
  totalPendingCount: number;
  accountByCustomerId: Map<string, CustomerDueSummary>;
}

export interface AllocatableSaleInput {
  id: string;
  totalAmount: number;
  amountPaid: number;
  timestampMs: number;
  wasUnlinked: boolean;
  linkedToTargetCustomer: boolean;
}

export interface SaleAllocationUpdate {
  saleId: string;
  newAmountPaid: number;
  appliedAmount: number;
  linkCustomer: boolean;
}

export interface PaymentAllocationResult {
  saleUpdates: SaleAllocationUpdate[];
  newCustomerBalance: number;
  appliedToSales: number;
  appliedToStandaloneBalance: number;
}

export function normalizePhoneDigits(raw?: string | null): string {
  const digits = String(raw || '').replace(/\D+/g, '');
  if (!digits) return '';
  return digits.length > 10 ? digits.slice(-10) : digits;
}

export function isGenericWalkInName(raw?: string | null): boolean {
  const n = String(raw || '').trim().toLowerCase();
  return !n || n === 'walk-in customer' || n === 'walk in customer' || n === 'walk-in' || n === 'walkin';
}

export function getSaleDueAmount(sale: Pick<Sale, 'status' | 'totalAmount' | 'amountPaid'>): number {
  if (sale.status && sale.status !== 'COMPLETED') return 0;
  return cleanMoney(Math.max(0, Number(sale.totalAmount || 0) - Number(sale.amountPaid || 0)));
}

export function findMatchingCustomer<T extends { id: string; name: string; phone?: string }>(
  customers: T[],
  customerName: string,
  customerPhone?: string,
): T | null {
  const cleanName = String(customerName || '').trim().toLowerCase();
  const normPhone = normalizePhoneDigits(customerPhone);

  if (normPhone) {
    const byPhone = customers.find((c) => normalizePhoneDigits(c.phone) === normPhone);
    if (byPhone) return byPhone;
  }

  if (!cleanName) return null;

  // Avoid merging distinct walk-ins that supplied different phone numbers
  const byName = customers.find((c) => {
    const cName = String(c.name || '').trim().toLowerCase();
    if (cName !== cleanName) return false;
    const cPhone = normalizePhoneDigits(c.phone);
    if (normPhone && cPhone && cPhone !== normPhone) return false;
    if (normPhone && !cPhone && isGenericWalkInName(cleanName)) return false;
    if (!normPhone && cPhone && isGenericWalkInName(cleanName)) return false;
    return true;
  });

  return byName || null;
}

export function doesSaleMatchCustomer(
  sale: Pick<Sale, 'customerId' | 'customerName' | 'customerPhone'>,
  customer: Pick<Customer, 'id' | 'name' | 'phone'>,
  knownCustomerIds: Set<string>,
): boolean {
  if (sale.customerId && sale.customerId === customer.id) return true;
  const isUnlinked = !sale.customerId || !knownCustomerIds.has(sale.customerId);
  if (!isUnlinked) return false;

  const salePhone = normalizePhoneDigits(sale.customerPhone);
  const custPhone = normalizePhoneDigits(customer.phone);
  if (salePhone && custPhone) return salePhone === custPhone;

  const saleName = String(sale.customerName || '').trim().toLowerCase();
  const custName = String(customer.name || '').trim().toLowerCase();
  if (!saleName || saleName !== custName) return false;

  if (salePhone && !custPhone && isGenericWalkInName(saleName)) return false;
  if (!salePhone && custPhone && isGenericWalkInName(custName)) return false;
  return true;
}

export function computeDuesOverview(customers: Customer[], sales: Sale[]): DuesOverview {
  const knownCustomerIds = new Set(customers.map((c) => c.id));
  const openBillsByCustId = new Map<string, Sale[]>();
  const unlinkedDueBills: Sale[] = [];

  for (const s of sales) {
    const due = getSaleDueAmount(s);
    if (due < 0.01) continue;

    if (s.customerId && knownCustomerIds.has(s.customerId)) {
      const list = openBillsByCustId.get(s.customerId) || [];
      list.push(s);
      openBillsByCustId.set(s.customerId, list);
      continue;
    }

    const matched = customers.find((c) => doesSaleMatchCustomer(s, c, knownCustomerIds));
    if (matched) {
      const list = openBillsByCustId.get(matched.id) || [];
      list.push(s);
      openBillsByCustId.set(matched.id, list);
    } else {
      unlinkedDueBills.push(s);
    }
  }

  unlinkedDueBills.sort((a, b) => b.timestamp - a.timestamp);

  const accountByCustomerId = new Map<string, CustomerDueSummary>();
  const accounts: CustomerDueSummary[] = customers.map((customer) => {
    const openBills = (openBillsByCustId.get(customer.id) || []).sort((a, b) => b.timestamp - a.timestamp);
    const billsDueSum = cleanMoney(openBills.reduce((sum, s) => sum + getSaleDueAmount(s), 0));
    const storedBal = cleanMoney(Math.max(0, Number(customer.balance || 0)));
    const effectiveDue = cleanMoney(Math.max(storedBal, billsDueSum));
    const summary: CustomerDueSummary = {
      customer,
      openBills,
      billsDueSum,
      effectiveDue,
      isDrifted: Math.abs(storedBal - billsDueSum) >= 0.01,
    };
    accountByCustomerId.set(customer.id, summary);
    return summary;
  });

  const pendingAccounts = accounts
    .filter((a) => a.effectiveDue >= 0.01)
    .sort((a, b) => b.effectiveDue - a.effectiveDue);

  const accountsDueSum = pendingAccounts.reduce((sum, a) => sum + a.effectiveDue, 0);
  const unlinkedDueSum = unlinkedDueBills.reduce((sum, s) => sum + getSaleDueAmount(s), 0);
  const totalPendingDues = cleanMoney(accountsDueSum + unlinkedDueSum);

  return {
    accounts,
    pendingAccounts,
    unlinkedDueBills,
    totalPendingDues,
    totalPendingCount: pendingAccounts.length + unlinkedDueBills.length,
    accountByCustomerId,
  };
}

export function planCustomerPaymentAllocation(input: {
  paymentAmount: number;
  targetSaleId?: string | null;
  currentStoredBalance: number;
  candidateSales: AllocatableSaleInput[];
}): PaymentAllocationResult {
  const cleanPay = cleanMoney(Math.max(0, input.paymentAmount));
  const sorted = [...input.candidateSales].sort((a, b) => {
    if (a.timestampMs !== b.timestampMs) return a.timestampMs - b.timestampMs;
    return a.id.localeCompare(b.id);
  });

  const orderedQueue: AllocatableSaleInput[] = [];
  if (input.targetSaleId) {
    const target = sorted.find((s) => s.id === input.targetSaleId);
    if (target) orderedQueue.push(target);
  }
  for (const s of sorted) {
    if (input.targetSaleId && s.id === input.targetSaleId) continue;
    orderedQueue.push(s);
  }

  let preLinkedBillsDue = 0;
  for (const s of sorted) {
    const due = cleanMoney(Math.max(0, s.totalAmount - s.amountPaid));
    if (s.linkedToTargetCustomer && due >= 0.01) {
      preLinkedBillsDue = cleanMoney(preLinkedBillsDue + due);
    }
  }

  const standaloneOpening = cleanMoney(Math.max(0, cleanMoney(input.currentStoredBalance) - preLinkedBillsDue));
  let remaining = cleanPay;
  let appliedToSales = 0;
  const newPaidMap = new Map<string, number>();
  const saleUpdates: SaleAllocationUpdate[] = [];

  for (const s of orderedQueue) {
    const total = cleanMoney(Math.max(0, s.totalAmount));
    const curPaid = cleanMoney(Math.max(0, Math.min(total, s.amountPaid)));
    const due = cleanMoney(Math.max(0, total - curPaid));
    newPaidMap.set(s.id, curPaid);

    if (due < 0.01 || remaining < 0.01) continue;
    const applyAmt = cleanMoney(Math.min(remaining, due));
    if (applyAmt < 0.01) continue;

    const newPaid = cleanMoney(Math.min(total, curPaid + applyAmt));
    if (newPaid <= curPaid) continue;

    newPaidMap.set(s.id, newPaid);
    remaining = cleanMoney(Math.max(0, remaining - applyAmt));
    appliedToSales = cleanMoney(appliedToSales + applyAmt);
    saleUpdates.push({
      saleId: s.id,
      newAmountPaid: newPaid,
      appliedAmount: applyAmt,
      linkCustomer: s.wasUnlinked,
    });
  }

  // Recompute authoritative post-payment balance strictly from all remaining open bills + any unbacked opening balance
  let postBillsDueSum = 0;
  for (const s of sorted) {
    const total = cleanMoney(Math.max(0, s.totalAmount));
    const postPaid = newPaidMap.get(s.id) ?? cleanMoney(Math.max(0, Math.min(total, s.amountPaid)));
    const postDue = cleanMoney(Math.max(0, total - postPaid));
    if (postDue >= 0.01) {
      postBillsDueSum = cleanMoney(postBillsDueSum + postDue);
    }
  }

  const appliedToStandaloneBalance = cleanMoney(Math.min(standaloneOpening, remaining));
  const postStandalone = cleanMoney(Math.max(0, standaloneOpening - appliedToStandaloneBalance));

  return {
    saleUpdates,
    newCustomerBalance: cleanMoney(postBillsDueSum + postStandalone),
    appliedToSales,
    appliedToStandaloneBalance,
  };
}
