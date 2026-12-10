// REST & helper utilities for Lirava Desktop

export const ICONS = {
  note: `<svg viewBox="0 0 24 24" width="22" height="22" fill="currentColor" aria-hidden="true"><path d="M12 3v10.55A4 4 0 1 0 14 17V7h4V3h-6Z"/></svg>`,
  playFill: `<svg viewBox="0 0 24 24" width="20" height="20" fill="currentColor" aria-hidden="true"><path d="M7.5 5.4v13.2c0 .7.8 1.1 1.4.7l10.2-6.6a.85.85 0 0 0 0-1.4L8.9 4.7c-.6-.4-1.4 0-1.4.7Z"/></svg>`,
  pauseFill: `<svg viewBox="0 0 24 24" width="20" height="20" fill="currentColor" aria-hidden="true"><path d="M7 5.5A1.5 1.5 0 0 1 8.5 4h1A1.5 1.5 0 0 1 11 5.5v13A1.5 1.5 0 0 1 9.5 20h-1A1.5 1.5 0 0 1 7 18.5v-13Zm6 0A1.5 1.5 0 0 1 14.5 4h1A1.5 1.5 0 0 1 17 5.5v13a1.5 1.5 0 0 1-1.5 1.5h-1A1.5 1.5 0 0 1 13 18.5v-13Z"/></svg>`,
  playSmall: `<svg viewBox="0 0 20 20" width="14" height="14" fill="currentColor" aria-hidden="true"><path d="M6.2 4.6v10.8c0 .6.65.95 1.15.62l8.1-5.4a.75.75 0 0 0 0-1.24l-8.1-5.4c-.5-.33-1.15.02-1.15.62Z"/></svg>`,
  shuffleSmall: `<svg viewBox="0 0 20 20" width="14" height="14" fill="none" stroke="currentColor" stroke-width="1.7" aria-hidden="true"><path d="M3 6h2.8c1.4 0 2.3.8 3.2 2l2.1 3c.9 1.2 1.8 2 3.2 2H17m-2-2 2 2-2 2M3 14h2.8c1.1 0 1.9-.5 2.6-1.3M17 6h-2.7c-1.1 0-1.9.5-2.6 1.3M15 4l2 2-2 2" stroke-linecap="round" stroke-linejoin="round"/></svg>`,
  more: `<svg viewBox="0 0 20 20" width="14" height="14" fill="currentColor" aria-hidden="true"><circle cx="4.5" cy="10" r="1.4"/><circle cx="10" cy="10" r="1.4"/><circle cx="15.5" cy="10" r="1.4"/></svg>`,
  heartOutline: `<svg viewBox="0 0 20 20" width="14" height="14" fill="none" stroke="currentColor" stroke-width="1.7" aria-hidden="true"><path d="M10 16.5s-6-3.7-6-8a3.4 3.4 0 0 1 6-2.1A3.4 3.4 0 0 1 16 8.5c0 4.3-6 8-6 8Z" stroke-linejoin="round"/></svg>`,
  heartFill: `<svg viewBox="0 0 20 20" width="14" height="14" fill="currentColor" aria-hidden="true"><path d="M10 16.5s-6-3.7-6-8a3.4 3.4 0 0 1 6-2.1A3.4 3.4 0 0 1 16 8.5c0 4.3-6 8-6 8Z"/></svg>`,
  playlist: `<svg viewBox="0 0 20 20" width="16" height="16" fill="none" stroke="currentColor" stroke-width="1.6" aria-hidden="true"><path d="M4 5.5h8M4 9.5h8M4 13.5h5.5M14 5.5v7.6a1.7 1.7 0 1 1-1.3-1.65V5.5l3-.7" stroke-linecap="round" stroke-linejoin="round"/></svg>`,
  backChevron: `<svg viewBox="0 0 20 20" width="15" height="15" fill="none" stroke="currentColor" stroke-width="1.8" aria-hidden="true"><path d="m12.5 4.5-5.5 5.5 5.5 5.5" stroke-linecap="round" stroke-linejoin="round"/></svg>`,
  trash: `<svg viewBox="0 0 20 20" width="14" height="14" fill="none" stroke="currentColor" stroke-width="1.6" aria-hidden="true"><path d="M4.5 5.5h11m-9 0V4a1 1 0 0 1 1-1h5a1 1 0 0 1 1 1v1.5m-7.5 0 .7 10a1 1 0 0 0 1 .9h5.6a1 1 0 0 0 1-.9l.7-10" stroke-linecap="round" stroke-linejoin="round"/></svg>`,
  volHigh: `<svg viewBox="0 0 20 20" width="14" height="14" fill="currentColor" aria-hidden="true"><path d="M3 8.2v3.6h2.7l3.8 3V5.2l-3.8 3H3Zm9.3 1.8c0-1.1-.6-2-1.5-2.5v5c.9-.5 1.5-1.4 1.5-2.5Zm1.1-4.8-.7.9A5.2 5.2 0 0 1 15 10a5.2 5.2 0 0 1-2.3 3.9l.7.9A6.4 6.4 0 0 0 16.2 10a6.4 6.4 0 0 0-2.8-4.8Z"/></svg>`,
  volMuted: `<svg viewBox="0 0 20 20" width="14" height="14" fill="currentColor" aria-hidden="true"><path d="M3 8.2v3.6h2.7l3.8 3V5.2l-3.8 3H3Zm10.2 1.8 2.3-2.3 1 1L14.2 11l2.3 2.3-1 1L13.2 12l-2.3 2.3-1-1 2.3-2.3-2.3-2.3 1-1 2.3 2.3Z"/></svg>`,
};

export function esc(str) {
  return String(str ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

export function fmtTime(ms) {
  const totalSec = Math.max(0, Math.floor((ms || 0) / 1000));
  const m = Math.floor(totalSec / 60);
  const s = totalSec % 60;
  return `${m}:${String(s).padStart(2, '0')}`;
}

export function fmtTotalDuration(tracks) {
  const totalMs = (tracks || []).reduce((acc, t) => acc + (t.durationMs || 0), 0);
  const mins = Math.round(totalMs / 60000);
  if (mins >= 60) {
    const h = Math.floor(mins / 60);
    const m = mins % 60;
    return `${h} hr ${m} min`;
  }
  return `${mins} min`;
}

export async function api(url, opts = {}) {
  const res = await fetch(url, {
    headers: { 'Content-Type': 'application/json', ...(opts.headers || {}) },
    ...opts,
  });
  let data = null;
  try {
    data = await res.json();
  } catch (_) {
    data = null;
  }
  if (!res.ok) {
    const msg = data?.error || `Request failed (${res.status})`;
    throw new Error(msg);
  }
  return data || {};
}

export function artUrlOf(track) {
  const uri = track?.artworkUri;
  if (!uri || uri.startsWith('preview://') || uri.startsWith('content://')) return null;
  return uri;
}

window.__liravaArtFallback = (img) => {
  const host = img?.parentElement;
  if (!host) return;
  img.remove();
  if (!host.querySelector('svg')) {
    host.insertAdjacentHTML('afterbegin', ICONS.note);
  }
};

export function artImgMarkup(track, size = 42, highPriority = false, eager = false) {
  const uri = artUrlOf(track);
  if (uri) {
    const priorityAttr = highPriority ? 'fetchpriority="high"' : (eager ? 'loading="eager"' : 'loading="lazy"');
    return `<img src="${esc(uri)}" width="${size}" height="${size}" alt="${esc(track?.title || 'Album artwork')}" ${priorityAttr} onerror="window.__liravaArtFallback(this)" />`;
  }
  return ICONS.note;
}

export function codecShort(track) {
  if (!track) return 'Audio';
  const mime = String(track.mimeType || '').toLowerCase();
  if (mime.includes('flac')) return 'FLAC';
  if (mime.includes('alac')) return 'ALAC';
  if (mime.includes('wav')) return 'WAV';
  if (mime.includes('opus')) return 'Opus';
  if (mime.includes('mp4') || mime.includes('aac')) return 'AAC';
  if (mime.includes('mpeg') || mime.includes('mp3')) return 'MP3';
  if (mime.includes('ogg')) return 'OGG';
  if (mime.includes('webm')) return 'Opus';
  return isTrackLossless(track) ? 'Lossless' : 'Audio';
}

export function isTrackLossless(track) {
  if (!track) return false;
  const mime = String(track.mimeType || '').toLowerCase();
  return (
    mime.includes('flac') ||
    mime.includes('alac') ||
    mime.includes('wav') ||
    (track.bitDepth || 0) >= 16 && (mime.includes('lossless') || (track.bitrateKbps || 0) >= 650)
  );
}

export function isTrackHiRes(track) {
  if (!track) return false;
  return (track.sampleRateHz || 0) > 48000 || (track.bitDepth || 0) > 16;
}

export function formatMetaLine(track) {
  if (!track) return '';
  const parts = [codecShort(track)];
  if (track.bitDepth) parts.push(`${track.bitDepth}-bit`);
  if (track.sampleRateHz) {
    parts.push(`${(track.sampleRateHz / 1000).toFixed(1).replace(/\.0$/, '')} kHz`);
  } else if (track.bitrateKbps) {
    parts.push(`${track.bitrateKbps} kbps`);
  }
  return parts.join(' - ');
}

export function resolveWebAudioStream(track) {
  if (!track) return null;
  const uri = String(track.contentUri || '');
  if (track.source === 'LOCAL' || uri.startsWith('file://') || uri.startsWith('/')) {
    return `/api/stream/${encodeURIComponent(track.id)}`;
  }
  if (track.id && (
    track.source === 'YOUTUBE_MUSIC' ||
    track.source === 'HIRES_ONLINE' ||
    track.id.startsWith('yt:') ||
    track.id.startsWith('rp:') ||
    track.id.startsWith('audius:') ||
    track.id.startsWith('jiosaavn:') ||
    track.id.startsWith('archive:') ||
    uri.startsWith('ytmusic://')
  )) {
    const q = new URLSearchParams({
      id: track.id,
      source: track.source || (track.id.startsWith('yt:') || uri.startsWith('ytmusic://') ? 'YOUTUBE_MUSIC' : 'HIRES_ONLINE'),
      raw: '1',
    });
    return `/api/online/stream?${q.toString()}`;
  }
  return uri || null;
}

export function sampleArtworkMesh(artUrl, targetEl) {
  if (!targetEl) return;
  const defaults = [
    'rgba(180, 28, 48, 0.55)',
    'rgba(54, 48, 98, 0.45)',
    'rgba(34, 82, 108, 0.42)',
  ];
  if (!artUrl) {
    targetEl.style.setProperty('--mesh-1', defaults[0]);
    targetEl.style.setProperty('--mesh-2', defaults[1]);
    targetEl.style.setProperty('--mesh-3', defaults[2]);
    return;
  }
  const img = new Image();
  img.crossOrigin = 'anonymous';
  img.onload = () => {
    try {
      const canvas = document.createElement('canvas');
      canvas.width = 16;
      canvas.height = 16;
      const ctx = canvas.getContext('2d');
      ctx.drawImage(img, 0, 0, 16, 16);
      const data = ctx.getImageData(0, 0, 16, 16).data;
      const pick = (pxIdx) => {
        const i = pxIdx * 4;
        const r = Math.min(220, Math.max(24, data[i]));
        const g = Math.min(220, Math.max(24, data[i + 1]));
        const b = Math.min(220, Math.max(24, data[i + 2]));
        return `rgba(${r}, ${g}, ${b}, 0.56)`;
      };
      targetEl.style.setProperty('--mesh-1', pick(36));
      targetEl.style.setProperty('--mesh-2', pick(124));
      targetEl.style.setProperty('--mesh-3', pick(212));
    } catch (_) {
      targetEl.style.setProperty('--mesh-1', defaults[0]);
      targetEl.style.setProperty('--mesh-2', defaults[1]);
      targetEl.style.setProperty('--mesh-3', defaults[2]);
    }
  };
  img.onerror = () => {
    targetEl.style.setProperty('--mesh-1', defaults[0]);
    targetEl.style.setProperty('--mesh-2', defaults[1]);
    targetEl.style.setProperty('--mesh-3', defaults[2]);
  };
  img.src = artUrl;
}
