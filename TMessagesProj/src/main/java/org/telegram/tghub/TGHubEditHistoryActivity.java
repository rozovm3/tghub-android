package org.telegram.tghub;

import android.text.TextUtils;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;

/**
 * "История изменений" of a message (spec, "Как показывается"): its saved earlier versions, oldest first, each with
 * the time it was received. A tap copies a version's text, a long press deletes the version.
 */
public class TGHubEditHistoryActivity extends UniversalFragment {

    private static final int ID_VERSION = 1000; // + index

    private final long dialogId;
    private final int mid;
    private ArrayList<TGHubHistoryStore.Saved> versions;
    private final ArrayList<MessageObject> objects = new ArrayList<>();

    public TGHubEditHistoryActivity(long dialogId, int mid) {
        this.dialogId = dialogId;
        this.mid = mid;
    }

    @Override
    public boolean onFragmentCreate() {
        load();
        return super.onFragmentCreate();
    }

    private void load() {
        final int account = currentAccount;
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
            final ArrayList<TGHubHistoryStore.Saved> loaded = TGHubHistoryStore.getInstance(account).listEdits(dialogId, mid);
            AndroidUtilities.runOnUIThread(() -> {
                versions = loaded;
                objects.clear();
                for (TGHubHistoryStore.Saved saved : loaded) {
                    saved.message.dialog_id = dialogId;
                    objects.add(new MessageObject(account, saved.message, false, false));
                }
                if (listView != null) {
                    listView.adapter.update(true);
                }
            });
        });
    }

    @Override
    protected CharSequence getTitle() {
        return TGHubStrings.editHistory();
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        if (versions == null) {
            return;
        }
        if (versions.isEmpty()) {
            items.add(UItem.asShadow(TGHubStrings.editHistoryEmpty()));
            return;
        }
        for (int i = 0; i < versions.size(); i++) {
            final String date = LocaleController.formatDateTime(versions.get(i).savedAt, true);
            items.add(UItem.asGraySection(TGHubStrings.versionSavedAt(date)));
            items.add(UItem.asSearchMessage(ID_VERSION + i, objects.get(i)));
        }
        items.add(UItem.asShadow(TGHubStrings.editHistoryHint()));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        final int index = item.id - ID_VERSION;
        if (versions == null || index < 0 || index >= versions.size()) {
            return;
        }
        final String text = versions.get(index).message.message;
        if (!TextUtils.isEmpty(text)) {
            AndroidUtilities.addToClipboard(text);
            BulletinFactory.of(this).createCopyBulletin(LocaleController.getString(R.string.TextCopied)).show();
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        final int index = item.id - ID_VERSION;
        if (versions == null || index < 0 || index >= versions.size() || getParentActivity() == null) {
            return false;
        }
        final long rowId = versions.get(index).rowId;
        final AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
        builder.setTitle(TGHubStrings.editHistory());
        builder.setMessage(TGHubStrings.delete() + "?");
        builder.setPositiveButton(TGHubStrings.delete(), (dialog, which) -> {
            final int account = currentAccount;
            MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
                TGHubHistoryStore.getInstance(account).removeEdit(rowId);
                load();
            });
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        final AlertDialog dialog = builder.create();
        showDialog(dialog);
        dialog.redPositive();
        return true;
    }
}
