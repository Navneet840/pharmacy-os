import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  Search,
  Plus,
  Minus,
  Trash2,
  Printer,
  CheckCircle2,
  Sparkles,
  Loader2,
  ReceiptIndianRupee,
} from 'lucide-react';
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
import { cleanMoney, formatDate, formatDateTime, formatINR, friendlyErrorMessage } from '../lib/security';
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
  batchId: string;
  batchNumber: string;
  hsnCode: string;
  gstRate: number;
  price: number;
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
  onNotify: (msg: string, isError?: boolean) => void;
}

export const BillingPosPage: React.FC<BillingPosPageProps> = ({
  tenantId,
  settings,
  products,
  batches,
  customers,
  sales,
  onNotify,
}) => {
  const [dictionary, setDictionary] = useState<DictionaryMedicine[]>([]);
  const [query, setQuery] = useState('');
  const [cart, setCart] = useState<CartRow[]>([]);
  const [taxType, setTaxType] = useState<GstTaxType>(settings.gstEnabled ? 'INTRA_STATE' : 'NO_GST');
  const [selectedCustomerId, setSelectedCustomerId] = useState('');
  const [walkInName, setWalkInName] = useState('Walk-in Customer');
  const [paymentMethod, setPaymentMethod] = useState('Cash');
  const [amountPaidInput, setAmountPaidInput] = useState('');
  const [submitting, setSubmitting] = useState(false);

  // Quick-stock modal when tapping a Dictionary medicine not yet stocked
  const [quickStockEntry, setQuickStockEntry] = useState<DictionaryMedicine | null>(null);
  const [qsQty, setQsQty] = useState('20');
  const [qsMrp, setQsMrp] = useState('');
  const [qsBatchNo, setQsBatchNo] = useState('BAT-01');
  const [qsSaving, setQsSaving] = useState(false);

  // Printable Receipt modal
  const [receiptSale, setReceiptSale] = useState<Sale | null>(null);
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
          batchId: batch.id,
          batchNumber: batch.batchNumber,
          hsnCode: product.hsnCode || '3004',
          gstRate: product.taxRate ?? settings.taxRate ?? 12,
          price,
          quantity: 1,
          maxStock: batch.quantity,
        },
      ];
    });
  };

  const cartSummary = useMemo(() => {
    const lines = cart.map((c) =>
      calculateInclusiveLine(cleanMoney(c.price * c.quantity), c.gstRate, c.quantity, c.hsnCode, taxType),
    );
    return summarizeGstLines(lines, taxType);
  }, [cart, taxType]);

  const effectivePaid = useMemo(() => {
    if (paymentMethod === 'Dues') return cleanMoney(Number(amountPaidInput || 0));
    if (amountPaidInput.trim() === '') return cartSummary.grossTotal;
    return cleanMoney(Number(amountPaidInput || 0));
  }, [amountPaidInput, cartSummary.grossTotal, paymentMethod]);

  const handleCheckout = async () => {
    if (cart.length === 0 || submitting) return;
    setSubmitting(true);
    try {
      const cust = customers.find((c) => c.id === selectedCustomerId);
      const customerName = cust?.name || walkInName.trim() || 'Walk-in Customer';
      const result = await createSaleBill({
        tenantId,
        customerId: cust?.id,
        customerName,
        items: cart.map((c) => ({
          batchId: c.batchId,
          batchNumber: c.batchNumber,
          productId: c.productId,
          productName: c.productName,
          hsnCode: c.hsnCode,
          gstRate: c.gstRate,
          quantity: c.quantity,
          price: c.price,
        })),
        paymentMethod,
        amountPaid: effectivePaid,
        taxType,
        invoicePrefix: settings.invoicePrefix,
      });

      const syntheticSale: Sale = {
        id: result.saleId,
        invoiceNumber: result.invoiceNumber,
        customerId: cust?.id || '',
        customerName,
        taxType,
        taxableAmount: cartSummary.taxableTotal,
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
          const bd = calculateInclusiveLine(c.price * c.quantity, c.gstRate, c.quantity, c.hsnCode, taxType);
          return {
            id: `${idx}`,
            batchId: c.batchId,
            batchNumber: c.batchNumber,
            productId: c.productId,
            productName: c.productName,
            hsnCode: bd.hsnCode,
            gstRate: bd.gstRate,
            quantity: c.quantity,
            price: c.price,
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
      setReceiptSale(syntheticSale);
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
      if (quickStockEntry || receiptSale) return;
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
  }, [quickStockEntry, receiptSale]);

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
      const batchId = await createBatchRecord({
        tenantId,
        productId,
        batchNumber: qsBatchNo.trim() || 'BAT-01',
        expiryDate: Date.now() + 365 * DAY_MS,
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
          batchId,
          batchNumber: qsBatchNo.trim() || 'BAT-01',
          hsnCode: quickStockEntry.hsnCode || '3004',
          gstRate: quickStockEntry.gstRate ?? 12,
          price: cleanMoney(mrp),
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
                {sales.slice(0, 6).map((s) => (
                  <button
                    key={s.id}
                    type="button"
                    onClick={() => setReceiptSale(s)}
                    className={secondaryBtnClass}
                  >
                    <Printer className="h-3.5 w-3.5 text-mineral-primary" />
                    <span className="font-mono font-bold">{s.invoiceNumber}</span>
                    <span>• {formatINR(s.totalAmount, false)}</span>
                  </button>
                ))}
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
            <div>
              <label className={labelClass}>Customer</label>
              <select
                value={selectedCustomerId}
                onChange={(e) => setSelectedCustomerId(e.target.value)}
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
              <div>
                <label className={labelClass}>Patient Name</label>
                <input
                  value={walkInName}
                  onChange={(e) => setWalkInName(e.target.value)}
                  className={inputClass}
                />
              </div>
            ) : (
              <div>
                <label className={labelClass}>Payment Mode</label>
                <select value={paymentMethod} onChange={(e) => setPaymentMethod(e.target.value)} className={inputClass}>
                  <option>Cash</option>
                  <option>UPI</option>
                  <option>Card</option>
                  <option>Dues</option>
                </select>
              </div>
            )}
          </div>

          {!selectedCustomerId ? (
            <div className="grid grid-cols-4 gap-1.5">
              {['Cash', 'UPI', 'Card', 'Dues'].map((m) => (
                <button
                  key={m}
                  type="button"
                  onClick={() => setPaymentMethod(m)}
                  className={`rounded-xl border py-1.5 text-xs font-bold transition ${
                    paymentMethod === m
                      ? 'border-mineral-primary bg-mineral-primary-container text-mineral-on-primary-container'
                      : 'border-mineral-outline bg-white text-mineral-muted hover:bg-mineral-well'
                  }`}
                >
                  {m}
                </button>
              ))}
            </div>
          ) : null}

          {/* Cart Items */}
          <div className="space-y-2 max-h-64 overflow-y-auto pr-1">
            {cart.length === 0 ? (
              <div className="rounded-xl border border-dashed border-mineral-outline bg-mineral-well/60 p-6 text-center text-xs text-mineral-muted">
                Click &ldquo;Add&rdquo; or press <span className="font-mono font-bold">Enter</span> on a medicine to
                start billing.
              </div>
            ) : (
              cart.map((row) => (
                <div
                  key={row.key}
                  className="flex items-center justify-between gap-2 rounded-xl border border-mineral-outline-subtle bg-mineral-well/65 p-2.5"
                >
                  <div className="min-w-0 flex-1">
                    <div className="truncate text-xs font-extrabold text-mineral-ink">{row.productName}</div>
                    <div className="text-[11px] text-mineral-muted tabular-nums">
                      {row.batchNumber} • {formatINR(row.price)} ={' '}
                      <span className="font-bold text-mineral-ink">{formatINR(row.price * row.quantity)}</span>
                    </div>
                  </div>
                  <div className="flex items-center gap-1">
                    <button
                      type="button"
                      onClick={() =>
                        setCart((prev) =>
                          prev
                            .map((r) => (r.key === row.key ? { ...r, quantity: r.quantity - 1 } : r))
                            .filter((r) => r.quantity > 0),
                        )
                      }
                      className="flex h-7 w-7 items-center justify-center rounded-lg border border-mineral-outline bg-white hover:bg-mineral-well"
                    >
                      <Minus className="h-3.5 w-3.5" />
                    </button>
                    <input
                      type="number"
                      min={1}
                      max={row.maxStock}
                      value={row.quantity}
                      onChange={(e) => {
                        const val = Math.max(1, Math.min(row.maxStock, Math.trunc(Number(e.target.value) || 1)));
                        setCart((prev) => prev.map((r) => (r.key === row.key ? { ...r, quantity: val } : r)));
                      }}
                      className="w-11 rounded-lg border border-mineral-outline bg-white py-1 text-center text-xs font-bold tabular-nums focus:border-mineral-primary focus:outline-none"
                    />
                    <button
                      type="button"
                      onClick={() =>
                        setCart((prev) =>
                          prev.map((r) =>
                            r.key === row.key ? { ...r, quantity: Math.min(r.maxStock, r.quantity + 1) } : r,
                          ),
                        )
                      }
                      className="flex h-7 w-7 items-center justify-center rounded-lg border border-mineral-outline bg-white hover:bg-mineral-well"
                    >
                      <Plus className="h-3.5 w-3.5" />
                    </button>
                    <button
                      type="button"
                      onClick={() => setCart((prev) => prev.filter((r) => r.key !== row.key))}
                      className="ml-0.5 flex h-7 w-7 items-center justify-center rounded-lg text-mineral-error hover:bg-mineral-error-bg"
                    >
                      <Trash2 className="h-3.5 w-3.5" />
                    </button>
                  </div>
                </div>
              ))
            )}
          </div>

          {/* Totals Summary */}
          <div className="rounded-xl border border-mineral-outline bg-mineral-well p-3.5 space-y-1.5 text-xs">
            <div className="flex justify-between text-mineral-muted">
              <span>Taxable Value</span>
              <span className="font-semibold tabular-nums">{formatINR(cartSummary.taxableTotal)}</span>
            </div>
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
              placeholder={cartSummary.grossTotal > 0 ? String(cartSummary.grossTotal) : '0.00'}
              className={inputClass}
            />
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
              <label className={labelClass}>Opening Qty</label>
              <input
                type="number"
                min="1"
                required
                value={qsQty}
                onChange={(e) => setQsQty(e.target.value)}
                className={inputClass}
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

      {/* Printable GST Invoice Modal */}
      <Modal
        open={Boolean(receiptSale)}
        onClose={() => setReceiptSale(null)}
        title={`GST Invoice ${receiptSale?.invoiceNumber || ''}`}
        maxWidth="max-w-2xl"
      >
        {receiptSale ? (
          <div className="space-y-4">
            <div className="rounded-xl border border-mineral-outline p-5 bg-white text-black space-y-4">
              <div className="flex flex-wrap justify-between gap-2 border-b border-gray-200 pb-3">
                <div>
                  <div className="text-lg font-extrabold">{settings.storeName}</div>
                  {settings.legalName ? <div className="text-xs text-gray-600">{settings.legalName}</div> : null}
                  {settings.address ? <div className="text-xs text-gray-600">{settings.address}</div> : null}
                  <div className="text-xs text-gray-600">
                    {settings.phone ? `Ph: ${settings.phone} ` : ''}
                    {settings.gstin ? `• GSTIN: ${settings.gstin}` : ''}
                  </div>
                </div>
                <div className="text-right text-xs">
                  <div className="font-mono font-bold text-sm">{receiptSale.invoiceNumber}</div>
                  <div>{formatDateTime(receiptSale.timestamp)}</div>
                  <div className="font-semibold mt-1">Customer: {receiptSale.customerName}</div>
                  <div>Mode: {receiptSale.paymentMethod}</div>
                </div>
              </div>

              <table className="w-full text-xs">
                <thead>
                  <tr className="border-b border-gray-300 text-left font-bold">
                    <th className="py-1.5">Medicine</th>
                    <th className="py-1.5">HSN</th>
                    <th className="py-1.5 text-right">Qty</th>
                    <th className="py-1.5 text-right">Rate</th>
                    <th className="py-1.5 text-right">GST%</th>
                    <th className="py-1.5 text-right">Amount</th>
                  </tr>
                </thead>
                <tbody>
                  {receiptSale.items.map((it) => (
                    <tr key={it.id} className="border-b border-gray-100">
                      <td className="py-1.5">
                        <div className="font-semibold">{it.productName}</div>
                        {it.batchNumber ? <div className="text-[10px] text-gray-500">Batch: {it.batchNumber}</div> : null}
                      </td>
                      <td className="py-1.5 font-mono">{it.hsnCode || '3004'}</td>
                      <td className="py-1.5 text-right tabular-nums">{it.quantity}</td>
                      <td className="py-1.5 text-right tabular-nums">{formatINR(it.price)}</td>
                      <td className="py-1.5 text-right tabular-nums">{it.gstRate}%</td>
                      <td className="py-1.5 text-right font-semibold tabular-nums">{formatINR(it.subtotal)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>

              <div className="flex justify-end">
                <div className="w-64 space-y-1 text-xs">
                  <div className="flex justify-between">
                    <span>Taxable Total</span>
                    <span className="tabular-nums">{formatINR(receiptSale.taxableAmount)}</span>
                  </div>
                  {receiptSale.igstAmount > 0 ? (
                    <div className="flex justify-between">
                      <span>IGST</span>
                      <span className="tabular-nums">{formatINR(receiptSale.igstAmount)}</span>
                    </div>
                  ) : (
                    <>
                      <div className="flex justify-between">
                        <span>CGST</span>
                        <span className="tabular-nums">{formatINR(receiptSale.cgstAmount)}</span>
                      </div>
                      <div className="flex justify-between">
                        <span>SGST</span>
                        <span className="tabular-nums">{formatINR(receiptSale.sgstAmount)}</span>
                      </div>
                    </>
                  )}
                  <div className="flex justify-between border-t border-gray-300 pt-1 text-sm font-extrabold">
                    <span>Total Paid ({receiptSale.paymentMethod})</span>
                    <span className="tabular-nums">{formatINR(receiptSale.totalAmount)}</span>
                  </div>
                </div>
              </div>
            </div>

            <div className="flex justify-end gap-2 no-print">
              <button type="button" onClick={() => setReceiptSale(null)} className={secondaryBtnClass}>
                Close
              </button>
              <button type="button" onClick={() => window.print()} className={primaryBtnClass}>
                <Printer className="h-4 w-4" /> Print / Save PDF
              </button>
            </div>
          </div>
        ) : null}
      </Modal>
    </div>
  );
};
