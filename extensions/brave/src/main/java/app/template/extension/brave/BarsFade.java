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
 *  - top only, and only above the website header: a gradient overlay
 *    confined to the status-bar zone, opaque black in dark mode / opaque
 *    white in light mode at the very top, dissolving smoothly
 *    (smootherstep alpha, zero slope at the lower edge) by the bottom of
 *    the status bar. It never extends over the website header -- the
 *    header stays fully visible (Bos verdict on 1.0.51, whose 72dp fade
 *    covered the header).
 *  - bottom: no fade at all (Bos: no bottom fade needed). Only the
 *    navigation bar takes the bottom toolbar colour and its divider is
 *    transparent, so no separating strip/line sits between the very
 *    bottom and the search bar.
 *
 * A status/navigation bar colour in Android is a single solid int, so a
 * true gradient inside the status bar itself is not possible; the overlay
 * confined to the status-bar zone is the maximum achievable without
 * covering the website header. Overlay never consumes touches. Hidden
 * while fullscreen video hides the system bars. Never throws into Brave.
 */
public final class BarsFade {
    private static final String TAG_TOP = "bos-bars-fade-top";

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
            int statusPx = dimen(activity, "status_bar_height");
            if (statusPx <= 0) statusPx = Math.round(24 * density);

            // Bars themselves: solid fade colour, no divider line anywhere.
            window.setStatusBarColor(fadeColor);
            if (Build.VERSION.SDK_INT >= 28) {
                window.setNavigationBarDividerColor(Color.TRANSPARENT);
            }
            setBarIconContrast(window, decor, night);

            // Top gradient overlay, confined to the status-bar zone above
            // the website header; never over the header itself.
            View top = findByTag(root, TAG_TOP);
            if (top == null) {
                top = new View(activity);
                top.setTag(TAG_TOP);
                top.setClickable(false);
                top.setFocusable(false);
                root.addView(top, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, statusPx, Gravity.TOP));
            } else {
                top.setLayoutParams(new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, statusPx, Gravity.TOP));
            }
            top.setBackground(gradient(fadeColor));
            top.bringToFront();

            // Bottom: no fade. Navigation bar matches the bottom toolbar
            // colour, divider transparent -- no separating line.
            View toolbar = findBottomToolbar(root);
            window.setNavigationBarColor(toolbarColor(toolbar, fadeColor));
            watchFullscreen(root, top);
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
     * Top gradient confined to the status-bar zone: opaque at the very
     * top, alpha 1-smootherstep(t) to zero with zero slope at the lower
     * edge, right where the website header begins.
     */
    private static GradientDrawable gradient(int color) {
        int stops = 24;
        int[] colors = new int[stops];
        for (int i = 0; i < stops; i++) {
            float t = i / (float) (stops - 1);
            int a = Math.round((1f - smoothstep(t)) * 255f);
            colors[i] = (a << 24) | (color & 0x00FFFFFF);
        }
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors);
        d.setGradientType(GradientDrawable.LINEAR_GRADIENT);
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
        if (view == null || TAG_TOP.equals(view.getTag())) return;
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

    /** Hide the fade while fullscreen video hides the system bars. */
    private static final Set<View> WATCHED =
            Collections.newSetFromMap(new WeakHashMap<View, Boolean>());

    private static void watchFullscreen(final View decor, final View top) {
        if (!WATCHED.add(decor)) return;
        Choreographer.getInstance().postFrameCallback(new Choreographer.FrameCallback() {
            @Override public void doFrame(long frameTimeNanos) {
                try {
                    if (!decor.isAttachedToWindow()) { WATCHED.remove(decor); return; }
                    boolean fullscreen = (decor.getSystemUiVisibility()
                            & View.SYSTEM_UI_FLAG_FULLSCREEN) != 0;
                    int vis = fullscreen ? View.INVISIBLE : View.VISIBLE;
                    if (top.getVisibility() != vis) top.setVisibility(vis);
                } catch (Throwable ignored) { }
                Choreographer.getInstance().postFrameCallback(this);
            }
        });
    }
}
