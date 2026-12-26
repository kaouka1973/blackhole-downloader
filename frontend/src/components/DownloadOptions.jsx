import React from 'react';
import { Download, Loader2, Music, Video, CheckCircle2, XCircle } from 'lucide-react';
import { formatBytes } from '../utils';

export default function DownloadOptions({
  info,
  mediaType,
  onMediaTypeChange,
  selectedQuality,
  onQualityChange,
  downloading,
  progress,
  onDownload,
  onCancel,
}) {
  if (!info) return null;

  const qualities =
    mediaType === 'video' ? info.video_qualities || [] : info.audio_qualities || [];

  const getProgressLabel = () => {
    if (!progress) return 'جاري التحضير...';
    if (progress.phase === 'preparing') {
      return mediaType === 'audio'
        ? 'جاري الاستخراج والتحويل إلى MP3...'
        : 'جاري تجهيز الفيديو ودمج الصوت...';
    }
    if (progress.phase === 'downloading') {
      if (progress.percent !== null) {
        return `جاري التنزيل ${progress.percent}% ${
          progress.total > 0 ? `(${formatBytes(progress.loaded)} / ${formatBytes(progress.total)})` : ''
        }`;
      }
      return `جاري التنزيل... ${formatBytes(progress.loaded)}`;
    }
    if (progress.phase === 'saving') {
      return 'تم التجهيز! جاري حفظ الملف...';
    }
    return 'جاري المعالجة...';
  };

  return (
    <div className="glass-card rounded-3xl p-4 sm:p-5 animate-slide-up space-y-4">
      {/* Mode Toggle */}
      <div className="grid grid-cols-2 gap-2 rounded-2xl bg-obsidian-950/80 p-1.5 border border-white/10">
        <button
          type="button"
          onClick={() => onMediaTypeChange('video')}
          disabled={downloading}
          className={`flex items-center justify-center gap-2 rounded-xl py-2.5 px-3 text-sm font-bold transition-all ${
            mediaType === 'video'
              ? 'bg-gradient-to-l from-violet-600 to-fuchsia-600 text-white shadow-glow'
              : 'text-slate-400 hover:text-white hover:bg-white/5'
          }`}
        >
          <Video className="h-4 w-4" />
          <span>فيديو MP4</span>
        </button>

        <button
          type="button"
          onClick={() => onMediaTypeChange('audio')}
          disabled={downloading}
          className={`flex items-center justify-center gap-2 rounded-xl py-2.5 px-3 text-sm font-bold transition-all ${
            mediaType === 'audio'
              ? 'bg-gradient-to-l from-cyan-500 to-violet-600 text-white shadow-glow-cyan'
              : 'text-slate-400 hover:text-white hover:bg-white/5'
          }`}
        >
          <Music className="h-4 w-4" />
          <span>صوت MP3</span>
        </button>
      </div>

      {/* Quality Selector */}
      <div>
        <div className="mb-2.5 flex items-center justify-between text-xs sm:text-sm">
          <span className="font-semibold text-slate-300">
            {mediaType === 'video' ? 'اختر جودة الفيديو' : 'اختر جودة الصوت'}
          </span>
          <span className="text-slate-500">
            {mediaType === 'video' ? 'صيغة MP4' : 'MP3 + صورة الغلاف'}
          </span>
        </div>

        <div className="grid grid-cols-3 sm:grid-cols-4 gap-2">
          {qualities.map((q) => {
            const active = selectedQuality === q.value;
            return (
              <button
                key={q.value}
                type="button"
                disabled={downloading}
                onClick={() => onQualityChange(q.value)}
                className={`relative flex flex-col items-center justify-center rounded-2xl border px-2 py-2.5 text-center transition-all ${
                  active
                    ? 'border-violet-400/70 bg-violet-500/20 text-white shadow-[0_0_20px_-6px_rgba(139,92,246,0.65)]'
                    : 'border-white/10 bg-white/[0.03] text-slate-300 hover:border-white/25 hover:bg-white/[0.06]'
                }`}
              >
                <span className="text-xs sm:text-sm font-bold" dir="ltr">
                  {q.label}
                </span>
                {q.filesize_approx ? (
                  <span className="mt-0.5 text-[10px] text-slate-400">
                    ~{formatBytes(q.filesize_approx)}
                  </span>
                ) : q.description ? (
                  <span className="mt-0.5 text-[10px] text-slate-400">{q.description}</span>
                ) : null}
                {active && (
                  <CheckCircle2 className="absolute top-1.5 left-1.5 h-3.5 w-3.5 text-violet-300" />
                )}
              </button>
            );
          })}
        </div>
      </div>

      {/* Download Button + Progress */}
      <div className="space-y-3 pt-1">
        {downloading ? (
          <div className="space-y-2.5">
            <div className="flex items-center justify-between text-xs sm:text-sm">
              <span className="flex items-center gap-2 font-medium text-violet-200">
                <Loader2 className="h-4 w-4 animate-spin text-cyan-300" />
                {getProgressLabel()}
              </span>
              <button
                type="button"
                onClick={onCancel}
                className="inline-flex items-center gap-1 text-xs font-semibold text-rose-300 hover:text-rose-200"
              >
                <XCircle className="h-3.5 w-3.5" />
                إلغاء
              </button>
            </div>

            <div className="h-2.5 w-full overflow-hidden rounded-full bg-white/10">
              {progress?.percent !== null && progress?.percent !== undefined ? (
                <div
                  className="h-full rounded-full bg-gradient-to-l from-cyan-400 via-violet-500 to-fuchsia-500 transition-all duration-300"
                  style={{ width: `${Math.max(4, progress.percent)}%` }}
                />
              ) : (
                <div className="h-full w-1/2 rounded-full bg-gradient-to-l from-cyan-400 via-violet-500 to-fuchsia-500 animate-indeterminate" />
              )}
            </div>
          </div>
        ) : (
          <button
            type="button"
            onClick={onDownload}
            className="hole-gradient-btn flex w-full items-center justify-center gap-2.5 rounded-2xl px-6 py-4 text-base font-bold text-white shadow-glow"
          >
            <Download className="h-5 w-5" />
            <span>
              تحميل الآن ({mediaType === 'video' ? `MP4 • ${selectedQuality}` : `MP3 • ${selectedQuality}kbps`})
            </span>
          </button>
        )}
      </div>
    </div>
  );
}
