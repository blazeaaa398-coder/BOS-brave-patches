package app.template.extension.brave;

import android.app.Activity;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Muse-style bar fade for Brave ("Muse-style bar fade" patch).
 *
 * Site theme colours no longer colour the bars at all (the patch forces
 * Chromium's isThemingAllowed to false for every site). Instead:
 *  - top: a gradient overlay from the top of the window, opaque black in
 *    dark mode / opaque white in light mode at the very top, dissolving
 *    smoothly (smoothstep alpha, zero slope at the bottom edge) into the
 *    page below the status bar -- no black strip, no step, no line;
 *  - bottom: a gradient behind the bottom search/menu toolbar, fading the
 *    page down into the toolbar's own background colour, and the
 *    navigation bar + its divider set to that same colour, so there is no
 *    separating strip/line between the bottom edge and the search bar.
 *
 * A status/navigation bar colour in Android is a single solid int, so a
 * true gradient inside the status bar itself is not possible; the overlay
 * covering the status-bar area plus a fade into the content is the
 * maximum achievable and is exactly how the Muse app look reads.
 * Overlays never consume touches. Hidden while fullscreen video hides the
 * system bars. Never throws into Brave.
 */
public final class BarsFade {
    private static final String TAG_TOP = "bos-bars-fade-top";
    private static final String TAG_BOTTOM = "bos-bars-fade-bottom";
    private static final float FADE_DP = 72f;

    private BarsFade() { }

    /** Called from ChromeTabbedActivity.onResume. */
    public static void install(Activity activity) {
        try {
            if (activity == null) return;
            Window window = activity.getWindow();
            if (window == null) return;
            View decor = window.getDecorView();
            if (!(decor instanceof ViewGroup)) return;
            ViewGroup root = (ViewGroup) decor;
            boolean night = isNight(activity);
            int fadeColor = night ? Color.BLACK : Color.WHITE;
            float density = activity.getResources().getDisplayMetrics().density;
            int fadePx = Math.round(FADE_DP * density);
            int statusPx = dimen(activity, "status_bar_height");
            if (statusPx <= 0) statusPx = Math.round(24 * density);

            // Bars themselves: solid fade colour, no divider line anywhere.
            window.setStatusBarColor(fadeColor);
            if (Build.VERSION.SDK_INT >= 28) {
                window.setNavigationBarDividerColor(Color.TRANSPARENT);
            }
            setBarIconContrast(window, decor, night);

            // Top gradient overlay (above content, below system icons).
            View top = findByTag(root, TAG_TOP);
            if (top == null) {
                top = new View(activity);
                top.setTag(TAG_TOP);
                top.setClickable(false);
                top.setFocusable(false);
                root.addView(top, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, statusPx + fadePx, Gravity.TOP));
            }
            top.setBackground(gradient(fadeColor, true, statusPx, fadePx));
            top.bringToFront();

            // Bottom gradient behind the bottom toolbar + matching nav bar.
            View toolbar = findBottomToolbar(root);
            int bottomColor = toolbarColor(toolbar, fadeColor);
            window.setNavigationBarColor(bottomColor);
            View bottom = findByTag(root, TAG_BOTTOM);
            if (toolbar != null && toolbar.getParent() instanceof ViewGroup) {
                ViewGroup parent = (ViewGroup) toolbar.getParent();
                int toolbarH = toolbar.getHeight() > 0 ? toolbar.getHeight()
                        : Math.round(56 * density);
                if (bottom == null || bottom.getParent() != parent) {
                    if (bottom != null && bottom.getParent() instanceof ViewGroup) {
                        ((ViewGroup) bottom.getParent()).removeView(bottom);
                    }
                    bottom = new View(activity);
                    bottom.setTag(TAG_BOTTOM);
                    bottom.setClickable(false);
                    bottom.setFocusable(false);
                    parent.addView(bottom, parent.indexOfChild(toolbar),
                            bottomParams(parent, fadePx + toolbarH));
                } else {
                    bottom.setLayoutParams(bottomParams(parent, fadePx + toolbarH));
                }
                bottom.setBackground(gradient(bottomColor, false, toolbarH, fadePx));
            } else if (bottom == null) {
                // Fallback: fade strip above the very bottom of the window.
                bottom = new View(activity);
                bottom.setTag(TAG_BOTTOM);
                bottom.setClickable(false);
                bottom.setFocusable(false);
                root.addView(bottom, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, fadePx, Gravity.BOTTOM));
                bottom.setBackground(gradient(bottomColor, false, 0, fadePx));
            }
            watchFullscreen(root, top, bottom);
        } catch (Throwable ignored) {
            // Bars keep stock colours; never break Brave for a fade.
        }
    }

    private static boolean isNight(Activity activity) {
        int uiMode = activity.getResources().getConfiguration().uiMode;
        return (uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    private static int dimen(Activity activity, String name) {
        int id = activity.getResources().getIdentifier(name, "dimen", "android");
        return id != 0 ? activity.getResources().getDimensionPixelSize(id) : 0;
    }

    private static void setBarIconContrast(Window window, View decor, boolean night) {
        try {
            if (Build.VERSION.SDK_INT >= 30 && window.getInsetsController() != null) {
                int mask = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                window.getInsetsController().setSystemBarsAppearance(night ? 0 : mask, mask);
            } else {
                int flags = decor.getSystemUiVisibility();
                int light = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                        | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                decor.setSystemUiVisibility(night ? flags & ~light : flags | light);
            }
        } catch (Throwable ignored) { }
    }

    /**
     * Gradient with smoothstep alpha. Top: opaque for the status-bar part,
     * then alpha (1-t)^2-ish to zero with zero slope at the lower edge.
     * Bottom: alpha rises to opaque where the toolbar starts and stays.
     */
    private static GradientDrawable gradient(int color, boolean top, int solidPx, int fadePx) {
        int stops = 24;
        int[] colors = new int[stops];
        float[] positions = new float[stops];
        float total = solidPx + fadePx;
        for (int i = 0; i < stops; i++) {
            float t = i / (float) (stops - 1); // 0 top .. 1 bottom of the view
            float alpha;
            if (top) {
                float fadeStart = solidPx / total;
                if (t <= fadeStart) alpha = 1f;
                else {
                    float u = (t - fadeStart) / (1f - fadeStart);
                    alpha = 1f - smoothstep(u);
                }
            } else {
                float fadeEnd = fadePx / total;
                if (t >= fadeEnd) alpha = 1f;
                else alpha = smoothstep(t / fadeEnd);
            }
            int a = Math.round(alpha * 255f);
            colors[i] = (a << 24) | (color & 0x00FFFFFF);
            positions[i] = t;
        }
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors);
        try {
            // GradientDrawable positions via reflection-free API is not public;
            // evenly spaced stops already encode the curve through alpha.
            d.setGradientType(GradientDrawable.LINEAR_GRADIENT);
        } catch (Throwable ignored) { }
        return d;
    }

    private static float smoothstep(float u) {
        u = Math.max(0f, Math.min(1f, u));
        return u * u * u * (u * (u * 6f - 15f) + 10f); // smootherstep, zero slope both ends
    }

    private static View findByTag(ViewGroup root, String tag) {
        for (int i = 0; i < root.getChildCount(); i++) {
            View child = root.getChildAt(i);
            if (tag.equals(child.getTag())) return child;
            if (child instanceof ViewGroup) {
                View found = findByTag((ViewGroup) child, tag);
                if (found != null) return found;
            }
        }
        return null;
    }

    /** Bottom search/menu toolbar: a full-width Toolbar-class view low on screen. */
    private static View findBottomToolbar(ViewGroup root) {
        int[] rootLoc = new int[2];
        root.getLocationOnScreen(rootLoc);
        int rootBottom = rootLoc[1] + root.getHeight();
        View[] best = new View[1];
        findToolbar(root, rootBottom, best);
        return best[0];
    }

    private static void findToolbar(View view, int rootBottom, View[] best) {
        if (view == null || TAG_TOP.equals(view.getTag()) || TAG_BOTTOM.equals(view.getTag())) return;
        String name = view.getClass().getName();
        if (name.contains("Toolbar") && view.getWidth() > 0 && view.getHeight() > 0) {
            int[] loc = new int[2];
            view.getLocationOnScreen(loc);
            // Low on screen (bottom bar, not a top toolbar) and near full width.
            if (loc[1] > rootBottom * 0.6f) best[0] = view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) findToolbar(group.getChildAt(i), rootBottom, best);
        }
    }

    private static int toolbarColor(View toolbar, int fallback) {
        try {
            if (toolbar != null) {
                Drawable bg = toolbar.getBackground();
                if (bg instanceof ColorDrawable) {
                    int c = ((ColorDrawable) bg).getColor();
                    if ((c >>> 24) == 0xFF) return c;
                }
            }
        } catch (Throwable ignored) { }
        return fallback;
    }

    private static ViewGroup.LayoutParams bottomParams(ViewGroup parent, int height) {
        ViewGroup.LayoutParams lp = new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, height);
        try {
            // FrameLayout and CoordinatorLayout params both carry gravity.
            lp.getClass().getField("gravity").setInt(lp, Gravity.BOTTOM);
        } catch (Throwable ignored) { }
        return lp;
    }

    /** Hide fades while fullscreen video hides the system bars. */
    private static final Set<View> WATCHED =
            Collections.newSetFromMap(new WeakHashMap<View, Boolean>());

    private static void watchFullscreen(final View decor, final View top, final View bottom) {
        if (!WATCHED.add(decor)) return;
        Choreographer.getInstance().postFrameCallback(new Choreographer.FrameCallback() {
            @Override public void doFrame(long frameTimeNanos) {
                try {
                    if (!decor.isAttachedToWindow()) { WATCHED.remove(decor); return; }
                    boolean fullscreen = (decor.getSystemUiVisibility()
                            & View.SYSTEM_UI_FLAG_FULLSCREEN) != 0;
                    int vis = fullscreen ? View.INVISIBLE : View.VISIBLE;
                    if (top.getVisibility() != vis) top.setVisibility(vis);
                    if (bottom != null && bottom.getVisibility() != vis) bottom.setVisibility(vis);
                } catch (Throwable ignored) { }
                Choreographer.getInstance().postFrameCallback(this);
            }
        });
    }
}
