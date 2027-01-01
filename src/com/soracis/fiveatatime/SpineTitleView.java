package com.soracis.fiveatatime;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.View;

/**
 * Vertical spine title, drawn manually on canvas.
 *
 * Why not a rotated TextView: a rotated TextView is laid out horizontally
 * wider than its (narrow) parent, so the parent clips its layout bounds
 * before rotation is applied — titles lost their START ("…liens Versus
 * Preda.") in v1.3 landscape screenshots. Drawing directly lets us
 * ellipsize to the spine's real height with the ellipsis at the END and
 * the beginning of the title always visible.
 *
 * Reading direction matches the old design: rotate -90°, text reads
 * bottom-to-top.
 */
final class SpineTitleView extends View {
    private final String title;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    SpineTitleView(Context context, String title, int color, float textSizePx) {
        super(context);
        this.title = title == null ? "" : title;
        paint.setColor(color);
        paint.setTextSize(textSizePx);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextAlign(Paint.Align.CENTER);
        setContentDescription(this.title);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0 || title.isEmpty()) return;
        float pad = h * 0.04f;
        float avail = Math.max(0, h - pad * 2);
        CharSequence shown = TextUtils.ellipsize(
            title, new android.text.TextPaint(paint), avail,
            TextUtils.TruncateAt.END);
        canvas.save();
        canvas.translate(w / 2f, h / 2f);
        canvas.rotate(-90f);
        Paint.FontMetrics fm = paint.getFontMetrics();
        float baseline = -(fm.ascent + fm.descent) / 2f;
        canvas.drawText(shown.toString(), 0, baseline, paint);
        canvas.restore();
    }
}
