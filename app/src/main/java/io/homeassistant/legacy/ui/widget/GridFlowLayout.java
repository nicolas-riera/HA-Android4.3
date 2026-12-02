package io.homeassistant.legacy.ui.widget;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/**
 * Lays children out in rows of {@code columns} grid columns (12 for sections views). Each child declares its
 * span; a child that does not fit on the current row starts a new one. A row is as tall as its tallest child
 * and every child of the row is stretched to it, like the CSS grid of sections.
 */
public final class GridFlowLayout extends ViewGroup {
    private final int columns;
    private final int gap;
    private int[] rowOf = new int[0];
    private int[] colOf = new int[0];
    private int[] rowHeights = new int[1];
    private int[] rowTops = new int[1];

    public static final class LayoutParams extends ViewGroup.LayoutParams {
        public int span;

        public LayoutParams(int span) {
            super(MATCH_PARENT, WRAP_CONTENT);
            this.span = span;
        }
    }

    public GridFlowLayout(Context c, int columns, int gap) {
        super(c);
        this.columns = columns;
        this.gap = gap;
    }

    private int span(View v) {
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        int s = lp instanceof LayoutParams ? ((LayoutParams) lp).span : columns;
        return Math.max(1, Math.min(columns, s));
    }

    private int cellWidth(int width, int span) {
        float colW = (width - gap * (columns - 1)) / (float) columns;
        return Math.round(colW * span + gap * (span - 1));
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int width = MeasureSpec.getSize(wSpec);
        int inner = width - getPaddingLeft() - getPaddingRight();
        int n = getChildCount();
        if (rowOf.length < n) {
            rowOf = new int[n];
            colOf = new int[n];
            rowHeights = new int[n + 1];
            rowTops = new int[n + 1];
        }
        int row = 0, col = 0, rowH = 0;
        boolean any = false;
        for (int i = 0; i < n; i++) {
            View c = getChildAt(i);
            if (c.getVisibility() == GONE) {
                rowOf[i] = -1;
                continue;
            }
            int s = span(c);
            if (col + s > columns) {
                rowHeights[row] = rowH;
                row++;
                col = 0;
                rowH = 0;
            }
            c.measure(MeasureSpec.makeMeasureSpec(cellWidth(inner, s), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            rowOf[i] = row;
            colOf[i] = col;
            rowH = Math.max(rowH, c.getMeasuredHeight());
            col += s;
            any = true;
        }
        rowHeights[row] = rowH;
        int rows = any ? row + 1 : 0;
        int y = 0;
        for (int r = 0; r < rows; r++) {
            rowTops[r] = y;
            y += rowHeights[r] + (r < rows - 1 ? gap : 0);
        }
        // Stretch children to their row height.
        for (int i = 0; i < n; i++) {
            if (rowOf[i] < 0) continue;
            View c = getChildAt(i);
            int h = rowHeights[rowOf[i]];
            if (c.getMeasuredHeight() != h) {
                c.measure(MeasureSpec.makeMeasureSpec(c.getMeasuredWidth(), MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
            }
        }
        setMeasuredDimension(width, y + getPaddingTop() + getPaddingBottom());
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int inner = r - l - getPaddingLeft() - getPaddingRight();
        float colW = (inner - gap * (columns - 1)) / (float) columns;
        for (int i = 0; i < getChildCount() && i < rowOf.length; i++) {
            if (rowOf[i] < 0) continue;
            View c = getChildAt(i);
            int x = getPaddingLeft() + Math.round(colOf[i] * (colW + gap));
            int y = getPaddingTop() + rowTops[rowOf[i]];
            c.layout(x, y, x + c.getMeasuredWidth(), y + c.getMeasuredHeight());
        }
    }
}
