import React, { useEffect, useRef, useState } from 'react';
import { ImagePlus, Send, CheckCircle2, Clock, X, Loader2, Trash2 } from 'lucide-react';
import { compressImageFileToBase64, formatDateTime, friendlyErrorMessage } from '../lib/security';
import type { SupportMessage, SupportThread } from '../types/models';
import {
  MineralCard,
  SafeImageThumbnail,
  StatusBadge,
  primaryBtnClass,
  secondaryBtnClass,
} from './UiPrimitives';

interface SupportChatPanelProps {
  viewerRole: 'STORE' | 'ADMIN';
  thread: SupportThread | null;
  messages: SupportMessage[];
  storeName: string;
  onSend: (text: string, imageBase64: string) => Promise<void>;
  onToggleStatus?: (newStatus: 'OPEN' | 'RESOLVED') => Promise<void>;
  onDeleteMessagePhoto?: (messageId: string) => Promise<void>;
  onClearThreadPhotos?: () => Promise<void>;
  onZoomImage: (src: string) => void;
}

export const SupportChatPanel: React.FC<SupportChatPanelProps> = ({
  viewerRole,
  thread,
  messages,
  storeName,
  onSend,
  onToggleStatus,
  onDeleteMessagePhoto,
  onClearThreadPhotos,
  onZoomImage,
}) => {
  const hasAnyPhotos = messages.some((m) => Boolean(m.imageBase64));
  const [text, setText] = useState('');
  const [imageBase64, setImageBase64] = useState('');
  const [sending, setSending] = useState(false);
  const [compError, setCompError] = useState<string | null>(null);
  const bottomRef = useRef<HTMLDivElement | null>(null);
  const fileRef = useRef<HTMLInputElement | null>(null);

  useEffect(() => {
    bottomRef.current?.scrollIntoView({ behavior: 'smooth' });
  }, [messages.length]);

  const handleFilePick = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file) return;
    setCompError(null);
    try {
      const b64 = await compressImageFileToBase64(file, 660_000);
      setImageBase64(b64);
    } catch (err) {
      setCompError(friendlyErrorMessage(err, 'Failed to process screenshot.'));
    }
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if ((!text.trim() && !imageBase64) || sending) return;
    setSending(true);
    setCompError(null);
    try {
      await onSend(text.trim(), imageBase64);
      setText('');
      setImageBase64('');
    } catch (err) {
      setCompError(friendlyErrorMessage(err, 'Failed to send message.'));
    } finally {
      setSending(false);
    }
  };

  const isResolved = thread?.status === 'RESOLVED';

  return (
    <MineralCard className="flex flex-col h-[620px] overflow-hidden">
      {/* Chat Header */}
      <div className="flex flex-wrap items-center justify-between gap-3 border-b border-mineral-outline-subtle bg-mineral-well px-5 py-3.5">
        <div>
          <div className="flex items-center gap-2">
            <h3 className="text-sm font-extrabold text-mineral-ink">
              {viewerRole === 'ADMIN' ? storeName : 'PharmacyOS Support Desk'}
            </h3>
            <StatusBadge
              label={isResolved ? 'RESOLVED' : 'OPEN'}
              tone={isResolved ? 'success' : 'warning'}
            />
          </div>
          <p className="mt-0.5 text-xs text-mineral-muted">
            {viewerRole === 'ADMIN'
              ? `${thread?.ownerEmail || 'Store owner'} • Replies notify store immediately`
              : 'Send billing/app questions or attach a screenshot — Admin replies in real time'}
          </p>
        </div>

        {viewerRole === 'ADMIN' ? (
          <div className="flex flex-wrap items-center gap-2">
            {onClearThreadPhotos && hasAnyPhotos ? (
              <button
                type="button"
                onClick={async () => {
                  if (!window.confirm('Permanently delete all photos in this support chat? Text messages will remain.')) return;
                  try {
                    await onClearThreadPhotos();
                  } catch (err) {
                    setCompError(friendlyErrorMessage(err, 'Failed to clear photos.'));
                  }
                }}
                className={`${secondaryBtnClass} text-mineral-error`}
              >
                <Trash2 className="h-4 w-4" /> Clear Photos
              </button>
            ) : null}
            {onToggleStatus && thread ? (
              <button
                type="button"
                onClick={() => onToggleStatus(isResolved ? 'OPEN' : 'RESOLVED')}
                className={secondaryBtnClass}
              >
                {isResolved ? (
                  <>
                    <Clock className="h-4 w-4 text-mineral-warning" /> Reopen Ticket
                  </>
                ) : (
                  <>
                    <CheckCircle2 className="h-4 w-4 text-mineral-success" /> Mark Resolved
                  </>
                )}
              </button>
            ) : null}
          </div>
        ) : null}
      </div>

      {/* Messages Timeline */}
      <div className="flex-1 overflow-y-auto p-4 space-y-3 bg-mineral-bg/45">
        {messages.length === 0 ? (
          <div className="flex h-full flex-col items-center justify-center text-center px-6">
            <div className="rounded-2xl border border-mineral-outline bg-white p-6 max-w-sm">
              <p className="text-sm font-bold text-mineral-ink">No messages yet</p>
              <p className="mt-1 text-xs text-mineral-muted">
                Start a conversation or attach a screenshot of any error or payment issue.
              </p>
            </div>
          </div>
        ) : (
          messages.map((msg) => {
            const isMine = msg.senderRole === viewerRole;
            return (
              <div key={msg.id} className={`flex ${isMine ? 'justify-end' : 'justify-start'}`}>
                <div
                  className={`max-w-[78%] rounded-2xl border px-4 py-2.5 shadow-sm ${
                    isMine
                      ? 'border-mineral-primary/30 bg-mineral-primary text-white'
                      : 'border-mineral-outline bg-white text-mineral-ink'
                  }`}
                >
                  <div
                    className={`text-[11px] font-bold mb-1 ${
                      isMine ? 'text-white/80' : 'text-mineral-primary'
                    }`}
                  >
                    {msg.senderRole === 'ADMIN' ? 'Support Admin' : msg.senderName || 'Store'} •{' '}
                    {formatDateTime(msg.createdAt)}
                  </div>
                  {msg.text ? (
                    <p className="whitespace-pre-wrap text-sm leading-relaxed break-words">{msg.text}</p>
                  ) : null}
                  {msg.imageBase64 ? (
                    <div className="mt-2 space-y-1.5">
                      <SafeImageThumbnail
                        base64={msg.imageBase64}
                        alt="Support screenshot"
                        className="max-h-56 w-auto rounded-xl border border-black/15 bg-white object-contain"
                        onZoom={onZoomImage}
                      />
                      {viewerRole === 'ADMIN' && onDeleteMessagePhoto ? (
                        <button
                          type="button"
                          onClick={async () => {
                            if (!window.confirm('Permanently delete this screenshot from the message?')) return;
                            try {
                              await onDeleteMessagePhoto(msg.id);
                            } catch (err) {
                              setCompError(friendlyErrorMessage(err, 'Failed to delete photo.'));
                            }
                          }}
                          className={`inline-flex items-center gap-1 rounded-lg px-2 py-1 text-[11px] font-bold transition ${
                            isMine
                              ? 'bg-white/15 text-white hover:bg-white/25'
                              : 'bg-mineral-error-bg text-mineral-error hover:bg-mineral-error/15'
                          }`}
                        >
                          <Trash2 className="h-3.5 w-3.5" /> Delete Photo
                        </button>
                      ) : null}
                    </div>
                  ) : null}
                </div>
              </div>
            );
          })
        )}
        <div ref={bottomRef} />
      </div>

      {/* Composer */}
      <form onSubmit={handleSubmit} className="border-t border-mineral-outline-subtle bg-white p-3.5 space-y-2.5">
        {compError ? (
          <div className="rounded-xl border border-mineral-error/30 bg-mineral-error-bg px-3 py-2 text-xs font-semibold text-mineral-error">
            {compError}
          </div>
        ) : null}

        {imageBase64 ? (
          <div className="flex items-center justify-between gap-3 rounded-xl border border-mineral-outline bg-mineral-well p-2">
            <div className="flex items-center gap-2.5">
              <SafeImageThumbnail
                base64={imageBase64}
                alt="Pending attachment"
                className="h-12 w-12 rounded-lg border border-mineral-outline object-cover"
              />
              <span className="text-xs font-semibold text-mineral-ink">Screenshot ready to send</span>
            </div>
            <button
              type="button"
              onClick={() => setImageBase64('')}
              className="rounded-lg p-1.5 text-mineral-error hover:bg-mineral-error-bg"
              aria-label="Remove screenshot"
            >
              <X className="h-4 w-4" />
            </button>
          </div>
        ) : null}

        <div className="flex items-center gap-2">
          <input
            ref={fileRef}
            type="file"
            accept="image/jpeg,image/png,image/webp"
            className="hidden"
            onChange={handleFilePick}
          />
          <button
            type="button"
            onClick={() => fileRef.current?.click()}
            className={secondaryBtnClass}
            title="Attach screenshot"
          >
            <ImagePlus className="h-4 w-4 text-mineral-primary" />
            <span className="hidden sm:inline">Screenshot</span>
          </button>
          <input
            type="text"
            value={text}
            onChange={(e) => setText(e.target.value)}
            maxLength={1500}
            placeholder="Type your message or describe the issue..."
            className="flex-1 rounded-xl border border-mineral-outline bg-mineral-well/60 px-3.5 py-2.5 text-sm text-mineral-ink focus:border-mineral-primary focus:bg-white focus:outline-none"
          />
          <button
            type="submit"
            disabled={sending || (!text.trim() && !imageBase64)}
            className={primaryBtnClass}
          >
            {sending ? <Loader2 className="h-4 w-4 animate-spin" /> : <Send className="h-4 w-4" />}
            Send
          </button>
        </div>
      </form>
    </MineralCard>
  );
};
