const API_URL_STORAGE_KEY = 'blackhole_api_base_url';

export function getDefaultApiBaseUrl() {
  const configured = import.meta.env.VITE_API_URL?.trim();
  if (configured) {
    return configured.replace(/\/+$/, '');
  }
  const { protocol, hostname } = window.location;
  // يعمل تلقائياً على localhost أو من الهاتف عبر الشبكة المحلية (LAN)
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
    const timer = setTimeout(() => controller.abort(), 3500);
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
  const safeFallback = `${(fallbackTitle || 'blackhole-media').replace(/[<>:"/\\|?*]/g, '').trim() || 'blackhole-media'}.${ext}`;
  const filename = extractFilenameFromHeaders(res, safeFallback);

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

  const objectUrl = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = objectUrl;
  link.download = filename;
  document.body.appendChild(link);
  link.click();
  document.body.removeChild(link);

  setTimeout(() => URL.revokeObjectURL(objectUrl), 15000);

  return { filename, size: blob.size };
}
