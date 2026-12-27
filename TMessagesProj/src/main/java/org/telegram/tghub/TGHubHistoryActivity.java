package org.telegram.tghub;

import android.content.Context;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;

/**
 * Settings ▸ TGHub ▸ "Сохранение сообщений" (spec docs/spec/message-history.md, "Экран"): what the history of
 * deleted and edited messages keeps, how it is marked, how long it is kept, and "Использование памяти". Per account.
 */
public class TGHubHistoryActivity extends UniversalFragment {

    private static final int ID_DELETED = 1;
    private static final int ID_EDITS = 2;
    private static final int ID_MEDIA = 3;
    private static final int ID_FORMATTING = 4;
    private static final int ID_REACTIONS = 5;
    private static final int ID_BOTS = 6;
    private static final int ID_DELETED_MARK = 7;
    private static final int ID_EDITED_MARK = 8;
    private static final int ID_ICONS = 9;
    private static final int ID_TRANSLUCENT = 10;
    private static final int ID_RETENTION = 11;
    private static final int ID_STORAGE = 12;
    private static final int ID_READ_DATES = 13;
    private static final int ID_LAST_SEEN = 14;
    private static final int ID_TIMES_CLEAR = 15;
    private static final int ID_EXCEPTIONS = 16;
    private static final int ID_DELETED_TYPE = 100; // + chat type
    private static final int ID_EDITS_TYPE = 200; // + chat type
    private static final int ID_RETENTION_TYPE = 400; // + chat type

    private boolean deletedExpanded, editsExpanded, retentionExpanded;

    private static String chatTypeTitle(int chatType) {
        switch (chatType) {
            case TGHubHistorySettings.CHAT_GROUP:
                return TGHubStrings.chatsGroups();
            case TGHubHistorySettings.CHAT_CHANNEL:
                return TGHubStrings.chatsChannels();
            case TGHubHistorySettings.CHAT_PRIVATE:
            default:
                return TGHubStrings.chatsPrivate();
        }
    }

    @Override
    protected CharSequence getTitle() {
        return TGHubStrings.messageHistory();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true); // what was chosen on the screen of media
        }
    }

    private int countOn(boolean deleted) {
        int count = 0;
        for (int type = TGHubHistorySettings.CHAT_PRIVATE; type <= TGHubHistorySettings.CHAT_CHANNEL; type++) {
            if (deleted ? TGHubHistorySettings.saveDeleted(currentAccount, type) : TGHubHistorySettings.saveEdits(currentAccount, type)) {
                count++;
            }
        }
        return count;
    }

    private int mediaOn() {
        int count = 0;
        for (int type = TGHubHistorySettings.MEDIA_PRIVATE; type <= TGHubHistorySettings.MEDIA_PUBLIC_CHANNEL; type++) {
            if (TGHubHistorySettings.saveMedia(currentAccount, type)) {
                count++;
            }
        }
        return count;
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        final int account = currentAccount;

        items.add(UItem.asHeader(TGHubStrings.messageHistory()));
        items.add(UItem.asExpandableSwitch(ID_DELETED, TGHubStrings.saveDeleted(), countOn(true) + "/3")
            .setChecked(TGHubHistorySettings.saveDeleted(account))
            .setCollapsed(!deletedExpanded)
            .setClickCallback(v -> {
                TGHubHistorySettings.setSaveDeleted(account, !TGHubHistorySettings.saveDeleted(account));
                listView.adapter.update(true);
            }));
        if (deletedExpanded) {
            for (int type = TGHubHistorySettings.CHAT_PRIVATE; type <= TGHubHistorySettings.CHAT_CHANNEL; type++) {
                items.add(UItem.asRoundCheckbox(ID_DELETED_TYPE + type, chatTypeTitle(type)).setChecked(TGHubHistorySettings.saveDeleted(account, type)).setPad(1));
            }
        }
        items.add(UItem.asExpandableSwitch(ID_EDITS, TGHubStrings.saveEdits(), countOn(false) + "/3")
            .setChecked(TGHubHistorySettings.saveEdits(account))
            .setCollapsed(!editsExpanded)
            .setClickCallback(v -> {
                TGHubHistorySettings.setSaveEdits(account, !TGHubHistorySettings.saveEdits(account));
                listView.adapter.update(true);
            }));
        if (editsExpanded) {
            for (int type = TGHubHistorySettings.CHAT_PRIVATE; type <= TGHubHistorySettings.CHAT_CHANNEL; type++) {
                items.add(UItem.asRoundCheckbox(ID_EDITS_TYPE + type, chatTypeTitle(type)).setChecked(TGHubHistorySettings.saveEdits(account, type)).setPad(1));
            }
        }
        items.add(UItem.asButton(ID_MEDIA, TGHubStrings.saveMedia(), TGHubHistorySettings.saveMedia(account) ? mediaOn() + "/5" : TGHubStrings.mediaOff()));
        items.add(UItem.asCheck(ID_FORMATTING, TGHubStrings.saveFormatting()).setChecked(TGHubHistorySettings.saveFormatting(account)));
        items.add(UItem.asCheck(ID_REACTIONS, TGHubStrings.saveReactions()).setChecked(TGHubHistorySettings.saveReactions(account)));
        items.add(UItem.asCheck(ID_BOTS, TGHubStrings.saveInBots()).setChecked(TGHubHistorySettings.saveInBots(account)));
        items.add(exceptions(ID_EXCEPTIONS, account));
        items.add(UItem.asShadow(TGHubStrings.messageHistoryFooter() + "\n\n" + TGHubStrings.saveWhatFooter()));

        items.add(UItem.asCheck(ID_READ_DATES, TGHubStrings.saveReadDates()).setChecked(TGHubHistorySettings.saveReadDates(account)));
        items.add(UItem.asCheck(ID_LAST_SEEN, TGHubStrings.saveLastSeen()).setChecked(TGHubHistorySettings.saveLastSeen(account)));
        if (TGHubReadDates.any(account) || TGHubLastSeen.any(account)) {
            items.add(UItem.asButton(ID_TIMES_CLEAR, R.drawable.msg_clear, TGHubStrings.clearTimes()).red());
        }
        items.add(UItem.asShadow(TGHubStrings.timesFooter()));

        items.add(UItem.asHeader(TGHubStrings.marksHeader()));
        final String deletedMark = TGHubHistorySettings.deletedMark(account);
        items.add(UItem.asButton(ID_DELETED_MARK, TGHubStrings.deletedMark(), TextUtils.isEmpty(deletedMark) ? TGHubStrings.markNone() : deletedMark));
        final String editedMark = TGHubHistorySettings.editedMark(account);
        items.add(UItem.asButton(ID_EDITED_MARK, TGHubStrings.editedMark(), editedMark == null ? LocaleController.getString(R.string.EditedMessage) : editedMark));
        items.add(UItem.asCheck(ID_ICONS, TGHubStrings.iconsInsteadOfMarks()).setChecked(TGHubHistorySettings.iconsInsteadOfMarks(account)));
        items.add(UItem.asCheck(ID_TRANSLUCENT, TGHubStrings.translucentDeleted()).setChecked(TGHubHistorySettings.translucentDeleted(account)));
        items.add(UItem.asShadow(TGHubStrings.marksFooter(TGHubHistory.ICON_EDITED, TGHubHistory.ICON_DELETED, TGHubHistory.ICON_BURNED)));

        items.add(UItem.asExpandableSwitch(ID_RETENTION, TGHubStrings.keepSaved(), retentionSummary())
            .setChecked(retentionLimited())
            .setCollapsed(!retentionExpanded)
            .setClickCallback(v -> {
                retentionExpanded = !retentionExpanded;
                listView.adapter.update(true);
            }));
        if (retentionExpanded) {
            for (int type = TGHubHistorySettings.CHAT_PRIVATE; type <= TGHubHistorySettings.CHAT_CHANNEL; type++) {
                items.add(UItem.asButton(ID_RETENTION_TYPE + type, chatTypeTitle(type), TGHubStrings.retention(TGHubHistorySettings.retentionDays(account, type))).setPad(1));
            }
        }
        items.add(UItem.asShadow(TGHubStrings.keepSavedFooter() + (TGHubSync.getInstance(account).agePaused() ? "\n\n" + TGHubStrings.syncAgePaused() + " (TGHub → Sync)." : "")));

        items.add(UItem.asButton(ID_STORAGE, R.drawable.msg_filled_storageusage, TGHubStrings.storageUsage()));
        items.add(UItem.asShadow(TGHubStrings.storageUsageInfo()));
    }

    /** The row that opens the list of chat exceptions, with their number. */
    static UItem exceptions(int id, int account) {
        final int count = TGHubChatExceptions.count(account);
        return UItem.asButton(id, TGHubStrings.chatExceptions(), count == 0 ? "" : String.valueOf(count));
    }

    private boolean retentionLimited() {
        for (int type = TGHubHistorySettings.CHAT_PRIVATE; type <= TGHubHistorySettings.CHAT_CHANNEL; type++) {
            if (TGHubHistorySettings.retentionDays(currentAccount, type) != 0) {
                return true;
            }
        }
        return false;
    }

    /** The terms of all types of chats, one below another. */
    static String retentionList(int account) {
        final StringBuilder all = new StringBuilder();
        for (int type = TGHubHistorySettings.CHAT_PRIVATE; type <= TGHubHistorySettings.CHAT_CHANNEL; type++) {
            all.append(all.length() == 0 ? "" : "\n").append(chatTypeTitle(type)).append(": ").append(TGHubStrings.retention(TGHubHistorySettings.retentionDays(account, type)));
        }
        return all.toString();
    }

    private String retentionSummary() {
        final int first = TGHubHistorySettings.retentionDays(currentAccount, TGHubHistorySettings.CHAT_PRIVATE);
        for (int type = TGHubHistorySettings.CHAT_GROUP; type <= TGHubHistorySettings.CHAT_CHANNEL; type++) {
            if (TGHubHistorySettings.retentionDays(currentAccount, type) != first) {
                return "";
            }
        }
        return TGHubStrings.retention(first);
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        final int account = currentAccount;
        final int id = item.id;
        if (id == ID_DELETED) {
            deletedExpanded = !deletedExpanded;
        } else if (id == ID_EDITS) {
            editsExpanded = !editsExpanded;
        } else if (id == ID_MEDIA) {
            presentFragment(new TGHubMediaActivity());
            return;
        } else if (id == ID_EXCEPTIONS) {
            presentFragment(new TGHubChatExceptionsActivity());
            return;
        } else if (id == ID_RETENTION) {
            retentionExpanded = !retentionExpanded;
        } else if (id >= ID_DELETED_TYPE && id <= ID_DELETED_TYPE + TGHubHistorySettings.CHAT_CHANNEL) {
            final int type = id - ID_DELETED_TYPE;
            TGHubHistorySettings.setSaveDeleted(account, type, !TGHubHistorySettings.saveDeleted(account, type));
        } else if (id >= ID_EDITS_TYPE && id <= ID_EDITS_TYPE + TGHubHistorySettings.CHAT_CHANNEL) {
            final int type = id - ID_EDITS_TYPE;
            TGHubHistorySettings.setSaveEdits(account, type, !TGHubHistorySettings.saveEdits(account, type));
        } else if (id >= ID_RETENTION_TYPE && id <= ID_RETENTION_TYPE + TGHubHistorySettings.CHAT_CHANNEL) {
            showRetention(id - ID_RETENTION_TYPE);
            return;
        } else if (id == ID_FORMATTING) {
            TGHubHistorySettings.setSaveFormatting(account, !TGHubHistorySettings.saveFormatting(account));
        } else if (id == ID_REACTIONS) {
            TGHubHistorySettings.setSaveReactions(account, !TGHubHistorySettings.saveReactions(account));
        } else if (id == ID_BOTS) {
            TGHubHistorySettings.setSaveInBots(account, !TGHubHistorySettings.saveInBots(account));
        } else if (id == ID_READ_DATES) {
            TGHubHistorySettings.setSaveReadDates(account, !TGHubHistorySettings.saveReadDates(account));
        } else if (id == ID_LAST_SEEN) {
            TGHubHistorySettings.setSaveLastSeen(account, !TGHubHistorySettings.saveLastSeen(account));
            TGHubReadDates.refresh(account);
        } else if (id == ID_TIMES_CLEAR) {
            confirmClearTimes();
            return;
        } else if (id == ID_ICONS) {
            TGHubHistorySettings.setIconsInsteadOfMarks(account, !TGHubHistorySettings.iconsInsteadOfMarks(account));
        } else if (id == ID_TRANSLUCENT) {
            TGHubHistorySettings.setTranslucentDeleted(account, !TGHubHistorySettings.translucentDeleted(account));
        } else if (id == ID_DELETED_MARK) {
            showDeletedMark();
            return;
        } else if (id == ID_EDITED_MARK) {
            showEditedMark();
            return;
        } else if (id == ID_STORAGE) {
            presentFragment(new TGHubHistoryStorageActivity(0));
            return;
        } else {
            return;
        }
        listView.adapter.update(true);
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }

    private void confirmClearTimes() {
        if (getParentActivity() == null) {
            return;
        }
        final int account = currentAccount;
        final AlertDialog dialog = new AlertDialog.Builder(getParentActivity())
            .setTitle(TGHubStrings.clearTimes())
            .setMessage(TGHubStrings.clearTimesConfirm())
            .setPositiveButton(TGHubStrings.clearTimes(), (d, which) -> org.telegram.messenger.MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
                TGHubHistoryStore.getInstance(account).clearTimes(0);
                AndroidUtilities.runOnUIThread(() -> {
                    if (listView != null) {
                        listView.adapter.update(true);
                    }
                });
            }))
            .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
            .create();
        showDialog(dialog);
        dialog.redPositive();
    }

    private void showRetention(int chatType) {
        if (getParentActivity() == null) {
            return;
        }
        final int[] days = TGHubHistorySettings.RETENTION_DAYS;
        final CharSequence[] titles = new CharSequence[days.length];
        for (int i = 0; i < days.length; i++) {
            titles[i] = TGHubStrings.retention(days[i]);
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
        builder.setTitle(chatTypeTitle(chatType));
        builder.setItems(titles, (dialog, which) -> {
            TGHubHistorySettings.setRetentionDays(currentAccount, chatType, days[which]);
            listView.adapter.update(true);
            final int account = currentAccount;
            org.telegram.messenger.MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> TGHubHistory.checkRetentionNow(account));
        });
        showDialog(builder.create());
    }

    private void showDeletedMark() {
        if (getParentActivity() == null) {
            return;
        }
        final String[] marks = TGHubHistorySettings.DELETED_MARKS;
        final CharSequence[] titles = new CharSequence[marks.length + 1];
        for (int i = 0; i < marks.length; i++) {
            titles[i] = TextUtils.isEmpty(marks[i]) ? TGHubStrings.markNone() : marks[i];
        }
        titles[marks.length] = TGHubStrings.markCustom();
        final AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
        builder.setTitle(TGHubStrings.deletedMark());
        builder.setItems(titles, (dialog, which) -> {
            if (which < marks.length) {
                TGHubHistorySettings.setDeletedMark(currentAccount, marks[which]);
                listView.adapter.update(true);
            } else {
                showTextInput(TGHubStrings.deletedMark(), TGHubHistorySettings.deletedMark(currentAccount), text -> TGHubHistorySettings.setDeletedMark(currentAccount, text));
            }
        });
        showDialog(builder.create());
    }

    private void showEditedMark() {
        if (getParentActivity() == null) {
            return;
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
        builder.setTitle(TGHubStrings.editedMark());
        builder.setItems(new CharSequence[]{TGHubStrings.markDefaultEdited(), TGHubStrings.markCustom()}, (dialog, which) -> {
            if (which == 0) {
                TGHubHistorySettings.setEditedMark(currentAccount, null);
                listView.adapter.update(true);
            } else {
                final String current = TGHubHistorySettings.editedMark(currentAccount);
                showTextInput(TGHubStrings.editedMark(), current == null ? "" : current, text -> TGHubHistorySettings.setEditedMark(currentAccount, text));
            }
        });
        showDialog(builder.create());
    }

    private interface TextCallback {
        void run(String text);
    }

    private void showTextInput(String title, String value, TextCallback callback) {
        final Context context = getParentActivity();
        if (context == null) {
            return;
        }
        final EditText editText = new EditText(context);
        editText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        editText.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        editText.setInputType(InputType.TYPE_CLASS_TEXT);
        editText.setSingleLine(true);
        editText.setText(value);
        editText.setSelection(editText.length());
        final FrameLayout frame = new FrameLayout(context);
        frame.addView(editText, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 24, 6, 24, 0));
        final AlertDialog.Builder builder = new AlertDialog.Builder(context);
        builder.setTitle(title);
        builder.setView(frame);
        builder.setPositiveButton(LocaleController.getString(R.string.OK), (dialog, which) -> {
            final String text = editText.getText().toString().trim();
            callback.run(text.length() > 24 ? text.substring(0, 24) : text);
            listView.adapter.update(true);
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        showDialog(builder.create());
        AndroidUtilities.runOnUIThread(() -> {
            editText.requestFocus();
            AndroidUtilities.showKeyboard(editText);
        }, 200);
    }
}
