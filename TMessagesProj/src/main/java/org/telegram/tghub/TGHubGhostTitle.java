package org.telegram.tghub;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.annotation.SuppressLint;
import android.graphics.drawable.Drawable;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ImageView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.SimpleTextView;

/**
 * TGHub: the ghost beside "TGHub" in the chat list's title while Ghost Mode is on, unless the user hides it; a tap on it opens the Ghost Mode
 * settings. The title is drawn in two places: the action bar's title and, with stories on top of the list, the stories'
 * own header. In both the ghost is a part of {@link TGHubWordmark}, so the emoji status after it moves aside.
 */
public final class TGHubGhostTitle {

    private static final float HEIGHT_DP = 20.408922f; // Telegram's wordmark there
    private static final float STORIES_BOX_WIDTH_DP = 90;

    private TGHubGhostTitle() {
    }

    private static boolean isShown(int account) {
        final TGHubGhostMode ghostMode = TGHubGhostMode.getInstance(account);
        return ghostMode.showInTitle() && ghostMode.isGhostModeActive();
    }

    /** The action bar's wordmark, placed as Telegram places its own. */
    public static TGHubWordmark create(int account) {
        final TGHubWordmark wordmark = TGHubWordmark.create(HEIGHT_DP, 0);
        wordmark.setGhost(isShown(account));
        return wordmark;
    }

    /** The stories header's wordmark. */
    public static TGHubWordmark createForStories(int account) {
        final TGHubWordmark wordmark = TGHubWordmark.create(HEIGHT_DP, STORIES_BOX_WIDTH_DP);
        wordmark.setGhost(isShown(account));
        return wordmark;
    }

    /** After Ghost Mode was switched: the action bar's title is laid out again when the ghost comes or goes. */
    public static void update(ActionBar actionBar, Drawable wordmark, int account) {
        if (!(wordmark instanceof TGHubWordmark) || !((TGHubWordmark) wordmark).setGhost(isShown(account))) {
            return;
        }
        final int top = wordmark.getBounds().top;
        wordmark.setBounds(0, top, wordmark.getIntrinsicWidth(), top + wordmark.getIntrinsicHeight());
        final SimpleTextView title = actionBar == null ? null : actionBar.getTitleTextView();
        if (title != null) {
            title.setText(title.getText(), true);
        }
    }

    /** Taps on the ghost in the action bar's title. */
    public static final class Touch {

        private final BaseFragment fragment;
        private boolean pressed;
        private float downX, downY;

        public Touch(BaseFragment fragment) {
            this.fragment = fragment;
        }

        /** Before the action bar's own views see the event; true: it was the ghost's. */
        public boolean onTouch(ActionBar actionBar, Drawable wordmark, MotionEvent event) {
            if (event.getAction() == MotionEvent.ACTION_DOWN) {
                pressed = wordmark instanceof TGHubWordmark && isOverGhost(actionBar, (TGHubWordmark) wordmark, event);
                downX = event.getX();
                downY = event.getY();
                return pressed;
            }
            if (!pressed) {
                return false;
            }
            switch (event.getAction()) {
                case MotionEvent.ACTION_MOVE:
                    if (Math.abs(event.getX() - downX) >= dp(24) || Math.abs(event.getY() - downY) >= dp(24)) {
                        downX = downY = Float.NEGATIVE_INFINITY; // left the ghost: no tap, the gesture stays ours
                    }
                    break;
                case MotionEvent.ACTION_UP:
                    pressed = false;
                    if (downX != Float.NEGATIVE_INFINITY) {
                        open(fragment, actionBar);
                    }
                    break;
                case MotionEvent.ACTION_CANCEL:
                    pressed = false;
                    break;
            }
            return true;
        }

        private static boolean isOverGhost(ActionBar actionBar, TGHubWordmark wordmark, MotionEvent event) {
            final SimpleTextView title = actionBar.getTitleTextView();
            if (!wordmark.hasGhost() || title == null || actionBar.isActionModeShowed() || actionBar.isSearchFieldVisible()
                    || !TGHubWordmark.isIn(title.getText(), wordmark) || !title.isShown() || title.getAlpha() < 0.5f
                    || actionBar.getTitlesContainer() != null && actionBar.getTitlesContainer().getAlpha() < 0.5f) {
                return false;
            }
            final int[] titleAt = new int[2], barAt = new int[2];
            title.getLocationInWindow(titleAt);
            actionBar.getLocationInWindow(barAt);
            final float x = event.getX() + barAt[0] - titleAt[0] - (title.getTextStartX() - (int) title.getX());
            final float y = event.getY() + barAt[1] - titleAt[1];
            return wordmark.isOverGhost(x) && y >= -dp(8) && y <= title.getHeight() + dp(8);
        }
    }

    /** Taps on the ghost in the stories header; taps beside it go where they went. */
    @SuppressLint("ClickableViewAccessibility")
    public static void listen(ImageView logo, BaseFragment fragment) {
        logo.setOnTouchListener((v, event) -> {
            if (event.getAction() == MotionEvent.ACTION_DOWN) {
                final Drawable drawable = logo.getDrawable();
                return drawable instanceof TGHubWordmark && logo.getAlpha() >= 0.5f && ((TGHubWordmark) drawable).isOverGhost(event.getX());
            }
            if (event.getAction() == MotionEvent.ACTION_UP
                    && event.getX() >= 0 && event.getX() <= v.getWidth() + dp(8) && event.getY() >= -dp(16) && event.getY() <= v.getHeight() + dp(16)) {
                open(fragment, v);
            }
            return true;
        });
    }

    private static void open(BaseFragment fragment, View view) {
        if (fragment == null || fragment.getParentActivity() == null) {
            return;
        }
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
        AndroidUtilities.runOnUIThread(() -> fragment.presentFragment(new TGHubGhostModeActivity()));
    }
}
