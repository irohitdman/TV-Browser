package com.feather.tv;

import android.net.Uri;
import android.webkit.WebResourceResponse;

import java.io.ByteArrayInputStream;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Network-level ad and tracker filter. Kept deliberately small: a hash set of
 * ad/tracker domains (matched on the host and each parent domain) plus a few
 * YouTube-specific URL paths. Lookups are O(labels in host), so the cost per
 * request is a handful of hash lookups.
 */
final class AdBlocker {

    private static final String[] HOSTS = {
            // Google ads / measurement
            "doubleclick.net", "googlesyndication.com", "googleadservices.com",
            "google-analytics.com", "googletagmanager.com", "googletagservices.com",
            "adservice.google.com", "pagead2.googlesyndication.com", "imasdk.googleapis.com",
            "ad.doubleclick.net", "static.doubleclick.net", "securepubads.g.doubleclick.net",
            "partnerad.l.google.com", "pubads.g.doubleclick.net", "tpc.googlesyndication.com",
            "fundingchoicesmessages.google.com",
            // Major ad networks and exchanges
            "adnxs.com", "adsrvr.org", "advertising.com", "adform.net", "adcolony.com",
            "amazon-adsystem.com", "aaxads.com", "applovin.com", "appnexus.com",
            "bidswitch.net", "casalemedia.com", "criteo.com", "criteo.net", "contextweb.com",
            "media.net", "moatads.com", "mopub.com", "openx.net", "outbrain.com",
            "pubmatic.com", "quantserve.com", "rubiconproject.com", "scorecardresearch.com",
            "sharethrough.com", "smartadserver.com", "spotxchange.com", "taboola.com",
            "teads.tv", "tribalfusion.com", "yieldmo.com", "zedo.com", "33across.com",
            "adroll.com", "adsafeprotected.com", "doubleverify.com", "indexww.com",
            "lijit.com", "sovrn.com", "turn.com", "mathtag.com", "rlcdn.com",
            "serving-sys.com", "flashtalking.com", "exoclick.com", "popads.net",
            "popcash.net", "propellerads.com", "adsterra.com", "hilltopads.net",
            "juicyads.com", "trafficjunky.net", "trafficstars.com", "revcontent.com",
            "mgid.com", "zergnet.com", "admaven.com", "onclickads.net", "clickadu.com",
            "adskeeper.com", "a-ads.com", "coinzilla.com", "bidvertiser.com",
            "inmobi.com", "unityads.unity3d.com", "vungle.com", "chartboost.com",
            "ads.yahoo.com", "adtech.de", "yieldlab.net", "smaato.net", "liftoff.io",
            // Trackers / analytics that only cost bandwidth on a TV
            "hotjar.com", "mixpanel.com", "segment.io", "segment.com", "newrelic.com",
            "nr-data.net", "branch.io", "adjust.com", "appsflyer.com", "kochava.com",
            "chartbeat.com", "chartbeat.net", "crwdcntrl.net", "bluekai.com",
            "demdex.net", "omtrdc.net", "everesttech.net", "krxd.net", "agkn.com",
            "addthis.com", "connect.facebook.net", "ads.twitter.com", "analytics.twitter.com",
            "ads.linkedin.com", "bat.bing.com", "clarity.ms", "ads.tiktok.com",
            "analytics.tiktok.com", "stats.wp.com", "sentry.io", "browser.sentry-cdn.com",
            "ib.adnxs.com", "track.adform.net", "cdn.taboola.com", "widgets.outbrain.com",
    };

    /** URL fragments blocked on YouTube hosts (ad/stat beacons, not video data). */
    private static final String[] YT_PATHS = {
            "/api/stats/ads", "/api/stats/atr", "/api/stats/qoe?adformat",
            "/pagead/", "/ptracking", "/get_midroll_info", "/youtubei/v1/log_event",
            "/generate_204", "/csi_204", "/error_204", "/api/stats/delayplay",
            "/ad_data_204", "/get_video_info?adformat", "/youtubei/v1/player/ad_break",
    };

    private final Set<String> hosts = new HashSet<>(HOSTS.length * 2);
    private volatile int blockedCount;
    private volatile boolean enabled = true;

    AdBlocker() {
        for (String h : HOSTS) hosts.add(h);
    }

    void setEnabled(boolean on) { enabled = on; }
    boolean isEnabled() { return enabled; }
    int getBlockedCount() { return blockedCount; }
    void resetCount() { blockedCount = 0; }

    boolean shouldBlock(Uri uri) {
        if (!enabled || uri == null) return false;
        String host = uri.getHost();
        if (host == null) return false;
        host = host.toLowerCase(Locale.ROOT);

        if (isYouTube(host)) {
            String path = uri.getEncodedPath();
            String q = uri.getEncodedQuery();
            String pq = q == null ? path : path + "?" + q;
            if (pq != null) {
                for (String p : YT_PATHS) {
                    if (pq.contains(p)) return hit();
                }
            }
            return false;
        }

        // Walk host and its parents: a.b.example.com -> b.example.com -> example.com
        String h = host;
        while (true) {
            if (hosts.contains(h)) return hit();
            int dot = h.indexOf('.');
            if (dot < 0 || h.indexOf('.', dot + 1) < 0) return false;
            h = h.substring(dot + 1);
        }
    }

    private boolean hit() {
        blockedCount++;
        return true;
    }

    static boolean isYouTube(String host) {
        return host.equals("youtube.com") || host.endsWith(".youtube.com")
                || host.equals("youtubei.googleapis.com");
    }

    /** A fresh empty response each time: streams can't be shared between requests. */
    static WebResourceResponse empty() {
        return new WebResourceResponse("text/plain", "utf-8",
                new ByteArrayInputStream(new byte[0]));
    }
}
