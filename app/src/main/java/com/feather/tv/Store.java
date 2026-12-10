package com.feather.tv;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Tiny persistence: the ring's sites and a few per-site switches, in SharedPreferences. */
final class Store {

    static final class Site {
        final String title, url;
        Site(String title, String url) { this.title = title; this.url = url; }
    }

    static final String YOUTUBE_TV = "https://www.youtube.com/tv";

    private static final Site[] DEFAULTS = {
            new Site("YouTube", YOUTUBE_TV),
            new Site("Stremio", "https://web.stremio.com/"),
            new Site("Google", "https://www.google.com/"),
    };

    private final SharedPreferences p;

    Store(Context c) { p = c.getSharedPreferences("feather", Context.MODE_PRIVATE); }

    List<Site> sites() {
        List<Site> out = new ArrayList<>();
        String raw = p.getString("sites", null);
        if (raw != null) {
            try {
                JSONArray a = new JSONArray(raw);
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.getJSONObject(i);
                    out.add(new Site(o.getString("t"), o.getString("u")));
                }
                return out;
            } catch (Exception ignored) {
                out.clear();
            }
        }
        for (Site s : DEFAULTS) out.add(s);
        return out;
    }

    private void save(List<Site> list) {
        JSONArray a = new JSONArray();
        try {
            for (Site s : list) a.put(new JSONObject().put("t", s.title).put("u", s.url));
        } catch (Exception ignored) { }
        p.edit().putString("sites", a.toString()).apply();
    }

    /** Adds a site; returns its index (existing index if already there). */
    int addSite(String title, String url) {
        List<Site> list = sites();
        for (int i = 0; i < list.size(); i++) if (sameSite(list.get(i).url, url)) return i;
        list.add(new Site(title, url));
        save(list);
        return list.size() - 1;
    }

    void removeSite(int index) {
        List<Site> list = sites();
        if (index >= 0 && index < list.size()) { list.remove(index); save(list); }
    }

    boolean hasSite(String url) {
        for (Site s : sites()) if (sameSite(s.url, url)) return true;
        return false;
    }

    private static boolean sameSite(String a, String b) {
        return strip(a).equals(strip(b));
    }

    private static String strip(String u) {
        String s = u.replaceFirst("^https?://(www\\.)?", "");
        return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
    }

    // ---- per-site switches (keyed by host) ----

    /** null = never chosen for this site. */
    Boolean pointerFor(String key) {
        if (key == null || !p.contains("ptr_" + key)) return null;
        return p.getBoolean("ptr_" + key, true);
    }
    void setPointerFor(String key, boolean on) { if (key != null) p.edit().putBoolean("ptr_" + key, on).apply(); }

    /** Full screen is on unless switched off for that site. */
    boolean fullscreenFor(String host) { return host == null || p.getBoolean("fs_" + host, true); }
    int zoomFor(String host) { return host == null ? 100 : p.getInt("zoom_" + host, 100); }
    void setZoomFor(String host, int pct) { if (host != null) p.edit().putInt("zoom_" + host, pct).apply(); }
    void setFullscreenFor(String host, boolean on) { if (host != null) p.edit().putBoolean("fs_" + host, on).apply(); }

    boolean hintShown() { return p.getBoolean("hint", false); }
    void setHintShown() { p.edit().putBoolean("hint", true).apply(); }
}
