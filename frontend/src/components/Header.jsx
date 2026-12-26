import React from 'react';
import { AlertTriangle, Download, Settings, Wifi, WifiOff } from 'lucide-react';
import { SUPPORTED_PLATFORMS } from './PlatformIcons';

export default function Header({ health, canInstallPwa, onInstallPwa, onOpenSettings }) {
  return (
    <header className="relative flex flex-col items-center text-center pt-4 sm:pt-7 pb-5 sm:pb-7">
      {/* Status Pill + Actions */}
      <div className="mb-4 flex flex-wrap items-center justify-center gap-2">
        {health.checking ? (
          <span className="inline-flex items-center gap-1.5 rounded-full border border-white/10 bg-white/5 px-3 py-1 text-xs text-slate-300">
            <span className="h-2 w-2 rounded-full bg-slate-400 animate-pulse" />
            جاري التحقق من الخادم...
          </span>
        ) : health.online ? (
          <>
            <span className="inline-flex items-center gap-1.5 rounded-full border border-emerald-500/25 bg-emerald-500/10 px-3 py-1 text-xs font-medium text-emerald-300">
              <Wifi className="h-3.5 w-3.5" />
              الخادم متصل
            </span>
            {!health.ffmpegAvailable && (
              <span
                className="inline-flex items-center gap-1.5 rounded-full border border-amber-500/30 bg-amber-500/10 px-3 py-1 text-xs font-medium text-amber-300"
                title="تثبيت ffmpeg مطلوب لدمج الجودات العالية والتحويل إلى MP3"
              >
                <AlertTriangle className="h-3.5 w-3.5" />
                ffmpeg غير متوفر
              </span>
            )}
          </>
        ) : (
          <span className="inline-flex items-center gap-1.5 rounded-full border border-rose-500/25 bg-rose-500/10 px-3 py-1 text-xs font-medium text-rose-300">
            <WifiOff className="h-3.5 w-3.5" />
            الخادم غير متصل
          </span>
        )}

        <button
          type="button"
          onClick={onOpenSettings}
          title="إعدادات عنوان الخادم"
          aria-label="إعدادات عنوان الخادم"
          className="inline-flex items-center gap-1 rounded-full border border-white/10 bg-white/5 px-2.5 py-1 text-xs font-medium text-slate-300 hover:border-violet-500/40 hover:bg-violet-500/15 hover:text-white transition-colors"
        >
          <Settings className="h-3.5 w-3.5" />
          <span>الخادم</span>
        </button>

        {canInstallPwa && (
          <button
            type="button"
            onClick={onInstallPwa}
            className="inline-flex items-center gap-1 rounded-full border border-cyan-500/35 bg-cyan-500/15 px-3 py-1 text-xs font-semibold text-cyan-200 hover:bg-cyan-500/25 transition-colors"
          >
            <Download className="h-3.5 w-3.5" />
            <span>تثبيت التطبيق</span>
          </button>
        )}
      </div>

      {/* BlackHole Logo */}
      <div className="relative mb-4 flex items-center justify-center">
        <div className="absolute h-20 w-20 rounded-full bg-gradient-to-tr from-violet-600/40 via-fuchsia-500/35 to-cyan-400/35 blur-xl animate-pulse-soft" />
        <div className="relative flex h-16 w-16 items-center justify-center rounded-2xl bg-gradient-to-br from-violet-600 via-fuchsia-600 to-cyan-500 p-[1.5px] shadow-glow">
          <div className="flex h-full w-full items-center justify-center rounded-[14px] bg-obsidian-950">
            <div className="relative h-8 w-8 rounded-full border-2 border-violet-400/80 shadow-inner flex items-center justify-center">
              <div className="absolute inset-[-5px] rounded-full border border-dashed border-cyan-400/50 animate-spin-slow" />
              <div className="h-4 w-4 rounded-full bg-black ring-2 ring-fuchsia-400/80 shadow-[0_0_12px_rgba(192,38,211,0.8)]" />
            </div>
          </div>
        </div>
      </div>

      <h1 className="text-3xl sm:text-4xl font-extrabold tracking-tight flex flex-col items-center">
        <span className="hole-gradient-text">حمّل</span>
        <span className="mt-0.5 text-xs sm:text-sm font-semibold tracking-widest text-violet-300/80 uppercase" dir="ltr">
          Hammil
        </span>
      </h1>
      <p className="mt-1.5 max-w-md text-sm sm:text-base text-slate-400">
        حمّل الفيديوهات والموسيقى بجودة عالية وبلمسة واحدة من أشهر المنصات
      </p>

      {/* Supported platforms pills */}
      <div className="mt-4 flex flex-wrap items-center justify-center gap-1.5" dir="ltr">
        {SUPPORTED_PLATFORMS.map((p) => (
          <span
            key={p.id}
            className="rounded-full border border-white/10 bg-white/[0.04] px-2.5 py-0.5 text-[11px] font-medium text-slate-300"
          >
            {p.label}
          </span>
        ))}
      </div>
    </header>
  );
}
