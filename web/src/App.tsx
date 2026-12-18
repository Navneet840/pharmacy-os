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
import { computeDuesOverview, getSaleDueAmount } from './lib/duesEngine';
import { formatINR, friendlyErrorMessage } from './lib/security';
import { mapMembership, mapTenant } from './services/mappers';
import {
  checkIsPlatformAdmin,
  fetchOlderPurchases,
  fetchOlderSales,
  fetchUnpaidPurchasesForSupplier,
  fetchUnpaidSalesForCustomer,
  recordCustomerPaymentTx,
  recordSupplierPaymentTx,
  subscribeAuditLogs,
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
import {
  ImageLightbox,
  MineralCard,
  Modal,
  ToastBanner,
  inputClass,
  labelClass,
  primaryBtnClass,
  secondaryBtnClass,
} from './components/UiPrimitives';
import { SidebarLayout, type QuickSearchItem } from './components/SidebarLayout';
import { TaxInvoiceModal } from './components/TaxInvoiceModal';
import {
  normalizePurchaseToInvoice,
  normalizeSaleToInvoice,
  type NormalizedInvoice,
} from './lib/invoicePdf';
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

  const [olderSales, setOlderSales] = useState<Sale[]>([]);
  const [olderPurchases, setOlderPurchases] = useState<Purchase[]>([]);
  const [hasMoreOlderSales, setHasMoreOlderSales] = useState(true);
  const [hasMoreOlderPurchases, setHasMoreOlderPurchases] = useState(true);
  const [loadingOlderSales, setLoadingOlderSales] = useState(false);
  const [loadingOlderPurchases, setLoadingOlderPurchases] = useState(false);
  const [auditTabActive, setAuditTabActive] = useState(false);
  const [loadingAuditLogs, setLoadingAuditLogs] = useState(false);

  const [subscriptionConfig, setSubscriptionConfig] = useState<SubscriptionConfig>(DEFAULT_SUBSCRIPTION_CONFIG);
  const [tenantProofs, setTenantProofs] = useState<PaymentProofRequest[]>([]);
  const [supportThread, setSupportThread] = useState<SupportThread | null>(null);
  const [supportMessages, setSupportMessages] = useState<SupportMessage[]>([]);
  const [adminSupportThreads, setAdminSupportThreads] = useState<SupportThread[]>([]);

  const [toast, setToast] = useState<{ error?: string | null; success?: string | null }>({});
  const [zoomSrc, setZoomSrc] = useState<string | null>(null);
  const [activeInvoice, setActiveInvoice] = useState<NormalizedInvoice | null>(null);
  const [sessionRefreshTick, setSessionRefreshTick] = useState(0);

  const [settleTarget, setSettleTarget] = useState<{
    kind: 'SALE' | 'PURCHASE';
    docId: string;
    invoiceNumber: string;
    partyId: string;
    partyName: string;
    partyPhone?: string;
    outstanding: number;
    accountTotalDue?: number;
    totalAmount: number;
  } | null>(null);
  const [settleAmount, setSettleAmount] = useState('');
  const [settleMethod, setSettleMethod] = useState('Cash');
  const [settleRef, setSettleRef] = useState('');
  const [settling, setSettling] = useState(false);

  const duesOverview = useMemo(() => computeDuesOverview(customers, sales), [customers, sales]);

  const openSaleInvoice = useCallback(
    (sale: Sale) => {
      setActiveInvoice(normalizeSaleToInvoice(sale, settings, customers, products, batches));
    },
    [batches, customers, products, settings],
  );

  const openPurchaseInvoice = useCallback(
    (purchase: Purchase) => {
      setActiveInvoice(normalizePurchaseToInvoice(purchase, settings, suppliers, products, batches));
    },
    [batches, products, settings, suppliers],
  );

  const openSettleSale = useCallback(
    (sale: Sale) => {
      const due = getSaleDueAmount(sale);
      if (due <= 0.01) return;
      const acctDue = sale.customerId ? duesOverview.accountByCustomerId.get(sale.customerId)?.effectiveDue : undefined;
      setSettleTarget({
        kind: 'SALE',
        docId: sale.id,
        invoiceNumber: sale.invoiceNumber,
        partyId: sale.customerId,
        partyName: sale.customerName || 'Walk-in Customer',
        partyPhone: sale.customerPhone || '',
        outstanding: due,
        accountTotalDue: acctDue && acctDue > due + 0.01 ? acctDue : undefined,
        totalAmount: sale.totalAmount,
      });
      setSettleAmount(String(due));
      setSettleMethod('Cash');
      setSettleRef(sale.invoiceNumber);
    },
    [duesOverview],
  );

  const openSettleCustomer = useCallback((customer: Customer, effectiveDue: number) => {
    if (effectiveDue <= 0.01) return;
    setSettleTarget({
      kind: 'SALE',
      docId: '',
      invoiceNumber: 'All Open Dues',
      partyId: customer.id,
      partyName: customer.name || 'Walk-in Customer',
      partyPhone: customer.phone || '',
      outstanding: effectiveDue,
      accountTotalDue: effectiveDue,
      totalAmount: effectiveDue,
    });
    setSettleAmount(String(effectiveDue));
    setSettleMethod('Cash');
    setSettleRef('');
  }, []);

  const openSettlePurchase = useCallback((pur: Purchase) => {
    if (pur.outstanding <= 0.01) return;
    setSettleTarget({
      kind: 'PURCHASE',
      docId: pur.id,
      invoiceNumber: pur.invoiceNumber,
      partyId: pur.supplierId,
      partyName: pur.supplierName || 'General Supplier',
      outstanding: pur.outstanding,
      totalAmount: pur.totalAmount,
    });
    setSettleAmount(String(pur.outstanding));
    setSettleMethod('Bank Transfer');
    setSettleRef(pur.invoiceNumber);
  }, []);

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
    setOlderSales([]);
    setOlderPurchases([]);
    setHasMoreOlderSales(true);
    setHasMoreOlderPurchases(true);
    setAuditTabActive(false);
    setTenantProofs([]);
    setSupportThread(null);
    setSupportMessages([]);
    setAdminSupportThreads([]);
    setActiveInvoice(null);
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
    setOlderSales([]);
    setOlderPurchases([]);
    setHasMoreOlderSales(true);
    setHasMoreOlderPurchases(true);
    const unsub = subscribeStoreData(
      activeTenantId,
      {
        onProducts: setProducts,
        onBatches: setBatches,
        onSales: (live) => {
          setSales(live);
          setHasMoreOlderSales((prev) => (olderSales.length === 0 ? live.length >= 300 : prev));
        },
        onPurchases: (live) => {
          setPurchases(live);
          setHasMoreOlderPurchases((prev) => (olderPurchases.length === 0 ? live.length >= 300 : prev));
        },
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
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [activeTenantId, notify]);

  // Lazy-subscribe audit_logs only when Settings → Audit tab is active.
  useEffect(() => {
    if (!activeTenantId || !auditTabActive) return;
    setLoadingAuditLogs(true);
    const unsub = subscribeAuditLogs(
      activeTenantId,
      (logs) => {
        setAuditLogs(logs);
        setLoadingAuditLogs(false);
      },
      (err) => {
        setLoadingAuditLogs(false);
        notify(friendlyErrorMessage(err), true);
      },
      100,
    );
    return () => unsub();
  }, [activeTenantId, auditTabActive, notify]);

  const mergedSales = useMemo(() => {
    if (olderSales.length === 0) return sales;
    const map = new Map<string, Sale>();
    for (const s of sales) map.set(s.id, s);
    for (const s of olderSales) {
      if (!map.has(s.id)) map.set(s.id, s);
    }
    return Array.from(map.values()).sort((a, b) => b.timestamp - a.timestamp);
  }, [olderSales, sales]);

  const mergedPurchases = useMemo(() => {
    if (olderPurchases.length === 0) return purchases;
    const map = new Map<string, Purchase>();
    for (const p of purchases) map.set(p.id, p);
    for (const p of olderPurchases) {
      if (!map.has(p.id)) map.set(p.id, p);
    }
    return Array.from(map.values()).sort((a, b) => b.timestamp - a.timestamp);
  }, [olderPurchases, purchases]);

  const handleLoadOlderSales = useCallback(async () => {
    if (!activeTenantId || loadingOlderSales || !hasMoreOlderSales) return;
    setLoadingOlderSales(true);
    try {
      const oldestTs = mergedSales.reduce(
        (min, s) => (s.timestamp > 0 && s.timestamp < min ? s.timestamp : min),
        mergedSales[0]?.timestamp || 0,
      );
      const fetched = await fetchOlderSales(activeTenantId, oldestTs, 300);
      setOlderSales((prev) => {
        const seen = new Set([...sales.map((s) => s.id), ...prev.map((s) => s.id)]);
        const added = fetched.filter((s) => !seen.has(s.id));
        setHasMoreOlderSales(fetched.length >= 300 && added.length > 0);
        return added.length > 0 ? [...prev, ...added] : prev;
      });
    } catch (err) {
      notify(friendlyErrorMessage(err), true);
    } finally {
      setLoadingOlderSales(false);
    }
  }, [activeTenantId, hasMoreOlderSales, loadingOlderSales, mergedSales, notify, sales]);

  const handleLoadOlderPurchases = useCallback(async () => {
    if (!activeTenantId || loadingOlderPurchases || !hasMoreOlderPurchases) return;
    setLoadingOlderPurchases(true);
    try {
      const oldestTs = mergedPurchases.reduce(
        (min, p) => (p.timestamp > 0 && p.timestamp < min ? p.timestamp : min),
        mergedPurchases[0]?.timestamp || 0,
      );
      const fetched = await fetchOlderPurchases(activeTenantId, oldestTs, 300);
      setOlderPurchases((prev) => {
        const seen = new Set([...purchases.map((p) => p.id), ...prev.map((p) => p.id)]);
        const added = fetched.filter((p) => !seen.has(p.id));
        setHasMoreOlderPurchases(fetched.length >= 300 && added.length > 0);
        return added.length > 0 ? [...prev, ...added] : prev;
      });
    } catch (err) {
      notify(friendlyErrorMessage(err), true);
    } finally {
      setLoadingOlderPurchases(false);
    }
  }, [activeTenantId, hasMoreOlderPurchases, loadingOlderPurchases, mergedPurchases, notify, purchases]);

  const handleLoadUnpaidForCustomer = useCallback(
    async (customerId: string): Promise<number> => {
      if (!activeTenantId || !customerId) return 0;
      const list = await fetchUnpaidSalesForCustomer(activeTenantId, customerId, 200);
      if (list.length > 0) {
        setOlderSales((prev) => {
          const map = new Map<string, Sale>();
          for (const s of prev) map.set(s.id, s);
          for (const s of list) map.set(s.id, s);
          return Array.from(map.values());
        });
      }
      return list.length;
    },
    [activeTenantId],
  );

  const handleLoadUnpaidForSupplier = useCallback(
    async (supplierId: string): Promise<number> => {
      if (!activeTenantId || !supplierId) return 0;
      const list = await fetchUnpaidPurchasesForSupplier(activeTenantId, supplierId, 200);
      if (list.length > 0) {
        setOlderPurchases((prev) => {
          const map = new Map<string, Purchase>();
          for (const p of prev) map.set(p.id, p);
          for (const p of list) map.set(p.id, p);
          return Array.from(map.values());
        });
      }
      return list.length;
    },
    [activeTenantId],
  );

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
    const invItems: QuickSearchItem[] = [
      ...sales.slice(0, 20).map((s) => ({
        id: `sale-${s.id}`,
        group: 'Invoice' as const,
        title: `${s.invoiceNumber} — ${s.customerName}`,
        subtitle: `Sale • ${s.items.length} items • ${s.paymentMethod}`,
        badge: formatINR(s.totalAmount, false),
        onSelect: () => openSaleInvoice(s),
      })),
      ...purchases.slice(0, 15).map((p) => ({
        id: `pur-${p.id}`,
        group: 'Invoice' as const,
        title: `${p.invoiceNumber} — ${p.supplierName}`,
        subtitle: `Purchase • ${p.items.length} items • ${p.paymentStatus === 'UNPAID' ? 'UDHAR' : p.paymentStatus}`,
        badge: formatINR(p.totalAmount, false),
        onSelect: () => openPurchaseInvoice(p),
      })),
    ];
    return [...navItems, ...medItems, ...custItems, ...invItems];
  }, [customers, openPurchaseInvoice, openSaleInvoice, products, purchases, sales]);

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
            onOpenSaleInvoice={openSaleInvoice}
            onCollectSaleDue={openSettleSale}
            onCollectCustomerDue={openSettleCustomer}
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
            onOpenSaleInvoice={openSaleInvoice}
            onCollectSaleDue={openSettleSale}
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
            settings={settings}
            products={products}
            suppliers={suppliers}
            purchases={purchases}
            onOpenPurchaseInvoice={openPurchaseInvoice}
            onPayPurchase={openSettlePurchase}
            onNotify={notify}
          />
        ) : null}

        {storeTab === 'customers' ? (
          <CustomersPage
            tenantId={tenant.tenantId}
            customers={customers}
            payments={customerPayments}
            sales={mergedSales}
            onOpenSaleInvoice={openSaleInvoice}
            onCollectUnlinkedSale={openSettleSale}
            onLoadOlderUnpaidBills={handleLoadUnpaidForCustomer}
            onNotify={notify}
          />
        ) : null}

        {storeTab === 'suppliers' ? (
          <SuppliersPage
            tenantId={tenant.tenantId}
            suppliers={suppliers}
            payments={supplierPayments}
            purchases={mergedPurchases}
            onOpenPurchaseInvoice={openPurchaseInvoice}
            onPayUnlinkedPurchase={openSettlePurchase}
            onLoadOlderUnpaidBills={handleLoadUnpaidForSupplier}
            onNotify={notify}
          />
        ) : null}

        {storeTab === 'returns' ? (
          <ReturnsPage
            tenantId={tenant.tenantId}
            sales={mergedSales}
            purchases={mergedPurchases}
            salesReturns={salesReturns}
            purchaseReturns={purchaseReturns}
            onNotify={notify}
          />
        ) : null}

        {storeTab === 'reports' ? (
          <ReportsPage
            settings={settings}
            products={products}
            sales={mergedSales}
            purchases={mergedPurchases}
            onOpenSaleInvoice={openSaleInvoice}
            onOpenPurchaseInvoice={openPurchaseInvoice}
            onCollectSaleDue={openSettleSale}
            onPayPurchaseUdhar={openSettlePurchase}
            hasMoreOlderSales={hasMoreOlderSales}
            isLoadingOlderSales={loadingOlderSales}
            onLoadOlderSales={handleLoadOlderSales}
            hasMoreOlderPurchases={hasMoreOlderPurchases}
            isLoadingOlderPurchases={loadingOlderPurchases}
            onLoadOlderPurchases={handleLoadOlderPurchases}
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
            isLoadingAuditLogs={loadingAuditLogs}
            onAuditTabToggle={setAuditTabActive}
          />
        ) : null}
      </SidebarLayout>

      <TaxInvoiceModal
        invoice={activeInvoice}
        onClose={() => {
          if (!settleTarget) setActiveInvoice(null);
        }}
        onNotify={notify}
        onSettleInvoice={(inv) => {
          const acctDue =
            inv.kind === 'SALE' && inv.partyId
              ? duesOverview.accountByCustomerId.get(inv.partyId)?.effectiveDue
              : undefined;
          setSettleTarget({
            kind: inv.kind,
            docId: inv.docId,
            invoiceNumber: inv.invoiceNumber,
            partyId: inv.partyId,
            partyName: inv.partyName,
            partyPhone: inv.partyPhone || '',
            outstanding: inv.outstanding,
            accountTotalDue: acctDue && acctDue > inv.outstanding + 0.01 ? acctDue : undefined,
            totalAmount: inv.totalAmount,
          });
          setSettleAmount(String(inv.outstanding));
          setSettleMethod(inv.kind === 'SALE' ? 'Cash' : 'Bank Transfer');
          setSettleRef(inv.invoiceNumber);
        }}
      />

      <Modal
        open={Boolean(settleTarget)}
        onClose={() => setSettleTarget(null)}
        title={
          settleTarget?.kind === 'SALE'
            ? settleTarget?.docId
              ? `Collect Due • ${settleTarget?.invoiceNumber || ''}`
              : `Collect Dues • ${settleTarget?.partyName || ''}`
            : `Pay Udhar • ${settleTarget?.invoiceNumber || ''}`
        }
        subtitle={
          settleTarget?.accountTotalDue && settleTarget?.docId
            ? `${settleTarget.partyName}${settleTarget.partyPhone ? ` (${settleTarget.partyPhone})` : ''} • Bill ${formatINR(settleTarget.outstanding)} • Total Khata ${formatINR(settleTarget.accountTotalDue)}`
            : `${settleTarget?.partyName || ''}${settleTarget?.partyPhone ? ` (${settleTarget.partyPhone})` : ''} • Outstanding ${formatINR(settleTarget?.outstanding || 0)}`
        }
      >
        <form
          onSubmit={async (e) => {
            e.preventDefault();
            if (!settleTarget || settling) return;
            const amt = Number(settleAmount) || 0;
            if (amt <= 0) return;
            setSettling(true);
            try {
              if (settleTarget.kind === 'SALE') {
                await recordCustomerPaymentTx({
                  tenantId: tenant.tenantId,
                  customerId: settleTarget.partyId || undefined,
                  customerName: settleTarget.partyName,
                  customerPhone: settleTarget.partyPhone || undefined,
                  saleId: settleTarget.docId || undefined,
                  amount: amt,
                  paymentMethod: settleMethod,
                  reference: settleRef,
                });
              } else {
                await recordSupplierPaymentTx({
                  tenantId: tenant.tenantId,
                  supplierId: settleTarget.partyId || undefined,
                  supplierName: settleTarget.partyName,
                  purchaseId: settleTarget.docId,
                  amount: amt,
                  paymentMethod: settleMethod,
                  reference: settleRef,
                });
              }

              setActiveInvoice((cur) => {
                if (!cur || !settleTarget.docId || cur.docId !== settleTarget.docId) return cur;
                const applied = Math.min(cur.outstanding, amt);
                const newPaid = Math.min(cur.totalAmount, cur.amountPaid + applied);
                const newOut = Math.max(0, cur.totalAmount - newPaid);
                const nextStatus: 'PAID' | 'PARTIAL' | 'UNPAID' =
                  newOut <= 0.01 ? 'PAID' : newPaid > 0.01 ? 'PARTIAL' : 'UNPAID';
                return {
                  ...cur,
                  amountPaid: newPaid,
                  outstanding: newOut,
                  paymentStatus: nextStatus,
                  upiPayableAmount: newOut > 0.01 ? newOut : cur.totalAmount,
                  copyLabel:
                    cur.kind === 'PURCHASE'
                      ? nextStatus === 'PAID'
                        ? 'PAID PURCHASE BILL'
                        : nextStatus === 'PARTIAL'
                          ? 'PARTIAL UDHAR BILL'
                          : 'CREDIT / UDHAR BILL'
                      : cur.copyLabel,
                };
              });

              notify(
                settleTarget.kind === 'SALE'
                  ? `Collected ${formatINR(amt)} from ${settleTarget.partyName}`
                  : `Paid ${formatINR(amt)} for ${settleTarget.invoiceNumber}`,
              );
              setSettleTarget(null);
            } catch (err) {
              notify(friendlyErrorMessage(err, 'Failed to record payment.'), true);
            } finally {
              setSettling(false);
            }
          }}
          className="space-y-3"
        >
          <div>
            <div className="flex items-center justify-between mb-1">
              <label className={`${labelClass} mb-0`}>Amount (₹) *</label>
              <div className="flex gap-1">
                <button
                  type="button"
                  onClick={() => setSettleAmount(String(settleTarget?.outstanding || 0))}
                  className="rounded-md border border-mineral-outline bg-mineral-well px-2 py-0.5 text-[10px] font-bold text-mineral-ink hover:border-mineral-primary"
                >
                  {settleTarget?.docId ? 'Bill Due' : 'All Dues'}
                </button>
                {settleTarget?.accountTotalDue && settleTarget?.docId ? (
                  <button
                    type="button"
                    onClick={() => setSettleAmount(String(settleTarget.accountTotalDue))}
                    className="rounded-md border border-amber-500/40 bg-amber-50 px-2 py-0.5 text-[10px] font-bold text-amber-900 hover:bg-amber-100"
                  >
                    All Dues
                  </button>
                ) : null}
                <button
                  type="button"
                  onClick={() =>
                    setSettleAmount(String(Math.max(1, Math.round(((settleTarget?.outstanding || 0) / 2) * 100) / 100)))
                  }
                  className="rounded-md border border-mineral-outline bg-mineral-well px-2 py-0.5 text-[10px] font-bold text-mineral-ink hover:border-mineral-primary"
                >
                  Half
                </button>
              </div>
            </div>
            <input
              type="number"
              step="0.01"
              min="0.01"
              required
              value={settleAmount}
              onChange={(e) => setSettleAmount(e.target.value)}
              className={inputClass}
            />
          </div>

          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className={labelClass}>Method</label>
              <select value={settleMethod} onChange={(e) => setSettleMethod(e.target.value)} className={inputClass}>
                {settleTarget?.kind === 'SALE' ? (
                  <>
                    <option>Cash</option>
                    <option>UPI</option>
                    <option>Card</option>
                  </>
                ) : (
                  <>
                    <option>Bank Transfer</option>
                    <option>UPI</option>
                    <option>Cash</option>
                    <option>Cheque</option>
                  </>
                )}
              </select>
            </div>
            <div>
              <label className={labelClass}>Reference / UTR</label>
              <input value={settleRef} onChange={(e) => setSettleRef(e.target.value)} placeholder="Optional" className={inputClass} />
            </div>
          </div>

          <div className="flex justify-end gap-2 pt-2">
            <button type="button" onClick={() => setSettleTarget(null)} className={secondaryBtnClass}>
              Cancel
            </button>
            <button type="submit" disabled={settling} className={primaryBtnClass}>
              {settling ? <Loader2 className="h-4 w-4 animate-spin" /> : null}
              {settleTarget?.kind === 'SALE' ? 'Confirm Collection' : 'Confirm Payout'}
            </button>
          </div>
        </form>
      </Modal>

      <ToastBanner error={toast.error} success={toast.success} onDismiss={() => setToast({})} />
      <ImageLightbox src={zoomSrc} onClose={() => setZoomSrc(null)} />
    </>
  );
}

export default App;
