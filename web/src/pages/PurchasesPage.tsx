import React, { useMemo, useState } from 'react';
import { Plus, Trash2, CheckCircle2, Loader2 } from 'lucide-react';
import { calculateInclusiveLine, summarizeGstLines, type GstTaxType } from '../lib/gstEngine';
import { cleanMoney, formatDate, formatINR, friendlyErrorMessage } from '../lib/security';
import { createPurchaseBill } from '../services/pharmacyRepo';
import { DAY_MS, type Product, type Purchase, type Supplier } from '../types/models';
import {
  MineralCard,
  StatusBadge,
  inputClass,
  labelClass,
  primaryBtnClass,
  tableBodyRowClass,
  tableHeadRowClass,
} from '../components/UiPrimitives';

interface DraftPurchaseLine {
  productId: string;
  productName: string;
  hsnCode: string;
  gstRate: number;
  batchNumber: string;
  expiryDateStr: string;
  quantity: number;
  purchasePrice: number;
  sellingPrice: number;
}

interface PurchasesPageProps {
  tenantId: string;
  products: Product[];
  suppliers: Supplier[];
  purchases: Purchase[];
  onNotify: (msg: string, isError?: boolean) => void;
}

export const PurchasesPage: React.FC<PurchasesPageProps> = ({
  tenantId,
  products,
  suppliers,
  purchases,
  onNotify,
}) => {
  const [supplierId, setSupplierId] = useState('');
  const [supplierName, setSupplierName] = useState('');
  const [invoiceNumber, setInvoiceNumber] = useState('');
  const [taxType, setTaxType] = useState<GstTaxType>('INTRA_STATE');
  const [paymentMethod, setPaymentMethod] = useState('Bank Transfer');
  const [amountPaid, setAmountPaid] = useState('');
  const [lines, setLines] = useState<DraftPurchaseLine[]>([]);
  const [selectedProdId, setSelectedProdId] = useState('');
  const [saving, setSaving] = useState(false);

  const addProductLine = () => {
    const p = products.find((item) => item.id === selectedProdId);
    if (!p) return;
    const defaultExp = new Date(Date.now() + 365 * DAY_MS).toISOString().slice(0, 10);
    setLines((prev) => [
      ...prev,
      {
        productId: p.id,
        productName: p.name,
        hsnCode: p.hsnCode || '3004',
        gstRate: p.taxRate ?? 12,
        batchNumber: `BAT-${String(Date.now()).slice(-4)}`,
        expiryDateStr: defaultExp,
        quantity: 10,
        purchasePrice: p.purchasePrice || 40,
        sellingPrice: p.sellingPrice || 55,
      },
    ]);
    setSelectedProdId('');
  };

  const totals = useMemo(() => {
    const bd = lines.map((l) =>
      calculateInclusiveLine(cleanMoney(l.quantity * l.purchasePrice), l.gstRate, l.quantity, l.hsnCode, taxType),
    );
    return summarizeGstLines(bd, taxType);
  }, [lines, taxType]);

  const handleSavePurchase = async (e: React.FormEvent) => {
    e.preventDefault();
    if (lines.length === 0 || saving) return;
    setSaving(true);
    try {
      const supp = suppliers.find((s) => s.id === supplierId);
      const res = await createPurchaseBill({
        tenantId,
        supplierId: supp?.id,
        supplierName: supp?.name || supplierName || 'General Supplier',
        invoiceNumber,
        purchaseDate: Date.now(),
        items: lines.map((l) => ({
          productId: l.productId,
          productName: l.productName,
          hsnCode: l.hsnCode,
          gstRate: l.gstRate,
          batchNumber: l.batchNumber,
          expiryDate: l.expiryDateStr ? new Date(l.expiryDateStr).getTime() : Date.now() + 365 * DAY_MS,
          quantity: l.quantity,
          purchasePrice: l.purchasePrice,
          sellingPrice: l.sellingPrice,
        })),
        amountPaid: Number(amountPaid) || 0,
        paymentMethod,
        taxType,
      });
      setLines([]);
      setInvoiceNumber('');
      setAmountPaid('');
      onNotify(`Purchase bill ${res.invoiceNumber} saved and batches stocked.`);
    } catch (err) {
      onNotify(friendlyErrorMessage(err, 'Failed to record purchase bill.'), true);
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="grid xl:grid-cols-12 gap-5 items-start">
      <MineralCard className="xl:col-span-7 p-5 space-y-4">
        <h2 className="text-base font-extrabold text-mineral-ink">Record Inward Distributor Bill</h2>

        <form onSubmit={handleSavePurchase} className="space-y-4">
          <div className="grid sm:grid-cols-3 gap-3">
            <div>
              <label className={labelClass}>Distributor</label>
              <select value={supplierId} onChange={(e) => setSupplierId(e.target.value)} className={inputClass}>
                <option value="">Other / Walk-in Distributor</option>
                {suppliers.map((s) => (
                  <option key={s.id} value={s.id}>
                    {s.name}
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
                  placeholder="Distributor name"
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
          </div>

          {/* Add Product Line */}
          <div className="flex gap-2 rounded-xl border border-mineral-outline bg-mineral-well p-3">
            <select
              value={selectedProdId}
              onChange={(e) => setSelectedProdId(e.target.value)}
              className="flex-1 rounded-xl border border-mineral-outline bg-white px-3 py-2 text-sm"
            >
              <option value="">Select medicine from catalog to add batch line...</option>
              {products.map((p) => (
                <option key={p.id} value={p.id}>
                  {p.name} ({p.unit})
                </option>
              ))}
            </select>
            <button type="button" onClick={addProductLine} disabled={!selectedProdId} className={primaryBtnClass}>
              <Plus className="h-4 w-4" /> Add Line
            </button>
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
                <div className="grid grid-cols-2 sm:grid-cols-5 gap-2">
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
                    <label className={labelClass}>Qty</label>
                    <input
                      type="number"
                      min="1"
                      value={line.quantity}
                      onChange={(e) =>
                        setLines((prev) =>
                          prev.map((l, i) => (i === idx ? { ...l, quantity: Number(e.target.value) || 1 } : l)),
                        )
                      }
                      className={inputClass}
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
                    <label className={labelClass}>Sell MRP</label>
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

          <div className="grid sm:grid-cols-3 gap-3 rounded-xl border border-mineral-outline bg-mineral-well p-3.5">
            <div>
              <div className="text-xs text-mineral-muted font-bold">Total Bill Amount</div>
              <div className="text-xl font-extrabold text-mineral-primary tabular-nums">
                {formatINR(totals.grossTotal)}
              </div>
              <div className="text-[11px] text-mineral-muted">Includes GST {formatINR(totals.taxTotal)}</div>
            </div>
            <div>
              <label className={labelClass}>Amount Paid Now (₹)</label>
              <input
                type="number"
                step="0.01"
                value={amountPaid}
                onChange={(e) => setAmountPaid(e.target.value)}
                placeholder="0 for full credit"
                className={inputClass}
              />
            </div>
            <div>
              <label className={labelClass}>Method</label>
              <select value={paymentMethod} onChange={(e) => setPaymentMethod(e.target.value)} className={inputClass}>
                <option>Bank Transfer</option>
                <option>UPI</option>
                <option>Cash</option>
                <option>Cheque</option>
              </select>
            </div>
          </div>

          <button type="submit" disabled={lines.length === 0 || saving} className={`${primaryBtnClass} w-full py-3`}>
            {saving ? <Loader2 className="h-4 w-4 animate-spin" /> : <CheckCircle2 className="h-4 w-4" />}
            Save Purchase &amp; Stock Batches
          </button>
        </form>
      </MineralCard>

      {/* Recent Purchases History Desktop Table */}
      <MineralCard className="xl:col-span-5 overflow-hidden">
        <div className="border-b border-mineral-outline-subtle px-5 py-4 flex items-center justify-between">
          <h3 className="text-sm font-extrabold text-mineral-ink">Recent Purchase Bills ({purchases.length})</h3>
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
                  <th className="px-3 py-2.5">Status</th>
                  <th className="px-4 py-2.5 text-right">Amount</th>
                </tr>
              </thead>
              <tbody>
                {purchases.map((p) => (
                  <tr key={p.id} className={tableBodyRowClass}>
                    <td className="px-4 py-2.5">
                      <div className="font-mono font-bold text-mineral-primary">{p.invoiceNumber}</div>
                      <div className="font-bold text-mineral-ink">{p.supplierName}</div>
                      <div className="text-[11px] text-mineral-muted">
                        {formatDate(p.purchaseDate)} • {p.items.length} batches
                      </div>
                    </td>
                    <td className="px-3 py-2.5">
                      <StatusBadge
                        label={p.paymentStatus}
                        tone={p.paymentStatus === 'PAID' ? 'success' : p.paymentStatus === 'PARTIAL' ? 'warning' : 'error'}
                      />
                    </td>
                    <td className="px-4 py-2.5 text-right tabular-nums">
                      <div className="font-extrabold text-mineral-ink">{formatINR(p.totalAmount)}</div>
                      {p.outstanding > 0 ? (
                        <div className="text-[11px] font-bold text-mineral-warning">
                          Due {formatINR(p.outstanding)}
                        </div>
                      ) : null}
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
