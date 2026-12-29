// SPDX-License-Identifier: Apache-2.0
package org.strand.engine;

import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;

/**
 * Material 3 Expressive motion: springs instead of fixed curves. A spring is
 * turned into an interpolator plus the time it takes to settle, so it can
 * drive a plain ValueAnimator.
 */
public final class Motion {
    private Motion() {}

    /** A damped spring from 0 to 1 (stiffness, damping ratio). */
    public static final class Spring implements TimeInterpolator {
        final double w, z, wd;
        final long durationMs;

        Spring(double stiffness, double damping) {
            w = Math.sqrt(stiffness);
            z = damping;
            wd = z < 1 ? w * Math.sqrt(1 - z * z) : 0;
            // Settled once the envelope is under 0.2% of the move
            durationMs = Math.round(1000 * Math.log(500) / (z * w));
        }

        double at(double t) {
            if (z < 1) {
                return 1 - Math.exp(-z * w * t)
                        * (Math.cos(wd * t) + (z * w / wd) * Math.sin(wd * t));
            }
            return 1 - Math.exp(-w * t) * (1 + w * t);
        }

        @Override
        public float getInterpolation(float f) {
            return (float) at(f * durationMs / 1000.0);
        }
    }

    /** Small things moving: switches, chips, presses. */
    public static final Spring FAST = new Spring(1400, 0.9);
    /** Default spatial spring: cards, sheets. */
    public static final Spring SPATIAL = new Spring(700, 0.9);
    /** Expressive spring with a visible bounce, for selection. */
    public static final Spring BOUNCY = new Spring(420, 0.62);
    /** Colors and fades: no overshoot. */
    public static final Spring EFFECTS = new Spring(1600, 1.0);

    public static ValueAnimator animate(float from, float to, Spring s,
            ValueAnimator.AnimatorUpdateListener l) {
        ValueAnimator a = ValueAnimator.ofFloat(from, to);
        a.setInterpolator(s);
        a.setDuration(s.durationMs);
        a.addUpdateListener(l);
        a.start();
        return a;
    }

    static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    static int lerpColor(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int aa = a >>> 24, ar = (a >> 16) & 0xff, ag = (a >> 8) & 0xff, ab = a & 0xff;
        int ba = b >>> 24, br = (b >> 16) & 0xff, bg = (b >> 8) & 0xff, bb = b & 0xff;
        return (Math.round(aa + (ba - aa) * t) << 24) | (Math.round(ar + (br - ar) * t) << 16)
                | (Math.round(ag + (bg - ag) * t) << 8) | Math.round(ab + (bb - ab) * t);
    }
}
