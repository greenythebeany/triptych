package com.triptych.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

// The server behind Android Auto's browse tree (LibraryTree): Jellyfin or
// Subsonic. Everything comes back in Jellyfin's item shape (Id, Name,
// Album, AlbumId, Artists, ImageTags...), the way subsonic.js maps Subsonic
// for the app, so the rest of the native side handles one shape. Every call
// blocks on the network.
interface LibrarySource {
    // An album/playlist/artist/... list: "album|<id>", "playlist|<id>",
    // "artist|<id>", "liked" or "recent".
    JSONArray tracks(String where, int start, int limit) throws Exception;

    JSONArray albums(int start, int limit) throws Exception;

    JSONArray newestAlbums(int limit) throws Exception;

    JSONArray artists(int start, int limit) throws Exception;

    JSONArray artistAlbums(String artistId, int start, int limit) throws Exception;

    JSONArray playlists(int start, int limit) throws Exception;

    JSONArray searchSongs(String query, int start, int limit) throws Exception;

    JSONArray searchAlbums(String query, int limit) throws Exception;

    JSONArray searchArtists(String query, int limit) throws Exception;

    // One item (song, album, playlist or artist) by id.
    JSONObject item(String id) throws Exception;

    void setFavorite(String id, boolean favorite) throws Exception;

    static LibrarySource of(NativeSession session) {
        return session.subsonic ? new SubsonicSource(session) : new JellyfinSource(session);
    }

    final class NotSignedInException extends Exception {}

    // GET/POST/DELETE returning parsed JSON ({} for an empty body).
    static JSONObject request(String method, String url, String authHeader, String token) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        try {
            conn.setRequestMethod(method);
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(15000);
            if (authHeader != null) conn.setRequestProperty("Authorization", authHeader);
            if (token != null) conn.setRequestProperty("X-Emby-Token", token);
            conn.setRequestProperty("Accept", "application/json");
            int code = conn.getResponseCode();
            if (code == 401) throw new NotSignedInException();
            if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
            try (InputStream in = conn.getInputStream()) {
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                byte[] chunk = new byte[16384];
                int n;
                while ((n = in.read(chunk)) > 0) buf.write(chunk, 0, n);
                String body = buf.toString(StandardCharsets.UTF_8.name()).trim();
                return body.isEmpty() ? new JSONObject() : new JSONObject(body);
            }
        } finally {
            conn.disconnect();
        }
    }
}
