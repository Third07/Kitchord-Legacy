package com.music.kitchordlegacy;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Tells whether two videos are the same song, so radio doesn't repeat covers and lyric videos. */
final class Similar {
    /** The song name guessed from a video title and channel, lower case. */
    static String song(String title, String channel) {
        String t = title.toLowerCase(Locale.ROOT).replaceAll("\\([^)]*\\)|\\[[^\\]]*\\]|【[^】]*】", " ");
        String artist = squash(channel.toLowerCase(Locale.ROOT).replaceAll("vevo$| - topic$|official", ""));
        String first = "";
        // "Artist - Song | extra": take the first part that isn't the artist.
        for (String part : t.split("\\s[-–—]\\s|[|:~]|\"|“|”")) {
            String p = clean(part);
            if (p.length() == 0) continue;
            if (first.length() == 0) first = p;
            String s = squash(p);
            if (artist.length() == 0 || (!artist.contains(s) && !s.contains(artist))) return p;
        }
        return first;
    }

    static boolean sameSong(String title, List<String> songs) {
        String t = " " + clean(title.toLowerCase(Locale.ROOT)) + " ";
        for (String s : songs) if (s.length() > 0 && t.contains(" " + s + " ")) return true;
        return false;
    }

    private static String clean(String s) {
        return s.replaceAll("\\b(official|music|video|audio|lyrics?|visuali[sz]er|hd|4k|mv|ft|feat)\\b.*$", " ")
                .replaceAll("[^\\p{L}\\p{M}\\p{N}]+", " ").trim();
    }

    private static String squash(String s) { return s.replaceAll("[^\\p{L}\\p{N}]", ""); }

    /** Picks new songs from candidates: {title, channel} pairs in, indexes out. */
    static ArrayList<Integer> pick(List<String[]> candidates, List<String> heard, int max) {
        ArrayList<String> songs = new ArrayList<String>(heard);
        ArrayList<Integer> result = new ArrayList<Integer>();
        for (int i = 0; i < candidates.size() && result.size() < max; i++) {
            String[] c = candidates.get(i);
            if (sameSong(c[0], songs)) continue;
            songs.add(song(c[0], c[1]));
            result.add(i);
        }
        return result;
    }
}
