package com.music.kitchordlegacy;

import android.content.ContentUris;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;
import java.util.Comparator;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Small, memory-capped cover art loader. */
final class Art {
    static volatile boolean dataSaver; // no picture downloads on mobile data
    private final Context app;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final File dir;
    private final LruCache<String, Bitmap> memory = new LruCache<String, Bitmap>(8 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap b) { return b.getByteCount(); }
    };
    private final ThreadPoolExecutor pool = new ThreadPoolExecutor(2, 2, 20, TimeUnit.SECONDS,
            new LinkedBlockingDeque<Runnable>());

    Art(Context c) {
        app = c.getApplicationContext();
        dir = new File(app.getCacheDir(), "art");
        dir.mkdirs();
        pool.allowCoreThreadTimeOut(true);
        pool.execute(new Runnable() { public void run() { trim(); } });
    }

    /** Shows the cover in the view, or the placeholder that is already set behind it. */
    void show(final ImageView view, final Track t, final int px) {
        if (t == null) { view.setTag(null); view.setImageDrawable(null); return; }
        final String key = t.key() + t.video + "@" + px;
        if (key.equals(view.getTag()) && view.getDrawable() != null) return;
        view.setTag(key);
        Bitmap hit = memory.get(key);
        view.setImageBitmap(hit);
        if (hit != null) return;
        pool.execute(new Runnable() {
            public void run() {
                if (!key.equals(view.getTag())) return; // row was reused while waiting
                final Bitmap b = load(t, px);
                if (b == null) return;
                memory.put(key, b);
                ui.post(new Runnable() { public void run() { if (key.equals(view.getTag())) view.setImageBitmap(b); } });
            }
        });
    }

    private Bitmap load(Track t, int px) {
        try {
            if (t.local && t.video.length() > 0) {
                File saved = savedCover(app, t.video);
                byte[] data = saved.exists() ? read(new FileInputStream(saved)) : online(t.video, "mqdefault");
                if (data != null) return px > 320 ? fit(data, px) : square(data, px);
            }
            if (t.local) {
                Uri uri = ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), t.albumId);
                return square(read(app.getContentResolver().openInputStream(uri)), px);
            }
            if (px > 320) {
                byte[] big = online(t.id, "maxresdefault");
                if (big != null) return fit(big, px);
            }
            byte[] small = online(t.id, "mqdefault");
            return px > 320 ? fit(small, px) : square(small, px);
        } catch (Exception e) {
            return null;
        }
    }

    /** Where a downloaded song's picture is kept, so it shows without internet. */
    static File savedCover(Context c, String video) {
        File folder = new File(c.getFilesDir(), "covers");
        folder.mkdirs();
        return new File(folder, video + ".jpg");
    }

    /** Fetches a song's picture for saving: keeps a copy and returns a square JPEG to embed. */
    byte[] keepCover(String video) {
        byte[] data = online(video, "maxresdefault");
        if (data == null) data = online(video, "mqdefault");
        if (data == null) return null;
        try {
            FileOutputStream out = new FileOutputStream(savedCover(app, video));
            try { out.write(data); } finally { out.close(); }
        } catch (java.io.IOException ignored) { }
        Bitmap b = square(data, 600);
        if (b == null) return null;
        ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.JPEG, 85, jpeg);
        return jpeg.toByteArray();
    }

    private byte[] online(String id, String name) {
        File file = new File(dir, id + "_" + name + ".jpg");
        try {
            if (file.exists()) return read(new FileInputStream(file));
            if (dataSaver && ((android.net.ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE))
                    .isActiveNetworkMetered()) return null;
            HttpURLConnection c = (HttpURLConnection) new URL("https://i.ytimg.com/vi/" + id + "/" + name + ".jpg").openConnection();
            try {
                c.setConnectTimeout(8000);
                c.setReadTimeout(10000);
                if (c.getResponseCode() != 200) return null;
                byte[] data = read(c.getInputStream());
                // Rename when complete, so the other thread never reads half a file.
                File temp = new File(dir, file.getName() + "." + Thread.currentThread().getId());
                FileOutputStream out = new FileOutputStream(temp);
                try { out.write(data); } finally { out.close(); }
                if (!temp.renameTo(file)) temp.delete();
                return data;
            } finally {
                c.disconnect();
            }
        } catch (Exception e) {
            file.delete();
            return null;
        }
    }

    private static byte[] read(InputStream in) throws java.io.IOException {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    /** The whole picture, about px wide, for the large view. */
    private static Bitmap fit(byte[] data, int px) {
        if (data == null) return null;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o);
        o.inSampleSize = 1;
        while (o.outWidth / (o.inSampleSize * 2) >= px) o.inSampleSize *= 2;
        o.inJustDecodeBounds = false;
        o.inPreferredConfig = Bitmap.Config.RGB_565;
        return BitmapFactory.decodeByteArray(data, 0, data.length, o);
    }

    /** Center-crops to a square no larger than needed, in the cheaper 16-bit format. */
    private static Bitmap square(byte[] data, int px) {
        if (data == null) return null;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o);
        o.inSampleSize = 1;
        while (Math.min(o.outWidth, o.outHeight) / (o.inSampleSize * 2) >= px) o.inSampleSize *= 2;
        o.inJustDecodeBounds = false;
        o.inPreferredConfig = Bitmap.Config.RGB_565;
        Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length, o);
        if (b == null) return null;
        int side = Math.min(b.getWidth(), b.getHeight());
        Bitmap cut = Bitmap.createBitmap(b, (b.getWidth() - side) / 2, (b.getHeight() - side) / 2, side, side);
        return side > px ? Bitmap.createScaledBitmap(cut, px, px, true) : cut;
    }

    private void trim() {
        File[] files = dir.listFiles();
        if (files == null || files.length <= 300) return;
        Arrays.sort(files, new Comparator<File>() {
            public int compare(File a, File b) { return Long.valueOf(a.lastModified()).compareTo(b.lastModified()); }
        });
        for (int i = 0; i < files.length - 300; i++) files[i].delete();
    }
}
