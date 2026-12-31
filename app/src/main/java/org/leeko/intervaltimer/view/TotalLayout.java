package org.leeko.intervaltimer.view;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

/**
 * The total time on the workout card with its caption ("total", "until you stop"): exactly
 * two children, a {@link FitTextView} and a TextView. The caption always gets the room it
 * needs on one line and the total shrinks a little to make space. When the total would have
 * to shrink too much (a narrow screen, a long caption, a large system text size) the caption
 * goes under it instead.
 */
public class TotalLayout extends ViewGroup {

    /** The total may shrink to this share of its full size before the caption moves below. */
    private static final float MIN_SHARE = 0.8f;
    private static final int GAP_DP = 10;

    private final int gap;
    private boolean stacked;

    public TotalLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        gap = Math.round(GAP_DP * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        FitTextView total = (FitTextView) getChildAt(0);
        View caption = getChildAt(1);
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int anyHeight = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);

        caption.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST), anyHeight);
        int room = width - gap - caption.getMeasuredWidth();
        stacked = room <= 0;
        if (!stacked) {
            measureTotal(total, room);
            stacked = total.getTextSize() < MIN_SHARE * total.getMaxTextSizePx();
        }
        int height;
        if (stacked) {
            measureTotal(total, width);
            height = total.getMeasuredHeight() + caption.getMeasuredHeight();
        } else {
            height = Math.max(total.getMeasuredHeight(),
                    captionTop(total, caption) + caption.getMeasuredHeight());
        }
        setMeasuredDimension(width, resolveSize(height, heightMeasureSpec));
    }

    /** The total picks its text size while measuring, so never let it answer from its cache. */
    private static void measureTotal(View total, int maxWidth) {
        total.forceLayout();
        total.measure(MeasureSpec.makeMeasureSpec(maxWidth, MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
    }

    /** Side by side the two share a baseline. */
    private static int captionTop(View total, View caption) {
        return Math.max(0, total.getBaseline() - caption.getBaseline());
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        View total = getChildAt(0);
        View caption = getChildAt(1);
        total.layout(0, 0, total.getMeasuredWidth(), total.getMeasuredHeight());
        int left = stacked ? 0 : total.getMeasuredWidth() + gap;
        int top = stacked ? total.getMeasuredHeight() : captionTop(total, caption);
        caption.layout(left, top, left + caption.getMeasuredWidth(), top + caption.getMeasuredHeight());
    }

    @Override
    public boolean shouldDelayChildPressedState() {
        return false;
    }
}
