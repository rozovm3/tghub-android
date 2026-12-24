package org.telegram.tghub;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FlagSecureReason;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.tghub.sync.Host;
import org.telegram.tghub.sync.Session;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;
import java.util.Date;

/** The code that connects another device, and the question whether it may. Closed to screenshots. */
public class TGHubSyncCodeActivity extends UniversalFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final int ID_NEW = 1, ID_ANYWAY = 2;

    private FlagSecureReason secure;
    private TextView digits;
    private Session asked;
    private AlertDialog question;
    private boolean tooMany, tooYoung, failed, closed;
    private final Runnable expiry = this::update;

    @Override
    protected CharSequence getTitle() {
        return TGHubStrings.syncConnectDevice();
    }

    @Override
    public boolean onFragmentCreate() {
        NotificationCenter.getInstance(currentAccount).addObserver(this, NotificationCenter.tghubSyncChanged);
        invite(false);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        closed = true;
        NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.tghubSyncChanged);
        AndroidUtilities.cancelRunOnUIThread(expiry);
        if (!TGHubSync.getInstance(currentAccount).paired()) {
            TGHubSync.getInstance(currentAccount).stopPairing();
        }
        if (secure != null) {
            secure.detach();
        }
        super.onFragmentDestroy();
    }

    @Override
    public View createView(Context context) {
        digits = new TextView(context);
        digits.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 36);
        digits.setTypeface(AndroidUtilities.bold());
        digits.setGravity(Gravity.CENTER);
        digits.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        digits.setPadding(0, AndroidUtilities.dp(24), 0, AndroidUtilities.dp(24));
        return super.createView(context);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (secure == null && getParentActivity() != null) {
            secure = new FlagSecureReason(getParentActivity().getWindow(), () -> true);
        }
        if (secure != null) {
            secure.attach(); // until the screen is closed: Android takes the picture for the recent apps after onPause
        }
        update();
    }

    @Override
    public void onPause() {
        super.onPause();
        asked = null; // the question is closed with the pause and comes again
    }

    private void invite(boolean insist) {
        tooMany = tooYoung = failed = false;
        TGHubSync.getInstance(currentAccount).invite(insist, result -> {
            tooMany = result == Host.TOO_MANY_ATTEMPTS;
            tooYoung = result == Host.TOO_YOUNG;
            failed = result != Host.OK && !tooMany && !tooYoung;
            update();
        });
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        update();
    }

    private void update() {
        if (closed) {
            return;
        }
        final TGHubSync sync = TGHubSync.getInstance(currentAccount);
        if (sync.paired()) {
            closed = true;
            if (getParentLayout() != null) {
                finishFragment();
            }
            TGHubSyncUi.alert(currentAccount, TGHubStrings.syncPaired());
            return;
        }
        final Session asks = sync.asks();
        if (asks != null && asks != asked) {
            asked = asks;
            ask(asks);
        } else if (asks == null && question != null) {
            question.dismiss();
            question = null;
        }
        if (listView != null) {
            listView.adapter.update(true);
        }
        AndroidUtilities.cancelRunOnUIThread(expiry);
        if (sync.code() != null && sync.codeUntil() > System.currentTimeMillis()) {
            AndroidUtilities.runOnUIThread(expiry, sync.codeUntil() - System.currentTimeMillis() + 500);
        }
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        final TGHubSync sync = TGHubSync.getInstance(currentAccount);
        final String code = sync.code();
        if (tooYoung) {
            items.add(UItem.asShadow(TGHubStrings.syncTooYoungToConnect()));
        } else if (tooMany) {
            items.add(UItem.asShadow(TGHubStrings.syncTooManyAttempts()));
            items.add(UItem.asButton(ID_ANYWAY, TGHubStrings.syncAnyway()).red());
        } else if (failed || sync.pairingFailure() >= 0) {
            items.add(UItem.asShadow(failed ? TGHubStrings.syncCodeUnavailable() : TGHubStrings.syncPairingFailed(sync.pairingFailure())));
            items.add(UItem.asButton(ID_NEW, R.drawable.msg_retry, TGHubStrings.syncNewCode()).accent());
        } else if (code == null) {
            items.add(UItem.asShadow(TGHubStrings.syncCodeWait()));
        } else {
            if (digits.getParent() instanceof FrameLayout) {
                ((FrameLayout) digits.getParent()).removeView(digits);
            }
            digits.setText(grouped(code));
            items.add(UItem.asCustom(digits));
            items.add(UItem.asShadow(TGHubStrings.syncCodeInfo() + "\n\n" + TGHubStrings.syncCodeUntil(LocaleController.getInstance().getFormatterDay().format(new Date(sync.codeUntil())))));
        }
    }

    /** Three by three. */
    static String grouped(String code) {
        final String digits = code.replaceAll("[^0-9]", "");
        return digits.length() != 9 ? code : digits.substring(0, 3) + " " + digits.substring(3, 6) + " " + digits.substring(6);
    }

    private void ask(Session session) {
        if (getParentActivity() == null) {
            return;
        }
        final TGHubSync sync = TGHubSync.getInstance(currentAccount);
        final AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
        builder.setTitle(TGHubStrings.syncAsks());
        builder.setMessage(session.model + ", " + session.platform + "\n" + LocaleController.formatDateTime(session.created, true) + "\n\n" + TGHubStrings.syncAsksInfo());
        builder.setPositiveButton(TGHubStrings.syncConnect(), (dialog, which) -> sync.approve(true));
        builder.setNegativeButton(TGHubStrings.syncDecline(), (dialog, which) -> sync.approve(false));
        question = builder.create();
        question.setCancelable(false);
        question.setCanceledOnTouchOutside(false);
        final AlertDialog shown = question;
        showDialog(shown);
        final View connect = shown.getButton(AlertDialog.BUTTON_POSITIVE);
        if (connect != null) { // not by a press that was meant for something else
            connect.setEnabled(false);
            connect.setAlpha(0.5f);
            AndroidUtilities.runOnUIThread(() -> {
                connect.setEnabled(true);
                connect.setAlpha(1f);
            }, 2000);
        }
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id == ID_NEW) {
            invite(false);
            update();
        } else if (item.id == ID_ANYWAY) {
            invite(true);
            update();
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }
}
