package cn.lingxi.companion;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;
import java.util.ArrayList;
import java.util.List;

/**
 * Lightweight native overlay drawn directly over the 30 FPS TextureView camera preview.
 * Renders lavender YOLOX-S bounding boxes, Chinese labels, and live preview FPS / inference stats.
 */
final class VisionOverlayView extends View {
    private final Paint boxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tagBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tagTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF tmpRect = new RectF();

    private volatile List<YoloDetector.Detection> detections = new ArrayList<>();
    private volatile String statsBadge = "";
    private volatile long lastDetTimeMs = 0L;

    VisionOverlayView(Context context) {
        super(context);
        float d = context.getResources().getDisplayMetrics().density;
        boxPaint.setStyle(Paint.Style.STROKE);
        boxPaint.setStrokeWidth(2.2f * d);
        boxPaint.setColor(0xffb99df2);

        tagBgPaint.setStyle(Paint.Style.FILL);
        tagBgPaint.setColor(0xd814141a);

        tagTextPaint.setColor(0xfff5f0eb);
        tagTextPaint.setTextSize(11f * d);

        badgeBgPaint.setStyle(Paint.Style.FILL);
        badgeBgPaint.setColor(0xc814141a);

        badgeTextPaint.setColor(0xffd8c6fa);
        badgeTextPaint.setTextSize(10f * d);
    }

    void updateDetections(List<YoloDetector.Detection> items, String badge) {
        this.detections = items == null ? new ArrayList<>() : new ArrayList<>(items);
        this.statsBadge = badge == null ? "" : badge;
        this.lastDetTimeMs = SystemClock.elapsedRealtime();
        postInvalidate();
    }

    void updateBadgeOnly(String badge) {
        this.statsBadge = badge == null ? "" : badge;
        postInvalidate();
    }

    void clear() {
        this.detections = new ArrayList<>();
        this.statsBadge = "";
        postInvalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        if (w < 2 || h < 2) return;
        float d = getResources().getDisplayMetrics().density;

        List<YoloDetector.Detection> list = detections;
        // Fade out stale boxes only if no detection for > 2.5s
        if (list != null && !list.isEmpty() && SystemClock.elapsedRealtime() - lastDetTimeMs < 2500L) {
            float r = 6f * d;
            float padX = 5f * d;
            float tagH = 17f * d;
            for (YoloDetector.Detection det : list) {
                float x1 = det.x1 * w;
                float y1 = det.y1 * h;
                float x2 = det.x2 * w;
                float y2 = det.y2 * h;
                tmpRect.set(x1, y1, x2, y2);
                canvas.drawRoundRect(tmpRect, r, r, boxPaint);

                String label = det.zh + " " + Math.round(det.score * 100f) + "%";
                float tw = tagTextPaint.measureText(label) + padX * 2f;
                float ty = Math.max(0f, y1 - tagH - 2f * d);
                float tx = Math.min(Math.max(0f, x1), Math.max(0f, w - tw));
                tmpRect.set(tx, ty, tx + tw, ty + tagH);
                canvas.drawRoundRect(tmpRect, 4f * d, 4f * d, tagBgPaint);
                canvas.drawText(label, tx + padX, ty + tagH - 4.5f * d, tagTextPaint);
            }
        }

        String badge = statsBadge;
        if (badge != null && !badge.isEmpty()) {
            float padX = 7f * d;
            float bh = 18f * d;
            float bw = badgeTextPaint.measureText(badge) + padX * 2f;
            float bx = Math.max(6f * d, w - bw - 6f * d);
            float by = Math.max(6f * d, h - bh - 6f * d);
            tmpRect.set(bx, by, bx + bw, by + bh);
            canvas.drawRoundRect(tmpRect, 9f * d, 9f * d, badgeBgPaint);
            canvas.drawText(badge, bx + padX, by + bh - 5f * d, badgeTextPaint);
        }
    }
}
