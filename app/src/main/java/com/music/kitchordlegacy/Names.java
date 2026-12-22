package com.music.kitchordlegacy;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Guesses artist and song from a YouTube title: "Ben&Ben - Leaves (Lyrics)" by some uploader. */
final class Names {
    private static final String JUNK = "(?i).*\\b(official|lyrics?|video|audio|visuali[sz]er|hd|hq|4k|m/?v)\\b.*";
    private static final Pattern BRACKETS = Pattern.compile("\\s*(\\([^()]*\\)|\\[[^\\[\\]]*\\]|【[^【】]*】)");
    private static final Pattern DASH = Pattern.compile("\\s+[-–—]\\s+");

    /** Returns {artist, title}. */
    static String[] split(String rawTitle, String channel) {
        boolean topic = channel.endsWith(" - Topic"); // YouTube's own uploads: title is just the song
        String uploader = channel.replaceAll("(?i)\\s*-\\s*topic$|\\s*vevo$|\\s+official$", "").trim();

        // Drop "(Official Video)", "[Lyrics]" and the like; keep "(Acoustic)" or "(Live ...)".
        Matcher m = BRACKETS.matcher(rawTitle);
        StringBuffer kept = new StringBuffer();
        while (m.find()) m.appendReplacement(kept, m.group(1).matches(JUNK) ? "" : Matcher.quoteReplacement(m.group()));
        m.appendTail(kept);
        String title = kept.toString();
        int bar = title.indexOf('|');
        if (bar > 0 && title.substring(bar).matches(JUNK)) title = title.substring(0, bar);
        title = title.replaceAll("(?i)\\s+(official\\s+)?(music\\s+video|lyric\\s+video|lyrics|official\\s+audio)\\s*$", "").trim();

        String artist = uploader;
        Matcher dash = DASH.matcher(title);
        if (!topic && dash.find()) {
            String left = title.substring(0, dash.start()).trim(), right = title.substring(dash.end()).trim();
            if (left.length() > 0 && right.length() > 0) {
                if (same(right, uploader) && !same(left, uploader)) { // "Song - Artist"
                    artist = right;
                    title = left;
                } else {
                    artist = left;
                    title = right;
                }
            }
        }
        if (title.length() == 0) title = rawTitle.trim();
        return new String[]{artist.length() == 0 ? channel : artist, title};
    }

    private static boolean same(String a, String b) {
        String x = a.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
        return x.length() > 0 && x.equals(b.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", ""));
    }
}
