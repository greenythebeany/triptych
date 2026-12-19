package com.triptych.app;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

// What Android Auto shows when browsing Triptych, straight from the Jellyfin
// API with the app's saved session (NativeSession):
//
//   Recently played    songs, newest first
//   Albums             grid -> album -> songs
//   Artists            -> their albums -> songs
//   Playlists          Liked songs, then the user's playlists -> songs
//
// Every call blocks on the network; PlaybackService runs them off the main
// thread. Ids: the four tabs by name, "album|<id>", "artist|<id>",
// "playlist|<id>", "liked", and songs as Tracks.mediaId.
final class LibraryTree {
    static final String ROOT = "root";
    private static final String RECENT = "recent";
    private static final String ALBUMS = "albums";
    private static final String ARTISTS = "artists";
    private static final String PLAYLISTS = "playlists";
    private static final String LIKED = "liked";
    // A queue picked in the car can't be endless: the rest of the songs in
    // the album/playlist/list it came from, up to this many.
    private static final int MAX_QUEUE = 500;

    // Android Auto's layout hints (androidx.media.utils.MediaConstants).
    private static final String BROWSABLE_HINT = "android.media.browse.CONTENT_STYLE_BROWSABLE_HINT";
    private static final String PLAYABLE_HINT = "android.media.browse.CONTENT_STYLE_PLAYABLE_HINT";
    private static final String SEARCH_SUPPORTED = "android.media.browse.SEARCH_SUPPORTED";
    private static final int STYLE_LIST = 1;
    private static final int STYLE_GRID = 2;

    static final class Picked {
        final List<MediaItem> items;
        final int startIndex;

        Picked(List<MediaItem> items, int startIndex) {
            this.items = items;
            this.startIndex = startIndex;
        }
    }

    static final class NotSignedInException extends Exception {}

    private final Context context;

    LibraryTree(Context context) {
        this.context = context.getApplicationContext();
    }

    static Bundle rootExtras() {
        Bundle extras = new Bundle();
        extras.putBoolean(SEARCH_SUPPORTED, true);
        extras.putInt(BROWSABLE_HINT, STYLE_LIST);
        extras.putInt(PLAYABLE_HINT, STYLE_LIST);
        return extras;
    }

    static MediaItem root() {
        return folder(ROOT, "Triptych", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, STYLE_LIST, false);
    }

    private NativeSession session() throws NotSignedInException {
        NativeSession s = NativeSession.load(context);
        if (s == null) throw new NotSignedInException();
        return s;
    }

    List<MediaItem> children(String parentId, int page, int pageSize) throws Exception {
        int start = Math.max(0, page) * Math.max(1, pageSize);
        int limit = Math.max(1, pageSize);
        List<MediaItem> out = new ArrayList<>();
        if (ROOT.equals(parentId)) {
            out.add(folder(RECENT, "Recently played", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, STYLE_LIST, false));
            out.add(folder(ALBUMS, "Albums", MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS, STYLE_GRID, false));
            out.add(folder(ARTISTS, "Artists", MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS, STYLE_GRID, false));
            out.add(folder(PLAYLISTS, "Playlists", MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS, STYLE_LIST, false));
            return page > 0 ? new ArrayList<>() : out;
        }
        NativeSession s = session();
        if (ALBUMS.equals(parentId)) {
            JSONArray items = userItems(s, "IncludeItemTypes", "MusicAlbum", "Recursive", "true",
                "SortBy", "SortName", "StartIndex", String.valueOf(start), "Limit", String.valueOf(limit));
            for (int i = 0; i < items.length(); i++) out.add(album(items.getJSONObject(i)));
        } else if (ARTISTS.equals(parentId)) {
            JSONArray items = get(s, "/Artists/AlbumArtists", "userId", s.userId, "SortBy", "SortName",
                "StartIndex", String.valueOf(start), "Limit", String.valueOf(limit)).optJSONArray("Items");
            for (int i = 0; items != null && i < items.length(); i++) out.add(artist(items.getJSONObject(i)));
        } else if (parentId.startsWith("artist|")) {
            JSONArray items = userItems(s, "IncludeItemTypes", "MusicAlbum", "Recursive", "true",
                "AlbumArtistIds", parentId.substring("artist|".length()), "SortBy", "ProductionYear,SortName",
                "SortOrder", "Descending", "StartIndex", String.valueOf(start), "Limit", String.valueOf(limit));
            for (int i = 0; i < items.length(); i++) out.add(album(items.getJSONObject(i)));
        } else if (PLAYLISTS.equals(parentId)) {
            if (page == 0) out.add(folder(LIKED, "Liked songs", MediaMetadata.MEDIA_TYPE_PLAYLIST, STYLE_LIST, true));
            JSONArray items = userItems(s, "IncludeItemTypes", "Playlist", "Recursive", "true",
                "SortBy", "SortName", "StartIndex", String.valueOf(start), "Limit", String.valueOf(limit));
            for (int i = 0; i < items.length(); i++) out.add(playlist(items.getJSONObject(i)));
        } else {
            JSONArray items = tracks(s, parentId, start, limit);
            for (int i = 0; i < items.length(); i++) out.add(Tracks.fromJellyfin(context, s, items.getJSONObject(i), parentId));
        }
        return out;
    }

    MediaItem item(String mediaId) throws Exception {
        switch (mediaId) {
            case ROOT: return root();
            case RECENT: return folder(RECENT, "Recently played", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, STYLE_LIST, false);
            case ALBUMS: return folder(ALBUMS, "Albums", MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS, STYLE_GRID, false);
            case ARTISTS: return folder(ARTISTS, "Artists", MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS, STYLE_GRID, false);
            case PLAYLISTS: return folder(PLAYLISTS, "Playlists", MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS, STYLE_LIST, false);
            case LIKED: return folder(LIKED, "Liked songs", MediaMetadata.MEDIA_TYPE_PLAYLIST, STYLE_LIST, true);
            default: break;
        }
        NativeSession s = session();
        int bar = mediaId.lastIndexOf('|');
        String id = bar >= 0 ? mediaId.substring(bar + 1) : mediaId;
        JSONObject item = get(s, "/Users/" + s.userId + "/Items/" + id);
        if (mediaId.startsWith("album|")) return album(item);
        if (mediaId.startsWith("artist|")) return artist(item);
        if (mediaId.startsWith("playlist|")) return playlist(item);
        String where = mediaId.startsWith("track|") ? mediaId.substring("track|".length(), Math.max("track|".length(), bar)) : "q";
        return Tracks.fromJellyfin(context, s, item, where);
    }

    List<MediaItem> search(String query, int page, int pageSize) throws Exception {
        NativeSession s = session();
        JSONArray items = userItems(s, "SearchTerm", query, "IncludeItemTypes", "Audio", "Recursive", "true",
            "StartIndex", String.valueOf(Math.max(0, page) * Math.max(1, pageSize)), "Limit", String.valueOf(Math.max(1, pageSize)));
        List<MediaItem> out = new ArrayList<>();
        for (int i = 0; i < items.length(); i++) out.add(Tracks.fromJellyfin(context, s, items.getJSONObject(i), "search"));
        return out;
    }

    // What to queue when the car (or the Assistant) asks to play one thing:
    // a song plays on through the rest of the list it was picked from; an
    // album, playlist, artist or list plays from its first song; a voice
    // search plays the matching songs, else the first matching album.
    // null when it can't be resolved this way.
    Picked resolve(MediaItem requested) throws Exception {
        String mediaId = requested.mediaId;
        if (mediaId.isEmpty() && requested.requestMetadata.searchQuery != null) {
            return playSearch(requested.requestMetadata.searchQuery);
        }
        if (mediaId.startsWith("track|")) {
            int bar = mediaId.lastIndexOf('|');
            String where = mediaId.substring("track|".length(), Math.max("track|".length(), bar));
            String id = mediaId.substring(bar + 1);
            if (!where.equals("q") && !where.equals("search")) {
                Picked list = list(where);
                for (int i = 0; i < list.items.size(); i++) {
                    if (id.equals(Tracks.itemId(list.items.get(i)))) return new Picked(list.items, i);
                }
            }
            List<MediaItem> one = new ArrayList<>();
            one.add(item(mediaId));
            return new Picked(one, 0);
        }
        if (mediaId.startsWith("album|") || mediaId.startsWith("playlist|") || mediaId.startsWith("artist|")
            || LIKED.equals(mediaId) || RECENT.equals(mediaId)) {
            return list(mediaId);
        }
        return null;
    }

    private Picked list(String where) throws Exception {
        NativeSession s = session();
        JSONArray items = tracks(s, where, 0, MAX_QUEUE);
        List<MediaItem> out = new ArrayList<>();
        for (int i = 0; i < items.length(); i++) out.add(Tracks.fromJellyfin(context, s, items.getJSONObject(i), where));
        return new Picked(out, 0);
    }

    private Picked playSearch(String query) throws Exception {
        NativeSession s = session();
        List<MediaItem> songs = new ArrayList<>();
        if (!query.trim().isEmpty()) {
            JSONArray items = userItems(s, "SearchTerm", query, "IncludeItemTypes", "Audio", "Recursive", "true", "Limit", "50");
            for (int i = 0; i < items.length(); i++) songs.add(Tracks.fromJellyfin(context, s, items.getJSONObject(i), "search"));
            if (songs.isEmpty()) {
                JSONArray albums = userItems(s, "SearchTerm", query, "IncludeItemTypes", "MusicAlbum", "Recursive", "true", "Limit", "1");
                if (albums.length() > 0) return list("album|" + albums.getJSONObject(0).optString("Id"));
            }
        } else {
            // "Play music on Triptych": the recently played list.
            return list(RECENT);
        }
        return songs.isEmpty() ? null : new Picked(songs, 0);
    }

    // The songs in an album / playlist / artist / Liked / Recently played.
    private JSONArray tracks(NativeSession s, String where, int start, int limit) throws Exception {
        String startIndex = String.valueOf(start);
        String max = String.valueOf(limit);
        if (where.startsWith("album|")) {
            return userItems(s, "ParentId", where.substring("album|".length()), "IncludeItemTypes", "Audio",
                "Recursive", "true", "SortBy", "ParentIndexNumber,IndexNumber,SortName", "StartIndex", startIndex, "Limit", max);
        }
        if (where.startsWith("playlist|")) {
            JSONArray items = get(s, "/Playlists/" + where.substring("playlist|".length()) + "/Items",
                "userId", s.userId, "StartIndex", startIndex, "Limit", max).optJSONArray("Items");
            return items != null ? items : new JSONArray();
        }
        if (where.startsWith("artist|")) {
            return userItems(s, "ArtistIds", where.substring("artist|".length()), "IncludeItemTypes", "Audio",
                "Recursive", "true", "SortBy", "Album,ParentIndexNumber,IndexNumber", "StartIndex", startIndex, "Limit", max);
        }
        if (LIKED.equals(where)) {
            return userItems(s, "Filters", "IsFavorite", "IncludeItemTypes", "Audio", "Recursive", "true",
                "SortBy", "SortName", "StartIndex", startIndex, "Limit", max);
        }
        if (RECENT.equals(where)) {
            // Recently played is a short list, not the whole history.
            int end = Math.min(start + limit, 100);
            if (start >= end) return new JSONArray();
            return userItems(s, "Filters", "IsPlayed", "IncludeItemTypes", "Audio", "Recursive", "true",
                "SortBy", "DatePlayed", "SortOrder", "Descending", "StartIndex", startIndex, "Limit", String.valueOf(end - start));
        }
        return new JSONArray();
    }

    // ---------- Items ----------

    private static MediaItem folder(String id, String title, int mediaType, int childStyle, boolean playable) {
        Bundle extras = new Bundle();
        extras.putInt(BROWSABLE_HINT, childStyle);
        extras.putInt(PLAYABLE_HINT, STYLE_LIST);
        return new MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(new MediaMetadata.Builder()
                .setTitle(title)
                .setIsBrowsable(true)
                .setIsPlayable(playable)
                .setMediaType(mediaType)
                .setExtras(extras)
                .build())
            .build();
    }

    private MediaItem album(JSONObject item) {
        return new MediaItem.Builder()
            .setMediaId("album|" + Tracks.str(item, "Id"))
            .setMediaMetadata(new MediaMetadata.Builder()
                .setTitle(Tracks.str(item, "Name"))
                .setArtist(Tracks.str(item, "AlbumArtist"))
                .setArtworkUri(ArtworkProvider.forItem(context, item))
                .setIsBrowsable(true)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_ALBUM)
                .build())
            .build();
    }

    private MediaItem artist(JSONObject item) {
        Bundle extras = new Bundle();
        extras.putInt(BROWSABLE_HINT, STYLE_GRID);
        return new MediaItem.Builder()
            .setMediaId("artist|" + Tracks.str(item, "Id"))
            .setMediaMetadata(new MediaMetadata.Builder()
                .setTitle(Tracks.str(item, "Name"))
                .setArtworkUri(ArtworkProvider.forItem(context, item))
                .setIsBrowsable(true)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_ARTIST)
                .setExtras(extras)
                .build())
            .build();
    }

    private MediaItem playlist(JSONObject item) {
        return new MediaItem.Builder()
            .setMediaId("playlist|" + Tracks.str(item, "Id"))
            .setMediaMetadata(new MediaMetadata.Builder()
                .setTitle(Tracks.str(item, "Name"))
                .setArtworkUri(ArtworkProvider.forItem(context, item))
                .setIsBrowsable(true)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
                .build())
            .build();
    }

    // ---------- HTTP ----------

    private static JSONArray userItems(NativeSession s, String... params) throws Exception {
        JSONArray items = get(s, "/Users/" + s.userId + "/Items", params).optJSONArray("Items");
        return items != null ? items : new JSONArray();
    }

    private static JSONObject get(NativeSession s, String path, String... params) throws Exception {
        Uri.Builder b = Uri.parse(s.serverUrl + path).buildUpon();
        for (int i = 0; i + 1 < params.length; i += 2) b.appendQueryParameter(params[i], params[i + 1]);
        HttpURLConnection conn = (HttpURLConnection) new URL(b.build().toString()).openConnection();
        try {
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(15000);
            conn.setRequestProperty("Authorization", s.authHeader());
            conn.setRequestProperty("X-Emby-Token", s.accessToken);
            conn.setRequestProperty("Accept", "application/json");
            int code = conn.getResponseCode();
            if (code == 401) throw new NotSignedInException();
            if (code != 200) throw new java.io.IOException("HTTP " + code + " for " + path);
            try (InputStream in = conn.getInputStream()) {
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                byte[] chunk = new byte[16384];
                int n;
                while ((n = in.read(chunk)) > 0) buf.write(chunk, 0, n);
                return new JSONObject(buf.toString(StandardCharsets.UTF_8.name()));
            }
        } finally {
            conn.disconnect();
        }
    }
}
