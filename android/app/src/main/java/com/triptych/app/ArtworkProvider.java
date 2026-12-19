package com.triptych.app;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import org.json.JSONObject;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;
import java.util.regex.Pattern;

// Server covers (Jellyfin or Subsonic) as content:// URIs, for Android Auto's browse lists (the
// car fetches artwork itself and takes no http URLs) and the media
// notification. Each cover is fetched once with the signed-in session,
// cropped to a centred square -- covers that aren't square came out
// stretched in the notification and lock screen -- and cached.
//
// Exported, since the car's process reads it. It only ever builds cover URLs
// for the user's own server from an item id and tag, so it can't be used to
// fetch anything else.
public class ArtworkProvider extends ContentProvider {
    private static final int SIZE = 512;
    private static final int MAX_CACHED = 400;
    static final Pattern SAFE = Pattern.compile("[A-Za-z0-9_.-]{1,128}");

    // Cover for a Jellyfin item (a track, album, playlist or artist), or null
    // when it has none. Tracks without their own art use their album's, like
    // imageUrl in jellyfin.js.
    static Uri forItem(Context context, JSONObject item) {
        if (item == null) return null;
        JSONObject tags = item.optJSONObject("ImageTags");
        String tag = tags != null ? tags.optString("Primary", "") : "";
        String id = !tag.isEmpty() ? item.optString("Id", "") : item.optString("AlbumId", "");
        if (id.isEmpty()) return null;
        Uri.Builder b = new Uri.Builder().scheme("content").authority(context.getPackageName() + ".artwork").appendPath(id);
        if (!tag.isEmpty()) b.appendQueryParameter("tag", tag);
        return b.build();
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        Context context = getContext();
        if (context == null) throw new FileNotFoundException(uri.toString());
        if (CarTiles.isTile(uri)) {
            File tile = CarTiles.open(context, uri);
            if (tile == null) throw new FileNotFoundException(uri.toString());
            return ParcelFileDescriptor.open(tile, ParcelFileDescriptor.MODE_READ_ONLY);
        }
        String id = uri.getLastPathSegment();
        String tag = uri.getQueryParameter("tag");
        if (id == null || !SAFE.matcher(id).matches() || (tag != null && !SAFE.matcher(tag).matches())) {
            throw new FileNotFoundException(uri.toString());
        }
        File dir = new File(context.getCacheDir(), "car-covers");
        File file = new File(dir, id + "_" + (tag != null ? tag : "none") + ".jpg");
        if (!file.exists()) fetch(context, dir, file, id, tag);
        if (!file.exists()) throw new FileNotFoundException(uri.toString());
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    // The square cover for a server item, fetched if not cached yet; null
    // offline or when it has none. For CarTiles' mix tiles.
    static Bitmap cover(Context context, String id, String tag) {
        if (id == null || !SAFE.matcher(id).matches() || (tag != null && !tag.isEmpty() && !SAFE.matcher(tag).matches())) return null;
        String t = tag != null && !tag.isEmpty() ? tag : null;
        File dir = new File(context.getCacheDir(), "car-covers");
        File file = new File(dir, id + "_" + (t != null ? t : "none") + ".jpg");
        if (!file.exists()) fetch(context, dir, file, id, t);
        return file.exists() ? BitmapFactory.decodeFile(file.getPath()) : null;
    }

    static void trimCache(File dir) {
        trim(dir);
    }

    private static void fetch(Context context, File dir, File file, String id, String tag) {
        NativeSession session = NativeSession.load(context);
        if (session == null) return;
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(session.imageUrl(id, tag, SIZE)).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            if (!session.subsonic) {
                conn.setRequestProperty("Authorization", session.authHeader());
                conn.setRequestProperty("X-Emby-Token", session.accessToken);
            }
            if (conn.getResponseCode() != 200) return;
            Bitmap source;
            try (InputStream in = conn.getInputStream()) {
                source = BitmapFactory.decodeStream(in);
            }
            if (source == null) return;
            int side = Math.min(source.getWidth(), source.getHeight());
            Bitmap square = Bitmap.createBitmap(source, (source.getWidth() - side) / 2, (source.getHeight() - side) / 2, side, side);
            Bitmap scaled = side > SIZE ? Bitmap.createScaledBitmap(square, SIZE, SIZE, true) : square;
            if (!dir.exists() && !dir.mkdirs()) return;
            File tmp = new File(dir, file.getName() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                scaled.compress(Bitmap.CompressFormat.JPEG, 90, out);
            }
            if (!tmp.renameTo(file)) tmp.delete();
            trim(dir);
        } catch (Exception ignored) {
            // Offline or no cover: the car shows its placeholder.
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static void trim(File dir) {
        File[] files = dir.listFiles();
        if (files == null || files.length <= MAX_CACHED) return;
        Arrays.sort(files, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        for (int i = 0; i < files.length - MAX_CACHED; i++) files[i].delete();
    }

    @Override
    public String getType(Uri uri) {
        return "image/jpeg";
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
