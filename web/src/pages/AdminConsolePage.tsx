import React, { useEffect, useMemo, useState } from 'react';
import {
  RefreshCw,
  Download,
  Eye,
  CheckCircle2,
  XCircle,
  PauseCircle,
  PlayCircle,
  Archive,
  RotateCcw,
  CalendarPlus,
  IndianRupee,
  Save,
  Upload,
  Loader2,
  Trash2,
} from 'lucide-react';
import {
  compressImageFileToBase64,
  downloadCsvFile,
  formatDate,
  formatDateTime,
  formatINR,
  friendlyErrorMessage,
  safeImageDataUrl,
} from '../lib/security';
import {
  approvePaymentProofAdmin,
  clearAllReviewedScreenshotsAdmin,
  clearPaymentProofScreenshotAdmin,
  clearSupportMessagePhotoAdmin,
  clearSupportThreadPhotosAdmin,
  extendStoreTrialAdmin,
  fetchAdminDashboardBundle,
  fetchAdminStoreDetail,
  fetchReviewedPaymentProofsAdmin,
  getStoreDueSummary,
  markSupportReadByAdmin,
  recordManualSubscriptionPaymentAdmin,
  rejectPaymentProofAdmin,
  saveSubscriptionConfigAdmin,
  sendAdminSupportReply,
  subscribeAdminSupportMessages,
  toggleSupportStatusAdmin,
  updateTenantStatusAdmin,
} from '../services/adminRepo';
import {
  DEFAULT_SUBSCRIPTION_CONFIG,
  type AdminNavTab,
  type AdminPharmacySummary,
  type AdminStats,
  type AdminStoreDetail,
  type MonthlyRevenueBucket,
  type PaymentProofRequest,
  type SubscriptionConfig,
  type SubscriptionPayment,
  type SupportMessage,
  type SupportThread,
} from '../types/models';
import { SupportChatPanel } from '../components/SupportChatPanel';
import {
  HeroEmeraldCard,
  MetricWell,
  MineralCard,
  Modal,
  SafeImageThumbnail,
  StatusBadge,
  inputClass,
  labelClass,
  primaryBtnClass,
  secondaryBtnClass,
  tableBodyRowClass,
  tableHeadRowClass,
} from '../components/UiPrimitives';

interface AdminConsolePageProps {
  activeTab: AdminNavTab;
  onSelectTab: (tab: AdminNavTab) => void;
  supportThreads: SupportThread[];
  onNotify: (msg: string, isError?: boolean) => void;
  onZoomImage: (src: string) => void;
}

export const AdminConsolePage: React.FC<AdminConsolePageProps> = ({
  activeTab,
  onSelectTab,
  supportThreads,
  onNotify,
  onZoomImage,
}) => {
  const [loading, setLoading] = useState(true);
  const [stats, setStats] = useState<AdminStats | null>(null);
  const [pharmacies, setPharmacies] = useState<AdminPharmacySummary[]>([]);
  const [config, setConfig] = useState<SubscriptionConfig>(DEFAULT_SUBSCRIPTION_CONFIG);
  const [proofs, setProofs] = useState<PaymentProofRequest[]>([]);
  const [proofCounts, setProofCounts] = useState<{ PENDING: number; APPROVED: number; REJECTED: number; ALL: number }>({
    PENDING: 0,
    APPROVED: -1,
    REJECTED: -1,
    ALL: -1,
  });
  const [loadedProofTabs, setLoadedProofTabs] = useState<Record<string, boolean>>({ PENDING: true });
  const [loadingProofs, setLoadingProofs] = useState(false);
  const [hasMoreProofs, setHasMoreProofs] = useState(false);
  const [payments, setPayments] = useState<SubscriptionPayment[]>([]);
  const [buckets, setBuckets] = useState<MonthlyRevenueBucket[]>([]);

  const [search, setSearch] = useState('');
  const [storeFilter, setStoreFilter] = useState<'ALL' | 'ACTIVE' | 'TRIAL' | 'FEE_DUE' | 'SUSPENDED' | 'ARCHIVED'>('ALL');
  const [proofFilter, setProofFilter] = useState<'PENDING' | 'APPROVED' | 'REJECTED' | 'ALL'>('PENDING');
  const [revenueMonth, setRevenueMonth] = useState<string>('ALL');

  // Store Detail Modal
  const [selectedStore, setSelectedStore] = useState<AdminPharmacySummary | null>(null);
  const [storeDetail, setStoreDetail] = useState<AdminStoreDetail | null>(null);
  const [actionBusy, setActionBusy] = useState(false);

  // Manual Payment Modal
  const [payModalStore, setPayModalStore] = useState<AdminPharmacySummary | null>(null);
  const [payPlan, setPayPlan] = useState<'MONTHLY' | 'YEARLY'>('MONTHLY');
  const [payAmt, setPayAmt] = useState('499');
  const [payDays, setPayDays] = useState('30');
  const [payMethod, setPayMethod] = useState('UPI');
  const [payRef, setPayRef] = useState('');
  const [payNotes, setPayNotes] = useState('');

  // Trial Extension Modal
  const [trialModalStore, setTrialModalStore] = useState<AdminPharmacySummary | null>(null);
  const [trialDaysInput, setTrialDaysInput] = useState('30');
  const [trialReset, setTrialReset] = useState(false);

  // Config Editor State
  const [cfgForm, setCfgForm] = useState<SubscriptionConfig>(DEFAULT_SUBSCRIPTION_CONFIG);
  const [savingCfg, setSavingCfg] = useState(false);

  // Admin Support Chat State
  const [activeChatTenantId, setActiveChatTenantId] = useState<string | null>(null);
  const [chatMsgs, setChatMsgs] = useState<SupportMessage[]>([]);
  const [supportFilter, setSupportFilter] = useState<'ALL' | 'OPEN' | 'RESOLVED'>('ALL');

  const reloadBundle = async () => {
    setLoading(true);
    try {
      const b = await fetchAdminDashboardBundle();
      setPharmacies(b.pharmacies);
      setConfig(b.config);
      setCfgForm(b.config);
      setProofs((prev) => {
        const reviewed = prev.filter((p) => p.status !== 'PENDING');
        const map = new Map<string, PaymentProofRequest>();
        for (const p of [...b.proofs, ...reviewed]) map.set(p.id, p);
        return Array.from(map.values()).sort((a, c) => {
          const ap = a.status === 'PENDING' ? 0 : 1;
          const cp = c.status === 'PENDING' ? 0 : 1;
          return ap !== cp ? ap - cp : c.submittedAt - a.submittedAt;
        });
      });
      setProofCounts(b.proofCounts);
      setPayments(b.payments);
      setStats(b.stats);
      setBuckets(b.buckets);
    } catch (err) {
      onNotify(friendlyErrorMessage(err, 'Failed to load admin telemetry.'), true);
    } finally {
      setLoading(false);
    }
  };

  const loadProofTab = async (status: 'PENDING' | 'APPROVED' | 'REJECTED' | 'ALL', loadMore = false) => {
    if (loadingProofs) return;
    setLoadingProofs(true);
    try {
      const pool = status === 'ALL' ? proofs : proofs.filter((p) => p.status === status);
      const beforeSubmittedAtMs = loadMore && pool.length > 0 ? Math.min(...pool.map((p) => p.submittedAt)) : undefined;
      const fetched = await fetchReviewedPaymentProofsAdmin({ status, beforeSubmittedAtMs, limitCount: 30 });
      setProofs((prev) => {
        const map = new Map<string, PaymentProofRequest>();
        for (const p of [...prev, ...fetched]) map.set(p.id, p);
        return Array.from(map.values()).sort((a, c) => {
          const ap = a.status === 'PENDING' ? 0 : 1;
          const cp = c.status === 'PENDING' ? 0 : 1;
          return ap !== cp ? ap - cp : c.submittedAt - a.submittedAt;
        });
      });
      setLoadedProofTabs((prev) => ({ ...prev, [status]: true }));
      setHasMoreProofs(fetched.length >= 30);
    } catch (err) {
      onNotify(friendlyErrorMessage(err, 'Failed to load payment proofs.'), true);
    } finally {
      setLoadingProofs(false);
    }
  };

  const handleSelectProofFilter = (status: 'PENDING' | 'APPROVED' | 'REJECTED' | 'ALL') => {
    setProofFilter(status);
    if (status !== 'PENDING' && !loadedProofTabs[status]) {
      loadProofTab(status, false);
    }
  };

  const handleDeleteProofScreenshot = async (proof: PaymentProofRequest) => {
    if (actionBusy) return;
    if (!window.confirm(`Permanently delete the payment screenshot for ${proof.storeName}? Amount and UTR stay intact.`)) return;
    setActionBusy(true);
    try {
      await clearPaymentProofScreenshotAdmin(proof.id);
      setProofs((prev) => prev.map((item) => (item.id === proof.id ? { ...item, screenshotBase64: '' } : item)));
      onNotify('Payment screenshot permanently deleted.');
    } catch (err) {
      onNotify(friendlyErrorMessage(err, 'Failed to delete screenshot.'), true);
    } finally {
      setActionBusy(false);
    }
  };

  const handleClearAllReviewedScreenshots = async () => {
    if (actionBusy) return;
    if (!window.confirm('Permanently delete screenshots from Approved & Rejected proofs (up to 100 per status)? Pending proofs, amounts, and UTRs stay untouched.')) return;
    setActionBusy(true);
    try {
      const count = await clearAllReviewedScreenshotsAdmin();
      setProofs((prev) => prev.map((item) => (item.status !== 'PENDING' ? { ...item, screenshotBase64: '' } : item)));
      onNotify(count > 0 ? `Deleted ${count} reviewed payment screenshot(s).` : 'No reviewed screenshots left to delete.');
    } catch (err) {
      onNotify(friendlyErrorMessage(err, 'Failed to clear reviewed screenshots.'), true);
    } finally {
      setActionBusy(false);
    }
  };

  useEffect(() => {
    reloadBundle();
  }, []);

  useEffect(() => {
    if (!activeChatTenantId) {
      setChatMsgs([]);
      return;
    }
    markSupportReadByAdmin(activeChatTenantId).catch(() => {});
    const unsub = subscribeAdminSupportMessages(activeChatTenantId, true, setChatMsgs);
    return () => unsub();
  }, [activeChatTenantId]);

  const openStoreDetail = async (store: AdminPharmacySummary) => {
    setSelectedStore(store);
    setStoreDetail({
      tenantId: store.tenantId,
      isLoading: true,
      recentSales: [],
      recentAuditLogs: [],
      staffMembers: [],
      subscriptionPayments: [],
    });
    try {
      const detail = await fetchAdminStoreDetail(store.tenantId);
      setStoreDetail(detail);
    } catch (err) {
      setStoreDetail({
        tenantId: store.tenantId,
        isLoading: false,
        recentSales: [],
        recentAuditLogs: [],
        staffMembers: [],
        subscriptionPayments: [],
        errorMessage: friendlyErrorMessage(err, 'Failed to load store details.'),
      });
    }
  };

  const filteredStores = useMemo(() => {
    const q = search.trim().toLowerCase();
    return pharmacies.filter((s) => {
      const due = getStoreDueSummary(s);
      if (storeFilter === 'ALL' && s.status === 'ARCHIVED') return false;
      if (storeFilter === 'ACTIVE' && s.status !== 'ACTIVE') return false;
      if (storeFilter === 'TRIAL' && (s.status === 'ARCHIVED' || s.subscriptionStatus !== 'TRIAL')) return false;
      if (storeFilter === 'FEE_DUE' && (s.status === 'ARCHIVED' || (!due.isFeeDue && !due.isDueSoon))) return false;
      if (storeFilter === 'SUSPENDED' && s.status !== 'SUSPENDED') return false;
      if (storeFilter === 'ARCHIVED' && s.status !== 'ARCHIVED') return false;
      if (!q) return true;
      return (
        s.name.toLowerCase().includes(q) ||
        s.ownerEmail.toLowerCase().includes(q) ||
        s.phone.toLowerCase().includes(q)
      );
    });
  }, [pharmacies, search, storeFilter]);

  const filteredProofs = useMemo(() => {
    const q = search.trim().toLowerCase();
    return proofs.filter((p) => {
      if (proofFilter !== 'ALL' && p.status !== proofFilter) return false;
      if (!q) return true;
      return (
        p.storeName.toLowerCase().includes(q) ||
        p.submittedByEmail.toLowerCase().includes(q) ||
        p.utrReference.toLowerCase().includes(q)
      );
    });
  }, [proofFilter, proofs, search]);

  const filteredPayments = useMemo(() => {
    const q = search.trim().toLowerCase();
    return payments.filter((p) => {
      if (revenueMonth !== 'ALL') {
        const key = p.timestamp ? new Date(p.timestamp).toISOString().slice(0, 7) : '';
        if (key !== revenueMonth) return false;
      }
      if (!q) return true;
      return (
        p.storeName.toLowerCase().includes(q) ||
        p.reference.toLowerCase().includes(q) ||
        p.plan.toLowerCase().includes(q)
      );
    });
  }, [payments, revenueMonth, search]);

  const filteredThreads = useMemo(() => {
    const q = search.trim().toLowerCase();
    return supportThreads.filter((t) => {
      if (supportFilter !== 'ALL' && t.status !== supportFilter) return false;
      if (!q) return true;
      return t.storeName.toLowerCase().includes(q) || t.ownerEmail.toLowerCase().includes(q);
    });
  }, [search, supportFilter, supportThreads]);

  const handleSaveCfg = async (e: React.FormEvent) => {
    e.preventDefault();
    if (savingCfg) return;
    setSavingCfg(true);
    try {
      const saved = await saveSubscriptionConfigAdmin(cfgForm);
      setConfig(saved);
      setCfgForm(saved);
      onNotify('Saved global subscription plans & UPI QR.');
    } catch (err) {
      onNotify(friendlyErrorMessage(err, 'Failed to save plan config.'), true);
    } finally {
      setSavingCfg(false);
    }
  };

  const handleQrUpload = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const f = e.target.files?.[0];
    e.target.value = '';
    if (!f) return;
    try {
      const b64 = await compressImageFileToBase64(f, 480_000);
      setCfgForm((prev) => ({ ...prev, qrImageBase64: b64 }));
    } catch (err) {
      onNotify(friendlyErrorMessage(err, 'Invalid QR image.'), true);
    }
  };

  const handleApproveProof = async (proof: PaymentProofRequest) => {
    if (actionBusy) return;
    setActionBusy(true);
    try {
      await approvePaymentProofAdmin(proof.id, 'Verified & approved', proof.periodDays);
      onNotify(`Approved ${proof.storeName} (${proof.plan}) and extended ${proof.periodDays} days.`);
      await reloadBundle();
    } catch (err) {
      onNotify(friendlyErrorMessage(err, 'Failed to approve proof.'), true);
    } finally {
      setActionBusy(false);
    }
  };

  const handleRejectProof = async (proof: PaymentProofRequest) => {
    const reason = window.prompt('Reason for rejecting this screenshot?', 'Screenshot could not be verified.');
    if (reason === null || actionBusy) return;
    setActionBusy(true);
    try {
      await rejectPaymentProofAdmin(proof.id, reason);
      onNotify(`Rejected ${proof.storeName} proof.`);
      await reloadBundle();
    } catch (err) {
      onNotify(friendlyErrorMessage(err, 'Failed to reject proof.'), true);
    } finally {
      setActionBusy(false);
    }
  };

  const maxBucketAmount = Math.max(1, ...buckets.map((b) => b.totalAmount));

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="relative flex-1 min-w-[240px] max-w-md">
          <input
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder="Filter stores, emails, UTRs, or support chats..."
            className={inputClass}
          />
        </div>
        <button type="button" onClick={reloadBundle} disabled={loading} className={secondaryBtnClass}>
          <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin' : ''}`} /> Refresh Fleet
        </button>
      </div>

      {/* OVERVIEW TAB */}
      {activeTab === 'overview' && stats ? (
        <div className="space-y-5">
          <div className="grid lg:grid-cols-12 gap-5">
            <HeroEmeraldCard className="lg:col-span-5 p-6 flex flex-col justify-between">
              <div>
                <div className="text-xs font-bold uppercase tracking-wider text-white/80">
                  Platform Subscription Revenue
                </div>
                <div className="mt-2 text-3xl font-extrabold tabular-nums">
                  {formatINR(stats.totalSubscriptionRevenue)}
                </div>
                <div className="mt-1 text-xs text-white/80">
                  This month: {formatINR(stats.currentMonthRevenue)} ({stats.currentMonthPaymentsCount} payments)
                </div>
              </div>
              <div className="mt-5 grid grid-cols-2 gap-2.5 text-xs">
                <button
                  type="button"
                  onClick={() => onSelectTab('proofs')}
                  className="rounded-xl bg-white px-3 py-2 font-extrabold text-mineral-primary-dark hover:bg-mineral-primary-container"
                >
                  {proofCounts.PENDING >= 0 ? proofCounts.PENDING : proofs.filter((p) => p.status === 'PENDING').length} Pending Proofs
                </button>
                <button
                  type="button"
                  onClick={() => onSelectTab('support')}
                  className="rounded-xl border border-white/25 bg-white/10 px-3 py-2 font-bold text-white hover:bg-white/20"
                >
                  {supportThreads.filter((t) => t.unreadByAdminCount > 0).length} Unread Chats
                </button>
              </div>
            </HeroEmeraldCard>

            <MineralCard className="lg:col-span-7 p-5 grid grid-cols-2 sm:grid-cols-4 gap-3">
              <MetricWell label="Active Stores" value={stats.activePharmacies} sub={`of ${stats.totalPharmacies} total`} tone="success" />
              <MetricWell label="On Free Trial" value={stats.trialPharmacies} tone="billing" />
              <MetricWell label="Paid Plans" value={stats.paidPharmacies} tone="success" />
              <MetricWell label="Fee Due / Expired" value={stats.feeDuePharmacies} tone={stats.feeDuePharmacies > 0 ? 'warning' : 'default'} />
              <MetricWell label="Platform Today Sales" value={formatINR(stats.platformTodaySales, false)} sub={`${stats.platformTodayBills} bills`} tone="billing" />
              <MetricWell label="Paused Stores" value={stats.suspendedPharmacies} tone="error" />
              <MetricWell label="Archived" value={stats.archivedPharmacies} tone="default" />
              <MetricWell label="Total Staff Seats" value={stats.totalUsers} tone="customer" />
            </MineralCard>
          </div>

          <MineralCard className="p-5">
            <div className="flex items-center justify-between mb-4">
              <h3 className="text-sm font-extrabold text-mineral-ink">6-Month Subscription Collection Trend</h3>
              <span className="text-xs text-mineral-muted">{stats.totalPaymentsCount} total transactions</span>
            </div>
            <div className="grid grid-cols-6 gap-3 items-end h-44 pt-4">
              {buckets.map((b) => {
                const pct = Math.max(6, Math.round((b.totalAmount / maxBucketAmount) * 100));
                return (
                  <div key={b.monthKey} className="flex flex-col items-center h-full justify-end gap-1.5">
                    <div className="text-[11px] font-bold text-mineral-ink tabular-nums">
                      {b.totalAmount > 0 ? formatINR(b.totalAmount, false) : '₹0'}
                    </div>
                    <div className="w-full max-w-[54px] flex-1 flex items-end bg-mineral-well rounded-xl p-1">
                      <div
                        className="w-full rounded-lg bg-gradient-to-t from-mineral-primary-dark to-mineral-hero-start transition-all"
                        style={{ height: `${pct}%` }}
                      />
                    </div>
                    <div className="text-xs font-bold text-mineral-muted">{b.shortLabel}</div>
                  </div>
                );
              })}
            </div>
          </MineralCard>
        </div>
      ) : null}

      {/* STORES TAB */}
      {activeTab === 'stores' ? (
        <div className="space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="flex flex-wrap gap-1.5">
              {(
                [
                  ['ALL', 'All Active/Trial'],
                  ['ACTIVE', 'Active'],
                  ['TRIAL', 'Trial'],
                  ['FEE_DUE', 'Fee Due'],
                  ['SUSPENDED', 'Paused'],
                  ['ARCHIVED', 'Archived'],
                ] as const
              ).map(([id, label]) => (
                <button
                  key={id}
                  type="button"
                  onClick={() => setStoreFilter(id)}
                  className={storeFilter === id ? primaryBtnClass : secondaryBtnClass}
                >
                  {label}
                </button>
              ))}
            </div>
            <button
              type="button"
              onClick={() =>
                downloadCsvFile(
                  `pharmacyos-fleet-${new Date().toISOString().slice(0, 10)}.csv`,
                  ['Store', 'Owner Email', 'Status', 'Plan', 'Sub Status', 'Expires', 'Today Sales'],
                  filteredStores.map((s) => [
                    s.name,
                    s.ownerEmail,
                    s.status,
                    s.subscriptionPlan,
                    s.subscriptionStatus,
                    formatDate(getStoreDueSummary(s).effectiveExpiryAt),
                    s.todaySalesTotal,
                  ]),
                )
              }
              className={secondaryBtnClass}
            >
              <Download className="h-4 w-4 text-mineral-primary" /> Export Stores CSV
            </button>
          </div>

          <MineralCard className="overflow-hidden">
            <div className="overflow-x-auto">
              {filteredStores.length === 0 ? (
                <div className="p-8 text-center text-xs text-mineral-muted">No pharmacy stores match this filter.</div>
              ) : (
                <table className="w-full text-xs">
                  <thead>
                    <tr className={tableHeadRowClass}>
                      <th className="px-4 py-3">Pharmacy &amp; Owner</th>
                      <th className="px-3 py-3">Status</th>
                      <th className="px-3 py-3">Plan &amp; Expiry</th>
                      <th className="px-3 py-3 text-right">Today Sales</th>
                      <th className="px-4 py-3 text-right">Actions</th>
                    </tr>
                  </thead>
                  <tbody>
                    {filteredStores.map((s) => {
                      const due = getStoreDueSummary(s);
                      return (
                        <tr key={s.tenantId} className={tableBodyRowClass}>
                          <td className="px-4 py-3">
                            <div className="text-sm font-extrabold text-mineral-ink">{s.name}</div>
                            <div className="text-[11px] text-mineral-muted">{s.ownerEmail}</div>
                          </td>
                          <td className="px-3 py-3">
                            <StatusBadge
                              label={s.status}
                              tone={s.status === 'ACTIVE' ? 'success' : s.status === 'SUSPENDED' ? 'error' : 'neutral'}
                            />
                          </td>
                          <td className="px-3 py-3">
                            <div className="flex flex-wrap items-center gap-1.5">
                              <StatusBadge
                                label={due.isFeeDue ? 'FEE DUE' : `${s.subscriptionPlan} (${s.subscriptionStatus})`}
                                tone={due.isFeeDue ? 'warning' : 'billing'}
                              />
                              <span className="text-[11px] text-mineral-muted">
                                Exp {formatDate(due.effectiveExpiryAt)}
                              </span>
                            </div>
                          </td>
                          <td className="px-3 py-3 text-right tabular-nums">
                            <div className="font-extrabold text-mineral-ink">{formatINR(s.todaySalesTotal, false)}</div>
                            <div className="text-[11px] text-mineral-muted">{s.todaySalesCount} bills</div>
                          </td>
                          <td className="px-4 py-3 text-right">
                            <div className="inline-flex items-center gap-1.5">
                              <button type="button" onClick={() => openStoreDetail(s)} className={secondaryBtnClass}>
                                <Eye className="h-3.5 w-3.5 text-mineral-primary" /> Inspect
                              </button>
                              <button
                                type="button"
                                onClick={() => {
                                  setActiveChatTenantId(s.tenantId);
                                  onSelectTab('support');
                                }}
                                className={secondaryBtnClass}
                              >
                                Chat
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
      ) : null}

      {/* PROOFS & QR CONFIG TAB */}
      {activeTab === 'proofs' ? (
        <div className="grid xl:grid-cols-12 gap-5 items-start">
          <MineralCard className="xl:col-span-5 p-5 space-y-4">
            <h3 className="text-base font-extrabold text-mineral-ink">Global Plan Pricing &amp; UPI QR</h3>
            <form onSubmit={handleSaveCfg} className="space-y-3">
              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label className={labelClass}>Monthly Fee (₹)</label>
                  <input
                    type="number"
                    required
                    value={cfgForm.monthlyFee}
                    onChange={(e) => setCfgForm({ ...cfgForm, monthlyFee: Number(e.target.value) || 0 })}
                    className={inputClass}
                  />
                </div>
                <div>
                  <label className={labelClass}>Monthly Days</label>
                  <input
                    type="number"
                    required
                    value={cfgForm.monthlyDays}
                    onChange={(e) => setCfgForm({ ...cfgForm, monthlyDays: Number(e.target.value) || 30 })}
                    className={inputClass}
                  />
                </div>
                <div>
                  <label className={labelClass}>Yearly Fee (₹)</label>
                  <input
                    type="number"
                    required
                    value={cfgForm.yearlyFee}
                    onChange={(e) => setCfgForm({ ...cfgForm, yearlyFee: Number(e.target.value) || 0 })}
                    className={inputClass}
                  />
                </div>
                <div>
                  <label className={labelClass}>Yearly Days</label>
                  <input
                    type="number"
                    required
                    value={cfgForm.yearlyDays}
                    onChange={(e) => setCfgForm({ ...cfgForm, yearlyDays: Number(e.target.value) || 365 })}
                    className={inputClass}
                  />
                </div>
              </div>
              <div>
                <label className={labelClass}>Default New Store Trial Days</label>
                <input
                  type="number"
                  required
                  value={cfgForm.defaultTrialDays}
                  onChange={(e) => setCfgForm({ ...cfgForm, defaultTrialDays: Number(e.target.value) || 0 })}
                  className={inputClass}
                />
              </div>
              <div>
                <label className={labelClass}>Payment Instructions</label>
                <input
                  value={cfgForm.paymentNote}
                  onChange={(e) => setCfgForm({ ...cfgForm, paymentNote: e.target.value })}
                  className={inputClass}
                />
              </div>
              <div>
                <label className={labelClass}>Custom UPI QR Image</label>
                <div className="flex items-center gap-3">
                  <img
                    src={safeImageDataUrl(cfgForm.qrImageBase64) || '/ic_payment_qr_default.png'}
                    alt="Admin UPI QR"
                    className="h-20 w-20 rounded-xl border border-mineral-outline object-contain bg-white p-1"
                  />
                  <label className={`${secondaryBtnClass} cursor-pointer`}>
                    <Upload className="h-4 w-4 text-mineral-primary" /> Upload New QR
                    <input type="file" accept="image/jpeg,image/png,image/webp" className="hidden" onChange={handleQrUpload} />
                  </label>
                  {cfgForm.qrImageBase64 ? (
                    <button
                      type="button"
                      onClick={() => setCfgForm((prev) => ({ ...prev, qrImageBase64: '' }))}
                      className={`${secondaryBtnClass} text-mineral-error`}
                    >
                      <Trash2 className="h-4 w-4" /> Remove QR
                    </button>
                  ) : null}
                </div>
              </div>
              <button type="submit" disabled={savingCfg} className={`${primaryBtnClass} w-full`}>
                {savingCfg ? <Loader2 className="h-4 w-4 animate-spin" /> : <Save className="h-4 w-4" />}
                Save Billing Config
              </button>
            </form>
          </MineralCard>

          <div className="xl:col-span-7 space-y-3">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex flex-wrap gap-1.5">
                {(['PENDING', 'APPROVED', 'REJECTED', 'ALL'] as const).map((f) => {
                  const val = proofCounts[f];
                  const label = val >= 0 ? String(val) : '—';
                  return (
                    <button
                      key={f}
                      type="button"
                      onClick={() => handleSelectProofFilter(f)}
                      className={proofFilter === f ? primaryBtnClass : secondaryBtnClass}
                    >
                      {f} ({label})
                    </button>
                  );
                })}
              </div>
              {proofFilter !== 'PENDING' ? (
                <button
                  type="button"
                  disabled={actionBusy}
                  onClick={handleClearAllReviewedScreenshots}
                  className={`${secondaryBtnClass} text-mineral-error`}
                >
                  <Trash2 className="h-4 w-4" /> Clear Reviewed Screenshots
                </button>
              ) : null}
            </div>

            {loadingProofs ? (
              <div className="flex items-center gap-2 text-xs text-mineral-muted py-2">
                <Loader2 className="h-4 w-4 animate-spin text-mineral-primary" /> Loading proofs...
              </div>
            ) : null}

            {filteredProofs.map((p) => (
              <MineralCard key={p.id} className="p-4 flex flex-wrap items-start justify-between gap-4">
                <div className="space-y-1.5">
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="text-sm font-extrabold text-mineral-ink">{p.storeName}</span>
                    <StatusBadge
                      label={p.status}
                      tone={p.status === 'APPROVED' ? 'success' : p.status === 'REJECTED' ? 'error' : 'warning'}
                    />
                    <StatusBadge label={`${p.plan} • ${formatINR(p.amount, false)} (${p.periodDays}d)`} tone="billing" />
                  </div>
                  <div className="text-xs text-mineral-muted">
                    By {p.submittedByEmail} • {formatDateTime(p.submittedAt)}
                  </div>
                  {p.utrReference ? <div className="font-mono text-xs font-bold">UTR: {p.utrReference}</div> : null}
                  {p.notes ? <div className="text-xs text-mineral-ink">{p.notes}</div> : null}
                  {p.adminNote ? <div className="text-xs text-mineral-muted">Admin Note: {p.adminNote}</div> : null}

                  {p.status === 'PENDING' ? (
                    <div className="flex gap-2 pt-2">
                      <button
                        type="button"
                        disabled={actionBusy}
                        onClick={() => handleApproveProof(p)}
                        className={primaryBtnClass}
                      >
                        <CheckCircle2 className="h-4 w-4" /> Approve &amp; Extend
                      </button>
                      <button
                        type="button"
                        disabled={actionBusy}
                        onClick={() => handleRejectProof(p)}
                        className={`${secondaryBtnClass} text-mineral-error`}
                      >
                        <XCircle className="h-4 w-4" /> Reject
                      </button>
                    </div>
                  ) : p.screenshotBase64 ? (
                    <div className="pt-2">
                      <button
                        type="button"
                        disabled={actionBusy}
                        onClick={() => handleDeleteProofScreenshot(p)}
                        className={`${secondaryBtnClass} text-mineral-error`}
                      >
                        <Trash2 className="h-4 w-4" /> Delete Screenshot
                      </button>
                    </div>
                  ) : (
                    <div className="pt-1">
                      <StatusBadge label="Screenshot deleted" tone="neutral" />
                    </div>
                  )}
                </div>

                {p.screenshotBase64 ? (
                  <SafeImageThumbnail
                    base64={p.screenshotBase64}
                    alt="Payment proof"
                    className="h-28 w-28 rounded-xl border border-mineral-outline object-cover"
                    onZoom={onZoomImage}
                  />
                ) : (
                  <div className="flex h-28 w-28 items-center justify-center rounded-xl border border-dashed border-mineral-outline bg-mineral-well text-[11px] font-semibold text-mineral-muted">
                    Deleted
                  </div>
                )}
              </MineralCard>
            ))}

            {filteredProofs.length === 0 && !loadingProofs ? (
              <MineralCard className="p-8 text-center text-xs text-mineral-muted">
                No payment proofs in this view.
              </MineralCard>
            ) : null}

            {proofFilter !== 'PENDING' && hasMoreProofs ? (
              <button
                type="button"
                disabled={loadingProofs}
                onClick={() => loadProofTab(proofFilter, true)}
                className={`${secondaryBtnClass} w-full justify-center`}
              >
                {loadingProofs ? 'Loading...' : 'Load Older Proofs'}
              </button>
            ) : null}
          </div>
        </div>
      ) : null}

      {/* REVENUE LEDGER TAB */}
      {activeTab === 'revenue' ? (
        <div className="space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div className="flex flex-wrap gap-1.5">
              <button
                type="button"
                onClick={() => setRevenueMonth('ALL')}
                className={revenueMonth === 'ALL' ? primaryBtnClass : secondaryBtnClass}
              >
                All Time
              </button>
              {buckets.map((b) => (
                <button
                  key={b.monthKey}
                  type="button"
                  onClick={() => setRevenueMonth(b.monthKey)}
                  className={revenueMonth === b.monthKey ? primaryBtnClass : secondaryBtnClass}
                >
                  {b.label}
                </button>
              ))}
            </div>
            <button
              type="button"
              onClick={() =>
                downloadCsvFile(
                  `pharmacyos-revenue-${revenueMonth}.csv`,
                  ['Date', 'Store', 'Plan', 'Amount', 'Days', 'Method', 'Reference', 'Recorded By'],
                  filteredPayments.map((p) => [
                    formatDateTime(p.timestamp),
                    p.storeName,
                    p.plan,
                    p.amount,
                    p.periodDays,
                    p.paymentMethod,
                    p.reference,
                    p.recordedBy,
                  ]),
                )
              }
              className={secondaryBtnClass}
            >
              <Download className="h-4 w-4 text-mineral-primary" /> Export Revenue CSV
            </button>
          </div>

          <MineralCard className="p-5 overflow-x-auto">
            <table className="w-full text-xs">
              <thead>
                <tr className="border-b border-mineral-outline text-left text-mineral-muted uppercase">
                  <th className="py-2 pr-3">Date</th>
                  <th className="py-2 pr-3">Store</th>
                  <th className="py-2 pr-3">Plan</th>
                  <th className="py-2 pr-3">Method &amp; Ref</th>
                  <th className="py-2 text-right">Amount</th>
                </tr>
              </thead>
              <tbody>
                {filteredPayments.map((p) => (
                  <tr key={p.id} className="border-b border-mineral-outline-subtle">
                    <td className="py-2.5 pr-3 text-mineral-muted">{formatDateTime(p.timestamp)}</td>
                    <td className="py-2.5 pr-3 font-bold text-mineral-ink">{p.storeName}</td>
                    <td className="py-2.5 pr-3">
                      <StatusBadge label={`${p.plan} (${p.periodDays}d)`} tone="billing" />
                    </td>
                    <td className="py-2.5 pr-3 font-mono">{p.paymentMethod} • {p.reference}</td>
                    <td className="py-2.5 text-right font-extrabold tabular-nums text-mineral-success">
                      {formatINR(p.amount)}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </MineralCard>
        </div>
      ) : null}

      {/* SUPPORT INBOX TAB */}
      {activeTab === 'support' ? (
        <div className="grid lg:grid-cols-12 gap-5 items-start">
          <MineralCard className="lg:col-span-4 p-4 space-y-3">
            <div className="flex gap-1.5">
              {(['ALL', 'OPEN', 'RESOLVED'] as const).map((f) => (
                <button
                  key={f}
                  type="button"
                  onClick={() => setSupportFilter(f)}
                  className={supportFilter === f ? primaryBtnClass : secondaryBtnClass}
                >
                  {f}
                </button>
              ))}
            </div>
            <div className="space-y-2 max-h-[540px] overflow-y-auto pr-1">
              {filteredThreads.map((t) => (
                <button
                  key={t.tenantId}
                  type="button"
                  onClick={() => setActiveChatTenantId(t.tenantId)}
                  className={`w-full text-left rounded-xl border p-3 transition ${
                    activeChatTenantId === t.tenantId
                      ? 'border-mineral-primary bg-mineral-primary-container/50'
                      : 'border-mineral-outline bg-mineral-well/60 hover:bg-white'
                  }`}
                >
                  <div className="flex items-center justify-between gap-2">
                    <span className="truncate text-sm font-extrabold text-mineral-ink">{t.storeName}</span>
                    {t.unreadByAdminCount > 0 ? (
                      <span className="rounded-full bg-mineral-error px-2 py-0.5 text-[10px] font-bold text-white">
                        {t.unreadByAdminCount}
                      </span>
                    ) : (
                      <StatusBadge label={t.status} tone={t.status === 'RESOLVED' ? 'success' : 'warning'} />
                    )}
                  </div>
                  <div className="mt-1 truncate text-xs text-mineral-muted">{t.lastMessageText}</div>
                </button>
              ))}
              {filteredThreads.length === 0 ? (
                <div className="py-8 text-center text-xs text-mineral-muted">No support threads yet.</div>
              ) : null}
            </div>
          </MineralCard>

          <div className="lg:col-span-8">
            {activeChatTenantId ? (
              <SupportChatPanel
                viewerRole="ADMIN"
                thread={supportThreads.find((t) => t.tenantId === activeChatTenantId) || null}
                messages={chatMsgs}
                storeName={
                  supportThreads.find((t) => t.tenantId === activeChatTenantId)?.storeName ||
                  pharmacies.find((p) => p.tenantId === activeChatTenantId)?.name ||
                  'Pharmacy Store'
                }
                onZoomImage={onZoomImage}
                onSend={(text, img) =>
                  sendAdminSupportReply({ tenantId: activeChatTenantId, text, imageBase64: img })
                }
                onToggleStatus={(newStatus) => toggleSupportStatusAdmin(activeChatTenantId, newStatus)}
                onDeleteMessagePhoto={async (msgId) => {
                  await clearSupportMessagePhotoAdmin(activeChatTenantId, msgId);
                  onNotify('Support photo permanently deleted.');
                }}
                onClearThreadPhotos={async () => {
                  const count = await clearSupportThreadPhotosAdmin(activeChatTenantId);
                  onNotify(count > 0 ? `Deleted ${count} photo(s) from this chat.` : 'No photos left in this chat.');
                }}
              />
            ) : (
              <MineralCard className="h-[620px] flex items-center justify-center p-8 text-sm text-mineral-muted">
                Select a store thread on the left to inspect screenshots and reply live.
              </MineralCard>
            )}
          </div>
        </div>
      ) : null}

      {/* STORE INSPECT MODAL */}
      <Modal
        open={Boolean(selectedStore)}
        onClose={() => setSelectedStore(null)}
        title={selectedStore?.name || 'Store Details'}
        subtitle={selectedStore?.ownerEmail}
        maxWidth="max-w-3xl"
      >
        {selectedStore ? (
          <div className="space-y-4">
            <div className="flex flex-wrap gap-2">
              <button
                type="button"
                onClick={() => {
                  setPayModalStore(selectedStore);
                  setPayPlan('MONTHLY');
                  setPayAmt(String(config.monthlyFee));
                  setPayDays(String(config.monthlyDays));
                }}
                className={primaryBtnClass}
              >
                <IndianRupee className="h-4 w-4" /> Record Payment
              </button>
              <button
                type="button"
                onClick={() => {
                  setTrialModalStore(selectedStore);
                  setTrialDaysInput(String(config.defaultTrialDays || 30));
                }}
                className={secondaryBtnClass}
              >
                <CalendarPlus className="h-4 w-4 text-mineral-primary" /> Trial Days
              </button>
              {selectedStore.status === 'ACTIVE' ? (
                <button
                  type="button"
                  onClick={async () => {
                    await updateTenantStatusAdmin(selectedStore.tenantId, 'SUSPENDED');
                    onNotify('Store paused');
                    setSelectedStore(null);
                    await reloadBundle();
                  }}
                  className={`${secondaryBtnClass} text-mineral-warning`}
                >
                  <PauseCircle className="h-4 w-4" /> Pause Store
                </button>
              ) : selectedStore.status === 'SUSPENDED' ? (
                <button
                  type="button"
                  onClick={async () => {
                    await updateTenantStatusAdmin(selectedStore.tenantId, 'ACTIVE');
                    onNotify('Store activated');
                    setSelectedStore(null);
                    await reloadBundle();
                  }}
                  className={`${secondaryBtnClass} text-mineral-success`}
                >
                  <PlayCircle className="h-4 w-4" /> Activate
                </button>
              ) : null}

              {selectedStore.status !== 'ARCHIVED' ? (
                <button
                  type="button"
                  onClick={async () => {
                    await updateTenantStatusAdmin(selectedStore.tenantId, 'ARCHIVED');
                    onNotify('Store archived');
                    setSelectedStore(null);
                    await reloadBundle();
                  }}
                  className={`${secondaryBtnClass} text-mineral-error`}
                >
                  <Archive className="h-4 w-4" /> Archive
                </button>
              ) : (
                <button
                  type="button"
                  onClick={async () => {
                    await updateTenantStatusAdmin(selectedStore.tenantId, 'ACTIVE');
                    onNotify('Store restored');
                    setSelectedStore(null);
                    await reloadBundle();
                  }}
                  className={`${secondaryBtnClass} text-mineral-success`}
                >
                  <RotateCcw className="h-4 w-4" /> Restore
                </button>
              )}
            </div>

            {storeDetail?.isLoading ? (
              <div className="py-8 text-center text-xs text-mineral-muted">Loading live store telemetry...</div>
            ) : storeDetail?.errorMessage ? (
              <div className="rounded-xl bg-mineral-error-bg p-3 text-xs text-mineral-error">
                {storeDetail.errorMessage}
              </div>
            ) : storeDetail ? (
              <div className="grid sm:grid-cols-2 gap-4">
                <div className="rounded-xl border border-mineral-outline bg-mineral-well p-3 space-y-2">
                  <div className="text-xs font-extrabold uppercase text-mineral-muted">
                    Recent Sales ({storeDetail.recentSales.length})
                  </div>
                  <div className="max-h-56 overflow-y-auto space-y-1.5">
                    {storeDetail.recentSales.map((s) => (
                      <div key={s.id} className="flex justify-between text-xs bg-white rounded-lg p-2 border border-mineral-outline-subtle">
                        <span className="font-mono font-bold">{s.invoiceNumber}</span>
                        <span className="font-bold tabular-nums">{formatINR(s.totalAmount)}</span>
                      </div>
                    ))}
                  </div>
                </div>

                <div className="rounded-xl border border-mineral-outline bg-mineral-well p-3 space-y-2">
                  <div className="text-xs font-extrabold uppercase text-mineral-muted">
                    Audit Logs ({storeDetail.recentAuditLogs.length})
                  </div>
                  <div className="max-h-56 overflow-y-auto space-y-1.5">
                    {storeDetail.recentAuditLogs.map((l) => (
                      <div key={l.id} className="text-[11px] bg-white rounded-lg p-2 border border-mineral-outline-subtle">
                        <span className="font-bold text-mineral-primary">{l.action}</span> — {l.details}
                      </div>
                    ))}
                  </div>
                </div>
              </div>
            ) : null}
          </div>
        ) : null}
      </Modal>

      {/* Manual Payment Modal */}
      <Modal
        open={Boolean(payModalStore)}
        onClose={() => setPayModalStore(null)}
        title={`Record Subscription Fee: ${payModalStore?.name || ''}`}
      >
        <form
          onSubmit={async (e) => {
            e.preventDefault();
            if (!payModalStore || actionBusy) return;
            setActionBusy(true);
            try {
              await recordManualSubscriptionPaymentAdmin({
                tenantId: payModalStore.tenantId,
                plan: payPlan,
                amount: Number(payAmt) || 0,
                paymentMethod: payMethod,
                reference: payRef,
                periodDays: Number(payDays) || 30,
                notes: payNotes,
              });
              onNotify(`Subscription payment recorded for ${payModalStore.name}`);
              setPayModalStore(null);
              setSelectedStore(null);
              await reloadBundle();
            } catch (err) {
              onNotify(friendlyErrorMessage(err, 'Failed to record payment.'), true);
            } finally {
              setActionBusy(false);
            }
          }}
          className="space-y-3"
        >
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className={labelClass}>Plan</label>
              <select
                value={payPlan}
                onChange={(e) => {
                  const p = e.target.value as 'MONTHLY' | 'YEARLY';
                  setPayPlan(p);
                  setPayAmt(String(p === 'YEARLY' ? config.yearlyFee : config.monthlyFee));
                  setPayDays(String(p === 'YEARLY' ? config.yearlyDays : config.monthlyDays));
                }}
                className={inputClass}
              >
                <option value="MONTHLY">MONTHLY</option>
                <option value="YEARLY">YEARLY</option>
              </select>
            </div>
            <div>
              <label className={labelClass}>Amount (₹)</label>
              <input type="number" required value={payAmt} onChange={(e) => setPayAmt(e.target.value)} className={inputClass} />
            </div>
            <div>
              <label className={labelClass}>Validity Days</label>
              <input type="number" required value={payDays} onChange={(e) => setPayDays(e.target.value)} className={inputClass} />
            </div>
            <div>
              <label className={labelClass}>Method</label>
              <select value={payMethod} onChange={(e) => setPayMethod(e.target.value)} className={inputClass}>
                <option>UPI</option>
                <option>Cash</option>
                <option>Bank Transfer</option>
              </select>
            </div>
          </div>
          <div>
            <label className={labelClass}>UTR / Reference</label>
            <input value={payRef} onChange={(e) => setPayRef(e.target.value)} className={inputClass} />
          </div>
          <div>
            <label className={labelClass}>Notes</label>
            <input value={payNotes} onChange={(e) => setPayNotes(e.target.value)} className={inputClass} />
          </div>
          <div className="flex justify-end gap-2 pt-2">
            <button type="button" onClick={() => setPayModalStore(null)} className={secondaryBtnClass}>
              Cancel
            </button>
            <button type="submit" disabled={actionBusy} className={primaryBtnClass}>
              Save &amp; Extend Store
            </button>
          </div>
        </form>
      </Modal>

      {/* Trial Days Modal */}
      <Modal
        open={Boolean(trialModalStore)}
        onClose={() => setTrialModalStore(null)}
        title={`Adjust Trial Days: ${trialModalStore?.name || ''}`}
      >
        <form
          onSubmit={async (e) => {
            e.preventDefault();
            if (!trialModalStore || actionBusy) return;
            setActionBusy(true);
            try {
              await extendStoreTrialAdmin(trialModalStore.tenantId, Number(trialDaysInput) || 0, trialReset);
              onNotify(`Trial updated for ${trialModalStore.name}`);
              setTrialModalStore(null);
              setSelectedStore(null);
              await reloadBundle();
            } catch (err) {
              onNotify(friendlyErrorMessage(err, 'Failed to adjust trial.'), true);
            } finally {
              setActionBusy(false);
            }
          }}
          className="space-y-3"
        >
          <div>
            <label className={labelClass}>Days (0 = Expire immediately)</label>
            <input
              type="number"
              min="0"
              max="3650"
              required
              value={trialDaysInput}
              onChange={(e) => setTrialDaysInput(e.target.value)}
              className={inputClass}
            />
          </div>
          <label className="flex items-center gap-2 text-xs font-semibold text-mineral-ink">
            <input type="checkbox" checked={trialReset} onChange={(e) => setTrialReset(e.target.checked)} />
            Reset counting from today (instead of adding to existing expiry)
          </label>
          <div className="flex justify-end gap-2 pt-2">
            <button type="button" onClick={() => setTrialModalStore(null)} className={secondaryBtnClass}>
              Cancel
            </button>
            <button type="submit" disabled={actionBusy} className={primaryBtnClass}>
              Apply Trial Days
            </button>
          </div>
        </form>
      </Modal>
    </div>
  );
};
