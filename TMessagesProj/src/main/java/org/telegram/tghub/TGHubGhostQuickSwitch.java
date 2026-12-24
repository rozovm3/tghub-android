package org.telegram.tghub;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.graphics.drawable.ShapeDrawable;
import android.view.View;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.LaunchActivity;

/**
 * TGHub: "Turn Ghost Mode on/off", a quick switch outside the settings (AyuGram keeps one in its side
 * menu, which this Telegram version no longer has): in the long-press menus of the main tabs'
 * profile tab and Settings tab. It does what the "Ghost Mode" switch does: locked options stay.
 */
public final class TGHubGhostQuickSwitch {

    private TGHubGhostQuickSwitch() {
    }

    /** Adds the switch to a tab's long-press menu. */
    public static void addTo(ItemOptions options, int account) {
        final TGHubGhostMode ghostMode = TGHubGhostMode.getInstance(account);
        final boolean active = ghostMode.isGhostModeActive();
        options.add(R.drawable.tghub_ghost, active ? TGHubStrings.turnGhostModeOff() : TGHubStrings.turnGhostModeOn(), () -> {
            if (active) {
                TGHubSyncUi.askGhostOff(LaunchActivity.getSafeLastFragment(), account, TGHubStrings.turnGhostModeOffQuestion(), everywhere -> ghostMode.setGhostMode(false, everywhere));
            } else {
                ghostMode.setGhostMode(true, true);
            }
        });
    }

    /** The Settings tab's long-press menu, with the look of the other tabs' menus. */
    public static boolean show(BaseFragment fragment, View anchor) {
        if (fragment.getContext() == null || fragment.getParentActivity() == null) {
            return false;
        }
        final ItemOptions o = ItemOptions.makeOptions(fragment, anchor);
        addTo(o, fragment.getCurrentAccount());
        o.setBlur(true);
        o.translate(0, -dp(4));
        final ShapeDrawable bg = Theme.createRoundRectDrawable(dp(28), fragment.getThemedColor(Theme.key_windowBackgroundWhite));
        bg.getPaint().setShadowLayer(dp(6), 0, dp(1), Theme.multAlpha(0xFF000000, 0.15f));
        o.setScrimViewBackground(bg);
        o.show();
        return true;
    }
}
