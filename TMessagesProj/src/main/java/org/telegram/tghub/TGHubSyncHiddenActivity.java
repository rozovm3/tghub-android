package org.telegram.tghub;

import android.text.TextUtils;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;

/**
 * Settings ▸ TGHub ▸ Sync ▸ "Show What Is Hidden". What is hidden after a device was disconnected, until the user decides.
 * Seen one by one, what is real (the user's own old records can be among it) can be told from what is made up. Looking at
 * it sends nothing, neither to Telegram nor to the other devices. The text may be a stranger's: it is shown as it is,
 * without links or formatting, and below what the application itself says of the record.
 */
public class TGHubSyncHiddenActivity extends UniversalFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final int ID_RECORD = 100;
    private static final int LIMIT = 200;

    /** Null until they are read. */
    private ArrayList<TGHubSync.HiddenRecord> records;
    private final ArrayList<TGHubSync.HiddenRecord> shown = new ArrayList<>();
    private boolean loading;
    private boolean again;

    @Override
    protected CharSequence getTitle() {
        return TGHubStrings.syncHiddenTitle();
    }

    @Override
    public boolean onFragmentCreate() {
        NotificationCenter.getInstance(currentAccount).addObserver(this, NotificationCenter.tghubSyncChanged);
        load();
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.tghubSyncChanged);
        super.onFragmentDestroy();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        load();
    }

    private void load() {
        if (loading) {
            again = true;
            return;
        }
        loading = true;
        TGHubSync.getInstance(currentAccount).hiddenRecords(LIMIT, result -> {
            loading = false;
            if (result != null) { // otherwise they could not be read now, which does not mean that there are none
                records = result;
            }
            if (listView != null) {
                listView.adapter.update(true);
            }
            if (again) {
                again = false;
                load();
            }
        });
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        shown.clear();
        if (records == null) {
            return;
        }
        if (records.isEmpty()) {
            items.add(UItem.asShadow(TGHubStrings.syncHiddenNone()));
            return;
        }
        shown.addAll(records);
        items.add(UItem.asShadow(TGHubStrings.syncHiddenFooter()));
        for (int i = 0; i < shown.size(); i++) {
            final TGHubSync.HiddenRecord record = shown.get(i);
            items.add(UItem.asButton(ID_RECORD + i, title(record), LocaleController.formatDateTime(record.row.date, true)));
            final ArrayList<String> details = new ArrayList<>();
            if (!record.devices.isEmpty()) {
                details.add(TGHubStrings.syncHiddenBy(record.devices));
            }
            if (record.row.media) {
                details.add(TGHubStrings.syncHiddenMedia());
            }
            if (!record.row.text.isEmpty()) {
                details.add(record.row.text);
            }
            items.add(UItem.asShadow(details.isEmpty() ? null : TextUtils.join("\n", details)));
        }
        final int more = TGHubSync.getInstance(currentAccount).gone() - shown.size();
        if (shown.size() >= LIMIT && more > 0) {
            items.add(UItem.asShadow(TGHubStrings.syncHiddenMore(more)));
        }
    }

    private static String title(TGHubSync.HiddenRecord record) {
        return TextUtils.isEmpty(record.chat) ? TGHubStrings.syncHiddenChat() : record.chat;
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        final int index = item.id - ID_RECORD;
        if (index < 0 || index >= shown.size() || getParentActivity() == null) {
            return;
        }
        final TGHubSync.HiddenRecord record = shown.get(index);
        final AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
        builder.setTitle(title(record));
        builder.setItems(new CharSequence[]{TGHubStrings.syncTakeBack(), TGHubStrings.syncDeleteGone()}, (dialog, which) -> {
            if (which == 0) {
                TGHubSync.getInstance(currentAccount).takeBack(record);
            } else {
                AndroidUtilities.runOnUIThread(() -> askDelete(record), 200);
            }
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private void askDelete(TGHubSync.HiddenRecord record) {
        if (getParentActivity() == null) {
            return;
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
        builder.setTitle(title(record));
        builder.setMessage(TGHubStrings.syncDeleteHiddenInfo());
        builder.setPositiveButton(TGHubStrings.syncDeleteGone(), (dialog, which) -> TGHubSync.getInstance(currentAccount).deleteGone(record));
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        final AlertDialog dialog = builder.create();
        showDialog(dialog);
        dialog.redPositive();
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }
}
