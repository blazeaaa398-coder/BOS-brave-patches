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
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.util.Collections;
import java.util.Map;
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
 * Floating pill mode ("Floating round search pill" patch, Bos
 * 2026-12-26): the bottom bar shell is removed instead -- toolbar
 * and its bottom-strip containers transparent, no filler, no
 * navigation colour, divider/shadow gone -- and only the address
 * pill floats: fully round corners, side/bottom margins, stock
 * shade kept exactly (re-read whenever Chromium recolours it, so
 * dynamic/theme tint of the pill itself is preserved; tab/menu
 * icons untouched). Honest barrier, checked in the official Brave
 * 1.101.68 APK: there is no native Chrome two-row bottom shell to
 * switch on. Chrome's bottom omnibox is already what Bos uses
 * (BottomOmnibox + AddressBarPreference position), and Brave's
 * second-row bottom toolbar is mutually exclusive with it by code
 * (the enabled check returns false when the omnibox is at the
 * bottom, and the bottom container slot is hidden when that
 * toolbar is on), so both rows together are not a flag. Also
 * Chromium reserves the bottom strip for the controls: the page
 * does not draw under it, so around the floating pill shows
 * whatever Chromium/window paints in that reserved strip (usually
 * the dark window colour), not the site itself. Removing the
 * shell is the maximum a patch can do without re-laying-out the
 * compositor/insets, which would risk keyboard, scroll-hide and
 * rotation. Not device-tested.
 */
public final class BarsFade {
    private static final String TAG_BOTTOM = "bos-bars-bottom-fill";

    private static volatile int currentBarColor;
    private static volatile long lastSyncMs;
    private static volatile boolean floatingMode;

    /** Pill backgrounds we applied, so Chromium recolouring is detected. */
    private static final Map<View, Drawable> APPLIED_BG =
            Collections.synchronizedMap(new WeakHashMap<View, Drawable>());
    private static final Map<View, Integer> APPLIED_COLOR =
            Collections.synchronizedMap(new WeakHashMap<View, Integer>());

    private BarsFade() { }

    /** Called from ChromeTabbedActivity.onResume (floating pill patch). */
    public static void installFloating(Activity activity) {
        floatingMode = true;
        install(activity);
    }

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
            sync(activity, window, root, bottom, true);
            // Toolbar may not be laid out yet on resume; re-sync after layout.
            final View bottomRef = bottom;
            root.postDelayed(() -> {
                try {
                    Context ctx = root.getContext();
                    if (ctx instanceof Activity) {
                        sync((Activity) ctx, ((Activity) ctx).getWindow(),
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

    private static void sync(Activity activity, Window window, ViewGroup root,
                             View bottom, boolean force) {
        if (floatingMode) {
            syncFloating(activity, window, root, bottom);
        } else {
            syncBottom(activity, window, root, bottom, force);
        }
    }

    /**
     * Floating pill: shell removed, only the round address pill (and
     * the stock tab/menu buttons) float over the reserved bottom
     * strip. Reapplied on the same watch tick because Chromium
     * recolours/resets the bar on site, tab and theme changes.
     */
    private static void syncFloating(Activity activity, Window window, ViewGroup root,
                                     View bottom) {
        try {
            if (window == null) return;
            noContrastScrim(window);
            window.setNavigationBarColor(Color.TRANSPARENT);
            // No filler strip at all in floating mode.
            if (bottom.getVisibility() != View.GONE) bottom.setVisibility(View.GONE);
            View toolbar = findBottomToolbar(root);
            if (toolbar == null) return;
            // Read the pill's current stock shade before clearing the
            // shell, so its tint is preserved exactly.
            View pill = findPill(toolbar);
            int pillColor = 0;
            if (pill != null) {
                if (pill.getBackground() != null
                        && pill.getBackground() == APPLIED_BG.get(pill)) {
                    Integer kept = APPLIED_COLOR.get(pill);
                    pillColor = kept == null ? 0 : kept;
                } else {
                    pillColor = drawableColor(pill.getBackground());
                }
            }
            clearShell(activity, root, toolbar);
            if (pill != null) roundPill(activity, pill, pillColor);
        } catch (Throwable ignored) { }
    }

    /** Toolbar + bottom-strip containers transparent, divider/shadow gone. */
    private static void clearShell(Activity activity, ViewGroup root, View toolbar) {
        float density = activity.getResources().getDisplayMetrics().density;
        toolbar.setBackgroundColor(Color.TRANSPARENT);
        try { toolbar.setElevation(0f); } catch (Throwable ignored) { }
        // Thin hairline/divider children of the toolbar itself.
        if (toolbar instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) toolbar;
            group.setClipToPadding(false);
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child.getHeight() > 0 && child.getHeight() <= Math.round(3 * density)
                        && child.getWidth() > toolbar.getWidth() * 0.8f) {
                    child.setBackgroundColor(Color.TRANSPARENT);
                    child.setVisibility(View.GONE);
                }
            }
        }
        View view = toolbar;
        for (int depth = 0; depth < 3; depth++) {
            if (!(view.getParent() instanceof View)) break;
            View parent = (View) view.getParent();
            if (parent == root || !isBottomStrip(root, parent, density)) break;
            parent.setBackgroundColor(Color.TRANSPARENT);
            try { parent.setElevation(0f); } catch (Throwable ignored) { }
            if (parent instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) parent;
                group.setClipToPadding(false);
                group.setClipChildren(false);
                // Shadow/divider siblings only (thin views); never buttons.
                for (int i = 0; i < group.getChildCount(); i++) {
                    View child = group.getChildAt(i);
                    if (child != view && child.getHeight() > 0
                            && child.getHeight() <= Math.round(8 * density)) {
                        child.setBackgroundColor(Color.TRANSPARENT);
                        child.setVisibility(View.GONE);
                    }
                }
            }
            view = parent;
        }
    }

    private static boolean isBottomStrip(ViewGroup root, View view, float density) {
        if (view.getHeight() <= 0 || view.getHeight() > Math.round(170 * density)) {
            return false;
        }
        int[] rootLoc = new int[2];
        int[] loc = new int[2];
        root.getLocationOnScreen(rootLoc);
        view.getLocationOnScreen(loc);
        return loc[1] - rootLoc[1] > root.getHeight() * 0.55f;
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
            boolean bgOk = isOpaque(drawableColor(view.getBackground()))
                    || (view.getBackground() != null
                            && view.getBackground() == APPLIED_BG.get(view));
            if (sizeOk && bgOk && containsText(view)) {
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

    /** Full-round corners + floating margins, stock shade unchanged. */
    private static void roundPill(Activity activity, View pill, int pillColor) {
        float density = activity.getResources().getDisplayMetrics().density;
        boolean marginsOk = false;
        ViewGroup.LayoutParams lp = pill.getLayoutParams();
        if (lp instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) lp;
            int left = Math.max(margins.leftMargin, Math.round(14 * density));
            int right = Math.max(margins.rightMargin, Math.round(10 * density));
            int top = Math.max(margins.topMargin, Math.round(4 * density));
            int bottomMargin = Math.max(margins.bottomMargin, Math.round(8 * density));
            if (left != margins.leftMargin || right != margins.rightMargin
                    || top != margins.topMargin || bottomMargin != margins.bottomMargin) {
                margins.leftMargin = left;
                margins.rightMargin = right;
                margins.topMargin = top;
                margins.bottomMargin = bottomMargin;
                pill.setLayoutParams(margins);
            }
            marginsOk = true;
        }
        float radius = Math.max(pill.getHeight() / 2f, 24 * density);
        Drawable current = pill.getBackground();
        if (current != null && current == APPLIED_BG.get(pill)) {
            // Ours already; only keep the radius right after rotation/resize.
            roundDrawable(current, radius);
            return;
        }
        if (isOpaque(pillColor)) {
            GradientDrawable round = new GradientDrawable();
            round.setShape(GradientDrawable.RECTANGLE);
            round.setCornerRadius(radius);
            round.setColor(pillColor);
            Drawable applied = marginsOk ? round
                    : new InsetDrawable(round, Math.round(6 * density),
                            Math.round(2 * density), Math.round(6 * density),
                            Math.round(6 * density));
            pill.setBackground(applied);
            APPLIED_BG.put(pill, applied);
            APPLIED_COLOR.put(pill, pillColor);
        } else if (current != null) {
            // Shade not extractable: round the stock drawable in place.
            try {
                Drawable mutated = current.mutate();
                roundDrawable(mutated, radius);
                pill.setBackground(mutated);
                APPLIED_BG.put(pill, mutated);
                APPLIED_COLOR.put(pill, 0);
            } catch (Throwable ignored) { }
        }
        try { pill.setElevation(4 * density); } catch (Throwable ignored) { }
    }

    private static void roundDrawable(Drawable drawable, float radius) {
        try {
            if (drawable instanceof GradientDrawable) {
                ((GradientDrawable) drawable).setCornerRadius(radius);
            } else if (drawable instanceof InsetDrawable) {
                roundDrawable(((InsetDrawable) drawable).getDrawable(), radius);
            } else if (drawable instanceof LayerDrawable) {
                LayerDrawable layer = (LayerDrawable) drawable;
                for (int i = 0; i < layer.getNumberOfLayers(); i++) {
                    roundDrawable(layer.getDrawable(i), radius);
                }
            } else if (drawable instanceof StateListDrawable
                    && Build.VERSION.SDK_INT >= 29) {
                StateListDrawable states = (StateListDrawable) drawable;
                for (int i = 0; i < states.getStateCount(); i++) {
                    roundDrawable(states.getStateDrawable(i), radius);
                }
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
            if (bg instanceof RippleDrawable) {
                RippleDrawable ripple = (RippleDrawable) bg;
                for (int i = 0; i < ripple.getNumberOfLayers(); i++) {
                    int c = drawableColor(ripple.getDrawable(i));
                    if (isOpaque(c)) return c;
                }
            }
            if (bg instanceof StateListDrawable && Build.VERSION.SDK_INT >= 29) {
                StateListDrawable states = (StateListDrawable) bg;
                for (int i = 0; i < states.getStateCount(); i++) {
                    int c = drawableColor(states.getStateDrawable(i));
                    if (isOpaque(c)) return c;
                }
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
                            sync((Activity) ctx, ((Activity) ctx).getWindow(),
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
