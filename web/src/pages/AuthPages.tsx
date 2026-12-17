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
} from 'lucide-react';
import {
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

export const FirebaseConfigMissingPage: React.FC = () => {
  const [snippet, setSnippet] = useState('');
  const [apiKey, setApiKey] = useState('');
  const [appId, setAppId] = useState('');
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
    <div className="min-h-screen bg-mineral-bg flex items-center justify-center p-4">
      <MineralCard className="max-w-xl w-full p-7 space-y-5">
        <div className="flex items-center gap-3">
          <div className="flex h-11 w-11 items-center justify-center rounded-xl bg-mineral-primary text-white font-extrabold">
            Rx
          </div>
          <div>
            <h1 className="text-lg font-extrabold text-mineral-ink">Connect PharmacyOS Web</h1>
            <p className="text-xs text-mineral-muted">
              One-time browser link to Firebase project <span className="font-semibold">pharmacyos-7955d</span>
            </p>
          </div>
        </div>

        <div className="rounded-xl border border-mineral-outline bg-mineral-well p-4 text-xs text-mineral-muted space-y-1.5 leading-relaxed">
          <div className="font-bold text-mineral-ink">2 easy steps:</div>
          <p>
            1. Open{' '}
            <a
              href="https://console.firebase.google.com/project/pharmacyos-7955d/settings/general/"
              target="_blank"
              rel="noreferrer"
              className="font-bold text-mineral-primary underline"
            >
              Firebase Project Settings
            </a>{' '}
            → under <strong>Your apps</strong>, click <strong>Web (&lt;/&gt;)</strong> → copy the{' '}
            <code className="rounded bg-white px-1 border border-mineral-outline">firebaseConfig</code> code.
          </p>
          <p>
            2. Paste that entire code below and click <strong>Connect &amp; Open App</strong>. (Also add this site
            domain in <strong>Authentication → Settings → Authorized domains</strong>.)
          </p>
        </div>

        <form onSubmit={handleConnect} className="space-y-3">
          <div>
            <label className={labelClass}>Paste Firebase Web Config (Quick Paste)</label>
            <textarea
              rows={4}
              value={snippet}
              onChange={(e) => handleSnippetChange(e.target.value)}
              placeholder={'const firebaseConfig = {\n  apiKey: "AIza...",\n  ...\n  appId: "1:905709651658:web:..."\n};'}
              className={`${inputClass} font-mono text-xs`}
            />
          </div>

          <div className="grid sm:grid-cols-2 gap-3">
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

          {err ? (
            <div className="rounded-xl border border-mineral-error/30 bg-mineral-error-bg px-3.5 py-2.5 text-xs font-semibold text-mineral-error">
              {err}
            </div>
          ) : null}

          <button type="submit" className={`${primaryBtnClass} w-full py-3`}>
            Connect &amp; Open App
          </button>
        </form>
      </MineralCard>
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
    <div className="min-h-screen bg-mineral-bg flex items-center justify-center p-4">
      <div className="w-full max-w-4xl grid md:grid-cols-2 gap-6 items-stretch">
        <HeroEmeraldCard className="p-7 flex flex-col justify-between">
          <div>
            <div className="inline-flex items-center gap-2 rounded-full border border-white/25 bg-white/10 px-3 py-1 text-xs font-bold">
              <ShieldCheck className="h-3.5 w-3.5" />
              Zero-Trust Cloud Sync
            </div>
            <h1 className="mt-5 text-3xl font-extrabold tracking-tight">PharmacyOS Web</h1>
            <p className="mt-2 text-sm text-white/85 leading-relaxed">
              Run your exact Android pharmacy billing counter, batch FEFO stock, GST GSTR summaries, Khata ledgers, and
              Platform Admin desk directly in any browser.
            </p>
          </div>
          <div className="mt-8 grid grid-cols-2 gap-3 text-xs">
            <div className="rounded-xl bg-white/10 border border-white/15 p-3">
              <div className="font-bold">Same Live Data</div>
              <div className="text-white/75 mt-0.5">Instant sync between mobile counter & desktop</div>
            </div>
            <div className="rounded-xl bg-white/10 border border-white/15 p-3">
              <div className="font-bold">Verified Google Auth</div>
              <div className="text-white/75 mt-0.5">Strict per-store isolation & tamper guards</div>
            </div>
          </div>
        </HeroEmeraldCard>

        <MineralCard className="p-7 flex flex-col justify-center">
          <h2 className="text-xl font-extrabold text-mineral-ink">Sign in to your pharmacy</h2>
          <p className="mt-1 text-sm text-mineral-muted">
            Use the same Google account linked to your PharmacyOS Android store or Platform Admin profile.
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
            className={`${primaryBtnClass} mt-6 w-full py-3.5 text-base`}
          >
            {loading ? <Loader2 className="h-5 w-5 animate-spin" /> : null}
            Continue with Google
          </button>

          <p className="mt-4 text-[11px] text-mineral-muted leading-relaxed">
            Security notice: All billing, stock, and customer records are protected by verified Google identity checks and
            store-level Firestore rules.
          </p>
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
      <div className="w-full max-w-2xl space-y-4">
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-2.5">
            <div className="flex h-10 w-10 items-center justify-center rounded-xl bg-mineral-primary text-white font-extrabold">
              <Store className="h-5 w-5" />
            </div>
            <div>
              <h1 className="text-lg font-extrabold text-mineral-ink">Set Up Your Pharmacy Store</h1>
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

        <MineralCard className="p-6">
          <div className="mb-4 rounded-xl border border-mineral-primary/25 bg-mineral-primary-container/60 px-4 py-2.5 text-xs font-semibold text-mineral-on-primary-container">
            Includes a {defaultTrialDays}-day live trial. Your store data will immediately sync with Android & Web.
          </div>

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
            <h3 className="text-base font-extrabold text-mineral-ink">Scan UPI QR & Pay</h3>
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
