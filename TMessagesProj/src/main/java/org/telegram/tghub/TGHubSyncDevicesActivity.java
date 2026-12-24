package org.telegram.tghub;

import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_account;
import org.telegram.tghub.sync.Host;
import org.telegram.tghub.sync.Output;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;
import java.util.Calendar;

/** The devices that read the user's Sync, and how one is disconnected. */
public class TGHubSyncDevicesActivity extends UniversalFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final int ID_DEVICE = 100;

    private final ArrayList<Output.Device> shown = new ArrayList<>();
    /** Telegram's own list, to tell whose session has ended; null until it is here. */
    private ArrayList<TLRPC.TL_authorization> sessions;

    @Override
    protected CharSequence getTitle() {
        return TGHubStrings.syncDevices();
    }

    @Override
    public boolean onFragmentCreate() {
        NotificationCenter.getInstance(currentAccount).addObserver(this, NotificationCenter.tghubSyncChanged);
        final int request = getConnectionsManager().sendRequest(new TL_account.getAuthorizations(), (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (response instanceof TL_account.authorizations) {
                sessions = ((TL_account.authorizations) response).authorizations;
                update();
            }
        }));
        getConnectionsManager().bindRequestToGuid(request, classGuid);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.tghubSyncChanged);
        super.onFragmentDestroy();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        update();
    }

    private void update() {
        if (listView != null) {
            listView.adapter.update(true);
        }
    }

    private boolean ended(Output.Device device) {
        if (sessions == null || device.current) {
            return false;
        }
        for (TLRPC.TL_authorization session : sessions) {
            if (device.session.is(session.date_created, session.api_id, session.platform, session.device_model)) {
                return false;
            }
        }
        return true;
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        shown.clear();
        for (Output.Device device : TGHubSync.getInstance(currentAccount).devices()) {
            if (device.connected) {
                shown.add(device);
            }
        }
        final int connected = shown.size();
        for (Output.Device device : TGHubSync.getInstance(currentAccount).devices()) {
            if (!device.connected && !device.current) {
                shown.add(device); // what it wrote can still be undone
            }
        }
        for (int i = 0; i < shown.size(); i++) {
            final Output.Device device = shown.get(i);
            if (i == connected) {
                items.add(UItem.asHeader(TGHubStrings.syncDisconnectedDevices()));
            }
            items.add(UItem.asButton(ID_DEVICE + i, device.session.model + ", " + device.session.platform));
            items.add(UItem.asShadow((device.current ? TGHubStrings.syncThisDevice() + " · " : device.pending ? TGHubStrings.syncPending() + " · "
                : device.connected && ended(device) ? TGHubStrings.syncSessionEnded() + " · " : "") + LocaleController.formatDateTime(device.joined / 1000, true)));
        }
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        final int index = item.id - ID_DEVICE;
        if (index < 0 || index >= shown.size() || shown.get(index).current || getParentActivity() == null) {
            return;
        }
        final Output.Device device = shown.get(index);
        if (!device.connected) {
            askWhen(device);
            return;
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
        builder.setTitle(device.session.model);
        builder.setMessage(TGHubStrings.syncRevokeInfo());
        builder.setItems(new CharSequence[]{TGHubStrings.syncRevoke(), TGHubStrings.syncStolen()}, (dialog, which) -> {
            if (which == 0) {
                revoke(device, null);
            } else {
                AndroidUtilities.runOnUIThread(() -> askWhen(device), 200);
            }
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private void askWhen(Output.Device device) {
        if (getParentActivity() == null) {
            return;
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
        builder.setTitle(TGHubStrings.syncLastHad());
        builder.setMessage((device.connected ? "" : device.session.model + ": " + TGHubStrings.syncStolenLater() + "\n\n") + TGHubStrings.syncLastHadInfo());
        builder.setPositiveButton(LocaleController.getString(R.string.OK), (dialog, which) -> pickTime(device));
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private void pickTime(Output.Device device) {
        final Calendar when = Calendar.getInstance();
        final DatePickerDialog date = new DatePickerDialog(getParentActivity(), (datePicker, year, month, day) -> {
            when.set(year, month, day);
            showDialog(new TimePickerDialog(getParentActivity(), (timePicker, hour, minute) -> {
                when.set(Calendar.HOUR_OF_DAY, hour);
                when.set(Calendar.MINUTE, minute);
                when.set(Calendar.SECOND, 0);
                revoke(device, Math.min(when.getTimeInMillis(), ConnectionsManager.getInstance(currentAccount).getCurrentTimeMillis()));
            }, when.get(Calendar.HOUR_OF_DAY), when.get(Calendar.MINUTE), LocaleController.is24HourFormat));
        }, when.get(Calendar.YEAR), when.get(Calendar.MONTH), when.get(Calendar.DAY_OF_MONTH));
        date.getDatePicker().setMaxDate(System.currentTimeMillis());
        showDialog(date);
    }

    private void revoke(Output.Device device, Long since) {
        revoke(device, since, TGHubStrings.syncEndSession());
    }

    private void revoke(Output.Device device, Long since, String done) {
        TGHubSync.getInstance(currentAccount).revoke(device.id, ended(device), since, result -> {
            if (result == Host.TOO_YOUNG && since != null && device.connected && ended(device)) {
                revoke(device, null, TGHubStrings.syncUndoTomorrow()); // that much is possible now
                return;
            }
            TGHubSyncUi.alert(currentAccount, result == Host.OK ? done
                : result == Host.TOO_YOUNG ? TGHubStrings.syncTooYoung()
                : TGHubStrings.syncRevokeFailed());
        });
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }
}
