import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  Search,
  Plus,
  Trash2,
  Printer,
  CheckCircle2,
  Sparkles,
  Loader2,
  ReceiptIndianRupee,
  IndianRupee,
} from 'lucide-react';
import { findMatchingCustomer } from '../lib/duesEngine';
import {
  calculateInclusiveLine,
  summarizeGstLines,
  type GstTaxType,
} from '../lib/gstEngine';
import {
  loadMedicineDictionary,
  searchForCounter,
  type DictionaryMedicine,
} from '../lib/medicineDictionary';
import {
  cleanMoney,
  formatDate,
  formatINR,
  friendlyErrorMessage,
} from '../lib/security';
import { createBatchRecord, createProductRecord, createSaleBill } from '../services/pharmacyRepo';
import {
  DAY_MS,
  type Batch,
  type Customer,
  type Product,
  type Sale,
  type StoreSettings,
} from '../types/models';
import {
  KbdHint,
  MineralCard,
  Modal,
  QtyStepperInput,
  StatusBadge,
  inputClass,
  labelClass,
  primaryBtnClass,
  secondaryBtnClass,
  tableBodyRowClass,
  tableHeadRowClass,
} from '../components/UiPrimitives';

interface CartRow {
  key: string;
  productId: string;
  productName: string;
  unit: string;
  batchId: string;
  batchNumber: string;
  mfgDate: number;
  expiryDate: number;
  hsnCode: string;
  gstRate: number;
  mrp: number;
  price: number;
  discountPercent: number;
  quantity: number;
  maxStock: number;
}

interface BillingPosPageProps {
  tenantId: string;
  settings: StoreSettings;
  products: Product[];
  batches: Batch[];
  customers: Customer[];
  sales: Sale[];
  onOpenSaleInvoice: (sale: Sale) => void;
  onCollectSaleDue?: (sale: Sale) => void;
  onNotify: (msg: string, isError?: boolean) => void;
}

export const BillingPosPage: React.FC<BillingPosPageProps> = ({
  tenantId,
  settings,
  products,
  batches,
  customers,
  sales,
  onOpenSaleInvoice,
  onCollectSaleDue,
  onNotify,
}) => {
  const [dictionary, setDictionary] = useState<DictionaryMedicine[]>([]);
  const [query, setQuery] = useState('');
  const [cart, setCart] = useState<CartRow[]>([]);
  const [taxType, setTaxType] = useState<GstTaxType>(settings.gstEnabled ? 'INTRA_STATE' : 'NO_GST');
  const [selectedCustomerId, setSelectedCustomerId] = useState('');
  const [walkInName, setWalkInName] = useState('Walk-in Customer');
  const [walkInPhone, setWalkInPhone] = useState('');
  const [placeOfSupply, setPlaceOfSupply] = useState(settings.placeOfSupply || '');
  const [paymentMethod, setPaymentMethod] = useState('Cash');
  const [amountPaidInput, setAmountPaidInput] = useState('');
  const [submitting, setSubmitting] = useState(false);

  // Quick-stock modal when tapping a Dictionary medicine not yet stocked
  const [quickStockEntry, setQuickStockEntry] = useState<DictionaryMedicine | null>(null);
  const [qsQty, setQsQty] = useState('20');
  const [qsMrp, setQsMrp] = useState('');
  const [qsBatchNo, setQsBatchNo] = useState('BAT-01');
  const [qsSaving, setQsSaving] = useState(false);

  const searchInputRef = useRef<HTMLInputElement | null>(null);

  useEffect(() => {
    loadMedicineDictionary().then(setDictionary);
  }, []);

  const now = Date.now();

  const batchesByProduct = useMemo(() => {
    const map = new Map<string, Batch[]>();
    for (const b of batches) {
      if (b.quantity <= 0) continue;
      const arr = map.get(b.productId) || [];
      arr.push(b);
      map.set(b.productId, arr);
    }
    // FEFO sorting: earliest future expiry first
    for (const arr of map.values()) {
      arr.sort((a, b) => (a.expiryDate || Infinity) - (b.expiryDate || Infinity));
    }
    return map;
  }, [batches]);

  const searchResults = useMemo(() => {
    if (!query.trim()) {
      return products
        .filter((p) => p.totalStock > 0)
        .slice(0, 18)
        .map((p) => ({
          kind: 'STORE' as const,
          product: p,
          score: 0,
          displayName: p.name,
          matchHint: 'In Stock',
        }));
    }
    return searchForCounter(dictionary, products, batches, query, 20);
  }, [batches, dictionary, products, query]);

  const addProductToCart = (product: Product, preferredBatch?: Batch) => {
    const availableBatches = batchesByProduct.get(product.id) || [];
    const batch = preferredBatch || availableBatches[0];
    if (!batch) {
      onNotify(`${product.name} has 0 stock. Receive a batch or adjust stock first.`, true);
      return;
    }

    const rowKey = `${product.id}::${batch.id}`;
    const price = batch.sellingPrice > 0 ? batch.sellingPrice : product.sellingPrice;

    setCart((prev) => {
      const idx = prev.findIndex((r) => r.key === rowKey);
      if (idx >= 0) {
        const next = [...prev];
        const cur = next[idx];
        if (cur.quantity >= cur.maxStock) {
          onNotify(`Only ${cur.maxStock} units available in batch ${batch.batchNumber}`, true);
          return prev;
        }
        next[idx] = { ...cur, quantity: cur.quantity + 1 };
        return next;
      }
      return [
        ...prev,
        {
          key: rowKey,
          productId: product.id,
          productName: product.name,
          unit: product.unit || 'PCS',
          batchId: batch.id,
          batchNumber: batch.batchNumber,
          mfgDate: batch.mfgDate || 0,
          expiryDate: batch.expiryDate || 0,
          hsnCode: product.hsnCode || '3004',
          gstRate: product.taxRate ?? settings.taxRate ?? 12,
          mrp: cleanMoney(batch.sellingPrice > 0 ? batch.sellingPrice : product.sellingPrice),
          price,
          discountPercent: 0,
          quantity: 1,
          maxStock: batch.quantity,
        },
      ];
    });
  };

  const cartSummary = useMemo(() => {
    let totalDiscount = 0;
    const lines = cart.map((c) => {
      const rawGross = cleanMoney(c.price * c.quantity);
      const discAmt = cleanMoney((rawGross * (c.discountPercent || 0)) / 100);
      totalDiscount = cleanMoney(totalDiscount + discAmt);
      return calculateInclusiveLine(
        cleanMoney(Math.max(0, rawGross - discAmt)),
        c.gstRate,
        c.quantity,
        c.hsnCode,
        taxType,
      );
    });
    return { ...summarizeGstLines(lines, taxType), totalDiscount };
  }, [cart, taxType]);

  const effectivePaid = useMemo(() => {
    const raw =
      paymentMethod === 'Dues'
        ? Number(amountPaidInput || 0)
        : amountPaidInput.trim() === ''
          ? cartSummary.grossTotal
          : Number(amountPaidInput || 0);
    return cleanMoney(Math.min(cartSummary.grossTotal, Math.max(0, raw)));
  }, [amountPaidInput, cartSummary.grossTotal, paymentMethod]);

  const handleCheckout = async () => {
    if (cart.length === 0 || submitting) return;
    setSubmitting(true);
    try {
      const cust =
        customers.find((c) => c.id === selectedCustomerId) ||
        findMatchingCustomer(
          customers,
          walkInName.trim() || 'Walk-in Customer',
          walkInPhone.trim(),
        ) ||
        undefined;
      const customerName = cust?.name || walkInName.trim() || 'Walk-in Customer';
      const resolvedPhone = cust?.phone || walkInPhone.trim();
      const pos = placeOfSupply.trim() || cust?.placeOfSupply || settings.placeOfSupply || '';
      const result = await createSaleBill({
        tenantId,
        customerId: cust?.id,
        customerName,
        customerContactPerson: cust?.contactPerson,
        customerPhone: resolvedPhone,
        customerAddress: cust?.address,
        customerGstin: cust?.gstin,
        customerDlNo: cust?.drugLicenseNumber,
        placeOfSupply: pos,
        items: cart.map((c) => ({
          batchId: c.batchId,
          batchNumber: c.batchNumber,
          mfgDate: c.mfgDate,
          expiryDate: c.expiryDate,
          productId: c.productId,
          productName: c.productName,
          hsnCode: c.hsnCode,
          unit: c.unit,
          gstRate: c.gstRate,
          quantity: c.quantity,
          mrp: c.mrp,
          price: c.price,
          discountPercent: c.discountPercent,
        })),
        paymentMethod,
        amountPaid: effectivePaid,
        taxType,
        invoicePrefix: settings.invoicePrefix,
      });

      const syntheticSale: Sale = {
        id: result.saleId,
        invoiceNumber: result.invoiceNumber,
        customerId: result.customerId || cust?.id || '',
        customerName,
        customerContactPerson: cust?.contactPerson || '',
        customerPhone: resolvedPhone,
        customerAddress: cust?.address || '',
        customerGstin: cust?.gstin || '',
        customerDlNo: cust?.drugLicenseNumber || '',
        placeOfSupply: pos,
        taxType,
        taxableAmount: cartSummary.taxableTotal,
        totalDiscount: result.totalDiscount,
        cgstAmount: cartSummary.cgstTotal,
        sgstAmount: cartSummary.sgstTotal,
        igstAmount: cartSummary.igstTotal,
        totalTax: cartSummary.taxTotal,
        totalAmount: result.totalAmount,
        amountPaid: effectivePaid,
        paymentMethod,
        status: 'COMPLETED',
        timestamp: Date.now(),
        createdBy: '',
        items: cart.map((c, idx) => {
          const rawGross = cleanMoney(c.price * c.quantity);
          const discAmt = cleanMoney((rawGross * (c.discountPercent || 0)) / 100);
          const netGross = cleanMoney(Math.max(0, rawGross - discAmt));
          const bd = calculateInclusiveLine(netGross, c.gstRate, c.quantity, c.hsnCode, taxType);
          return {
            id: `${idx}`,
            batchId: c.batchId,
            batchNumber: c.batchNumber,
            mfgDate: c.mfgDate,
            expiryDate: c.expiryDate,
            productId: c.productId,
            productName: c.productName,
            hsnCode: bd.hsnCode,
            unit: c.unit,
            gstRate: bd.gstRate,
            quantity: c.quantity,
            mrp: c.mrp,
            price: c.price,
            discountPercent: c.discountPercent,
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

      setCart([]);
      setAmountPaidInput('');
      setWalkInName('Walk-in Customer');
      setWalkInPhone('');
      onOpenSaleInvoice(syntheticSale);
      onNotify(`Invoice ${result.invoiceNumber} generated (${formatINR(result.totalAmount)})`);
    } catch (err) {
      onNotify(friendlyErrorMessage(err, 'Checkout failed.'), true);
    } finally {
      setSubmitting(false);
    }
  };

  // Desktop counter keyboard shortcuts (F2 / / -> focus search, F8 -> checkout)
  const checkoutRef = useRef(handleCheckout);
  checkoutRef.current = handleCheckout;

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (quickStockEntry) return;
      const activeTag = (document.activeElement?.tagName || '').toLowerCase();
      const inInput = activeTag === 'input' || activeTag === 'textarea' || activeTag === 'select';

      if (e.key === 'F2' || (e.key === '/' && !inInput && !e.ctrlKey && !e.metaKey)) {
        e.preventDefault();
        searchInputRef.current?.focus();
        searchInputRef.current?.select();
      } else if (e.key === 'F8') {
        e.preventDefault();
        checkoutRef.current();
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [quickStockEntry]);

  const handleSearchEnter = (e: React.KeyboardEvent<HTMLInputElement>) => {
    if (e.key !== 'Enter') return;
    const firstStoreHit = searchResults.find((h) => h.kind === 'STORE' && h.product.totalStock > 0);
    if (firstStoreHit && firstStoreHit.kind === 'STORE') {
      e.preventDefault();
      addProductToCart(firstStoreHit.product);
      setQuery('');
    }
  };

  const handleQuickStockConfirm = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!quickStockEntry || qsSaving) return;
    setQsSaving(true);
    try {
      const mrp = Math.max(0, Number(qsMrp) || quickStockEntry.indicativeMrp || 50);
      const qty = Math.max(1, Math.trunc(Number(qsQty) || 10));
      const productId = await createProductRecord({
        tenantId,
        name: quickStockEntry.brandName,
        code: '',
        hsnCode: quickStockEntry.hsnCode,
        genericName: quickStockEntry.genericSalt,
        category: quickStockEntry.category,
        manufacturer: quickStockEntry.manufacturer,
        unit: quickStockEntry.packUnit,
        purchasePrice: cleanMoney(mrp * 0.78),
        sellingPrice: cleanMoney(mrp),
        reorderLevel: 10,
        taxRate: quickStockEntry.gstRate,
      });
      const expMs = Date.now() + 365 * DAY_MS;
      const batchId = await createBatchRecord({
        tenantId,
        productId,
        batchNumber: qsBatchNo.trim() || 'BAT-01',
        expiryDate: expMs,
        purchasePrice: cleanMoney(mrp * 0.78),
        sellingPrice: cleanMoney(mrp),
        quantity: qty,
      });

      setCart((prev) => [
        ...prev,
        {
          key: `${productId}::${batchId}`,
          productId,
          productName: quickStockEntry.brandName,
          unit: quickStockEntry.packUnit || 'PCS',
          batchId,
          batchNumber: qsBatchNo.trim() || 'BAT-01',
          mfgDate: 0,
          expiryDate: expMs,
          hsnCode: quickStockEntry.hsnCode || '3004',
          gstRate: quickStockEntry.gstRate ?? 12,
          mrp: cleanMoney(mrp),
          price: cleanMoney(mrp),
          discountPercent: 0,
          quantity: 1,
          maxStock: qty,
        },
      ]);
      onNotify(`${quickStockEntry.brandName} stocked (+${qty}) and added to bill.`);
      setQuickStockEntry(null);
    } catch (err) {
      onNotify(friendlyErrorMessage(err, 'Quick stock failed.'), true);
    } finally {
      setQsSaving(false);
    }
  };

  return (
    <div className="space-y-5">
      <div className="grid xl:grid-cols-12 gap-5 items-start">
        {/* Left: Medicine Counter Search & Table */}
        <div className="xl:col-span-7 space-y-4">
          <MineralCard className="overflow-hidden">
            <div className="border-b border-mineral-outline-subtle bg-mineral-well/60 p-4 space-y-2">
              <div className="relative">
                <Search className="absolute left-3.5 top-3 h-4 w-4 text-mineral-primary" />
                <input
                  ref={searchInputRef}
                  type="text"
                  value={query}
                  onChange={(e) => setQuery(e.target.value)}
                  onKeyDown={handleSearchEnter}
                  placeholder="Search brand, salt, HSN, batch or 250k+ Indian medicine catalog..."
                  className="w-full rounded-xl border border-mineral-outline bg-white pl-10 pr-24 py-2.5 text-sm font-medium text-mineral-ink focus:border-mineral-primary focus:outline-none focus:ring-2 focus:ring-mineral-primary/20"
                />
                <div className="absolute right-2.5 top-2 flex items-center gap-1">
                  <KbdHint keys="F2" />
                  <KbdHint keys="Enter" />
                </div>
              </div>
              <div className="flex flex-wrap items-center justify-between gap-2 text-[11px] text-mineral-muted">
                <span>Press Enter to instantly add the top in-stock match</span>
                <span>FEFO batch order: earliest valid expiry selected automatically</span>
              </div>
            </div>

            <div className="max-h-[540px] overflow-y-auto overflow-x-auto">
              {searchResults.length === 0 ? (
                <div className="p-10 text-center text-xs text-mineral-muted">
                  No matching medicines found. Try typing generic salt or brand prefix.
                </div>
              ) : (
                <table className="w-full text-xs">
                  <thead className="sticky top-0 z-10">
                    <tr className={tableHeadRowClass}>
                      <th className="px-4 py-2.5">Medicine &amp; Salt</th>
                      <th className="px-3 py-2.5">Batch / HSN</th>
                      <th className="px-3 py-2.5 text-right">Stock</th>
                      <th className="px-3 py-2.5 text-right">Rate</th>
                      <th className="px-4 py-2.5 text-right">Action</th>
                    </tr>
                  </thead>
                  <tbody>
                    {searchResults.map((hit) => {
                      if (hit.kind === 'STORE') {
                        const p = hit.product;
                        const pBatches = batchesByProduct.get(p.id) || [];
                        const firstBatch = pBatches[0];
                        const price = firstBatch?.sellingPrice || p.sellingPrice;
                        return (
                          <tr key={`store-${p.id}`} className={tableBodyRowClass}>
                            <td className="px-4 py-2.5">
                              <div className="font-extrabold text-mineral-ink text-sm">{p.name}</div>
                              <div className="text-[11px] text-mineral-muted truncate max-w-[260px]">
                                {p.genericName || p.category} • {p.taxRate}% GST
                              </div>
                            </td>
                            <td className="px-3 py-2.5">
                              {firstBatch ? (
                                <div>
                                  <div className="font-mono font-bold text-mineral-ink">{firstBatch.batchNumber}</div>
                                  <div className="text-[11px] text-mineral-muted">
                                    Exp {formatDate(firstBatch.expiryDate)}
                                  </div>
                                </div>
                              ) : (
                                <span className="font-mono text-mineral-muted">HSN {p.hsnCode || '3004'}</span>
                              )}
                            </td>
                            <td className="px-3 py-2.5 text-right">
                              <StatusBadge
                                label={p.totalStock > 0 ? `${p.totalStock} ${p.unit}` : 'Out'}
                                tone={p.totalStock > 0 ? 'success' : 'error'}
                              />
                            </td>
                            <td className="px-3 py-2.5 text-right font-extrabold tabular-nums text-mineral-ink">
                              {formatINR(price)}
                            </td>
                            <td className="px-4 py-2.5 text-right">
                              <button
                                type="button"
                                disabled={p.totalStock <= 0}
                                onClick={() => addProductToCart(p, firstBatch)}
                                className="inline-flex items-center gap-1 rounded-lg bg-mineral-primary px-3 py-1.5 text-xs font-bold text-white hover:bg-mineral-primary-dark disabled:opacity-45"
                              >
                                <Plus className="h-3.5 w-3.5" /> Add
                              </button>
                            </td>
                          </tr>
                        );
                      }

                      const e = hit.entry;
                      return (
                        <tr
                          key={`dict-${e.brandName}-${e.manufacturer}`}
                          className="border-b border-mineral-outline-subtle bg-mineral-well/35 hover:bg-mineral-well/70"
                        >
                          <td className="px-4 py-2.5">
                            <div className="flex items-center gap-1.5">
                              <span className="font-bold text-mineral-ink text-sm">{e.brandName}</span>
                              <StatusBadge label="Catalog" tone="billing" />
                            </div>
                            <div className="text-[11px] text-mineral-muted truncate max-w-[260px]">
                              {e.genericSalt} • {e.manufacturer}
                            </div>
                          </td>
                          <td className="px-3 py-2.5 font-mono text-mineral-muted">
                            HSN {e.hsnCode} ({e.gstRate}%)
                          </td>
                          <td className="px-3 py-2.5 text-right">
                            <StatusBadge label="Not stocked" tone="neutral" />
                          </td>
                          <td className="px-3 py-2.5 text-right font-bold tabular-nums text-mineral-muted">
                            ~{formatINR(e.indicativeMrp || 50)}
                          </td>
                          <td className="px-4 py-2.5 text-right">
                            <button
                              type="button"
                              onClick={() => {
                                setQuickStockEntry(e);
                                setQsMrp(String(e.indicativeMrp || 50));
                                setQsQty('20');
                                setQsBatchNo(`BAT-${String(now).slice(-4)}`);
                              }}
                              className="inline-flex items-center gap-1 rounded-lg border border-mineral-outline bg-white px-2.5 py-1.5 text-xs font-bold text-mineral-ink hover:border-mineral-primary"
                            >
                              <Sparkles className="h-3.5 w-3.5 text-mineral-primary" /> Stock &amp; Add
                            </button>
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              )}
            </div>
          </MineralCard>

          {/* Quick Re-print Previous Bills */}
          {sales.length > 0 ? (
            <MineralCard className="p-4">
              <div className="flex items-center justify-between mb-2.5">
                <div className="text-xs font-extrabold uppercase tracking-wide text-mineral-muted">
                  Quick Invoice Reprint
                </div>
                <span className="text-[11px] text-mineral-muted">Click any recent bill to print / save PDF</span>
              </div>
              <div className="flex flex-wrap gap-2">
                {sales.slice(0, 6).map((s) => {
                  const due = cleanMoney(Math.max(0, s.totalAmount - s.amountPaid));
                  return (
                    <div key={s.id} className="inline-flex items-center gap-1">
                      <button
                        type="button"
                        onClick={() => onOpenSaleInvoice(s)}
                        className={secondaryBtnClass}
                      >
                        <Printer className="h-3.5 w-3.5 text-mineral-primary" />
                        <span className="font-mono font-bold">{s.invoiceNumber}</span>
                        <span>• {formatINR(s.totalAmount, false)}</span>
                        {s.status === 'COMPLETED' && due > 0.01 ? (
                          <span className="rounded bg-amber-100 px-1.5 py-0.5 text-[10px] font-extrabold text-amber-800">
                            Due {formatINR(due, false)}
                          </span>
                        ) : null}
                      </button>
                      {s.status === 'COMPLETED' && due > 0.01 && onCollectSaleDue ? (
                        <button
                          type="button"
                          onClick={() => onCollectSaleDue(s)}
                          title={`Collect Due from ${s.customerName}`}
                          className="inline-flex items-center gap-1 rounded-xl border border-amber-500/40 bg-amber-50 px-2.5 py-2 text-xs font-extrabold text-amber-800 hover:bg-amber-100"
                        >
                          <IndianRupee className="h-3 w-3" /> Collect
                        </button>
                      ) : null}
                    </div>
                  );
                })}
              </div>
            </MineralCard>
          ) : null}
        </div>

        {/* Right: Active Bill Cart & Checkout */}
        <MineralCard className="xl:col-span-5 p-5 space-y-4 sticky top-16">
          <div className="flex items-center justify-between border-b border-mineral-outline-subtle pb-3">
            <div className="flex items-center gap-2">
              <ReceiptIndianRupee className="h-5 w-5 text-mineral-primary" />
              <h2 className="text-base font-extrabold text-mineral-ink">
                Current Bill ({cart.reduce((s, c) => s + c.quantity, 0)} qty)
              </h2>
            </div>
            <div className="flex items-center gap-2">
              <KbdHint keys="F8 Complete" />
              {cart.length > 0 ? (
                <button
                  type="button"
                  onClick={() => setCart([])}
                  className="text-xs font-bold text-mineral-error hover:underline"
                >
                  Clear Cart
                </button>
              ) : null}
            </div>
          </div>

          {/* Tax Mode Switcher */}
          <div className="grid grid-cols-3 gap-1.5 rounded-xl border border-mineral-outline bg-mineral-well p-1">
            {(
              [
                ['INTRA_STATE', 'CGST + SGST'],
                ['INTER_STATE', 'IGST'],
                ['NO_GST', 'GST Off'],
              ] as const
            ).map(([code, label]) => (
              <button
                key={code}
                type="button"
                onClick={() => setTaxType(code)}
                className={`rounded-lg py-1.5 text-xs font-bold transition ${
                  taxType === code ? 'bg-mineral-primary text-white shadow-sm' : 'text-mineral-muted'
                }`}
              >
                {label}
              </button>
            ))}
          </div>

          {/* Customer Selector */}
          <div className="grid grid-cols-2 gap-2.5">
            <div className={!selectedCustomerId ? '' : 'col-span-2'}>
              <label className={labelClass}>Customer</label>
              <select
                value={selectedCustomerId}
                onChange={(e) => {
                  const id = e.target.value;
                  setSelectedCustomerId(id);
                  const cust = customers.find((c) => c.id === id);
                  if (cust?.placeOfSupply) setPlaceOfSupply(cust.placeOfSupply);
                }}
                className={inputClass}
              >
                <option value="">Walk-in Customer</option>
                {customers.map((c) => (
                  <option key={c.id} value={c.id}>
                    {c.name} {c.balance > 0 ? `(Due ₹${c.balance})` : ''}
                  </option>
                ))}
              </select>
            </div>
            {!selectedCustomerId ? (
              <>
                <div>
                  <label className={labelClass}>Patient Name (Optional)</label>
                  <input
                    value={walkInName}
                    onChange={(e) => setWalkInName(e.target.value)}
                    placeholder="Walk-in Customer"
                    className={inputClass}
                  />
                </div>
                <div className="col-span-2">
                  <label className={labelClass}>Walk-in Phone (Optional — helps track Dues)</label>
                  <input
                    type="tel"
                    inputMode="tel"
                    value={walkInPhone}
                    onChange={(e) => setWalkInPhone(e.target.value)}
                    placeholder="10-digit mobile for Dues follow-up"
                    className={inputClass}
                  />
                </div>
              </>
            ) : null}
          </div>

          {selectedCustomerId ? (
            (() => {
              const selCust = customers.find((c) => c.id === selectedCustomerId);
              if (!selCust || selCust.balance <= 0.01) return null;
              return (
                <div className="rounded-xl border border-amber-500/35 bg-amber-50 px-3 py-1.5 text-[11px] font-bold text-amber-800">
                  Existing Khata Balance: {formatINR(selCust.balance)}
                </div>
              );
            })()
          ) : null}

          <div>
            <label className={labelClass}>Place of Supply (Optional)</label>
            <input
              value={placeOfSupply}
              onChange={(e) => setPlaceOfSupply(e.target.value)}
              placeholder="e.g. Maharashtra (27)"
              className={inputClass}
            />
          </div>

          <div>
            <label className={labelClass}>Payment Mode (Select Dues for Credit / Khata)</label>
            <div className="grid grid-cols-4 gap-1.5">
              {['Cash', 'UPI', 'Card', 'Dues'].map((m) => (
                <button
                  key={m}
                  type="button"
                  onClick={() => {
                    setPaymentMethod(m);
                    if (m === 'Dues') setAmountPaidInput('0');
                    else if (amountPaidInput === '0') setAmountPaidInput('');
                  }}
                  className={`rounded-xl border py-1.5 text-xs font-bold transition ${
                    paymentMethod === m
                      ? m === 'Dues'
                        ? 'border-amber-600 bg-amber-50 text-amber-800'
                        : 'border-mineral-primary bg-mineral-primary-container text-mineral-on-primary-container'
                      : 'border-mineral-outline bg-white text-mineral-muted hover:bg-mineral-well'
                  }`}
                >
                  {m}
                </button>
              ))}
            </div>
          </div>

          {/* Cart Items */}
          <div className="space-y-2 max-h-64 overflow-y-auto pr-1">
            {cart.length === 0 ? (
              <div className="rounded-xl border border-dashed border-mineral-outline bg-mineral-well/60 p-6 text-center text-xs text-mineral-muted">
                Click &ldquo;Add&rdquo; or press <span className="font-mono font-bold">Enter</span> on a medicine to
                start billing.
              </div>
            ) : (
              cart.map((row) => {
                const rawGross = row.price * row.quantity;
                const netLine = rawGross * (1 - (row.discountPercent || 0) / 100);
                return (
                  <div
                    key={row.key}
                    className="flex items-center justify-between gap-2 rounded-xl border border-mineral-outline-subtle bg-mineral-well/65 p-2.5"
                  >
                    <div className="min-w-0 flex-1">
                      <div className="truncate text-xs font-extrabold text-mineral-ink">{row.productName}</div>
                      <div className="text-[11px] text-mineral-muted tabular-nums flex flex-wrap items-center gap-x-1.5">
                        <span>{row.batchNumber} • {formatINR(row.price)}</span>
                        <label className="inline-flex items-center gap-1">
                          <span>Disc%</span>
                          <input
                            type="number"
                            min={0}
                            max={100}
                            step="0.5"
                            value={row.discountPercent}
                            onChange={(e) => {
                              const d = Math.max(0, Math.min(100, Number(e.target.value) || 0));
                              setCart((prev) => prev.map((r) => (r.key === row.key ? { ...r, discountPercent: d } : r)));
                            }}
                            className="w-12 rounded border border-mineral-outline bg-white px-1 py-0.5 text-center text-[10px] font-bold"
                          />
                        </label>
                        <span>= <strong className="text-mineral-ink">{formatINR(netLine)}</strong></span>
                      </div>
                    </div>
                    <div className="flex items-center gap-1">
                      <QtyStepperInput
                        compact
                        min={1}
                        max={row.maxStock}
                        value={row.quantity}
                        ariaLabel={`Quantity for ${row.productName}`}
                        onBelowMin={() => setCart((prev) => prev.filter((r) => r.key !== row.key))}
                        onChange={(qty) =>
                          setCart((prev) => prev.map((r) => (r.key === row.key ? { ...r, quantity: qty } : r)))
                        }
                      />
                      <button
                        type="button"
                        onClick={() => setCart((prev) => prev.filter((r) => r.key !== row.key))}
                        className="ml-0.5 flex h-7 w-7 items-center justify-center rounded-lg text-mineral-error hover:bg-mineral-error-bg"
                      >
                        <Trash2 className="h-3.5 w-3.5" />
                      </button>
                    </div>
                  </div>
                );
              })
            )}
          </div>

          {/* Totals Summary */}
          <div className="rounded-xl border border-mineral-outline bg-mineral-well p-3.5 space-y-1.5 text-xs">
            <div className="flex justify-between text-mineral-muted">
              <span>Taxable Value</span>
              <span className="font-semibold tabular-nums">{formatINR(cartSummary.taxableTotal)}</span>
            </div>
            {cartSummary.totalDiscount > 0 ? (
              <div className="flex justify-between text-mineral-success">
                <span>Discount Applied</span>
                <span className="font-semibold tabular-nums">-{formatINR(cartSummary.totalDiscount)}</span>
              </div>
            ) : null}
            {taxType === 'INTRA_STATE' ? (
              <div className="flex justify-between text-mineral-muted">
                <span>CGST + SGST</span>
                <span className="font-semibold tabular-nums">
                  {formatINR(cartSummary.cgstTotal)} + {formatINR(cartSummary.sgstTotal)}
                </span>
              </div>
            ) : taxType === 'INTER_STATE' ? (
              <div className="flex justify-between text-mineral-muted">
                <span>IGST</span>
                <span className="font-semibold tabular-nums">{formatINR(cartSummary.igstTotal)}</span>
              </div>
            ) : null}
            <div className="flex justify-between border-t border-mineral-outline-subtle pt-1.5 text-base font-extrabold text-mineral-ink">
              <span>Grand Total</span>
              <span className="tabular-nums text-mineral-primary">{formatINR(cartSummary.grossTotal)}</span>
            </div>
          </div>

          <div className="space-y-1.5">
            <div className="flex items-center justify-between gap-2">
              <label className={`${labelClass} mb-0`}>
                Amount Received (₹) {paymentMethod === 'Dues' ? '(Khata partial)' : ''}
              </label>
              <div className="flex gap-1">
                <button
                  type="button"
                  onClick={() => setAmountPaidInput(cartSummary.grossTotal > 0 ? String(cartSummary.grossTotal) : '')}
                  className="rounded-md border border-mineral-outline bg-mineral-well px-2 py-0.5 text-[10px] font-bold text-mineral-ink hover:border-mineral-primary"
                >
                  Exact
                </button>
                <button
                  type="button"
                  onClick={() => setAmountPaidInput('0')}
                  className="rounded-md border border-mineral-outline bg-mineral-well px-2 py-0.5 text-[10px] font-bold text-mineral-ink hover:border-mineral-primary"
                >
                  ₹0 Due
                </button>
              </div>
            </div>
            <input
              type="number"
              step="0.01"
              min="0"
              value={amountPaidInput}
              onChange={(e) => setAmountPaidInput(e.target.value)}
              placeholder={
                paymentMethod === 'Dues'
                  ? '0 (Full Dues)'
                  : cartSummary.grossTotal > 0
                    ? String(cartSummary.grossTotal)
                    : '0.00'
              }
              className={inputClass}
            />
            {cart.length > 0 && cartSummary.grossTotal - effectivePaid > 0.01 ? (
              <div className="rounded-xl border border-amber-500/35 bg-amber-50 px-3 py-2 text-[11px] font-bold text-amber-800">
                Due {formatINR(cartSummary.grossTotal - effectivePaid)} will be recorded in{' '}
                {(customers.find((c) => c.id === selectedCustomerId)?.name || walkInName.trim() || 'Walk-in Customer')} Khata
                {!selectedCustomerId ? ' (auto-linked account)' : ''}.
              </div>
            ) : null}
          </div>

          <button
            type="button"
            disabled={cart.length === 0 || submitting}
            onClick={handleCheckout}
            className={`${primaryBtnClass} w-full py-3.5 text-base`}
          >
            {submitting ? <Loader2 className="h-5 w-5 animate-spin" /> : <CheckCircle2 className="h-5 w-5" />}
            Complete Bill • {formatINR(cartSummary.grossTotal)}
          </button>
        </MineralCard>
      </div>

      {/* Quick Stock Dictionary Modal */}
      <Modal
        open={Boolean(quickStockEntry)}
        onClose={() => setQuickStockEntry(null)}
        title={`Stock & Bill: ${quickStockEntry?.brandName || ''}`}
        subtitle={`${quickStockEntry?.genericSalt || ''} • HSN ${quickStockEntry?.hsnCode || '3004'}`}
      >
        <form onSubmit={handleQuickStockConfirm} className="space-y-4">
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className={labelClass}>Selling Price / MRP (₹)</label>
              <input
                type="number"
                step="0.01"
                required
                value={qsMrp}
                onChange={(e) => setQsMrp(e.target.value)}
                className={inputClass}
              />
            </div>
            <div>
              <label className={labelClass}>Opening Qty (+/- or type)</label>
              <QtyStepperInput
                min={1}
                value={Math.max(1, Math.trunc(Number(qsQty) || 20))}
                ariaLabel="Opening quantity"
                onChange={(val) => setQsQty(String(val))}
              />
            </div>
          </div>
          <div>
            <label className={labelClass}>Batch Number</label>
            <input value={qsBatchNo} onChange={(e) => setQsBatchNo(e.target.value)} className={inputClass} />
          </div>
          <div className="flex justify-end gap-2">
            <button type="button" onClick={() => setQuickStockEntry(null)} className={secondaryBtnClass}>
              Cancel
            </button>
            <button type="submit" disabled={qsSaving} className={primaryBtnClass}>
              {qsSaving ? <Loader2 className="h-4 w-4 animate-spin" /> : null}
              Save Stock &amp; Add to Bill
            </button>
          </div>
        </form>
      </Modal>
    </div>
  );
};
