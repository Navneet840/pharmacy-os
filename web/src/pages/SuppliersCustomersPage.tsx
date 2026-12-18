import React, { useMemo, useState } from 'react';
import { Plus, IndianRupee, Search, Loader2, Edit3, FileText, ChevronRight } from 'lucide-react';
import { computeDuesOverview, doesSaleMatchCustomer, getSaleDueAmount } from '../lib/duesEngine';
import { formatDate, formatDateTime, formatINR, friendlyErrorMessage } from '../lib/security';
import {
  addCustomerRecord,
  addSupplierRecord,
  recordCustomerPaymentTx,
  recordSupplierPaymentTx,
  updateCustomerRecord,
  updateSupplierRecord,
} from '../services/pharmacyRepo';
import type {
  Customer,
  CustomerPayment,
  Purchase,
  Sale,
  Supplier,
  SupplierPayment,
} from '../types/models';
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
  sales: Sale[];
  onOpenSaleInvoice: (sale: Sale) => void;
  onCollectUnlinkedSale?: (sale: Sale) => void;
  onLoadOlderUnpaidBills?: (customerId: string) => Promise<number>;
  onNotify: (msg: string, isError?: boolean) => void;
}> = ({ tenantId, customers, payments, sales, onOpenSaleInvoice, onCollectUnlinkedSale, onLoadOlderUnpaidBills, onNotify }) => {
  const [search, setSearch] = useState('');
  const [selectedCustomerId, setSelectedCustomerId] = useState<string | null>(null);
  const [loadingOlderBills, setLoadingOlderBills] = useState(false);

  // Add / Edit Customer Modal
  const [modalOpen, setModalOpen] = useState(false);
  const [editingCustomer, setEditingCustomer] = useState<Customer | null>(null);
  const [name, setName] = useState('');
  const [contactPerson, setContactPerson] = useState('');
  const [phone, setPhone] = useState('');
  const [email, setEmail] = useState('');
  const [gstin, setGstin] = useState('');
  const [dlNo, setDlNo] = useState('');
  const [placeOfSupply, setPlaceOfSupply] = useState('');
  const [address, setAddress] = useState('');
  const [saving, setSaving] = useState(false);

  // Payment Modal
  const [payTarget, setPayTarget] = useState<Customer | null>(null);
  const [payTargetSaleId, setPayTargetSaleId] = useState<string | null>(null);
  const [payTargetSaleInv, setPayTargetSaleInv] = useState<string | null>(null);
  const [payTargetSaleDue, setPayTargetSaleDue] = useState<number | null>(null);
  const [payAmount, setPayAmount] = useState('');
  const [payMethod, setPayMethod] = useState('Cash');
  const [payRef, setPayRef] = useState('');
  const [paying, setPaying] = useState(false);

  const [filterMode, setFilterMode] = useState<'PENDING' | 'ALL'>('ALL');

  const duesOverview = useMemo(() => computeDuesOverview(customers, sales), [customers, sales]);
  const knownCustomerIds = useMemo(() => new Set(customers.map((c) => c.id)), [customers]);
  const unlinkedDueSales = duesOverview.unlinkedDueBills;
  const pendingCustomersCount = duesOverview.pendingAccounts.length;

  const filtered = customers
    .filter((c) => {
      const effDue = duesOverview.accountByCustomerId.get(c.id)?.effectiveDue ?? Math.max(0, c.balance);
      if (filterMode === 'PENDING' && effDue < 0.01) return false;
      const q = search.trim().toLowerCase();
      if (!q) return true;
      return (
        c.name.toLowerCase().includes(q) ||
        c.phone.toLowerCase().includes(q) ||
        c.drugLicenseNumber.toLowerCase().includes(q) ||
        c.gstin.toLowerCase().includes(q)
      );
    })
    .sort((a, b) => {
      const aDue = duesOverview.accountByCustomerId.get(a.id)?.effectiveDue ?? Math.max(0, a.balance);
      const bDue = duesOverview.accountByCustomerId.get(b.id)?.effectiveDue ?? Math.max(0, b.balance);
      return bDue - aDue;
    });

  const selectedCustomer = useMemo(
    () => customers.find((c) => c.id === selectedCustomerId) || null,
    [customers, selectedCustomerId],
  );

  const selectedSummary = useMemo(
    () => (selectedCustomer ? duesOverview.accountByCustomerId.get(selectedCustomer.id) || null : null),
    [duesOverview, selectedCustomer],
  );

  const customerBills = useMemo(() => {
    if (!selectedCustomer) return [];
    return sales.filter((s) => doesSaleMatchCustomer(s, selectedCustomer, knownCustomerIds));
  }, [knownCustomerIds, sales, selectedCustomer]);

  const totalReceivable = duesOverview.totalPendingDues;

  const openAddModal = () => {
    setEditingCustomer(null);
    setName('');
    setContactPerson('');
    setPhone('');
    setEmail('');
    setGstin('');
    setDlNo('');
    setPlaceOfSupply('');
    setAddress('');
    setModalOpen(true);
  };

  const openEditModal = (c: Customer) => {
    setEditingCustomer(c);
    setName(c.name);
    setContactPerson(c.contactPerson || '');
    setPhone(c.phone || '');
    setEmail(c.email || '');
    setGstin(c.gstin || '');
    setDlNo(c.drugLicenseNumber || '');
    setPlaceOfSupply(c.placeOfSupply || '');
    setAddress(c.address || '');
    setModalOpen(true);
  };

  const handleSaveCustomer = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!name.trim() || saving) return;
    setSaving(true);
    try {
      const payload = {
        tenantId,
        name,
        contactPerson,
        phone,
        email,
        address,
        gstin,
        drugLicenseNumber: dlNo,
        placeOfSupply,
      };
      if (editingCustomer) {
        await updateCustomerRecord({ ...payload, customerId: editingCustomer.id });
        onNotify(`Updated ${name}`);
      } else {
        await addCustomerRecord(payload);
        onNotify('Customer added to Khata.');
      }
      setModalOpen(false);
    } catch (err) {
      onNotify(friendlyErrorMessage(err, 'Failed to save customer.'), true);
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
        customerPhone: payTarget.phone || undefined,
        saleId: payTargetSaleId || undefined,
        amount: Number(payAmount) || 0,
        paymentMethod: payMethod,
        reference: payRef,
      });
      onNotify(`Collected payment from ${payTarget.name}`);
      setPayTarget(null);
      setPayTargetSaleId(null);
      setPayTargetSaleInv(null);
      setPayTargetSaleDue(null);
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
        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            onClick={() => setFilterMode('ALL')}
            className={filterMode === 'ALL' ? primaryBtnClass : secondaryBtnClass}
          >
            All ({customers.length})
          </button>
          <button
            type="button"
            onClick={() => setFilterMode('PENDING')}
            className={filterMode === 'PENDING' ? primaryBtnClass : secondaryBtnClass}
          >
            Pending Dues ({pendingCustomersCount})
          </button>
        </div>
        <div className="relative flex-1 min-w-[220px]">
          <Search className="absolute left-3.5 top-3 h-4 w-4 text-mineral-muted" />
          <input
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder="Search customer by name, phone, GSTIN, or DL No..."
            className="w-full rounded-xl border border-mineral-outline bg-mineral-well/60 pl-10 pr-4 py-2 text-sm focus:border-mineral-primary focus:bg-white focus:outline-none"
          />
        </div>
        <button type="button" onClick={openAddModal} className={primaryBtnClass}>
          <Plus className="h-4 w-4" /> Add Customer
        </button>
      </MineralCard>

      {unlinkedDueSales.length > 0 ? (
        <MineralCard className="p-4 border-amber-500/40 bg-amber-50/60 space-y-2.5">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div>
              <h3 className="text-sm font-extrabold text-amber-900">
                Unlinked Credit Bills ({unlinkedDueSales.length})
              </h3>
              <p className="text-[11px] text-amber-800">
                Walk-in or unlinked customer dues ready for direct settlement (auto-creates Khata on first receipt).
              </p>
            </div>
          </div>
          <div className="grid sm:grid-cols-2 lg:grid-cols-3 gap-2">
            {unlinkedDueSales.map((s) => {
              const due = Math.max(0, s.totalAmount - s.amountPaid);
              return (
                <div
                  key={s.id}
                  onClick={() => onOpenSaleInvoice(s)}
                  className="flex items-center justify-between gap-2 rounded-xl border border-amber-500/30 bg-white p-3 cursor-pointer hover:border-amber-600"
                >
                  <div className="min-w-0">
                    <div className="font-mono text-xs font-extrabold text-mineral-primary truncate">{s.invoiceNumber}</div>
                    <div className="text-xs font-bold text-mineral-ink truncate">{s.customerName}</div>
                    <div className="text-[11px] font-extrabold text-amber-700">Due {formatINR(due)}</div>
                  </div>
                  <div className="flex shrink-0 items-center gap-1" onClick={(e) => e.stopPropagation()}>
                    {onCollectUnlinkedSale ? (
                      <button
                        type="button"
                        onClick={() => onCollectUnlinkedSale(s)}
                        className="inline-flex items-center gap-1 rounded-xl bg-amber-600 px-2.5 py-1.5 text-[11px] font-extrabold text-white hover:bg-amber-700"
                      >
                        <IndianRupee className="h-3 w-3" /> Collect
                      </button>
                    ) : null}
                  </div>
                </div>
              );
            })}
          </div>
        </MineralCard>
      ) : null}

      <div className="grid lg:grid-cols-12 gap-5 items-start">
        <MineralCard className="lg:col-span-7 overflow-hidden">
          <div className="overflow-x-auto">
            {filtered.length === 0 ? (
              <div className="p-8 text-center text-sm text-mineral-muted">No customers found.</div>
            ) : (
              <table className="w-full text-xs">
                <thead>
                  <tr className={tableHeadRowClass}>
                    <th className="px-4 py-2.5">Customer, DL No. &amp; Contact</th>
                    <th className="px-3 py-2.5 text-right">Khata Balance</th>
                    <th className="px-4 py-2.5 text-right">Actions</th>
                  </tr>
                </thead>
                <tbody>
                  {filtered.map((c) => {
                    const isSelected = selectedCustomer?.id === c.id;
                    const summary = duesOverview.accountByCustomerId.get(c.id);
                    const effDue = summary?.effectiveDue ?? Math.max(0, c.balance);
                    const billCount = sales.filter((s) => doesSaleMatchCustomer(s, c, knownCustomerIds)).length;
                    return (
                      <tr
                        key={c.id}
                        onClick={() => setSelectedCustomerId(isSelected ? null : c.id)}
                        className={`${tableBodyRowClass} cursor-pointer ${isSelected ? 'bg-mineral-primary-container/25' : ''}`}
                      >
                        <td className="px-4 py-3">
                          <div className="flex items-center gap-1.5">
                            <span className="text-sm font-extrabold text-mineral-ink">{c.name}</span>
                            {billCount > 0 ? (
                              <span className="rounded-md bg-mineral-well px-1.5 py-0.5 text-[10px] font-bold text-mineral-primary">
                                {billCount} bills
                              </span>
                            ) : null}
                          </div>
                          <div className="text-[11px] text-mineral-muted">
                            {c.phone || 'No phone'}
                            {c.drugLicenseNumber ? ` • DL: ${c.drugLicenseNumber}` : ''}
                            {c.gstin ? ` • GSTIN: ${c.gstin}` : ''}
                          </div>
                        </td>
                        <td className="px-3 py-3 text-right">
                          <StatusBadge
                            label={effDue >= 0.01 ? `Due ${formatINR(effDue)}` : 'Clear'}
                            tone={effDue >= 0.01 ? 'warning' : 'success'}
                          />
                        </td>
                        <td className="px-4 py-3 text-right">
                          <div className="inline-flex items-center gap-1.5" onClick={(e) => e.stopPropagation()}>
                            <button
                              type="button"
                              onClick={() => setSelectedCustomerId(c.id)}
                              className={`${secondaryBtnClass} px-2.5 py-1.5 text-[11px]`}
                              title="View Bills"
                            >
                              Bills <ChevronRight className="h-3 w-3" />
                            </button>
                            <button
                              type="button"
                              onClick={() => openEditModal(c)}
                              className={`${secondaryBtnClass} px-2.5 py-1.5 text-[11px]`}
                              title="Edit Customer"
                            >
                              <Edit3 className="h-3 w-3" />
                            </button>
                            <button
                              type="button"
                              onClick={() => {
                                setPayTarget(c);
                                setPayTargetSaleId(null);
                                setPayTargetSaleInv(null);
                                setPayTargetSaleDue(null);
                                setPayAmount(effDue >= 0.01 ? String(effDue) : '');
                                setPayRef('');
                              }}
                              className={`${secondaryBtnClass} px-2.5 py-1.5 text-[11px]`}
                            >
                              <IndianRupee className="h-3 w-3 text-mineral-primary" /> Collect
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

        <div className="lg:col-span-5 space-y-4">
          {selectedCustomer ? (
            <MineralCard className="p-5 space-y-3 border-mineral-primary/40">
              <div className="flex items-start justify-between gap-2 border-b border-mineral-outline-subtle pb-3">
                <div>
                  <h3 className="text-sm font-extrabold text-mineral-ink">
                    {selectedCustomer.name} — Invoices ({customerBills.length})
                  </h3>
                  <div className="text-[11px] text-mineral-muted mt-0.5">
                    {selectedCustomer.contactPerson ? `C.Person: ${selectedCustomer.contactPerson} • ` : ''}
                    {selectedCustomer.drugLicenseNumber ? `DL: ${selectedCustomer.drugLicenseNumber}` : 'No DL No. added'}
                  </div>
                </div>
                <div className="flex items-center gap-1.5 shrink-0">
                  {selectedSummary && selectedSummary.effectiveDue >= 0.01 ? (
                    <button
                      type="button"
                      onClick={() => {
                        setPayTarget(selectedCustomer);
                        setPayTargetSaleId(null);
                        setPayTargetSaleInv(null);
                        setPayTargetSaleDue(null);
                        setPayAmount(String(selectedSummary.effectiveDue));
                        setPayRef('');
                      }}
                      className="inline-flex items-center gap-1 rounded-xl bg-amber-600 px-2.5 py-1.5 text-[11px] font-extrabold text-white hover:bg-amber-700"
                    >
                      <IndianRupee className="h-3 w-3" /> Collect {formatINR(selectedSummary.effectiveDue, false)}
                    </button>
                  ) : null}
                  {onLoadOlderUnpaidBills && selectedSummary && selectedSummary.effectiveDue >= 0.01 ? (
                    <button
                      type="button"
                      disabled={loadingOlderBills}
                      onClick={async () => {
                        setLoadingOlderBills(true);
                        try {
                          const cnt = await onLoadOlderUnpaidBills(selectedCustomer.id);
                          onNotify(cnt > 0 ? `Synced ${cnt} unpaid invoice(s) for ${selectedCustomer.name}.` : 'All unpaid invoices are already synced.');
                        } finally {
                          setLoadingOlderBills(false);
                        }
                      }}
                      className={`${secondaryBtnClass} px-2.5 py-1 text-[11px]`}
                    >
                      {loadingOlderBills ? 'Syncing…' : 'Load Older Unpaid'}
                    </button>
                  ) : null}
                  <button type="button" onClick={() => openEditModal(selectedCustomer)} className={`${secondaryBtnClass} px-2.5 py-1 text-[11px]`}>
                    <Edit3 className="h-3 w-3" /> Edit
                  </button>
                </div>
              </div>

              {customerBills.length === 0 ? (
                <div className="rounded-xl bg-mineral-well p-4 text-center text-xs text-mineral-muted">
                  No sales invoices recorded yet for {selectedCustomer.name}.
                </div>
              ) : (
                <div className="space-y-2 max-h-[300px] overflow-y-auto pr-1">
                  {customerBills.map((sale) => {
                    const saleDue = getSaleDueAmount(sale);
                    return (
                    <div
                      key={sale.id}
                      onClick={() => onOpenSaleInvoice(sale)}
                      className="flex items-center justify-between gap-2 rounded-xl border border-mineral-outline-subtle bg-mineral-well/65 p-3 cursor-pointer hover:border-mineral-primary"
                    >
                      <div>
                        <div className="font-mono text-xs font-extrabold text-mineral-primary">{sale.invoiceNumber}</div>
                        <div className="text-[11px] text-mineral-muted">
                          {formatDate(sale.timestamp)} • {sale.items.length} items • {sale.paymentMethod}
                        </div>
                      </div>
                      <div className="flex items-center gap-1.5">
                        <div className="text-right tabular-nums mr-1">
                          <div className="text-xs font-extrabold text-mineral-ink">{formatINR(sale.totalAmount)}</div>
                          {saleDue >= 0.01 ? (
                            <div className="text-[10px] font-bold text-mineral-warning">
                              Due {formatINR(saleDue)}
                            </div>
                          ) : sale.status === 'RETURNED' ? (
                            <div className="text-[10px] font-bold text-mineral-muted">Returned</div>
                          ) : null}
                        </div>
                        {saleDue >= 0.01 ? (
                          <button
                            type="button"
                            onClick={(e) => {
                              e.stopPropagation();
                              setPayTarget(selectedCustomer);
                              setPayTargetSaleId(sale.id);
                              setPayTargetSaleInv(sale.invoiceNumber);
                              setPayTargetSaleDue(saleDue);
                              setPayAmount(String(saleDue));
                              setPayRef(sale.invoiceNumber);
                            }}
                            className="inline-flex items-center gap-1 rounded-xl border border-amber-500/40 bg-amber-50 px-2.5 py-1 text-[11px] font-extrabold text-amber-800 hover:bg-amber-100"
                          >
                            <IndianRupee className="h-3 w-3" /> Collect
                          </button>
                        ) : null}
                        <button
                          type="button"
                          onClick={(e) => {
                            e.stopPropagation();
                            onOpenSaleInvoice(sale);
                          }}
                          className={`${secondaryBtnClass} px-2.5 py-1 text-[11px]`}
                        >
                          <FileText className="h-3.5 w-3.5 text-mineral-primary" /> Invoice
                        </button>
                      </div>
                    </div>
                  );
                  })}
                </div>
              )}
            </MineralCard>
          ) : null}

          <MineralCard className="p-5 space-y-3">
            <h3 className="text-sm font-extrabold text-mineral-ink">Recent Customer Collections</h3>
            <div className="space-y-2 max-h-[360px] overflow-y-auto pr-1">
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
      </div>

      <Modal
        open={modalOpen}
        onClose={() => setModalOpen(false)}
        title={editingCustomer ? `Edit Customer: ${editingCustomer.name}` : 'Add Customer to Khata'}
        maxWidth="max-w-xl"
      >
        <form onSubmit={handleSaveCustomer} className="space-y-3">
          <div className="grid sm:grid-cols-2 gap-3">
            <div>
              <label className={labelClass}>Customer / Shop Name *</label>
              <input required value={name} onChange={(e) => setName(e.target.value)} className={inputClass} />
            </div>
            <div>
              <label className={labelClass}>Contact Person (C.Person)</label>
              <input value={contactPerson} onChange={(e) => setContactPerson(e.target.value)} className={inputClass} />
            </div>
            <div>
              <label className={labelClass}>Phone</label>
              <input value={phone} onChange={(e) => setPhone(e.target.value)} className={inputClass} />
            </div>
            <div>
              <label className={labelClass}>Email</label>
              <input value={email} onChange={(e) => setEmail(e.target.value)} className={inputClass} />
            </div>
            <div>
              <label className={labelClass}>GSTIN (Optional)</label>
              <input
                value={gstin}
                onChange={(e) => setGstin(e.target.value.toUpperCase())}
                placeholder="27ABCDE1234F1Z2"
                className={inputClass}
              />
            </div>
            <div>
              <label className={labelClass}>Drug Licence No. (DL No.)</label>
              <input
                value={dlNo}
                onChange={(e) => setDlNo(e.target.value.toUpperCase())}
                placeholder="e.g. MH-MZ2-123456"
                className={inputClass}
              />
            </div>
            <div>
              <label className={labelClass}>Place of Supply</label>
              <input
                value={placeOfSupply}
                onChange={(e) => setPlaceOfSupply(e.target.value)}
                placeholder="Maharashtra (27)"
                className={inputClass}
              />
            </div>
            <div>
              <label className={labelClass}>Address</label>
              <input value={address} onChange={(e) => setAddress(e.target.value)} className={inputClass} />
            </div>
          </div>
          <div className="flex justify-end gap-2 pt-2">
            <button type="button" onClick={() => setModalOpen(false)} className={secondaryBtnClass}>
              Cancel
            </button>
            <button type="submit" disabled={saving} className={primaryBtnClass}>
              {saving ? <Loader2 className="h-4 w-4 animate-spin" /> : null}
              {editingCustomer ? 'Save Changes' : 'Save Customer'}
            </button>
          </div>
        </form>
      </Modal>

      <Modal
        open={Boolean(payTarget)}
        onClose={() => {
          setPayTarget(null);
          setPayTargetSaleId(null);
          setPayTargetSaleInv(null);
          setPayTargetSaleDue(null);
        }}
        title={payTargetSaleInv ? `Collect Bill ${payTargetSaleInv}: ${payTarget?.name || ''}` : `Collect Payment: ${payTarget?.name || ''}`}
        subtitle={(() => {
          const effTotal = payTarget ? (duesOverview.accountByCustomerId.get(payTarget.id)?.effectiveDue ?? Math.max(0, payTarget.balance)) : 0;
          return payTargetSaleDue != null
            ? `Bill due: ${formatINR(payTargetSaleDue)} • Total Khata: ${formatINR(effTotal)}`
            : `Current pending balance: ${formatINR(effTotal)}`;
        })()}
      >
        <form onSubmit={handlePayment} className="space-y-3">
          <div>
            <div className="flex items-center justify-between mb-1">
              <label className={`${labelClass} mb-0`}>Amount Collected (₹) *</label>
              <div className="flex gap-1">
                {payTargetSaleDue != null && payTargetSaleDue > 0 ? (
                  <button
                    type="button"
                    onClick={() => setPayAmount(String(payTargetSaleDue))}
                    className="rounded-md border border-mineral-outline bg-mineral-well px-2 py-0.5 text-[10px] font-bold text-mineral-ink hover:border-mineral-primary"
                  >
                    Bill Due
                  </button>
                ) : null}
                {(() => {
                  const effTotal = payTarget ? (duesOverview.accountByCustomerId.get(payTarget.id)?.effectiveDue ?? Math.max(0, payTarget.balance)) : 0;
                  if (effTotal < 0.01) return null;
                  return (
                    <button
                      type="button"
                      onClick={() => {
                        setPayTargetSaleId(null);
                        setPayAmount(String(effTotal));
                      }}
                      className="rounded-md border border-mineral-outline bg-mineral-well px-2 py-0.5 text-[10px] font-bold text-mineral-ink hover:border-mineral-primary"
                    >
                      All Dues
                    </button>
                  );
                })()}
              </div>
            </div>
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
  purchases: Purchase[];
  onOpenPurchaseInvoice: (purchase: Purchase) => void;
  onPayUnlinkedPurchase?: (purchase: Purchase) => void;
  onLoadOlderUnpaidBills?: (supplierId: string) => Promise<number>;
  onNotify: (msg: string, isError?: boolean) => void;
}> = ({ tenantId, suppliers, payments, purchases, onOpenPurchaseInvoice, onPayUnlinkedPurchase, onLoadOlderUnpaidBills, onNotify }) => {
  const [search, setSearch] = useState('');
  const [selectedSupplierId, setSelectedSupplierId] = useState<string | null>(null);
  const [loadingOlderBills, setLoadingOlderBills] = useState(false);

  // Add / Edit Supplier Modal
  const [modalOpen, setModalOpen] = useState(false);
  const [editingSupplier, setEditingSupplier] = useState<Supplier | null>(null);
  const [name, setName] = useState('');
  const [contactPerson, setContactPerson] = useState('');
  const [phone, setPhone] = useState('');
  const [email, setEmail] = useState('');
  const [gstin, setGstin] = useState('');
  const [dlNo, setDlNo] = useState('');
  const [placeOfSupply, setPlaceOfSupply] = useState('');
  const [address, setAddress] = useState('');
  const [saving, setSaving] = useState(false);

  const [payTarget, setPayTarget] = useState<Supplier | null>(null);
  const [payTargetPurchaseId, setPayTargetPurchaseId] = useState<string | null>(null);
  const [payTargetPurchaseInv, setPayTargetPurchaseInv] = useState<string | null>(null);
  const [payTargetPurchaseDue, setPayTargetPurchaseDue] = useState<number | null>(null);
  const [payAmount, setPayAmount] = useState('');
  const [payMethod, setPayMethod] = useState('Bank Transfer');
  const [payRef, setPayRef] = useState('');
  const [paying, setPaying] = useState(false);

  const [filterMode, setFilterMode] = useState<'PENDING' | 'ALL'>('ALL');
  const knownSupplierIds = useMemo(() => new Set(suppliers.map((s) => s.id)), [suppliers]);

  const unlinkedDuePurchases = useMemo(
    () =>
      purchases.filter((p) => {
        if (p.outstanding <= 0.01) return false;
        return !p.supplierId || !knownSupplierIds.has(p.supplierId);
      }),
    [knownSupplierIds, purchases],
  );

  const pendingSuppliersCount = useMemo(
    () => suppliers.filter((s) => s.balance >= 0.01).length,
    [suppliers],
  );

  const filtered = suppliers
    .filter((s) => {
      if (filterMode === 'PENDING' && s.balance < 0.01) return false;
      const q = search.trim().toLowerCase();
      if (!q) return true;
      return (
        s.name.toLowerCase().includes(q) ||
        s.gstin.toLowerCase().includes(q) ||
        s.drugLicenseNumber.toLowerCase().includes(q) ||
        s.phone.toLowerCase().includes(q)
      );
    })
    .sort((a, b) => b.balance - a.balance);

  const selectedSupplier = useMemo(
    () => suppliers.find((s) => s.id === selectedSupplierId) || null,
    [suppliers, selectedSupplierId],
  );

  const supplierBills = useMemo(() => {
    if (!selectedSupplier) return [];
    return purchases.filter(
      (p) =>
        p.supplierId === selectedSupplier.id ||
        (!p.supplierId && p.supplierName.trim().toLowerCase() === selectedSupplier.name.trim().toLowerCase()),
    );
  }, [purchases, selectedSupplier]);

  const totalPayable =
    suppliers.reduce((s, sp) => s + sp.balance, 0) +
    unlinkedDuePurchases.reduce((s, p) => s + p.outstanding, 0);

  const openAddModal = () => {
    setEditingSupplier(null);
    setName('');
    setContactPerson('');
    setPhone('');
    setEmail('');
    setGstin('');
    setDlNo('');
    setPlaceOfSupply('');
    setAddress('');
    setModalOpen(true);
  };

  const openEditModal = (s: Supplier) => {
    setEditingSupplier(s);
    setName(s.name);
    setContactPerson(s.contactPerson || '');
    setPhone(s.phone || '');
    setEmail(s.email || '');
    setGstin(s.gstin || '');
    setDlNo(s.drugLicenseNumber || '');
    setPlaceOfSupply(s.placeOfSupply || '');
    setAddress(s.address || '');
    setModalOpen(true);
  };

  const handleSaveSupplier = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!name.trim() || saving) return;
    setSaving(true);
    try {
      const payload = {
        tenantId,
        name,
        contactPerson,
        phone,
        email,
        address,
        gstin,
        drugLicenseNumber: dlNo,
        placeOfSupply,
      };
      if (editingSupplier) {
        await updateSupplierRecord({ ...payload, supplierId: editingSupplier.id });
        onNotify(`Updated distributor ${name}`);
      } else {
        await addSupplierRecord(payload);
        onNotify('Distributor added.');
      }
      setModalOpen(false);
    } catch (err) {
      onNotify(friendlyErrorMessage(err, 'Failed to save distributor.'), true);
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
        purchaseId: payTargetPurchaseId || undefined,
        amount: Number(payAmount) || 0,
        paymentMethod: payMethod,
        reference: payRef,
      });
      onNotify(`Recorded payout to ${payTarget.name}`);
      setPayTarget(null);
      setPayTargetPurchaseId(null);
      setPayTargetPurchaseInv(null);
      setPayTargetPurchaseDue(null);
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
        <MetricWell label="Outstanding Payable (Udhar)" value={formatINR(totalPayable)} tone="warning" />
        <MetricWell label="Payouts Recorded" value={payments.length} tone="success" />
      </div>

      <MineralCard className="p-4 flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            onClick={() => setFilterMode('ALL')}
            className={filterMode === 'ALL' ? primaryBtnClass : secondaryBtnClass}
          >
            All ({suppliers.length})
          </button>
          <button
            type="button"
            onClick={() => setFilterMode('PENDING')}
            className={filterMode === 'PENDING' ? primaryBtnClass : secondaryBtnClass}
          >
            Pending Udhar ({pendingSuppliersCount})
          </button>
        </div>
        <div className="relative flex-1 min-w-[220px]">
          <Search className="absolute left-3.5 top-3 h-4 w-4 text-mineral-muted" />
          <input
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder="Search distributor by name, GSTIN, or DL No..."
            className="w-full rounded-xl border border-mineral-outline bg-mineral-well/60 pl-10 pr-4 py-2 text-sm focus:border-mineral-primary focus:bg-white focus:outline-none"
          />
        </div>
        <button type="button" onClick={openAddModal} className={primaryBtnClass}>
          <Plus className="h-4 w-4" /> Add Distributor
        </button>
      </MineralCard>

      {unlinkedDuePurchases.length > 0 ? (
        <MineralCard className="p-4 border-amber-500/40 bg-amber-50/60 space-y-2.5">
          <div>
            <h3 className="text-sm font-extrabold text-amber-900">
              Unlinked Udhar Bills ({unlinkedDuePurchases.length})
            </h3>
            <p className="text-[11px] text-amber-800">
              General Supplier or legacy distributor Udhar bills awaiting repayment.
            </p>
          </div>
          <div className="grid sm:grid-cols-2 lg:grid-cols-3 gap-2">
            {unlinkedDuePurchases.map((pur) => (
              <div
                key={pur.id}
                onClick={() => onOpenPurchaseInvoice(pur)}
                className="flex items-center justify-between gap-2 rounded-xl border border-amber-500/30 bg-white p-3 cursor-pointer hover:border-amber-600"
              >
                <div className="min-w-0">
                  <div className="font-mono text-xs font-extrabold text-mineral-primary truncate">{pur.invoiceNumber}</div>
                  <div className="text-xs font-bold text-mineral-ink truncate">{pur.supplierName}</div>
                  <div className="text-[11px] font-extrabold text-amber-700">Due {formatINR(pur.outstanding)}</div>
                </div>
                <div className="flex shrink-0 items-center gap-1" onClick={(e) => e.stopPropagation()}>
                  {onPayUnlinkedPurchase ? (
                    <button
                      type="button"
                      onClick={() => onPayUnlinkedPurchase(pur)}
                      className="inline-flex items-center gap-1 rounded-xl bg-amber-600 px-2.5 py-1.5 text-[11px] font-extrabold text-white hover:bg-amber-700"
                    >
                      <IndianRupee className="h-3 w-3" /> Pay
                    </button>
                  ) : null}
                </div>
              </div>
            ))}
          </div>
        </MineralCard>
      ) : null}

      <div className="grid lg:grid-cols-12 gap-5 items-start">
        <MineralCard className="lg:col-span-7 overflow-hidden">
          <div className="overflow-x-auto">
            {filtered.length === 0 ? (
              <div className="p-8 text-center text-sm text-mineral-muted">No suppliers found.</div>
            ) : (
              <table className="w-full text-xs">
                <thead>
                  <tr className={tableHeadRowClass}>
                    <th className="px-4 py-2.5">Distributor, GSTIN &amp; DL No.</th>
                    <th className="px-3 py-2.5 text-right">Udhar Payable</th>
                    <th className="px-4 py-2.5 text-right">Actions</th>
                  </tr>
                </thead>
                <tbody>
                  {filtered.map((s) => {
                    const isSelected = selectedSupplier?.id === s.id;
                    const billCount = purchases.filter(
                      (p) => p.supplierId === s.id || (!p.supplierId && p.supplierName === s.name),
                    ).length;
                    return (
                      <tr
                        key={s.id}
                        onClick={() => setSelectedSupplierId(isSelected ? null : s.id)}
                        className={`${tableBodyRowClass} cursor-pointer ${isSelected ? 'bg-mineral-primary-container/25' : ''}`}
                      >
                        <td className="px-4 py-3">
                          <div className="flex items-center gap-1.5">
                            <span className="text-sm font-extrabold text-mineral-ink">{s.name}</span>
                            {billCount > 0 ? (
                              <span className="rounded-md bg-mineral-well px-1.5 py-0.5 text-[10px] font-bold text-mineral-primary">
                                {billCount} bills
                              </span>
                            ) : null}
                          </div>
                          <div className="text-[11px] text-mineral-muted">
                            {s.phone || 'No phone'}
                            {s.drugLicenseNumber ? ` • DL: ${s.drugLicenseNumber}` : ''}
                            {s.gstin ? ` • GSTIN: ${s.gstin}` : ''}
                          </div>
                        </td>
                        <td className="px-3 py-3 text-right">
                          <StatusBadge
                            label={s.balance > 0 ? `Payable ${formatINR(s.balance)}` : 'Settled'}
                            tone={s.balance > 0 ? 'warning' : 'success'}
                          />
                        </td>
                        <td className="px-4 py-3 text-right">
                          <div className="inline-flex items-center gap-1.5" onClick={(e) => e.stopPropagation()}>
                            <button
                              type="button"
                              onClick={() => setSelectedSupplierId(s.id)}
                              className={`${secondaryBtnClass} px-2.5 py-1.5 text-[11px]`}
                            >
                              Bills <ChevronRight className="h-3 w-3" />
                            </button>
                            <button
                              type="button"
                              onClick={() => openEditModal(s)}
                              className={`${secondaryBtnClass} px-2.5 py-1.5 text-[11px]`}
                              title="Edit Distributor"
                            >
                              <Edit3 className="h-3 w-3" />
                            </button>
                            <button
                              type="button"
                              onClick={() => {
                                setPayTarget(s);
                                setPayTargetPurchaseId(null);
                                setPayTargetPurchaseInv(null);
                                setPayTargetPurchaseDue(null);
                                setPayAmount(s.balance > 0 ? String(s.balance) : '');
                                setPayRef('');
                              }}
                              className={`${secondaryBtnClass} px-2.5 py-1.5 text-[11px]`}
                            >
                              <IndianRupee className="h-3 w-3 text-mineral-primary" /> Pay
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

        <div className="lg:col-span-5 space-y-4">
          {selectedSupplier ? (
            <MineralCard className="p-5 space-y-3 border-mineral-primary/40">
              <div className="flex items-start justify-between gap-2 border-b border-mineral-outline-subtle pb-3">
                <div>
                  <h3 className="text-sm font-extrabold text-mineral-ink">
                    {selectedSupplier.name} — Purchase Bills ({supplierBills.length})
                  </h3>
                  <div className="text-[11px] text-mineral-muted mt-0.5">
                    {selectedSupplier.contactPerson ? `C.Person: ${selectedSupplier.contactPerson} • ` : ''}
                    {selectedSupplier.drugLicenseNumber ? `DL: ${selectedSupplier.drugLicenseNumber}` : 'No DL No. added'}
                  </div>
                </div>
                <div className="flex items-center gap-1.5 shrink-0">
                  {onLoadOlderUnpaidBills && selectedSupplier.balance >= 0.01 ? (
                    <button
                      type="button"
                      disabled={loadingOlderBills}
                      onClick={async () => {
                        setLoadingOlderBills(true);
                        try {
                          const cnt = await onLoadOlderUnpaidBills(selectedSupplier.id);
                          onNotify(cnt > 0 ? `Synced ${cnt} unpaid purchase bill(s) for ${selectedSupplier.name}.` : 'All unpaid bills are already synced.');
                        } finally {
                          setLoadingOlderBills(false);
                        }
                      }}
                      className={`${secondaryBtnClass} px-2.5 py-1 text-[11px]`}
                    >
                      {loadingOlderBills ? 'Syncing…' : 'Load Older Unpaid'}
                    </button>
                  ) : null}
                  <button type="button" onClick={() => openEditModal(selectedSupplier)} className={`${secondaryBtnClass} px-2.5 py-1 text-[11px]`}>
                    <Edit3 className="h-3 w-3" /> Edit
                  </button>
                </div>
              </div>

              {supplierBills.length === 0 ? (
                <div className="rounded-xl bg-mineral-well p-4 text-center text-xs text-mineral-muted">
                  No purchase bills logged yet from {selectedSupplier.name}.
                </div>
              ) : (
                <div className="space-y-2 max-h-[300px] overflow-y-auto pr-1">
                  {supplierBills.map((pur) => (
                    <div
                      key={pur.id}
                      onClick={() => onOpenPurchaseInvoice(pur)}
                      className="flex items-center justify-between gap-2 rounded-xl border border-mineral-outline-subtle bg-mineral-well/65 p-3 cursor-pointer hover:border-mineral-primary"
                    >
                      <div>
                        <div className="flex items-center gap-1.5">
                          <span className="font-mono text-xs font-extrabold text-mineral-primary">{pur.invoiceNumber}</span>
                          <StatusBadge
                            label={pur.paymentStatus === 'UNPAID' ? 'UDHAR' : pur.paymentStatus}
                            tone={pur.paymentStatus === 'PAID' ? 'success' : pur.paymentStatus === 'PARTIAL' ? 'warning' : 'error'}
                          />
                        </div>
                        <div className="text-[11px] text-mineral-muted mt-0.5">
                          {formatDate(pur.purchaseDate)} • {pur.items.length} items
                        </div>
                      </div>
                      <div className="flex items-center gap-1.5">
                        <div className="text-right tabular-nums mr-1">
                          <div className="text-xs font-extrabold text-mineral-ink">{formatINR(pur.totalAmount)}</div>
                          {pur.outstanding > 0 ? (
                            <div className="text-[10px] font-bold text-mineral-warning">
                              Due {formatINR(pur.outstanding)}
                            </div>
                          ) : null}
                        </div>
                        {pur.outstanding > 0.01 ? (
                          <button
                            type="button"
                            onClick={(e) => {
                              e.stopPropagation();
                              setPayTarget(selectedSupplier);
                              setPayTargetPurchaseId(pur.id);
                              setPayTargetPurchaseInv(pur.invoiceNumber);
                              setPayTargetPurchaseDue(pur.outstanding);
                              setPayAmount(String(pur.outstanding));
                              setPayRef(pur.invoiceNumber);
                            }}
                            className="inline-flex items-center gap-1 rounded-xl border border-amber-500/40 bg-amber-50 px-2.5 py-1 text-[11px] font-extrabold text-amber-800 hover:bg-amber-100"
                          >
                            <IndianRupee className="h-3 w-3" /> Pay
                          </button>
                        ) : null}
                        <button
                          type="button"
                          onClick={(e) => {
                            e.stopPropagation();
                            onOpenPurchaseInvoice(pur);
                          }}
                          className={`${secondaryBtnClass} px-2.5 py-1 text-[11px]`}
                        >
                          <FileText className="h-3.5 w-3.5 text-mineral-primary" /> Invoice
                        </button>
                      </div>
                    </div>
                  ))}
                </div>
              )}
            </MineralCard>
          ) : null}

          <MineralCard className="p-5 space-y-3">
            <h3 className="text-sm font-extrabold text-mineral-ink">Recent Distributor Payouts</h3>
            <div className="space-y-2 max-h-[360px] overflow-y-auto pr-1">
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
      </div>

      <Modal
        open={modalOpen}
        onClose={() => setModalOpen(false)}
        title={editingSupplier ? `Edit Distributor: ${editingSupplier.name}` : 'Add Wholesale Distributor'}
        maxWidth="max-w-xl"
      >
        <form onSubmit={handleSaveSupplier} className="space-y-3">
          <div className="grid sm:grid-cols-2 gap-3">
            <div>
              <label className={labelClass}>Distributor Name *</label>
              <input required value={name} onChange={(e) => setName(e.target.value)} className={inputClass} />
            </div>
            <div>
              <label className={labelClass}>Contact Person (C.Person)</label>
              <input value={contactPerson} onChange={(e) => setContactPerson(e.target.value)} className={inputClass} />
            </div>
            <div>
              <label className={labelClass}>Phone</label>
              <input value={phone} onChange={(e) => setPhone(e.target.value)} className={inputClass} />
            </div>
            <div>
              <label className={labelClass}>Email</label>
              <input value={email} onChange={(e) => setEmail(e.target.value)} className={inputClass} />
            </div>
            <div>
              <label className={labelClass}>GSTIN</label>
              <input
                value={gstin}
                onChange={(e) => setGstin(e.target.value.toUpperCase())}
                placeholder="27ABCDE1234F1Z2"
                className={inputClass}
              />
            </div>
            <div>
              <label className={labelClass}>Drug Licence No. (DL No.)</label>
              <input
                value={dlNo}
                onChange={(e) => setDlNo(e.target.value.toUpperCase())}
                placeholder="e.g. MH-MZ2-123456"
                className={inputClass}
              />
            </div>
            <div>
              <label className={labelClass}>Place of Supply</label>
              <input
                value={placeOfSupply}
                onChange={(e) => setPlaceOfSupply(e.target.value)}
                placeholder="Maharashtra (27)"
                className={inputClass}
              />
            </div>
            <div>
              <label className={labelClass}>Address</label>
              <input value={address} onChange={(e) => setAddress(e.target.value)} className={inputClass} />
            </div>
          </div>
          <div className="flex justify-end gap-2 pt-2">
            <button type="button" onClick={() => setModalOpen(false)} className={secondaryBtnClass}>
              Cancel
            </button>
            <button type="submit" disabled={saving} className={primaryBtnClass}>
              {saving ? <Loader2 className="h-4 w-4 animate-spin" /> : null}
              {editingSupplier ? 'Save Changes' : 'Save Distributor'}
            </button>
          </div>
        </form>
      </Modal>

      <Modal
        open={Boolean(payTarget)}
        onClose={() => {
          setPayTarget(null);
          setPayTargetPurchaseId(null);
          setPayTargetPurchaseInv(null);
          setPayTargetPurchaseDue(null);
        }}
        title={payTargetPurchaseInv ? `Pay Bill ${payTargetPurchaseInv}: ${payTarget?.name || ''}` : `Pay Distributor: ${payTarget?.name || ''}`}
        subtitle={
          payTargetPurchaseDue != null
            ? `Bill due: ${formatINR(payTargetPurchaseDue)} • Total payable: ${formatINR(payTarget?.balance || 0)}`
            : `Current payable: ${formatINR(payTarget?.balance || 0)}`
        }
      >
        <form onSubmit={handlePayout} className="space-y-3">
          <div>
            <div className="flex items-center justify-between mb-1">
              <label className={`${labelClass} mb-0`}>Payout Amount (₹) *</label>
              <div className="flex gap-1">
                {payTargetPurchaseDue != null && payTargetPurchaseDue > 0 ? (
                  <button
                    type="button"
                    onClick={() => setPayAmount(String(payTargetPurchaseDue))}
                    className="rounded-md border border-mineral-outline bg-mineral-well px-2 py-0.5 text-[10px] font-bold text-mineral-ink hover:border-mineral-primary"
                  >
                    Bill Due
                  </button>
                ) : null}
                {(payTarget?.balance || 0) > 0 ? (
                  <button
                    type="button"
                    onClick={() => {
                      setPayTargetPurchaseId(null);
                      setPayAmount(String(payTarget?.balance || 0));
                    }}
                    className="rounded-md border border-mineral-outline bg-mineral-well px-2 py-0.5 text-[10px] font-bold text-mineral-ink hover:border-mineral-primary"
                  >
                    Full Payable
                  </button>
                ) : null}
              </div>
            </div>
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
