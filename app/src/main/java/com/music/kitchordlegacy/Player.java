package com.music.kitchordlegacy;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.media.MediaScannerConnection;
import android.media.RemoteControlClient;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;

/**
 * The queue and the MediaPlayer. Lives as long as the app process, not the screen.
 * Every method must be called on the UI thread.
 */
@SuppressWarnings("deprecation") // RemoteControlClient is the KitKat lock screen API
final class Player implements AudioManager.OnAudioFocusChangeListener {
    interface Listener { void onPlayerChanged(); }

    static final int REPEAT_OFF = 0, REPEAT_ALL = 1, REPEAT_ONE = 2;
    private static final long CACHE_LIMIT = 300L * 1024 * 1024;

    private static Player instance;

    static Player get(Context c) {
        if (instance == null) instance = new Player(c.getApplicationContext());
        return instance;
    }

    private final Context app;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final AudioManager audio;
    private final WifiManager.WifiLock wifi;
    private final PowerManager.WakeLock awake;
    private final HashMap<String, Download> downloads = new HashMap<String, Download>();
    private StreamProxy proxy;
    private RemoteControlClient remote;
    private MediaPlayer mp;
    private Download streaming; // non-null while playing through the proxy
    private int generation, failures, resumeAt;
    private int radio; // changes when a new queue starts, so late suggestions are dropped
    private boolean finding, advanceWhenFound;
    private final ConnectivityManager connectivity;
    private boolean prepared, wantPlay, resumeOnFocus;
    boolean stopped = true; // true: no notification

    final Store store;
    final PlayQueue queue = new PlayQueue();
    int repeat = REPEAT_OFF;
    boolean loading;
    String message = "";
    Listener listener;

    private Player(Context c) {
        app = c;
        store = new Store(c.getSharedPreferences("kitchord", Context.MODE_PRIVATE));
        resumeAt = store.restoreSession(queue); // shown paused until the user presses play
        connectivity = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        applySettings();
        audio = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        WifiManager w = (WifiManager) c.getSystemService(Context.WIFI_SERVICE);
        wifi = w.createWifiLock(WifiManager.WIFI_MODE_FULL, "kitchord");
        wifi.setReferenceCounted(false);
        awake = ((PowerManager) c.getSystemService(Context.POWER_SERVICE))
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "kitchord");
        awake.setReferenceCounted(false);
        File[] stale = c.getCacheDir().listFiles();
        if (stale != null) for (File f : stale) if (f.getName().endsWith(".part")) f.delete();
    }

    void applySettings() {
        Api.setServers(store.servers());
        Art.dataSaver = store.dataSaver();
    }

    // ---- state ----

    Track current() { return queue.current(); }
    boolean isPlaying() { return wantPlay; }
    int position() { return prepared ? mp.getCurrentPosition() : resumeAt; }

    int duration() {
        int d = prepared ? mp.getDuration() : 0;
        Track t = current();
        // A half-downloaded stream can report a wrong length, so prefer YouTube's.
        if (t != null && t.seconds > 0 && (streaming != null || d <= 0)) return t.seconds * 1000;
        return Math.max(d, 0);
    }

    int downloadedPercent() { return streaming == null ? 100 : streaming.percent(); }
    boolean isCached(Track t) { return !t.local && new File(app.getCacheDir(), "audio_" + t.id + ".m4a").exists(); }

    private void changed() {
        updateLocks();
        if (listener != null) listener.onPlayerChanged();
        updateRemote();
        PlayerService.update(app);
        Widget.refresh(app, this);
    }

    /** Keeps CPU and Wi-Fi on while loading or downloading, also with the screen off. */
    private void updateLocks() {
        boolean busy = loading || advanceWhenFound || saving != null;
        for (Download d : downloads.values()) if (!d.cancelled && !d.done() && !d.failed()) busy = true;
        if (busy) {
            awake.acquire(10 * 60 * 1000);
            wifi.acquire();
        } else {
            if (awake.isHeld()) awake.release();
            if (wifi.isHeld()) wifi.release();
        }
    }

    // ---- queue ----

    void play(ArrayList<Track> list, int start) {
        radio++;
        finding = advanceWhenFound = false;
        queue.set(list, start);
        failures = 0;
        open(0, true);
    }

    void playAt(int i) {
        if (i < 0 || i >= queue.items.size()) return;
        queue.index = i;
        failures = 0;
        open(0, true);
    }

    void playNext(Track t) {
        if (current() == null) { play(new ArrayList<Track>(Collections.singletonList(t)), 0); return; }
        queue.playNext(t);
        toast("Plays next");
        queueChanged();
    }

    void addToQueue(Track t) {
        if (current() == null) { play(new ArrayList<Track>(Collections.singletonList(t)), 0); return; }
        queue.add(t);
        toast("Added to queue");
        queueChanged();
    }

    void removeFromQueue(int i) {
        if (!queue.remove(i)) return;
        findSimilar();
        queueChanged();
    }

    void moveInQueue(int from, int to) {
        queue.move(from, to);
        queueChanged();
    }

    void setShuffle(boolean on) {
        queue.setShuffle(on);
        queueChanged();
    }

    private void queueChanged() {
        saveSession();
        changed();
    }

    void saveSession() { if (current() != null) store.saveSession(queue, position()); }

    boolean findingSimilar() { return finding; }

    void next() {
        if (current() == null) return;
        if (queue.hasNext()) playAt(queue.index + 1);
        else if (repeat == REPEAT_ALL) playAt(0);
        else {
            advanceWhenFound = true;
            findSimilar();
            if (finding) message = "Finding similar songs…";
            else advanceWhenFound = false;
            changed();
        }
    }

    void setAutoplay(boolean on) {
        store.setAutoplay(on);
        if (on) findSimilar();
        else {
            radio++;
            finding = advanceWhenFound = false;
            queue.dropSuggested();
            message = "";
        }
        queueChanged();
    }

    /** Adds similar songs when the queue is nearly over. */
    private void findSimilar() {
        final Track seed = current();
        if (finding || seed == null || seed.local || repeat != REPEAT_OFF || !store.autoplay()
                || queue.items.size() - queue.index > 3) return;
        finding = true;
        final int number = radio;
        final ArrayList<String> heard = new ArrayList<String>();
        for (Track t : queue.items) heard.add(Similar.song(t.title, t.artist));
        new Thread() {
            @Override public void run() {
                final ArrayList<Track> found = Api.similar(seed, heard);
                ui.post(new Runnable() { public void run() { addSimilar(number, found); } });
            }
        }.start();
    }

    private void addSimilar(int number, ArrayList<Track> found) {
        if (number != radio) return;
        finding = false;
        queue.suggest(found);
        saveSession();
        if (advanceWhenFound) {
            advanceWhenFound = false;
            message = "";
            if (queue.hasNext()) { playAt(queue.index + 1); return; }
            if (mp == null) { wantPlay = false; stopped = true; }
            toast("No similar songs found");
        } else prefetch();
        changed();
    }

    void previous() {
        if (current() == null) return;
        if (position() > 4000 || queue.index == 0) seek(0); else playAt(queue.index - 1);
    }

    // ---- sleep timer ----

    private long sleepAt; // 0 = off
    private boolean sleepAfterSong;

    /** Minutes, 0 for off, -1 for the end of the current song. */
    void setSleep(int minutes) {
        sleepAfterSong = minutes < 0;
        sleepAt = minutes > 0 ? SystemClock.elapsedRealtime() + minutes * 60000L : 0;
        ui.removeCallbacks(sleeper);
        if (sleepAt != 0) ui.postDelayed(sleeper, 1000);
        changed();
    }

    String sleepText() {
        if (sleepAfterSong) return "Sleep: after this song";
        if (sleepAt == 0) return "";
        return "Sleep in " + Math.max(1, (sleepAt - SystemClock.elapsedRealtime() + 59999) / 60000) + " min";
    }

    private final Runnable sleeper = new Runnable() {
        public void run() {
            if (sleepAt == 0) return;
            if (SystemClock.elapsedRealtime() >= sleepAt) {
                sleepAt = 0;
                pause();
            } else ui.postDelayed(this, 5000);
        }
    };

    // ---- next song in advance ----

    /** Downloads the next song early, on Wi-Fi only, so it starts at once. */
    private void prefetch() {
        Track t = queue.next();
        if (t == null || t.local || !prepared || isCached(t) || connectivity.isActiveNetworkMetered()
                || (streaming != null && !streaming.done())) return;
        download(t.id);
        updateLocks();
    }

    // ---- playback ----

    void toggle() { if (wantPlay) pause(); else resume(); }

    void pause() {
        resumeOnFocus = false;
        wantPlay = false;
        if (advanceWhenFound) { advanceWhenFound = false; message = ""; }
        if (prepared) mp.pause();
        saveSession();
        changed();
    }

    void resume() {
        if (current() == null) return;
        if (mp == null && !loading) { open(resumeAt, true); return; }
        if (!focus()) return;
        wantPlay = true;
        if (prepared) mp.start();
        PlayerService.start(app);
        changed();
    }

    void stop() {
        saveSession();
        generation++;
        resumeAt = position();
        release();
        stopped = true;
        advanceWhenFound = false;
        cancelDownloads(null, null);
        wantPlay = false;
        loading = false;
        message = "";
        audio.abandonAudioFocus(this);
        if (remote != null) {
            audio.unregisterRemoteControlClient(remote);
            audio.unregisterMediaButtonEventReceiver(new ComponentName(app, MediaButtons.class));
            remote = null;
        }
        changed();
    }

    void seek(int ms) {
        if (prepared) mp.seekTo(ms);
        else resumeAt = ms;
        changed();
    }

    private boolean focus() {
        return audio.requestAudioFocus(this, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
                == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    private void open(int at, boolean autoplay) {
        final Track t = current();
        if (t == null) return;
        if (autoplay && !focus()) { // e.g. during a phone call
            generation++;
            release();
            loading = false;
            wantPlay = false;
            resumeAt = at;
            stopped = true;
            message = "";
            changed();
            return;
        }
        final int gen = ++generation;
        release();
        cancelDownloads(t.local ? null : t.id, queue.next());
        resumeAt = at;
        stopped = false;
        wantPlay = autoplay;
        loading = true;
        message = "Loading…";
        store.played(t);
        saveSession();
        PlayerService.start(app);
        advanceWhenFound = false;

        if (t.local) {
            start(gen, ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, Long.parseLong(t.id)), null);
        } else if (isCached(t)) {
            File f = new File(app.getCacheDir(), "audio_" + t.id + ".m4a");
            f.setLastModified(System.currentTimeMillis());
            start(gen, null, f.getAbsolutePath());
        } else {
            Download d = download(t.id);
            try {
                if (proxy == null) proxy = new StreamProxy();
                streaming = d;
                start(gen, null, proxy.url(d));
                watch(gen, d);
            } catch (Exception e) {
                waitForFile(gen, d);
            }
        }
        findSimilar();
        changed();
    }

    private void start(final int gen, Uri uri, final String path) {
        try {
            final MediaPlayer p = new MediaPlayer();
            mp = p;
            p.setAudioStreamType(AudioManager.STREAM_MUSIC);
            p.setWakeMode(app, PowerManager.PARTIAL_WAKE_LOCK);
            if (uri != null) p.setDataSource(app, uri); else p.setDataSource(path);
            p.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                public void onPrepared(MediaPlayer m) {
                    if (gen != generation) return;
                    prepared = true;
                    loading = false;
                    message = "";
                    failures = 0;
                    if (resumeAt > 0) m.seekTo(resumeAt);
                    if (wantPlay) m.start();
                    prefetch();
                    changed();
                }
            });
            p.setOnInfoListener(new MediaPlayer.OnInfoListener() {
                public boolean onInfo(MediaPlayer m, int what, int extra) {
                    if (gen != generation) return true;
                    if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) message = "Buffering…";
                    else if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END) message = "";
                    else return false;
                    changed();
                    return true;
                }
            });
            p.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                public void onCompletion(MediaPlayer m) {
                    if (gen != generation) return;
                    // Ending far too early means streaming failed: replay from the finished file.
                    if (streaming != null && duration() - m.getCurrentPosition() > 8000) {
                        fallback(gen, m.getCurrentPosition());
                        return;
                    }
                    if (sleepAfterSong) { // stop here, ready at the next song
                        sleepAfterSong = false;
                        release();
                        resumeAt = 0;
                        wantPlay = false;
                        stopped = true;
                        if (queue.hasNext()) queue.index++;
                        saveSession();
                        changed();
                        return;
                    }
                    if (repeat == REPEAT_ONE) { open(0, true); return; }
                    if (queue.hasNext() || repeat == REPEAT_ALL) { next(); return; }
                    release();
                    resumeAt = 0;
                    findSimilar();
                    if (finding) next(); // waits, then continues
                    else { wantPlay = false; stopped = true; changed(); }
                }
            });
            p.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                public boolean onError(MediaPlayer m, int what, int extra) {
                    if (gen != generation) return true;
                    if (streaming != null) fallback(gen, prepared ? m.getCurrentPosition() : resumeAt);
                    else {
                        Track t = current();
                        if (t != null && !t.local) new File(app.getCacheDir(), "audio_" + t.id + ".m4a").delete();
                        fail("Cannot play this file (" + what + "/" + extra + ")");
                    }
                    return true;
                }
            });
            p.prepareAsync();
        } catch (Exception e) {
            if (streaming != null) fallback(gen, resumeAt);
            else fail("Cannot play: " + e.getMessage());
        }
    }

    /** Follows a streaming download so errors and progress reach the screen. */
    private void watch(final int gen, final Download d) {
        ui.postDelayed(new Runnable() {
            public void run() {
                if (gen != generation || streaming != d) return;
                if (d.failed()) { refused(d); return; }
                if (d.done()) { changed(); return; }
                if (loading) { message = "Loading… " + d.percent() + "%"; changed(); }
                ui.postDelayed(this, 700);
            }
        }, 700);
    }

    /** Old behaviour, used only if streaming fails: wait for the whole file, then play it. */
    private void fallback(int gen, int at) {
        Download d = streaming;
        release();
        resumeAt = at;
        loading = true;
        waitForFile(gen, d);
        changed();
    }

    private void waitForFile(final int gen, final Download d) {
        if (gen != generation) return;
        if (d.failed()) { refused(d); return; }
        if (d.done()) { start(gen, null, d.target.getAbsolutePath()); return; }
        message = "Downloading… " + d.percent() + "%";
        changed();
        ui.postDelayed(new Runnable() { public void run() { waitForFile(gen, d); } }, 700);
    }

    private static String reason(Download d) { synchronized (d) { return d.error; } }

    String errorReport; // shown once by the screen

    private void refused(Download d) {
        errorReport = reason(d);
        fail("No server would send this song");
    }

    private void fail(String why) {
        release();
        loading = false;
        message = why;
        toast(why);
        // Skip a broken song, but don't race through the queue when the network is down.
        if (++failures < 3 && queue.hasNext()) {
            queue.index++;
            open(0, wantPlay); // a failure while paused must not start music
        } else {
            wantPlay = false;
            changed();
        }
    }

    private void release() {
        prepared = false;
        streaming = null;
        if (mp != null) {
            mp.release();
            mp = null;
        }
    }

    public void onAudioFocusChange(int change) {
        if (change == AudioManager.AUDIOFOCUS_GAIN) {
            if (prepared) mp.setVolume(1f, 1f);
            if (resumeOnFocus) resume();
            resumeOnFocus = false;
        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            if (prepared) mp.setVolume(0.25f, 0.25f);
        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            boolean was = wantPlay || resumeOnFocus;
            pause();
            resumeOnFocus = was;
        } else if (change == AudioManager.AUDIOFOCUS_LOSS) {
            pause();
        }
    }

    // ---- lock screen and Bluetooth ----

    private void updateRemote() {
        Track t = current();
        if (t == null || (remote == null && !wantPlay)) return;
        if (remote == null) {
            ComponentName receiver = new ComponentName(app, MediaButtons.class);
            audio.registerMediaButtonEventReceiver(receiver);
            Intent i = new Intent(Intent.ACTION_MEDIA_BUTTON).setComponent(receiver);
            remote = new RemoteControlClient(PendingIntent.getBroadcast(app, 0, i, 0));
            remote.setTransportControlFlags(RemoteControlClient.FLAG_KEY_MEDIA_PLAY_PAUSE
                    | RemoteControlClient.FLAG_KEY_MEDIA_NEXT | RemoteControlClient.FLAG_KEY_MEDIA_PREVIOUS);
            audio.registerRemoteControlClient(remote);
        }
        remote.setPlaybackState(wantPlay ? RemoteControlClient.PLAYSTATE_PLAYING : RemoteControlClient.PLAYSTATE_PAUSED);
        remote.editMetadata(true)
                .putString(MediaMetadataRetriever.METADATA_KEY_TITLE, t.title)
                .putString(MediaMetadataRetriever.METADATA_KEY_ARTIST, t.artist)
                .apply();
    }

    // ---- cache and saving ----

    private Download download(String id) {
        Download d = downloads.get(id);
        if (d != null && !d.failed() && !d.cancelled && (!d.done() || d.target.exists())) return d;
        final int first = Api.goodRoute;
        d = new Download(id, app.getCacheDir(), new Download.Resolver() {
            public String resolve(String video, int attempt) throws Exception { return Api.stream(video, first + attempt); }
        }, new Download.Listener() {
            public void onFinished(final Download done) {
                ui.post(new Runnable() { public void run() {
                    if (downloads.get(done.id) == done) downloads.remove(done.id);
                    trimCache();
                    if (done.done()) {
                        Api.goodRoute = (first + done.usedAttempt) % Api.routes();
                        prefetch(); // never after a failure, to avoid a retry loop
                    }
                    changed();
                } });
            }
        });
        d.attempts = Math.max(4, Math.min(12, Api.routes()));
        downloads.put(id, d);
        d.start();
        return d;
    }

    private void cancelDownloads(String except, Track next) {
        for (Download d : downloads.values())
            if (!d.keep && !d.id.equals(except) && (next == null || !d.id.equals(next.id))) d.cancelled = true;
    }

    private void trimCache() {
        File[] files = app.getCacheDir().listFiles();
        if (files == null) return;
        Arrays.sort(files, new Comparator<File>() {
            public int compare(File a, File b) { return Long.valueOf(b.lastModified()).compareTo(a.lastModified()); }
        });
        Track t = current();
        long used = 0;
        for (File f : files) {
            if (!f.getName().startsWith("audio_") || !f.getName().endsWith(".m4a")) continue;
            used += f.length();
            if (used > CACHE_LIMIT && (t == null || !f.getName().equals("audio_" + t.id + ".m4a"))) f.delete();
        }
    }

    // Songs are saved one at a time, so a big playlist doesn't flood a slow connection.
    private final ArrayList<Track> saveQueue = new ArrayList<Track>();
    private Track saving;
    private int saveDone, saveTotal, saveFailed;
    private String saveError = "";

    static File folder() {
        return new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "Kitchord Legacy");
    }

    private static File fileFor(Track t) {
        String safe = t.title.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        if (safe.length() > 60) safe = safe.substring(0, 60);
        return new File(folder(), safe + "_" + t.id + ".m4a");
    }

    void save(Track t) { save(Collections.singletonList(t)); }

    /** Adds the YouTube songs that aren't on the phone yet to the download list. */
    void save(java.util.List<Track> tracks) {
        int added = 0;
        for (Track t : tracks) {
            if (t.local || fileFor(t).exists() || (saving != null && saving.id.equals(t.id))) continue;
            boolean waiting = false;
            for (Track w : saveQueue) if (w.id.equals(t.id)) waiting = true;
            if (waiting) continue;
            saveQueue.add(t);
            added++;
        }
        if (added == 0) {
            toast(saving == null ? "Already on your phone" : "Already downloading");
            return;
        }
        saveTotal += added;
        toast(added == 1 ? "Downloading 1 song…" : "Downloading " + added + " songs…");
        if (saving == null) saveNext();
    }

    /** Null when nothing is downloading. */
    String saveText() {
        return saving == null ? null : "Downloading " + (saveDone + 1) + " of " + saveTotal + "  ·  " + saving.title;
    }

    void stopSaving() {
        if (saving == null) return;
        saveQueue.clear();
        saveTotal = saveDone + 1;
        Download d = downloads.get(saving.id);
        if (d != null) {
            d.keep = false;
            Track playing = current();
            if (playing == null || !playing.id.equals(d.id)) d.cancelled = true;
        }
        toast("Downloads stopped");
    }

    private void saveNext() {
        if (saveQueue.isEmpty()) {
            saving = null;
            if (saveDone == 0) { } // stopped before anything finished
            else if (saveFailed > 0) toast(saveDone - saveFailed + " saved, " + saveFailed + " failed: " + saveError);
            else toast(saveDone == 1 ? "Saved to Music/Kitchord Legacy" : saveDone + " songs saved");
            saveDone = saveTotal = saveFailed = 0;
            changed();
            return;
        }
        final Track t = saving = saveQueue.remove(0);
        final File cached = new File(app.getCacheDir(), "audio_" + t.id + ".m4a");
        final Download d = cached.exists() ? null : download(t.id);
        if (d != null) d.keep = true;
        final Art art = new Art(app);
        PlayerService.start(app); // keeps the app alive while downloading
        changed();
        new Thread() {
            @Override public void run() {
                String problem = null;
                try {
                    if (d != null) {
                        d.join();
                        if (!d.done()) throw new Exception(reason(d));
                    }
                    final File out = fileFor(t);
                    if (!folder().isDirectory() && !folder().mkdirs()) throw new Exception("Cannot create Music/Kitchord Legacy");
                    File temp = new File(folder(), out.getName() + ".part");
                    byte[] cover = art.keepCover(t.id);
                    try {
                        Mp4Tags.write(cached, temp, t.title, t.artist, cover);
                    } catch (Exception e) {
                        copy(cached, temp); // tags are a bonus: never lose the song over them
                    }
                    if (!temp.renameTo(out)) throw new Exception("Cannot write the file");
                    ui.post(new Runnable() { public void run() { store.downloaded(t); } });
                    MediaScannerConnection.scanFile(app, new String[]{out.getAbsolutePath()}, new String[]{"audio/mp4"},
                            new MediaScannerConnection.OnScanCompletedListener() {
                                public void onScanCompleted(String path, Uri uri) {
                                    ui.post(new Runnable() { public void run() { libraryChanged = true; changed(); } });
                                }
                            });
                } catch (Exception e) {
                    problem = e.getMessage();
                }
                final String failed = problem;
                ui.post(new Runnable() { public void run() {
                    if (!"Cancelled".equals(failed)) saveDone++;
                    if (failed != null && !"Cancelled".equals(failed)) {
                        saveFailed++;
                        saveError = failed.split("\n")[0];
                    }
                    saveNext();
                } });
            }
        }.start();
    }

    // ---- backup ----

    private static File backupFile() { return new File(folder(), "kitchord-backup.json"); }

    String backup() {
        try {
            if (!folder().isDirectory() && !folder().mkdirs()) throw new Exception("Cannot create the folder");
            OutputStream out = new FileOutputStream(backupFile());
            try { out.write(store.backup().getBytes("UTF-8")); } finally { out.close(); }
            return "Backed up to Music/Kitchord Legacy/kitchord-backup.json";
        } catch (Exception e) {
            return "Backup failed: " + e.getMessage();
        }
    }

    String restore() {
        try {
            File f = backupFile();
            if (!f.exists()) return "No backup found in Music/Kitchord Legacy";
            if (f.length() > 4 * 1024 * 1024) return "That file is too big to be a backup";
            byte[] data = new byte[(int) f.length()];
            java.io.DataInputStream in = new java.io.DataInputStream(new FileInputStream(f));
            try { in.readFully(data); } finally { in.close(); }
            store.restore(new String(data, "UTF-8"));
            applySettings();
            return "Restored " + store.playlists.size() + " playlists and " + store.favorites.size() + " favorites";
        } catch (Exception e) {
            return "Restore failed: " + e.getMessage();
        }
    }

    boolean libraryChanged; // a download finished: the screen should re-read the phone's music

    private static void copy(File from, File to) throws java.io.IOException {
        InputStream in = new FileInputStream(from);
        try {
            OutputStream o = new FileOutputStream(to);
            try {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) != -1) o.write(buf, 0, n);
            } finally { o.close(); }
        } finally { in.close(); }
    }

    private void toast(String s) { Toast.makeText(app, s, Toast.LENGTH_SHORT).show(); }
}
