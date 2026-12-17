import React, { useEffect, useMemo, useState } from 'react';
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
  MineralCard,
  Modal,
  StatusBadge,
  inputClass,
  labelClass,
  primaryBtnClass,
  secondaryBtnClass,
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
        .slice(0, 12)
        .map((p) => ({
          kind: 'STORE' as const,
          product: p,
          score: 0,
          displayName: p.name,
          matchHint: 'In Stock',
        }));
    }
    return searchForCounter(dictionary, products, batches, query, 16);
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
        {/* Left: Medicine Counter Search */}
        <div className="xl:col-span-7 space-y-4">
          <MineralCard className="p-4 space-y-3">
            <div className="relative">
              <Search className="absolute left-3.5 top-3 h-4 w-4 text-mineral-muted" />
              <input
                type="text"
                value={query}
                onChange={(e) => setQuery(e.target.value)}
                placeholder="Search brand, salt, HSN, batch or 250k+ Indian medicine catalog..."
                className="w-full rounded-xl border border-mineral-outline bg-mineral-well/60 pl-10 pr-4 py-2.5 text-sm font-medium text-mineral-ink focus:border-mineral-primary focus:bg-white focus:outline-none"
              />
            </div>

            <div className="space-y-2 max-h-[520px] overflow-y-auto pr-1">
              {searchResults.map((hit) => {
                if (hit.kind === 'STORE') {
                  const p = hit.product;
                  const pBatches = batchesByProduct.get(p.id) || [];
                  const firstBatch = pBatches[0];
                  const price = firstBatch?.sellingPrice || p.sellingPrice;
                  return (
                    <div
                      key={`store-${p.id}`}
                      className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-mineral-outline bg-white p-3 hover:border-mineral-primary/50"
                    >
                      <div className="min-w-0 flex-1">
                        <div className="flex flex-wrap items-center gap-2">
                          <span className="text-sm font-extrabold text-mineral-ink">{p.name}</span>
                          <StatusBadge
                            label={p.totalStock > 0 ? `${p.totalStock} in stock` : 'Out of Stock'}
                            tone={p.totalStock > 0 ? 'success' : 'error'}
                          />
                          <StatusBadge label={`GST ${p.taxRate}%`} tone="neutral" />
                        </div>
                        <div className="mt-0.5 text-xs text-mineral-muted truncate">
                          {p.genericName || p.category} • HSN {p.hsnCode || '3004'}
                          {firstBatch ? ` • FEFO Batch ${firstBatch.batchNumber} (Exp ${formatDate(firstBatch.expiryDate)})` : ''}
                        </div>
                      </div>

                      <div className="flex items-center gap-2.5">
                        <div className="text-right">
                          <div className="text-sm font-extrabold tabular-nums text-mineral-ink">{formatINR(price)}</div>
                          <div className="text-[11px] text-mineral-muted">per {p.unit}</div>
                        </div>
                        <button
                          type="button"
                          disabled={p.totalStock <= 0}
                          onClick={() => addProductToCart(p, firstBatch)}
                          className={primaryBtnClass}
                        >
                          <Plus className="h-4 w-4" /> Add
                        </button>
                      </div>
                    </div>
                  );
                }

                const e = hit.entry;
                return (
                  <div
                    key={`dict-${e.brandName}-${e.manufacturer}`}
                    className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-dashed border-mineral-outline-strong bg-mineral-well/65 p-3"
                  >
                    <div className="min-w-0 flex-1">
                      <div className="flex flex-wrap items-center gap-2">
                        <span className="text-sm font-bold text-mineral-ink">{e.brandName}</span>
                        <StatusBadge label="Catalog" tone="billing" />
                        <StatusBadge label={hit.matchHint} tone="neutral" />
                      </div>
                      <div className="mt-0.5 text-xs text-mineral-muted truncate">
                        {e.genericSalt} • {e.manufacturer} • HSN {e.hsnCode} ({e.gstRate}% GST)
                      </div>
                    </div>
                    <button
                      type="button"
                      onClick={() => {
                        setQuickStockEntry(e);
                        setQsMrp(String(e.indicativeMrp || 50));
                        setQsQty('20');
                        setQsBatchNo(`BAT-${String(now).slice(-4)}`);
                      }}
                      className={secondaryBtnClass}
                    >
                      <Sparkles className="h-3.5 w-3.5 text-mineral-primary" /> Stock &amp; Add
                    </button>
                  </div>
                );
              })}

              {searchResults.length === 0 ? (
                <div className="rounded-xl border border-mineral-outline-subtle bg-mineral-well p-8 text-center text-xs text-mineral-muted">
                  No matching medicines found. Try typing generic salt or brand prefix.
                </div>
              ) : null}
            </div>
          </MineralCard>

          {/* Quick Re-print Previous Bills */}
          {sales.length > 0 ? (
            <MineralCard className="p-4">
              <div className="text-xs font-extrabold uppercase tracking-wide text-mineral-muted mb-2.5">
                Quick Invoice Reprint
              </div>
              <div className="flex flex-wrap gap-2">
                {sales.slice(0, 5).map((s) => (
                  <button
                    key={s.id}
                    type="button"
                    onClick={() => setReceiptSale(s)}
                    className={secondaryBtnClass}
                  >
                    <Printer className="h-3.5 w-3.5 text-mineral-primary" />
                    {s.invoiceNumber} • {formatINR(s.totalAmount, false)}
                  </button>
                ))}
              </div>
            </MineralCard>
          ) : null}
        </div>

        {/* Right: Active Bill Cart & Checkout */}
        <MineralCard className="xl:col-span-5 p-5 space-y-4 sticky top-20">
          <div className="flex items-center justify-between border-b border-mineral-outline-subtle pb-3">
            <div className="flex items-center gap-2">
              <ReceiptIndianRupee className="h-5 w-5 text-mineral-primary" />
              <h2 className="text-base font-extrabold text-mineral-ink">Current Bill ({cart.length})</h2>
            </div>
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
                  className={`rounded-xl border py-1.5 text-xs font-bold ${
                    paymentMethod === m
                      ? 'border-mineral-primary bg-mineral-primary-container text-mineral-on-primary-container'
                      : 'border-mineral-outline bg-white text-mineral-muted'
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
                Tap &ldquo;Add&rdquo; on any medicine to start billing. FEFO batch is picked automatically.
              </div>
            ) : (
              cart.map((row) => (
                <div
                  key={row.key}
                  className="flex items-center justify-between gap-2 rounded-xl border border-mineral-outline-subtle bg-mineral-well/55 p-2.5"
                >
                  <div className="min-w-0 flex-1">
                    <div className="truncate text-xs font-extrabold text-mineral-ink">{row.productName}</div>
                    <div className="text-[11px] text-mineral-muted">
                      {row.batchNumber} • {formatINR(row.price)} × {row.quantity}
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
                      className="flex h-7 w-7 items-center justify-center rounded-lg border border-mineral-outline bg-white"
                    >
                      <Minus className="h-3.5 w-3.5" />
                    </button>
                    <span className="w-7 text-center text-xs font-bold tabular-nums">{row.quantity}</span>
                    <button
                      type="button"
                      onClick={() =>
                        setCart((prev) =>
                          prev.map((r) =>
                            r.key === row.key ? { ...r, quantity: Math.min(r.maxStock, r.quantity + 1) } : r,
                          ),
                        )
                      }
                      className="flex h-7 w-7 items-center justify-center rounded-lg border border-mineral-outline bg-white"
                    >
                      <Plus className="h-3.5 w-3.5" />
                    </button>
                    <button
                      type="button"
                      onClick={() => setCart((prev) => prev.filter((r) => r.key !== row.key))}
                      className="ml-1 flex h-7 w-7 items-center justify-center rounded-lg text-mineral-error hover:bg-mineral-error-bg"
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

          <div>
            <label className={labelClass}>
              Amount Received (₹) {paymentMethod === 'Dues' ? '(Added to Customer Khata if partial)' : ''}
            </label>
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
