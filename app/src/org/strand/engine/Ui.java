// SPDX-License-Identifier: Apache-2.0
package org.strand.engine;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Material 3 Expressive building blocks on plain framework views: Google Sans
 * Flex type, the system's dynamic color roles, shapes that morph when pressed
 * or selected, springs, a large title that collapses into a top bar, and
 * segmented row groups like Android 16 Settings.
 */
public final class Ui {
    private Ui() {}

    // Shape scale (dp)
    static final float CORNER_S = 8, CORNER_M = 16, CORNER_L = 20, CORNER_XL = 28,
            CORNER_XXL = 40, CORNER_INNER = 4;

    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics()));
    }

    public static int color(Context c, int res) {
        return Theme.color(c, res);
    }

    /** Text at a weight: 600+ reads as a label, 500 as a title, below as body. */
    public static Typeface font(int weight) {
        if (weight >= 600) return Type.label();
        if (weight >= 500) return Type.title();
        return Type.body();
    }

    public static TextView text(Context c, String s, float sp, int colorRes) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(Theme.color(c, colorRes));
        t.setTypeface(Type.body());
        return t;
    }

    public static TextView text(Context c, String s, float sp, int colorRes, int weight) {
        TextView t = text(c, s, sp, colorRes);
        t.setTypeface(font(weight));
        return t;
    }

    /** Headline text in the rounded display style. */
    public static TextView headline(Context c, String s, float sp, int colorRes) {
        TextView t = text(c, s, sp, colorRes);
        t.setTypeface(Type.headline());
        t.setIncludeFontPadding(false);
        return t;
    }

    /** A plain rounded shape (no state). */
    public static GradientDrawable rounded(Context c, int colorRes, float radiusDp) {
        return new Shape(Theme.color(c, colorRes), dp(c, radiusDp));
    }

    /** A rounded shape that squishes a little while pressed. */
    public static Shape morph(Context c, int colorRes, float radiusDp, float pressedDp) {
        return new Shape(Theme.color(c, colorRes), dp(c, radiusDp)).pressed(dp(c, pressedDp));
    }

    public static Drawable ripple(Context c, Drawable content) {
        return new RippleDrawable(ColorStateList.valueOf(
                (Theme.color(c, R.color.text) & 0x00ffffff) | 0x1f000000), content, null);
    }

    /**
     * Scrolling page with a large rounded title (and optional subtitle) over
     * expressive shapes; the title collapses into a top bar as the page
     * scrolls. Returns the column to fill.
     */
    public static LinearLayout page(Activity a, String title, String subtitle) {
        FrameLayout root = new FrameLayout(a);
        root.setBackgroundColor(Theme.color(a, R.color.bg));
        root.setFitsSystemWindows(true);

        ScrollView scroll = new ScrollView(a);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        int side = dp(a, 16);
        col.setPadding(side, dp(a, 24), side, dp(a, 48));
        scroll.addView(col);
        root.addView(scroll);

        // Header: rounded display title, expressive shapes turning at the top right
        FrameLayout header = new FrameLayout(a);
        header.setMinimumHeight(dp(a, 168));
        header.addView(Decor.header(a), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout titles = new LinearLayout(a);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setGravity(Gravity.BOTTOM);
        TextView big = text(a, title, 48, R.color.text);
        big.setTypeface(Type.display());
        big.setIncludeFontPadding(false);
        big.setLetterSpacing(-0.01f);
        TextView sub = null;
        if (subtitle != null) {
            big.setPadding(dp(a, 8), dp(a, 56), dp(a, 16), 0);
            titles.addView(big);
            sub = text(a, subtitle, 17, R.color.text_dim);
            sub.setPadding(dp(a, 10), dp(a, 10), dp(a, 24), dp(a, 20));
            titles.addView(sub);
        } else {
            big.setPadding(dp(a, 8), dp(a, 56), dp(a, 16), dp(a, 20));
            titles.addView(big);
        }
        header.addView(titles, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM));
        col.addView(header);
        col.setTag(sub); // the subtitle, for screens that update it

        // Top bar: the small title fades in as the big one scrolls away
        TextView bar = text(a, title, 22, R.color.text);
        bar.setTypeface(Type.headline());
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(a, 24), 0, dp(a, 24), 0);
        bar.setBackgroundColor(Theme.color(a, R.color.surface_container));
        bar.setAlpha(0f);
        root.addView(bar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 64)));
        final TextView subtitleView = sub;
        scroll.setOnScrollChangeListener((v, x, y, ox, oy) -> {
            float f = Math.max(0f, Math.min(1f, (y - dp(a, 56)) / (float) dp(a, 48)));
            bar.setAlpha(f);
            big.setAlpha(1f - f);
            big.setTranslationY(y * 0.3f);
            if (subtitleView != null) {
                subtitleView.setAlpha(1f - f);
                subtitleView.setTranslationY(y * 0.3f);
            }
        });

        a.setContentView(root);
        return col;
    }

    public static TextView section(Context c, String s) {
        TextView t = text(c, s, 15, R.color.accent);
        t.setTypeface(Type.label());
        t.setPadding(dp(c, 18), dp(c, 32), 0, dp(c, 12));
        return t;
    }

    /** A standalone rounded card (title and optional summary). */
    public static LinearLayout card(Context c, String title, String summary) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(ripple(c, morph(c, R.color.surface, CORNER_XL, CORNER_L)));
        int p = dp(c, 22);
        card.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(c, 8);
        card.setLayoutParams(lp);
        TextView t = text(c, title, 20, R.color.text);
        t.setTypeface(Type.title());
        card.addView(t);
        if (summary != null) {
            TextView s = text(c, summary, 15, R.color.text_dim);
            s.setPadding(0, dp(c, 6), 0, 0);
            s.setLineSpacing(0, 1.15f);
            card.addView(s);
        }
        return card;
    }

    /** Icon in a tonal circle (M3 list leading element). */
    public static ImageView badge(Context c, int icon, int bgRes, int fgRes, float sizeDp) {
        ImageView v = new ImageView(c);
        v.setImageResource(icon);
        v.setImageTintList(ColorStateList.valueOf(Theme.color(c, fgRes)));
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(Theme.color(c, bgRes));
        v.setBackground(g);
        int pad = dp(c, sizeDp * 0.26f);
        v.setPadding(pad, pad, pad, pad);
        int s = dp(c, sizeDp);
        v.setLayoutParams(new LinearLayout.LayoutParams(s, s));
        return v;
    }

    /**
     * Segmented group: each row is its own card, 2dp apart; the first and last
     * get large outer corners, the rest small ones (Android 16 Settings).
     * Rows morph to evenly rounded corners while pressed.
     */
    public static final class Group extends LinearLayout {
        public Group(Context c) {
            super(c);
            setOrientation(VERTICAL);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(c, 8);
            setLayoutParams(lp);
        }

        @Override
        public void addView(View child, int index, ViewGroup.LayoutParams params) {
            super.addView(child, index, params);
            restyle();
        }

        public void restyle() {
            Context c = getContext();
            float big = dp(c, CORNER_XL), small = dp(c, CORNER_INNER);
            int n = getChildCount(), shown = 0;
            for (int i = 0; i < n; i++) if (getChildAt(i).getVisibility() != GONE) shown++;
            int k = 0;
            for (int i = 0; i < n; i++) {
                View v = getChildAt(i);
                if (v.getVisibility() == GONE) continue;
                float top = k == 0 ? big : small, bottom = k == shown - 1 ? big : small;
                Shape g = new Shape(Theme.color(c, R.color.surface), top, top, bottom, bottom);
                if (v.isClickable()) g.pressed(dp(c, CORNER_L));
                v.setBackground(v.isClickable() ? ripple(c, g) : g);
                LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) v.getLayoutParams();
                lp.topMargin = k == 0 ? 0 : dp(c, 2);
                v.setLayoutParams(lp);
                k++;
            }
        }
    }

    /**
     * A list row: tonal icon badge, title, summary, and a trailing view
     * (switch, value) or a chevron when it opens something.
     */
    public static LinearLayout row(Context c, int icon, String title, String summary,
            View trailing, View.OnClickListener click) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(c, 76));
        r.setPadding(dp(c, 18), dp(c, 14), dp(c, 18), dp(c, 14));
        r.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (icon != 0) {
            ImageView b = badge(c, icon, R.color.secondary_container,
                    R.color.on_secondary_container, 44);
            ((LinearLayout.LayoutParams) b.getLayoutParams()).setMarginEnd(dp(c, 18));
            r.addView(b);
        }
        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = text(c, title, 18, R.color.text);
        t.setTypeface(Type.title());
        texts.addView(t);
        if (summary != null) {
            TextView s = text(c, summary, 15, R.color.text_dim);
            s.setPadding(0, dp(c, 3), 0, 0);
            texts.addView(s);
        }
        r.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (trailing == null && click != null) {
            ImageView chev = new ImageView(c);
            chev.setImageResource(R.drawable.ic_chevron);
            chev.setImageTintList(ColorStateList.valueOf(Theme.color(c, R.color.text_dim)));
            trailing = chev;
        }
        if (trailing != null) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginStart(dp(c, 12));
            r.addView(trailing, lp);
        }
        if (click != null) {
            r.setClickable(true);
            r.setOnClickListener(click);
        } else if (trailing instanceof android.widget.CompoundButton) {
            // The whole row toggles the switch
            android.widget.CompoundButton cb = (android.widget.CompoundButton) trailing;
            r.setClickable(true);
            r.setOnClickListener(v -> cb.performClick());
        }
        return r;
    }

    /** Material 3 switch. */
    public static M3Switch toggle(Context c, boolean on) {
        M3Switch s = new M3Switch(c);
        s.setChecked(on);
        return s;
    }

    /** Filled button: a pill that squishes while pressed. */
    public static TextView button(Context c, String label, View.OnClickListener l) {
        return pill(c, label, R.color.accent, R.color.on_accent, l);
    }

    /** Tonal button (secondary container). */
    public static TextView tonalButton(Context c, String label, View.OnClickListener l) {
        return pill(c, label, R.color.secondary_container, R.color.on_secondary_container, l);
    }

    private static TextView pill(Context c, String label, int bg, int fg,
            View.OnClickListener l) {
        TextView b = text(c, label, 16, fg);
        b.setTypeface(Type.label());
        b.setBackground(ripple(c, morph(c, bg, 28, 12)));
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(c, 52));
        b.setPadding(dp(c, 28), dp(c, 12), dp(c, 28), dp(c, 12));
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, 16);
        b.setLayoutParams(lp);
        return b;
    }

    /**
     * Selectable chip in a button group: unselected is a tonal rounded
     * rectangle, selected morphs to a full pill in the primary color.
     */
    public static TextView chip(Context c, String label, boolean selected,
            View.OnClickListener l) {
        TextView t = text(c, label, 15, selected ? R.color.on_accent : R.color.on_secondary_container);
        t.setTypeface(Type.label());
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(c, 44));
        t.setPadding(dp(c, 18), dp(c, 8), dp(c, 18), dp(c, 8));
        Shape s = new Shape(Theme.color(c, R.color.surface_high), dp(c, CORNER_M))
                .pressed(dp(c, CORNER_S))
                .selected(Theme.color(c, R.color.accent), dp(c, 22));
        s.settle(selected);
        t.setBackground(ripple(c, s));
        t.setSelected(selected);
        t.setOnClickListener(l);
        return t;
    }

    /** Update a chip made by chip() to a new selection state (animated). */
    public static void setChip(TextView chip, boolean selected) {
        Context c = chip.getContext();
        chip.setSelected(selected);
        chip.setTextColor(Theme.color(c, selected ? R.color.on_accent
                : R.color.on_secondary_container));
    }

    public static String bytes(long b) {
        if (b < 0) return "?";
        double v = b;
        String[] u = {"B", "KB", "MB", "GB", "TB"};
        int i = 0;
        while (v >= 1024 && i < u.length - 1) {
            v /= 1024;
            i++;
        }
        return String.format(java.util.Locale.getDefault(), i >= 3 ? "%.1f %s" : "%.0f %s", v, u[i]);
    }
}
