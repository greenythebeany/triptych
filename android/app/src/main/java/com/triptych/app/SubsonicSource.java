package com.triptych.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;

// LibrarySource for Subsonic servers (Navidrome, Gonic...), mapped into
// Jellyfin's item shape the way subsonic.js does it for the app.
final class SubsonicSource implements LibrarySource {
    private final NativeSession s;

    SubsonicSource(NativeSession session) {
        this.s = session;
    }

    @Override
    public JSONArray tracks(String where, int start, int limit) throws Exception {
        JSONArray songs;
        if (where.startsWith("album|")) {
            songs = albumSongs(where.substring("album|".length()));
        } else if (where.startsWith("playlist|")) {
            JSONObject playlist = call("getPlaylist", "id", where.substring("playlist|".length())).optJSONObject("playlist");
            songs = mapSongs(playlist != null ? playlist.optJSONArray("entry") : null);
        } else if (where.startsWith("artist|")) {
            // The artist's songs, album by album, as far as needed.
            songs = new JSONArray();
            JSONArray albums = artistAlbums(where.substring("artist|".length()), 0, 50);
            for (int i = 0; i < albums.length() && songs.length() < start + limit; i++) {
                JSONArray more = albumSongs(albums.getJSONObject(i).optString("Id"));
                for (int j = 0; j < more.length(); j++) songs.put(more.get(j));
            }
        } else if ("liked".equals(where)) {
            JSONObject starred = call("getStarred2").optJSONObject("starred2");
            songs = mapSongs(starred != null ? starred.optJSONArray("song") : null);
        } else if ("recent".equals(where)) {
            // Subsonic keeps no list of played songs: the songs of the
            // recently played albums instead.
            songs = new JSONArray();
            JSONArray albums = albumList("recent", 0, 5);
            for (int i = 0; i < albums.length() && songs.length() < start + limit; i++) {
                JSONArray more = albumSongs(albums.getJSONObject(i).optString("Id"));
                for (int j = 0; j < more.length(); j++) songs.put(more.get(j));
            }
        } else {
            songs = new JSONArray();
        }
        return slice(songs, start, limit);
    }

    @Override
    public JSONArray albums(int start, int limit) throws Exception {
        return albumList("alphabeticalByName", start, limit);
    }

    @Override
    public JSONArray newestAlbums(int limit) throws Exception {
        return albumList("newest", 0, limit);
    }

    @Override
    public JSONArray artists(int start, int limit) throws Exception {
        JSONObject artists = call("getArtists").optJSONObject("artists");
        JSONArray all = new JSONArray();
        JSONArray index = artists != null ? artists.optJSONArray("index") : null;
        for (int i = 0; index != null && i < index.length(); i++) {
            JSONArray group = index.getJSONObject(i).optJSONArray("artist");
            for (int j = 0; group != null && j < group.length(); j++) all.put(artist(group.getJSONObject(j)));
        }
        return slice(all, start, limit);
    }

    @Override
    public JSONArray artistAlbums(String artistId, int start, int limit) throws Exception {
        JSONObject artist = call("getArtist", "id", artistId).optJSONObject("artist");
        JSONArray albums = artist != null ? artist.optJSONArray("album") : null;
        JSONArray out = new JSONArray();
        for (int i = 0; albums != null && i < albums.length(); i++) out.put(album(albums.getJSONObject(i)));
        return slice(out, start, limit);
    }

    @Override
    public JSONArray playlists(int start, int limit) throws Exception {
        JSONObject playlists = call("getPlaylists").optJSONObject("playlists");
        JSONArray list = playlists != null ? playlists.optJSONArray("playlist") : null;
        JSONArray out = new JSONArray();
        for (int i = 0; list != null && i < list.length(); i++) {
            JSONObject p = list.getJSONObject(i);
            JSONObject item = new JSONObject();
            item.put("Id", p.optString("id"));
            item.put("Name", p.optString("name"));
            item.put("Type", "Playlist");
            item.put("ImageTags", tags(p.optString("coverArt", "")));
            out.put(item);
        }
        return slice(out, start, limit);
    }

    @Override
    public JSONArray searchSongs(String query, int start, int limit) throws Exception {
        JSONObject result = call("search3", "query", query, "songCount", String.valueOf(limit), "songOffset", String.valueOf(start),
            "albumCount", "0", "artistCount", "0").optJSONObject("searchResult3");
        return mapSongs(result != null ? result.optJSONArray("song") : null);
    }

    @Override
    public JSONArray searchAlbums(String query, int limit) throws Exception {
        JSONObject result = call("search3", "query", query, "songCount", "0", "albumCount", String.valueOf(limit),
            "artistCount", "0").optJSONObject("searchResult3");
        JSONArray albums = result != null ? result.optJSONArray("album") : null;
        JSONArray out = new JSONArray();
        for (int i = 0; albums != null && i < albums.length(); i++) out.put(album(albums.getJSONObject(i)));
        return out;
    }

    @Override
    public JSONArray searchArtists(String query, int limit) throws Exception {
        JSONObject result = call("search3", "query", query, "songCount", "0", "albumCount", "0",
            "artistCount", String.valueOf(limit)).optJSONObject("searchResult3");
        JSONArray artists = result != null ? result.optJSONArray("artist") : null;
        JSONArray out = new JSONArray();
        for (int i = 0; artists != null && i < artists.length(); i++) out.put(artist(artists.getJSONObject(i)));
        return out;
    }

    @Override
    public JSONObject item(String id) throws Exception {
        try {
            return song(call("getSong", "id", id).getJSONObject("song"));
        } catch (IOException notASong) {
            JSONObject a = call("getAlbum", "id", id).optJSONObject("album");
            if (a == null) throw notASong;
            return album(a);
        }
    }

    @Override
    public void setFavorite(String id, boolean favorite) throws Exception {
        call(favorite ? "star" : "unstar", "id", id);
    }

    // ---------- Calls ----------

    private JSONObject call(String method, String... params) throws Exception {
        JSONObject body = LibrarySource.request("GET", s.subsonicUri(method, true, params).toString(), null, null)
            .optJSONObject("subsonic-response");
        if (body == null) throw new IOException("Not a Subsonic response");
        if (!"ok".equals(body.optString("status"))) {
            JSONObject error = body.optJSONObject("error");
            int code = error != null ? error.optInt("code") : 0;
            if (code == 40 || code == 41 || code == 44) throw new NotSignedInException();
            throw new IOException(error != null ? error.optString("message") : "Subsonic error");
        }
        return body;
    }

    private JSONArray albumList(String type, int start, int limit) throws Exception {
        JSONObject list = call("getAlbumList2", "type", type, "size", String.valueOf(Math.min(limit, 500)),
            "offset", String.valueOf(start)).optJSONObject("albumList2");
        JSONArray albums = list != null ? list.optJSONArray("album") : null;
        JSONArray out = new JSONArray();
        for (int i = 0; albums != null && i < albums.length(); i++) out.put(album(albums.getJSONObject(i)));
        return out;
    }

    private JSONArray albumSongs(String albumId) throws Exception {
        JSONObject album = call("getAlbum", "id", albumId).optJSONObject("album");
        return mapSongs(album != null ? album.optJSONArray("song") : null);
    }

    // ---------- Mapping (as _song / _album in subsonic.js) ----------

    private static JSONArray mapSongs(JSONArray songs) throws Exception {
        JSONArray out = new JSONArray();
        for (int i = 0; songs != null && i < songs.length(); i++) out.put(song(songs.getJSONObject(i)));
        return out;
    }

    private static JSONObject song(JSONObject x) throws Exception {
        JSONObject t = new JSONObject();
        t.put("Id", x.optString("id"));
        t.put("Type", "Audio");
        t.put("MediaType", "Audio");
        t.put("Name", x.optString("title"));
        t.put("Album", x.optString("album"));
        t.put("AlbumId", x.optString("albumId"));
        t.put("AlbumArtist", x.optString("displayAlbumArtist", x.optString("artist")));
        JSONArray artists = new JSONArray();
        if (!x.optString("artist").isEmpty()) artists.put(x.optString("artist"));
        t.put("Artists", artists);
        if (x.has("track")) t.put("IndexNumber", x.optInt("track"));
        if (x.has("discNumber")) t.put("ParentIndexNumber", x.optInt("discNumber"));
        t.put("RunTimeTicks", Math.round(x.optDouble("duration", 0) * 1e7));
        JSONObject gain = x.optJSONObject("replayGain");
        if (gain != null && gain.has("trackGain")) t.put("NormalizationGain", gain.optDouble("trackGain"));
        t.put("ImageTags", tags(x.optString("coverArt", "")));
        JSONObject user = new JSONObject();
        user.put("IsFavorite", x.has("starred"));
        user.put("PlayCount", x.optInt("playCount", 0));
        t.put("UserData", user);
        return t;
    }

    private static JSONObject album(JSONObject a) throws Exception {
        JSONObject item = new JSONObject();
        item.put("Id", a.optString("id"));
        item.put("AlbumId", a.optString("id"));
        item.put("Type", "MusicAlbum");
        item.put("Name", a.optString("name", a.optString("title")));
        item.put("AlbumArtist", a.optString("artist"));
        item.put("ImageTags", tags(a.optString("coverArt", "")));
        return item;
    }

    private static JSONObject artist(JSONObject a) throws Exception {
        JSONObject item = new JSONObject();
        String id = a.optString("id");
        item.put("Id", id);
        item.put("Type", "MusicArtist");
        item.put("Name", a.optString("name"));
        item.put("ImageTags", tags(a.optString("coverArt", "ar-" + id)));
        return item;
    }

    private static JSONObject tags(String coverArt) throws Exception {
        JSONObject tags = new JSONObject();
        if (!coverArt.isEmpty()) tags.put("Primary", coverArt);
        return tags;
    }

    private static JSONArray slice(JSONArray all, int start, int limit) throws Exception {
        JSONArray out = new JSONArray();
        for (int i = Math.max(0, start); i < all.length() && out.length() < limit; i++) out.put(all.get(i));
        return out;
    }
}
