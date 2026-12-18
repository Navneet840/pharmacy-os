import React, { useMemo } from 'react';
import {
  ReceiptIndianRupee,
  PackagePlus,
  Truck,
  Users,
  AlertTriangle,
  Clock,
  ArrowUpRight,
  IndianRupee,
  TrendingUp,
  FileText,
} from 'lucide-react';
import { formatDate, formatDateTime, formatINR, todayDateKey } from '../lib/security';
import {
  DAY_MS,
  type Batch,
  type Customer,
  type Product,
  type Purchase,
  type Sale,
  type StoreNavTab,
  type StoreSettings,
  type Supplier,
} from '../types/models';
import {
  HeroEmeraldCard,
  KbdHint,
  MetricWell,
  MineralCard,
  StatusBadge,
  tableBodyRowClass,
  tableHeadRowClass,
} from '../components/UiPrimitives';

interface DashboardPageProps {
  settings: StoreSettings;
  products: Product[];
  batches: Batch[];
  sales: Sale[];
  purchases: Purchase[];
  customers: Customer[];
  suppliers: Supplier[];
  onNavigate: (tab: StoreNavTab) => void;
  onOpenSaleInvoice: (sale: Sale) => void;
  onCollectSaleDue?: (sale: Sale) => void;
}

export const DashboardPage: React.FC<DashboardPageProps> = ({
  settings,
  products,
  batches,
  sales,
  purchases,
  customers,
  suppliers,
  onNavigate,
  onOpenSaleInvoice,
  onCollectSaleDue,
}) => {
  const now = Date.now();
  const todayKey = todayDateKey(now);

  const metrics = useMemo(() => {
    const todaySales = sales.filter((s) => todayDateKey(s.timestamp) === todayKey);
    const todayTotal = todaySales.reduce((acc, s) => acc + s.totalAmount, 0);
    const todayCollected = todaySales.reduce((acc, s) => acc + Math.min(s.amountPaid, s.totalAmount), 0);

    const lowStock = products.filter(
      (p) => p.totalStock <= (p.reorderLevel || settings.lowStockThreshold || 10),
    );
    const threshold90 = now + 90 * DAY_MS;
    const productById = new Map(products.map((p) => [p.id, p]));
    const expiringBatches = batches
      .filter((b) => b.quantity > 0 && b.expiryDate > 0 && b.expiryDate <= threshold90)
      .sort((a, b) => a.expiryDate - b.expiryDate)
      .map((b) => ({ batch: b, productName: productById.get(b.productId)?.name || 'Medicine' }));

    const knownCustIds = new Set(customers.map((c) => c.id));
    const unlinkedCustomerDues = sales
      .filter((s) => s.status === 'COMPLETED' && (!s.customerId || !knownCustIds.has(s.customerId)))
      .reduce((acc, s) => acc + Math.max(0, s.totalAmount - s.amountPaid), 0);
    const knownSuppIds = new Set(suppliers.map((sp) => sp.id));
    const unlinkedSupplierPayables = purchases
      .filter((p) => p.outstanding > 0.01 && (!p.supplierId || !knownSuppIds.has(p.supplierId)))
      .reduce((acc, p) => acc + p.outstanding, 0);

    const customerDues = customers.reduce((s, c) => s + c.balance, 0) + unlinkedCustomerDues;
    const supplierPayables = suppliers.reduce((s, sp) => s + sp.balance, 0) + unlinkedSupplierPayables;

    // 7-day counter sales trend
    const dailyTotals = new Map<string, { total: number; count: number }>();
    for (const s of sales) {
      const key = todayDateKey(s.timestamp);
      const cur = dailyTotals.get(key) || { total: 0, count: 0 };
      cur.total += s.totalAmount;
      cur.count += 1;
      dailyTotals.set(key, cur);
    }
    const last7Days: Array<{ key: string; label: string; total: number; count: number }> = [];
    for (let offset = 6; offset >= 0; offset--) {
      const ts = now - offset * DAY_MS;
      const k = todayDateKey(ts);
      const d = new Date(ts);
      const entry = dailyTotals.get(k) || { total: 0, count: 0 };
      last7Days.push({
        key: k,
        label: offset === 0 ? 'Today' : d.toLocaleDateString('en-IN', { weekday: 'short' }),
        total: entry.total,
        count: entry.count,
      });
    }
    const maxDayTotal = Math.max(1, ...last7Days.map((d) => d.total));
    const sevenDayTotal = last7Days.reduce((a, b) => a + b.total, 0);

    return {
      todayTotal,
      todayCollected,
      todayBillCount: todaySales.length,
      lowStock,
      expiringBatches,
      customerDues,
      supplierPayables,
      last7Days,
      maxDayTotal,
      sevenDayTotal,
    };
  }, [batches, customers, now, products, purchases, sales, settings.lowStockThreshold, suppliers, todayKey]);

  return (
    <div className="space-y-5">
      {/* Row 1: Revenue Hero + Store Health Snapshot */}
      <div className="grid xl:grid-cols-12 gap-5 items-stretch">
        <HeroEmeraldCard className="xl:col-span-4 p-6 flex flex-col justify-between">
          <div>
            <div className="flex items-center justify-between gap-2">
              <span className="text-xs font-bold uppercase tracking-wider text-white/80">
                Today&apos;s Counter Revenue
              </span>
              <span className="rounded-full bg-white/15 border border-white/20 px-2.5 py-0.5 text-xs font-bold">
                {metrics.todayBillCount} bills
              </span>
            </div>
            <div className="mt-2.5 text-3xl lg:text-4xl font-extrabold tabular-nums tracking-tight">
              {formatINR(metrics.todayTotal)}
            </div>
            <div className="mt-1.5 text-xs text-white/80">
              Collected: <span className="font-bold text-white">{formatINR(metrics.todayCollected)}</span> • All-time{' '}
              {sales.length} invoices
            </div>
          </div>

          <div className="mt-6 grid grid-cols-2 gap-2.5">
            <button
              type="button"
              onClick={() => onNavigate('billing')}
              className="flex items-center justify-center gap-2 rounded-xl bg-white px-3.5 py-2.5 text-sm font-extrabold text-mineral-primary-dark shadow-sm transition hover:bg-mineral-primary-container"
            >
              <ReceiptIndianRupee className="h-4 w-4" /> New Bill
            </button>
            <button
              type="button"
              onClick={() => onNavigate('purchases')}
              className="flex items-center justify-center gap-2 rounded-xl border border-white/25 bg-white/10 px-3.5 py-2.5 text-sm font-bold text-white transition hover:bg-white/20"
            >
              <Truck className="h-4 w-4" /> Stock In
            </button>
          </div>
        </HeroEmeraldCard>

        <MineralCard className="xl:col-span-8 p-5 flex flex-col justify-between gap-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div>
              <h2 className="text-sm font-extrabold text-mineral-ink">Store Health Snapshot</h2>
              <p className="text-xs text-mineral-muted">{settings.storeName} • Real-time stock &amp; ledger balance</p>
            </div>
            <div className="flex items-center gap-1.5 text-[11px] font-semibold text-mineral-muted">
              Press <KbdHint keys="Ctrl+K" /> anywhere to jump
            </div>
          </div>

          <div className="grid grid-cols-2 lg:grid-cols-4 gap-3">
            <MetricWell
              label="Catalog SKUs"
              value={products.length}
              sub={`${batches.filter((b) => b.quantity > 0).length} active batches`}
              tone="billing"
            />
            <MetricWell
              label="Low Stock Alerts"
              value={metrics.lowStock.length}
              sub={metrics.lowStock.length > 0 ? 'Needs reorder' : 'All stocked'}
              tone={metrics.lowStock.length > 0 ? 'warning' : 'success'}
            />
            <MetricWell
              label="Customer Dues"
              value={formatINR(metrics.customerDues, false)}
              sub={`${customers.filter((c) => c.balance > 0).length} pending Khata`}
              tone="customer"
            />
            <MetricWell
              label="Distributor Dues"
              value={formatINR(metrics.supplierPayables, false)}
              sub={`${purchases.length} purchase bills`}
              tone="purchase"
            />
          </div>

          <div className="grid grid-cols-2 lg:grid-cols-4 gap-2.5">
            <button
              type="button"
              onClick={() => onNavigate('stock')}
              className="flex items-center justify-between rounded-xl border border-mineral-outline bg-mineral-well px-3.5 py-2.5 text-xs font-bold text-mineral-ink transition hover:border-mineral-primary hover:bg-white"
            >
              <span className="flex items-center gap-2">
                <PackagePlus className="h-4 w-4 text-mineral-primary" /> Manage Stock
              </span>
              <ArrowUpRight className="h-3.5 w-3.5 text-mineral-muted" />
            </button>
            <button
              type="button"
              onClick={() => onNavigate('customers')}
              className="flex items-center justify-between rounded-xl border border-mineral-outline bg-mineral-well px-3.5 py-2.5 text-xs font-bold text-mineral-ink transition hover:border-mineral-primary hover:bg-white"
            >
              <span className="flex items-center gap-2">
                <Users className="h-4 w-4 text-mineral-primary" /> Customer Khata
              </span>
              <ArrowUpRight className="h-3.5 w-3.5 text-mineral-muted" />
            </button>
            <button
              type="button"
              onClick={() => onNavigate('suppliers')}
              className="flex items-center justify-between rounded-xl border border-mineral-outline bg-mineral-well px-3.5 py-2.5 text-xs font-bold text-mineral-ink transition hover:border-mineral-primary hover:bg-white"
            >
              <span className="flex items-center gap-2">
                <IndianRupee className="h-4 w-4 text-mineral-primary" /> Pay Suppliers
              </span>
              <ArrowUpRight className="h-3.5 w-3.5 text-mineral-muted" />
            </button>
            <button
              type="button"
              onClick={() => onNavigate('reports')}
              className="flex items-center justify-between rounded-xl border border-mineral-outline bg-mineral-well px-3.5 py-2.5 text-xs font-bold text-mineral-ink transition hover:border-mineral-primary hover:bg-white"
            >
              <span>GST &amp; Reports</span>
              <ArrowUpRight className="h-3.5 w-3.5 text-mineral-muted" />
            </button>
          </div>
        </MineralCard>
      </div>

      {/* Row 2: 7-Day Trend + Expiry & Reorder Watchlist Table */}
      <div className="grid xl:grid-cols-12 gap-5 items-stretch">
        <MineralCard className="xl:col-span-5 p-5 flex flex-col justify-between gap-4">
          <div className="flex items-center justify-between">
            <div>
              <h3 className="text-sm font-extrabold text-mineral-ink flex items-center gap-2">
                <TrendingUp className="h-4 w-4 text-mineral-primary" />
                7-Day Counter Trend
              </h3>
              <p className="text-xs text-mineral-muted mt-0.5">
                Last 7 days total: <span className="font-bold text-mineral-ink">{formatINR(metrics.sevenDayTotal)}</span>
              </p>
            </div>
            <button
              type="button"
              onClick={() => onNavigate('reports')}
              className="text-xs font-bold text-mineral-primary hover:underline"
            >
              GST Reports →
            </button>
          </div>

          <div className="grid grid-cols-7 gap-2 items-end h-44 pt-4">
            {metrics.last7Days.map((d) => {
              const pct = d.total > 0 ? Math.max(10, Math.round((d.total / metrics.maxDayTotal) * 100)) : 5;
              return (
                <div key={d.key} className="flex flex-col items-center h-full justify-end gap-1.5">
                  <div className="text-[10px] font-bold text-mineral-ink tabular-nums truncate max-w-full">
                    {d.total > 0 ? formatINR(d.total, false) : '—'}
                  </div>
                  <div className="w-full flex-1 flex items-end rounded-xl bg-mineral-well border border-mineral-outline-subtle p-1">
                    <div
                      title={`${d.label}: ${formatINR(d.total)} (${d.count} bills)`}
                      className={`w-full rounded-lg transition-all ${
                        d.label === 'Today'
                          ? 'bg-gradient-to-t from-mineral-primary-dark to-mineral-hero-start'
                          : 'bg-mineral-primary/65'
                      }`}
                      style={{ height: `${pct}%` }}
                    />
                  </div>
                  <div className={`text-[11px] font-bold ${d.label === 'Today' ? 'text-mineral-primary' : 'text-mineral-muted'}`}>
                    {d.label}
                  </div>
                </div>
              );
            })}
          </div>
        </MineralCard>

        <MineralCard className="xl:col-span-7 overflow-hidden flex flex-col">
          <div className="flex items-center justify-between border-b border-mineral-outline-subtle px-5 py-4">
            <h3 className="text-sm font-extrabold text-mineral-ink flex items-center gap-2">
              <AlertTriangle className="h-4 w-4 text-mineral-warning" />
              Expiry &amp; Reorder Watchlist
            </h3>
            <button
              type="button"
              onClick={() => onNavigate('stock')}
              className="text-xs font-bold text-mineral-primary hover:underline"
            >
              Open Stock Register →
            </button>
          </div>

          <div className="overflow-x-auto flex-1 max-h-64 overflow-y-auto">
            {metrics.expiringBatches.length === 0 && metrics.lowStock.length === 0 ? (
              <div className="p-8 text-center text-xs text-mineral-muted">
                All stocked medicines are healthy and well within expiry dates.
              </div>
            ) : (
              <table className="w-full text-xs">
                <thead className="sticky top-0 z-10">
                  <tr className={tableHeadRowClass}>
                    <th className="px-4 py-2.5">Medicine</th>
                    <th className="px-4 py-2.5">Batch / Rule</th>
                    <th className="px-4 py-2.5 text-right">Qty</th>
                    <th className="px-4 py-2.5 text-right">Status</th>
                  </tr>
                </thead>
                <tbody>
                  {metrics.expiringBatches.slice(0, 6).map(({ batch, productName }) => {
                    const expired = batch.expiryDate <= now;
                    return (
                      <tr key={`exp-${batch.id}`} className={tableBodyRowClass}>
                        <td className="px-4 py-2.5 font-bold text-mineral-ink">{productName}</td>
                        <td className="px-4 py-2.5 font-mono text-mineral-muted">{batch.batchNumber}</td>
                        <td className="px-4 py-2.5 text-right font-bold tabular-nums">{batch.quantity}</td>
                        <td className="px-4 py-2.5 text-right">
                          <StatusBadge
                            label={expired ? `Expired ${formatDate(batch.expiryDate)}` : `Exp ${formatDate(batch.expiryDate)}`}
                            tone={expired ? 'error' : 'warning'}
                          />
                        </td>
                      </tr>
                    );
                  })}
                  {metrics.lowStock.slice(0, 6).map((p) => (
                    <tr key={`low-${p.id}`} className={tableBodyRowClass}>
                      <td className="px-4 py-2.5 font-bold text-mineral-ink">{p.name}</td>
                      <td className="px-4 py-2.5 text-mineral-muted">Reorder ≤ {p.reorderLevel}</td>
                      <td className="px-4 py-2.5 text-right font-bold tabular-nums">{p.totalStock}</td>
                      <td className="px-4 py-2.5 text-right">
                        <StatusBadge
                          label={p.totalStock <= 0 ? 'OUT OF STOCK' : 'LOW STOCK'}
                          tone={p.totalStock <= 0 ? 'error' : 'warning'}
                        />
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </div>
        </MineralCard>
      </div>

      {/* Row 3: Recent Sales Invoices Desktop Table */}
      <MineralCard className="overflow-hidden">
        <div className="flex items-center justify-between border-b border-mineral-outline-subtle px-5 py-4">
          <h3 className="text-sm font-extrabold text-mineral-ink flex items-center gap-2">
            <Clock className="h-4 w-4 text-mineral-primary" />
            Recent Counter Invoices
          </h3>
          <button
            type="button"
            onClick={() => onNavigate('reports')}
            className="text-xs font-bold text-mineral-primary hover:underline"
          >
            View All Registers →
          </button>
        </div>

        <div className="overflow-x-auto">
          {sales.length === 0 ? (
            <div className="p-8 text-center text-xs text-mineral-muted">
              No bills generated yet. Open Billing POS to create your first invoice.
            </div>
          ) : (
            <table className="w-full text-xs">
              <thead>
                <tr className={tableHeadRowClass}>
                  <th className="px-5 py-2.5">Invoice #</th>
                  <th className="px-4 py-2.5">Customer</th>
                  <th className="px-4 py-2.5">Items</th>
                  <th className="px-4 py-2.5">Payment</th>
                  <th className="px-4 py-2.5">Date &amp; Time</th>
                  <th className="px-4 py-2.5 text-right">Total</th>
                  <th className="px-5 py-2.5 text-right">Invoice</th>
                </tr>
              </thead>
              <tbody>
                {sales.slice(0, 8).map((sale) => {
                  const due = Math.max(0, sale.totalAmount - sale.amountPaid);
                  return (
                    <tr
                      key={sale.id}
                      onClick={() => onOpenSaleInvoice(sale)}
                      className={`${tableBodyRowClass} cursor-pointer`}
                    >
                      <td className="px-5 py-3 font-mono font-bold text-mineral-primary">{sale.invoiceNumber}</td>
                      <td className="px-4 py-3 font-bold text-mineral-ink">{sale.customerName}</td>
                      <td className="px-4 py-3 text-mineral-muted">{sale.items.length} lines</td>
                      <td className="px-4 py-3">
                        <StatusBadge label={sale.paymentMethod} tone="neutral" />
                      </td>
                      <td className="px-4 py-3 text-mineral-muted">{formatDateTime(sale.timestamp)}</td>
                      <td className="px-4 py-3 text-right">
                        <div className="font-extrabold tabular-nums text-mineral-ink">{formatINR(sale.totalAmount)}</div>
                        {sale.status === 'COMPLETED' && due > 0.01 ? (
                          <div className="text-[11px] font-bold text-mineral-warning tabular-nums">
                            Due {formatINR(due)}
                          </div>
                        ) : null}
                      </td>
                      <td className="px-5 py-3 text-right">
                        <div className="inline-flex items-center justify-end gap-1.5">
                          {sale.status === 'COMPLETED' && due > 0.01 && onCollectSaleDue ? (
                            <button
                              type="button"
                              onClick={(e) => {
                                e.stopPropagation();
                                onCollectSaleDue(sale);
                              }}
                              className="inline-flex items-center gap-1 rounded-lg border border-amber-500/40 bg-amber-50 px-2.5 py-1 text-[11px] font-extrabold text-amber-800 hover:bg-amber-100"
                            >
                              <IndianRupee className="h-3 w-3" /> Collect
                            </button>
                          ) : null}
                          <button
                            type="button"
                            onClick={(e) => {
                              e.stopPropagation();
                              onOpenSaleInvoice(sale);
                            }}
                            className="inline-flex items-center gap-1 rounded-lg border border-mineral-outline bg-white px-2.5 py-1 text-[11px] font-bold text-mineral-primary hover:border-mineral-primary hover:bg-mineral-well"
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
          )}
        </div>
      </MineralCard>
    </div>
  );
};
