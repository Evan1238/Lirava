import {
  ICONS,
  esc,
  fmtTime,
  fmtTotalDuration,
  artUrlOf,
  artImgMarkup,
  codecShort,
  formatMetaLine,
  isTrackLossless,
  isTrackHiRes,
} from '/api.js';
import { EQ_LABELS, EQ_PRESETS } from '/audio-engine.js';
import { renderQrSvg } from '/qr.js';
import { t, getLang } from '/i18n.js';

function playingEqHtml(isPlaying) {
  return `<span class="am-eq-anim ${isPlaying ? '' : 'is-paused'}" aria-hidden="true"><span></span><span></span><span></span></span>`;
}

function shelfHeaderHtml(title, shelfId, extraRight = '') {
  return `
    <div class="am-section-top">
      <h2 class="am-h2" style="margin:0;">${esc(title)}</h2>
      <div class="am-btn-row">
        ${extraRight}
        <div class="am-shelf-nav">
          <button type="button" class="am-shelf-arrow" data-shelf-prev="${esc(shelfId)}" aria-label="Scroll ${esc(title)} left" title="Previous">${ICONS.backChevron}</button>
          <button type="button" class="am-shelf-arrow" data-shelf-next="${esc(shelfId)}" aria-label="Scroll ${esc(title)} right" title="Next">
            <svg viewBox="0 0 20 20" width="15" height="15" fill="none" stroke="currentColor" stroke-width="1.8" aria-hidden="true"><path d="m7.5 4.5 5.5 5.5-5.5 5.5" stroke-linecap="round" stroke-linejoin="round"/></svg>
          </button>
        </div>
      </div>
    </div>
  `;
}

export function renderStateBox({ title, desc, actionLabel, actionId, retryTab }) {
  return `
    <div class="am-state-box">
      <h2 class="am-state-title">${esc(title)}</h2>
      <p class="am-state-desc">${esc(desc)}</p>
      ${actionLabel ? `<button type="button" class="am-btn am-btn-primary" ${actionId ? `id="${esc(actionId)}"` : ''} ${retryTab ? `data-retry-tab="${esc(retryTab)}"` : ''}>${esc(actionLabel)}</button>` : ''}
    </div>
  `;
}

export function renderLoadingSkeleton(label) {
  return `
    <div class="am-section">
      <p class="am-view-sub" role="status" aria-live="polite" style="margin-bottom:16px;">${esc(label)}</p>
      <div class="am-skeleton-grid">
        ${Array.from({ length: 8 }).map(() => '<div class="am-skeleton-card" aria-hidden="true"></div>').join('')}
      </div>
    </div>
  `;
}

export function groupByAlbum(tracks, registerTrack) {
  const map = new Map();
  for (const tr of tracks) {
    if (registerTrack) registerTrack(tr);
    const albumName = (tr.album || 'Singles').trim();
    const artistName = (tr.artist || 'Unknown Artist').trim();
    const key = `${albumName}:::${artistName}`;
    if (!map.has(key)) {
      map.set(key, {
        key,
        album: albumName,
        artist: artistName,
        artworkUri: artUrlOf(tr),
        dateAddedSec: tr.dateAddedSec || 0,
        tracks: [],
      });
    }
    const bucket = map.get(key);
    bucket.tracks.push(tr);
    if ((tr.dateAddedSec || 0) > bucket.dateAddedSec) bucket.dateAddedSec = tr.dateAddedSec || 0;
    if (!bucket.artworkUri && artUrlOf(tr)) bucket.artworkUri = artUrlOf(tr);
  }
  return Array.from(map.values());
}

export function groupByArtist(tracks, registerTrack) {
  const map = new Map();
  for (const tr of tracks) {
    if (registerTrack) registerTrack(tr);
    const artistName = (tr.artist || 'Unknown Artist').trim();
    if (!map.has(artistName)) {
      map.set(artistName, {
        artist: artistName,
        artworkUri: artUrlOf(tr),
        tracks: [],
      });
    }
    const bucket = map.get(artistName);
    bucket.tracks.push(tr);
    if (!bucket.artworkUri && artUrlOf(tr)) bucket.artworkUri = artUrlOf(tr);
  }
  return Array.from(map.values()).sort((a, b) => a.artist.localeCompare(b.artist));
}

function cardArtMarkup(item, size = 176, highPriority = false, eager = false) {
  const uri = item?.artworkUri;
  if (uri && !uri.startsWith('preview://') && !uri.startsWith('content://')) {
    const priority = highPriority ? 'fetchpriority="high"' : (eager ? 'loading="eager"' : 'loading="lazy"');
    return `<img src="${esc(uri)}" width="${size}" height="${size}" alt="${esc(item.title || item.album || 'Artwork')}" ${priority} onerror="window.__liravaArtFallback(this)" />`;
  }
  return ICONS.note;
}

function catalogPayload(item) {
  const title = item.title || item.album || 'Untitled';
  const sub = item.subtitle || item.artist || '';
  return esc(JSON.stringify({
    id: item.browseId || item.id,
    kind: item.kind || (item.track || item.contentUri ? 'SONG' : 'ALBUM'),
    source: item.source || 'YOUTUBE_MUSIC',
    title,
    subtitle: sub,
    artworkUri: item.artworkUri || null,
    track: item.track || (item.contentUri ? item : null),
  }));
}

function renderCatalogItemCard(item, registerTrack, isFirstHero = false, eager = false) {
  if (item.track) registerTrack(item.track);
  else if (item.id && (item.contentUri || item.videoId)) registerTrack(item);
  const title = item.title || item.album || 'Untitled';
  const sub = item.subtitle || item.artist || '';
  const payload = catalogPayload(item);

  return `
    <div class="am-album-card" data-catalog-card="${payload}">
      <div class="am-cover-wrap">
        <button type="button" class="am-cover-trigger" data-open-catalog="${payload}" aria-label="Open ${esc(title)}">
          ${cardArtMarkup(item, 176, isFirstHero, eager)}
        </button>
        <button type="button" class="am-cover-play" data-play-catalog="${payload}" aria-label="Play ${esc(title)}">${ICONS.playSmall}</button>
      </div>
      <button type="button" class="am-card-text-btn" data-open-catalog="${payload}">
        <span class="am-card-title">${esc(title)}</span>
        <span class="am-card-sub">${esc(sub)}</span>
      </button>
    </div>
  `;
}

export function renderTrackTable(tracks, state, { listKey, allowRemoveFromPlaylistId = null, sortState = null } = {}) {
  if (!tracks || tracks.length === 0) {
    return renderStateBox({
      title: t('songs.empty_lib_title'),
      desc: t('songs.empty_lib_desc'),
      actionLabel: t('recent.empty_action'),
      actionId: 'btn-empty-folders',
    });
  }

  const curId = state.playback.currentTrack?.id;
  const favSet = new Set((state.favorites || []).map((f) => f.id));
  const sortArrow = (col) => {
    if (!sortState || sortState.col !== col) return '';
    return sortState.dir === 'asc' ? ' ▲' : ' ▼';
  };

  return `
    <div class="am-table-wrap">
      <table class="am-table">
        <thead>
          <tr>
            <th style="width:44px;text-align:center;">#</th>
            <th style="width:36%;">
              ${sortState ? `<button type="button" class="am-sort-btn" data-sort="title">${esc(t('table.title'))}${sortArrow('title')}</button>` : esc(t('table.title'))}
            </th>
            <th style="width:22%;">
              ${sortState ? `<button type="button" class="am-sort-btn" data-sort="artist">${esc(t('table.artist'))}${sortArrow('artist')}</button>` : esc(t('table.artist'))}
            </th>
            <th style="width:20%;">
              ${sortState ? `<button type="button" class="am-sort-btn" data-sort="album">${esc(t('table.album'))}${sortArrow('album')}</button>` : esc(t('table.album'))}
            </th>
            <th style="width:88px;">
              ${sortState ? `<button type="button" class="am-sort-btn" data-sort="format">${esc(t('table.format'))}${sortArrow('format')}</button>` : esc(t('table.format'))}
            </th>
            <th style="width:68px;text-align:right;">
              ${sortState ? `<button type="button" class="am-sort-btn" data-sort="duration">${esc(t('table.time'))}${sortArrow('duration')}</button>` : esc(t('table.time'))}
            </th>
            <th style="width:76px;text-align:right;"><span class="hidden">Actions</span></th>
          </tr>
        </thead>
        <tbody>
          ${tracks.map((tr, idx) => {
            state.trackRegistry.set(tr.id, tr);
            const active = tr.id === curId;
            const liked = favSet.has(tr.id);
            const qual = isTrackHiRes(tr) ? 'Hi-Res' : (isTrackLossless(tr) ? 'Lossless' : codecShort(tr));
            return `
              <tr class="am-track-row ${active ? 'playing' : ''}" data-track-id="${esc(tr.id)}" data-list-key="${esc(listKey)}" data-row-idx="${idx}">
                <td class="am-idx-cell">
                  <button type="button" class="am-row-play-trigger" data-play-list="${esc(listKey)}" data-play-idx="${idx}" aria-label="Play ${esc(tr.title)}">
                    <span class="am-row-num">${active ? playingEqHtml(state.playback.isPlaying) : idx + 1}</span>
                    <span class="am-row-play-icon">${ICONS.playSmall}</span>
                  </button>
                </td>
                <td>
                  <div class="am-title-wrap">
                    <div class="am-title-thumb">${artImgMarkup(tr, 32)}</div>
                    <button type="button" class="am-title-cell" data-play-list="${esc(listKey)}" data-play-idx="${idx}" style="border:none;background:transparent;padding:0;text-align:left;">
                      ${esc(tr.title || 'Untitled')}
                    </button>
                  </div>
                </td>
                <td style="color:var(--text-secondary);">${esc(tr.artist || 'Unknown Artist')}</td>
                <td style="color:var(--text-secondary);">${esc(tr.album || 'Singles')}</td>
                <td class="am-format-cell"><span class="am-lossless-badge">${esc(qual)}</span></td>
                <td class="tabular" style="text-align:right;color:var(--text-secondary);">${fmtTime(tr.durationMs)}</td>
                <td style="text-align:right;">
                  <div class="am-row-actions">
                    <button type="button" class="am-mini-icon ${liked ? 'active' : ''}" data-fav-id="${esc(tr.id)}" aria-label="${liked ? 'Remove from Favorites' : 'Add to Favorites'}" title="${liked ? 'Remove from Favorites' : 'Add to Favorites'}">
                      ${liked ? ICONS.heartFill : ICONS.heartOutline}
                    </button>
                    ${allowRemoveFromPlaylistId ? `
                      <button type="button" class="am-mini-icon" data-pl-remove-pl="${esc(allowRemoveFromPlaylistId)}" data-pl-remove-tr="${esc(tr.id)}" aria-label="Remove from Playlist" title="Remove from Playlist">
                        ${ICONS.trash}
                      </button>
                    ` : ''}
                    <button type="button" class="am-mini-icon" data-more-id="${esc(tr.id)}" aria-label="More options for ${esc(tr.title)}" title="More Options">
                      ${ICONS.more}
                    </button>
                  </div>
                </td>
              </tr>
            `;
          }).join('')}
        </tbody>
      </table>
    </div>
  `;
}

export function renderHomeView(state) {
  const reg = (t) => state.trackRegistry.set(t.id, t);
  const header = `
    <div class="am-view-header">
      <div>
        <h1 class="am-h1">${esc(t('nav.home'))}</h1>
      </div>
    </div>
  `;

  if (state.onlineStatus.home === 'loading') {
    return header + renderLoadingSkeleton(t('home.loading'));
  }
  if (state.onlineStatus.home === 'error' && !state.onlineHome) {
    return header + renderStateBox({
      title: t('home.error_title'),
      desc: state.onlineErrors.home || 'Network request failed while loading online shelves.',
      actionLabel: t('common.retry'),
      retryTab: 'home',
    });
  }

  const home = state.onlineHome || {};
  const hero = home.hero || [];
  const shelves = home.shelves || [];
  const radioStations = home.radioStations || [];
  const recentTracks = (state.history || []).slice(0, 12);
  const localAlbums = groupByAlbum(state.localTracks || [], reg).slice(0, 10);

  let html = header;

  // Build tall macOS Top Picks for You row (combining hero picks + top curated shelf items up to 6 cards)
  const pickPool = [...hero];
  for (const sh of shelves) {
    for (const it of (sh.items || [])) {
      if (pickPool.length >= 6) break;
      if (!pickPool.some((p) => (p.browseId || p.id) === (it.browseId || it.id))) {
        pickPool.push({ ...it, badge: sh.title });
      }
    }
    if (pickPool.length >= 6) break;
  }

  if (pickPool.length > 0) {
    html += `
      <section class="am-section" aria-label="${esc(t('home.top_picks'))}">
        ${shelfHeaderHtml(t('home.top_picks'), 'shelf-top-picks')}
        <div class="am-picks-row" id="shelf-top-picks">
          ${pickPool.map((item, idx) => {
            if (item.track) reg(item.track);
            const payload = catalogPayload(item);
            const eyebrow = item.badge || (item.kind === 'PLAYLIST' ? t('home.made_for_you') : t('home.featured'));
            return `
              <div class="am-pick-wrap">
                <div class="am-pick-eyebrow">${esc(eyebrow)}</div>
                <div class="am-pick-card" data-catalog-card="${payload}">
                  <div class="am-pick-media">
                    <button type="button" class="am-cover-trigger" data-open-catalog="${payload}" aria-label="Open ${esc(item.title)}">
                      ${cardArtMarkup(item, 224, idx === 0, idx < 4)}
                    </button>
                    <button type="button" class="am-cover-play" data-play-catalog="${payload}" aria-label="Play ${esc(item.title)}">${ICONS.playSmall}</button>
                  </div>
                  <button type="button" class="am-pick-plate am-card-text-btn" data-open-catalog="${payload}">
                    <span class="am-pick-title">${esc(item.title || 'Featured')}</span>
                    <span class="am-pick-sub">${esc(item.subtitle || '')}</span>
                  </button>
                </div>
              </div>
            `;
          }).join('')}
        </div>
      </section>
    `;
  }

  if (recentTracks.length > 0) {
    state.tempLists.recentHome = recentTracks;
    html += `
      <section class="am-section" aria-label="${esc(t('home.recent'))}">
        ${shelfHeaderHtml(t('home.recent'), 'shelf-recent-home')}
        <div class="am-shelf" id="shelf-recent-home">
          ${recentTracks.map((tr, i) => `
            <div class="am-album-card">
              <div class="am-cover-wrap">
                <button type="button" class="am-cover-trigger" data-play-list="recentHome" data-play-idx="${i}" aria-label="Play ${esc(tr.title)}">
                  ${artImgMarkup(tr, 176, false, i < 5)}
                </button>
                <button type="button" class="am-cover-play" data-play-list="recentHome" data-play-idx="${i}" aria-label="Play ${esc(tr.title)}">${ICONS.playSmall}</button>
              </div>
              <button type="button" class="am-card-text-btn" data-play-list="recentHome" data-play-idx="${i}">
                <span class="am-card-title">${esc(tr.title)}</span>
                <span class="am-card-sub">${esc(tr.artist)}</span>
              </button>
            </div>
          `).join('')}
        </div>
      </section>
    `;
  }

  if (localAlbums.length > 0) {
    html += `
      <section class="am-section" aria-label="${esc(t('home.from_library'))}">
        ${shelfHeaderHtml(t('home.from_library'), 'shelf-local-albums', `<button type="button" class="am-btn" data-go-tab="albums">${esc(t('common.see_all'))}</button>`)}
        <div class="am-shelf" id="shelf-local-albums">
          ${localAlbums.map((alb, idx) => `
            <div class="am-album-card">
              <div class="am-cover-wrap">
                <button type="button" class="am-cover-trigger" data-open-album="${esc(alb.key)}" aria-label="Open ${esc(alb.album)}">
                  ${alb.artworkUri ? `<img src="${esc(alb.artworkUri)}" width="176" height="176" alt="${esc(alb.album)}" loading="${idx < 6 ? 'eager' : 'lazy'}" onerror="window.__liravaArtFallback(this)" />` : ICONS.note}
                </button>
                <button type="button" class="am-cover-play" data-open-album="${esc(alb.key)}" aria-label="Open ${esc(alb.album)}">${ICONS.playSmall}</button>
              </div>
              <button type="button" class="am-card-text-btn" data-open-album="${esc(alb.key)}">
                <span class="am-card-title">${esc(alb.album)}</span>
                <span class="am-card-sub">${esc(alb.artist)}</span>
              </button>
            </div>
          `).join('')}
        </div>
      </section>
    `;
  }

  shelves.forEach((shelf, shelfIdx) => {
    if (!shelf.items || shelf.items.length === 0) return;
    const shelfId = `shelf-online-${shelfIdx}`;
    html += `
      <section class="am-section">
        ${shelfHeaderHtml(shelf.title, shelfId)}
        <div class="am-shelf" id="${shelfId}">
          ${shelf.items.map((item, itemIdx) => renderCatalogItemCard(item, reg, false, shelfIdx === 0 && itemIdx < 6)).join('')}
        </div>
      </section>
    `;
  });

  if (radioStations.length > 0) {
    state.tempLists.homeRadio = radioStations;
    html += `
      <section class="am-section">
        <div class="am-section-top">
          <h2 class="am-h2" style="margin:0;">${esc(t('home.radio'))}</h2>
          <button type="button" class="am-btn" data-go-tab="radio">${esc(t('home.all_stations'))}</button>
        </div>
        <div class="am-radio-grid">
          ${radioStations.slice(0, 4).map((st, idx) => {
            reg(st);
            return `
              <button type="button" class="am-radio-card" data-play-list="homeRadio" data-play-idx="${idx}">
                <div class="am-radio-art">${artImgMarkup(st, 68, false, true)}</div>
                <div style="min-width:0;">
                  <div class="am-live-tag">LIVE LOSSLESS</div>
                  <div class="am-card-title">${esc(st.title)}</div>
                  <div class="am-card-sub">${esc(st.artist)}</div>
                </div>
              </button>
            `;
          }).join('')}
        </div>
      </section>
    `;
  }

  if (pickPool.length === 0 && shelves.length === 0 && recentTracks.length === 0 && localAlbums.length === 0 && radioStations.length === 0) {
    html += renderStateBox({
      title: t('home.ready_title'),
      desc: t('home.ready_desc'),
      actionLabel: t('home.browse_radio'),
      actionId: 'btn-empty-radio',
    });
  }

  return html;
}

export function renderNewView(state) {
  const reg = (t) => state.trackRegistry.set(t.id, t);
  const header = `
    <div class="am-view-header">
      <div>
        <h1 class="am-h1">${esc(t('nav.new'))}</h1>
      </div>
    </div>
  `;

  if (state.onlineStatus.new === 'loading') {
    return header + renderLoadingSkeleton(t('new.loading'));
  }
  if (state.onlineStatus.new === 'error' && !state.onlineNew) {
    return header + renderStateBox({
      title: t('new.error_title'),
      desc: state.onlineErrors.new || 'Check your internet connection and try again.',
      actionLabel: t('common.retry'),
      retryTab: 'new',
    });
  }

  const data = state.onlineNew || {};
  const banners = data.banners || [];
  const charts = data.charts || [];
  const newReleases = data.newReleases || [];
  state.tempLists.newCharts = charts;

  let html = header;

  if (banners.length > 0) {
    html += `
      <section class="am-section">
        <div class="am-editorial-grid">
          ${banners.slice(0, 2).map((b, idx) => {
            const payload = catalogPayload(b);
            return `
              <button type="button" class="am-editorial-card" data-open-catalog="${payload}">
                <span class="am-editorial-kicker">${esc(b.badge || t('home.featured'))}</span>
                <span class="am-editorial-title">${esc(b.title)}</span>
                <span class="am-editorial-sub">${esc(b.subtitle || '')}</span>
                <div class="am-editorial-media">
                  ${cardArtMarkup(b, 560, idx === 0, true)}
                </div>
              </button>
            `;
          }).join('')}
        </div>
      </section>
    `;
  }

  if (charts.length > 0) {
    html += `
      <section class="am-section">
        <div class="am-section-top">
          <h2 class="am-h2" style="margin:0;">${esc(t('new.top_songs'))}</h2>
          <button type="button" class="am-btn am-btn-primary" data-play-list="newCharts" data-play-idx="0">${esc(t('common.play_all'))}</button>
        </div>
        <div class="am-chart-grid">
          ${charts.slice(0, 12).map((tr, i) => {
            reg(tr);
            return `
              <button type="button" class="am-chart-row" data-play-list="newCharts" data-play-idx="${i}">
                <span class="am-chart-rank">${i + 1}</span>
                <div class="am-row-thumb">${artImgMarkup(tr, 44, false, i < 6)}</div>
                <div style="flex:1;min-width:0;">
                  <div class="am-card-title">${esc(tr.title)}</div>
                  <div class="am-card-sub">${esc(tr.artist)}</div>
                </div>
                <span class="am-lossless-badge">${esc(codecShort(tr))}</span>
              </button>
            `;
          }).join('')}
        </div>
      </section>
    `;
  }

  if (newReleases.length > 0) {
    html += `
      <section class="am-section">
        <h2 class="am-h2">${esc(t('new.releases'))}</h2>
        <div class="am-card-grid">
          ${newReleases.map((item, idx) => renderCatalogItemCard(item, reg, false, idx < 6)).join('')}
        </div>
      </section>
    `;
  }

  if (banners.length === 0 && charts.length === 0 && newReleases.length === 0) {
    html += renderStateBox({
      title: t('new.empty_title'),
      desc: t('new.empty_desc'),
      actionLabel: t('common.retry'),
      retryTab: 'new',
    });
  }

  return html;
}

export function renderRadioView(state) {
  const reg = (t) => state.trackRegistry.set(t.id, t);
  const header = `
    <div class="am-view-header">
      <div>
        <h1 class="am-h1">${esc(t('nav.radio'))}</h1>
      </div>
    </div>
  `;

  if (state.onlineStatus.radio === 'loading') {
    return header + renderLoadingSkeleton(t('radio.loading'));
  }
  if (state.onlineStatus.radio === 'error' && !state.onlineRadio) {
    return header + renderStateBox({
      title: t('radio.error_title'),
      desc: state.onlineErrors.radio || 'Radio feed request failed.',
      actionLabel: t('common.retry'),
      retryTab: 'radio',
    });
  }

  const stations = state.onlineRadio?.stations || state.onlineHome?.radioStations || [];
  state.tempLists.radioStations = stations;

  if (stations.length === 0) {
    return header + renderStateBox({
      title: t('radio.empty_title'),
      desc: t('radio.empty_desc'),
      actionLabel: t('common.retry'),
      retryTab: 'radio',
    });
  }

  return `
    ${header}
    <section class="am-section">
      <h2 class="am-h2">${esc(t('radio.live_title'))}</h2>
      <div class="am-radio-grid">
        ${stations.map((st, idx) => {
          reg(st);
          return `
            <button type="button" class="am-radio-card" data-play-list="radioStations" data-play-idx="${idx}">
              <div class="am-radio-art">${artImgMarkup(st, 68, idx === 0, true)}</div>
              <div style="min-width:0;">
                <div class="am-live-tag">LIVE - ${esc(formatMetaLine(st))}</div>
                <div class="am-card-title">${esc(st.title)}</div>
                <div class="am-card-sub">${esc(st.artist)}</div>
              </div>
            </button>
          `;
        }).join('')}
      </div>
    </section>
  `;
}

export function renderRecentlyAddedView(state) {
  const reg = (t) => state.trackRegistry.set(t.id, t);
  const tracks = [...(state.localTracks || [])].sort((a, b) => (b.dateAddedSec || 0) - (a.dateAddedSec || 0));
  const albums = groupByAlbum(tracks, reg).sort((a, b) => b.dateAddedSec - a.dateAddedSec);
  const nowSec = Math.floor(Date.now() / 1000);
  const buckets = [
    { label: t('recent.today'), items: albums.filter((a) => nowSec - a.dateAddedSec <= 86400) },
    { label: t('recent.week'), items: albums.filter((a) => nowSec - a.dateAddedSec > 86400 && nowSec - a.dateAddedSec <= 7 * 86400) },
    { label: t('recent.earlier'), items: albums.filter((a) => nowSec - a.dateAddedSec > 7 * 86400) },
  ].filter((b) => b.items.length > 0);

  return `
    <div class="am-view-header">
      <div>
        <h1 class="am-h1">${esc(t('nav.recent'))}</h1>
        <p class="am-view-sub">${esc(t('recent.sub', { n: albums.length }))}</p>
      </div>
      <div class="am-btn-row">
        <button type="button" class="am-btn" id="btn-view-rescan">${esc(t('recent.rescan'))}</button>
      </div>
    </div>
    ${buckets.length === 0 ? renderStateBox({
      title: t('recent.empty_title'),
      desc: t('recent.empty_desc'),
      actionLabel: t('recent.empty_action'),
      actionId: 'btn-empty-folders',
    }) : buckets.map((bucket) => `
      <section class="am-section">
        <h2 class="am-h2">${esc(bucket.label)}</h2>
        <div class="am-card-grid">
          ${bucket.items.map((alb) => `
            <div class="am-album-card">
              <div class="am-cover-wrap">
                <button type="button" class="am-cover-trigger" data-open-album="${esc(alb.key)}" aria-label="Open ${esc(alb.album)}">
                  ${alb.artworkUri ? `<img src="${esc(alb.artworkUri)}" width="176" height="176" alt="${esc(alb.album)}" loading="lazy" onerror="window.__liravaArtFallback(this)" />` : ICONS.note}
                </button>
                <button type="button" class="am-cover-play" data-open-album="${esc(alb.key)}" aria-label="Open ${esc(alb.album)}">${ICONS.playSmall}</button>
              </div>
              <button type="button" class="am-card-text-btn" data-open-album="${esc(alb.key)}">
                <span class="am-card-title">${esc(alb.album)}</span>
                <span class="am-card-sub">${esc(alb.artist)}</span>
              </button>
            </div>
          `).join('')}
        </div>
      </section>
    `).join('')}
  `;
}

export function renderArtistsView(state) {
  const reg = (t) => state.trackRegistry.set(t.id, t);
  const artists = groupByArtist(state.localTracks || [], reg);
  const header = `
    <div class="am-view-header">
      <div>
        <h1 class="am-h1">${esc(t('nav.artists'))}</h1>
        <p class="am-view-sub">${esc(t('artists.sub', { n: artists.length }))}</p>
      </div>
    </div>
  `;

  if (artists.length === 0) {
    return header + renderStateBox({
      title: t('artists.empty_title'),
      desc: t('artists.empty_desc'),
      actionLabel: t('recent.empty_action'),
      actionId: 'btn-empty-folders',
    });
  }

  const activeArtist = artists.find((a) => a.artist === state.selectedArtist) || artists[0];
  state.selectedArtist = activeArtist.artist;
  const artistAlbums = groupByAlbum(activeArtist.tracks, reg);
  state.tempLists.artistTracks = activeArtist.tracks;

  return `
    ${header}
    <div class="am-artists-split">
      <div class="am-artist-list" role="listbox" aria-label="Artists List">
        ${artists.map((a) => `
          <button type="button" class="am-artist-row ${a.artist === activeArtist.artist ? 'active' : ''}" data-pick-artist="${esc(a.artist)}" role="option" aria-selected="${a.artist === activeArtist.artist ? 'true' : 'false'}">
            <div class="am-artist-avatar">
              ${a.artworkUri ? `<img src="${esc(a.artworkUri)}" width="34" height="34" alt="" loading="lazy" onerror="window.__liravaArtFallback(this)" />` : esc(a.artist.slice(0, 1).toUpperCase())}
            </div>
            <div style="min-width:0;flex:1;">
              <div class="am-card-title">${esc(a.artist)}</div>
              <div class="am-card-sub">${a.tracks.length} ${esc(a.tracks.length === 1 ? t('common.song') : t('common.songs'))}</div>
            </div>
          </button>
        `).join('')}
      </div>

      <div style="min-width:0;">
        <div class="am-detail-head" style="margin-bottom:20px;">
          <div class="am-detail-cover" style="width:132px;height:132px;border-radius:50%;">
            ${activeArtist.artworkUri ? `<img src="${esc(activeArtist.artworkUri)}" width="132" height="132" alt="${esc(activeArtist.artist)}" />` : ICONS.note}
          </div>
          <div class="am-detail-info">
            <h2 class="am-detail-title">${esc(activeArtist.artist)}</h2>
            <p class="am-detail-meta">${artistAlbums.length} ${esc(artistAlbums.length === 1 ? t('common.album') : t('common.albums'))} · ${activeArtist.tracks.length} ${esc(t('common.songs'))} · ${fmtTotalDuration(activeArtist.tracks)}</p>
            <div class="am-btn-row" style="margin-top:12px;">
              <button type="button" class="am-btn am-btn-primary" data-play-list="artistTracks" data-play-idx="0">${esc(t('common.play_all'))}</button>
              <button type="button" class="am-btn" data-shuffle-list="artistTracks">${esc(t('common.shuffle'))}</button>
            </div>
          </div>
        </div>

        <h3 class="am-h2" style="font-size:16px;">${esc(t('nav.albums'))}</h3>
        <div class="am-shelf" style="margin-bottom:24px;">
          ${artistAlbums.map((alb) => `
            <div class="am-album-card">
              <div class="am-cover-wrap">
                <button type="button" class="am-cover-trigger" data-open-album="${esc(alb.key)}" aria-label="Open ${esc(alb.album)}">
                  ${alb.artworkUri ? `<img src="${esc(alb.artworkUri)}" width="176" height="176" alt="${esc(alb.album)}" loading="lazy" onerror="window.__liravaArtFallback(this)" />` : ICONS.note}
                </button>
              </div>
              <button type="button" class="am-card-text-btn" data-open-album="${esc(alb.key)}">
                <span class="am-card-title">${esc(alb.album)}</span>
                <span class="am-card-sub">${alb.tracks.length} ${esc(alb.tracks.length === 1 ? t('common.song') : t('common.songs'))}</span>
              </button>
            </div>
          `).join('')}
        </div>

        <h3 class="am-h2" style="font-size:16px;">${esc(t('nav.songs'))}</h3>
        ${renderTrackTable(activeArtist.tracks, state, { listKey: 'artistTracks' })}
      </div>
    </div>
  `;
}

export function renderAlbumsView(state) {
  const reg = (t) => state.trackRegistry.set(t.id, t);
  let albums = groupByAlbum(state.localTracks || [], reg);
  const q = (state.albumFilter || '').trim().toLowerCase();
  if (q) {
    albums = albums.filter((a) => a.album.toLowerCase().includes(q) || a.artist.toLowerCase().includes(q));
  }
  if (state.albumSort === 'artist') {
    albums.sort((a, b) => a.artist.localeCompare(b.artist));
  } else if (state.albumSort === 'recent') {
    albums.sort((a, b) => b.dateAddedSec - a.dateAddedSec);
  } else {
    albums.sort((a, b) => a.album.localeCompare(b.album));
  }

  return `
    <div class="am-view-header">
      <div>
        <h1 class="am-h1">${esc(t('nav.albums'))}</h1>
        <p class="am-view-sub">${esc(t('albums.sub', { n: albums.length }))}</p>
      </div>
      <div class="am-btn-row">
        <label for="album-filter-input" class="hidden">Filter albums</label>
        <input type="search" id="album-filter-input" class="am-text-input" style="width:190px;height:30px;" placeholder="${esc(t('albums.filter_ph'))}" value="${esc(state.albumFilter || '')}" />
        <label for="album-sort-select" class="hidden">Sort albums</label>
        <select id="album-sort-select" class="am-text-input" style="width:160px;height:30px;">
          <option value="title" ${state.albumSort === 'title' ? 'selected' : ''}>${esc(t('albums.sort_title'))}</option>
          <option value="artist" ${state.albumSort === 'artist' ? 'selected' : ''}>${esc(t('albums.sort_artist'))}</option>
          <option value="recent" ${state.albumSort === 'recent' ? 'selected' : ''}>${esc(t('albums.sort_recent'))}</option>
        </select>
      </div>
    </div>
    ${albums.length === 0 ? renderStateBox({
      title: t('albums.empty_title'),
      desc: q ? t('albums.empty_filter') : t('albums.empty_lib'),
      actionLabel: q ? t('albums.clear_filter') : t('recent.empty_action'),
      actionId: q ? 'btn-clear-album-filter' : 'btn-empty-folders',
    }) : `
      <div class="am-card-grid">
        ${albums.map((alb) => `
          <div class="am-album-card">
            <div class="am-cover-wrap">
              <button type="button" class="am-cover-trigger" data-open-album="${esc(alb.key)}" aria-label="Open ${esc(alb.album)}">
                ${alb.artworkUri ? `<img src="${esc(alb.artworkUri)}" width="176" height="176" alt="${esc(alb.album)}" loading="lazy" onerror="window.__liravaArtFallback(this)" />` : ICONS.note}
              </button>
              <button type="button" class="am-cover-play" data-open-album="${esc(alb.key)}" aria-label="Open ${esc(alb.album)}">${ICONS.playSmall}</button>
            </div>
            <button type="button" class="am-card-text-btn" data-open-album="${esc(alb.key)}">
              <span class="am-card-title">${esc(alb.album)}</span>
              <span class="am-card-sub">${esc(alb.artist)}</span>
            </button>
          </div>
        `).join('')}
      </div>
    `}
  `;
}

export function renderSongsView(state, favoritesOnly = false) {
  let tracks = favoritesOnly ? [...(state.favorites || [])] : [...(state.localTracks || [])];
  const q = (state.songFilter || '').trim().toLowerCase();
  if (q) {
    tracks = tracks.filter((t) =>
      (t.title || '').toLowerCase().includes(q) ||
      (t.artist || '').toLowerCase().includes(q) ||
      (t.album || '').toLowerCase().includes(q)
    );
  }
  const sort = state.songSort || { col: 'title', dir: 'asc' };
  tracks.sort((a, b) => {
    const dir = sort.dir === 'asc' ? 1 : -1;
    if (sort.col === 'duration') return ((a.durationMs || 0) - (b.durationMs || 0)) * dir;
    if (sort.col === 'format') return codecShort(a).localeCompare(codecShort(b)) * dir;
    if (sort.col === 'artist') return (a.artist || '').localeCompare(b.artist || '') * dir;
    if (sort.col === 'album') return (a.album || '').localeCompare(b.album || '') * dir;
    return (a.title || '').localeCompare(b.title || '') * dir;
  });

  const listKey = favoritesOnly ? 'favoritesList' : 'songsList';
  state.tempLists[listKey] = tracks;

  return `
    <div class="am-view-header">
      <div>
        <h1 class="am-h1">${esc(favoritesOnly ? t('nav.favorites') : t('nav.songs'))}</h1>
        <p class="am-view-sub">${tracks.length} ${esc(tracks.length === 1 ? t('common.song') : t('common.songs'))} · ${fmtTotalDuration(tracks)}</p>
      </div>
      <div class="am-btn-row">
        <label for="song-filter-input" class="hidden">Filter songs</label>
        <input type="search" id="song-filter-input" class="am-text-input" style="width:200px;height:30px;" placeholder="${esc(t('songs.filter_ph'))}" value="${esc(state.songFilter || '')}" />
        <button type="button" class="am-btn am-btn-primary" data-play-list="${listKey}" data-play-idx="0" ${tracks.length === 0 ? 'disabled' : ''}>${ICONS.playSmall} ${esc(t('common.play'))}</button>
        <button type="button" class="am-btn" data-shuffle-list="${listKey}" ${tracks.length === 0 ? 'disabled' : ''}>${ICONS.shuffleSmall} ${esc(t('common.shuffle'))}</button>
      </div>
    </div>
    ${tracks.length === 0 ? renderStateBox({
      title: favoritesOnly ? t('songs.empty_fav_title') : t('songs.empty_lib_title'),
      desc: favoritesOnly ? t('songs.empty_fav_desc') : t('songs.empty_lib_desc'),
      actionLabel: favoritesOnly ? t('songs.browse_songs') : t('recent.empty_action'),
      actionId: favoritesOnly ? 'btn-empty-go-songs' : 'btn-empty-folders',
    }) : renderTrackTable(tracks, state, { listKey, sortState: sort })}
  `;
}

export function renderDetailView(state) {
  const detail = state.detailView;
  if (state.detailLoading) {
    return `
      <div style="margin-bottom:14px;">
        <button type="button" class="am-btn" id="btn-detail-back">${ICONS.backChevron} ${esc(t('common.back'))}</button>
      </div>
      ${renderLoadingSkeleton(t('detail.loading'))}
    `;
  }
  if (state.detailError) {
    return `
      <div style="margin-bottom:14px;">
        <button type="button" class="am-btn" id="btn-detail-back">${ICONS.backChevron} ${esc(t('common.back'))}</button>
      </div>
      ${renderStateBox({
        title: t('detail.error_title'),
        desc: state.detailError,
        actionLabel: t('common.back'),
        actionId: 'btn-detail-back-box',
      })}
    `;
  }

  let title = '';
  let subtitle = '';
  let artworkUri = null;
  let tracks = [];
  let playlistId = null;

  if (state.tab === 'playlist') {
    const pl = (state.playlists || []).find((p) => p.id === state.activePlaylistId);
    if (!pl) {
      return renderStateBox({
        title: t('detail.pl_not_found'),
        desc: t('detail.pl_deleted'),
        actionLabel: t('detail.go_home'),
        actionId: 'btn-empty-home',
      });
    }
    title = pl.name;
    subtitle = t('common.personal_playlist');
    tracks = pl.tracks || [];
    artworkUri = artUrlOf(tracks[0]);
    playlistId = pl.id;
  } else if (state.tab === 'album') {
    const albums = groupByAlbum(state.localTracks || [], (t) => state.trackRegistry.set(t.id, t));
    const alb = albums.find((a) => a.key === state.selectedAlbumKey);
    if (!alb) {
      return renderStateBox({
        title: t('detail.alb_not_found'),
        desc: t('detail.alb_deleted'),
        actionLabel: t('detail.browse_albums'),
        actionId: 'btn-empty-albums',
      });
    }
    title = alb.album;
    subtitle = alb.artist;
    tracks = alb.tracks;
    artworkUri = alb.artworkUri;
  } else if (detail) {
    title = detail.title;
    subtitle = detail.subtitle || t('common.online_collection');
    tracks = detail.tracks || [];
    artworkUri = detail.artworkUri || artUrlOf(tracks[0]);
  }

  const listKey = 'detailTracks';
  state.tempLists[listKey] = tracks;
  const losslessCount = tracks.filter((t) => isTrackLossless(t)).length;

  return `
    <div style="margin-bottom:16px;">
      <button type="button" class="am-btn" id="btn-detail-back">${ICONS.backChevron} ${esc(t('common.back'))}</button>
    </div>
    <div class="am-detail-head">
      <div class="am-detail-cover">
        ${artworkUri ? `<img src="${esc(artworkUri)}" width="232" height="232" alt="${esc(title)}" fetchpriority="high" onerror="window.__liravaArtFallback(this)" />` : ICONS.note}
      </div>
      <div class="am-detail-info">
        <h1 class="am-detail-title">${esc(title)}</h1>
        <div class="am-detail-artist">${esc(subtitle)}</div>
        <div class="am-detail-meta">
          ${tracks.length} ${esc(tracks.length === 1 ? t('common.song') : t('common.songs'))} · ${fmtTotalDuration(tracks)}${losslessCount > 0 ? ' · Lossless' : ''}
        </div>
        <div class="am-btn-row" style="margin-top:16px;">
          <button type="button" class="am-btn am-btn-primary" data-play-list="${listKey}" data-play-idx="0" ${tracks.length === 0 ? 'disabled' : ''}>${ICONS.playSmall} ${esc(t('common.play'))}</button>
          <button type="button" class="am-btn" data-shuffle-list="${listKey}" ${tracks.length === 0 ? 'disabled' : ''}>${ICONS.shuffleSmall} ${esc(t('common.shuffle'))}</button>
          ${playlistId ? `<button type="button" class="am-btn" id="btn-delete-playlist" data-del-pl="${esc(playlistId)}">${esc(t('common.delete_playlist'))}</button>` : ''}
        </div>
      </div>
    </div>
    ${renderTrackTable(tracks, state, { listKey, allowRemoveFromPlaylistId: playlistId })}
  `;
}

export function renderSearchView(state) {
  const reg = (t) => state.trackRegistry.set(t.id, t);
  const q = (state.searchQuery || '').trim();
  const filter = state.searchFilter || 'all';
  const localMatches = q
    ? (state.localTracks || []).filter((t) =>
        (t.title || '').toLowerCase().includes(q.toLowerCase()) ||
        (t.artist || '').toLowerCase().includes(q.toLowerCase()) ||
        (t.album || '').toLowerCase().includes(q.toLowerCase())
      )
    : [];

  const online = state.searchOnline || { tracks: [], albums: [], artists: [] };
  const onlineTracks = online.tracks || [];
  let combinedTracks = [];
  if (filter === 'local') combinedTracks = localMatches;
  else if (filter === 'lossless') combinedTracks = [...localMatches, ...onlineTracks].filter((t) => isTrackLossless(t));
  else if (filter === 'online') combinedTracks = onlineTracks;
  else combinedTracks = [...localMatches, ...onlineTracks];

  state.tempLists.searchTracks = combinedTracks;

  return `
    <div class="am-view-header">
      <div>
        <h1 class="am-h1">${esc(t('nav.search'))}</h1>
        <p class="am-view-sub">${q ? esc(t('search.results', { q })) : esc(t('search.sub_default'))}</p>
      </div>
      <div class="am-chips" role="group" aria-label="Search Scope">
        ${[
          ['all', t('search.all')],
          ['local', t('search.local')],
          ['lossless', t('search.lossless')],
          ['online', t('search.online')],
        ].map(([id, label]) => `
          <button type="button" class="am-chip ${filter === id ? 'active' : ''}" data-search-filter="${id}">${esc(label)}</button>
        `).join('')}
      </div>
    </div>
    ${!q ? renderStateBox({
      title: t('search.empty_title'),
      desc: t('search.empty_desc'),
      actionLabel: t('search.focus_btn'),
      actionId: 'btn-focus-search',
    }) : state.onlineStatus.search === 'loading' && combinedTracks.length === 0 ? renderLoadingSkeleton(t('search.searching', { q })) : `
      ${(online.albums || []).length > 0 && filter !== 'local' ? `
        <section class="am-section">
          ${shelfHeaderHtml(t('nav.albums'), 'shelf-search-albums')}
          <div class="am-shelf" id="shelf-search-albums">
            ${online.albums.map((a) => renderCatalogItemCard(a, reg)).join('')}
          </div>
        </section>
      ` : ''}
      <section class="am-section">
        <h2 class="am-h2">${esc(t('search.songs_count', { n: combinedTracks.length }))}</h2>
        ${combinedTracks.length > 0
          ? renderTrackTable(combinedTracks, state, { listKey: 'searchTracks' })
          : renderStateBox({
              title: t('search.no_match'),
              desc: t('search.no_match_desc', { q, f: filter }),
              actionLabel: t('search.show_all'),
              actionId: 'btn-reset-search-filter',
            })}
      </section>
    `}
  `;
}

export function renderLiravaLinkView(state) {
  const ips = state.lanAddresses || [];
  const activeHost = state.selectedLanHost && ips.some((i) => i.address === state.selectedLanHost)
    ? state.selectedLanHost
    : (ips[0]?.address || '127.0.0.1');
  state.selectedLanHost = activeHost;
  const port = state.port || 48731;
  const hostname = state.hostname || 'Lirava Desktop';
  const qrPayload = `lirava://pair?host=${activeHost}&port=${port}&pin=${state.pin}&name=${encodeURIComponent(hostname)}`;
  const qrSvg = renderQrSvg(qrPayload, 180);

  return `
    <div class="am-view-header">
      <div>
        <h1 class="am-h1">Lirava Link</h1>
        <p class="am-view-sub">${esc(t('link.sub'))}</p>
      </div>
    </div>

    <div class="am-link-grid">
      <section class="am-panel" aria-label="Device Pairing">
        <h2 class="am-h2">${esc(t('link.pair_title'))}</h2>
        <div style="display:flex;gap:20px;align-items:center;flex-wrap:wrap;margin-bottom:16px;">
          <div class="am-qr-frame">${qrSvg}</div>
          <div>
            <div class="am-field-label">${esc(t('link.pin_label'))}</div>
            <div class="am-pin-box" id="link-pin-display">${esc(state.pin || '------')}</div>
            <div style="margin-top:10px;">
              <button type="button" class="am-btn" id="btn-rotate-pin">${esc(t('link.rotate_pin'))}</button>
            </div>
          </div>
        </div>

        <label for="link-ip-select" class="am-field-label">${esc(t('link.ip_label', { port: state.discoveryPort || 48732 }))}</label>
        <select id="link-ip-select" class="am-text-input" style="margin-bottom:12px;">
          ${ips.length > 0
            ? ips.map((ip) => `<option value="${esc(ip.address)}" ${ip.address === activeHost ? 'selected' : ''}>${esc(ip.address)} (${esc(ip.interface)})</option>`).join('')
            : `<option value="127.0.0.1">127.0.0.1 (Loopback / USB ADB)</option>`}
        </select>

        <div class="am-field-label">${esc(t('link.usb_label'))}</div>
        <div class="am-code-line">adb reverse tcp:${port} tcp:${port}</div>
      </section>

      <section class="am-panel" aria-label="Connected Phones and Handoff">
        <h2 class="am-h2">${esc(t('link.connected_title'))}</h2>
        <div class="am-btn-row" style="margin-bottom:16px;">
          <button type="button" class="am-btn am-btn-primary" id="btn-sync-handoff-phone">${esc(t('link.handoff_btn'))}</button>
        </div>

        <div class="am-field-label">${esc(t('link.active_conn', { n: (state.connectedPhones || []).length }))}</div>
        ${(state.connectedPhones || []).length > 0 ? state.connectedPhones.map((p) => `
          <div class="am-device-row">
            <div style="display:flex;align-items:center;gap:8px;">
              <span class="am-link-dot" aria-hidden="true"></span>
              <div>
                <div class="am-card-title">${esc(p.deviceName || 'Android Phone')}</div>
                <div class="am-card-sub">${esc(t('link.connected_ws'))}</div>
              </div>
            </div>
          </div>
        `).join('') : `<p class="am-view-sub" style="margin-bottom:16px;">${esc(t('link.no_phone'))}</p>`}

        <div class="am-field-label" style="margin-top:16px;">${esc(t('link.paired_devices', { n: (state.pairedDevices || []).length }))}</div>
        ${(state.pairedDevices || []).length > 0 ? state.pairedDevices.map((d) => `
          <div class="am-device-row">
            <div>
              <div class="am-card-title">${esc(d.deviceName || 'Android Device')}</div>
              <div class="am-card-sub">${esc(t('link.paired_on', { date: new Date(d.pairedAtMs || Date.now()).toLocaleDateString() }))}</div>
            </div>
            ${d.token ? `<button type="button" class="am-btn" data-unpair-token="${esc(d.token)}">${esc(t('link.unpair'))}</button>` : ''}
          </div>
        `).join('') : `<p class="am-view-sub">${esc(t('link.no_paired'))}</p>`}
      </section>
    </div>
  `;
}

export function renderSettingsModalBody(state) {
  const tab = state.settingsTab || 'audio';
  const pb = state.playback;
  const lang = state.language || getLang();

  if (tab === 'audio') {
    const engineMode = state.engineMode || 'webaudio';
    return `
      <div class="am-setting-row">
        <div>
          <div class="am-card-title">${esc(t('settings.language'))}</div>
          <div class="am-card-sub">${esc(t('settings.language_desc'))}</div>
        </div>
        <select id="set-language" class="am-text-input" style="width:170px;" aria-label="${esc(t('settings.language'))}">
          <option value="en" ${lang === 'en' ? 'selected' : ''}>English</option>
          <option value="id" ${lang === 'id' ? 'selected' : ''}>Bahasa Indonesia</option>
        </select>
      </div>

      <div class="am-setting-row">
        <div>
          <div class="am-card-title">${esc(t('settings.theme'))}</div>
          <div class="am-card-sub">${esc(t('settings.theme_desc'))}</div>
        </div>
        <select id="set-theme" class="am-text-input" style="width:170px;" aria-label="${esc(t('settings.theme'))}">
          <option value="dark" ${state.theme === 'dark' ? 'selected' : ''}>${esc(t('nav.dark_mode'))}</option>
          <option value="light" ${state.theme === 'light' ? 'selected' : ''}>${esc(t('nav.light_mode'))}</option>
        </select>
      </div>

      <div class="am-setting-row">
        <div>
          <div class="am-card-title">${esc(t('settings.engine'))}</div>
          <div class="am-card-sub">${esc(pb.mpvAvailable ? t('settings.engine_mpv_desc') : t('settings.engine_web_desc'))}</div>
        </div>
        <select id="set-engine" class="am-text-input" style="width:180px;" aria-label="${esc(t('settings.engine'))}">
          <option value="mpv" ${engineMode === 'mpv' ? 'selected' : ''} ${!pb.mpvAvailable ? 'disabled' : ''}>mpv Pure Direct</option>
          <option value="webaudio" ${engineMode === 'webaudio' ? 'selected' : ''}>WebAudio DSP</option>
        </select>
      </div>

      <div class="am-setting-row">
        <div>
          <div class="am-card-title">${esc(t('settings.puredirect'))}</div>
          <div class="am-card-sub">${esc(t('settings.puredirect_desc'))}</div>
        </div>
        <input type="checkbox" id="set-puredirect" ${pb.pureDirect ? 'checked' : ''} aria-label="${esc(t('settings.puredirect'))}" />
      </div>

      <div class="am-setting-row">
        <div>
          <div class="am-card-title">${esc(t('settings.speed', { v: Number(pb.speed || 1).toFixed(2) }))}</div>
          <div class="am-card-sub">${esc(t('settings.speed_desc'))}</div>
        </div>
        <input type="range" id="set-speed" min="0.5" max="2.0" step="0.05" value="${pb.speed || 1.0}" style="width:160px;accent-color:var(--accent);" aria-label="${esc(t('settings.speed', { v: Number(pb.speed || 1).toFixed(2) }))}" />
      </div>

      <div class="am-setting-row">
        <div>
          <div class="am-card-title">${esc(t('settings.crossfade', { v: state.crossfadeSec || 0 }))}</div>
          <div class="am-card-sub">${esc(t('settings.crossfade_desc'))}</div>
        </div>
        <input type="range" id="set-crossfade" min="0" max="8" step="1" value="${state.crossfadeSec || 0}" style="width:160px;accent-color:var(--accent);" aria-label="${esc(t('settings.crossfade', { v: state.crossfadeSec || 0 }))}" />
      </div>
    `;
  }

  if (tab === 'eq') {
    const bands = pb.eqBands || [0, 0, 0, 0, 0, 0, 0, 0, 0, 0];
    return `
      <div class="am-setting-row" style="padding-top:0;">
        <div>
          <div class="am-card-title">${esc(t('settings.eq_title'))}</div>
          <div class="am-card-sub">${esc(t('settings.eq_desc'))}</div>
        </div>
        <label style="display:inline-flex;align-items:center;gap:8px;font-weight:600;">
          <input type="checkbox" id="set-eq-enabled" ${pb.eqEnabled ? 'checked' : ''} />
          ${esc(t('settings.eq_enabled'))}
        </label>
      </div>

      <div class="am-chips" style="margin-top:12px;" role="group" aria-label="Equalizer Presets">
        ${Object.keys(EQ_PRESETS).map((name) => `
          <button type="button" class="am-chip" data-eq-preset="${esc(name)}">${esc(name)}</button>
        `).join('')}
      </div>

      <div class="am-eq-grid">
        ${EQ_LABELS.map((lbl, i) => `
          <div class="am-eq-col">
            <span class="am-eq-db" id="eq-val-${i}">${bands[i] > 0 ? '+' : ''}${Number(bands[i] || 0).toFixed(1)}</span>
            <input type="range" class="am-eq-slider" min="-12" max="12" step="0.5" value="${bands[i] || 0}" data-eq-band="${i}" aria-label="${lbl} Equalizer Band" />
            <span class="am-eq-hz">${lbl}</span>
          </div>
        `).join('')}
      </div>
    `;
  }

  const folders = state.musicFolders || [];
  return `
    <form id="add-folder-form" style="display:flex;gap:8px;margin-bottom:16px;">
      <label for="new-folder-path" class="hidden">Music Folder Path</label>
      <input type="text" id="new-folder-path" class="am-text-input" placeholder="/path/to/Music" required />
      <button type="submit" class="am-btn am-btn-primary">${esc(t('settings.add_folder'))}</button>
    </form>

    <div class="am-field-label">${esc(t('settings.folders_label'))}</div>
    ${folders.map((folder) => {
      const isSyncDir = folder === state.syncDir;
      return `
        <div class="am-device-row">
          <div style="min-width:0;">
            <div class="am-card-title">${esc(folder)}</div>
            <div class="am-card-sub">${esc(isSyncDir ? t('settings.sync_folder') : t('settings.local_folder'))}</div>
          </div>
          ${isSyncDir ? '' : `<button type="button" class="am-btn" data-remove-folder="${esc(folder)}">${esc(t('settings.remove'))}</button>`}
        </div>
      `;
    }).join('')}

    <div style="margin-top:16px;">
      <button type="button" class="am-btn am-btn-primary" id="btn-modal-rescan">${esc(t('settings.rescan_all'))}</button>
    </div>
  `;
}
