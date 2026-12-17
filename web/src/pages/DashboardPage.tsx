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
import { HeroEmeraldCard, MetricWell, MineralCard, StatusBadge } from '../components/UiPrimitives';

interface DashboardPageProps {
  settings: StoreSettings;
  products: Product[];
  batches: Batch[];
  sales: Sale[];
  purchases: Purchase[];
  customers: Customer[];
  suppliers: Supplier[];
  onNavigate: (tab: StoreNavTab) => void;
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

    const customerDues = customers.reduce((s, c) => s + c.balance, 0);
    const supplierPayables = suppliers.reduce((s, sp) => s + sp.balance, 0);

    return {
      todayTotal,
      todayCollected,
      todayBillCount: todaySales.length,
      lowStock,
      expiringBatches,
      customerDues,
      supplierPayables,
    };
  }, [batches, customers, now, products, sales, settings.lowStockThreshold, suppliers, todayKey]);

  return (
    <div className="space-y-6">
      {/* Top Hero + Quick Counter Actions */}
      <div className="grid lg:grid-cols-12 gap-5">
        <HeroEmeraldCard className="lg:col-span-5 p-6 flex flex-col justify-between">
          <div>
            <div className="flex items-center justify-between">
              <span className="text-xs font-bold uppercase tracking-wider text-white/80">
                Today&apos;s Counter Revenue
              </span>
              <span className="rounded-full bg-white/15 px-2.5 py-0.5 text-xs font-bold">
                {metrics.todayBillCount} bills today
              </span>
            </div>
            <div className="mt-2 text-3xl font-extrabold tabular-nums tracking-tight">
              {formatINR(metrics.todayTotal)}
            </div>
            <div className="mt-1 text-xs text-white/80">
              Cash/UPI collected: {formatINR(metrics.todayCollected)} • Total invoices: {sales.length}
            </div>
          </div>

          <div className="mt-5 grid grid-cols-2 gap-2.5">
            <button
              type="button"
              onClick={() => onNavigate('billing')}
              className="flex items-center justify-center gap-2 rounded-xl bg-white px-3.5 py-2.5 text-sm font-extrabold text-mineral-primary-dark shadow-sm hover:bg-mineral-primary-container"
            >
              <ReceiptIndianRupee className="h-4 w-4" /> New Bill
            </button>
            <button
              type="button"
              onClick={() => onNavigate('purchases')}
              className="flex items-center justify-center gap-2 rounded-xl border border-white/25 bg-white/10 px-3.5 py-2.5 text-sm font-bold text-white hover:bg-white/20"
            >
              <Truck className="h-4 w-4" /> Stock In
            </button>
          </div>
        </HeroEmeraldCard>

        <MineralCard className="lg:col-span-7 p-5 flex flex-col justify-between">
          <div className="flex items-center justify-between mb-3">
            <h2 className="text-sm font-extrabold text-mineral-ink">Store Health Snapshot</h2>
            <span className="text-xs font-semibold text-mineral-muted">{settings.storeName}</span>
          </div>
          <div className="grid grid-cols-2 sm:grid-cols-4 gap-3">
            <MetricWell
              label="Catalog SKUs"
              value={products.length}
              sub={`${batches.filter((b) => b.quantity > 0).length} active batches`}
              tone="billing"
            />
            <MetricWell
              label="Low Stock"
              value={metrics.lowStock.length}
              sub="Needs reorder"
              tone={metrics.lowStock.length > 0 ? 'warning' : 'success'}
            />
            <MetricWell
              label="Customer Dues"
              value={formatINR(metrics.customerDues, false)}
              sub="Khata receivable"
              tone="customer"
            />
            <MetricWell
              label="Distributor Dues"
              value={formatINR(metrics.supplierPayables, false)}
              sub={`${purchases.length} bills`}
              tone="purchase"
            />
          </div>

          <div className="mt-4 grid grid-cols-2 sm:grid-cols-4 gap-2.5">
            <button
              type="button"
              onClick={() => onNavigate('stock')}
              className="flex items-center justify-between rounded-xl border border-mineral-outline bg-mineral-well px-3 py-2 text-xs font-bold text-mineral-ink hover:border-mineral-primary"
            >
              <span className="flex items-center gap-1.5">
                <PackagePlus className="h-3.5 w-3.5 text-mineral-primary" /> Manage Stock
              </span>
              <ArrowUpRight className="h-3.5 w-3.5 text-mineral-muted" />
            </button>
            <button
              type="button"
              onClick={() => onNavigate('customers')}
              className="flex items-center justify-between rounded-xl border border-mineral-outline bg-mineral-well px-3 py-2 text-xs font-bold text-mineral-ink hover:border-mineral-primary"
            >
              <span className="flex items-center gap-1.5">
                <Users className="h-3.5 w-3.5 text-mineral-primary" /> Customer Khata
              </span>
              <ArrowUpRight className="h-3.5 w-3.5 text-mineral-muted" />
            </button>
            <button
              type="button"
              onClick={() => onNavigate('suppliers')}
              className="flex items-center justify-between rounded-xl border border-mineral-outline bg-mineral-well px-3 py-2 text-xs font-bold text-mineral-ink hover:border-mineral-primary"
            >
              <span className="flex items-center gap-1.5">
                <IndianRupee className="h-3.5 w-3.5 text-mineral-primary" /> Pay Suppliers
              </span>
              <ArrowUpRight className="h-3.5 w-3.5 text-mineral-muted" />
            </button>
            <button
              type="button"
              onClick={() => onNavigate('reports')}
              className="flex items-center justify-between rounded-xl border border-mineral-outline bg-mineral-well px-3 py-2 text-xs font-bold text-mineral-ink hover:border-mineral-primary"
            >
              <span>GST &amp; Reports</span>
              <ArrowUpRight className="h-3.5 w-3.5 text-mineral-muted" />
            </button>
          </div>
        </MineralCard>
      </div>

      {/* Operational Alerts + Recent Invoices */}
      <div className="grid lg:grid-cols-2 gap-5">
        {/* Expiry & Low Stock Watchlist */}
        <MineralCard className="p-5 space-y-4">
          <div className="flex items-center justify-between">
            <h3 className="text-sm font-extrabold text-mineral-ink flex items-center gap-2">
              <AlertTriangle className="h-4 w-4 text-mineral-warning" />
              Expiry &amp; Reorder Watchlist
            </h3>
            <button
              type="button"
              onClick={() => onNavigate('stock')}
              className="text-xs font-bold text-mineral-primary hover:underline"
            >
              View Stock →
            </button>
          </div>

          <div className="space-y-2.5 max-h-80 overflow-y-auto pr-1">
            {metrics.expiringBatches.slice(0, 5).map(({ batch, productName }) => {
              const expired = batch.expiryDate <= now;
              return (
                <div
                  key={batch.id}
                  className="flex items-center justify-between gap-3 rounded-xl border border-mineral-outline-subtle bg-mineral-well/70 px-3.5 py-2.5"
                >
                  <div className="min-w-0">
                    <div className="truncate text-sm font-bold text-mineral-ink">{productName}</div>
                    <div className="text-xs text-mineral-muted">
                      Batch {batch.batchNumber} • Qty {batch.quantity}
                    </div>
                  </div>
                  <StatusBadge
                    label={expired ? `Expired ${formatDate(batch.expiryDate)}` : `Exp ${formatDate(batch.expiryDate)}`}
                    tone={expired ? 'error' : 'warning'}
                  />
                </div>
              );
            })}

            {metrics.lowStock.slice(0, 5).map((p) => (
              <div
                key={p.id}
                className="flex items-center justify-between gap-3 rounded-xl border border-mineral-outline-subtle bg-white px-3.5 py-2.5"
              >
                <div className="min-w-0">
                  <div className="truncate text-sm font-bold text-mineral-ink">{p.name}</div>
                  <div className="text-xs text-mineral-muted">Reorder at ≤ {p.reorderLevel}</div>
                </div>
                <StatusBadge
                  label={p.totalStock <= 0 ? 'OUT OF STOCK' : `${p.totalStock} left`}
                  tone={p.totalStock <= 0 ? 'error' : 'warning'}
                />
              </div>
            ))}

            {metrics.expiringBatches.length === 0 && metrics.lowStock.length === 0 ? (
              <div className="rounded-xl border border-mineral-outline-subtle bg-mineral-well p-6 text-center text-xs text-mineral-muted">
                All stocked medicines are healthy and well within expiry dates.
              </div>
            ) : null}
          </div>
        </MineralCard>

        {/* Recent Sales Bills */}
        <MineralCard className="p-5 space-y-4">
          <div className="flex items-center justify-between">
            <h3 className="text-sm font-extrabold text-mineral-ink flex items-center gap-2">
              <Clock className="h-4 w-4 text-mineral-primary" />
              Recent Sales Bills
            </h3>
            <button
              type="button"
              onClick={() => onNavigate('reports')}
              className="text-xs font-bold text-mineral-primary hover:underline"
            >
              Full History →
            </button>
          </div>

          <div className="space-y-2.5 max-h-80 overflow-y-auto pr-1">
            {sales.slice(0, 7).map((sale) => (
              <div
                key={sale.id}
                className="flex items-center justify-between gap-3 rounded-xl border border-mineral-outline-subtle bg-mineral-well/60 px-3.5 py-2.5"
              >
                <div className="min-w-0">
                  <div className="flex items-center gap-2">
                    <span className="font-mono text-xs font-bold text-mineral-primary">{sale.invoiceNumber}</span>
                    <span className="truncate text-sm font-bold text-mineral-ink">{sale.customerName}</span>
                  </div>
                  <div className="text-xs text-mineral-muted">
                    {sale.items.length} items • {sale.paymentMethod} • {formatDateTime(sale.timestamp)}
                  </div>
                </div>
                <div className="text-right shrink-0">
                  <div className="text-sm font-extrabold tabular-nums text-mineral-ink">
                    {formatINR(sale.totalAmount)}
                  </div>
                  {sale.amountPaid < sale.totalAmount ? (
                    <span className="text-[11px] font-bold text-mineral-warning">
                      Due {formatINR(sale.totalAmount - sale.amountPaid)}
                    </span>
                  ) : null}
                </div>
              </div>
            ))}

            {sales.length === 0 ? (
              <div className="rounded-xl border border-mineral-outline-subtle bg-mineral-well p-6 text-center text-xs text-mineral-muted">
                No bills generated yet. Open Billing POS to create your first invoice.
              </div>
            ) : null}
          </div>
        </MineralCard>
      </div>
    </div>
  );
};
