package com.thatboringcoder.twosync.ui;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

/** A 288 x 72 illustration. Retain one instance per canvas to reuse its drawing tools. */
public final class PaperRoute {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private static final int INK = 0xff272320;
    private static final int PAPER = 0xfffff3da;

    private void fill(int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
    }

    private void line(Canvas c, int color, float weight, float x, float y, float u, float v) {
        paint.setColor(color);
        paint.setStrokeWidth(weight);
        paint.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(x, y, u, v, paint);
    }

    private void triangle(Canvas c, int color, float x, float y, float u, float v, float a, float b) {
        path.rewind();
        path.moveTo(x, y);
        path.lineTo(u, v);
        path.lineTo(a, b);
        path.close();
        fill(color);
        c.drawPath(path, paint);
    }

    private static float arch(float t) {
        return 44 - 26 * (4 * t * (1 - t));
    }

    private void face(Canvas c, float look, boolean asleep, float smile) {
        for (int side = -1; side <= 1; side += 2) {
            float x = 6 * side + look;
            if (asleep) {
                line(c, INK, 2, x - 2, 1, x + 2, 1);
            } else if (smile > .36f) {
                line(c, INK, 2, x - 2, 0, x, -2);
                line(c, INK, 2, x, -2, x + 2, 0);
            } else {
                line(c, INK, 3, x, -1.5f, x, 1.5f);
            }
        }
    }

    /** Phase runs from 0 to 1 for one round trip. Joy is a one-shot landing pulse. */
    public void draw(Canvas c, float width, float height, int accent, float phase,
                     boolean moving, boolean paused, boolean error, float joy) {
        final float scale = Math.min(width / 288f, height / 72f);
        if (scale <= 0) return;
        c.save();
        c.translate((width - 288 * scale) / 2, (height - 72 * scale) / 2);
        c.scale(scale, scale);
        boolean reverse = phase >= .5f;
        float t = moving ? (reverse ? 2 - 2 * phase : 2 * phase) : .5f;
        float x = 31 + 226 * t;
        float y = arch(t);
        float lift = moving ? (float) Math.sin(Math.PI * t) : 1;
        float open = moving ? 1 - lift : 0;

        // Small paper perforations leave room around the resting plane.
        fill(paused ? 0xff56524e : 0xff84786b);
        for (int i = 3; i <= 21; i++) {
            float p = i / 24f;
            if (Math.abs(p - t) > .072f) c.drawCircle(31 + 226 * p, arch(p), 1.15f, paint);
        }
        c.save();
        c.translate(31, 45 - 5 * joy);
        c.rotate(-6 * open * (1 - t) - 7 * joy);
        fill(paused ? 0xff726e68 : 0xffbe5f38);
        c.drawRoundRect(-23, -17, -2, -3, 4, 4, paint);
        c.drawRoundRect(-23, -12, 23, 17, 4, 4, paint);
        fill(PAPER);
        c.drawRoundRect(-19, -9 - 8 * open * (1 - t), 19, 7, 2, 2, paint);
        fill(accent);
        c.drawRoundRect(-23, -5 + 3 * open * (1 - t), 23, 17, 4, 4, paint);
        c.translate(0, 6);
        face(c, 2 * t, paused, joy);
        c.restore();

        c.save();
        c.translate(257, 46 - 5 * joy);
        c.scale(1 + .09f * open * t, 1 - .15f * open * t);
        fill(paused ? 0xffbdb9b1 : PAPER);
        c.drawCircle(-13, 2, 12, paint);
        c.drawCircle(0, -4, 15, paint);
        c.drawCircle(14, 3, 11, paint);
        c.drawRoundRect(-13, 0, 14, 14, 2, 2, paint);
        face(c, -2 * (1 - t), paused, joy);
        c.restore();

        if (joy > .01f) {
            for (int side = -1; side <= 1; side += 2) {
                float origin = 144 + side * 108;
                line(c, accent, 2 * joy, origin, 16, origin - side * 2 * joy, 16 - 7 * joy);
                line(c, PAPER, 2 * joy, origin - side * 7, 20,
                        origin - side * (7 + 6 * joy), 20 - 5 * joy);
            }
        }

        c.translate(x, y);
        if (error || paused || joy > .15f) {
            fill(error ? 0xffff998e : paused ? 0xffbdb9b1 : 0xffa8d9ab);
            c.drawCircle(0, 0, 10, paint);
            if (error) {
                line(c, INK, 2, 0, -5, 0, 1);
                line(c, INK, 2, 0, 4, 0, 4.2f);
            } else if (paused) {
                line(c, INK, 2, -2, -3, -2, 3);
                line(c, INK, 2, 2, -3, 2, 3);
            } else {
                line(c, INK, 2, -4, 0, -1, 3);
                line(c, INK, 2, -1, 3, 5, -3);
            }
        } else {
            c.scale(reverse ? -lift : lift, lift);
            float slope = (reverse ? -1 : 1) * (208 * t - 104) / 226;
            c.rotate(moving ? (float) Math.toDegrees(Math.atan(slope)) : -16);
            triangle(c, PAPER, -13, -7, 14, 0, -5, 1);
            triangle(c, 0xffb75f3d, -5, 1, 14, 0, -5, 9);
            triangle(c, accent, -3, 4, 14, 0, -5, 9);
        }
        c.restore();
    }
}
