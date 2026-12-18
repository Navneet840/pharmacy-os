import React, { useEffect, useState } from 'react';
import { createPortal } from 'react-dom';
import { Download, Loader2, Printer, Share2, X, QrCode, IndianRupee } from 'lucide-react';
import {
  buildUpiPaymentUri,
  downloadTaxInvoicePdf,
  formatMonthYear,
  generateQrDataUrl,
  numberToIndianWords,
  shareTaxInvoicePdf,
  type NormalizedInvoice,
} from '../lib/invoicePdf';
import { formatDate, formatINR } from '../lib/security';
import { primaryBtnClass, secondaryBtnClass } from './UiPrimitives';

interface TaxInvoiceModalProps {
  invoice: NormalizedInvoice | null;
  onClose: () => void;
  onNotify?: (msg: string, isError?: boolean) => void;
  onSettleInvoice?: (invoice: NormalizedInvoice) => void;
}

const fmtAmt = (n: number) =>
  n.toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 });

export const TaxInvoiceModal: React.FC<TaxInvoiceModalProps> = ({
  invoice,
  onClose,
  onNotify,
  onSettleInvoice,
}) => {
  const [qrUrl, setQrUrl] = useState('');
  const [downloading, setDownloading] = useState(false);
  const [sharing, setSharing] = useState(false);

  useEffect(() => {
    if (!invoice) {
      document.body.classList.remove('printing-tax-invoice');
      setQrUrl('');
      return;
    }
    document.body.classList.add('printing-tax-invoice');
    const upi = buildUpiPaymentUri(
      invoice.upiId,
      invoice.storeName,
      invoice.upiPayableAmount,
      invoice.invoiceNumber,
    );
    if (!upi) {
      setQrUrl('');
    } else {
      generateQrDataUrl(upi).then(setQrUrl);
    }

    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose();
    };
    window.addEventListener('keydown', onKeyDown);
    return () => {
      window.removeEventListener('keydown', onKeyDown);
      document.body.classList.remove('printing-tax-invoice');
    };
  }, [invoice, onClose]);

  if (!invoice) return null;

  const handleDownload = async () => {
    if (downloading) return;
    setDownloading(true);
    try {
      const fileName = await downloadTaxInvoicePdf(invoice);
      onNotify?.(`Downloaded ${fileName}`);
    } catch {
      onNotify?.('Failed to generate PDF.', true);
    } finally {
      setDownloading(false);
    }
  };

  const handleShare = async () => {
    if (sharing) return;
    setSharing(true);
    try {
      const outcome = await shareTaxInvoicePdf(invoice);
      if (outcome === 'SHARED_FILE') {
        onNotify?.('Invoice PDF shared.');
      } else if (outcome === 'SHARED_TEXT') {
        onNotify?.('Shared invoice summary and downloaded PDF.');
      } else {
        onNotify?.('PDF downloaded and invoice summary copied to clipboard.');
      }
    } catch (err) {
      if ((err as { name?: string })?.name !== 'AbortError') {
        onNotify?.('Could not share invoice.', true);
      }
    } finally {
      setSharing(false);
    }
  };

  const handlePrint = () => {
    window.print();
  };

  const termsLines = invoice.invoiceTerms
    .split(/\r?\n/)
    .map((l) => l.trim())
    .filter(Boolean);

  return createPortal(
    <div className="invoice-print-shell fixed inset-0 z-50 flex items-start justify-center overflow-y-auto bg-black/55 p-3 sm:p-6 backdrop-blur-[2px]">
      <div className="invoice-print-paper w-full max-w-4xl rounded-2xl bg-white shadow-2xl border border-mineral-outline overflow-hidden my-2">
        {/* Sticky Top Action Bar */}
        <div className="no-print sticky top-0 z-20 flex flex-wrap items-center justify-between gap-2 border-b border-mineral-outline bg-mineral-well/95 px-4 py-3 backdrop-blur-sm">
          <div>
            <div className="text-sm font-extrabold text-mineral-ink">
              {invoice.titleBadge} • <span className="font-mono text-mineral-primary">{invoice.invoiceNumber}</span>
            </div>
            <div className="text-[11px] text-mineral-muted">
              {invoice.partyName} • {formatINR(invoice.totalAmount)}
              {invoice.outstanding > 0 ? ` • Due ${formatINR(invoice.outstanding)}` : ' • Settled'}
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            {invoice.outstanding > 0.01 && onSettleInvoice ? (
              <button
                type="button"
                onClick={() => onSettleInvoice(invoice)}
                className="inline-flex items-center gap-1.5 rounded-xl bg-amber-600 px-3.5 py-2 text-xs font-extrabold text-white shadow-sm transition hover:bg-amber-700"
              >
                <IndianRupee className="h-3.5 w-3.5" />
                {invoice.kind === 'SALE'
                  ? `Collect Due ${formatINR(invoice.outstanding)}`
                  : `Pay Udhar ${formatINR(invoice.outstanding)}`}
              </button>
            ) : null}
            <button type="button" onClick={handleDownload} disabled={downloading} className={primaryBtnClass}>
              {downloading ? <Loader2 className="h-4 w-4 animate-spin" /> : <Download className="h-4 w-4" />}
              Download PDF
            </button>
            <button type="button" onClick={handleShare} disabled={sharing} className={secondaryBtnClass}>
              {sharing ? <Loader2 className="h-4 w-4 animate-spin" /> : <Share2 className="h-4 w-4 text-mineral-primary" />}
              Share
            </button>
            <button type="button" onClick={handlePrint} className={secondaryBtnClass}>
              <Printer className="h-4 w-4 text-mineral-primary" />
              Print
            </button>
            <button
              type="button"
              onClick={onClose}
              aria-label="Close invoice"
              className="inline-flex h-9 w-9 items-center justify-center rounded-xl border border-mineral-outline bg-white text-mineral-ink hover:bg-mineral-well"
            >
              <X className="h-4 w-4" />
            </button>
          </div>
        </div>

        {/* Clinical Green Bordered Tax Invoice Sheet (Modeled after MediCare Wholesale Template) */}
        <div className="p-4 sm:p-6 bg-white text-[#101915] text-[12px] leading-snug">
          {/* Header Row */}
          <div className="flex flex-wrap items-start justify-between gap-4 pb-3">
            <div className="flex items-start gap-3">
              <div className="flex h-12 w-12 shrink-0 items-center justify-center rounded-xl bg-[#2D6A2E] text-white shadow-sm">
                <svg viewBox="0 0 24 24" className="h-8 w-8 fill-current" aria-hidden="true">
                  <path d="M9 3h6v6h6v6h-6v6H9v-6H3V9h6V3z" />
                </svg>
              </div>
              <div>
                <h1 className="text-xl sm:text-2xl font-black tracking-tight text-[#2D6A2E]">
                  {invoice.storeName}
                </h1>
                {invoice.storeLegalName && invoice.storeLegalName !== invoice.storeName ? (
                  <div className="text-[11px] font-semibold text-[#475569]">{invoice.storeLegalName}</div>
                ) : null}
                <div className="mt-0.5 flex flex-wrap items-center gap-x-3 gap-y-0.5 text-[11px] text-[#334155]">
                  {invoice.storeAddress ? <span>{invoice.storeAddress}</span> : null}
                  {invoice.storePhone ? <span>Ph: {invoice.storePhone}</span> : null}
                </div>
              </div>
            </div>

            <div className="text-right">
              <span
                className={`inline-block rounded-md border px-2.5 py-1 text-[11px] font-extrabold uppercase tracking-wide ${
                  invoice.paymentStatus === 'PAID'
                    ? 'border-[#2D6A2E]/30 bg-[#F0F7F1] text-[#2D6A2E]'
                    : invoice.paymentStatus === 'PARTIAL'
                      ? 'border-amber-300 bg-amber-50 text-amber-800'
                      : 'border-red-300 bg-red-50 text-red-700'
                }`}
              >
                {invoice.paymentStatus === 'PAID'
                  ? 'PAID'
                  : invoice.paymentStatus === 'PARTIAL'
                    ? `PARTIAL • DUE ${formatINR(invoice.outstanding)}`
                    : `CREDIT / UDHAR • DUE ${formatINR(invoice.outstanding)}`}
              </span>
              {invoice.storeEmail ? (
                <div className="mt-1 text-[11px] text-[#475569]">{invoice.storeEmail}</div>
              ) : null}
            </div>
          </div>

          {/* Double Divider + Store Tagline */}
          <div className="border-y-2 border-[#2D6A2E] py-1 text-center text-[11px] font-semibold italic text-[#1E293B]">
            {invoice.storeTagline}
          </div>

          {/* TAX INVOICE Banner Box */}
          <div className="mt-2 border border-[#2D6A2E]">
            <div className="grid sm:grid-cols-3 items-center gap-2 bg-[#F0F7F1] px-3 py-1.5 border-b border-[#2D6A2E]">
              <div className="text-[11px] font-bold text-[#101915]">
                <div>GSTIN : {invoice.storeGstin || '—'}</div>
                {invoice.storeDlNo ? <div>DL No : {invoice.storeDlNo}</div> : null}
              </div>
              <div className="text-center text-base font-black tracking-wide text-[#2D6A2E]">
                {invoice.titleBadge}
              </div>
              <div className="sm:text-right text-[11px] font-extrabold tracking-wide text-[#101915]">
                {invoice.copyLabel}
              </div>
            </div>

            {/* Party Details & Invoice Metadata Grid */}
            <div className="grid sm:grid-cols-12">
              <div className="sm:col-span-6 border-b sm:border-b-0 sm:border-r border-[#2D6A2E]">
                <div className="border-b border-[#2D6A2E] bg-[#F0F7F1]/70 px-3 py-1 text-center text-[11px] font-extrabold text-[#101915]">
                  {invoice.partyHeading}
                </div>
                <div className="p-2.5 grid grid-cols-[100px_1fr] gap-y-1 text-[11px]">
                  <span className="font-bold text-[#475569]">M/S</span>
                  <span className="font-extrabold text-[#101915]">{invoice.partyName}</span>

                  {invoice.partyContactPerson ? (
                    <>
                      <span className="font-bold text-[#475569]">C.Person</span>
                      <span>{invoice.partyContactPerson}</span>
                    </>
                  ) : null}

                  {invoice.partyAddress ? (
                    <>
                      <span className="font-bold text-[#475569]">Address</span>
                      <span>{invoice.partyAddress}</span>
                    </>
                  ) : null}

                  {invoice.partyPhone ? (
                    <>
                      <span className="font-bold text-[#475569]">Phone</span>
                      <span>{invoice.partyPhone}</span>
                    </>
                  ) : null}

                  {invoice.partyGstin ? (
                    <>
                      <span className="font-bold text-[#475569]">GSTIN</span>
                      <span className="font-mono font-semibold">{invoice.partyGstin}</span>
                    </>
                  ) : null}

                  {invoice.partyDlNo ? (
                    <>
                      <span className="font-bold text-[#475569]">DL No.</span>
                      <span className="font-mono font-semibold">{invoice.partyDlNo}</span>
                    </>
                  ) : null}

                  {invoice.placeOfSupply ? (
                    <>
                      <span className="font-bold text-[#475569]">Place of Supply</span>
                      <span>{invoice.placeOfSupply}</span>
                    </>
                  ) : null}
                </div>
              </div>

              <div className="sm:col-span-6">
                <div className="border-b border-[#2D6A2E] bg-[#F0F7F1]/70 px-3 py-1 text-center text-[11px] font-extrabold text-[#101915]">
                  Invoice Details
                </div>
                <div className="p-2.5 grid grid-cols-2 gap-y-1.5 text-[11px]">
                  <div>
                    <span className="text-[#475569] font-semibold">Invoice No.: </span>
                    <span className="font-mono font-extrabold text-[#101915]">{invoice.invoiceNumber}</span>
                  </div>
                  <div className="text-right">
                    <span className="text-[#475569] font-semibold">Invoice Date: </span>
                    <span className="font-bold text-[#101915]">{formatDate(invoice.invoiceDateMs)}</span>
                  </div>
                  <div>
                    <span className="text-[#475569] font-semibold">Payment Mode: </span>
                    <span className="font-bold text-[#101915]">{invoice.paymentMethod}</span>
                  </div>
                  <div className="text-right">
                    <span className="text-[#475569] font-semibold">Tax Mode: </span>
                    <span className="font-bold text-[#101915]">
                      {invoice.taxType === 'INTER_STATE'
                        ? 'IGST'
                        : invoice.taxType === 'NO_GST'
                          ? 'Non-GST'
                          : 'CGST + SGST'}
                    </span>
                  </div>
                  <div>
                    <span className="text-[#475569] font-semibold">Paid: </span>
                    <span className="font-bold text-[#2D6A2E] tabular-nums">{formatINR(invoice.amountPaid)}</span>
                  </div>
                  <div className="text-right">
                    <span className="text-[#475569] font-semibold">Balance Due: </span>
                    <span
                      className={`font-extrabold tabular-nums ${
                        invoice.outstanding > 0 ? 'text-red-700' : 'text-[#2D6A2E]'
                      }`}
                    >
                      {formatINR(invoice.outstanding)}
                    </span>
                  </div>
                </div>
              </div>
            </div>
          </div>

          {/* Itemized Product Grid */}
          <div className="mt-2 overflow-x-auto border border-[#2D6A2E]">
            <table className="w-full border-collapse text-[11px]">
              <thead>
                <tr className="bg-[#F0F7F1] text-[#2D6A2E] font-extrabold border-b border-[#2D6A2E]">
                  <th className="border-r border-[#2D6A2E] px-1.5 py-2 text-center w-9">Sr. No.</th>
                  <th className="border-r border-[#2D6A2E] px-2 py-2 text-left">Name of Product</th>
                  <th className="border-r border-[#2D6A2E] px-1.5 py-2 text-center">Batch No</th>
                  <th className="border-r border-[#2D6A2E] px-1.5 py-2 text-center">MFG Date</th>
                  <th className="border-r border-[#2D6A2E] px-1.5 py-2 text-center">Expiry Date</th>
                  <th className="border-r border-[#2D6A2E] px-1.5 py-2 text-center">HSN / SAC</th>
                  <th className="border-r border-[#2D6A2E] px-1.5 py-2 text-center">Qty</th>
                  <th className="border-r border-[#2D6A2E] px-1.5 py-2 text-right">MRP</th>
                  <th className="border-r border-[#2D6A2E] px-1.5 py-2 text-right">Rate</th>
                  <th className="border-r border-[#2D6A2E] px-1.5 py-2 text-right">Disc. (%)</th>
                  <th className="px-2 py-2 text-right">Taxable Value</th>
                </tr>
              </thead>
              <tbody>
                {invoice.items.map((it) => (
                  <tr key={`${it.srNo}-${it.productName}-${it.batchNumber}`} className="border-b border-[#2D6A2E]/35">
                    <td className="border-r border-[#2D6A2E] px-1.5 py-1.5 text-center tabular-nums">{it.srNo}</td>
                    <td className="border-r border-[#2D6A2E] px-2 py-1.5 font-bold text-[#101915]">
                      <div>{it.productName}</div>
                      {invoice.taxType !== 'NO_GST' ? (
                        <div className="text-[10px] font-normal text-[#475569]">GST {it.gstRate}%</div>
                      ) : null}
                    </td>
                    <td className="border-r border-[#2D6A2E] px-1.5 py-1.5 text-center font-mono">{it.batchNumber}</td>
                    <td className="border-r border-[#2D6A2E] px-1.5 py-1.5 text-center">{formatMonthYear(it.mfgDate)}</td>
                    <td className="border-r border-[#2D6A2E] px-1.5 py-1.5 text-center">{formatMonthYear(it.expiryDate)}</td>
                    <td className="border-r border-[#2D6A2E] px-1.5 py-1.5 text-center font-mono">{it.hsnCode}</td>
                    <td className="border-r border-[#2D6A2E] px-1.5 py-1.5 text-center tabular-nums font-semibold">
                      {it.quantity} {it.unit ? it.unit.slice(0, 6) : ''}
                    </td>
                    <td className="border-r border-[#2D6A2E] px-1.5 py-1.5 text-right tabular-nums">{fmtAmt(it.mrp)}</td>
                    <td className="border-r border-[#2D6A2E] px-1.5 py-1.5 text-right tabular-nums">{fmtAmt(it.rate)}</td>
                    <td className="border-r border-[#2D6A2E] px-1.5 py-1.5 text-right tabular-nums">
                      {it.discountPercent > 0 ? `${it.discountPercent.toFixed(1)}%` : '—'}
                    </td>
                    <td className="px-2 py-1.5 text-right font-semibold tabular-nums">{fmtAmt(it.taxableAmount)}</td>
                  </tr>
                ))}

                {/* Tax Subtotal Row */}
                {invoice.taxType !== 'NO_GST' ? (
                  <tr className="border-b border-[#2D6A2E] bg-[#F0F7F1]/35">
                    <td className="border-r border-[#2D6A2E]" />
                    <td className="border-r border-[#2D6A2E] px-2 py-2 text-right font-bold text-[#101915]">
                      {invoice.taxType === 'INTER_STATE' ? 'IGST Output / Input Tax' : 'CGST + SGST Output / Input'}
                    </td>
                    <td colSpan={8} className="border-r border-[#2D6A2E] px-2 py-2 text-right text-[#475569]">
                      {invoice.taxType === 'INTER_STATE'
                        ? `IGST: ${fmtAmt(invoice.igstAmount)}`
                        : `CGST: ${fmtAmt(invoice.cgstAmount)}  +  SGST: ${fmtAmt(invoice.sgstAmount)}`}
                    </td>
                    <td className="px-2 py-2 text-right font-bold tabular-nums">
                      <div>{fmtAmt(invoice.taxableAmount)}</div>
                      <div>{fmtAmt(invoice.totalTax)}</div>
                    </td>
                  </tr>
                ) : null}

                {/* Total Row */}
                <tr className="bg-[#F0F7F1] font-extrabold text-[#101915]">
                  <td colSpan={6} className="border-r border-[#2D6A2E] px-2 py-2 text-right">
                    Total
                  </td>
                  <td className="border-r border-[#2D6A2E] px-1.5 py-2 text-center tabular-nums">{invoice.totalQty}</td>
                  <td colSpan={2} className="border-r border-[#2D6A2E]" />
                  <td className="border-r border-[#2D6A2E] px-1.5 py-2 text-right tabular-nums">
                    {invoice.totalDiscount > 0 ? fmtAmt(invoice.totalDiscount) : '0.00'}
                  </td>
                  <td className="px-2 py-2 text-right text-sm font-black text-[#2D6A2E] tabular-nums">
                    {formatINR(invoice.totalAmount)}
                  </td>
                </tr>
              </tbody>
            </table>

            {/* Total in Words */}
            <div className="border-t border-[#2D6A2E] px-3 py-2 flex items-start justify-between gap-2">
              <div>
                <div className="text-[10px] font-semibold text-[#475569]">Total in words</div>
                <div className="text-[11px] font-extrabold tracking-wide text-[#101915]">
                  {numberToIndianWords(invoice.totalAmount)}
                </div>
              </div>
              <span className="text-[10px] font-bold text-[#475569]">(E &amp; O.E.)</span>
            </div>
          </div>

          {/* HSN / SAC Tax Summary Table */}
          {invoice.hsnRows.length > 0 ? (
            <div className="mt-2 overflow-x-auto border border-[#2D6A2E]">
              <table className="w-full border-collapse text-[11px]">
                <thead>
                  <tr className="bg-[#F0F7F1] text-[#2D6A2E] font-extrabold border-b border-[#2D6A2E]">
                    <th className="border-r border-[#2D6A2E] px-2 py-1.5 text-left">HSN / SAC</th>
                    <th className="border-r border-[#2D6A2E] px-2 py-1.5 text-right">Taxable Value</th>
                    {invoice.taxType === 'INTER_STATE' ? (
                      <>
                        <th className="border-r border-[#2D6A2E] px-2 py-1.5 text-right">IGST %</th>
                        <th className="border-r border-[#2D6A2E] px-2 py-1.5 text-right">IGST Amount</th>
                      </>
                    ) : (
                      <>
                        <th className="border-r border-[#2D6A2E] px-2 py-1.5 text-right">CGST</th>
                        <th className="border-r border-[#2D6A2E] px-2 py-1.5 text-right">SGST</th>
                      </>
                    )}
                    <th className="px-2 py-1.5 text-right">Total Tax</th>
                  </tr>
                </thead>
                <tbody>
                  {invoice.hsnRows.map((hr) => (
                    <tr key={`${hr.hsnCode}-${hr.gstRate}`} className="border-b border-[#2D6A2E]/40">
                      <td className="border-r border-[#2D6A2E] px-2 py-1 font-mono font-semibold">
                        {hr.hsnCode} <span className="font-sans font-normal text-[#475569]">— {hr.description}</span>
                      </td>
                      <td className="border-r border-[#2D6A2E] px-2 py-1 text-right tabular-nums">
                        {fmtAmt(hr.taxableAmount)}
                      </td>
                      {invoice.taxType === 'INTER_STATE' ? (
                        <>
                          <td className="border-r border-[#2D6A2E] px-2 py-1 text-right tabular-nums">
                            {hr.gstRate.toFixed(2)}%
                          </td>
                          <td className="border-r border-[#2D6A2E] px-2 py-1 text-right tabular-nums">
                            {fmtAmt(hr.igstAmount)}
                          </td>
                        </>
                      ) : (
                        <>
                          <td className="border-r border-[#2D6A2E] px-2 py-1 text-right tabular-nums">
                            {(hr.gstRate / 2).toFixed(1)}% ({fmtAmt(hr.cgstAmount)})
                          </td>
                          <td className="border-r border-[#2D6A2E] px-2 py-1 text-right tabular-nums">
                            {(hr.gstRate / 2).toFixed(1)}% ({fmtAmt(hr.sgstAmount)})
                          </td>
                        </>
                      )}
                      <td className="px-2 py-1 text-right font-bold tabular-nums">{fmtAmt(hr.taxAmount)}</td>
                    </tr>
                  ))}
                  <tr className="bg-[#F0F7F1]/60 font-bold">
                    <td className="border-r border-[#2D6A2E] px-2 py-1 text-right">Total</td>
                    <td className="border-r border-[#2D6A2E] px-2 py-1 text-right tabular-nums">
                      {fmtAmt(invoice.taxableAmount)}
                    </td>
                    {invoice.taxType === 'INTER_STATE' ? (
                      <>
                        <td className="border-r border-[#2D6A2E]" />
                        <td className="border-r border-[#2D6A2E] px-2 py-1 text-right tabular-nums">
                          {fmtAmt(invoice.igstAmount)}
                        </td>
                      </>
                    ) : (
                      <>
                        <td className="border-r border-[#2D6A2E] px-2 py-1 text-right tabular-nums">
                          {fmtAmt(invoice.cgstAmount)}
                        </td>
                        <td className="border-r border-[#2D6A2E] px-2 py-1 text-right tabular-nums">
                          {fmtAmt(invoice.sgstAmount)}
                        </td>
                      </>
                    )}
                    <td className="px-2 py-1 text-right font-extrabold tabular-nums">{fmtAmt(invoice.totalTax)}</td>
                  </tr>
                </tbody>
              </table>
              <div className="border-t border-[#2D6A2E] px-3 py-1.5 text-[11px] font-bold">
                <span className="text-[#475569] font-semibold">Total Tax in words: </span>
                {numberToIndianWords(invoice.totalTax)}
              </div>
            </div>
          ) : null}

          {/* Bank Details + UPI QR + Terms + Signatory Grid */}
          <div className="mt-2 grid sm:grid-cols-12 border border-[#2D6A2E]">
            {/* Left 7 cols: Bank Details + QR + Terms */}
            <div className="sm:col-span-7 border-b sm:border-b-0 sm:border-r border-[#2D6A2E] flex flex-col justify-between">
              <div>
                <div className="border-b border-[#2D6A2E] bg-[#F0F7F1] px-3 py-1 text-center text-[11px] font-extrabold">
                  Bank Details
                </div>
                <div className="p-3 flex flex-wrap items-center justify-between gap-3">
                  <div className="grid grid-cols-[88px_1fr] gap-y-1 text-[11px] min-w-[200px]">
                    <span className="font-bold text-[#475569]">Name</span>
                    <span className="font-semibold">{invoice.bankName || '—'}</span>
                    <span className="font-bold text-[#475569]">Branch</span>
                    <span>{invoice.bankBranch || '—'}</span>
                    <span className="font-bold text-[#475569]">Acc. Number</span>
                    <span className="font-mono font-semibold">{invoice.bankAccountNumber || '—'}</span>
                    <span className="font-bold text-[#475569]">IFSC</span>
                    <span className="font-mono font-semibold">{invoice.bankIfsc || '—'}</span>
                    <span className="font-bold text-[#475569]">UPI ID</span>
                    <span className="font-mono font-semibold text-[#2D6A2E]">{invoice.upiId || '—'}</span>
                  </div>

                  {qrUrl ? (
                    <div className="flex flex-col items-center">
                      <img src={qrUrl} alt="Pay using UPI QR" className="h-24 w-24 rounded-md border border-[#2D6A2E]/30 p-0.5 bg-white" />
                      <span className="mt-1 text-[10px] font-extrabold text-[#101915]">Pay using UPI</span>
                    </div>
                  ) : (
                    <div className="flex flex-col items-center justify-center rounded-lg border border-dashed border-[#2D6A2E]/40 bg-[#F0F7F1]/40 px-3 py-4 text-center text-[10px] text-[#475569]">
                      <QrCode className="h-5 w-5 text-[#2D6A2E] mb-1" />
                      Add UPI ID in Settings<br />for live QR payment
                    </div>
                  )}
                </div>
              </div>

              <div>
                <div className="border-y border-[#2D6A2E] bg-[#F0F7F1] px-3 py-1 text-center text-[11px] font-extrabold">
                  Terms and Conditions
                </div>
                <div className="p-2.5 text-[10.5px] text-[#334155] space-y-0.5 min-h-[60px]">
                  {termsLines.map((line, i) => (
                    <div key={i}>{line}</div>
                  ))}
                </div>
                <div className="border-t border-[#2D6A2E] px-3 py-2 text-[11px] font-bold">
                  Customer Signature
                </div>
              </div>
            </div>

            {/* Right 5 cols: Certification + Authorised Signatory */}
            <div className="sm:col-span-5 flex flex-col justify-between text-center">
              <div className="border-b border-[#2D6A2E] bg-[#F0F7F1] px-3 py-1 text-[10px] font-bold">
                Certified that the particulars given above are true and correct.
              </div>
              <div className="px-4 py-6 flex-1 flex flex-col justify-between items-center">
                <div className="text-sm font-black text-[#101915]">For {invoice.storeName}</div>
                <div className="h-14" />
              </div>
              <div className="border-t border-[#2D6A2E] px-3 py-2 text-[11px] font-bold">
                Authorised Signatory
              </div>
            </div>
          </div>

          <div className="mt-2.5 text-[11px] text-[#334155]">
            Thanks for your business! We look forward to working with you again soon.
          </div>
        </div>
      </div>
    </div>,
    document.body,
  );
};
