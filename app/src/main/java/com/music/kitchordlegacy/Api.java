package com.music.kitchordlegacy;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

/** Search and stream lookup through public Invidious servers. Call off the UI thread. */
final class Api {
    static final String[] DEFAULTS = {
            "https://invidious.nerdvpn.de", "https://yt.chocolatemoo53.com",
            "https://invidious.tiekoetter.com", "https://inv.nadeko.net"};
    private static volatile String[] servers = DEFAULTS; // editable in Settings
    private static volatile int preferred = 0; // last server that worked

    static void setServers(List<String> list) {
        preferred = 0;
        goodRoute = 0;
        servers = list.isEmpty() ? DEFAULTS : list.toArray(new String[0]);
    }

    static ArrayList<Track> search(String query) throws Exception {
        String path = "/api/v1/search?q=" + URLEncoder.encode(query, "UTF-8") + "&type=video&region=PH";
        Exception last = null;
        String[] list = servers;
        int first = preferred;
        for (int i = 0; i < list.length; i++) {
            int s = (first + i) % list.length;
            try {
                JSONArray a = new JSONArray(get(list[s] + path));
                ArrayList<Track> result = new ArrayList<Track>();
                for (int j = 0; j < a.length(); j++) {
                    JSONObject o = a.getJSONObject(j);
                    String id = o.optString("videoId");
                    if (!"video".equals(o.optString("type")) || !id.matches("[A-Za-z0-9_-]{6,20}")) continue;
                    result.add(video(id, o, o.optInt("lengthSeconds")));
                }
                preferred = s;
                return result;
            } catch (Exception e) {
                last = e;
            }
        }
        throw last;
    }

    /**
     * Songs like this one, from YouTube's suggestions. Servers often return nothing for one
     * source, so try related videos, then the YouTube mix, then more by the same artist.
     */
    static ArrayList<Track> similar(Track seed, List<String> heard) {
        int first = preferred;
        String[] list = servers;
        for (int source = 0; source < 3; source++) {
            for (int i = 0; i < (source == 2 ? 1 : list.length); i++) {
                String server = list[(first + i) % list.length];
                try {
                    ArrayList<Track> found;
                    if (source == 0) {
                        found = tracks(new JSONObject(get(server + "/api/v1/videos/" + seed.id + "?region=PH"))
                                .getJSONArray("recommendedVideos"));
                    } else if (source == 1) {
                        found = tracks(new JSONObject(get(server + "/api/v1/mixes/RD" + seed.id)).getJSONArray("videos"));
                    } else {
                        found = search(seed.artist + " songs");
                    }
                    ArrayList<String[]> names = new ArrayList<String[]>();
                    for (Track t : found) names.add(new String[]{t.title, t.artist});
                    ArrayList<Track> result = new ArrayList<Track>();
                    for (int index : Similar.pick(names, heard, 15)) result.add(found.get(index));
                    if (!result.isEmpty()) return result;
                } catch (Exception ignored) {
                    // try the next server
                }
            }
        }
        return new ArrayList<Track>();
    }

    private static Track video(String id, JSONObject o, int seconds) {
        String[] name = Names.split(o.optString("title", "Untitled"), o.optString("author"));
        return new Track(false, id, name[1], name[0], 0, seconds);
    }

    /** Keeps normal song-length videos: no shorts, hour-long loops or live streams. */
    private static ArrayList<Track> tracks(JSONArray a) throws Exception {
        ArrayList<Track> result = new ArrayList<Track>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            String id = o.optString("videoId");
            int seconds = o.optInt("lengthSeconds");
            if (!id.matches("[A-Za-z0-9_-]{6,20}") || seconds < 90 || seconds > 600) continue;
            result.add(video(id, o, seconds));
        }
        return result;
    }

    /** Search suggestions for a half-typed query. Empty if none can be fetched. */
    static ArrayList<String> suggest(String q) {
        ArrayList<String> result = new ArrayList<String>();
        try {
            String encoded = URLEncoder.encode(q, "UTF-8");
            JSONArray a;
            try {
                a = new JSONArray(get("https://suggestqueries.google.com/complete/search?client=firefox&ds=yt&ie=utf-8&oe=utf-8&q="
                        + encoded)).getJSONArray(1);
            } catch (Exception e) {
                a = new JSONObject(get(servers[preferred % servers.length] + "/api/v1/search/suggestions?q=" + encoded)).getJSONArray("suggestions");
            }
            for (int i = 0; i < a.length() && result.size() < 8; i++) result.add(a.getString(i));
        } catch (Exception ignored) { }
        return result;
    }

    /** Every server can be asked two ways. */
    static int routes() { return servers.length * 2; }
    static volatile int goodRoute = 0; // the route that last delivered a whole song

    /**
     * Address of an AAC audio stream. Even routes read the address from the server's video
     * details; odd routes use its direct "latest_version" link (itag 140 = AAC 128k).
     */
    static String stream(String id, int route) throws Exception {
        String[] list = servers;
        route %= list.length * 2;
        String server = list[route / 2];
        if (route % 2 == 1) return server + "/latest_version?id=" + id + "&itag=140&local=true";
        try {
            JSONObject video = new JSONObject(get(server + "/api/v1/videos/" + id + "?local=true"));
            JSONArray formats = video.optJSONArray("adaptiveFormats");
            String best = null;
            int rate = -1;
            for (int j = 0; formats != null && j < formats.length(); j++) {
                JSONObject f = formats.getJSONObject(j);
                String type = f.optString("type"), url = f.optString("url");
                if (type.startsWith("audio/mp4") && type.contains("mp4a") && url.length() > 0
                        && f.optInt("bitrate", 0) > rate) {
                    rate = f.optInt("bitrate", 0);
                    best = url;
                }
            }
            if (best == null) throw new Exception("no AAC audio listed");
            return new URL(new URL(server), best).toString();
        } catch (Exception e) {
            throw new Exception(new URL(server).getHost() + ": " + e.getMessage());
        }
    }

    /** Checks one server the same way the app uses it. Slow: call off the UI thread. */
    static String check(String server) {
        long start = System.currentTimeMillis();
        String found;
        String id = "dQw4w9WgXcQ";
        try {
            JSONArray a = new JSONArray(get(server + "/api/v1/search?q=music&type=video"));
            found = "search OK";
            if (a.length() > 0) id = a.getJSONObject(0).optString("videoId", id);
        } catch (Exception e) {
            found = "search failed (" + e.getMessage() + ")";
        }
        String audio = "no audio";
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(server + "/latest_version?id=" + id + "&itag=140&local=true").openConnection();
            try {
                c.setConnectTimeout(8000);
                c.setReadTimeout(15000);
                c.setRequestProperty("User-Agent", Download.AGENT);
                c.setRequestProperty("Range", "bytes=0-1023");
                int code = c.getResponseCode();
                String type = c.getContentType();
                if ((code == 200 || code == 206) && type != null && type.startsWith("audio")) audio = "audio OK";
                else audio = "no audio (HTTP " + code + ")";
            } finally {
                c.disconnect();
            }
        } catch (Exception e) {
            audio = "no audio (" + e.getMessage() + ")";
        }
        return found + " · " + audio + " · " + (System.currentTimeMillis() - start) / 1000 + " s";
    }

    private static String get(String address) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        try {
            c.setConnectTimeout(8000);
            c.setReadTimeout(15000);
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 4.4) KitchordLegacy/1.0");
            c.setRequestProperty("Accept", "application/json");
            int code = c.getResponseCode();
            if (code != 200) throw new Exception("HTTP " + code);
            BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"));
            StringBuilder b = new StringBuilder();
            char[] buf = new char[8192];
            int n;
            while ((n = r.read(buf)) != -1) b.append(buf, 0, n);
            r.close();
            return b.toString();
        } finally {
            c.disconnect();
        }
    }
}
