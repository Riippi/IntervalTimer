package org.leeko.intervaltimer.view;

import android.content.Context;
import android.graphics.Canvas;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.TextPaint;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.ViewGroup;

import androidx.appcompat.widget.AppCompatTextView;

/**
 * A single-line TextView that picks the largest text size that fits its own box, so the
 * timer digits are as big as the screen allows on any phone or tablet.
 * <p>
 * The size is worked out from a template where every digit is a 0. With tabular figures
 * (all digits the same width) the size therefore stays still while the digits tick, and
 * only changes when the text gets longer or shorter (for example 10:00 to 9:59). A single
 * digit counts as two, so 10 to 9 does not make the last seconds jump in size.
 * Spans that change the size or font of a part of the text are measured too.
 * Give it a fixed width in the layout (match_parent or a weight). With a wrap_content width
 * it is as wide as its text, and only shrinks when the parent has no more room to give.
 */
public class FitTextView extends AppCompatTextView {

    // In dp, not sp: with a large system text size an sp minimum grows too, and the text
    // could then no longer shrink enough to fit (RESTART in the landscape pill at 200 %).
    private static final float MIN_SIZE_DP = 12f;

    private float maxSizePx;
    private boolean fitHeight = true;
    private float heightFactor = 1f;

    public FitTextView(Context context) {
        this(context, null);
    }

    public FitTextView(Context context, AttributeSet attrs) {
        this(context, attrs, android.R.attr.textViewStyle);
    }

    public FitTextView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        maxSizePx = getTextSize();
        setSingleLine(true);
        setIncludeFontPadding(false);
    }

    /** The largest size to ever use, in pixels. Defaults to the textSize set in the layout. */
    public void setMaxTextSizePx(float px) {
        maxSizePx = px;
        refit();
        if (wrapsWidth()) {
            requestLayout();   // the size is picked while measuring
        }
    }

    float getMaxTextSizePx() {
        return maxSizePx;
    }

    /**
     * How much of the font's full line height has to fit inside the view. Digits have no
     * descenders, so a value below 1 lets them grow bigger. The line may then be taller than
     * the view; it is still drawn centered, see {@link #onDraw}.
     */
    public void setHeightFactor(float factor) {
        this.heightFactor = factor;
        refit();
    }

    /** Also keep the text inside the view's height (on by default). */
    public void setFitHeight(boolean fitHeight) {
        this.fitHeight = fitHeight;
        refit();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        refit();
    }

    @Override
    protected void onTextChanged(CharSequence text, int start, int lengthBefore, int lengthAfter) {
        super.onTextChanged(text, start, lengthBefore, lengthAfter);
        refit();
    }

    /**
     * TextView top-aligns (and clips) a line that is taller than the view. With a height
     * factor below 1 the digits themselves still fit, so draw that line centered instead.
     */
    @Override
    protected void onDraw(Canvas canvas) {
        Layout layout = getLayout();
        int available = getHeight() - getPaddingTop() - getPaddingBottom();
        if (layout == null || layout.getHeight() <= available) {
            super.onDraw(canvas);
            return;
        }
        getPaint().setColor(getCurrentTextColor());
        canvas.save();
        canvas.translate(getCompoundPaddingLeft(),
                getPaddingTop() + (available - layout.getHeight()) / 2f);
        layout.draw(canvas);
        canvas.restore();
    }

    private boolean wrapsWidth() {
        return getLayoutParams() != null
                && getLayoutParams().width == ViewGroup.LayoutParams.WRAP_CONTENT;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (wrapsWidth() && MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            // The current width only says how wide the previous text was; the limit is here.
            fitInto(MeasureSpec.getSize(widthMeasureSpec) - getPaddingLeft() - getPaddingRight(), false);
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    private void refit() {
        if (!wrapsWidth()) {
            fitInto(getWidth() - getPaddingLeft() - getPaddingRight(), fitHeight);
        }
    }

    private void fitInto(int availableWidth, boolean fitHeight) {
        int availableHeight = getHeight() - getPaddingTop() - getPaddingBottom();
        CharSequence text = getText();
        if (availableWidth <= 0 || text == null || text.length() == 0) {
            return;
        }
        if (fitHeight && availableHeight <= 0) {
            return;
        }

        SpannableStringBuilder template = new SpannableStringBuilder(text);
        for (int i = 0; i < template.length(); i++) {
            char c = template.charAt(i);
            if (c > '0' && c <= '9') {
                template.replace(i, i + 1, "0");
            }
        }
        if (template.length() == 1 && template.charAt(0) == '0') {
            template.append('0');
        }
        TextPaint paint = new TextPaint(getPaint());
        float minPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, MIN_SIZE_DP,
                getResources().getDisplayMetrics());

        float low = minPx;
        float high = Math.max(minPx, maxSizePx);
        for (int i = 0; i < 12; i++) {
            float mid = (low + high) / 2f;
            paint.setTextSize(mid);
            boolean fits = Layout.getDesiredWidth(template, paint) <= availableWidth;
            if (fits && fitHeight) {
                TextPaint.FontMetrics fm = paint.getFontMetrics();
                fits = (fm.descent - fm.ascent) * heightFactor <= availableHeight;
            }
            if (fits) {
                low = mid;
            } else {
                high = mid;
            }
        }

        if (Math.abs(getTextSize() - low) > 0.5f) {
            setTextSize(TypedValue.COMPLEX_UNIT_PX, low);
        }
    }
}
