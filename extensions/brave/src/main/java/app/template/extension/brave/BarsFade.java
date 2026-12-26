package app.template.extension.brave;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.LayerDrawable;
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
 *  - top only, and only above the website header: a gradient overlay
 *    confined to the status-bar zone (exactly status_bar_height tall,
 *    gravity top), opaque black in dark mode / opaque white in light
 *    mode at the very top where the clock and battery sit, dissolving
 *    smoothly (smootherstep alpha, zero slope at the lower edge) by the
 *    bottom of the status bar. It never extends over the website
 *    header -- the header stays fully visible, like in the Muse app.
 *  - bottom: no fade and no strip. The search/menu bar keeps whatever
 *    colour it has (site colour or Brave default); the navigation /
 *    gesture zone below it is painted exactly that same colour all the
 *    way to the edge of the screen, divider transparent.
 *
 * The dark strip Bos saw under the search bar (orange bar, dark-brown
 * strip; navy bar, near-black strip) is Android's navigation-bar
 * contrast scrim: with contrast enforcement on (the default since
 * API 29) the system darkens the navigation bar colour it was given,
 * so the zone below the toolbar is a darker shade of the bar colour
 * instead of the bar colour itself. Fix: contrast enforcement off for
 * both bars, navigation colour re-synced to the bottom toolbar colour
 * whenever Chromium recolours it (tab/site change, after layout), and
 * a bottom filler view in that colour covering the gesture inset, so
 * edge-to-edge windows (where setNavigationBarColor is ignored) also
 * show one colour to the edge. No divider, no separating line.
 *
 * A status/navigation bar colour in Android is a single solid int, so a
 * true gradient inside the status bar itself is not possible; the overlay
 * confined to the status-bar zone is the maximum achievable without
 * covering the website header. Overlays never consume touches. Hidden
 * while fullscreen video hides the system bars. Never throws into Brave.
 */
public final class BarsFade {
    private static final String TAG_TOP = "bos-bars-fade-top";
    private static final String TAG_BOTTOM = "bos-bars-bottom-fill";

    /** Last navigation colour we set ourselves, to tell Chromium's apart. */
    private static volatile int lastSetNavColor;
    private static volatile int currentBarColor;
    private static volatile long lastSyncMs;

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

            // Bars themselves: solid fade colour on top, no divider and
            // no system contrast scrim darkening either bar.
            window.setStatusBarColor(fadeColor);
            noContrastScrim(window);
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

            // Bottom filler in the search/menu bar colour, to the edge.
            View bottom = findByTag(root, TAG_BOTTOM);
            if (bottom == null) {
                bottom = new View(activity);
                bottom.setTag(TAG_BOTTOM);
                bottom.setClickable(false);
                bottom.setFocusable(false);
                root.addView(bottom, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, 0, Gravity.BOTTOM));
            }
            syncBottom(activity, window, root, bottom, true);
            // Toolbar may not be laid out yet on resume; re-sync after layout.
            final View bottomRef = bottom;
            root.postDelayed(() -> {
                try {
                    Context ctx = root.getContext();
                    if (ctx instanceof Activity) {
                        syncBottom((Activity) ctx, ((Activity) ctx).getWindow(),
                                root, bottomRef, true);
                    }
                } catch (Throwable ignored) { }
            }, 350);
            watch(root, top, bottom);
        } catch (Throwable ignored) {
            // Bars keep stock colours; never break Brave for a fade.
        }
    }

    /** Kill the system scrim that darkens the bar zones into a strip. */
    private static void noContrastScrim(Window window) {
        try {
            if (Build.VERSION.SDK_INT >= 28) {
                window.setNavigationBarDividerColor(Color.TRANSPARENT);
            }
            if (Build.VERSION.SDK_INT >= 29) {
                window.setNavigationBarContrastEnforced(false);
                window.setStatusBarContrastEnforced(false);
            }
        } catch (Throwable ignored) { }
    }

    /**
     * Paint the navigation/gesture zone exactly the bottom toolbar
     * colour: navigationBarColor for classic windows, filler view for
     * edge-to-edge windows where the system ignores that colour.
     */
    private static void syncBottom(Activity activity, Window window, ViewGroup root,
                                   View bottom, boolean force) {
        int fadeColor = isNight(activity) ? Color.BLACK : Color.WHITE;
        try {
            if (window == null) return;
            noContrastScrim(window);
            View toolbar = findBottomToolbar(root);
            int toolbarColor = toolbarColor(toolbar);
            int navColor = window.getNavigationBarColor();
            int chosen;
            if (isOpaque(toolbarColor)) {
                // The visible bottom bar colour wins. Bos on 1.0.53: the
                // zone below still differed from the search bar (the pill
                // is a lighter shade of the bar, and the navigation colour
                // Chromium sets is not always the visible bar colour), so
                // one colour is now forced on every bottom surface below.
                chosen = toolbarColor;
            } else if (isOpaque(navColor)) {
                chosen = navColor;
            } else {
                chosen = fadeColor;
            }
            boolean changed = force || chosen != currentBarColor;
            currentBarColor = chosen;
            lastSetNavColor = chosen;
            // Exactly one colour to the end of the screen, reapplied every
            // sync because Chromium resets these on site/tab change:
            // navigation zone, filler, window background, the bottom bar
            // itself and its container, and the search pill inside it
            // (tinted, shape kept). No shade difference anywhere.
            window.setNavigationBarColor(chosen);
            window.setBackgroundDrawable(new ColorDrawable(chosen));
            bottom.setBackgroundColor(chosen);
            if (toolbar != null) {
                toolbar.setBackgroundColor(chosen);
                View parent = toolbar.getParent() instanceof View
                        ? (View) toolbar.getParent() : null;
                if (parent != null && parent.getWidth() >= toolbar.getWidth()) {
                    parent.setBackgroundColor(chosen);
                }
                tintSearchPill(toolbar, chosen);
            }
            // Filler height: the strip below the toolbar, or the gesture
            // inset inside it. Hidden when no bottom toolbar is shown
            // (fullscreen, toolbar hidden on scroll, keyboard screens).
            int height = 0;
            if (toolbar != null && toolbar.isShown()) {
                int[] rootLoc = new int[2];
                int[] barLoc = new int[2];
                root.getLocationOnScreen(rootLoc);
                toolbar.getLocationOnScreen(barLoc);
                int gap = (rootLoc[1] + root.getHeight()) - (barLoc[1] + toolbar.getHeight());
                height = gap > 0 ? gap : navigationInset(root);
                float density = activity.getResources().getDisplayMetrics().density;
                height = Math.min(height, Math.round(80 * density));
            }
            ViewGroup.LayoutParams lp = bottom.getLayoutParams();
            if (lp == null || lp.height != height) {
                bottom.setLayoutParams(new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, height, Gravity.BOTTOM));
            }
            bottom.setVisibility(height > 0 ? View.VISIBLE : View.GONE);
            if (height > 0 && changed) bottom.bringToFront();
        } catch (Throwable ignored) { }
    }


    /**
     * Tint the search pill (largest opaque-background descendant of the
     * bottom bar) to exactly the bar colour, keeping its rounded shape.
     * SRC_ATOP with an opaque tint replaces the pill shade inside its
     * silhouette, so pill, bar and navigation zone are one colour.
     */
    private static void tintSearchPill(View toolbar, int color) {
        try {
            View[] best = new View[1];
            int[] bestArea = new int[1];
            findPill(toolbar, toolbar, best, bestArea);
            if (best[0] != null) {
                best[0].setBackgroundTintList(ColorStateList.valueOf(color));
            }
        } catch (Throwable ignored) { }
    }

    private static void findPill(View view, View toolbar, View[] best, int[] bestArea) {
        if (!(view instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child.isShown() && child.getWidth() > toolbar.getWidth() * 0.4f
                    && child.getHeight() > toolbar.getHeight() * 0.4f
                    && child.getHeight() <= toolbar.getHeight()
                    && isOpaque(drawableColor(child.getBackground()))) {
                int area = child.getWidth() * child.getHeight();
                if (area > bestArea[0]) { bestArea[0] = area; best[0] = child; }
            }
            findPill(child, toolbar, best, bestArea);
        }
    }

    private static boolean isOpaque(int color) {
        return (color >>> 24) == 0xFF;
    }

    private static int navigationInset(View root) {
        try {
            if (Build.VERSION.SDK_INT >= 30 && root.getRootWindowInsets() != null) {
                return root.getRootWindowInsets()
                        .getInsets(android.view.WindowInsets.Type.navigationBars()).bottom;
            }
        } catch (Throwable ignored) { }
        return 0;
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
        if (view == null || TAG_TOP.equals(view.getTag()) || TAG_BOTTOM.equals(view.getTag())) return;
        String name = view.getClass().getName();
        if (name.contains("Toolbar") && view.getWidth() > 0 && view.getHeight() > 0
                && view.isShown()) {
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

    /** Opaque background colour of the toolbar or its container, else 0. */
    private static int toolbarColor(View toolbar) {
        try {
            View view = toolbar;
            for (int depth = 0; view != null && depth < 4; depth++) {
                int c = drawableColor(view.getBackground());
                if (isOpaque(c)) return c;
                if (view.getBackgroundTintList() != null) {
                    c = view.getBackgroundTintList().getDefaultColor();
                    if (isOpaque(c)) return c;
                }
                view = view.getParent() instanceof View ? (View) view.getParent() : null;
            }
        } catch (Throwable ignored) { }
        return 0;
    }

    private static int drawableColor(Drawable bg) {
        try {
            if (bg instanceof ColorDrawable) return ((ColorDrawable) bg).getColor();
            if (bg instanceof GradientDrawable && Build.VERSION.SDK_INT >= 24
                    && ((GradientDrawable) bg).getColor() != null) {
                return ((GradientDrawable) bg).getColor().getDefaultColor();
            }
            if (bg instanceof LayerDrawable) {
                LayerDrawable layer = (LayerDrawable) bg;
                for (int i = layer.getNumberOfLayers() - 1; i >= 0; i--) {
                    int c = drawableColor(layer.getDrawable(i));
                    if (isOpaque(c)) return c;
                }
            }
            if (bg instanceof InsetDrawable) {
                return drawableColor(((InsetDrawable) bg).getDrawable());
            }
        } catch (Throwable ignored) { }
        return 0;
    }

    /**
     * Hide the fade while fullscreen video hides the system bars, and
     * keep the bottom zone synced when Chromium recolours the bar for a
     * new site/tab (checked a few times a second, colour compare only).
     */
    private static final Set<View> WATCHED =
            Collections.newSetFromMap(new WeakHashMap<View, Boolean>());

    private static void watch(final ViewGroup root, final View top, final View bottom) {
        if (!WATCHED.add(root)) return;
        Choreographer.getInstance().postFrameCallback(new Choreographer.FrameCallback() {
            @Override public void doFrame(long frameTimeNanos) {
                try {
                    if (!root.isAttachedToWindow()) { WATCHED.remove(root); return; }
                    boolean fullscreen = (root.getSystemUiVisibility()
                            & View.SYSTEM_UI_FLAG_FULLSCREEN) != 0;
                    int vis = fullscreen ? View.INVISIBLE : View.VISIBLE;
                    if (top.getVisibility() != vis) top.setVisibility(vis);
                    long now = frameTimeNanos / 1000000L;
                    if (!fullscreen && now - lastSyncMs > 400) {
                        lastSyncMs = now;
                        Context ctx = root.getContext();
                        if (ctx instanceof Activity) {
                            syncBottom((Activity) ctx, ((Activity) ctx).getWindow(),
                                    root, bottom, false);
                        }
                    } else if (fullscreen && bottom.getVisibility() != View.GONE) {
                        bottom.setVisibility(View.GONE);
                    }
                } catch (Throwable ignored) { }
                Choreographer.getInstance().postFrameCallback(this);
            }
        });
    }
}
