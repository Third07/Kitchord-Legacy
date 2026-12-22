package com.music.kitchordlegacy;

import org.json.JSONException;
import org.json.JSONObject;

/** One song, either on the phone (local) or on YouTube. */
final class Track {
    final boolean local;
    final String id, title, artist;
    final long albumId;
    final int seconds;
    String video = ""; // for a downloaded file: the YouTube id it came from

    Track(boolean local, String id, String title, String artist, long albumId, int seconds) {
        this.local = local;
        this.id = id;
        this.title = title == null ? "Untitled" : title;
        this.artist = artist == null || "<unknown>".equals(artist) ? "Unknown artist" : artist;
        this.albumId = albumId;
        this.seconds = seconds;
    }

    Track copy() { return new Track(local, id, title, artist, albumId, seconds).from(video); }

    Track from(String videoId) {
        video = videoId;
        return this;
    }

    String key() { return (local ? "L:" : "Y:") + id; }

    String subtitle() { return seconds > 0 ? artist + "  ·  " + time(seconds) : artist; }

    static String time(int s) {
        if (s >= 3600) return String.format(java.util.Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60);
        return String.format(java.util.Locale.US, "%d:%02d", s / 60, s % 60);
    }

    JSONObject toJson() throws JSONException {
        return new JSONObject().put("local", local).put("id", id).put("title", title)
                .put("artist", artist).put("album", albumId).put("sec", seconds).put("video", video);
    }

    static Track fromJson(JSONObject o) throws JSONException {
        return new Track(o.getBoolean("local"), o.getString("id"), o.optString("title"),
                o.optString("artist"), o.optLong("album"), o.optInt("sec")).from(o.optString("video"));
    }
}
