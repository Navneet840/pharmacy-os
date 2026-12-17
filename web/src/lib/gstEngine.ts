import type { Product, Purchase, Sale } from '../types/models';
import { cleanMoney } from './security';

export type GstTaxType = 'INTRA_STATE' | 'INTER_STATE' | 'NO_GST';

export interface PharmaHsnPreset {
  hsnCode: string;
  label: string;
  gstRate: number;
  description: string;
}

export interface GstLineBreakdown {
  hsnCode: string;
  gstRate: number;
  quantity: number;
  grossAmount: number;
  taxableAmount: number;
  cgstAmount: number;
  sgstAmount: number;
  igstAmount: number;
  taxAmount: number;
}

export interface GstTotalsSummary {
  taxType: GstTaxType;
  grossTotal: number;
  taxableTotal: number;
  cgstTotal: number;
  sgstTotal: number;
  igstTotal: number;
  taxTotal: number;
}

export interface HsnSummaryRow {
  hsnCode: string;
  description: string;
  gstRate: number;
  quantity: number;
  billCount: number;
  taxableAmount: number;
  cgstAmount: number;
  sgstAmount: number;
  igstAmount: number;
  taxAmount: number;
  grossAmount: number;
}

export const GST_SLABS = [0, 5, 12, 18, 28];

export const PHARMA_HSN_PRESETS: PharmaHsnPreset[] = [
  { hsnCode: '3004', label: 'Medicines 12%', gstRate: 12, description: 'Tablets, Capsules, Syrups & Formulations' },
  { hsnCode: '3004', label: 'Life-Saving 5%', gstRate: 5, description: 'Insulin, Essential & Life-Saving Drugs' },
  { hsnCode: '3002', label: 'Vaccines 5%', gstRate: 5, description: 'Vaccines, Serums & Immunologicals' },
  { hsnCode: '3005', label: 'Surgical 12%', gstRate: 12, description: 'Bandages, Gauze, Plasters & Dressings' },
  { hsnCode: '3006', label: 'First-Aid 12%', gstRate: 12, description: 'Sterile Sutures, Reagents & First-Aid Kits' },
  { hsnCode: '3304', label: 'Derma 18%', gstRate: 18, description: 'Medicated Creams, Skin & Personal Care' },
  { hsnCode: '2106', label: 'Supplements 18%', gstRate: 18, description: 'Protein Powders & Nutraceuticals' },
  { hsnCode: '9018', label: 'Devices 12%', gstRate: 12, description: 'Glucometers, BP Monitors & Syringes' },
  { hsnCode: '3004', label: 'Exempt 0%', gstRate: 0, description: 'Exempt Blood Products & Contraceptives' },
];

export function resolveTaxType(raw?: string | null): GstTaxType {
  if (!raw) return 'INTRA_STATE';
  const upper = raw.toUpperCase();
  if (upper === 'INTER_STATE') return 'INTER_STATE';
  if (upper === 'NO_GST') return 'NO_GST';
  return 'INTRA_STATE';
}

export function sanitizeHsn(hsn: string): string {
  return (hsn || '').trim().toUpperCase().replace(/[^A-Z0-9]/g, '').slice(0, 16);
}

export function calculateInclusiveLine(
  grossAmount: number,
  gstRate: number,
  quantity = 1,
  hsnCode = '',
  taxType: GstTaxType = 'INTRA_STATE',
): GstLineBreakdown {
  const cleanGross = cleanMoney(Math.max(0, grossAmount));
  const cleanRate = Math.min(100, Math.max(0, gstRate));
  const cleanHsn = sanitizeHsn(hsnCode);

  if (taxType === 'NO_GST' || cleanRate <= 0 || cleanGross <= 0) {
    return {
      hsnCode: cleanHsn,
      gstRate: taxType === 'NO_GST' ? 0 : cleanRate,
      quantity: Math.max(0, quantity),
      grossAmount: cleanGross,
      taxableAmount: cleanGross,
      cgstAmount: 0,
      sgstAmount: 0,
      igstAmount: 0,
      taxAmount: 0,
    };
  }

  const taxable = cleanMoney(cleanGross / (1 + cleanRate / 100));
  const tax = cleanMoney(Math.max(0, cleanGross - taxable));
  let cgst = 0;
  let sgst = 0;
  let igst = 0;
  if (taxType === 'INTER_STATE') {
    igst = tax;
  } else {
    cgst = cleanMoney(tax / 2);
    sgst = cleanMoney(Math.max(0, tax - cgst));
  }

  return {
    hsnCode: cleanHsn,
    gstRate: cleanRate,
    quantity: Math.max(0, quantity),
    grossAmount: cleanGross,
    taxableAmount: taxable,
    cgstAmount: cgst,
    sgstAmount: sgst,
    igstAmount: igst,
    taxAmount: tax,
  };
}

export function summarizeGstLines(lines: GstLineBreakdown[], taxType: GstTaxType): GstTotalsSummary {
  return {
    taxType,
    grossTotal: cleanMoney(lines.reduce((s, l) => s + l.grossAmount, 0)),
    taxableTotal: cleanMoney(lines.reduce((s, l) => s + l.taxableAmount, 0)),
    cgstTotal: cleanMoney(lines.reduce((s, l) => s + l.cgstAmount, 0)),
    sgstTotal: cleanMoney(lines.reduce((s, l) => s + l.sgstAmount, 0)),
    igstTotal: cleanMoney(lines.reduce((s, l) => s + l.igstAmount, 0)),
    taxTotal: cleanMoney(lines.reduce((s, l) => s + l.taxAmount, 0)),
  };
}

export function inferHsnDescription(hsnCode: string, gstRate: number): string {
  const clean = sanitizeHsn(hsnCode);
  const exact = PHARMA_HSN_PRESETS.find((p) => p.hsnCode === clean && Math.abs(p.gstRate - gstRate) < 0.01);
  if (exact) return exact.description;
  const byCode = PHARMA_HSN_PRESETS.find((p) => p.hsnCode === clean);
  if (byCode) return byCode.description;
  return !clean || clean === 'UNSPECIFIED' ? 'General Pharmacy Items' : `HSN ${clean} Goods`;
}

export function buildSalesHsnSummary(
  sales: Sale[],
  products: Product[],
  defaultTaxRate = 12,
): HsnSummaryRow[] {
  const productMap = new Map(products.map((p) => [p.id, p]));
  const buckets = new Map<string, HsnSummaryRow>();

  for (const sale of sales) {
    if (sale.status === 'CANCELLED') continue;
    const taxType = resolveTaxType(sale.taxType);
    if (taxType === 'NO_GST') continue;
    const seenKeys = new Set<string>();

    if (sale.items.length > 0) {
      for (const item of sale.items) {
        const prod = productMap.get(item.productId);
        const hsn = sanitizeHsn(item.hsnCode || prod?.hsnCode || '') || '3004';
        const rate =
          item.gstRate > 0
            ? item.gstRate
            : item.taxAmount === 0 && item.taxableAmount > 0
              ? 0
              : prod
                ? prod.taxRate
                : defaultTaxRate;
        const gross = cleanMoney(item.subtotal > 0 ? item.subtotal : item.price * item.quantity);
        const bd =
          item.taxableAmount > 0 || item.taxAmount > 0
            ? {
                hsnCode: hsn,
                gstRate: rate,
                quantity: item.quantity,
                grossAmount: gross,
                taxableAmount: cleanMoney(item.taxableAmount),
                cgstAmount: cleanMoney(item.cgstAmount),
                sgstAmount: cleanMoney(item.sgstAmount),
                igstAmount: cleanMoney(item.igstAmount),
                taxAmount: cleanMoney(item.taxAmount),
              }
            : calculateInclusiveLine(gross, rate, item.quantity, hsn, taxType);

        const key = `${hsn}::${rate}`;
        const existing = buckets.get(key) || {
          hsnCode: hsn,
          description: inferHsnDescription(hsn, rate),
          gstRate: rate,
          quantity: 0,
          billCount: 0,
          taxableAmount: 0,
          cgstAmount: 0,
          sgstAmount: 0,
          igstAmount: 0,
          taxAmount: 0,
          grossAmount: 0,
        };
        existing.quantity += bd.quantity;
        if (!seenKeys.has(key)) {
          existing.billCount += 1;
          seenKeys.add(key);
        }
        existing.taxableAmount = cleanMoney(existing.taxableAmount + bd.taxableAmount);
        existing.cgstAmount = cleanMoney(existing.cgstAmount + bd.cgstAmount);
        existing.sgstAmount = cleanMoney(existing.sgstAmount + bd.sgstAmount);
        existing.igstAmount = cleanMoney(existing.igstAmount + bd.igstAmount);
        existing.taxAmount = cleanMoney(existing.taxAmount + bd.taxAmount);
        existing.grossAmount = cleanMoney(existing.grossAmount + bd.grossAmount);
        buckets.set(key, existing);
      }
    } else if (sale.totalAmount > 0) {
      const rate =
        sale.taxableAmount > 0
          ? Math.round((sale.totalTax / sale.taxableAmount) * 1000) / 10
          : defaultTaxRate;
      const bd =
        sale.taxableAmount > 0 || sale.totalTax > 0
          ? {
              hsnCode: '3004',
              gstRate: rate,
              quantity: 1,
              grossAmount: cleanMoney(sale.totalAmount),
              taxableAmount: cleanMoney(sale.taxableAmount),
              cgstAmount: cleanMoney(sale.cgstAmount),
              sgstAmount: cleanMoney(sale.sgstAmount),
              igstAmount: cleanMoney(sale.igstAmount),
              taxAmount: cleanMoney(sale.totalTax),
            }
          : calculateInclusiveLine(sale.totalAmount, defaultTaxRate, 1, '3004', taxType);
      const key = `${bd.hsnCode}::${bd.gstRate}`;
      const existing = buckets.get(key) || {
        hsnCode: bd.hsnCode,
        description: inferHsnDescription(bd.hsnCode, bd.gstRate),
        gstRate: bd.gstRate,
        quantity: 0,
        billCount: 0,
        taxableAmount: 0,
        cgstAmount: 0,
        sgstAmount: 0,
        igstAmount: 0,
        taxAmount: 0,
        grossAmount: 0,
      };
      existing.quantity += bd.quantity;
      existing.billCount += 1;
      existing.taxableAmount = cleanMoney(existing.taxableAmount + bd.taxableAmount);
      existing.cgstAmount = cleanMoney(existing.cgstAmount + bd.cgstAmount);
      existing.sgstAmount = cleanMoney(existing.sgstAmount + bd.sgstAmount);
      existing.igstAmount = cleanMoney(existing.igstAmount + bd.igstAmount);
      existing.taxAmount = cleanMoney(existing.taxAmount + bd.taxAmount);
      existing.grossAmount = cleanMoney(existing.grossAmount + bd.grossAmount);
      buckets.set(key, existing);
    }
  }

  return Array.from(buckets.values()).sort(
    (a, b) => b.grossAmount - a.grossAmount || a.hsnCode.localeCompare(b.hsnCode),
  );
}

export function buildPurchasesHsnSummary(
  purchases: Purchase[],
  products: Product[],
  defaultTaxRate = 12,
): HsnSummaryRow[] {
  const productMap = new Map(products.map((p) => [p.id, p]));
  const buckets = new Map<string, HsnSummaryRow>();

  for (const purchase of purchases) {
    const taxType = resolveTaxType(purchase.taxType);
    if (taxType === 'NO_GST') continue;
    const seenKeys = new Set<string>();

    if (purchase.items.length > 0) {
      for (const item of purchase.items) {
        const prod = productMap.get(item.productId);
        const hsn = sanitizeHsn(item.hsnCode || prod?.hsnCode || '') || '3004';
        const rate =
          item.gstRate > 0
            ? item.gstRate
            : item.taxAmount === 0 && item.taxableAmount > 0
              ? 0
              : prod
                ? prod.taxRate
                : defaultTaxRate;
        const gross = cleanMoney(item.subtotal > 0 ? item.subtotal : item.purchasePrice * item.quantity);
        const bd =
          item.taxableAmount > 0 || item.taxAmount > 0
            ? {
                hsnCode: hsn,
                gstRate: rate,
                quantity: item.quantity,
                grossAmount: gross,
                taxableAmount: cleanMoney(item.taxableAmount),
                cgstAmount: cleanMoney(item.cgstAmount),
                sgstAmount: cleanMoney(item.sgstAmount),
                igstAmount: cleanMoney(item.igstAmount),
                taxAmount: cleanMoney(item.taxAmount),
              }
            : calculateInclusiveLine(gross, rate, item.quantity, hsn, taxType);

        const key = `${hsn}::${rate}`;
        const existing = buckets.get(key) || {
          hsnCode: hsn,
          description: inferHsnDescription(hsn, rate),
          gstRate: rate,
          quantity: 0,
          billCount: 0,
          taxableAmount: 0,
          cgstAmount: 0,
          sgstAmount: 0,
          igstAmount: 0,
          taxAmount: 0,
          grossAmount: 0,
        };
        existing.quantity += bd.quantity;
        if (!seenKeys.has(key)) {
          existing.billCount += 1;
          seenKeys.add(key);
        }
        existing.taxableAmount = cleanMoney(existing.taxableAmount + bd.taxableAmount);
        existing.cgstAmount = cleanMoney(existing.cgstAmount + bd.cgstAmount);
        existing.sgstAmount = cleanMoney(existing.sgstAmount + bd.sgstAmount);
        existing.igstAmount = cleanMoney(existing.igstAmount + bd.igstAmount);
        existing.taxAmount = cleanMoney(existing.taxAmount + bd.taxAmount);
        existing.grossAmount = cleanMoney(existing.grossAmount + bd.grossAmount);
        buckets.set(key, existing);
      }
    }
  }

  return Array.from(buckets.values()).sort(
    (a, b) => b.grossAmount - a.grossAmount || a.hsnCode.localeCompare(b.hsnCode),
  );
}
