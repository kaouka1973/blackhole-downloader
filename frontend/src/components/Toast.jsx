import React from 'react';
import { AlertCircle, CheckCircle2, Info, X } from 'lucide-react';

const STYLES = {
  success: 'border-emerald-500/35 bg-emerald-950/90 text-emerald-100',
  error: 'border-rose-500/35 bg-rose-950/90 text-rose-100',
  info: 'border-violet-500/35 bg-obsidian-850/95 text-slate-100',
};

const ICONS = {
  success: CheckCircle2,
  error: AlertCircle,
  info: Info,
};

export default function Toast({ toast, onClose }) {
  if (!toast) return null;
  const Icon = ICONS[toast.type] || Info;

  return (
    <div className="fixed bottom-5 left-1/2 z-50 w-[calc(100%-2rem)] max-w-md -translate-x-1/2 animate-slide-up">
      <div
        role="alert"
        className={`flex items-center gap-3 rounded-2xl border px-4 py-3 shadow-2xl backdrop-blur-xl ${
          STYLES[toast.type] || STYLES.info
        }`}
      >
        <Icon className="h-5 w-5 shrink-0" />
        <p className="flex-1 text-xs sm:text-sm font-medium leading-relaxed">{toast.message}</p>
        <button
          type="button"
          onClick={onClose}
          aria-label="إغلاق التنبيه"
          className="rounded-lg p-1 opacity-75 hover:opacity-100 transition-opacity"
        >
          <X className="h-4 w-4" />
        </button>
      </div>
    </div>
  );
}
