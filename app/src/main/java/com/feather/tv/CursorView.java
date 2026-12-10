package com.feather.tv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/**
 * Lightweight on-screen pointer for sites that aren't built for a remote.
 * Draws one ring; only redraws the small area around the pointer.
 */
final class CursorView extends View {

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float radius;
    private float x = -1, y = -1;
    private boolean pressed;
    private final Runnable fade = () -> animate().alpha(0f).setDuration(400).start();

    CursorView(Context c) {
        super(c);
        float d = c.getResources().getDisplayMetrics().density;
        radius = 11 * d;
        fill.setColor(0x55FFFFFF);
        ring.setColor(0xFFFFFFFF);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(2.5f * d);
        shadow.setColor(0x66000000);
        shadow.setStyle(Paint.Style.STROKE);
        shadow.setStrokeWidth(5f * d);
        setFocusable(false);
        setClickable(false);
    }

    float getX0() { ensureCentered(); return x; }
    float getY0() { ensureCentered(); return y; }

    private void ensureCentered() {
        if (x < 0 && getWidth() > 0) { x = getWidth() / 2f; y = getHeight() / 2f; }
    }

    /** Moves by (dx, dy), clamped. Returns the overflow so the caller can scroll the page. */
    float[] moveBy(float dx, float dy) {
        ensureCentered();
        float ox = x, oy = y;
        float nx = x + dx, ny = y + dy;
        float maxX = getWidth() - 1, maxY = getHeight() - 1;
        float overX = 0, overY = 0;
        if (nx < 0) { overX = nx; nx = 0; } else if (nx > maxX) { overX = nx - maxX; nx = maxX; }
        if (ny < 0) { overY = ny; ny = 0; } else if (ny > maxY) { overY = ny - maxY; ny = maxY; }
        x = nx; y = ny;
        invalidateAround(ox, oy);
        invalidateAround(x, y);
        wake();
        return new float[]{overX, overY};
    }

    void setPressed0(boolean p) {
        pressed = p;
        invalidateAround(x, y);
        wake();
    }

    void wake() {
        removeCallbacks(fade);
        animate().cancel();
        setAlpha(1f);
        postDelayed(fade, 4000);
    }

    private void invalidateAround(float cx, float cy) {
        int r = (int) (radius * 2);
        invalidate((int) cx - r, (int) cy - r, (int) cx + r, (int) cy + r);
    }

    @Override
    protected void onDraw(Canvas c) {
        ensureCentered();
        float r = pressed ? radius * 0.75f : radius;
        c.drawCircle(x, y, r, shadow);
        c.drawCircle(x, y, r, fill);
        c.drawCircle(x, y, r, ring);
    }
}
