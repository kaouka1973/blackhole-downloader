import { Capacitor } from '@capacitor/core';
import { Filesystem, Directory } from '@capacitor/filesystem';

const API_URL_STORAGE_KEY = 'blackhole_api_base_url';

export function getDefaultApiBaseUrl() {
  const configured = import.meta.env.VITE_API_URL?.trim();
  if (configured) {
    return configured.replace(/\/+$/, '');
  }
  const { protocol, hostname } = window.location;
  if (protocol === 'http:' || protocol === 'https:') {
    return `${protocol}//${hostname}:8000`;
  }
  return 'http://192.168.1.10:8000';
}

export function getSavedApiBaseUrl() {
  try {
    return localStorage.getItem(API_URL_STORAGE_KEY)?.trim() || '';
  } catch {
    return '';
  }
}

export function getApiBaseUrl() {
  const saved = getSavedApiBaseUrl();
  if (saved) return saved.replace(/\/+$/, '');
  return getDefaultApiBaseUrl();
}

export function setApiBaseUrl(url) {
  const cleaned = (url || '').trim().replace(/\/+$/, '');
  if (!cleaned) {
    localStorage.removeItem(API_URL_STORAGE_KEY);
    return getDefaultApiBaseUrl();
  }
  localStorage.setItem(API_URL_STORAGE_KEY, cleaned);
  return cleaned;
}

export function resetApiBaseUrl() {
  try {
    localStorage.removeItem(API_URL_STORAGE_KEY);
  } catch {
    // تجاهل
  }
  return getDefaultApiBaseUrl();
}

async function parseErrorMessage(response) {
  try {
    const contentType = response.headers.get('content-type') || '';
    if (contentType.includes('application/json')) {
      const data = await response.json();
      if (typeof data?.detail === 'string' && data.detail.trim()) {
        return data.detail;
      }
      if (Array.isArray(data?.detail) && data.detail[0]?.msg) {
        return 'البيانات المرسلة غير صالحة. يرجى التحقق من الرابط.';
      }
    }
    const text = await response.text();
    if (text && text.length < 240) {
      return text;
    }
  } catch {
    // تجاهل خطأ التحليل
  }
  return 'حدث خطأ غير متوقع أثناء الاتصال بالخادم.';
}

export async function checkBackendHealth(overrideBaseUrl) {
  const baseUrl = (overrideBaseUrl || getApiBaseUrl()).replace(/\/+$/, '');
  try {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), 4500);
    const res = await fetch(`${baseUrl}/api/health`, {
      signal: controller.signal,
    });
    clearTimeout(timer);
    if (!res.ok) return { online: false, ffmpegAvailable: false };
    const data = await res.json();
    return {
      online: true,
      ffmpegAvailable: Boolean(data?.ffmpeg_available),
    };
  } catch {
    return { online: false, ffmpegAvailable: false };
  }
}

export async function fetchMediaInfo(url) {
  let res;
  try {
    res = await fetch(`${getApiBaseUrl()}/api/info`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ url }),
    });
  } catch {
    throw new Error('تعذّر الاتصال بخادم الـ Backend. تحقق من عنوان الخادم في الإعدادات.');
  }

  if (!res.ok) {
    throw new Error(await parseErrorMessage(res));
  }

  return res.json();
}

function extractFilenameFromHeaders(response, fallbackName) {
  const customName = response.headers.get('X-File-Name');
  if (customName) {
    try {
      return decodeURIComponent(customName);
    } catch {
      return customName;
    }
  }

  const disposition = response.headers.get('Content-Disposition') || '';
  const utf8Match = disposition.match(/filename\*=UTF-8''([^;]+)/i);
  if (utf8Match?.[1]) {
    try {
      return decodeURIComponent(utf8Match[1].trim());
    } catch {
      return utf8Match[1].trim();
    }
  }
  const regularMatch = disposition.match(/filename="?([^";]+)"?/i);
  if (regularMatch?.[1]) {
    return regularMatch[1].trim();
  }
  return fallbackName;
}

function sanitizeLocalFilename(filename, ext) {
  const cleaned = (filename || `hammil-media.${ext}`)
    .replace(/[<>:"/\\|?*\x00-\x1f]/g, '')
    .replace(/\s+/g, ' ')
    .trim();
  if (!cleaned) return `hammil-${Date.now()}.${ext}`;
  return cleaned.includes('.') ? cleaned : `${cleaned}.${ext}`;
}

function blobToBase64(blob) {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onloadend = () => {
      const result = reader.result || '';
      const base64 = typeof result === 'string' ? result.split(',')[1] || '' : '';
      resolve(base64);
    };
    reader.onerror = () => reject(new Error('تعذّر تجهيز الملف للحفظ على الهاتف.'));
    reader.readAsDataURL(blob);
  });
}

async function saveBlobOnAndroid(blob, filename) {
  const safeName = sanitizeLocalFilename(filename, blob.type.includes('audio') ? 'mp3' : 'mp4');

  // طلب صلاحيات التخزين على إصدارات أندرويد التي تتطلبها
  try {
    const perm = await Filesystem.checkPermissions();
    if (perm.publicStorage !== 'granted') {
      await Filesystem.requestPermissions();
    }
  } catch {
    // على أندرويد 13+ قد لا تكون الصلاحية التقليدية مطلوبة للكتابة في المسارات المسموحة
  }

  const base64Data = await blobToBase64(blob);

  // المحاولة الأولى: الحفظ مباشرة في مجلد Download/Hammil
  try {
    const written = await Filesystem.writeFile({
      path: `Download/Hammil/${safeName}`,
      data: base64Data,
      directory: Directory.ExternalStorage,
      recursive: true,
    });
    return { savedPath: 'Download/Hammil', uri: written.uri, filename: safeName };
  } catch {
    // المحاولة الثانية (Fallback آمن لجميع إصدارات أندرويد): مجلد Documents/Hammil
    const written = await Filesystem.writeFile({
      path: `Hammil/${safeName}`,
      data: base64Data,
      directory: Directory.Documents,
      recursive: true,
    });
    return { savedPath: 'Documents/Hammil', uri: written.uri, filename: safeName };
  }
}

export async function downloadMediaFile({ url, type, quality, fallbackTitle, onProgress, signal }) {
  onProgress?.({ phase: 'preparing', percent: null, loaded: 0, total: 0 });

  let res;
  try {
    res = await fetch(`${getApiBaseUrl()}/api/download`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ url, type, quality }),
      signal,
    });
  } catch (err) {
    if (err.name === 'AbortError') {
      throw new Error('تم إلغاء عملية التحميل.');
    }
    throw new Error('تعذّر الاتصال بخادم التحميل. تحقق من عنوان الخادم في الإعدادات.');
  }

  if (!res.ok) {
    throw new Error(await parseErrorMessage(res));
  }

  const ext = type === 'audio' ? 'mp3' : 'mp4';
  const safeFallback = sanitizeLocalFilename(
    `${(fallbackTitle || 'hammil-media').replace(/[<>:"/\\|?*]/g, '').trim() || 'hammil-media'}.${ext}`,
    ext
  );
  const filename = sanitizeLocalFilename(extractFilenameFromHeaders(res, safeFallback), ext);

  const totalBytes = Number(res.headers.get('Content-Length') || 0);
  const contentType = res.headers.get('Content-Type') || (type === 'audio' ? 'audio/mpeg' : 'video/mp4');

  let blob;
  if (res.body && typeof res.body.getReader === 'function') {
    const reader = res.body.getReader();
    const chunks = [];
    let loaded = 0;

    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      chunks.push(value);
      loaded += value.byteLength;
      const percent = totalBytes > 0 ? Math.min(99, Math.round((loaded / totalBytes) * 100)) : null;
      onProgress?.({ phase: 'downloading', percent, loaded, total: totalBytes });
    }

    blob = new Blob(chunks, { type: contentType });
  } else {
    blob = await res.blob();
  }

  onProgress?.({ phase: 'saving', percent: 100, loaded: blob.size, total: blob.size });

  // حفظ أصلي على أندرويد داخل مجلد Download/Hammil (أو Documents/Hammil كبديل آمن)
  if (Capacitor.isNativePlatform()) {
    const saved = await saveBlobOnAndroid(blob, filename);
    return { filename: saved.filename, size: blob.size, savedPath: saved.savedPath };
  }

  // الحفظ العادي في المتصفح (كمبيوتر / PWA)
  const objectUrl = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = objectUrl;
  link.download = filename;
  document.body.appendChild(link);
  link.click();
  document.body.removeChild(link);

  setTimeout(() => URL.revokeObjectURL(objectUrl), 15000);

  return { filename, size: blob.size, savedPath: 'التنزيلات' };
}
