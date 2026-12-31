package org.leeko.intervaltimer.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import androidx.core.content.ContextCompat;

import org.leeko.intervaltimer.PhasePlan;
import org.leeko.intervaltimer.R;

/**
 * The running timer's progress bar: one rounded segment per phase, as wide as the phase
 * is long. Finished parts are solid black, what is left is only an outline (a translucent
 * fill was 1.4:1 against the phase colors, too faint to see from a distance).
 */
public class SegmentedProgressView extends View {

    private static final float HEIGHT_DP = 12f;
    private static final float GAP_DP = 4f;
    private static final float DENSE_GAP_DP = 3f;
    private static final float MIN_SEGMENT_DP = 12f;   // thinner outlines look like a row of beads
    private static final float OUTLINE_DP = 2f;

    private final Paint outlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF segment = new RectF();
    private final Path clip = new Path();
    private final float density;

    private PhasePlan plan;
    private int elapsedSeconds;

    public SegmentedProgressView(Context context) {
        this(context, null);
    }

    public SegmentedProgressView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = context.getResources().getDisplayMetrics().density;
        outlinePaint.setColor(ContextCompat.getColor(context, R.color.on_phase));
        outlinePaint.setStyle(Paint.Style.STROKE);
        outlinePaint.setStrokeWidth(OUTLINE_DP * density);
        fillPaint.setColor(ContextCompat.getColor(context, R.color.on_phase));
        setContentDescription(context.getString(R.string.cd_workout_progress));
    }

    public void setPlan(PhasePlan plan) {
        this.plan = plan;
        invalidate();
    }

    public void setElapsedSeconds(int seconds) {
        if (seconds == elapsedSeconds) {
            return;
        }
        elapsedSeconds = seconds;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int height = resolveSize((int) (HEIGHT_DP * density), heightMeasureSpec);
        setMeasuredDimension(resolveSize(getSuggestedMinimumWidth(), widthMeasureSpec), height);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (plan == null || plan.count() == 0 || plan.totalSeconds() <= 0) {
            return;
        }

        int count = plan.count();
        float width = getWidth() - getPaddingLeft() - getPaddingRight();
        float minSegment = MIN_SEGMENT_DP * density;
        float left = getPaddingLeft();

        float gap = GAP_DP * density;
        if (minSegment * count + gap * (count - 1) > width) {
            gap = DENSE_GAP_DP * density;
        }
        if (minSegment * count + gap * (count - 1) > width) {
            // Too many phases to tell apart (over 12 rounds or so on a phone): one plain bar.
            drawSegment(canvas, left, width,
                    Math.min(1f, elapsedSeconds / (float) plan.totalSeconds()));
            return;
        }

        float[] widths = plan.segmentWidths(width - gap * (count - 1), minSegment);
        for (int i = 0; i < count; i++) {
            drawSegment(canvas, left, widths[i], plan.fill(i, elapsedSeconds));
            left += widths[i] + gap;
        }
    }

    private void drawSegment(Canvas canvas, float left, float width, float fill) {
        float top = getPaddingTop();
        float bottom = getHeight() - getPaddingBottom();
        float radius = Math.min(width, bottom - top) / 2f;

        if (fill > 0f) {
            segment.set(left, top, left + width, bottom);
            canvas.save();
            clip.reset();
            clip.addRoundRect(segment, radius, radius, Path.Direction.CW);
            canvas.clipPath(clip);
            canvas.drawRect(left, top, left + width * fill, bottom, fillPaint);
            canvas.restore();
        }
        // A stroke is centered on its path, so pull the path in by half of it.
        float inset = outlinePaint.getStrokeWidth() / 2f;
        segment.set(left + inset, top + inset, left + width - inset, bottom - inset);
        canvas.drawRoundRect(segment, radius - inset, radius - inset, outlinePaint);
    }
}
