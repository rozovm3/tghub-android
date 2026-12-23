package org.telegram.tghub;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.PorterDuff;
import android.net.Uri;
import android.os.Build;
import android.text.TextUtils;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.core.content.FileProvider;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.ActionBarPopupWindow;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UndoView;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * "Поведение ▸ Меню сообщения": our items in the message menu, the switch of the official "Report", and the row of
 * icons at the menu's bottom. A sponsored message's menu is never touched.
 */
public final class TGHubMessageMenu {

    public static final int OPTION_COPY_PHOTO = 0x764B;
    public static final int OPTION_SAVE = 0x764C;
    public static final int OPTION_REPEAT = 0x764D;
    public static final int OPTION_CLEAR = 0x764E;
    public static final int OPTION_DETAILS = 0x764F;

    /** Grouped when the menu has more items than this. */
    private static final int LONG_MENU = 5;

    private static final int[] ROW_OPTIONS = {
        ChatActivity.OPTION_REPLY, ChatActivity.OPTION_DELETE, ChatActivity.OPTION_COPY,
        ChatActivity.OPTION_EDIT, ChatActivity.OPTION_COPY_LINK, ChatActivity.OPTION_FORWARD
    };
    private static final int[] ROW_ICONS = {
        R.drawable.menu_reply, R.drawable.msg_delete, R.drawable.msg_copy,
        R.drawable.msg_edit, R.drawable.msg_link, R.drawable.msg_forward
    };
    private static final int[] ROW_TITLES = {
        R.string.Reply, R.string.Delete, R.string.Copy, R.string.Edit, R.string.CopyLink, R.string.Forward
    };

    private TGHubMessageMenu() {
    }

    private static boolean is(TGHubInterface.Option option) {
        return TGHubInterface.is(option);
    }

    // --- the items ---

    /** The index right after the first of `after` found, or before the first of `before`, or the end. */
    private static int place(ArrayList<Integer> options, int after, int... before) {
        final int index = after != 0 ? options.indexOf(after) : -1;
        if (index >= 0) {
            return index + 1;
        }
        int place = options.size();
        for (int option : before) {
            final int i = options.indexOf(option);
            if (i >= 0) {
                place = Math.min(place, i);
            }
        }
        return place;
    }

    private static void insert(int index, int option, int icon, TGHubInterface.Option setting, ArrayList<Integer> icons, ArrayList<CharSequence> items, ArrayList<Integer> options) {
        options.add(index, option);
        items.add(index, TGHubStrings.menuItem(setting));
        icons.add(index, icon);
    }

    /**
     * Hook at the end of {@code ChatActivity.fillMessageMenu}, after the message history's. `protectedContent`:
     * copying and forwarding are prohibited; `canWrite`: the user may answer in this chat. "Forward" being in the menu
     * is the official answer to whether the message may be forwarded; a secret chat never has it.
     */
    public static void fill(ChatActivity chat, MessageObject message, MessageObject.GroupedMessages group, boolean protectedContent, boolean canWrite, ArrayList<Integer> icons, ArrayList<CharSequence> items, ArrayList<Integer> options) {
        if (message == null || message.messageOwner == null || message.isSponsored()) {
            return;
        }
        if (!is(TGHubInterface.Option.MENU_REPORT) && !UserObject.isReplyUser(chat.getCurrentUser())) { // in "Replies" this option blocks
            final int index = options.indexOf(ChatActivity.OPTION_REPORT_CHAT);
            if (index >= 0) {
                options.remove(index);
                items.remove(index);
                icons.remove(index);
            }
        }
        final int mode = chat.getChatMode();
        if (mode != ChatActivity.MODE_DEFAULT && mode != ChatActivity.MODE_PINNED && mode != ChatActivity.MODE_SAVED || message.scheduled) {
            return;
        }
        final boolean secret = chat.isSecretChat();
        final boolean canForward = !secret && options.contains(ChatActivity.OPTION_FORWARD);

        if (is(TGHubInterface.Option.MENU_COPY_PHOTO) && !secret && !protectedContent && photoFile(message) != null) {
            insert(place(options, ChatActivity.OPTION_COPY, ChatActivity.OPTION_SAVE_TO_GALLERY, ChatActivity.OPTION_FORWARD, ChatActivity.OPTION_REPORT_CHAT, ChatActivity.OPTION_DELETE),
                OPTION_COPY_PHOTO, R.drawable.msg_photos, TGHubInterface.Option.MENU_COPY_PHOTO, icons, items, options);
        }
        if (is(TGHubInterface.Option.MENU_SAVE) && canForward && message.getDialogId() != UserConfig.getInstance(message.currentAccount).getClientUserId()) {
            insert(place(options, ChatActivity.OPTION_FORWARD), OPTION_SAVE, R.drawable.msg_saved, TGHubInterface.Option.MENU_SAVE, icons, items, options);
        }
        final int[] last = {ChatActivity.OPTION_REPORT_CHAT, ChatActivity.OPTION_DELETE, TGHubHistoryUi.OPTION_EDIT_HISTORY, TGHubHistoryUi.OPTION_DELETE_FOR_ME};
        if (is(TGHubInterface.Option.MENU_REPEAT) && mode == ChatActivity.MODE_DEFAULT && canForward && canWrite
            && (chat.getCurrentChat() == null || SendMessagesHelper.canSendMessageToChat(chat.getCurrentChat(), message) == 0)) {
            insert(place(options, 0, last), OPTION_REPEAT, R.drawable.msg_retry, TGHubInterface.Option.MENU_REPEAT, icons, items, options);
        }
        if (is(TGHubInterface.Option.MENU_CLEAR) && !TGHubHistory.isDeleted(message) && !TGHubHistory.closesForwarding(message)
            && !message.isSending() && !message.isEditing() && !downloadedFiles(message, group).isEmpty()) {
            insert(place(options, 0, last), OPTION_CLEAR, R.drawable.msg_clear, TGHubInterface.Option.MENU_CLEAR, icons, items, options);
        }
        if (is(TGHubInterface.Option.MENU_DETAILS) && message.getId() > 0 || is(TGHubInterface.Option.MENU_DETAILS) && secret) {
            insert(place(options, TGHubHistoryUi.OPTION_EDIT_HISTORY, ChatActivity.OPTION_DELETE, TGHubHistoryUi.OPTION_DELETE_FOR_ME),
                OPTION_DETAILS, R.drawable.msg_info, TGHubInterface.Option.MENU_DETAILS, icons, items, options);
        }
    }

    /** Hook in {@code ChatActivity.processSelectedOption}; `repeat` sends messages to this chat once more, through its own checks. */
    public static void onOption(ChatActivity chat, int option, MessageObject message, MessageObject.GroupedMessages group, Repeat repeat) {
        final ArrayList<MessageObject> messages = new ArrayList<>(group != null ? group.messages : Collections.singletonList(message));
        switch (option) {
            case OPTION_COPY_PHOTO:
                copyPhoto(chat, message);
                break;
            case OPTION_SAVE: {
                final long self = UserConfig.getInstance(message.currentAccount).getClientUserId();
                if (SendMessagesHelper.getInstance(message.currentAccount).sendMessage(messages, self, false, false, true, 0, 0) == 0 && chat.getUndoView() != null) {
                    chat.getUndoView().showWithAction(self, UndoView.ACTION_FWD_MESSAGES, messages.size());
                }
                break;
            }
            case OPTION_REPEAT:
                repeat.send(messages);
                break;
            case OPTION_CLEAR:
                clear(chat, messages);
                break;
            case OPTION_DETAILS:
                TGHubMessageDetails.show(chat, message);
                break;
        }
    }

    public interface Repeat {
        void send(ArrayList<MessageObject> messages);
    }

    // --- "Копировать фото" ---

    private static File photoFile(MessageObject message) {
        if (message.type != MessageObject.TYPE_PHOTO || message.needDrawBluredPreview()) {
            return null;
        }
        if (!TextUtils.isEmpty(message.messageOwner.attachPath)) {
            final File sent = new File(message.messageOwner.attachPath);
            if (sent.exists()) {
                return sent;
            }
        }
        final File file = FileLoader.getInstance(message.currentAccount).getPathToMessage(message.messageOwner);
        return file != null && file.isFile() ? file : null;
    }

    private static void copyPhoto(ChatActivity chat, MessageObject message) {
        final File file = photoFile(message);
        if (file == null) {
            return;
        }
        try {
            final Context context = ApplicationLoader.applicationContext;
            final Uri uri = FileProvider.getUriForFile(context, ApplicationLoader.getApplicationId() + ".provider", file);
            final ClipData clip = new ClipData("photo", new String[]{"image/jpeg"}, new ClipData.Item(uri));
            ((ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(clip);
            if (AndroidUtilities.shouldShowClipboardToast()) {
                BulletinFactory.of(chat).createCopyBulletin(TGHubStrings.photoCopied()).show();
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    // --- "Очистить" ---

    /** Only what lies in the app's own media folders: never the original in the gallery, never the message history's copies. */
    private static boolean isDownload(File file) {
        if (file == null || !file.isFile()) {
            return false;
        }
        final String path = file.getAbsolutePath();
        final int[] types = {FileLoader.MEDIA_DIR_IMAGE, FileLoader.MEDIA_DIR_AUDIO, FileLoader.MEDIA_DIR_VIDEO, FileLoader.MEDIA_DIR_DOCUMENT,
            FileLoader.MEDIA_DIR_CACHE, FileLoader.MEDIA_DIR_FILES};
        for (int type : types) {
            final File directory = FileLoader.checkDirectory(type);
            if (directory != null && directory.equals(file.getParentFile())) {
                return !path.startsWith(TGHubHistoryStore.getInstance(UserConfig.selectedAccount).mediaDir().getAbsolutePath() + File.separator);
            }
        }
        return false;
    }

    private static ArrayList<File> downloadedFiles(MessageObject message, MessageObject.GroupedMessages group) {
        final List<MessageObject> messages = group != null ? group.messages : Collections.singletonList(message);
        final LinkedHashSet<File> files = new LinkedHashSet<>();
        for (MessageObject object : messages) {
            final TLRPC.Message owner = object.messageOwner;
            if (owner == null) {
                continue;
            }
            final FileLoader loader = FileLoader.getInstance(object.currentAccount);
            files.add(loader.getPathToMessage(owner));
            files.add(loader.getPathToMessage(owner, true, true));
            if (!TextUtils.isEmpty(owner.attachPath)) {
                files.add(new File(owner.attachPath));
            }
            final TLRPC.MessageMedia media = MessageObject.getMedia(owner);
            if (media != null && media.alt_documents != null) { // the video's other qualities
                for (TLRPC.Document document : media.alt_documents) {
                    files.add(loader.getPathToAttach(document));
                }
            }
        }
        final ArrayList<File> downloads = new ArrayList<>();
        for (File file : files) {
            if (isDownload(file)) {
                downloads.add(file);
            }
        }
        return downloads;
    }

    private static void clear(ChatActivity chat, ArrayList<MessageObject> messages) {
        final ArrayList<File> files = new ArrayList<>();
        for (MessageObject message : messages) {
            if (MediaController.getInstance().isPlayingMessage(message)) {
                MediaController.getInstance().cleanupPlayer(true, true);
            }
            files.addAll(downloadedFiles(message, null));
        }
        final FileLoader loader = FileLoader.getInstance(chat.getCurrentAccount());
        loader.deleteFiles(files, 0);
        loader.getFileLoaderQueue().postRunnable(() -> AndroidUtilities.runOnUIThread(() -> {
            for (MessageObject message : messages) {
                message.checkMediaExistance();
            }
            if (chat.getChatListView() == null) {
                return;
            }
            for (int i = 0; i < chat.getChatListView().getChildCount(); i++) {
                final View child = chat.getChatListView().getChildAt(i);
                if (child instanceof ChatMessageCell && messages.contains(((ChatMessageCell) child).getMessageObject())) {
                    ((ChatMessageCell) child).updateButtonState(false, true, false);
                    child.invalidate();
                }
            }
        }));
    }

    // --- the row of icons ---

    private static int rowIndex(int option) {
        for (int i = 0; i < ROW_OPTIONS.length; i++) {
            if (ROW_OPTIONS[i] == option) {
                return i;
            }
        }
        return -1;
    }

    /** Hook before the menu's items are made. */
    public static boolean isGrouped(MessageObject message, ArrayList<Integer> options) {
        if (message == null || message.isSponsored() || options.size() <= LONG_MENU || options.contains(ChatActivity.OPTION_WELCOME_REVERT) || !is(TGHubInterface.Option.GROUP_MENU)) {
            return false;
        }
        for (int option : ROW_OPTIONS) {
            if (options.contains(option)) {
                return true;
            }
        }
        return false;
    }

    /** Whether the row holds this item: its line is not added to the menu. */
    public static boolean inRow(boolean grouped, int option) {
        return grouped && rowIndex(option) >= 0;
    }

    /** Hook after the menu's items: the row under them. The first line left takes the menu's round corners and the focus. */
    public static void addRow(ActionBarPopupWindow.ActionBarPopupWindowLayout popup, ActionBarMenuSubItem[] cells, ArrayList<Integer> options, ArrayList<Integer> icons, ArrayList<CharSequence> items, Theme.ResourcesProvider resourcesProvider, IntConsumer onOption) {
        ActionBarMenuSubItem first = null, last = null;
        for (int i = 0; i < cells.length; i++) {
            if (cells[i] == null || inRow(true, options.get(i))) {
                cells[i] = null;
                continue;
            }
            if (first == null) {
                first = cells[i];
            }
            last = cells[i];
        }
        if (first != null) {
            cells[0] = first;
            first.updateSelectorBackground(true, false);
            if (last != first) {
                last.updateSelectorBackground(false, false);
            }
        }

        final Context context = popup.getContext();
        if (first != null) {
            popup.addView(new ActionBarPopupWindow.GapView(context, resourcesProvider), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 8));
        }
        final LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(4), 0, dp(4), 0);
        row.setMinimumWidth(dp(200));
        for (int i = 0; i < ROW_OPTIONS.length; i++) {
            final int option = ROW_OPTIONS[i];
            final int index = options.indexOf(option);
            final boolean available = index >= 0;
            final CharSequence title = available ? items.get(index) : LocaleController.getString(ROW_TITLES[i]);
            final ImageView button = new ImageView(context);
            button.setScaleType(ImageView.ScaleType.CENTER);
            button.setImageResource(available ? icons.get(index) : ROW_ICONS[i]);
            ThemeBind.colorFilter(button, Theme.key_actionBarDefaultSubmenuItemIcon, resourcesProvider, PorterDuff.Mode.MULTIPLY);
            button.setContentDescription(title);
            button.setEnabled(available);
            if (available) {
                button.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_dialogButtonSelector, resourcesProvider), 1, dp(20)));
                button.setOnClickListener(v -> onOption.accept(option));
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    button.setTooltipText(title);
                }
            } else {
                button.setAlpha(0.3f);
            }
            row.addView(button, LayoutHelper.createLinear(0, 48, 1f));
        }
        popup.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));
    }
}
