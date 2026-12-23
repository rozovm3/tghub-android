package org.telegram.tghub;

import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.View;

import androidx.annotation.Keep;
import androidx.annotation.RequiresApi;

/**
 * "Вибрация в приложении". No call of these methods is seen in the sources: the build points Telegram's own calls of
 * the same names here (buildSrc, {@code TGHubHapticsInstrumentation}). Notifications and ringing do not come here.
 */
@Keep
public final class TGHubHaptics {

    private TGHubHaptics() {
    }

    private static boolean isOn() {
        return TGHubInterface.is(TGHubInterface.Option.VIBRATION);
    }

    public static boolean performHapticFeedback(View view, int constant) {
        return isOn() && view.performHapticFeedback(constant);
    }

    public static boolean performHapticFeedback(View view, int constant, int flags) {
        return isOn() && view.performHapticFeedback(constant, flags);
    }

    public static void vibrate(Vibrator vibrator, long milliseconds) {
        if (isOn()) {
            vibrator.vibrate(milliseconds);
        }
    }

    public static void vibrate(Vibrator vibrator, long[] pattern, int repeat) {
        if (isOn()) {
            vibrator.vibrate(pattern, repeat);
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    public static void vibrate(Vibrator vibrator, VibrationEffect effect) {
        if (isOn()) {
            vibrator.vibrate(effect);
        }
    }

    /** After a handled long click Android vibrates by itself, asking the view first. */
    public static void setOnLongClickListener(View view, View.OnLongClickListener listener) {
        view.setOnLongClickListener(listener == null ? null : new QuietLongClick(listener));
    }

    private static final class QuietLongClick implements View.OnLongClickListener {

        private final View.OnLongClickListener listener;

        private QuietLongClick(View.OnLongClickListener listener) {
            this.listener = listener;
        }

        @Override
        public boolean onLongClick(View view) {
            final boolean handled = listener.onLongClick(view);
            if (handled && !isOn() && view.isHapticFeedbackEnabled()) {
                view.setHapticFeedbackEnabled(false);
                view.post(() -> view.setHapticFeedbackEnabled(true));
            }
            return handled;
        }

        @Override
        @RequiresApi(35)
        public boolean onLongClickUseDefaultHapticFeedback(View view) {
            return isOn() && listener.onLongClickUseDefaultHapticFeedback(view);
        }
    }
}
