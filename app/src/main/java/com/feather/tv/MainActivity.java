package com.feather.tv;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.RecognizerIntent;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.webkit.ScriptHandler;
import androidx.webkit.WebSettingsCompat;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import java.io.InputStream;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Feather: one Activity, one WebView. Screens are plain views swapped in place:
 * the ring (home), the new-tab box, and the full-screen browser with its menu.
 */
public class MainActivity extends Activity {

    /** YouTube's TV interface (youtube.com/tv) only loads for TV user agents. */
    private static final String TV_UA =
            "Mozilla/5.0 (SMART-TV; LINUX; Tizen 6.0) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "85.0.4183.93/6.0 TV Safari/537.36";
    private static final String[] YT_ORIGINS = {
            "https://www.youtube.com", "https://m.youtube.com", "https://youtube.com", "https://music.youtube.com"};

    private static final int INK = 0xFF141414, PAPER = 0xFFF3F2EF, MUTED = 0xFF66645F, ACCENT = 0xFFFF6A1A;
    private static final int REQ_VOICE = 7;

    private final Handler h = new Handler(Looper.getMainLooper());
    private Store store;
    private AdBlocker adBlocker;
    private String ytScript, fitScript;
    private ScriptHandler ytScriptHandle;

    private FrameLayout root;
    private RingView ring;
    private WebView web;
    /** While a pop-up is open, web is the pop-up and opener is the page that opened it. */
    private WebView opener;
    private WebViewClient webClient;
    private WebChromeClient chromeClient;
    private CursorView cursor;
    private View progress;
    private TextView hint, peek, strip;
    private LinearLayout menu;
    private TextView menuAddress, menuZoom, menuFull, menuAdd, menuPointer, menuStatus;
    private View menuFirst;
    private FrameLayout newTab;
    private EditText address;
    private LinearLayout suggestions;

    private View customView;
    private WebChromeClient.CustomViewCallback customCallback;

    private String mobileUa, desktopUa;
    private boolean pointer = true;
    private String lastSiteKey;
    private boolean backLongFired;
    private boolean swallowBackUp;
    private long homeArmedUntil;
    private String navScript;
    private boolean navBusy;
    private long touchDownTime;

    private final Runnable backLong = () -> { backLongFired = true; swallowBackUp = true; showMenu(); };

    // ------------------------------------------------------------------ setup

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        store = new Store(this);
        adBlocker = new AdBlocker();
        ytScript = readAsset("yt_adblock.js");
        navScript = readAsset("spatnav.js");
        fitScript = readAsset("tv_fit.js");

        root = new FrameLayout(this);
        root.setBackgroundColor(PAPER);
        setContentView(root);

        buildWebView();
        buildOverlays();
        buildMenu();
        buildNewTab();
        buildRing();
        showHome(0);

        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        handleIntent(i);
    }

    private void handleIntent(Intent i) {
        if (i != null && Intent.ACTION_VIEW.equals(i.getAction()) && i.getData() != null) open(i.getData().toString());
    }

    private void buildRing() {
        ring = new RingView(this);
        ring.setListener(new RingView.Listener() {
            @Override public void onOpen(Store.Site site) { open(site.url); }
            @Override public void onNewTab() { showNewTab(null); }
            @Override public void onRemove(int index, Store.Site site) {
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("Remove " + site.title + " from the ring?")
                        .setPositiveButton("Remove", (d, w) -> {
                            store.removeSite(index);
                            ring.setSites(store.sites(), Math.max(0, index - 1));
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            }
        });
        root.addView(ring, match());
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void openPopup(android.os.Message msg) {
        WebView p = new WebView(this);
        p.setBackgroundColor(0xFFFFFFFF);
        WebSettings ps = p.getSettings(), os = web.getSettings();
        ps.setJavaScriptEnabled(true);
        ps.setDomStorageEnabled(true);
        ps.setDatabaseEnabled(true);
        ps.setUseWideViewPort(true);
        ps.setLoadWithOverviewMode(true);
        ps.setSupportZoom(false);
        ps.setTextZoom(100);
        ps.setAllowFileAccess(false);
        ps.setSupportMultipleWindows(true);
        ps.setJavaScriptCanOpenWindowsAutomatically(true);
        ps.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        ps.setUserAgentString(os.getUserAgentString());
        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST))
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(ps, java.util.Collections.emptySet());
        CookieManager.getInstance().setAcceptThirdPartyCookies(p, true);
        p.setWebViewClient(webClient);
        p.setWebChromeClient(chromeClient);
        root.addView(p, root.indexOfChild(web) + 1, new FrameLayout.LayoutParams((FrameLayout.LayoutParams) web.getLayoutParams()));
        opener = web;
        opener.onPause();
        web = p;
        lastSiteKey = null;
        WebView.WebViewTransport t = (WebView.WebViewTransport) msg.obj;
        t.setWebView(p);
        msg.sendToTarget();
        p.requestFocus();
    }

    /** Close the pop-up and go back to the page that opened it. */
    private void closePopup() {
        if (opener == null) return;
        WebView p = web;
        web = opener;
        opener = null;
        root.removeView(p);
        p.stopLoading();
        p.destroy();
        web.onResume();
        lastSiteKey = null;
        applySiteMode(web.getUrl());
        web.requestFocus();
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void buildWebView() {
        web = new WebView(this);
        web.setBackgroundColor(0xFF000000);
        web.setVisibility(View.GONE);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        // Real pop-up windows: sign-ins like Stremio's "Log in with Facebook" open
        // one and wait for it, so the page behind must stay alive.
        s.setSupportMultipleWindows(true);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setTextZoom(100);
        s.setAllowFileAccess(false);
        s.setGeolocationEnabled(false);

        // Phone UA without the "wv" marker (Google sign-in refuses "wv").
        String def = WebSettings.getDefaultUserAgent(this);
        mobileUa = def.replace("; wv", "").replace("Version/4.0 ", "");
        Matcher m = Pattern.compile("Chrome/([\\d.]+)").matcher(def);
        desktopUa = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/"
                + (m.find() ? m.group(1) : "120.0.0.0") + " Safari/537.36";
        s.setUserAgentString(mobileUa);
        // Don't announce "this is an app's WebView" on every request: sign-in and
        // anti-bot checks treat that header as a reason for extra challenges.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST))
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(s, java.util.Collections.emptySet());

        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        if (Build.VERSION.SDK_INT >= 26) web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true);

        if (!ytScript.isEmpty() && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            ytScriptHandle = WebViewCompat.addDocumentStartJavaScript(web, ytScript, new HashSet<>(Arrays.asList(YT_ORIGINS)));
            if (!fitScript.isEmpty()) {
                WebViewCompat.addDocumentStartJavaScript(web, fitScript, new HashSet<>(Arrays.asList(YT_ORIGINS)));
            }
        }

        webClient = new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return adBlocker.shouldBlock(r.getUrl()) ? AdBlocker.empty() : null;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                String scheme = u.getScheme();
                if (scheme == null || !(scheme.equals("http") || scheme.equals("https"))) return true;
                if (r.isForMainFrame()) {
                    String ua = uaFor(u);
                    if (!ua.equals(v.getSettings().getUserAgentString())) {
                        v.getSettings().setUserAgentString(ua);
                        v.loadUrl(u.toString());
                        return true;
                    }
                }
                return false;
            }

            @Override
            public void onPageCommitVisible(WebView v, String url) { applyZoom(); }

            @Override
            public void onPageFinished(WebView v, String url) { applyZoom(); }

            @Override
            public void onPageStarted(WebView v, String url, Bitmap favicon) {
                adBlocker.resetCount();
                applySiteMode(url);
                if (ytScriptHandle == null && isYouTube(url)) {
                    v.evaluateJavascript(ytScript, null);
                    v.evaluateJavascript(fitScript, null);
                }
            }

            @Override
            public void doUpdateVisitedHistory(WebView v, String url, boolean reload) { applySiteMode(url); }
        };
        web.setWebViewClient(webClient);

        chromeClient = new WebChromeClient() {
            @Override public void onProgressChanged(WebView v, int p) { showLoad(p); }
            @Override public void onShowCustomView(View view, CustomViewCallback cb) { enterVideoFullscreen(view, cb); }
            @Override public void onHideCustomView() { exitVideoFullscreen(); }
            @Override public void onCloseWindow(WebView w) {
                if (opener != null && w == web) closePopup(); else showHome(-1);
            }
            @Override public boolean onCreateWindow(WebView v, boolean dialog, boolean gesture, android.os.Message msg) {
                if (!gesture || opener != null) return false;   // no surprise pop-ups, one at a time
                openPopup(msg);
                return true;
            }
            @Override public void onPermissionRequest(PermissionRequest r) { r.deny(); }
            @Override public Bitmap getDefaultVideoPoster() { return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888); }
        };
        web.setWebChromeClient(chromeClient);

        root.addView(web, match());
        cursor = new CursorView(this);
        cursor.setVisibility(View.GONE);
        root.addView(cursor, match());
    }

    /** Progress line, first-time hint, pointer "Menu" tab, and the slim address strip. */
    private void buildOverlays() {
        progress = new View(this);
        progress.setBackgroundColor(ACCENT);
        progress.setPivotX(0);
        progress.setVisibility(View.GONE);
        root.addView(progress, new FrameLayout.LayoutParams(-1, dp(3), Gravity.TOP));

        hint = new TextView(this);
        hint.setText("Full screen  ·  hold BACK for the menu");
        hint.setTextColor(0xFFF1F1F1);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        hint.setPadding(dp(14), dp(7), dp(14), dp(7));
        hint.setBackground(roundRect(0xD1141414, dp(14), 0, 0));
        hint.setVisibility(View.GONE);
        FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        hl.topMargin = dp(20);
        root.addView(hint, hl);

        peek = new TextView(this);
        peek.setText("Menu");
        Drawable chev = getDrawable(R.drawable.ic_chevron);
        if (chev != null) { chev.setBounds(0, 0, dp(11), dp(11)); peek.setCompoundDrawables(chev, null, null, null); peek.setCompoundDrawablePadding(dp(6)); }
        peek.setTextColor(INK);
        peek.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        peek.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        peek.setGravity(Gravity.CENTER);
        peek.setPadding(dp(16), 0, dp(16), dp(2));
        GradientDrawable pb = new GradientDrawable();
        pb.setColor(0xFFFFFFFF);
        pb.setCornerRadii(new float[]{0, 0, 0, 0, dp(12), dp(12), dp(12), dp(12)});
        peek.setBackground(pb);
        peek.setElevation(dp(6));
        peek.setVisibility(View.GONE);
        root.addView(peek, new FrameLayout.LayoutParams(-2, dp(32), Gravity.TOP | Gravity.CENTER_HORIZONTAL));

        strip = new TextView(this);
        strip.setTypeface(Typeface.MONOSPACE);
        strip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        strip.setTextColor(MUTED);
        strip.setGravity(Gravity.CENTER);
        strip.setSingleLine(true);
        strip.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        strip.setBackgroundColor(PAPER);
        strip.setVisibility(View.GONE);
        root.addView(strip, new FrameLayout.LayoutParams(-1, dp(24), Gravity.TOP));
    }

    // ------------------------------------------------------------------- menu

    private void buildMenu() {
        menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        menu.setPadding(dp(64), dp(24), dp(64), dp(60));
        menu.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xEB0A0A0A, 0xBF0A0A0A, 0x000A0A0A}));
        menu.setVisibility(View.GONE);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        menu.addView(row);

        menuFirst = chip(row, "Home", 0, v -> showHome(-1));
        chip(row, "", R.drawable.ic_back, v -> { hideMenu(); if (web.canGoBack()) web.goBack(); });
        chip(row, "", R.drawable.ic_reload, v -> { hideMenu(); web.reload(); });
        menuAddress = chip(row, "", 0, v -> { hideMenu(); showNewTab(web.getUrl()); });
        menuAddress.setTypeface(Typeface.MONOSPACE);
        menuAddress.setTextColor(0xFFD9D4CC);
        menuAddress.setSingleLine(true);
        menuAddress.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        menuAddress.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        LinearLayout.LayoutParams alp = (LinearLayout.LayoutParams) menuAddress.getLayoutParams();
        alp.width = 0;
        alp.weight = 1;
        menuFull = chip(row, "Full screen", R.drawable.ic_fullscreen, v -> {
            String host = hostOf(web.getUrl());
            store.setFullscreenFor(host, !store.fullscreenFor(host));
            applyChrome();
            updateMenu();
        });
        chip(row, "\u2212", 0, v -> changeZoom(-10));
        menuZoom = chip(row, "100%", 0, v -> changeZoom(0));
        chip(row, "+", 0, v -> changeZoom(10));
        menuAdd = chip(row, "Add to ring", R.drawable.ic_plus, v -> addCurrentToRing());
        menuPointer = chip(row, "Pointer", 0, v -> {
            setPointer(!pointer);
            store.setPointerFor(siteKey(web.getUrl()), pointer);
            updateMenu();
        });

        menuStatus = new TextView(this);
        menuStatus.setTypeface(Typeface.MONOSPACE);
        menuStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f);
        menuStatus.setTextColor(0xFFB5AFA5);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-2, -2);
        sl.topMargin = dp(12);
        menu.addView(menuStatus, sl);

        root.addView(menu, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
    }

    private TextView chip(LinearLayout row, String label, int icon, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(0xFFFFFFFF);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(label.isEmpty() ? 12 : 15), 0, dp(label.isEmpty() ? 12 : 15), 0);
        if (icon != 0) {
            Drawable d = getDrawable(icon);
            if (d != null) {
                d.setBounds(0, 0, dp(13), dp(13));
                t.setCompoundDrawables(d, null, null, null);
                t.setCompoundDrawablePadding(label.isEmpty() ? 0 : dp(7));
                if (Build.VERSION.SDK_INT >= 23) t.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(0xFFFFFFFF));
            }
        }
        t.setFocusable(true);
        t.setClickable(true);
        // Selected: solid orange, bigger. Others: quiet glass. Easy to spot from the sofa.
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused}, roundRect(ACCENT, dp(18), dp(2), 0xFFFFFFFF));
        bg.addState(new int[]{}, roundRect(0x2EFFFFFF, dp(18), 0, 0));
        t.setBackground(bg);
        t.setOnClickListener(l);
        scaleOnFocus(t, 1.12f);
        // Keep focus inside the menu row.
        t.setOnKeyListener((v, code, e) -> code == KeyEvent.KEYCODE_DPAD_DOWN || code == KeyEvent.KEYCODE_DPAD_UP);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(36));
        lp.setMargins(dp(4), 0, dp(4), 0);
        row.addView(t, lp);
        return t;
    }

    private void updateMenu() {
        String url = web.getUrl();
        menuAddress.setText(url == null ? "" : url.replaceFirst("^https?://(www\\.)?", ""));
        boolean full = store.fullscreenFor(hostOf(url));
        menuFull.setText(full ? "Full screen  ●" : "Full screen");
        menuAdd.setText(url != null && store.hasSite(url) ? "In your ring" : "Add to ring");
        menuZoom.setText(url == null ? "100%" : store.zoomFor(hostOf(url)) + "%");
        menuPointer.setText(pointer ? "Pointer  ●" : "Pointer");
        int n = adBlocker.getBlockedCount();
        menuStatus.setText((n == 1 ? "1 ad or tracker" : n + " ads and trackers") + " blocked on this page  ·  BACK closes the menu");
    }

    private void showMenu() {
        if (web.getVisibility() != View.VISIBLE) return;
        hideHint();
        peek.setVisibility(View.GONE);
        updateMenu();
        menu.setVisibility(View.VISIBLE);
        menu.setAlpha(0f);
        menu.setTranslationY(-dp(10));
        menu.animate().alpha(1f).translationY(0).setDuration(180).start();
        menuFirst.requestFocus();
    }

    private void hideMenu() {
        menu.setVisibility(View.GONE);
        web.requestFocus();
    }

    private void addCurrentToRing() {
        String url = web.getUrl();
        if (url == null) return;
        String title = web.getTitle();
        String host = hostOf(url);
        if (title == null || title.isEmpty() || title.startsWith("http")) title = host;
        if (title.length() > 20) {
            // Page titles are long; a short site name reads better on the ring.
            String[] parts = title.split("[-–|·:]");
            title = parts[parts.length - 1].trim();
            if (title.isEmpty() || title.length() > 20) title = host;
        }
        if (isYouTube(url)) url = Store.YOUTUBE_TV;
        int idx = store.addSite(title, url);
        ring.setSites(store.sites(), idx);
        ring.markJustAdded(idx, "Added to your ring  ·  hold OK to remove");
        updateMenu();
        hideMenu();
        toastOnPage("Added to your ring");
    }

    // --------------------------------------------------------------- new tab

    private void buildNewTab() {
        newTab = new FrameLayout(this);
        newTab.setBackgroundColor(PAPER);
        newTab.setVisibility(View.GONE);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(dp(600), -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        cl.topMargin = dp(44);
        newTab.addView(col, cl);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        col.addView(bar);

        address = new EditText(this);
        address.setSingleLine(true);
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setImeOptions(EditorInfo.IME_ACTION_GO | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        address.setHint("Type a web address or search");
        address.setHintTextColor(MUTED);
        address.setTextColor(INK);
        address.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        address.setPadding(dp(16), 0, dp(16), 0);
        address.setBackground(roundRect(0xFFFFFFFF, dp(13), dp(1), INK));
        address.setOnEditorActionListener((v, id, ev) -> {
            if (id == EditorInfo.IME_ACTION_GO || id == EditorInfo.IME_ACTION_DONE
                    || (ev != null && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER && ev.getAction() == KeyEvent.ACTION_DOWN)) {
                go(address.getText().toString());
                return true;
            }
            return false;
        });
        address.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable e) { updateSuggestions(e.toString()); }
        });
        bar.addView(address, new LinearLayout.LayoutParams(0, dp(48), 1f));

        ImageView mic = new ImageView(this);
        mic.setImageResource(R.drawable.ic_mic);
        mic.setScaleType(ImageView.ScaleType.CENTER);
        mic.setFocusable(true);
        mic.setClickable(true);
        mic.setContentDescription("Say it instead");
        StateListDrawable mb = new StateListDrawable();
        GradientDrawable on = new GradientDrawable();
        on.setShape(GradientDrawable.OVAL);
        on.setColor(INK);
        on.setStroke(dp(2), ACCENT, dp(4), dp(3));
        GradientDrawable off = new GradientDrawable();
        off.setShape(GradientDrawable.OVAL);
        off.setColor(INK);
        mb.addState(new int[]{android.R.attr.state_focused}, on);
        mb.addState(new int[]{}, off);
        mic.setBackground(mb);
        mic.setOnClickListener(v -> startVoice());
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(dp(48), dp(48));
        ml.leftMargin = dp(10);
        bar.addView(mic, ml);

        suggestions = new LinearLayout(this);
        suggestions.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(dp(542), -2);
        sl.topMargin = dp(20);
        col.addView(suggestions, sl);

        root.addView(newTab, match());
    }

    private void showNewTab(String prefill) {
        menu.setVisibility(View.GONE);
        if (web.getVisibility() == View.VISIBLE) web.onPause();
        newTab.setVisibility(View.VISIBLE);
        newTab.bringToFront();
        address.setText(prefill == null ? "" : prefill);
        address.selectAll();
        updateSuggestions(address.getText().toString());
        address.requestFocus();
        h.postDelayed(() -> {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(address, InputMethodManager.SHOW_IMPLICIT);
        }, 120);
    }

    private void hideNewTab() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(address.getWindowToken(), 0);
        newTab.setVisibility(View.GONE);
    }

    private void updateSuggestions(String raw) {
        suggestions.removeAllViews();
        String s = raw.trim();
        if (s.isEmpty()) return;
        String site = guessSite(s);
        if (site != null) suggestion(site.replaceFirst("^https?://", ""), true, site);
        suggestion("Search Google for “" + s + "”", false, searchUrl(s));
    }

    private void suggestion(String label, boolean isSite, String url) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(isSite ? INK : 0xFF3D3B37);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        if (isSite) t.setTypeface(Typeface.MONOSPACE);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(dp(16), 0, dp(16), 0);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setFocusable(true);
        t.setClickable(true);
        t.setBackground(focusPill(isSite ? 0xFFFFFFFF : 0x00FFFFFF, dp(12)));
        t.setOnClickListener(v -> { hideNewTab(); open(url); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(44));
        lp.bottomMargin = dp(8);
        suggestions.addView(t, lp);
    }

    /** "wikipedia" -> wikipedia.org, "bbc.co.uk" -> as typed. Null for anything that reads like a search. */
    private static String guessSite(String s) {
        if (s.contains(" ")) return null;
        if (s.matches("(?i)^[a-z][a-z0-9+.-]*://.*")) return s;
        if (s.contains(".")) return "https://" + s;
        String low = s.toLowerCase(Locale.ROOT);
        if (!low.matches("[a-z0-9-]+")) return null;
        switch (low) {
            case "wikipedia": return "https://wikipedia.org";
            case "stremio": return "https://web.stremio.com";
            case "youtube": return Store.YOUTUBE_TV;
            default: return "https://" + low + ".com";
        }
    }

    private static String searchUrl(String q) {
        try {
            return "https://www.google.com/search?q=" + URLEncoder.encode(q, "UTF-8");
        } catch (Exception e) {
            return "https://www.google.com/";
        }
    }

    private void go(String input) {
        String s = input.trim();
        if (s.isEmpty()) return;
        String spoken = s.replaceAll("(?i)\\s+dot\\s+", ".");
        String url = (s.contains(" ") && !spoken.contains(" ")) ? "https://" + spoken
                : s.contains(" ") ? searchUrl(s)
                : guessSite(s);
        if (url == null) url = searchUrl(s);
        hideNewTab();
        open(url);
    }

    private void startVoice() {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
                .putExtra(RecognizerIntent.EXTRA_PROMPT, "Say a website or a search");
        try {
            startActivityForResult(i, REQ_VOICE);
        } catch (Exception e) {
            toastOnPage("Voice search isn't available on this TV");
        }
    }

    @Override
    protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req != REQ_VOICE || result != RESULT_OK || data == null) return;
        ArrayList<String> r = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        if (r != null && !r.isEmpty()) {
            address.setText(r.get(0));
            go(r.get(0));
        }
    }

    // ------------------------------------------------------------ navigation

    private void showHome(int select) {
        closePopup();
        menu.setVisibility(View.GONE);
        hideNewTab();
        hideHint();
        peek.setVisibility(View.GONE);
        strip.setVisibility(View.GONE);
        progress.setVisibility(View.GONE);
        if (web.getVisibility() == View.VISIBLE) web.onPause();   // stop video/audio
        web.setVisibility(View.GONE);
        cursor.setVisibility(View.GONE);
        if (select >= 0) ring.setSites(store.sites(), select);
        ring.setVisibility(View.VISIBLE);
        ring.bringToFront();
        ring.requestFocus();
    }

    private void open(String url) {
        Uri u = Uri.parse(url);
        web.getSettings().setUserAgentString(uaFor(u));
        lastSiteKey = null;
        applySiteMode(url);
        ring.setVisibility(View.GONE);
        hideNewTab();
        web.setVisibility(View.VISIBLE);
        web.onResume();
        setPointer(pointer);
        cursor.bringToFront();
        progress.bringToFront();
        strip.bringToFront();
        hint.bringToFront();
        peek.bringToFront();
        menu.bringToFront();
        web.requestFocus();
        web.loadUrl(url);
        applyChrome();
        if (!store.hintShown()) {
            store.setHintShown();
            showHint();
        }
    }

    private String uaFor(Uri u) {
        String host = u.getHost();
        if (host != null && AdBlocker.isYouTube(host.toLowerCase(Locale.ROOT))) {
            String p = u.getPath();
            if (p != null && p.startsWith("/tv")) return TV_UA;
        }
        // Stremio's web app lays out best as a desktop site on a big screen.
        if (host != null && host.endsWith("stremio.com")) return desktopUa;
        return mobileUa;
    }

    private static boolean isYouTube(String url) {
        if (url == null) return false;
        String host = Uri.parse(url).getHost();
        return host != null && AdBlocker.isYouTube(host.toLowerCase(Locale.ROOT));
    }

    private static String hostOf(String url) { return url == null ? null : RingView.hostOf(url); }

    private static String siteKey(String url) {
        if (url == null) return null;
        Uri u = Uri.parse(url);
        String host = u.getHost();
        if (host == null) return null;
        String p = u.getPath();
        if (AdBlocker.isYouTube(host) && p != null && p.startsWith("/tv")) return "youtube.com/tv";
        return host;
    }

    /** Pointer on or off per site: remembered choice, else off for TV-built sites. */
    private void applySiteMode(String url) {
        String key = siteKey(url);
        if (key == null || key.equals(lastSiteKey)) return;
        lastSiteKey = key;
        Boolean saved = store.pointerFor(key);
        boolean def = false;  // select mode; Pointer is the backup switch in the menu
        setPointer(saved != null ? saved : def);
        applyChrome();
    }

    private void setPointer(boolean on) {
        pointer = on;
        if (!on) peek.setVisibility(View.GONE);
        if (web.getVisibility() == View.VISIBLE) {
            cursor.setVisibility(on ? View.VISIBLE : View.GONE);
            if (on) cursor.wake();
        }
    }

    /** Full screen: page edge to edge. Off: a slim address strip stays above the page. */
    private void applyChrome() {
        if (web.getVisibility() != View.VISIBLE) return;
        boolean full = store.fullscreenFor(hostOf(web.getUrl()));
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) web.getLayoutParams();
        int top = full ? 0 : dp(24);
        if (lp.topMargin != top) { lp.topMargin = top; web.setLayoutParams(lp); }
        strip.setVisibility(full ? View.GONE : View.VISIBLE);
        if (!full) strip.setText(String.valueOf(web.getUrl()).replaceFirst("^https?://(www\\.)?", "") + "   ·   hold BACK for the menu");
        if (Build.VERSION.SDK_INT >= 19) {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
    }

    private void showLoad(int p) {
        if (web.getVisibility() != View.VISIBLE || p >= 100) {
            progress.animate().alpha(0f).setDuration(250).withEndAction(() -> progress.setVisibility(View.GONE)).start();
            return;
        }
        progress.animate().cancel();
        progress.setAlpha(1f);
        progress.setVisibility(View.VISIBLE);
        progress.setScaleX(Math.max(0.05f, p / 100f));
    }

    private void showHint() {
        hint.setText("Full screen  ·  hold BACK for the menu");
        hint.setVisibility(View.VISIBLE);
        hint.setAlpha(1f);
        h.removeCallbacks(hideHintR);
        h.postDelayed(hideHintR, 4000);
    }

    private void toastOnPage(String s) {
        hint.setText(s);
        hint.setVisibility(View.VISIBLE);
        hint.setAlpha(1f);
        hint.bringToFront();
        h.removeCallbacks(hideHintR);
        h.postDelayed(hideHintR, 2500);
    }

    private final Runnable hideHintR = () ->
            hint.animate().alpha(0f).setDuration(400).withEndAction(() -> hint.setVisibility(View.GONE)).start();

    private void hideHint() {
        h.removeCallbacks(hideHintR);
        hint.setVisibility(View.GONE);
    }

    // --------------------------------------------------------- video fullscreen

    private void enterVideoFullscreen(View v, WebChromeClient.CustomViewCallback cb) {
        if (customView != null) { cb.onCustomViewHidden(); return; }
        customView = v;
        customCallback = cb;
        root.addView(v, match());
        cursor.bringToFront();
        menu.setVisibility(View.GONE);
    }

    private void exitVideoFullscreen() {
        if (customView == null) return;
        root.removeView(customView);
        customView = null;
        if (customCallback != null) customCallback.onCustomViewHidden();
        customCallback = null;
        web.requestFocus();
    }

    // ----------------------------------------------------------- remote keys

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        boolean up = e.getAction() == KeyEvent.ACTION_UP;

        if (newTab.getVisibility() == View.VISIBLE) {
            if (code == KeyEvent.KEYCODE_BACK) {
                if (up) { hideNewTab(); if (web.getVisibility() == View.VISIBLE) { web.onResume(); web.requestFocus(); } else showHome(-1); }
                return true;
            }
            return super.dispatchKeyEvent(e);
        }

        if (ring.getVisibility() == View.VISIBLE) {
            if (code == KeyEvent.KEYCODE_SEARCH || code == KeyEvent.KEYCODE_VOICE_ASSIST) {
                if (up) startVoice();
                return true;
            }
            if (code == KeyEvent.KEYCODE_BACK) {
                if (up) { if (web.getUrl() != null) { ring.setVisibility(View.GONE); web.setVisibility(View.VISIBLE); web.onResume(); setPointer(pointer); applyChrome(); web.requestFocus(); } else finish(); }
                return true;
            }
            return super.dispatchKeyEvent(e);
        }

        if (menu.getVisibility() == View.VISIBLE) {
            if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_MENU) {
                // The release of the BACK hold that opened the menu must not close it.
                if (code == KeyEvent.KEYCODE_BACK && swallowBackUp) { if (up) swallowBackUp = false; return true; }
                if (up) hideMenu();
                return true;
            }
            return super.dispatchKeyEvent(e);
        }

        if (code == KeyEvent.KEYCODE_MENU) {
            if (up) showMenu();
            return true;
        }

        // BACK: tap = back, hold = menu.
        if (code == KeyEvent.KEYCODE_BACK) {
            if (down && e.getRepeatCount() == 0) {
                backLongFired = false;
                swallowBackUp = false;
                h.postDelayed(backLong, 550);
            } else if (up) {
                h.removeCallbacks(backLong);
                if (!backLongFired) shortBack();
            }
            return true;
        }

        if (pointer && handlePointerKey(e, code, down, up)) return true;
        if (!pointer && !isYouTubeTv(web.getUrl()) && handleSelectKey(e, code, down, up)) return true;

        if (code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || code == KeyEvent.KEYCODE_MEDIA_PLAY || code == KeyEvent.KEYCODE_MEDIA_PAUSE) {
            if (down && e.getRepeatCount() == 0) {
                String js = code == KeyEvent.KEYCODE_MEDIA_PLAY ? "v.play()" : code == KeyEvent.KEYCODE_MEDIA_PAUSE ? "v.pause()" : "(v.paused?v.play():v.pause())";
                web.evaluateJavascript("(function(){var v=document.querySelector('video');if(v)" + js + "})()", null);
            }
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    private void shortBack() {
        if (customView != null) { exitVideoFullscreen(); return; }
        if (SystemClock.uptimeMillis() < homeArmedUntil) { homeArmedUntil = 0; hideHint(); showHome(-1); return; }
        if (!pointer && isYouTube(web.getUrl())) {
            // YouTube's TV interface uses Escape as its own Back. When it has
            // nowhere left to go, the URL stays put: then the next BACK goes home.
            final String before = web.getUrl();
            web.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE));
            web.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ESCAPE));
            h.postDelayed(() -> {
                if (web.getVisibility() != View.VISIBLE || menu.getVisibility() == View.VISIBLE) return;
                String now = web.getUrl();
                if (now != null && now.equals(before)) {
                    homeArmedUntil = SystemClock.uptimeMillis() + 2500;
                    toastOnPage("Press BACK again for home");
                }
            }, 450);
            return;
        }
        if (web.canGoBack()) web.goBack();
        else if (opener != null) closePopup();
        else showHome(-1);
    }

    /** Select mode: arrows jump between clickable things, OK clicks the selected one. */
    private boolean handleSelectKey(KeyEvent e, int code, boolean down, boolean up) {
        String dir;
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT: dir = "left"; break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: dir = "right"; break;
            case KeyEvent.KEYCODE_DPAD_UP: dir = "up"; break;
            case KeyEvent.KEYCODE_DPAD_DOWN: dir = "down"; break;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                if (up) web.evaluateJavascript(navScript + ";__fnav.act()", r -> {
                    String v = r == null ? "" : r.replace("\"", "");
                    String[] p = v.split(",");
                    if (p.length != 3) { web.evaluateJavascript(navScript + ";__fnav.move('down')", null); return; }
                    try {
                        float f = web.getWidth() / Float.parseFloat(p[2]);
                        tapAt(Float.parseFloat(p[0]) * f, Float.parseFloat(p[1]) * f);
                    } catch (NumberFormatException ignored) { }
                });
                return true;
            default:
                return false;
        }
        if (!down) return true;
        if (navBusy && e.getRepeatCount() > 0) return true;   // don't queue up while held
        navBusy = true;
        web.evaluateJavascript(navScript + ";__fnav.move('" + dir + "')", r -> navBusy = false);
        return true;
    }

    private void tapAt(float x, float y) {
        long t = SystemClock.uptimeMillis();
        MotionEvent d = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0);
        d.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        web.dispatchTouchEvent(d);
        d.recycle();
        MotionEvent u = MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, x, y, 0);
        u.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        web.dispatchTouchEvent(u);
        u.recycle();
    }

    private boolean handlePointerKey(KeyEvent e, int code, boolean down, boolean up) {
        float dx = 0, dy = 0;
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT: dx = -1; break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: dx = 1; break;
            case KeyEvent.KEYCODE_DPAD_UP: dy = -1; break;
            case KeyEvent.KEYCODE_DPAD_DOWN: dy = 1; break;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                if (down && e.getRepeatCount() == 0) { cursor.setPressed0(true); touch(MotionEvent.ACTION_DOWN); }
                else if (up) { cursor.setPressed0(false); touch(MotionEvent.ACTION_UP); }
                return true;
            default:
                return false;
        }
        if (!down) return true;
        float step = dp(Math.min(8 + e.getRepeatCount() * 3, 44));
        float[] over = cursor.moveBy(dx * step, dy * step);
        if (over[0] != 0 || over[1] != 0) scrollPage(Math.signum(over[0]), Math.signum(over[1]), e.getRepeatCount());
        return true;
    }

    private void touch(int action) {
        long now = SystemClock.uptimeMillis();
        if (action == MotionEvent.ACTION_DOWN) touchDownTime = now;
        float x = cursor.getX0(), y = cursor.getY0() - ((FrameLayout.LayoutParams) web.getLayoutParams()).topMargin;
        MotionEvent ev = MotionEvent.obtain(touchDownTime, now, action, x, y, 0);
        ev.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        (customView != null ? customView : web).dispatchTouchEvent(ev);
        ev.recycle();
    }

    @SuppressWarnings("deprecation")
    // Scroll state of the element chain under the pointer, plus the window.
    private static final String SCROLL_PROBE = "(function(x,y){var el=document.elementFromPoint(x,y),t=window.scrollY+window.scrollX*7;"
            + "while(el){t+=el.scrollTop+el.scrollLeft*7;el=el.parentElement;}"
            + "var f=document.elementFromPoint(x,y);return (f&&f.tagName==='IFRAME'?'F':'')+t;})";
    private static final String SCROLL_JS = "(function(x,y,dx,dy){var el=document.elementFromPoint(x,y);"
            + "while(el&&el!==document.body&&el!==document.documentElement){var s=getComputedStyle(el);"
            + "if((dy&&el.scrollHeight>el.clientHeight+2&&/(auto|scroll|overlay)/.test(s.overflowY))||"
            + "(dx&&el.scrollWidth>el.clientWidth+2&&/(auto|scroll|overlay)/.test(s.overflowX))){"
            + "var t=el.scrollTop,l=el.scrollLeft;el.scrollBy({left:dx,top:dy,behavior:'smooth'});return;}"
            + "el=el.parentElement;}window.scrollBy({left:dx,top:dy,behavior:'smooth'});})";

    private void scrollPage(float sx, float sy, int repeat) {
        float scale = web.getScale();
        if (scale <= 0) scale = getResources().getDisplayMetrics().density;
        float px = cursor.getX0();
        float py = cursor.getY0() - ((FrameLayout.LayoutParams) web.getLayoutParams()).topMargin;
        // At the top edge the pointer usually sits on a fixed header that doesn't
        // scroll, so aim a little lower, into the content.
        if (sy < 0) py = Math.max(py, web.getHeight() * 0.3f);
        final float wy = py;
        final int cx = Math.round(px / scale), cy = Math.round(py / scale);
        final String at = cx + "," + cy;
        // Gentle at first, faster while the button is held.
        final float amount = Math.min(0.7f + repeat * 0.12f, 2.2f);
        final int jsPx = Math.round(Math.min(70 + repeat * 18, 260));
        web.evaluateJavascript(SCROLL_PROBE + "(" + at + ")", before -> {
            sendWheel(px, wy, sx * amount, sy * amount);
            h.postDelayed(() -> web.evaluateJavascript(SCROLL_PROBE + "(" + at + ")", after -> {
                // The wheel moved nothing we can see and we're not over a frame
                // (frames scroll only by wheel): scroll with script instead.
                if (after != null && after.equals(before) && !after.contains("F"))
                    web.evaluateJavascript(SCROLL_JS + "(" + at + "," + Math.round(sx * jsPx) + "," + Math.round(sy * jsPx) + ")", null);
            }), 90);
        });
    }

    /** A real mouse-wheel event: Chromium scrolls whatever is under it, frames included. */
    private void sendWheel(float x, float y, float sx, float sy) {
        long now = SystemClock.uptimeMillis();
        MotionEvent.PointerProperties pp = new MotionEvent.PointerProperties();
        pp.id = 0;
        pp.toolType = MotionEvent.TOOL_TYPE_MOUSE;
        MotionEvent.PointerCoords pc = new MotionEvent.PointerCoords();
        pc.x = x;
        pc.y = y;
        pc.setAxisValue(MotionEvent.AXIS_VSCROLL, -sy);
        pc.setAxisValue(MotionEvent.AXIS_HSCROLL, sx);
        MotionEvent ev = MotionEvent.obtain(now, now, MotionEvent.ACTION_SCROLL, 1,
                new MotionEvent.PointerProperties[]{pp}, new MotionEvent.PointerCoords[]{pc},
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0);
        web.dispatchGenericMotionEvent(ev);
        ev.recycle();
    }

    // Page zoom, remembered per site. CSS zoom reflows the page, so a page that
    // runs off the screen can be shrunk until its buttons are in view.
    private void applyZoom() {
        String url = web.getUrl();
        if (url == null || isYouTubeTv(url)) return;
        int pct = store.zoomFor(hostOf(url));
        web.evaluateJavascript("document.documentElement.style.zoom='" + (pct == 100 ? "" : (pct / 100f)) + "'", null);
    }

    private void changeZoom(int delta) {
        String host = hostOf(web.getUrl());
        if (host == null) return;
        int pct = delta == 0 ? 100 : Math.max(50, Math.min(200, store.zoomFor(host) + delta));
        store.setZoomFor(host, pct);
        applyZoom();
        updateMenu();
    }

    private static boolean isYouTubeTv(String url) {
        return isYouTube(url) && url.matches("^https?://[^/]+/tv.*");
    }

    // ------------------------------------------------------------- lifecycle

    @Override
    protected void onPause() {
        super.onPause();
        web.onPause();
        CookieManager.getInstance().flush();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web.getVisibility() == View.VISIBLE) { web.onResume(); applyChrome(); }
    }

    @Override
    protected void onDestroy() {
        h.removeCallbacksAndMessages(null);
        root.removeView(web);
        web.destroy();
        super.onDestroy();
    }

    // --------------------------------------------------------------- helpers

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private static FrameLayout.LayoutParams match() { return new FrameLayout.LayoutParams(-1, -1); }

    private static GradientDrawable roundRect(int color, float radius, int stroke, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius);
        if (stroke > 0) g.setStroke(stroke, strokeColor);
        return g;
    }

    /** Pill that shows the dashed orange ring when focused. */
    private Drawable focusPill(int color, float radius) {
        StateListDrawable s = new StateListDrawable();
        GradientDrawable on = roundRect(color == 0x00FFFFFF ? 0xFFFFFFFF : color, radius, 0, 0);
        on.setStroke(dp(1.5f), ACCENT, dp(4.5f), dp(3));
        s.addState(new int[]{android.R.attr.state_focused}, on);
        s.addState(new int[]{}, roundRect(color, radius, 0, 0));
        return s;
    }

    private static void scaleOnFocus(View v, float scale) {
        v.setOnFocusChangeListener((view, has) ->
                view.animate().scaleX(has ? scale : 1f).scaleY(has ? scale : 1f).setDuration(140).start());
    }

    private String readAsset(String name) {
        try (InputStream in = getAssets().open(name)) {
            byte[] buf = new byte[in.available()];
            int off = 0, n;
            while (off < buf.length && (n = in.read(buf, off, buf.length - off)) > 0) off += n;
            return new String(buf, 0, off, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }
}
