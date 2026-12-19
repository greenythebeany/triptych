package com.triptych.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

// What only the app knows, handed over for Android Auto's Home and
// Downloads (NativePlayerPlugin.setCarLibrary, from nativePlayer.js):
//
//   { mixes: [{ key, title, entries }], pinned: [album], downloads: [entry] }
//
// Made For You mixes are worked out in the app from the listening history,
// pinned albums and the downloads index live in its storage. Entries are
// queue entries as NativePlayerPlugin.setQueue takes them. Kept in a file,
// so the car has them with the app closed.
final class CarLibrary {
    private static final String FILE = "car-library.json";
    private static JSONObject cached;
    private static long cachedModified;

    private CarLibrary() {}

    static synchronized void save(Context context, String json) throws Exception {
        new JSONObject(json);
        File file = new File(context.getFilesDir(), FILE);
        File tmp = new File(context.getFilesDir(), FILE + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(json.getBytes(StandardCharsets.UTF_8));
        }
        if (!tmp.renameTo(file)) throw new java.io.IOException("Could not save the car library");
        cached = null;
    }

    static synchronized JSONObject load(Context context) {
        File file = new File(context.getFilesDir(), FILE);
        if (!file.exists()) return new JSONObject();
        if (cached != null && cachedModified == file.lastModified()) return cached;
        try {
            cached = new JSONObject(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
            cachedModified = file.lastModified();
        } catch (Exception e) {
            cached = new JSONObject();
        }
        return cached;
    }

    static JSONArray mixes(Context context) {
        JSONArray mixes = load(context).optJSONArray("mixes");
        return mixes != null ? mixes : new JSONArray();
    }

    static JSONObject mix(Context context, String key) {
        JSONArray mixes = mixes(context);
        for (int i = 0; i < mixes.length(); i++) {
            JSONObject mix = mixes.optJSONObject(i);
            if (mix != null && key.equals(mix.optString("key"))) return mix;
        }
        return null;
    }

    static JSONArray pinned(Context context) {
        JSONArray pinned = load(context).optJSONArray("pinned");
        return pinned != null ? pinned : new JSONArray();
    }

    static JSONArray downloads(Context context) {
        JSONArray downloads = load(context).optJSONArray("downloads");
        return downloads != null ? downloads : new JSONArray();
    }
}
