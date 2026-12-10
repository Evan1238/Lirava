import {
  ICONS,
  esc,
  fmtTime,
  api,
  artUrlOf,
  artImgMarkup,
  codecShort,
  isTrackLossless,
  isTrackHiRes,
  resolveWebAudioStream,
  sampleArtworkMesh,
} from '/api.js';
import { WebAudioEngine, EQ_PRESETS } from '/audio-engine.js';
import {
  renderHomeView,
  renderNewView,
  renderRadioView,
  renderRecentlyAddedView,
  renderArtistsView,
  renderAlbumsView,
  renderSongsView,
  renderDetailView,
  renderSearchView,
  renderLiravaLinkView,
  renderSettingsModalBody,
} from '/views.js';
import { t, setLang, getLang } from '/i18n.js';

const $ = (id) => document.getElementById(id);

const appState = {
  tab: 'home',
  prevTab: 'home',
  language: getLang(),
  theme: localStorage.getItem('lirava_theme') === 'light' ? 'light' : 'dark',
  engineMode: localStorage.getItem('lirava_engine') || 'webaudio',
  crossfadeSec: Number(localStorage.getItem('lirava_crossfade') || 0),
  vocalAttenuation: Number(localStorage.getItem('lirava_sing') || 0),
  inspectorOpen: false,
  inspectorTab: 'queue',
  fullscreenLyrics: false,
  miniPlayer: false,
  settingsOpen: false,
  settingsTab: 'audio',
  mutedPrevVol: 85,

  hostname: 'Lirava Desktop',
  port: 48731,
  discoveryPort: 48732,
  pin: '------',
  lanAddresses: [],
  selectedLanHost: '',
  pairedDevices: [],
  connectedPhones: [],

  playback: {
    currentTrack: null,
    queue: [],
    currentIndex: -1,
    isPlaying: false,
    positionMs: 0,
    durationMs: 0,
    volume: 85,
    pureDirect: true,
    eqEnabled: false,
    eqBands: [0, 0, 0, 0, 0, 0, 0, 0, 0, 0],
    speed: 1.0,
    repeatMode: 'OFF',
    shuffle: false,
    mpvAvailable: false,
    engineMode: 'webaudio',
    signalInfo: null,
  },

  localTracks: [],
  favorites: [],
  playlists: [],
  history: [],
  musicFolders: [],
  syncDir: '',

  onlineHome: null,
  onlineNew: null,
  onlineRadio: null,
  onlineStatus: { home: 'idle', new: 'idle', radio: 'idle', search: 'idle' },
  onlineErrors: {},

  searchQuery: '',
  searchFilter: 'all',
  searchOnline: { tracks: [], albums: [], artists: [] },

  albumFilter: '',
  albumSort: 'title',
  songFilter: '',
  songSort: { col: 'title', dir: 'asc' },
  selectedArtist: null,
  selectedAlbumKey: null,
  activePlaylistId: null,
  detailView: null,
  detailLoading: false,
  detailError: null,

  lyrics: { trackId: null, syncKind: 'NONE', lines: [] },
  seeking: false,
  trackRegistry: new Map(),
  tempLists: {},
  _loadedWebTrackKey: null,
  _lastClientTickSent: 0,
  _renderedBarArtKey: null,
  _renderedMpArtKey: null,
  _renderedFsArtKey: null,
  _renderedFsLyricsKey: null,
  _renderedInspectorKey: null,
  _lastFsLyricIdx: -2,
  _lastSideLyricIdx: -2,
  _fsLyricUserScrollUntil: 0,
  _sideLyricUserScrollUntil: 0,
  _scrollAnimMap: new WeakMap(),
};

let wsConn = null;
let searchDebounce = null;
let toastTimer = null;

function showToast(msg) {
  const el = $('toast');
  if (!el) return;
  el.textContent = msg;
  el.hidden = false;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => {
    el.hidden = true;
  }, 3200);
}

function applyStaticI18n() {
  document.querySelectorAll('[data-i18n]').forEach((el) => {
    const key = el.dataset.i18n;
    if (key) el.textContent = t(key);
  });
  document.querySelectorAll('[data-i18n-placeholder]').forEach((el) => {
    const key = el.dataset.i18nPlaceholder;
    if (key) el.setAttribute('placeholder', t(key));
  });
  document.querySelectorAll('[data-i18n-title]').forEach((el) => {
    const key = el.dataset.i18nTitle;
    if (key) el.setAttribute('title', t(key));
  });
  const lbl = $('btn-theme-label');
  if (lbl) lbl.textContent = appState.theme === 'light' ? t('nav.dark_mode') : t('nav.light_mode');
}

function applyTheme(theme) {
  appState.theme = theme === 'light' ? 'light' : 'dark';
  document.documentElement.dataset.theme = appState.theme;
  localStorage.setItem('lirava_theme', appState.theme);
  const lbl = $('btn-theme-label');
  if (lbl) lbl.textContent = appState.theme === 'light' ? t('nav.dark_mode') : t('nav.light_mode');
  updateRangeFill($('bar-seek'), Number($('bar-seek')?.value || 0), 1000);
  updateRangeFill($('bar-volume'), Number($('bar-volume')?.value || 85), 100);
}

function updateRangeFill(input, val, max) {
  if (!input) return;
  const pct = Math.max(0, Math.min(100, (Number(val) / max) * 100));
  const fill = 'var(--slider-fill)';
  const track = 'var(--scrub-track)';
  input.style.background = `linear-gradient(to right, ${fill} 0%, ${fill} ${pct}%, ${track} ${pct}%, ${track} 100%)`;
}

const engine = new WebAudioEngine({
  onTick(posMs, durMs, isPlaying) {
    if (appState.engineMode !== 'webaudio') return;
    if (!appState.seeking) {
      appState.playback.positionMs = posMs;
      if (durMs > 0) appState.playback.durationMs = durMs;
      appState.playback.isPlaying = isPlaying;
      renderSeekOnly();
    }
    highlightActiveLyricLine();

    const now = Date.now();
    if (wsConn && wsConn.readyState === WebSocket.OPEN && now - appState._lastClientTickSent > 850) {
      appState._lastClientTickSent = now;
      wsConn.send(JSON.stringify({
        type: 'client_tick',
        positionMs: posMs,
        durationMs: durMs || appState.playback.durationMs || 0,
        isPlaying,
      }));
    }
  },
  onDuration(durMs) {
    if (appState.engineMode !== 'webaudio') return;
    appState.playback.durationMs = durMs;
    renderSeekOnly();
  },
  onEnded() {
    if (appState.engineMode !== 'webaudio') return;
    if (appState.playback.repeatMode === 'ONE' && appState.playback.currentTrack) {
      engine.seek(0);
      engine.togglePlay();
      return;
    }
    api('/api/player/next', { method: 'POST', body: '{}' }).catch(() => {});
  },
  onError(msg) {
    if (appState.engineMode !== 'webaudio') return;
    showToast(msg);
  },
});

function isFavorite(track) {
  return Boolean(track && appState.favorites.some((f) => f.id === track.id));
}

function applyFullState(s) {
  if (!s) return;
  appState.hostname = s.hostname || appState.hostname;
  appState.port = s.port || appState.port;
  appState.discoveryPort = s.discoveryPort || appState.discoveryPort;
  if (s.pin) appState.pin = s.pin;
  if (Array.isArray(s.lanAddresses)) appState.lanAddresses = s.lanAddresses;
  if (Array.isArray(s.pairedDevices)) appState.pairedDevices = s.pairedDevices;
  if (Array.isArray(s.connectedPhones)) appState.connectedPhones = s.connectedPhones;
  if (Array.isArray(s.favorites)) appState.favorites = s.favorites;
  if (Array.isArray(s.playlists)) appState.playlists = s.playlists;
  if (Array.isArray(s.history)) appState.history = s.history;
  if (Array.isArray(s.musicFolders)) appState.musicFolders = s.musicFolders;
  if (s.syncDir) appState.syncDir = s.syncDir;
  if (s.settings) {
    if (s.settings.language && s.settings.language !== appState.language) {
      appState.language = setLang(s.settings.language);
      applyStaticI18n();
      appState._renderedInspectorKey = null;
      appState._renderedFsLyricsKey = null;
    }
    if (s.settings.theme) applyTheme(s.settings.theme);
    if (s.settings.engineMode) {
      appState.engineMode = s.settings.engineMode;
    } else if (s.settings.audioBackend === 'mpv') {
      appState.engineMode = 'mpv';
    }
    if (typeof s.settings.crossfadeSec === 'number') {
      appState.crossfadeSec = s.settings.crossfadeSec;
      engine.setCrossfade(appState.crossfadeSec);
    }
    if (typeof s.settings.vocalAttenuation === 'number') {
      appState.vocalAttenuation = s.settings.vocalAttenuation;
      engine.setVocalAttenuation(appState.vocalAttenuation);
    }
  }
  if (s.playback) applyPlaybackUpdate(s.playback);
}

function applyPlaybackUpdate(pb) {
  const prevTrackId = appState.playback.currentTrack?.id;
  const wasPlaying = appState.playback.isPlaying;
  appState.playback = { ...appState.playback, ...pb };
  if (pb.engineMode) appState.engineMode = pb.engineMode;
  if (!pb.mpvAvailable && appState.engineMode === 'mpv') {
    appState.engineMode = 'webaudio';
  }

  engine.setVolume(appState.playback.volume ?? 85);
  engine.setSpeed(appState.playback.speed ?? 1.0);
  engine.setEq(appState.playback.eqEnabled, appState.playback.eqBands);

  const cur = appState.playback.currentTrack;
  if (cur && cur.id !== prevTrackId) {
    fetchLyricsForTrack(cur);
  }

  if (appState.engineMode === 'webaudio') {
    const isStartingSame = Boolean(cur && (appState._pendingWebTrackKey === cur.id || engine.isStarting(cur.id)));
    if (cur && (cur.id !== appState._loadedWebTrackKey || (!wasPlaying && appState.playback.isPlaying))) {
      if (cur.id !== appState._loadedWebTrackKey) {
        appState._loadedWebTrackKey = cur.id;
        if (appState.playback.isPlaying) {
          startWebAudioTrack(cur, appState.playback.positionMs || 0);
        } else {
          engine.pause();
        }
      } else if (appState.playback.isPlaying && !engine.isPlaying && !isStartingSame) {
        if (!engine._activeDeck().audio.src) {
          startWebAudioTrack(cur, appState.playback.positionMs || 0);
        } else if (engine._activeDeck().audio.paused) {
          engine.togglePlay();
        }
      }
    } else if (!appState.playback.isPlaying && (engine.isPlaying || appState._pendingWebTrackKey)) {
      appState._webStartSeq = (appState._webStartSeq || 0) + 1;
      appState._pendingWebTrackKey = null;
      engine.pause();
    }
  } else {
    if (engine.isPlaying || appState._pendingWebTrackKey) {
      appState._webStartSeq = (appState._webStartSeq || 0) + 1;
      appState._pendingWebTrackKey = null;
      engine.stop();
    }
    appState._loadedWebTrackKey = null;
  }
}

async function startWebAudioTrack(track, startMs = 0) {
  const seq = (appState._webStartSeq = (appState._webStartSeq || 0) + 1);
  appState._pendingWebTrackKey = track.id;
  try {
    const url = resolveWebAudioStream(track);
    if (seq !== appState._webStartSeq) return;
    if (!url) {
      showToast('No playable stream URL available for this track.');
      return;
    }
    await engine.loadAndPlay(track, url, startMs);
  } finally {
    if (seq === appState._webStartSeq) {
      appState._pendingWebTrackKey = null;
    }
  }
}

async function fetchLyricsForTrack(track) {
  if (!track) return;
  appState.lyrics = { trackId: track.id, syncKind: 'LOADING', lines: [] };
  if (appState.inspectorTab === 'lyrics') renderInspector();
  if (appState.fullscreenLyrics) renderFullscreenPlayer();
  try {
    const q = new URLSearchParams({
      title: track.title || '',
      artist: track.artist || '',
      album: track.album || '',
      durationMs: String(track.durationMs || 0),
    });
    const res = await api(`/api/lyrics?${q.toString()}`);
    if (appState.playback.currentTrack?.id !== track.id) return;
    appState.lyrics = {
      trackId: track.id,
      syncKind: res.syncKind || 'NONE',
      lines: res.lines || [],
    };
  } catch (_) {
    appState.lyrics = { trackId: track.id, syncKind: 'NONE', lines: [] };
  }
  if (appState.inspectorTab === 'lyrics') renderInspector();
  if (appState.fullscreenLyrics) renderFullscreenPlayer();
}

function renderSidebar() {
  document.querySelectorAll('.am-nav-item[data-tab]').forEach((btn) => {
    const active = btn.dataset.tab === appState.tab;
    btn.classList.toggle('active', active);
    if (active) btn.setAttribute('aria-current', 'page');
    else btn.removeAttribute('aria-current');
  });

  const countEl = $('nav-lib-count');
  if (countEl) countEl.textContent = String((appState.localTracks || []).length);

  const badgeEl = $('nav-phone-badge');
  if (badgeEl) {
    const connected = (appState.connectedPhones || []).length;
    if (connected > 0) {
      badgeEl.innerHTML = `<span class="am-link-dot" aria-hidden="true"></span><span>${esc(t('nav.live_count', { n: connected }))}</span>`;
    } else if ((appState.pairedDevices || []).length > 0) {
      badgeEl.textContent = t('nav.paired_count', { n: appState.pairedDevices.length });
    } else {
      badgeEl.textContent = t('nav.ready');
    }
  }

  const plHost = $('sidebar-playlists');
  if (plHost) {
    plHost.innerHTML = (appState.playlists || []).length > 0
      ? appState.playlists.map((pl) => `
          <button type="button" class="am-nav-item ${appState.tab === 'playlist' && appState.activePlaylistId === pl.id ? 'active' : ''}" data-open-playlist="${esc(pl.id)}">
            <span class="am-nav-icon" aria-hidden="true">${ICONS.playlist}</span>
            <span class="am-nav-label">${esc(pl.name)}</span>
            <span class="am-nav-count">${(pl.tracks || []).length}</span>
          </button>
        `).join('')
      : `<div style="padding:4px 10px;font-size:12px;color:var(--text-tertiary);">${esc(t('nav.no_playlists'))}</div>`;

    plHost.querySelectorAll('[data-open-playlist]').forEach((btn) => {
      btn.addEventListener('click', () => {
        appState.prevTab = appState.tab;
        appState.activePlaylistId = btn.dataset.openPlaylist;
        appState.tab = 'playlist';
        closeMobileSidebar();
        renderSidebar();
        renderMain();
      });
    });
  }
}

function renderTopBar() {
  const pb = appState.playback;
  const cur = pb.currentTrack;

  const playBtn = $('btn-play');
  const nextPlayState = pb.isPlaying ? 'pause' : 'play';
  if (playBtn && playBtn.dataset.iconState !== nextPlayState) {
    playBtn.dataset.iconState = nextPlayState;
    playBtn.innerHTML = pb.isPlaying ? ICONS.pauseFill : ICONS.playFill;
  }

  const shufBtn = $('btn-shuffle');
  if (shufBtn) {
    shufBtn.classList.toggle('active', Boolean(pb.shuffle));
    shufBtn.setAttribute('aria-pressed', String(Boolean(pb.shuffle)));
  }

  const repBtn = $('btn-repeat');
  if (repBtn) {
    repBtn.classList.toggle('active', pb.repeatMode && pb.repeatMode !== 'OFF');
    repBtn.setAttribute('aria-pressed', String(pb.repeatMode !== 'OFF'));
    repBtn.title = pb.repeatMode === 'ONE' ? t('bar.repeat_one') : pb.repeatMode === 'ALL' ? t('bar.repeat_all') : t('bar.repeat_off');
  }

  const barArtKey = cur ? `${cur.id || ''}|${artUrlOf(cur) || ''}` : '__empty__';
  if (barArtKey !== appState._renderedBarArtKey) {
    appState._renderedBarArtKey = barArtKey;
    $('bar-art').innerHTML = cur ? artImgMarkup(cur, 44) : ICONS.note;
  }
  $('bar-title').textContent = cur ? cur.title : t('bar.not_playing');
  $('bar-artist').textContent = cur ? `${cur.artist}${cur.album ? ` · ${cur.album}` : ''}` : t('bar.select_song');

  const pill = $('bar-signal');
  if (pill) {
    if (cur) {
      if (isTrackHiRes(cur)) pill.textContent = 'Hi-Res';
      else if (isTrackLossless(cur)) pill.textContent = 'Lossless';
      else pill.textContent = codecShort(cur);
    } else {
      pill.textContent = appState.engineMode === 'mpv' ? 'mpv Direct' : 'WebAudio';
    }
  }

  const favBtn = $('btn-bar-fav');
  if (favBtn) {
    const liked = isFavorite(cur);
    const nextFavState = liked ? '1' : '0';
    favBtn.classList.toggle('active', liked);
    if (favBtn.dataset.iconState !== nextFavState) {
      favBtn.dataset.iconState = nextFavState;
      favBtn.innerHTML = liked ? ICONS.heartFill : ICONS.heartOutline;
    }
  }

  const volSlider = $('bar-volume');
  if (volSlider) {
    volSlider.value = String(pb.volume ?? 85);
    updateRangeFill(volSlider, pb.volume ?? 85, 100);
  }
  const muteBtn = $('btn-mute');
  const mutedState = (pb.volume ?? 85) === 0 ? '1' : '0';
  if (muteBtn && muteBtn.dataset.iconState !== mutedState) {
    muteBtn.dataset.iconState = mutedState;
    muteBtn.innerHTML = mutedState === '1' ? ICONS.volMuted : ICONS.volHigh;
  }

  const qBtn = $('btn-toggle-queue');
  const drawer = $('inspector-drawer');
  if (qBtn) {
    qBtn.classList.toggle('active', appState.inspectorOpen);
    qBtn.setAttribute('aria-pressed', String(appState.inspectorOpen));
  }
  if (drawer) {
    drawer.classList.toggle('collapsed', !appState.inspectorOpen);
  }

  const lBtn = $('btn-toggle-lyrics');
  if (lBtn) {
    lBtn.classList.toggle('active', appState.fullscreenLyrics);
    lBtn.setAttribute('aria-pressed', String(appState.fullscreenLyrics));
  }

  renderSeekOnly();
  renderMiniPlayer();
}

function renderSeekOnly() {
  const pb = appState.playback;
  const dur = pb.durationMs || pb.currentTrack?.durationMs || 0;
  const pos = Math.min(dur || 0, pb.positionMs || 0);
  const ratio = dur > 0 ? Math.round((pos / dur) * 1000) : 0;

  if (!appState.seeking) {
    const seek = $('bar-seek');
    if (seek) {
      seek.value = String(ratio);
      updateRangeFill(seek, ratio, 1000);
    }
    const fsSeek = $('fs-seek');
    if (fsSeek) fsSeek.value = String(ratio);
  }

  $('bar-elapsed').textContent = fmtTime(pos);
  $('bar-remaining').textContent = dur > 0 ? `-${fmtTime(Math.max(0, dur - pos))}` : '-0:00';
  if ($('fs-elapsed')) $('fs-elapsed').textContent = fmtTime(pos);
  if ($('fs-remaining')) $('fs-remaining').textContent = dur > 0 ? `-${fmtTime(Math.max(0, dur - pos))}` : '-0:00';

  const mpProg = $('mp-progress');
  if (mpProg) mpProg.style.width = `${dur > 0 ? Math.min(100, (pos / dur) * 100) : 0}%`;
}

function renderMiniPlayer() {
  const mp = $('miniplayer');
  const shell = $('app-shell');
  if (!mp || !shell) return;
  mp.classList.toggle('hidden', !appState.miniPlayer);
  shell.classList.toggle('hidden', appState.miniPlayer);
  if (!appState.miniPlayer) return;

  const pb = appState.playback;
  const cur = pb.currentTrack;
  const mpArtKey = cur ? `${cur.id || ''}|${artUrlOf(cur) || ''}` : '__empty__';
  if (mpArtKey !== appState._renderedMpArtKey) {
    appState._renderedMpArtKey = mpArtKey;
    $('mp-cover').innerHTML = cur ? artImgMarkup(cur, 56) : ICONS.note;
  }
  $('mp-title').textContent = cur ? cur.title : t('bar.not_playing');
  $('mp-artist').textContent = cur ? cur.artist : t('bar.select_track');
  const mpPlay = $('mp-play');
  const nextMpState = pb.isPlaying ? 'pause' : 'play';
  if (mpPlay && mpPlay.dataset.iconState !== nextMpState) {
    mpPlay.dataset.iconState = nextMpState;
    mpPlay.innerHTML = pb.isPlaying ? ICONS.pauseFill : ICONS.playFill;
  }
}

function renderInspector() {
  const host = $('inspector-drawer');
  if (!host) return;
  const pb = appState.playback;
  const q = pb.queue || [];
  const histSlice = (appState.history || []).slice(0, 40);
  const lyricsSig = `${appState.lyrics.trackId || ''}|${appState.lyrics.syncKind || ''}|${appState.lyrics.lines.length}`;
  const inspectorKey = [
    appState.language,
    appState.inspectorTab,
    pb.currentIndex,
    q.map((t) => `${t.id}:${artUrlOf(t) || ''}`).join(','),
    histSlice.map((t) => `${t.id}:${artUrlOf(t) || ''}`).join(','),
    lyricsSig,
  ].join('||');
  if (inspectorKey === appState._renderedInspectorKey) {
    highlightActiveLyricLine();
    return;
  }
  appState._renderedInspectorKey = inspectorKey;
  appState._lastSideLyricIdx = -2;

  let bodyHtml = '';
  if (appState.inspectorTab === 'queue') {
    bodyHtml = `
      <div style="display:flex;align-items:center;justify-content:space-between;margin-bottom:8px;">
        <span class="am-field-label" style="margin:0;">${esc(t('insp.up_next', { n: q.length }))}</span>
        ${q.length > 0 ? `<button type="button" class="am-btn" style="height:24px;padding:0 8px;font-size:11px;" id="btn-clear-queue">${esc(t('insp.clear'))}</button>` : ''}
      </div>
      ${q.length > 0 ? q.map((tr, idx) => {
        appState.trackRegistry.set(tr.id, tr);
        const current = idx === pb.currentIndex;
        return `
          <div class="am-compact-row ${current ? 'playing' : ''}" draggable="true" data-q-idx="${idx}">
            <button type="button" class="am-row-thumb" data-qplay="${idx}" style="border:none;padding:0;" aria-label="Play ${esc(tr.title)}">
              ${artImgMarkup(tr, 42)}
            </button>
            <button type="button" data-qplay="${idx}" style="flex:1;min-width:0;border:none;background:transparent;padding:0;text-align:left;">
              <div class="am-card-title">${esc(tr.title)}</div>
              <div class="am-card-sub">${esc(tr.artist)}</div>
            </button>
            ${!current ? `<button type="button" class="am-mini-icon" data-qdel="${idx}" title="Remove from Queue" aria-label="Remove ${esc(tr.title)} from queue">✕</button>` : ''}
          </div>
        `;
      }).join('') : `<p class="am-view-sub" style="padding:12px 4px;">${esc(t('insp.queue_empty'))}</p>`}
    `;
  } else if (appState.inspectorTab === 'history') {
    const hist = (appState.history || []).slice(0, 40);
    bodyHtml = hist.length > 0
      ? hist.map((tr, idx) => {
          appState.trackRegistry.set(tr.id, tr);
          return `
            <button type="button" class="am-compact-row" data-hplay="${idx}" style="width:100%;border:none;background:transparent;text-align:left;">
              <div class="am-row-thumb">${artImgMarkup(tr, 42)}</div>
              <div style="flex:1;min-width:0;">
                <div class="am-card-title">${esc(tr.title)}</div>
                <div class="am-card-sub">${esc(tr.artist)}</div>
              </div>
            </button>
          `;
        }).join('')
      : `<p class="am-view-sub" style="padding:12px 4px;">${esc(t('insp.history_empty'))}</p>`;
  } else {
    bodyHtml = `
      <div style="display:flex;justify-content:flex-end;margin-bottom:10px;">
        <button type="button" class="am-btn" style="height:26px;padding:0 10px;font-size:11px;" id="btn-expand-fs-lyrics">${esc(t('insp.fs_sing'))}</button>
      </div>
      <div id="side-lyrics-box">
        ${appState.lyrics.syncKind === 'LOADING'
          ? `<p class="am-view-sub" role="status">${esc(t('insp.lyrics_fetching'))}</p>`
          : appState.lyrics.lines.length > 0
            ? appState.lyrics.lines.map((l) => `
                <button type="button" class="am-side-lyric" data-seek-ms="${l.startMs}" style="width:100%;border:none;background:transparent;text-align:left;">
                  ${esc(l.text)}
                </button>
              `).join('')
            : `<p class="am-view-sub">${esc(t('insp.lyrics_none'))}</p>`}
      </div>
    `;
  }

  host.innerHTML = `
    <div class="am-inspector-head">
      <div class="am-seg-control" role="tablist" aria-label="Inspector Tabs">
        <button type="button" class="am-seg-btn ${appState.inspectorTab === 'queue' ? 'active' : ''}" role="tab" aria-selected="${appState.inspectorTab === 'queue'}" data-itab="queue">${esc(t('insp.playing_next'))}</button>
        <button type="button" class="am-seg-btn ${appState.inspectorTab === 'history' ? 'active' : ''}" role="tab" aria-selected="${appState.inspectorTab === 'history'}" data-itab="history">${esc(t('insp.history'))}</button>
        <button type="button" class="am-seg-btn ${appState.inspectorTab === 'lyrics' ? 'active' : ''}" role="tab" aria-selected="${appState.inspectorTab === 'lyrics'}" data-itab="lyrics">${esc(t('insp.lyrics'))}</button>
      </div>
    </div>
    <div class="am-inspector-body">${bodyHtml}</div>
  `;

  host.querySelectorAll('[data-itab]').forEach((btn) => {
    btn.addEventListener('click', () => {
      appState.inspectorTab = btn.dataset.itab;
      renderInspector();
    });
  });
  host.querySelector('#btn-clear-queue')?.addEventListener('click', () => {
    api('/api/player/queue/clear', { method: 'POST', body: '{}' }).catch(() => {});
  });
  host.querySelectorAll('[data-qplay]').forEach((el) => {
    el.addEventListener('click', () => {
      playTrackList(pb.queue, Number(el.dataset.qplay));
    });
  });
  host.querySelectorAll('[data-qdel]').forEach((btn) => {
    btn.addEventListener('click', (e) => {
      e.stopPropagation();
      api('/api/player/queue/remove', { method: 'POST', body: JSON.stringify({ index: Number(btn.dataset.qdel) }) }).catch(() => {});
    });
  });

  let dragFrom = -1;
  host.querySelectorAll('[data-q-idx]').forEach((row) => {
    row.addEventListener('dragstart', () => {
      dragFrom = Number(row.dataset.qIdx);
    });
    row.addEventListener('dragover', (e) => e.preventDefault());
    row.addEventListener('drop', (e) => {
      e.preventDefault();
      const dragTo = Number(row.dataset.qIdx);
      if (dragFrom >= 0 && dragTo >= 0 && dragFrom !== dragTo) {
        api('/api/player/queue/reorder', {
          method: 'POST',
          body: JSON.stringify({ fromIndex: dragFrom, toIndex: dragTo }),
        }).catch(() => {});
      }
      dragFrom = -1;
    });
  });

  host.querySelectorAll('[data-hplay]').forEach((row) => {
    row.addEventListener('click', () => {
      playTrackList((appState.history || []).slice(0, 40), Number(row.dataset.hplay));
    });
  });
  host.querySelector('#btn-expand-fs-lyrics')?.addEventListener('click', () => toggleFullscreenLyrics(true));
  host.querySelectorAll('[data-seek-ms]').forEach((el) => {
    el.addEventListener('click', () => {
      const ms = Number(el.dataset.seekMs);
      if (ms >= 0) commitSeek(ms);
    });
  });
  const inspBody = host.querySelector('.am-inspector-body');
  if (inspBody && !inspBody.dataset.scrollCooldownBound) {
    inspBody.dataset.scrollCooldownBound = '1';
    const pauseSide = () => { appState._sideLyricUserScrollUntil = Date.now() + 3200; };
    inspBody.addEventListener('wheel', pauseSide, { passive: true });
    inspBody.addEventListener('pointerdown', pauseSide, { passive: true });
    inspBody.addEventListener('touchstart', pauseSide, { passive: true });
  }

  highlightActiveLyricLine();
}

function toggleFullscreenLyrics(force = null) {
  appState.fullscreenLyrics = force === null ? !appState.fullscreenLyrics : Boolean(force);
  $('fullscreen-lyrics')?.classList.toggle('hidden', !appState.fullscreenLyrics);
  renderTopBar();
  if (appState.fullscreenLyrics) renderFullscreenPlayer();
}

function renderFullscreenPlayer() {
  if (!appState.fullscreenLyrics) return;
  const pb = appState.playback;
  const cur = pb.currentTrack;
  const art = artUrlOf(cur);
  const fsArtKey = cur ? `${cur.id || ''}|${art || ''}` : '__empty__';

  if (fsArtKey !== appState._renderedFsArtKey) {
    appState._renderedFsArtKey = fsArtKey;
    sampleArtworkMesh(art, $('fullscreen-lyrics'));
    const artBg = $('fs-art-bg');
    if (artBg) artBg.style.backgroundImage = art ? `url("${art}")` : 'none';
    $('fs-cover').innerHTML = cur ? artImgMarkup(cur, 352, true) : ICONS.note;
  }
  $('fs-title').textContent = cur ? cur.title : t('bar.not_playing');
  $('fs-artist').textContent = cur ? `${cur.artist}${cur.album ? ` · ${cur.album}` : ''}` : t('bar.select_song');
  $('fs-signal').textContent = cur
    ? (isTrackHiRes(cur) ? 'Hi-Res Lossless' : (isTrackLossless(cur) ? 'Lossless' : codecShort(cur)))
    : (appState.engineMode === 'mpv' ? 'mpv Direct' : 'WebAudio');
  const fsPlay = $('fs-play');
  const nextFsState = pb.isPlaying ? 'pause' : 'play';
  if (fsPlay && fsPlay.dataset.iconState !== nextFsState) {
    fsPlay.dataset.iconState = nextFsState;
    fsPlay.innerHTML = pb.isPlaying ? ICONS.pauseFill : ICONS.playFill;
  }
  $('fs-shuffle')?.classList.toggle('active', Boolean(pb.shuffle));
  $('fs-repeat')?.classList.toggle('active', pb.repeatMode !== 'OFF');

  const singSlider = $('fs-sing-slider');
  const singVal = $('fs-sing-val');
  const singWrap = $('fs-sing-wrap');
  if (singSlider) {
    singSlider.value = String(appState.vocalAttenuation || 0);
    singSlider.disabled = appState.engineMode !== 'webaudio';
  }
  if (singVal) singVal.textContent = `${appState.vocalAttenuation || 0}%`;
  if (singWrap) {
    singWrap.title = appState.engineMode === 'webaudio' ? t('bar.sing_tip') : t('bar.sing_disabled');
  }

  const box = $('fs-lyrics-box');
  const fsLyricsKey = `${appState.language}|${appState.lyrics.trackId || ''}|${appState.lyrics.syncKind || ''}|${appState.lyrics.lines.length}`;
  if (box && fsLyricsKey !== appState._renderedFsLyricsKey) {
    appState._renderedFsLyricsKey = fsLyricsKey;
    appState._lastFsLyricIdx = -2;
    box.innerHTML = appState.lyrics.syncKind === 'LOADING'
      ? `<div class="am-fs-line active">${esc(t('insp.lyrics_loading'))}</div>`
      : appState.lyrics.lines.length > 0
        ? appState.lyrics.lines.map((l) => `<button type="button" class="am-fs-line" data-fs-seek="${l.startMs}">${esc(l.text)}</button>`).join('')
        : `<div class="am-fs-line active">${esc(t('insp.lyrics_unavailable'))}</div>`;

    box.querySelectorAll('[data-fs-seek]').forEach((el) => {
      el.addEventListener('click', () => {
        const ms = Number(el.dataset.fsSeek);
        if (ms >= 0) commitSeek(ms);
      });
    });
    if (!box.dataset.scrollCooldownBound) {
      box.dataset.scrollCooldownBound = '1';
      const pauseAuto = () => { appState._fsLyricUserScrollUntil = Date.now() + 3200; };
      box.addEventListener('wheel', pauseAuto, { passive: true });
      box.addEventListener('pointerdown', pauseAuto, { passive: true });
      box.addEventListener('touchstart', pauseAuto, { passive: true });
    }
  }

  renderSeekOnly();
  highlightActiveLyricLine();
}

function findActiveLyricIdx(lines, posMs) {
  let lo = 0;
  let hi = lines.length - 1;
  let best = -1;
  while (lo <= hi) {
    const mid = (lo + hi) >>> 1;
    const ms = lines[mid].startMs;
    if (ms >= 0 && ms <= posMs) {
      best = mid;
      lo = mid + 1;
    } else if (ms < 0) {
      lo = mid + 1;
    } else {
      hi = mid - 1;
    }
  }
  return best;
}

function smoothScrollContainerTo(box, targetTop, durationMs = 460) {
  const prevRaf = appState._scrollAnimMap.get(box);
  if (prevRaf) cancelAnimationFrame(prevRaf);
  const startTop = box.scrollTop;
  const delta = targetTop - startTop;
  if (Math.abs(delta) < 3) {
    box.scrollTop = targetTop;
    return;
  }
  const t0 = performance.now();
  const step = (now) => {
    const p = Math.min(1, (now - t0) / durationMs);
    const eased = 1 - Math.pow(1 - p, 3);
    box.scrollTop = startTop + delta * eased;
    if (p < 1) {
      appState._scrollAnimMap.set(box, requestAnimationFrame(step));
    } else {
      appState._scrollAnimMap.delete(box);
    }
  };
  appState._scrollAnimMap.set(box, requestAnimationFrame(step));
}

function highlightActiveLyricLine() {
  if (appState.lyrics.syncKind !== 'LINE' || appState.lyrics.lines.length === 0) return;
  const active = findActiveLyricIdx(appState.lyrics.lines, appState.playback.positionMs || 0);
  const nowMs = Date.now();

  [
    ['fs-lyrics-box', '.am-fs-line', '_lastFsLyricIdx', '_fsLyricUserScrollUntil'],
    ['side-lyrics-box', '.am-side-lyric', '_lastSideLyricIdx', '_sideLyricUserScrollUntil'],
  ].forEach(([boxId, sel, idxKey, cooldownKey]) => {
    const box = $(boxId);
    if (!box) return;
    if (appState[idxKey] === active) return;
    appState[idxKey] = active;

    const nodes = box.querySelectorAll(sel);
    if (!nodes.length) return;
    for (let i = 0; i < nodes.length; i++) {
      const el = nodes[i];
      el.classList.toggle('active', i === active);
      if (boxId === 'fs-lyrics-box') {
        el.classList.toggle('past', active >= 0 && i < active);
      }
    }
    if (active >= 0 && active < nodes.length && nowMs > (appState[cooldownKey] || 0)) {
      const activeEl = nodes[active];
      const scroller = boxId === 'side-lyrics-box' ? box.closest('.am-inspector-body') || box : box;
      const targetTop = activeEl.offsetTop - scroller.clientHeight * 0.36 + activeEl.clientHeight * 0.5;
      smoothScrollContainerTo(scroller, Math.max(0, targetTop), 460);
    }
  });
}

function renderMain() {
  const main = $('main-content');
  if (!main) return;
  let html = '';

  switch (appState.tab) {
    case 'home':
      html = renderHomeView(appState);
      break;
    case 'new':
      html = renderNewView(appState);
      break;
    case 'radio':
      html = renderRadioView(appState);
      break;
    case 'recent':
      html = renderRecentlyAddedView(appState);
      break;
    case 'artists':
      html = renderArtistsView(appState);
      break;
    case 'albums':
      html = renderAlbumsView(appState);
      break;
    case 'songs':
      html = renderSongsView(appState, false);
      break;
    case 'favorites':
      html = renderSongsView(appState, true);
      break;
    case 'album':
    case 'playlist':
    case 'detail':
      html = renderDetailView(appState);
      break;
    case 'search':
      html = renderSearchView(appState);
      break;
    case 'sync':
      html = renderLiravaLinkView(appState);
      break;
    default:
      html = renderHomeView(appState);
  }

  main.innerHTML = html;
  bindMainEvents(main);
}

function bindMainEvents(main) {
  main.querySelectorAll('[data-go-tab]').forEach((btn) => {
    btn.addEventListener('click', () => switchTab(btn.dataset.goTab));
  });
  main.querySelectorAll('[data-retry-tab]').forEach((btn) => {
    btn.addEventListener('click', () => loadOnlineSection(btn.dataset.retryTab, true));
  });

  main.querySelectorAll('[data-play-list]').forEach((el) => {
    el.addEventListener('click', () => {
      const list = appState.tempLists[el.dataset.playList] || [];
      playTrackList(list, Number(el.dataset.playIdx || 0));
    });
  });

  main.querySelectorAll('[data-shuffle-list]').forEach((btn) => {
    btn.addEventListener('click', async () => {
      const list = [...(appState.tempLists[btn.dataset.shuffleList] || [])];
      if (list.length === 0) return;
      if (!appState.playback.shuffle) {
        await api('/api/player/shuffle', { method: 'POST', body: '{}' }).catch(() => {});
      }
      const idx = Math.floor(Math.random() * list.length);
      playTrackList(list, idx);
    });
  });

  main.querySelectorAll('[data-open-album]').forEach((btn) => {
    btn.addEventListener('click', () => {
      appState.prevTab = appState.tab;
      appState.selectedAlbumKey = btn.dataset.openAlbum;
      appState.tab = 'album';
      renderSidebar();
      renderMain();
    });
  });

  main.querySelectorAll('[data-pick-artist]').forEach((btn) => {
    btn.addEventListener('click', () => {
      appState.selectedArtist = btn.dataset.pickArtist;
      renderMain();
    });
  });

  main.querySelectorAll('[data-play-catalog]').forEach((btn) => {
    btn.addEventListener('click', async (e) => {
      e.stopPropagation();
      const payload = JSON.parse(btn.dataset.playCatalog);
      if (payload.track) {
        playTrackList([payload.track], 0);
        return;
      }
      try {
        const q = new URLSearchParams({
          id: payload.id || '',
          source: payload.source || 'YOUTUBE_MUSIC',
          kind: payload.kind || 'ALBUM',
        });
        const res = await api(`/api/online/detail?${q.toString()}`);
        if (res.tracks && res.tracks.length > 0) {
          playTrackList(res.tracks, 0);
          return;
        }
      } catch (_) {}
      openOnlineDetail(payload);
    });
  });

  main.querySelectorAll('[data-open-catalog]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const payload = JSON.parse(btn.dataset.openCatalog);
      if (payload.kind === 'SONG' && payload.track) {
        playTrackList([payload.track], 0);
        return;
      }
      openOnlineDetail(payload);
    });
  });

  main.querySelectorAll('[data-shelf-prev]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const shelf = $(btn.dataset.shelfPrev);
      if (shelf) shelf.scrollBy({ left: -560, behavior: 'smooth' });
    });
  });

  main.querySelectorAll('[data-shelf-next]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const shelf = $(btn.dataset.shelfNext);
      if (shelf) shelf.scrollBy({ left: 560, behavior: 'smooth' });
    });
  });

  main.querySelectorAll('[data-fav-id]').forEach((btn) => {
    btn.addEventListener('click', async (e) => {
      e.stopPropagation();
      const tr = appState.trackRegistry.get(btn.dataset.favId);
      if (!tr) return;
      const res = await api('/api/favorites/toggle', { method: 'POST', body: JSON.stringify({ track: tr }) });
      appState.favorites = res.favorites || appState.favorites;
      renderTopBar();
      renderMain();
    });
  });

  main.querySelectorAll('[data-more-id]').forEach((btn) => {
    btn.addEventListener('click', (e) => {
      e.stopPropagation();
      const tr = appState.trackRegistry.get(btn.dataset.moreId);
      if (tr) openContextMenu(btn, tr);
    });
  });

  main.querySelectorAll('[data-pl-remove-tr]').forEach((btn) => {
    btn.addEventListener('click', async (e) => {
      e.stopPropagation();
      const res = await api(
        `/api/playlists/${encodeURIComponent(btn.dataset.plRemovePl)}/tracks/${encodeURIComponent(btn.dataset.plRemoveTr)}`,
        { method: 'DELETE' }
      );
      appState.playlists = res.playlists || appState.playlists;
      renderSidebar();
      renderMain();
    });
  });

  main.querySelector('#btn-delete-playlist')?.addEventListener('click', async (e) => {
    const id = e.currentTarget.dataset.delPl;
    const res = await api(`/api/playlists/${encodeURIComponent(id)}`, { method: 'DELETE' });
    appState.playlists = res.playlists || appState.playlists;
    appState.tab = 'home';
    showToast('Playlist deleted');
    renderSidebar();
    renderMain();
  });

  main.querySelector('#btn-detail-back')?.addEventListener('click', goBackFromDetail);
  main.querySelector('#btn-detail-back-box')?.addEventListener('click', goBackFromDetail);

  main.querySelectorAll('[data-sort]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const col = btn.dataset.sort;
      if (appState.songSort.col === col) {
        appState.songSort.dir = appState.songSort.dir === 'asc' ? 'desc' : 'asc';
      } else {
        appState.songSort = { col, dir: 'asc' };
      }
      renderMain();
    });
  });

  main.querySelector('#song-filter-input')?.addEventListener('input', (e) => {
    appState.songFilter = e.target.value;
    const pos = e.target.selectionStart;
    renderMain();
    const next = $('song-filter-input');
    if (next) {
      next.focus();
      next.setSelectionRange(pos, pos);
    }
  });

  main.querySelector('#album-filter-input')?.addEventListener('input', (e) => {
    appState.albumFilter = e.target.value;
    const pos = e.target.selectionStart;
    renderMain();
    const next = $('album-filter-input');
    if (next) {
      next.focus();
      next.setSelectionRange(pos, pos);
    }
  });

  main.querySelector('#album-sort-select')?.addEventListener('change', (e) => {
    appState.albumSort = e.target.value;
    renderMain();
  });

  main.querySelectorAll('[data-search-filter]').forEach((btn) => {
    btn.addEventListener('click', () => {
      appState.searchFilter = btn.dataset.searchFilter;
      renderMain();
    });
  });

  main.querySelector('#btn-rotate-pin')?.addEventListener('click', async () => {
    const res = await api('/api/sync/pin/rotate', { method: 'POST', body: '{}' });
    if (res.pin) appState.pin = res.pin;
    showToast('Pairing PIN rotated');
    renderMain();
  });

  main.querySelector('#link-ip-select')?.addEventListener('change', (e) => {
    appState.selectedLanHost = e.target.value;
    renderMain();
  });

  main.querySelector('#btn-sync-handoff-phone')?.addEventListener('click', handoffToPhone);

  main.querySelectorAll('[data-unpair-token]').forEach((btn) => {
    btn.addEventListener('click', async () => {
      await api(`/api/sync/devices/${encodeURIComponent(btn.dataset.unpairToken)}`, { method: 'DELETE' });
      await loadFullState();
      showToast('Device unpaired');
    });
  });

  main.querySelector('#btn-empty-folders')?.addEventListener('click', () => openSettingsModal('folders'));
  main.querySelector('#btn-empty-radio')?.addEventListener('click', () => switchTab('radio'));
  main.querySelector('#btn-empty-go-songs')?.addEventListener('click', () => switchTab('songs'));
  main.querySelector('#btn-empty-albums')?.addEventListener('click', () => switchTab('albums'));
  main.querySelector('#btn-empty-home')?.addEventListener('click', () => switchTab('home'));
  main.querySelector('#btn-clear-album-filter')?.addEventListener('click', () => {
    appState.albumFilter = '';
    renderMain();
  });
  main.querySelector('#btn-reset-search-filter')?.addEventListener('click', () => {
    appState.searchFilter = 'all';
    renderMain();
  });
  main.querySelector('#btn-focus-search')?.addEventListener('click', () => $('sidebar-search-input')?.focus());
  main.querySelector('#btn-view-rescan')?.addEventListener('click', triggerRescan);
}

function goBackFromDetail() {
  appState.tab = appState.prevTab && !['detail', 'album', 'playlist'].includes(appState.prevTab) ? appState.prevTab : 'home';
  renderSidebar();
  renderMain();
}

async function openOnlineDetail(payload) {
  appState.prevTab = appState.tab;
  appState.tab = 'detail';
  appState.detailLoading = true;
  appState.detailError = null;
  appState.detailView = null;
  renderSidebar();
  renderMain();

  try {
    const q = new URLSearchParams({
      id: payload.id || '',
      source: payload.source || 'YOUTUBE_MUSIC',
      kind: payload.kind || 'ALBUM',
    });
    const res = await api(`/api/online/detail?${q.toString()}`);
    appState.detailView = res;
  } catch (err) {
    appState.detailError = err.message || 'Unable to load collection details.';
  } finally {
    appState.detailLoading = false;
    renderMain();
  }
}

async function playTrackList(tracks, index = 0) {
  if (!tracks || tracks.length === 0) return;
  const safeIdx = Math.max(0, Math.min(tracks.length - 1, index));
  const target = tracks[safeIdx];
  try {
    if (appState.engineMode === 'webaudio') {
      appState._loadedWebTrackKey = target.id;
      startWebAudioTrack(target, 0);
    }
    const res = await api('/api/player/play', {
      method: 'POST',
      body: JSON.stringify({ tracks, index: safeIdx }),
    });
    if (res.playback) applyPlaybackUpdate(res.playback);
    renderTopBar();
    renderInspector();
    renderMain();
  } catch (err) {
    showToast(err.message || 'Unable to start playback');
  }
}

async function togglePlayPause() {
  try {
    if (appState.engineMode === 'webaudio' && appState.playback.currentTrack) {
      if (!engine._activeDeck().audio.src) {
        await startWebAudioTrack(appState.playback.currentTrack, appState.playback.positionMs || 0);
      } else {
        await engine.togglePlay();
      }
    }
    const res = await api('/api/player/toggle', { method: 'POST', body: '{}' });
    if (res.playback) applyPlaybackUpdate(res.playback);
    renderTopBar();
    renderFullscreenPlayer();
  } catch (err) {
    showToast(err.message || 'Playback toggle failed');
  }
}

async function commitSeek(ms) {
  const clamped = Math.max(0, Math.round(ms));
  appState.playback.positionMs = clamped;
  if (appState.engineMode === 'webaudio') engine.seek(clamped);
  renderSeekOnly();
  try {
    await api('/api/player/seek', { method: 'POST', body: JSON.stringify({ positionMs: clamped }) });
  } catch (_) {}
}

async function commitVolume(vol) {
  const v = Math.max(0, Math.min(100, Math.round(vol)));
  appState.playback.volume = v;
  engine.setVolume(v);
  renderTopBar();
  try {
    await api('/api/player/volume', { method: 'POST', body: JSON.stringify({ volume: v }) });
  } catch (_) {}
}

async function loadOnlineSection(section, force = false) {
  if (!force && appState.onlineStatus[section] === 'loading') return;
  if (!force && ((section === 'home' && appState.onlineHome) || (section === 'new' && appState.onlineNew) || (section === 'radio' && appState.onlineRadio))) {
    return;
  }
  appState.onlineStatus[section] = 'loading';
  appState.onlineErrors[section] = null;
  if (appState.tab === section) renderMain();

  try {
    const data = await api(`/api/online/${section}`);
    if (section === 'home') appState.onlineHome = data;
    else if (section === 'new') appState.onlineNew = data;
    else if (section === 'radio') appState.onlineRadio = data;
    appState.onlineStatus[section] = 'ready';
  } catch (err) {
    appState.onlineStatus[section] = 'error';
    appState.onlineErrors[section] = err.message || 'Online request failed.';
  }
  if (appState.tab === section) renderMain();
}

async function runOnlineSearch(query) {
  const q = query.trim();
  appState.searchQuery = q;
  if (appState.tab !== 'search') {
    appState.prevTab = appState.tab;
    appState.tab = 'search';
    renderSidebar();
  }
  if (!q) {
    appState.searchOnline = { tracks: [], albums: [], artists: [] };
    appState.onlineStatus.search = 'idle';
    renderMain();
    return;
  }

  appState.onlineStatus.search = 'loading';
  renderMain();
  try {
    const res = await api(`/api/online/search?q=${encodeURIComponent(q)}`);
    appState.searchOnline = {
      tracks: res.tracks || [],
      albums: res.albums || [],
      artists: res.artists || [],
    };
    appState.onlineStatus.search = 'ready';
  } catch (_) {
    appState.onlineStatus.search = 'error';
  }
  if (appState.tab === 'search') renderMain();
}

function switchTab(tab) {
  appState.tab = tab;
  closeMobileSidebar();
  renderSidebar();
  renderMain();
  if (tab === 'home' || tab === 'new' || tab === 'radio') {
    loadOnlineSection(tab);
  }
}

/* ===== Modals & Popovers ===== */
function openSettingsModal(tab = 'audio') {
  appState.settingsOpen = true;
  appState.settingsTab = tab;
  const modal = $('settings-modal');
  if (!modal) return;
  modal.classList.remove('hidden');
  renderSettingsModal();
}

function closeSettingsModal() {
  appState.settingsOpen = false;
  $('settings-modal')?.classList.add('hidden');
}

function renderSettingsModal() {
  const modal = $('settings-modal');
  if (!modal || !appState.settingsOpen) return;
  modal.querySelectorAll('[data-stab]').forEach((btn) => {
    const active = btn.dataset.stab === appState.settingsTab;
    btn.classList.toggle('active', active);
    btn.setAttribute('aria-selected', String(active));
  });
  const body = $('settings-modal-body');
  if (!body) return;
  body.innerHTML = renderSettingsModalBody(appState);

  body.querySelector('#set-language')?.addEventListener('change', async (e) => {
    const lang = setLang(e.target.value);
    appState.language = lang;
    appState._renderedInspectorKey = null;
    appState._renderedFsLyricsKey = null;
    applyStaticI18n();
    renderSidebar();
    renderTopBar();
    renderMain();
    renderInspector();
    renderFullscreenPlayer();
    renderSettingsModal();
    showToast(lang === 'id' ? t('toast.lang_id') : t('toast.lang_en'));
    await api('/api/settings', { method: 'POST', body: JSON.stringify({ language: lang }) }).catch(() => {});
  });

  body.querySelector('#set-theme')?.addEventListener('change', async (e) => {
    const theme = e.target.value;
    applyTheme(theme);
    await api('/api/settings', { method: 'POST', body: JSON.stringify({ theme }) }).catch(() => {});
  });

  body.querySelector('#set-engine')?.addEventListener('change', async (e) => {
    const mode = e.target.value;
    appState.engineMode = mode;
    localStorage.setItem('lirava_engine', mode);
    if (mode === 'mpv') engine.stop();
    const res = await api('/api/settings', { method: 'POST', body: JSON.stringify({ engineMode: mode }) }).catch(() => null);
    if (res?.playback) applyPlaybackUpdate(res.playback);
    renderTopBar();
    renderFullscreenPlayer();
    showToast(mode === 'mpv' ? 'Switched to mpv Pure Direct' : 'Switched to WebAudio DSP');
  });

  body.querySelector('#set-puredirect')?.addEventListener('change', async (e) => {
    const enabled = e.target.checked;
    appState.playback.pureDirect = enabled;
    await api('/api/player/pure-direct', { method: 'POST', body: JSON.stringify({ enabled }) }).catch(() => {});
  });

  body.querySelector('#set-speed')?.addEventListener('input', async (e) => {
    const speed = Number(e.target.value);
    appState.playback.speed = speed;
    engine.setSpeed(speed);
    await api('/api/player/speed', { method: 'POST', body: JSON.stringify({ speed }) }).catch(() => {});
  });

  body.querySelector('#set-crossfade')?.addEventListener('input', async (e) => {
    const sec = Number(e.target.value);
    appState.crossfadeSec = sec;
    localStorage.setItem('lirava_crossfade', String(sec));
    engine.setCrossfade(sec);
    await api('/api/settings', { method: 'POST', body: JSON.stringify({ crossfadeSec: sec }) }).catch(() => {});
    renderSettingsModal();
  });

  body.querySelector('#set-eq-enabled')?.addEventListener('change', async (e) => {
    appState.playback.eqEnabled = e.target.checked;
    engine.setEq(appState.playback.eqEnabled, appState.playback.eqBands);
    await api('/api/player/eq', {
      method: 'POST',
      body: JSON.stringify({ enabled: appState.playback.eqEnabled, bands: appState.playback.eqBands }),
    }).catch(() => {});
  });

  body.querySelectorAll('[data-eq-preset]').forEach((btn) => {
    btn.addEventListener('click', async () => {
      const preset = EQ_PRESETS[btn.dataset.eqPreset];
      if (!preset) return;
      appState.playback.eqEnabled = true;
      appState.playback.eqBands = [...preset];
      engine.setEq(true, appState.playback.eqBands);
      renderSettingsModal();
      await api('/api/player/eq', {
        method: 'POST',
        body: JSON.stringify({ enabled: true, bands: appState.playback.eqBands }),
      }).catch(() => {});
    });
  });

  body.querySelectorAll('[data-eq-band]').forEach((slider) => {
    slider.addEventListener('input', (e) => {
      const idx = Number(e.target.dataset.eqBand);
      const val = Number(e.target.value);
      appState.playback.eqBands[idx] = val;
      appState.playback.eqEnabled = true;
      const lbl = $(`eq-val-${idx}`);
      if (lbl) lbl.textContent = `${val > 0 ? '+' : ''}${val.toFixed(1)}`;
      const cb = body.querySelector('#set-eq-enabled');
      if (cb) cb.checked = true;
      engine.setEq(true, appState.playback.eqBands);
    });
    slider.addEventListener('change', () => {
      api('/api/player/eq', {
        method: 'POST',
        body: JSON.stringify({ enabled: appState.playback.eqEnabled, bands: appState.playback.eqBands }),
      }).catch(() => {});
    });
  });

  body.querySelector('#add-folder-form')?.addEventListener('submit', async (e) => {
    e.preventDefault();
    const input = body.querySelector('#new-folder-path');
    const folderPath = input?.value.trim();
    if (!folderPath) return;
    try {
      const res = await api('/api/folders', { method: 'POST', body: JSON.stringify({ folderPath }) });
      appState.musicFolders = res.folders || appState.musicFolders;
      await loadLibrary();
      renderSettingsModal();
      showToast('Folder added and scanned');
    } catch (err) {
      showToast(err.message || 'Unable to add folder');
    }
  });

  body.querySelectorAll('[data-remove-folder]').forEach((btn) => {
    btn.addEventListener('click', async () => {
      try {
        const res = await api('/api/folders', {
          method: 'DELETE',
          body: JSON.stringify({ folderPath: btn.dataset.removeFolder }),
        });
        appState.musicFolders = res.folders || appState.musicFolders;
        await loadLibrary();
        renderSettingsModal();
        showToast('Folder removed');
      } catch (err) {
        showToast(err.message || 'Unable to remove folder');
      }
    });
  });

  body.querySelector('#btn-modal-rescan')?.addEventListener('click', triggerRescan);
}

function openSignalPopover() {
  const pop = $('signal-popover');
  const pill = $('bar-signal');
  if (!pop || !pill) return;
  const sig = appState.playback.signalInfo;
  const cur = appState.playback.currentTrack;

  pop.innerHTML = `
    <div style="font-family:var(--font-display);font-size:14px;font-weight:700;margin-bottom:8px;">Audio Signal Path</div>
    <div class="am-setting-row" style="padding:6px 0;"><span class="am-card-sub">Engine</span><span>${appState.engineMode === 'mpv' ? 'mpv Pure Direct' : 'WebAudio DSP'}</span></div>
    <div class="am-setting-row" style="padding:6px 0;"><span class="am-card-sub">Format</span><span>${esc(sig?.codec || codecShort(cur))}</span></div>
    <div class="am-setting-row" style="padding:6px 0;"><span class="am-card-sub">Sample Rate</span><span class="tabular">${sig?.sampleRateHz ? `${(sig.sampleRateHz / 1000).toFixed(1)} kHz` : (cur?.sampleRateHz ? `${(cur.sampleRateHz / 1000).toFixed(1)} kHz` : '44.1 kHz')}</span></div>
    <div class="am-setting-row" style="padding:6px 0;"><span class="am-card-sub">Bit Depth</span><span class="tabular">${sig?.bitDepth ? `${sig.bitDepth}-bit` : (cur?.bitDepth ? `${cur.bitDepth}-bit` : '16-bit')}</span></div>
    <div class="am-setting-row" style="padding:6px 0;"><span class="am-card-sub">DSP Chain</span><span>${appState.playback.eqEnabled ? '10-Band EQ Active' : (appState.playback.pureDirect ? 'Bit-Transparent' : 'Standard')}</span></div>
    <div style="margin-top:10px;display:flex;justify-content:flex-end;">
      <button type="button" class="am-btn am-btn-primary" id="btn-pop-open-eq">Open Audio &amp; EQ</button>
    </div>
  `;
  const rect = pill.getBoundingClientRect();
  pop.style.left = `${Math.min(window.innerWidth - 312, Math.max(12, rect.left - 80))}px`;
  pop.style.top = `${rect.bottom + 8}px`;
  pop.classList.remove('hidden');

  pop.querySelector('#btn-pop-open-eq')?.addEventListener('click', () => {
    closeSignalPopover();
    openSettingsModal('eq');
  });
}

function closeSignalPopover() {
  $('signal-popover')?.classList.add('hidden');
}

function closeContextMenu() {
  $('context-menu')?.classList.add('hidden');
}

function openContextMenu(anchorEl, track) {
  const menu = $('context-menu');
  if (!menu) return;
  const rect = anchorEl.getBoundingClientRect();
  const liked = isFavorite(track);

  menu.innerHTML = `
    <button type="button" class="am-ctx-item" data-act="next">Play Next</button>
    <button type="button" class="am-ctx-item" data-act="queue">Add to Playing Next</button>
    <button type="button" class="am-ctx-item" data-act="fav">${liked ? 'Remove from Favorites' : 'Add to Favorites'}</button>
    <div class="am-ctx-sep"></div>
    ${(appState.playlists || []).map((pl) => `
      <button type="button" class="am-ctx-item" data-add-pl="${esc(pl.id)}">Add to "${esc(pl.name)}"</button>
    `).join('')}
    ${(appState.playlists || []).length > 0 ? '<div class="am-ctx-sep"></div>' : ''}
    <button type="button" class="am-ctx-item" data-act="phone">Handoff to Phone</button>
  `;

  menu.classList.remove('hidden');
  const mw = 224;
  const mh = menu.offsetHeight || 180;
  menu.style.left = `${Math.min(window.innerWidth - mw - 12, Math.max(12, rect.right - mw))}px`;
  menu.style.top = `${Math.min(window.innerHeight - mh - 12, Math.max(12, rect.bottom + 6))}px`;

  menu.querySelector('[data-act="next"]')?.addEventListener('click', async () => {
    closeContextMenu();
    await api('/api/player/queue/next', { method: 'POST', body: JSON.stringify({ track }) });
    showToast(`Playing Next: ${track.title}`);
  });
  menu.querySelector('[data-act="queue"]')?.addEventListener('click', async () => {
    closeContextMenu();
    await api('/api/player/queue/add', { method: 'POST', body: JSON.stringify({ track }) });
    showToast(`Added to queue: ${track.title}`);
  });
  menu.querySelector('[data-act="fav"]')?.addEventListener('click', async () => {
    closeContextMenu();
    const res = await api('/api/favorites/toggle', { method: 'POST', body: JSON.stringify({ track }) });
    appState.favorites = res.favorites || appState.favorites;
    renderTopBar();
    renderMain();
  });
  menu.querySelectorAll('[data-add-pl]').forEach((btn) => {
    btn.addEventListener('click', async () => {
      closeContextMenu();
      const res = await api(`/api/playlists/${encodeURIComponent(btn.dataset.addPl)}/tracks`, {
        method: 'POST',
        body: JSON.stringify({ track }),
      });
      appState.playlists = res.playlists || appState.playlists;
      renderSidebar();
      showToast('Added to playlist');
    });
  });
  menu.querySelector('[data-act="phone"]')?.addEventListener('click', async () => {
    closeContextMenu();
    await playTrackList([track], 0);
    handoffToPhone();
  });
}

function openCreatePlaylistModal() {
  const modal = $('playlist-modal');
  const input = $('new-playlist-name');
  if (!modal) return;
  modal.classList.remove('hidden');
  if (input) {
    input.value = '';
    input.focus();
  }
}

function closeCreatePlaylistModal() {
  $('playlist-modal')?.classList.add('hidden');
}

function openMobileSidebar() {
  $('sidebar')?.classList.add('open');
  $('sidebar-scrim')?.classList.remove('hidden');
  $('btn-mobile-sidebar')?.setAttribute('aria-expanded', 'true');
}

function closeMobileSidebar() {
  $('sidebar')?.classList.remove('open');
  $('sidebar-scrim')?.classList.add('hidden');
  $('btn-mobile-sidebar')?.setAttribute('aria-expanded', 'false');
}

async function triggerRescan() {
  try {
    const r = await api('/api/rescan', { method: 'POST', body: '{}' });
    showToast(`Library scan complete: ${r.count || 0} tracks indexed`);
    await loadLibrary();
  } catch (err) {
    showToast(err.message || 'Library scan failed');
  }
}

async function handoffToPhone() {
  try {
    const res = await api('/api/sync/handoff-to-phone', { method: 'POST', body: '{}' });
    showToast(`Playback transferred to ${res.sentTo || 1} Android device(s)`);
  } catch (err) {
    showToast(err.message || 'No connected Android phone available for handoff');
  }
}

async function loadLibrary() {
  const data = await api('/api/library');
  appState.localTracks = data.tracks || [];
  if (Array.isArray(data.folders)) appState.musicFolders = data.folders;
  if (data.syncDir) appState.syncDir = data.syncDir;
  renderSidebar();
  renderMain();
}

async function loadFullState() {
  const s = await api('/api/state');
  applyFullState(s);
  renderSidebar();
  renderTopBar();
  renderInspector();
  if (appState.tab === 'sync') renderMain();
}

function connectWs() {
  const proto = location.protocol === 'https:' ? 'wss:' : 'ws:';
  wsConn = new WebSocket(`${proto}//${location.host}/ws`);
  wsConn.onmessage = (ev) => {
    try {
      const msg = JSON.parse(ev.data);
      if (msg.type === 'state') {
        if (msg.state) applyFullState(msg.state);
        else {
          if (msg.connectedPhones) appState.connectedPhones = msg.connectedPhones;
          if (msg.lanAddresses) appState.lanAddresses = msg.lanAddresses;
          if (msg.pin) appState.pin = msg.pin;
          if (msg.playback) applyPlaybackUpdate(msg.playback);
        }
        renderSidebar();
        renderTopBar();
        renderInspector();
        renderFullscreenPlayer();
        if (appState.tab === 'sync') renderMain();
      } else if (msg.type === 'tick') {
        if (appState.engineMode === 'mpv' && !appState.seeking) {
          appState.playback.positionMs = msg.positionMs || 0;
          if (msg.durationMs) appState.playback.durationMs = msg.durationMs;
          appState.playback.isPlaying = Boolean(msg.isPlaying);
          renderSeekOnly();
          highlightActiveLyricLine();
        }
      } else if (msg.type === 'devices') {
        if (msg.connectedPhones) appState.connectedPhones = msg.connectedPhones;
        if (msg.state) applyFullState(msg.state);
        renderSidebar();
        renderTopBar();
        if (appState.tab === 'sync') renderMain();
      } else if (msg.type === 'library_synced') {
        if (msg.favorites) appState.favorites = msg.favorites;
        if (msg.playlists) appState.playlists = msg.playlists;
        if (msg.history) appState.history = msg.history;
        showToast('Library synced with Android device');
        renderSidebar();
        renderMain();
        renderInspector();
      } else if (msg.type === 'library_updated') {
        loadLibrary().catch(() => {});
      }
    } catch (_) {}
  };
  wsConn.onclose = () => {
    setTimeout(connectWs, 2500);
  };
}

function bindGlobalControls() {
  setLang(appState.language);
  applyStaticI18n();
  applyTheme(appState.theme);
  if (/Mac/i.test(navigator.platform)) {
    document.body.classList.add('is-mac-frameless');
  }

  document.querySelectorAll('.am-nav-item[data-tab]').forEach((btn) => {
    btn.addEventListener('click', () => switchTab(btn.dataset.tab));
  });

  $('btn-mobile-sidebar')?.addEventListener('click', () => {
    if ($('sidebar')?.classList.contains('open')) closeMobileSidebar();
    else openMobileSidebar();
  });
  $('sidebar-scrim')?.addEventListener('click', closeMobileSidebar);

  $('sidebar-search-form')?.addEventListener('submit', (e) => {
    e.preventDefault();
    runOnlineSearch($('sidebar-search-input')?.value || '');
  });
  $('sidebar-search-input')?.addEventListener('input', (e) => {
    clearTimeout(searchDebounce);
    const val = e.target.value;
    searchDebounce = setTimeout(() => {
      if (val.trim().length > 0 || appState.tab === 'search') {
        runOnlineSearch(val);
      }
    }, 220);
  });

  $('btn-sidebar-new-pl')?.addEventListener('click', openCreatePlaylistModal);
  $('btn-close-playlist-modal')?.addEventListener('click', closeCreatePlaylistModal);
  $('btn-cancel-playlist')?.addEventListener('click', closeCreatePlaylistModal);
  $('create-playlist-form')?.addEventListener('submit', async (e) => {
    e.preventDefault();
    const name = $('new-playlist-name')?.value.trim();
    if (!name) return;
    const res = await api('/api/playlists', { method: 'POST', body: JSON.stringify({ name, tracks: [] }) });
    appState.playlists = res.playlists || appState.playlists;
    closeCreatePlaylistModal();
    if (res.playlist?.id) {
      appState.prevTab = appState.tab;
      appState.activePlaylistId = res.playlist.id;
      appState.tab = 'playlist';
    }
    renderSidebar();
    renderMain();
  });

  $('btn-sidebar-scan')?.addEventListener('click', triggerRescan);
  $('btn-theme')?.addEventListener('click', async () => {
    const next = appState.theme === 'light' ? 'dark' : 'light';
    applyTheme(next);
    await api('/api/settings', { method: 'POST', body: JSON.stringify({ theme: next }) }).catch(() => {});
  });

  $('btn-play')?.addEventListener('click', togglePlayPause);
  $('btn-next')?.addEventListener('click', () => api('/api/player/next', { method: 'POST', body: '{}' }).catch(() => {}));
  $('btn-prev')?.addEventListener('click', () => api('/api/player/prev', { method: 'POST', body: '{}' }).catch(() => {}));
  $('btn-shuffle')?.addEventListener('click', () => api('/api/player/shuffle', { method: 'POST', body: '{}' }).catch(() => {}));
  $('btn-repeat')?.addEventListener('click', () => api('/api/player/repeat', { method: 'POST', body: '{}' }).catch(() => {}));

  $('mp-play')?.addEventListener('click', togglePlayPause);
  $('mp-next')?.addEventListener('click', () => api('/api/player/next', { method: 'POST', body: '{}' }).catch(() => {}));
  $('mp-prev')?.addEventListener('click', () => api('/api/player/prev', { method: 'POST', body: '{}' }).catch(() => {}));
  $('mp-expand')?.addEventListener('click', () => {
    appState.miniPlayer = false;
    renderTopBar();
  });

  $('fs-play')?.addEventListener('click', togglePlayPause);
  $('fs-next')?.addEventListener('click', () => api('/api/player/next', { method: 'POST', body: '{}' }).catch(() => {}));
  $('fs-prev')?.addEventListener('click', () => api('/api/player/prev', { method: 'POST', body: '{}' }).catch(() => {}));
  $('fs-shuffle')?.addEventListener('click', () => api('/api/player/shuffle', { method: 'POST', body: '{}' }).catch(() => {}));
  $('fs-repeat')?.addEventListener('click', () => api('/api/player/repeat', { method: 'POST', body: '{}' }).catch(() => {}));

  $('fs-sing-slider')?.addEventListener('input', (e) => {
    const pct = Number(e.target.value);
    appState.vocalAttenuation = pct;
    localStorage.setItem('lirava_sing', String(pct));
    engine.setVocalAttenuation(pct);
    if ($('fs-sing-val')) $('fs-sing-val').textContent = `${pct}%`;
  });
  $('fs-sing-slider')?.addEventListener('change', (e) => {
    api('/api/settings', { method: 'POST', body: JSON.stringify({ vocalAttenuation: Number(e.target.value) }) }).catch(() => {});
  });

  $('bar-art')?.addEventListener('click', () => toggleFullscreenLyrics(true));
  $('btn-toggle-lyrics')?.addEventListener('click', () => toggleFullscreenLyrics());
  $('btn-fs-close')?.addEventListener('click', () => toggleFullscreenLyrics(false));

  $('btn-toggle-queue')?.addEventListener('click', () => {
    appState.inspectorOpen = !appState.inspectorOpen;
    renderTopBar();
  });

  $('btn-miniplayer')?.addEventListener('click', () => {
    appState.miniPlayer = !appState.miniPlayer;
    renderTopBar();
  });

  $('btn-settings-modal')?.addEventListener('click', () => openSettingsModal('audio'));
  $('btn-close-settings')?.addEventListener('click', closeSettingsModal);
  $('settings-modal')?.addEventListener('click', (e) => {
    if (e.target === $('settings-modal')) closeSettingsModal();
  });
  $('playlist-modal')?.addEventListener('click', (e) => {
    if (e.target === $('playlist-modal')) closeCreatePlaylistModal();
  });
  document.querySelectorAll('[data-stab]').forEach((btn) => {
    btn.addEventListener('click', () => {
      appState.settingsTab = btn.dataset.stab;
      renderSettingsModal();
    });
  });

  $('bar-signal')?.addEventListener('click', (e) => {
    e.stopPropagation();
    if ($('signal-popover')?.classList.contains('hidden')) openSignalPopover();
    else closeSignalPopover();
  });

  $('btn-bar-fav')?.addEventListener('click', async () => {
    const cur = appState.playback.currentTrack;
    if (!cur) return;
    const res = await api('/api/favorites/toggle', { method: 'POST', body: JSON.stringify({ track: cur }) });
    appState.favorites = res.favorites || appState.favorites;
    renderTopBar();
    renderMain();
  });

  $('btn-bar-more')?.addEventListener('click', (e) => {
    e.stopPropagation();
    const cur = appState.playback.currentTrack;
    if (cur) openContextMenu($('btn-bar-more'), cur);
  });

  ['bar-seek', 'fs-seek'].forEach((id) => {
    const el = $(id);
    if (!el) return;
    el.addEventListener('input', (e) => {
      appState.seeking = true;
      updateRangeFill(el, Number(e.target.value), 1000);
    });
    el.addEventListener('change', (e) => {
      appState.seeking = false;
      const dur = appState.playback.durationMs || appState.playback.currentTrack?.durationMs || 0;
      commitSeek((Number(e.target.value) / 1000) * dur);
    });
  });

  $('bar-volume')?.addEventListener('input', (e) => {
    const v = Number(e.target.value);
    updateRangeFill($('bar-volume'), v, 100);
    engine.setVolume(v);
  });
  $('bar-volume')?.addEventListener('change', (e) => commitVolume(Number(e.target.value)));

  $('btn-mute')?.addEventListener('click', () => {
    const cur = appState.playback.volume ?? 85;
    if (cur > 0) {
      appState.mutedPrevVol = cur;
      commitVolume(0);
    } else {
      commitVolume(appState.mutedPrevVol || 85);
    }
  });

  document.addEventListener('click', (e) => {
    const menu = $('context-menu');
    if (menu && !menu.classList.contains('hidden') && !menu.contains(e.target)) {
      closeContextMenu();
    }
    const pop = $('signal-popover');
    if (pop && !pop.classList.contains('hidden') && !pop.contains(e.target) && e.target !== $('bar-signal')) {
      closeSignalPopover();
    }
  });

  window.addEventListener('keydown', (e) => {
    if (e.key === 'Escape') {
      closeContextMenu();
      closeSignalPopover();
      closeMobileSidebar();
      if (appState.settingsOpen) return closeSettingsModal();
      if (!$('playlist-modal')?.classList.contains('hidden')) return closeCreatePlaylistModal();
      if (appState.fullscreenLyrics) return toggleFullscreenLyrics(false);
      if (appState.miniPlayer) {
        appState.miniPlayer = false;
        return renderTopBar();
      }
      if (document.activeElement === $('sidebar-search-input')) {
        $('sidebar-search-input').value = '';
        $('sidebar-search-input').blur();
      }
      return;
    }

    if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'f') {
      e.preventDefault();
      $('sidebar-search-input')?.focus();
      $('sidebar-search-input')?.select();
      return;
    }

    const tag = e.target?.tagName;
    const isInput = tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT';
    if (isInput) return;

    if (e.code === 'Space') {
      e.preventDefault();
      togglePlayPause();
    } else if (e.code === 'ArrowRight') {
      e.preventDefault();
      commitSeek((appState.playback.positionMs || 0) + 5000);
    } else if (e.code === 'ArrowLeft') {
      e.preventDefault();
      commitSeek(Math.max(0, (appState.playback.positionMs || 0) - 5000));
    } else if (e.code === 'ArrowUp') {
      e.preventDefault();
      commitVolume((appState.playback.volume ?? 85) + 5);
    } else if (e.code === 'ArrowDown') {
      e.preventDefault();
      commitVolume((appState.playback.volume ?? 85) - 5);
    } else if (e.key.toLowerCase() === 'l') {
      toggleFullscreenLyrics();
    } else if (e.key.toLowerCase() === 'q') {
      appState.inspectorOpen = !appState.inspectorOpen;
      renderTopBar();
    } else if (e.key.toLowerCase() === 'm') {
      appState.miniPlayer = !appState.miniPlayer;
      renderTopBar();
    }
  });
}

async function bootstrap() {
  bindGlobalControls();
  renderSidebar();
  renderTopBar();
  renderInspector();
  renderMain();

  try {
    await Promise.all([loadFullState(), loadLibrary()]);
  } catch (err) {
    showToast(err.message || 'Unable to connect to Lirava desktop backend');
  }
  loadOnlineSection('home');
  connectWs();
}

bootstrap();
