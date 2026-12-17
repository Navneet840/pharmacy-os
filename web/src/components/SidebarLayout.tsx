import React, { useState } from 'react';
import {
  LayoutDashboard,
  ReceiptIndianRupee,
  Package,
  Truck,
  Users,
  Building2,
  RotateCcw,
  BarChart3,
  Settings,
  ShieldCheck,
  Store,
  FileCheck2,
  TrendingUp,
  MessageSquareText,
  LogOut,
  Menu,
  X,
  AlertTriangle,
  Crown,
} from 'lucide-react';
import {
  getDaysRemaining,
  isTenantExpiringSoon,
  type AdminNavTab,
  type StoreNavTab,
  type Tenant,
} from '../types/models';

interface SidebarLayoutProps {
  mode: 'store' | 'admin';
  onModeChange: (mode: 'store' | 'admin') => void;
  isPlatformAdmin: boolean;
  storeTab: StoreNavTab;
  onSelectStoreTab: (tab: StoreNavTab) => void;
  adminTab: AdminNavTab;
  onSelectAdminTab: (tab: AdminNavTab) => void;
  tenant: Tenant | null;
  userEmail: string;
  userName: string;
  storeSupportUnread: number;
  adminPendingProofs: number;
  adminUnreadSupport: number;
  onOpenRenewal: () => void;
  onSignOut: () => void;
  children: React.ReactNode;
}

const STORE_NAV: Array<{ id: StoreNavTab; label: string; icon: React.ComponentType<{ className?: string }> }> = [
  { id: 'dashboard', label: 'Dashboard', icon: LayoutDashboard },
  { id: 'billing', label: 'Billing POS', icon: ReceiptIndianRupee },
  { id: 'stock', label: 'Stock & Batches', icon: Package },
  { id: 'purchases', label: 'Purchases', icon: Truck },
  { id: 'customers', label: 'Customers & Khata', icon: Users },
  { id: 'suppliers', label: 'Suppliers', icon: Building2 },
  { id: 'returns', label: 'Returns', icon: RotateCcw },
  { id: 'reports', label: 'Reports & GST', icon: BarChart3 },
  { id: 'settings', label: 'Settings & Plan', icon: Settings },
  { id: 'support', label: 'Support Chat', icon: MessageSquareText },
];

const ADMIN_NAV: Array<{ id: AdminNavTab; label: string; icon: React.ComponentType<{ className?: string }> }> = [
  { id: 'overview', label: 'Fleet Overview', icon: ShieldCheck },
  { id: 'stores', label: 'Pharmacies', icon: Store },
  { id: 'proofs', label: 'Payment Proofs', icon: FileCheck2 },
  { id: 'revenue', label: 'Revenue Ledger', icon: TrendingUp },
  { id: 'support', label: 'Support Inbox', icon: MessageSquareText },
];

export const SidebarLayout: React.FC<SidebarLayoutProps> = ({
  mode,
  onModeChange,
  isPlatformAdmin,
  storeTab,
  onSelectStoreTab,
  adminTab,
  onSelectAdminTab,
  tenant,
  userEmail,
  userName,
  storeSupportUnread,
  adminPendingProofs,
  adminUnreadSupport,
  onOpenRenewal,
  onSignOut,
  children,
}) => {
  const [mobileOpen, setMobileOpen] = useState(false);

  const expiringSoon = tenant ? isTenantExpiringSoon(tenant) : false;
  const daysLeft = tenant ? getDaysRemaining(tenant) : 0;

  const navContent = (
    <div className="flex h-full flex-col bg-white border-r border-mineral-outline">
      {/* Brand Header */}
      <div className="border-b border-mineral-outline-subtle px-4 py-4">
        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-2.5">
            <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-gradient-to-br from-mineral-hero-start to-mineral-hero-end text-sm font-extrabold text-white shadow-sm">
              Rx
            </div>
            <div className="min-w-0">
              <div className="truncate text-sm font-extrabold tracking-tight text-mineral-ink">PharmacyOS</div>
              <div className="truncate text-[11px] font-semibold text-mineral-muted">
                {mode === 'admin' ? 'Platform Admin Console' : tenant?.name || 'Web Workspace'}
              </div>
            </div>
          </div>
          <button
            type="button"
            className="lg:hidden rounded-lg p-1.5 text-mineral-muted hover:bg-mineral-well"
            onClick={() => setMobileOpen(false)}
          >
            <X className="h-5 w-5" />
          </button>
        </div>

        {/* Store / Admin Mode Switcher */}
        {isPlatformAdmin ? (
          <div className="mt-3 grid grid-cols-2 gap-1 rounded-xl border border-mineral-outline bg-mineral-well p-1">
            {tenant ? (
              <button
                type="button"
                onClick={() => {
                  onModeChange('store');
                  setMobileOpen(false);
                }}
                className={`rounded-lg px-2 py-1.5 text-xs font-bold transition ${
                  mode === 'store'
                    ? 'bg-mineral-primary text-white shadow-sm'
                    : 'text-mineral-muted hover:text-mineral-ink'
                }`}
              >
                My Store
              </button>
            ) : null}
            <button
              type="button"
              onClick={() => {
                onModeChange('admin');
                setMobileOpen(false);
              }}
              className={`rounded-lg px-2 py-1.5 text-xs font-bold transition ${
                tenant ? '' : 'col-span-2'
              } ${
                mode === 'admin'
                  ? 'bg-mineral-primary text-white shadow-sm'
                  : 'text-mineral-muted hover:text-mineral-ink'
              }`}
            >
              Admin Panel
            </button>
          </div>
        ) : null}
      </div>

      {/* Navigation Links */}
      <nav className="flex-1 overflow-y-auto px-3 py-3 space-y-1">
        {mode === 'store' && tenant
          ? STORE_NAV.map((item) => {
              const Icon = item.icon;
              const active = storeTab === item.id;
              const badge = item.id === 'support' && storeSupportUnread > 0 ? storeSupportUnread : 0;
              return (
                <button
                  key={item.id}
                  type="button"
                  onClick={() => {
                    onSelectStoreTab(item.id);
                    setMobileOpen(false);
                  }}
                  className={`flex w-full items-center justify-between rounded-xl px-3 py-2.5 text-left text-sm font-semibold transition ${
                    active
                      ? 'bg-mineral-primary-container text-mineral-on-primary-container border border-mineral-primary/25 shadow-sm'
                      : 'text-mineral-muted hover:bg-mineral-well hover:text-mineral-ink border border-transparent'
                  }`}
                >
                  <span className="flex items-center gap-2.5">
                    <Icon className={`h-4 w-4 ${active ? 'text-mineral-primary' : ''}`} />
                    {item.label}
                  </span>
                  {badge > 0 ? (
                    <span className="rounded-full bg-mineral-error px-2 py-0.5 text-[10px] font-bold text-white">
                      {badge}
                    </span>
                  ) : null}
                </button>
              );
            })
          : ADMIN_NAV.map((item) => {
              const Icon = item.icon;
              const active = adminTab === item.id;
              const badge =
                item.id === 'proofs'
                  ? adminPendingProofs
                  : item.id === 'support'
                    ? adminUnreadSupport
                    : 0;
              return (
                <button
                  key={item.id}
                  type="button"
                  onClick={() => {
                    onSelectAdminTab(item.id);
                    setMobileOpen(false);
                  }}
                  className={`flex w-full items-center justify-between rounded-xl px-3 py-2.5 text-left text-sm font-semibold transition ${
                    active
                      ? 'bg-mineral-primary-container text-mineral-on-primary-container border border-mineral-primary/25 shadow-sm'
                      : 'text-mineral-muted hover:bg-mineral-well hover:text-mineral-ink border border-transparent'
                  }`}
                >
                  <span className="flex items-center gap-2.5">
                    <Icon className={`h-4 w-4 ${active ? 'text-mineral-primary' : ''}`} />
                    {item.label}
                  </span>
                  {badge > 0 ? (
                    <span className="rounded-full bg-mineral-error px-2 py-0.5 text-[10px] font-bold text-white">
                      {badge}
                    </span>
                  ) : null}
                </button>
              );
            })}
      </nav>

      {/* Subscription Pill & Signed-In Footer */}
      <div className="border-t border-mineral-outline-subtle p-3 space-y-2.5">
        {mode === 'store' && tenant ? (
          <button
            type="button"
            onClick={onOpenRenewal}
            className="flex w-full items-center justify-between rounded-xl border border-mineral-outline bg-mineral-well px-3 py-2 text-left transition hover:border-mineral-primary"
          >
            <div>
              <div className="flex items-center gap-1.5 text-[11px] font-bold uppercase tracking-wide text-mineral-primary">
                <Crown className="h-3.5 w-3.5" />
                {tenant.subscriptionPlan} • {tenant.subscriptionStatus}
              </div>
              <div className="text-xs font-semibold text-mineral-ink">{Math.max(0, daysLeft)} days left</div>
            </div>
            <span className="text-[11px] font-bold text-mineral-primary">Renew</span>
          </button>
        ) : null}

        <div className="flex items-center justify-between gap-2 rounded-xl bg-mineral-well/70 px-3 py-2">
          <div className="min-w-0">
            <div className="truncate text-xs font-bold text-mineral-ink">{userName || 'Store User'}</div>
            <div className="truncate text-[11px] text-mineral-muted">{userEmail}</div>
          </div>
          <button
            type="button"
            onClick={onSignOut}
            title="Sign out"
            className="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg border border-mineral-outline bg-white text-mineral-error hover:bg-mineral-error-bg"
          >
            <LogOut className="h-4 w-4" />
          </button>
        </div>
      </div>
    </div>
  );

  return (
    <div className="min-h-screen bg-mineral-bg flex">
      {/* Desktop Sidebar */}
      <aside className="hidden lg:block lg:w-64 lg:shrink-0 lg:sticky lg:top-0 lg:h-screen no-print">
        {navContent}
      </aside>

      {/* Mobile Drawer */}
      {mobileOpen ? (
        <div className="fixed inset-0 z-50 flex lg:hidden no-print">
          <div className="w-72 max-w-[85vw] h-full">{navContent}</div>
          <div className="flex-1 bg-black/45" onClick={() => setMobileOpen(false)} />
        </div>
      ) : null}

      {/* Main Column */}
      <div className="flex-1 min-w-0 flex flex-col">
        {/* Top Bar (Mobile menu + Expiring Soon Strip) */}
        <header className="sticky top-0 z-30 border-b border-mineral-outline bg-white/95 backdrop-blur px-4 py-3 lg:px-7 no-print">
          <div className="flex items-center justify-between gap-3">
            <div className="flex items-center gap-3 min-w-0">
              <button
                type="button"
                onClick={() => setMobileOpen(true)}
                aria-label="Open menu"
                className="lg:hidden flex h-10 w-10 items-center justify-center rounded-xl border border-mineral-outline bg-mineral-well text-mineral-ink"
              >
                <Menu className="h-5 w-5" />
              </button>
              <div className="min-w-0">
                <h1 className="truncate text-base font-extrabold text-mineral-ink">
                  {mode === 'admin'
                    ? ADMIN_NAV.find((n) => n.id === adminTab)?.label || 'Admin Console'
                    : STORE_NAV.find((n) => n.id === storeTab)?.label || 'PharmacyOS'}
                </h1>
                <p className="truncate text-xs text-mineral-muted">
                  {mode === 'admin'
                    ? 'Zero-Trust Platform Governance & Live Store Telemetry'
                    : `${tenant?.name || 'Pharmacy'} • Synced live with Android & Cloud`}
                </p>
              </div>
            </div>

            <div className="flex items-center gap-2">
              {expiringSoon && mode === 'store' ? (
                <button
                  type="button"
                  onClick={onOpenRenewal}
                  className="inline-flex items-center gap-1.5 rounded-xl border border-mineral-warning/40 bg-mineral-warning-bg px-3 py-1.5 text-xs font-bold text-mineral-warning hover:opacity-90"
                >
                  <AlertTriangle className="h-3.5 w-3.5" />
                  Plan ends in {daysLeft}d • Renew
                </button>
              ) : null}
              <span className="hidden sm:inline-flex items-center gap-1.5 rounded-full border border-mineral-success/30 bg-mineral-success-bg px-2.5 py-1 text-[11px] font-bold text-mineral-success">
                <span className="h-1.5 w-1.5 rounded-full bg-mineral-success" />
                Live Firebase Sync
              </span>
            </div>
          </div>
        </header>

        <main className="flex-1 p-4 lg:p-7 max-w-[1440px] w-full mx-auto">{children}</main>
      </div>
    </div>
  );
};
