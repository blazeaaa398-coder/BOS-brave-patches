package app.template.extension.brave;

import android.app.Activity;
import android.content.Context;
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
 *  - top: transparent status bar, page shows through under the clock
 *    and battery, with a Muse-style fade-out over the top of the page:
 *    darkening strongest at the very top, dissolving smoothly to zero
 *    below the status bar. The website header stays visible through
 *    the fade, never covered by a solid strip. Bos on 1.0.55: the old
 *    solid black status bar plus a gradient confined to that zone was
 *    invisible -- nothing changed on device, a black strip remained.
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

            // Transparent status bar + edge-to-edge top, so the page
            // itself shows through under the clock and battery.
            syncTop(activity, window, root);

            // Muse fade overlay: status bar + 24dp, ending at the top of
            // the website header; header buttons visible and tappable.
            int fadePx = statusPx + Math.round(24 * density);
            View top = findByTag(root, TAG_TOP);
            if (top == null) {
                top = new View(activity);
                top.setTag(TAG_TOP);
                top.setClickable(false);
                top.setFocusable(false);
                top.setOnTouchListener((v, e) -> false);
                root.addView(top, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, fadePx, Gravity.TOP));
            } else {
                top.setLayoutParams(new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, fadePx, Gravity.TOP));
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

    /**
     * Transparent status bar with the page drawn under it. Reapplied on
     * every sync because Chromium recolours the bar on navigation.
     */
    private static void syncTop(Activity activity, Window window, ViewGroup root) {
        try {
            boolean night = isNight(activity);
            window.setStatusBarColor(Color.TRANSPARENT);
            noContrastScrim(window);
            if (Build.VERSION.SDK_INT >= 30) {
                window.setDecorFitsSystemWindows(false);
            }
            // Bos on 1.0.57: the top bar did not change at all on device,
            // a black strip stayed over APKMirror and every other site.
            // Root cause, checked in the official Brave 1.101.68 APK:
            // targetSdk 37, so Android 15+ edge-to-edge is enforced and
            // setStatusBarColor is ignored; the black strip is Chromium's
            // own edge_to_edge_base_layout top padding (status-bar inset)
            // painted with the theme colour, page padded below it. The
            // transparent colour call above is a no-op there. Fix: clear
            // that top padding so the page itself draws under the clock
            // and battery. Chromium reapplies it when insets change
            // (keyboard, rotation), so this runs on every sync.
            int baseId = activity.getResources().getIdentifier(
                    "edge_to_edge_base_layout", "id", activity.getPackageName());
            if (baseId != 0) {
                View base = root.findViewById(baseId);
                if (base != null && base.getPaddingTop() != 0) {
                    base.setPadding(base.getPaddingLeft(), 0,
                            base.getPaddingRight(), base.getPaddingBottom());
                }
            }
            int vis = root.getSystemUiVisibility();
            vis |= View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
            root.setSystemUiVisibility(vis);
            setBarIconContrast(window, root, night);
        } catch (Throwable ignored) { }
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
                // Colour around the address pill (the bottom bar background)
                // wins for the strip below only. Bos on 1.0.54: do not change
                // the search pill itself -- it stays stock, its own shade,
                // shape and all; only the strip under the bar takes the
                // colour around the pill, to the end of the screen.
                chosen = toolbarColor;
            } else if (isOpaque(navColor)) {
                chosen = navColor;
            } else {
                chosen = fadeColor;
            }
            boolean changed = force || chosen != currentBarColor;
            currentBarColor = chosen;
            lastSetNavColor = chosen;
            // Only the strip below the bar: navigation colour + filler in
            // the colour around the address pill, reapplied every sync
            // because Chromium resets it on site/tab change. The search
            // pill and the bar itself are never recoloured -- stock.
            window.setNavigationBarColor(chosen);
            bottom.setBackgroundColor(chosen);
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
     * Muse fade: alpha 0.92*(1-t)^3, strongest at the very top over
     * the transparent status bar, ending at the top of the website
     * header -- by the header buttons the fade is already gone, they
     * stay fully visible and tappable. Overlay never eats touches.
     */
    private static GradientDrawable gradient(int color) {
        int stops = 24;
        int[] colors = new int[stops];
        for (int i = 0; i < stops; i++) {
            float t = i / (float) (stops - 1);
            int a = Math.round(0.92f * (float) Math.pow(1f - t, 3.0) * 255f);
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
                            syncTop((Activity) ctx, ((Activity) ctx).getWindow(), root);
                            top.bringToFront();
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
