package org.telegram.tghub;

import android.os.Bundle;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.R;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;
import java.util.Collections;

/** The exceptions of one chat, opened from the list of them: the same choices as in the chat's menu. */
public class TGHubChatExceptionActivity extends UniversalFragment {

    private static final int ID_RESET = 1, ID_OPEN = 2, ID_VALUE = 100; // + 10 * kind + value

    private final long dialogId;
    private TGHubExceptionList.Row row;
    private final Runnable changed = this::load;

    public TGHubChatExceptionActivity(long dialogId) {
        this.dialogId = dialogId;
    }

    @Override
    protected CharSequence getTitle() {
        return row == null ? TGHubStrings.chatExceptions() : TGHubChatExceptionsActivity.title(row);
    }

    @Override
    public boolean onFragmentCreate() {
        TGHubChatExceptions.listen(changed);
        load();
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        TGHubChatExceptions.unlisten(changed);
        super.onFragmentDestroy();
    }

    private void load() {
        final int account = currentAccount;
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
            final TGHubExceptionList.Row loaded = TGHubExceptionList.load(account, dialogId);
            AndroidUtilities.runOnUIThread(() -> {
                row = loaded;
                if (listView != null) {
                    actionBar.setTitle(getTitle());
                    listView.adapter.update(true);
                }
            });
        });
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        if (row == null) {
            return;
        }
        for (int kind = TGHubChatExceptions.KIND_SAVE; kind <= TGHubChatExceptions.KIND_TYPING; kind++) {
            if (!row.offers(kind)) {
                continue;
            }
            items.add(UItem.asHeader(TGHubStrings.exceptionTitle(kind)));
            for (int value = TGHubChatExceptions.DEFAULT; value <= TGHubChatExceptions.ALWAYS; value++) {
                items.add(UItem.asRadio(ID_VALUE + 10 * kind + value, TGHubStrings.exceptionValue(kind, value)).setChecked(row.values[kind] == value));
            }
            items.add(UItem.asShadow(null));
        }
        final boolean any = row.has(TGHubExceptionList.ALL);
        if (any) {
            items.add(UItem.asButton(ID_RESET, R.drawable.msg_reset, TGHubStrings.exceptionReset()));
        }
        if (row.peer != null) {
            items.add(UItem.asButton(ID_OPEN, R.drawable.msg_discussion, TGHubStrings.openChat()));
        }
        if (any || row.peer != null) {
            items.add(UItem.asShadow(null));
        }
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        final int account = currentAccount;
        if (row == null) {
            return;
        }
        if (item.id == ID_RESET) {
            final java.util.List<TGHubExceptionList.Row> one = Collections.singletonList(row);
            final Runnable reset = () -> TGHubExceptionList.reset(account, one, TGHubExceptionList.ALL);
            if (TGHubExceptionList.weaker(account, one, TGHubExceptionList.ALL).any()) {
                TGHubChatExceptionsActivity.ask(this, TGHubStrings.exceptionReset() + "?", TGHubStrings.exceptionReset(), one, TGHubExceptionList.ALL, reset);
            } else {
                reset.run();
            }
        } else if (item.id == ID_OPEN) {
            final Bundle args = new Bundle();
            if (DialogObject.isEncryptedDialog(dialogId)) {
                args.putInt("enc_id", DialogObject.getEncryptedChatId(dialogId));
            } else if (dialogId > 0) {
                args.putLong("user_id", dialogId);
            } else {
                args.putLong("chat_id", -dialogId);
            }
            if (getMessagesController().checkCanOpenChat(args, this)) {
                presentFragment(new ChatActivity(args));
            }
        } else if (item.id >= ID_VALUE) {
            TGHubChatExceptions.set(account, dialogId, (item.id - ID_VALUE) / 10, (item.id - ID_VALUE) % 10);
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }
}
