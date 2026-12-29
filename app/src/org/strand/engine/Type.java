// SPDX-License-Identifier: Apache-2.0
package org.strand.engine;

import android.graphics.Typeface;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

/**
 * Material 3 Expressive type: Google Sans Flex with rounded, heavier
 * headlines and plain body text. Falls back to Roboto Flex (no roundness
 * axis) and then to the default font on builds without them.
 */
public final class Type {
    private Type() {}

    private static final String[] FONTS = {
            "/product/fonts/GoogleSansFlex-Regular.ttf",
            "/system/fonts/GoogleSansFlex-Regular.ttf",
            "/system/fonts/RobotoFlex-Regular.ttf",
    };

    private static final Map<String, Typeface> CACHE = new HashMap<>();
    private static String sFont;
    private static boolean sLooked;

    private static String font() {
        if (!sLooked) {
            sLooked = true;
            for (String f : FONTS) {
                if (new File(f).canRead()) {
                    sFont = f;
                    break;
                }
            }
        }
        return sFont;
    }

    /**
     * weight 100..1000, round 0..100 (Google Sans Flex only), width 25..151.
     */
    public static synchronized Typeface get(int weight, int round, int width) {
        String key = weight + "/" + round + "/" + width;
        Typeface t = CACHE.get(key);
        if (t != null) return t;
        String f = font();
        if (f != null) {
            try {
                t = new Typeface.Builder(new File(f))
                        .setFontVariationSettings("'wght' " + weight + ", 'ROND' " + round
                                + ", 'wdth' " + width)
                        .build();
            } catch (Exception e) {
                t = null;
            }
        }
        if (t == null) t = Typeface.create(Typeface.DEFAULT, Math.min(900, weight), false);
        CACHE.put(key, t);
        return t;
    }

    /** Big page titles: rounded and a little wide. */
    public static Typeface display() {
        return get(560, 100, 110);
    }

    /** Hero numbers and card headlines. */
    public static Typeface headline() {
        return get(600, 100, 100);
    }

    /** Row and card titles. */
    public static Typeface title() {
        return get(540, 60, 100);
    }

    /** Section labels, buttons, chips. */
    public static Typeface label() {
        return get(620, 40, 100);
    }

    /** Body and summaries. */
    public static Typeface body() {
        return get(400, 0, 100);
    }
}
