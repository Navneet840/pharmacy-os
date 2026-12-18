import React, { useEffect, useState } from 'react';
import { Save, UserPlus, Shield, MessageSquareText, Loader2 } from 'lucide-react';
import { formatDate, formatDateTime, friendlyErrorMessage } from '../lib/security';
import {
  addStaffMember,
  markSupportReadByStore,
  saveStoreSettings,
  sendStoreSupportMessage,
  updateStaffMemberStatus,
} from '../services/pharmacyRepo';
import {
  getDaysRemaining,
  getEffectiveExpiryAt,
  type AuditLog,
  type Membership,
  type PaymentProofRequest,
  type StoreSettings,
  type SubscriptionConfig,
  type SupportMessage,
  type SupportThread,
  type Tenant,
} from '../types/models';
import { SupportChatPanel } from '../components/SupportChatPanel';
import { SubscriptionRenewalPanel } from './AuthPages';
import {
  MineralCard,
  StatusBadge,
  inputClass,
  labelClass,
  primaryBtnClass,
  secondaryBtnClass,
} from '../components/UiPrimitives';

interface SettingsAndSupportPageProps {
  mode: 'settings' | 'support';
  tenant: Tenant;
  membership: Membership;
  settings: StoreSettings;
  staff: Membership[];
  auditLogs: AuditLog[];
  subscriptionConfig: SubscriptionConfig;
  proofs: PaymentProofRequest[];
  supportThread: SupportThread | null;
  supportMessages: SupportMessage[];
  onZoomImage: (src: string) => void;
  onNotify: (msg: string, isError?: boolean) => void;
  onOpenSupportTab: () => void;
  isLoadingAuditLogs?: boolean;
  onAuditTabToggle?: (active: boolean) => void;
}

export const SettingsAndSupportPage: React.FC<SettingsAndSupportPageProps> = ({
  mode,
  tenant,
  membership,
  settings,
  staff,
  auditLogs,
  subscriptionConfig,
  proofs,
  supportThread,
  supportMessages,
  onZoomImage,
  onNotify,
  onOpenSupportTab,
  isLoadingAuditLogs = false,
  onAuditTabToggle,
}) => {
  const [subTab, setSubTab] = useState<'general' | 'staff' | 'plan' | 'audit'>('general');

  useEffect(() => {
    const active = mode === 'settings' && subTab === 'audit';
    onAuditTabToggle?.(active);
    return () => {
      if (active) onAuditTabToggle?.(false);
    };
  }, [mode, onAuditTabToggle, subTab]);
  const [form, setForm] = useState<StoreSettings>(settings);
  const [saving, setSaving] = useState(false);

  const [staffEmail, setStaffEmail] = useState('');
  const [staffName, setStaffName] = useState('');
  const [staffRole, setStaffRole] = useState<'STAFF' | 'MANAGER' | 'OWNER'>('STAFF');
  const [addingStaff, setAddingStaff] = useState(false);

  useEffect(() => {
    setForm(settings);
  }, [settings]);

  useEffect(() => {
    if (mode === 'support' && supportThread && supportThread.unreadByStoreCount > 0) {
      markSupportReadByStore(tenant.tenantId).catch(() => {});
    }
  }, [mode, supportThread, tenant.tenantId]);

  if (mode === 'support') {
    return (
      <div className="max-w-4xl mx-auto">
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
      </div>
    );
  }

  const handleSaveSettings = async (e: React.FormEvent) => {
    e.preventDefault();
    if (saving) return;
    setSaving(true);
    try {
      await saveStoreSettings(tenant.tenantId, form);
      onNotify('Store GST & invoice settings saved.');
    } catch (err) {
      onNotify(friendlyErrorMessage(err, 'Failed to save settings.'), true);
    } finally {
      setSaving(false);
    }
  };

  const handleAddStaff = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!staffEmail.trim() || addingStaff) return;
    setAddingStaff(true);
    try {
      await addStaffMember({
        tenantId: tenant.tenantId,
        email: staffEmail,
        name: staffName,
        role: staffRole,
      });
      setStaffEmail('');
      setStaffName('');
      onNotify('Staff member added to roster.');
    } catch (err) {
      onNotify(friendlyErrorMessage(err, 'Could not add staff.'), true);
    } finally {
      setAddingStaff(false);
    }
  };

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap gap-2">
          {(
            [
              ['general', 'Store & GST'],
              ['staff', `Staff Roster (${staff.length})`],
              ['plan', 'Plan & UPI QR Renewal'],
              ['audit', 'Security Audit Log'],
            ] as const
          ).map(([id, label]) => (
            <button
              key={id}
              type="button"
              onClick={() => setSubTab(id)}
              className={subTab === id ? primaryBtnClass : secondaryBtnClass}
            >
              {label}
            </button>
          ))}
        </div>

        <button type="button" onClick={onOpenSupportTab} className={secondaryBtnClass}>
          <MessageSquareText className="h-4 w-4 text-mineral-primary" />
          Support Chat
          {(supportThread?.unreadByStoreCount || 0) > 0 ? (
            <span className="rounded-full bg-mineral-error px-1.5 py-0.5 text-[10px] font-bold text-white">
              {supportThread?.unreadByStoreCount}
            </span>
          ) : null}
        </button>
      </div>

      {subTab === 'general' ? (
        <MineralCard className="p-6 max-w-4xl">
          <form onSubmit={handleSaveSettings} className="space-y-6">
            <div className="grid sm:grid-cols-2 gap-4">
              <div>
                <label className={labelClass}>Store Display Name</label>
                <input
                  required
                  value={form.storeName}
                  onChange={(e) => setForm({ ...form, storeName: e.target.value })}
                  className={inputClass}
                />
              </div>
              <div>
                <label className={labelClass}>Legal Business Name</label>
                <input
                  value={form.legalName}
                  onChange={(e) => setForm({ ...form, legalName: e.target.value })}
                  className={inputClass}
                />
              </div>
              <div>
                <label className={labelClass}>Phone</label>
                <input
                  value={form.phone}
                  onChange={(e) => setForm({ ...form, phone: e.target.value })}
                  className={inputClass}
                />
              </div>
              <div>
                <label className={labelClass}>Email</label>
                <input
                  type="email"
                  value={form.email}
                  onChange={(e) => setForm({ ...form, email: e.target.value })}
                  className={inputClass}
                />
              </div>
              <div>
                <label className={labelClass}>GSTIN</label>
                <input
                  value={form.gstin}
                  onChange={(e) => setForm({ ...form, gstin: e.target.value.toUpperCase() })}
                  placeholder="27ABCDE1234F1Z5"
                  className={inputClass}
                />
              </div>
              <div>
                <label className={labelClass}>Drug Licence No. (DL No.)</label>
                <input
                  value={form.drugLicenseNumber}
                  onChange={(e) => setForm({ ...form, drugLicenseNumber: e.target.value.toUpperCase() })}
                  placeholder="e.g. MH-MZ2-123456 / 20B-21B"
                  className={inputClass}
                />
              </div>
              <div className="sm:col-span-2">
                <label className={labelClass}>Store Address</label>
                <input
                  value={form.address}
                  onChange={(e) => setForm({ ...form, address: e.target.value })}
                  className={inputClass}
                />
              </div>
              <div>
                <label className={labelClass}>Default Place of Supply</label>
                <input
                  value={form.placeOfSupply}
                  onChange={(e) => setForm({ ...form, placeOfSupply: e.target.value })}
                  placeholder="e.g. Maharashtra (27)"
                  className={inputClass}
                />
              </div>
              <div>
                <label className={labelClass}>Invoice Tagline</label>
                <input
                  value={form.tagline}
                  onChange={(e) => setForm({ ...form, tagline: e.target.value })}
                  placeholder="A single stop for all your Healthcare needs!"
                  className={inputClass}
                />
              </div>
              <div>
                <label className={labelClass}>Invoice Prefix</label>
                <input
                  value={form.invoicePrefix}
                  onChange={(e) => setForm({ ...form, invoicePrefix: e.target.value.toUpperCase() })}
                  className={inputClass}
                />
              </div>
              <div>
                <label className={labelClass}>Default GST Rate (%) &amp; Alert Threshold</label>
                <div className="grid grid-cols-2 gap-2">
                  <input
                    type="number"
                    step="0.5"
                    value={form.taxRate}
                    onChange={(e) => setForm({ ...form, taxRate: Number(e.target.value) || 0 })}
                    className={inputClass}
                  />
                  <input
                    type="number"
                    value={form.lowStockThreshold}
                    onChange={(e) => setForm({ ...form, lowStockThreshold: Number(e.target.value) || 10 })}
                    className={inputClass}
                  />
                </div>
              </div>
            </div>

            <div className="border-t border-mineral-outline-subtle pt-4 space-y-3">
              <div>
                <h3 className="text-sm font-extrabold text-mineral-ink">Bank &amp; UPI QR Details (Shown on Tax Invoices)</h3>
                <p className="text-xs text-mineral-muted">Add your UPI ID so every invoice automatically prints a scannable &ldquo;Pay using UPI&rdquo; QR code.</p>
              </div>
              <div className="grid sm:grid-cols-3 gap-3">
                <div>
                  <label className={labelClass}>Bank Name</label>
                  <input
                    value={form.bankName}
                    onChange={(e) => setForm({ ...form, bankName: e.target.value })}
                    placeholder="e.g. ICICI Bank"
                    className={inputClass}
                  />
                </div>
                <div>
                  <label className={labelClass}>Branch</label>
                  <input
                    value={form.bankBranch}
                    onChange={(e) => setForm({ ...form, bankBranch: e.target.value })}
                    placeholder="Branch name"
                    className={inputClass}
                  />
                </div>
                <div>
                  <label className={labelClass}>IFSC Code</label>
                  <input
                    value={form.bankIfsc}
                    onChange={(e) => setForm({ ...form, bankIfsc: e.target.value.toUpperCase() })}
                    placeholder="ICIC0000123"
                    className={inputClass}
                  />
                </div>
                <div className="sm:col-span-2">
                  <label className={labelClass}>Account Number</label>
                  <input
                    value={form.bankAccountNumber}
                    onChange={(e) => setForm({ ...form, bankAccountNumber: e.target.value })}
                    placeholder="Bank account number"
                    className={inputClass}
                  />
                </div>
                <div>
                  <label className={labelClass}>UPI ID (for QR)</label>
                  <input
                    value={form.upiId}
                    onChange={(e) => setForm({ ...form, upiId: e.target.value })}
                    placeholder="pharmacy@upi"
                    className={inputClass}
                  />
                </div>
              </div>
            </div>

            <div className="border-t border-mineral-outline-subtle pt-4 space-y-3">
              <div>
                <label className={labelClass}>Invoice Terms &amp; Conditions</label>
                <textarea
                  rows={3}
                  value={form.invoiceTerms}
                  onChange={(e) => setForm({ ...form, invoiceTerms: e.target.value })}
                  placeholder="Enter one term per line..."
                  className={inputClass}
                />
              </div>

              <div className="flex items-center gap-2 pt-1">
                <input
                  id="gst-toggle"
                  type="checkbox"
                  checked={form.gstEnabled}
                  onChange={(e) => setForm({ ...form, gstEnabled: e.target.checked })}
                  className="h-4 w-4 accent-mineral-primary"
                />
                <label htmlFor="gst-toggle" className="text-sm font-semibold text-mineral-ink">
                  Enable GST tax breakdown by default on POS invoices
                </label>
              </div>
            </div>

            <div className="pt-1">
              <button type="submit" disabled={saving} className={primaryBtnClass}>
                {saving ? <Loader2 className="h-4 w-4 animate-spin" /> : <Save className="h-4 w-4" />}
                Save Settings
              </button>
            </div>
          </form>
        </MineralCard>
      ) : null}

      {subTab === 'staff' ? (
        <div className="grid lg:grid-cols-12 gap-5 items-start">
          <MineralCard className="lg:col-span-5 p-5">
            <h3 className="text-sm font-extrabold text-mineral-ink mb-3">Add Team Member</h3>
            <form onSubmit={handleAddStaff} className="space-y-3">
              <div>
                <label className={labelClass}>Email *</label>
                <input
                  type="email"
                  required
                  value={staffEmail}
                  onChange={(e) => setStaffEmail(e.target.value)}
                  className={inputClass}
                />
              </div>
              <div>
                <label className={labelClass}>Full Name</label>
                <input value={staffName} onChange={(e) => setStaffName(e.target.value)} className={inputClass} />
              </div>
              <div>
                <label className={labelClass}>Role</label>
                <select
                  value={staffRole}
                  onChange={(e) => setStaffRole(e.target.value as 'STAFF' | 'MANAGER' | 'OWNER')}
                  className={inputClass}
                >
                  <option value="STAFF">STAFF</option>
                  <option value="MANAGER">MANAGER</option>
                  <option value="OWNER">OWNER</option>
                </select>
              </div>
              <button type="submit" disabled={addingStaff} className={`${primaryBtnClass} w-full`}>
                <UserPlus className="h-4 w-4" /> Add Staff Member
              </button>
            </form>
          </MineralCard>

          <MineralCard className="lg:col-span-7 p-5 space-y-2.5">
            <h3 className="text-sm font-extrabold text-mineral-ink">Registered Roster ({staff.length})</h3>
            {staff.map((m) => (
              <div
                key={m.uid}
                className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-mineral-outline-subtle bg-mineral-well/65 p-3"
              >
                <div>
                  <div className="flex items-center gap-2">
                    <span className="text-sm font-bold text-mineral-ink">{m.name || m.email}</span>
                    <StatusBadge label={m.role} tone="primary" />
                    <StatusBadge
                      label={m.status}
                      tone={m.status === 'ACTIVE' ? 'success' : m.status === 'REVOKED' ? 'error' : 'warning'}
                    />
                  </div>
                  <div className="text-xs text-mineral-muted">{m.email}</div>
                </div>
                {m.uid !== tenant.ownerUid ? (
                  <div className="flex gap-1.5">
                    <button
                      type="button"
                      onClick={() =>
                        updateStaffMemberStatus(tenant.tenantId, m.uid, {
                          status: m.status === 'ACTIVE' ? 'INACTIVE' : 'ACTIVE',
                        })
                      }
                      className={secondaryBtnClass}
                    >
                      {m.status === 'ACTIVE' ? 'Pause' : 'Activate'}
                    </button>
                  </div>
                ) : null}
              </div>
            ))}
          </MineralCard>
        </div>
      ) : null}

      {subTab === 'plan' ? (
        <div className="space-y-4">
          <MineralCard className="p-4 flex flex-wrap items-center justify-between gap-3">
            <div>
              <div className="text-xs font-bold uppercase text-mineral-muted">Current Plan</div>
              <div className="text-base font-extrabold text-mineral-ink">
                {tenant.subscriptionPlan} ({tenant.subscriptionStatus})
              </div>
              <div className="text-xs text-mineral-muted">
                Valid until {formatDate(getEffectiveExpiryAt(tenant))} ({Math.max(0, getDaysRemaining(tenant))} days remaining)
              </div>
            </div>
            <StatusBadge
              label={tenant.subscriptionStatus === 'PAID' ? 'PAID PLAN' : 'TRIAL PLAN'}
              tone={tenant.subscriptionStatus === 'PAID' ? 'success' : 'billing'}
            />
          </MineralCard>
          <SubscriptionRenewalPanel
            tenant={tenant}
            membership={membership}
            config={subscriptionConfig}
            proofs={proofs}
            onZoomImage={onZoomImage}
          />
        </div>
      ) : null}

      {subTab === 'audit' ? (
        <MineralCard className="p-5 space-y-2.5">
          <div className="flex items-center gap-2 mb-2">
            <Shield className="h-4 w-4 text-mineral-primary" />
            <h3 className="text-sm font-extrabold text-mineral-ink">Tamper-Protected Store Activity Audit Log (Latest 100)</h3>
          </div>
          {isLoadingAuditLogs && auditLogs.length === 0 ? (
            <div className="py-6 text-center text-xs font-semibold text-mineral-muted">Loading latest activity logs…</div>
          ) : auditLogs.length === 0 ? (
            <div className="py-6 text-center text-xs text-mineral-muted">No activity records yet.</div>
          ) : (
            auditLogs.map((log) => (
              <div key={log.id} className="rounded-xl border border-mineral-outline-subtle bg-mineral-well/65 p-3">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <StatusBadge label={log.action} tone="neutral" />
                  <span className="text-[11px] text-mineral-muted">{formatDateTime(log.timestamp)}</span>
                </div>
                <div className="mt-1 text-xs font-semibold text-mineral-ink">{log.details}</div>
                <div className="text-[11px] text-mineral-muted mt-0.5">Actor: {log.actorEmail || log.actorUid}</div>
              </div>
            ))
          )}
        </MineralCard>
      ) : null}
    </div>
  );
};
