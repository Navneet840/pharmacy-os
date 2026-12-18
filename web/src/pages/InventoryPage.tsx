import React, { useEffect, useMemo, useState } from 'react';
import { Plus, Search, SlidersHorizontal, PackagePlus, Edit3, Loader2, ChevronDown, ChevronRight } from 'lucide-react';
import { PHARMA_HSN_PRESETS } from '../lib/gstEngine';
import { loadMedicineDictionary, searchCatalogForForm, type DictionaryMedicine } from '../lib/medicineDictionary';
import { formatDate, formatINR, friendlyErrorMessage } from '../lib/security';
import {
  adjustBatchStock,
  createBatchRecord,
  createProductRecord,
  updateProductRecord,
} from '../services/pharmacyRepo';
import { DAY_MS, type Batch, type Product, type StoreSettings } from '../types/models';
import {
  MetricWell,
  MineralCard,
  Modal,
  QtyStepperInput,
  StatusBadge,
  inputClass,
  labelClass,
  primaryBtnClass,
  secondaryBtnClass,
  tableBodyRowClass,
  tableHeadRowClass,
} from '../components/UiPrimitives';

interface InventoryPageProps {
  tenantId: string;
  settings: StoreSettings;
  products: Product[];
  batches: Batch[];
  onNotify: (msg: string, isError?: boolean) => void;
}

export const InventoryPage: React.FC<InventoryPageProps> = ({
  tenantId,
  settings,
  products,
  batches,
  onNotify,
}) => {
  const [dictionary, setDictionary] = useState<DictionaryMedicine[]>([]);
  const [search, setSearch] = useState('');
  const [filter, setFilter] = useState<'ALL' | 'LOW_STOCK' | 'EXPIRING' | 'OUT'>('ALL');
  const [expandedProductId, setExpandedProductId] = useState<string | null>(null);

  // Add / Edit Product Modal
  const [productModalOpen, setProductModalOpen] = useState(false);
  const [editingProduct, setEditingProduct] = useState<Product | null>(null);
  const [dictQuery, setDictQuery] = useState('');
  const [pName, setPName] = useState('');
  const [pCode, setPCode] = useState('');
  const [pGeneric, setPGeneric] = useState('');
  const [pCategory, setPCategory] = useState('Tablets');
  const [pMfg, setPMfg] = useState('');
  const [pUnit, setPUnit] = useState('Strip of 10');
  const [pHsn, setPHsn] = useState('3004');
  const [pGst, setPGst] = useState('12');
  const [pPurchase, setPPurchase] = useState('');
  const [pSelling, setPSelling] = useState('');
  const [pReorder, setPReorder] = useState('10');
  const [savingProduct, setSavingProduct] = useState(false);

  // Add Batch Modal
  const [batchModalProduct, setBatchModalProduct] = useState<Product | null>(null);
  const [bNo, setBNo] = useState('');
  const [bQty, setBQty] = useState('20');
  const [bBuy, setBBuy] = useState('');
  const [bSell, setBSell] = useState('');
  const [bMfg, setBMfg] = useState('');
  const [bExpiry, setBExpiry] = useState('');
  const [savingBatch, setSavingBatch] = useState(false);

  // Adjust Stock Modal
  const [adjustTarget, setAdjustTarget] = useState<{ product: Product; batch: Batch } | null>(null);
  const [adjDelta, setAdjDelta] = useState('0');
  const [adjReason, setAdjReason] = useState('Physical stock count');
  const [savingAdj, setSavingAdj] = useState(false);

  useEffect(() => {
    loadMedicineDictionary().then(setDictionary);
  }, []);

  const now = Date.now();
  const threshold90 = now + 90 * DAY_MS;

  const batchesByProduct = useMemo(() => {
    const map = new Map<string, Batch[]>();
    for (const b of batches) {
      const arr = map.get(b.productId) || [];
      arr.push(b);
      map.set(b.productId, arr);
    }
    for (const arr of map.values()) arr.sort((a, b) => a.expiryDate - b.expiryDate);
    return map;
  }, [batches]);

  const filteredProducts = useMemo(() => {
    const q = search.trim().toLowerCase();
    return products.filter((p) => {
      const pBatches = batchesByProduct.get(p.id) || [];
      const lowLvl = p.reorderLevel || settings.lowStockThreshold || 10;
      if (filter === 'LOW_STOCK' && p.totalStock > lowLvl) return false;
      if (filter === 'OUT' && p.totalStock > 0) return false;
      if (
        filter === 'EXPIRING' &&
        !pBatches.some((b) => b.quantity > 0 && b.expiryDate > 0 && b.expiryDate <= threshold90)
      ) {
        return false;
      }
      if (!q) return true;
      return (
        p.name.toLowerCase().includes(q) ||
        p.genericName.toLowerCase().includes(q) ||
        p.code.toLowerCase().includes(q) ||
        p.hsnCode.toLowerCase().includes(q)
      );
    });
  }, [batchesByProduct, filter, products, search, settings.lowStockThreshold, threshold90]);

  const dictHits = useMemo(
    () => (dictQuery.trim() ? searchCatalogForForm(dictionary, products, dictQuery, 8) : []),
    [dictQuery, dictionary, products],
  );

  const openAddProduct = () => {
    setEditingProduct(null);
    setDictQuery('');
    setPName('');
    setPCode('');
    setPGeneric('');
    setPCategory('Tablets');
    setPMfg('');
    setPUnit('Strip of 10');
    setPHsn('3004');
    setPGst(String(settings.taxRate || 12));
    setPPurchase('');
    setPSelling('');
    setPReorder(String(settings.lowStockThreshold || 10));
    setProductModalOpen(true);
  };

  const openEditProduct = (p: Product) => {
    setEditingProduct(p);
    setDictQuery('');
    setPName(p.name);
    setPCode(p.code);
    setPGeneric(p.genericName);
    setPCategory(p.category);
    setPMfg(p.manufacturer);
    setPUnit(p.unit);
    setPHsn(p.hsnCode || '3004');
    setPGst(String(p.taxRate));
    setPPurchase(String(p.purchasePrice));
    setPSelling(String(p.sellingPrice));
    setPReorder(String(p.reorderLevel));
    setProductModalOpen(true);
  };

  const handleSaveProduct = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!pName.trim() || savingProduct) return;
    setSavingProduct(true);
    try {
      const payload = {
        tenantId,
        name: pName,
        code: pCode,
        hsnCode: pHsn,
        genericName: pGeneric,
        category: pCategory,
        manufacturer: pMfg,
        unit: pUnit,
        purchasePrice: Number(pPurchase) || 0,
        sellingPrice: Number(pSelling) || 0,
        reorderLevel: Number(pReorder) || 10,
        taxRate: Number(pGst) || 12,
      };
      if (editingProduct) {
        await updateProductRecord({ ...payload, productId: editingProduct.id });
        onNotify(`Updated ${pName}`);
      } else {
        await createProductRecord(payload);
        onNotify(`Added ${pName} to catalog`);
      }
      setProductModalOpen(false);
    } catch (err) {
      onNotify(friendlyErrorMessage(err, 'Failed to save medicine.'), true);
    } finally {
      setSavingProduct(false);
    }
  };

  const handleCreateBatch = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!batchModalProduct || savingBatch) return;
    setSavingBatch(true);
    try {
      const mfgMs = bMfg ? new Date(bMfg).getTime() : 0;
      const expMs = bExpiry ? new Date(bExpiry).getTime() : Date.now() + 365 * DAY_MS;
      await createBatchRecord({
        tenantId,
        productId: batchModalProduct.id,
        batchNumber: bNo,
        mfgDate: mfgMs > 0 ? mfgMs : undefined,
        expiryDate: expMs,
        purchasePrice: Number(bBuy) || batchModalProduct.purchasePrice,
        sellingPrice: Number(bSell) || batchModalProduct.sellingPrice,
        quantity: Number(bQty) || 0,
      });
      onNotify(`Batch added to ${batchModalProduct.name}`);
      setBatchModalProduct(null);
    } catch (err) {
      onNotify(friendlyErrorMessage(err, 'Failed to add batch.'), true);
    } finally {
      setSavingBatch(false);
    }
  };

  const handleAdjustStock = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!adjustTarget || savingAdj) return;
    const delta = Math.trunc(Number(adjDelta) || 0);
    if (delta === 0) return;
    setSavingAdj(true);
    try {
      await adjustBatchStock({
        tenantId,
        productId: adjustTarget.product.id,
        batchId: adjustTarget.batch.id,
        quantityChange: delta,
        reason: adjReason,
      });
      onNotify(`Adjusted stock for ${adjustTarget.product.name}`);
      setAdjustTarget(null);
    } catch (err) {
      onNotify(friendlyErrorMessage(err, 'Stock adjustment failed.'), true);
    } finally {
      setSavingAdj(false);
    }
  };

  const totalUnits = products.reduce((s, p) => s + p.totalStock, 0);
  const stockValue = products.reduce((s, p) => s + p.totalStock * p.purchasePrice, 0);

  return (
    <div className="space-y-5">
      <div className="grid sm:grid-cols-2 lg:grid-cols-4 gap-3">
        <MetricWell label="Catalog Medicines" value={products.length} tone="billing" />
        <MetricWell label="Total Units" value={totalUnits} tone="default" />
        <MetricWell label="Est. Cost Valuation" value={formatINR(stockValue, false)} tone="success" />
        <MetricWell
          label="Low / Out of Stock"
          value={products.filter((p) => p.totalStock <= (p.reorderLevel || 10)).length}
          tone="warning"
        />
      </div>

      <MineralCard className="p-4 flex flex-wrap items-center justify-between gap-3">
        <div className="relative flex-1 min-w-[240px]">
          <Search className="absolute left-3.5 top-3 h-4 w-4 text-mineral-muted" />
          <input
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder="Search medicines, salts, HSN, or SKU..."
            className="w-full rounded-xl border border-mineral-outline bg-mineral-well/60 pl-10 pr-4 py-2 text-sm focus:border-mineral-primary focus:bg-white focus:outline-none"
          />
        </div>

        <div className="flex flex-wrap items-center gap-1.5">
          {(
            [
              ['ALL', 'All'],
              ['LOW_STOCK', 'Low Stock'],
              ['EXPIRING', 'Expiring ≤90d'],
              ['OUT', 'Out of Stock'],
            ] as const
          ).map(([id, label]) => (
            <button
              key={id}
              type="button"
              onClick={() => setFilter(id)}
              className={`rounded-xl border px-3 py-1.5 text-xs font-bold ${
                filter === id
                  ? 'border-mineral-primary bg-mineral-primary text-white'
                  : 'border-mineral-outline bg-white text-mineral-muted hover:bg-mineral-well'
              }`}
            >
              {label}
            </button>
          ))}
        </div>

        <button type="button" onClick={openAddProduct} className={primaryBtnClass}>
          <Plus className="h-4 w-4" /> Add Medicine
        </button>
      </MineralCard>

      {/* Dense Desktop Stock Register Table */}
      <MineralCard className="overflow-hidden">
        <div className="overflow-x-auto">
          {filteredProducts.length === 0 ? (
            <div className="p-10 text-center text-sm text-mineral-muted">No medicines match this filter.</div>
          ) : (
            <table className="w-full text-xs">
              <thead>
                <tr className={tableHeadRowClass}>
                  <th className="px-4 py-3">Medicine &amp; Salt</th>
                  <th className="px-3 py-3">HSN / GST</th>
                  <th className="px-3 py-3">Batches</th>
                  <th className="px-3 py-3 text-right">Stock</th>
                  <th className="px-3 py-3 text-right">Buy / MRP</th>
                  <th className="px-4 py-3 text-right">Actions</th>
                </tr>
              </thead>
              <tbody>
                {filteredProducts.map((p) => {
                  const pBatches = batchesByProduct.get(p.id) || [];
                  const expanded = expandedProductId === p.id;
                  const isLow = p.totalStock <= (p.reorderLevel || settings.lowStockThreshold || 10);
                  return (
                    <React.Fragment key={p.id}>
                      <tr className={tableBodyRowClass}>
                        <td
                          className="px-4 py-3 cursor-pointer"
                          onClick={() => setExpandedProductId(expanded ? null : p.id)}
                        >
                          <div className="flex items-center gap-2">
                            {expanded ? (
                              <ChevronDown className="h-4 w-4 text-mineral-primary shrink-0" />
                            ) : (
                              <ChevronRight className="h-4 w-4 text-mineral-muted shrink-0" />
                            )}
                            <div>
                              <div className="text-sm font-extrabold text-mineral-ink">{p.name}</div>
                              <div className="text-[11px] text-mineral-muted">
                                {p.genericName || 'No salt info'} • {p.manufacturer || p.category}
                              </div>
                            </div>
                          </div>
                        </td>
                        <td className="px-3 py-3 font-mono text-mineral-muted">
                          <div>{p.hsnCode || '3004'}</div>
                          <div className="text-[11px]">{p.taxRate}% GST</div>
                        </td>
                        <td className="px-3 py-3">
                          <button
                            type="button"
                            onClick={() => setExpandedProductId(expanded ? null : p.id)}
                            className="inline-flex items-center gap-1 rounded-lg border border-mineral-outline bg-mineral-well px-2.5 py-1 text-[11px] font-bold text-mineral-ink hover:border-mineral-primary"
                          >
                            {pBatches.length} {pBatches.length === 1 ? 'batch' : 'batches'}
                          </button>
                        </td>
                        <td className="px-3 py-3 text-right">
                          <StatusBadge
                            label={p.totalStock <= 0 ? 'OUT OF STOCK' : `${p.totalStock} ${p.unit}`}
                            tone={p.totalStock <= 0 ? 'error' : isLow ? 'warning' : 'success'}
                          />
                        </td>
                        <td className="px-3 py-3 text-right tabular-nums">
                          <div className="font-bold text-mineral-ink">{formatINR(p.sellingPrice)}</div>
                          <div className="text-[11px] text-mineral-muted">Buy {formatINR(p.purchasePrice)}</div>
                        </td>
                        <td className="px-4 py-3 text-right">
                          <div className="inline-flex items-center gap-1.5">
                            <button
                              type="button"
                              onClick={() => {
                                setBatchModalProduct(p);
                                setBNo(`BAT-${String(Date.now()).slice(-4)}`);
                                setBBuy(String(p.purchasePrice));
                                setBSell(String(p.sellingPrice));
                                setBQty('20');
                                setBMfg('');
                                setBExpiry('');
                              }}
                              className="inline-flex items-center gap-1 rounded-lg border border-mineral-outline bg-white px-2.5 py-1.5 text-xs font-semibold text-mineral-ink hover:border-mineral-primary hover:bg-mineral-well"
                            >
                              <PackagePlus className="h-3.5 w-3.5 text-mineral-primary" /> Batch
                            </button>
                            <button
                              type="button"
                              onClick={() => openEditProduct(p)}
                              className="inline-flex items-center gap-1 rounded-lg border border-mineral-outline bg-white px-2.5 py-1.5 text-xs font-semibold text-mineral-ink hover:border-mineral-primary hover:bg-mineral-well"
                            >
                              <Edit3 className="h-3.5 w-3.5" /> Edit
                            </button>
                          </div>
                        </td>
                      </tr>

                      {expanded ? (
                        <tr className="border-b border-mineral-outline bg-mineral-well/70">
                          <td colSpan={6} className="px-6 py-3">
                            {pBatches.length === 0 ? (
                              <div className="text-xs text-mineral-muted">No batches recorded yet for {p.name}.</div>
                            ) : (
                              <div className="grid sm:grid-cols-2 lg:grid-cols-3 gap-2.5">
                                {pBatches.map((b) => (
                                  <div
                                    key={b.id}
                                    className="rounded-xl border border-mineral-outline bg-white p-3 flex items-center justify-between gap-2"
                                  >
                                    <div>
                                      <div className="font-mono text-xs font-bold text-mineral-ink">{b.batchNumber}</div>
                                      <div className="text-[11px] text-mineral-muted">
                                        {b.mfgDate > 0 ? `MFG: ${formatDate(b.mfgDate)} • ` : ''}
                                        Exp: {formatDate(b.expiryDate)} • MRP {formatINR(b.sellingPrice)}
                                      </div>
                                      <div className="text-xs font-bold text-mineral-primary mt-0.5 tabular-nums">
                                        Qty: {b.quantity}
                                      </div>
                                    </div>
                                    <button
                                      type="button"
                                      onClick={() => {
                                        setAdjustTarget({ product: p, batch: b });
                                        setAdjDelta('0');
                                        setAdjReason('Physical recount');
                                      }}
                                      className="rounded-lg border border-mineral-outline bg-mineral-well p-2 text-mineral-ink hover:border-mineral-primary"
                                      title="Adjust quantity"
                                    >
                                      <SlidersHorizontal className="h-3.5 w-3.5" />
                                    </button>
                                  </div>
                                ))}
                              </div>
                            )}
                          </td>
                        </tr>
                      ) : null}
                    </React.Fragment>
                  );
                })}
              </tbody>
            </table>
          )}
        </div>
      </MineralCard>

      {/* Add / Edit Medicine Modal */}
      <Modal
        open={productModalOpen}
        onClose={() => setProductModalOpen(false)}
        title={editingProduct ? `Edit ${editingProduct.name}` : 'Add Medicine to Store'}
        subtitle="Autofill from built-in 250k+ Indian medicine catalog or enter manually"
        maxWidth="max-w-2xl"
      >
        <form onSubmit={handleSaveProduct} className="space-y-4">
          {!editingProduct ? (
            <div className="rounded-xl border border-mineral-outline bg-mineral-well p-3 space-y-2">
              <label className={labelClass}>Quick-Fill from Indian Medicine Dictionary</label>
              <input
                value={dictQuery}
                onChange={(e) => setDictQuery(e.target.value)}
                placeholder="Type Dolo, Augmentin, Paracetamol..."
                className={inputClass}
              />
              {dictHits.length > 0 ? (
                <div className="max-h-40 overflow-y-auto space-y-1">
                  {dictHits.map((h) => (
                    <button
                      key={`${h.entry.brandName}-${h.entry.manufacturer}`}
                      type="button"
                      onClick={() => {
                        setPName(h.entry.brandName);
                        setPGeneric(h.entry.genericSalt);
                        setPCategory(h.entry.category);
                        setPMfg(h.entry.manufacturer);
                        setPUnit(h.entry.packUnit);
                        setPHsn(h.entry.hsnCode);
                        setPGst(String(h.entry.gstRate));
                        setPSelling(String(h.entry.indicativeMrp || ''));
                        setPPurchase(
                          h.entry.indicativeMrp ? String((h.entry.indicativeMrp * 0.78).toFixed(2)) : '',
                        );
                        setDictQuery('');
                      }}
                      className="flex w-full items-center justify-between rounded-lg bg-white px-3 py-1.5 text-left text-xs border border-mineral-outline hover:border-mineral-primary"
                    >
                      <span className="font-bold text-mineral-ink">{h.entry.brandName}</span>
                      <span className="text-mineral-muted truncate ml-2">{h.entry.genericSalt}</span>
                    </button>
                  ))}
                </div>
              ) : null}
            </div>
          ) : null}

          <div className="grid sm:grid-cols-2 gap-3">
            <div>
              <label className={labelClass}>Medicine Name *</label>
              <input required value={pName} onChange={(e) => setPName(e.target.value)} className={inputClass} />
            </div>
            <div>
              <label className={labelClass}>Generic / Salt Composition</label>
              <input value={pGeneric} onChange={(e) => setPGeneric(e.target.value)} className={inputClass} />
            </div>
            <div>
              <label className={labelClass}>HSN Preset</label>
              <select
                value={pHsn}
                onChange={(e) => {
                  const preset = PHARMA_HSN_PRESETS.find((pr) => pr.hsnCode === e.target.value);
                  setPHsn(e.target.value);
                  if (preset) setPGst(String(preset.gstRate));
                }}
                className={inputClass}
              >
                {PHARMA_HSN_PRESETS.map((pr, idx) => (
                  <option key={`${pr.hsnCode}-${idx}`} value={pr.hsnCode}>
                    {pr.hsnCode} — {pr.label}
                  </option>
                ))}
              </select>
            </div>
            <div>
              <label className={labelClass}>GST Rate (%)</label>
              <select value={pGst} onChange={(e) => setPGst(e.target.value)} className={inputClass}>
                {[0, 5, 12, 18, 28].map((r) => (
                  <option key={r} value={r}>
                    {r}% GST
                  </option>
                ))}
              </select>
            </div>
            <div>
              <label className={labelClass}>Purchase Price (₹)</label>
              <input type="number" step="0.01" value={pPurchase} onChange={(e) => setPPurchase(e.target.value)} className={inputClass} />
            </div>
            <div>
              <label className={labelClass}>MRP / Selling Price (₹)</label>
              <input type="number" step="0.01" value={pSelling} onChange={(e) => setPSelling(e.target.value)} className={inputClass} />
            </div>
            <div>
              <label className={labelClass}>Manufacturer</label>
              <input value={pMfg} onChange={(e) => setPMfg(e.target.value)} className={inputClass} />
            </div>
            <div>
              <label className={labelClass}>Pack Unit &amp; Reorder Alert</label>
              <div className="grid grid-cols-2 gap-2">
                <input value={pUnit} onChange={(e) => setPUnit(e.target.value)} className={inputClass} />
                <input type="number" value={pReorder} onChange={(e) => setPReorder(e.target.value)} className={inputClass} />
              </div>
            </div>
          </div>

          <div className="flex justify-end gap-2 pt-2">
            <button type="button" onClick={() => setProductModalOpen(false)} className={secondaryBtnClass}>
              Cancel
            </button>
            <button type="submit" disabled={savingProduct} className={primaryBtnClass}>
              {savingProduct ? <Loader2 className="h-4 w-4 animate-spin" /> : null}
              {editingProduct ? 'Save Changes' : 'Create Medicine'}
            </button>
          </div>
        </form>
      </Modal>

      {/* Add Batch Modal */}
      <Modal
        open={Boolean(batchModalProduct)}
        onClose={() => setBatchModalProduct(null)}
        title={`Add Batch: ${batchModalProduct?.name || ''}`}
      >
        <form onSubmit={handleCreateBatch} className="space-y-3">
          <div className="grid grid-cols-2 gap-3">
            <div className="col-span-2">
              <label className={labelClass}>Batch Number</label>
              <input required value={bNo} onChange={(e) => setBNo(e.target.value)} className={inputClass} />
            </div>
            <div>
              <label className={labelClass}>MFG Date (Optional)</label>
              <input type="date" value={bMfg} onChange={(e) => setBMfg(e.target.value)} className={inputClass} />
            </div>
            <div>
              <label className={labelClass}>Expiry Date</label>
              <input type="date" required value={bExpiry} onChange={(e) => setBExpiry(e.target.value)} className={inputClass} />
            </div>
            <div>
              <label className={labelClass}>Quantity (+/- or type)</label>
              <QtyStepperInput
                min={1}
                value={Math.max(1, Math.trunc(Number(bQty) || 10))}
                ariaLabel="Batch quantity"
                onChange={(val) => setBQty(String(val))}
              />
            </div>
            <div>
              <label className={labelClass}>MRP / Selling (₹)</label>
              <input type="number" step="0.01" required value={bSell} onChange={(e) => setBSell(e.target.value)} className={inputClass} />
            </div>
          </div>
          <div className="flex justify-end gap-2 pt-2">
            <button type="button" onClick={() => setBatchModalProduct(null)} className={secondaryBtnClass}>
              Cancel
            </button>
            <button type="submit" disabled={savingBatch} className={primaryBtnClass}>
              {savingBatch ? <Loader2 className="h-4 w-4 animate-spin" /> : null}
              Save Batch
            </button>
          </div>
        </form>
      </Modal>

      {/* Adjust Stock Modal */}
      <Modal
        open={Boolean(adjustTarget)}
        onClose={() => setAdjustTarget(null)}
        title={`Adjust Batch ${adjustTarget?.batch.batchNumber || ''}`}
        subtitle={`Current quantity: ${adjustTarget?.batch.quantity || 0}`}
      >
        <form onSubmit={handleAdjustStock} className="space-y-3">
          <div>
            <label className={labelClass}>Quantity Change (+ to add, - to deduct)</label>
            <QtyStepperInput
              allowNegative
              min={-(adjustTarget?.batch.quantity || 99999)}
              value={Math.trunc(Number(adjDelta) || 0)}
              ariaLabel="Quantity change"
              onChange={(val) => setAdjDelta(String(val))}
            />
          </div>
          <div>
            <label className={labelClass}>Reason</label>
            <input required value={adjReason} onChange={(e) => setAdjReason(e.target.value)} className={inputClass} />
          </div>
          <div className="flex justify-end gap-2 pt-2">
            <button type="button" onClick={() => setAdjustTarget(null)} className={secondaryBtnClass}>
              Cancel
            </button>
            <button type="submit" disabled={savingAdj} className={primaryBtnClass}>
              {savingAdj ? <Loader2 className="h-4 w-4 animate-spin" /> : null}
              Apply Adjustment
            </button>
          </div>
        </form>
      </Modal>
    </div>
  );
};
