package org.leeko.intervaltimer.view;

import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewOutlineProvider;

import androidx.annotation.NonNull;
import androidx.preference.PreferenceGroup;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

/**
 * Draws each group of the settings list as one rounded card, with the group's title above it.
 * The groups are read once, so add this after the last setting was added or removed.
 */
public class SettingsCards extends RecyclerView.ItemDecoration
        implements RecyclerView.OnChildAttachStateChangeListener {

    private static final int TITLE = 0;
    private static final int ROW = 1;
    private static final int FIRST = 2;
    private static final int LAST = 4;

    private final RecyclerView list;
    private final List<Integer> kinds = new ArrayList<>();   // one per list position
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int radius;
    private final int gap;

    public SettingsCards(RecyclerView list, PreferenceGroup screen, int color, int radius, int gap) {
        this.list = list;
        this.radius = radius;
        this.gap = gap;
        paint.setColor(color);
        for (int i = 0; i < screen.getPreferenceCount(); i++) {
            int rows = ((PreferenceGroup) screen.getPreference(i)).getPreferenceCount();
            kinds.add(TITLE);
            for (int row = 0; row < rows; row++) {
                kinds.add(ROW | (row == 0 ? FIRST : 0) | (row == rows - 1 ? LAST : 0));
            }
        }
    }

    private int kindOf(View child) {
        int position = list.getChildAdapterPosition(child);
        return position >= 0 && position < kinds.size() ? kinds.get(position) : TITLE;
    }

    @Override
    public void getItemOffsets(@NonNull Rect outRect, @NonNull View view, @NonNull RecyclerView parent,
                               @NonNull RecyclerView.State state) {
        boolean laterTitle = kindOf(view) == TITLE && parent.getChildAdapterPosition(view) > 0;
        outRect.set(0, laterTitle ? gap : 0, 0, 0);
    }

    @Override
    public void onDraw(@NonNull Canvas canvas, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            int kind = kindOf(child);
            if (kind == TITLE) {
                continue;
            }
            // A corner that is not rounded is pushed outside the row and clipped away.
            canvas.save();
            canvas.clipRect(child.getLeft(), child.getTop(), child.getRight(), child.getBottom());
            canvas.drawRoundRect(child.getLeft(), top(kind, child.getTop()), child.getRight(),
                    bottom(kind, child.getBottom()), radius, radius, paint);
            canvas.restore();
        }
    }

    private int top(int kind, int top) {
        return (kind & FIRST) != 0 ? top : top - 2 * radius;
    }

    private int bottom(int kind, int bottom) {
        return (kind & LAST) != 0 ? bottom : bottom + 2 * radius;
    }

    /** Keeps the touch highlight of a card's first and last row inside the rounded corners. */
    @Override
    public void onChildViewAttachedToWindow(@NonNull View view) {
        final int kind = kindOf(view);
        view.setClipToOutline(kind != TITLE);
        view.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View row, Outline outline) {
                outline.setRoundRect(0, top(kind, 0), row.getWidth(), bottom(kind, row.getHeight()), radius);
            }
        });
    }

    @Override
    public void onChildViewDetachedFromWindow(@NonNull View view) {
    }
}
