// WebAudio DSP playback engine with 10-band BiquadFilterNode EQ, Apple Music Sing mid-band vocal attenuation,
// and dual-deck crossfade/gapless scheduling.

export const EQ_FREQUENCIES = [31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000];
export const EQ_LABELS = ['31Hz', '62Hz', '125Hz', '250Hz', '500Hz', '1kHz', '2kHz', '4kHz', '8kHz', '16kHz'];

export const EQ_PRESETS = {
  Flat: [0, 0, 0, 0, 0, 0, 0, 0, 0, 0],
  Acoustic: [3, 2, 1, 1, 2, 1, 2, 3, 3, 2],
  'Bass Boost': [6, 5, 4, 2, 0, 0, 0, 0, 0, 0],
  Electronic: [4, 3.5, 1, 0, -1, 1, 0, 2, 3.5, 4],
  Jazz: [3, 2, 1, 2, -1, -1, 0, 1, 2, 3],
  Rock: [4, 3, 2, 0, -1, -0.5, 1, 2.5, 3.5, 4],
  Vocal: [-2, -1.5, -1, 1, 3.5, 4.5, 4, 2.5, 1, 0],
};

export class WebAudioEngine {
  constructor(callbacks = {}) {
    this.callbacks = callbacks; // onTick, onEnded, onError, onStateChange
    this.ctx = null;
    this.decks = [this._createDeck(0), this._createDeck(1)];
    this.activeDeckIdx = 0;
    this.masterGain = null;
    this.eqFilters = [];
    this.vocalBand = null;
    this.vocalCancelGain = null;
    this.analyser = null;

    this.eqEnabled = false;
    this.eqBands = new Array(10).fill(0);
    this.volume = 85;
    this.speed = 1.0;
    this.vocalAttenuation = 0; // 0..100
    this.crossfadeSec = 0; // 0..8
    this.currentTrack = null;
    this.isPlaying = false;
    this._tickTimer = null;
    this._crossfading = false;
    this._loadSeq = 0;
    this._pendingLoadTrackId = null;
  }

  isStarting(trackId = null) {
    if (!this._pendingLoadTrackId) return false;
    return trackId ? this._pendingLoadTrackId === trackId : true;
  }

  _createDeck(idx) {
    const audio = new Audio();
    audio.preload = 'auto';
    audio.crossOrigin = 'anonymous';
    audio.dataset.deck = String(idx);
    return {
      idx,
      audio,
      source: null,
      deckGain: null,
      bypassCors: false,
      trackId: null,
    };
  }

  ensureContext() {
    if (!this.ctx) {
      const AudioCtx = window.AudioContext || window.webkitAudioContext;
      this.ctx = new AudioCtx();

      this.masterGain = this.ctx.createGain();
      this.masterGain.gain.value = this.volume / 100;

      // 10-band peaking EQ chain
      let prev = this.ctx.createGain(); // pre-EQ bus
      this.preEqBus = prev;

      this.eqFilters = EQ_FREQUENCIES.map((freq, i) => {
        const filter = this.ctx.createBiquadFilter();
        if (i === 0) filter.type = 'lowshelf';
        else if (i === EQ_FREQUENCIES.length - 1) filter.type = 'highshelf';
        else filter.type = 'peaking';
        filter.frequency.value = freq;
        filter.Q.value = 1.4;
        filter.gain.value = this.eqEnabled ? (this.eqBands[i] || 0) : 0;
        prev.connect(filter);
        prev = filter;
        return filter;
      });

      // Apple Music Sing: Mid-channel vocal-formant cancellation bus
      // Splits stereo L/R, isolates center (L+R)*0.5 in 300-3500 Hz, and subtracts from L and R.
      this.singInput = this.ctx.createGain();
      prev.connect(this.singInput);

      this.singDry = this.ctx.createGain();
      this.singInput.connect(this.singDry);
      this.singDry.connect(this.masterGain);

      this.splitter = this.ctx.createChannelSplitter(2);
      this.singInput.connect(this.splitter);

      this.midSum = this.ctx.createGain();
      this.midSum.gain.value = 0.5;
      this.splitter.connect(this.midSum, 0);
      this.splitter.connect(this.midSum, 1);

      this.vocalBand = this.ctx.createBiquadFilter();
      this.vocalBand.type = 'bandpass';
      this.vocalBand.frequency.value = 1350;
      this.vocalBand.Q.value = 0.65;
      this.midSum.connect(this.vocalBand);

      this.vocalCancelGain = this.ctx.createGain();
      this.vocalCancelGain.gain.value = -(this.vocalAttenuation / 100) * 0.92;
      this.vocalBand.connect(this.vocalCancelGain);

      // Subtract center vocal equally from both channels
      this.vocalMerger = this.ctx.createChannelMerger(2);
      this.vocalCancelGain.connect(this.vocalMerger, 0, 0);
      this.vocalCancelGain.connect(this.vocalMerger, 0, 1);
      this.vocalMerger.connect(this.masterGain);

      this.analyser = this.ctx.createAnalyser();
      this.analyser.fftSize = 128;
      this.masterGain.connect(this.analyser);
      this.analyser.connect(this.ctx.destination);

      for (const deck of this.decks) {
        this._wireDeck(deck);
      }
    }
    if (this.ctx.state === 'suspended') {
      this.ctx.resume().catch(() => {});
    }
  }

  _wireDeck(deck) {
    if (!this.ctx || deck.source) return;
    deck.deckGain = this.ctx.createGain();
    deck.deckGain.gain.value = deck.idx === this.activeDeckIdx ? 1 : 0;
    try {
      deck.source = this.ctx.createMediaElementSource(deck.audio);
      deck.source.connect(deck.deckGain);
      deck.deckGain.connect(this.preEqBus);
    } catch (_) {
      deck.bypassCors = true;
    }

    deck.audio.addEventListener('ended', () => {
      if (deck.idx !== this.activeDeckIdx) return;
      this.isPlaying = false;
      this._stopTicker();
      this.callbacks.onEnded?.();
    });

    deck.audio.addEventListener('loadedmetadata', () => {
      if (deck.idx !== this.activeDeckIdx) return;
      const durMs = Number.isFinite(deck.audio.duration) ? Math.round(deck.audio.duration * 1000) : 0;
      if (durMs > 0) this.callbacks.onDuration?.(durMs);
    });

    deck.audio.addEventListener('error', () => {
      if (deck.idx !== this.activeDeckIdx) return;
      this.callbacks.onError?.('Unable to decode or stream this audio source.');
    });
  }

  _activeDeck() {
    return this.decks[this.activeDeckIdx];
  }

  _standbyDeck() {
    return this.decks[1 - this.activeDeckIdx];
  }

  async loadAndPlay(track, streamUrl, startMs = 0) {
    const seq = ++this._loadSeq;
    this._pendingLoadTrackId = track?.id || '__loading__';
    this.ensureContext();
    this.currentTrack = track;

    try {
      const prevDeck = this._activeDeck();
      const useCrossfade = this.crossfadeSec > 0 && this.isPlaying && !prevDeck.audio.paused;

      if (useCrossfade) {
        const nextDeck = this._standbyDeck();
        this.activeDeckIdx = nextDeck.idx;
        this._prepareDeckSource(nextDeck, streamUrl, track?.id);
        nextDeck.audio.playbackRate = this.speed;
        if (startMs > 0) nextDeck.audio.currentTime = startMs / 1000;

        const now = this.ctx.currentTime;
        const fade = Math.min(this.crossfadeSec, 8);
        if (prevDeck.deckGain && nextDeck.deckGain) {
          prevDeck.deckGain.gain.cancelScheduledValues(now);
          prevDeck.deckGain.gain.setValueAtTime(prevDeck.deckGain.gain.value, now);
          prevDeck.deckGain.gain.linearRampToValueAtTime(0, now + fade);

          nextDeck.deckGain.gain.cancelScheduledValues(now);
          nextDeck.deckGain.gain.setValueAtTime(0.001, now);
          nextDeck.deckGain.gain.linearRampToValueAtTime(1, now + fade);
        }
        try {
          await nextDeck.audio.play();
          if (seq !== this._loadSeq) return;
          this.isPlaying = true;
          this._startTicker();
          setTimeout(() => {
            if (this.activeDeckIdx !== prevDeck.idx) {
              prevDeck.audio.pause();
              prevDeck.audio.currentTime = 0;
            }
          }, fade * 1000 + 80);
        } catch (err) {
          if (err?.name === 'AbortError' || seq !== this._loadSeq) return;
          this.isPlaying = false;
          this.callbacks.onError?.(err?.message || 'Playback blocked or stream failed.');
        }
        return;
      }

      prevDeck.audio.pause();
      const deck = this._activeDeck();
      if (deck.deckGain && this.ctx) {
        deck.deckGain.gain.setValueAtTime(1, this.ctx.currentTime);
      }
      this._prepareDeckSource(deck, streamUrl, track?.id);
      deck.audio.playbackRate = this.speed;
      if (startMs > 0) {
        const applySeek = () => {
          try { deck.audio.currentTime = startMs / 1000; } catch (_) {}
        };
        if (deck.audio.readyState >= 1) applySeek();
        else deck.audio.addEventListener('loadedmetadata', applySeek, { once: true });
      }
      try {
        await deck.audio.play();
        if (seq !== this._loadSeq) return;
        this.isPlaying = true;
        this._startTicker();
      } catch (err) {
        if (err?.name === 'AbortError' || seq !== this._loadSeq) return;
        this.isPlaying = false;
        this.callbacks.onError?.(err?.message || 'Playback could not start.');
      }
    } finally {
      if (seq === this._loadSeq) {
        this._pendingLoadTrackId = null;
      }
    }
  }

  _prepareDeckSource(deck, streamUrl, trackId) {
    deck.trackId = trackId || null;
    if (deck.audio.src !== streamUrl) {
      deck.audio.src = streamUrl;
      deck.audio.load();
    }
    deck.audio.volume = deck.bypassCors ? this.volume / 100 : 1;
  }

  async togglePlay() {
    this.ensureContext();
    const deck = this._activeDeck();
    if (!deck.audio.src) return false;
    if (this._pendingLoadTrackId) return this.isPlaying;
    if (deck.audio.paused) {
      try {
        await deck.audio.play();
        this.isPlaying = true;
        this._startTicker();
      } catch (err) {
        if (err?.name !== 'AbortError') {
          this.isPlaying = false;
          this.callbacks.onError?.(err?.message || 'Playback could not resume.');
        }
      }
    } else {
      deck.audio.pause();
      this.isPlaying = false;
      this._stopTicker();
    }
    return this.isPlaying;
  }

  pause() {
    this._loadSeq++;
    this._pendingLoadTrackId = null;
    const deck = this._activeDeck();
    deck.audio.pause();
    this.isPlaying = false;
    this._stopTicker();
  }

  stop() {
    this._loadSeq++;
    this._pendingLoadTrackId = null;
    for (const d of this.decks) {
      d.audio.pause();
      d.audio.removeAttribute('src');
      d.audio.load();
    }
    this.isPlaying = false;
    this._stopTicker();
  }

  seek(positionMs) {
    const deck = this._activeDeck();
    if (!deck.audio.src) return;
    const targetSec = Math.max(0, (positionMs || 0) / 1000);
    try {
      deck.audio.currentTime = targetSec;
    } catch (_) {}
  }

  setVolume(vol) {
    this.volume = Math.max(0, Math.min(100, Number(vol) || 0));
    if (this.masterGain && this.ctx) {
      this.masterGain.gain.setTargetAtTime(this.volume / 100, this.ctx.currentTime, 0.02);
    }
    const deck = this._activeDeck();
    if (deck.bypassCors) deck.audio.volume = this.volume / 100;
  }

  setSpeed(speed) {
    this.speed = Math.max(0.5, Math.min(2.0, Number(speed) || 1.0));
    for (const d of this.decks) {
      d.audio.playbackRate = this.speed;
    }
  }

  setEq(enabled, bands) {
    this.eqEnabled = Boolean(enabled);
    if (Array.isArray(bands) && bands.length === 10) {
      this.eqBands = bands.map((v) => Math.max(-12, Math.min(12, Number(v) || 0)));
    }
    if (this.eqFilters.length === 10 && this.ctx) {
      this.eqFilters.forEach((f, i) => {
        const target = this.eqEnabled ? this.eqBands[i] : 0;
        f.gain.setTargetAtTime(target, this.ctx.currentTime, 0.02);
      });
    }
  }

  setVocalAttenuation(percent) {
    this.vocalAttenuation = Math.max(0, Math.min(100, Number(percent) || 0));
    if (this.vocalCancelGain && this.ctx) {
      const target = -(this.vocalAttenuation / 100) * 0.92;
      this.vocalCancelGain.gain.setTargetAtTime(target, this.ctx.currentTime, 0.025);
    }
  }

  setCrossfade(sec) {
    this.crossfadeSec = Math.max(0, Math.min(8, Number(sec) || 0));
  }

  getPositionMs() {
    const deck = this._activeDeck();
    return Math.round((deck.audio.currentTime || 0) * 1000);
  }

  getDurationMs() {
    const deck = this._activeDeck();
    return Number.isFinite(deck.audio.duration) ? Math.round(deck.audio.duration * 1000) : 0;
  }

  _startTicker() {
    this._stopTicker();
    this._tickTimer = setInterval(() => {
      const deck = this._activeDeck();
      const posMs = Math.round((deck.audio.currentTime || 0) * 1000);
      const durMs = Number.isFinite(deck.audio.duration) ? Math.round(deck.audio.duration * 1000) : 0;
      this.callbacks.onTick?.(posMs, durMs, !deck.audio.paused);
    }, 250);
  }

  _stopTicker() {
    if (this._tickTimer) {
      clearInterval(this._tickTimer);
      this._tickTimer = null;
    }
  }
}
