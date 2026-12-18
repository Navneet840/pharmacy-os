import React, { useEffect, useState } from 'react';
import { createPortal } from 'react-dom';
import { X, AlertCircle, CheckCircle2, ZoomIn, Minus, Plus } from 'lucide-react';
import { safeImageDataUrl } from '../lib/security';

export const MineralCard: React.FC<{
  children: React.ReactNode;
  className?: string;
  onClick?: () => void;
}> = ({ children, className = '', onClick }) => (
  <div
    onClick={onClick}
    className={`rounded-2xl border border-mineral-outline bg-white shadow-[0_1px_2px_rgba(16,25,21,0.06),0_6px_18px_rgba(11,94,70,0.04)] ${
      onClick ? 'cursor-pointer transition duration-150 hover:border-mineral-outline-strong hover:shadow-md' : ''
    } ${className}`}
  >
    {children}
  </div>
);

export const HeroEmeraldCard: React.FC<{
  children: React.ReactNode;
  className?: string;
}> = ({ children, className = '' }) => (
  <div
    className={`relative overflow-hidden rounded-2xl border border-mineral-hero-border bg-gradient-to-br from-mineral-hero-start via-[#0A5942] to-mineral-hero-end text-white shadow-[0_10px_28px_rgba(7,58,43,0.22)] ${className}`}
  >
    {children}
  </div>
);

export const KbdHint: React.FC<{ keys: string; dark?: boolean }> = ({ keys, dark = false }) => (
  <kbd
    className={`hidden sm:inline-flex items-center rounded-md border px-1.5 py-0.5 font-mono text-[10px] font-semibold leading-none ${
      dark
        ? 'border-white/25 bg-white/10 text-white/90'
        : 'border-mineral-outline bg-mineral-well text-mineral-muted'
    }`}
  >
    {keys}
  </kbd>
);

export const MetricWell: React.FC<{
  label: string;
  value: string | number;
  sub?: string;
  tone?: 'default' | 'success' | 'warning' | 'error' | 'billing' | 'purchase' | 'customer';
  className?: string;
}> = ({ label, value, sub, tone = 'default', className = '' }) => {
  const toneClasses: Record<string, string> = {
    default: 'bg-mineral-well border-mineral-outline text-mineral-ink',
    success: 'bg-mineral-success-bg/75 border-mineral-success/30 text-mineral-success',
    warning: 'bg-mineral-warning-bg/80 border-mineral-warning/35 text-mineral-warning',
    error: 'bg-mineral-error-bg/80 border-mineral-error/35 text-mineral-error',
    billing: 'bg-mineral-billing-bg border-mineral-billing-ink/25 text-mineral-billing-ink',
    purchase: 'bg-mineral-purchase-bg border-mineral-purchase-ink/25 text-mineral-purchase-ink',
    customer: 'bg-mineral-customer-bg border-mineral-customer-ink/25 text-mineral-customer-ink',
  };
  return (
    <div className={`rounded-xl border px-3.5 py-3 ${toneClasses[tone]} ${className}`}>
      <div className="text-[11px] font-bold uppercase tracking-wider opacity-80">{label}</div>
      <div className="mt-1 text-xl font-extrabold tabular-nums leading-tight">{value}</div>
      {sub ? <div className="mt-0.5 text-[11px] font-medium opacity-80">{sub}</div> : null}
    </div>
  );
};

export const StatusBadge: React.FC<{
  label: string;
  tone?: 'primary' | 'success' | 'warning' | 'error' | 'neutral' | 'billing' | 'purchase' | 'customer';
}> = ({ label, tone = 'neutral' }) => {
  const map: Record<string, string> = {
    primary: 'bg-mineral-primary-container text-mineral-on-primary-container border-mineral-primary/25',
    success: 'bg-mineral-success-bg text-mineral-success border-mineral-success/25',
    warning: 'bg-mineral-warning-bg text-mineral-warning border-mineral-warning/25',
    error: 'bg-mineral-error-bg text-mineral-error border-mineral-error/25',
    neutral: 'bg-mineral-surface-variant text-mineral-muted border-mineral-outline',
    billing: 'bg-mineral-billing-bg text-mineral-billing-ink border-mineral-billing-ink/20',
    purchase: 'bg-mineral-purchase-bg text-mineral-purchase-ink border-mineral-purchase-ink/20',
    customer: 'bg-mineral-customer-bg text-mineral-customer-ink border-mineral-customer-ink/20',
  };
  return (
    <span
      className={`inline-flex items-center gap-1 rounded-full border px-2.5 py-0.5 text-[11px] font-bold tracking-tight whitespace-nowrap ${map[tone]}`}
    >
      {label}
    </span>
  );
};

export const QtyStepperInput: React.FC<{
  value: number;
  onChange: (next: number) => void;
  min?: number;
  max?: number;
  onBelowMin?: () => void;
  allowNegative?: boolean;
  compact?: boolean;
  inputClassName?: string;
  ariaLabel?: string;
}> = ({
  value,
  onChange,
  min = 1,
  max,
  onBelowMin,
  allowNegative = false,
  compact = false,
  inputClassName = '',
  ariaLabel = 'Quantity',
}) => {
  const [draft, setDraft] = useState(String(value));
  const [focused, setFocused] = useState(false);

  useEffect(() => {
    if (!focused) {
      setDraft(String(value));
    }
  }, [value, focused]);

  const clampVal = (n: number) => {
    let v = Math.trunc(n);
    if (!allowNegative) v = Math.max(min, v);
    else if (min !== undefined) v = Math.max(min, v);
    if (max !== undefined) v = Math.min(max, v);
    return v;
  };

  const handleDecrement = () => {
    if (onBelowMin && value <= min) {
      onBelowMin();
      return;
    }
    const next = clampVal(value - 1);
    setDraft(String(next));
    onChange(next);
  };

  const handleIncrement = () => {
    const next = clampVal(value + 1);
    setDraft(String(next));
    onChange(next);
  };

  const btnSize = compact ? 'h-7 w-7' : 'h-9 w-8';

  return (
    <div className="inline-flex items-center gap-1">
      <button
        type="button"
        onClick={handleDecrement}
        aria-label={`Decrease ${ariaLabel}`}
        className={`flex ${btnSize} shrink-0 items-center justify-center rounded-lg border border-mineral-outline bg-white text-mineral-ink transition hover:bg-mineral-well active:scale-95`}
      >
        <Minus className="h-3.5 w-3.5" />
      </button>
      <input
        type="text"
        inputMode={allowNegative ? 'text' : 'numeric'}
        aria-label={ariaLabel}
        value={draft}
        onFocus={(e) => {
          setFocused(true);
          e.currentTarget.select();
        }}
        onChange={(e) => {
          const raw = e.target.value;
          const pattern = allowNegative ? /^-?\d*$/ : /^\d*$/;
          if (!pattern.test(raw)) return;
          setDraft(raw);
          if (raw === '' || raw === '-') return;
          const parsed = parseInt(raw, 10);
          if (!Number.isFinite(parsed)) return;
          if (max !== undefined && parsed > max) {
            setDraft(String(max));
            onChange(max);
            return;
          }
          if (allowNegative || parsed >= min) {
            onChange(max !== undefined ? Math.min(max, parsed) : parsed);
          }
        }}
        onBlur={() => {
          setFocused(false);
          if (draft === '' || draft === '-') {
            const fallback = allowNegative ? 0 : min;
            setDraft(String(fallback));
            onChange(fallback);
            return;
          }
          const parsed = parseInt(draft, 10);
          if (!Number.isFinite(parsed)) {
            const fallback = allowNegative ? 0 : min;
            setDraft(String(fallback));
            onChange(fallback);
            return;
          }
          const clamped = clampVal(parsed);
          setDraft(String(clamped));
          onChange(clamped);
        }}
        className={
          inputClassName ||
          `rounded-lg border border-mineral-outline bg-white text-center font-bold tabular-nums text-mineral-ink focus:border-mineral-primary focus:outline-none focus:ring-2 focus:ring-mineral-primary/20 ${
            compact ? 'w-12 py-1 text-xs' : 'w-16 py-2 text-sm'
          }`
        }
      />
      <button
        type="button"
        onClick={handleIncrement}
        aria-label={`Increase ${ariaLabel}`}
        className={`flex ${btnSize} shrink-0 items-center justify-center rounded-lg border border-mineral-outline bg-white text-mineral-ink transition hover:bg-mineral-well active:scale-95`}
      >
        <Plus className="h-3.5 w-3.5" />
      </button>
    </div>
  );
};

export const Modal: React.FC<{
  open: boolean;
  onClose: () => void;
  title: string;
  subtitle?: string;
  maxWidth?: string;
  children: React.ReactNode;
}> = ({ open, onClose, title, subtitle, maxWidth = 'max-w-xl', children }) => {
  if (!open) return null;
  return createPortal(
    <div
      className="fixed inset-0 z-[70] flex items-center justify-center bg-black/55 p-4 backdrop-blur-[2px] no-print"
      onClick={onClose}
    >
      <div
        className={`w-full ${maxWidth} max-h-[90vh] overflow-y-auto rounded-2xl border border-mineral-outline bg-white shadow-2xl`}
        onClick={(e) => e.stopPropagation()}
      >
        <div className="sticky top-0 z-10 flex items-start justify-between gap-4 border-b border-mineral-outline-subtle bg-white px-5 py-4">
          <div>
            <h3 className="text-base font-extrabold text-mineral-ink">{title}</h3>
            {subtitle ? <p className="mt-0.5 text-xs text-mineral-muted">{subtitle}</p> : null}
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close dialog"
            className="flex h-9 w-9 items-center justify-center rounded-xl border border-mineral-outline bg-mineral-well text-mineral-ink hover:bg-mineral-surface-variant"
          >
            <X className="h-4 w-4" />
          </button>
        </div>
        <div className="p-5">{children}</div>
      </div>
    </div>,
    document.body,
  );
};

export const SafeImageThumbnail: React.FC<{
  base64?: string | null;
  alt: string;
  className?: string;
  onZoom?: (src: string) => void;
}> = ({ base64, alt, className = 'h-32 w-auto rounded-xl border border-mineral-outline object-cover', onZoom }) => {
  const safeSrc = safeImageDataUrl(base64);
  if (!safeSrc) return null;
  return (
    <div className="group relative inline-block">
      <img src={safeSrc} alt={alt} className={className} loading="lazy" />
      {onZoom ? (
        <button
          type="button"
          onClick={() => onZoom(safeSrc)}
          className="absolute bottom-2 right-2 flex items-center gap-1 rounded-lg bg-black/70 px-2 py-1 text-[11px] font-semibold text-white opacity-90 transition hover:bg-black"
        >
          <ZoomIn className="h-3.5 w-3.5" />
          Zoom
        </button>
      ) : null}
    </div>
  );
};

export const ImageLightbox: React.FC<{
  src: string | null;
  onClose: () => void;
}> = ({ src, onClose }) => {
  if (!src) return null;
  return createPortal(
    <div
      className="fixed inset-0 z-[80] flex items-center justify-center bg-black/85 p-4 no-print"
      onClick={onClose}
    >
      <button
        type="button"
        onClick={onClose}
        aria-label="Close full image"
        className="absolute right-4 top-4 flex h-10 w-10 items-center justify-center rounded-full bg-white/15 text-white hover:bg-white/25"
      >
        <X className="h-5 w-5" />
      </button>
      <img
        src={src}
        alt="Full preview"
        className="max-h-[90vh] max-w-[92vw] rounded-xl border border-white/20 bg-white object-contain shadow-2xl"
        onClick={(e) => e.stopPropagation()}
      />
    </div>,
    document.body,
  );
};

export const ToastBanner: React.FC<{
  error?: string | null;
  success?: string | null;
  onDismiss: () => void;
}> = ({ error, success, onDismiss }) => {
  if (!error && !success) return null;
  const isErr = Boolean(error);
  return createPortal(
    <div className="fixed bottom-5 right-5 z-[90] max-w-md no-print">
      <div
        className={`flex items-start gap-3 rounded-2xl border px-4 py-3 shadow-xl ${
          isErr
            ? 'border-mineral-error/40 bg-mineral-error-bg text-mineral-error'
            : 'border-mineral-success/40 bg-mineral-success-bg text-mineral-success'
        }`}
      >
        {isErr ? <AlertCircle className="mt-0.5 h-5 w-5 shrink-0" /> : <CheckCircle2 className="mt-0.5 h-5 w-5 shrink-0" />}
        <div className="flex-1 text-sm font-semibold">{error || success}</div>
        <button type="button" onClick={onDismiss} aria-label="Dismiss alert" className="opacity-70 hover:opacity-100">
          <X className="h-4 w-4" />
        </button>
      </div>
    </div>,
    document.body,
  );
};

export const inputClass =
  'w-full rounded-xl border border-mineral-outline bg-white px-3.5 py-2.5 text-sm text-mineral-ink placeholder:text-mineral-muted/60 focus:border-mineral-primary focus:outline-none focus:ring-2 focus:ring-mineral-primary/20';

export const labelClass = 'block text-[11px] font-bold uppercase tracking-wide text-mineral-muted mb-1';

export const primaryBtnClass =
  'inline-flex items-center justify-center gap-2 rounded-xl bg-mineral-primary px-4 py-2.5 text-sm font-bold text-white shadow-sm transition hover:bg-mineral-primary-dark disabled:cursor-not-allowed disabled:opacity-50';

export const secondaryBtnClass =
  'inline-flex items-center justify-center gap-2 rounded-xl border border-mineral-outline bg-white px-3.5 py-2 text-sm font-semibold text-mineral-ink transition hover:bg-mineral-well hover:border-mineral-outline-strong disabled:cursor-not-allowed disabled:opacity-50';

export const tableHeadRowClass =
  'border-b border-mineral-outline bg-mineral-well/90 text-left text-[11px] font-extrabold uppercase tracking-wider text-mineral-muted';

export const tableBodyRowClass =
  'border-b border-mineral-outline-subtle transition hover:bg-mineral-well/55';
