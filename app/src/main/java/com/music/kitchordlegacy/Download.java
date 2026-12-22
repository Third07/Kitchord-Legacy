package com.music.kitchordlegacy;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Fetches one song into the cache. The file can be read while it grows.
 * Resumes after a dropped connection and only keeps files of the full length.
 * Plain Java on purpose, so it can be tested off the phone.
 */
final class Download extends Thread {
    interface Resolver { String resolve(String id, int attempt) throws Exception; }
    interface Listener { void onFinished(Download d); }

    static final String AGENT = "Mozilla/5.0 (Linux; Android 4.4) AppleWebKit/537.36 Chrome/80.0 Mobile Safari/537.36";
    int attempts = 8; // one per route
    int usedAttempt; // the one that succeeded

    final String id;
    final File target, part;
    private final Resolver resolver;
    private final Listener listener;
    // Guarded by "this".
    long total = -1, written;
    boolean complete;
    String error;
    volatile boolean cancelled;
    volatile boolean keep; // set when the user asked to save this song

    Download(String id, File dir, Resolver resolver, Listener listener) {
        this.id = id;
        this.target = new File(dir, "audio_" + id + ".m4a");
        this.part = new File(dir, "audio_" + id + "." + System.nanoTime() + ".part"); // unique per download
        this.resolver = resolver;
        this.listener = listener;
    }

    synchronized boolean failed() { return error != null; }
    synchronized boolean done() { return complete; }
    synchronized int percent() { return total > 0 ? (int) (written * 100 / total) : 0; }

    @Override public void run() {
        String last = "Download failed";
        StringBuilder report = new StringBuilder();
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(part);
            for (int attempt = 0; attempt < attempts && !cancelled; attempt++) {
                String address = null;
                try {
                    address = resolver.resolve(id, attempt);
                    fetch(address, out, false);
                    synchronized (this) {
                        if (cancelled) break;
                        if (total >= 0 && written < total) throw new IOException("Connection closed early");
                        if (written < 1024) throw new IOException("Audio response too small");
                        target.delete();
                        if (!part.renameTo(target)) throw new IOException("Could not save audio cache");
                        total = written;
                        complete = true;
                        usedAttempt = attempt;
                        notifyAll();
                    }
                    break;
                } catch (Exception e) {
                    last = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                    if (address != null) last = host(address) + ": " + last;
                    report.append(last).append('\n');
                }
            }
        } catch (IOException e) {
            last = "Storage error: " + e.getMessage();
        } finally {
            if (out != null) try { out.close(); } catch (IOException ignored) { }
            synchronized (this) {
                if (!complete) {
                    error = cancelled ? "Cancelled" : report.length() > 0 ? report.toString().trim() : last;
                    part.delete();
                }
                notifyAll();
            }
            if (listener != null) listener.onFinished(this);
        }
    }

    private static String host(String address) {
        try { return new URL(address).getHost(); } catch (Exception e) { return "server"; }
    }

    private void fetch(String address, FileOutputStream out, boolean ranged) throws Exception {
        long have;
        synchronized (this) { have = written; }
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        try {
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setRequestProperty("User-Agent", AGENT);
            c.setRequestProperty("Accept", "*/*");
            c.setRequestProperty("Accept-Encoding", "identity");
            if (have > 0 || ranged) c.setRequestProperty("Range", "bytes=" + have + "-");
            int code = c.getResponseCode();
            if (code == 403 && have == 0 && !ranged) { // some servers only answer range requests
                fetch(address, out, true);
                return;
            }
            if (code != 200 && code != 206) throw new IOException("HTTP " + code);
            String type = c.getContentType();
            if (type != null && (type.startsWith("text/") || type.contains("json")))
                throw new IOException("Server sent a web page instead of audio");
            long length = number(c.getHeaderField("Content-Length"));
            long full = -1, skip = 0;
            if (code == 206) {
                String range = c.getHeaderField("Content-Range"); // bytes a-b/total
                if (range == null || !range.startsWith("bytes " + have + "-"))
                    throw new IOException("Server resumed at the wrong place");
                full = number(range.substring(range.indexOf('/') + 1));
            } else {
                full = length;
                skip = have; // server ignored Range: discard what we already have
            }
            synchronized (this) {
                if (total >= 0 && full >= 0 && full != total) throw new IOException("Audio changed between servers");
                if (total < 0) total = full;
                notifyAll();
            }
            InputStream in = c.getInputStream();
            byte[] buf = new byte[16384];
            int n;
            while (!cancelled && (n = in.read(buf)) != -1) {
                int from = 0;
                if (skip > 0) {
                    from = (int) Math.min(skip, n);
                    skip -= from;
                }
                if (n == from) continue;
                out.write(buf, from, n - from);
                synchronized (this) {
                    written += n - from;
                    notifyAll();
                }
            }
        } finally {
            c.disconnect();
        }
    }

    private static long number(String s) {
        try { return s == null ? -1 : Long.parseLong(s.trim()); } catch (NumberFormatException e) { return -1; }
    }
}
