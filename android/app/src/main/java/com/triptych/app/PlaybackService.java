package com.triptych.app;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.extractor.DefaultExtractorsFactory;
import androidx.media3.session.LibraryResult;
import androidx.media3.session.MediaLibraryService;
import androidx.media3.session.MediaSession;
import androidx.media3.session.SessionCommand;
import androidx.media3.session.SessionCommands;
import androidx.media3.session.SessionResult;

import com.google.common.collect.ImmutableList;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.ListeningExecutorService;
import com.google.common.util.concurrent.MoreExecutors;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;

// Playback on Android: an ExoPlayer and the media session around it, in a
// service of its own instead of the WebView's <audio>. That's what keeps
// music going with the app in the background or closed, and what the
// notification, lock screen, Bluetooth/steering-wheel buttons and Android
// Auto all talk to. The app drives it through NativePlayerPlugin; Android
// Auto browses LibraryTree and can start playback with the app not running.
public class PlaybackService extends MediaLibraryService {
    // Sent by NativePlayerPlugin after it changes the settings in
    // NativeSession.PLAYER_PREFS (volume, ReplayGain, mute).
    static final String COMMAND_RELOAD = "triptych.reload";
    private static final String QUEUE_FILE = "player-queue.json";

    private ExoPlayer player;
    private MediaLibrarySession session;
    private LibraryTree tree;
    private final ListeningExecutorService executor = MoreExecutors.listeningDecorator(Executors.newFixedThreadPool(2));
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable saveQueue = this::saveQueue;

    private float baseVolume = 1f;
    private boolean replayGain = false;
    private boolean muted = false;
    // The song playing, so the one that just finished can be logged when
    // the player moves on by itself.
    private String currentItemId;

    @Override
    public void onCreate() {
        super.onCreate();
        tree = new LibraryTree(this);
        loadConfig();

        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setUserAgent("Triptych");
        // Converted MP3 streams (Subsonic) don't take byte ranges or carry a
        // seek table: seek by their constant bitrate instead.
        DefaultExtractorsFactory extractors = new DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true);
        player = new ExoPlayer.Builder(this, new DefaultMediaSourceFactory(new DefaultDataSource.Factory(this, http), extractors))
            .setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build();
        player.addListener(new Player.Listener() {
            @Override
            public void onMediaItemTransition(@Nullable MediaItem item, int reason) {
                if ((reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)
                    && currentItemId != null) {
                    PlayLog.add(PlaybackService.this, currentItemId);
                }
                currentItemId = item != null ? Tracks.itemId(item) : null;
                applyVolume();
                scheduleSave();
            }

            @Override
            public void onPlaybackStateChanged(int state) {
                if (state != Player.STATE_ENDED) return;
                // The queue ran out (repeat off): like _stopAtEnd in player.js,
                // stay on the last song, paused at its start.
                if (currentItemId != null) PlayLog.add(PlaybackService.this, currentItemId);
                player.pause();
                player.seekTo(0);
            }

            // A song that can't be played (gone from the server, no
            // connection for it) is skipped rather than stopping the queue --
            // nobody can tap anything while driving.
            @Override
            public void onPlayerError(@NonNull PlaybackException error) {
                if (!player.hasNextMediaItem()) return;
                player.seekToNextMediaItem();
                player.prepare();
                player.play();
            }

            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                if (!isPlaying) scheduleSave();
            }

            @Override
            public void onTimelineChanged(@NonNull Timeline timeline, int reason) {
                if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) scheduleSave();
            }
        });

        Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent openApp = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        session = new MediaLibrarySession.Builder(this, player, new Callback())
            .setSessionActivity(openApp)
            .build();
    }

    @Nullable
    @Override
    public MediaLibrarySession onGetSession(@NonNull MediaSession.ControllerInfo controllerInfo) {
        return session;
    }

    @Override
    public void onDestroy() {
        main.removeCallbacks(saveQueue);
        if (session != null) {
            saveQueue();
            session.getPlayer().release();
            session.release();
            session = null;
        }
        executor.shutdown();
        super.onDestroy();
    }

    // ---------- Volume (base volume x ReplayGain, or muted) ----------

    private void loadConfig() {
        SharedPreferences prefs = getSharedPreferences(NativeSession.PLAYER_PREFS, Context.MODE_PRIVATE);
        baseVolume = prefs.getFloat("baseVolume", 1f);
        replayGain = prefs.getBoolean("replayGain", false);
        muted = prefs.getBoolean("muted", false);
    }

    private void applyVolume() {
        if (player == null) return;
        MediaItem item = player.getCurrentMediaItem();
        float gain = replayGain && item != null ? Tracks.gainOf(item) : 1f;
        player.setVolume(muted ? 0f : Math.min(1f, Math.max(0f, baseVolume * gain)));
    }

    // ---------- Saved queue (playback resumption) ----------
    //
    // Pressing play on headphones or in the car with nothing loaded asks the
    // session to resume: it picks up the last queue where it stopped.

    private void scheduleSave() {
        main.removeCallbacks(saveQueue);
        main.postDelayed(saveQueue, 1000);
    }

    private void saveQueue() {
        if (player == null) return;
        try {
            JSONObject saved = new JSONObject();
            JSONArray items = new JSONArray();
            for (int i = 0; i < player.getMediaItemCount(); i++) items.put(Tracks.toJson(player.getMediaItemAt(i)));
            saved.put("items", items);
            saved.put("index", player.getCurrentMediaItemIndex());
            saved.put("positionMs", Math.max(0, player.getCurrentPosition()));
            String text = saved.toString();
            File file = new File(getFilesDir(), QUEUE_FILE);
            executor.execute(() -> {
                try (FileOutputStream out = new FileOutputStream(file)) {
                    out.write(text.getBytes(StandardCharsets.UTF_8));
                } catch (Exception ignored) {
                    // Next save tries again.
                }
            });
        } catch (Exception ignored) {
            // Not worth failing playback over.
        }
    }

    private MediaSession.MediaItemsWithStartPosition loadQueue() throws Exception {
        File file = new File(getFilesDir(), QUEUE_FILE);
        if (!file.exists()) throw new IllegalStateException("No saved queue");
        JSONObject saved = new JSONObject(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
        JSONArray items = saved.getJSONArray("items");
        List<MediaItem> list = new ArrayList<>();
        for (int i = 0; i < items.length(); i++) list.add(Tracks.fromJson(items.getJSONObject(i)));
        if (list.isEmpty()) throw new IllegalStateException("Saved queue is empty");
        int index = Math.min(Math.max(0, saved.optInt("index", 0)), list.size() - 1);
        return new MediaSession.MediaItemsWithStartPosition(list, index, saved.optLong("positionMs", 0));
    }

    // ---------- Session callback: the app's controller, Android Auto, buttons ----------

    private final class Callback implements MediaLibrarySession.Callback {
        @NonNull
        @Override
        public MediaSession.ConnectionResult onConnect(@NonNull MediaSession mediaSession, @NonNull MediaSession.ControllerInfo controller) {
            if (!getPackageName().equals(controller.getPackageName())) {
                return new MediaSession.ConnectionResult.AcceptedResultBuilder(mediaSession).build();
            }
            SessionCommands commands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
                .add(new SessionCommand(COMMAND_RELOAD, Bundle.EMPTY))
                .build();
            return new MediaSession.ConnectionResult.AcceptedResultBuilder(mediaSession)
                .setAvailableSessionCommands(commands)
                .build();
        }

        @NonNull
        @Override
        public ListenableFuture<SessionResult> onCustomCommand(@NonNull MediaSession mediaSession, @NonNull MediaSession.ControllerInfo controller,
                                                               @NonNull SessionCommand customCommand, @NonNull Bundle args) {
            if (COMMAND_RELOAD.equals(customCommand.customAction)) {
                loadConfig();
                applyVolume();
                return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
            }
            return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED));
        }

        @NonNull
        @Override
        public ListenableFuture<LibraryResult<MediaItem>> onGetLibraryRoot(@NonNull MediaLibrarySession librarySession,
                                                                           @NonNull MediaSession.ControllerInfo browser,
                                                                           @Nullable LibraryParams params) {
            LibraryParams rootParams = new LibraryParams.Builder().setExtras(LibraryTree.rootExtras()).build();
            return Futures.immediateFuture(LibraryResult.ofItem(LibraryTree.root(), rootParams));
        }

        @NonNull
        @Override
        public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> onGetChildren(@NonNull MediaLibrarySession librarySession,
                                                                                      @NonNull MediaSession.ControllerInfo browser,
                                                                                      @NonNull String parentId, int page, int pageSize,
                                                                                      @Nullable LibraryParams params) {
            return executor.submit(() -> {
                try {
                    return LibraryResult.ofItemList(tree.children(parentId, page, pageSize), params);
                } catch (LibraryTree.NotSignedInException e) {
                    return LibraryResult.ofError(LibraryResult.RESULT_ERROR_SESSION_AUTHENTICATION_EXPIRED);
                } catch (Exception e) {
                    return LibraryResult.ofError(LibraryResult.RESULT_ERROR_IO);
                }
            });
        }

        @NonNull
        @Override
        public ListenableFuture<LibraryResult<MediaItem>> onGetItem(@NonNull MediaLibrarySession librarySession,
                                                                    @NonNull MediaSession.ControllerInfo browser, @NonNull String mediaId) {
            return executor.submit(() -> {
                try {
                    return LibraryResult.ofItem(tree.item(mediaId), null);
                } catch (LibraryTree.NotSignedInException e) {
                    return LibraryResult.ofError(LibraryResult.RESULT_ERROR_SESSION_AUTHENTICATION_EXPIRED);
                } catch (Exception e) {
                    return LibraryResult.ofError(LibraryResult.RESULT_ERROR_IO);
                }
            });
        }

        @NonNull
        @Override
        public ListenableFuture<LibraryResult<Void>> onSearch(@NonNull MediaLibrarySession librarySession,
                                                              @NonNull MediaSession.ControllerInfo browser,
                                                              @NonNull String query, @Nullable LibraryParams params) {
            return executor.submit(() -> {
                try {
                    int count = tree.search(query, 0, 50).size();
                    main.post(() -> {
                        if (session != null) session.notifySearchResultChanged(browser, query, count, params);
                    });
                    return LibraryResult.ofVoid();
                } catch (Exception e) {
                    return LibraryResult.ofError(LibraryResult.RESULT_ERROR_IO);
                }
            });
        }

        @NonNull
        @Override
        public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> onGetSearchResult(@NonNull MediaLibrarySession librarySession,
                                                                                          @NonNull MediaSession.ControllerInfo browser,
                                                                                          @NonNull String query, int page, int pageSize,
                                                                                          @Nullable LibraryParams params) {
            return executor.submit(() -> {
                try {
                    return LibraryResult.ofItemList(tree.search(query, page, pageSize), params);
                } catch (Exception e) {
                    return LibraryResult.ofError(LibraryResult.RESULT_ERROR_IO);
                }
            });
        }

        // Songs from the app arrive with their URI (Tracks.resolve puts it
        // back); anything picked in the car is looked up in the library.
        @NonNull
        @Override
        public ListenableFuture<List<MediaItem>> onAddMediaItems(@NonNull MediaSession mediaSession,
                                                                 @NonNull MediaSession.ControllerInfo controller,
                                                                 @NonNull List<MediaItem> mediaItems) {
            return executor.submit(() -> {
                List<MediaItem> out = new ArrayList<>();
                for (MediaItem item : mediaItems) {
                    MediaItem ready = Tracks.resolve(item);
                    if (ready != null) {
                        out.add(ready);
                        continue;
                    }
                    LibraryTree.Picked picked = tree.resolve(item);
                    if (picked != null) out.addAll(picked.items);
                }
                return out;
            });
        }

        @NonNull
        @Override
        public ListenableFuture<MediaSession.MediaItemsWithStartPosition> onSetMediaItems(@NonNull MediaSession mediaSession,
                                                                                          @NonNull MediaSession.ControllerInfo controller,
                                                                                          @NonNull List<MediaItem> mediaItems,
                                                                                          int startIndex, long startPositionMs) {
            return executor.submit(() -> {
                if (mediaItems.size() == 1 && Tracks.resolve(mediaItems.get(0)) == null) {
                    LibraryTree.Picked picked = tree.resolve(mediaItems.get(0));
                    if (picked == null || picked.items.isEmpty()) throw new IllegalArgumentException("Nothing to play");
                    return new MediaSession.MediaItemsWithStartPosition(picked.items, picked.startIndex, C.TIME_UNSET);
                }
                List<MediaItem> out = new ArrayList<>();
                for (MediaItem item : mediaItems) {
                    MediaItem ready = Tracks.resolve(item);
                    if (ready != null) out.add(ready);
                }
                return new MediaSession.MediaItemsWithStartPosition(out, startIndex, startPositionMs);
            });
        }

        @NonNull
        @Override
        public ListenableFuture<MediaSession.MediaItemsWithStartPosition> onPlaybackResumption(@NonNull MediaSession mediaSession,
                                                                                               @NonNull MediaSession.ControllerInfo controller) {
            return executor.submit(PlaybackService.this::loadQueue);
        }
    }
}
