import React from 'react';
import { ClipboardPaste, Link2, Loader2, Search, X } from 'lucide-react';

export default function UrlInput({
  url,
  onChange,
  onPaste,
  onClear,
  onSubmit,
  loading,
}) {
  const handleKeyDown = (e) => {
    if (e.key === 'Enter' && !loading) {
      e.preventDefault();
      onSubmit();
    }
  };

  return (
    <section className="glass-card rounded-3xl p-4 sm:p-5 shadow-2xl">
      <label
        htmlFor="media-url-input"
        className="mb-2.5 flex items-center gap-2 text-sm font-semibold text-slate-200"
      >
        <Link2 className="h-4 w-4 text-violet-400" />
        أدخل رابط الفيديو أو المقطع الصوتي
      </label>

      <div className="relative flex flex-col gap-3">
        <div className="relative flex items-center rounded-2xl border border-white/10 bg-obsidian-950/80 px-3 py-2 focus-within:border-violet-500/70 focus-within:ring-2 focus-within:ring-violet-500/20 transition-all">
          <input
            id="media-url-input"
            type="url"
            dir="ltr"
            inputMode="url"
            autoComplete="off"
            spellCheck="false"
            value={url}
            onChange={(e) => onChange(e.target.value)}
            onKeyDown={handleKeyDown}
            placeholder="https://www.youtube.com/watch?v=..."
            className="w-full bg-transparent px-1 py-2 text-sm sm:text-base text-slate-100 placeholder:text-slate-500 focus:outline-none text-left"
          />

          <div className="flex shrink-0 items-center gap-1.5 pr-2">
            {url ? (
              <button
                type="button"
                onClick={onClear}
                aria-label="مسح الرابط"
                className="inline-flex items-center gap-1 rounded-xl border border-white/10 bg-white/5 px-2.5 py-1.5 text-xs font-medium text-slate-300 hover:bg-rose-500/15 hover:text-rose-300 hover:border-rose-500/30 transition-colors"
              >
                <X className="h-3.5 w-3.5" />
                <span className="hidden sm:inline">مسح</span>
              </button>
            ) : null}

            <button
              type="button"
              onClick={onPaste}
              aria-label="لصق من الحافظة"
              className="inline-flex items-center gap-1.5 rounded-xl border border-violet-500/30 bg-violet-500/15 px-3 py-1.5 text-xs font-semibold text-violet-200 hover:bg-violet-500/25 transition-colors"
            >
              <ClipboardPaste className="h-3.5 w-3.5" />
              <span>لصق</span>
            </button>
          </div>
        </div>

        <button
          type="button"
          onClick={onSubmit}
          disabled={loading || !url.trim()}
          className="hole-gradient-btn flex w-full items-center justify-center gap-2 rounded-2xl px-5 py-3.5 text-sm sm:text-base font-bold text-white disabled:cursor-not-allowed disabled:opacity-50"
        >
          {loading ? (
            <>
              <Loader2 className="h-5 w-5 animate-spin" />
              <span>جاري جلب التفاصيل...</span>
            </>
          ) : (
            <>
              <Search className="h-5 w-5" />
              <span>جلب التفاصيل</span>
            </>
          )}
        </button>
      </div>
    </section>
  );
}
