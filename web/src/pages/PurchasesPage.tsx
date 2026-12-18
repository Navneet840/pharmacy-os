import React, { useEffect, useMemo, useState } from 'react';
import { Plus, Trash2, CheckCircle2, Loader2, FileText, Search, Sparkles, X, IndianRupee } from 'lucide-react';
import { calculateInclusiveLine, summarizeGstLines, type GstTaxType } from '../lib/gstEngine';
import {
  loadMedicineDictionary,
  searchForCounter,
  type DictionaryMedicine,
} from '../lib/medicineDictionary';
import { cleanMoney, formatDate, formatINR, friendlyErrorMessage } from '../lib/security';
import { createProductRecord, createPurchaseBill } from '../services/pharmacyRepo';
import { DAY_MS, type Product, type Purchase, type StoreSettings, type Supplier } from '../types/models';
import {
  MineralCard,
  QtyStepperInput,
  StatusBadge,
  inputClass,
  labelClass,
  primaryBtnClass,
  secondaryBtnClass,
  tableBodyRowClass,
  tableHeadRowClass,
} from '../components/UiPrimitives';

interface DraftPurchaseLine {
  productId: string;
  productName: string;
  unit: string;
  hsnCode: string;
  gstRate: number;
  batchNumber: string;
  mfgDateStr: string;
  expiryDateStr: string;
  quantity: number;
  mrp: number;
  purchasePrice: number;
  sellingPrice: number;
  discountPercent: number;
}

interface PurchasesPageProps {
  tenantId: string;
  settings: StoreSettings;
  products: Product[];
  suppliers: Supplier[];
  purchases: Purchase[];
  onOpenPurchaseInvoice: (purchase: Purchase) => void;
  onPayPurchase?: (purchase: Purchase) => void;
  onNotify: (msg: string, isError?: boolean) => void;
}

export const PurchasesPage: React.FC<PurchasesPageProps> = ({
  tenantId,
  settings,
  products,
  suppliers,
  purchases,
  onOpenPurchaseInvoice,
  onPayPurchase,
  onNotify,
}) => {
  const [dictionary, setDictionary] = useState<DictionaryMedicine[]>([]);
  const [supplierId, setSupplierId] = useState('');
  const [supplierName, setSupplierName] = useState('');
  const [placeOfSupply, setPlaceOfSupply] = useState(settings.placeOfSupply || '');
  const [invoiceNumber, setInvoiceNumber] = useState('');
  const [taxType, setTaxType] = useState<GstTaxType>('INTRA_STATE');
  const [settlementMode, setSettlementMode] = useState<'PAID' | 'PARTIAL' | 'UDHAR'>('PAID');
  const [paymentMethod, setPaymentMethod] = useState('Bank Transfer');
  const [amountPaid, setAmountPaid] = useState('');
  const [lines, setLines] = useState<DraftPurchaseLine[]>([]);
  const [medQuery, setMedQuery] = useState('');
  const [medSearchOpen, setMedSearchOpen] = useState(false);
  const [addingMedKey, setAddingMedKey] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    loadMedicineDictionary().then(setDictionary);
  }, []);

  const medSearchResults = useMemo(() => {
    const q = medQuery.trim();
    if (!q) {
      return products.slice(0, 12).map((p) => ({
        kind: 'STORE' as const,
        product: p,
        score: 0,
        displayName: p.name,
        matchHint: 'Store Catalog',
      }));
    }
    return searchForCounter(dictionary, products, [], q, 15);
  }, [dictionary, medQuery, products]);

  const exactStoreMatch = useMemo(() => {
    const q = medQuery.trim().toLowerCase();
    if (!q) return false;
    return products.some((p) => p.name.trim().toLowerCase() === q);
  }, [medQuery, products]);

  const appendDraftLine = (item: {
    id: string;
    name: string;
    unit: string;
    hsnCode: string;
    taxRate: number;
    mrp: number;
    purchasePrice: number;
    sellingPrice: number;
  }) => {
    const defaultExp = new Date(Date.now() + 365 * DAY_MS).toISOString().slice(0, 10);
    setLines((prev) => [
      ...prev,
      {
        productId: item.id,
        productName: item.name,
        unit: item.unit || 'PCS',
        hsnCode: item.hsnCode || '3004',
        gstRate: item.taxRate ?? 12,
        batchNumber: `BAT-${String(Date.now()).slice(-4)}`,
        mfgDateStr: '',
        expiryDateStr: defaultExp,
        quantity: 10,
        mrp: item.mrp || item.sellingPrice || 55,
        purchasePrice: item.purchasePrice || 40,
        sellingPrice: item.sellingPrice || 55,
        discountPercent: 0,
      },
    ]);
    setMedQuery('');
    setMedSearchOpen(false);
  };

  const handleAddDictionaryMedicine = async (entry: DictionaryMedicine) => {
    const key = `${entry.brandName}::${entry.manufacturer}`;
    if (addingMedKey) return;
    const existing = products.find(
      (p) => p.name.trim().toLowerCase() === entry.brandName.trim().toLowerCase(),
    );
    if (existing) {
      appendDraftLine({
        id: existing.id,
        name: existing.name,
        unit: existing.unit,
        hsnCode: existing.hsnCode || '3004',
        taxRate: existing.taxRate ?? 12,
        mrp: existing.sellingPrice || 55,
        purchasePrice: existing.purchasePrice || 40,
        sellingPrice: existing.sellingPrice || 55,
      });
      return;
    }

    setAddingMedKey(key);
    try {
      const mrp = cleanMoney(entry.indicativeMrp || 50);
      const buy = cleanMoney(mrp * 0.75);
      const productId = await createProductRecord({
        tenantId,
        name: entry.brandName,
        code: '',
        hsnCode: entry.hsnCode || '3004',
        genericName: entry.genericSalt || '',
        category: entry.category || 'Tablets',
        manufacturer: entry.manufacturer || '',
        unit: entry.packUnit || 'Strip of 10',
        purchasePrice: buy,
        sellingPrice: mrp,
        reorderLevel: 10,
        taxRate: entry.gstRate ?? 12,
      });
      appendDraftLine({
        id: productId,
        name: entry.brandName,
        unit: entry.packUnit || 'Strip of 10',
        hsnCode: entry.hsnCode || '3004',
        taxRate: entry.gstRate ?? 12,
        mrp,
        purchasePrice: buy,
        sellingPrice: mrp,
      });
      onNotify(`Added ${entry.brandName} to catalog & purchase line.`);
    } catch (err) {
      onNotify(friendlyErrorMessage(err, 'Failed to add medicine from catalog.'), true);
    } finally {
      setAddingMedKey(null);
    }
  };

  const handleCreateCustomMedicine = async () => {
    const cleanName = medQuery.trim();
    if (!cleanName || addingMedKey) return;
    setAddingMedKey('custom');
    try {
      const productId = await createProductRecord({
        tenantId,
        name: cleanName,
        code: '',
        hsnCode: '3004',
        genericName: '',
        category: 'Tablets',
        manufacturer: '',
        unit: 'Strip of 10',
        purchasePrice: 40,
        sellingPrice: 55,
        reorderLevel: 10,
        taxRate: settings.taxRate ?? 12,
      });
      appendDraftLine({
        id: productId,
        name: cleanName,
        unit: 'Strip of 10',
        hsnCode: '3004',
        taxRate: settings.taxRate ?? 12,
        mrp: 55,
        purchasePrice: 40,
        sellingPrice: 55,
      });
      onNotify(`Created ${cleanName} in store catalog & added to bill.`);
    } catch (err) {
      onNotify(friendlyErrorMessage(err, 'Failed to create medicine.'), true);
    } finally {
      setAddingMedKey(null);
    }
  };

  const handleSearchKeyDown = (e: React.KeyboardEvent<HTMLInputElement>) => {
    if (e.key === 'Escape') {
      setMedSearchOpen(false);
      return;
    }
    if (e.key !== 'Enter') return;
    if (medSearchResults.length > 0) {
      e.preventDefault();
      const first = medSearchResults[0];
      if (first.kind === 'STORE') {
        const p = first.product;
        appendDraftLine({
          id: p.id,
          name: p.name,
          unit: p.unit,
          hsnCode: p.hsnCode || '3004',
          taxRate: p.taxRate ?? 12,
          mrp: p.sellingPrice || 55,
          purchasePrice: p.purchasePrice || 40,
          sellingPrice: p.sellingPrice || 55,
        });
      } else {
        handleAddDictionaryMedicine(first.entry);
      }
    } else if (medQuery.trim()) {
      e.preventDefault();
      handleCreateCustomMedicine();
    }
  };

  const totals = useMemo(() => {
    let totalDiscount = 0;
    const bd = lines.map((l) => {
      const rawGross = cleanMoney(l.quantity * l.purchasePrice);
      const discAmt = cleanMoney((rawGross * (l.discountPercent || 0)) / 100);
      totalDiscount = cleanMoney(totalDiscount + discAmt);
      return calculateInclusiveLine(
        cleanMoney(Math.max(0, rawGross - discAmt)),
        l.gstRate,
        l.quantity,
        l.hsnCode,
        taxType,
      );
    });
    return { ...summarizeGstLines(bd, taxType), totalDiscount };
  }, [lines, taxType]);

  const effectivePaid = useMemo(() => {
    if (settlementMode === 'UDHAR') return 0;
    if (settlementMode === 'PAID') return totals.grossTotal;
    return cleanMoney(Math.min(totals.grossTotal, Number(amountPaid) || 0));
  }, [amountPaid, settlementMode, totals.grossTotal]);

  const balanceDue = cleanMoney(Math.max(0, totals.grossTotal - effectivePaid));

  const handleSavePurchase = async (e: React.FormEvent) => {
    e.preventDefault();
    if (lines.length === 0 || saving) return;
    setSaving(true);
    try {
      const supp = suppliers.find((s) => s.id === supplierId);
      const cleanSuppName = supp?.name || supplierName || 'General Supplier';
      const pos = placeOfSupply.trim() || supp?.placeOfSupply || settings.placeOfSupply || '';
      const method = settlementMode === 'UDHAR' ? 'Credit (Udhar)' : paymentMethod;
      const now = Date.now();
      const res = await createPurchaseBill({
        tenantId,
        supplierId: supp?.id,
        supplierName: cleanSuppName,
        supplierContactPerson: supp?.contactPerson,
        supplierPhone: supp?.phone,
        supplierAddress: supp?.address,
        supplierGstin: supp?.gstin,
        supplierDlNo: supp?.drugLicenseNumber,
        placeOfSupply: pos,
        invoiceNumber,
        purchaseDate: now,
        items: lines.map((l) => ({
          productId: l.productId,
          productName: l.productName,
          unit: l.unit,
          hsnCode: l.hsnCode,
          gstRate: l.gstRate,
          batchNumber: l.batchNumber,
          mfgDate: l.mfgDateStr ? new Date(l.mfgDateStr).getTime() : 0,
          expiryDate: l.expiryDateStr ? new Date(l.expiryDateStr).getTime() : now + 365 * DAY_MS,
          quantity: l.quantity,
          mrp: l.mrp || l.sellingPrice,
          purchasePrice: l.purchasePrice,
          sellingPrice: l.sellingPrice,
          discountPercent: l.discountPercent,
        })),
        amountPaid: effectivePaid,
        paymentMethod: method,
        taxType,
      });

      const syntheticPurchase: Purchase = {
        id: res.purchaseId,
        invoiceNumber: res.invoiceNumber,
        supplierId: res.supplierId || supp?.id || '',
        supplierName: cleanSuppName,
        supplierContactPerson: supp?.contactPerson || '',
        supplierPhone: supp?.phone || '',
        supplierAddress: supp?.address || '',
        supplierGstin: supp?.gstin || '',
        supplierDlNo: supp?.drugLicenseNumber || '',
        placeOfSupply: pos,
        purchaseDate: now,
        taxType,
        taxableAmount: totals.taxableTotal,
        totalDiscount: res.totalDiscount,
        cgstAmount: totals.cgstTotal,
        sgstAmount: totals.sgstTotal,
        igstAmount: totals.igstTotal,
        totalTax: totals.taxTotal,
        totalAmount: res.totalAmount,
        amountPaid: effectivePaid,
        outstanding: cleanMoney(Math.max(0, res.totalAmount - effectivePaid)),
        paymentStatus:
          res.totalAmount - effectivePaid <= 0 ? 'PAID' : effectivePaid > 0 ? 'PARTIAL' : 'UNPAID',
        paymentMethod: method,
        timestamp: now,
        createdBy: '',
        items: lines.map((l, idx) => {
          const rawGross = cleanMoney(l.quantity * l.purchasePrice);
          const discAmt = cleanMoney((rawGross * (l.discountPercent || 0)) / 100);
          const netGross = cleanMoney(Math.max(0, rawGross - discAmt));
          const bd = calculateInclusiveLine(netGross, l.gstRate, l.quantity, l.hsnCode, taxType);
          return {
            id: `${idx}`,
            productId: l.productId,
            productName: l.productName,
            hsnCode: bd.hsnCode,
            unit: l.unit,
            gstRate: bd.gstRate,
            batchId: '',
            batchNumber: l.batchNumber,
            mfgDate: l.mfgDateStr ? new Date(l.mfgDateStr).getTime() : 0,
            expiryDate: l.expiryDateStr ? new Date(l.expiryDateStr).getTime() : now + 365 * DAY_MS,
            quantity: l.quantity,
            mrp: l.mrp || l.sellingPrice,
            purchasePrice: l.purchasePrice,
            sellingPrice: l.sellingPrice,
            discountPercent: l.discountPercent,
            discountAmount: discAmt,
            taxableAmount: bd.taxableAmount,
            cgstAmount: bd.cgstAmount,
            sgstAmount: bd.sgstAmount,
            igstAmount: bd.igstAmount,
            taxAmount: bd.taxAmount,
            subtotal: bd.grossAmount,
          };
        }),
      };

      setLines([]);
      setInvoiceNumber('');
      setAmountPaid('');
      onOpenPurchaseInvoice(syntheticPurchase);
      onNotify(`Purchase bill ${res.invoiceNumber} saved (${settlementMode === 'UDHAR' ? 'Full Udhar' : settlementMode}).`);
    } catch (err) {
      onNotify(friendlyErrorMessage(err, 'Failed to record purchase bill.'), true);
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="grid xl:grid-cols-12 gap-5 items-start">
      <MineralCard className="xl:col-span-7 p-5 space-y-4">
        <h2 className="text-base font-extrabold text-mineral-ink">Record Inward Distributor Bill (Paid / Udhar)</h2>

        <form onSubmit={handleSavePurchase} className="space-y-4">
          <div className="grid sm:grid-cols-2 lg:grid-cols-4 gap-3">
            <div>
              <label className={labelClass}>Distributor</label>
              <select
                value={supplierId}
                onChange={(e) => {
                  const id = e.target.value;
                  setSupplierId(id);
                  const supp = suppliers.find((s) => s.id === id);
                  if (supp?.placeOfSupply) setPlaceOfSupply(supp.placeOfSupply);
                }}
                className={inputClass}
              >
                <option value="">Other / Walk-in Distributor (General Supplier auto-Khata on Udhar)</option>
                {suppliers.map((s) => (
                  <option key={s.id} value={s.id}>
                    {s.name} {s.balance > 0 ? `(Due ₹${s.balance})` : ''}
                  </option>
                ))}
              </select>
            </div>
            {!supplierId ? (
              <div>
                <label className={labelClass}>Supplier Name</label>
                <input
                  value={supplierName}
                  onChange={(e) => setSupplierName(e.target.value)}
                  placeholder="General Supplier or firm name"
                  className={inputClass}
                />
              </div>
            ) : (
              <div>
                <label className={labelClass}>GST Type</label>
                <select value={taxType} onChange={(e) => setTaxType(e.target.value as GstTaxType)} className={inputClass}>
                  <option value="INTRA_STATE">CGST + SGST</option>
                  <option value="INTER_STATE">IGST</option>
                  <option value="NO_GST">No GST</option>
                </select>
              </div>
            )}
            <div>
              <label className={labelClass}>Supplier Invoice No.</label>
              <input
                value={invoiceNumber}
                onChange={(e) => setInvoiceNumber(e.target.value)}
                placeholder="Auto if blank"
                className={inputClass}
              />
            </div>
            <div>
              <label className={labelClass}>Place of Supply</label>
              <input
                value={placeOfSupply}
                onChange={(e) => setPlaceOfSupply(e.target.value)}
                placeholder="Maharashtra (27)"
                className={inputClass}
              />
            </div>
          </div>

          {/* Searchable Medicine Counter Picker (Store + 250k+ Indian Medicine Catalog) */}
          <div className="rounded-xl border border-mineral-outline bg-mineral-well p-3 space-y-2.5">
            <div className="flex items-center justify-between gap-2">
              <label className={`${labelClass} mb-0`}>Search &amp; Add Medicine Line</label>
              <span className="text-[11px] text-mineral-muted">
                Store catalog ({products.length}) + 250k+ Indian medicines
              </span>
            </div>
            <div className="relative">
              <Search className="absolute left-3.5 top-3 h-4 w-4 text-mineral-primary" />
              <input
                type="text"
                value={medQuery}
                onFocus={() => setMedSearchOpen(true)}
                onChange={(e) => {
                  setMedQuery(e.target.value);
                  setMedSearchOpen(true);
                }}
                onKeyDown={handleSearchKeyDown}
                placeholder="Search brand, salt, HSN, or 250k+ Indian medicine catalog..."
                className="w-full rounded-xl border border-mineral-outline bg-white pl-10 pr-20 py-2.5 text-sm font-medium text-mineral-ink focus:border-mineral-primary focus:outline-none focus:ring-2 focus:ring-mineral-primary/20"
              />
              {medQuery || medSearchOpen ? (
                <button
                  type="button"
                  onClick={() => {
                    setMedQuery('');
                    setMedSearchOpen(false);
                  }}
                  aria-label="Close medicine search"
                  className="absolute right-2.5 top-2 inline-flex items-center gap-1 rounded-lg border border-mineral-outline bg-mineral-well px-2 py-1 text-[11px] font-bold text-mineral-muted hover:text-mineral-ink"
                >
                  <X className="h-3.5 w-3.5" /> Close
                </button>
              ) : null}
            </div>

            {medSearchOpen || medQuery.trim().length > 0 ? (
              <div className="max-h-64 overflow-y-auto rounded-xl border border-mineral-outline bg-white divide-y divide-mineral-outline-subtle shadow-sm">
                {medSearchResults.map((hit) => {
                  if (hit.kind === 'STORE') {
                    const p = hit.product;
                    return (
                      <button
                        key={`store-${p.id}`}
                        type="button"
                        onClick={() =>
                          appendDraftLine({
                            id: p.id,
                            name: p.name,
                            unit: p.unit,
                            hsnCode: p.hsnCode || '3004',
                            taxRate: p.taxRate ?? 12,
                            mrp: p.sellingPrice || 55,
                            purchasePrice: p.purchasePrice || 40,
                            sellingPrice: p.sellingPrice || 55,
                          })
                        }
                        className="flex w-full items-center justify-between gap-3 px-3.5 py-2.5 text-left text-xs transition hover:bg-mineral-well/70"
                      >
                        <div className="min-w-0 flex-1">
                          <div className="flex items-center gap-1.5">
                            <span className="font-extrabold text-mineral-ink truncate">{p.name}</span>
                            <StatusBadge label={`Stock: ${p.totalStock}`} tone={p.totalStock > 0 ? 'success' : 'neutral'} />
                          </div>
                          <div className="text-[11px] text-mineral-muted truncate">
                            {p.genericName || p.category} • HSN {p.hsnCode || '3004'} • GST {p.taxRate ?? 12}% • {p.unit}
                          </div>
                        </div>
                        <span className="inline-flex shrink-0 items-center gap-1 rounded-lg bg-mineral-primary px-2.5 py-1.5 text-[11px] font-bold text-white">
                          <Plus className="h-3.5 w-3.5" /> Add
                        </span>
                      </button>
                    );
                  }

                  const entry = hit.entry;
                  const key = `${entry.brandName}::${entry.manufacturer}`;
                  const busy = addingMedKey === key;
                  return (
                    <button
                      key={`dict-${key}`}
                      type="button"
                      disabled={Boolean(addingMedKey)}
                      onClick={() => handleAddDictionaryMedicine(entry)}
                      className="flex w-full items-center justify-between gap-3 px-3.5 py-2.5 text-left text-xs transition hover:bg-mineral-well/70 disabled:opacity-60"
                    >
                      <div className="min-w-0 flex-1">
                        <div className="flex items-center gap-1.5">
                          <span className="font-extrabold text-mineral-ink truncate">{entry.brandName}</span>
                          <StatusBadge label="Catalog" tone="billing" />
                        </div>
                        <div className="text-[11px] text-mineral-muted truncate">
                          {entry.genericSalt} • {entry.manufacturer} • HSN {entry.hsnCode} ({entry.gstRate}%)
                        </div>
                      </div>
                      <span className="inline-flex shrink-0 items-center gap-1 rounded-lg border border-mineral-outline bg-mineral-well px-2.5 py-1.5 text-[11px] font-bold text-mineral-primary">
                        {busy ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : <Sparkles className="h-3.5 w-3.5" />}
                        Create &amp; Add
                      </span>
                    </button>
                  );
                })}

                {medQuery.trim() && !exactStoreMatch ? (
                  <button
                    type="button"
                    disabled={Boolean(addingMedKey)}
                    onClick={handleCreateCustomMedicine}
                    className="flex w-full items-center justify-between gap-3 bg-mineral-well/50 px-3.5 py-2.5 text-left text-xs font-bold text-mineral-primary hover:bg-mineral-primary-container/35"
                  >
                    <span className="flex items-center gap-1.5 truncate">
                      {addingMedKey === 'custom' ? (
                        <Loader2 className="h-3.5 w-3.5 animate-spin" />
                      ) : (
                        <Plus className="h-3.5 w-3.5" />
                      )}
                      Create &amp; Add New Medicine: &ldquo;{medQuery.trim()}&rdquo;
                    </span>
                    <span className="text-[10px] font-extrabold uppercase tracking-wider">New</span>
                  </button>
                ) : null}

                {medSearchResults.length === 0 && !medQuery.trim() ? (
                  <div className="p-4 text-center text-xs text-mineral-muted">
                    Type a medicine name, salt composition, or HSN code to search...
                  </div>
                ) : null}
              </div>
            ) : null}
          </div>

          {/* Lines */}
          <div className="space-y-2.5">
            {lines.map((line, idx) => (
              <div
                key={`${line.productId}-${idx}`}
                className="rounded-xl border border-mineral-outline bg-mineral-well/60 p-3 space-y-2.5"
              >
                <div className="flex items-center justify-between">
                  <span className="text-sm font-extrabold text-mineral-ink">{line.productName}</span>
                  <button
                    type="button"
                    onClick={() => setLines((prev) => prev.filter((_, i) => i !== idx))}
                    className="text-mineral-error hover:underline text-xs font-bold flex items-center gap-1"
                  >
                    <Trash2 className="h-3.5 w-3.5" /> Remove
                  </button>
                </div>
                <div className="grid grid-cols-2 sm:grid-cols-4 gap-2">
                  <div>
                    <label className={labelClass}>Batch No</label>
                    <input
                      value={line.batchNumber}
                      onChange={(e) =>
                        setLines((prev) => prev.map((l, i) => (i === idx ? { ...l, batchNumber: e.target.value } : l)))
                      }
                      className={inputClass}
                    />
                  </div>
                  <div>
                    <label className={labelClass}>MFG Date</label>
                    <input
                      type="date"
                      value={line.mfgDateStr}
                      onChange={(e) =>
                        setLines((prev) => prev.map((l, i) => (i === idx ? { ...l, mfgDateStr: e.target.value } : l)))
                      }
                      className={inputClass}
                    />
                  </div>
                  <div>
                    <label className={labelClass}>Expiry</label>
                    <input
                      type="date"
                      value={line.expiryDateStr}
                      onChange={(e) =>
                        setLines((prev) => prev.map((l, i) => (i === idx ? { ...l, expiryDateStr: e.target.value } : l)))
                      }
                      className={inputClass}
                    />
                  </div>
                  <div>
                    <label className={labelClass}>Qty (+/- or type)</label>
                    <QtyStepperInput
                      min={1}
                      value={line.quantity}
                      ariaLabel={`Quantity for ${line.productName}`}
                      onChange={(qty) =>
                        setLines((prev) => prev.map((l, i) => (i === idx ? { ...l, quantity: qty } : l)))
                      }
                    />
                  </div>
                  <div>
                    <label className={labelClass}>Buy Rate</label>
                    <input
                      type="number"
                      step="0.01"
                      value={line.purchasePrice}
                      onChange={(e) =>
                        setLines((prev) =>
                          prev.map((l, i) => (i === idx ? { ...l, purchasePrice: Number(e.target.value) || 0 } : l)),
                        )
                      }
                      className={inputClass}
                    />
                  </div>
                  <div>
                    <label className={labelClass}>MRP</label>
                    <input
                      type="number"
                      step="0.01"
                      value={line.mrp}
                      onChange={(e) => {
                        const val = Number(e.target.value) || 0;
                        setLines((prev) =>
                          prev.map((l, i) => (i === idx ? { ...l, mrp: val, sellingPrice: val } : l)),
                        );
                      }}
                      className={inputClass}
                    />
                  </div>
                  <div>
                    <label className={labelClass}>Disc (%)</label>
                    <input
                      type="number"
                      step="0.5"
                      min="0"
                      max="100"
                      value={line.discountPercent}
                      onChange={(e) =>
                        setLines((prev) =>
                          prev.map((l, i) =>
                            i === idx
                              ? { ...l, discountPercent: Math.max(0, Math.min(100, Number(e.target.value) || 0)) }
                              : l,
                          ),
                        )
                      }
                      className={inputClass}
                    />
                  </div>
                  <div>
                    <label className={labelClass}>Sell Price</label>
                    <input
                      type="number"
                      step="0.01"
                      value={line.sellingPrice}
                      onChange={(e) =>
                        setLines((prev) =>
                          prev.map((l, i) => (i === idx ? { ...l, sellingPrice: Number(e.target.value) || 0 } : l)),
                        )
                      }
                      className={inputClass}
                    />
                  </div>
                </div>
              </div>
            ))}
          </div>

          {/* Settlement Mode Selector: Paid | Partial | Full Udhar */}
          <div className="rounded-xl border border-mineral-outline bg-mineral-well p-3.5 space-y-3">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div>
                <div className="text-xs text-mineral-muted font-bold">Total Bill Amount</div>
                <div className="text-xl font-extrabold text-mineral-primary tabular-nums">
                  {formatINR(totals.grossTotal)}
                </div>
                <div className="text-[11px] text-mineral-muted">
                  Includes GST {formatINR(totals.taxTotal)}
                  {totals.totalDiscount > 0 ? ` • Saved ${formatINR(totals.totalDiscount)}` : ''}
                </div>
              </div>

              <div className="flex flex-wrap gap-1.5 rounded-xl border border-mineral-outline bg-white p-1">
                {(
                  [
                    ['PAID', 'Paid Full'],
                    ['PARTIAL', 'Partial Pay'],
                    ['UDHAR', 'Full Udhar (Credit)'],
                  ] as const
                ).map(([modeId, modeLabel]) => (
                  <button
                    key={modeId}
                    type="button"
                    onClick={() => setSettlementMode(modeId)}
                    className={`rounded-lg px-3 py-1.5 text-xs font-extrabold transition ${
                      settlementMode === modeId
                        ? modeId === 'UDHAR'
                          ? 'bg-amber-600 text-white shadow-sm'
                          : 'bg-mineral-primary text-white shadow-sm'
                        : 'text-mineral-muted hover:text-mineral-ink'
                    }`}
                  >
                    {modeLabel}
                  </button>
                ))}
              </div>
            </div>

            <div className="grid sm:grid-cols-3 gap-3">
              <div>
                <label className={labelClass}>Paid Now (₹)</label>
                <input
                  type="number"
                  step="0.01"
                  disabled={settlementMode !== 'PARTIAL'}
                  value={settlementMode === 'PAID' ? String(totals.grossTotal) : settlementMode === 'UDHAR' ? '0' : amountPaid}
                  onChange={(e) => setAmountPaid(e.target.value)}
                  placeholder="Enter partial paid"
                  className={inputClass}
                />
              </div>
              <div>
                <label className={labelClass}>Udhar Balance Added</label>
                <div className="rounded-xl border border-mineral-outline bg-white px-3 py-2 text-sm font-extrabold tabular-nums text-mineral-warning">
                  {formatINR(balanceDue)}
                </div>
              </div>
              <div>
                <label className={labelClass}>Payment Method</label>
                <select
                  value={settlementMode === 'UDHAR' ? 'Credit (Udhar)' : paymentMethod}
                  disabled={settlementMode === 'UDHAR'}
                  onChange={(e) => setPaymentMethod(e.target.value)}
                  className={inputClass}
                >
                  {settlementMode === 'UDHAR' ? <option value="Credit (Udhar)">Credit (Udhar)</option> : null}
                  <option>Bank Transfer</option>
                  <option>UPI</option>
                  <option>Cash</option>
                  <option>Cheque</option>
                </select>
              </div>
            </div>
          </div>

          <button type="submit" disabled={lines.length === 0 || saving} className={`${primaryBtnClass} w-full py-3`}>
            {saving ? <Loader2 className="h-4 w-4 animate-spin" /> : <CheckCircle2 className="h-4 w-4" />}
            Save Purchase &amp; Open Tax Invoice
          </button>
        </form>
      </MineralCard>

      {/* Recent Purchases History Desktop Table */}
      <MineralCard className="xl:col-span-5 overflow-hidden">
        <div className="border-b border-mineral-outline-subtle px-5 py-4 flex items-center justify-between">
          <div>
            <h3 className="text-sm font-extrabold text-mineral-ink">Recent Purchase Bills ({purchases.length})</h3>
            <p className="text-[11px] text-mineral-muted">Click any bill to open full Tax Invoice (PDF / Share / Print)</p>
          </div>
        </div>
        <div className="max-h-[640px] overflow-y-auto overflow-x-auto">
          {purchases.length === 0 ? (
            <div className="p-8 text-center text-xs text-mineral-muted">
              No inward stock purchases recorded yet.
            </div>
          ) : (
            <table className="w-full text-xs">
              <thead className="sticky top-0 z-10">
                <tr className={tableHeadRowClass}>
                  <th className="px-4 py-2.5">Bill / Supplier</th>
                  <th className="px-2 py-2.5">Status</th>
                  <th className="px-3 py-2.5 text-right">Amount</th>
                  <th className="px-3 py-2.5 text-right">Invoice</th>
                </tr>
              </thead>
              <tbody>
                {purchases.map((p) => (
                  <tr
                    key={p.id}
                    onClick={() => onOpenPurchaseInvoice(p)}
                    className={`${tableBodyRowClass} cursor-pointer`}
                  >
                    <td className="px-4 py-2.5">
                      <div className="font-mono font-bold text-mineral-primary">{p.invoiceNumber}</div>
                      <div className="font-bold text-mineral-ink">{p.supplierName}</div>
                      <div className="text-[11px] text-mineral-muted">
                        {formatDate(p.purchaseDate)} • {p.items.length} items
                      </div>
                    </td>
                    <td className="px-2 py-2.5">
                      <StatusBadge
                        label={p.paymentStatus === 'UNPAID' ? 'UDHAR' : p.paymentStatus}
                        tone={p.paymentStatus === 'PAID' ? 'success' : p.paymentStatus === 'PARTIAL' ? 'warning' : 'error'}
                      />
                    </td>
                    <td className="px-3 py-2.5 text-right tabular-nums">
                      <div className="font-extrabold text-mineral-ink">{formatINR(p.totalAmount)}</div>
                      {p.outstanding > 0 ? (
                        <div className="text-[11px] font-bold text-mineral-warning">
                          Due {formatINR(p.outstanding)}
                        </div>
                      ) : null}
                    </td>
                    <td className="px-3 py-2.5 text-right">
                      <div className="inline-flex items-center justify-end gap-1.5">
                        {p.outstanding > 0.01 && onPayPurchase ? (
                          <button
                            type="button"
                            onClick={(e) => {
                              e.stopPropagation();
                              onPayPurchase(p);
                            }}
                            className="inline-flex items-center gap-1 rounded-xl border border-amber-500/40 bg-amber-50 px-2.5 py-1.5 text-[11px] font-extrabold text-amber-800 hover:bg-amber-100"
                          >
                            <IndianRupee className="h-3 w-3" /> Pay
                          </button>
                        ) : null}
                        <button
                          type="button"
                          onClick={(e) => {
                            e.stopPropagation();
                            onOpenPurchaseInvoice(p);
                          }}
                          className={`${secondaryBtnClass} px-2.5 py-1.5 text-[11px]`}
                        >
                          <FileText className="h-3.5 w-3.5 text-mineral-primary" /> Invoice
                        </button>
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>
      </MineralCard>
    </div>
  );
};
