import React, { useState } from 'react';
import { Plus, IndianRupee, Search, Loader2 } from 'lucide-react';
import { formatDateTime, formatINR, friendlyErrorMessage } from '../lib/security';
import {
  addCustomerRecord,
  addSupplierRecord,
  recordCustomerPaymentTx,
  recordSupplierPaymentTx,
} from '../services/pharmacyRepo';
import type { Customer, CustomerPayment, Supplier, SupplierPayment } from '../types/models';
import {
  MetricWell,
  MineralCard,
  Modal,
  StatusBadge,
  inputClass,
  labelClass,
  primaryBtnClass,
  secondaryBtnClass,
  tableBodyRowClass,
  tableHeadRowClass,
} from '../components/UiPrimitives';

export const CustomersPage: React.FC<{
  tenantId: string;
  customers: Customer[];
  payments: CustomerPayment[];
  onNotify: (msg: string, isError?: boolean) => void;
}> = ({ tenantId, customers, payments, onNotify }) => {
  const [search, setSearch] = useState('');
  const [addOpen, setAddOpen] = useState(false);
  const [name, setName] = useState('');
  const [phone, setPhone] = useState('');
  const [email, setEmail] = useState('');
  const [address, setAddress] = useState('');
  const [saving, setSaving] = useState(false);

  const [payTarget, setPayTarget] = useState<Customer | null>(null);
  const [payAmount, setPayAmount] = useState('');
  const [payMethod, setPayMethod] = useState('Cash');
  const [payRef, setPayRef] = useState('');
  const [paying, setPaying] = useState(false);

  const filtered = customers.filter(
    (c) =>
      c.name.toLowerCase().includes(search.trim().toLowerCase()) ||
      c.phone.toLowerCase().includes(search.trim().toLowerCase()),
  );
  const totalReceivable = customers.reduce((s, c) => s + c.balance, 0);

  const handleAdd = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!name.trim() || saving) return;
    setSaving(true);
    try {
      await addCustomerRecord({ tenantId, name, phone, email, address });
      setName('');
      setPhone('');
      setEmail('');
      setAddress('');
      setAddOpen(false);
      onNotify('Customer added to Khata.');
    } catch (err) {
      onNotify(friendlyErrorMessage(err, 'Failed to add customer.'), true);
    } finally {
      setSaving(false);
    }
  };

  const handlePayment = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!payTarget || paying) return;
    setPaying(true);
    try {
      await recordCustomerPaymentTx({
        tenantId,
        customerId: payTarget.id,
        customerName: payTarget.name,
        amount: Number(payAmount) || 0,
        paymentMethod: payMethod,
        reference: payRef,
      });
      onNotify(`Collected payment from ${payTarget.name}`);
      setPayTarget(null);
    } catch (err) {
      onNotify(friendlyErrorMessage(err, 'Failed to record collection.'), true);
    } finally {
      setPaying(false);
    }
  };

  return (
    <div className="space-y-5">
      <div className="grid sm:grid-cols-3 gap-3">
        <MetricWell label="Total Customers" value={customers.length} tone="customer" />
        <MetricWell label="Pending Customer Dues" value={formatINR(totalReceivable)} tone="warning" />
        <MetricWell label="Receipts Logged" value={payments.length} tone="success" />
      </div>

      <MineralCard className="p-4 flex flex-wrap items-center justify-between gap-3">
        <div className="relative flex-1 min-w-[220px]">
          <Search className="absolute left-3.5 top-3 h-4 w-4 text-mineral-muted" />
          <input
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder="Search customer by name or phone..."
            className="w-full rounded-xl border border-mineral-outline bg-mineral-well/60 pl-10 pr-4 py-2 text-sm focus:border-mineral-primary focus:bg-white focus:outline-none"
          />
        </div>
        <button type="button" onClick={() => setAddOpen(true)} className={primaryBtnClass}>
          <Plus className="h-4 w-4" /> Add Customer
        </button>
      </MineralCard>

      <div className="grid lg:grid-cols-12 gap-5 items-start">
        <MineralCard className="lg:col-span-7 overflow-hidden">
          <div className="overflow-x-auto">
            {filtered.length === 0 ? (
              <div className="p-8 text-center text-sm text-mineral-muted">No customers found.</div>
            ) : (
              <table className="w-full text-xs">
                <thead>
                  <tr className={tableHeadRowClass}>
                    <th className="px-4 py-2.5">Customer &amp; Contact</th>
                    <th className="px-3 py-2.5 text-right">Khata Balance</th>
                    <th className="px-4 py-2.5 text-right">Action</th>
                  </tr>
                </thead>
                <tbody>
                  {filtered.map((c) => (
                    <tr key={c.id} className={tableBodyRowClass}>
                      <td className="px-4 py-3">
                        <div className="text-sm font-extrabold text-mineral-ink">{c.name}</div>
                        <div className="text-[11px] text-mineral-muted">
                          {c.phone || 'No phone'} {c.address ? `• ${c.address}` : ''}
                        </div>
                      </td>
                      <td className="px-3 py-3 text-right">
                        <StatusBadge
                          label={c.balance > 0 ? `Due ${formatINR(c.balance)}` : 'Clear'}
                          tone={c.balance > 0 ? 'warning' : 'success'}
                        />
                      </td>
                      <td className="px-4 py-3 text-right">
                        <button
                          type="button"
                          onClick={() => {
                            setPayTarget(c);
                            setPayAmount(c.balance > 0 ? String(c.balance) : '');
                            setPayRef('');
                          }}
                          className={secondaryBtnClass}
                        >
                          <IndianRupee className="h-3.5 w-3.5 text-mineral-primary" /> Collect Due
                        </button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </div>
        </MineralCard>

        <MineralCard className="lg:col-span-5 p-5 space-y-3">
          <h3 className="text-sm font-extrabold text-mineral-ink">Recent Customer Collections</h3>
          <div className="space-y-2 max-h-[460px] overflow-y-auto pr-1">
            {payments.slice(0, 20).map((p) => (
              <div key={p.id} className="rounded-xl border border-mineral-outline-subtle bg-mineral-well/60 p-3">
                <div className="flex justify-between text-xs font-bold">
                  <span className="text-mineral-ink">{p.customerName}</span>
                  <span className="text-mineral-success tabular-nums">+{formatINR(p.amount)}</span>
                </div>
                <div className="text-[11px] text-mineral-muted mt-0.5">
                  {p.paymentMethod} • {p.reference} • {formatDateTime(p.timestamp)}
                </div>
              </div>
            ))}
            {payments.length === 0 ? (
              <div className="text-xs text-mineral-muted text-center py-6">No customer payments recorded yet.</div>
            ) : null}
          </div>
        </MineralCard>
      </div>

      <Modal open={addOpen} onClose={() => setAddOpen(false)} title="Add Customer to Khata">
        <form onSubmit={handleAdd} className="space-y-3">
          <div>
            <label className={labelClass}>Customer Name *</label>
            <input required value={name} onChange={(e) => setName(e.target.value)} className={inputClass} />
          </div>
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className={labelClass}>Phone</label>
              <input value={phone} onChange={(e) => setPhone(e.target.value)} className={inputClass} />
            </div>
            <div>
              <label className={labelClass}>Email</label>
              <input value={email} onChange={(e) => setEmail(e.target.value)} className={inputClass} />
            </div>
          </div>
          <div>
            <label className={labelClass}>Address</label>
            <input value={address} onChange={(e) => setAddress(e.target.value)} className={inputClass} />
          </div>
          <div className="flex justify-end gap-2 pt-2">
            <button type="button" onClick={() => setAddOpen(false)} className={secondaryBtnClass}>
              Cancel
            </button>
            <button type="submit" disabled={saving} className={primaryBtnClass}>
              {saving ? <Loader2 className="h-4 w-4 animate-spin" /> : null}
              Save Customer
            </button>
          </div>
        </form>
      </Modal>

      <Modal
        open={Boolean(payTarget)}
        onClose={() => setPayTarget(null)}
        title={`Collect Payment: ${payTarget?.name || ''}`}
        subtitle={`Current pending balance: ${formatINR(payTarget?.balance || 0)}`}
      >
        <form onSubmit={handlePayment} className="space-y-3">
          <div>
            <label className={labelClass}>Amount Collected (₹) *</label>
            <input
              type="number"
              step="0.01"
              min="0.01"
              required
              value={payAmount}
              onChange={(e) => setPayAmount(e.target.value)}
              className={inputClass}
            />
          </div>
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className={labelClass}>Method</label>
              <select value={payMethod} onChange={(e) => setPayMethod(e.target.value)} className={inputClass}>
                <option>Cash</option>
                <option>UPI</option>
                <option>Card</option>
              </select>
            </div>
            <div>
              <label className={labelClass}>Reference</label>
              <input value={payRef} onChange={(e) => setPayRef(e.target.value)} placeholder="Optional" className={inputClass} />
            </div>
          </div>
          <div className="flex justify-end gap-2 pt-2">
            <button type="button" onClick={() => setPayTarget(null)} className={secondaryBtnClass}>
              Cancel
            </button>
            <button type="submit" disabled={paying} className={primaryBtnClass}>
              {paying ? <Loader2 className="h-4 w-4 animate-spin" /> : null}
              Confirm Collection
            </button>
          </div>
        </form>
      </Modal>
    </div>
  );
};

export const SuppliersPage: React.FC<{
  tenantId: string;
  suppliers: Supplier[];
  payments: SupplierPayment[];
  onNotify: (msg: string, isError?: boolean) => void;
}> = ({ tenantId, suppliers, payments, onNotify }) => {
  const [search, setSearch] = useState('');
  const [addOpen, setAddOpen] = useState(false);
  const [name, setName] = useState('');
  const [phone, setPhone] = useState('');
  const [email, setEmail] = useState('');
  const [gstin, setGstin] = useState('');
  const [address, setAddress] = useState('');
  const [saving, setSaving] = useState(false);

  const [payTarget, setPayTarget] = useState<Supplier | null>(null);
  const [payAmount, setPayAmount] = useState('');
  const [payMethod, setPayMethod] = useState('Bank Transfer');
  const [payRef, setPayRef] = useState('');
  const [paying, setPaying] = useState(false);

  const filtered = suppliers.filter(
    (s) =>
      s.name.toLowerCase().includes(search.trim().toLowerCase()) ||
      s.gstin.toLowerCase().includes(search.trim().toLowerCase()),
  );
  const totalPayable = suppliers.reduce((s, sp) => s + sp.balance, 0);

  const handleAdd = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!name.trim() || saving) return;
    setSaving(true);
    try {
      await addSupplierRecord({ tenantId, name, phone, email, address, gstin });
      setName('');
      setPhone('');
      setEmail('');
      setGstin('');
      setAddress('');
      setAddOpen(false);
      onNotify('Distributor added.');
    } catch (err) {
      onNotify(friendlyErrorMessage(err, 'Failed to add distributor.'), true);
    } finally {
      setSaving(false);
    }
  };

  const handlePayout = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!payTarget || paying) return;
    setPaying(true);
    try {
      await recordSupplierPaymentTx({
        tenantId,
        supplierId: payTarget.id,
        supplierName: payTarget.name,
        amount: Number(payAmount) || 0,
        paymentMethod: payMethod,
        reference: payRef,
      });
      onNotify(`Recorded payout to ${payTarget.name}`);
      setPayTarget(null);
    } catch (err) {
      onNotify(friendlyErrorMessage(err, 'Failed to record payout.'), true);
    } finally {
      setPaying(false);
    }
  };

  return (
    <div className="space-y-5">
      <div className="grid sm:grid-cols-3 gap-3">
        <MetricWell label="Distributors" value={suppliers.length} tone="purchase" />
        <MetricWell label="Outstanding Payable" value={formatINR(totalPayable)} tone="warning" />
        <MetricWell label="Payouts Recorded" value={payments.length} tone="success" />
      </div>

      <MineralCard className="p-4 flex flex-wrap items-center justify-between gap-3">
        <div className="relative flex-1 min-w-[220px]">
          <Search className="absolute left-3.5 top-3 h-4 w-4 text-mineral-muted" />
          <input
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder="Search distributor or GSTIN..."
            className="w-full rounded-xl border border-mineral-outline bg-mineral-well/60 pl-10 pr-4 py-2 text-sm focus:border-mineral-primary focus:bg-white focus:outline-none"
          />
        </div>
        <button type="button" onClick={() => setAddOpen(true)} className={primaryBtnClass}>
          <Plus className="h-4 w-4" /> Add Distributor
        </button>
      </MineralCard>

      <div className="grid lg:grid-cols-12 gap-5 items-start">
        <MineralCard className="lg:col-span-7 overflow-hidden">
          <div className="overflow-x-auto">
            {filtered.length === 0 ? (
              <div className="p-8 text-center text-sm text-mineral-muted">No suppliers found.</div>
            ) : (
              <table className="w-full text-xs">
                <thead>
                  <tr className={tableHeadRowClass}>
                    <th className="px-4 py-2.5">Distributor &amp; GSTIN</th>
                    <th className="px-3 py-2.5 text-right">Payable</th>
                    <th className="px-4 py-2.5 text-right">Action</th>
                  </tr>
                </thead>
                <tbody>
                  {filtered.map((s) => (
                    <tr key={s.id} className={tableBodyRowClass}>
                      <td className="px-4 py-3">
                        <div className="text-sm font-extrabold text-mineral-ink">{s.name}</div>
                        <div className="text-[11px] text-mineral-muted">
                          {s.phone || 'No phone'} {s.gstin ? `• GSTIN ${s.gstin}` : ''}
                        </div>
                      </td>
                      <td className="px-3 py-3 text-right">
                        <StatusBadge
                          label={s.balance > 0 ? `Payable ${formatINR(s.balance)}` : 'Settled'}
                          tone={s.balance > 0 ? 'warning' : 'success'}
                        />
                      </td>
                      <td className="px-4 py-3 text-right">
                        <button
                          type="button"
                          onClick={() => {
                            setPayTarget(s);
                            setPayAmount(s.balance > 0 ? String(s.balance) : '');
                            setPayRef('');
                          }}
                          className={secondaryBtnClass}
                        >
                          <IndianRupee className="h-3.5 w-3.5 text-mineral-primary" /> Record Payout
                        </button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </div>
        </MineralCard>

        <MineralCard className="lg:col-span-5 p-5 space-y-3">
          <h3 className="text-sm font-extrabold text-mineral-ink">Recent Distributor Payouts</h3>
          <div className="space-y-2 max-h-[460px] overflow-y-auto pr-1">
            {payments.slice(0, 20).map((p) => (
              <div key={p.id} className="rounded-xl border border-mineral-outline-subtle bg-mineral-well/60 p-3">
                <div className="flex justify-between text-xs font-bold">
                  <span className="text-mineral-ink">{p.supplierName}</span>
                  <span className="text-mineral-purchase-ink tabular-nums">{formatINR(p.amount)}</span>
                </div>
                <div className="text-[11px] text-mineral-muted mt-0.5">
                  {p.paymentMethod} • {p.reference} • {formatDateTime(p.timestamp)}
                </div>
              </div>
            ))}
            {payments.length === 0 ? (
              <div className="text-xs text-mineral-muted text-center py-6">No payouts recorded yet.</div>
            ) : null}
          </div>
        </MineralCard>
      </div>

      <Modal open={addOpen} onClose={() => setAddOpen(false)} title="Add Wholesale Distributor">
        <form onSubmit={handleAdd} className="space-y-3">
          <div>
            <label className={labelClass}>Distributor Name *</label>
            <input required value={name} onChange={(e) => setName(e.target.value)} className={inputClass} />
          </div>
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className={labelClass}>Phone</label>
              <input value={phone} onChange={(e) => setPhone(e.target.value)} className={inputClass} />
            </div>
            <div>
              <label className={labelClass}>GSTIN</label>
              <input value={gstin} onChange={(e) => setGstin(e.target.value.toUpperCase())} className={inputClass} />
            </div>
          </div>
          <div>
            <label className={labelClass}>Address</label>
            <input value={address} onChange={(e) => setAddress(e.target.value)} className={inputClass} />
          </div>
          <div className="flex justify-end gap-2 pt-2">
            <button type="button" onClick={() => setAddOpen(false)} className={secondaryBtnClass}>
              Cancel
            </button>
            <button type="submit" disabled={saving} className={primaryBtnClass}>
              {saving ? <Loader2 className="h-4 w-4 animate-spin" /> : null}
              Save Distributor
            </button>
          </div>
        </form>
      </Modal>

      <Modal
        open={Boolean(payTarget)}
        onClose={() => setPayTarget(null)}
        title={`Pay Distributor: ${payTarget?.name || ''}`}
        subtitle={`Current payable: ${formatINR(payTarget?.balance || 0)}`}
      >
        <form onSubmit={handlePayout} className="space-y-3">
          <div>
            <label className={labelClass}>Payout Amount (₹) *</label>
            <input
              type="number"
              step="0.01"
              min="0.01"
              required
              value={payAmount}
              onChange={(e) => setPayAmount(e.target.value)}
              className={inputClass}
            />
          </div>
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className={labelClass}>Method</label>
              <select value={payMethod} onChange={(e) => setPayMethod(e.target.value)} className={inputClass}>
                <option>Bank Transfer</option>
                <option>UPI</option>
                <option>Cheque</option>
                <option>Cash</option>
              </select>
            </div>
            <div>
              <label className={labelClass}>UTR / Reference</label>
              <input value={payRef} onChange={(e) => setPayRef(e.target.value)} placeholder="Optional" className={inputClass} />
            </div>
          </div>
          <div className="flex justify-end gap-2 pt-2">
            <button type="button" onClick={() => setPayTarget(null)} className={secondaryBtnClass}>
              Cancel
            </button>
            <button type="submit" disabled={paying} className={primaryBtnClass}>
              {paying ? <Loader2 className="h-4 w-4 animate-spin" /> : null}
              Confirm Payout
            </button>
          </div>
        </form>
      </Modal>
    </div>
  );
};
