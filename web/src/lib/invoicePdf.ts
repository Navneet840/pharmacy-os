import { jsPDF } from 'jspdf';
import QRCode from 'qrcode';
import { cleanMoney, formatDate, sanitizeText } from './security';
import { inferHsnDescription, resolveTaxType, sanitizeHsn } from './gstEngine';
import type {
  Batch,
  Customer,
  Product,
  Purchase,
  Sale,
  StoreSettings,
  Supplier,
} from '../types/models';

export interface NormalizedInvoiceItem {
  srNo: number;
  productName: string;
  batchNumber: string;
  mfgDate: number;
  expiryDate: number;
  hsnCode: string;
  quantity: number;
  unit: string;
  mrp: number;
  rate: number;
  discountPercent: number;
  discountAmount: number;
  gstRate: number;
  taxableAmount: number;
  cgstAmount: number;
  sgstAmount: number;
  igstAmount: number;
  taxAmount: number;
  subtotal: number;
}

export interface NormalizedHsnRow {
  hsnCode: string;
  description: string;
  gstRate: number;
  taxableAmount: number;
  cgstAmount: number;
  sgstAmount: number;
  igstAmount: number;
  taxAmount: number;
}

export interface NormalizedInvoice {
  kind: 'SALE' | 'PURCHASE';
  docId: string;
  titleBadge: string;
  partyHeading: string;
  copyLabel: string;
  invoiceNumber: string;
  invoiceDateMs: number;
  storeName: string;
  storeLegalName: string;
  storeAddress: string;
  storePhone: string;
  storeEmail: string;
  storeGstin: string;
  storeDlNo: string;
  storeTagline: string;
  partyId: string;
  partyName: string;
  partyContactPerson: string;
  partyAddress: string;
  partyPhone: string;
  partyGstin: string;
  partyDlNo: string;
  placeOfSupply: string;
  taxType: 'INTRA_STATE' | 'INTER_STATE' | 'NO_GST';
  items: NormalizedInvoiceItem[];
  hsnRows: NormalizedHsnRow[];
  totalQty: number;
  totalDiscount: number;
  taxableAmount: number;
  cgstAmount: number;
  sgstAmount: number;
  igstAmount: number;
  totalTax: number;
  totalAmount: number;
  amountPaid: number;
  outstanding: number;
  paymentStatus: 'PAID' | 'PARTIAL' | 'UNPAID';
  paymentMethod: string;
  bankName: string;
  bankBranch: string;
  bankAccountNumber: string;
  bankIfsc: string;
  upiId: string;
  invoiceTerms: string;
  upiPayableAmount: number;
}

const ONES = [
  '',
  'ONE',
  'TWO',
  'THREE',
  'FOUR',
  'FIVE',
  'SIX',
  'SEVEN',
  'EIGHT',
  'NINE',
  'TEN',
  'ELEVEN',
  'TWELVE',
  'THIRTEEN',
  'FOURTEEN',
  'FIFTEEN',
  'SIXTEEN',
  'SEVENTEEN',
  'EIGHTEEN',
  'NINETEEN',
];
const TENS = ['', '', 'TWENTY', 'THIRTY', 'FORTY', 'FIFTY', 'SIXTY', 'SEVENTY', 'EIGHTY', 'NINETY'];

function twoDigitsToWords(n: number): string {
  if (n <= 0) return '';
  if (n < 20) return ONES[n];
  const t = Math.floor(n / 10);
  const u = n % 10;
  return u > 0 ? `${TENS[t]}-${ONES[u]}` : TENS[t];
}

function intToIndianWords(n: number): string {
  const num = Math.floor(Math.max(0, n));
  if (num === 0) return 'ZERO';
  const parts: string[] = [];
  const crore = Math.floor(num / 10_000_000);
  const lakh = Math.floor((num % 10_000_000) / 100_000);
  const thousand = Math.floor((num % 100_000) / 1_000);
  const hundred = Math.floor((num % 1_000) / 100);
  const rest = num % 100;

  if (crore > 0) parts.push(`${intToIndianWords(crore)} CRORE`);
  if (lakh > 0) parts.push(`${twoDigitsToWords(lakh)} LAKH`);
  if (thousand > 0) parts.push(`${twoDigitsToWords(thousand)} THOUSAND`);
  if (hundred > 0) parts.push(`${ONES[hundred]} HUNDRED`);
  if (rest > 0) {
    if (parts.length > 0) parts.push(`AND ${twoDigitsToWords(rest)}`);
    else parts.push(twoDigitsToWords(rest));
  }
  return parts.join(' ');
}

export function numberToIndianWords(amount: number): string {
  const clean = cleanMoney(amount);
  const rupees = Math.floor(clean);
  const paisa = Math.round((clean - rupees) * 100);
  const rupeeWords = `${intToIndianWords(rupees)} RUPEES`;
  if (paisa > 0) {
    return `${rupeeWords} AND ${twoDigitsToWords(paisa)} PAISA ONLY`;
  }
  return `${rupeeWords} ONLY`;
}

export function formatMonthYear(ms: number): string {
  if (!ms || ms <= 0) return '—';
  return new Intl.DateTimeFormat('en-IN', { month: 'short', year: 'numeric' }).format(new Date(ms));
}

export function buildUpiPaymentUri(
  upiId: string,
  payeeName: string,
  amount: number,
  invoiceNumber: string,
): string {
  const cleanUpi = sanitizeText(upiId, 120);
  if (!cleanUpi || !cleanUpi.includes('@')) return '';
  const cleanName = sanitizeText(payeeName, 80, 'Pharmacy');
  const amt = cleanMoney(amount);
  const params = new URLSearchParams({
    pa: cleanUpi,
    pn: cleanName,
    cu: 'INR',
    tn: `Invoice ${sanitizeText(invoiceNumber, 40)}`,
  });
  if (amt > 0) params.set('am', amt.toFixed(2));
  return `upi://pay?${params.toString()}`;
}

export async function generateQrDataUrl(text: string): Promise<string> {
  if (!text) return '';
  try {
    return await QRCode.toDataURL(text, {
      margin: 1,
      width: 240,
      color: { dark: '#101915', light: '#FFFFFF' },
      errorCorrectionLevel: 'M',
    });
  } catch {
    return '';
  }
}

function buildInvoiceHsnRows(items: NormalizedInvoiceItem[], taxType: 'INTRA_STATE' | 'INTER_STATE' | 'NO_GST'): NormalizedHsnRow[] {
  if (taxType === 'NO_GST') return [];
  const map = new Map<string, NormalizedHsnRow>();
  for (const it of items) {
    const hsn = sanitizeHsn(it.hsnCode) || '3004';
    const rate = Number.isFinite(it.gstRate) ? it.gstRate : 0;
    const key = `${hsn}::${rate}`;
    const existing = map.get(key) || {
      hsnCode: hsn,
      description: inferHsnDescription(hsn, rate),
      gstRate: rate,
      taxableAmount: 0,
      cgstAmount: 0,
      sgstAmount: 0,
      igstAmount: 0,
      taxAmount: 0,
    };
    existing.taxableAmount = cleanMoney(existing.taxableAmount + it.taxableAmount);
    existing.cgstAmount = cleanMoney(existing.cgstAmount + it.cgstAmount);
    existing.sgstAmount = cleanMoney(existing.sgstAmount + it.sgstAmount);
    existing.igstAmount = cleanMoney(existing.igstAmount + it.igstAmount);
    existing.taxAmount = cleanMoney(existing.taxAmount + it.taxAmount);
    map.set(key, existing);
  }
  return Array.from(map.values()).sort((a, b) => b.taxableAmount - a.taxableAmount);
}

export function normalizeSaleToInvoice(
  sale: Sale,
  settings: StoreSettings,
  customers: Customer[],
  products: Product[],
  batches: Batch[],
): NormalizedInvoice {
  const cust =
    customers.find((c) => c.id === sale.customerId) ||
    customers.find((c) => c.name.trim().toLowerCase() === sale.customerName.trim().toLowerCase());
  const prodMap = new Map(products.map((p) => [p.id, p]));
  const batchMap = new Map(batches.map((b) => [b.id, b]));
  const taxType = resolveTaxType(sale.taxType);

  const items: NormalizedInvoiceItem[] = sale.items.map((it, idx) => {
    const prod = prodMap.get(it.productId);
    const batch = batchMap.get(it.batchId);
    const qty = Math.max(1, it.quantity);
    const rate = cleanMoney(it.price);
    const mrp = cleanMoney(it.mrp > 0 ? it.mrp : batch?.sellingPrice || prod?.sellingPrice || rate);
    const discPct = it.discountPercent || 0;
    const discAmt = it.discountAmount > 0 ? it.discountAmount : cleanMoney((qty * rate * discPct) / 100);
    const taxable = it.taxableAmount > 0 ? it.taxableAmount : it.subtotal;
    return {
      srNo: idx + 1,
      productName: it.productName || prod?.name || 'Medicine',
      batchNumber: it.batchNumber || batch?.batchNumber || '—',
      mfgDate: it.mfgDate || batch?.mfgDate || 0,
      expiryDate: it.expiryDate || batch?.expiryDate || 0,
      hsnCode: it.hsnCode || prod?.hsnCode || '3004',
      quantity: qty,
      unit: it.unit || prod?.unit || 'PCS',
      mrp,
      rate,
      discountPercent: discPct,
      discountAmount: discAmt,
      gstRate: it.gstRate ?? prod?.taxRate ?? settings.taxRate,
      taxableAmount: cleanMoney(taxable),
      cgstAmount: cleanMoney(it.cgstAmount),
      sgstAmount: cleanMoney(it.sgstAmount),
      igstAmount: cleanMoney(it.igstAmount),
      taxAmount: cleanMoney(it.taxAmount),
      subtotal: cleanMoney(it.subtotal > 0 ? it.subtotal : qty * rate - discAmt),
    };
  });

  const outstanding = cleanMoney(Math.max(0, sale.totalAmount - sale.amountPaid));
  const paymentStatus: 'PAID' | 'PARTIAL' | 'UNPAID' =
    outstanding <= 0 ? 'PAID' : sale.amountPaid > 0 ? 'PARTIAL' : 'UNPAID';

  const totalDiscount =
    sale.totalDiscount > 0
      ? cleanMoney(sale.totalDiscount)
      : cleanMoney(items.reduce((s, it) => s + it.discountAmount, 0));

  return {
    kind: 'SALE',
    docId: sale.id,
    titleBadge: 'TAX INVOICE',
    partyHeading: 'Customer Detail',
    copyLabel: 'ORIGINAL FOR RECIPIENT',
    invoiceNumber: sale.invoiceNumber || sale.id.slice(-6).toUpperCase(),
    invoiceDateMs: sale.timestamp || Date.now(),
    storeName: settings.storeName,
    storeLegalName: settings.legalName,
    storeAddress: settings.address,
    storePhone: settings.phone,
    storeEmail: settings.email,
    storeGstin: settings.gstin,
    storeDlNo: settings.drugLicenseNumber,
    storeTagline: settings.tagline || 'A single stop for all your Healthcare needs!',
    partyId: sale.customerId || cust?.id || '',
    partyName: sale.customerName || cust?.name || 'Walk-in Customer',
    partyContactPerson: sale.customerContactPerson || cust?.contactPerson || '',
    partyAddress: sale.customerAddress || cust?.address || '',
    partyPhone: sale.customerPhone || cust?.phone || '',
    partyGstin: sale.customerGstin || cust?.gstin || '',
    partyDlNo: sale.customerDlNo || cust?.drugLicenseNumber || '',
    placeOfSupply: sale.placeOfSupply || cust?.placeOfSupply || settings.placeOfSupply || '',
    taxType,
    items,
    hsnRows: buildInvoiceHsnRows(items, taxType),
    totalQty: items.reduce((s, it) => s + it.quantity, 0),
    totalDiscount,
    taxableAmount: cleanMoney(sale.taxableAmount),
    cgstAmount: cleanMoney(sale.cgstAmount),
    sgstAmount: cleanMoney(sale.sgstAmount),
    igstAmount: cleanMoney(sale.igstAmount),
    totalTax: cleanMoney(sale.totalTax),
    totalAmount: cleanMoney(sale.totalAmount),
    amountPaid: cleanMoney(sale.amountPaid),
    outstanding,
    paymentStatus,
    paymentMethod: sale.paymentMethod || 'Cash',
    bankName: settings.bankName,
    bankBranch: settings.bankBranch,
    bankAccountNumber: settings.bankAccountNumber,
    bankIfsc: settings.bankIfsc,
    upiId: settings.upiId,
    invoiceTerms:
      settings.invoiceTerms ||
      'Goods once sold will not be taken back.\nOur responsibility ceases as soon as goods leave our premises.',
    upiPayableAmount: outstanding > 0 ? outstanding : cleanMoney(sale.totalAmount),
  };
}

export function normalizePurchaseToInvoice(
  purchase: Purchase,
  settings: StoreSettings,
  suppliers: Supplier[],
  products: Product[],
  batches: Batch[],
): NormalizedInvoice {
  const supp =
    suppliers.find((s) => s.id === purchase.supplierId) ||
    suppliers.find((s) => s.name.trim().toLowerCase() === purchase.supplierName.trim().toLowerCase());
  const prodMap = new Map(products.map((p) => [p.id, p]));
  const batchByNo = new Map(batches.map((b) => [`${b.productId}::${b.batchNumber}`, b]));
  const taxType = resolveTaxType(purchase.taxType);

  const items: NormalizedInvoiceItem[] = purchase.items.map((it, idx) => {
    const prod = prodMap.get(it.productId);
    const batch = batchByNo.get(`${it.productId}::${it.batchNumber}`);
    const qty = Math.max(1, it.quantity);
    const rate = cleanMoney(it.purchasePrice);
    const mrp = cleanMoney(it.mrp > 0 ? it.mrp : it.sellingPrice || batch?.sellingPrice || prod?.sellingPrice || rate);
    const discPct = it.discountPercent || 0;
    const discAmt = it.discountAmount > 0 ? it.discountAmount : cleanMoney((qty * rate * discPct) / 100);
    const taxable = it.taxableAmount > 0 ? it.taxableAmount : it.subtotal;
    return {
      srNo: idx + 1,
      productName: it.productName || prod?.name || 'Medicine',
      batchNumber: it.batchNumber || batch?.batchNumber || '—',
      mfgDate: it.mfgDate || batch?.mfgDate || 0,
      expiryDate: it.expiryDate || batch?.expiryDate || 0,
      hsnCode: it.hsnCode || prod?.hsnCode || '3004',
      quantity: qty,
      unit: it.unit || prod?.unit || 'PCS',
      mrp,
      rate,
      discountPercent: discPct,
      discountAmount: discAmt,
      gstRate: it.gstRate ?? prod?.taxRate ?? settings.taxRate,
      taxableAmount: cleanMoney(taxable),
      cgstAmount: cleanMoney(it.cgstAmount),
      sgstAmount: cleanMoney(it.sgstAmount),
      igstAmount: cleanMoney(it.igstAmount),
      taxAmount: cleanMoney(it.taxAmount),
      subtotal: cleanMoney(it.subtotal > 0 ? it.subtotal : qty * rate - discAmt),
    };
  });

  const outstanding = cleanMoney(
    purchase.outstanding > 0 ? purchase.outstanding : Math.max(0, purchase.totalAmount - purchase.amountPaid),
  );
  const paymentStatus: 'PAID' | 'PARTIAL' | 'UNPAID' =
    outstanding <= 0 ? 'PAID' : purchase.amountPaid > 0 ? 'PARTIAL' : 'UNPAID';

  const totalDiscount =
    purchase.totalDiscount > 0
      ? cleanMoney(purchase.totalDiscount)
      : cleanMoney(items.reduce((s, it) => s + it.discountAmount, 0));

  return {
    kind: 'PURCHASE',
    docId: purchase.id,
    titleBadge: 'PURCHASE TAX INVOICE',
    partyHeading: 'Supplier / Distributor Detail',
    copyLabel: paymentStatus === 'PAID' ? 'PAID PURCHASE BILL' : paymentStatus === 'PARTIAL' ? 'PARTIAL UDHAR BILL' : 'CREDIT / UDHAR BILL',
    invoiceNumber: purchase.invoiceNumber || purchase.id.slice(-6).toUpperCase(),
    invoiceDateMs: purchase.purchaseDate || purchase.timestamp || Date.now(),
    storeName: settings.storeName,
    storeLegalName: settings.legalName,
    storeAddress: settings.address,
    storePhone: settings.phone,
    storeEmail: settings.email,
    storeGstin: settings.gstin,
    storeDlNo: settings.drugLicenseNumber,
    storeTagline: settings.tagline || 'Inward Distributor Stock & GST Purchase Record',
    partyId: purchase.supplierId || supp?.id || '',
    partyName: purchase.supplierName || supp?.name || 'General Supplier',
    partyContactPerson: purchase.supplierContactPerson || supp?.contactPerson || '',
    partyAddress: purchase.supplierAddress || supp?.address || '',
    partyPhone: purchase.supplierPhone || supp?.phone || '',
    partyGstin: purchase.supplierGstin || supp?.gstin || '',
    partyDlNo: purchase.supplierDlNo || supp?.drugLicenseNumber || '',
    placeOfSupply: purchase.placeOfSupply || supp?.placeOfSupply || settings.placeOfSupply || '',
    taxType,
    items,
    hsnRows: buildInvoiceHsnRows(items, taxType),
    totalQty: items.reduce((s, it) => s + it.quantity, 0),
    totalDiscount,
    taxableAmount: cleanMoney(purchase.taxableAmount),
    cgstAmount: cleanMoney(purchase.cgstAmount),
    sgstAmount: cleanMoney(purchase.sgstAmount),
    igstAmount: cleanMoney(purchase.igstAmount),
    totalTax: cleanMoney(purchase.totalTax),
    totalAmount: cleanMoney(purchase.totalAmount),
    amountPaid: cleanMoney(purchase.amountPaid),
    outstanding,
    paymentStatus,
    paymentMethod: purchase.paymentMethod || (paymentStatus === 'UNPAID' ? 'Credit (Udhar)' : 'Bank Transfer'),
    bankName: settings.bankName,
    bankBranch: settings.bankBranch,
    bankAccountNumber: settings.bankAccountNumber,
    bankIfsc: settings.bankIfsc,
    upiId: settings.upiId,
    invoiceTerms:
      settings.invoiceTerms ||
      'Verified against supplier tax invoice.\nRetained for GSTR-2B Input Tax Credit & drug compliance.',
    upiPayableAmount: outstanding > 0 ? outstanding : cleanMoney(purchase.totalAmount),
  };
}

function pdfNum(n: number): string {
  return cleanMoney(n).toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
}

export async function generateTaxInvoicePdfDoc(inv: NormalizedInvoice): Promise<jsPDF> {
  const doc = new jsPDF({ orientation: 'portrait', unit: 'mm', format: 'a4' });
  const W = 210;
  const M = 10;
  const CW = W - M * 2;
  const GREEN: [number, number, number] = [45, 106, 46];
  const LIGHT_GREEN: [number, number, number] = [240, 247, 241];
  const INK: [number, number, number] = [18, 28, 20];
  const MUTED: [number, number, number] = [80, 95, 84];

  const upiUri = buildUpiPaymentUri(inv.upiId, inv.storeName, inv.upiPayableAmount, inv.invoiceNumber);
  const qrDataUrl = upiUri ? await generateQrDataUrl(upiUri) : '';

  let y = 11;

  // Store Header
  doc.setFont('helvetica', 'bold');
  doc.setFontSize(17);
  doc.setTextColor(...GREEN);
  doc.text(inv.storeName || 'PharmacyOS Medicals', M + 15, y + 5);

  // Clean green cross badge on left
  doc.setFillColor(...GREEN);
  doc.roundedRect(M, y, 12, 12, 2, 2, 'F');
  doc.setFillColor(255, 255, 255);
  doc.rect(M + 4.7, y + 2.2, 2.6, 7.6, 'F');
  doc.rect(M + 2.2, y + 4.7, 7.6, 2.6, 'F');

  doc.setFont('helvetica', 'normal');
  doc.setFontSize(8.2);
  doc.setTextColor(...MUTED);
  const contactLine = [inv.storeAddress, inv.storePhone ? `Ph: ${inv.storePhone}` : ''].filter(Boolean).join('  |  ');
  const addrLines = doc.splitTextToSize(contactLine || inv.storeLegalName || '', CW - 20);
  doc.text(addrLines, M + 15, y + 9.8);
  y += 14 + Math.max(0, addrLines.length - 1) * 3.5;

  // Double clinical separator + tagline
  doc.setDrawColor(...GREEN);
  doc.setLineWidth(0.45);
  doc.line(M, y, W - M, y);
  doc.setFont('helvetica', 'italic');
  doc.setFontSize(8.5);
  doc.setTextColor(...INK);
  doc.text(inv.storeTagline || 'A single stop for all your Healthcare needs!', W / 2, y + 4.2, { align: 'center' });
  y += 6;
  doc.line(M, y, W - M, y);
  y += 1.5;

  // Top Tax Invoice banner box
  doc.setFillColor(...LIGHT_GREEN);
  doc.setDrawColor(...GREEN);
  doc.setLineWidth(0.35);
  doc.rect(M, y, CW, 11, 'FD');
  doc.setFont('helvetica', 'bold');
  doc.setFontSize(8.5);
  doc.setTextColor(...INK);
  doc.text(`GSTIN: ${inv.storeGstin || '—'}`, M + 2.5, y + 4.5);
  if (inv.storeDlNo) {
    doc.setFontSize(7.8);
    doc.text(`DL No: ${inv.storeDlNo}`, M + 2.5, y + 8.8);
  }
  doc.setFontSize(11.5);
  doc.setTextColor(...GREEN);
  doc.text(inv.titleBadge, W / 2, y + 7, { align: 'center' });
  doc.setFontSize(7.8);
  doc.setTextColor(...INK);
  doc.text(inv.copyLabel, W - M - 2.5, y + 6.5, { align: 'right' });
  y += 11;

  // Party & Invoice meta grid
  const splitX = M + CW * 0.52;
  const metaStartY = y;
  const leftFields: Array<[string, string]> = [
    ['M/S', inv.partyName],
    ...(inv.partyContactPerson ? [['C.Person', inv.partyContactPerson] as [string, string]] : []),
    ...(inv.partyAddress ? [['Address', inv.partyAddress] as [string, string]] : []),
    ...(inv.partyPhone ? [['Phone', inv.partyPhone] as [string, string]] : []),
    ...(inv.partyGstin ? [['GSTIN', inv.partyGstin] as [string, string]] : []),
    ...(inv.partyDlNo ? [['DL No.', inv.partyDlNo] as [string, string]] : []),
    ...(inv.placeOfSupply ? [['Place of Supply', inv.placeOfSupply] as [string, string]] : []),
  ];

  // Sub-header strip
  doc.setFillColor(...LIGHT_GREEN);
  doc.rect(M, y, splitX - M, 5.5, 'FD');
  doc.rect(splitX, y, W - M - splitX, 5.5, 'FD');
  doc.setFont('helvetica', 'bold');
  doc.setFontSize(8);
  doc.setTextColor(...INK);
  doc.text(inv.partyHeading, M + (splitX - M) / 2, y + 3.9, { align: 'center' });
  doc.text('Invoice Details', splitX + (W - M - splitX) / 2, y + 3.9, { align: 'center' });
  y += 5.5;

  const contentY = y;
  let ly = contentY + 4;
  doc.setFontSize(7.8);
  for (const [label, val] of leftFields) {
    doc.setFont('helvetica', 'bold');
    doc.setTextColor(...MUTED);
    doc.text(label, M + 2.5, ly);
    doc.setFont('helvetica', 'normal');
    doc.setTextColor(...INK);
    const wrapped = doc.splitTextToSize(val, splitX - M - 27);
    doc.text(wrapped, M + 24, ly);
    ly += Math.max(4.2, wrapped.length * 3.6);
  }

  let ry = contentY + 4.5;
  const rightFields: Array<[string, string]> = [
    ['Invoice No.', inv.invoiceNumber],
    ['Invoice Date', formatDate(inv.invoiceDateMs)],
    ['Payment Mode', inv.paymentMethod],
    ['Bill Status', `${inv.paymentStatus}${inv.outstanding > 0 ? ` (Due Rs. ${pdfNum(inv.outstanding)})` : ''}`],
    ['Paid Amount', `Rs. ${pdfNum(inv.amountPaid)}`],
  ];
  for (const [label, val] of rightFields) {
    doc.setFont('helvetica', 'bold');
    doc.setTextColor(...MUTED);
    doc.text(label, splitX + 3, ry);
    doc.setFont('helvetica', 'bold');
    doc.setTextColor(...INK);
    doc.text(val, splitX + 30, ry);
    ry += 4.6;
  }

  const metaBottom = Math.max(ly + 1, ry + 1, metaStartY + 28);
  doc.rect(M, contentY, splitX - M, metaBottom - contentY);
  doc.rect(splitX, contentY, W - M - splitX, metaBottom - contentY);
  y = metaBottom + 2;

  // Items Table
  const cols = [
    { key: 'sr', title: 'Sr.', w: 8, align: 'center' as const },
    { key: 'name', title: 'Name of Product', w: 41, align: 'left' as const },
    { key: 'batch', title: 'Batch', w: 18, align: 'center' as const },
    { key: 'mfg', title: 'MFG', w: 15, align: 'center' as const },
    { key: 'exp', title: 'Expiry', w: 15, align: 'center' as const },
    { key: 'hsn', title: 'HSN', w: 14, align: 'center' as const },
    { key: 'qty', title: 'Qty', w: 16, align: 'center' as const },
    { key: 'mrp', title: 'MRP', w: 15, align: 'right' as const },
    { key: 'rate', title: 'Rate', w: 15, align: 'right' as const },
    { key: 'disc', title: 'Disc%', w: 12, align: 'right' as const },
    { key: 'val', title: 'Taxable', w: 21, align: 'right' as const },
  ];

  const drawItemsHeader = (atY: number) => {
    doc.setFillColor(...LIGHT_GREEN);
    doc.rect(M, atY, CW, 7, 'FD');
    doc.setFont('helvetica', 'bold');
    doc.setFontSize(7.2);
    doc.setTextColor(...GREEN);
    let cx = M;
    for (const c of cols) {
      doc.line(cx, atY, cx, atY + 7);
      const tx = c.align === 'center' ? cx + c.w / 2 : c.align === 'right' ? cx + c.w - 1.5 : cx + 1.5;
      doc.text(c.title, tx, atY + 4.6, { align: c.align });
      cx += c.w;
    }
    doc.line(M + CW, atY, M + CW, atY + 7);
    return atY + 7;
  };

  y = drawItemsHeader(y);

  doc.setFont('helvetica', 'normal');
  doc.setFontSize(7.3);
  doc.setTextColor(...INK);

  for (const it of inv.items) {
    const nameLines = doc.splitTextToSize(it.productName, cols[1].w - 2.5);
    const rowH = Math.max(5.8, nameLines.length * 3.6 + 2.2);
    if (y + rowH > 235) {
      doc.addPage();
      y = drawItemsHeader(12);
    }
    doc.rect(M, y, CW, rowH);
    const cells = [
      String(it.srNo),
      nameLines,
      it.batchNumber,
      formatMonthYear(it.mfgDate),
      formatMonthYear(it.expiryDate),
      it.hsnCode,
      `${it.quantity} ${it.unit.slice(0, 4)}`,
      pdfNum(it.mrp),
      pdfNum(it.rate),
      it.discountPercent > 0 ? `${it.discountPercent.toFixed(1)}` : '—',
      pdfNum(it.taxableAmount),
    ];
    let cx = M;
    cols.forEach((c, idx) => {
      if (idx > 0) doc.line(cx, y, cx, y + rowH);
      const val = cells[idx];
      const tx = c.align === 'center' ? cx + c.w / 2 : c.align === 'right' ? cx + c.w - 1.5 : cx + 1.5;
      doc.text(val as string | string[], tx, y + 4.1, { align: c.align });
      cx += c.w;
    });
    y += rowH;
  }

  // Tax lines inside table before Total bar
  const taxLines: Array<[string, string]> = [];
  if (inv.taxType === 'INTER_STATE') {
    taxLines.push(['IGST Output/Input', pdfNum(inv.igstAmount)]);
  } else if (inv.taxType === 'INTRA_STATE') {
    taxLines.push(['CGST + SGST', `${pdfNum(inv.cgstAmount)} + ${pdfNum(inv.sgstAmount)} = ${pdfNum(inv.totalTax)}`]);
  }
  if (taxLines.length > 0) {
    doc.rect(M, y, CW, 6);
    doc.setFont('helvetica', 'bold');
    doc.setFontSize(7.5);
    doc.text(taxLines[0][0], M + 28, y + 4.1);
    doc.text(taxLines[0][1], M + CW - 1.5, y + 4.1, { align: 'right' });
    y += 6;
  }

  // Total Row
  doc.setFillColor(...LIGHT_GREEN);
  doc.rect(M, y, CW, 7, 'FD');
  doc.setFont('helvetica', 'bold');
  doc.setFontSize(8);
  doc.setTextColor(...INK);
  doc.text('Total', M + cols[0].w + cols[1].w + cols[2].w + cols[3].w + cols[4].w + 4, y + 4.8);
  const qtyX = M + cols.slice(0, 6).reduce((s, c) => s + c.w, 0) + cols[6].w / 2;
  doc.text(String(inv.totalQty), qtyX, y + 4.8, { align: 'center' });
  if (inv.totalDiscount > 0) {
    const discX = M + cols.slice(0, 10).reduce((s, c) => s + c.w, 0) - 1.5;
    doc.text(pdfNum(inv.totalDiscount), discX, y + 4.8, { align: 'right' });
  }
  doc.setTextColor(...GREEN);
  doc.text(`Rs. ${pdfNum(inv.totalAmount)}`, M + CW - 1.5, y + 4.8, { align: 'right' });
  y += 7;

  // Total in words
  const wordsStr = numberToIndianWords(inv.totalAmount);
  const wordLines = doc.splitTextToSize(wordsStr, CW - 30);
  const wordsBoxH = Math.max(9.5, 5.5 + wordLines.length * 3.8);
  doc.rect(M, y, CW, wordsBoxH);
  doc.setFont('helvetica', 'normal');
  doc.setFontSize(7.4);
  doc.setTextColor(...MUTED);
  doc.text('Total in words', M + 2.5, y + 4);
  doc.text('(E & O.E.)', M + CW - 2.5, y + 4, { align: 'right' });
  doc.setFont('helvetica', 'bold');
  doc.setFontSize(7.8);
  doc.setTextColor(...INK);
  doc.text(wordLines, M + 2.5, y + 8);
  y += wordsBoxH + 2;

  // HSN Tax Summary table
  if (inv.hsnRows.length > 0) {
    if (y + 28 > 275) {
      doc.addPage();
      y = 14;
    }
    const hCols = inv.taxType === 'INTER_STATE'
      ? [
          { t: 'HSN / SAC', w: 68, a: 'left' as const },
          { t: 'Taxable Value', w: 34, a: 'right' as const },
          { t: 'IGST %', w: 24, a: 'right' as const },
          { t: 'IGST Amt', w: 32, a: 'right' as const },
          { t: 'Total Tax', w: 32, a: 'right' as const },
        ]
      : [
          { t: 'HSN / SAC', w: 54, a: 'left' as const },
          { t: 'Taxable Value', w: 30, a: 'right' as const },
          { t: 'CGST', w: 36, a: 'right' as const },
          { t: 'SGST', w: 36, a: 'right' as const },
          { t: 'Total Tax', w: 34, a: 'right' as const },
        ];

    doc.setFillColor(...LIGHT_GREEN);
    doc.rect(M, y, CW, 6.5, 'FD');
    doc.setFont('helvetica', 'bold');
    doc.setFontSize(7.4);
    doc.setTextColor(...GREEN);
    let hx = M;
    for (const hc of hCols) {
      const tx = hc.a === 'right' ? hx + hc.w - 2 : hx + 2;
      doc.text(hc.t, tx, y + 4.4, { align: hc.a });
      hx += hc.w;
    }
    y += 6.5;

    doc.setFont('helvetica', 'normal');
    doc.setFontSize(7.4);
    doc.setTextColor(...INK);
    for (const hr of inv.hsnRows.slice(0, 6)) {
      doc.rect(M, y, CW, 5.5);
      const vals = inv.taxType === 'INTER_STATE'
        ? [hr.hsnCode, pdfNum(hr.taxableAmount), `${hr.gstRate}%`, pdfNum(hr.igstAmount), pdfNum(hr.taxAmount)]
        : [
            hr.hsnCode,
            pdfNum(hr.taxableAmount),
            `${(hr.gstRate / 2).toFixed(1)}% (${pdfNum(hr.cgstAmount)})`,
            `${(hr.gstRate / 2).toFixed(1)}% (${pdfNum(hr.sgstAmount)})`,
            pdfNum(hr.taxAmount),
          ];
      let cx = M;
      hCols.forEach((hc, i) => {
        if (i > 0) doc.line(cx, y, cx, y + 5.5);
        const tx = hc.a === 'right' ? cx + hc.w - 2 : cx + 2;
        doc.text(vals[i], tx, y + 3.9, { align: hc.a });
        cx += hc.w;
      });
      y += 5.5;
    }

    doc.rect(M, y, CW, 6);
    doc.setFont('helvetica', 'bold');
    doc.text(`Total Tax in words: ${numberToIndianWords(inv.totalTax)}`, M + 2.5, y + 4.1);
    y += 7.5;
  }

  // Footer Grid: Bank + UPI QR + Authorised Signatory
  if (y + 46 > 286) {
    doc.addPage();
    y = 14;
  }

  const leftBoxW = CW * 0.62;
  const rightBoxW = CW - leftBoxW;
  const footerStartY = y;

  // Bank Details header + QR
  doc.setFillColor(...LIGHT_GREEN);
  doc.rect(M, y, leftBoxW, 6, 'FD');
  doc.rect(M + leftBoxW, y, rightBoxW, 6, 'FD');
  doc.setFont('helvetica', 'bold');
  doc.setFontSize(7.6);
  doc.setTextColor(...INK);
  doc.text('Bank & UPI Payment Details', M + leftBoxW / 2, y + 4.1, { align: 'center' });
  doc.setFontSize(6.8);
  doc.text('Certified particulars are true & correct', M + leftBoxW + rightBoxW / 2, y + 4.1, { align: 'center' });
  y += 6;

  const bankBodyH = 30;
  doc.rect(M, y, leftBoxW, bankBodyH);
  doc.rect(M + leftBoxW, y, rightBoxW, bankBodyH);

  let by = y + 4.5;
  const bankPairs: Array<[string, string]> = [
    ['Bank', inv.bankName || '—'],
    ['Branch', inv.bankBranch || '—'],
    ['Acc. No', inv.bankAccountNumber || '—'],
    ['IFSC', inv.bankIfsc || '—'],
    ['UPI ID', inv.upiId || '—'],
  ];
  doc.setFontSize(7.4);
  for (const [k, v] of bankPairs) {
    doc.setFont('helvetica', 'bold');
    doc.setTextColor(...MUTED);
    doc.text(k, M + 2.5, by);
    doc.setFont('helvetica', 'normal');
    doc.setTextColor(...INK);
    doc.text(String(v).slice(0, 32), M + 19, by);
    by += 4.8;
  }

  if (qrDataUrl) {
    const qrSize = 21;
    const qrX = M + leftBoxW - qrSize - 4;
    doc.addImage(qrDataUrl, 'PNG', qrX, y + 2, qrSize, qrSize);
    doc.setFont('helvetica', 'bold');
    doc.setFontSize(6.8);
    doc.text('Pay using UPI', qrX + qrSize / 2, y + qrSize + 5.5, { align: 'center' });
  }

  doc.setFont('helvetica', 'bold');
  doc.setFontSize(8.2);
  doc.setTextColor(...INK);
  doc.text(`For ${inv.storeName}`, M + leftBoxW + rightBoxW / 2, y + 6.5, { align: 'center' });
  y += bankBodyH;

  // Terms + Customer Sign + Authorised Signatory
  const termLines = doc.splitTextToSize(inv.invoiceTerms || '', leftBoxW - 5);
  const termsH = Math.max(16, 8 + termLines.length * 3.5);
  doc.setFillColor(...LIGHT_GREEN);
  doc.rect(M, y, leftBoxW, 5.5, 'FD');
  doc.setFont('helvetica', 'bold');
  doc.setFontSize(7.4);
  doc.text('Terms and Conditions', M + leftBoxW / 2, y + 3.8, { align: 'center' });
  doc.rect(M, y + 5.5, leftBoxW, termsH);
  doc.setFont('helvetica', 'normal');
  doc.setFontSize(7);
  doc.text(termLines, M + 2.5, y + 9.5);

  // Signature area on right
  doc.rect(M + leftBoxW, y, rightBoxW, termsH + 5.5);
  doc.setFont('helvetica', 'bold');
  doc.setFontSize(7.5);
  doc.text('Authorised Signatory', M + leftBoxW + rightBoxW / 2, y + termsH + 2.8, { align: 'center' });

  y += termsH + 5.5;
  doc.rect(M, y, leftBoxW, 7);
  doc.setFont('helvetica', 'bold');
  doc.setFontSize(7.5);
  doc.text('Customer / Receiver Signature', M + 2.5, y + 4.7);
  doc.rect(M + leftBoxW, y, rightBoxW, 7);
  doc.setFont('helvetica', 'normal');
  doc.setFontSize(7);
  doc.text(`Generated via ${inv.storeName}`, M + leftBoxW + rightBoxW / 2, y + 4.7, { align: 'center' });

  y += 11;
  doc.setFont('helvetica', 'normal');
  doc.setFontSize(8);
  doc.setTextColor(...MUTED);
  doc.text('Thanks for your business! We look forward to serving you again soon.', M, y);

  void footerStartY;
  return doc;
}

export async function downloadTaxInvoicePdf(inv: NormalizedInvoice): Promise<string> {
  const doc = await generateTaxInvoicePdfDoc(inv);
  const safeNo = inv.invoiceNumber.replace(/[^a-zA-Z0-9_-]+/g, '_');
  const fileName = `${inv.kind === 'PURCHASE' ? 'Purchase' : 'Invoice'}-${safeNo}.pdf`;
  doc.save(fileName);
  return fileName;
}

export async function shareTaxInvoicePdf(inv: NormalizedInvoice): Promise<'SHARED_FILE' | 'SHARED_TEXT' | 'DOWNLOADED_AND_COPIED'> {
  const doc = await generateTaxInvoicePdfDoc(inv);
  const safeNo = inv.invoiceNumber.replace(/[^a-zA-Z0-9_-]+/g, '_');
  const fileName = `${inv.kind === 'PURCHASE' ? 'Purchase' : 'Invoice'}-${safeNo}.pdf`;
  const pdfBlob = doc.output('blob');
  const file = new File([pdfBlob], fileName, { type: 'application/pdf' });

  const summary =
    `${inv.storeName} — ${inv.titleBadge}\n` +
    `Invoice No: ${inv.invoiceNumber} | Date: ${formatDate(inv.invoiceDateMs)}\n` +
    `Party: ${inv.partyName}\n` +
    `Total: Rs. ${pdfNum(inv.totalAmount)} | Paid: Rs. ${pdfNum(inv.amountPaid)}` +
    (inv.outstanding > 0 ? ` | Due: Rs. ${pdfNum(inv.outstanding)}` : '');

  const nav = navigator as Navigator & {
    canShare?: (data?: ShareData) => boolean;
  };

  if (typeof nav.share === 'function') {
    try {
      if (typeof nav.canShare === 'function' && nav.canShare({ files: [file] })) {
        await nav.share({
          title: `${inv.storeName} ${inv.invoiceNumber}`,
          text: summary,
          files: [file],
        });
        return 'SHARED_FILE';
      }
      await nav.share({
        title: `${inv.storeName} ${inv.invoiceNumber}`,
        text: summary,
      });
      doc.save(fileName);
      return 'SHARED_TEXT';
    } catch (err) {
      if ((err as { name?: string })?.name === 'AbortError') {
        throw err;
      }
    }
  }

  doc.save(fileName);
  if (navigator.clipboard?.writeText) {
    await navigator.clipboard.writeText(summary).catch(() => {});
  }
  return 'DOWNLOADED_AND_COPIED';
}
