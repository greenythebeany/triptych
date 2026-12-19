package com.triptych.app;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionCommand;
import androidx.media3.session.SessionToken;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.google.common.util.concurrent.ListenableFuture;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

// The app's side of PlaybackService: player.js (NativePlayer in
// nativePlayer.js) hands over its queue and transport commands here, and gets
// the player's state back as 'state' events -- including changes made from
// the notification, headphones or the car, which never pass through the app.
@CapacitorPlugin(name = "TriptychPlayer")
public class NativePlayerPlugin extends Plugin {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Consumer<MediaController>> pending = new ArrayList<>();
    private ListenableFuture<MediaController> controllerFuture;
    private MediaController controller;

    private final Player.Listener listener = new Player.Listener() {
        @Override
        public void onEvents(@NonNull Player player, @NonNull Player.Events events) {
            if (events.containsAny(
                Player.EVENT_PLAY_WHEN_READY_CHANGED,
                Player.EVENT_IS_PLAYING_CHANGED,
                Player.EVENT_PLAYBACK_STATE_CHANGED,
                Player.EVENT_MEDIA_ITEM_TRANSITION,
                Player.EVENT_POSITION_DISCONTINUITY,
                Player.EVENT_TIMELINE_CHANGED,
                Player.EVENT_REPEAT_MODE_CHANGED)) {
                notifyListeners("state", state(false));
            }
        }

        @Override
        public void onPlayerError(@NonNull PlaybackException error) {
            JSObject data = new JSObject();
            data.put("message", error.getMessage());
            data.put("code", error.getErrorCodeName());
            notifyListeners("error", data);
        }
    };

    @Override
    public void load() {
        Context context = getContext();
        SessionToken token = new SessionToken(context, new ComponentName(context, PlaybackService.class));
        controllerFuture = new MediaController.Builder(context, token).buildAsync();
        controllerFuture.addListener(() -> {
            try {
                controller = controllerFuture.get();
            } catch (Exception e) {
                return;
            }
            controller.addListener(listener);
            for (Consumer<MediaController> action : pending) action.accept(controller);
            pending.clear();
            notifyListeners("state", state(false));
        }, ContextCompat.getMainExecutor(context));
        PlayLog.setListener(() -> notifyListeners("playsPending", new JSObject()));
        // The car's shuffle button, while the app runs: its own shuffle.
        PlaybackService.remote = (action) -> main.post(() -> {
            JSObject data = new JSObject();
            data.put("action", action);
            notifyListeners("command", data);
        });
    }

    @Override
    protected void handleOnDestroy() {
        PlayLog.setListener(null);
        PlaybackService.remote = null;
        if (controller != null) controller.removeListener(listener);
        if (controllerFuture != null) MediaController.releaseFuture(controllerFuture);
        controller = null;
    }

    // Runs on the main thread once the controller is connected (Capacitor
    // calls plugin methods on a background thread; MediaController only
    // works on the thread it was built on).
    private void withController(PluginCall call, Consumer<MediaController> action) {
        main.post(() -> {
            try {
                if (controller != null) {
                    action.accept(controller);
                } else {
                    pending.add(action);
                }
            } catch (Exception e) {
                call.reject(e.getMessage());
            }
        });
    }

    private List<MediaItem> itemsFrom(JSArray entries) throws Exception {
        NativeSession session = NativeSession.load(getContext());
        List<MediaItem> items = new ArrayList<>();
        for (int i = 0; i < entries.length(); i++) items.add(Tracks.fromApp(getContext(), session, entries.getJSONObject(i)));
        return items;
    }

    // { items: [{ id, kind, url, artworkUrl, json }], index, positionMs, play }
    @PluginMethod
    public void setQueue(PluginCall call) {
        List<MediaItem> items;
        try {
            items = itemsFrom(call.getArray("items", new JSArray()));
        } catch (Exception e) {
            call.reject("Bad queue: " + e.getMessage());
            return;
        }
        int index = Math.min(Math.max(0, call.getInt("index", 0)), Math.max(0, items.size() - 1));
        long positionMs = Math.max(0, call.getLong("positionMs", 0L));
        boolean play = Boolean.TRUE.equals(call.getBoolean("play", true));
        withController(call, (c) -> {
            if (items.isEmpty()) {
                c.clearMediaItems();
            } else {
                c.setMediaItems(items, index, positionMs);
                c.prepare();
                c.setPlayWhenReady(play);
            }
            call.resolve();
        });
    }

    // The queue changed around the song playing (added, removed, reordered,
    // shuffled, smart shuffle): swaps the songs before and after it without
    // touching the one playing. { items, index } -- items[index] must be the
    // song playing, else this falls back to a full setQueue that keeps the
    // play/pause state.
    @PluginMethod
    public void syncQueue(PluginCall call) {
        List<MediaItem> items;
        try {
            items = itemsFrom(call.getArray("items", new JSArray()));
        } catch (Exception e) {
            call.reject("Bad queue: " + e.getMessage());
            return;
        }
        int index = call.getInt("index", 0);
        withController(call, (c) -> {
            int current = c.getCurrentMediaItemIndex();
            MediaItem playing = c.getCurrentMediaItem();
            boolean sameSong = playing != null && index >= 0 && index < items.size()
                && Tracks.itemId(playing).equals(Tracks.itemId(items.get(index)));
            if (!sameSong) {
                if (items.isEmpty()) {
                    c.clearMediaItems();
                } else {
                    boolean play = c.getPlayWhenReady();
                    c.setMediaItems(items, Math.min(Math.max(0, index), items.size() - 1), 0);
                    c.prepare();
                    c.setPlayWhenReady(play);
                }
                call.resolve();
                return;
            }
            List<MediaItem> after = items.subList(index + 1, items.size());
            List<MediaItem> before = items.subList(0, index);
            if (!sameIds(c, current + 1, c.getMediaItemCount(), after)) {
                c.replaceMediaItems(current + 1, c.getMediaItemCount(), after);
            }
            if (!sameIds(c, 0, current, before)) {
                c.replaceMediaItems(0, current, before);
            }
            call.resolve();
        });
    }

    private static boolean sameIds(MediaController c, int from, int to, List<MediaItem> items) {
        if (to - from != items.size()) return false;
        for (int i = 0; i < items.size(); i++) {
            if (!Tracks.itemId(c.getMediaItemAt(from + i)).equals(Tracks.itemId(items.get(i)))) return false;
        }
        return true;
    }

    @PluginMethod
    public void play(PluginCall call) {
        withController(call, (c) -> {
            if (c.getPlaybackState() == Player.STATE_IDLE) c.prepare();
            c.play();
            call.resolve();
        });
    }

    @PluginMethod
    public void pause(PluginCall call) {
        withController(call, (c) -> {
            c.pause();
            call.resolve();
        });
    }

    @PluginMethod
    public void seekTo(PluginCall call) {
        long positionMs = Math.max(0, call.getLong("positionMs", 0L));
        withController(call, (c) -> {
            c.seekTo(positionMs);
            call.resolve();
        });
    }

    // { index, positionMs? }: jump to one song in the queue.
    @PluginMethod
    public void skipTo(PluginCall call) {
        int index = call.getInt("index", 0);
        long positionMs = Math.max(0, call.getLong("positionMs", 0L));
        withController(call, (c) -> {
            if (index >= 0 && index < c.getMediaItemCount()) {
                c.seekTo(index, positionMs);
                if (c.getPlaybackState() == Player.STATE_IDLE) c.prepare();
                c.play();
            }
            call.resolve();
        });
    }

    // { mode: 'off' | 'all' | 'one' } -- RepeatMode in player.js.
    @PluginMethod
    public void setRepeat(PluginCall call) {
        String mode = call.getString("mode", "off");
        int repeat = "one".equals(mode) ? Player.REPEAT_MODE_ONE : "all".equals(mode) ? Player.REPEAT_MODE_ALL : Player.REPEAT_MODE_OFF;
        withController(call, (c) -> {
            c.setRepeatMode(repeat);
            call.resolve();
        });
    }

    // Settings the service also needs with the app closed, kept in
    // NativeSession.PLAYER_PREFS: { deviceId, clientVersion, bitrateKbps,
    // baseVolume, replayGain, muted } -- any subset.
    @PluginMethod
    public void setConfig(PluginCall call) {
        SharedPreferences.Editor edit = getContext().getSharedPreferences(NativeSession.PLAYER_PREFS, Context.MODE_PRIVATE).edit();
        if (call.hasOption("deviceId")) edit.putString("deviceId", call.getString("deviceId"));
        if (call.hasOption("clientVersion")) edit.putString("clientVersion", call.getString("clientVersion"));
        if (call.hasOption("bitrateKbps")) edit.putInt("bitrateKbps", call.getInt("bitrateKbps", 0));
        if (call.hasOption("baseVolume")) edit.putFloat("baseVolume", call.getFloat("baseVolume", 1f));
        if (call.hasOption("replayGain")) edit.putBoolean("replayGain", Boolean.TRUE.equals(call.getBoolean("replayGain", false)));
        if (call.hasOption("muted")) edit.putBoolean("muted", Boolean.TRUE.equals(call.getBoolean("muted", false)));
        edit.commit();
        withController(call, (c) -> {
            c.sendCustomCommand(new SessionCommand(PlaybackService.COMMAND_RELOAD, Bundle.EMPTY), Bundle.EMPTY);
            call.resolve();
        });
    }

    // { shuffle, id?, liked? }: the app's shuffle, and a song it liked or
    // unliked, for the car's buttons.
    @PluginMethod
    public void setModes(PluginCall call) {
        Bundle args = new Bundle();
        args.putBoolean("shuffle", Boolean.TRUE.equals(call.getBoolean("shuffle", false)));
        String id = call.getString("id");
        if (id != null) {
            args.putString("id", id);
            args.putBoolean("liked", Boolean.TRUE.equals(call.getBoolean("liked", false)));
        }
        withController(call, (c) -> {
            c.sendCustomCommand(new SessionCommand(PlaybackService.COMMAND_MODES, Bundle.EMPTY), args);
            call.resolve();
        });
    }

    // { library }: Made For You mixes, pinned albums, downloads and labels
    // for Android Auto (CarLibrary), as JSON text.
    @PluginMethod
    public void setCarLibrary(PluginCall call) {
        String library = call.getString("library");
        if (library == null) {
            call.reject("library is required");
            return;
        }
        try {
            CarLibrary.save(getContext(), library);
            call.resolve();
        } catch (Exception e) {
            call.reject(e.getMessage());
        }
    }

    // { withItems }: the state, plus the whole queue (each song's JSON) so
    // the app can take over one Android Auto started.
    @PluginMethod
    public void getState(PluginCall call) {
        boolean withItems = Boolean.TRUE.equals(call.getBoolean("withItems", false));
        withController(call, (c) -> call.resolve(state(withItems)));
    }

    // Songs that played to the end since the app last asked (PlayLog).
    @PluginMethod
    public void drainPlays(PluginCall call) {
        JSONArray plays = PlayLog.drain(getContext());
        JSObject result = new JSObject();
        try {
            result.put("plays", new JSArray(plays.toString()));
        } catch (Exception e) {
            result.put("plays", new JSArray());
        }
        call.resolve(result);
    }

    private JSObject state(boolean withItems) {
        JSObject s = new JSObject();
        MediaController c = controller;
        if (c == null) return s;
        MediaItem item = c.getCurrentMediaItem();
        long duration = c.getDuration();
        s.put("playing", c.isPlaying());
        s.put("playWhenReady", c.getPlayWhenReady());
        s.put("buffering", c.getPlaybackState() == Player.STATE_BUFFERING);
        s.put("positionMs", Math.max(0, c.getCurrentPosition()));
        s.put("durationMs", duration == C.TIME_UNSET ? -1 : duration);
        s.put("index", item != null ? c.getCurrentMediaItemIndex() : -1);
        s.put("id", item != null ? Tracks.itemId(item) : null);
        boolean liked = false;
        if (item != null) {
            try {
                JSONObject user = new JSONObject(Tracks.jsonOf(item)).optJSONObject("UserData");
                liked = user != null && user.optBoolean("IsFavorite");
            } catch (Exception ignored) {
                // Not liked then.
            }
        }
        s.put("liked", liked);
        s.put("count", c.getMediaItemCount());
        int repeat = c.getRepeatMode();
        s.put("repeat", repeat == Player.REPEAT_MODE_ONE ? "one" : repeat == Player.REPEAT_MODE_ALL ? "all" : "off");
        s.put("at", System.currentTimeMillis());
        if (withItems) {
            JSArray items = new JSArray();
            for (int i = 0; i < c.getMediaItemCount(); i++) {
                MediaItem queued = c.getMediaItemAt(i);
                JSObject entry = new JSObject();
                entry.put("id", Tracks.itemId(queued));
                entry.put("json", Tracks.jsonOf(queued));
                items.put(entry);
            }
            s.put("items", items);
        }
        return s;
    }
}
