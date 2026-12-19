package com.triptych.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

// Songs that played to their natural end, for the app's play counts and
// stats (the 'trackended' handler in app.js marks them played on the
// server). Kept until the app takes them: a drive with Android Auto can play
// for an hour with the app's WebView not running at all.
final class PlayLog {
    private static final String KEY = "plays";
    private static final int MAX = 500;
    private static volatile Runnable listener;

    private PlayLog() {}

    static void setListener(Runnable callback) {
        listener = callback;
    }

    static synchronized void add(Context context, String itemId) {
        if (itemId == null || itemId.isEmpty()) return;
        SharedPreferences prefs = context.getSharedPreferences(NativeSession.PLAYER_PREFS, Context.MODE_PRIVATE);
        try {
            JSONArray plays = new JSONArray(prefs.getString(KEY, "[]"));
            JSONObject play = new JSONObject();
            play.put("id", itemId);
            play.put("at", System.currentTimeMillis());
            plays.put(play);
            while (plays.length() > MAX) plays.remove(0);
            prefs.edit().putString(KEY, plays.toString()).apply();
        } catch (Exception ignored) {
            return;
        }
        Runnable callback = listener;
        if (callback != null) callback.run();
    }

    static synchronized JSONArray drain(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(NativeSession.PLAYER_PREFS, Context.MODE_PRIVATE);
        JSONArray plays;
        try {
            plays = new JSONArray(prefs.getString(KEY, "[]"));
        } catch (Exception e) {
            plays = new JSONArray();
        }
        prefs.edit().remove(KEY).apply();
        return plays;
    }
}
