import React from 'react';
import { Clock, Film, User } from 'lucide-react';
import { PlatformBadge } from './PlatformIcons';

export default function MediaPreview({ info }) {
  if (!info) return null;

  return (
    <div className="glass-card overflow-hidden rounded-3xl animate-slide-up">
      <div className="relative aspect-video w-full bg-obsidian-900 overflow-hidden">
        {info.thumbnail ? (
          <img
            src={info.thumbnail}
            alt={info.title}
            className="h-full w-full object-cover"
            loading="lazy"
          />
        ) : (
          <div className="flex h-full w-full items-center justify-center bg-gradient-to-br from-violet-950/60 to-obsidian-950 text-slate-500">
            <Film className="h-12 w-12 opacity-60" />
          </div>
        )}

        <div className="absolute inset-0 bg-gradient-to-t from-obsidian-950 via-obsidian-950/20 to-transparent" />

        <div className="absolute top-3 right-3">
          <PlatformBadge platform={info.platform} className="backdrop-blur-md shadow-sm" />
        </div>

        {info.duration_formatted && info.duration_formatted !== 'غير محدد' && (
          <div className="absolute bottom-3 left-3 inline-flex items-center gap-1.5 rounded-full bg-black/75 border border-white/10 px-2.5 py-1 text-xs font-semibold text-white backdrop-blur-md">
            <Clock className="h-3.5 w-3.5 text-cyan-300" />
            <span dir="ltr">{info.duration_formatted}</span>
          </div>
        )}
      </div>

      <div className="p-4 sm:p-5">
        <h2 className="text-base sm:text-lg font-bold leading-relaxed text-white line-clamp-2">
          {info.title}
        </h2>

        {info.uploader && (
          <p className="mt-2 flex items-center gap-1.5 text-xs sm:text-sm text-slate-400">
            <User className="h-3.5 w-3.5 text-violet-400 shrink-0" />
            <span className="truncate">{info.uploader}</span>
          </p>
        )}
      </div>
    </div>
  );
}
