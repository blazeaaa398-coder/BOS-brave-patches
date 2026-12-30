package app.template.extension.volumekeys;

import android.app.Activity;
import android.content.Context;
import android.media.AudioManager;
import android.os.Build;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodManager;

/** "Scroll with volume keys": turns volume down/up into Page Down/Up before the browser sees the key. */
public final class VolumeKeyScroll {
    private static final PageKeys KEYS = new PageKeys();

    private VolumeKeyScroll() { }

    /** Called first in the browser activity's dispatchKeyEvent; returns the event it goes on with. */
    public static KeyEvent translate(Activity activity, KeyEvent event) {
        try {
            int keyCode = event.getKeyCode();
            if (PageKeys.pageKey(keyCode) == 0) return event;
            int action = event.getAction();
            int repeat = event.getRepeatCount();
            int page = KEYS.translate(action, keyCode, repeat, PageKeys.startsPress(action, repeat) && mayScroll(activity));
            if (page == 0) return event;
            // Scan code 0: the volume key's own would tell a web page which key it really was.
            return new KeyEvent(event.getDownTime(), event.getEventTime(), action, page, repeat, event.getMetaState(),
                    event.getDeviceId(), 0, event.getFlags(), event.getSource());
        } catch (Throwable ignored) {
            return event;
        }
    }

    private static boolean mayScroll(Activity activity) {
        View focused = activity.getCurrentFocus();
        View target = focused; // BOS fork: Brave only, no GeckoView fallback.
        AudioManager audio = (AudioManager) activity.getSystemService(Context.AUDIO_SERVICE);
        return PageKeys.mayScroll(target != null, target != null && isTyping(activity, target),
                audio.isMusicActive(), audio.getMode());
    }

    /** A page text field may not report as a text editor, so an open keyboard counts too. */
    private static boolean isTyping(Activity activity, View focused) {
        if (focused.onCheckIsTextEditor()) return true;
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsets insets = focused.getRootWindowInsets();
            return insets != null && insets.isVisible(WindowInsets.Type.ime());
        }
        return ((InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE)).isAcceptingText();
    }
}
