import React, { useState } from 'react';
import {
  ShieldCheck,
  Store,
  Lock,
  Upload,
  CheckCircle2,
  AlertTriangle,
  LogOut,
  Loader2,
  QrCode,
  MessageSquareText,
  ReceiptIndianRupee,
  Package,
  BarChart3,
  ChevronDown,
  ChevronUp,
  ExternalLink,
  Sparkles,
  Check,
} from 'lucide-react';
import {
  buildEnvStatus,
  parseFirebaseConfigSnippet,
  saveRuntimeWebConfig,
} from '../lib/firebase';
import {
  compressImageFileToBase64,
  formatDate,
  formatINR,
  friendlyErrorMessage,
  safeImageDataUrl,
} from '../lib/security';
import { createPharmacyWorkspace, sendStoreSupportMessage, submitPaymentProof } from '../services/pharmacyRepo';
import type {
  Membership,
  PaymentProofRequest,
  SubscriptionConfig,
  SupportMessage,
  SupportThread,
  Tenant,
} from '../types/models';
import { SupportChatPanel } from '../components/SupportChatPanel';
import {
  HeroEmeraldCard,
  MineralCard,
  SafeImageThumbnail,
  StatusBadge,
  inputClass,
  labelClass,
  primaryBtnClass,
  secondaryBtnClass,
} from '../components/UiPrimitives';

type PreviewTab = 'pos' | 'stock' | 'gst';

const DesktopShowcaseHero: React.FC = () => {
  const [previewTab, setPreviewTab] = useState<PreviewTab>('pos');

  return (
    <HeroEmeraldCard className="lg:col-span-7 p-6 md:p-8 flex flex-col justify-between gap-6">
      <div className="space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="flex items-center gap-2.5">
            <div className="flex h-11 w-11 shrink-0 items-center justify-center overflow-hidden rounded-xl bg-white p-1 shadow-sm">
              <img
                src="/pharmacy-os-logo.png"
                alt="PharmacyOS Logo"
                className="h-full w-full object-contain"
              />
            </div>
            <div>
              <div className="text-base font-extrabold tracking-tight leading-none">PharmacyOS</div>
              <div className="text-[11px] font-semibold text-white/75 mt-0.5">Desktop Counter &amp; Cloud Suite</div>
            </div>
          </div>

          <div className="inline-flex items-center gap-1.5 rounded-full border border-white/25 bg-white/10 px-3 py-1 text-[11px] font-bold">
            <ShieldCheck className="h-3.5 w-3.5" />
            Zero-Trust Android &amp; Web Sync
          </div>
        </div>

        <div>
          <h1 className="text-2xl md:text-3xl font-extrabold tracking-tight leading-tight">
            Built for fast pharmacy counters, FEFO batches &amp; clean GST billing.
          </h1>
          <p className="mt-2 text-sm text-white/80 leading-relaxed max-w-xl">
            Manage billing, 250k+ Indian medicine lookups, expiry alerts, distributor bills, and customer Khata from
            any desktop browser with live mobile sync.
          </p>
        </div>
      </div>

      {/* Interactive Live Workspace Preview */}
      <div className="rounded-2xl border border-white/20 bg-white text-mineral-ink shadow-xl overflow-hidden">
        <div className="flex flex-wrap items-center justify-between gap-2 border-b border-mineral-outline-subtle bg-mineral-well px-4 py-2.5">
          <div className="flex items-center gap-2">
            <span className="h-2.5 w-2.5 rounded-full bg-mineral-error/70" />
            <span className="h-2.5 w-2.5 rounded-full bg-mineral-warning/70" />
            <span className="h-2.5 w-2.5 rounded-full bg-mineral-success/75" />
            <span className="ml-1.5 text-[11px] font-extrabold uppercase tracking-wider text-mineral-muted">
              Interactive Preview
            </span>
          </div>

          <div className="flex gap-1 rounded-xl border border-mineral-outline bg-white p-0.5 text-[11px] font-bold">
            <button
              type="button"
              onClick={() => setPreviewTab('pos')}
              className={`inline-flex items-center gap-1 rounded-lg px-2.5 py-1 transition ${
                previewTab === 'pos' ? 'bg-mineral-primary text-white' : 'text-mineral-muted hover:text-mineral-ink'
              }`}
            >
              <ReceiptIndianRupee className="h-3 w-3" /> POS Bill
            </button>
            <button
              type="button"
              onClick={() => setPreviewTab('stock')}
              className={`inline-flex items-center gap-1 rounded-lg px-2.5 py-1 transition ${
                previewTab === 'stock' ? 'bg-mineral-primary text-white' : 'text-mineral-muted hover:text-mineral-ink'
              }`}
            >
              <Package className="h-3 w-3" /> FEFO Stock
            </button>
            <button
              type="button"
              onClick={() => setPreviewTab('gst')}
              className={`inline-flex items-center gap-1 rounded-lg px-2.5 py-1 transition ${
                previewTab === 'gst' ? 'bg-mineral-primary text-white' : 'text-mineral-muted hover:text-mineral-ink'
              }`}
            >
              <BarChart3 className="h-3 w-3" /> GSTR-1
            </button>
          </div>
        </div>

        <div className="p-4">
          {previewTab === 'pos' ? (
            <div className="grid sm:grid-cols-12 gap-3 text-xs">
              <div className="sm:col-span-7 space-y-2">
                <div className="rounded-xl border border-mineral-outline bg-mineral-well/70 px-3 py-2 text-mineral-muted font-medium">
                  Search medicine, salt or HSN... <span className="float-right font-mono text-[10px]">F2</span>
                </div>
                <div className="flex items-center justify-between rounded-xl border border-mineral-outline p-2.5">
                  <div>
                    <div className="font-extrabold text-mineral-ink">Dolo 650 Tablet</div>
                    <div className="text-[11px] text-mineral-muted">Paracetamol 650mg • Batch B-409 • Exp Nov 27</div>
                  </div>
                  <span className="rounded-lg bg-mineral-primary px-2.5 py-1 font-bold text-white">+ ₹34</span>
                </div>
                <div className="flex items-center justify-between rounded-xl border border-mineral-outline p-2.5">
                  <div>
                    <div className="font-extrabold text-mineral-ink">Augmentin 625 Duo</div>
                    <div className="text-[11px] text-mineral-muted">Amoxycillin + Clavulanic • FEFO Auto</div>
                  </div>
                  <span className="rounded-lg bg-mineral-primary px-2.5 py-1 font-bold text-white">+ ₹223</span>
                </div>
              </div>
              <div className="sm:col-span-5 rounded-xl border border-mineral-outline bg-mineral-well/65 p-3 flex flex-col justify-between">
                <div className="space-y-1.5">
                  <div className="flex justify-between font-bold text-mineral-ink">
                    <span>Current Bill (2)</span>
                    <span className="text-mineral-primary">UPI</span>
                  </div>
                  <div className="flex justify-between text-[11px] text-mineral-muted">
                    <span>Taxable Value</span>
                    <span className="tabular-nums">₹229.46</span>
                  </div>
                  <div className="flex justify-between text-[11px] text-mineral-muted">
                    <span>CGST + SGST (12%)</span>
                    <span className="tabular-nums">₹27.54</span>
                  </div>
                </div>
                <div className="mt-3 pt-2 border-t border-mineral-outline flex items-center justify-between font-extrabold text-sm">
                  <span>Total</span>
                  <span className="text-mineral-primary tabular-nums">₹257.00</span>
                </div>
              </div>
            </div>
          ) : null}

          {previewTab === 'stock' ? (
            <div className="overflow-hidden rounded-xl border border-mineral-outline text-xs">
              <div className="grid grid-cols-12 bg-mineral-well px-3 py-2 font-extrabold uppercase text-[10px] text-mineral-muted">
                <span className="col-span-5">Medicine</span>
                <span className="col-span-3">HSN / GST</span>
                <span className="col-span-2 text-right">Stock</span>
                <span className="col-span-2 text-right">Status</span>
              </div>
              <div className="grid grid-cols-12 items-center border-t border-mineral-outline-subtle px-3 py-2">
                <span className="col-span-5 font-bold">Pan-D Capsule</span>
                <span className="col-span-3 font-mono text-[11px] text-mineral-muted">3004 • 12%</span>
                <span className="col-span-2 text-right font-bold tabular-nums">148</span>
                <span className="col-span-2 text-right">
                  <StatusBadge label="Healthy" tone="success" />
                </span>
              </div>
              <div className="grid grid-cols-12 items-center border-t border-mineral-outline-subtle px-3 py-2">
                <span className="col-span-5 font-bold">Azithral 500</span>
                <span className="col-span-3 font-mono text-[11px] text-mineral-muted">3004 • 12%</span>
                <span className="col-span-2 text-right font-bold tabular-nums text-mineral-warning">6</span>
                <span className="col-span-2 text-right">
                  <StatusBadge label="Reorder" tone="warning" />
                </span>
              </div>
            </div>
          ) : null}

          {previewTab === 'gst' ? (
            <div className="grid grid-cols-3 gap-2.5 text-xs">
              <div className="rounded-xl border border-mineral-billing-ink/20 bg-mineral-billing-bg p-3">
                <div className="text-[10px] font-bold uppercase text-mineral-billing-ink/80">Output GST</div>
                <div className="mt-1 text-base font-extrabold text-mineral-billing-ink tabular-nums">₹14,820</div>
              </div>
              <div className="rounded-xl border border-mineral-success/25 bg-mineral-success-bg/75 p-3">
                <div className="text-[10px] font-bold uppercase text-mineral-success/80">Purchase ITC</div>
                <div className="mt-1 text-base font-extrabold text-mineral-success tabular-nums">₹11,290</div>
              </div>
              <div className="rounded-xl border border-mineral-customer-ink/20 bg-mineral-customer-bg p-3">
                <div className="text-[10px] font-bold uppercase text-mineral-customer-ink/80">Net Payable</div>
                <div className="mt-1 text-base font-extrabold text-mineral-customer-ink tabular-nums">₹3,530</div>
              </div>
            </div>
          ) : null}
        </div>
      </div>

      <div className="grid grid-cols-3 gap-3 text-xs">
        <div className="rounded-xl border border-white/15 bg-white/10 p-3">
          <div className="font-bold">Same Live Cloud</div>
          <div className="text-white/75 mt-0.5 text-[11px]">Instant sync with mobile billing</div>
        </div>
        <div className="rounded-xl border border-white/15 bg-white/10 p-3">
          <div className="font-bold">Keyboard Ready</div>
          <div className="text-white/75 mt-0.5 text-[11px]">Ctrl+K search, F2 &amp; F8 billing</div>
        </div>
        <div className="rounded-xl border border-white/15 bg-white/10 p-3">
          <div className="font-bold">GST &amp; Khata</div>
          <div className="text-white/75 mt-0.5 text-[11px]">Print bills &amp; export GSTR CSV</div>
        </div>
      </div>
    </HeroEmeraldCard>
  );
};

export const FirebaseConfigMissingPage: React.FC = () => {
  const [snippet, setSnippet] = useState('');
  const [apiKey, setApiKey] = useState('');
  const [appId, setAppId] = useState('');
  const [showManual, setShowManual] = useState(false);
  const [err, setErr] = useState<string | null>(null);

  const handleSnippetChange = (val: string) => {
    setSnippet(val);
    setErr(null);
    const parsed = parseFirebaseConfigSnippet(val);
    if (parsed.config) {
      setApiKey(parsed.config.apiKey);
      setAppId(parsed.config.appId);
    }
  };

  const handleConnect = (e: React.FormEvent) => {
    e.preventDefault();
    setErr(null);
    let finalKey = apiKey.trim();
    let finalAppId = appId.trim();

    if ((!finalKey || !finalAppId) && snippet.trim()) {
      const parsed = parseFirebaseConfigSnippet(snippet);
      if (parsed.error || !parsed.config) {
        setErr(parsed.error || 'Could not read Firebase config.');
        return;
      }
      finalKey = parsed.config.apiKey;
      finalAppId = parsed.config.appId;
    }

    if (!saveRuntimeWebConfig(finalKey, finalAppId)) {
      setErr(
        'Please paste a valid Firebase Web config for project "pharmacyos-7955d" (apiKey starts with AIza... and appId starts with 1:905709651658:web:...).',
      );
      return;
    }
    window.location.reload();
  };

  return (
    <div className="min-h-screen bg-mineral-bg flex items-center justify-center p-4 md:p-8">
      <div className="w-full max-w-6xl grid lg:grid-cols-12 gap-6 items-stretch">
        <DesktopShowcaseHero />

        <MineralCard className="lg:col-span-5 p-6 md:p-8 flex flex-col justify-between space-y-5">
          <div className="space-y-4">
            <div>
              <div className="inline-flex items-center gap-1.5 rounded-full border border-mineral-primary/25 bg-mineral-primary-container px-2.5 py-0.5 text-[11px] font-bold text-mineral-on-primary-container">
                <Sparkles className="h-3 w-3" /> One-Time Workspace Link
              </div>
              <h2 className="mt-2.5 text-xl font-extrabold text-mineral-ink">Connect Your Store Cloud</h2>
              <p className="mt-1 text-xs text-mineral-muted leading-relaxed">
                Link this browser to Firebase project <span className="font-mono font-bold text-mineral-ink">pharmacyos-7955d</span>.
                To skip this screen on all devices, set these two keys in Vercel Environment Variables.
              </p>
            </div>

            <div className="flex flex-wrap gap-2 text-[11px] font-bold">
              <span
                className={`rounded-full px-2.5 py-1 border ${
                  buildEnvStatus.hasApiKey
                    ? 'bg-mineral-success-bg text-mineral-success border-mineral-success/30'
                    : 'bg-mineral-warning-bg text-mineral-warning border-mineral-warning/30'
                }`}
              >
                VITE_FIREBASE_API_KEY: {buildEnvStatus.hasApiKey ? 'Loaded' : 'Missing in build'}
              </span>
              <span
                className={`rounded-full px-2.5 py-1 border ${
                  buildEnvStatus.hasAppId
                    ? 'bg-mineral-success-bg text-mineral-success border-mineral-success/30'
                    : 'bg-mineral-warning-bg text-mineral-warning border-mineral-warning/30'
                }`}
              >
                VITE_FIREBASE_APP_ID: {buildEnvStatus.hasAppId ? 'Loaded' : 'Missing in build'}
              </span>
            </div>

            <div className="rounded-xl border border-mineral-outline bg-mineral-well p-3.5 text-xs text-mineral-muted space-y-1.5 leading-relaxed">
              <div className="font-extrabold text-mineral-ink">Quick 2-Step Setup:</div>
              <p className="flex items-start gap-1.5">
                <span className="font-bold text-mineral-primary">1.</span>
                <span>
                  Open{' '}
                  <a
                    href="https://console.firebase.google.com/project/pharmacyos-7955d/settings/general/"
                    target="_blank"
                    rel="noreferrer"
                    className="inline-flex items-center gap-0.5 font-bold text-mineral-primary underline"
                  >
                    Firebase Settings <ExternalLink className="h-3 w-3" />
                  </a>{' '}
                  → <strong>Your apps → Web (&lt;/&gt;) → Config</strong> and copy the snippet.
                </span>
              </p>
              <p className="flex items-start gap-1.5">
                <span className="font-bold text-mineral-primary">2.</span>
                <span>Paste it below and click Connect (and add this domain under Auth Authorized domains).</span>
              </p>
            </div>

            <form onSubmit={handleConnect} className="space-y-3">
              <div>
                <label className={labelClass}>Paste firebaseConfig Snippet</label>
                <textarea
                  rows={4}
                  value={snippet}
                  onChange={(e) => handleSnippetChange(e.target.value)}
                  placeholder={'const firebaseConfig = {\n  apiKey: "AIza...",\n  appId: "1:905709651658:web:..."\n};'}
                  className={`${inputClass} font-mono text-xs`}
                />
              </div>

              <button
                type="button"
                onClick={() => setShowManual((v) => !v)}
                className="inline-flex items-center gap-1 text-xs font-bold text-mineral-primary hover:underline"
              >
                {showManual ? <ChevronUp className="h-3.5 w-3.5" /> : <ChevronDown className="h-3.5 w-3.5" />}
                {showManual ? 'Hide individual fields' : 'Or enter API Key & App ID manually'}
              </button>

              {showManual ? (
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5 rounded-xl border border-mineral-outline-subtle bg-mineral-well p-3">
                  <div>
                    <label className={labelClass}>API Key</label>
                    <input
                      value={apiKey}
                      onChange={(e) => setApiKey(e.target.value)}
                      placeholder="AIza..."
                      className={`${inputClass} font-mono text-xs`}
                    />
                  </div>
                  <div>
                    <label className={labelClass}>Web App ID</label>
                    <input
                      value={appId}
                      onChange={(e) => setAppId(e.target.value)}
                      placeholder="1:905709651658:web:..."
                      className={`${inputClass} font-mono text-xs`}
                    />
                  </div>
                </div>
              ) : null}

              {err ? (
                <div className="rounded-xl border border-mineral-error/30 bg-mineral-error-bg px-3.5 py-2.5 text-xs font-semibold text-mineral-error">
                  {err}
                </div>
              ) : null}

              <button type="submit" className={`${primaryBtnClass} w-full py-3`}>
                Connect &amp; Open PharmacyOS
              </button>
            </form>
          </div>
        </MineralCard>
      </div>
    </div>
  );
};

export const SignInPage: React.FC<{
  onSignIn: () => Promise<void>;
  error: string | null;
}> = ({ onSignIn, error }) => {
  const [loading, setLoading] = useState(false);

  const handleClick = async () => {
    setLoading(true);
    try {
      await onSignIn();
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="min-h-screen bg-mineral-bg flex items-center justify-center p-4 md:p-8">
      <div className="w-full max-w-6xl grid lg:grid-cols-12 gap-6 items-stretch">
        <DesktopShowcaseHero />

        <MineralCard className="lg:col-span-5 p-7 md:p-9 flex flex-col justify-between">
          <div>
            <div className="inline-flex items-center gap-1.5 rounded-full border border-mineral-primary/25 bg-mineral-primary-container px-3 py-1 text-[11px] font-bold text-mineral-on-primary-container">
              <Lock className="h-3 w-3" /> Verified Counter Access
            </div>
            <h2 className="mt-4 text-2xl font-extrabold tracking-tight text-mineral-ink">
              Sign in to your pharmacy
            </h2>
            <p className="mt-1.5 text-sm text-mineral-muted leading-relaxed">
              Use the same Google account linked to your PharmacyOS Android app or Platform Admin profile.
            </p>

            {error ? (
              <div className="mt-4 rounded-xl border border-mineral-error/30 bg-mineral-error-bg px-3.5 py-2.5 text-xs font-semibold text-mineral-error">
                {error}
              </div>
            ) : null}

            <button
              type="button"
              onClick={handleClick}
              disabled={loading}
              className="mt-6 flex w-full items-center justify-center gap-3 rounded-xl border border-mineral-outline-strong bg-white px-4 py-3.5 text-sm font-extrabold text-mineral-ink shadow-sm transition hover:border-mineral-primary hover:bg-mineral-well disabled:opacity-50"
            >
              {loading ? (
                <Loader2 className="h-5 w-5 animate-spin text-mineral-primary" />
              ) : (
                <svg className="h-5 w-5 shrink-0" viewBox="0 0 24 24" aria-hidden="true">
                  <path
                    fill="#4285F4"
                    d="M23.745 12.27c0-.7-.06-1.4-.19-2.07H12v4.51h6.6c-.29 1.52-1.14 2.82-2.4 3.68v3.05h3.88c2.27-2.09 3.665-5.17 3.665-9.17Z"
                  />
                  <path
                    fill="#34A853"
                    d="M12 24c3.24 0 5.95-1.08 7.93-2.91l-3.88-3.05c-1.08.72-2.45 1.16-4.05 1.16-3.12 0-5.77-2.11-6.72-4.96H1.29v3.14C3.26 21.3 7.31 24 12 24Z"
                  />
                  <path
                    fill="#FBBC05"
                    d="M5.28 14.24c-.24-.72-.38-1.49-.38-2.24s.14-1.52.38-2.24V6.62H1.29C.47 8.24 0 10.06 0 12s.47 3.76 1.29 5.38l3.99-3.14Z"
                  />
                  <path
                    fill="#EA4335"
                    d="M12 4.75c1.77 0 3.35.61 4.6 1.8l3.42-3.42C17.95 1.19 15.24 0 12 0 7.31 0 3.26 2.7 1.29 6.62l3.99 3.14c.95-2.85 3.6-4.96 6.72-4.96Z"
                  />
                </svg>
              )}
              Continue with Google
            </button>
          </div>

          <div className="mt-8 space-y-2.5 border-t border-mineral-outline-subtle pt-5 text-xs text-mineral-muted">
            <div className="flex items-center gap-2 font-semibold text-mineral-ink">
              <Check className="h-4 w-4 text-mineral-success shrink-0" />
              Real-time sync with your Android billing counter
            </div>
            <div className="flex items-center gap-2 font-semibold text-mineral-ink">
              <Check className="h-4 w-4 text-mineral-success shrink-0" />
              Strict store-level Firestore isolation &amp; role access
            </div>
            <div className="flex items-center gap-2 font-semibold text-mineral-ink">
              <Check className="h-4 w-4 text-mineral-success shrink-0" />
              FEFO batch expiry guard &amp; printable GST invoices
            </div>
          </div>
        </MineralCard>
      </div>
    </div>
  );
};

export const CreateStoreOnboardingPage: React.FC<{
  userEmail: string;
  userName: string;
  isPlatformAdmin: boolean;
  defaultTrialDays: number;
  onOpenAdminConsole: () => void;
  onCreated: () => void;
  onSignOut: () => void;
}> = ({
  userEmail,
  userName,
  isPlatformAdmin,
  defaultTrialDays,
  onOpenAdminConsole,
  onCreated,
  onSignOut,
}) => {
  const [storeName, setStoreName] = useState('');
  const [legalName, setLegalName] = useState('');
  const [phone, setPhone] = useState('');
  const [address, setAddress] = useState('');
  const [gstin, setGstin] = useState('');
  const [ownerName, setOwnerName] = useState(userName || '');
  const [saving, setSaving] = useState(false);
  const [err, setErr] = useState<string | null>(null);

  const handleCreate = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!storeName.trim() || saving) return;
    setSaving(true);
    setErr(null);
    try {
      await createPharmacyWorkspace({
        name: storeName,
        legalName,
        phone,
        address,
        gstin,
        ownerName,
      });
      onCreated();
    } catch (error) {
      setErr(friendlyErrorMessage(error, 'Could not register store.'));
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="min-h-screen bg-mineral-bg p-4 md:p-8 flex items-center justify-center">
      <div className="w-full max-w-5xl space-y-5">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="flex items-center gap-3">
            <div className="flex h-11 w-11 items-center justify-center rounded-xl bg-mineral-primary text-white font-extrabold shadow-sm">
              <Store className="h-5 w-5" />
            </div>
            <div>
              <h1 className="text-xl font-extrabold text-mineral-ink">Set Up Your Pharmacy Store</h1>
              <p className="text-xs text-mineral-muted">Signed in as {userEmail}</p>
            </div>
          </div>
          <div className="flex items-center gap-2">
            {isPlatformAdmin ? (
              <button type="button" onClick={onOpenAdminConsole} className={primaryBtnClass}>
                Open Admin Panel
              </button>
            ) : null}
            <button type="button" onClick={onSignOut} className={secondaryBtnClass}>
              <LogOut className="h-4 w-4" /> Sign Out
            </button>
          </div>
        </div>

        <div className="grid lg:grid-cols-12 gap-5 items-stretch">
          <HeroEmeraldCard className="lg:col-span-5 p-6 flex flex-col justify-between gap-5">
            <div>
              <div className="inline-flex items-center gap-1.5 rounded-full border border-white/25 bg-white/10 px-3 py-1 text-[11px] font-bold">
                {defaultTrialDays}-Day Full Trial Included
              </div>
              <h2 className="mt-4 text-xl font-extrabold">Live Invoice Header Preview</h2>
              <p className="mt-1 text-xs text-white/80">
                Your store details appear directly on printed GST bills and Android mobile sync.
              </p>
            </div>

            <div className="rounded-xl border border-white/20 bg-white p-4 text-mineral-ink space-y-1.5 shadow-lg">
              <div className="text-base font-extrabold text-mineral-primary-dark">
                {storeName.trim() || 'Your Medical Store'}
              </div>
              <div className="text-xs text-mineral-muted">
                {legalName.trim() || 'Registered Pharmacy Firm'}
              </div>
              <div className="text-xs text-mineral-muted">
                {address.trim() || 'Shop Address Line, City'}
              </div>
              <div className="pt-2 border-t border-mineral-outline-subtle flex flex-wrap justify-between gap-2 text-[11px] font-mono font-bold text-mineral-ink">
                <span>{phone.trim() || '+91 98XXXXXXXX'}</span>
                <span>{gstin.trim() ? `GSTIN: ${gstin.trim()}` : 'GSTIN: Optional'}</span>
              </div>
            </div>
          </HeroEmeraldCard>

          <MineralCard className="lg:col-span-7 p-6">
            {err ? (
              <div className="mb-4 rounded-xl border border-mineral-error/30 bg-mineral-error-bg px-3.5 py-2.5 text-xs font-semibold text-mineral-error">
                {err}
              </div>
            ) : null}

            <form onSubmit={handleCreate} className="grid sm:grid-cols-2 gap-4">
              <div className="sm:col-span-2">
                <label className={labelClass}>Pharmacy Display Name *</label>
                <input
                  required
                  value={storeName}
                  onChange={(e) => setStoreName(e.target.value)}
                  placeholder="e.g. HealthPlus Medical Store"
                  className={inputClass}
                />
              </div>
              <div>
                <label className={labelClass}>Owner Name</label>
                <input
                  value={ownerName}
                  onChange={(e) => setOwnerName(e.target.value)}
                  placeholder="Full name"
                  className={inputClass}
                />
              </div>
              <div>
                <label className={labelClass}>Phone Number</label>
                <input
                  value={phone}
                  onChange={(e) => setPhone(e.target.value)}
                  placeholder="+91 98XXXXXXXX"
                  className={inputClass}
                />
              </div>
              <div>
                <label className={labelClass}>Legal Entity Name</label>
                <input
                  value={legalName}
                  onChange={(e) => setLegalName(e.target.value)}
                  placeholder="Registered firm name"
                  className={inputClass}
                />
              </div>
              <div>
                <label className={labelClass}>GSTIN (Optional)</label>
                <input
                  value={gstin}
                  onChange={(e) => setGstin(e.target.value.toUpperCase())}
                  placeholder="29ABCDE1234F1Z5"
                  className={inputClass}
                />
              </div>
              <div className="sm:col-span-2">
                <label className={labelClass}>Store Address</label>
                <input
                  value={address}
                  onChange={(e) => setAddress(e.target.value)}
                  placeholder="Shop address for printed GST invoices"
                  className={inputClass}
                />
              </div>
              <div className="sm:col-span-2 pt-2">
                <button type="submit" disabled={saving || !storeName.trim()} className={`${primaryBtnClass} w-full py-3`}>
                  {saving ? <Loader2 className="h-4 w-4 animate-spin" /> : null}
                  Create Pharmacy Workspace
                </button>
              </div>
            </form>
          </MineralCard>
        </div>
      </div>
    </div>
  );
};

export const SubscriptionRenewalPanel: React.FC<{
  tenant: Tenant;
  membership: Membership;
  config: SubscriptionConfig;
  proofs: PaymentProofRequest[];
  onZoomImage: (src: string) => void;
}> = ({ tenant, membership, config, proofs, onZoomImage }) => {
  const [plan, setPlan] = useState<'MONTHLY' | 'YEARLY'>('MONTHLY');
  const [utr, setUtr] = useState('');
  const [notes, setNotes] = useState('');
  const [screenshot, setScreenshot] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [msg, setMsg] = useState<{ err?: string; ok?: string }>({});

  const qrDataUrl = safeImageDataUrl(config.qrImageBase64) || '/ic_payment_qr_default.png';
  const selectedAmount = plan === 'YEARLY' ? config.yearlyFee : config.monthlyFee;
  const selectedDays = plan === 'YEARLY' ? config.yearlyDays : config.monthlyDays;

  const handleFile = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const f = e.target.files?.[0];
    e.target.value = '';
    if (!f) return;
    setMsg({});
    try {
      const b64 = await compressImageFileToBase64(f, 660_000);
      setScreenshot(b64);
    } catch (err) {
      setMsg({ err: friendlyErrorMessage(err, 'Invalid screenshot.') });
    }
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!screenshot || submitting) return;
    setSubmitting(true);
    setMsg({});
    try {
      await submitPaymentProof({
        tenantId: tenant.tenantId,
        storeName: tenant.name,
        senderName: membership.name,
        plan,
        amount: selectedAmount,
        periodDays: selectedDays,
        utrReference: utr,
        notes,
        screenshotBase64: screenshot,
      });
      setUtr('');
      setNotes('');
      setScreenshot('');
      setMsg({ ok: 'Payment screenshot submitted! Admin will review and extend your plan shortly.' });
    } catch (err) {
      setMsg({ err: friendlyErrorMessage(err, 'Failed to submit proof.') });
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="grid lg:grid-cols-2 gap-5">
      <MineralCard className="p-5 space-y-4">
        <div className="flex items-center justify-between">
          <div>
            <h3 className="text-base font-extrabold text-mineral-ink">Scan UPI QR &amp; Pay</h3>
            <p className="text-xs text-mineral-muted">{config.paymentNote}</p>
          </div>
          <QrCode className="h-5 w-5 text-mineral-primary" />
        </div>

        <div className="grid grid-cols-2 gap-3">
          <button
            type="button"
            onClick={() => setPlan('MONTHLY')}
            className={`rounded-xl border p-3.5 text-left transition ${
              plan === 'MONTHLY'
                ? 'border-mineral-primary bg-mineral-primary-container/60'
                : 'border-mineral-outline bg-mineral-well'
            }`}
          >
            <div className="text-xs font-bold uppercase text-mineral-muted">Monthly Plan</div>
            <div className="mt-1 text-xl font-extrabold text-mineral-ink tabular-nums">
              {formatINR(config.monthlyFee, false)}
            </div>
            <div className="text-xs font-semibold text-mineral-primary">{config.monthlyDays} days validity</div>
          </button>

          <button
            type="button"
            onClick={() => setPlan('YEARLY')}
            className={`rounded-xl border p-3.5 text-left transition ${
              plan === 'YEARLY'
                ? 'border-mineral-primary bg-mineral-primary-container/60'
                : 'border-mineral-outline bg-mineral-well'
            }`}
          >
            <div className="text-xs font-bold uppercase text-mineral-muted">Yearly Plan</div>
            <div className="mt-1 text-xl font-extrabold text-mineral-ink tabular-nums">
              {formatINR(config.yearlyFee, false)}
            </div>
            <div className="text-xs font-semibold text-mineral-primary">{config.yearlyDays} days validity</div>
          </button>
        </div>

        <div className="flex justify-center rounded-2xl border border-mineral-outline bg-mineral-well p-4">
          <img
            src={qrDataUrl}
            alt="UPI Payment QR"
            className="h-56 w-56 rounded-xl border border-mineral-outline bg-white object-contain p-2"
          />
        </div>

        <form onSubmit={handleSubmit} className="space-y-3">
          <div>
            <label className={labelClass}>UTR / UPI Transaction Reference (Optional)</label>
            <input
              value={utr}
              onChange={(e) => setUtr(e.target.value)}
              placeholder="e.g. 429188271625"
              className={inputClass}
            />
          </div>
          <div>
            <label className={labelClass}>Notes (Optional)</label>
            <input
              value={notes}
              onChange={(e) => setNotes(e.target.value)}
              placeholder="Paid via GPay / PhonePe"
              className={inputClass}
            />
          </div>
          <div>
            <label className={labelClass}>Upload Payment Screenshot *</label>
            <div className="flex flex-wrap items-center gap-3">
              <label className={`${secondaryBtnClass} cursor-pointer`}>
                <Upload className="h-4 w-4 text-mineral-primary" />
                {screenshot ? 'Change Screenshot' : 'Choose Image'}
                <input type="file" accept="image/jpeg,image/png,image/webp" className="hidden" onChange={handleFile} />
              </label>
              {screenshot ? (
                <SafeImageThumbnail
                  base64={screenshot}
                  alt="Selected payment proof"
                  className="h-14 w-14 rounded-xl border border-mineral-outline object-cover"
                  onZoom={onZoomImage}
                />
              ) : (
                <span className="text-xs text-mineral-muted">JPG, PNG or WebP compressed automatically</span>
              )}
            </div>
          </div>

          {msg.err ? (
            <div className="rounded-xl border border-mineral-error/30 bg-mineral-error-bg px-3 py-2 text-xs font-semibold text-mineral-error">
              {msg.err}
            </div>
          ) : null}
          {msg.ok ? (
            <div className="rounded-xl border border-mineral-success/30 bg-mineral-success-bg px-3 py-2 text-xs font-semibold text-mineral-success">
              {msg.ok}
            </div>
          ) : null}

          <button type="submit" disabled={!screenshot || submitting} className={`${primaryBtnClass} w-full py-3`}>
            {submitting ? <Loader2 className="h-4 w-4 animate-spin" /> : <CheckCircle2 className="h-4 w-4" />}
            Submit {plan} Proof ({formatINR(selectedAmount, false)})
          </button>
        </form>
      </MineralCard>

      <MineralCard className="p-5 space-y-3">
        <h3 className="text-base font-extrabold text-mineral-ink">Submitted Proof History</h3>
        {proofs.length === 0 ? (
          <div className="rounded-xl border border-mineral-outline-subtle bg-mineral-well p-6 text-center text-xs text-mineral-muted">
            No payment screenshots submitted yet for this store.
          </div>
        ) : (
          <div className="space-y-3 max-h-[540px] overflow-y-auto pr-1">
            {proofs.map((p) => (
              <div key={p.id} className="rounded-xl border border-mineral-outline bg-mineral-well/60 p-3.5 space-y-2">
                <div className="flex items-center justify-between gap-2">
                  <div>
                    <div className="text-sm font-bold text-mineral-ink">
                      {p.plan} • {formatINR(p.amount, false)} ({p.periodDays}d)
                    </div>
                    <div className="text-[11px] text-mineral-muted">Submitted {formatDate(p.submittedAt)}</div>
                  </div>
                  <StatusBadge
                    label={p.status}
                    tone={p.status === 'APPROVED' ? 'success' : p.status === 'REJECTED' ? 'error' : 'warning'}
                  />
                </div>
                {p.utrReference ? (
                  <div className="text-xs text-mineral-ink font-mono">UTR: {p.utrReference}</div>
                ) : null}
                {p.adminNote ? (
                  <div className="text-xs font-semibold text-mineral-muted">Admin note: {p.adminNote}</div>
                ) : null}
                <SafeImageThumbnail
                  base64={p.screenshotBase64}
                  alt="Proof screenshot"
                  className="h-24 w-auto rounded-lg border border-mineral-outline object-cover"
                  onZoom={onZoomImage}
                />
              </div>
            ))}
          </div>
        )}
      </MineralCard>
    </div>
  );
};

export const SubscriptionExpiredPage: React.FC<{
  tenant: Tenant;
  membership: Membership;
  config: SubscriptionConfig;
  proofs: PaymentProofRequest[];
  supportThread: SupportThread | null;
  supportMessages: SupportMessage[];
  isPlatformAdmin: boolean;
  onOpenAdminConsole: () => void;
  onSignOut: () => void;
  onZoomImage: (src: string) => void;
}> = ({
  tenant,
  membership,
  config,
  proofs,
  supportThread,
  supportMessages,
  isPlatformAdmin,
  onOpenAdminConsole,
  onSignOut,
  onZoomImage,
}) => {
  const [tab, setTab] = useState<'renew' | 'support'>('renew');

  return (
    <div className="min-h-screen bg-mineral-bg p-4 md:p-8">
      <div className="max-w-5xl mx-auto space-y-5">
        <MineralCard className="p-5 flex flex-wrap items-center justify-between gap-4 border-mineral-warning/50">
          <div className="flex items-center gap-3">
            <div className="flex h-11 w-11 items-center justify-center rounded-xl bg-mineral-warning-bg text-mineral-warning">
              <AlertTriangle className="h-6 w-6" />
            </div>
            <div>
              <h1 className="text-lg font-extrabold text-mineral-ink">{tenant.name} — Subscription Renewal Required</h1>
              <p className="text-xs text-mineral-muted">
                Your store data is safe in the cloud. Renew below or message Support Admin to reactivate counter billing.
              </p>
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            {isPlatformAdmin ? (
              <button type="button" onClick={onOpenAdminConsole} className={primaryBtnClass}>
                Open Admin Panel
              </button>
            ) : null}
            <button
              type="button"
              onClick={() => setTab(tab === 'renew' ? 'support' : 'renew')}
              className={secondaryBtnClass}
            >
              <MessageSquareText className="h-4 w-4 text-mineral-primary" />
              {tab === 'renew' ? 'Support Chat' : 'Back to Renewal'}
            </button>
            <button type="button" onClick={onSignOut} className={secondaryBtnClass}>
              <LogOut className="h-4 w-4" /> Sign Out
            </button>
          </div>
        </MineralCard>

        {tab === 'renew' ? (
          <SubscriptionRenewalPanel
            tenant={tenant}
            membership={membership}
            config={config}
            proofs={proofs}
            onZoomImage={onZoomImage}
          />
        ) : (
          <SupportChatPanel
            viewerRole="STORE"
            thread={supportThread}
            messages={supportMessages}
            storeName={tenant.name}
            onZoomImage={onZoomImage}
            onSend={(text, img) =>
              sendStoreSupportMessage({
                tenantId: tenant.tenantId,
                storeName: tenant.name,
                senderName: membership.name,
                text,
                imageBase64: img,
              })
            }
          />
        )}
      </div>
    </div>
  );
};

export const LockoutStatusPage: React.FC<{
  title: string;
  description: string;
  tenant: Tenant | null;
  canChatSupport: boolean;
  supportThread: SupportThread | null;
  supportMessages: SupportMessage[];
  isPlatformAdmin: boolean;
  onOpenAdminConsole: () => void;
  onSignOut: () => void;
  onZoomImage: (src: string) => void;
}> = ({
  title,
  description,
  tenant,
  canChatSupport,
  supportThread,
  supportMessages,
  isPlatformAdmin,
  onOpenAdminConsole,
  onSignOut,
  onZoomImage,
}) => (
  <div className="min-h-screen bg-mineral-bg p-4 md:p-8 flex items-center justify-center">
    <div className="w-full max-w-3xl space-y-5">
      <MineralCard className="p-6 flex flex-wrap items-center justify-between gap-4 border-mineral-error/40">
        <div className="flex items-center gap-3">
          <div className="flex h-11 w-11 items-center justify-center rounded-xl bg-mineral-error-bg text-mineral-error">
            <Lock className="h-6 w-6" />
          </div>
          <div>
            <h1 className="text-lg font-extrabold text-mineral-ink">{title}</h1>
            <p className="text-xs text-mineral-muted">{description}</p>
          </div>
        </div>
        <div className="flex items-center gap-2">
          {isPlatformAdmin ? (
            <button type="button" onClick={onOpenAdminConsole} className={primaryBtnClass}>
              Open Admin Panel
            </button>
          ) : null}
          <button type="button" onClick={onSignOut} className={secondaryBtnClass}>
            <LogOut className="h-4 w-4" /> Sign Out
          </button>
        </div>
      </MineralCard>

      {canChatSupport && tenant ? (
        <SupportChatPanel
          viewerRole="STORE"
          thread={supportThread}
          messages={supportMessages}
          storeName={tenant.name}
          onZoomImage={onZoomImage}
          onSend={(text, img) =>
            sendStoreSupportMessage({
              tenantId: tenant.tenantId,
              storeName: tenant.name,
              senderName: tenant.name,
              text,
              imageBase64: img,
            })
          }
        />
      ) : null}
    </div>
  </div>
);
