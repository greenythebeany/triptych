import { Player } from './player.js';
import { isAndroid } from './platform.js';
import { isDownloaded, getLocalUri, getLocalImageUri } from './downloads.js';
import { isLocalMediaUrl } from './localLibrary.js';
import { getDeviceId, getClientVersion } from './jellyfin.js';

// Android playback through Media3 (PlaybackService.java, driven via
// NativePlayerPlugin.java) instead of the WebView's <audio>: keeps playing in
// the background and with the app closed, and is what the notification, lock
// screen, Bluetooth/steering-wheel buttons and Android Auto control.
//
// The queue logic (shuffle, "Add to queue", smart shuffle...) stays in
// Player; this sends the resulting queue to the native player and follows
// what it reports back. Changes made outside the app -- a skip from the car
// or headphones, a song ending -- arrive as 'state' events. `audio` is a
// stand-in for the <audio> element with the parts app.js, connect.js and
// canvasVideo.js read (paused, currentTime, duration, muted, play, pause).
//
// No crossfade: ExoPlayer plays gapless, but doesn't blend songs.

function plugin() {
  return window.Capacitor?.Plugins?.TriptychPlayer || null;
}

export function hasNativePlayer() {
  return isAndroid && !!window.Capacitor?.isPluginAvailable?.('TriptychPlayer') && !!plugin();
}

class NativeAudio {
  constructor(player) {
    this._player = player;
    this._muted = false;
    this.volume = 1;
    this.playbackRate = 1;
  }

  get paused() {
    return !this._player._state.playWhenReady;
  }

  get currentTime() {
    return this._player._positionSeconds();
  }

  set currentTime(seconds) {
    this._player.seekTo(seconds);
  }

  get duration() {
    const ms = this._player._state.durationMs;
    return ms > 0 ? ms / 1000 : NaN;
  }

  get muted() {
    return this._muted;
  }

  set muted(value) {
    this._muted = !!value;
    plugin()?.setConfig({ muted: this._muted }).catch(() => {});
  }

  get src() {
    return '';
  }

  play() {
    return this._player._nativePlay();
  }

  pause() {
    this._player._nativePause();
  }

  addEventListener() {}
  removeEventListener() {}
}

export class NativePlayer extends Player {
  // Read by Player's constructor: ExoPlayer holds audio focus itself.
  static nativePlayback = true;

  constructor(jellyfin, getBitrateKbps = () => 0) {
    super(jellyfin, getBitrateKbps);
    this._native = new NativeAudio(this);
    this._state = { playWhenReady: false, playing: false, positionMs: 0, durationMs: -1, index: -1, id: null, count: 0, at: Date.now() };
    // Ids of the queue last sent, to tell an edit from a plain skip.
    this._sentSignature = null;
    // Native calls run one after another, in the order they were made.
    this._ops = Promise.resolve();
    this._pendingOps = 0;
    this._tick = null;
    this._bitrateSent = null;
    this._adopted = false;
    this._startPositionMs = 0;

    const native = plugin();
    native.addListener('state', (s) => this._onState(s));
    native.addListener('playsPending', () => this._drainPlays());
    // The car's shuffle button, while the app runs.
    native.addListener('command', (c) => {
      if (c?.action !== 'shuffle') return;
      this.toggleShuffle();
      this._emit('shufflechange');
    });
    native.addListener('error', (e) => console.error('[player] native playback error:', e?.code, e?.message));
    native.setConfig({
      deviceId: getDeviceId(),
      clientVersion: getClientVersion(),
      bitrateKbps: this.getBitrateKbps() || 0,
      baseVolume: this.baseVolume,
      replayGain: this.replayGainEnabled
    }).catch(() => {});
    this._bitrateSent = this.getBitrateKbps() || 0;
    // Music started from the car (or still playing from before the app was
    // reopened) becomes the app's queue.
    this._ready = native.getState({ withItems: true }).then((s) => {
      if (s?.count > 0 && s.items?.length) this._adopt(s);
      else if (s) this._applyState(s);
    }).catch(() => {});
    this._drainPlays();
  }

  get audio() {
    return this._native;
  }

  get position() {
    return this._positionSeconds();
  }

  _positionSeconds() {
    const s = this._state;
    let ms = s.positionMs + (s.playing ? Date.now() - s.at : 0);
    if (s.durationMs > 0) ms = Math.min(ms, s.durationMs);
    return Math.max(0, ms) / 1000;
  }

  // ---------- Things the native session does by itself ----------

  _setupMediaSession() {}
  _updateMediaSessionMetadata() {}
  _setMediaSessionPlaybackState() {}
  _updateMediaSessionPosition() {}
  _swapToInactive() { return false; }

  setVolume(value) {
    this.baseVolume = Math.min(1, Math.max(0, value));
    plugin()?.setConfig({ baseVolume: this.baseVolume }).catch(() => {});
  }

  setReplayGainEnabled(enabled) {
    this.replayGainEnabled = !!enabled;
    plugin()?.setConfig({ replayGain: this.replayGainEnabled }).catch(() => {});
  }

  cycleRepeat() {
    const mode = super.cycleRepeat();
    this._run((native) => native.setRepeat({ mode }));
    return mode;
  }

  // ---------- Queue ----------

  _signature() {
    return this.queue.map((t) => t?.Id).join('\n');
  }

  // What the native player needs per song: { id, kind, url, artworkUrl,
  // json }. Server songs ("jellyfin") are streamed natively from their id;
  // downloads, songs on this device and Subsonic play from the URL the
  // <audio> element would have used.
  async _entry(track) {
    const json = JSON.stringify(track);
    if (isDownloaded(track.Id)) {
      const [url, artworkUrl] = await Promise.all([getLocalUri(track.Id), getLocalImageUri(track.Id)]);
      if (url) return { id: track.Id, kind: 'file', url, artworkUrl: artworkUrl || this.jellyfin.imageUrl(track, 'Primary', 512) || '', json };
    }
    const url = this.jellyfin.streamUrl(track, this.getBitrateKbps());
    const artworkUrl = this.jellyfin.imageUrl(track, 'Primary', 512) || '';
    const kind = this.jellyfin.isSubsonic || isLocalMediaUrl(url) ? 'url' : 'jellyfin';
    return { id: track.Id, kind, url, artworkUrl, json };
  }

  async _entries() {
    const kbps = this.getBitrateKbps() || 0;
    if (kbps !== this._bitrateSent) {
      this._bitrateSent = kbps;
      await plugin().setConfig({ bitrateKbps: kbps }).catch(() => {});
    }
    return Promise.all(this.queue.map((t) => this._entry(t)));
  }

  _run(op) {
    const native = plugin();
    this._pendingOps++;
    this._ops = this._ops
      .then(() => op(native))
      .catch((err) => console.error('[player] native call failed:', err))
      .then(() => {
        this._pendingOps--;
        if (!this._pendingOps) return native.getState().then((s) => this._applyState(s)).catch(() => {});
      });
    return this._ops;
  }

  // Player calls this whenever the current song changes from inside the
  // app (play an album, next, previous, tap a song in the queue).
  _loadCurrent(autoplay) {
    this._cancelTransition();
    const track = this.currentTrack;
    if (!track) return;
    const index = this.currentIndex;
    const positionMs = this._startPositionMs;
    this._startPositionMs = 0;
    this._setLocalState({ index, id: track.Id, positionMs, durationMs: (track.RunTimeTicks || 0) / 1e4 || -1, playWhenReady: !!autoplay, playing: false });
    const signature = this._signature();
    if (signature === this._sentSignature && this._state.count === this.queue.length) {
      this._run((native) => native.skipTo({ index, positionMs }).then(() => (autoplay ? null : native.pause())));
    } else {
      this._sentSignature = signature;
      this._run(async (native) => native.setQueue({ items: await this._entries(), index, positionMs, play: !!autoplay }));
    }
    if (autoplay) this._tryNativeLoudnessBoost();
    this._emit('trackchange');
  }

  _emit(event, payload) {
    super._emit(event, payload);
    if (event === 'queuechange') this._scheduleSync();
    if (event === 'queuechange' || event === 'shufflechange') this._scheduleModes();
  }

  // The car's shuffle button shows the app's shuffle.
  _scheduleModes() {
    if (this._modesQueued) return;
    this._modesQueued = true;
    queueMicrotask(() => {
      this._modesQueued = false;
      if (this.shuffle === this._modesSent) return;
      this._modesSent = this.shuffle;
      const shuffle = this.shuffle;
      this._run((native) => native.setModes({ shuffle }));
    });
  }

  // A song liked or unliked in the app: the car's heart follows.
  noteLiked(trackId, liked) {
    if (!trackId) return;
    const shuffle = this.shuffle;
    plugin()?.setModes({ shuffle, id: trackId, liked: !!liked }).catch(() => {});
  }

  // What the car lists that only the app knows: { mixes: [{ key, title,
  // tracks }], pinned: [album], downloads: [track], labels: {} }.
  // CarLibrary.java keeps it for when the app is closed.
  async setCarLibrary({ mixes = [], pinned = [], downloads = [], labels = {} }) {
    const entries = (tracks, max) => Promise.all(tracks.slice(0, max).map((t) => this._entry(t)));
    const library = {
      labels,
      pinned: pinned.map((a) => ({ Id: a.Id, Name: a.Name, AlbumArtist: a.AlbumArtist || '', ImageTags: a.ImageTags || {}, AlbumId: a.AlbumId || a.Id })),
      mixes: await Promise.all(mixes.map(async (m) => ({ key: m.key, title: m.title, entries: await entries(m.tracks || [], 50) }))),
      downloads: await entries(downloads, 500)
    };
    await plugin()?.setCarLibrary({ library: JSON.stringify(library) });
  }

  // An edit around the song playing ("Add to queue", remove, reorder,
  // shuffle, smart shuffle adding songs): send the new queue without
  // restarting the song. Deferred a tick, so setQueue -- which emits
  // 'queuechange' right before loading -- sends just once.
  _scheduleSync() {
    if (this._syncQueued) return;
    this._syncQueued = true;
    queueMicrotask(() => {
      this._syncQueued = false;
      const signature = this._signature();
      if (signature === this._sentSignature || !this.currentTrack || this._sentSignature === null) return;
      this._sentSignature = signature;
      const index = this.currentIndex;
      this._run(async (native) => native.syncQueue({ items: await this._entries(), index }));
    });
  }

  // A queue saved from the last session -- unless the native player already
  // has one (playing from the car, or still going from before), which wins.
  restoreQueue(tracks, index, positionSeconds = 0, opts = {}) {
    if (!tracks?.length) return;
    this._ready.then(() => {
      if (this._adopted) return;
      this._startPositionMs = positionSeconds > 1 ? Math.round(positionSeconds * 1000) : 0;
      super.restoreQueue(tracks, index, 0, opts);
      this._run((native) => native.setRepeat({ mode: this.repeat }));
    });
  }

  _adopt(s) {
    this._adopted = true;
    const tracks = s.items.map((e) => {
      try {
        const track = JSON.parse(e.json || '{}');
        return track?.Id ? track : { Id: e.id };
      } catch (err) {
        return { Id: e.id };
      }
    });
    this._cancelTransition();
    this.queue = tracks;
    this.originalQueue = [...tracks];
    this.shuffle = false;
    this.smartShuffle = false;
    this.queueSourceId = null;
    this.currentIndex = Math.min(Math.max(0, s.index), tracks.length - 1);
    this._sentSignature = this._signature();
    this._applyState(s, true);
    this._emit('queuechange');
    this._emit('trackchange');
    this._emit('playstate');
  }

  // ---------- Transport ----------

  _nativePlay() {
    if (!this.currentTrack) return Promise.resolve();
    this._setLocalState({ playWhenReady: true });
    this._emit('playstate');
    this._tryNativeLoudnessBoost();
    return this._run((native) => native.play());
  }

  _nativePause() {
    this._setLocalState({ playWhenReady: false, playing: false });
    this._emit('playstate');
    this._run((native) => native.pause());
  }

  seekTo(seconds) {
    const positionMs = Math.round(Math.max(0, seconds || 0) * 1000);
    this._setLocalState({ positionMs });
    this._emit('playstate');
    this._run((native) => native.seekTo({ positionMs }));
  }

  // Releases the queue (signing out), so the next account doesn't take it over.
  release() {
    this._run((native) => native.setQueue({ items: [], index: 0, positionMs: 0, play: false }));
  }

  // ---------- State from the native player ----------

  // The app's own change, shown before the native player confirms it.
  _setLocalState(patch) {
    const positionMs = patch.positionMs ?? this._positionSeconds() * 1000;
    this._state = { ...this._state, ...patch, positionMs, at: Date.now() };
    this._syncTicker();
  }

  _onState(s) {
    // While the app's own commands are still being applied, the player
    // reports the states in between (the old song, then the new one);
    // _run applies the settled state once they're done.
    if (this._pendingOps) return;
    this._applyState(s);
  }

  _applyState(s, quiet = false) {
    if (!s || s.at == null) return;
    const prev = this._state;
    this._state = {
      playWhenReady: !!s.playWhenReady,
      playing: !!s.playing,
      positionMs: s.positionMs || 0,
      durationMs: s.durationMs > 0 ? s.durationMs : ((this.queue[s.index]?.RunTimeTicks || 0) / 1e4 || -1),
      index: s.index,
      id: s.id,
      count: s.count || 0,
      at: Date.now()
    };
    if (s.repeat && s.repeat !== this.repeat) this.repeat = s.repeat;
    // Liked or unliked from the car: only a change the native player made
    // (not a report from before the app's own like reached it).
    if (s.id && s.id === this._likedId && typeof s.liked === 'boolean' && s.liked !== this._liked) {
      const track = this.queue[s.index];
      if (track?.Id === s.id && !!track.UserData?.IsFavorite !== s.liked) {
        track.UserData = { ...(track.UserData || {}), IsFavorite: s.liked };
        if (!quiet) this._emit('likechange', track);
      }
    }
    this._likedId = s.id;
    this._liked = s.liked;
    this._syncTicker();
    if (quiet) return;

    if (s.count > 0 && s.index >= 0) {
      if (this.queue[s.index]?.Id !== s.id || s.count !== this.queue.length) {
        // The queue was replaced outside the app (picked in the car).
        plugin().getState({ withItems: true }).then((full) => { if (full?.count > 0) this._adopt(full); }).catch(() => {});
        return;
      }
      if (s.index !== this.currentIndex) {
        this.currentIndex = s.index;
        this._emit('trackchange');
      }
    }
    const jumped = Math.abs(this._state.positionMs - (prev.positionMs + (prev.playing ? this._state.at - prev.at : 0))) > 1500;
    if (prev.playWhenReady !== this._state.playWhenReady || prev.playing !== this._state.playing || jumped) {
      this._emit('playstate');
    }
  }

  // 'timeupdate' for the seek bar and lyrics, a few times a second while
  // playing, the way the <audio> element fired it.
  _syncTicker() {
    const want = this._state.playWhenReady;
    if (want && !this._tick) {
      this._tick = setInterval(() => this._emit('timeupdate'), 250);
    } else if (!want && this._tick) {
      clearInterval(this._tick);
      this._tick = null;
      this._emit('timeupdate');
    }
  }

  // Songs the native player finished (PlayLog.java), also while the app
  // was closed: each counts as a real play ('trackended').
  _drainPlays() {
    plugin()?.drainPlays().then(({ plays }) => {
      (plays || []).forEach((play) => {
        const track = this.queue.find((t) => t?.Id === play.id) || { Id: play.id };
        this._emit('trackended', track);
      });
    }).catch(() => {});
  }
}
