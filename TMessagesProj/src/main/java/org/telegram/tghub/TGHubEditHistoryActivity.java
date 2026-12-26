package org.telegram.tghub;

import android.content.Context;
import android.text.TextUtils;
import android.text.style.CharacterStyle;
import android.text.style.URLSpan;
import android.view.View;
import android.view.ViewGroup;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.ChatActionCell;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.SizeNotifierFrameLayout;
import org.telegram.ui.PhotoViewer;

import java.util.ArrayList;

/**
 * "История изменений" of a message (spec message-history.md, "Как показывается"): its versions as bubbles on the
 * chat's background, oldest first, each under the time an edit replaced it, the current one last. A version's media
 * opens; a long press copies a version's text or deletes a saved version. When the last saved version goes, the
 * screen closes and the message menu no longer offers the item.
 */
public class TGHubEditHistoryActivity extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final int TYPE_DATE = 0;
    private static final int TYPE_MESSAGE = 1;

    /** One row: a date over a version, or the version's bubble ({@code saved} null: the current version). */
    private static final class Row {
        final int type;
        final CharSequence date;
        final MessageObject message;
        final TGHubHistoryStore.Saved saved;

        Row(CharSequence date) {
            type = TYPE_DATE;
            this.date = date;
            message = null;
            saved = null;
        }

        Row(MessageObject message, TGHubHistoryStore.Saved saved) {
            type = TYPE_MESSAGE;
            date = null;
            this.message = message;
            this.saved = saved;
        }
    }

    private final long dialogId;
    private final int mid;
    private final MessageObject current;
    private final ArrayList<Row> rows = new ArrayList<>();
    private RecyclerListView listView;
    private Adapter adapter;
    /** A file was asked for from Sync. */
    private boolean loading;
    private final Runnable reload = this::load;

    /** @param current the message as the chat shows it now, the last version; null when it is not known */
    public TGHubEditHistoryActivity(long dialogId, int mid, MessageObject current) {
        this.dialogId = dialogId;
        this.mid = mid;
        this.current = current;
    }

    @Override
    public boolean onFragmentCreate() {
        load();
        NotificationCenter.getInstance(currentAccount).addObserver(this, NotificationCenter.tghubSyncChanged);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.tghubSyncChanged);
        AndroidUtilities.cancelRunOnUIThread(reload);
        super.onFragmentDestroy();
    }

    /** The file of a version may have come from another device. */
    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (loading) {
            AndroidUtilities.cancelRunOnUIThread(reload);
            AndroidUtilities.runOnUIThread(reload, 300);
        }
    }

    private void load() {
        final int account = currentAccount;
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
            final ArrayList<TGHubHistoryStore.Saved> loaded = TGHubHistoryStore.getInstance(account).listEdits(dialogId, mid);
            for (TGHubHistoryStore.Saved saved : loaded) {
                TGHubHistory.prepareVersion(account, saved);
            }
            AndroidUtilities.runOnUIThread(() -> show(loaded));
        });
    }

    private void show(ArrayList<TGHubHistoryStore.Saved> versions) {
        TGHubHistory.onVersionsLeft(currentAccount, dialogId, mid, !versions.isEmpty());
        if (versions.isEmpty()) {
            if (fragmentView != null) {
                finishFragment();
            }
            return;
        }
        rows.clear();
        for (TGHubHistoryStore.Saved saved : versions) {
            saved.message.dialog_id = dialogId;
            if (current != null && current.messageOwner != null) { // a version of another device does not say whose the message is
                saved.message.out = current.messageOwner.out;
                if (saved.message.from_id == null) {
                    saved.message.from_id = current.messageOwner.from_id;
                }
            }
            add(new MessageObject(currentAccount, saved.message, true, true), saved);
        }
        if (current != null && current.messageOwner != null) {
            add(new MessageObject(currentAccount, current.messageOwner, true, true), null);
        }
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
    }

    /**
     * A version under its header: an earlier one with the time an edit replaced it, when the phone got the edit (as
     * in AyuGram, the owner's decision of 2026-12-21); the current one marked as such.
     */
    private void add(MessageObject message, TGHubHistoryStore.Saved saved) {
        rows.add(new Row(saved == null ? TGHubStrings.currentVersion() : TGHubStrings.versionReplaced(LocaleController.formatDateTime(saved.savedAt, true))));
        rows.add(new Row(message, saved));
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(TGHubStrings.editHistory());
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });

        final SizeNotifierFrameLayout contentView = new SizeNotifierFrameLayout(context) {
            @Override
            protected boolean isActionBarVisible() {
                return false; // the view begins below the header: so does the background's drawing, at its top
            }

            @Override
            protected boolean isStatusBarVisible() {
                return false;
            }
        };
        contentView.setBackgroundImage(Theme.getCachedWallpaper(), Theme.isWallpaperMotion());
        fragmentView = contentView;

        listView = new RecyclerListView(context, getResourceProvider());
        listView.setLayoutManager(new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false));
        listView.setClipToPadding(false);
        listView.setPadding(0, AndroidUtilities.dp(4), 0, AndroidUtilities.dp(12));
        listView.setAdapter(adapter = new Adapter(context));
        listView.setOnItemLongClickListener((view, position) -> {
            if (position < 0 || position >= rows.size() || rows.get(position).type != TYPE_MESSAGE) {
                return false;
            }
            showActions(rows.get(position));
            return true;
        });
        contentView.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        return fragmentView;
    }

    /** A version's actions: copy its text; delete it, if it is a saved one. */
    private void showActions(Row row) {
        if (getParentActivity() == null) {
            return;
        }
        final String text = row.message.messageOwner.message;
        final ArrayList<CharSequence> items = new ArrayList<>();
        final ArrayList<Integer> actions = new ArrayList<>();
        if (!TextUtils.isEmpty(text)) {
            items.add(LocaleController.getString(R.string.Copy));
            actions.add(0);
        }
        if (row.saved != null) {
            items.add(TGHubStrings.delete());
            actions.add(1);
        }
        if (items.isEmpty()) {
            return;
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity(), getResourceProvider());
        builder.setItems(items.toArray(new CharSequence[0]), (dialog, which) -> {
            if (actions.get(which) == 0) {
                AndroidUtilities.addToClipboard(text);
                BulletinFactory.of(this).createCopyBulletin(LocaleController.getString(R.string.TextCopied)).show();
            } else {
                confirmDelete(row.saved);
            }
        });
        showDialog(builder.create());
    }

    private void confirmDelete(TGHubHistoryStore.Saved saved) {
        final int account = currentAccount;
        TGHubSyncUi.confirmErase(this, TGHubStrings.editHistory(), TGHubStrings.deleteVersionConfirm(), everywhere ->
            MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
                TGHubHistoryStore.getInstance(account).eraseEdit(saved.rowId, everywhere);
                load();
            }));
    }

    /** A version's photo or video opens in the viewer, other media where Telegram opens them. */
    private void openMedia(MessageObject message) {
        if (getParentActivity() == null || message == null) {
            return;
        }
        if (message.isPhoto() || message.isVideo() || message.isGif() || message.type == MessageObject.TYPE_PHOTO) {
            PhotoViewer.getInstance().setParentActivity(this, getResourceProvider());
            final ArrayList<MessageObject> list = new ArrayList<>();
            list.add(message);
            PhotoViewer.getInstance().openPhoto(list, 0, dialogId, 0, 0, new PhotoViewer.EmptyPhotoViewerProvider());
        } else {
            AndroidUtilities.openForView(message, getParentActivity(), getResourceProvider(), false);
        }
    }

    private class Adapter extends RecyclerListView.SelectionAdapter {

        private final Context context;

        Adapter(Context context) {
            this.context = context;
        }

        @Override
        public int getItemCount() {
            return rows.size();
        }

        @Override
        public int getItemViewType(int position) {
            return rows.get(position).type;
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return holder.getItemViewType() == TYPE_MESSAGE;
        }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            final View view;
            if (viewType == TYPE_DATE) {
                view = new ChatActionCell(context, false, getResourceProvider());
            } else {
                final ChatMessageCell cell = new ChatMessageCell(context, currentAccount, false, null, getResourceProvider());
                cell.setDelegate(new ChatMessageCell.ChatMessageCellDelegate() {
                    @Override
                    public boolean canPerformActions() {
                        return true;
                    }

                    @Override
                    public void didPressImage(ChatMessageCell cell, float x, float y, boolean fullPreview) {
                        openMedia(cell.getMessageObject());
                    }

                    @Override
                    public void didPressUrl(ChatMessageCell cell, CharacterStyle url, boolean longPress) {
                        if (!longPress && url instanceof URLSpan && TGHubSync.onLink(currentAccount, ((URLSpan) url).getURL())) {
                            loading = true;
                        }
                    }
                });
                cell.setFullyDraw(true);
                view = cell;
            }
            view.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return new RecyclerListView.Holder(view);
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            final Row row = rows.get(position);
            if (row.type == TYPE_DATE) {
                ((ChatActionCell) holder.itemView).setCustomText(row.date);
            } else {
                ((ChatMessageCell) holder.itemView).setMessageObject(row.message, null, false, false, false);
            }
        }
    }
}
