import React from 'react';
import { Clock, Film, History, Music, RotateCcw, Trash2, Video } from 'lucide-react';
import { formatRelativeTime } from '../utils';
import { PlatformBadge } from './PlatformIcons';

export default function HistoryList({ items, onReuse, onRemove, onClearAll }) {
  return (
    <section className="glass-card rounded-3xl p-4 sm:p-5">
      <div className="mb-4 flex items-center justify-between">
        <div className="flex items-center gap-2">
          <div className="flex h-8 w-8 items-center justify-center rounded-xl bg-violet-500/15 text-violet-300">
            <History className="h-4 w-4" />
          </div>
          <div>
            <h3 className="text-sm sm:text-base font-bold text-white">سجل التحميلات</h3>
            <p className="text-[11px] text-slate-400">
              {items.length > 0 ? `آخر ${items.length} روابط محفوظة محلياً` : 'محفوظ في متصفحك تلقائياً'}
            </p>
          </div>
        </div>

        {items.length > 0 && (
          <button
            type="button"
            onClick={onClearAll}
            className="inline-flex items-center gap-1 rounded-xl border border-white/10 bg-white/5 px-2.5 py-1.5 text-xs font-medium text-slate-300 hover:border-rose-500/30 hover:bg-rose-500/15 hover:text-rose-300 transition-colors"
          >
            <Trash2 className="h-3.5 w-3.5" />
            <span>مسح الكل</span>
          </button>
        )}
      </div>

      {items.length === 0 ? (
        <div className="flex flex-col items-center justify-center rounded-2xl border border-dashed border-white/10 bg-obsidian-950/40 py-8 px-4 text-center">
          <Film className="h-8 w-8 text-slate-600 mb-2" />
          <p className="text-sm text-slate-400">لا توجد تحميلات سابقة بعد</p>
          <p className="mt-1 text-xs text-slate-500">
            ستظهر هنا آخر الفيديوهات والمقاطع الصوتية التي تقوم بتحميلها
          </p>
        </div>
      ) : (
        <ul className="space-y-2.5 max-h-[380px] overflow-y-auto pl-1">
          {items.map((item) => (
            <li
              key={item.id}
              className="group flex items-center gap-3 rounded-2xl border border-white/[0.07] bg-obsidian-950/60 p-2.5 hover:border-violet-500/35 hover:bg-white/[0.04] transition-all"
            >
              {/* Thumbnail */}
              <div className="relative h-14 w-20 shrink-0 overflow-hidden rounded-xl bg-obsidian-900">
                {item.thumbnail ? (
                  <img
                    src={item.thumbnail}
                    alt={item.title}
                    className="h-full w-full object-cover"
                    loading="lazy"
                  />
                ) : (
                  <div className="flex h-full w-full items-center justify-center text-slate-600">
                    {item.type === 'audio' ? <Music className="h-5 w-5" /> : <Video className="h-5 w-5" />}
                  </div>
                )}
              </div>

              {/* Meta */}
              <div className="min-w-0 flex-1">
                <p className="truncate text-xs sm:text-sm font-semibold text-slate-100">
                  {item.title}
                </p>
                <div className="mt-1.5 flex flex-wrap items-center gap-1.5">
                  <PlatformBadge platform={item.platform} className="py-0 text-[10px]" />
                  <span
                    className={`inline-flex items-center gap-1 rounded-full px-2 py-0.5 text-[10px] font-bold ${
                      item.type === 'audio'
                        ? 'bg-cyan-500/15 text-cyan-300'
                        : 'bg-violet-500/15 text-violet-300'
                    }`}
                    dir="ltr"
                  >
                    {item.type === 'audio' ? `MP3 ${item.quality}kbps` : `MP4 ${item.quality}`}
                  </span>
                  <span className="inline-flex items-center gap-1 text-[10px] text-slate-500">
                    <Clock className="h-3 w-3" />
                    {formatRelativeTime(item.timestamp)}
                  </span>
                </div>
              </div>

              {/* Actions */}
              <div className="flex shrink-0 items-center gap-1">
                <button
                  type="button"
                  onClick={() => onReuse(item.url)}
                  title="جلب الرابط مجدداً"
                  aria-label="جلب الرابط مجدداً"
                  className="flex h-8 w-8 items-center justify-center rounded-xl border border-white/10 bg-white/5 text-slate-300 hover:border-violet-500/40 hover:bg-violet-500/20 hover:text-white transition-colors"
                >
                  <RotateCcw className="h-3.5 w-3.5" />
                </button>
                <button
                  type="button"
                  onClick={() => onRemove(item.id)}
                  title="حذف من السجل"
                  aria-label="حذف من السجل"
                  className="flex h-8 w-8 items-center justify-center rounded-xl border border-white/10 bg-white/5 text-slate-400 hover:border-rose-500/40 hover:bg-rose-500/20 hover:text-rose-300 transition-colors"
                >
                  <Trash2 className="h-3.5 w-3.5" />
                </button>
              </div>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
