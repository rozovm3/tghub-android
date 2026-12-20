package org.telegram.tghub;

import android.content.Context;
import android.view.View;
import android.widget.EditText;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;

/**
 * The chat menu's "Удалённые сообщения" (spec, "Как показывается"): the chat's saved deleted messages, newest first,
 * with a search by text and "Очистить удалённые в этом чате". A tap goes to the message in the chat, a long press
 * deletes it for the user only.
 */
public class TGHubDeletedMessagesActivity extends UniversalFragment {

    private static final int ID_MESSAGE = 1000; // + index
    private static final int ID_CLEAR = 2;
    private static final int MENU_SEARCH = 1;

    private final long dialogId;
    private final ChatActivity chat;
    private String query;
    private ArrayList<TGHubHistoryStore.Saved> saved;
    private final ArrayList<MessageObject> objects = new ArrayList<>();

    public TGHubDeletedMessagesActivity(long dialogId, ChatActivity chat) {
        this.dialogId = dialogId;
        this.chat = chat;
    }

    @Override
    public boolean onFragmentCreate() {
        load();
        return super.onFragmentCreate();
    }

    @Override
    public View createView(Context context) {
        final View view = super.createView(context);
        final ActionBarMenuItem searchItem = actionBar.createMenu().addItem(MENU_SEARCH, R.drawable.outline_header_search).setIsSearchField(true)
            .setActionBarMenuItemSearchListener(new ActionBarMenuItem.ActionBarMenuItemSearchListener() {
                @Override
                public void onSearchCollapse() {
                    query = null;
                    load();
                }

                @Override
                public void onTextChanged(EditText editText) {
                    query = editText.getText().toString().trim();
                    load();
                }
            });
        searchItem.setSearchFieldHint(TGHubStrings.search());
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });
        return view;
    }

    private void load() {
        final int account = currentAccount;
        final String search = query;
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
            final ArrayList<TGHubHistoryStore.Saved> loaded = TGHubHistoryStore.getInstance(account).listDeleted(dialogId, search);
            AndroidUtilities.runOnUIThread(() -> {
                if (!android.text.TextUtils.equals(search, query)) {
                    return;
                }
                saved = loaded;
                objects.clear();
                for (TGHubHistoryStore.Saved item : loaded) {
                    item.message.dialog_id = dialogId;
                    objects.add(new MessageObject(account, item.message, false, false));
                }
                if (listView != null) {
                    listView.adapter.update(true);
                }
            });
        });
    }

    @Override
    protected CharSequence getTitle() {
        return TGHubStrings.deletedMessages();
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        if (saved == null) {
            return;
        }
        if (saved.isEmpty()) {
            items.add(UItem.asShadow(TGHubStrings.deletedMessagesEmpty()));
            return;
        }
        for (int i = 0; i < objects.size(); i++) {
            items.add(UItem.asSearchMessage(ID_MESSAGE + i, objects.get(i)));
        }
        items.add(UItem.asShadow(TGHubStrings.deletedMessagesHint()));
        if (query == null || query.isEmpty()) {
            items.add(UItem.asButton(ID_CLEAR, R.drawable.msg_clear, TGHubStrings.clearDeletedInChat()).red());
            items.add(UItem.asShadow(null));
        }
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id == ID_CLEAR) {
            confirmClear();
            return;
        }
        final int index = item.id - ID_MESSAGE;
        if (saved == null || index < 0 || index >= saved.size()) {
            return;
        }
        final int mid = saved.get(index).mid;
        finishFragment();
        if (chat != null) {
            chat.scrollToMessageId(mid, 0, true, 0, true, 0);
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        final int index = item.id - ID_MESSAGE;
        if (saved == null || index < 0 || index >= saved.size() || getParentActivity() == null) {
            return false;
        }
        final int mid = saved.get(index).mid;
        final AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
        builder.setTitle(TGHubStrings.deleteForMe());
        builder.setMessage(TGHubStrings.deleteForMeConfirm());
        builder.setPositiveButton(TGHubStrings.delete(), (dialog, which) -> {
            final ArrayList<Integer> ids = new ArrayList<>();
            ids.add(mid);
            if (chat != null) {
                TGHubHistoryUi.removeFromChat(chat, dialogId, ids);
            } else {
                TGHubHistory.removeForMe(currentAccount, dialogId, ids);
            }
            MessagesStorage.getInstance(currentAccount).getStorageQueue().postRunnable(() -> AndroidUtilities.runOnUIThread(this::load));
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        final AlertDialog dialog = builder.create();
        showDialog(dialog);
        dialog.redPositive();
        return true;
    }

    private void confirmClear() {
        if (getParentActivity() == null || saved == null) {
            return;
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
        builder.setTitle(TGHubStrings.clearDeletedInChat());
        builder.setMessage(TGHubStrings.clearDeletedInChatConfirm());
        builder.setPositiveButton(TGHubStrings.delete(), (dialog, which) -> {
            final ArrayList<Integer> ids = new ArrayList<>();
            for (TGHubHistoryStore.Saved item : saved) {
                ids.add(item.mid);
            }
            if (chat != null) {
                TGHubHistoryUi.removeFromChat(chat, dialogId, ids);
            } else {
                TGHubHistory.removeForMe(currentAccount, dialogId, ids);
            }
            MessagesStorage.getInstance(currentAccount).getStorageQueue().postRunnable(() -> AndroidUtilities.runOnUIThread(this::load));
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        final AlertDialog dialog = builder.create();
        showDialog(dialog);
        dialog.redPositive();
    }
}
