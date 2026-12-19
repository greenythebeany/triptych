package com.triptych.app;

import android.content.ContentUris;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.provider.MediaStore;

import androidx.media3.common.MimeTypes;

import org.json.JSONObject;

import java.io.File;

// The signed-in server, read straight from what the app saved through
// Capacitor Preferences ("triptych_session" in its CapacitorStorage group),
// plus the playback settings NativePlayerPlugin keeps up to date -- so
// PlaybackService can browse and play for Android Auto while the app itself
// (its WebView) isn't running. Jellyfin or Subsonic (Navidrome and co.);
// null for on-device-only sessions, which have no car browse tree.
final class NativeSession {
    private static final String CAPACITOR_PREFS = "CapacitorStorage";
    private static final String SESSION_KEY = "triptych_session";
    // Written by NativePlayerPlugin.setConfig, read here and by PlaybackService.
    static final String PLAYER_PREFS = "triptych_player";
    // Same as API_VERSION / CLIENT_NAME in subsonic.js.
    private static final String SUBSONIC_API = "1.16.1";

    final boolean subsonic;
    final String serverUrl;
    final String accessToken;
    final String userId;
    final String username;
    final String salt;
    final String deviceId;
    final String clientVersion;
    final int bitrateKbps;

    private NativeSession(JSONObject saved, SharedPreferences config) {
        this.subsonic = "subsonic".equals(saved.optString("type"));
        this.serverUrl = saved.optString("serverUrl", "").replaceAll("/+$", "");
        this.accessToken = saved.optString("accessToken", "");
        this.userId = saved.optString("userId", "");
        this.username = saved.optString("username", "");
        this.salt = saved.optString("salt", "");
        this.deviceId = config.getString("deviceId", "triptych-android");
        this.clientVersion = config.getString("clientVersion", "0");
        this.bitrateKbps = config.getInt("bitrateKbps", 0);
    }

    static NativeSession load(Context context) {
        String raw = context.getSharedPreferences(CAPACITOR_PREFS, Context.MODE_PRIVATE).getString(SESSION_KEY, null);
        if (raw == null) return null;
        try {
            JSONObject saved = new JSONObject(raw);
            if (saved.has("mode")) return null;
            NativeSession s = new NativeSession(saved, context.getSharedPreferences(PLAYER_PREFS, Context.MODE_PRIVATE));
            if (s.serverUrl.isEmpty() || s.accessToken.isEmpty()) return null;
            if (s.subsonic ? s.username.isEmpty() || s.salt.isEmpty() : s.userId.isEmpty()) return null;
            return s;
        } catch (Exception e) {
            return null;
        }
    }

    // Same header jellyfin.js sends (authHeader there).
    String authHeader() {
        return "MediaBrowser Client=\"Triptych\", Device=\"Android\", DeviceId=\"" + deviceId
            + "\", Version=\"" + clientVersion + "\", Token=\"" + accessToken + "\"";
    }

    // A Subsonic API call (_url in subsonic.js): /rest/<method>.view with the
    // token auth, plus name/value pairs.
    Uri subsonicUri(String method, boolean json, String... params) {
        Uri.Builder b = Uri.parse(serverUrl).buildUpon()
            .appendEncodedPath("rest/" + method + ".view")
            .appendQueryParameter("u", username)
            .appendQueryParameter("t", accessToken)
            .appendQueryParameter("s", salt)
            .appendQueryParameter("v", SUBSONIC_API)
            .appendQueryParameter("c", "Triptych");
        if (json) b.appendQueryParameter("f", "json");
        for (int i = 0; i + 1 < params.length; i += 2) b.appendQueryParameter(params[i], params[i + 1]);
        return b.build();
    }

    // Jellyfin original quality: the file as-is, which seeks by byte range. A
    // lower quality is converted as HLS rather than the stream.mp3 the
    // <audio> element used: ExoPlayer seeks in that and knows the song's
    // length up front, where the converted MP3 could only be restarted at a
    // new time. Subsonic: streamUrl in subsonic.js.
    Uri streamUri(String itemId) {
        if (subsonic) {
            return bitrateKbps > 0
                ? subsonicUri("stream", false, "id", itemId, "format", "mp3", "maxBitRate", String.valueOf(bitrateKbps))
                : subsonicUri("stream", false, "id", itemId, "format", "raw");
        }
        Uri.Builder b = Uri.parse(serverUrl).buildUpon();
        if (bitrateKbps <= 0) {
            return b.appendEncodedPath("Audio/" + itemId + "/stream")
                .appendQueryParameter("static", "true")
                .appendQueryParameter("api_key", accessToken)
                .appendQueryParameter("deviceId", deviceId)
                .build();
        }
        String bits = String.valueOf(bitrateKbps * 1000);
        return b.appendEncodedPath("Audio/" + itemId + "/master.m3u8")
            .appendQueryParameter("mediaSourceId", itemId)
            .appendQueryParameter("audioCodec", "aac")
            .appendQueryParameter("audioBitRate", bits)
            .appendQueryParameter("maxStreamingBitrate", bits)
            .appendQueryParameter("segmentContainer", "ts")
            .appendQueryParameter("playSessionId", itemId + "-" + bitrateKbps)
            .appendQueryParameter("api_key", accessToken)
            .appendQueryParameter("deviceId", deviceId)
            .build();
    }

    String streamMimeType() {
        return subsonic || bitrateKbps <= 0 ? null : MimeTypes.APPLICATION_M3U8;
    }

    // Like imageUrl in jellyfin.js / subsonic.js: the item's own cover (its
    // tag), else -- tag empty -- its album's, by the album id.
    String imageUrl(String itemId, String tag, int size) {
        boolean hasTag = tag != null && !tag.isEmpty();
        if (subsonic) {
            return subsonicUri("getCoverArt", false, "id", hasTag ? tag : "al-" + itemId, "size", String.valueOf(size)).toString();
        }
        Uri.Builder b = Uri.parse(serverUrl).buildUpon()
            .appendEncodedPath("Items/" + itemId + "/Images/Primary")
            .appendQueryParameter("maxWidth", String.valueOf(size))
            .appendQueryParameter("maxHeight", String.valueOf(size))
            .appendQueryParameter("quality", "90");
        if (hasTag) b.appendQueryParameter("tag", tag);
        return b.build().toString();
    }

    // A WebView URL the app's <audio>/<img> would use, as something
    // ExoPlayer or the media notification can open: downloads go through
    // Capacitor's /_capacitor_file_/ bridge path, on-device songs and covers
    // through LocalMusicPlugin's /_triptych_local_/. Anything else (Subsonic
    // streams, http covers) is used as-is.
    static Uri toNativeUri(Context context, String url) {
        if (url == null || url.isEmpty()) return null;
        int file = url.indexOf("/_capacitor_file_");
        if (file >= 0) return Uri.fromFile(new File(Uri.decode(url.substring(file + "/_capacitor_file_".length()))));
        int local = url.indexOf("/_triptych_local_/");
        if (local >= 0) {
            String rest = url.substring(local + "/_triptych_local_/".length());
            int query = rest.indexOf('?');
            if (query >= 0) rest = rest.substring(0, query);
            try {
                if (rest.startsWith("track/lt")) {
                    return ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, Long.parseLong(rest.substring("track/lt".length())));
                }
                if (rest.startsWith("cover/")) {
                    File cover = new File(new File(context.getCacheDir(), "local-covers"), Long.parseLong(rest.substring("cover/".length())) + ".jpg");
                    return Uri.fromFile(cover);
                }
            } catch (NumberFormatException e) {
                return null;
            }
            return null;
        }
        return Uri.parse(url);
    }
}
