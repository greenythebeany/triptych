package com.triptych.app;

import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

// LibrarySource for Jellyfin, with the queries jellyfin.js uses.
final class JellyfinSource implements LibrarySource {
    private final NativeSession s;

    JellyfinSource(NativeSession session) {
        this.s = session;
    }

    @Override
    public JSONArray tracks(String where, int start, int limit) throws Exception {
        String startIndex = String.valueOf(start);
        String max = String.valueOf(limit);
        if (where.startsWith("album|")) {
            return userItems("ParentId", where.substring("album|".length()), "IncludeItemTypes", "Audio",
                "Recursive", "true", "SortBy", "ParentIndexNumber,IndexNumber,SortName", "StartIndex", startIndex, "Limit", max);
        }
        if (where.startsWith("playlist|")) {
            return items(get("/Playlists/" + where.substring("playlist|".length()) + "/Items",
                "userId", s.userId, "StartIndex", startIndex, "Limit", max));
        }
        if (where.startsWith("artist|")) {
            return userItems("ArtistIds", where.substring("artist|".length()), "IncludeItemTypes", "Audio",
                "Recursive", "true", "SortBy", "Album,ParentIndexNumber,IndexNumber", "StartIndex", startIndex, "Limit", max);
        }
        if ("liked".equals(where)) {
            return userItems("Filters", "IsFavorite", "IncludeItemTypes", "Audio", "Recursive", "true",
                "SortBy", "SortName", "StartIndex", startIndex, "Limit", max);
        }
        if ("recent".equals(where)) {
            return userItems("Filters", "IsPlayed", "IncludeItemTypes", "Audio", "Recursive", "true",
                "SortBy", "DatePlayed", "SortOrder", "Descending", "StartIndex", startIndex, "Limit", max);
        }
        return new JSONArray();
    }

    @Override
    public JSONArray albums(int start, int limit) throws Exception {
        return userItems("IncludeItemTypes", "MusicAlbum", "Recursive", "true", "SortBy", "SortName",
            "StartIndex", String.valueOf(start), "Limit", String.valueOf(limit));
    }

    @Override
    public JSONArray newestAlbums(int limit) throws Exception {
        return userItems("IncludeItemTypes", "MusicAlbum", "Recursive", "true", "SortBy", "DateCreated",
            "SortOrder", "Descending", "Limit", String.valueOf(limit));
    }

    @Override
    public JSONArray artists(int start, int limit) throws Exception {
        return items(get("/Artists/AlbumArtists", "userId", s.userId, "SortBy", "SortName",
            "StartIndex", String.valueOf(start), "Limit", String.valueOf(limit)));
    }

    @Override
    public JSONArray artistAlbums(String artistId, int start, int limit) throws Exception {
        return userItems("IncludeItemTypes", "MusicAlbum", "Recursive", "true", "AlbumArtistIds", artistId,
            "SortBy", "ProductionYear,SortName", "SortOrder", "Descending",
            "StartIndex", String.valueOf(start), "Limit", String.valueOf(limit));
    }

    @Override
    public JSONArray playlists(int start, int limit) throws Exception {
        return userItems("IncludeItemTypes", "Playlist", "Recursive", "true", "SortBy", "SortName",
            "StartIndex", String.valueOf(start), "Limit", String.valueOf(limit));
    }

    @Override
    public JSONArray searchSongs(String query, int start, int limit) throws Exception {
        return userItems("SearchTerm", query, "IncludeItemTypes", "Audio", "Recursive", "true",
            "StartIndex", String.valueOf(start), "Limit", String.valueOf(limit));
    }

    @Override
    public JSONArray searchAlbums(String query, int limit) throws Exception {
        return userItems("SearchTerm", query, "IncludeItemTypes", "MusicAlbum", "Recursive", "true", "Limit", String.valueOf(limit));
    }

    @Override
    public JSONArray searchArtists(String query, int limit) throws Exception {
        return items(get("/Artists", "userId", s.userId, "SearchTerm", query, "Limit", String.valueOf(limit)));
    }

    @Override
    public JSONObject item(String id) throws Exception {
        return get("/Users/" + s.userId + "/Items/" + id);
    }

    @Override
    public void setFavorite(String id, boolean favorite) throws Exception {
        LibrarySource.request(favorite ? "POST" : "DELETE", s.serverUrl + "/Users/" + s.userId + "/FavoriteItems/" + id,
            s.authHeader(), s.accessToken);
    }

    private JSONArray userItems(String... params) throws Exception {
        return items(get("/Users/" + s.userId + "/Items", params));
    }

    private static JSONArray items(JSONObject response) {
        JSONArray items = response.optJSONArray("Items");
        return items != null ? items : new JSONArray();
    }

    private JSONObject get(String path, String... params) throws Exception {
        Uri.Builder b = Uri.parse(s.serverUrl + path).buildUpon();
        for (int i = 0; i + 1 < params.length; i += 2) b.appendQueryParameter(params[i], params[i + 1]);
        return LibrarySource.request("GET", b.build().toString(), s.authHeader(), s.accessToken);
    }
}
