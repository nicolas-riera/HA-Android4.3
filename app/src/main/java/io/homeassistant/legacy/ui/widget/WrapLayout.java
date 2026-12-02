package io.homeassistant.legacy.ui.widget;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/** Flows children left to right and wraps them to new lines; lines are centered (badges, chips). */
public final class WrapLayout extends ViewGroup {
    private final int hGap, vGap;
    private boolean center = true;

    public WrapLayout(Context c, int hGap, int vGap) {
        super(c);
        this.hGap = hGap;
        this.vGap = vGap;
    }

    public void setCenter(boolean center) {
        this.center = center;
        requestLayout();
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int width = MeasureSpec.getSize(wSpec);
        int inner = width - getPaddingLeft() - getPaddingRight();
        int x = 0, y = 0, lineH = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View c = getChildAt(i);
            if (c.getVisibility() == GONE) continue;
            c.measure(MeasureSpec.makeMeasureSpec(inner, MeasureSpec.AT_MOST),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            int w = c.getMeasuredWidth();
            if (x > 0 && x + w > inner) {
                y += lineH + vGap;
                x = 0;
                lineH = 0;
            }
            x += w + hGap;
            lineH = Math.max(lineH, c.getMeasuredHeight());
        }
        setMeasuredDimension(width, y + lineH + getPaddingTop() + getPaddingBottom());
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int inner = r - l - getPaddingLeft() - getPaddingRight();
        int n = getChildCount();
        int start = 0;
        int y = getPaddingTop();
        while (start < n) {
            // Find the children of this line.
            int x = 0, lineH = 0, end = start;
            while (end < n) {
                View c = getChildAt(end);
                if (c.getVisibility() == GONE) {
                    end++;
                    continue;
                }
                int w = c.getMeasuredWidth();
                if (x > 0 && x + w > inner) break;
                x += w + hGap;
                lineH = Math.max(lineH, c.getMeasuredHeight());
                end++;
            }
            int used = Math.max(0, x - hGap);
            int cx = getPaddingLeft() + (center ? (inner - used) / 2 : 0);
            for (int i = start; i < end; i++) {
                View c = getChildAt(i);
                if (c.getVisibility() == GONE) continue;
                int cy = y + (lineH - c.getMeasuredHeight()) / 2;
                c.layout(cx, cy, cx + c.getMeasuredWidth(), cy + c.getMeasuredHeight());
                cx += c.getMeasuredWidth() + hGap;
            }
            y += lineH + vGap;
            if (end == start) end++;
            start = end;
        }
    }
}
