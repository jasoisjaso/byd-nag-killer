package au.jaso.naglab;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

import java.util.Locale;

/**
 * The Live page's last row (#118, sbormann): this drive's use, and the dash's scale of how it
 * compares with recent (or long-term) use. The figures and the marker's place come from
 * Live.compare, as on the dash. Nothing here moves by itself.
 */
final class LiveCompare extends View {
    private static final int GOOD = 0xFF4FD6A0, WORSE = 0xFFE8B45A;
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Typeface light = Typeface.create("sans-serif-light", Typeface.NORMAL),
            regular = Typeface.create("sans-serif", Typeface.NORMAL), medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private Live.Compare v = new Live.Compare();
    private boolean longTerm;
    private Shader rule, scale;
    private float shaderW = -1;
    /** Text that didn't fit even at its smallest, for the screen check. */
    final java.util.List<String> over = new java.util.ArrayList<>();

    LiveCompare(Context c) {
        super(c);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        text.setTextAlign(Paint.Align.CENTER);
    }

    void set(Live.Compare c, boolean longTerm) {
        v = c;
        this.longTerm = longTerm;
        String said = Words.t("live_tab_drive") + ": " + (c.hasMine() ? one(c.mine) + " kWh/100. " + label() + (c.hasDiff() ? " " + signed(c) : "")
                : Words.t("live_dash_after1"));
        if (!said.contentEquals(getContentDescription() == null ? "" : getContentDescription())) setContentDescription(said);
        invalidate();
    }

    private String label() {
        return Words.t(longTerm ? "live_dash_vs_long" : "live_dash_vs");
    }

    private static String one(float f) {
        return String.format(Locale.US, "%.1f", f);
    }

    static String signed(Live.Compare c) {
        return c.same() ? "±0.0" : (c.diff < 0 ? "−" : "+") + one(Math.abs(c.diff));
    }

    private float dp(float d) {
        return d * getResources().getDisplayMetrics().density;
    }

    /** Centred on x, smaller when it's long (down to 11). */
    private void word(Canvas c, String s, float x, float y, float room) {
        text.setTypeface(regular);
        text.setColor(MainActivity.SUB);
        text.setTextSize(dp(13));
        float w = text.measureText(s);
        if (w > room) text.setTextSize(Math.max(dp(11), dp(13) * room / w));
        if (text.measureText(s) > room + 0.5f) over.add(s);
        c.drawText(s, x, y, text);
    }

    @Override
    protected void onDraw(Canvas c) {
        over.clear();
        float w = getWidth(), third = w / 3f, mid = third * 2;
        float sw = Math.min(third * 2 - dp(34), dp(320)), s0 = mid - sw / 2, y = dp(38), words = dp(58);
        if (shaderW != w) {
            shaderW = w;
            rule = new LinearGradient(0, 0, w, 0, new int[]{0x0035383E, 0xFF35383E, 0x0035383E}, null, Shader.TileMode.CLAMP);
            scale = new LinearGradient(s0, 0, s0 + sw, 0,
                    new int[]{0xFF2FAF7A, GOOD, 0xFF6B7078, WORSE, 0xFFFF5A3C}, null, Shader.TileMode.CLAMP);
        }
        // the dash's rule: fades out both ways
        line.setColor(0xFFFFFFFF);
        line.setStrokeWidth(dp(1));
        line.setShader(rule);
        c.drawLine(0, dp(6), w, dp(6), line);
        line.setShader(null);

        // this drive
        String n = v.hasMine() ? one(v.mine) : "–", unit = "kWh/100";
        text.setTypeface(regular);
        text.setTextSize(dp(13));
        float uw = text.measureText(unit);
        text.setTypeface(light);
        text.setTextSize(dp(26));
        float nw = text.measureText(n), x = third / 2 - (nw + dp(4) + uw) / 2;
        text.setTextAlign(Paint.Align.LEFT);
        text.setColor(v.hasMine() ? MainActivity.TEXT : MainActivity.SUB);
        c.drawText(n, x, y, text);
        text.setTypeface(regular);
        text.setTextSize(dp(13));
        text.setColor(MainActivity.SUB);
        c.drawText(unit, x + nw + dp(4), y, text);
        text.setTextAlign(Paint.Align.CENTER);
        word(c, Words.t("live_tab_drive"), third / 2, words, third - dp(6));

        // against recent or long-term use
        word(c, v.hasMine() ? label() : Words.t("live_dash_after1"), mid, words, third * 2 - dp(6));
        line.setStrokeWidth(dp(4));
        line.setShader(scale);
        line.setAlpha(v.hasDiff() ? 255 : 70);   // nothing to compare yet: the scale waits, faint
        c.drawLine(s0, y, s0 + sw, y, line);
        line.setShader(null);
        line.setAlpha(255);
        if (!v.hasDiff()) return;
        float mx = s0 + sw * v.place();
        line.setStrokeWidth(dp(6));
        line.setColor(MainActivity.BG);
        c.drawLine(mx, y - dp(6), mx, y + dp(6), line);
        line.setStrokeWidth(dp(2.7f));
        line.setColor(0xFFFFFFFF);
        c.drawLine(mx, y - dp(7), mx, y + dp(7), line);
        text.setTypeface(medium);
        text.setTextSize(dp(18));
        text.setColor(v.same() ? MainActivity.TEXT : v.diff < 0 ? GOOD : WORSE);
        c.drawText(signed(v), mx, dp(26), text);
    }
}
