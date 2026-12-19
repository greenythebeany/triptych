package com.triptych.app;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

// What Android Auto shows when browsing Triptych, with the app's saved
// session (NativeSession) and what the app handed over (CarLibrary):
//
//   Home        Made For You mixes, Recently played, pinned albums,
//               Recently added, Liked songs and Downloads
//   Albums      grid -> album -> songs
//   Artists     grid -> their albums -> songs
//   Playlists   Liked songs, Downloads, then the user's playlists
//
// Every list of songs starts with "Shuffle play". Search lists songs,
// albums and artists under their own headings. Labels come from the app
// (in its language); English until it has sent them.
//
// Ids: the tabs by name, "album|<id>", "artist|<id>", "playlist|<id>",
// "mix|<key>", "liked", "recent", "downloads", "shuffle|<one of those>",
// and songs as Tracks.mediaId.
final class LibraryTree {
    static final String ROOT = "root";
    private static final String HOME = "home";
    private static final String ALBUMS = "albums";
    private static final String ARTISTS = "artists";
    private static final String PLAYLISTS = "playlists";
    private static final String RECENT = "recent";
    private static final String LIKED = "liked";
    private static final String DOWNLOADS = "downloads";
    // A queue picked in the car can't be endless: the rest of the songs in
    // the list it came from, up to this many.
    private static final int MAX_QUEUE = 500;

    // Android Auto's layout hints (androidx.media.utils.MediaConstants).
    private static final String BROWSABLE_HINT = "android.media.browse.CONTENT_STYLE_BROWSABLE_HINT";
    private static final String PLAYABLE_HINT = "android.media.browse.CONTENT_STYLE_PLAYABLE_HINT";
    private static final String SINGLE_ITEM_HINT = "android.media.browse.CONTENT_STYLE_SINGLE_ITEM_HINT";
    private static final String GROUP_TITLE = "android.media.browse.CONTENT_STYLE_GROUP_TITLE_HINT";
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

    private final Context context;

    LibraryTree(Context context) {
        this.context = context.getApplicationContext();
    }

    static Bundle rootExtras() {
        Bundle extras = new Bundle();
        extras.putBoolean(SEARCH_SUPPORTED, true);
        extras.putInt(BROWSABLE_HINT, STYLE_GRID);
        extras.putInt(PLAYABLE_HINT, STYLE_LIST);
        return extras;
    }

    static MediaItem root() {
        return folder(ROOT, "Triptych", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, STYLE_LIST, null);
    }

    // The app's word for `key` (see carLabels in nativePlayer.js).
    String label(String key, String fallback) {
        JSONObject labels = CarLibrary.load(context).optJSONObject("labels");
        String text = labels != null ? labels.optString(key, "") : "";
        return text.isEmpty() ? fallback : text;
    }

    // The message the car shows when the server can't be used.
    String signInMessage() {
        return label("signIn", "Open Triptych on your phone and sign in");
    }

    private NativeSession session() throws LibrarySource.NotSignedInException {
        NativeSession s = NativeSession.load(context);
        if (s == null) throw new LibrarySource.NotSignedInException();
        return s;
    }

    private Uri icon(String name) {
        return new Uri.Builder().scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
            .authority(context.getPackageName()).appendPath("drawable").appendPath(name).build();
    }

    // ---------- Browsing ----------

    List<MediaItem> children(String parentId, int page, int pageSize) throws Exception {
        int start = Math.max(0, page) * Math.max(1, pageSize);
        int limit = Math.max(1, pageSize);
        List<MediaItem> out = new ArrayList<>();
        if (ROOT.equals(parentId)) {
            if (page > 0) return out;
            out.add(folder(HOME, label("home", "Home"), MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, STYLE_GRID, icon("ic_car_home")));
            out.add(folder(ALBUMS, label("albums", "Albums"), MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS, STYLE_GRID, icon("ic_car_album")));
            out.add(folder(ARTISTS, label("artists", "Artists"), MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS, STYLE_GRID, icon("ic_car_artist")));
            out.add(folder(PLAYLISTS, label("playlists", "Playlists"), MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS, STYLE_LIST, icon("ic_car_playlist")));
            return out;
        }
        if (HOME.equals(parentId)) return page > 0 ? out : home();
        if (PLAYLISTS.equals(parentId) && page == 0) {
            out.add(folder(LIKED, label("liked", "Liked songs"), MediaMetadata.MEDIA_TYPE_PLAYLIST, STYLE_LIST, CarTiles.glyph(context, CarTiles.LIKED, label("liked", "Liked songs"))));
            if (CarLibrary.downloads(context).length() > 0) {
                out.add(folder(DOWNLOADS, label("downloads", "Downloads"), MediaMetadata.MEDIA_TYPE_PLAYLIST, STYLE_LIST, CarTiles.glyph(context, CarTiles.DOWNLOADS, label("downloads", "Downloads"))));
            }
        }
        // Downloads and mixes need no server.
        if (DOWNLOADS.equals(parentId) || parentId.startsWith("mix|")) {
            List<MediaItem> songs = appTracks(parentId);
            if (page == 0 && !songs.isEmpty()) out.add(shuffleItem(parentId));
            out.addAll(songs.subList(Math.min(start, songs.size()), Math.min(start + limit, songs.size())));
            return out;
        }
        NativeSession s = session();
        LibrarySource source = LibrarySource.of(s);
        if (ALBUMS.equals(parentId)) {
            addAll(out, source.albums(start, limit), this::album);
        } else if (ARTISTS.equals(parentId)) {
            addAll(out, source.artists(start, limit), this::artist);
        } else if (PLAYLISTS.equals(parentId)) {
            addAll(out, source.playlists(start, limit), this::playlist);
        } else if (parentId.startsWith("artist|")) {
            if (page == 0) out.add(shuffleItem(parentId));
            addAll(out, source.artistAlbums(parentId.substring("artist|".length()), start, limit), this::album);
        } else {
            JSONArray items = source.tracks(parentId, start, limit);
            if (page == 0 && items.length() > 0) out.add(shuffleItem(parentId));
            for (int i = 0; i < items.length(); i++) out.add(Tracks.fromJellyfin(context, s, items.getJSONObject(i), parentId));
        }
        return out;
    }

    private interface ItemMaker {
        MediaItem make(JSONObject item);
    }

    private static void addAll(List<MediaItem> out, JSONArray items, ItemMaker maker) throws Exception {
        for (int i = 0; i < items.length(); i++) out.add(maker.make(items.getJSONObject(i)));
    }

    // Home, in sections like the app's: each one that fails (offline, say)
    // is left out rather than failing the whole tab.
    private List<MediaItem> home() {
        List<MediaItem> out = new ArrayList<>();
        String madeForYou = label("madeForYou", "Made For You");
        JSONArray mixes = CarLibrary.mixes(context);
        for (int i = 0; i < mixes.length(); i++) {
            JSONObject mix = mixes.optJSONObject(i);
            if (mix != null) out.add(grouped(mixItem(mix), madeForYou));
        }
        NativeSession s = NativeSession.load(context);
        LibrarySource source = s != null ? LibrarySource.of(s) : null;
        if (source != null) {
            try {
                String recent = label("recentlyPlayed", "Recently played");
                JSONArray songs = source.tracks(RECENT, 0, 8);
                for (int i = 0; i < songs.length(); i++) {
                    out.add(grouped(Tracks.fromJellyfin(context, s, songs.getJSONObject(i), RECENT), recent));
                }
            } catch (Exception ignored) {
                // Offline: the rest of Home still shows.
            }
        }
        String pinnedTitle = label("pinned", "Pinned");
        JSONArray pinned = CarLibrary.pinned(context);
        for (int i = 0; i < pinned.length(); i++) {
            JSONObject album = pinned.optJSONObject(i);
            if (album != null) out.add(grouped(album(album), pinnedTitle));
        }
        if (source != null) {
            try {
                String added = label("recentlyAdded", "Recently added");
                JSONArray albums = source.newestAlbums(12);
                for (int i = 0; i < albums.length(); i++) out.add(grouped(album(albums.getJSONObject(i)), added));
            } catch (Exception ignored) {
                // Offline.
            }
        }
        String library = label("library", "Your library");
        out.add(grouped(folder(LIKED, label("liked", "Liked songs"), MediaMetadata.MEDIA_TYPE_PLAYLIST, STYLE_LIST, CarTiles.glyph(context, CarTiles.LIKED, label("liked", "Liked songs"))), library));
        if (CarLibrary.downloads(context).length() > 0) {
            out.add(grouped(folder(DOWNLOADS, label("downloads", "Downloads"), MediaMetadata.MEDIA_TYPE_PLAYLIST, STYLE_LIST, CarTiles.glyph(context, CarTiles.DOWNLOADS, label("downloads", "Downloads"))), library));
        }
        return out;
    }

    MediaItem item(String mediaId) throws Exception {
        switch (mediaId) {
            case ROOT: return root();
            case HOME: return folder(HOME, label("home", "Home"), MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, STYLE_GRID, icon("ic_car_home"));
            case ALBUMS: return folder(ALBUMS, label("albums", "Albums"), MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS, STYLE_GRID, icon("ic_car_album"));
            case ARTISTS: return folder(ARTISTS, label("artists", "Artists"), MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS, STYLE_GRID, icon("ic_car_artist"));
            case PLAYLISTS: return folder(PLAYLISTS, label("playlists", "Playlists"), MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS, STYLE_LIST, icon("ic_car_playlist"));
            case LIKED: return folder(LIKED, label("liked", "Liked songs"), MediaMetadata.MEDIA_TYPE_PLAYLIST, STYLE_LIST, CarTiles.glyph(context, CarTiles.LIKED, label("liked", "Liked songs")));
            case DOWNLOADS: return folder(DOWNLOADS, label("downloads", "Downloads"), MediaMetadata.MEDIA_TYPE_PLAYLIST, STYLE_LIST, CarTiles.glyph(context, CarTiles.DOWNLOADS, label("downloads", "Downloads")));
            default: break;
        }
        if (mediaId.startsWith("shuffle|")) return shuffleItem(mediaId.substring("shuffle|".length()));
        if (mediaId.startsWith("mix|")) {
            JSONObject mix = CarLibrary.mix(context, mediaId.substring("mix|".length()));
            if (mix == null) throw new IllegalArgumentException("No mix " + mediaId);
            return mixItem(mix);
        }
        int bar = mediaId.lastIndexOf('|');
        String id = bar >= 0 ? mediaId.substring(bar + 1) : mediaId;
        if (mediaId.startsWith("track|")) {
            String where = mediaId.substring("track|".length(), Math.max("track|".length(), bar));
            MediaItem fromApp = appTrack(where, id);
            if (fromApp != null) return fromApp;
            NativeSession s = session();
            return Tracks.fromJellyfin(context, s, LibrarySource.of(s).item(id), where);
        }
        NativeSession s = session();
        JSONObject item = LibrarySource.of(s).item(id);
        if (mediaId.startsWith("album|")) return album(item);
        if (mediaId.startsWith("artist|")) return artist(item);
        if (mediaId.startsWith("playlist|")) return playlist(item);
        return Tracks.fromJellyfin(context, s, item, "q");
    }

    // ---------- Search ----------

    // Songs, albums and artists, each under its own heading (all on the
    // first page: the car shows one list).
    List<MediaItem> search(String query, int page, int pageSize) throws Exception {
        List<MediaItem> out = new ArrayList<>();
        if (page > 0 || query.trim().isEmpty()) return out;
        NativeSession s = session();
        LibrarySource source = LibrarySource.of(s);
        String songsTitle = label("songs", "Songs");
        JSONArray songs = source.searchSongs(query, 0, 12);
        for (int i = 0; i < songs.length(); i++) out.add(grouped(Tracks.fromJellyfin(context, s, songs.getJSONObject(i), "search"), songsTitle));
        String albumsTitle = label("albums", "Albums");
        JSONArray albums = source.searchAlbums(query, 8);
        for (int i = 0; i < albums.length(); i++) out.add(grouped(album(albums.getJSONObject(i)), albumsTitle));
        String artistsTitle = label("artists", "Artists");
        JSONArray artists = source.searchArtists(query, 8);
        for (int i = 0; i < artists.length(); i++) out.add(grouped(artist(artists.getJSONObject(i)), artistsTitle));
        return out;
    }

    // ---------- Playing what was picked ----------

    // What to queue when the car (or the Assistant) asks to play one thing:
    // a song plays on through the rest of the list it was picked from; an
    // album, playlist, artist, mix or list plays from its first song;
    // "Shuffle play" the same list shuffled; a voice search the matching
    // songs, else the first matching album. null when it can't be resolved.
    Picked resolve(MediaItem requested) throws Exception {
        String mediaId = requested.mediaId;
        if (mediaId.isEmpty() && requested.requestMetadata.searchQuery != null) {
            return playSearch(requested.requestMetadata.searchQuery);
        }
        if (mediaId.startsWith("shuffle|")) {
            Picked list = list(mediaId.substring("shuffle|".length()));
            List<MediaItem> shuffled = new ArrayList<>(list.items);
            Collections.shuffle(shuffled);
            return new Picked(shuffled, 0);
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
            || mediaId.startsWith("mix|") || LIKED.equals(mediaId) || RECENT.equals(mediaId) || DOWNLOADS.equals(mediaId)) {
            return list(mediaId);
        }
        return null;
    }

    private Picked list(String where) throws Exception {
        if (DOWNLOADS.equals(where) || where.startsWith("mix|")) return new Picked(appTracks(where), 0);
        NativeSession s = session();
        JSONArray items = LibrarySource.of(s).tracks(where, 0, MAX_QUEUE);
        List<MediaItem> out = new ArrayList<>();
        for (int i = 0; i < items.length(); i++) out.add(Tracks.fromJellyfin(context, s, items.getJSONObject(i), where));
        return new Picked(out, 0);
    }

    private Picked playSearch(String query) throws Exception {
        if (query.trim().isEmpty()) {
            // "Play music on Triptych": the first mix, else recently played.
            JSONArray mixes = CarLibrary.mixes(context);
            if (mixes.length() > 0) return list("mix|" + mixes.getJSONObject(0).optString("key"));
            return list(RECENT);
        }
        NativeSession s = session();
        LibrarySource source = LibrarySource.of(s);
        List<MediaItem> songs = new ArrayList<>();
        JSONArray items = source.searchSongs(query, 0, 50);
        for (int i = 0; i < items.length(); i++) songs.add(Tracks.fromJellyfin(context, s, items.getJSONObject(i), "search"));
        if (songs.isEmpty()) {
            JSONArray albums = source.searchAlbums(query, 1);
            if (albums.length() > 0) return list("album|" + albums.getJSONObject(0).optString("Id"));
            JSONArray artists = source.searchArtists(query, 1);
            if (artists.length() > 0) return list("artist|" + artists.getJSONObject(0).optString("Id"));
        }
        return songs.isEmpty() ? null : new Picked(songs, 0);
    }

    // Songs only the app knows about: a mix's, or the downloads.
    private List<MediaItem> appTracks(String where) {
        JSONArray entries;
        if (DOWNLOADS.equals(where)) {
            entries = CarLibrary.downloads(context);
        } else {
            JSONObject mix = CarLibrary.mix(context, where.substring("mix|".length()));
            entries = mix != null ? mix.optJSONArray("entries") : null;
        }
        List<MediaItem> out = new ArrayList<>();
        NativeSession s = NativeSession.load(context);
        for (int i = 0; entries != null && i < entries.length(); i++) {
            JSONObject entry = entries.optJSONObject(i);
            if (entry != null) out.add(Tracks.fromApp(context, s, entry, where));
        }
        return out;
    }

    private MediaItem appTrack(String where, String id) {
        if (!DOWNLOADS.equals(where) && !where.startsWith("mix|")) return null;
        for (MediaItem item : appTracks(where)) {
            if (id.equals(Tracks.itemId(item))) return item;
        }
        return null;
    }

    // ---------- Items ----------

    private static MediaItem grouped(MediaItem item, String group) {
        Bundle extras = item.mediaMetadata.extras != null ? new Bundle(item.mediaMetadata.extras) : new Bundle();
        extras.putString(GROUP_TITLE, group);
        return item.buildUpon().setMediaMetadata(item.mediaMetadata.buildUpon().setExtras(extras).build()).build();
    }

    // Opens when tapped, like other music apps in the car: what to play is
    // inside ("Shuffle play", then the songs). The voice assistant can still
    // play a list by its id (resolve).
    private static MediaItem folder(String id, String title, int mediaType, int childStyle, Uri icon) {
        Bundle extras = new Bundle();
        extras.putInt(BROWSABLE_HINT, childStyle);
        extras.putInt(PLAYABLE_HINT, STYLE_LIST);
        return new MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(new MediaMetadata.Builder()
                .setTitle(title)
                .setArtworkUri(icon)
                .setIsBrowsable(true)
                .setIsPlayable(false)
                .setMediaType(mediaType)
                .setExtras(extras)
                .build())
            .build();
    }

    private MediaItem shuffleItem(String where) {
        Bundle extras = new Bundle();
        extras.putInt(SINGLE_ITEM_HINT, STYLE_LIST);
        return new MediaItem.Builder()
            .setMediaId("shuffle|" + where)
            .setMediaMetadata(new MediaMetadata.Builder()
                .setTitle(label("shufflePlay", "Shuffle play"))
                .setArtworkUri(CarTiles.glyph(context, CarTiles.SHUFFLE, label("shufflePlay", "Shuffle play")))
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
                .setExtras(extras)
                .build())
            .build();
    }

    // A Made For You mix: opens to its songs. Its tile is drawn like the
    // app's (CarTiles).
    private MediaItem mixItem(JSONObject mix) {
        Uri art = CarTiles.mix(context, mix.optString("title"), mix.optJSONArray("entries"));
        Bundle extras = new Bundle();
        extras.putInt(SINGLE_ITEM_HINT, STYLE_GRID);
        extras.putInt(PLAYABLE_HINT, STYLE_LIST);
        return new MediaItem.Builder()
            .setMediaId("mix|" + mix.optString("key"))
            .setMediaMetadata(new MediaMetadata.Builder()
                .setTitle(mix.optString("title"))
                .setSubtitle(mix.optString("subtitle", ""))
                .setArtworkUri(art)
                .setIsBrowsable(true)
                .setIsPlayable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
                .setExtras(extras)
                .build())
            .build();
    }

    private MediaItem album(JSONObject item) {
        Bundle extras = new Bundle();
        extras.putInt(SINGLE_ITEM_HINT, STYLE_GRID);
        return new MediaItem.Builder()
            .setMediaId("album|" + Tracks.str(item, "Id"))
            .setMediaMetadata(new MediaMetadata.Builder()
                .setTitle(Tracks.str(item, "Name"))
                .setSubtitle(Tracks.str(item, "AlbumArtist"))
                .setArtist(Tracks.str(item, "AlbumArtist"))
                .setArtworkUri(ArtworkProvider.forItem(context, item))
                .setIsBrowsable(true)
                .setIsPlayable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_ALBUM)
                .setExtras(extras)
                .build())
            .build();
    }

    private MediaItem artist(JSONObject item) {
        Bundle extras = new Bundle();
        extras.putInt(BROWSABLE_HINT, STYLE_GRID);
        extras.putInt(SINGLE_ITEM_HINT, STYLE_GRID);
        return new MediaItem.Builder()
            .setMediaId("artist|" + Tracks.str(item, "Id"))
            .setMediaMetadata(new MediaMetadata.Builder()
                .setTitle(Tracks.str(item, "Name"))
                .setArtworkUri(ArtworkProvider.forItem(context, item))
                .setIsBrowsable(true)
                .setIsPlayable(false)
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
                .setIsPlayable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
                .build())
            .build();
    }
}
