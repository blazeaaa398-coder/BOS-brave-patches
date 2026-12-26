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
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Bottom bar strip for Brave ("Dynamic site-coloured bars" patch).
 *
 * Top bar: deliberately untouched. A transparent status bar with a
 * Muse-style fade was tried in BOS 1.0.51-1.0.58 and changed
 * nothing on Bos's device. Code check in the official Brave
 * 1.101.68 APK (2026-12-26): Chromium paints the status-bar zone
 * itself -- EdgeToEdgeBaseLayout.onDraw fills the statusBar rect
 * with the theme colour, its onApplyWindowInsets pads the content
 * below the status inset, and EdgeToEdgeControllerImpl additionally
 * pads android.R.id.content. Chromium's own top edge-to-edge is
 * behind the EdgeToEdgeTopInset feature, default off in Brave, and
 * even then only for native pages or pages that opt in via
 * viewport-fit. Clearing one padding from an extension cannot make
 * the page draw under the clock and battery, so the fade overlay
 * and transparent-status-bar calls were removed instead of promised
 * again. The bars instead follow each site's theme colour again
 * (dynamic site colour restored in v3.4.20, see the patch).
 *
 * Bottom: no fade and no strip. The search/menu bar keeps its
 * colour; the navigation/gesture zone below it is painted exactly
 * that colour to the edge of the screen, divider transparent. The
 * search pill itself is never recoloured -- stock. Overlays never
 * consume touches, hidden in fullscreen, never throws into Brave.
 *
 * Compact right (Bos 2026-12-26, after reverting the floating
 * pill of BOS 1.0.61 which changed nothing visually on device):
 * the bottom bar is exactly as in BOS 1.0.60 -- shell, dynamic
 * site colour, stock pill shade/shape, strip below in the colour
 * around the pill, no divider -- except the search pill and the
 * tab button are shifted right towards the three-dot menu, which
 * stays at the right edge. Pill +16dp, tab button +12dp via
 * translationX (touch area moves with the view, target size
 * unchanged; the menu button is not moved). Chromium's toolbar
 * layout positions these views itself, so translation is the
 * patch-reachable maximum without fighting its onLayout/insets.
 * Not device-tested.
 */
public final class BarsFade {
    private static final String TAG_BOTTOM = "bos-bars-bottom-fill";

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
            watch(root, bottom);
        } catch (Throwable ignored) {
            // Bars keep stock colours; never break Brave for a strip.
        }
    }

    /** Kill the system scrim that darkens the navigation zone into a strip. */
    private static void noContrastScrim(Window window) {
        try {
            if (Build.VERSION.SDK_INT >= 28) {
                window.setNavigationBarDividerColor(Color.TRANSPARENT);
            }
            if (Build.VERSION.SDK_INT >= 29) {
                window.setNavigationBarContrastEnforced(false);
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
            compactRight(activity, toolbar);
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



    /**
     * Shift the search pill and tab button right towards the
     * three-dot menu (menu stays at the right edge). Absolute
     * translationX, reapplied on the watch tick, so it is
     * idempotent and survives Chromium relayouts. Touch targets
     * move with their views and keep their stock size.
     */
    private static void compactRight(Activity activity, View toolbar) {
        try {
            if (toolbar == null || !toolbar.isShown()) return;
            if (toolbar.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) return;
            float density = activity.getResources().getDisplayMetrics().density;
            View pill = findPill(toolbar);
            if (pill == null) return;
            pill.setTranslationX(16f * density);
            List<View> buttons = new ArrayList<View>();
            collectButtons(toolbar, toolbar, pill, buttons, density);
            // Sort by on-screen left edge; rightmost is the menu.
            for (int i = 0; i < buttons.size(); i++) {
                for (int j = i + 1; j < buttons.size(); j++) {
                    if (screenLeft(buttons.get(j)) < screenLeft(buttons.get(i))) {
                        View tmp = buttons.get(i);
                        buttons.set(i, buttons.get(j));
                        buttons.set(j, tmp);
                    }
                }
            }
            if (buttons.size() >= 2) {
                View tab = buttons.get(buttons.size() - 2);
                tab.setTranslationX(12f * density);
            }
        } catch (Throwable ignored) { }
    }

    private static int screenLeft(View view) {
        int[] loc = new int[2];
        view.getLocationOnScreen(loc);
        return loc[0];
    }

    /** Clickable small buttons right of the pill, pill subtree excluded. */
    private static void collectButtons(View toolbar, View view, View pill,
                                       List<View> out, float density) {
        if (view == pill) return;
        if (view != toolbar && view.isShown() && view.isClickable()
                && view.getWidth() >= Math.round(24 * density)
                && view.getWidth() <= Math.round(84 * density)
                && view.getHeight() >= toolbar.getHeight() * 0.45f
                && screenLeft(view) > screenLeft(pill) + pill.getWidth() * 0.5f) {
            out.add(view);
            return;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                collectButtons(toolbar, group.getChildAt(i), pill, out, density);
            }
        }
    }

    /** Address pill inside the bottom toolbar: wide, opaque, holds text. */
    private static View findPill(View toolbar) {
        View[] best = new View[1];
        int[] bestScore = new int[] { -1 };
        findPill(toolbar, toolbar, best, bestScore);
        return best[0];
    }

    private static void findPill(View toolbar, View view, View[] best, int[] bestScore) {
        if (view != toolbar && view.getWidth() > 0 && view.getHeight() > 0) {
            int w = view.getWidth();
            int h = view.getHeight();
            boolean sizeOk = w >= toolbar.getWidth() * 0.35f
                    && w <= toolbar.getWidth() * 0.95f
                    && h >= toolbar.getHeight() * 0.45f
                    && h <= toolbar.getHeight() * 1.05f;
            if (sizeOk && isOpaque(drawableColor(view.getBackground()))
                    && containsText(view)) {
                String name = view.getClass().getName();
                int score = w;
                if (name.contains("LocationBar") || name.contains("UrlBar")
                        || name.contains("Omnibox")) {
                    score += 100000;
                }
                if (score > bestScore[0]) {
                    bestScore[0] = score;
                    best[0] = view;
                }
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                findPill(toolbar, group.getChildAt(i), best, bestScore);
            }
        }
    }

    private static boolean containsText(View view) {
        if (view instanceof TextView) return true;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (containsText(group.getChildAt(i))) return true;
            }
        }
        return false;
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
        if (view == null || TAG_BOTTOM.equals(view.getTag())) return;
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
     * Keep the bottom zone synced when Chromium recolours the bar for a
     * new site/tab (checked a few times a second, colour compare only).
     */
    private static final Set<View> WATCHED =
            Collections.newSetFromMap(new WeakHashMap<View, Boolean>());

    private static void watch(final ViewGroup root, final View bottom) {
        if (!WATCHED.add(root)) return;
        Choreographer.getInstance().postFrameCallback(new Choreographer.FrameCallback() {
            @Override public void doFrame(long frameTimeNanos) {
                try {
                    if (!root.isAttachedToWindow()) { WATCHED.remove(root); return; }
                    boolean fullscreen = (root.getSystemUiVisibility()
                            & View.SYSTEM_UI_FLAG_FULLSCREEN) != 0;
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
