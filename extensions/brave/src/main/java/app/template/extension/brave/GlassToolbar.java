package app.template.extension.brave;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * "Glass bottom bar" (BOS): matte translucent bottom toolbar in the style of a Telegram bar, with
 * a round pill address/search field like Chrome. Local rendering only: no network, no clipboard,
 * no identifiers, nothing is read from the page and nothing leaves the device. Every step is
 * fail-open; if Brave's view ids change, the stock bar simply stays.
 *
 * Honest limit: this is translucent matte fill + light rim. True backdrop refraction of the page
 * behind the bar is not possible here (the toolbar is not a separate window over sampled content),
 * so no letters bend under the glass.
 */
public final class GlassToolbar {
    private static volatile boolean installed;
    private static final Set<View> WATCHED =
            Collections.newSetFromMap(new WeakHashMap<View, Boolean>());
    private static long lastApplyMs;

    // Chromium/Brave toolbar containers. Only views sitting in the lower part of the window are
    // restyled, so a top toolbar is never touched.
    private static final String[] BAR_IDS = {
            "control_container", "toolbar_container", "bottom_toolbar",
            "bottom_toolbar_browsing", "bottom_toolbar_tab_switcher_mode", "toolbar",
            "bottom_controls", "brave_bottom_toolbar", "bottom_navigation_toolbar",
    };
    private static final String[] PILL_IDS = {
            "location_bar", "search_box", "omnibox_container", "location_bar_container",
    };

    private GlassToolbar() { }

    /** Called from the patched Application.onCreate. Never throws. */
    public static void install(Context context) {
        try {
            if (installed || context == null) return;
            Context app = context.getApplicationContext();
            if (!(app instanceof Application)) app = context;
            if (!(app instanceof Application)) return;
            installed = true;
            ((Application) app).registerActivityLifecycleCallbacks(
                    new Application.ActivityLifecycleCallbacks() {
                        @Override public void onActivityCreated(Activity a, Bundle b) { }
                        @Override public void onActivityStarted(Activity a) { }
                        @Override public void onActivityResumed(Activity a) { schedule(a); }
                        @Override public void onActivityPaused(Activity a) { }
                        @Override public void onActivityStopped(Activity a) { }
                        @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
                        @Override public void onActivityDestroyed(Activity a) { }
                    });
        } catch (Throwable ignored) {
            // stock bar stays
        }
    }

    private static void schedule(final Activity activity) {
        try {
            final Handler handler = new Handler(Looper.getMainLooper());
            for (long delay : new long[]{0L, 350L, 1200L}) {
                handler.postDelayed(() -> apply(activity), delay);
            }
            View decor = activity.getWindow() != null ? activity.getWindow().getDecorView() : null;
            if (decor != null && WATCHED.add(decor)) {
                decor.getViewTreeObserver().addOnGlobalLayoutListener(
                        new ViewTreeObserver.OnGlobalLayoutListener() {
                            @Override public void onGlobalLayout() {
                                long now = System.currentTimeMillis();
                                if (now - lastApplyMs < 600L) return;
                                lastApplyMs = now;
                                apply(activity);
                            }
                        });
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean night(Context context) {
        try {
            int mode = context.getResources().getConfiguration().uiMode;
            return (mode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static View byName(View root, String name) {
        try {
            int id = root.getResources().getIdentifier(name, "id", root.getContext().getPackageName());
            return id == 0 ? null : root.findViewById(id);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean nearBottom(View view, View decor) {
        try {
            if (view.getWidth() == 0 || view.getHeight() == 0) return false;
            int[] loc = new int[2];
            view.getLocationOnScreen(loc);
            int[] dloc = new int[2];
            decor.getLocationOnScreen(dloc);
            int relY = loc[1] - dloc[1];
            return relY > decor.getHeight() * 0.45f;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void apply(Activity activity) {
        try {
            if (activity == null || activity.getWindow() == null) return;
            View decor = activity.getWindow().getDecorView();
            if (decor == null) return;
            boolean night = night(activity);
            float density = activity.getResources().getDisplayMetrics().density;

            for (String name : BAR_IDS) {
                View bar = byName(decor, name);
                if (bar == null || !nearBottom(bar, decor)) continue;
                if (!(bar.getBackground() instanceof GlassDrawable)
                        || ((GlassDrawable) bar.getBackground()).pill) {
                    bar.setBackground(new GlassDrawable(night, false, density));
                }
            }

            // Round pill address/search field, like Chrome.
            View pill = null;
            for (String name : PILL_IDS) {
                View candidate = byName(decor, name);
                if (candidate != null && nearBottom(candidate, decor)) { pill = candidate; break; }
            }
            if (pill == null) {
                View urlBar = byName(decor, "url_bar");
                if (urlBar != null && nearBottom(urlBar, decor)) {
                    // Walk up to the widest short ancestor: that is the field container.
                    View current = urlBar;
                    for (int i = 0; i < 4; i++) {
                        ViewParent parent = current.getParent();
                        if (!(parent instanceof View)) break;
                        View p = (View) parent;
                        if (p.getHeight() > 0 && p.getHeight() <= 72 * density
                                && p.getWidth() > decor.getWidth() * 0.45f) {
                            pill = p;
                        }
                        current = p;
                    }
                    if (pill == null) pill = urlBar;
                }
            }
            if (pill != null && !(pill.getBackground() instanceof GlassDrawable)) {
                pill.setBackground(new GlassDrawable(night, true, density));
            }
        } catch (Throwable ignored) {
            // fail open: stock bar
        }
    }

    /** Matte glass: translucent gradient fill, bright top rim, soft highlight band. */
    static final class GlassDrawable extends Drawable {
        final boolean pill;
        private final boolean night;
        private final float density;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        GlassDrawable(boolean night, boolean pill, float density) {
            this.night = night;
            this.pill = pill;
            this.density = density <= 0 ? 1f : density;
        }

        @Override public void draw(Canvas canvas) {
            try {
                RectF r = new RectF(getBounds());
                if (r.width() <= 0 || r.height() <= 0) return;
                float radius = pill ? r.height() / 2f : 0f;
                Path clip = new Path();
                if (radius > 0) clip.addRoundRect(r, radius, radius, Path.Direction.CW);
                else clip.addRect(r, Path.Direction.CW);
                canvas.save();
                canvas.clipPath(clip);

                int top;
                int bottom;
                if (pill) {
                    top = night ? 0xB44A5264 : 0xE6FFFFFF;
                    bottom = night ? 0xA83A4152 : 0xD9EEF2F7;
                } else {
                    top = night ? 0xC42B3444 : 0xE8F7F9FC;
                    bottom = night ? 0xD91C2432 : 0xE0E4EBF3;
                }
                paint.setStyle(Paint.Style.FILL);
                paint.setShader(new LinearGradient(r.left, r.top, r.left, r.bottom,
                        top, bottom, Shader.TileMode.CLAMP));
                canvas.drawRect(r, paint);
                paint.setShader(null);

                // Soft light band under the top edge (matte glass sheen, not a hard line).
                float band = Math.min(10f * density, r.height() * 0.35f);
                int sheenTop = night ? 0x59FFFFFF : 0x8CFFFFFF;
                paint.setShader(new LinearGradient(r.left, r.top, r.left, r.top + band,
                        sheenTop, 0x00FFFFFF, Shader.TileMode.CLAMP));
                canvas.drawRect(r.left, r.top, r.right, r.top + band, paint);
                paint.setShader(null);

                canvas.restore();

                // One rim only: bright on top, fading at the sides. No double outline.
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1f, 1.2f * density));
                paint.setColor(night ? 0x99FFFFFF : 0x668A9BB0);
                float inset = paint.getStrokeWidth() / 2f;
                RectF rim = new RectF(r.left + inset, r.top + inset,
                        r.right - inset, r.bottom - inset);
                if (pill) {
                    float rr = rim.height() / 2f;
                    canvas.drawRoundRect(rim, rr, rr, paint);
                } else {
                    canvas.drawLine(r.left, r.top + inset, r.right, r.top + inset, paint);
                }
            } catch (Throwable ignored) {
            }
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
