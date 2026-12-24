package org.telegram.tghub;

import android.content.Context;
import android.text.InputType;
import android.text.Spannable;
import android.text.Spanned;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.FrameLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tghub.sync.Link;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.URLSpanNoUnderline;
import org.telegram.ui.LaunchActivity;

/** The questions and notices of TGHub Sync that may appear anywhere in the application. */
public final class TGHubSyncUi {

    private TGHubSyncUi() {
    }

    // --- links ---

    /**
     * Hook where a message's text gets its links: {@code tghub-sync://…} becomes one. A text that is a link already
     * stays what it is.
     */
    public static void markLink(CharSequence text) {
        if (!(text instanceof Spannable)) {
            return;
        }
        final String scheme = Link.SCHEME + "//";
        for (int start = TextUtils.indexOf(text, scheme); start >= 0; ) {
            int end = start;
            while (end < text.length() && text.charAt(end) > ' ' && text.charAt(end) < 127) {
                end++;
            }
            final Spannable spannable = (Spannable) text;
            if (spannable.getSpans(start, end, android.text.style.ClickableSpan.class).length == 0) {
                spannable.setSpan(new URLSpanNoUnderline(text.subSequence(start, end).toString()), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            start = TextUtils.indexOf(text, scheme, end);
        }
    }

    /** A link was pressed or pasted: asks what to do with it. Nothing is sent before the user has chosen. */
    static void openLink(int account, String url) {
        final BaseFragment fragment = LaunchActivity.getSafeLastFragment();
        if (fragment == null || fragment.getParentActivity() == null) {
            return;
        }
        final Link link = Link.parse(url);
        if (link == null) {
            notice(fragment, TGHubStrings.syncBadLink());
            return;
        }
        final TGHubSync sync = TGHubSync.getInstance(account);
        if (sync.isMember()) {
            if (sync.needsInvitation() && link.token != null) {
                final AlertDialog.Builder again = new AlertDialog.Builder(fragment.getParentActivity());
                again.setTitle(TGHubStrings.syncConnectQuestion());
                again.setMessage(link.host);
                again.setPositiveButton(TGHubStrings.syncConnect(), (dialog, which) -> sync.renew(link, text -> alert(account, text)));
                again.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
                fragment.showDialog(again.create());
                return;
            }
            notice(fragment, TGHubStrings.syncAlreadyConnected());
            return;
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(fragment.getParentActivity());
        builder.setTitle(TGHubStrings.syncConnectQuestion());
        builder.setMessage(link.host);
        builder.setItems(new CharSequence[]{TGHubStrings.syncFirstDevice(), TGHubStrings.syncFurtherDevice()}, (dialog, which) -> {
            if (which == 0) {
                sync.create(link, text -> alert(account, text));
                show(fragment, account);
            } else {
                AndroidUtilities.runOnUIThread(() -> askCode(fragment, account, link), 200);
            }
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        fragment.showDialog(builder.create());
    }

    private static void show(BaseFragment from, int account) {
        if (!(from instanceof TGHubSyncActivity) && from.getCurrentAccount() == account) {
            from.presentFragment(new TGHubSyncActivity());
        }
    }

    /** The code a connected device shows. */
    static void askCode(BaseFragment fragment, int account, Link link) {
        final Context context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        final EditText field = new EditText(context);
        field.setInputType(InputType.TYPE_CLASS_PHONE); // digits, spaces and hyphens
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        field.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 24);
        field.setGravity(Gravity.CENTER);
        field.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        field.setBackground(Theme.createEditTextDrawable(context, true));
        final FrameLayout frame = new FrameLayout(context);
        frame.addView(field, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP, 24, 4, 24, 12));
        final AlertDialog.Builder builder = new AlertDialog.Builder(context);
        builder.setTitle(TGHubStrings.sync());
        builder.setMessage(TGHubStrings.syncEnterCode());
        builder.setView(frame);
        builder.setPositiveButton(TGHubStrings.syncConnect(), (dialog, which) -> {
            AndroidUtilities.hideKeyboard(field);
            final String code = field.getText().toString().trim();
            if (code.replaceAll("[^0-9]", "").length() != 9) {
                alert(account, TGHubStrings.syncWrongCode());
                return;
            }
            TGHubSyncActivity.joining[account] = link; // for another attempt
            TGHubSync.getInstance(account).join(link, code, text -> alert(account, text));
            show(fragment, account);
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        final AlertDialog dialog = builder.create();
        dialog.setOnShowListener(shown -> {
            field.requestFocus();
            AndroidUtilities.showKeyboard(field);
        });
        fragment.showDialog(dialog);
    }

    // --- notices ---

    static void notice(BaseFragment fragment, String text) {
        BulletinFactory.of(fragment).createSimpleBulletin(R.raw.error, text, 4).show();
    }

    /** The window with Sync's news that is open, and what it says. */
    private static AlertDialog open;
    private static String openText;

    /** One text in a window, wherever the user is. What stands there and was not read yet stays. Interface thread. */
    static void alert(int account, String text) {
        final BaseFragment fragment = LaunchActivity.getSafeLastFragment();
        if (fragment == null || fragment.getParentActivity() == null) {
            return; // the Sync screen says it as well
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(fragment.getParentActivity());
        builder.setTitle(TGHubStrings.sync());
        openText = open != null && open.isShowing() && !openText.contains(text) ? openText + "\n\n" + text : text;
        builder.setMessage(openText);
        builder.setPositiveButton(LocaleController.getString(R.string.OK), null);
        final AlertDialog dialog = open = builder.create(); // it closes the one before
        fragment.showDialog(dialog, closed -> open = open == dialog ? null : open);
    }

    /**
     * Another device has turned Ghost Mode off here. Returns false if the user could not see that now: they are in another
     * account, or something covers the screen.
     */
    static boolean ghostTurnedOff(int account, Runnable keep) {
        final BaseFragment fragment = LaunchActivity.getSafeLastFragment();
        if (LaunchActivity.instance == null || !LaunchActivity.instance.hasWindowFocus() || SharedConfig.appLocked || UserConfig.selectedAccount != account
            || !BulletinFactory.canShowBulletin(fragment) || fragment.getCurrentAccount() != account
            || fragment.getLastStoryViewer() != null && fragment.getLastStoryViewer().isShown()) {
            return false;
        }
        final Bulletin bulletin = BulletinFactory.of(fragment).createSimpleBulletin(R.raw.info, TGHubStrings.syncGhostTurnedOff(), TGHubStrings.syncGhostKeep(), Bulletin.DURATION_PROLONG, keep);
        bulletin.show();
        return bulletin.isShowing();
    }

    /** Before the user turns Ghost Mode or an item of it off. With Sync: only here, or on all devices. */
    static void askGhostOff(BaseFragment fragment, int account, String question, Utilities.Callback<Boolean> off) {
        if (!TGHubSync.getInstance(account).hasOthers()) {
            off.run(false);
            return;
        }
        if (fragment == null || fragment.getParentActivity() == null) {
            return;
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(fragment.getParentActivity(), fragment.getResourceProvider());
        builder.setTitle(question);
        builder.setItems(new CharSequence[]{TGHubStrings.ghostOffHere(), TGHubStrings.ghostOffEverywhere()}, (dialog, which) -> off.run(which == 1));
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        fragment.showDialog(builder.create());
    }

    static void ghostChanged() {
        final BaseFragment fragment = LaunchActivity.getSafeLastFragment();
        if (fragment != null && fragment.getParentActivity() != null) {
            BulletinFactory.of(fragment).createSimpleBulletin(R.raw.info, TGHubStrings.syncGhostChanged()).show();
        }
    }

    // --- erasing ---

    /** The question before something saved is deleted. With Sync: on all devices, or only on this one. */
    static void confirmErase(BaseFragment fragment, String title, String message, Utilities.Callback<Boolean> erase) {
        if (fragment.getParentActivity() == null) {
            return;
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(fragment.getParentActivity(), fragment.getResourceProvider());
        builder.setTitle(title);
        final boolean sync = TGHubSync.getInstance(fragment.getCurrentAccount()).isMember();
        if (sync) {
            builder.setMessage(message + "\n\n" + TGHubStrings.syncEverywhereInfo());
            builder.setItems(new CharSequence[]{TGHubStrings.syncEverywhere(), TGHubStrings.syncOnlyHere()}, (dialog, which) -> erase.run(which == 0));
        } else {
            builder.setMessage(message);
            builder.setPositiveButton(TGHubStrings.delete(), (dialog, which) -> erase.run(false));
        }
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        final AlertDialog dialog = builder.create();
        fragment.showDialog(dialog);
        if (!sync) {
            dialog.redPositive();
        }
    }
}
