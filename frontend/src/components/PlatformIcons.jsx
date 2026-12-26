import React from 'react';
import { getPlatformMeta } from '../utils';

export const SUPPORTED_PLATFORMS = [
  { id: 'youtube', label: 'YouTube' },
  { id: 'tiktok', label: 'TikTok' },
  { id: 'instagram', label: 'Instagram' },
  { id: 'facebook', label: 'Facebook' },
  { id: 'x', label: 'X' },
];

export function PlatformBadge({ platform, className = '' }) {
  const meta = getPlatformMeta(platform);
  return (
    <span
      className={`inline-flex items-center gap-1.5 rounded-full border px-2.5 py-0.5 text-[11px] font-semibold tracking-wide ${meta.bg} ${meta.color} ${className}`}
      dir="ltr"
    >
      <span className="h-1.5 w-1.5 rounded-full bg-current opacity-85" />
      {meta.name}
    </span>
  );
}
