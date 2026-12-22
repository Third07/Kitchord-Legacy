package com.music.kitchordlegacy;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;

/**
 * Tiny server on 127.0.0.1 that lets MediaPlayer play a song while it is still downloading.
 * The download itself goes through Java HTTPS, so system TLS fixes apply to it.
 */
final class StreamProxy {
    private final ServerSocket server;
    private final String token = Long.toHexString(new java.security.SecureRandom().nextLong());
    private volatile Download current;

    StreamProxy() throws IOException {
        server = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
        Thread t = new Thread() {
            @Override public void run() {
                while (!server.isClosed()) {
                    try {
                        final Socket s = server.accept();
                        new Thread() { @Override public void run() { serve(s); } }.start();
                    } catch (IOException ignored) { }
                }
            }
        };
        t.setDaemon(true);
        t.start();
    }

    String url(Download d) {
        current = d;
        return "http://127.0.0.1:" + server.getLocalPort() + "/" + token + "/" + d.id + ".m4a";
    }

    private void serve(Socket socket) {
        try {
            socket.setSoTimeout(30000);
            BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), "US-ASCII"));
            String request = in.readLine(), line;
            long start = 0;
            boolean ranged = false;
            while ((line = in.readLine()) != null && line.length() > 0) {
                if (line.regionMatches(true, 0, "Range:", 0, 6)) {
                    int eq = line.indexOf('='), dash = line.indexOf('-', eq);
                    if (eq > 0 && dash > eq + 1) {
                        start = Long.parseLong(line.substring(eq + 1, dash).trim());
                        ranged = true;
                    }
                }
            }
            Download d = current;
            OutputStream out = socket.getOutputStream();
            if (d == null || request == null || !request.contains("/" + token + "/" + d.id + ".m4a")) {
                head(out, "404 Not Found", "Content-Length: 0\r\n");
                return;
            }
            long total;
            RandomAccessFile file;
            synchronized (d) {
                // With an unknown length we must wait for the whole file.
                while (!d.complete && d.error == null && d.total < 0) d.wait(500);
                if (d.error != null) { head(out, "502 Bad Gateway", "Content-Length: 0\r\n"); return; }
                total = d.total;
                while (!d.complete && d.error == null && !d.part.exists()) d.wait(100);
                file = new RandomAccessFile(d.complete ? d.target : d.part, "r");
            }
            try {
                if (start < 0 || start >= total) {
                    head(out, "416 Range Not Satisfiable", "Content-Range: bytes */" + total + "\r\nContent-Length: 0\r\n");
                    return;
                }
                head(out, ranged ? "206 Partial Content" : "200 OK",
                        "Content-Type: audio/mp4\r\nAccept-Ranges: bytes\r\nContent-Length: " + (total - start) + "\r\n"
                        + (ranged ? "Content-Range: bytes " + start + "-" + (total - 1) + "/" + total + "\r\n" : ""));
                file.seek(start);
                byte[] buf = new byte[16384];
                long pos = start;
                while (pos < total) {
                    long available;
                    synchronized (d) {
                        while (d.written <= pos && !d.complete && d.error == null) d.wait(500);
                        if (d.written <= pos) return; // download failed
                        available = d.written - pos;
                    }
                    int n = file.read(buf, 0, (int) Math.min(buf.length, available));
                    if (n < 0) return;
                    out.write(buf, 0, n);
                    pos += n;
                }
                out.flush();
            } finally {
                file.close();
            }
        } catch (Exception ignored) {
            // MediaPlayer closes connections whenever it seeks; nothing to report.
        } finally {
            try { socket.close(); } catch (IOException ignored) { }
        }
    }

    private static void head(OutputStream out, String status, String headers) throws IOException {
        out.write(("HTTP/1.1 " + status + "\r\n" + headers + "Connection: close\r\n\r\n").getBytes("US-ASCII"));
    }
}
