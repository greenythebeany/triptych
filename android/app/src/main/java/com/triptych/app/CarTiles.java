package com.triptych.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

// Android Auto tiles in the app's Nothing look, for what has no cover of its
// own: Made For You mixes (like .mix-cover in nothing.css -- the albums as a
// red duotone on black under the dot grid, a red bar and the name in dot
// matrix), and Liked songs, Downloads and Shuffle play (a red dot glyph).
// Drawn on the phone, served by ArtworkProvider as
// content://<app>.artwork/tile/<kind>?title=...&c=<id>:<tag>,...
final class CarTiles {
    private static final int SIZE = 512;
    private static final int RED = 0xFFD71921;
    // Bump to redraw cached tiles after a design change.
    private static final String VERSION = "1";
    private static final int MAX_COVERS = 4;

    static final String MIX = "mix";
    static final String LIKED = "liked";
    static final String DOWNLOADS = "downloads";
    static final String SHUFFLE = "shuffle";

    private CarTiles() {}

    // A mix tile: its title over its first albums' covers.
    static Uri mix(Context context, String title, JSONArray entries) {
        List<String> covers = new ArrayList<>();
        List<String> albums = new ArrayList<>();
        for (int i = 0; entries != null && i < entries.length() && covers.size() < MAX_COVERS; i++) {
            try {
                JSONObject item = new JSONObject(entries.getJSONObject(i).optString("json", "{}"));
                String album = item.optString("AlbumId", item.optString("Id"));
                if (album.isEmpty() || albums.contains(album)) continue;
                albums.add(album);
                JSONObject tags = item.optJSONObject("ImageTags");
                String tag = tags != null ? tags.optString("Primary", "") : "";
                covers.add((tag.isEmpty() ? album : item.optString("Id")) + ":" + tag);
            } catch (Exception ignored) {
                // Left out.
            }
        }
        return uri(context, MIX, title).appendQueryParameter("c", String.join(",", covers)).build();
    }

    static Uri glyph(Context context, String kind, String title) {
        return uri(context, kind, title).build();
    }

    private static Uri.Builder uri(Context context, String kind, String title) {
        return new Uri.Builder().scheme("content").authority(context.getPackageName() + ".artwork")
            .appendPath("tile").appendPath(kind).appendQueryParameter("title", title);
    }

    static boolean isTile(Uri uri) {
        List<String> path = uri.getPathSegments();
        return path.size() == 2 && "tile".equals(path.get(0));
    }

    // The tile's file, drawn the first time it's asked for; null if it
    // can't be drawn.
    static File open(Context context, Uri uri) {
        String kind = uri.getPathSegments().get(1);
        if (!MIX.equals(kind) && !LIKED.equals(kind) && !DOWNLOADS.equals(kind) && !SHUFFLE.equals(kind)) return null;
        String title = uri.getQueryParameter("title");
        if (title == null) title = "";
        if (title.length() > 60) title = title.substring(0, 60);
        File dir = new File(context.getCacheDir(), "car-covers");
        File file = new File(dir, "tile-" + hash(VERSION + uri) + ".jpg");
        if (file.exists()) return file;
        try {
            Bitmap tile = MIX.equals(kind) ? drawMix(context, title, uri.getQueryParameter("c")) : drawGlyph(context, kind, title);
            if (!dir.exists() && !dir.mkdirs()) return null;
            File tmp = new File(dir, file.getName() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                tile.compress(Bitmap.CompressFormat.JPEG, 92, out);
            }
            if (!tmp.renameTo(file)) return null;
            ArtworkProvider.trimCache(dir);
            return file;
        } catch (Exception e) {
            return null;
        }
    }

    // ---------- Drawing ----------

    private static Bitmap drawMix(Context context, String title, String covers) {
        Bitmap tile = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(tile);
        canvas.drawColor(0xFF000000);
        List<Bitmap> art = new ArrayList<>();
        if (covers != null && !covers.isEmpty()) {
            for (String cover : covers.split(",")) {
                int colon = cover.indexOf(':');
                if (colon <= 0) continue;
                Bitmap b = ArtworkProvider.cover(context, cover.substring(0, colon), cover.substring(colon + 1));
                if (b != null) art.add(b);
                if (art.size() == MAX_COVERS) break;
            }
        }
        // Grey, contrasty, then multiplied by red: red on black.
        ColorMatrix duotone = new ColorMatrix();
        duotone.setSaturation(0);
        float contrast = 1.35f;
        float offset = (1 - contrast) * 128 + 0.05f * 255;
        ColorMatrix punch = new ColorMatrix(new float[] {
            contrast, 0, 0, 0, offset,
            0, contrast, 0, 0, offset,
            0, 0, contrast, 0, offset,
            0, 0, 0, 1, 0
        });
        duotone.postConcat(punch);
        ColorMatrix red = new ColorMatrix();
        red.setScale(0xD7 / 255f, 0x19 / 255f, 0x21 / 255f, 1);
        duotone.postConcat(red);
        Paint photo = new Paint(Paint.FILTER_BITMAP_FLAG);
        photo.setColorFilter(new ColorMatrixColorFilter(duotone));
        if (art.size() >= 4) {
            int half = SIZE / 2;
            for (int i = 0; i < 4; i++) drawCropped(canvas, art.get(i), new Rect((i % 2) * half, (i / 2) * half, (i % 2 + 1) * half, (i / 2 + 1) * half), photo);
        } else if (!art.isEmpty()) {
            drawCropped(canvas, art.get(0), new Rect(0, 0, SIZE, SIZE), photo);
        }
        // Fading to black at the bottom, behind the name.
        Paint fade = new Paint();
        fade.setShader(new LinearGradient(0, SIZE * 0.35f, 0, SIZE, new int[] {0x00000000, 0xB3000000, 0xFF000000},
            new float[] {0f, 0.54f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, SIZE, SIZE, fade);
        drawGrid(canvas);
        drawName(canvas, title);
        return tile;
    }

    private static Bitmap drawGlyph(Context context, String kind, String title) {
        Bitmap tile = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(tile);
        canvas.drawColor(0xFF000000);
        drawGrid(canvas);
        int icon = LIKED.equals(kind) ? R.drawable.ic_car_heart : DOWNLOADS.equals(kind) ? R.drawable.ic_car_download : R.drawable.ic_car_shuffle;
        Drawable glyph = context.getDrawable(icon);
        if (glyph != null) {
            glyph = glyph.mutate();
            glyph.setTint(RED);
            glyph.setBounds(136, 64, 376, 304);
            glyph.draw(canvas);
        }
        drawName(canvas, title);
        return tile;
    }

    private static void drawCropped(Canvas canvas, Bitmap b, Rect into, Paint paint) {
        // Zoomed in a little, like the app's covers (scale 1.12).
        int side = Math.min(b.getWidth(), b.getHeight());
        int inset = Math.round(side * 0.054f);
        int left = (b.getWidth() - side) / 2 + inset;
        int top = (b.getHeight() - side) / 2 + inset;
        canvas.drawBitmap(b, new Rect(left, top, left + side - 2 * inset, top + side - 2 * inset), into, paint);
    }

    // The faint dot grid over everything (--nd-grid).
    private static void drawGrid(Canvas canvas) {
        Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        dot.setColor(0x2EFFFFFF);
        for (int y = 6; y < SIZE; y += 12) {
            for (int x = 6; x < SIZE; x += 12) canvas.drawCircle(x, y, 1.6f, dot);
        }
    }

    // The red bar and the name in dot matrix, bottom left: the name is set
    // in a bold face at one pixel per dot, then each lit pixel becomes a dot.
    private static void drawName(Canvas canvas, String title) {
        int left = 51;
        int bottom = SIZE - 46;
        int cell = 8;
        int maxCols = (SIZE - left - 36) / cell;
        Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        text.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        List<String> lines = null;
        int fontCells = 11;
        for (; fontCells >= 6; fontCells--) {
            text.setTextSize(fontCells);
            lines = wrap(title.trim(), text, maxCols);
            if (lines != null) break;
        }
        if (lines == null) {
            fontCells = 6;
            text.setTextSize(fontCells);
            lines = new ArrayList<>();
            lines.add(ellipsize(title.trim(), text, maxCols));
        }
        int lineCells = Math.round(fontCells * 1.12f);
        int y = bottom - lines.size() * lineCells * cell;
        Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
        bar.setColor(RED);
        canvas.drawRoundRect(new RectF(left, y - 24, left + 40, y - 12), 2, 2, bar);
        Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        dot.setColor(0xFFFFFFFF);
        for (String line : lines) {
            Bitmap glyphs = Bitmap.createBitmap(maxCols, lineCells + 2, Bitmap.Config.ALPHA_8);
            new Canvas(glyphs).drawText(line, 0, fontCells * 0.92f, text);
            for (int gy = 0; gy < glyphs.getHeight(); gy++) {
                for (int gx = 0; gx < glyphs.getWidth(); gx++) {
                    if ((glyphs.getPixel(gx, gy) >>> 24) > 110) {
                        canvas.drawCircle(left + gx * cell + cell / 2f, y + gy * cell + cell / 2f, cell * 0.42f, dot);
                    }
                }
            }
            y += lineCells * cell;
        }
    }

    // The words in at most two lines of `cols` pixels, or null if they don't fit.
    private static List<String> wrap(String title, Paint text, int cols) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : title.split("\\s+")) {
            String next = line.length() == 0 ? word : line + " " + word;
            if (text.measureText(next) <= cols) {
                line.setLength(0);
                line.append(next);
                continue;
            }
            if (line.length() == 0 || text.measureText(word) > cols) return null;
            lines.add(line.toString());
            line.setLength(0);
            line.append(word);
        }
        if (line.length() > 0) lines.add(line.toString());
        return lines.size() <= 2 ? lines : null;
    }

    private static String ellipsize(String title, Paint text, int cols) {
        String out = title;
        while (out.length() > 1 && text.measureText(out + "…") > cols) out = out.substring(0, out.length() - 1);
        return out.equals(title) ? out : out.trim() + "…";
    }

    private static String hash(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-1").digest(text.getBytes(StandardCharsets.UTF_8));
            return String.format("%040x", new BigInteger(1, digest));
        } catch (Exception e) {
            return Integer.toHexString(text.hashCode());
        }
    }
}
