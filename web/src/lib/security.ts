import { Timestamp } from 'firebase/firestore';

export const ALLOWED_IMAGE_MIME_TYPES = new Set([
  'image/jpeg',
  'image/jpg',
  'image/png',
  'image/webp',
]);

export function sanitizeText(value: unknown, maxLen: number, fallback = ''): string {
  if (typeof value !== 'string') return fallback;
  const trimmed = value.replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F]/g, '').trim();
  if (!trimmed) return fallback;
  return trimmed.slice(0, maxLen);
}

export function cleanMoney(value: number): number {
  if (!Number.isFinite(value)) return 0;
  const clamped = Math.max(0, value);
  const rounded = Math.round(clamped * 100) / 100;
  return Math.abs(rounded) < 0.005 ? 0 : rounded;
}

export function clampInt(value: number, min: number, max: number): number {
  if (!Number.isFinite(value)) return min;
  return Math.min(max, Math.max(min, Math.trunc(value)));
}

export function clampNumber(value: number, min: number, max: number): number {
  if (!Number.isFinite(value)) return min;
  return Math.min(max, Math.max(min, value));
}

export function tsToMs(val: unknown, fallback = 0): number {
  if (val == null) return fallback;
  if (typeof val === 'number' && Number.isFinite(val)) return val;
  if (val instanceof Timestamp) return val.toMillis();
  if (typeof (val as { toMillis?: () => number }).toMillis === 'function') {
    return (val as { toMillis: () => number }).toMillis();
  }
  if (typeof (val as { seconds?: number }).seconds === 'number') {
    return ((val as { seconds: number }).seconds || 0) * 1000;
  }
  return fallback;
}

export function todayDateKey(nowMs = Date.now()): string {
  const d = new Date(nowMs);
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
}

export function formatINR(amount: number, showDecimals = true): string {
  const safe = Number.isFinite(amount) ? amount : 0;
  return new Intl.NumberFormat('en-IN', {
    style: 'currency',
    currency: 'INR',
    minimumFractionDigits: showDecimals ? 2 : 0,
    maximumFractionDigits: showDecimals ? 2 : 0,
  }).format(safe);
}

export function formatCompactINR(amount: number): string {
  const safe = Number.isFinite(amount) ? amount : 0;
  return formatINR(safe, safe % 1 !== 0);
}

export function formatDate(ms: number): string {
  if (!ms || ms <= 0) return '—';
  return new Intl.DateTimeFormat('en-IN', {
    day: '2-digit',
    month: 'short',
    year: 'numeric',
  }).format(new Date(ms));
}

export function formatDateTime(ms: number): string {
  if (!ms || ms <= 0) return '—';
  return new Intl.DateTimeFormat('en-IN', {
    day: '2-digit',
    month: 'short',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  }).format(new Date(ms));
}

export function formatTimeShort(ms: number): string {
  if (!ms || ms <= 0) return '';
  return new Intl.DateTimeFormat('en-IN', {
    hour: '2-digit',
    minute: '2-digit',
  }).format(new Date(ms));
}

/**
 * Validates untrusted image Base64 from Firestore before placing into <img src>.
 * Strictly rejects SVG, HTML, JS URIs, and invalid characters.
 * Returns a safe data:image/jpeg;base64,... URL or null.
 */
export function safeImageDataUrl(raw: string | undefined | null): string | null {
  if (!raw || typeof raw !== 'string') return null;
  const trimmed = raw.trim();
  if (trimmed.length < 64 || trimmed.length > 760_000) return null;

  const lower = trimmed.toLowerCase();
  if (
    lower.includes('svg') ||
    lower.includes('javascript:') ||
    lower.includes('<script') ||
    lower.includes('text/html')
  ) {
    return null;
  }

  let mime = 'image/jpeg';
  let b64 = trimmed;
  if (trimmed.startsWith('data:')) {
    const match = /^data:(image\/(?:jpeg|jpg|png|webp));base64,([A-Za-z0-9+/=\s]+)$/i.exec(trimmed);
    if (!match) return null;
    mime = match[1].toLowerCase() === 'image/jpg' ? 'image/jpeg' : match[1].toLowerCase();
    b64 = match[2].replace(/\s+/g, '');
  } else {
    b64 = trimmed.replace(/\s+/g, '');
    if (!/^[A-Za-z0-9+/=]+$/.test(b64)) return null;
  }
  return `data:${mime};base64,${b64}`;
}

/**
 * Compresses an uploaded image file via Canvas to raw Base64 JPEG (no data: prefix)
 * matching Android's ImageCodec format so screenshots & QR images sync cleanly between Web & Android.
 */
export async function compressImageFileToBase64(
  file: File,
  maxBase64Chars = 660_000,
): Promise<string> {
  if (!ALLOWED_IMAGE_MIME_TYPES.has(file.type.toLowerCase())) {
    throw new Error('Only JPG, PNG, or WebP screenshots are allowed.');
  }
  if (file.size > 15 * 1024 * 1024) {
    throw new Error('Image file must be smaller than 15 MB.');
  }

  const bitmapUrl = URL.createObjectURL(file);
  try {
    const img = await new Promise<HTMLImageElement>((resolve, reject) => {
      const el = new Image();
      el.onload = () => resolve(el);
      el.onerror = () => reject(new Error('Could not decode selected image.'));
      el.src = bitmapUrl;
    });

    const maxSide = 1280;
    let width = img.naturalWidth || img.width;
    let height = img.naturalHeight || img.height;
    if (width <= 0 || height <= 0) {
      throw new Error('Invalid image dimensions.');
    }

    const scale = Math.min(1, maxSide / Math.max(width, height));
    width = Math.max(1, Math.round(width * scale));
    height = Math.max(1, Math.round(height * scale));

    const canvas = document.createElement('canvas');
    const ctx = canvas.getContext('2d');
    if (!ctx) throw new Error('Browser canvas unavailable.');

    const qualities = [0.84, 0.72, 0.6, 0.48, 0.36];
    let currentWidth = width;
    let currentHeight = height;

    for (let pass = 0; pass < 3; pass++) {
      canvas.width = currentWidth;
      canvas.height = currentHeight;
      ctx.fillStyle = '#FFFFFF';
      ctx.fillRect(0, 0, currentWidth, currentHeight);
      ctx.drawImage(img, 0, 0, currentWidth, currentHeight);

      for (const q of qualities) {
        const dataUrl = canvas.toDataURL('image/jpeg', q);
        const rawBase64 = dataUrl.split(',')[1] || '';
        if (rawBase64.length >= 100 && rawBase64.length <= maxBase64Chars) {
          return rawBase64;
        }
      }
      currentWidth = Math.max(320, Math.round(currentWidth * 0.72));
      currentHeight = Math.max(320, Math.round(currentHeight * 0.72));
    }

    throw new Error('Image is still too large after compression. Please pick a smaller image.');
  } finally {
    URL.revokeObjectURL(bitmapUrl);
  }
}

/**
 * Escapes CSV cells to prevent Spreadsheet Formula Injection (=, +, -, @, tab, CR)
 */
export function csvCell(value: unknown): string {
  const raw = value == null ? '' : String(value);
  const needsFormulaGuard = /^[=+\-@\t\r]/.test(raw);
  const safe = needsFormulaGuard ? `'${raw}` : raw;
  return `"${safe.replace(/"/g, '""')}"`;
}

export function downloadCsvFile(filename: string, headers: string[], rows: unknown[][]): void {
  const lines = [
    headers.map(csvCell).join(','),
    ...rows.map((r) => r.map(csvCell).join(',')),
  ];
  const blob = new Blob(['\uFEFF' + lines.join('\r\n')], { type: 'text/csv;charset=utf-8;' });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  document.body.removeChild(a);
  URL.revokeObjectURL(url);
}

export function friendlyErrorMessage(err: unknown, fallback = 'Something went wrong.'): string {
  if (!err) return fallback;
  const msg =
    typeof err === 'string'
      ? err
      : (err as { message?: string })?.message || fallback;
  const lower = msg.toLowerCase();
  if (lower.includes('permission-denied') || lower.includes('missing or insufficient permissions')) {
    return 'Access denied by store security rules. Please verify your active account and store status.';
  }
  if (lower.includes('popup-closed-by-user')) {
    return 'Google Sign-In was cancelled before completion.';
  }
  if (lower.includes('unauthorized-domain')) {
    return 'This browser domain is not authorized in Firebase Authentication -> Settings -> Authorized domains.';
  }
  if (lower.includes('network-request-failed') || lower.includes('unavailable')) {
    return 'Network connection interrupted. Please check internet and retry.';
  }
  return msg.slice(0, 220);
}
