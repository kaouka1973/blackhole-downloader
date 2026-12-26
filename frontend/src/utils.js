const HISTORY_KEY = 'blackhole_download_history_v1';
const MAX_HISTORY_ITEMS = 25;

export function loadHistory() {
  try {
    const raw = localStorage.getItem(HISTORY_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed : [];
  } catch {
    return [];
  }
}

export function saveHistory(items) {
  try {
    localStorage.setItem(HISTORY_KEY, JSON.stringify(items.slice(0, MAX_HISTORY_ITEMS)));
  } catch {
    // تجاهل امتلاء مساحة التخزين إن حدث
  }
}

export function formatBytes(bytes) {
  if (!bytes || bytes <= 0) return '';
  const units = ['بايت', 'ك.ب', 'م.ب', 'ج.ب'];
  let value = bytes;
  let idx = 0;
  while (value >= 1024 && idx < units.length - 1) {
    value /= 1024;
    idx += 1;
  }
  return `${value >= 10 || idx === 0 ? value.toFixed(0) : value.toFixed(1)} ${units[idx]}`;
}

export function formatRelativeTime(timestamp) {
  const diffSeconds = Math.max(0, Math.floor((Date.now() - timestamp) / 1000));
  if (diffSeconds < 60) return 'الآن';
  const diffMinutes = Math.floor(diffSeconds / 60);
  if (diffMinutes < 60) return `منذ ${diffMinutes} د`;
  const diffHours = Math.floor(diffMinutes / 60);
  if (diffHours < 24) return `منذ ${diffHours} س`;
  const diffDays = Math.floor(diffHours / 24);
  if (diffDays < 30) return `منذ ${diffDays} ي`;
  return new Date(timestamp).toLocaleDateString('ar');
}

export function getPlatformMeta(platform) {
  const map = {
    youtube: {
      name: 'YouTube',
      color: 'text-red-400',
      bg: 'bg-red-500/15 border-red-500/25',
    },
    tiktok: {
      name: 'TikTok',
      color: 'text-cyan-300',
      bg: 'bg-cyan-500/15 border-cyan-500/25',
    },
    instagram: {
      name: 'Instagram',
      color: 'text-pink-400',
      bg: 'bg-pink-500/15 border-pink-500/25',
    },
    facebook: {
      name: 'Facebook',
      color: 'text-blue-400',
      bg: 'bg-blue-500/15 border-blue-500/25',
    },
    x: {
      name: 'X',
      color: 'text-slate-200',
      bg: 'bg-slate-400/15 border-slate-400/25',
    },
    other: {
      name: 'رابط مباشر',
      color: 'text-violet-300',
      bg: 'bg-violet-500/15 border-violet-500/25',
    },
  };
  return map[platform] || map.other;
}

export function detectPlatformFromUrl(url) {
  const lower = (url || '').toLowerCase();
  if (lower.includes('youtube.com') || lower.includes('youtu.be')) return 'youtube';
  if (lower.includes('tiktok.com')) return 'tiktok';
  if (lower.includes('instagram.com') || lower.includes('instagr.am')) return 'instagram';
  if (lower.includes('facebook.com') || lower.includes('fb.watch') || lower.includes('fb.com')) return 'facebook';
  if (lower.includes('x.com') || lower.includes('twitter.com')) return 'x';
  return 'other';
}
