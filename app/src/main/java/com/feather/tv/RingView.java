package com.feather.tv;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.view.KeyEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The home screen: sites on a ring, the selected one at the top, its name in the middle.
 * One View that draws everything itself; LEFT/RIGHT turn the ring, OK opens,
 * holding OK removes. The last slot is always "+" (new tab).
 */
final class RingView extends View {

    interface Listener {
        void onOpen(Store.Site site);
        void onNewTab();
        void onRemove(int index, Store.Site site);
    }

    // Design is drawn at 1920x1080 and scaled to the screen.
    private static final float W = 1920f, H = 1080f;
    private static final int BG = 0xFFF3F2EF, TILE = 0xFFFFFFFF, INK = 0xFF141414,
            MUTED = 0xFF66645F, LINE = 0xFFDCD9D3, ACCENT = 0xFFFF6A1A, ACCENT_TEXT = 0xFFB3420A;
    private static final float[] TILTS = {8, -10, 12, -6, 9, -12, 6, -8, 10, -7, 11, -9, 7, -11};
    private static final int[][] LETTER_COLORS = {
            {0xFFFFB020, INK}, {0xFF1F6FEB, 0xFFFFFFFF}, {0xFF12B886, 0xFFFFFFFF}, {0xFFE8590C, 0xFFFFFFFF},
            {0xFF9C36B5, 0xFFFFFFFF}, {0xFF20C4E8, INK}, {0xFF0B7A5A, 0xFFFFFFFF}, {0xFF141414, 0xFFFFB020}};

    private final List<Store.Site> sites = new ArrayList<>();
    private final Drawable icYoutube, icGoogle, icStremio;
    private final Paint tile = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint plusBorder = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Typeface bold = Typeface.create("sans-serif", Typeface.BOLD);
    private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final RectF r = new RectF();

    private Listener listener;
    private int selected;
    private float offset;           // animated position of the ring, in slots
    private ValueAnimator anim;
    private int justAdded = -1;
    private String toast;
    private long toastUntil;

    RingView(Context c) {
        super(c);
        setFocusable(true);
        setFocusableInTouchMode(true);
        setBackgroundColor(BG);
        icYoutube = c.getDrawable(R.drawable.ic_youtube);
        icGoogle = c.getDrawable(R.drawable.ic_google);
        icStremio = c.getDrawable(R.drawable.ic_stremio);
        tile.setColor(TILE);
        plusBorder.setStyle(Paint.Style.STROKE);
        plusBorder.setColor(INK);
        ring.setStyle(Paint.Style.STROKE);
        ring.setColor(ACCENT);
    }

    void setListener(Listener l) { listener = l; }

    void setSites(List<Store.Site> list, int select) {
        sites.clear();
        sites.addAll(list);
        int n = count();
        selected = Math.max(0, Math.min(select, n - 1));
        offset = selected;
        if (justAdded >= sites.size()) justAdded = -1;
        invalidate();
    }

    void markJustAdded(int index, String message) {
        justAdded = index;
        showToast(message);
    }

    void showToast(String message) {
        toast = message;
        toastUntil = System.currentTimeMillis() + 3500;
        invalidate();
        postDelayed(this::invalidate, 3600);
    }

    private int count() { return sites.size() + 1; }   // + the "new tab" slot

    // ------------------------------------------------------------------ keys

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_UP:
                move(-1); return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_DOWN:
                move(1); return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                if (e.getRepeatCount() == 0) e.startTracking();
                return true;
        }
        return super.onKeyDown(code, e);
    }

    @Override
    public boolean onKeyLongPress(int code, KeyEvent e) {
        if (isOk(code) && selected < sites.size() && listener != null) {
            listener.onRemove(selected, sites.get(selected));
            return true;
        }
        return super.onKeyLongPress(code, e);
    }

    @Override
    public boolean onKeyUp(int code, KeyEvent e) {
        if (isOk(code)) {
            if (e.isTracking() && !e.isCanceled() && listener != null) {
                if (selected >= sites.size()) listener.onNewTab();
                else listener.onOpen(sites.get(selected));
            }
            return true;
        }
        return super.onKeyUp(code, e);
    }

    private static boolean isOk(int code) {
        return code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
                || code == KeyEvent.KEYCODE_NUMPAD_ENTER;
    }

    private void move(int d) {
        int n = count();
        selected = ((selected + d) % n + n) % n;
        // Turn the short way round.
        float target = selected;
        while (target - offset > n / 2f) target -= n;
        while (offset - target > n / 2f) target += n;
        if (anim != null) anim.cancel();
        anim = ValueAnimator.ofFloat(offset, target);
        anim.setDuration(260);
        anim.setInterpolator(new DecelerateInterpolator(1.6f));
        anim.addUpdateListener(a -> { offset = (float) a.getAnimatedValue(); invalidate(); });
        anim.start();
    }

    // ------------------------------------------------------------------ draw

    @Override
    protected void onDraw(Canvas c) {
        float s = Math.min(getWidth() / W, getHeight() / H);
        float ox = (getWidth() - W * s) / 2f, oy = (getHeight() - H * s) / 2f;
        c.save();
        c.translate(ox, oy);
        c.scale(s, s);

        // Clock
        text.setTypeface(Typeface.MONOSPACE);
        text.setTextSize(20);
        text.setColor(MUTED);
        text.setTextAlign(Paint.Align.RIGHT);
        c.drawText(DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date()), W - 96, 84, text);

        int n = count();
        float size = 116, spacing = 180;
        float rad = Math.max(270, n * spacing / (float) (2 * Math.PI));
        float ry = Math.min(rad, 380), rx = rad * (n >= 10 ? 1.3f : 1f);
        float cx = W / 2f, cy = H / 2f;

        // Draw the selected tile last so it sits on top.
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < n; i++) {
                boolean focused = i == selected;
                if ((pass == 1) != focused) continue;
                double a = Math.toRadians(-90 + (i - offset) * 360.0 / n);
                float x = (float) (cx + rx * Math.cos(a)), y = (float) (cy + ry * Math.sin(a));
                drawTile(c, i, x, y, size, focused);
            }
        }

        drawCentre(c, cx, cy);
        drawToast(c);
        c.restore();
    }

    private void drawTile(Canvas c, int i, float x, float y, float size, boolean focused) {
        c.save();
        c.translate(x, y);
        if (focused) c.scale(1.2f, 1.2f); else c.rotate(TILTS[i % TILTS.length]);
        float h = size / 2f;
        r.set(-h, -h, h, h);

        tile.setShadowLayer(18, 0, 9, 0x22281E14);
        c.drawRoundRect(r, 30, 30, tile);
        tile.clearShadowLayer();

        if (i >= sites.size()) {
            // "+" new tab: white with an ink outline so it stands out
            plusBorder.setStrokeWidth(2);
            r.inset(1, 1);
            c.drawRoundRect(r, 29, 29, plusBorder);
            plusBorder.setStrokeWidth(4.4f);
            c.drawLine(-20, 0, 20, 0, plusBorder);
            c.drawLine(0, -20, 0, 20, plusBorder);
        } else {
            drawIcon(c, sites.get(i));
        }

        if (focused) {
            ring.setStrokeWidth(3 / 1.2f);
            ring.setPathEffect(new DashPathEffect(new float[]{9, 6}, 0));
            r.set(-h - 9, -h - 9, h + 9, h + 9);
            c.drawRoundRect(r, 38, 38, ring);
        }
        c.restore();
    }

    private void drawIcon(Canvas c, Store.Site site) {
        String host = hostOf(site.url);
        Drawable d = host.endsWith("youtube.com") ? icYoutube
                : host.equals("web.stremio.com") || host.endsWith("stremio.com") ? icStremio
                : host.equals("google.com") || host.equals("google.co.in") ? icGoogle : null;
        if (d != null) {
            int iw = d == icYoutube ? 68 : d == icGoogle ? 56 : 64;
            int ih = d == icYoutube ? 48 : iw;
            d.setBounds(-iw / 2, -ih / 2, iw / 2, ih / 2);
            d.draw(c);
            return;
        }
        int[] col = LETTER_COLORS[Math.abs(site.title.hashCode()) % LETTER_COLORS.length];
        fill.setColor(col[0]);
        r.set(-31, -31, 31, 31);
        c.drawRoundRect(r, 17, 17, fill);
        text.setTypeface(bold);
        text.setTextSize(32);
        text.setColor(col[1]);
        text.setTextAlign(Paint.Align.CENTER);
        String g = site.title.isEmpty() ? "?" : site.title.substring(0, 1).toUpperCase(Locale.ROOT);
        c.drawText(g, 0, 11.5f, text);
    }

    private void drawCentre(Canvas c, float cx, float cy) {
        String tag, title, sub;
        if (selected >= sites.size()) {
            tag = "NEW"; title = "New tab"; sub = "Type or say a web address";
        } else {
            Store.Site site = sites.get(selected);
            boolean yt = hostOf(site.url).endsWith("youtube.com");
            tag = selected == justAdded ? "JUST ADDED" : yt ? "AD-FREE" : "BOOKMARK";
            title = site.title;
            sub = yt ? "youtube.com/tv" : hostOf(site.url);
        }
        text.setTextAlign(Paint.Align.CENTER);

        text.setTypeface(Typeface.MONOSPACE);
        text.setTextSize(16);
        text.setLetterSpacing(0.08f);
        text.setColor(ACCENT_TEXT);
        c.drawText(tag, cx, cy - 50, text);
        text.setLetterSpacing(0);

        text.setTypeface(bold);
        text.setTextSize(64);
        text.setLetterSpacing(-0.035f);
        text.setColor(INK);
        c.drawText(ellipsize(title, 560), cx, cy + 22, text);
        text.setLetterSpacing(0);

        text.setTypeface(Typeface.MONOSPACE);
        text.setTextSize(19);
        text.setColor(MUTED);
        c.drawText(ellipsize(sub, 560), cx, cy + 66, text);
    }

    private void drawToast(Canvas c) {
        if (toast == null || System.currentTimeMillis() > toastUntil) return;
        text.setTypeface(medium);
        text.setTextSize(21);
        text.setTextAlign(Paint.Align.LEFT);
        float tw = text.measureText(toast);
        float w = tw + 28 * 2 + 22, h = 60;
        float left = (W - w) / 2f, top = H - 56 - h;
        fill.setColor(INK);
        r.set(left, top, left + w, top + h);
        c.drawRoundRect(r, 30, 30, fill);
        fill.setColor(ACCENT);
        c.drawCircle(left + 33, top + h / 2f, 5, fill);
        text.setColor(BG);
        c.drawText(toast, left + 50, top + h / 2f + 7.5f, text);
    }

    private String ellipsize(String s, float max) {
        if (text.measureText(s) <= max) return s;
        String e = s;
        while (e.length() > 1 && text.measureText(e + "…") > max) e = e.substring(0, e.length() - 1);
        return e + "…";
    }

    static String hostOf(String url) {
        String h = Uri.parse(url).getHost();
        if (h == null) return url;
        h = h.toLowerCase(Locale.ROOT);
        return h.startsWith("www.") ? h.substring(4) : h;
    }

    // Keep the clock current.
    private final Runnable tick = new Runnable() {
        @Override public void run() { invalidate(); postDelayed(this, 30_000); }
    };

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); post(tick); }
    @Override protected void onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow(); }
}
