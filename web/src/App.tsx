import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { onAuthStateChanged } from 'firebase/auth';
import { doc, onSnapshot } from 'firebase/firestore';
import { Loader2 } from 'lucide-react';
import {
  auth,
  completeRedirectSignInIfNeeded,
  db,
  isFirebaseConfigured,
  signInWithGoogleSecure,
  signOutCleanly,
} from './lib/firebase';
import { formatINR, friendlyErrorMessage } from './lib/security';
import { mapMembership, mapTenant } from './services/mappers';
import {
  checkIsPlatformAdmin,
  subscribeStoreData,
  subscribeStoreSupport,
  subscribeSubscriptionConfig,
  subscribeTenantPaymentProofs,
  upsertUserProfile,
} from './services/pharmacyRepo';
import { subscribeAllSupportThreadsAdmin } from './services/adminRepo';
import {
  DEFAULT_STORE_SETTINGS,
  DEFAULT_SUBSCRIPTION_CONFIG,
  isTenantSubscriptionExpired,
  type AdminNavTab,
  type AuditLog,
  type AuthState,
  type Batch,
  type Customer,
  type CustomerPayment,
  type Membership,
  type PaymentProofRequest,
  type Product,
  type Purchase,
  type PurchaseReturn,
  type Sale,
  type SalesReturn,
  type StoreNavTab,
  type StoreSettings,
  type SubscriptionConfig,
  type Supplier,
  type SupplierPayment,
  type SupportMessage,
  type SupportThread,
} from './types/models';
import { ImageLightbox, MineralCard, ToastBanner, primaryBtnClass } from './components/UiPrimitives';
import { SidebarLayout, type QuickSearchItem } from './components/SidebarLayout';
import {
  CreateStoreOnboardingPage,
  FirebaseConfigMissingPage,
  LockoutStatusPage,
  SignInPage,
  SubscriptionExpiredPage,
} from './pages/AuthPages';
import { DashboardPage } from './pages/DashboardPage';
import { BillingPosPage } from './pages/BillingPosPage';
import { InventoryPage } from './pages/InventoryPage';
import { PurchasesPage } from './pages/PurchasesPage';
import { CustomersPage, SuppliersPage } from './pages/SuppliersCustomersPage';
import { ReportsPage, ReturnsPage } from './pages/ReturnsAndReportsPage';
import { SettingsAndSupportPage } from './pages/SettingsAndSupportPage';
import { AdminConsolePage } from './pages/AdminConsolePage';

export function App() {
  const [authState, setAuthState] = useState<AuthState>(
    isFirebaseConfigured ? { kind: 'LOADING' } : { kind: 'UNCONFIGURED' },
  );
  const [authError, setAuthError] = useState<string | null>(null);
  const [mode, setMode] = useState<'store' | 'admin'>('store');
  const [storeTab, setStoreTab] = useState<StoreNavTab>('dashboard');
  const [adminTab, setAdminTab] = useState<AdminNavTab>('overview');

  // Shared Store Data
  const [products, setProducts] = useState<Product[]>([]);
  const [batches, setBatches] = useState<Batch[]>([]);
  const [sales, setSales] = useState<Sale[]>([]);
  const [purchases, setPurchases] = useState<Purchase[]>([]);
  const [customers, setCustomers] = useState<Customer[]>([]);
  const [suppliers, setSuppliers] = useState<Supplier[]>([]);
  const [staff, setStaff] = useState<Membership[]>([]);
  const [settings, setSettings] = useState<StoreSettings>(DEFAULT_STORE_SETTINGS);
  const [auditLogs, setAuditLogs] = useState<AuditLog[]>([]);
  const [customerPayments, setCustomerPayments] = useState<CustomerPayment[]>([]);
  const [supplierPayments, setSupplierPayments] = useState<SupplierPayment[]>([]);
  const [salesReturns, setSalesReturns] = useState<SalesReturn[]>([]);
  const [purchaseReturns, setPurchaseReturns] = useState<PurchaseReturn[]>([]);

  const [subscriptionConfig, setSubscriptionConfig] = useState<SubscriptionConfig>(DEFAULT_SUBSCRIPTION_CONFIG);
  const [tenantProofs, setTenantProofs] = useState<PaymentProofRequest[]>([]);
  const [supportThread, setSupportThread] = useState<SupportThread | null>(null);
  const [supportMessages, setSupportMessages] = useState<SupportMessage[]>([]);
  const [adminSupportThreads, setAdminSupportThreads] = useState<SupportThread[]>([]);

  const [toast, setToast] = useState<{ error?: string | null; success?: string | null }>({});
  const [zoomSrc, setZoomSrc] = useState<string | null>(null);
  const [sessionRefreshTick, setSessionRefreshTick] = useState(0);

  const toastTimerRef = useRef<number | null>(null);
  const notify = useCallback((msg: string, isError = false) => {
    if (toastTimerRef.current) window.clearTimeout(toastTimerRef.current);
    setToast(isError ? { error: msg } : { success: msg });
    toastTimerRef.current = window.setTimeout(() => setToast({}), 4500);
  }, []);

  const resetAllMemoryState = useCallback(() => {
    setProducts([]);
    setBatches([]);
    setSales([]);
    setPurchases([]);
    setCustomers([]);
    setSuppliers([]);
    setStaff([]);
    setSettings(DEFAULT_STORE_SETTINGS);
    setAuditLogs([]);
    setCustomerPayments([]);
    setSupplierPayments([]);
    setSalesReturns([]);
    setPurchaseReturns([]);
    setTenantProofs([]);
    setSupportThread(null);
    setSupportMessages([]);
    setAdminSupportThreads([]);
    setMode('store');
    setStoreTab('dashboard');
    setAdminTab('overview');
  }, []);

  // Auth + Membership + Tenant Bootstrap
  useEffect(() => {
    if (!isFirebaseConfigured || !auth || !db) return;
    completeRedirectSignInIfNeeded();

    let unsubMem: (() => void) | null = null;
    let unsubTenant: (() => void) | null = null;
    let unsubConfig: (() => void) | null = null;
    let unsubProofs: (() => void) | null = null;
    let unsubSupport: (() => void) | null = null;

    const cleanupSessionSubs = () => {
      unsubMem?.();
      unsubMem = null;
      unsubTenant?.();
      unsubTenant = null;
      unsubConfig?.();
      unsubConfig = null;
      unsubProofs?.();
      unsubProofs = null;
      unsubSupport?.();
      unsubSupport = null;
    };

    const unsubAuth = onAuthStateChanged(auth, async (user) => {
      cleanupSessionSubs();
      if (!user) {
        resetAllMemoryState();
        setAuthState({ kind: 'UNAUTHENTICATED' });
        return;
      }

      setAuthState({ kind: 'LOADING' });
      setAuthError(null);

      // Update profile non-blocking
      upsertUserProfile(user.uid, user.displayName || '', user.email || '').catch(() => {});
      const isAdminPromise = checkIsPlatformAdmin(user.uid, user.email, user.emailVerified);
      unsubConfig = subscribeSubscriptionConfig(setSubscriptionConfig);

      unsubMem = onSnapshot(
        doc(db!, 'memberships', user.uid),
        async (memSnap) => {
          const isAdmin = await isAdminPromise;
          if (!memSnap.exists()) {
            setAuthState({ kind: 'NO_MEMBERSHIP', user, isPlatformAdmin: isAdmin });
            return;
          }

          const membership = mapMembership(memSnap);
          if (membership.status === 'REVOKED' || membership.status === 'INACTIVE') {
            setAuthState({ kind: 'REVOKED', user });
            return;
          }

          if (!membership.tenantId) {
            setAuthState({ kind: 'NO_MEMBERSHIP', user, isPlatformAdmin: isAdmin });
            return;
          }

          unsubProofs?.();
          unsubProofs = subscribeTenantPaymentProofs(user.uid, membership.tenantId, setTenantProofs);

          unsubSupport?.();
          unsubSupport = subscribeStoreSupport(
            user.uid,
            membership.tenantId,
            setSupportThread,
            setSupportMessages,
          );

          unsubTenant?.();
          unsubTenant = onSnapshot(
            doc(db!, 'tenants', membership.tenantId),
            (tenantSnap) => {
              if (!tenantSnap.exists()) {
                setAuthState({ kind: 'NO_MEMBERSHIP', user, isPlatformAdmin: isAdmin });
                return;
              }
              const tenant = mapTenant(tenantSnap);
              if (tenant.status === 'SUSPENDED' || tenant.status === 'ARCHIVED') {
                setAuthState({
                  kind: 'SUSPENDED',
                  user,
                  tenant,
                  isArchived: tenant.status === 'ARCHIVED',
                  isPlatformAdmin: isAdmin,
                });
                return;
              }
              if (isTenantSubscriptionExpired(tenant)) {
                setAuthState({
                  kind: 'SUBSCRIPTION_EXPIRED',
                  user,
                  tenant,
                  membership,
                  isPlatformAdmin: isAdmin,
                });
              } else {
                setAuthState({
                  kind: 'AUTHENTICATED',
                  user,
                  tenant,
                  membership,
                  isPlatformAdmin: isAdmin,
                });
              }
            },
            (err) => {
              setAuthState({ kind: 'ERROR', message: friendlyErrorMessage(err) });
            },
          );
        },
        (err) => {
          setAuthState({ kind: 'ERROR', message: friendlyErrorMessage(err) });
        },
      );
    });

    return () => {
      cleanupSessionSubs();
      unsubAuth();
    };
  }, [resetAllMemoryState, sessionRefreshTick]);

  // Subscribe to Active Store Operational Collections
  const activeTenantId = authState.kind === 'AUTHENTICATED' ? authState.tenant.tenantId : '';
  useEffect(() => {
    if (!activeTenantId) return;
    const unsub = subscribeStoreData(
      activeTenantId,
      {
        onProducts: setProducts,
        onBatches: setBatches,
        onSales: setSales,
        onPurchases: setPurchases,
        onCustomers: setCustomers,
        onSuppliers: setSuppliers,
        onStaff: setStaff,
        onSettings: setSettings,
        onAuditLogs: setAuditLogs,
        onCustomerPayments: setCustomerPayments,
        onSupplierPayments: setSupplierPayments,
        onSalesReturns: setSalesReturns,
        onPurchaseReturns: setPurchaseReturns,
      },
      (err) => notify(friendlyErrorMessage(err), true),
    );
    return () => unsub();
  }, [activeTenantId, notify]);

  // Subscribe to Admin Support Threads when Platform Admin
  const isAdminUser =
    (authState.kind === 'AUTHENTICATED' ||
      authState.kind === 'SUBSCRIPTION_EXPIRED' ||
      authState.kind === 'NO_MEMBERSHIP' ||
      authState.kind === 'SUSPENDED') &&
    authState.isPlatformAdmin;

  useEffect(() => {
    if (!isAdminUser) {
      setAdminSupportThreads([]);
      return;
    }
    const unsub = subscribeAllSupportThreadsAdmin(true, setAdminSupportThreads);
    return () => unsub();
  }, [isAdminUser]);

  // 30s Real-Time Subscription Expiry Enforcer
  useEffect(() => {
    if (authState.kind !== 'AUTHENTICATED' && authState.kind !== 'SUBSCRIPTION_EXPIRED') return;
    const id = window.setInterval(() => {
      setAuthState((prev) => {
        if (prev.kind === 'AUTHENTICATED' && isTenantSubscriptionExpired(prev.tenant)) {
          return { ...prev, kind: 'SUBSCRIPTION_EXPIRED' };
        }
        if (prev.kind === 'SUBSCRIPTION_EXPIRED' && !isTenantSubscriptionExpired(prev.tenant)) {
          return { ...prev, kind: 'AUTHENTICATED' };
        }
        return prev;
      });
    }, 30_000);
    return () => window.clearInterval(id);
  }, [authState.kind]);

  const storeQuickItems = useMemo<QuickSearchItem[]>(() => {
    const navItems: QuickSearchItem[] = [
      { id: 'nav-dash', group: 'Page', title: 'Dashboard', subtitle: 'Today revenue, expiry & counter overview', onSelect: () => setStoreTab('dashboard') },
      { id: 'nav-pos', group: 'Page', title: 'Billing POS', subtitle: 'Create GST sale invoice & FEFO cart', onSelect: () => setStoreTab('billing') },
      { id: 'nav-stock', group: 'Page', title: 'Stock & Batches', subtitle: 'Manage medicines, batches & reorder levels', onSelect: () => setStoreTab('stock') },
      { id: 'nav-pur', group: 'Page', title: 'Purchases', subtitle: 'Record distributor bill & stock inward', onSelect: () => setStoreTab('purchases') },
      { id: 'nav-cust', group: 'Page', title: 'Customers & Khata', subtitle: 'Pending receivables & collections', onSelect: () => setStoreTab('customers') },
      { id: 'nav-supp', group: 'Page', title: 'Suppliers', subtitle: 'Distributor dues & payouts', onSelect: () => setStoreTab('suppliers') },
      { id: 'nav-ret', group: 'Page', title: 'Returns', subtitle: 'Customer & distributor returns', onSelect: () => setStoreTab('returns') },
      { id: 'nav-rep', group: 'Page', title: 'Reports & GST', subtitle: 'GSTR-1 HSN, sales register & CSV export', onSelect: () => setStoreTab('reports') },
      { id: 'nav-set', group: 'Page', title: 'Settings & Plan', subtitle: 'Store GSTIN, staff roster & UPI renewal', onSelect: () => setStoreTab('settings') },
      { id: 'nav-sup', group: 'Page', title: 'Support Chat', subtitle: 'Message Platform Admin with screenshots', onSelect: () => setStoreTab('support') },
    ];
    const medItems: QuickSearchItem[] = products.slice(0, 60).map((p) => ({
      id: `med-${p.id}`,
      group: 'Medicine',
      title: p.name,
      subtitle: `${p.genericName || p.category} • HSN ${p.hsnCode || '3004'}`,
      badge: `${p.totalStock} in stock`,
      onSelect: () => setStoreTab('stock'),
    }));
    const custItems: QuickSearchItem[] = customers.slice(0, 40).map((c) => ({
      id: `cust-${c.id}`,
      group: 'Customer',
      title: c.name,
      subtitle: c.phone || 'Khata customer',
      badge: c.balance > 0 ? `Due ${formatINR(c.balance, false)}` : 'Clear',
      onSelect: () => setStoreTab('customers'),
    }));
    const invItems: QuickSearchItem[] = sales.slice(0, 25).map((s) => ({
      id: `sale-${s.id}`,
      group: 'Invoice',
      title: `${s.invoiceNumber} — ${s.customerName}`,
      subtitle: `${s.items.length} items • ${s.paymentMethod}`,
      badge: formatINR(s.totalAmount, false),
      onSelect: () => setStoreTab('reports'),
    }));
    return [...navItems, ...medItems, ...custItems, ...invItems];
  }, [customers, products, sales]);

  const adminQuickItems = useMemo<QuickSearchItem[]>(
    () => [
      { id: 'adm-ov', group: 'Admin', title: 'Fleet Overview', subtitle: 'Revenue metrics & 6-month trend', onSelect: () => setAdminTab('overview') },
      { id: 'adm-st', group: 'Admin', title: 'Pharmacies', subtitle: 'Inspect stores, pause/activate or adjust trials', onSelect: () => setAdminTab('stores') },
      { id: 'adm-pr', group: 'Admin', title: 'Payment Proofs', subtitle: 'Approve UPI screenshots & edit plan pricing', onSelect: () => setAdminTab('proofs') },
      { id: 'adm-rv', group: 'Admin', title: 'Revenue Ledger', subtitle: 'Filter subscription collections & export CSV', onSelect: () => setAdminTab('revenue') },
      { id: 'adm-sp', group: 'Admin', title: 'Support Inbox', subtitle: 'Reply to store owners & resolve tickets', onSelect: () => setAdminTab('support') },
    ],
    [],
  );

  const handleSignIn = async () => {
    setAuthError(null);
    try {
      await signInWithGoogleSecure();
    } catch (err) {
      setAuthError(friendlyErrorMessage(err, 'Google Sign-In failed.'));
    }
  };

  const handleSignOut = async () => {
    resetAllMemoryState();
    await signOutCleanly();
  };

  // Render Gatekeeper States
  if (authState.kind === 'UNCONFIGURED') {
    return <FirebaseConfigMissingPage />;
  }

  if (authState.kind === 'LOADING') {
    return (
      <div className="min-h-screen bg-mineral-bg flex flex-col items-center justify-center gap-3 p-6">
        <Loader2 className="h-8 w-8 animate-spin text-mineral-primary" />
        <p className="text-sm font-bold text-mineral-muted">Verifying secure PharmacyOS session...</p>
      </div>
    );
  }

  if (authState.kind === 'UNAUTHENTICATED') {
    return <SignInPage onSignIn={handleSignIn} error={authError} />;
  }

  if (authState.kind === 'ERROR') {
    return (
      <div className="min-h-screen bg-mineral-bg flex items-center justify-center p-4">
        <MineralCard className="max-w-md w-full p-6 space-y-4">
          <h2 className="text-base font-extrabold text-mineral-error">Workspace Connection Error</h2>
          <p className="text-sm text-mineral-muted">{authState.message}</p>
          <div className="flex gap-2">
            <button
              type="button"
              onClick={() => setSessionRefreshTick((t) => t + 1)}
              className={primaryBtnClass}
            >
              Retry
            </button>
            <button type="button" onClick={handleSignOut} className="text-sm font-bold text-mineral-error px-3">
              Sign Out
            </button>
          </div>
        </MineralCard>
      </div>
    );
  }

  // Admin Console Standalone Mode for Admin without Store or Switched via Admin Button
  if (mode === 'admin' && isAdminUser) {
    const activeTenant =
      authState.kind === 'AUTHENTICATED' || authState.kind === 'SUBSCRIPTION_EXPIRED'
        ? authState.tenant
        : null;
    const adminUser = authState.user;
    return (
      <>
        <SidebarLayout
          mode="admin"
          onModeChange={setMode}
          isPlatformAdmin={true}
          storeTab={storeTab}
          onSelectStoreTab={setStoreTab}
          adminTab={adminTab}
          onSelectAdminTab={setAdminTab}
          tenant={activeTenant}
          userEmail={adminUser.email || ''}
          userName={adminUser.displayName || 'Admin'}
          storeSupportUnread={supportThread?.unreadByStoreCount || 0}
          adminPendingProofs={0}
          adminUnreadSupport={adminSupportThreads.filter((t) => t.unreadByAdminCount > 0).length}
          onOpenRenewal={() => {
            setMode('store');
            setStoreTab('settings');
          }}
          onSignOut={handleSignOut}
          quickSearchItems={adminQuickItems}
        >
          <AdminConsolePage
            activeTab={adminTab}
            onSelectTab={setAdminTab}
            supportThreads={adminSupportThreads}
            onNotify={notify}
            onZoomImage={setZoomSrc}
          />
        </SidebarLayout>
        <ToastBanner error={toast.error} success={toast.success} onDismiss={() => setToast({})} />
        <ImageLightbox src={zoomSrc} onClose={() => setZoomSrc(null)} />
      </>
    );
  }

  if (authState.kind === 'NO_MEMBERSHIP') {
    return (
      <>
        <CreateStoreOnboardingPage
          userEmail={authState.user.email || ''}
          userName={authState.user.displayName || ''}
          isPlatformAdmin={authState.isPlatformAdmin}
          defaultTrialDays={subscriptionConfig.defaultTrialDays}
          onOpenAdminConsole={() => setMode('admin')}
          onCreated={() => setSessionRefreshTick((t) => t + 1)}
          onSignOut={handleSignOut}
        />
        <ToastBanner error={toast.error} success={toast.success} onDismiss={() => setToast({})} />
      </>
    );
  }

  if (authState.kind === 'REVOKED') {
    return (
      <LockoutStatusPage
        title="Staff Access Revoked"
        description="Your store owner has paused or revoked this account. Please contact your pharmacy administrator."
        tenant={null}
        canChatSupport={false}
        supportThread={null}
        supportMessages={[]}
        isPlatformAdmin={false}
        onOpenAdminConsole={() => {}}
        onSignOut={handleSignOut}
        onZoomImage={setZoomSrc}
      />
    );
  }

  if (authState.kind === 'SUSPENDED') {
    return (
      <>
        <LockoutStatusPage
          title={
            authState.isArchived
              ? `${authState.tenant.name} — Archived Workspace`
              : `${authState.tenant.name} — Account Paused`
          }
          description={
            authState.isArchived
              ? 'This store has been moved to the Archived list by Platform Admin.'
              : 'This store account is currently paused by Platform Admin. Use Support Chat below to request reactivation.'
          }
          tenant={authState.tenant}
          canChatSupport={!authState.isArchived}
          supportThread={supportThread}
          supportMessages={supportMessages}
          isPlatformAdmin={authState.isPlatformAdmin}
          onOpenAdminConsole={() => setMode('admin')}
          onSignOut={handleSignOut}
          onZoomImage={setZoomSrc}
        />
        <ImageLightbox src={zoomSrc} onClose={() => setZoomSrc(null)} />
      </>
    );
  }

  if (authState.kind === 'SUBSCRIPTION_EXPIRED') {
    return (
      <>
        <SubscriptionExpiredPage
          tenant={authState.tenant}
          membership={authState.membership}
          config={subscriptionConfig}
          proofs={tenantProofs}
          supportThread={supportThread}
          supportMessages={supportMessages}
          isPlatformAdmin={authState.isPlatformAdmin}
          onOpenAdminConsole={() => setMode('admin')}
          onSignOut={handleSignOut}
          onZoomImage={setZoomSrc}
        />
        <ImageLightbox src={zoomSrc} onClose={() => setZoomSrc(null)} />
      </>
    );
  }

  // AUTHENTICATED ACTIVE STORE WORKSPACE
  const { tenant, membership, user, isPlatformAdmin } = authState;

  return (
    <>
      <SidebarLayout
        mode="store"
        onModeChange={setMode}
        isPlatformAdmin={isPlatformAdmin}
        storeTab={storeTab}
        onSelectStoreTab={setStoreTab}
        adminTab={adminTab}
        onSelectAdminTab={setAdminTab}
        tenant={tenant}
        userEmail={user.email || ''}
        userName={membership.name || user.displayName || ''}
        storeSupportUnread={supportThread?.unreadByStoreCount || 0}
        adminPendingProofs={0}
        adminUnreadSupport={adminSupportThreads.filter((t) => t.unreadByAdminCount > 0).length}
        onOpenRenewal={() => setStoreTab('settings')}
        onSignOut={handleSignOut}
        quickSearchItems={storeQuickItems}
      >
        {storeTab === 'dashboard' ? (
          <DashboardPage
            settings={settings}
            products={products}
            batches={batches}
            sales={sales}
            purchases={purchases}
            customers={customers}
            suppliers={suppliers}
            onNavigate={setStoreTab}
          />
        ) : null}

        {storeTab === 'billing' ? (
          <BillingPosPage
            tenantId={tenant.tenantId}
            settings={settings}
            products={products}
            batches={batches}
            customers={customers}
            sales={sales}
            onNotify={notify}
          />
        ) : null}

        {storeTab === 'stock' ? (
          <InventoryPage
            tenantId={tenant.tenantId}
            settings={settings}
            products={products}
            batches={batches}
            onNotify={notify}
          />
        ) : null}

        {storeTab === 'purchases' ? (
          <PurchasesPage
            tenantId={tenant.tenantId}
            products={products}
            suppliers={suppliers}
            purchases={purchases}
            onNotify={notify}
          />
        ) : null}

        {storeTab === 'customers' ? (
          <CustomersPage
            tenantId={tenant.tenantId}
            customers={customers}
            payments={customerPayments}
            onNotify={notify}
          />
        ) : null}

        {storeTab === 'suppliers' ? (
          <SuppliersPage
            tenantId={tenant.tenantId}
            suppliers={suppliers}
            payments={supplierPayments}
            onNotify={notify}
          />
        ) : null}

        {storeTab === 'returns' ? (
          <ReturnsPage
            tenantId={tenant.tenantId}
            sales={sales}
            purchases={purchases}
            salesReturns={salesReturns}
            purchaseReturns={purchaseReturns}
            onNotify={notify}
          />
        ) : null}

        {storeTab === 'reports' ? (
          <ReportsPage
            settings={settings}
            products={products}
            sales={sales}
            purchases={purchases}
          />
        ) : null}

        {storeTab === 'settings' || storeTab === 'support' ? (
          <SettingsAndSupportPage
            mode={storeTab}
            tenant={tenant}
            membership={membership}
            settings={settings}
            staff={staff}
            auditLogs={auditLogs}
            subscriptionConfig={subscriptionConfig}
            proofs={tenantProofs}
            supportThread={supportThread}
            supportMessages={supportMessages}
            onZoomImage={setZoomSrc}
            onNotify={notify}
            onOpenSupportTab={() => setStoreTab('support')}
          />
        ) : null}
      </SidebarLayout>

      <ToastBanner error={toast.error} success={toast.success} onDismiss={() => setToast({})} />
      <ImageLightbox src={zoomSrc} onClose={() => setZoomSrc(null)} />
    </>
  );
}

export default App;
