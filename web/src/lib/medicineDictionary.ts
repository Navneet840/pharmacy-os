import type { Batch, Product } from '../types/models';

export interface DictionaryMedicine {
  brandName: string;
  genericSalt: string;
  category: string;
  manufacturer: string;
  packUnit: string;
  hsnCode: string;
  gstRate: number;
  indicativeMrp: number;
  brandLower: string;
  saltLower: string;
  manufacturerLower: string;
  brandNormalized: string;
  brandTokens: string[];
  saltTokens: string[];
  brandPhonetic: string;
  saltPhonetic: string;
}

export type MedicineSearchHit =
  | {
      kind: 'STORE';
      product: Product;
      score: number;
      displayName: string;
      matchHint: string;
    }
  | {
      kind: 'DICTIONARY';
      entry: DictionaryMedicine;
      score: number;
      displayName: string;
      matchHint: string;
      existingStoreProduct: Product | null;
    };

let cachedCatalog: DictionaryMedicine[] | null = null;
let loadPromise: Promise<DictionaryMedicine[]> | null = null;

function normalizeCompact(input: string): string {
  return (input || '').toLowerCase().replace(/[^a-z0-9]/g, '');
}

function tokenize(input: string): string[] {
  return (input || '')
    .toLowerCase()
    .split(/[\s\-+/().,]+/)
    .filter(Boolean);
}

function phoneticNormalize(input: string): string {
  const s = normalizeCompact(input)
    .replace(/ph/g, 'f')
    .replace(/ce/g, 'se')
    .replace(/ci/g, 'si')
    .replace(/y/g, 'i')
    .replace(/z/g, 's')
    .replace(/q/g, 'k');
  let out = '';
  let prev = '';
  for (const ch of s) {
    if (ch !== prev) {
      out += ch;
      prev = ch;
    }
  }
  return out;
}

function levenshtein(a: string, b: string): number {
  if (a === b) return 0;
  if (!a.length) return b.length;
  if (!b.length) return a.length;
  const prev = Array.from({ length: b.length + 1 }, (_, i) => i);
  const curr = new Array<number>(b.length + 1).fill(0);
  for (let i = 1; i <= a.length; i++) {
    curr[0] = i;
    for (let j = 1; j <= b.length; j++) {
      const cost = a[i - 1] === b[j - 1] ? 0 : 1;
      curr[j] = Math.min(curr[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost);
    }
    for (let j = 0; j <= b.length; j++) prev[j] = curr[j];
  }
  return prev[b.length];
}

export async function loadMedicineDictionary(): Promise<DictionaryMedicine[]> {
  if (cachedCatalog) return cachedCatalog;
  if (loadPromise) return loadPromise;

  loadPromise = (async () => {
    try {
      const res = await fetch('/indian_medicines_dictionary.json');
      if (!res.ok) return [];
      const arr = (await res.json()) as Array<{
        n?: string;
        g?: string;
        c?: string;
        m?: string;
        u?: string;
        h?: string;
        t?: number;
        p?: number;
      }>;
      const parsed: DictionaryMedicine[] = [];
      for (const obj of arr) {
        const brandName = (obj.n || '').trim();
        if (!brandName) continue;
        const genericSalt = (obj.g || '').trim();
        const manufacturer = (obj.m || '').trim();
        const brandLower = brandName.toLowerCase();
        const saltLower = genericSalt.toLowerCase();
        parsed.push({
          brandName,
          genericSalt,
          category: (obj.c || 'Tablets').trim() || 'Tablets',
          manufacturer,
          packUnit: (obj.u || 'Strip of 10').trim() || 'Strip of 10',
          hsnCode: (obj.h || '3004').trim() || '3004',
          gstRate: typeof obj.t === 'number' ? obj.t : 12,
          indicativeMrp: typeof obj.p === 'number' ? obj.p : 0,
          brandLower,
          saltLower,
          manufacturerLower: manufacturer.toLowerCase(),
          brandNormalized: normalizeCompact(brandName),
          brandTokens: tokenize(brandLower),
          saltTokens: tokenize(saltLower),
          brandPhonetic: phoneticNormalize(brandLower),
          saltPhonetic: phoneticNormalize(saltLower),
        });
      }
      parsed.sort((a, b) => a.brandLower.localeCompare(b.brandLower));
      cachedCatalog = parsed;
      return parsed;
    } catch {
      return [];
    } finally {
      loadPromise = null;
    }
  })();

  return loadPromise;
}

function scoreDictionaryEntry(
  entry: DictionaryMedicine,
  qLower: string,
  qCompact: string,
  qPhonetic: string,
  qTokens: string[],
): [number, string] | null {
  const { brandLower: brand, saltLower: salt } = entry;
  if (brand === qLower || entry.brandNormalized === qCompact) return [0, 'Exact Match'];
  if (brand.startsWith(qLower) || (qCompact.length >= 2 && entry.brandNormalized.startsWith(qCompact))) {
    return [10, 'Brand'];
  }
  if (entry.brandTokens.some((t) => t.startsWith(qLower))) return [25, 'Brand'];
  if (salt.startsWith(qLower) || entry.saltTokens.some((t) => t.startsWith(qLower))) {
    return [45, 'Salt Match'];
  }
  if (brand.includes(qLower)) return [65, 'Brand'];
  if (salt.includes(qLower)) return [85, 'Salt Match'];
  if (qTokens.length > 1 && qTokens.every((t) => brand.includes(t) || salt.includes(t))) {
    return [95, 'Salt Match'];
  }
  if (entry.manufacturerLower.startsWith(qLower)) return [115, entry.manufacturer];
  if (qPhonetic.length >= 3) {
    if (entry.brandPhonetic.startsWith(qPhonetic) || entry.brandPhonetic.includes(qPhonetic)) {
      return [130, 'Close Match'];
    }
    if (entry.saltPhonetic.startsWith(qPhonetic) || entry.saltPhonetic.includes(qPhonetic)) {
      return [145, 'Salt Close Match'];
    }
  }
  if (qLower.length >= 4) {
    const maxAllowed = qLower.length >= 6 ? 2 : 1;
    let minBrand = Infinity;
    for (const tok of entry.brandTokens) {
      if (tok.length < 3) continue;
      const prefix = tok.slice(0, Math.min(tok.length, qLower.length + 1));
      minBrand = Math.min(minBrand, levenshtein(qLower, tok), levenshtein(qLower, prefix));
    }
    if (minBrand <= maxAllowed) return [155 + minBrand, 'Did you mean?'];
  }
  return null;
}

function scoreStoreProduct(
  product: Product,
  productBatches: Batch[],
  qLower: string,
  qCompact: string,
  qPhonetic: string,
  qTokens: string[],
): [number, string] | null {
  const brand = product.name.toLowerCase();
  const brandNorm = normalizeCompact(brand);
  const salt = product.genericName.toLowerCase();
  const brandTokens = tokenize(brand);
  const saltTokens = tokenize(salt);

  if (brand === qLower || brandNorm === qCompact) return [0, 'In Store'];
  if (brand.startsWith(qLower) || (qCompact.length >= 2 && brandNorm.startsWith(qCompact))) {
    return [10, 'In Store'];
  }
  if (brandTokens.some((t) => t.startsWith(qLower))) return [25, 'In Store'];
  if (salt.startsWith(qLower) || saltTokens.some((t) => t.startsWith(qLower))) return [45, 'Salt in Store'];
  if (brand.includes(qLower)) return [65, 'In Store'];
  if (salt.includes(qLower)) return [80, 'Salt in Store'];
  if (qTokens.length > 1 && qTokens.every((t) => brand.includes(t) || salt.includes(t))) {
    return [90, 'Salt in Store'];
  }
  if (product.code.toLowerCase().includes(qLower) || product.hsnCode.toLowerCase().startsWith(qLower)) {
    return [100, 'Code / HSN'];
  }
  if (productBatches.some((b) => b.batchNumber.toLowerCase().includes(qLower))) {
    return [105, 'Batch Match'];
  }
  if (product.manufacturer.toLowerCase().includes(qLower) || product.category.toLowerCase().includes(qLower)) {
    return [115, 'Category / Mfg'];
  }
  if (qPhonetic.length >= 3) {
    if (phoneticNormalize(brand).includes(qPhonetic) || phoneticNormalize(salt).includes(qPhonetic)) {
      return [135, 'Close Match'];
    }
  }
  if (qLower.length >= 4) {
    const maxAllowed = qLower.length >= 6 ? 2 : 1;
    let minDist = Infinity;
    for (const tok of [...brandTokens, ...saltTokens]) {
      if (tok.length < 4) continue;
      const prefix = tok.slice(0, Math.min(tok.length, qLower.length + 1));
      minDist = Math.min(minDist, levenshtein(qLower, tok), levenshtein(qLower, prefix));
    }
    if (minDist <= maxAllowed) return [160 + minDist, 'Close Match'];
  }
  return null;
}

export function searchForCounter(
  entries: DictionaryMedicine[],
  storeProducts: Product[],
  batches: Batch[],
  query: string,
  maxResults = 14,
): MedicineSearchHit[] {
  const trimmed = query.trim();
  if (!trimmed) return [];
  const qLower = trimmed.toLowerCase();
  const qCompact = normalizeCompact(qLower);
  const qPhonetic = phoneticNormalize(qLower);
  const qTokens = tokenize(qLower);

  const batchesByProduct = new Map<string, Batch[]>();
  for (const b of batches) {
    const arr = batchesByProduct.get(b.productId) || [];
    arr.push(b);
    batchesByProduct.set(b.productId, arr);
  }
  const storeNorm = new Map<string, Product>();
  for (const p of storeProducts) {
    storeNorm.set(normalizeCompact(p.name), p);
  }

  const hits: MedicineSearchHit[] = [];
  for (const p of storeProducts) {
    const scored = scoreStoreProduct(p, batchesByProduct.get(p.id) || [], qLower, qCompact, qPhonetic, qTokens);
    if (scored) {
      const stockBias = p.totalStock > 0 ? 0 : 40;
      hits.push({
        kind: 'STORE',
        product: p,
        score: scored[0] + stockBias,
        displayName: p.name,
        matchHint: scored[1],
      });
    }
  }

  for (const entry of entries) {
    if (storeNorm.has(entry.brandNormalized)) continue;
    const scored = scoreDictionaryEntry(entry, qLower, qCompact, qPhonetic, qTokens);
    if (scored) {
      hits.push({
        kind: 'DICTIONARY',
        entry,
        score: 180 + scored[0],
        displayName: entry.brandName,
        matchHint: scored[1],
        existingStoreProduct: null,
      });
    }
  }

  return hits
    .sort((a, b) => a.score - b.score || a.displayName.toLowerCase().localeCompare(b.displayName.toLowerCase()))
    .slice(0, maxResults);
}

export function searchCatalogForForm(
  entries: DictionaryMedicine[],
  storeProducts: Product[],
  query: string,
  maxResults = 10,
) {
  const trimmed = query.trim();
  if (!trimmed) return [];
  const qLower = trimmed.toLowerCase();
  const qCompact = normalizeCompact(qLower);
  const qPhonetic = phoneticNormalize(qLower);
  const qTokens = tokenize(qLower);

  const storeNorm = new Map<string, Product>();
  for (const p of storeProducts) {
    storeNorm.set(normalizeCompact(p.name), p);
  }

  const results: Array<Extract<MedicineSearchHit, { kind: 'DICTIONARY' }>> = [];
  for (const entry of entries) {
    const scored = scoreDictionaryEntry(entry, qLower, qCompact, qPhonetic, qTokens);
    if (scored) {
      results.push({
        kind: 'DICTIONARY',
        entry,
        score: scored[0],
        displayName: entry.brandName,
        matchHint: scored[1],
        existingStoreProduct: storeNorm.get(entry.brandNormalized) || null,
      });
    }
  }

  return results
    .sort((a, b) => a.score - b.score || a.entry.brandLower.localeCompare(b.entry.brandLower))
    .slice(0, maxResults);
}
