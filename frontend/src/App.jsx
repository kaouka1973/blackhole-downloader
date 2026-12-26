import React, { useCallback, useEffect, useRef, useState } from 'react';
import { Capacitor } from '@capacitor/core';
import { Clipboard } from '@capacitor/clipboard';
import { AlertCircle } from 'lucide-react';
import Header from './components/Header';
import UrlInput from './components/UrlInput';
import MediaPreview from './components/MediaPreview';
import DownloadOptions from './components/DownloadOptions';
import HistoryList from './components/HistoryList';
import ServerSettingsModal from './components/ServerSettingsModal';
import Toast from './components/Toast';
import { checkBackendHealth, downloadMediaFile, fetchMediaInfo } from './api';
import { detectPlatformFromUrl, loadHistory, saveHistory } from './utils';

export default function App() {
  const [url, setUrl] = useState('');
  const [info, setInfo] = useState(null);
  const [loadingInfo, setLoadingInfo] = useState(false);
  const [error, setError] = useState('');

  const [mediaType, setMediaType] = useState('video');
  const [selectedQuality, setSelectedQuality] = useState('720p');

  const [downloading, setDownloading] = useState(false);
  const [progress, setProgress] = useState(null);
  const abortRef = useRef(null);

  const [history, setHistory] = useState(() => loadHistory());
  const [toast, setToast] = useState(null);
  const toastTimerRef = useRef(null);

  const [health, setHealth] = useState({
    checking: true,
    online: false,
    ffmpegAvailable: false,
  });

  const [settingsOpen, setSettingsOpen] = useState(false);
  const [installPrompt, setInstallPrompt] = useState(null);

  const showToast = useCallback((message, type = 'info') => {
    if (toastTimerRef.current) clearTimeout(toastTimerRef.current);
    setToast({ message, type });
    toastTimerRef.current = setTimeout(() => setToast(null), 4200);
  }, []);

  const refreshHealth = useCallback(async (overrideUrl) => {
    setHealth((prev) => ({ ...prev, checking: true }));
    const result = await checkBackendHealth(overrideUrl);
    setHealth({ checking: false, ...result });
  }, []);

  useEffect(() => {
    refreshHealth();

    const onBeforeInstall = (e) => {
      e.preventDefault();
      setInstallPrompt(e);
    };
    const onAppInstalled = () => {
      setInstallPrompt(null);
      showToast('تم تثبيت تطبيق حمّل (Hammil) على جهازك بنجاح', 'success');
    };

    window.addEventListener('beforeinstallprompt', onBeforeInstall);
    window.addEventListener('appinstalled', onAppInstalled);

    return () => {
      window.removeEventListener('beforeinstallprompt', onBeforeInstall);
      window.removeEventListener('appinstalled', onAppInstalled);
      if (toastTimerRef.current) clearTimeout(toastTimerRef.current);
      if (abortRef.current) abortRef.current.abort();
    };
  }, [refreshHealth, showToast]);

  const handleInstallPwa = async () => {
    if (!installPrompt) return;
    await installPrompt.prompt();
    const { outcome } = await installPrompt.userChoice;
    if (outcome === 'accepted') {
      setInstallPrompt(null);
    }
  };

  const pickDefaultQuality = (data, type) => {
    if (type === 'audio') {
      const list = data?.audio_qualities || [];
      return list.find((q) => q.value === '192')?.value || list[0]?.value || '192';
    }
    const list = data?.video_qualities || [];
    return (
      list.find((q) => q.value === '720p')?.value ||
      list.find((q) => q.value === '1080p')?.value ||
      list[0]?.value ||
      'best'
    );
  };

  const handleFetchInfo = async (overrideUrl) => {
    const targetUrl = (typeof overrideUrl === 'string' ? overrideUrl : url).trim();
    if (!targetUrl) {
      setError('يرجى إدخال رابط الفيديو أو الموسيقى أولاً.');
      return;
    }

    setError('');
    setLoadingInfo(true);
    setInfo(null);

    try {
      const data = await fetchMediaInfo(targetUrl);
      setInfo(data);
      setSelectedQuality(pickDefaultQuality(data, mediaType));
      setHealth({
        checking: false,
        online: true,
        ffmpegAvailable: Boolean(data.ffmpeg_available),
      });
      showToast('تم جلب تفاصيل الوسائط بنجاح', 'success');
    } catch (err) {
      setError(err.message || 'حدث خطأ أثناء جلب التفاصيل.');
      showToast(err.message || 'تعذّر جلب التفاصيل', 'error');
    } finally {
      setLoadingInfo(false);
    }
  };

  const handlePaste = async () => {
    try {
      let text = '';
      if (Capacitor.isNativePlatform()) {
        const result = await Clipboard.read();
        text = (result?.value || '').trim();
      } else if (navigator.clipboard?.readText) {
        text = (await navigator.clipboard.readText()).trim();
      } else {
        showToast('المتصفح لا يدعم القراءة التلقائية من الحافظة. الصق الرابط يدوياً.', 'info');
        return;
      }

      if (!text) {
        showToast('الحافظة فارغة حالياً.', 'info');
        return;
      }
      setUrl(text);
      setError('');
      showToast('تم لصق الرابط من الحافظة', 'success');
    } catch {
      showToast('يرجى السماح بالوصول إلى الحافظة أو لصق الرابط يدوياً.', 'error');
    }
  };

  const handleClear = () => {
    setUrl('');
    setInfo(null);
    setError('');
  };

  const handleMediaTypeChange = (nextType) => {
    setMediaType(nextType);
    if (info) {
      setSelectedQuality(pickDefaultQuality(info, nextType));
    }
  };

  const handleDownload = async () => {
    if (!info?.url) return;

    setError('');
    setDownloading(true);
    setProgress({ phase: 'preparing', percent: null, loaded: 0, total: 0 });

    const controller = new AbortController();
    abortRef.current = controller;

    try {
      const result = await downloadMediaFile({
        url: info.url,
        type: mediaType,
        quality: selectedQuality,
        fallbackTitle: info.title,
        signal: controller.signal,
        onProgress: (p) => setProgress(p),
      });

      const entry = {
        id: `${Date.now()}_${Math.random().toString(36).slice(2, 7)}`,
        url: info.url,
        title: info.title || result.filename,
        thumbnail: info.thumbnail || null,
        platform: info.platform || detectPlatformFromUrl(info.url),
        type: mediaType,
        quality: selectedQuality,
        timestamp: Date.now(),
      };

      setHistory((prev) => {
        const filtered = prev.filter(
          (h) => !(h.url === entry.url && h.type === entry.type && h.quality === entry.quality)
        );
        const updated = [entry, ...filtered].slice(0, 25);
        saveHistory(updated);
        return updated;
      });

      showToast(
        result.savedPath
          ? `تم الحفظ في ${result.savedPath}: ${result.filename}`
          : `اكتمل التحميل بنجاح: ${result.filename}`,
        'success'
      );
    } catch (err) {
      const msg = err.message || 'تعذّر إكمال التحميل.';
      setError(msg);
      showToast(msg, 'error');
    } finally {
      setDownloading(false);
      setProgress(null);
      abortRef.current = null;
    }
  };

  const handleCancelDownload = () => {
    if (abortRef.current) {
      abortRef.current.abort();
    }
  };

  const handleReuseUrl = (savedUrl) => {
    setUrl(savedUrl);
    window.scrollTo({ top: 0, behavior: 'smooth' });
    handleFetchInfo(savedUrl);
  };

  const handleRemoveHistoryItem = (id) => {
    setHistory((prev) => {
      const updated = prev.filter((item) => item.id !== id);
      saveHistory(updated);
      return updated;
    });
  };

  const handleClearHistory = () => {
    setHistory([]);
    saveHistory([]);
    showToast('تم مسح سجل التحميلات', 'info');
  };

  return (
    <div className="relative min-h-screen w-full overflow-hidden bg-obsidian-950 pb-14">
      {/* Ambient Background Glows */}
      <div className="pointer-events-none fixed inset-0 -z-10 overflow-hidden">
        <div className="absolute -top-32 right-1/4 h-96 w-96 rounded-full bg-violet-700/20 blur-[120px]" />
        <div className="absolute top-1/3 -left-24 h-80 w-80 rounded-full bg-cyan-600/15 blur-[110px]" />
        <div className="absolute bottom-0 right-1/3 h-80 w-80 rounded-full bg-fuchsia-700/15 blur-[120px]" />
      </div>

      <main className="mx-auto flex w-full max-w-2xl flex-col gap-5 px-4 sm:px-6">
        <Header
          health={health}
          canInstallPwa={Boolean(installPrompt)}
          onInstallPwa={handleInstallPwa}
          onOpenSettings={() => setSettingsOpen(true)}
        />

        <UrlInput
          url={url}
          onChange={(val) => {
            setUrl(val);
            if (error) setError('');
          }}
          onPaste={handlePaste}
          onClear={handleClear}
          onSubmit={() => handleFetchInfo()}
          loading={loadingInfo}
        />

        {error && (
          <div
            role="alert"
            className="flex items-start gap-2.5 rounded-2xl border border-rose-500/30 bg-rose-500/10 px-4 py-3 text-sm text-rose-200 animate-slide-up"
          >
            <AlertCircle className="mt-0.5 h-4 w-4 shrink-0 text-rose-400" />
            <p className="leading-relaxed">{error}</p>
          </div>
        )}

        {info && (
          <div className="space-y-4">
            <MediaPreview info={info} />
            <DownloadOptions
              info={info}
              mediaType={mediaType}
              onMediaTypeChange={handleMediaTypeChange}
              selectedQuality={selectedQuality}
              onQualityChange={setSelectedQuality}
              downloading={downloading}
              progress={progress}
              onDownload={handleDownload}
              onCancel={handleCancelDownload}
            />
          </div>
        )}

        <HistoryList
          items={history}
          onReuse={handleReuseUrl}
          onRemove={handleRemoveHistoryItem}
          onClearAll={handleClearHistory}
        />

        <footer className="pt-2 pb-4 text-center text-xs text-slate-500">
          صُمم <span className="text-violet-300 font-semibold">حمّل (Hammil)</span> للعمل بسلاسة على الكمبيوتر والهاتف • يُنصح بتحميل المحتوى المسموح به فقط
        </footer>
      </main>

      <ServerSettingsModal
        open={settingsOpen}
        onClose={() => setSettingsOpen(false)}
        onSaved={(newUrl) => {
          showToast('تم تحديث عنوان الخادم', 'success');
          refreshHealth(newUrl);
        }}
      />

      <Toast toast={toast} onClose={() => setToast(null)} />
    </div>
  );
}
