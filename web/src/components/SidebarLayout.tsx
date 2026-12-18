import React, { useEffect, useMemo, useRef, useState } from 'react';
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
  PanelLeftClose,
  PanelLeftOpen,
  Search,
  CornerDownLeft,
} from 'lucide-react';
import {
  getDaysRemaining,
  isTenantExpiringSoon,
  type AdminNavTab,
  type StoreNavTab,
  type Tenant,
} from '../types/models';
import { KbdHint } from './UiPrimitives';

export interface QuickSearchItem {
  id: string;
  group: string;
  title: string;
  subtitle: string;
  badge?: string;
  onSelect: () => void;
}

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
  quickSearchItems?: QuickSearchItem[];
  children: React.ReactNode;
}

const STORE_NAV_GROUPS: Array<{
  section: string;
  items: Array<{ id: StoreNavTab; label: string; icon: React.ComponentType<{ className?: string }> }>;
}> = [
  {
    section: 'Counter',
    items: [
      { id: 'dashboard', label: 'Dashboard', icon: LayoutDashboard },
      { id: 'billing', label: 'Billing POS', icon: ReceiptIndianRupee },
    ],
  },
  {
    section: 'Inventory & Parties',
    items: [
      { id: 'stock', label: 'Stock & Batches', icon: Package },
      { id: 'purchases', label: 'Purchases', icon: Truck },
      { id: 'customers', label: 'Customers & Khata', icon: Users },
      { id: 'suppliers', label: 'Suppliers', icon: Building2 },
      { id: 'returns', label: 'Returns', icon: RotateCcw },
    ],
  },
  {
    section: 'Insights & Admin',
    items: [
      { id: 'reports', label: 'Reports & GST', icon: BarChart3 },
      { id: 'settings', label: 'Settings & Plan', icon: Settings },
      { id: 'support', label: 'Support Chat', icon: MessageSquareText },
    ],
  },
];

const FLAT_STORE_NAV = STORE_NAV_GROUPS.flatMap((g) => g.items);

const ADMIN_NAV: Array<{ id: AdminNavTab; label: string; icon: React.ComponentType<{ className?: string }> }> = [
  { id: 'overview', label: 'Fleet Overview', icon: ShieldCheck },
  { id: 'stores', label: 'Pharmacies', icon: Store },
  { id: 'proofs', label: 'Payment Proofs', icon: FileCheck2 },
  { id: 'revenue', label: 'Revenue Ledger', icon: TrendingUp },
  { id: 'support', label: 'Support Inbox', icon: MessageSquareText },
];

const SIDEBAR_STORAGE_KEY = 'pharmacyos_sidebar_collapsed_v1';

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
  quickSearchItems = [],
  children,
}) => {
  const [mobileOpen, setMobileOpen] = useState(false);
  const [collapsed, setCollapsed] = useState<boolean>(() => {
    try {
      return window.localStorage.getItem(SIDEBAR_STORAGE_KEY) === '1';
    } catch {
      return false;
    }
  });
  const [searchOpen, setSearchOpen] = useState(false);
  const [searchQuery, setSearchQuery] = useState('');
  const [activeIdx, setActiveIdx] = useState(0);
  const searchInputRef = useRef<HTMLInputElement | null>(null);

  const expiringSoon = tenant ? isTenantExpiringSoon(tenant) : false;
  const daysLeft = tenant ? getDaysRemaining(tenant) : 0;

  const toggleCollapsed = () => {
    setCollapsed((prev) => {
      const next = !prev;
      try {
        window.localStorage.setItem(SIDEBAR_STORAGE_KEY, next ? '1' : '0');
      } catch {
        // Ignore storage errors
      }
      return next;
    });
  };

  // Global Ctrl+K / Cmd+K Quick Search listener
  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
        e.preventDefault();
        setSearchOpen((prev) => !prev);
      } else if (e.key === 'Escape' && searchOpen) {
        setSearchOpen(false);
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [searchOpen]);

  useEffect(() => {
    if (searchOpen) {
      setSearchQuery('');
      setActiveIdx(0);
      window.setTimeout(() => searchInputRef.current?.focus(), 20);
    }
  }, [searchOpen]);

  const filteredQuickItems = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    if (!q) return quickSearchItems.slice(0, 14);
    return quickSearchItems
      .filter(
        (it) =>
          it.title.toLowerCase().includes(q) ||
          it.subtitle.toLowerCase().includes(q) ||
          it.group.toLowerCase().includes(q),
      )
      .slice(0, 16);
  }, [quickSearchItems, searchQuery]);

  useEffect(() => {
    setActiveIdx(0);
  }, [searchQuery]);

  const handlePaletteKeyDown = (e: React.KeyboardEvent) => {
    if (filteredQuickItems.length === 0) return;
    if (e.key === 'ArrowDown') {
      e.preventDefault();
      setActiveIdx((i) => (i + 1) % filteredQuickItems.length);
    } else if (e.key === 'ArrowUp') {
      e.preventDefault();
      setActiveIdx((i) => (i - 1 + filteredQuickItems.length) % filteredQuickItems.length);
    } else if (e.key === 'Enter') {
      e.preventDefault();
      const target = filteredQuickItems[activeIdx];
      if (target) {
        target.onSelect();
        setSearchOpen(false);
      }
    }
  };

  const renderNav = (isRail: boolean) => (
    <div className="flex h-full flex-col bg-white border-r border-mineral-outline">
      {/* Brand Header */}
      <div className={`border-b border-mineral-outline-subtle ${isRail ? 'px-2.5 py-3.5' : 'px-4 py-4'}`}>
        <div className={`flex items-center ${isRail ? 'justify-center' : 'justify-between gap-2'}`}>
          <div className="flex items-center gap-2.5 min-w-0">
            <div className="flex h-10 w-10 shrink-0 items-center justify-center overflow-hidden rounded-xl border border-mineral-outline bg-white p-0.5 shadow-sm">
              <img
                src="/pharmacy-os-logo.png"
                alt="PharmacyOS Logo"
                className="h-full w-full object-contain"
              />
            </div>
            {!isRail ? (
              <div className="min-w-0">
                <div className="truncate text-sm font-extrabold tracking-tight text-mineral-ink">PharmacyOS</div>
                <div className="truncate text-[11px] font-semibold text-mineral-muted">
                  {mode === 'admin' ? 'Platform Admin' : tenant?.name || 'Desktop Counter'}
                </div>
              </div>
            ) : null}
          </div>

          {!isRail ? (
            <>
              <button
                type="button"
                className="hidden lg:flex h-8 w-8 items-center justify-center rounded-lg border border-mineral-outline-subtle text-mineral-muted hover:bg-mineral-well hover:text-mineral-ink"
                onClick={toggleCollapsed}
                title="Collapse sidebar"
                aria-label="Collapse sidebar"
              >
                <PanelLeftClose className="h-4 w-4" />
              </button>
              <button
                type="button"
                className="lg:hidden rounded-lg p-1.5 text-mineral-muted hover:bg-mineral-well"
                onClick={() => setMobileOpen(false)}
                aria-label="Close menu"
              >
                <X className="h-5 w-5" />
              </button>
            </>
          ) : null}
        </div>

        {isRail ? (
          <button
            type="button"
            onClick={toggleCollapsed}
            title="Expand sidebar"
            aria-label="Expand sidebar"
            className="mt-2.5 mx-auto flex h-8 w-8 items-center justify-center rounded-lg border border-mineral-outline-subtle bg-mineral-well text-mineral-muted hover:text-mineral-ink"
          >
            <PanelLeftOpen className="h-4 w-4" />
          </button>
        ) : null}

        {/* Store / Admin Mode Switcher */}
        {isPlatformAdmin && !isRail ? (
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
              className={`rounded-lg px-2 py-1.5 text-xs font-bold transition ${tenant ? '' : 'col-span-2'} ${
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
      <nav className={`flex-1 overflow-y-auto ${isRail ? 'px-2 py-3 space-y-1.5' : 'px-3 py-3 space-y-4'}`}>
        {mode === 'store' && tenant ? (
          STORE_NAV_GROUPS.map((grp) => (
            <div key={grp.section} className="space-y-1">
              {!isRail ? (
                <div className="px-2.5 text-[10px] font-extrabold uppercase tracking-wider text-mineral-muted/80">
                  {grp.section}
                </div>
              ) : null}
              {grp.items.map((item) => {
                const Icon = item.icon;
                const active = storeTab === item.id;
                const badge = item.id === 'support' && storeSupportUnread > 0 ? storeSupportUnread : 0;
                return (
                  <button
                    key={item.id}
                    type="button"
                    title={item.label}
                    onClick={() => {
                      onSelectStoreTab(item.id);
                      setMobileOpen(false);
                    }}
                    className={`relative flex w-full items-center ${
                      isRail ? 'justify-center px-2 py-2.5' : 'justify-between px-3 py-2'
                    } rounded-xl text-left text-sm font-semibold transition ${
                      active
                        ? 'bg-mineral-primary-container text-mineral-on-primary-container border border-mineral-primary/25 shadow-sm'
                        : 'text-mineral-muted hover:bg-mineral-well hover:text-mineral-ink border border-transparent'
                    }`}
                  >
                    <span className="flex items-center gap-2.5">
                      <Icon className={`h-4 w-4 shrink-0 ${active ? 'text-mineral-primary' : ''}`} />
                      {!isRail ? <span>{item.label}</span> : null}
                    </span>
                    {badge > 0 ? (
                      <span
                        className={`${
                          isRail ? 'absolute -top-1 -right-1' : ''
                        } rounded-full bg-mineral-error px-1.5 py-0.5 text-[10px] font-bold leading-none text-white`}
                      >
                        {badge}
                      </span>
                    ) : null}
                  </button>
                );
              })}
            </div>
          ))
        ) : (
          <div className="space-y-1">
            {!isRail ? (
              <div className="px-2.5 text-[10px] font-extrabold uppercase tracking-wider text-mineral-muted/80">
                Platform Fleet
              </div>
            ) : null}
            {ADMIN_NAV.map((item) => {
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
                  title={item.label}
                  onClick={() => {
                    onSelectAdminTab(item.id);
                    setMobileOpen(false);
                  }}
                  className={`relative flex w-full items-center ${
                    isRail ? 'justify-center px-2 py-2.5' : 'justify-between px-3 py-2'
                  } rounded-xl text-left text-sm font-semibold transition ${
                    active
                      ? 'bg-mineral-primary-container text-mineral-on-primary-container border border-mineral-primary/25 shadow-sm'
                      : 'text-mineral-muted hover:bg-mineral-well hover:text-mineral-ink border border-transparent'
                  }`}
                >
                  <span className="flex items-center gap-2.5">
                    <Icon className={`h-4 w-4 shrink-0 ${active ? 'text-mineral-primary' : ''}`} />
                    {!isRail ? <span>{item.label}</span> : null}
                  </span>
                  {badge > 0 ? (
                    <span
                      className={`${
                        isRail ? 'absolute -top-1 -right-1' : ''
                      } rounded-full bg-mineral-error px-1.5 py-0.5 text-[10px] font-bold leading-none text-white`}
                    >
                      {badge}
                    </span>
                  ) : null}
                </button>
              );
            })}
          </div>
        )}
      </nav>

      {/* Subscription Pill & Signed-In Footer */}
      <div className={`border-t border-mineral-outline-subtle ${isRail ? 'p-2 space-y-2' : 'p-3 space-y-2.5'}`}>
        {mode === 'store' && tenant && !isRail ? (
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

        {isRail ? (
          <button
            type="button"
            onClick={onSignOut}
            title={`Sign out (${userEmail})`}
            aria-label="Sign out"
            className="mx-auto flex h-9 w-9 items-center justify-center rounded-xl border border-mineral-outline bg-white text-mineral-error hover:bg-mineral-error-bg"
          >
            <LogOut className="h-4 w-4" />
          </button>
        ) : (
          <div className="flex items-center justify-between gap-2 rounded-xl border border-mineral-outline-subtle bg-mineral-well/70 px-3 py-2">
            <div className="min-w-0">
              <div className="truncate text-xs font-bold text-mineral-ink">{userName || 'Store User'}</div>
              <div className="truncate text-[11px] text-mineral-muted">{userEmail}</div>
            </div>
            <button
              type="button"
              onClick={onSignOut}
              title="Sign out"
              aria-label="Sign out"
              className="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg border border-mineral-outline bg-white text-mineral-error hover:bg-mineral-error-bg"
            >
              <LogOut className="h-4 w-4" />
            </button>
          </div>
        )}
      </div>
    </div>
  );

  const currentTitle =
    mode === 'admin'
      ? ADMIN_NAV.find((n) => n.id === adminTab)?.label || 'Admin Console'
      : FLAT_STORE_NAV.find((n) => n.id === storeTab)?.label || 'PharmacyOS';

  return (
    <div className="min-h-screen bg-mineral-bg flex">
      {/* Desktop Collapsible Sidebar */}
      <aside
        className={`hidden lg:block shrink-0 sticky top-0 h-screen transition-[width] duration-200 no-print ${
          collapsed ? 'w-[76px]' : 'w-64'
        }`}
      >
        {renderNav(collapsed)}
      </aside>

      {/* Mobile Drawer */}
      {mobileOpen ? (
        <div className="fixed inset-0 z-50 flex lg:hidden no-print">
          <div className="w-72 max-w-[85vw] h-full">{renderNav(false)}</div>
          <div className="flex-1 bg-black/45" onClick={() => setMobileOpen(false)} />
        </div>
      ) : null}

      {/* Main Column */}
      <div className="flex-1 min-w-0 flex flex-col">
        {/* Sticky Top Command Bar */}
        <header className="sticky top-0 z-30 border-b border-mineral-outline bg-white/95 backdrop-blur px-4 py-2.5 lg:px-7 no-print">
          <div className="max-w-[1600px] mx-auto flex items-center justify-between gap-3">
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
                <div className="flex items-center gap-2">
                  <h1 className="truncate text-base font-extrabold text-mineral-ink">{currentTitle}</h1>
                  {mode === 'store' && tenant ? (
                    <span className="hidden md:inline-flex items-center rounded-md border border-mineral-outline-subtle bg-mineral-well px-2 py-0.5 text-[11px] font-bold text-mineral-muted">
                      {tenant.name}
                    </span>
                  ) : null}
                </div>
                <p className="truncate text-[11px] text-mineral-muted">
                  {mode === 'admin'
                    ? 'Zero-Trust Platform Governance & Live Store Telemetry'
                    : 'Synced real-time across desktop counter & Android app'}
                </p>
              </div>
            </div>

            {/* Global Quick Search Trigger (Desktop & Tablet) */}
            {quickSearchItems.length > 0 ? (
              <button
                type="button"
                onClick={() => setSearchOpen(true)}
                className="hidden md:flex items-center justify-between gap-4 w-72 xl:w-96 rounded-xl border border-mineral-outline bg-mineral-well/80 px-3.5 py-2 text-xs text-mineral-muted transition hover:border-mineral-primary/60 hover:bg-white"
              >
                <span className="flex items-center gap-2 truncate">
                  <Search className="h-3.5 w-3.5 text-mineral-primary shrink-0" />
                  <span className="truncate">Quick jump: medicine, customer, invoice...</span>
                </span>
                <KbdHint keys="Ctrl+K" />
              </button>
            ) : null}

            <div className="flex items-center gap-2">
              {quickSearchItems.length > 0 ? (
                <button
                  type="button"
                  onClick={() => setSearchOpen(true)}
                  aria-label="Open quick search"
                  className="md:hidden flex h-9 w-9 items-center justify-center rounded-xl border border-mineral-outline bg-mineral-well text-mineral-ink"
                >
                  <Search className="h-4 w-4" />
                </button>
              ) : null}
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
                Live Sync
              </span>
            </div>
          </div>
        </header>

        <main className="flex-1 p-4 lg:p-6 max-w-[1600px] w-full mx-auto">{children}</main>
      </div>

      {/* Ctrl+K Command Palette Overlay */}
      {searchOpen ? (
        <div
          className="fixed inset-0 z-50 flex items-start justify-center bg-black/50 p-4 pt-16 backdrop-blur-[2px] no-print"
          onClick={() => setSearchOpen(false)}
        >
          <div
            className="w-full max-w-2xl overflow-hidden rounded-2xl border border-mineral-outline bg-white shadow-2xl"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center gap-3 border-b border-mineral-outline-subtle px-4 py-3">
              <Search className="h-4 w-4 text-mineral-primary shrink-0" />
              <input
                ref={searchInputRef}
                value={searchQuery}
                onChange={(e) => setSearchQuery(e.target.value)}
                onKeyDown={handlePaletteKeyDown}
                placeholder="Jump to screen, medicine, customer Khata, supplier, or invoice..."
                className="flex-1 bg-transparent text-sm font-medium text-mineral-ink placeholder:text-mineral-muted/65 focus:outline-none"
              />
              <button
                type="button"
                onClick={() => setSearchOpen(false)}
                className="rounded-lg border border-mineral-outline px-2 py-0.5 text-[11px] font-semibold text-mineral-muted hover:bg-mineral-well"
              >
                Esc
              </button>
            </div>

            <div className="max-h-[60vh] overflow-y-auto p-2 space-y-1">
              {filteredQuickItems.length === 0 ? (
                <div className="py-10 text-center text-xs text-mineral-muted">
                  No matching screens, medicines, or parties found.
                </div>
              ) : (
                filteredQuickItems.map((it, idx) => (
                  <button
                    key={it.id}
                    type="button"
                    onMouseEnter={() => setActiveIdx(idx)}
                    onClick={() => {
                      it.onSelect();
                      setSearchOpen(false);
                    }}
                    className={`flex w-full items-center justify-between gap-3 rounded-xl px-3.5 py-2.5 text-left transition ${
                      idx === activeIdx
                        ? 'bg-mineral-primary-container text-mineral-on-primary-container'
                        : 'hover:bg-mineral-well text-mineral-ink'
                    }`}
                  >
                    <div className="min-w-0">
                      <div className="flex items-center gap-2">
                        <span className="text-[10px] font-extrabold uppercase tracking-wider text-mineral-primary">
                          {it.group}
                        </span>
                        <span className="truncate text-sm font-bold">{it.title}</span>
                      </div>
                      <div className="truncate text-xs text-mineral-muted">{it.subtitle}</div>
                    </div>
                    <div className="flex items-center gap-2 shrink-0">
                      {it.badge ? (
                        <span className="rounded-full border border-mineral-outline bg-white px-2 py-0.5 text-[11px] font-bold text-mineral-ink">
                          {it.badge}
                        </span>
                      ) : null}
                      {idx === activeIdx ? <CornerDownLeft className="h-3.5 w-3.5 text-mineral-primary" /> : null}
                    </div>
                  </button>
                ))
              )}
            </div>
          </div>
        </div>
      ) : null}
    </div>
  );
};
