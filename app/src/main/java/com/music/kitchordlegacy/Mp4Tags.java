package com.music.kitchordlegacy;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;

/**
 * Copies an M4A file, adding title, artist and cover picture, so every music player shows them.
 * Works on normal and fragmented MP4 (YouTube's audio). Plain Java, so it can be tested.
 */
final class Mp4Tags {
    static void write(File source, File target, String title, String artist, byte[] jpeg) throws IOException {
        RandomAccessFile in = new RandomAccessFile(source, "r");
        try {
            long length = in.length(), moovAt = -1, moovSize = 0;
            for (long at = 0; at < length; ) {
                in.seek(at);
                long size = boxSize(in, length - at);
                if (in.readInt() == type("moov")) { moovAt = at; moovSize = size; }
                at += size;
            }
            if (moovAt < 0 || moovSize > 8 * 1024 * 1024) throw new IOException("Not an MP4 file");
            byte[] moov = read(in, moovAt, moovSize);
            if (ByteBuffer.wrap(moov).getInt(0) == 1) throw new IOException("Unsupported MP4 layout");

            // New moov = old children (minus old tags) + our tags.
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            for (int at = 8; at + 8 <= moov.length; ) {
                int size = ByteBuffer.wrap(moov).getInt(at);
                if (size < 8 || size > moov.length - at) throw new IOException("Damaged MP4 file");
                if (ByteBuffer.wrap(moov).getInt(at + 4) != type("udta")) body.write(moov, at, size);
                at += size;
            }
            body.write(tags(title, artist, jpeg));
            byte[] fresh = box("moov", body.toByteArray());
            long delta = fresh.length - moovSize;
            shift(ByteBuffer.wrap(fresh), 8, fresh.length, moovAt, delta);

            OutputStream out = new FileOutputStream(target);
            try {
                byte[] buf = new byte[65536];
                for (long at = 0; at < length; ) {
                    in.seek(at);
                    long size = boxSize(in, length - at);
                    int kind = in.readInt();
                    if (at == moovAt) out.write(fresh);
                    else if (kind == type("moof") && size < 1024 * 1024) {
                        byte[] moof = read(in, at, size);
                        shift(ByteBuffer.wrap(moof), 8, moof.length, moovAt, delta);
                        out.write(moof);
                    } else if (kind != type("mfra")) { // an optional index that would now be wrong
                        in.seek(at);
                        for (long left = size; left > 0; ) {
                            int n = in.read(buf, 0, (int) Math.min(buf.length, left));
                            if (n < 0) throw new IOException("File ended early");
                            out.write(buf, 0, n);
                            left -= n;
                        }
                    }
                    at += size;
                }
            } finally {
                out.close();
            }
        } finally {
            in.close();
        }
    }

    /** Reads a box's size and leaves the file at its type field. */
    private static long boxSize(RandomAccessFile in, long left) throws IOException {
        long size = in.readInt() & 0xffffffffL;
        if (size == 1) {
            int kind = in.readInt();
            size = in.readLong();
            in.seek(in.getFilePointer() - 12);
            if (kind == 0) throw new IOException("Damaged MP4 file");
        } else if (size == 0) size = left;
        if (size < 8 || size > left) throw new IOException("Damaged MP4 file");
        return size;
    }

    private static byte[] read(RandomAccessFile in, long at, long size) throws IOException {
        byte[] data = new byte[(int) size];
        in.seek(at);
        in.readFully(data);
        return data;
    }

    /** Data after moov moves by delta: fix every absolute file position that points there. */
    private static void shift(ByteBuffer b, int from, int to, long moovAt, long delta) {
        for (int at = from; at + 8 <= to; ) {
            int size = b.getInt(at), kind = b.getInt(at + 4);
            if (size < 8 || size > to - at) return;
            if (kind == type("trak") || kind == type("mdia") || kind == type("minf")
                    || kind == type("stbl") || kind == type("traf")) {
                shift(b, at + 8, at + size, moovAt, delta);
            } else if (kind == type("stco")) {
                for (int i = 0, n = b.getInt(at + 12); i < n; i++) {
                    long old = b.getInt(at + 16 + 4 * i) & 0xffffffffL;
                    if (old > moovAt) b.putInt(at + 16 + 4 * i, (int) (old + delta));
                }
            } else if (kind == type("co64")) {
                for (int i = 0, n = b.getInt(at + 12); i < n; i++) {
                    long old = b.getLong(at + 16 + 8 * i);
                    if (old > moovAt) b.putLong(at + 16 + 8 * i, old + delta);
                }
            } else if (kind == type("tfhd") && (b.getInt(at + 8) & 1) != 0) { // has a base offset
                long old = b.getLong(at + 16);
                if (old > moovAt) b.putLong(at + 16, old + delta);
            }
            at += size;
        }
    }

    private static byte[] tags(String title, String artist, byte[] jpeg) throws IOException {
        ByteArrayOutputStream list = new ByteArrayOutputStream();
        list.write(tag("\u00a9nam", 1, title.getBytes("UTF-8")));
        list.write(tag("\u00a9ART", 1, artist.getBytes("UTF-8")));
        list.write(tag("\u00a9alb", 1, title.getBytes("UTF-8"))); // own album = own cover in Android
        if (jpeg != null) list.write(tag("covr", 13, jpeg));
        ByteArrayOutputStream handler = new ByteArrayOutputStream();
        DataOutputStream h = new DataOutputStream(handler);
        h.writeInt(0);
        h.writeInt(0);
        h.writeBytes("mdirappl");
        h.write(new byte[9]);
        ByteArrayOutputStream meta = new ByteArrayOutputStream();
        meta.write(new byte[4]); // version and flags
        meta.write(box("hdlr", handler.toByteArray()));
        meta.write(box("ilst", list.toByteArray()));
        return box("udta", box("meta", meta.toByteArray()));
    }

    private static byte[] tag(String name, int format, byte[] value) throws IOException {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        DataOutputStream d = new DataOutputStream(data);
        d.writeInt(format); // 1 = text, 13 = JPEG
        d.writeInt(0);
        d.write(value);
        return box(name, box("data", data.toByteArray()));
    }

    private static byte[] box(String name, byte[] body) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(body.length + 8);
        DataOutputStream d = new DataOutputStream(bytes);
        d.writeInt(body.length + 8);
        d.writeInt(type(name));
        d.write(body);
        return bytes.toByteArray();
    }

    private static int type(String s) {
        return s.charAt(0) << 24 | s.charAt(1) << 16 | s.charAt(2) << 8 | s.charAt(3);
    }
}
