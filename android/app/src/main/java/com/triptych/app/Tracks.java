package com.triptych.app;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;

import org.json.JSONArray;
import org.json.JSONObject;

// Songs as Media3 MediaItems, the same way whichever side queued them: the
// app (NativePlayerPlugin, from player.js), the car's browse tree
// (LibraryTree) and the saved queue (PlaybackService). Each keeps its
// Jellyfin/Subsonic/on-device item as JSON, so the app can rebuild its own
// queue from one Android Auto started.
final class Tracks {
    static final String EXTRA_ID = "triptych.id";
    static final String EXTRA_JSON = "triptych.json";
    static final String EXTRA_GAIN = "triptych.gain";
    static final String EXTRA_MIME = "triptych.mime";
    // Android Auto's "downloaded" badge (MediaConstants.EXTRAS_KEY_DOWNLOAD_STATUS).
    private static final String DOWNLOAD_STATUS = "android.media.extra.DOWNLOAD_STATUS";
    private static final long STATUS_DOWNLOADED = 2;

    private Tracks() {}

    // mediaId of a song: "track|<where it was picked>|<item id>" -- the
    // middle part lets a song picked in the car queue the rest of its
    // album/playlist (see LibraryTree.resolve).
    static String mediaId(String context, String itemId) {
        return "track|" + context + "|" + itemId;
    }

    static String str(JSONObject o, String key) {
        return o == null || o.isNull(key) ? "" : o.optString(key, "");
    }

    static String artistOf(JSONObject item) {
        JSONArray artists = item.optJSONArray("Artists");
        if (artists != null && artists.length() > 0) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < artists.length(); i++) {
                if (i > 0) sb.append(", ");
                sb.append(artists.optString(i));
            }
            return sb.toString();
        }
        return str(item, "AlbumArtist");
    }

    // ReplayGain multiplier, as _gainMultiplier in player.js: NormalizationGain
    // is in dB, clamped so a bad tag can't silence or blow out a song.
    static float gainOf(JSONObject item) {
        if (item == null || item.isNull("NormalizationGain")) return 1f;
        double db = item.optDouble("NormalizationGain", 0);
        return (float) Math.min(2, Math.max(0.1, Math.pow(10, db / 20)));
    }

    static long durationMsOf(JSONObject item) {
        long ticks = item.optLong("RunTimeTicks", 0);
        return ticks > 0 ? ticks / 10000 : 0;
    }

    // A server song (Jellyfin, or Subsonic in Jellyfin's shape) from the
    // browse tree or a search.
    static MediaItem fromJellyfin(Context context, NativeSession session, JSONObject item, String where) {
        String id = str(item, "Id");
        return build(mediaId(where, id), id, session.streamUri(id), session.streamMimeType(),
            str(item, "Name"), artistOf(item), str(item, "Album"), ArtworkProvider.forItem(context, item), item, false);
    }

    // A song the app queued: { id, kind, url, artworkUrl, json }. "jellyfin"
    // songs are streamed the native way (NativeSession.streamUri); the rest
    // (downloads, on-device songs, Subsonic) play from the URL the app would
    // have used, made openable outside the WebView.
    static MediaItem fromApp(Context context, NativeSession session, JSONObject entry) {
        return fromApp(context, session, entry, "q");
    }

    // The same, listed in the car (mixes, downloads -- LibraryTree) under `where`.
    static MediaItem fromApp(Context context, NativeSession session, JSONObject entry, String where) {
        String id = str(entry, "id");
        JSONObject item;
        try {
            item = new JSONObject(entry.optString("json", "{}"));
        } catch (Exception e) {
            item = new JSONObject();
        }
        String kind = str(entry, "kind");
        boolean server = session != null && ("jellyfin".equals(kind) || ("server".equals(kind) && session.subsonic));
        Uri uri = server ? session.streamUri(id) : NativeSession.toNativeUri(context, str(entry, "url"));
        String mime = server ? session.streamMimeType() : null;
        Uri art = server ? ArtworkProvider.forItem(context, item) : NativeSession.toNativeUri(context, str(entry, "artworkUrl"));
        return build(mediaId(where, id), id, uri, mime, str(item, "Name"), artistOf(item), str(item, "Album"), art, item, "file".equals(kind));
    }

    private static MediaItem build(String mediaId, String id, Uri uri, String mime, String title, String artist,
                                   String album, Uri artwork, JSONObject item, boolean downloaded) {
        Bundle extras = new Bundle();
        extras.putString(EXTRA_ID, id);
        extras.putString(EXTRA_JSON, item.toString());
        extras.putFloat(EXTRA_GAIN, gainOf(item));
        if (mime != null) extras.putString(EXTRA_MIME, mime);
        if (downloaded) extras.putLong(DOWNLOAD_STATUS, STATUS_DOWNLOADED);
        // "Artist · Album" under the title: Android Auto shows the subtitle,
        // which is otherwise just the artist.
        String subtitle = album == null || album.isEmpty() ? artist : artist == null || artist.isEmpty() ? album : artist + " · " + album;
        MediaMetadata.Builder meta = new MediaMetadata.Builder()
            .setTitle(title)
            .setDisplayTitle(title)
            .setSubtitle(subtitle)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setArtworkUri(artwork)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setExtras(extras);
        long durationMs = durationMsOf(item);
        if (durationMs > 0) meta.setDurationMs(durationMs);
        return new MediaItem.Builder()
            .setMediaId(mediaId)
            .setUri(uri)
            .setMimeType(mime)
            .setMediaMetadata(meta.build())
            .setRequestMetadata(new MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
            .build();
    }

    // A MediaItem's playable URI doesn't survive the trip from a controller
    // to the session; RequestMetadata.mediaUri does. Puts it back.
    static MediaItem resolve(MediaItem item) {
        if (item.localConfiguration != null) return item;
        Uri uri = item.requestMetadata.mediaUri;
        if (uri == null) return null;
        Bundle extras = item.mediaMetadata.extras;
        String mime = extras != null ? extras.getString(EXTRA_MIME) : null;
        return item.buildUpon().setUri(uri).setMimeType(mime).build();
    }

    static String itemId(MediaItem item) {
        Bundle extras = item.mediaMetadata.extras;
        String id = extras != null ? extras.getString(EXTRA_ID) : null;
        if (id != null) return id;
        int bar = item.mediaId.lastIndexOf('|');
        return bar >= 0 ? item.mediaId.substring(bar + 1) : item.mediaId;
    }

    static String jsonOf(MediaItem item) {
        Bundle extras = item.mediaMetadata.extras;
        String json = extras != null ? extras.getString(EXTRA_JSON) : null;
        return json != null ? json : "{}";
    }

    static float gainOf(MediaItem item) {
        Bundle extras = item.mediaMetadata.extras;
        return extras != null ? extras.getFloat(EXTRA_GAIN, 1f) : 1f;
    }

    // The saved queue (PlaybackService): enough to rebuild each item as-is.
    static JSONObject toJson(MediaItem item) throws Exception {
        JSONObject o = new JSONObject();
        o.put("mediaId", item.mediaId);
        Uri uri = item.localConfiguration != null ? item.localConfiguration.uri : item.requestMetadata.mediaUri;
        o.put("uri", uri != null ? uri.toString() : "");
        Bundle extras = item.mediaMetadata.extras;
        o.put("mime", extras != null && extras.getString(EXTRA_MIME) != null ? extras.getString(EXTRA_MIME) : "");
        o.put("title", item.mediaMetadata.title != null ? item.mediaMetadata.title.toString() : "");
        o.put("artist", item.mediaMetadata.artist != null ? item.mediaMetadata.artist.toString() : "");
        o.put("album", item.mediaMetadata.albumTitle != null ? item.mediaMetadata.albumTitle.toString() : "");
        o.put("artwork", item.mediaMetadata.artworkUri != null ? item.mediaMetadata.artworkUri.toString() : "");
        o.put("id", itemId(item));
        o.put("json", jsonOf(item));
        return o;
    }

    static MediaItem fromJson(JSONObject o) {
        JSONObject item;
        try {
            item = new JSONObject(o.optString("json", "{}"));
        } catch (Exception e) {
            item = new JSONObject();
        }
        String uri = str(o, "uri");
        String mime = str(o, "mime");
        String art = str(o, "artwork");
        return build(str(o, "mediaId"), str(o, "id"), uri.isEmpty() ? null : Uri.parse(uri), mime.isEmpty() ? null : mime,
            str(o, "title"), str(o, "artist"), str(o, "album"), art.isEmpty() ? null : Uri.parse(art), item, false);
    }
}
