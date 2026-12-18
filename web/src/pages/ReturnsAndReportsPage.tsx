import React, { useMemo, useState } from 'react';
import { RotateCcw, Download, Printer, Loader2, FileText, IndianRupee } from 'lucide-react';
import { getSaleDueAmount } from '../lib/duesEngine';
import { buildPurchasesHsnSummary, buildSalesHsnSummary } from '../lib/gstEngine';
import { downloadCsvFile, formatDate, formatDateTime, formatINR, friendlyErrorMessage } from '../lib/security';
import { createPurchaseReturnTx, createSalesReturnTx } from '../services/pharmacyRepo';
import type {
  Product,
  Purchase,
  PurchaseReturn,
  Sale,
  SalesReturn,
  StoreSettings,
} from '../types/models';
import {
  MetricWell,
  MineralCard,
  StatusBadge,
  inputClass,
  labelClass,
  primaryBtnClass,
  secondaryBtnClass,
} from '../components/UiPrimitives';

export const ReturnsPage: React.FC<{
  tenantId: string;
  sales: Sale[];
  purchases: Purchase[];
  salesReturns: SalesReturn[];
  purchaseReturns: PurchaseReturn[];
  onNotify: (msg: string, isError?: boolean) => void;
}> = ({ tenantId, sales, purchases, salesReturns, purchaseReturns, onNotify }) => {
  const [tab, setTab] = useState<'sales' | 'purchases'>('sales');
  const [selectedId, setSelectedId] = useState('');
  const [reason, setReason] = useState('');
  const [saving, setSaving] = useState(false);

  const handleReturn = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!selectedId || saving) return;
    setSaving(true);
    try {
      if (tab === 'sales') {
        const amt = await createSalesReturnTx({
          tenantId,
          saleId: selectedId,
          reason: reason || 'Customer medicine return',
        });
        onNotify(`Sales return processed & restocked (Refund ${formatINR(amt)})`);
      } else {
        const amt = await createPurchaseReturnTx({
          tenantId,
          purchaseId: selectedId,
          reason: reason || 'Expired / damaged return to supplier',
        });
        onNotify(`Purchase return recorded (${formatINR(amt)})`);
      }
      setSelectedId('');
      setReason('');
    } catch (err) {
      onNotify(friendlyErrorMessage(err, 'Return failed.'), true);
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="space-y-5">
      <div className="flex gap-2">
        <button
          type="button"
          onClick={() => {
            setTab('sales');
            setSelectedId('');
          }}
          className={tab === 'sales' ? primaryBtnClass : secondaryBtnClass}
        >
          Customer Sales Returns ({salesReturns.length})
        </button>
        <button
          type="button"
          onClick={() => {
            setTab('purchases');
            setSelectedId('');
          }}
          className={tab === 'purchases' ? primaryBtnClass : secondaryBtnClass}
        >
          Distributor Purchase Returns ({purchaseReturns.length})
        </button>
      </div>

      <div className="grid lg:grid-cols-12 gap-5 items-start">
        <MineralCard className="lg:col-span-5 p-5 space-y-4">
          <h3 className="text-base font-extrabold text-mineral-ink">
            {tab === 'sales' ? 'Issue Customer Return & Restock' : 'Record Distributor Stock Return'}
          </h3>
          <form onSubmit={handleReturn} className="space-y-3">
            <div>
              <label className={labelClass}>{tab === 'sales' ? 'Select Sales Invoice *' : 'Select Purchase Bill *'}</label>
              <select
                required
                value={selectedId}
                onChange={(e) => setSelectedId(e.target.value)}
                className={inputClass}
              >
                <option value="">Choose invoice...</option>
                {tab === 'sales'
                  ? sales.map((s) => (
                      <option key={s.id} value={s.id}>
                        {s.invoiceNumber} — {s.customerName} ({formatINR(s.totalAmount)})
                      </option>
                    ))
                  : purchases.map((p) => (
                      <option key={p.id} value={p.id}>
                        {p.invoiceNumber} — {p.supplierName} ({formatINR(p.totalAmount)})
                      </option>
                    ))}
              </select>
            </div>
            <div>
              <label className={labelClass}>Return Reason</label>
              <input
                value={reason}
                onChange={(e) => setReason(e.target.value)}
                placeholder="Unused strip / wrong medicine / near expiry"
                className={inputClass}
              />
            </div>
            <button type="submit" disabled={!selectedId || saving} className={`${primaryBtnClass} w-full`}>
              {saving ? <Loader2 className="h-4 w-4 animate-spin" /> : <RotateCcw className="h-4 w-4" />}
              Process Full Bill Return
            </button>
          </form>
        </MineralCard>

        <MineralCard className="lg:col-span-7 p-5 space-y-3">
          <h3 className="text-base font-extrabold text-mineral-ink">
            {tab === 'sales' ? 'Sales Return History' : 'Purchase Return History'}
          </h3>
          <div className="space-y-2.5 max-h-[500px] overflow-y-auto pr-1">
            {tab === 'sales'
              ? salesReturns.map((r) => (
                  <div key={r.id} className="rounded-xl border border-mineral-outline-subtle bg-mineral-well/65 p-3.5">
                    <div className="flex justify-between items-center">
                      <span className="font-mono text-xs font-bold text-mineral-primary">
                        {r.invoiceNumber || r.saleId}
                      </span>
                      <StatusBadge label={`Refund ${formatINR(r.totalRefund)}`} tone="warning" />
                    </div>
                    <div className="text-xs text-mineral-ink mt-1">{r.reason}</div>
                    <div className="text-[11px] text-mineral-muted mt-0.5">{formatDateTime(r.timestamp)}</div>
                  </div>
                ))
              : purchaseReturns.map((r) => (
                  <div key={r.id} className="rounded-xl border border-mineral-outline-subtle bg-mineral-well/65 p-3.5">
                    <div className="flex justify-between items-center">
                      <span className="font-mono text-xs font-bold text-mineral-primary">{r.purchaseId}</span>
                      <StatusBadge label={`Credit ${formatINR(r.totalAmount)}`} tone="purchase" />
                    </div>
                    <div className="text-xs text-mineral-ink mt-1">{r.reason}</div>
                    <div className="text-[11px] text-mineral-muted mt-0.5">{formatDateTime(r.timestamp)}</div>
                  </div>
                ))}
            {(tab === 'sales' ? salesReturns.length : purchaseReturns.length) === 0 ? (
              <div className="rounded-xl border border-mineral-outline-subtle bg-mineral-well p-6 text-center text-xs text-mineral-muted">
                No returns logged yet.
              </div>
            ) : null}
          </div>
        </MineralCard>
      </div>
    </div>
  );
};

export const ReportsPage: React.FC<{
  settings: StoreSettings;
  products: Product[];
  sales: Sale[];
  purchases: Purchase[];
  onOpenSaleInvoice: (sale: Sale) => void;
  onOpenPurchaseInvoice: (purchase: Purchase) => void;
  onCollectSaleDue?: (sale: Sale) => void;
  onPayPurchaseUdhar?: (purchase: Purchase) => void;
  hasMoreOlderSales?: boolean;
  isLoadingOlderSales?: boolean;
  onLoadOlderSales?: () => void;
  hasMoreOlderPurchases?: boolean;
  isLoadingOlderPurchases?: boolean;
  onLoadOlderPurchases?: () => void;
}> = ({
  settings,
  products,
  sales,
  purchases,
  onOpenSaleInvoice,
  onOpenPurchaseInvoice,
  onCollectSaleDue,
  onPayPurchaseUdhar,
  hasMoreOlderSales = false,
  isLoadingOlderSales = false,
  onLoadOlderSales,
  hasMoreOlderPurchases = false,
  isLoadingOlderPurchases = false,
  onLoadOlderPurchases,
}) => {
  const [subTab, setSubTab] = useState<'gstr' | 'sales' | 'purchases'>('gstr');

  const salesTotal = sales.reduce((s, x) => s + x.totalAmount, 0);
  const outputGst = sales.reduce((s, x) => s + x.totalTax, 0);
  const purchasesTotal = purchases.reduce((s, x) => s + x.totalAmount, 0);
  const inputItc = purchases.reduce((s, x) => s + x.totalTax, 0);

  const salesHsn = useMemo(
    () => buildSalesHsnSummary(sales, products, settings.taxRate),
    [products, sales, settings.taxRate],
  );
  const purchaseHsn = useMemo(
    () => buildPurchasesHsnSummary(purchases, products, settings.taxRate),
    [products, purchases, settings.taxRate],
  );

  const exportSalesCsv = () => {
    downloadCsvFile(
      `pharmacyos-sales-${new Date().toISOString().slice(0, 10)}.csv`,
      ['Invoice', 'Date', 'Customer', 'Tax Type', 'Taxable', 'CGST', 'SGST', 'IGST', 'Total', 'Paid', 'Method'],
      sales.map((s) => [
        s.invoiceNumber,
        formatDate(s.timestamp),
        s.customerName,
        s.taxType,
        s.taxableAmount,
        s.cgstAmount,
        s.sgstAmount,
        s.igstAmount,
        s.totalAmount,
        s.amountPaid,
        s.paymentMethod,
      ]),
    );
  };

  const exportHsnCsv = () => {
    downloadCsvFile(
      `pharmacyos-hsn-gstr1-${new Date().toISOString().slice(0, 10)}.csv`,
      ['HSN', 'Description', 'GST Rate %', 'Qty', 'Bills', 'Taxable', 'CGST', 'SGST', 'IGST', 'Total Tax', 'Gross'],
      salesHsn.map((r) => [
        r.hsnCode,
        r.description,
        r.gstRate,
        r.quantity,
        r.billCount,
        r.taxableAmount,
        r.cgstAmount,
        r.sgstAmount,
        r.igstAmount,
        r.taxAmount,
        r.grossAmount,
      ]),
    );
  };

  return (
    <div className="space-y-5">
      <div className="grid sm:grid-cols-4 gap-3">
        <MetricWell label="Total Sales" value={formatINR(salesTotal)} sub={`${sales.length} invoices`} tone="billing" />
        <MetricWell label="Output GST Collected" value={formatINR(outputGst)} tone="success" />
        <MetricWell label="Total Purchases" value={formatINR(purchasesTotal)} sub={`${purchases.length} bills`} tone="purchase" />
        <MetricWell
          label="Net GST Payable"
          value={formatINR(Math.max(0, outputGst - inputItc))}
          sub={`ITC ${formatINR(inputItc)}`}
          tone="customer"
        />
      </div>

      <MineralCard className="p-4 flex flex-wrap items-center justify-between gap-3 no-print">
        <div className="flex flex-wrap gap-2">
          <button
            type="button"
            onClick={() => setSubTab('gstr')}
            className={subTab === 'gstr' ? primaryBtnClass : secondaryBtnClass}
          >
            GSTR HSN Summary
          </button>
          <button
            type="button"
            onClick={() => setSubTab('sales')}
            className={subTab === 'sales' ? primaryBtnClass : secondaryBtnClass}
          >
            Sales Register ({sales.length})
          </button>
          <button
            type="button"
            onClick={() => setSubTab('purchases')}
            className={subTab === 'purchases' ? primaryBtnClass : secondaryBtnClass}
          >
            Purchase Register ({purchases.length})
          </button>
        </div>

        <div className="flex gap-2">
          <button type="button" onClick={subTab === 'gstr' ? exportHsnCsv : exportSalesCsv} className={secondaryBtnClass}>
            <Download className="h-4 w-4 text-mineral-primary" /> Export Safe CSV
          </button>
          <button type="button" onClick={() => window.print()} className={secondaryBtnClass}>
            <Printer className="h-4 w-4" /> Print / PDF
          </button>
        </div>
      </MineralCard>

      {subTab === 'gstr' ? (
        <div className="space-y-5">
          <MineralCard className="p-5 overflow-x-auto">
            <h3 className="text-sm font-extrabold text-mineral-ink mb-3">
              GSTR-1 Outward HSN Summary ({salesHsn.length} slabs)
            </h3>
            <table className="w-full text-xs">
              <thead>
                <tr className="border-b border-mineral-outline text-left text-mineral-muted uppercase">
                  <th className="py-2 pr-3">HSN</th>
                  <th className="py-2 pr-3">Rate</th>
                  <th className="py-2 pr-3 text-right">Qty</th>
                  <th className="py-2 pr-3 text-right">Taxable</th>
                  <th className="py-2 pr-3 text-right">CGST</th>
                  <th className="py-2 pr-3 text-right">SGST</th>
                  <th className="py-2 pr-3 text-right">IGST</th>
                  <th className="py-2 text-right">Gross</th>
                </tr>
              </thead>
              <tbody>
                {salesHsn.map((r) => (
                  <tr key={`${r.hsnCode}-${r.gstRate}`} className="border-b border-mineral-outline-subtle">
                    <td className="py-2.5 pr-3">
                      <div className="font-mono font-bold text-mineral-ink">{r.hsnCode}</div>
                      <div className="text-[11px] text-mineral-muted">{r.description}</div>
                    </td>
                    <td className="py-2.5 pr-3">{r.gstRate}%</td>
                    <td className="py-2.5 pr-3 text-right tabular-nums">{r.quantity}</td>
                    <td className="py-2.5 pr-3 text-right tabular-nums">{formatINR(r.taxableAmount)}</td>
                    <td className="py-2.5 pr-3 text-right tabular-nums">{formatINR(r.cgstAmount)}</td>
                    <td className="py-2.5 pr-3 text-right tabular-nums">{formatINR(r.sgstAmount)}</td>
                    <td className="py-2.5 pr-3 text-right tabular-nums">{formatINR(r.igstAmount)}</td>
                    <td className="py-2.5 text-right font-bold tabular-nums">{formatINR(r.grossAmount)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </MineralCard>

          <MineralCard className="p-5 overflow-x-auto">
            <h3 className="text-sm font-extrabold text-mineral-ink mb-3">
              GSTR-2B Inward Purchase ITC Summary ({purchaseHsn.length} slabs)
            </h3>
            <table className="w-full text-xs">
              <thead>
                <tr className="border-b border-mineral-outline text-left text-mineral-muted uppercase">
                  <th className="py-2 pr-3">HSN</th>
                  <th className="py-2 pr-3">Rate</th>
                  <th className="py-2 pr-3 text-right">Qty</th>
                  <th className="py-2 pr-3 text-right">Taxable</th>
                  <th className="py-2 pr-3 text-right">Total ITC</th>
                  <th className="py-2 text-right">Gross</th>
                </tr>
              </thead>
              <tbody>
                {purchaseHsn.map((r) => (
                  <tr key={`${r.hsnCode}-${r.gstRate}`} className="border-b border-mineral-outline-subtle">
                    <td className="py-2.5 pr-3 font-mono font-bold">{r.hsnCode}</td>
                    <td className="py-2.5 pr-3">{r.gstRate}%</td>
                    <td className="py-2.5 pr-3 text-right tabular-nums">{r.quantity}</td>
                    <td className="py-2.5 pr-3 text-right tabular-nums">{formatINR(r.taxableAmount)}</td>
                    <td className="py-2.5 pr-3 text-right tabular-nums text-mineral-success font-bold">
                      {formatINR(r.taxAmount)}
                    </td>
                    <td className="py-2.5 text-right font-bold tabular-nums">{formatINR(r.grossAmount)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </MineralCard>
        </div>
      ) : subTab === 'sales' ? (
        <MineralCard className="p-5 overflow-x-auto">
          <table className="w-full text-xs">
            <thead>
              <tr className="border-b border-mineral-outline text-left text-mineral-muted uppercase">
                <th className="py-2 pr-3">Invoice</th>
                <th className="py-2 pr-3">Date</th>
                <th className="py-2 pr-3">Customer</th>
                <th className="py-2 pr-3">Method</th>
                <th className="py-2 pr-3 text-right">Taxable</th>
                <th className="py-2 pr-3 text-right">GST</th>
                <th className="py-2 pr-3 text-right">Total</th>
                <th className="py-2 text-right">Invoice</th>
              </tr>
            </thead>
            <tbody>
              {sales.map((s) => {
                const due = getSaleDueAmount(s);
                return (
                  <tr
                    key={s.id}
                    onClick={() => onOpenSaleInvoice(s)}
                    className="border-b border-mineral-outline-subtle cursor-pointer hover:bg-mineral-well/60"
                  >
                    <td className="py-2.5 pr-3 font-mono font-bold text-mineral-primary">{s.invoiceNumber}</td>
                    <td className="py-2.5 pr-3 text-mineral-muted">{formatDateTime(s.timestamp)}</td>
                    <td className="py-2.5 pr-3 font-semibold">{s.customerName}</td>
                    <td className="py-2.5 pr-3">{s.paymentMethod}</td>
                    <td className="py-2.5 pr-3 text-right tabular-nums">{formatINR(s.taxableAmount)}</td>
                    <td className="py-2.5 pr-3 text-right tabular-nums">{formatINR(s.totalTax)}</td>
                    <td className="py-2.5 pr-3 text-right tabular-nums">
                      <div className="font-bold">{formatINR(s.totalAmount)}</div>
                      {due > 0.01 ? (
                        <div className="text-[10px] font-bold text-amber-700">Due {formatINR(due)}</div>
                      ) : s.status === 'RETURNED' ? (
                        <div className="text-[10px] font-bold text-mineral-muted">Returned</div>
                      ) : null}
                    </td>
                    <td className="py-2.5 text-right">
                      <div className="inline-flex items-center justify-end gap-1.5">
                        {due > 0.01 && onCollectSaleDue ? (
                          <button
                            type="button"
                            onClick={(e) => {
                              e.stopPropagation();
                              onCollectSaleDue(s);
                            }}
                            className="inline-flex items-center gap-1 rounded-lg border border-amber-500/40 bg-amber-50 px-2 py-1 text-[11px] font-extrabold text-amber-800 hover:bg-amber-100"
                          >
                            <IndianRupee className="h-3 w-3" /> Collect
                          </button>
                        ) : null}
                        <button
                          type="button"
                          onClick={(e) => {
                            e.stopPropagation();
                            onOpenSaleInvoice(s);
                          }}
                          className="inline-flex items-center gap-1 rounded-lg border border-mineral-outline bg-white px-2.5 py-1 text-[11px] font-bold text-mineral-primary hover:border-mineral-primary"
                        >
                          <FileText className="h-3.5 w-3.5" /> Invoice
                        </button>
                      </div>
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </MineralCard>
      ) : (
        <MineralCard className="p-5 overflow-x-auto">
          <table className="w-full text-xs">
            <thead>
              <tr className="border-b border-mineral-outline text-left text-mineral-muted uppercase">
                <th className="py-2 pr-3">Bill No</th>
                <th className="py-2 pr-3">Date</th>
                <th className="py-2 pr-3">Supplier</th>
                <th className="py-2 pr-3">Status</th>
                <th className="py-2 pr-3 text-right">GST ITC</th>
                <th className="py-2 pr-3 text-right">Total</th>
                <th className="py-2 text-right">Invoice</th>
              </tr>
            </thead>
            <tbody>
              {purchases.map((p) => (
                <tr
                  key={p.id}
                  onClick={() => onOpenPurchaseInvoice(p)}
                  className="border-b border-mineral-outline-subtle cursor-pointer hover:bg-mineral-well/60"
                >
                  <td className="py-2.5 pr-3 font-mono font-bold text-mineral-primary">{p.invoiceNumber}</td>
                  <td className="py-2.5 pr-3 text-mineral-muted">{formatDate(p.purchaseDate)}</td>
                  <td className="py-2.5 pr-3 font-semibold">{p.supplierName}</td>
                  <td className="py-2.5 pr-3">
                    <StatusBadge
                      label={p.paymentStatus === 'UNPAID' ? 'UDHAR' : p.paymentStatus}
                      tone={p.paymentStatus === 'PAID' ? 'success' : p.paymentStatus === 'PARTIAL' ? 'warning' : 'error'}
                    />
                  </td>
                  <td className="py-2.5 pr-3 text-right tabular-nums">{formatINR(p.totalTax)}</td>
                  <td className="py-2.5 pr-3 text-right tabular-nums">
                    <div className="font-bold">{formatINR(p.totalAmount)}</div>
                    {p.outstanding > 0.01 ? (
                      <div className="text-[10px] font-bold text-amber-700">Due {formatINR(p.outstanding)}</div>
                    ) : null}
                  </td>
                  <td className="py-2.5 text-right">
                    <div className="inline-flex items-center justify-end gap-1.5">
                      {p.outstanding > 0.01 && onPayPurchaseUdhar ? (
                        <button
                          type="button"
                          onClick={(e) => {
                            e.stopPropagation();
                            onPayPurchaseUdhar(p);
                          }}
                          className="inline-flex items-center gap-1 rounded-lg border border-amber-500/40 bg-amber-50 px-2 py-1 text-[11px] font-extrabold text-amber-800 hover:bg-amber-100"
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
                        className="inline-flex items-center gap-1 rounded-lg border border-mineral-outline bg-white px-2.5 py-1 text-[11px] font-bold text-mineral-primary hover:border-mineral-primary"
                      >
                        <FileText className="h-3.5 w-3.5" /> Invoice
                      </button>
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </MineralCard>
      )}

      {(hasMoreOlderSales || hasMoreOlderPurchases || isLoadingOlderSales || isLoadingOlderPurchases) ? (
        <MineralCard className="p-4 flex flex-wrap items-center justify-between gap-3 bg-mineral-well/60">
          <div className="text-xs font-medium text-mineral-muted">
            Showing {sales.length} sales &amp; {purchases.length} purchases (live window loads latest 300).
          </div>
          <div className="flex flex-wrap items-center gap-2">
            {(hasMoreOlderSales || isLoadingOlderSales) && onLoadOlderSales ? (
              <button
                type="button"
                disabled={isLoadingOlderSales}
                onClick={onLoadOlderSales}
                className={secondaryBtnClass}
              >
                {isLoadingOlderSales ? 'Loading…' : 'Load Older Sales'}
              </button>
            ) : null}
            {(hasMoreOlderPurchases || isLoadingOlderPurchases) && onLoadOlderPurchases ? (
              <button
                type="button"
                disabled={isLoadingOlderPurchases}
                onClick={onLoadOlderPurchases}
                className={secondaryBtnClass}
              >
                {isLoadingOlderPurchases ? 'Loading…' : 'Load Older Purchases'}
              </button>
            ) : null}
          </div>
        </MineralCard>
      ) : null}
    </div>
  );
};
