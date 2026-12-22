package com.music.kitchordlegacy;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Everything that is remembered: favorites, history, playlists, searches and the last queue. */
final class Store {
    static final class Playlist {
        String name;
        final ArrayList<Track> tracks = new ArrayList<Track>();
        Playlist(String name) { this.name = name; }
    }

    private final SharedPreferences prefs;
    final ArrayList<Track> favorites, recent;
    private final ArrayList<Track> downloaded;
    final ArrayList<Playlist> playlists = new ArrayList<Playlist>();
    final ArrayList<String> searches = new ArrayList<String>();

    Store(SharedPreferences prefs) {
        this.prefs = prefs;
        favorites = new ArrayList<Track>();
        recent = new ArrayList<Track>();
        downloaded = new ArrayList<Track>();
        load();
    }

    private void load() {
        favorites.clear();
        favorites.addAll(tracks(array("favorites")));
        recent.clear();
        recent.addAll(tracks(array("recent")));
        downloaded.clear();
        downloaded.addAll(tracks(array("downloaded")));
        playlists.clear();
        JSONArray a = array("playlists");
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            Playlist p = new Playlist(o.optString("name", "Playlist"));
            p.tracks.addAll(tracks(o.optJSONArray("tracks")));
            playlists.add(p);
        }
        searches.clear();
        JSONArray s = array("searches");
        for (int i = 0; i < s.length(); i++) searches.add(s.optString(i));
    }

    // ---- backup ----

    private static final String[] LISTS = {"favorites", "recent", "downloaded", "playlists", "searches", "servers"};

    String backup() throws Exception {
        JSONObject o = new JSONObject().put("app", "kitchord").put("version", 1);
        for (String key : LISTS) o.put(key, array(key));
        return o.toString();
    }

    /** Replaces everything with a backup. Throws, changing nothing, if the text isn't one. */
    void restore(String text) throws Exception {
        JSONObject o = new JSONObject(text);
        if (!"kitchord".equals(o.optString("app"))) throw new Exception("Not a KitChord backup");
        SharedPreferences.Editor e = prefs.edit();
        for (String key : LISTS) {
            JSONArray a = o.optJSONArray(key);
            e.putString(key, a == null ? "[]" : a.toString());
        }
        e.apply();
        load();
    }

    // ---- servers and data saver ----

    /** Empty means the built-in list. */
    ArrayList<String> servers() {
        ArrayList<String> list = new ArrayList<String>();
        JSONArray a = array("servers");
        for (int i = 0; i < a.length(); i++) list.add(a.optString(i));
        return list;
    }

    void setServers(List<String> list) {
        JSONArray a = new JSONArray();
        for (String s : list) a.put(s);
        put("servers", a);
    }

    /** "host.tld/" becomes "https://host.tld"; null if it can't be a server address. */
    static String address(String typed) {
        String s = typed.trim();
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        if (!s.contains("://")) s = "https://" + s;
        return s.matches("https?://[A-Za-z0-9.-]+(:\\d{1,5})?(/[^\\s?#]*)?")
                && (s.indexOf('.') > 0 || s.contains("://localhost")) ? s : null;
    }

    boolean dataSaver() { return prefs.getBoolean("datasaver", false); }
    void setDataSaver(boolean on) { prefs.edit().putBoolean("datasaver", on).apply(); }

    private JSONArray array(String key) {
        try { return new JSONArray(prefs.getString(key, "[]")); }
        catch (Exception e) { return new JSONArray(); }
    }

    private static ArrayList<Track> tracks(JSONArray a) {
        ArrayList<Track> list = new ArrayList<Track>();
        for (int i = 0; a != null && i < a.length(); i++) {
            try { list.add(Track.fromJson(a.getJSONObject(i))); }
            catch (Exception ignored) { } // skip one damaged entry, keep the rest
        }
        return list;
    }

    private static JSONArray json(List<Track> list) {
        JSONArray a = new JSONArray();
        for (Track t : list) {
            try { a.put(t.toJson()); }
            catch (Exception ignored) { }
        }
        return a;
    }

    private void put(String key, JSONArray value) { prefs.edit().putString(key, value.toString()).apply(); }

    private static int find(List<Track> list, Track t) {
        for (int i = 0; i < list.size(); i++) if (list.get(i).key().equals(t.key())) return i;
        return -1;
    }

    // ---- favorites and history ----

    boolean isFavorite(Track t) { return find(favorites, t) >= 0; }

    void toggleFavorite(Track t) {
        int i = find(favorites, t);
        if (i >= 0) favorites.remove(i); else favorites.add(0, t);
        put("favorites", json(favorites));
    }

    void played(Track t) {
        int i = find(recent, t);
        if (i >= 0) recent.remove(i);
        recent.add(0, t);
        while (recent.size() > 40) recent.remove(recent.size() - 1);
        put("recent", json(recent));
    }

    // ---- downloads ----

    void downloaded(Track t) {
        int i = find(downloaded, t);
        if (i >= 0) downloaded.remove(i);
        downloaded.add(0, t);
        put("downloaded", json(downloaded));
    }

    /** What we know about a YouTube video, from downloads, favorites, playlists or history. */
    Track info(String video) {
        ArrayList<List<Track>> all = new ArrayList<List<Track>>();
        all.add(downloaded);
        all.add(favorites);
        all.add(recent);
        for (Playlist p : playlists) all.add(p.tracks);
        for (List<Track> list : all)
            for (Track t : list) if (!t.local && t.id.equals(video)) return t;
        return null;
    }

    // ---- playlists ----

    Playlist create(String name) {
        Playlist p = new Playlist(name);
        playlists.add(p);
        savePlaylists();
        return p;
    }

    /** False if the song is already in the playlist. */
    boolean addTo(Playlist p, Track t) {
        if (find(p.tracks, t) >= 0) return false;
        p.tracks.add(t);
        savePlaylists();
        return true;
    }

    void delete(Playlist p) {
        playlists.remove(p);
        savePlaylists();
    }

    void savePlaylists() {
        JSONArray a = new JSONArray();
        for (Playlist p : playlists) {
            try { a.put(new JSONObject().put("name", p.name).put("tracks", json(p.tracks))); }
            catch (Exception ignored) { }
        }
        put("playlists", a);
    }

    // ---- searches ----

    void searched(String q) {
        searches.remove(q);
        searches.add(0, q);
        while (searches.size() > 10) searches.remove(searches.size() - 1);
        saveSearches();
    }

    void forgetSearch(String q) {
        searches.remove(q);
        saveSearches();
    }

    private void saveSearches() {
        JSONArray a = new JSONArray();
        for (String s : searches) a.put(s);
        put("searches", a);
    }

    // ---- settings and last session ----

    boolean autoplay() { return prefs.getBoolean("autoplay", true); }
    void setAutoplay(boolean on) { prefs.edit().putBoolean("autoplay", on).apply(); }

    void saveSession(PlayQueue q, int position) {
        JSONArray a = json(q.items);
        for (int i = 0; i < a.length(); i++) {
            try { if (q.isSuggested(q.items.get(i))) a.getJSONObject(i).put("auto", true); }
            catch (Exception ignored) { }
        }
        prefs.edit().putString("queue", a.toString()).putString("at", q.index + "," + position).apply();
    }

    /** Fills an empty queue with the saved one and returns the position in the song. */
    int restoreSession(PlayQueue q) {
        JSONArray a = array("queue");
        ArrayList<Track> all = new ArrayList<Track>(), auto = new ArrayList<Track>();
        for (int i = 0; i < a.length(); i++) {
            try {
                JSONObject o = a.getJSONObject(i);
                Track t = Track.fromJson(o);
                all.add(t);
                if (o.optBoolean("auto")) auto.add(t);
            } catch (Exception ignored) { }
        }
        if (all.isEmpty()) return 0;
        try {
            String[] at = prefs.getString("at", "0,0").split(",");
            q.restore(all, auto, Integer.parseInt(at[0]));
            return Math.max(0, Integer.parseInt(at[1]));
        } catch (NumberFormatException e) {
            q.restore(all, auto, 0);
            return 0;
        }
    }
}
