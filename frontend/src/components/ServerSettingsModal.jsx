import React, { useEffect, useState } from 'react';
import { CheckCircle2, Loader2, RotateCcw, Server, WifiOff, X } from 'lucide-react';
import {
  checkBackendHealth,
  getApiBaseUrl,
  getDefaultApiBaseUrl,
  resetApiBaseUrl,
  setApiBaseUrl,
} from '../api';

export default function ServerSettingsModal({ open, onClose, onSaved }) {
  const [value, setValue] = useState('');
  const [testing, setTesting] = useState(false);
  const [testResult, setTestResult] = useState(null);

  useEffect(() => {
    if (open) {
      setValue(getApiBaseUrl());
      setTestResult(null);
    }
  }, [open]);

  if (!open) return null;

  const normalize = (raw) => raw.trim().replace(/\/+$/, '');

  const handleTest = async () => {
    const candidate = normalize(value);
    if (!candidate.startsWith('http://') && !candidate.startsWith('https://')) {
      setTestResult({ ok: false, message: 'يجب أن يبدأ الرابط بـ http:// أو https://' });
      return;
    }
    setTesting(true);
    setTestResult(null);
    const result = await checkBackendHealth(candidate);
    setTesting(false);
    if (result.online) {
      setTestResult({
        ok: true,
        message: result.ffmpegAvailable
          ? 'الاتصال ناجح و ffmpeg متوفر.'
          : 'الاتصال ناجح، لكن ffmpeg غير مثبت على الخادم.',
      });
    } else {
      setTestResult({
        ok: false,
        message: 'تعذّر الوصول إلى الخادم. تأكد من العنوان وتشغيل الـ Backend.',
      });
    }
  };

  const handleSave = async () => {
    const candidate = normalize(value);
    if (candidate && !candidate.startsWith('http://') && !candidate.startsWith('https://')) {
      setTestResult({ ok: false, message: 'يجب أن يبدأ الرابط بـ http:// أو https://' });
      return;
    }
    const saved = setApiBaseUrl(candidate);
    onSaved?.(saved);
    onClose();
  };

  const handleReset = () => {
    const def = resetApiBaseUrl();
    setValue(def);
    setTestResult(null);
    onSaved?.(def);
  };

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 p-4 backdrop-blur-sm"
      role="dialog"
      aria-modal="true"
      aria-label="إعدادات عنوان الخادم"
    >
      <div className="glass-card w-full max-w-md rounded-3xl p-5 shadow-2xl animate-slide-up space-y-4">
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-2.5">
            <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-violet-500/20 text-violet-300">
              <Server className="h-4.5 w-4.5" />
            </div>
            <div>
              <h2 className="text-base font-bold text-white">إعدادات الخادم (Backend)</h2>
              <p className="text-[11px] text-slate-400">مفيد عند استخدام التطبيق على الهاتف أو APK</p>
            </div>
          </div>

          <button
            type="button"
            onClick={onClose}
            aria-label="إغلاق"
            className="rounded-xl p-1.5 text-slate-400 hover:bg-white/10 hover:text-white transition-colors"
          >
            <X className="h-5 w-5" />
          </button>
        </div>

        <div className="space-y-2">
          <label htmlFor="api-base-url-input" className="block text-xs font-semibold text-slate-300">
            عنوان خادم الـ API
          </label>
          <input
            id="api-base-url-input"
            type="url"
            dir="ltr"
            value={value}
            onChange={(e) => {
              setValue(e.target.value);
              setTestResult(null);
            }}
            placeholder="http://192.168.1.15:8000"
            className="w-full rounded-2xl border border-white/10 bg-obsidian-950/90 px-3.5 py-2.5 text-sm text-slate-100 placeholder:text-slate-500 focus:border-violet-500/70 focus:outline-none focus:ring-2 focus:ring-violet-500/20 text-left"
          />
          <p className="text-[11px] text-slate-500 leading-relaxed">
            على الكمبيوتر: <span dir="ltr" className="text-slate-400">{getDefaultApiBaseUrl()}</span>
            <br />
            على الهاتف (نفس الواي فاي): ضع عنوان IP للكمبيوتر مثل{' '}
            <span dir="ltr" className="text-slate-400">http://192.168.1.15:8000</span> أو رابط السيرفر السحابي.
          </p>
        </div>

        {testResult && (
          <div
            className={`flex items-center gap-2 rounded-2xl border px-3.5 py-2.5 text-xs font-medium ${
              testResult.ok
                ? 'border-emerald-500/30 bg-emerald-500/10 text-emerald-200'
                : 'border-rose-500/30 bg-rose-500/10 text-rose-200'
            }`}
          >
            {testResult.ok ? (
              <CheckCircle2 className="h-4 w-4 shrink-0 text-emerald-400" />
            ) : (
              <WifiOff className="h-4 w-4 shrink-0 text-rose-400" />
            )}
            <span>{testResult.message}</span>
          </div>
        )}

        <div className="flex flex-wrap items-center gap-2 pt-1">
          <button
            type="button"
            onClick={handleSave}
            className="hole-gradient-btn flex-1 rounded-2xl px-4 py-2.5 text-sm font-bold text-white"
          >
            حفظ العنوان
          </button>

          <button
            type="button"
            onClick={handleTest}
            disabled={testing}
            className="inline-flex items-center justify-center gap-1.5 rounded-2xl border border-white/15 bg-white/5 px-4 py-2.5 text-xs font-semibold text-slate-200 hover:bg-white/10 disabled:opacity-50"
          >
            {testing ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : null}
            اختبار الاتصال
          </button>

          <button
            type="button"
            onClick={handleReset}
            title="إعادة للافتراضي"
            aria-label="إعادة للافتراضي"
            className="inline-flex h-10 w-10 items-center justify-center rounded-2xl border border-white/10 bg-white/5 text-slate-400 hover:bg-white/10 hover:text-white"
          >
            <RotateCcw className="h-4 w-4" />
          </button>
        </div>
      </div>
    </div>
  );
}
