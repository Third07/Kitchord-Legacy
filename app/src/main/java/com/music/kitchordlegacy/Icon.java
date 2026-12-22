package com.music.kitchordlegacy;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** Icons drawn in code on a 24x24 grid: sharp on any screen and no image files to load. */
final class Icon extends Drawable {
    static final int PLAY = 0, PAUSE = 1, NEXT = 2, PREV = 3, HEART = 4, HEART_FILLED = 5,
            MORE = 6, DOWN = 7, SHUFFLE = 8, REPEAT = 9, REPEAT_ONE = 10, QUEUE = 11, SAVE = 12, NOTE = 13,
            SEARCH = 14, FILL = 15, PLUS = 16, TIMER = 17, LIST = 18, HISTORY = 19, GEAR = 20;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final int type;
    private final float scale; // part of the bounds the icon fills

    Icon(int type, int color, float scale) {
        this.type = type;
        this.scale = scale;
        paint.setColor(color);
    }

    @Override public void draw(Canvas c) {
        float size = Math.min(getBounds().width(), getBounds().height()) * scale;
        c.save();
        c.translate(getBounds().exactCenterX() - size / 2, getBounds().exactCenterY() - size / 2);
        c.scale(size / 24, size / 24);
        path.reset();
        paint.setStyle(Paint.Style.FILL);
        switch (type) {
            case PLAY: triangle(c, 7, 4, 20, 12, 7, 20); break;
            case PAUSE: c.drawRect(6, 4, 10, 20, paint); c.drawRect(14, 4, 18, 20, paint); break;
            case NEXT: triangle(c, 5, 5, 15, 12, 5, 19); c.drawRect(16, 5, 19, 19, paint); break;
            case PREV: triangle(c, 19, 5, 9, 12, 19, 19); c.drawRect(5, 5, 8, 19, paint); break;
            case HEART:
            case HEART_FILLED:
                if (type == HEART) stroke();
                path.moveTo(12, 20);
                path.cubicTo(-4, 10, 5, -1, 12, 7);
                path.cubicTo(19, -1, 28, 10, 12, 20);
                c.drawPath(path, paint);
                break;
            case MORE: for (int y = 5; y <= 19; y += 7) c.drawCircle(12, y, 2, paint); break;
            case DOWN: stroke(); line(c, 5, 9, 12, 16, 19, 9); break;
            case SHUFFLE:
                stroke();
                line(c, 3, 7, 7, 7, 15, 17, 20, 17);
                line(c, 3, 17, 7, 17, 15, 7, 20, 7);
                line(c, 17, 4, 20, 7, 17, 10);
                line(c, 17, 14, 20, 17, 17, 20);
                break;
            case REPEAT:
            case REPEAT_ONE:
                stroke();
                line(c, 4, 12, 4, 7, 19, 7);
                line(c, 16, 4, 19, 7, 16, 10);
                line(c, 20, 12, 20, 17, 5, 17);
                line(c, 8, 14, 5, 17, 8, 20);
                if (type == REPEAT_ONE) line(c, 11, 11, 12.5f, 10, 12.5f, 14.5f);
                break;
            case QUEUE:
                stroke();
                line(c, 3, 6, 17, 6);
                line(c, 3, 11, 17, 11);
                line(c, 3, 16, 11, 16);
                paint.setStyle(Paint.Style.FILL);
                triangle(c, 15, 13, 21, 17, 15, 21);
                break;
            case SAVE: stroke(); line(c, 12, 3, 12, 15); line(c, 7, 10, 12, 15, 17, 10); line(c, 4, 20, 20, 20); break;
            case NOTE:
                c.drawOval(new RectF(5, 14, 13, 21), paint);
                c.drawRect(11, 3, 13, 18, paint);
                c.drawRect(11, 3, 19, 7, paint);
                break;
            case SEARCH: stroke(); c.drawCircle(10, 10, 6, paint); line(c, 15, 15, 20, 20); break;
            case FILL: stroke(); line(c, 17, 17, 7, 7); line(c, 7, 15, 7, 7, 15, 7); break;
            case PLUS: stroke(); line(c, 12, 5, 12, 19); line(c, 5, 12, 19, 12); break;
            case TIMER: stroke(); c.drawCircle(12, 13, 8, paint); line(c, 12, 9, 12, 13, 15, 15); line(c, 9, 2, 15, 2); break;
            case LIST:
                stroke();
                line(c, 4, 6, 20, 6); line(c, 4, 12, 14, 12); line(c, 4, 18, 14, 18); line(c, 18, 11, 18, 19); line(c, 15, 16, 18, 19, 21, 16);
                break;
            case GEAR:
                stroke();
                c.drawCircle(12, 12, 3, paint);
                c.drawCircle(12, 12, 7, paint);
                for (int i = 0; i < 8; i++) {
                    double angle = i * Math.PI / 4;
                    line(c, 12 + 7 * (float) Math.cos(angle), 12 + 7 * (float) Math.sin(angle),
                            12 + 10 * (float) Math.cos(angle), 12 + 10 * (float) Math.sin(angle));
                }
                break;
            case HISTORY: stroke(); c.drawCircle(12, 12, 8, paint); line(c, 12, 8, 12, 12, 15, 14); break;
        }
        c.restore();
    }

    private void stroke() {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
    }

    private void line(Canvas c, float... xy) {
        path.reset();
        path.moveTo(xy[0], xy[1]);
        for (int i = 2; i < xy.length; i += 2) path.lineTo(xy[i], xy[i + 1]);
        c.drawPath(path, paint);
    }

    private void triangle(Canvas c, float x1, float y1, float x2, float y2, float x3, float y3) {
        path.reset();
        path.moveTo(x1, y1);
        path.lineTo(x2, y2);
        path.lineTo(x3, y3);
        path.close();
        c.drawPath(path, paint);
    }

    @Override public void setAlpha(int a) { paint.setAlpha(a); }
    @Override public void setColorFilter(ColorFilter f) { paint.setColorFilter(f); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
